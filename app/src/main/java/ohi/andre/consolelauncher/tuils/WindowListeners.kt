package ohi.andre.consolelauncher.tuils

import android.view.View
import android.view.ViewTreeObserver

/**
 * Listens to the window's layout or scrolling only while this view is in it. The observer belongs to the window, which
 * outlives a rebuilt home screen: a listener left on it keeps the whole old screen in memory and keeps running.
 */
internal fun View.observeWindow(add: (ViewTreeObserver) -> Unit, remove: (ViewTreeObserver) -> Unit) {
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = add(viewTreeObserver)
        override fun onViewDetachedFromWindow(v: View) = remove(viewTreeObserver)
    })
    if (isAttachedToWindow) add(viewTreeObserver)
}

internal fun View.onWindowLayout(listener: ViewTreeObserver.OnGlobalLayoutListener) =
    observeWindow({ it.addOnGlobalLayoutListener(listener) }, { it.removeOnGlobalLayoutListener(listener) })
