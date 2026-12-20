package io.github.nocasetoobig.screenguard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

internal enum class ListenerState {
    NEEDS_ACCESS, CONNECTING, READY, ACTIVE, ERROR;

    companion object {
        fun from(granted: Boolean, connected: Boolean, active: Boolean, error: String?) = when {
            !granted -> NEEDS_ACCESS
            error != null -> ERROR
            !connected -> CONNECTING
            active -> ACTIVE
            else -> READY
        }
    }
}

internal class HomeView(
    context: Context,
    private val info: () -> Unit,
    private val notifications: () -> Unit,
    private val overlays: () -> Unit,
    private val runCheck: () -> Unit,
    private val export: (File) -> Unit,
    private val delete: (List<File>) -> Unit
) : ScrollView(context) {
    private val ink = 0xff152338.toInt()
    private val muted = 0xff53657b.toInt()
    private val blue = 0xff145ac6.toInt()
    private val pale = 0xffe6efff.toInt()
    private val green = 0xff076542.toInt()
    private val mint = 0xffddf6e9.toInt()
    private val amber = 0xff8a4800.toInt()
    private val sand = 0xffffeecf.toInt()
    private val red = 0xffa52a30.toInt()
    private val grey = 0xffedf1f6.toInt()
    private val narrow = resources.configuration.let { it.screenWidthDp / it.fontScale < 346 }
    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun View.tap(radius: Int = 16, block: () -> Unit) {
        isFocusable = true
        setOnClickListener { block() }
        foreground = RippleDrawable(ColorStateList.valueOf(0x241365c3), null, round(Color.WHITE, radius))
        minimumHeight = dp(48)
    }
    private fun View.padding(h: Int, v: Int) = setPadding(dp(h), dp(v), dp(h), dp(v))
    private fun LinearLayout.attach(child: View, width: Int = -1, height: Int = -2,
                                    weight: Float = 0f, top: Int = 0, start: Int = 0) {
        addView(child, LinearLayout.LayoutParams(width, height, weight).apply {
            topMargin = dp(top)
            marginStart = dp(start)
        })
    }
    private fun LinearLayout.stack(horizontal: Boolean = false, weight: Float = 0f,
                                   top: Int = 0, start: Int = 0) =
        LinearLayout(context).also {
            it.orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            it.gravity = Gravity.CENTER_VERTICAL
            attach(it, if (weight == 0f) -1 else 0, weight = weight, top = top, start = start)
        }
    private fun LinearLayout.textLine(value: String, size: Int, color: Int = ink, bold: Boolean = false,
                                      top: Int = 0, weight: Float = 0f) =
        TextView(context).also {
            it.text = value
            it.textSize = size.toFloat()
            it.setTextColor(color)
            it.includeFontPadding = false
            it.setLineSpacing(dp(2).toFloat(), 1f)
            if (bold) it.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            attach(it, if (weight > 0) 0 else -2, weight = weight, top = top)
        }
    private fun LinearLayout.glyph(icon: Int, size: Int, color: Int, padding: Int = 0,
                                    start: Int = 0) = ImageView(context).also {
        it.setImageResource(icon)
        it.setColorFilter(color)
        it.padding(padding, padding)
        attach(it, dp(size), dp(size), start = start)
    }
    private fun TextView.mark(icon: Int, tint: Int, size: Int) {
        val d = if (icon == 0) null else context.getDrawable(icon)?.mutate()?.apply {
            setBounds(0, 0, dp(size), dp(size))
            setTint(tint)
        }
        setCompoundDrawablesRelative(d, null, null, null)
        compoundDrawablePadding = dp(5)
    }
    private fun LinearLayout.rule(start: Int) {
        val line = View(context)
        line.setBackgroundColor(0xffe7ecf3.toInt())
        attach(line, height = dp(1), start = start)
    }
    private fun LinearLayout.card() = stack(top = 10).apply { background = round(Color.WHITE, 20) }
    private fun LinearLayout.heading(title: String) = textLine(title, 18, ink, true, top = 21).apply {
        isAccessibilityHeading = true
    }

    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        padding(if (narrow) 14 else 20, 20)
    }
    private val banner: LinearLayout
    private val signal: ImageView
    private val title: TextView
    private val detail: TextView
    private val access: TextView
    private val overlay: TextView
    private val summary: TextView
    private val reading: TextView
    private val checkButton: LinearLayout
    private val check: TextView
    private val reportList: LinearLayout
    private val reportCount: TextView

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(column, LayoutParams(-1, -2))
        with(column.stack(horizontal = true)) {
            attach(ImageView(context).apply { setImageResource(R.drawable.voice_guard) }, dp(48), dp(48))
            with(stack(weight = 1f, start = 10)) {
                textLine("Screen Guard", 25, ink, true)
                textLine("Google Voice diagnostics", 14, muted, top = 2)
            }
            glyph(R.drawable.ic_info, 48, muted, 12).apply {
                contentDescription = context.getString(R.string.about)
                tap(24, info)
            }
        }
        banner = column.stack(horizontal = true, top = 20).apply { padding(16, 16) }
        signal = banner.glyph(R.drawable.ic_tick, 42, green, 9)
        val stateText = banner.stack(weight = 1f, start = 13)
        title = stateText.textLine("", 19, ink, true)
        title.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        detail = stateText.textLine("", 14, top = 3)
        column.heading("Permissions")
        val permissions = column.card()
        access = permissions.permission(R.drawable.ic_bell, R.string.access, "Required", notifications)
        permissions.rule(62)
        overlay = permissions.permission(R.drawable.ic_guard, R.string.overlay, "Optional", overlays)
        with(column.card().apply { padding(16, 15) }) {
            val row = stack(horizontal = true)
            row.glyph(R.drawable.ic_signal, 22, blue)
            val heading = row.textLine("Sensor check", 18, ink, true, weight = 1f)
            heading.setPadding(dp(9), 0, 0, 0)
            heading.isAccessibilityHeading = true
            summary = row.textLine("15 s", 13, muted, true)
            reading = textLine(context.getString(R.string.check_tip), 14, muted, top = 9)
            checkButton = stack(horizontal = true, top = 14).apply {
                gravity = Gravity.CENTER
                padding(14, 11)
                tap(24, runCheck)
            }
            check = checkButton.textLine("", 16, Color.WHITE, true)
        }
        val reportHeader = column.stack(horizontal = true, top = 21)
        reportHeader.textLine("Reports", 18, ink, true, weight = 1f).isAccessibilityHeading = true
        reportCount = reportHeader.textLine("", 13, muted)
        reportList = column.card()
    }

    private fun LinearLayout.permission(icon: Int, name: Int, subtitle: String, click: () -> Unit): TextView {
        val row = stack(horizontal = true).apply {
            padding(15, 15)
            tap(18, click)
        }
        row.glyph(icon, 36, blue, 7).background = round(pale, 12)
        val copy = row.stack(weight = 1f, start = 11)
        copy.textLine(context.getString(name), 16, ink, true)
        copy.textLine(subtitle, 13, muted, top = 3)
        val chip = (if (narrow) copy else row).textLine("", 13, muted, true, top = if (narrow) 6 else 0)
        chip.padding(9, 5)
        row.glyph(R.drawable.ic_chevron, 18, muted, start = 6)
        return chip
    }

    private fun TextView.permissionStatus(allowed: Boolean, required: Boolean) {
        val fg = if (allowed) green else if (required) amber else muted
        background = round(if (allowed) mint else if (required) sand else grey, 18)
        setTextColor(fg)
        text = when {
            allowed -> "Allowed"
            required -> "Needed"
            else -> "Off"
        }
        mark(if (allowed) R.drawable.ic_tick else if (required) R.drawable.ic_alert else 0, fg, 15)
    }

    fun status(granted: Boolean, connected: Boolean, recording: Boolean, shield: Boolean, error: String?) {
        access.permissionStatus(granted, true)
        overlay.permissionStatus(shield, false)
        val state = ListenerState.from(granted, connected, recording, error)
        banner.setOnClickListener(null)
        banner.foreground = null
        banner.isClickable = false
        banner.isFocusable = false
        when (state) {
            ListenerState.NEEDS_ACCESS -> {
                bannerState("Setup required", "Allow notification access to detect calls automatically.",
                    R.drawable.ic_alert, amber, sand)
                banner.tap(20, notifications)
            }
            ListenerState.CONNECTING -> bannerState("Connecting", "Access granted. Waiting for the Android listener.",
                R.drawable.ic_clock, blue, pale)
            ListenerState.READY -> bannerState("Ready for calls", "Listener connected · Sensors idle",
                R.drawable.ic_tick, green, mint)
            ListenerState.ACTIVE -> bannerState("Call detected", "Saving sensor data on this device.",
                R.drawable.ic_signal, blue, pale)
            ListenerState.ERROR -> bannerState("Recording interrupted", error.orEmpty(),
                R.drawable.ic_alert, red, 0xffffe6e5.toInt())
        }
    }

    private fun bannerState(name: String, message: String, icon: Int, tint: Int, fill: Int) {
        banner.background = round(fill, 20)
        signal.setImageResource(icon)
        signal.setColorFilter(Color.WHITE)
        signal.background = round(tint, 24)
        title.text = name
        title.setTextColor(tint)
        detail.text = message
        detail.setTextColor(tint)
    }

    fun checkState(running: Boolean, onCall: Boolean, message: String) {
        if (running) {
            banner.setOnClickListener(null)
            banner.isClickable = false
            banner.isFocusable = false
            banner.foreground = null
            bannerState("Checking sensors", "Switch the screen off and back on.",
                R.drawable.ic_signal, blue, pale)
        }
        checkButton.isEnabled = !onCall
        check.isEnabled = !onCall
        val fg = if (running) blue else if (onCall) muted else Color.WHITE
        checkButton.background = round(if (running) pale else if (onCall) grey else blue, 24)
        check.setTextColor(fg)
        check.text = when {
            onCall -> "Call in progress"
            running -> context.getString(R.string.stop_check)
            else -> context.getString(R.string.start_check)
        }
        check.mark(if (onCall) 0 else if (running) R.drawable.ic_stop else R.drawable.ic_play, fg, 19)
        reading.text = if (onCall) "The listener is recording this call. You can run a check when it ends." else message
        if (!running) summary.text = "15 s"
    }

    fun seconds(left: Int) { summary.text = context.getString(R.string.seconds, left) }
    fun proximity(message: String) { reading.text = message }

    fun reports(files: List<File>) = with(reportList) {
        removeAllViews()
        reportCount.text = if (files.isEmpty()) "" else "${files.size} of ${Reports.KEEP} saved"
        if (files.isEmpty()) {
            val row = stack(horizontal = true).apply { padding(16, 18) }
            row.glyph(R.drawable.ic_paper, 24, muted)
            with(row.stack(weight = 1f, start = 12)) {
                textLine(context.getString(R.string.empty), 15, ink, true)
                textLine(context.getString(R.string.empty_hint), 13, muted, top = 3)
            }
        } else {
            files.forEachIndexed { index, file ->
                if (index > 0) rule(16)
                val row = stack(horizontal = true).apply { padding(15, 13) }
                val voice = file.name.startsWith("voice-")
                val kind = if (voice) "Google Voice" else "Sensor check"
                val time = file.nameWithoutExtension.substringAfter('-').toLongOrNull() ?: file.lastModified()
                val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))
                val result = Reports.outcome(file)
                val warning = result != "Sensor data saved" && !(result.startsWith("Sleep →") && "No " !in result)
                val text = row.stack(weight = 1f)
                text.textLine(kind, 16, ink, true).mark(if (voice) R.drawable.ic_phone else R.drawable.ic_signal, blue, 18)
                text.textLine(date, 13, muted, top = 4)
                text.textLine(result, 13, if (warning) amber else green, top = 5)
                row.glyph(R.drawable.ic_download, 48, blue, 13, start = 5).apply {
                    background = round(pale, 24)
                    contentDescription = context.getString(R.string.export) + " · $kind · $date"
                    tap(24) { export(file) }
                }
            }
            rule(0)
            textLine(context.getString(R.string.delete_reports), 14, red, true).apply {
                layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
                gravity = Gravity.CENTER
                tap { delete(files) }
            }
        }
    }
}
