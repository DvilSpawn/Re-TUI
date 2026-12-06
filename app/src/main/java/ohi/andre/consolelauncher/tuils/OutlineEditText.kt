package ohi.andre.consolelauncher.tuils

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText
import android.os.SystemClock
import java.util.Collections
import java.util.WeakHashMap

/** The idle cursor blinks for a while after the last interaction, then hides so an untouched home stops redrawing. */
internal fun idleCursorKeepsBlinking(lastWakeMs: Long, nowMs: Long, idleLimitMs: Long = OutlineEditText.IDLE_CURSOR_LIMIT_MS): Boolean =
    nowMs - lastWakeMs < idleLimitMs

class OutlineEditText : AppCompatEditText {
    /**
     * The command line and search bars are never forms. importantForAutofill="no" alone isn't enough: newer Android can
     * still ask the autofill service about "unimportant" fields, which put phone-number popups over the output.
     */
    override fun getAutofillType(): Int = android.view.View.AUTOFILL_TYPE_NONE

    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var idleCursorVisible = false
    private var idleCursorDrawn = true
    private var idleCursorColor = 0xffffffff.toInt()
    private var idleCursorWokeAt = SystemClock.uptimeMillis()
    private val idleCursorBlink = object : Runnable {
        override fun run() {
            if (!idleCursorVisible || !isAttachedToWindow) return
            if (!idleCursorKeepsBlinking(idleCursorWokeAt, SystemClock.uptimeMillis())) {
                // Left alone long enough: hide the cursor and stop the loop until something wakes it.
                if (idleCursorDrawn) { idleCursorDrawn = false; invalidate() }
                return
            }
            idleCursorDrawn = !idleCursorDrawn
            invalidate()
            postDelayed(this, IDLE_CURSOR_BLINK_MS)
        }
    }

    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    override fun draw(canvas: Canvas) {
        val drawTimes = OutlineTextView.drawPasses(tag)

        for (c in 0 until drawTimes) {
            super.draw(canvas)
        }
        drawIdleCursor(canvas)
    }

    fun setIdleCursorVisible(visible: Boolean) {
        if (idleCursorVisible == visible) {
            return
        }
        idleCursorVisible = visible
        restartIdleCursor()
    }

    /** Shows the idle cursor and blinks it again for another full idle period. */
    fun wakeIdleCursor() {
        if (idleCursorVisible) restartIdleCursor()
    }

    private fun restartIdleCursor() {
        idleCursorWokeAt = SystemClock.uptimeMillis()
        idleCursorDrawn = true
        removeCallbacks(idleCursorBlink)
        if (idleCursorVisible && isAttachedToWindow) {
            postDelayed(idleCursorBlink, IDLE_CURSOR_BLINK_MS)
        }
        invalidate()
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        // Called from the superclass constructor, before this class's fields exist.
        @Suppress("SENSELESS_COMPARISON")
        if (idleCursorBlink != null) wakeIdleCursor()
    }

    fun setIdleCursorColor(color: Int) {
        if (idleCursorColor == color) {
            return
        }
        idleCursorColor = color
        invalidate()
    }

    private fun drawIdleCursor(canvas: Canvas) {
        if (!idleCursorVisible || !idleCursorDrawn || isCursorVisible) {
            return
        }

        IdleCursorPresentation.draw(canvas,this,idleCursorColor,cursorPaint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached.add(this)
        wakeIdleCursor()
    }

    override fun onDetachedFromWindow() {
        attached.remove(this)
        removeCallbacks(idleCursorBlink)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val IDLE_CURSOR_BLINK_MS = 500L
        internal const val IDLE_CURSOR_LIMIT_MS = 30_000L
        private val attached: MutableSet<OutlineEditText> = Collections.newSetFromMap(WeakHashMap())

        /** Any touch or key on the launcher brings back every idle cursor on screen. Main thread only. */
        @JvmStatic
        fun wakeIdleCursors() {
            for (input in attached.toList()) input.wakeIdleCursor()
        }
    }
}
