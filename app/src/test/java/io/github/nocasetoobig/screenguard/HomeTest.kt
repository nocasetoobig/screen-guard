package io.github.nocasetoobig.screenguard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeTest {
    private fun View.labels(): List<TextView> = when (this) {
        is TextView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).labels() }
        else -> emptyList()
    }

    private fun HomeView.render(name: String) {
        val width = resources.configuration.screenWidthDp * 2
        val height = 1800
        measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        layout(0, 0, width, height)
        assertTrue(labels().all { it.width > 0 || it.text.isEmpty() })
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(244, 247, 251))
        draw(canvas)
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun permissionAndServiceAreIndependent() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val home = controller.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as HomeView
            fun count(label: String) = home.labels().count { it.text.toString() == label }
            home.status(false, false, false, false, null)
            home.render("setup")
            assertEquals(1, count("Needed"))
            assertEquals(1, count("Off"))
            home.status(true, false, false, false, null)
            assertEquals(1, count("Allowed"))
            assertEquals(1, count("Connecting"))
            assertEquals(0, count("Ready for calls"))
            home.status(true, true, false, true, null)
            home.render("ready")
            assertEquals(2, count("Allowed"))
            assertEquals(1, count("Ready for calls"))
            home.status(true, true, true, false, null)
            home.checkState(false, true, home.context.getString(R.string.check_tip))
            home.render("active")
            assertEquals(1, count("Call detected"))
            assertFalse(home.labels().single { it.text == "Call in progress" }.isEnabled)
            home.status(true, true, false, true, "Storage unavailable")
            assertEquals(1, count("Recording interrupted"))
            home.status(false, true, false, true, null)
            assertEquals(1, count("Setup required"))
        }
    }

    @Test @Config(qualifiers = "w320dp-h720dp-xhdpi")
    fun smallScreenShowsBothPermissions() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val home = controller.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as HomeView
            home.status(true, true, false, false, null)
            home.render("narrow")
            assertTrue(home.labels().filter { it.text == "Allowed" || it.text == "Off" }.all { it.lineCount == 1 })
        }
    }
}
