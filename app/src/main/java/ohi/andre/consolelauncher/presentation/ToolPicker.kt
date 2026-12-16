package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle

/**
 * Runs a system picker (open or create a document) for the settings page and hands its answer back. The page is
 * drawn over the launcher, so it has no activity of its own to receive results; this invisible one asks, answers
 * the waiting callback, and closes. One request at a time: a new one replaces any left waiting.
 *
 * A picked document's access ends when the activity that received it finishes, before the page's backup or restore
 * gets to it on its own thread; so that access is kept (persisted), and let go at the next pick.
 */
internal object ToolPicker {
    private var waiting: ((Int, Intent?) -> Unit)? = null
    private var kept: Pair<android.net.Uri, Int>? = null

    /** Opens [request]; [then] gets the result code and data (cancelled when no app can answer). */
    fun pick(act: Activity, request: Intent, then: (resultCode: Int, data: Intent?) -> Unit) {
        kept?.let { (uri, flags) -> runCatching { act.contentResolver.releasePersistableUriPermission(uri, flags) } }
        kept = null
        waiting = then
        HomeEditMode.startTool(act, Intent(act, PickerActivity::class.java).putExtra(PickerActivity.REQUEST, request))
    }

    internal fun answer(resultCode: Int, data: Intent?) {
        val then = waiting ?: return
        waiting = null
        then(resultCode, data)
    }

    class PickerActivity : Activity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            if (savedInstanceState != null) return
            @Suppress("DEPRECATION")
            val request = intent.getParcelableExtra<Intent>(REQUEST)
            if (request == null) { finish(); return }
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(request, 1)
            } catch (e: ActivityNotFoundException) {
                answer(Activity.RESULT_CANCELED, null)
                finish()
            }
        }

        @Deprecated("The platform result API; this activity exists only to receive it.")
        override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
            val uri = data?.data
            val flags = (data?.flags ?: 0) and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if (resultCode == RESULT_OK && uri != null && flags != 0 && (data.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0)
                runCatching { contentResolver.takePersistableUriPermission(uri, flags); kept = uri to flags }
            finish()
            overridePendingTransition(0, 0)
            // After finishing, so the launcher and its page are in front when the answer is shown.
            android.os.Handler(android.os.Looper.getMainLooper()).post { answer(resultCode, data) }
        }

        companion object { const val REQUEST = "request" }
    }
}
