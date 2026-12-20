package io.github.nocasetoobig.screenguard

import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter
import java.nio.file.Files

class ReportTest {
    private val out = StringWriter()
    private val log = Report(out, 1_000_000L)
    private val xyz = floatArrayOf(1f, 0f, -1.5f)

    @Test fun transitionsUseSameClockAndAreDeduplicated() {
        log.screen(1_000_000L, "on")
        log.screen(2_000_000L, "on")
        assertTrue(log.proximity(3_000_000L, 0f, 5f))
        log.screen(4_000_000L, "off")
        assertFalse(log.proximity(5_000_000L, 0f, 5f))
        assertTrue(log.proximity(9_000_000L, 5f, 5f))
        assertEquals(listOf("elapsed_ms", "0", "0", "2", "3", "8"),
            out.toString().trim().lines().map { it.substringBefore(',') })
        assertTrue(out.toString().contains("3,display_off"))
    }

    @Test fun missingSamplesAreExplicit() {
        log.finish(20_000_000L, "test")
        val text = out.toString()
        assertTrue(text.contains("no_proximity_samples"))
        assertTrue(text.contains("no_gyro_samples"))
        assertTrue(text.contains("no_accel_samples"))
        assertTrue(text.trim().endsWith("end_test,,,"))
    }

    @Test fun independentRatesAndFixedColumnCount() {
        for (sensor in listOf("accel", "gyro")) {
            for (ms in listOf(0, 1, 10, 102)) log.motion(ms * 1_000_000L, sensor, xyz)
        }
        log.finish(200_000_000L, "test")
        val lines = out.toString().trim().lines()
        assertTrue(lines.all { it.split(',').size == 5 })
        assertEquals(2, lines.count { ",gyro," in it })
        assertEquals(2, lines.count { ",accel," in it })
    }

    @Test fun reportStatusSurvivesLargeFilesAndInterruption() {
        val file = Files.createTempFile("session", ".csv").toFile()
        try {
            file.writeText("1,display_on,,,\n".repeat(300))
            assertEquals("Interrupted", Reports.outcome(file))
            log.finish(10_000_000L, "check")
            file.appendText(out.toString())
            assertEquals("No complete sleep → wake · No complete display cycle · No proximity data", Reports.outcome(file))
            file.writeText(out.toString().replace("end_check", "end_notification_removed"))
            assertEquals("No proximity readings", Reports.outcome(file))
        } finally {
            file.delete()
        }
    }

    @Test fun motionLimitStillAllowsDisplayChanges() {
        repeat(120_000) { log.motion(it * 100_000_000L, "accel", xyz) }
        assertTrue(log.limited)
        log.screen(13_000_000_000_000L, "off")
        assertTrue(out.toString().trim().endsWith("display_off,,,"))
    }

    @Test fun pruneOldestFirst() {
        val folder = Files.createTempDirectory("reports").toFile()
        try {
            for (i in 1..12) folder.resolve("$i.csv").apply {
                writeText("test")
                setLastModified(i * 5000L)
            }
            Reports.prune(folder)
            assertEquals((12 downTo 5).map { "$it.csv" }, Reports.files(folder).map { it.name })
        } finally {
            folder.deleteRecursively()
        }
    }
}
