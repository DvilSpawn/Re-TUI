package ohi.andre.consolelauncher.tuils.stuff

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * Locks the screen on double tap the way the power button does, so fingerprint and face unlock still work after it.
 * Device admin's lockNow() asks for the PIN instead. It listens to no events and cannot read the screen.
 */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { connected = this }
    override fun onUnbind(intent: Intent?): Boolean { connected = null; return super.onUnbind(intent) }
    override fun onDestroy() { connected = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        @Volatile private var connected: LockService? = null

        /** Whether this Android version can lock this way (9 and later). */
        val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        /** Locks the screen; false when the service is not on or not running (some phones stop it), so the caller falls back. */
        fun lock(): Boolean = supported && connected?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) == true
    }
}
