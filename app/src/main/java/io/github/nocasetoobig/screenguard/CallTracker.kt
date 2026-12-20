package io.github.nocasetoobig.screenguard

// Only opaque notification keys live here. They are never written to reports.
internal class CallTracker {
    private val keys = mutableSetOf<String>()
    private var timedOut = false
    val active get() = keys.isNotEmpty() && !timedOut

    fun update(key: String, matches: Boolean) {
        if (matches) keys.add(key) else keys.remove(key)
        if (keys.isEmpty()) timedOut = false
    }

    fun expire() { timedOut = true }

    fun clear() {
        keys.clear()
        timedOut = false
    }

    companion object {
        const val VOICE = "com.google.android.apps.googlevoice"

        fun matches(
            packageName: String, ongoingStyle: Boolean, otherStyle: Boolean,
            callCategory: Boolean, ongoing: Boolean, legacyVoip: Boolean
        ): Boolean {
            if (packageName != VOICE || otherStyle) return false
            return ongoingStyle || (ongoing && (callCategory || legacyVoip))
        }
    }
}
