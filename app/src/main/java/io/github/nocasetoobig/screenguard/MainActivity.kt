package io.github.nocasetoobig.screenguard

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.net.Uri
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val folder by lazy { File(noBackupFilesDir, "reports") }
    private var check: Recorder? = null
    private var pending: String? = null
    private val finishCheck = Runnable { stopCheck() }
    private lateinit var status: TextView
    private lateinit var access: Button
    private lateinit var reading: TextView
    private lateinit var test: Button
    private lateinit var overlayButton: Button
    private lateinit var reports: LinearLayout
    private val ink = Color.rgb(19, 40, 54)
    private val green = Color.rgb(0, 99, 88)
    private val muted = Color.rgb(68, 87, 100)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun LinearLayout.panel(): LinearLayout = LinearLayout(this@MainActivity).also {
        it.orientation = LinearLayout.VERTICAL
        it.setPadding(dp(18), dp(14), dp(18), dp(14))
        it.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(18).toFloat()
        }
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
    }

    private fun LinearLayout.label(
        value: String, size: Int = 15, color: Int = muted, bold: Boolean = false
    ) = TextView(this@MainActivity).also {
        it.text = value
        it.textSize = size.toFloat()
        it.setTextColor(color)
        it.setPadding(0, dp(4), 0, dp(4))
        if (bold) it.setTypeface(null, Typeface.BOLD)
        addView(it)
    }

    private fun LinearLayout.action(value: String, click: () -> Unit) =
        Button(this@MainActivity).also {
            it.text = value
            it.isAllCaps = false
            it.setTextColor(Color.WHITE)
            it.backgroundTintList = android.content.res.ColorStateList.valueOf(green)
            it.setOnClickListener { click() }
            addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pending = savedInstanceState?.getString("pending")
        val scroll = ScrollView(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        scroll.addView(column)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            if (android.os.Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                window.setDecorFitsSystemWindows(false)
            }
            scroll.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        with(column) {
            label("Screen Guard", 30, ink, true).apply {
                val logo = getDrawable(R.drawable.voice_guard)!!
                logo.setBounds(0, 0, dp(45), dp(45))
                setCompoundDrawablesRelative(logo, null, null, null)
                compoundDrawablePadding = dp(8)
            }
            label("Google Voice diagnostics  ·  0.1.1", 16, green)
            with(panel()) {
                status = label("", 21, ink, true)
                label("Android grants broad notification access. Screen Guard checks Google Voice call indicators and saves only device readings and timing. It does not block touches.")
                access = action("Notification access") {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            }
            with(panel()) {
                label("Floating shield", 19, ink, true)
                label("Optional. Appears over apps during a call or sensor check. Blue means waiting, green means proximity data received, and orange means no reading after 5 seconds.")
                overlayButton = action("Allow floating shield") {
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    } catch (_: ActivityNotFoundException) {
                        message("This device does not offer a display over other apps setting.")
                    }
                }
            }
            with(panel()) {
                label("Sensor check", 19, ink, true)
                reading = label("Cover and uncover the top of the phone during a 15-second check. Stay on this screen.")
                test = action(getString(R.string.start_check)) {
                    if (check == null) startCheck() else stopCheck()
                }
            }
            reports = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(reports)
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        Status.changed = ::refresh
        refresh()
    }

    override fun onPause() {
        Status.changed = null
        super.onPause()
    }

    override fun onStop() {
        stopCheck()
        super.onStop()
    }

    private fun startCheck() {
        if (Status.capturing) return
        Status.error = null
        reading.text = getString(R.string.waiting)
        test.text = getString(R.string.stop_check)
        check = Recorder(this, "check") { near ->
            if (check != null) reading.text = if (near) "Near  ·  Uncover the sensor" else "Far  ·  Cover the sensor"
        }.also { it.start() }
        main.postDelayed(finishCheck, 15_000)
    }

    private fun stopCheck() {
        val session = check ?: return
        main.removeCallbacks(finishCheck)
        check = null
        session.stop("check")
        test.text = getString(R.string.start_check)
        reading.text = getString(R.string.ended)
    }

    private fun refresh() {
        val granted = getSystemService(NotificationManager::class.java)!!
            .isNotificationListenerAccessGranted(ComponentName(this, VoiceListener::class.java))
        if (Status.capturing) stopCheck()
        test.isEnabled = !Status.capturing
        status.text = Status.error ?: when {
            !granted -> "Allow notification access"
            !Status.connected -> "Waiting for Android to connect"
            Status.capturing -> "Recording call diagnostics"
            else -> "Ready for a Google Voice call"
        }
        overlayButton.text = if (Settings.canDrawOverlays(this)) {
            getString(R.string.overlay_on)
        } else getString(R.string.overlay_off)
        access.text = if (granted) "Manage notification access" else "Open notification settings"
        val files = Reports.files(folder).filterNot { it.name in Status.writing }
        with(reports) {
            removeAllViews()
            with(panel()) {
                label("Reports", 19, ink, true)
                label(if (files.isEmpty()) "No saved reports yet." else "The eight most recent reports stay on this phone. Exports include timing and motion data.")
                files.forEach { file ->
                    val kind = if (file.name.startsWith("voice-")) "Google Voice" else "Sensor check"
                    val date = file.nameWithoutExtension.substringAfter('-').toLongOrNull() ?: file.lastModified()
                    val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    label(kind, 16, ink, true)
                    label(time.format(Date(date)) + "  ·  " + (file.length() + 1023) / 1024 + " KB")
                    label(Reports.outcome(file), 14, green)
                    action("Export CSV") { export(file) }
                }
                if (files.isNotEmpty()) action("Delete saved reports") {
                    AlertDialog.Builder(this@MainActivity)
                        .setMessage("Delete these reports from Screen Guard? Exported copies will remain.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            if (files.map { it.delete() }.any { !it }) message("Some files could not be deleted.")
                            refresh()
                        }.show()
                }
            }
        }
    }

    private fun export(file: File) {
        pending = file.name
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(Intent.EXTRA_TITLE, file.name)
        }, 1)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending", pending)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Using the platform document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1) return
        val file = Reports.files(folder).find { it.name == pending } ?: return
        pending = null
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Thread {
            val result = runCatching {
                checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                }
            }
            main.post { message(if (result.isSuccess) "Report exported" else "Could not export report") }
        }.start()
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
