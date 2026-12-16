package ohi.andre.consolelauncher.tuils

import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.widget.TextView

/**
 * Status lines are rebuilt every tick, but their text rarely changes. TextView.setText always
 * re-lays out, so a tick that sets identical text re-measures the whole home screen for nothing.
 */
object StyledText {

    /** Sets [text] unless the view already shows the same characters with the same styling. */
    @JvmStatic
    fun setIfChanged(view: TextView, text: CharSequence?) {
        if (!same(view.text, text)) view.text = text
    }

    /** Same characters and same known styling; any span this cannot compare counts as a change. */
    @JvmStatic
    fun same(a: CharSequence?, b: CharSequence?): Boolean {
        if (a === b) return true
        if (a == null || b == null) return a.isNullOrEmpty() && b.isNullOrEmpty()
        if (a.toString() != b.toString()) return false
        val aSpans = (a as? Spanned)?.let { it.getSpans(0, it.length, Any::class.java) }.orEmpty()
        val bSpans = (b as? Spanned)?.let { it.getSpans(0, it.length, Any::class.java) }.orEmpty()
        if (aSpans.size != bSpans.size) return false
        if (aSpans.isEmpty()) return true
        a as Spanned
        b as Spanned
        val unmatched = bSpans.toMutableList()
        for (span in aSpans) {
            val match = unmatched.firstOrNull { other ->
                a.getSpanStart(span) == b.getSpanStart(other) &&
                    a.getSpanEnd(span) == b.getSpanEnd(other) &&
                    sameStyle(span, other)
            } ?: return false
            unmatched.remove(match)
        }
        return true
    }

    private fun sameStyle(a: Any, b: Any): Boolean {
        if (a.javaClass != b.javaClass) return false
        return when (a) {
            is ForegroundColorSpan -> a.foregroundColor == (b as ForegroundColorSpan).foregroundColor
            is BackgroundColorSpan -> a.backgroundColor == (b as BackgroundColorSpan).backgroundColor
            is AbsoluteSizeSpan -> a.size == (b as AbsoluteSizeSpan).size && a.dip == b.dip
            is RelativeSizeSpan -> a.sizeChange == (b as RelativeSizeSpan).sizeChange
            is StyleSpan -> a.style == (b as StyleSpan).style
            is TypefaceSpan -> a.family == (b as TypefaceSpan).family &&
                (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P || a.typeface == b.typeface)
            is UnderlineSpan, is StrikethroughSpan -> true
            else -> false
        }
    }
}
