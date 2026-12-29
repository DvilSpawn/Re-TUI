package ohi.andre.consolelauncher.mono

import android.app.ActivityManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.reader.ReaderLibraryActivity
import ohi.andre.consolelauncher.managers.reader.ReaderActivity
import ohi.andre.consolelauncher.managers.reader.Books
import ohi.andre.consolelauncher.managers.media.Channels
import ohi.andre.consolelauncher.managers.media.MediaLibrary
import ohi.andre.consolelauncher.managers.media.VideoMath
import ohi.andre.consolelauncher.managers.media.VideoActivity
import ohi.andre.consolelauncher.managers.media.VideoPlayerActivity
import ohi.andre.consolelauncher.managers.mediaplayer.MediaPlayerActivity
import ohi.andre.consolelauncher.managers.modules.UpcomingEventsManager
import ohi.andre.consolelauncher.managers.modules.home.MusicModule
import ohi.andre.consolelauncher.managers.music.ExternalMusicControl
import ohi.andre.consolelauncher.managers.music.MusicService
import ohi.andre.consolelauncher.notes.QuickNoteStore
import ohi.andre.consolelauncher.notes.ordered
import ohi.andre.consolelauncher.tuils.LauncherFontScale
import ohi.andre.consolelauncher.managers.settings.AppearanceSettings
import ohi.andre.consolelauncher.managers.settings.MusicSettings
import ohi.andre.consolelauncher.tuils.frame.TerminalBorderDrawable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Everything a mono panel may draw with: one ink, the paper under it and the ink dimmed, in the mono face. A
 * panel gets nothing else, so whatever is placed on the mono home is mono by construction.
 */
class MonoKit(
    val context: Context, val ink: Int, val paper: Int, val face: Typeface,
    /** Another home's look for these panels. Mono leaves it unset and draws its own. */
    private val chrome: Chrome? = null,
    /**
     * One size for all running text, as a terminal has (before the font offset); null keeps Mono's sizes. Display text
     * bigger than [BASE_SP] (the clock's digits) keeps its own size.
     */
    private val textSp: Float? = null
) {
    /**
     * How another home dresses the panels: no frame or fill of their own, titles in its [pill] style, and boxes
     * inside a panel (buttons, badges) with its [border], given their fill.
     */
    class Chrome(val border: (fill: Int) -> android.graphics.drawable.Drawable, val pill: (TextView) -> Unit)

    /** What a panel's own ground is: the paper in Mono; clear under another home's chrome, so the home shows through. */
    val ground: Int = if (chrome != null) android.graphics.Color.TRANSPARENT else paper
    /** Dressed by another home (Terminal) rather than drawing Mono's own frames and paper. */
    val hosted: Boolean get() = chrome != null
    val dim: Int = ColorUtils.blendARGB(paper, ink, if (chrome == null) 0.72f else 0.55f)
    /** The empty cells of a meter: ink barely there. */
    val faint: Int = ColorUtils.blendARGB(paper, ink, 0.2f)
    /** Mono's hairlines (the command line's rule, a menu's edge): the ink at a fifth. */
    val hair: Int = ColorUtils.blendARGB(paper, ink, 0.18f)
    /** A faint ink wash: the add slot, a pressed row. */
    val tint: Int = ColorUtils.blendARGB(paper, ink, 0.06f)
    val density = context.resources.displayMetrics.density
    val line = max(2, density.roundToInt())
    /** One hairline's width. */
    val thin = max(1, density.roundToInt())

    fun dp(value: Int) = (value * density).roundToInt()

    fun text(value: CharSequence, sp: Float = BASE_SP, color: Int = ink) = TextView(context).apply {
        text = value
        typeface = face
        LauncherFontScale.setBaseSize(this, textSp?.takeIf { sp <= BASE_SP } ?: sp, LauncherFontScale.offsetSp())
        setTextColor(color)
        includeFontPadding = false
        setLineSpacing(0f, 1.05f)
    }

    /** Cyberdeck mode keeps its cut corners here too, drawn in the one ink. */
    val cyberdeck: Boolean = AppearanceSettings.cyberdeckMode()

    fun box(fill: Int = paper): android.graphics.drawable.Drawable = chrome?.border?.invoke(fill) ?: if (cyberdeck)
        TerminalBorderDrawable(fill, ink, line, 0f, false, 0f, 0f, cyberdeck = true, cyberdeckNotch = false)
        else GradientDrawable().apply { setColor(fill); setStroke(line, ink) }

    /** A panel has no frame: on Mono the space between panels sets them apart, under another home its chrome does. */
    fun frame(view: View) { view.background = null }

    /**
     * Pressed shows as an inverted block; [framed] keeps the ink outline when at rest. Mono's own rows and buttons
     * are plain words that take a faint wash while pressed.
     */
    fun pressable(view: View, framed: Boolean) {
        view.isClickable = true
        if (!hosted) {
            view.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { setColor(tint) })
                addState(intArrayOf(), GradientDrawable().apply { setColor(android.graphics.Color.TRANSPARENT) })
            }
            return
        }
        view.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), box(ink))
            // At rest an unframed row shows the panel's own ground: Mono's paper, or clear under Terminal's chrome.
            addState(intArrayOf(), if (framed) box() else GradientDrawable().apply { setColor(ground) })
        }
        val colors = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()), intArrayOf(paper, ink))
        fun tint(v: View) {
            if (v !== view) v.isDuplicateParentStateEnabled = true
            if (v is TextView) v.setTextColor(colors)
            if (v is ViewGroup) for (i in 0 until v.childCount) tint(v.getChildAt(i))
        }
        tint(view)
    }

    /** Ink while at rest, paper while the view (or the one it sits in) is pressed. */
    val pressedInk = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()), intArrayOf(paper, ink))

    /** An app as a chip with its name; it inverts while pressed. On Mono's own home, just the name. */
    fun chip(label: CharSequence) = text(label).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = context.resources.displayMetrics.widthPixels / 2
        gravity = Gravity.CENTER_VERTICAL
        if (!hosted) { setPadding(0, dp(2), 0, dp(2)); pressable(this, framed = false); return@apply }
        val sh = max(2, dp(2))
        setPadding(dp(8), dp(4), dp(8) + sh, dp(4) + sh)
        background = shadowed()
        setTextColor(pressedInk)
        isClickable = true
    }

    /** A chip's frame with a dim shadow cast down and right; pressed, it drops onto the shadow, inverted. */
    fun shadowed(): StateListDrawable {
        val sh = max(2, dp(2))
        val rest = android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply { setColor(dim) }, box())).apply {
            setLayerInset(0, sh, sh, 0, 0)
            setLayerInset(1, 0, 0, sh, sh)
        }
        val down = android.graphics.drawable.LayerDrawable(arrayOf(box(ink))).apply { setLayerInset(0, sh, sh, 0, 0) }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), down)
            addState(intArrayOf(), rest)
        }
    }

    /** An inverted label, like the title tab of a handheld's form; under another home's chrome, its title pill. */
    fun tab(label: String, sp: Float = BASE_SP) = if (chrome != null) text(label, sp).apply {
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        includeFontPadding = false
        setPadding(0, dp(2), 0, dp(2))
        chrome.pill(this)
    } else label(label)

    /** Mono's panel names: small, spaced out, in capitals. */
    fun label(value: String, color: Int = ink) = text(value.uppercase(Locale.getDefault()), LABEL_SP, color).apply {
        letterSpacing = 0.12f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
    }

    /** Bold in ink against the rest dim: how Mono marks the one chosen (a page, a size); the caller adds its mark. */
    fun chosen(view: TextView, on: Boolean) {
        view.setTypeface(face, if (on) Typeface.BOLD else Typeface.NORMAL)
        view.setTextColor(if (on) ink else dim)
        view.background = null
    }

    /** The rule's dashes, a little stronger than a hairline. */
    val rule: Int = ColorUtils.blendARGB(paper, ink, 0.38f)

    /** [value] in ink between dim brackets, as Mono shows an app or a suggestion: `[Calculator]`. */
    fun bracketed(value: CharSequence): CharSequence = android.text.SpannableStringBuilder()
        .append("[", android.text.style.ForegroundColorSpan(dim), 0).append(value)
        .append("]", android.text.style.ForegroundColorSpan(dim), 0)

    /**
     * Mono's header for a panel or a menu, as a terminal rule: `── name ──────── note ──`, the name in ink and the
     * rest dim. With no [note], or while it is empty, the dashes run to the edge. Other views can go in after the
     * name (index 1) or at the end.
     */
    fun ruleHeader(name: String, note: TextView? = null): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val head = text(android.text.SpannableStringBuilder().append("── ", android.text.style.ForegroundColorSpan(dim), 0)
            .append(name.lowercase(Locale.getDefault())).append(" "), LABEL_SP).apply { letterSpacing = 0.04f; maxLines = 1 }
        addView(head, LinearLayout.LayoutParams(-2, -2))
        addView(Dashes(head), LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(8) })
        if (note == null) return@apply
        note.setTextColor(dim)
        note.letterSpacing = 0f
        LauncherFontScale.setBaseSize(note, LABEL_SP, LauncherFontScale.offsetSp())
        val tail = text(" ──", LABEL_SP, dim).apply { maxLines = 1 }
        fun sync() {
            val shown = if (note.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            if (note.visibility != shown) note.visibility = shown
            if (tail.visibility != shown) tail.visibility = shown
        }
        note.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = sync()
        })
        (note.parent as? ViewGroup)?.removeView(note)
        addView(note, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        addView(tail, LinearLayout.LayoutParams(-2, -2))
        sync()
    }

    /** As many whole box-drawing dashes as fit, on [beside]'s baseline, in the rule's colour. */
    private inner class Dashes(private val beside: TextView) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = rule; typeface = face }
        override fun onDraw(canvas: Canvas) {
            paint.textSize = beside.textSize
            val one = paint.measureText("─")
            if (one <= 0f) return
            val count = (width / one).toInt()
            if (count <= 0) return
            val y = beside.top + beside.baseline - top.toFloat()
            canvas.drawText("─".repeat(count), 0f, y, paint)
        }
    }

    /** How far along as text: `[██████░░░░] 34%`, as many cells as the width holds; -1 shows the bar empty. */
    inner class TextBar : TextView(context) {
        var level = -1
            set(value) { field = value; fill() }
        init {
            typeface = face
            LauncherFontScale.setBaseSize(this, LABEL_SP, LauncherFontScale.offsetSp())
            setTextColor(ink)
            includeFontPadding = false
            maxLines = 1
        }
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); post { fill() } }
        private fun fill() {
            val shown = level.coerceIn(0, 100)
            val tail = "] $shown%"
            val one = paint.measureText("█")
            val room = width - paddingLeft - paddingRight - paint.measureText("[$tail")
            val cells = if (one > 0f) (room / one).toInt().coerceIn(4, 40) else 10
            val done = cells * shown / 100
            text = android.text.SpannableStringBuilder().append("[").append("█".repeat(done))
                .append("░".repeat(cells - done), android.text.style.ForegroundColorSpan(rule), 0).append(tail)
        }
    }

    /** No rule under a Mono panel's name, just room; under another home's chrome a little room too, as under its pills. */
    fun rule(): View = View(context)

    /** Whether the system asks for no animation. */
    fun reducedMotion(): Boolean = runCatching {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    /** A 7×7 pixel icon drawn in the ink of [colors] for its state; it follows its parent's pressed state. */
    fun icon(rects: IntArray, colors: ColorStateList = pressedInk) = PixelIcon(context, rects, colors).apply { isDuplicateParentStateEnabled = true }

    class PixelIcon(context: Context, private val rects: IntArray, var colors: ColorStateList) : View(context) {
        private val paint = Paint()
        override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
        override fun onDraw(canvas: Canvas) {
            val unit = minOf(width, height) / 7f
            val left = (width - unit * 7) / 2
            val top = (height - unit * 7) / 2
            paint.color = colors.getColorForState(drawableState, colors.defaultColor)
            var i = 0
            while (i + 3 < rects.size) {
                canvas.drawRect(left + rects[i] * unit, top + rects[i + 1] * unit,
                    left + (rects[i] + rects[i + 2]) * unit, top + (rects[i + 1] + rects[i + 3]) * unit, paint)
                i += 4
            }
        }
    }

    /** Ten cells filled to a level out of a hundred; -1 shows none. */
    inner class Meter : View(context) {
        var level = -1
            set(value) { field = value; invalidate() }
        private val paint = Paint()
        override fun onDraw(canvas: Canvas) {
            val count = 10
            val gap = dp(2).toFloat()
            val w = (width - gap * (count - 1)) / count
            if (w <= 0f) return
            val filled = if (level < 0) 0 else (level + 5) / 10
            for (i in 0 until count) {
                paint.color = if (i < filled) ink else faint
                val left = i * (w + gap)
                canvas.drawRect(left, 0f, left + w, height.toFloat(), paint)
            }
        }
    }

    /** The pixel icons, as x, y, width, height runs on a 7×7 grid. */
    object Icons {
        val SIGNAL = intArrayOf(0, 5, 1, 2, 2, 3, 1, 4, 4, 1, 1, 6, 6, 0, 1, 7)
        val APPS = intArrayOf(0, 0, 3, 3, 4, 0, 3, 3, 0, 4, 3, 3, 4, 4, 3, 3)
        val SEARCH = intArrayOf(1, 0, 3, 1, 0, 1, 1, 3, 4, 1, 1, 3, 1, 4, 3, 1, 4, 4, 1, 1, 5, 5, 1, 1, 6, 6, 1, 1)
        val WIDGETS = intArrayOf(0, 0, 7, 2, 0, 3, 3, 4, 4, 3, 3, 4)
        val SETTINGS = intArrayOf(0, 1, 7, 1, 2, 0, 1, 3, 0, 5, 7, 1, 4, 4, 1, 3)
        val PLUS = intArrayOf(3, 0, 1, 7, 0, 3, 7, 1)
        val TIMER = intArrayOf(2, 0, 3, 1, 1, 1, 1, 1, 5, 1, 1, 1, 0, 2, 1, 3, 6, 2, 1, 3, 1, 5, 1, 1, 5, 5, 1, 1, 2, 6, 3, 1, 3, 2, 1, 2, 4, 3, 1, 1)
        val CLIP = intArrayOf(2, 0, 3, 1, 0, 1, 2, 1, 5, 1, 2, 1, 0, 2, 1, 5, 6, 2, 1, 5, 1, 6, 5, 1, 2, 3, 3, 1, 2, 4, 2, 1)
        val BELL = intArrayOf(3, 0, 1, 1, 2, 1, 3, 1, 1, 2, 5, 3, 0, 5, 7, 1, 3, 6, 1, 1)
        val BOOK = intArrayOf(0, 1, 3, 5, 4, 1, 3, 5, 3, 5, 1, 1)
        val CALC = intArrayOf(0, 0, 7, 1, 0, 6, 7, 1, 0, 1, 1, 5, 6, 1, 1, 5, 2, 2, 3, 1, 2, 4, 1, 1, 4, 4, 1, 1)
    }

    companion object {
        /** Mono's font_size_offset carries its own +2, so at the user's default offset this draws at 14sp. */
        const val BASE_SP = 12f
        const val SMALL_SP = 10f
        /** Panel names and menu sections. */
        const val LABEL_SP = 9f

        /** A line of [color] along the bottom of whatever it backs. */
        fun underline(color: Int, height: Int): android.graphics.drawable.Drawable =
            android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.ColorDrawable(color))).apply {
                setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                setLayerHeight(0, height)
            }

        /** A line of [color] along the top. */
        fun overline(color: Int, height: Int): android.graphics.drawable.Drawable =
            android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.ColorDrawable(color))).apply {
                setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL)
                setLayerHeight(0, height)
            }
    }
}

/** What a panel may ask of the home: its data, a command run quietly, text put on the command line, saved state. */
class MonoPanelHost(
    val source: MonoHomeView.Source,
    val state: MutableMap<String, String>,
    val prefill: (String) -> Unit,
    /** False on a home that scrolls as one page: a panel then never scrolls itself, so drags always move the page. */
    val panelsScroll: Boolean = true
)

/** One panel of the mono home. The home builds it when shown and releases it when leaving; it never runs on its own. */
abstract class MonoPanel(protected val kit: MonoKit, protected val host: MonoPanelHost) {
    abstract val view: View

    /** The chip heading the panel (the clock's date), which a host can join its own name pill to; null when none. */
    open val chip: TextView? get() = null

    /** Reads its data again. */
    open fun refresh() = Unit

    /** The app list changed. */
    open fun appsChanged() = Unit

    /** The home's clock tick; true asks for the next one within a second. */
    open fun tick(): Boolean = false

    /** The home is going away: stop anything still running. */
    open fun release() = Unit

    protected fun dp(value: Int) = kit.dp(value)

    /**
     * A panel with its name over the body and an optional note: on Mono a rule header with the note at its right end
     * (see [MonoKit.ruleHeader]); under another home's chrome its title pill on a frame.
     * Returns the panel and the body to fill.
     */
    protected fun titled(label: String, note: View? = null, padH: Int = 8, padV: Int = 6): Pair<LinearLayout, LinearLayout> {
        if (!kit.hosted) {
            val body = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL }
            val panel = LinearLayout(kit.context).apply {
                orientation = LinearLayout.VERTICAL
                addView(kit.ruleHeader(label, note as? TextView), LinearLayout.LayoutParams(-1, -2))
                addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
            }
            return panel to body
        }
        val body = LinearLayout(kit.context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
        }
        val frame = LinearLayout(kit.context).apply {
            orientation = LinearLayout.VERTICAL
            kit.frame(this)
            setPadding(kit.line, kit.line, kit.line, kit.line)
            addView(LinearLayout(kit.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(kit.tab(label), LinearLayout.LayoutParams(-2, -1))
                addView(View(kit.context), LinearLayout.LayoutParams(0, 0, 1f))
                if (note != null) addView(note, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            }, LinearLayout.LayoutParams(-1, dp(24)))
            addView(kit.rule(), LinearLayout.LayoutParams(-1, kit.line))
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        return frame to body
    }

    // Nested, so in scroll-mode homes a drag inside a panel scrolls the panel first and then hands on to the page.
    protected fun scrolling(content: View): View = (if (host.panelsScroll) androidx.core.widget.NestedScrollView(kit.context)
    else object : androidx.core.widget.NestedScrollView(kit.context) {
        // Still lays the content out at full height (what does not fit is cut off), but takes no drag for itself.
        override fun onInterceptTouchEvent(ev: MotionEvent) = false
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent) = false
    }.apply { isNestedScrollingEnabled = false }).apply {
        isVerticalScrollBarEnabled = false
        addView(content)
    }

    companion object {
        fun create(kind: MonoLayout.Kind, kit: MonoKit, host: MonoPanelHost): MonoPanel = when (kind) {
            MonoLayout.Kind.SCENE -> ScenePanel(kit, host)
            MonoLayout.Kind.CLOCK -> ClockPanel(kit, host)
            MonoLayout.Kind.APPS -> AppsPanel(kit, host)
            MonoLayout.Kind.MEDIA -> MediaPanel(kit, host)
            MonoLayout.Kind.QUICK -> QuickPanel(kit, host)
            MonoLayout.Kind.TASKS -> TasksPanel(kit, host)
            MonoLayout.Kind.NEXT -> NextPanel(kit, host)
            MonoLayout.Kind.ALERTS -> AlertsPanel(kit, host)
            MonoLayout.Kind.READ -> ReadPanel(kit, host)
            // A terminal needs its window and the shared connection; the home builds it as a MonoTermPanel.
            MonoLayout.Kind.TERM -> throw IllegalArgumentException("terminal panels are built by the home")
            MonoLayout.Kind.LUA -> throw IllegalArgumentException("lua panels are built by the home")
        }
    }
}

/** The dithered weather scene, square, with the weather in a corner. */
private class ScenePanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    // On another home's see-through ground the scene is line work and the weather plain text, not white blocks.
    private val banner = MonoBanner(kit.context, kit.ink, kit.ground, outline = kit.hosted)
    private val weather = kit.text("", MonoKit.SMALL_SP, if (kit.hosted) kit.ink else kit.dim).apply {
        // Hosted, it is boxed like the media tile's badge: solid paper under it, so the dots never run through it.
        if (kit.hosted) { background = kit.box(kit.paper); setPadding(dp(6), dp(2), dp(6), dp(2)) }
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    // On Mono the weather is a dim caption under the picture; hosted it sits in the picture's corner.
    override val view: View = if (kit.hosted) FrameLayout(kit.context).apply {
        kit.frame(this)
        setPadding(kit.line, kit.line, kit.line, kit.line)
        addView(banner, FrameLayout.LayoutParams(-1, -1))
        addView(weather, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.BOTTOM))
    } else LinearLayout(kit.context).apply {
        orientation = LinearLayout.VERTICAL
        addView(banner, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(weather, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    override fun refresh() {
        banner.symbol = host.source.weatherSymbol()
        val text = host.source.weather() ?: "--°"
        weather.text = if (kit.hosted) text.uppercase(Locale.getDefault()) else text
    }
}

/** A date chip and the week, the time large, then battery, storage and memory as segmented meters. */
private class ClockPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    private val date = kit.tab("", MonoKit.SMALL_SP)
    override val chip: TextView get() = date
    private val week = (if (kit.hosted) kit.text("", MonoKit.SMALL_SP, kit.dim) else kit.label("", kit.dim))
    // The time fills the room it is given, up to its full size, so a short or narrow panel still shows all of it.
    private val time = kit.text("", 64f).apply {
        maxLines = 1
        includeFontPadding = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        if (!kit.hosted) letterSpacing = -0.03f
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 12, if (kit.hosted) 64 else 50, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }
    private val timer = kit.text("", MonoKit.SMALL_SP).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE }
    private val alarm = kit.text("", MonoKit.SMALL_SP, kit.dim).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE }
    // Only meters that fit whole are shown; storage goes first, then memory, then the day. Picked while measuring,
    // so a rebuilt panel (every return to the home) never draws a frame with all four rows first.
    private val meters = object : android.widget.FrameLayout(kit.context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.EXACTLY)
                fitMeters(View.MeasureSpec.getSize(widthMeasureSpec), View.MeasureSpec.getSize(heightMeasureSpec))
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
    private var compact = false
    private val day = Row("DAY")
    private val battery = Row("BAT")
    private val disk = Row("DSK")
    private val memory = Row("RAM")
    override val view: View = LinearLayout(kit.context).apply {
        orientation = LinearLayout.VERTICAL
        kit.frame(this)
        setPadding(kit.line, kit.line, kit.line, kit.line)
        addView(LinearLayout(kit.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(date, LinearLayout.LayoutParams(-2, -1))
            addView(View(kit.context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(week, LinearLayout.LayoutParams(-2, -2).apply { if (kit.hosted) marginEnd = dp(8) })
        }, LinearLayout.LayoutParams(-1, dp(22)))
        if (kit.hosted) addView(kit.rule(), LinearLayout.LayoutParams(-1, kit.line))
        addView(object : LinearLayout(kit.context) {
            // Too short for the time and the meters together: keep just the time.
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val short = h < dp(130)
                if (short != compact) { compact = short; post { tick(); meters.visibility = if (short) View.GONE else View.VISIBLE } }
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            if (kit.hosted) setPadding(dp(8), dp(4), dp(8), dp(6)) else setPadding(0, dp(4), 0, 0)
            // The time, then what is running or set, then the meters; the room left over sits above the meters.
            // The time takes most of the room; the meters show as many whole rows as fit in the rest.
            addView(time, LinearLayout.LayoutParams(-1, 0, 3f))
            addView(timer)
            addView(alarm)
            addView(meters.apply {
                addView(LinearLayout(kit.context).apply {
                    orientation = LinearLayout.VERTICAL
                    listOf(day, battery, disk, memory).forEach { addView(it.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }) }
                }, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            }, LinearLayout.LayoutParams(-1, 0, 2f))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        // On Mono a hairline closes the panel.
        if (!kit.hosted) addView(View(kit.context).apply { setBackgroundColor(kit.hair) }, LinearLayout.LayoutParams(-1, kit.thin))
    }

    private fun fitMeters(w: Int, h: Int) {
        val first = day.view
        first.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val row = first.measuredHeight + dp(4)
        val shown = if (row <= 0) 4 else (h / row).coerceIn(0, 4)
        val kept = listOf(battery, day, memory, disk).take(shown)
        listOf(day, battery, disk, memory).forEach {
            val want = if (it in kept) View.VISIBLE else View.GONE
            if (it.view.visibility != want) it.view.visibility = want
        }
    }

    /** A label, ten cells and the value. */
    private inner class Row(label: String) {
        val meter = kit.Meter()
        val value = kit.text("", MonoKit.SMALL_SP, kit.dim).apply { gravity = Gravity.END }
        val view = LinearLayout(kit.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(kit.text(label, MonoKit.SMALL_SP), LinearLayout.LayoutParams(dp(30), -2))
            addView(meter, LinearLayout.LayoutParams(0, dp(8), 1f))
            addView(value, LinearLayout.LayoutParams(dp(36), -2))
        }
        fun set(level: Int) { meter.level = level; value.text = if (level < 0) "--" else "$level%" }
    }

    override fun refresh() {
        tick()
        battery.set(runCatching {
            val status = kit.context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val now = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (now < 0 || scale <= 0) -1 else now * 100 / scale
        }.getOrDefault(-1))
        disk.set(runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            ((stat.totalBytes - stat.availableBytes) * 100 / stat.totalBytes).toInt()
        }.getOrDefault(-1))
        memory.set(runCatching {
            val info = ActivityManager.MemoryInfo()
            (kit.context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
            ((info.totalMem - info.availMem) * 100 / info.totalMem).toInt()
        }.getOrDefault(-1))
    }

    override fun tick(): Boolean {
        val now = Date()
        date.text = SimpleDateFormat("EEE dd MMM", Locale.getDefault()).format(now).uppercase(Locale.getDefault())
        week.text = kit.context.getString(R.string.mono_week, java.util.Calendar.getInstance().get(java.util.Calendar.WEEK_OF_YEAR))
        val twentyFour = android.text.format.DateFormat.is24HourFormat(kit.context)
        val clockText = SimpleDateFormat(if (twentyFour) "HH:mm" else "h:mm", Locale.US).format(now)
        // On a 12-hour clock, AM or PM sits small after the time.
        time.text = if (twentyFour) clockText else android.text.SpannableString(clockText + " " + SimpleDateFormat("a", Locale.US).format(now)).apply {
            setSpan(android.text.style.RelativeSizeSpan(if (kit.hosted) 0.3f else 0.25f), clockText.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (!kit.hosted) setSpan(android.text.style.ForegroundColorSpan(kit.dim), clockText.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val calendar = java.util.Calendar.getInstance()
        day.set((calendar.get(java.util.Calendar.HOUR_OF_DAY) * 60 + calendar.get(java.util.Calendar.MINUTE)) * 100 / (24 * 60))
        // The next alarm the phone's clock app has set, if any.
        val next = runCatching { (kit.context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager).nextAlarmClock?.triggerTime }.getOrNull()
        alarm.text = next?.let { kit.context.getString(R.string.mono_alarm,
            SimpleDateFormat(if (twentyFour) "EEE HH:mm" else "EEE h:mm a", Locale.getDefault()).format(Date(it)).uppercase(Locale.getDefault())) }.orEmpty()
        alarm.visibility = if (next == null || compact) View.GONE else View.VISIBLE
        // A running timer or stopwatch shows under the time.
        val clock = host.source.clock()
        timer.text = clock.joinToString("  ")
        timer.visibility = if (clock.isEmpty()) View.GONE else View.VISIBLE
        return clock.isNotEmpty()
    }
}

/** The apps in sections, the most used first and then each app group, as name chips; it scrolls. */
private class AppsPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    /** One section per tab, stacked: its name on a dim rule, then its chips. */
    private val sections = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL }
    /** On Mono the first section's name is the panel's note. */
    private val first = kit.text("", MonoKit.SMALL_SP, kit.dim)
    override val view: View = titled(kit.context.getString(R.string.mono_bar_apps), if (kit.hosted) null else first, padH = 6).let { (frame, body) ->
        body.addView(scrolling(sections), LinearLayout.LayoutParams(-1, 0, 1f))
        frame
    }
    private var shown: List<MonoHomeView.Tab> = emptyList()
    private var checkedAt = 0L

    override fun refresh() {
        // Refreshes come often (music, notifications); the apps change rarely, so look again only now and then,
        // or straight away while the list is still loading.
        val now = SystemClock.uptimeMillis()
        // The first section falls back to every app A to Z, so it is empty only while the list is still loading.
        val loaded = shown.firstOrNull()?.apps?.isNotEmpty() == true
        if (loaded && now - checkedAt < RECHECK_MS) return
        checkedAt = now
        val all = host.source.appTabs()
        fun signature(tabs: List<MonoHomeView.Tab>) = tabs.map { tab -> tab.name to tab.apps.map { it.label } }
        if (loaded && signature(all) == signature(shown)) return
        shown = all
        render()
    }

    override fun appsChanged() {
        checkedAt = 0L
        refresh()
    }

    // The app list may still be loading when the home is first shown, and apps come and go; the clock tick looks again.
    override fun tick(): Boolean {
        refresh()
        return false
    }

    private fun render() {
        sections.removeAllViews()
        val filled = shown.filter { it.apps.isNotEmpty() }
        if (filled.isEmpty()) sections.addView(kit.text(kit.context.getString(R.string.mono_no_apps), MonoKit.SMALL_SP, kit.dim))
        first.text = filled.firstOrNull()?.name.orEmpty()
        filled.forEachIndexed { index, tab ->
            // On Mono the first name is the panel's note; the others head their names in the panels' own style.
            if (!kit.hosted) {
                if (index > 0) sections.addView(kit.ruleHeader(tab.name), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(10) })
            } else sections.addView(LinearLayout(kit.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(kit.text(tab.name, MonoKit.SMALL_SP, kit.dim))
                addView(View(kit.context).apply { setBackgroundColor(kit.dim) }, LinearLayout.LayoutParams(0, kit.line, 1f).apply { marginStart = dp(6) })
            }, LinearLayout.LayoutParams(-1, -2).apply { if (index > 0) topMargin = dp(10) })
            sections.addView((if (kit.hosted) ChipFlow(kit.context, dp(6)) else ChipFlow(kit.context, dp(14), dp(8))).apply {
                tab.apps.forEach { app -> addView(chip(app)) }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (kit.hosted) topMargin = dp(6) })
        }
    }

    // On Mono each name sits in dim brackets: [Calculator].
    private fun chip(app: MonoHomeView.Action) = kit.chip(if (kit.hosted) app.label else kit.bracketed(app.label)).apply { setOnClickListener { app.run() } }

    companion object {
        const val RECHECK_MS = 5_000L
    }
}

/**
 * What is playing, as a dithered picture filling the panel. The first tap shows the name and the controls, a
 * tap on a control acts, and they hide again after a few seconds.
 */
private class MediaPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    private val disc = Disc()
    private val tv = MonoTv(kit.context, kit.ink, kit.ground, kit::reducedMotion) { refresh() }.apply { visibility = View.GONE }
    private val badge = (if (kit.hosted) kit.text("", MonoKit.SMALL_SP) else kit.text("", MonoKit.LABEL_SP, kit.dim).apply { letterSpacing = 0.12f }).apply { if (kit.hosted) setPadding(dp(6), dp(1), dp(6), dp(1)) }
    private val label = kit.tab(kit.context.getString(R.string.mono_media_title), MonoKit.SMALL_SP).apply { if (kit.hosted) setPadding(dp(8), dp(2), dp(8), dp(2)) }
    private val title = kit.text("").apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; if (!kit.hosted) setTypeface(kit.face, Typeface.BOLD) }
    private val subtitle = kit.text("", MonoKit.SMALL_SP, kit.dim).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val buttons = LinearLayout(kit.context).apply { orientation = LinearLayout.HORIZONTAL }
    /**
     * On Mono the rule header runs across the top, and what is playing and the controls stay beside the picture
     * under it: the title, the artist and the buttons, with no frames.
     */
    private val details = if (kit.hosted) null else LinearLayout(kit.context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        addView(title, LinearLayout.LayoutParams(-1, -2))
        addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }
    private val controls = if (!kit.hosted) View(kit.context) else LinearLayout(kit.context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        addView(LinearLayout(kit.context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(kit.paper)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
            addView(title)
            addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        })
        addView(View(kit.context).apply { setBackgroundColor(kit.ink) }, LinearLayout.LayoutParams(-1, kit.line))
        addView(View(kit.context), LinearLayout.LayoutParams(-1, 0, 1f))
        addView(View(kit.context).apply { setBackgroundColor(kit.ink) }, LinearLayout.LayoutParams(-1, kit.line))
        addView(buttons.apply {
            setBackgroundColor(kit.paper)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private val hide = Runnable { if (kit.hosted) { controls.visibility = View.GONE; badge.visibility = View.VISIBLE; label.visibility = View.VISIBLE } }
    private val shelf = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(6)) }
    /** The library: channels, videos to carry on with, shows and music, over the picture until closed. */
    private val library = LinearLayout(kit.context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(kit.paper)
        visibility = View.GONE
        isClickable = true
        val close = (if (kit.hosted) kit.text("×") else kit.text("[x]", MonoKit.SMALL_SP, kit.dim)).apply {
            gravity = Gravity.CENTER
            contentDescription = kit.context.getString(R.string.mono_library_close)
            kit.pressable(this, framed = false)
            setOnClickListener { closeLibrary() }
        }
        if (!kit.hosted) addView(kit.ruleHeader(kit.context.getString(R.string.mono_library_title)).apply {
            addView(close, LinearLayout.LayoutParams(-2, -1).apply { marginStart = dp(8) })
        }, LinearLayout.LayoutParams(-1, dp(28)))
        else addView(LinearLayout(kit.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(kit.tab(kit.context.getString(R.string.mono_library_title)), LinearLayout.LayoutParams(-2, -1))
            addView(View(kit.context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(close, LinearLayout.LayoutParams(dp(32), -1))
        }, LinearLayout.LayoutParams(-1, dp(24)))
        if (kit.hosted) addView(View(kit.context).apply { setBackgroundColor(kit.ink) }, LinearLayout.LayoutParams(-1, kit.line))
        addView(scrolling(shelf), LinearLayout.LayoutParams(-1, 0, 1f))
    }
    override val view: View = if (details != null) LinearLayout(kit.context).apply {
        orientation = LinearLayout.VERTICAL
        addView(kit.ruleHeader(kit.context.getString(R.string.mono_media_title), badge), LinearLayout.LayoutParams(-1, -2))
        addView(FrameLayout(kit.context).apply {
            addView(Beside(FrameLayout(kit.context).apply {
                addView(disc, FrameLayout.LayoutParams(-1, -1))
                addView(tv, FrameLayout.LayoutParams(-1, -1))
            }, details), FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        // The library opens over the whole panel, header and all.
    }.let { column -> FrameLayout(kit.context).apply {
        addView(column, FrameLayout.LayoutParams(-1, -1))
        addView(library, FrameLayout.LayoutParams(-1, -1))
    } } else FrameLayout(kit.context).apply {
        kit.frame(this)
        setPadding(kit.line, kit.line, kit.line, kit.line)
        addView(disc, FrameLayout.LayoutParams(-1, -1))
        addView(tv, FrameLayout.LayoutParams(-1, -1))
        addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.TOP))
        addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.TOP).apply { setMargins(0, dp(6), dp(6), 0) })
        addView(controls, FrameLayout.LayoutParams(-1, -1))
        addView(library, FrameLayout.LayoutParams(-1, -1))
        isClickable = true
        setOnClickListener { reveal() }
    }

    /** The picture beside the details on a wide panel, above them on a tall one. */
    private inner class Beside(private val picture: View, private val info: View) : ViewGroup(kit.context) {
        init { addView(picture); addView(info) }
        private val gap = dp(18)
        private var wide = true
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            wide = w > h * 1.4f
            fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), MeasureSpec.EXACTLY)
            if (wide) {
                val pw = minOf((h * 0.8f).toInt(), (w * 0.36f).toInt())
                picture.measure(exactly(pw), exactly(h))
                info.measure(exactly(w - pw - gap), exactly(h))
            } else {
                info.measure(exactly(w), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
                picture.measure(exactly(w), exactly(h - info.measuredHeight - gap))
            }
            setMeasuredDimension(w, h)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            if (wide) {
                picture.layout(0, 0, picture.measuredWidth, picture.measuredHeight)
                val x = picture.measuredWidth + gap
                info.layout(x, 0, x + info.measuredWidth, info.measuredHeight)
            } else {
                picture.layout(0, 0, picture.measuredWidth, picture.measuredHeight)
                val y = picture.measuredHeight + gap
                info.layout(0, y, info.measuredWidth, y + info.measuredHeight)
            }
        }
    }

    private fun reveal() {
        if (!kit.hosted) return
        controls.visibility = View.VISIBLE
        badge.visibility = View.GONE
        label.visibility = View.GONE
        view.removeCallbacks(hide)
        view.postDelayed(hide, HIDE_MS)
    }

    override fun refresh() {
        if (inFullScreen && VideoActivity.nowPlaying == null) { takeBack(); return }
        val context = kit.context
        val music = host.source.music()
        val on = tv.channel?.takeIf { tv.live }
        val stopped = if (on == null) resumeUrl?.let { Channels.find(context, it) } else null
        val last = if (on == null && music == null && stopped == null) Channels.last(context) else null
        tv.visibility = if (on != null) View.VISIBLE else View.GONE
        disc.playing = on == null && music?.playing == true
        disc.idle = on != null || music == null
        buttons.removeAllViews()
        when {
            on != null -> {
                show(context.getString(when {
                    tv.waiting -> R.string.mono_media_tuning
                    tv.liveStream -> R.string.mono_media_live
                    else -> R.string.mono_media_video_playing
                }), !tv.waiting,
                    on.name, on.group.ifBlank { context.getString(R.string.mono_media_tv) })
                button("■", false) { resumeUrl = on.url; leftHome = false; tv.stop() }
                button("⛶ " + context.getString(R.string.mono_media_full), true) { fullScreen(on) }
                button("≡", false) { openLibrary() }
            }
            music != null -> {
                show(context.getString(if (music.playing) R.string.mono_media_playing else R.string.mono_media_paused), music.playing,
                    music.title, music.artist?.takeIf { it.isNotBlank() } ?: context.getString(R.string.mono_media_music))
                button("|<", false) { host.source.run("music -previous") }
                button(if (music.playing) "||" else "> ", true) { if (music.playing) host.source.run("music -play") else play() }
                button(">|", false) { host.source.run("music -next") }
                button("≡", false) { openLibrary() }
            }
            stopped != null -> {
                show(context.getString(R.string.mono_media_stopped), false, stopped.name, context.getString(when {
                    tv.failed -> R.string.media_video_cannot_play
                    leftHome -> R.string.mono_media_stopped_title
                    else -> R.string.mono_media_stopped_by_you
                }))
                button("> " + context.getString(if (Channels.wasLive(stopped.url)) R.string.mono_media_resume_live else R.string.mono_media_resume), true) {
                    resumeUrl = null
                    tv.play(stopped)
                }
                button("≡", false) { openLibrary() }
            }
            last != null -> {
                show(context.getString(R.string.mono_media_idle), false, last.name, context.getString(R.string.mono_media_last_watched))
                button("> " + context.getString(R.string.mono_media_watch), true) { tv.play(last) }
                button("≡ " + context.getString(R.string.mono_media_library), false) { openLibrary() }
            }
            else -> {
                show(context.getString(R.string.mono_media_idle), false, context.getString(R.string.mono_no_music), context.getString(R.string.mono_media_music))
                button("> " + context.getString(R.string.mono_media_play), true) { play() }
                button("≡ " + context.getString(R.string.mono_media_library), false) { openLibrary() }
            }
        }
    }

    /** `music -play` pauses what is already playing; this only starts, for an app whose playing the panel has not heard of. */
    private fun play() {
        val context = kit.context
        val other = MusicModule.activeSource != MusicService.SOURCE_PODCAST &&
            (!MusicSettings.enabled() || ExternalMusicControl.nowPlaying(context)?.playing == true)
        if (other) ExternalMusicControl.send(context, ExternalMusicControl.Action.PLAY) else host.source.run("music -play")
    }

    private fun show(tag: String, lit: Boolean, name: String, detail: String) {
        badge.text = tag
        if (!kit.hosted) badge.setTextColor(if (lit) kit.ink else kit.dim)
        else {
            badge.setTextColor(if (lit) kit.paper else kit.ink)
            badge.background = kit.box(if (lit) kit.ink else kit.paper)
        }
        title.text = name
        subtitle.text = detail
    }

    /**
     * Full screen plays in colour in the video player, from where the panel was; the panel lets go so only one
     * player runs, and takes it back from where full screen left off once that closes.
     */
    private fun fullScreen(channel: Channels.Channel) {
        resumeUrl = channel.url
        tv.stop()
        // Marked once the home has gone, not now: until full screen opens this panel would take it straight back.
        goingFull = true
        kit.context.startActivity(Intent(kit.context, VideoPlayerActivity::class.java)
            .putExtra(VideoActivity.EXTRA_URI, channel.url)
            .putExtra(VideoActivity.EXTRA_START_AT, Channels.spot(channel.url))
            .putExtra(VideoActivity.EXTRA_FROM_HOME, true))
    }

    /** Full screen has closed: carry on in the panel with whatever channel it ended on. */
    private fun takeBack() {
        if (!inFullScreen || VideoActivity.nowPlaying != null) return
        inFullScreen = false
        val channel = Channels.last(kit.context) ?: return
        resumeUrl = null
        tv.play(channel)
        refresh()
    }

    private var goingFull = false

    override fun tick(): Boolean {
        takeBack()
        return inFullScreen
    }

    private fun openLibrary() {
        view.removeCallbacks(hide)
        hide.run()
        fillLibrary()
        library.visibility = View.VISIBLE
    }

    private fun closeLibrary() {
        library.visibility = View.GONE
    }

    private fun fillLibrary() {
        val context = kit.context
        shelf.removeAllViews()
        val channels = Channels.list(context)
        heading(R.string.mono_library_tv)
        val on = tv.channel?.takeIf { tv.live }?.url
        channels.forEach { channel ->
            entry(channel.name, if (channel.url == on) context.getString(R.string.mono_media_live) else channel.group) {
                resumeUrl = null
                tv.play(channel)
                closeLibrary()
            }
        }
        entry("+ " + context.getString(if (channels.isEmpty()) R.string.mono_library_add_channels else R.string.mono_library_more_channels), "") { openChannels() }

        val videos = MediaLibrary.items(context).filter { it.video }
        val resume = context.getSharedPreferences("video_resume", Context.MODE_PRIVATE)
        fun saved(uri: String): Pair<Long, Long> {
            val parts = resume.getString(uri, null)?.split('|') ?: return 0L to 0L
            return (parts.getOrNull(0)?.toLongOrNull() ?: 0L) to (parts.getOrNull(1)?.toLongOrNull() ?: 0L)
        }
        val last = resume.getString(VideoActivity.KEY_LAST, null)
        val going = videos.filter { saved(it.uri).let { (p, d) -> VideoMath.canResume(p, d) } }
            .sortedByDescending { it.uri == last }.take(CONTINUE_ROWS)
        if (going.isNotEmpty()) {
            heading(R.string.mono_library_continue)
            going.forEach { item ->
                val (p, d) = saved(item.uri)
                entry(item.name, if (d > 0) "${p * 100 / d}%" else "") { openVideo(item, VideoMath.resumeAt(p, d)) }
            }
        }
        val shows = videos.groupBy { it.folder }
        if (shows.isNotEmpty()) {
            heading(R.string.mono_library_video)
            shows.forEach { (folder, episodes) ->
                val states = episodes.map { saved(it.uri) }
                val left = states.count { (p, d) -> !VideoMath.isDone(p, d) }
                entry(folder.substringAfterLast('/'), "$left/${episodes.size}") {
                    val start = VideoMath.showStart(states)
                    val item = episodes.getOrNull(start.index) ?: return@entry
                    openVideo(item, states.getOrNull(start.index)?.let { (p, d) -> VideoMath.resumeAt(p, d) } ?: 0L)
                }
            }
        }
        heading(R.string.mono_library_music)
        entry(context.getString(R.string.mono_library_open_music), "") {
            // With the built-in player off this is the other music app; the player's own screen says how to turn it on.
            if (MusicSettings.enabled() || !ExternalMusicControl.open(context)) {
                context.startActivity(Intent(context, MediaPlayerActivity::class.java)
                    .putExtra(MediaPlayerActivity.EXTRA_TAB, MediaPlayerActivity.Tab.MUSIC.name))
            }
        }
    }

    private fun heading(name: Int) {
        shelf.addView(LinearLayout(kit.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(kit.text(kit.context.getString(name), MonoKit.SMALL_SP, kit.dim))
            addView(View(kit.context).apply { setBackgroundColor(kit.dim) }, LinearLayout.LayoutParams(0, kit.line, 1f).apply { marginStart = dp(6) })
        }, LinearLayout.LayoutParams(-1, -2).apply { if (shelf.childCount > 0) topMargin = dp(8) })
    }

    private fun entry(name: String, note: String, action: () -> Unit) {
        shelf.addView(LinearLayout(kit.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
            addView(kit.text(name).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            if (note.isNotEmpty()) addView(kit.text(note, MonoKit.SMALL_SP, kit.dim).apply { maxLines = 1 },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            kit.pressable(this, framed = false)
            setOnClickListener { action(); refresh() }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    /** Library videos play full screen in colour; live TV in the panel gives way. */
    private fun openVideo(item: MediaLibrary.Item, startAt: Long) {
        resumeUrl = null
        tv.stop()
        closeLibrary()
        kit.context.startActivity(Intent(kit.context, VideoPlayerActivity::class.java)
            .putExtra(VideoActivity.EXTRA_URI, item.uri).putExtra(VideoActivity.EXTRA_START_AT, startAt))
    }

    private fun openChannels() {
        kit.context.startActivity(Intent(kit.context, MediaPlayerActivity::class.java)
            .putExtra(MediaPlayerActivity.EXTRA_TAB, MediaPlayerActivity.Tab.CHANNELS.name))
    }

    private fun button(label: String, primary: Boolean, action: () -> Unit) {
        buttons.addView(kit.text(label).apply {
            gravity = Gravity.CENTER
            if (kit.hosted) setPadding(dp(10), dp(4), dp(10), dp(4)) else setPadding(0, dp(4), 0, dp(4))
            kit.pressable(this, framed = true)
            if (primary && kit.hosted) {
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), kit.box())
                    addState(intArrayOf(), kit.box(kit.ink))
                }
                setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()), intArrayOf(kit.ink, kit.paper)))
            }
            setOnClickListener {
                action()
                refresh()
                reveal()
            }
        }, LinearLayout.LayoutParams(-2, dp(34)).apply { marginEnd = dp(if (kit.hosted) 6 else 26) })
    }

    override fun release() {
        if (goingFull) { goingFull = false; inFullScreen = true }
        view.removeCallbacks(hide)
        hide.run()
        closeLibrary()
        // Leaving home stops live TV; coming back offers to resume it.
        tv.channel?.takeIf { tv.live }?.let { resumeUrl = it.url; leftHome = true }
        tv.stop()
    }

    /**
     * A record beside a level meter, ordered-dithered. While music plays the record turns and the bars move, at
     * a capped frame rate; paused they rest, and with nothing to play the record sits alone.
     */
    private inner class Disc : View(kit.context) {
        var playing = false
            set(value) { field = value; update() }
        var idle = true
            set(value) { field = value; invalidate() }
        private val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
        private var bitmap: Bitmap? = null
        private var pixels = IntArray(0)
        private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
        private val frame = object : Runnable {
            override fun run() { invalidate(); if (running) postDelayed(this, FRAME_MS) }
        }
        private var running = false

        override fun onDraw(canvas: Canvas) {
            val cell = max(2, (kit.density * 1.5f).roundToInt())
            val w = width / cell
            val h = height / cell
            if (w <= 0 || h <= 0) return
            if (bitmap?.width != w || bitmap?.height != h) {
                bitmap?.recycle()
                bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                pixels = IntArray(w * h)
            }
            val step = if (running) (SystemClock.uptimeMillis() / FRAME_MS).toInt() else 0
            val turn = step % 64 / 64.0 * Math.PI * 2
            // The level meter: bars that jump while playing and settle when paused.
            val bars = 9
            val barLeft = (w * 0.58f).toInt()
            // Only where the whole record fits beside it; a narrower picture has the record alone, centred.
            val metered = !idle && h * 0.40f <= min(w * 0.32f, barLeft - w * 0.32f)
            val cx = if (metered) w * 0.32f else w / 2f
            val cy = h / 2f
            val r = (if (metered) h else min(w, h)) * 0.40f
            val barStep = max(2, ((w * 0.92f - barLeft) / bars).toInt())
            val barW = max(1, barStep / 2)
            val floor = (h * 0.82f).toInt()
            for (y in 0 until h) for (x in 0 until w) {
                val d = hypot(x - cx, y - cy)
                var v = when {
                    d > r -> 0.08f
                    d > r * 0.9f -> 1f
                    d > r * 0.34f -> {
                        val a = Math.atan2((y - cy).toDouble(), (x - cx).toDouble())
                        val sweep = ((a - turn + Math.PI * 4) % (Math.PI * 2))
                        if (sweep < 0.5) 1f else if ((d / (r * 0.08f)).toInt() % 2 == 0) 0.5f else 0.28f
                    }
                    d > r * 0.1f -> 0f
                    else -> 1f
                }
                if (metered && x >= barLeft && (x - barLeft) % barStep < barW) {
                    val bar = (x - barLeft) / barStep
                    if (bar < bars) {
                        val seed = if (playing) (bar * 7 + step * 13) * 2654435761L.toInt() else bar * 40503
                        val height = (h * (0.18f + 0.5f * (((seed ushr 7) and 255) / 255f))).toInt()
                        if (y in floor - height until floor) v = if (bar % 2 == 0) 1f else 0.5f
                    }
                }
                val threshold = (bayer[(y and 3) * 4 + (x and 3)] + 0.5f) / 16f
                pixels[y * w + x] = if (v > threshold) kit.ink else kit.ground
            }
            val b = bitmap ?: return
            b.setPixels(pixels, 0, w, 0, 0, w, h)
            val left = (width - w * cell) / 2
            val top = (height - h * cell) / 2
            canvas.drawBitmap(b, Rect(0, 0, w, h), Rect(left, top, left + w * cell, top + h * cell), paint)
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); update() }
        override fun onDetachedFromWindow() { super.onDetachedFromWindow(); update() }
        override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); update() }

        private fun update() {
            val should = playing && isAttachedToWindow && windowVisibility == VISIBLE && !kit.reducedMotion()
            if (should == running) { invalidate(); return }
            running = should
            removeCallbacks(frame)
            if (running) post(frame) else invalidate()
        }
    }

    private companion object {
        /** The channel that was on when the home went away; kept across rebuilds of the panel. */
        var resumeUrl: String? = null
        /** A channel went full screen from the panel and comes back to it when that closes. */
        var inFullScreen = false
        /** The channel stopped because the home went away, rather than by the stop button. */
        var leftHome = false
        const val CONTINUE_ROWS = 5
        const val HIDE_MS = 3_500L
        /** Eight frames a second: enough for the bars, calm for the record. */
        const val FRAME_MS = 125L
    }
}

/** Shortcuts that start a command on the command line, ready to finish and run. */
private class QuickPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    private val rows = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL }
    override val view: View = titled(kit.context.getString(R.string.mono_quick_title), padH = 4, padV = 4).let { (frame, body) ->
        body.addView(scrolling(rows), LinearLayout.LayoutParams(-1, 0, 1f))
        frame
    }

    init {
        row(MonoKit.Icons.PLUS, R.string.mono_quick_note) { host.prefill("notes -add ") }
        row(MonoKit.Icons.TIMER, R.string.mono_quick_timer) { host.prefill("timer ") }
        row(MonoKit.Icons.CLIP, R.string.mono_quick_clipboard) {
            val clip = (kit.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.primaryClip
            host.prefill(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(kit.context)?.toString().orEmpty())
        }
        row(MonoKit.Icons.BELL, R.string.mono_quick_reminder) { host.prefill("reminder -add ") }
        row(MonoKit.Icons.CALC, R.string.mono_quick_calc) { host.prefill("calc ") }
        row(MonoKit.Icons.BOOK, R.string.mono_quick_read) { openLastBook(kit.context, null) }
    }

    private fun row(icon: IntArray, label: Int, run: () -> Unit) {
        rows.addView(LinearLayout(kit.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // On Mono the icons are small and dim, the word carries the row.
            if (kit.hosted) setPadding(dp(6), dp(3), dp(6), dp(3)) else setPadding(0, dp(3), 0, dp(3))
            addView(if (kit.hosted) kit.icon(icon) else kit.icon(icon, ColorStateList.valueOf(kit.dim)),
                if (kit.hosted) LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(8) }
                else LinearLayout.LayoutParams(dp(11), dp(11)).apply { marginEnd = dp(10) })
            addView(kit.text(kit.context.getString(label)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                LinearLayout.LayoutParams(0, -2, 1f))
            kit.pressable(this, framed = false)
            setOnClickListener { run() }
        }, LinearLayout.LayoutParams(-1, -2))
    }
}

/** The quick notes as a checklist; a tap ticks one off. */
private class TasksPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    private val rows = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL }
    private val count = kit.text("", MonoKit.SMALL_SP, kit.dim)
    override val view: View = titled(kit.context.getString(R.string.mono_tasks_title), count).let { (frame, body) ->
        body.addView(scrolling(rows), LinearLayout.LayoutParams(-1, 0, 1f))
        frame
    }

    override fun refresh() {
        val notes = runCatching { QuickNoteStore(kit.context).load().ordered() }.getOrDefault(emptyList())
        count.text = if (notes.isEmpty()) "" else "${notes.count { it.done }}/${notes.size}"
        rows.removeAllViews()
        if (notes.isEmpty()) rows.addView(kit.text(kit.context.getString(R.string.mono_no_notes), MonoKit.SMALL_SP, kit.dim))
        notes.forEach { note ->
            val color = if (note.done) kit.dim else kit.ink
            rows.addView(LinearLayout(kit.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(if (kit.hosted) 2 else 3), 0, dp(if (kit.hosted) 2 else 3))
                // On Mono a terminal checkbox, [ ] or [x], in bold.
                if (kit.hosted) addView(View(kit.context).apply {
                    background = GradientDrawable().apply { setColor(if (note.done) kit.dim else kit.paper); setStroke(kit.line, color) }
                }, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(8) })
                else addView(kit.text(if (note.done) "[x]" else "[ ]", color = color).apply { setTypeface(kit.face, Typeface.BOLD) },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
                addView(kit.text(if (note.hidden) "▓▓▓▓▓▓" else ohi.andre.consolelauncher.notes.RedactionFormat.hide(note.text), color = color).apply {
                    if (note.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f))
                isClickable = true
                setOnClickListener {
                    QuickNoteStore(kit.context).mutate { all -> all.firstOrNull { it.id == note.id }?.let { it.done = !it.done } }
                    refresh()
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }
}

/** What's next: upcoming calendar events, then reminders. */
private class NextPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    private val rows = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL }
    /** Each event's when and what. */
    private var events: List<Pair<String, String>> = emptyList()
    private var loading: Thread? = null
    override val view: View = titled(kit.context.getString(R.string.mono_next_title)).let { (frame, body) ->
        body.addView(scrolling(rows), LinearLayout.LayoutParams(-1, 0, 1f))
        frame
    }

    override fun refresh() {
        render()
        if (loading?.isAlive == true) return
        loading = Thread {
            val tsv = runCatching { UpcomingEventsManager.formatUpcomingTsv(kit.context) }.getOrDefault("")
            val list = tsv.lines().filter { it.isNotBlank() }.take(4).map { row ->
                val cells = row.split('\t')
                (cells.getOrNull(1)?.takeIf { it.isNotBlank() } ?: cells.getOrNull(0).orEmpty()) to cells.getOrNull(2).orEmpty()
            }
            view.post { events = list; render() }
        }.also { it.start() }
    }

    private fun render() {
        rows.removeAllViews()
        val all = events + host.source.reminders().take(4).map { "" to it }
        if (all.isEmpty()) rows.addView(kit.text(kit.context.getString(R.string.mono_no_events), MonoKit.SMALL_SP, kit.dim))
        all.forEach { (at, what) ->
            if (kit.hosted) rows.addView(kit.text(listOf(at, what).filter { it.isNotEmpty() }.joinToString("  "), MonoKit.SMALL_SP)
                .apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, dp(2)) })
            // On Mono the time sits small and dim over what it is.
            else rows.addView(LinearLayout(kit.context).apply {
                orientation = LinearLayout.VERTICAL
                if (at.isNotEmpty()) addView(kit.text(at, MonoKit.SMALL_SP, kit.dim).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(kit.text(what).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            }, LinearLayout.LayoutParams(-1, -2).apply { if (rows.childCount > 0) topMargin = dp(8) })
        }
    }
}

/** The latest notifications; a tap opens one. */
private class AlertsPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    private val rows = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL }
    override val view: View = titled(kit.context.getString(R.string.mono_alerts_title)).let { (frame, body) ->
        body.addView(scrolling(rows), LinearLayout.LayoutParams(-1, 0, 1f))
        frame
    }

    override fun refresh() {
        rows.removeAllViews()
        val items = host.source.notifications().take(8)
        if (items.isEmpty()) rows.addView(kit.text(kit.context.getString(R.string.mono_no_notifications), MonoKit.SMALL_SP, kit.dim))
        items.forEach { item ->
            rows.addView(kit.text(item.label, MonoKit.SMALL_SP).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, dp(3))
                kit.pressable(this, framed = false)
                setOnClickListener { item.run() }
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }
}

/** Carries on with the book read last, of one kind when [kind] is given, or opens the library when there is none. */
private fun openLastBook(context: Context, kind: Books.Format?) {
    val last = if (kind == null) Books.last(context) else Books.lastByKind(context).firstOrNull { Books.kindOf(it.first.format) == kind }
    if (last != null) ReaderActivity.open(context, last.first.uri)
    else context.startActivity(Intent(context, ReaderLibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * The books being read: the one read last by a dithered cover with its chapter and place, then the last of every
 * other kind, one line each, and a button to carry on.
 */
private class ReadPanel(kit: MonoKit, host: MonoPanelHost) : MonoPanel(kit, host) {
    private val name = kit.text("").apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; if (!kit.hosted) setTypeface(kit.face, Typeface.BOLD) }
    /** On Mono the place read to shows as a text bar: [██████░░░░] 34%. */
    private val progress = kit.TextBar()
    private val chapter = kit.text("", MonoKit.SMALL_SP, kit.dim).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val where = kit.text("", MonoKit.SMALL_SP, kit.dim).apply { maxLines = 1 }
    private val meter = kit.Meter()
    private val others = LinearLayout(kit.context).apply { orientation = LinearLayout.VERTICAL }
    private val go = kit.text("").apply {
        // Mono's plain line to tap; under another home's chrome, that home's framed button like the other panels'.
        gravity = if (kit.hosted) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
        kit.pressable(this, framed = kit.hosted)
    }
    override val view: View = titled(kit.context.getString(R.string.mono_read_title)).let { (frame, body) ->
        body.addView(scrolling(LinearLayout(kit.context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(kit.context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(Cover(), LinearLayout.LayoutParams(dp(30), dp(44)).apply { marginEnd = dp(8) })
                addView(LinearLayout(kit.context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(name)
                    addView(chapter)
                    addView(where)
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            if (kit.hosted) addView(meter, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(6); bottomMargin = dp(4) })
            else addView(progress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(6) })
            addView(others)
        }), LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(go, LinearLayout.LayoutParams(-1, dp(28)).apply { topMargin = dp(4) })
        frame
    }

    override fun refresh() {
        val context = kit.context
        val kinds = Books.lastByKind(context)
        others.removeAllViews()
        go.setOnLongClickListener { context.startActivity(Intent(context, ReaderLibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        val last = kinds.firstOrNull()
        if (last == null) {
            name.text = context.getString(R.string.mono_read_none)
            chapter.text = ""
            where.text = ""
            meter.level = -1
            progress.level = -1
            go.text = context.getString(R.string.mono_read_library)
            go.setOnClickListener { openLastBook(context, null) }
            return
        }
        val (book, place) = last
        name.text = place.title.ifBlank { book.name }
        chapter.text = place.chapterTitle.ifBlank { if (place.pages > 0) context.getString(R.string.reader_page_n, place.page + 1) else "" }
        where.text = "${kindLabel(book.format)} · ${percent(place)}%"
        meter.level = percent(place)
        progress.level = percent(place)
        if (!kit.hosted) where.text = kindLabel(book.format)
        go.text = context.getString(R.string.mono_read_continue)
        go.setOnClickListener { ReaderActivity.open(context, book.uri) }
        kinds.drop(1).forEach { (other, otherPlace) ->
            others.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(2), 0, dp(2))
                addView(kit.text(kindLabel(other.format), MonoKit.SMALL_SP).apply { maxLines = 1 },
                    LinearLayout.LayoutParams(dp(44), -2))
                addView(kit.text(otherPlace.title.ifBlank { other.name }, MonoKit.SMALL_SP).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(kit.text("${percent(otherPlace)}%", MonoKit.SMALL_SP, kit.dim).apply { maxLines = 1 },
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                kit.pressable(this, framed = false)
                setOnClickListener { ReaderActivity.open(context, other.uri) }
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun percent(place: Books.Place) = (place.fraction * 100).toInt()

    private fun kindLabel(format: Books.Format) = kit.context.getString(when (Books.kindOf(format)) {
        Books.Format.PDF -> R.string.reader_shelf_pdf
        Books.Format.TEXT -> R.string.reader_shelf_text
        Books.Format.COMIC -> R.string.reader_shelf_comic
        else -> R.string.reader_shelf_epub
    })

    /** A book's cover as a dot pattern in ink. */
    private inner class Cover : View(kit.context) {
        private val paint = Paint()
        override fun onDraw(canvas: Canvas) {
            paint.color = kit.ink
            val step = maxOf(3, dp(3))
            var y = 0
            while (y < height) {
                var x = if ((y / step) % 2 == 0) 0 else step / 2
                while (x < width) { canvas.drawRect(x.toFloat(), y.toFloat(), (x + 1).toFloat() + kit.density / 2, (y + 1).toFloat() + kit.density / 2, paint); x += step }
                y += step
            }
            if (!kit.hosted) return
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = kit.line.toFloat()
            canvas.drawRect(kit.line / 2f, kit.line / 2f, width - kit.line / 2f, height - kit.line / 2f, paint)
            paint.style = Paint.Style.FILL
        }
    }
}

/**
 * A Lua widget as a Mono panel: the same tile Terminal hosts, drawn in Mono's one ink and font, framed under its
 * name unless the widget asks to stand bare (the koi swim straight over the page).
 */
internal class LuaPanel(kit: MonoKit, host: MonoPanelHost, item: MonoLayout.Item) : MonoPanel(kit, host) {
    private val tile = ohi.andre.consolelauncher.managers.termux.TerminalLuaTile(kit.context, item.widget.orEmpty(), null) {
        ohi.andre.consolelauncher.managers.lua.LuaCanvasView.Theme(kit.ink, kit.paper, kit.ink, mono = true)
    }.apply {
        font = kit.face
        textSp = MonoKit.SMALL_SP
        fitCells = true
        chipKit = { kit }
        options = item.options
    }
    private val script = ohi.andre.consolelauncher.managers.lua.LuaWidgetManager.readScript(item.widget).orEmpty()

    // Every Mono panel wears the frame; a widget that stands bare on Terminal (the koi) is framed as the scene is,
    // with no name tab, so its drawing runs to the frame's edge.
    override val view: View = if (BARE.containsMatchIn(script)) FrameLayout(kit.context).apply {
            kit.frame(this)
            setPadding(kit.line, kit.line, kit.line, kit.line)
            addView(tile, FrameLayout.LayoutParams(-1, -1))
        }
        else titled(tile.title.lowercase(java.util.Locale.getDefault()),
            if (kit.hosted) null else kit.text("lua", MonoKit.SMALL_SP, kit.dim)).let { (frame, body) ->
            body.addView(tile, LinearLayout.LayoutParams(-1, -1)); frame
        }

    // Runs once first seen (see MonoHomeView.tick), so pages never looked at cost nothing.
    init { tile.start(item.columns, item.rows, draw = false) }

    /** Not drawn yet, or missed a refresh while off screen; catches up when next in view. */
    var stale = true
    /** Reads the phone's notifications, music or calendar, so their changes redraw it. */
    val readsData = READS_DATA.containsMatchIn(script)

    override fun refresh() = tile.resume()
    override fun tick(): Boolean = tile.tick()
    override fun release() = tile.release()

    companion object {
        private val BARE = Regex("""(?m)^--\s*bare\s*=\s*"true"""")
        private val READS_DATA = Regex("""\b(notifications|music|calendar)[:.]""")
        private val SIZE = Regex("""(?m)^--\s*size\s*=\s*"([1-4])x([1-4])"""")

        private val WIDE = Regex("""(?m)^--\s*wide\s*=\s*"([^"]*)"""")

        /** The faces a script draws only four cells wide (the cat's room). */
        fun wideFaces(script: String?): Set<String> =
            WIDE.find(script.orEmpty())?.groupValues?.get(1)?.split('|')?.map { it.trim() }?.toSet().orEmpty()

        /** The sizes a widget takes on Mono: none smaller than the one its script asks for. */
        fun sizes(script: String?): List<Pair<Int, Int>> {
            val least = SIZE.find(script.orEmpty())?.groupValues?.let { it[1].toInt() to it[2].toInt() } ?: (2 to 2)
            return MonoLayout.Kind.LUA.sizes.filter { it.first >= least.first && it.second >= least.second }
                .ifEmpty { listOf(MonoLayout.Kind.LUA.sizes.last()) }
        }
    }
}

/** Lays its children out left to right, wrapping to a new line when one would not fit. */
internal class ChipFlow(context: Context, private val gap: Int, private val rowGap: Int = gap) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var line = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + child.measuredWidth > inner) { x = 0; y += line + rowGap; line = 0 }
            x += child.measuredWidth + gap
            line = max(line, child.measuredHeight)
        }
        setMeasuredDimension(width, y + line + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val inner = r - l - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var line = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (x > 0 && x + child.measuredWidth > inner) { x = 0; y += line + rowGap; line = 0 }
            child.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + child.measuredWidth, paddingTop + y + child.measuredHeight)
            x += child.measuredWidth + gap
            line = max(line, child.measuredHeight)
        }
    }
}
