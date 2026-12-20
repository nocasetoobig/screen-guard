package io.github.nocasetoobig.screenguard

import android.app.Notification
import android.content.ComponentName
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class VoiceListener : NotificationListenerService() {
    private val tracker = CallTracker()
    private val main = Handler(Looper.getMainLooper())
    private var recorder: Recorder? = null
    private val end = Runnable { stop("notification_removed") }
    private val limit = Runnable {
        tracker.expire()
        stop("time_limit")
    }

    override fun onListenerConnected() {
        Status.connected = true
        tracker.clear()
        activeNotifications?.forEach { sbn ->
            if (sbn.packageName == CallTracker.VOICE) update(sbn)
        }
        reconcile()
        Status.changed?.invoke()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!Status.connected || sbn.packageName != CallTracker.VOICE) return
        update(sbn)
        reconcile()
    }

    private fun update(sbn: StatusBarNotification) {
        val n = sbn.notification
        val style = if (Build.VERSION.SDK_INT >= 34) {
            n.extras?.getInt(Notification.EXTRA_CALL_TYPE, 0) ?: 0
        } else 0
        val ongoingStyle = Build.VERSION.SDK_INT >= 34 &&
            style == Notification.CallStyle.CALL_TYPE_ONGOING
        // Use a narrow fallback when a client omits the call category.
        val legacyVoip = (n.category == null || n.category == Notification.CATEGORY_SERVICE) &&
            sbn.isOngoing && !n.actions.isNullOrEmpty() &&
            getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_IN_COMMUNICATION
        val matches = CallTracker.matches(
            sbn.packageName, ongoingStyle, style != 0 && !ongoingStyle,
            n.category == Notification.CATEGORY_CALL, sbn.isOngoing, legacyVoip
        )
        tracker.update(sbn.key, matches)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (!Status.connected || sbn.packageName != CallTracker.VOICE) return
        tracker.update(sbn.key, false)
        reconcile()
    }

    private fun reconcile() {
        if (!tracker.active) {
            // Voice can replace a notification as a call connects. Don't split its report.
            if (recorder != null && !main.hasCallbacks(end)) main.postDelayed(end, 1500)
            return
        }
        main.removeCallbacks(end)
        if (recorder != null) return
        Status.error = null
        recorder = Recorder(this, "voice").also { it.start() }
        main.postDelayed(limit, 3 * 60 * 60 * 1000L)
        Status.capturing = true
        Status.changed?.invoke()
    }

    private fun stop(reason: String) {
        main.removeCallbacks(end)
        main.removeCallbacks(limit)
        recorder?.stop(reason)
        recorder = null
        Status.capturing = false
        Status.changed?.invoke()
    }

    override fun onListenerDisconnected() {
        disconnect()
        requestRebind(ComponentName(this, VoiceListener::class.java))
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        Status.connected = false
        tracker.clear()
        stop("listener_disconnected")
    }
}
