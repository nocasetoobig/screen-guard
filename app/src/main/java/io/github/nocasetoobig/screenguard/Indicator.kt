package io.github.nocasetoobig.screenguard

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.ImageView
import kotlin.math.roundToInt

internal enum class Reading { WAITING, MISSING, NEAR, FAR }

// One per capture, including the 15-second sensor check. All calls run on the main thread.
internal class Indicator(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var window: WindowManager? = null
    private var view: ImageView? = null
    private var reading = Reading.WAITING
    private var active = false
    private val deadline = Runnable { render(Reading.MISSING) }

    fun start() {
        active = true
        if (!Settings.canDrawOverlays(context)) return
        try {
            val display = context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
            val ctx = if (Build.VERSION.SDK_INT >= 30) {
                context.createDisplayContext(display)
                    .createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else context
            val manager = ctx.getSystemService(WindowManager::class.java) ?: return
            val icon = ImageView(ctx).apply {
                setImageResource(R.drawable.shield)
                importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val density = ctx.resources.displayMetrics.density
            val touchLimit = if (Build.VERSION.SDK_INT >= 31) {
                ctx.getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch ?: 0f
            } else 1f
            val params = layout(density, touchLimit)
            if (params.alpha <= 0f) return
            manager.addView(icon, params)
            window = manager
            view = icon
            main.postDelayed(deadline, 5_000)
        } catch (_: SecurityException) {
            // Access can be revoked while Android is attaching the window.
        } catch (_: WindowManager.BadTokenException) {
            // Some devices prohibit overlays on the current screen.
        } catch (_: WindowManager.InvalidDisplayException) {
            // Losing the display should never abort diagnostics.
        }
    }

    fun sample(near: Boolean) {
        main.removeCallbacks(deadline)
        render(if (near) Reading.NEAR else Reading.FAR)
    }

    private fun render(state: Reading) {
        if (!active || state == reading) return
        reading = state
        val icon = view ?: return
        when (state) {
            Reading.WAITING -> icon.clearColorFilter()
            Reading.MISSING -> icon.setColorFilter(0xFFEB7400.toInt())
            Reading.NEAR -> icon.setColorFilter(0xFF006B47.toInt())
            Reading.FAR -> icon.setColorFilter(0xFF15B773.toInt())
        }
    }

    fun stop() {
        active = false
        main.removeCallbacks(deadline)
        view?.let {
            try {
                window?.removeViewImmediate(it)
            } catch (_: IllegalArgumentException) {
                // Already removed by Android.
            }
        }
        view = null
        window = null
    }

    companion object {
        internal fun layout(density: Float, maxOpacity: Float): LayoutParams {
            val size = (28 * density).roundToInt()
            return LayoutParams(
                size, size, LayoutParams.TYPE_APPLICATION_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = (14 * density).roundToInt()
                y = (12 * density).roundToInt()
                alpha = minOf(0.75f, maxOpacity)
                title = "Screen Guard"
            }
        }
    }
}
