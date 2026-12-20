package io.github.nocasetoobig.screenguard

import android.app.Notification
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import android.view.WindowManager.LayoutParams
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ListenerTest {
    private val ui get() = shadowOf(Looper.getMainLooper())

    private fun notification(pkg: String, style: Int, id: Int = 1): StatusBarNotification {
        val n = Notification().apply {
            category = Notification.CATEGORY_CALL
            flags = Notification.FLAG_ONGOING_EVENT
            extras.putInt(Notification.EXTRA_CALL_TYPE, style)
            extras.putString(Notification.EXTRA_TEXT, "private text never stored")
        }
        return StatusBarNotification(pkg, pkg, id, null, 10001, 42, 0, n, Process.myUserHandle(), 1L)
    }

    private fun waitUntil(ready: () -> Boolean) {
        repeat(250) {
            ui.idle()
            if (ready()) return
            Thread.sleep(10)
        }
        fail("Capture worker did not reach expected state")
    }

    @Test fun idleThenCallAndNotificationReplacement() {
        val controller = Robolectric.buildService(VoiceListener::class.java).create()
        val service = controller.get()
        val sensors = shadowOf(service.getSystemService(SensorManager::class.java)!!)
        val folder = File(service.noBackupFilesDir, "reports")
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY))
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE))
        try {
            service.onListenerConnected()
            repeat(500) {
                val event = notification("example.other", Notification.CallStyle.CALL_TYPE_ONGOING, it)
                service.onNotificationPosted(event)
                service.onNotificationRemoved(event)
            }
            service.onNotificationPosted(notification(CallTracker.VOICE, Notification.CallStyle.CALL_TYPE_INCOMING))
            ui.idleFor(Duration.ofHours(24))
            assertFalse(Status.capturing)
            assertTrue(sensors.listeners.isEmpty())
            assertTrue(Reports.files(folder).isEmpty())

            val call = notification(CallTracker.VOICE, Notification.CallStyle.CALL_TYPE_ONGOING)
            service.onNotificationPosted(call)
            assertTrue(Status.capturing)
            waitUntil { sensors.listeners.isNotEmpty() }
            service.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            ui.idle()
            service.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            ui.idle()
            service.onNotificationRemoved(call)
            ui.idleFor(Duration.ofSeconds(1))
            service.onNotificationPosted(call)
            ui.idleFor(Duration.ofSeconds(2))
            assertTrue(Status.capturing)
            service.onNotificationRemoved(call)
            ui.idleFor(Duration.ofMillis(1501))
            assertFalse(Status.capturing)
            waitUntil { Status.writing.isEmpty() && sensors.listeners.isEmpty() }
            val csv = Reports.files(folder).single().readText()
            assertTrue(csv.contains("end_notification_removed"))
            assertTrue(csv.contains("device_sleep"))
            assertTrue(csv.contains("device_wake"))
            assertTrue(csv.contains("summary_sleep_wake"))
            assertFalse(csv.contains("private text"))
            assertFalse(csv.contains(call.key))
        } finally {
            controller.destroy()
        }
    }

    @Test fun overlayIsSmallAndCannotTakeTouchesOrFocus() {
        val params = Indicator.layout(3f, 0.6f)
        assertEquals(84, params.width)
        assertEquals(84, params.height)
        assertEquals(LayoutParams.TYPE_APPLICATION_OVERLAY, params.type)
        assertTrue(params.flags and LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        assertTrue(params.flags and LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertEquals(0.6f, params.alpha, 0.001f)
        assertEquals(0, params.flags and LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test fun launchAndExerciseIndicator() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        ShadowSettings.setCanDrawOverlays(true)
        val indicator = Indicator(activity)
        try {
            indicator.start()
            ui.idleFor(Duration.ofSeconds(6))
            indicator.sample(false)
            indicator.sample(true)
            indicator.stop()
            indicator.stop()
            assertFalse(Status.capturing)
        } finally {
            ShadowSettings.setCanDrawOverlays(false)
            controller.pause().stop().destroy()
        }
    }
}
