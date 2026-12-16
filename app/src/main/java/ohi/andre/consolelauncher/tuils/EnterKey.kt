package ohi.andre.consolelauncher.tuils

import android.view.KeyEvent
import android.widget.TextView

/**
 * Runs [submit] once for Enter, whichever way it comes: the on-screen keyboard's action key, or a plain key press. The
 * press has to be accepted for its release to be sent at all, so it is taken here and the release does the work.
 */
fun TextView.onEnter(submit: () -> Unit) = setOnEditorActionListener { _, _, event ->
    val key = event?.keyCode == KeyEvent.KEYCODE_ENTER || event?.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
    if (!key || event.action == KeyEvent.ACTION_UP) submit()
    true
}
