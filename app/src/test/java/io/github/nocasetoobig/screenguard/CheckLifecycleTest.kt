package io.github.nocasetoobig.screenguard

import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.view.View
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
class CheckLifecycleTest {
    @Test fun checkContinuesThroughScreenOffAndEndsAutomatically() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val ui = shadowOf(Looper.getMainLooper())
            val sensors = shadowOf(activity.getSystemService(SensorManager::class.java)!!)
            sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY))
            val folder = File(activity.noBackupFilesDir, "reports")
            val views = arrayListOf<View>()
            activity.window.decorView.findViewsWithText(views, "Start check", View.FIND_VIEWS_WITH_TEXT)
            var button: View = views.filterIsInstance<TextView>().single()
            while (!button.isClickable) button = button.parent as View
            assertTrue(button.performClick())
            fun await(condition: () -> Boolean) {
                repeat(300) {
                    ui.idle()
                    if (condition()) return
                    Thread.sleep(10)
                }
                fail("Timed out waiting for sensor recorder")
            }
            await { sensors.listeners.isNotEmpty() }
            controller.pause().stop()
            activity.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            ui.idleFor(Duration.ofSeconds(2))
            assertTrue(sensors.listeners.isNotEmpty())
            activity.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            ui.idle()
            controller.restart().start().resume()
            ui.idleFor(Duration.ofSeconds(14))
            await { sensors.listeners.isEmpty() && Status.writing.isEmpty() }
            val csv = Reports.files(folder).single().readText()
            assertTrue(csv.contains("sample_initial_"))
            assertTrue(csv.contains("summary_sleep_wake"))
            assertTrue(csv.contains("end_check"))
        }
    }
}
