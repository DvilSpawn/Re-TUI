package ohi.andre.consolelauncher.notes

import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.widget.TextView

/** Consume a file-link tap before TextView can also dispatch its background click. */
object NotesPaneLinks {
    fun bind(view: TextView) {
        view.setOnClickListener { LauncherNotes.open(it.context) }
        // Holding the pane opens the list to edit, pin or hide a line; the lift after it must not also tick one.
        var held = false
        view.setOnLongClickListener { held = true; LauncherNotes.open(it.context); true }
        var downX = 0f
        var downY = 0f
        var dragged = false
        val slop = android.view.ViewConfiguration.get(view.context).scaledTouchSlop
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; dragged = false; held = false }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) dragged = true
            }
            if (event.actionMasked != MotionEvent.ACTION_UP) return@setOnTouchListener false
            // The lift is settled here: the text's own handling ticks the last link for a tap anywhere below it. The
            // cancel ends its wait for a hold.
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            view.onTouchEvent(cancel)
            cancel.recycle()
            if (!dragged && !held) { val link = linkAt(view, event.x, event.y); if (link != null) link.onClick(view) else view.performClick() }
            true
        }
    }

    private fun linkAt(view: TextView, touchX: Float, touchY: Float): ClickableSpan? {
        val layout = view.layout ?: return null
        val text = view.text as? Spanned ?: return null
        val x = touchX - view.totalPaddingLeft + view.scrollX
        val y = touchY - view.totalPaddingTop + view.scrollY
        val line = layout.getLineForVertical(y.toInt())
        if (y < 0 || y >= layout.height || x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null
        val offset = layout.getOffsetForHorizontal(line, x)
        return text.getSpans(offset, offset, ClickableSpan::class.java).firstOrNull()
    }
}
