package io.github.nocasetoobig.screenguard

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import java.util.concurrent.Executor
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock.elapsedRealtimeNanos
import android.view.Display
import java.io.File
import java.io.IOException
import java.io.Writer

// Service and activity are in the same process. Only the visible activity observes this.
internal object Status {
    var connected = false
    var capturing = false
    var error: String? = null
    var changed: (() -> Unit)? = null
    val writing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
}

internal class Recorder(
    context: Context,
    private val kind: String,
    private val onProximity: ((Boolean) -> Unit)? = null
) : SensorEventListener, DisplayManager.DisplayListener {
    private val app = context.applicationContext
    private val power = context.getSystemService(PowerManager::class.java)!!
    private var listening = false
    private val powerEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val event = when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> "sleep"
                Intent.ACTION_SCREEN_ON -> "wake"
                else -> return
            }
            snapshot(event)
            scheduleFollowUp()
        }
    }

    private val followUp = Runnable { snapshot("followup") }

    private fun scheduleFollowUp() {
        worker.removeCallbacks(followUp)
        worker.postDelayed(followUp, 350)
    }

    private val indicator = Indicator(context)
    private val sensors = context.getSystemService(SensorManager::class.java)!!
    private val displays = context.getSystemService(DisplayManager::class.java)!!
    private val folder = File(context.noBackupFilesDir, "reports")
    private val thread = HandlerThread("Sensor capture").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private var stream: Writer? = null
    private var report: Report? = null
    private var file: File? = null
    private var closed = false

    fun start() {
        indicator.start()
        val origin = elapsedRealtimeNanos()
        val date = System.currentTimeMillis()
        worker.post {
            try {
                folder.mkdirs()
                val target = File(folder, "$kind-$date.csv")
                file = target
                Status.writing.add(target.name)
                val output = target.bufferedWriter()
                stream = output
                report = Report(output, origin)
                Reports.prune(folder)
                val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                }
                val flags = if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0
                app.registerReceiver(powerEvents, filter, null, worker, flags)
                listening = true
                if (Build.VERSION.SDK_INT >= 36) {
                    displays.registerDisplayListener(
                        Executor { worker.post(it) },
                        DisplayManager.EVENT_TYPE_DISPLAY_STATE or DisplayManager.EVENT_TYPE_DISPLAY_CHANGED,
                        this
                    )
                } else {
                    displays.registerDisplayListener(this, worker)
                }
                snapshot("initial")
                register(Sensor.TYPE_PROXIMITY, "proximity", SensorManager.SENSOR_DELAY_NORMAL)
                register(Sensor.TYPE_ACCELEROMETER, "accel", 100_000)
                register(Sensor.TYPE_GYROSCOPE, "gyro", 100_000)
            } catch (_: IOException) {
                close("storage_error")
            } catch (_: SecurityException) {
                close("sensor_access")
            }
        }
    }

    private fun register(type: Int, name: String, period: Int) {
        if (closed) return
        val sensor = sensors.getDefaultSensor(type)
        if (sensor == null || !sensors.registerListener(this, sensor, period, worker)) {
            report?.note(elapsedRealtimeNanos(), "unavailable_$name")
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val log = report ?: return
        val t = event.timestamp
        try {
            when (event.sensor.type) {
                Sensor.TYPE_PROXIMITY -> {
                    val cm = event.values[0]
                    val max = event.sensor.maximumRange
                    if (log.proximity(t, cm, max)) {
                        val near = cm < max && cm < 5f
                        snapshot(if (near) "near" else "far")
                        scheduleFollowUp()
                        main.post {
                            indicator.sample(near)
                            onProximity?.invoke(near)
                        }
                    }
                }
                Sensor.TYPE_ACCELEROMETER -> log.motion(t, "accel", event.values)
                Sensor.TYPE_GYROSCOPE -> log.motion(t, "gyro", event.values)
            }
            if (log.limited && event.sensor.type != Sensor.TYPE_PROXIMITY) {
                sensors.unregisterListener(this, event.sensor)
            }
        } catch (_: IOException) {
            close("storage_error")
        }
    }

    override fun onDisplayChanged(displayId: Int) {
        if (displayId == Display.DEFAULT_DISPLAY) snapshot("callback")
    }

    private fun snapshot(source: String) {
        if (closed) return
        val time = elapsedRealtimeNanos()
        val state = when (displays.getDisplay(Display.DEFAULT_DISPLAY)?.state) {
            Display.STATE_ON -> "on"
            Display.STATE_OFF -> "off"
            Display.STATE_DOZE -> "doze"
            Display.STATE_DOZE_SUSPEND -> "doze_suspend"
            Display.STATE_ON_SUSPEND -> "on_suspend"
            Display.STATE_VR -> "vr"
            else -> "unknown"
        }
        try {
            report?.snapshot(time, source, state, power.isInteractive)
        } catch (_: IOException) {
            close("storage_error")
        }
    }

    fun stop(reason: String) {
        indicator.stop()
        worker.post { close(reason) }
    }

    private fun close(reason: String) {
        if (closed) return
        closed = true
        worker.removeCallbacks(followUp)
        if (listening) app.unregisterReceiver(powerEvents)
        sensors.unregisterListener(this)
        displays.unregisterDisplayListener(this)
        var failed = reason == "storage_error" || reason == "sensor_access"
        try {
            stream.use { report?.finish(elapsedRealtimeNanos(), reason) }
        } catch (_: IOException) {
            failed = true
        } finally {
            report = null
            file?.let { Status.writing.remove(it.name) }
            thread.quitSafely()
            main.post {
                indicator.stop()
                if (failed) Status.error = "Recording interrupted. Check storage and sensor access."
                Status.changed?.invoke()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit
}
