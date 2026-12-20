package io.github.nocasetoobig.screenguard

import java.io.File
import java.io.Writer

internal object Reports {
    const val KEEP = 8

    fun files(folder: File): List<File> = folder.listFiles().orEmpty()
        .filter { it.extension == "csv" }
        .sortedByDescending { it.lastModified() }

    // Check the tail only. A long call can contain many thousands of motion samples.
    fun outcome(file: File): String {
        return try {
            java.io.RandomAccessFile(file, "r").use { input ->
                input.seek((input.length() - 512).coerceAtLeast(0))
                val bytes = ByteArray((input.length() - input.filePointer).toInt())
                input.readFully(bytes)
                val tail = String(bytes, Charsets.US_ASCII)
                when {
                    ",end_" !in tail -> "Interrupted"
                    ",end_storage_error" in tail || ",end_sensor_access" in tail -> "Capture failed"
                    ",no_proximity_samples" in tail -> "No proximity readings"
                    ",no_accel_samples" in tail || ",no_gyro_samples" in tail -> "Some motion data missing"
                    ",end_time_limit" in tail -> "Time limit reached"
                    ",end_listener_disconnected" in tail -> "Listener disconnected"
                    else -> "Sensor data saved"
                }
            }
        } catch (_: java.io.IOException) {
            "Report unavailable"
        }
    }

    fun prune(folder: File) {
        files(folder).drop(KEEP).forEach { it.delete() }
    }
}

// One monotonic time base for both hardware sample timestamps and display callbacks.
internal class Report(private val out: Writer, private val origin: Long) {
    private val last = mutableMapOf<String, Long>()
    private var display = ""
    private var near: Boolean? = null
    private var rows = 0
    var limited = false
        private set

    init {
        out.write("elapsed_ms,event,x,y,z\n")
        write(origin, "start")
        out.flush()
    }

    private fun write(time: Long, event: String, data: String = ",,") {
        val elapsed = (time - origin).coerceAtLeast(0) / 1_000_000L
        out.write("$elapsed,$event,$data\n")
        if (++rows % 50 == 0) out.flush()
    }

    fun note(time: Long, event: String) = write(time, event)

    fun screen(time: Long, state: String) {
        if (state == display) return
        display = state
        write(time, "display_$state")
        out.flush()
    }

    fun proximity(time: Long, cm: Float, max: Float): Boolean {
        if (time < origin) return false
        val value = cm < max && cm < 5f
        if (value == near) return false
        near = value
        write(time, if (value) "near" else "far", "$cm,,")
        out.flush()
        return true
    }

    fun motion(time: Long, sensor: String, xyz: FloatArray) {
        if (limited || time < origin) return
        val previous = last[sensor]
        if (previous != null && time - previous < 90_000_000L) return
        last[sensor] = time
        write(time, sensor, "${xyz[0]},${xyz[1]},${xyz[2]}")
        if (rows >= 120_000) {
            limited = true
            write(time, "motion_limit")
        }
    }

    fun finish(time: Long, reason: String) {
        if (near == null) write(time, "no_proximity_samples")
        for (sensor in listOf("accel", "gyro")) {
            if (sensor !in last) write(time, "no_${sensor}_samples")
        }
        write(time, "end_$reason")
        out.flush()
    }
}
