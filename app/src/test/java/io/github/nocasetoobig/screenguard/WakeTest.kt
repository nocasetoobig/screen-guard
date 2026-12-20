package io.github.nocasetoobig.screenguard

import java.io.StringWriter
import org.junit.Assert.*
import org.junit.Test

class WakeTest {
    @Test fun startupDoesNotCountAsWake() {
        val out = StringWriter()
        val log = Report(out, 0)
        log.snapshot(1, "initial", "on", true)
        log.snapshot(2, "near", "on", true)
        log.finish(3, "check")
        assertFalse(out.toString().contains("device_wake"))
        assertFalse(out.toString().contains("summary_"))
    }

    @Test fun distinguishManualSleepFromDisplayChangeAtCheek() {
        val out = StringWriter()
        val log = Report(out, 0)
        log.snapshot(1, "initial", "on", true)
        log.snapshot(1000000000L, "sleep", "off", false)
        log.proximity(2000000000L, 0f, 5f)
        log.snapshot(2100000000L, "wake", "on", true)
        log.finish(3000000000L, "check")
        val csv = out.toString()
        assertTrue(csv.contains("1000,device_sleep"))
        assertTrue(csv.contains("2000,near"))
        assertTrue(csv.contains("2100,device_wake"))
        assertTrue(csv.contains("summary_sleep_wake"))
        assertTrue(csv.contains("summary_dark_on"))
    }

    @Test fun displayCanBlankWhileInteractive() {
        val out = StringWriter()
        val log = Report(out, 0)
        log.snapshot(1, "initial", "on", true)
        log.snapshot(2, "near", "off", true)
        log.snapshot(3, "far", "on", true)
        log.finish(4, "check")
        assertTrue(out.toString().contains("summary_dark_on"))
        assertFalse(out.toString().contains("summary_sleep_wake"))
    }
}
