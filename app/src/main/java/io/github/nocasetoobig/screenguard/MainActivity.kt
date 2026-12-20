package io.github.nocasetoobig.screenguard

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowInsets
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val folder by lazy { File(noBackupFilesDir, "reports") }
    private val listener by lazy { ComponentName(this, VoiceListener::class.java) }
    private var check: Recorder? = null
    private var pending: String? = null
    private var deadline = 0L
    private lateinit var home: HomeView
    private lateinit var reading: String
    private val tick = object : Runnable {
        override fun run() {
            if (check == null) return
            val left = deadline - SystemClock.elapsedRealtime()
            if (left <= 0) {
                stopCheck()
                return
            }
            home.seconds(((left + 999) / 1000).toInt())
            main.postDelayed(this, minOf(1000L, left))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pending = savedInstanceState?.getString("pending")
        reading = getString(R.string.check_tip)
        home = HomeView(this, info = {
            AlertDialog.Builder(this).setTitle(R.string.about).setMessage(R.string.privacy)
                .setPositiveButton(android.R.string.ok, null).show()
        }, notifications = ::notificationSettings, overlays = {
            openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }, runCheck = {
            if (check == null) startCheck() else stopCheck()
        }, export = ::export, delete = ::confirmDelete)
        if (Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                window.setDecorFitsSystemWindows(false)
            }
            home.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(home)
    }

    private fun granted() = getSystemService(NotificationManager::class.java)!!
        .isNotificationListenerAccessGranted(listener)

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            message("This setting is unavailable on this device.")
        }
    }

    private fun notificationSettings() {
        fun showSettings() {
            if (Build.VERSION.SDK_INT >= 30) {
                val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString())
                try {
                    startActivity(detail)
                    return
                } catch (_: ActivityNotFoundException) {
                    // Some devices provide only the list of notification listeners.
                }
            }
            openSettings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        if (granted()) return showSettings()
        AlertDialog.Builder(this).setTitle(R.string.access)
            .setMessage("Android allows access to notifications from all apps. Screen Guard checks only Google Voice for calls. It never saves notification text, names or phone numbers.")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Open settings") { _, _ -> showSettings() }.show()
    }

    override fun onResume() {
        super.onResume()
        Status.changed = ::refresh
        main.removeCallbacks(tick)
        tick.run()
        refresh()
    }

    override fun onPause() {
        Status.changed = null
        super.onPause()
    }

    // Turning off the screen can stop the activity during a manual check.
    override fun onDestroy() {
        stopCheck(update = false)
        super.onDestroy()
    }

    private fun startCheck() {
        if (Status.capturing) return
        Status.error = null
        reading = getString(R.string.waiting)
        check = Recorder(this, "check") { near ->
            if (check != null) {
                reading = if (near) "Near  ·  Uncover the sensor" else "Far  ·  Cover the sensor"
                home.proximity(reading)
            }
        }.also { it.start() }
        deadline = SystemClock.elapsedRealtime() + 15_000
        refresh()
        tick.run()
    }

    private fun stopCheck(update: Boolean = true) {
        val session = check ?: return
        main.removeCallbacks(tick)
        check = null
        session.stop("check")
        reading = getString(R.string.ended)
        if (update) refresh()
    }

    private fun refresh() {
        if (Status.capturing || Status.error != null) stopCheck(update = false)
        home.status(granted(), Status.connected, Status.capturing, Settings.canDrawOverlays(this), Status.error)
        home.checkState(check != null, Status.capturing, Status.error ?: reading)
        home.reports(Reports.files(folder).filterNot { it.name in Status.writing })
    }

    private fun confirmDelete(files: List<File>) {
        AlertDialog.Builder(this)
            .setMessage("Delete these reports from Screen Guard? Exported copies will remain.")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Delete") { _, _ ->
                if (files.map { it.delete() }.any { !it }) message("Some files could not be deleted.")
                refresh()
            }.show()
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
