package ohi.andre.consolelauncher.managers.modes

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import ohi.andre.consolelauncher.R
import kotlin.math.hypot

/**
 * A double tap on a mode's home surface runs what one on the classic home does (the double-tap command, the lock),
 * when either is set. Only taps that land on no control count; controls keep their own taps.
 */
class HomeDoubleTap(val wanted: () -> Boolean, private val run: () -> Unit) {
    private var rule: Rule? = null

    fun fire() = run()

    /** Called with every touch the home's root sees, before its children; it only watches, never takes the touch. */
    fun watch(root: ViewGroup, e: MotionEvent) {
        if (!wanted()) { rule = null; return }
        val rule = rule ?: ViewConfiguration.get(root.context).let {
            Rule(ViewConfiguration.getDoubleTapTimeout().toLong(), ViewConfiguration.getLongPressTimeout().toLong(),
                it.scaledTouchSlop.toFloat(), it.scaledDoubleTapSlop.toFloat())
        }.also { rule = it }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> rule.down(e.x, e.y, e.eventTime, !controlAt(root, e.x, e.y))
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> rule.cancel()
            MotionEvent.ACTION_UP -> if (rule.up(e.x, e.y, e.eventTime)) fire()
        }
    }

    /** Two quick taps close together, both on free surface; a drag, a hold or a tap on a control breaks the pair. */
    internal class Rule(private val timeout: Long, private val holdAfter: Long, private val touchSlop: Float, private val pairSlop: Float) {
        private var downX = 0f
        private var downY = 0f
        private var downAt = 0L
        private var free = false
        private var pending = false
        private var lastX = 0f
        private var lastY = 0f
        private var lastUpAt = 0L
        private var last = false

        fun down(x: Float, y: Float, at: Long, free: Boolean) {
            downX = x; downY = y; downAt = at; this.free = free; pending = true
        }

        fun cancel() { pending = false; last = false }

        /** True when this lift completes a double tap. */
        fun up(x: Float, y: Float, at: Long): Boolean {
            if (!pending) return false
            pending = false
            val tap = free && hypot(x - downX, y - downY) <= touchSlop && at - downAt < holdAfter
            if (!tap) { last = false; return false }
            if (last && downAt - lastUpAt <= timeout && hypot(downX - lastX, downY - lastY) <= pairSlop) {
                last = false
                return true
            }
            last = true; lastX = x; lastY = y; lastUpAt = at
            return false
        }
    }

    companion object {
        /** Marks a view that takes taps through its own touch handling, so a double tap on it is not the home's. */
        fun markControl(view: View) = view.setTag(R.id.home_double_tap_control, true)

        private fun isControl(v: View) = v.isClickable || v.isLongClickable || v is EditText || v.getTag(R.id.home_double_tap_control) == true

        /** Whether the point (in [root]'s coordinates) is on a control: any visible view under it, below the root. */
        fun controlAt(root: ViewGroup, x: Float, y: Float): Boolean {
            for (i in root.childCount - 1 downTo 0) {
                val child = root.getChildAt(i)
                if (child.visibility != View.VISIBLE) continue
                val cx = x + root.scrollX - child.left - child.translationX
                val cy = y + root.scrollY - child.top - child.translationY
                if (cx < 0 || cy < 0 || cx >= child.width || cy >= child.height) continue
                if (isControl(child)) return true
                if (child is ViewGroup && controlAt(child, cx, cy)) return true
            }
            return false
        }
    }
}
