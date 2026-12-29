package ohi.andre.consolelauncher.mono

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.RetuiThemeBridge
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.settings.MonoMode
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.presentation.DualScreen
import ohi.andre.consolelauncher.tuils.CommandRun
import ohi.andre.consolelauncher.tuils.LauncherFontScale
import kotlin.math.roundToInt

/**
 * Mono mode's home, laid out like a PDA: a header, the panels on a four-column grid (see [MonoLayout]), the
 * command line with its suggestions and answers opening above it, and icons on that line for the apps, the widgets,
 * a new panel and the settings. Panels are built when the home is shown and released when it is left ([start], [stop]).
 */
@SuppressLint("ViewConstructor")
class MonoHomeView(context: Context, private val source: Source) : FrameLayout(context) {
    /** The launcher's double tap, for double taps on the home's free space (gaps, display-only panels, the status line). */
    var doubleTap: ohi.andre.consolelauncher.managers.modes.HomeDoubleTap? = null

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        doubleTap?.watch(this, ev)
        return super.dispatchTouchEvent(ev)
    }

    /** What the home shows and what its keys do, supplied by the launcher. */
    class Source(
        val directory: () -> String,
        val weather: () -> String?,
        /** The weather's symbol code, which picks the scene. */
        val weatherSymbol: () -> String?,
        val music: () -> Music?,
        val notifications: () -> List<Action>,
        val reminders: () -> List<String>,
        /** The running or paused timer and stopwatch, already worded; empty when neither is set. */
        val clock: () -> List<String>,
        /** The app tabs: the most used first, then one per app group. */
        val appTabs: () -> List<Tab>,
        /** Runs a command without opening the output panel. */
        val run: (String) -> Unit,
        val openApps: () -> Unit,
        val openWidgets: () -> Unit,
        val openSettings: () -> Unit
    )
    class Music(val title: String, val artist: String?, val playing: Boolean)
    class Action(val label: String, val run: () -> Unit)
    class Tab(val name: String, val apps: List<Action>)

    private companion object {
        /** A page swiped to catches up this long after it lands, so a quick run through the pages doesn't stop at each. */
        const val PAGE_CATCH_UP_MS = 600L
        /** Panel state that outlives a visit and the layout being rebuilt, such as the selected app tab. */
        val panelState = HashMap<String, String>()
        const val ANSWER_WINDOW_MS = 4_000L
        const val QUIET_CLOSE_MS = 2_500L
        const val OUTPUT_LINES = 200
    }

    private val ink = MonoMode.ink()
    private val paper = MonoMode.paper()
    private val face: Typeface = runCatching { Typeface.createFromAsset(context.assets, MonoMode.FACE_ASSET) }
        .getOrDefault(Typeface.MONOSPACE)
    private val kit = MonoKit(context, ink, paper, face)
    private val handler = Handler(Looper.getMainLooper())

    private val panelHost = MonoPanelHost(source, panelState, { text -> prefill(text) })
    private val panels = ArrayList<MonoPanel>()
    private var started = false

    /** Where the pages or the scrolling column of panels go. */
    private val panelArea = FrameLayout(context)
    private var pages: List<List<MonoLayout.Item>> = MonoLayout.DEFAULT
    private var pager: Pager? = null
    private val dots = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        // Holding the numbers adds or removes a page.
        setOnLongClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); choosePages(); true }
    }
    private val terms = MonoTerms(context)
    /** The terminal lifted over the home to type into, and the frame it came from. */
    private var lifted: MonoTermPanel? = null
    private var liftedFrom: ViewGroup? = null
    /** Where each terminal sits in [pages], to keep its window there. */
    private val termSlots = HashMap<MonoTermPanel, Pair<Int, Int>>()
    private var fnKeys = false
    /** The terminal key band, under a lifted terminal. */
    private val keyBand: View = android.view.LayoutInflater.from(context).inflate(R.layout.termux_special_keys, null).apply {
        setBackgroundColor(paper)
    }
    private val liftSpot = FrameLayout(context)
    /** Covers the whole home, above the keyboard, while a terminal is lifted. */
    private val liftLayer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(paper)
        isClickable = true
        visibility = GONE
        setPadding(dp(6), dp(6), dp(6), dp(6))
        addView(liftSpot, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(keyBand, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }
    private val outputCommand = kit.text("").apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val outputLines = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val outputScroll = CappedScroll().apply { isVerticalScrollBarEnabled = false; addView(outputLines) }
    /** How many lines of the answer are past the limit and not shown. */
    private var outputCut = 0
    /** A command's answer, on the paper over the panels' foot: its name and a close, the command, then the answer dim. */
    private val outputPanel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(paper)
        setPadding(0, dp(12), 0, dp(16))
        visibility = GONE
        isClickable = true
        addView(kit.ruleHeader(context.getString(R.string.mono_output_title)).apply {
            addView(kit.text("[x]", MonoKit.SMALL_SP, kit.dim).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                contentDescription = context.getString(R.string.mono_output_close)
                kit.pressable(this, framed = false)
                setOnClickListener { dismissOutput() }
            }, LinearLayout.LayoutParams(-2, dp(28)).apply { marginStart = dp(8) })
        })
        addView(outputCommand, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        addView(outputScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    }
    private val statusTime = kit.text("", MonoKit.SMALL_SP, kit.dim)
    private val statusSignal = kit.icon(MonoKit.Icons.SIGNAL, android.content.res.ColorStateList.valueOf(kit.dim)).apply { isDuplicateParentStateEnabled = false }
    private val statusBattery = BatteryGlyph()
    private val chooser = FrameLayout(context).apply {
        visibility = GONE
        isClickable = true
        // The home stays in sight behind a menu, faded to a quarter.
        setBackgroundColor(paper and 0x00FFFFFF or 0xBF000000.toInt())
        setOnClickListener { visibility = GONE }
    }

    /** The input line; the launcher wires its suggestions and commands to these. */
    val input = ohi.andre.consolelauncher.tuils.OutlineEditText(context).apply {
        background = null
        isSingleLine = true
        includeFontPadding = false
        setPadding(0, 0, 0, 0)
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
        if (android.os.Build.VERSION.SDK_INT >= 29) textCursorDrawable = GradientDrawable().apply { setColor(ink); setSize(dp(9), dp(18)) }
    }
    val prefix = kit.text("$")
    /** A block cursor after the prompt while the line is idle; it blinks at the system's animation pace. */
    private val idleCursor = View(context).apply { setBackgroundColor(ink) }
    private val blink = object : Runnable {
        override fun run() {
            val scale = runCatching { android.provider.Settings.Global.getFloat(context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
            idleCursor.removeCallbacks(this)
            if (scale <= 0f || !started) { idleCursor.alpha = 1f; return }
            idleCursor.alpha = if (idleCursor.alpha > 0f) 0f else 1f
            idleCursor.postDelayed(this, (550 * scale).toLong())
        }
    }
    private fun showIdleCursor() {
        idleCursor.visibility = if (!input.hasFocus() && input.text.isNullOrEmpty()) VISIBLE else GONE
    }

    /** Mono's look for the input line; call again after the terminal has styled it its own way. */
    fun styleInput() {
        input.typeface = face
        LauncherFontScale.setBaseSize(input, MonoKit.BASE_SP, LauncherFontScale.offsetSp())
        input.setTextColor(ink)
        input.setHintTextColor(kit.dim)
        input.setHint(R.string.mono_prompt_hint)
        input.setShadowLayer(0f, 0f, 0f, 0)
        RetuiThemeBridge.applyToKeyboardInput(input, source.directory(), "launcher")
        prefix.typeface = face
        LauncherFontScale.setBaseSize(prefix, MonoKit.BASE_SP, LauncherFontScale.offsetSp())
        // The prompt is a bold ink sign at the start of the line.
        prefix.setTypeface(face, Typeface.BOLD)
        prefix.setTextColor(ink)
        prefix.background = null
        prefix.gravity = Gravity.CENTER_VERTICAL
        prefix.minWidth = 0
        prefix.maxLines = 1
        prefix.setShadowLayer(0f, 0f, 0f, 0)
    }
    val submit = android.widget.ImageView(context).apply { visibility = GONE }
    /** Where the search suggestions go: above the command line, over the panels, only while typing. */
    /** The pieces the settings page's preview can light: the status strip, the panels and the page dots. */
    val editParts: Map<String, View> get() = mapOf("mono" to statusStrip, "panels" to panelsFrame, "pages" to dots)

    val results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
    private val resultsScroll = CappedScroll().apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        setBackgroundColor(paper)
        addView(results)
        visibility = GONE
    }
    /** The panels fade into the paper above the suggestions. */
    private val resultsFade = View(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(paper and 0x00FFFFFF, paper))
        visibility = GONE
    }
    /** Paper under the suggestions, as tall as the command line is lifted: it covers the panels down to the keyboard. */
    private val liftSpace = View(context).apply { setBackgroundColor(paper); isClickable = true }
    private var keyboardShown = false
    private val statusStrip = NotchRow()
    private val answers = LinearLayout(context)
    private val commandLine = LinearLayout(context)
    private var layoutNow: DualScreen.Layout = DualScreen.Layout.Phone
    /** Moves the command line, or with `duo` on the whole home, to the other screen. Only shown when split. */
    private val swapKey = kit.text(">>").apply {
        gravity = Gravity.CENTER
        setPadding(dp(10), 0, dp(10), 0)
        // Part of the command line's frame: flush with its right edge, set off by a rule on its left.
        kit.pressable(this, framed = false)
        foreground = android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.ColorDrawable(kit.hair))).apply {
            setLayerGravity(0, Gravity.START or Gravity.FILL_VERTICAL)
            setLayerWidth(0, kit.thin)
        }
        setOnClickListener {
            // A phone held sideways moves the command line to its other half; split screens swap screens.
            if (layoutNow == DualScreen.Layout.Phone) {
                ohi.andre.consolelauncher.UIManager.saveInputSide(context, DualScreen.other(ohi.andre.consolelauncher.UIManager.savedInputSide(context)))
                post { arrange() }
            } else DualScreen.swap(this@MonoHomeView, layoutNow)
        }
    }
    /** Where each page's left and right panels sit in the two sections, on a phone held sideways. */
    private val leftSlot = View(context)
    private val rightSlot = View(context)
    private val rightTop = View(context)
    /** Each page's two halves, so the gap between them can follow the gap between the sections. */
    private val pageHalves = ArrayList<LinearLayout>()
    private var sidewaysHost: SidewaysHost? = null

    /**
     * A phone held sideways: two sections side by side, one of them with the command line, with each page's panels laid
     * across both. The pages stay one view so a swipe moves both halves.
     */
    private inner class SidewaysHost(val row: LinearLayout) : FrameLayout(context) {
        init {
            addView(panelArea, LayoutParams(0, 0))
            addView(answers, LayoutParams(0, 0))
            // On top: the command line rises over the panels with the keyboard.
            addView(row, LayoutParams(-1, -1))
        }

        private fun bounds(view: View): android.graphics.Rect {
            val rect = android.graphics.Rect(0, 0, view.width, view.height)
            if (view.isAttachedToWindow && view.parent != null) offsetDescendantRectToMyCoords(view, rect)
            return rect
        }

        /** Where the pages and the answers go, from the last layout of the two sections. */
        private val pagesRect = android.graphics.Rect()
        private val answersRect = android.graphics.Rect()

        private fun exactly(view: View, rect: android.graphics.Rect) = view.measure(
            MeasureSpec.makeMeasureSpec(rect.width().coerceAtLeast(0), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(rect.height().coerceAtLeast(0), MeasureSpec.EXACTLY))

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // Only the sections size this view; the pages and answers are measured at their known places, never at
            // zero, or every pass would resize the panels and they would never settle.
            row.measure(widthMeasureSpec, heightMeasureSpec)
            setMeasuredDimension(row.measuredWidth, row.measuredHeight)
            exactly(panelArea, pagesRect)
            exactly(answers, answersRect)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            row.layout(0, 0, r - l, b - t)
            val left = bounds(leftSlot)
            val right = bounds(rightSlot)
            val (pagesLeft, pagesRight) = if (left.left <= right.left) left to right else right to left
            val gap = (pagesRight.left - pagesLeft.right).coerceAtLeast(0)
            var again = false
            pageHalves.forEach { halves ->
                val second = halves.getChildAt(1)?.layoutParams as? LinearLayout.LayoutParams ?: return@forEach
                if (second.marginStart != gap) { second.marginStart = gap; again = true }
            }
            // Both halves end level, above the command line.
            val pages = android.graphics.Rect(pagesLeft.left, minOf(left.top, right.top), pagesRight.right, minOf(left.bottom, right.bottom))
            // Answers and suggestions open over the command line's section.
            val answersAt = bounds(rightSlot)
            // The keyboard leaves too little of it for the suggestions: they go up over the status strip as well.
            if (liftSpace.layoutParams.height > 0) answersAt.top = 0
            if (pages != pagesRect || answersAt != answersRect) {
                pagesRect.set(pages); answersRect.set(answersAt)
                exactly(panelArea, pagesRect); exactly(answers, answersRect)
            }
            panelArea.layout(pagesRect.left, pagesRect.top, pagesRect.right, pagesRect.bottom)
            answers.layout(answersRect.left, answersRect.top, answersRect.right, answersRect.bottom)
            if (again) post { requestLayout() }
        }
    }
    private val mainBezel = bezel()
    private val pagesBezel = bezel()
    private val inputBezel = bezel()
    private var arrangedAs: Any? = null
    private val onScreensChanged: () -> Unit = { post { arrange() } }
    /** No rule under the status strip on Mono's open page; kept so every layout places the same pieces. */
    private val statusRule = View(context).apply { visibility = GONE }
    private val panelsFrame = FrameLayout(context)

    private val tickRect = android.graphics.Rect()
    private var layoutWaits = 0
    private val tick = object : Runnable {
        override fun run() {
            var fast = false
            var seen = false
            refreshStatus()
            // Only what is on screen: a page swiped away waits, and catches up when it comes back (see Pager.go).
            panels.forEach { panel ->
                if (!panel.view.isShown || !panel.view.getGlobalVisibleRect(tickRect)) return@forEach
                seen = true
                if (panel is LuaPanel && panel.stale) catchUp(panel)
                if (panel.tick()) fast = true
            }
            // Just built and not laid out yet: look again shortly, so the first page doesn't wait for the slow tick.
            val waiting = !seen && panels.isNotEmpty() && layoutWaits++ < 20
            if (seen) layoutWaits = 0
            handler.postDelayed(this, if (waiting) 100L else if (fast) 1_000L else ohi.andre.consolelauncher.managers.termux.untilTick(10_000L))
        }
    }

    init {
        setBackgroundColor(paper)
        isClickable = true
        // Home holds the focus itself, so the input line only takes it (and the keyboard) when tapped.
        isFocusable = true
        isFocusableInTouchMode = true
        // Focusable with no background of its own, so Android would otherwise wash it grey as "focused".
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        addView(mainBezel, LayoutParams(-1, -1).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
        addView(liftLayer, LayoutParams(-1, -1))
        addView(chooser, LayoutParams(-1, -1))
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            // The keyboard lifts the command line and what opens over it; the panels stay where they are.
            // The top keeps no room for the status bar or the camera cutout: the page squares sit near the edge,
            // with only the home's own margin above them.
            windowInsets = intArrayOf(bars.left, 0, bars.right, bars.bottom)
            keyboardHeight = ime.bottom
            // The status row sits up in the top band, beside the camera cutout on the screen's top edge.
            val cutout = if (android.os.Build.VERSION.SDK_INT >= 29) insets.toWindowInsets()?.displayCutout?.boundingRectTop
                else insets.displayCutout?.boundingRects?.firstOrNull { it.top <= 0 }
            statusStrip.cutout = cutout?.takeIf { !it.isEmpty }
            applyInsetPadding()
            // Putting the keyboard away with nothing typed means done searching: close the suggestions too.
            val imeShown = ime.bottom > 0
            if (keyboardShown && !imeShown && input.text.isNullOrEmpty()) post { closeInput() }
            keyboardShown = imeShown
            liftForKeyboard()
            insets
        }

        // Status strip: the page numbers (the current one bold and underlined), then the signal, the time and the
        // battery, dim.
        statusStrip.addView(dots, LayoutParams(-2, dp(28)))
        statusStrip.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(statusSignal, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(10) })
            addView(statusTime, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
            addView(statusBattery, LinearLayout.LayoutParams(dp(22), dp(11)))
        }, LayoutParams(-2, dp(28)))

        // Answers and suggestions open over the panels' bottom edge, or fill the input screen when split.
        answers.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            addView(outputPanel, LinearLayout.LayoutParams(-1, -2))
            addView(resultsFade, LinearLayout.LayoutParams(-1, dp(24)))
            addView(resultsScroll, LinearLayout.LayoutParams(-1, -2))
            addView(liftSpace, LinearLayout.LayoutParams(-1, 0))
        }

        // The command line: one for every page, outside the pager.
        commandLine.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // One hairline above it, nothing else.
            background = MonoKit.overline(kit.hair, kit.thin)
            setPadding(0, kit.thin, 0, 0)
            addView(prefix, LinearLayout.LayoutParams(-2, -1))
            addView(idleCursor, LinearLayout.LayoutParams(dp(8), dp(16)).apply { marginStart = dp(10) })
            addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10); marginEnd = dp(10) })
            addView(submit)
            listOf<Triple<Int, Int, () -> Unit>>(
                Triple(R.drawable.ic_menu, R.string.mono_bar_apps) { source.openApps() },
                Triple(R.drawable.ic_toolbar_widgets_24, R.string.mono_bar_widgets) { source.openWidgets() },
                Triple(R.drawable.ic_workspace_add_24, R.string.mono_add_title) { addToPage() },
                Triple(R.drawable.remember_ic_settings, R.string.mono_bar_settings) { source.openSettings() }
            ).forEach { (icon, label, run) ->
                addView(android.widget.ImageView(context).apply {
                    setImageResource(icon)
                    setColorFilter(ink)
                    contentDescription = context.getString(label)
                    setPadding(dp(10), dp(12), dp(10), dp(12))
                    kit.pressable(this, framed = false)
                    // Search gives way to what the icon opens.
                    setOnClickListener { closeInput(); run() }
                }, LinearLayout.LayoutParams(dp(36), -1))
            }
            addView(swapKey, LinearLayout.LayoutParams(-2, -1))
            setOnClickListener { input.requestFocus(); showKeyboard() }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { liftForKeyboard() } }
        }

        arrange()

        styleInput()
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = showIdleCursor()
        })
        input.setOnFocusChangeListener { _, focused ->
            showResults(focused)
            showIdleCursor()
            if (focused) input.post { RetuiThemeBridge.sendToKeyboard(context, input, source.directory(), "launcher") }
        }
    }


    /** A screen's column, on the open paper with a wide margin: no bezel around it. */
    private fun bezel() = FrameLayout(context).apply {
        addView(FrameLayout(context).apply {
            setPadding(dp(16), dp(16), dp(16), dp(8))
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }, LayoutParams(-1, -1))
        }, LayoutParams(-1, -1))
    }
    /** The space between the status strip and the panels, as between panels. */
    private val panelsTop get() = dp(18)
    private fun columnOf(bezel: FrameLayout) = (bezel.getChildAt(0) as FrameLayout).getChildAt(0) as LinearLayout

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        DualScreen.listen(onScreensChanged)
        (parent as? View)?.addOnLayoutChangeListener(onParentLayout)
    }

    /** The system bars and cutout around the window, as left, top, right, bottom. */
    private var windowInsets = IntArray(4)
    /** The keyboard's height from the window's bottom, 0 while it is away. */
    private var keyboardHeight = 0
    private val lineRect = android.graphics.Rect()

    /**
     * Keeps what is typed into above the keyboard without laying the panels out again: while searching, the command
     * line and its suggestions rise over them; a lifted terminal gets the room that is left.
     */
    private fun liftForKeyboard() {
        val keyboard = (keyboardHeight - ((parent as? View)?.paddingBottom ?: 0)).coerceAtLeast(0)
        val under = dp(6) + (keyboard - paddingBottom).coerceAtLeast(0)
        if (liftLayer.paddingBottom != under) liftLayer.setPadding(dp(6), dp(6), dp(6), under)
        var lift = 0
        if (keyboard > 0 && resultsScroll.visibility == VISIBLE && commandLine.isAttachedToWindow) {
            lineRect.set(0, 0, commandLine.width, commandLine.height)
            offsetDescendantRectToMyCoords(commandLine, lineRect)
            lift = (lineRect.bottom + dp(14) - (height - keyboard)).coerceAtLeast(0)
        }
        commandLine.translationY = -lift.toFloat()
        // Held sideways the suggestions need all the room above the line, on plain paper; else the panels fade out.
        val covers = lift > 0 && sidewaysHost != null
        answers.setBackgroundColor(if (covers) paper else android.graphics.Color.TRANSPARENT)
        answers.isClickable = covers
        resultsFade.visibility = if (covers) GONE else resultsScroll.visibility
        if (liftSpace.layoutParams.height != lift) { liftSpace.layoutParams.height = lift; liftSpace.requestLayout() }
    }
    private val onParentLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyInsetPadding() }

    /**
     * Pads by the insets the parent has not already taken. The launcher's root pads its sides and bottom for the
     * system bars and cutout itself, so padding by the full insets again doubled them: in landscape the camera
     * cutout's band came out twice as wide.
     */
    private fun applyInsetPadding() {
        val host = parent as? View
        val pad = intArrayOf(
            (windowInsets[0] - (host?.paddingLeft ?: 0)).coerceAtLeast(0),
            (windowInsets[1] - (host?.paddingTop ?: 0)).coerceAtLeast(0),
            (windowInsets[2] - (host?.paddingRight ?: 0)).coerceAtLeast(0),
            (windowInsets[3] - (host?.paddingBottom ?: 0)).coerceAtLeast(0))
        if (pad[0] == paddingLeft && pad[1] == paddingTop && pad[2] == paddingRight && pad[3] == paddingBottom) return
        setPadding(pad[0], pad[1], pad[2], pad[3])
        post { arrange() }
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { arrange() }
    }

    /**
     * Lays the home out for one screen or two. Split, the pages (with the status strip) take one
     * screen and the command line with its answers and suggestions the other; with `duo left`/`duo right` the
     * whole phone layout moves to that screen. The swap key flips either.
     */
    /** The extra room the user set above and below the home, in dp. */
    private fun padTop() = LauncherSettings.get(Behavior.mono_padding_top)?.trim()?.toIntOrNull()?.coerceIn(0, 64) ?: 0
    private fun padBottom() = LauncherSettings.get(Behavior.mono_padding_bottom)?.trim()?.toIntOrNull()?.coerceIn(0, 64) ?: 0

    /** Whether the pages were built in halves, for a phone held sideways. */
    private var builtSplitPages = false

    private fun arrange() {
        if (started && pager != null && DualScreen.splitsPages(this) != builtSplitPages) { stop(); start() }
        val layout = DualScreen.layout(this)
        val sideways = builtSplitPages
        val inputLeft = ohi.andre.consolelauncher.UIManager.savedInputSide(context) == DualScreen.LEFT
        val key = listOf(layout, width, paddingLeft, paddingRight, sideways, inputLeft, padTop(), padBottom())
        if (key == arrangedAs) return
        arrangedAs = key
        layoutNow = layout
        val pieces = listOf(statusStrip, statusRule, panelsFrame, panelArea, answers, commandLine,
            leftSlot, rightSlot, rightTop)
        pieces.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        // A column's top margin; the one column of a phone held upright starts at the screen's top edge.
        // The user's own room above and below comes on top of either.
        fun top(bezel: FrameLayout, flush: Boolean) =
            (bezel.getChildAt(0) as View).setPadding(dp(16), (if (flush) 0 else dp(16)) + dp(padTop()), dp(16), dp(8) + dp(padBottom()))
        listOf(mainBezel, pagesBezel, inputBezel).forEach { top(it, false) }
        sidewaysHost?.let { (it.parent as? ViewGroup)?.removeView(it); it.row.removeAllViews() }
        sidewaysHost = null
        showDots()
        listOf(mainBezel, pagesBezel, inputBezel).forEach { columnOf(it).removeAllViews(); (it.parent as? ViewGroup)?.removeView(it) }
        val margin = dp(6)
        // Pane edges in this view's content area, which starts after the system bar padding.
        fun pane(left: Int, right: Int, bezel: FrameLayout) {
            // Panes stay inside the padding, which keeps them off the camera cutout and system bars.
            val from = maxOf(left, paddingLeft) - paddingLeft + margin
            val to = minOf(right, width - paddingRight) - paddingLeft - margin
            addView(bezel, 0, LayoutParams(maxOf(0, to - from), -1).apply { setMargins(from, margin, 0, margin) })
        }
        fun phoneColumn(column: LinearLayout) {
            // Up in the top band: the row lays itself out around the cutout (see NotchRow).
            column.addView(statusStrip, LinearLayout.LayoutParams(-1, -2))
            column.addView(statusRule, LinearLayout.LayoutParams(-1, kit.line))
            panelsFrame.addView(panelArea, LayoutParams(-1, -1))
            panelsFrame.addView(answers, LayoutParams(-1, -1))
            column.addView(panelsFrame, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = panelsTop })
            column.addView(commandLine, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = panelsTop })
        }
        /**
         * A phone held sideways: one frame, as in portrait, holding two sections side by side (see [SidewaysHost]).
         * With no frame edge between them, panels slide across the middle cleanly while swiping between pages.
         */
        fun sidewaysSections() {
            // The status strip runs across the whole frame, over both sections. It takes no height of its own: the
            // sections start under it, and the suggestions can open over it.
            val frame = columnOf(mainBezel)
            frame.addView(statusStrip, LinearLayout.LayoutParams(-1, dp(28)).apply { bottomMargin = -dp(28) })
            frame.addView(statusRule, LinearLayout.LayoutParams(-1, kit.line))
            val open = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            open.addView(leftSlot, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = panelsTop })
            val line = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            line.addView(rightSlot, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = panelsTop })
            line.addView(commandLine, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = panelsTop })
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(28), 0, 0) }
            row.addView(if (inputLeft) line else open, LinearLayout.LayoutParams(0, -1, 1f))
            row.addView(if (inputLeft) open else line, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(20) })
            val host = SidewaysHost(row)
            sidewaysHost = host
            frame.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(mainBezel, 0, LayoutParams(-1, -1).apply { setMargins(margin, margin, margin, margin) })
        }
        when (layout) {
            DualScreen.Layout.Phone -> {
                swapKey.visibility = if (sideways) VISIBLE else GONE
                swapKey.text = if (inputLeft) ">>" else "<<"
                if (sideways) sidewaysSections()
                else {
                    phoneColumn(columnOf(mainBezel))
                    top(mainBezel, true)
                    addView(mainBezel, 0, LayoutParams(-1, -1).apply { setMargins(margin, 0, margin, margin) })
                }
            }
            is DualScreen.Layout.OneSide -> {
                swapKey.visibility = VISIBLE
                swapKey.text = if (layout.side == DualScreen.LEFT) ">>" else "<<"
                phoneColumn(columnOf(mainBezel))
                top(mainBezel, true)
                if (layout.side == DualScreen.LEFT) pane(0, layout.split.start, mainBezel) else pane(layout.split.end, width, mainBezel)
            }
            is DualScreen.Layout.Both -> {
                swapKey.visibility = VISIBLE
                val inputLeft = layout.inputSide == DualScreen.LEFT
                swapKey.text = if (inputLeft) ">>" else "<<"
                val pages = columnOf(pagesBezel)
                pages.addView(statusStrip, LinearLayout.LayoutParams(-1, dp(28)))
                pages.addView(statusRule, LinearLayout.LayoutParams(-1, kit.line))
                panelsFrame.addView(panelArea, LayoutParams(-1, -1))
                pages.addView(panelsFrame, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = panelsTop })
                val inputs = columnOf(inputBezel)
                inputs.addView(answers, LinearLayout.LayoutParams(-1, 0, 1f))
                inputs.addView(commandLine, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = panelsTop })
                if (inputLeft) { pane(0, layout.split.start, inputBezel); pane(layout.split.end, width, pagesBezel) }
                else { pane(0, layout.split.start, pagesBezel); pane(layout.split.end, width, inputBezel) }
            }
        }
    }

    private fun refreshStatus() {
        statusTime.text = java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm",
            java.util.Locale.US).format(java.util.Date())
        statusBattery.level = runCatching {
            val status = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val level = status?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = status?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level < 0 || scale <= 0) -1 else level * 100 / scale
        }.getOrDefault(-1)
        // The bars are dim, and fainter still with no network.
        val online = runCatching {
            (context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetwork != null
        }.getOrDefault(false)
        statusSignal.colors = android.content.res.ColorStateList.valueOf(if (online) kit.dim else kit.faint)
        statusSignal.invalidate()
    }

    /**
     * The status row: the page numbers on the left, the signal, time and battery on the right. Held upright, it sits in
     * the screen's top band and keeps both groups clear of a camera cutout on the top edge: a notch in the middle
     * leaves them at the sides, one to a side moves the group on that side past it, and when they cannot both fit
     * beside it the row drops below it. With no cutout it keeps a small margin from the top.
     */
    private inner class NotchRow : ViewGroup(context) {
        /** The cutout on the screen's top edge, in window pixels, as last handed to the home; null when there is none. */
        var cutout: android.graphics.Rect? = null
            set(value) { if (field != value) { field = value; requestLayout() } }
            // Read from the window as it is now: a handed-down copy can lag a change of cutout.
            get() {
                val now = if (android.os.Build.VERSION.SDK_INT >= 29) rootWindowInsets else null
                return if (now == null) field else now.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty }
            }
        private val clear get() = dp(6)
        private val spot = android.graphics.Rect()
        /**
         * The cutout in this row's coordinates as if the user's room above (mono_padding_top) were 0: the row lays
         * itself out in the top band as usual, and the room above then moves all of it down.
         */
        private fun local(): android.graphics.Rect? {
            val c = cutout ?: return null
            // Its place in the home, not where it is drawn: the settings page draws the home smaller and moved up.
            spot.setEmpty()
            (rootView as ViewGroup).offsetDescendantRectToMyCoords(this, spot)
            return android.graphics.Rect(c).apply { offset(-spot.left, -spot.top + dp(padTop())) }
        }
        /** The room above has moved the groups below the cutout's bottom, so they no longer step around it. */
        private fun past(notch: android.graphics.Rect) = maxOf(notch.centerY(), dp(14)) - dp(14) + dp(padTop()) >= notch.bottom
        /** Where the two groups go across the row: left group's start, right group's end; null when they don't fit. */
        private fun across(w: Int, left: Int, right: Int, notch: android.graphics.Rect?): Pair<Int, Int>? {
            var start = 0
            var end = w
            if (notch != null && notch.right > 0 && notch.left < w) {
                if (left > notch.left - clear) start = notch.right + clear
                if (w - right < notch.right + clear) end = notch.left - clear
                // Pushed into each other (a notch in the way of both), or off the row.
                if (start + left + dp(16) > end - right || end - right < 0 || start + left > w) return null
            }
            return start to end
        }
        private var below = false

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            for (i in 0 until childCount) measureChild(getChildAt(i), widthMeasureSpec, heightMeasureSpec)
            val line = dp(28)
            val h = when {
                MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
                // Upright with no cutout: a small margin above the row.
                cutout == null -> dp(8) + line
                else -> {
                    val notch = local()
                    val bottom = (notch?.bottom ?: 0).coerceAtLeast(0)
                    below = notch != null && !past(notch) && across(w, getChildAt(0).measuredWidth, getChildAt(1).measuredWidth, notch) == null
                    if (below) bottom + line else maxOf(bottom, line)
                }
            }
            setMeasuredDimension(w, h)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l
            val h = b - t
            val left = getChildAt(0)
            val right = getChildAt(1)
            // Only the upright phone column lets the row size itself; other layouts give it a fixed strip.
            val upright = layoutParams?.height == LayoutParams.WRAP_CONTENT
            val notch = if (upright) local() else null
            val fits = across(w, left.measuredWidth, right.measuredWidth, notch?.takeIf { !past(it) })
            // Measured before it was placed: once it knows where it is, measure again.
            if ((notch != null && (fits == null) != below) || (notch != null && h != expected(w, notch))) { post { requestLayout() } }
            val (start, end) = if (fits == null || below) 0 to w else fits
            val centre = when {
                !upright -> h / 2
                notch == null -> dp(8) + dp(28) / 2
                below -> notch.bottom.coerceAtLeast(0) + dp(28) / 2
                else -> maxOf(notch.centerY(), dp(14))
            }
            left.layout(start, centre - left.measuredHeight / 2, start + left.measuredWidth, centre + left.measuredHeight / 2 + left.measuredHeight % 2)
            right.layout(end - right.measuredWidth, centre - right.measuredHeight / 2, end, centre + right.measuredHeight / 2 + right.measuredHeight % 2)
        }

        private fun expected(w: Int, notch: android.graphics.Rect): Int {
            val bottom = notch.bottom.coerceAtLeast(0)
            return if (below) bottom + dp(28) else maxOf(bottom, dp(28))
        }
    }

    /** The battery as a hairline cell filled to the level, with a nub, in the dim ink. */
    private inner class BatteryGlyph : View(context) {
        var level = -1
            set(value) { field = value; invalidate() }
        private val paint = android.graphics.Paint()

        override fun onDraw(canvas: android.graphics.Canvas) {
            val l = kit.thin.toFloat()
            val nub = dp(2).toFloat()
            val w = width - nub - l
            paint.color = kit.dim
            canvas.drawRect(0f, 0f, w, height.toFloat(), paint)
            canvas.drawRect(w + l, height * 0.3f, width.toFloat(), height * 0.7f, paint)
            paint.color = paper
            canvas.drawRect(l, l, w - l, height - l, paint)
            paint.color = kit.dim
            val fill = if (level < 0) 0f else (w - l * 4) * level / 100f
            canvas.drawRect(l * 2, l * 2, l * 2 + fill, height - l * 2, paint)
        }
    }

    /** Builds the panels from the layout settings and starts them; the home is being shown. */
    fun start() {
        // The room above and below may have changed in the settings meanwhile.
        post { arrange() }
        if (started) { refresh(); return }
        started = true
        pages = MonoLayout.parse(LauncherSettings.get(Behavior.mono_layout))
        val paged = LauncherSettings.get(Behavior.mono_layout_style)?.trim()?.lowercase(java.util.Locale.ROOT) != "scroll"
        var tile = 0
        /** Puts [items] of [page] on [grid], [rowOffset] rows down; [indices] are their places in the page. */
        fun fill(grid: GridBox, page: Int, items: List<MonoLayout.Item>, rowOffset: Int, indices: List<Int> = items.indices.toList()) {
            MonoLayout.place(items).forEachIndexed { at, spot ->
                val index = indices[at]
                val item = spot.item
                val panel = when (item.kind) {
                    MonoLayout.Kind.TERM -> MonoTermPanel(kit, panelHost, terms, item, tile++, termEvents).also { termSlots[it] = page to index }
                    MonoLayout.Kind.LUA -> LuaPanel(kit, panelHost, item)
                    else -> MonoPanel.create(item.kind, kit, panelHost)
                }
                panels += panel
                grid.put(HoldFrame(panel.view) { hold(page, index, panel) }, spot.column, rowOffset + spot.row, item.columns, item.rows)
            }
        }
        /** The add slot goes in the first 2×2 gap beside the panels, or else below them. */
        fun slot(grid: GridBox, page: Int, items: List<MonoLayout.Item>, rowOffset: Int, below: Boolean) {
            val gap = gapIn(items)
            if (gap != null) grid.put(addSlot(page, gap = true), gap.column, rowOffset + gap.row, 2, 2)
            else if (below) grid.putSlot(addSlot(page))
        }
        builtSplitPages = paged && DualScreen.splitsPages(this)
        pageHalves.clear()
        if (paged) {
            val pagerView = Pager()
            pages.forEachIndexed { page, items ->
                if (builtSplitPages) {
                    // A phone held sideways: the page's panels in two halves side by side, in their saved order.
                    val (leftAt, rightAt) = MonoLayout.halves(items)
                    val halves = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    pageHalves += halves
                    for ((n, at) in listOf(leftAt, rightAt).withIndex()) {
                        val part = at.map { items[it] }
                        val grid = GridBox(fill = true, pageRows = MonoLayout.HALF_ROWS)
                        fill(grid, page, part, 0, at)
                        grid.rows = MonoLayout.height(part)
                        // The add slot goes in the right half, where a page has room left.
                        if (n == 1) slot(grid, page, part, 0, grid.rows < MonoLayout.HALF_ROWS)
                        halves.addView(grid, LinearLayout.LayoutParams(0, -1, 1f).apply { if (n == 1) marginStart = dp(20) })
                    }
                    pagerView.addView(halves)
                } else {
                    val grid = GridBox(fill = true)
                    fill(grid, page, items, 0)
                    grid.rows = MonoLayout.height(items)
                    slot(grid, page, items, 0, grid.rows < MonoLayout.PAGE_ROWS)
                    pagerView.addView(grid)
                }
            }
            pager = pagerView
            panelArea.addView(pagerView, LayoutParams(-1, -1))
            pagerView.go(panelState["page"]?.toIntOrNull() ?: 0, animate = false)
        } else {
            // One grid, each page's panels below the last page's.
            val all = GridBox(fill = false)
            pages.forEachIndexed { page, items ->
                fill(all, page, items, all.rows)
                if (page == pages.lastIndex) slot(all, page, items, all.rows, true)
                all.rows += MonoLayout.height(items)
            }
            // Nested, so a panel that scrolls (apps, books, lists) takes the drag first and passes the rest to the page.
            panelArea.addView(androidx.core.widget.NestedScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(all)
                addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ -> if (all.viewport != b - t) { all.viewport = b - t; all.requestLayout() } }
            }, LayoutParams(-1, -1))
        }
        showDots()
        if (termSlots.isNotEmpty()) terms.start()
        refresh()
        showIdleCursor()
        idleCursor.post(blink)
        layoutWaits = 0
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    /** Releases every panel; the home is no longer shown. They are built again from the settings next time. */
    fun stop() {
        if (!started) return
        lifted?.let { termEvents.drop(it) }
        started = false
        handler.removeCallbacks(tick)
        idleCursor.removeCallbacks(blink)
        removeCallbacks(catchUpNext); catchUpQueue.clear()
        panels.forEach { it.release() }
        panels.clear()
        termSlots.clear()
        terms.stop()
        panelArea.removeAllViews()
        pager = null
        chooser.visibility = GONE
    }

    /**
     * Re-reads what the panels show. A Lua widget off screen only notes it and catches up when its page comes into
     * view: running two dozen scripts at once (and the Termux commands some start) stalls the home.
     */
    fun refresh() = refreshWhere { true }

    /**
     * The phone's data changed (a notification, the track playing). Lua widgets that don't read it are left alone:
     * a Termux command posts a notification of its own, and re-running every widget for it would start them again.
     */
    fun dataChanged() = refreshWhere { it.readsData }

    fun appsChanged() = panels.forEach { it.appsChanged() }

    /** Redraws a widget that missed refreshes, one per frame so a page of them doesn't stall it. */
    private fun catchUp(panel: LuaPanel) {
        panel.stale = false
        catchUpQueue += panel
        if (catchUpQueue.size == 1) postOnAnimation(catchUpNext)
    }
    private val catchUpQueue = ArrayDeque<LuaPanel>()
    private val catchUpNext: Runnable = object : Runnable {
        override fun run() {
            val panel = catchUpQueue.removeFirstOrNull() ?: return
            if (panel in panels) panel.refresh()
            if (catchUpQueue.isNotEmpty()) postOnAnimation(this)
        }
    }

    private fun refreshWhere(lua: (LuaPanel) -> Boolean) {
        panels.forEach { panel ->
            when {
                panel !is LuaPanel -> panel.refresh()
                !lua(panel) -> Unit
                panel.view.isShown && panel.view.getGlobalVisibleRect(tickRect) -> { panel.stale = false; panel.refresh() }
                else -> panel.stale = true
            }
        }
    }

    /** Whether [next] still keeps [page] within a screen: past it, a paged home shrinks every row to fit. */
    private fun fits(next: List<List<MonoLayout.Item>>, page: Int): Boolean =
        pager == null || MonoLayout.height(next.getOrNull(page).orEmpty()) <= MonoLayout.PAGE_ROWS

    /** A widget just made in the creator, which you asked to put here: it goes on the page you are on. */
    fun placePending() {
        val placement = ohi.andre.consolelauncher.managers.lua.WidgetPlacement
        val id = placement.take(placement.MONO) ?: return
        val page = (pager?.page ?: 0).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val size = LuaPanel.sizes(ohi.andre.consolelauncher.managers.lua.LuaWidgetManager.readScript(id))[0]
        MonoLayout.add(pages, page, MonoLayout.Item(MonoLayout.Kind.LUA, size.first, size.second, widget = id)).takeIf { fits(it, page) }?.let(::save) ?: noRoom()
    }

    private fun noRoom() = android.widget.Toast.makeText(context, R.string.mono_no_room, android.widget.Toast.LENGTH_SHORT).show()

    private fun save(next: List<List<MonoLayout.Item>>, rebuild: Boolean = true) {
        pages = next
        LauncherSettings.set(context, Behavior.mono_layout, MonoLayout.write(next))
        if (rebuild) {
            // Rebuilding drops the focused panel, and focus would fall to the command line with the keyboard up.
            val typing = input.hasFocus()
            stop(); start()
            // Now and once the new panels are laid out, when focus can land on the command line again.
            if (!typing) { closeInput(); requestFocus(); post { if (!input.text.isNullOrEmpty()) return@post; closeInput(); requestFocus() } }
        }
    }

    private val termEvents = object : MonoTermPanel.Events {
        override fun lift(panel: MonoTermPanel) {
            if (lifted === panel) return
            lifted?.let { drop(it) }
            val view = panel.view
            val from = view.parent as? ViewGroup ?: return
            if (input.hasFocus()) closeInput()
            from.removeView(view)
            liftSpot.addView(view, LayoutParams(-1, -1))
            lifted = panel
            liftedFrom = from
            panel.lifted(true)
            bindKeys()
            liftLayer.visibility = VISIBLE
        }

        override fun drop(panel: MonoTermPanel) {
            if (lifted !== panel) return
            panel.unfocus()
            panel.lifted(false)
            liftSpot.removeView(panel.view)
            liftedFrom?.addView(panel.view, LayoutParams(-1, -1))
            lifted = null
            liftedFrom = null
            liftLayer.visibility = GONE
        }

        override fun window(panel: MonoTermPanel, window: String) {
            val (page, slot) = termSlots[panel] ?: return
            val item = pages.getOrNull(page)?.getOrNull(slot) ?: return
            save(MonoLayout.replace(pages, page, slot, MonoLayout.Item(item.kind, item.columns, item.rows, window)), rebuild = false)
        }
    }

    private fun bindKeys() {
        ohi.andre.consolelauncher.managers.termux.TermuxSpecialKeys.bind(keyBand, fnKeys, terms.modifiers, ink,
            { fnKeys = it; bindKeys() }, { }, { lifted?.key(it) })
    }

    /** The page numbers in the status strip, the current one bold and underlined; a tap goes to that page. */
    private fun showDots() {
        dots.removeAllViews()
        val pagerView = pager ?: return
        pages.indices.forEach { page ->
            // The current page in brackets: [1] 2 +.
            dots.addView(kit.text(if (page == pagerView.page) "[${page + 1}]" else (page + 1).toString(), MonoKit.BASE_SP).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, 0, 0, dp(2))
                kit.chosen(this, page == pagerView.page)
                setOnClickListener { pagerView.go(page) }
                setOnLongClickListener { dots.performLongClick() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
        }
        // A new page at the end, and straight to it.
        dots.addView(kit.text("+", MonoKit.BASE_SP, kit.dim).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, dp(2))
            contentDescription = context.getString(R.string.mono_page_add)
            setOnClickListener {
                panelState["page"] = pages.size.toString()
                save(MonoLayout.addPage(pages, pages.lastIndex))
            }
            setOnLongClickListener { dots.performLongClick() }
        }, LinearLayout.LayoutParams(-2, -2))
    }

    /** The slot at the end of a page that adds a panel to it: a faint wash of ink. */
    private fun addSlot(page: Int, gap: Boolean = false): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        tag = 0
        setBackgroundColor(kit.tint)
        addView(kit.text("+ " + context.getString(R.string.mono_add_panel), color = kit.dim), LinearLayout.LayoutParams(-2, -2))
        setOnClickListener { chooseNew(page, gap) }
    }

    /**
     * Panels on the four-column grid, each at its spot, with an optional add slot below them. A page holds
     * [MonoLayout.PAGE_ROWS] grid rows: filling, they share the height given (more rows squeeze to fit) and the add
     * slot takes what is left; scrolling, a grid row is as tall as on a page of [viewport].
     */
    private inner class GridBox(private val fill: Boolean, private val pageRows: Int = MonoLayout.PAGE_ROWS) : android.view.ViewGroup(context) {
        var viewport = 0
        /** Grid rows the panels take. */
        var rows = 0
        private var unit = 0f
        private var cell = 0f
        /** Whitespace sets the panels apart: a little more across than down. */
        private val gap get() = dp(18)
        private val across get() = dp(20)

        fun put(view: View, column: Int, row: Int, columns: Int, rows: Int) {
            view.tag = intArrayOf(column, row, columns, rows)
            addView(view)
        }

        /** The add slot, under the panels. */
        fun putSlot(view: View) {
            view.tag = null
            addView(view)
        }

        private fun slotTop() = (rows * unit).roundToInt()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val height = if (fill) MeasureSpec.getSize(heightMeasureSpec) else viewport.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels / 2
            unit = (height + gap).toFloat() / (if (fill) maxOf(pageRows, rows) else pageRows)
            cell = (width + across).toFloat() / MonoLayout.COLUMNS
            var bottom = if (rows > 0) slotTop() - gap else 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val spot = child.tag as? IntArray
                if (spot != null) {
                    child.measure(exactly(cell * spot[2] - across), exactly(unit * spot[3] - gap))
                } else {
                    val slot = if (fill) maxOf(dp(44), height - slotTop()) else maxOf(dp(44), (unit - gap).roundToInt())
                    child.measure(exactly(width.toFloat()), exactly(slot.toFloat()))
                    bottom = slotTop() + slot
                }
            }
            setMeasuredDimension(width, if (fill) height else bottom)
        }

        private fun exactly(size: Float) = MeasureSpec.makeMeasureSpec(size.roundToInt().coerceAtLeast(0), MeasureSpec.EXACTLY)

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val spot = child.tag as? IntArray
                val left = if (spot != null) (spot[0] * cell).roundToInt() else 0
                val top = if (spot != null) (spot[1] * unit).roundToInt() else slotTop()
                child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
            }
        }
    }

    /**
     * The pages side by side, one screen wide each. A sideways drag moves between them, unless it starts at the
     * screen's edges, which belong to the edge sidebar; up-and-down drags stay with the panels.
     */
    private inner class Pager : android.view.ViewGroup(context) {
        var page = 0
            private set
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private val fling = android.view.ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
        private val edge = dp(24)
        private var downX = 0f
        private var downY = 0f
        private var lastX = 0f
        private var dragging = false
        private var ignore = false
        private var velocity: android.view.VelocityTracker? = null
        private var animator: android.animation.ValueAnimator? = null

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            setMeasuredDimension(w, h)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l
            for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
            if (animator == null && !dragging) scrollTo(page * w, 0)
            showOnScreen()
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            showOnScreen()
        }

        /**
         * Only pages with some part on screen are drawn: the rest are hidden, or Android would walk and replay every
         * panel on every page for each frame of the one in view.
         */
        private fun showOnScreen() {
            val w = width
            if (w <= 0) return
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val seen = i * w < scrollX + w && (i + 1) * w > scrollX
                val visibility = if (seen) VISIBLE else INVISIBLE
                if (child.visibility != visibility) child.visibility = visibility
                layers(child, seen)
            }
        }

        /**
         * Each panel on a page in view is kept as a picture on the GPU: one that hasn't changed is shown again as it
         * was, so a frame only redraws what moved (the scene, the clock) and not every frame and label. Pages out of
         * view give theirs up, keeping GPU memory to about a screen.
         */
        private fun layers(view: View, on: Boolean) {
            if (view is HoldFrame) {
                val type = if (on) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE
                if (view.layerType != type) view.setLayerType(type, null)
                return
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) layers(view.getChildAt(i), on)
        }

        private fun sideways(event: android.view.MotionEvent): Boolean {
            val dx = kotlin.math.abs(event.x - downX)
            return dx > slop && dx > kotlin.math.abs(event.y - downY) * 1.5f
        }

        override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y; lastX = event.x
                    dragging = false
                    ignore = childCount < 2 || event.x < edge || event.x > width - edge
                    velocity?.clear()
                    track(event)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    track(event)
                    if (!ignore && !dragging && sideways(event)) startDrag(event)
                }
            }
            return dragging
        }

        private fun startDrag(event: android.view.MotionEvent) {
            dragging = true
            lastX = event.x
            animator?.cancel()
            parent?.requestDisallowInterceptTouchEvent(true)
        }

        private fun track(event: android.view.MotionEvent) {
            val tracker = velocity ?: android.view.VelocityTracker.obtain().also { velocity = it }
            tracker.addMovement(event)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            if (ignore) return false
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> track(event)
                android.view.MotionEvent.ACTION_MOVE -> {
                    track(event)
                    if (!dragging && sideways(event)) startDrag(event)
                    if (dragging) {
                        val max = (childCount - 1) * width
                        var next = scrollX + (lastX - event.x)
                        // Past the first or last page it gives a little, then stops.
                        if (next < 0 || next > max) next = scrollX + (lastX - event.x) / 3f
                        lastX = event.x
                        scrollTo(next.roundToInt().coerceIn(-width / 4, max + width / 4), 0)
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        track(event)
                        val tracker = velocity
                        tracker?.computeCurrentVelocity(1000)
                        val vx = tracker?.xVelocity ?: 0f
                        go(when {
                            vx < -fling -> page + 1
                            vx > fling -> page - 1
                            else -> ((scrollX.toFloat() / width.coerceAtLeast(1)) + 0.5f).toInt()
                        })
                    }
                    dragging = false
                    velocity?.recycle(); velocity = null
                }
            }
            return true
        }

        fun go(target: Int, animate: Boolean = true) {
            page = target.coerceIn(0, (childCount - 1).coerceAtLeast(0))
            panelState["page"] = page.toString()
            if (answerWaits) openOutput()
            showDots()
            // The page now in view catches up once it has slid in.
            // On the home's own handler, not this view's: elsewhere stop() cannot take it back, and it runs twice.
            this@MonoHomeView.handler.let { it.removeCallbacks(tick); if (started) it.postDelayed(tick, PAGE_CATCH_UP_MS) }
            val to = page * width
            animator?.cancel()
            if (!animate || width == 0 || kit.reducedMotion()) { scrollTo(to, 0); return }
            animator = android.animation.ValueAnimator.ofInt(scrollX, to).setDuration(220).apply {
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { if (animator === animation) animator = null }
                })
                start()
            }
        }
    }

    /**
     * Holds a panel and offers its menu on a long press anywhere on it. It watches the touch before the panel does,
     * so scrolling lists and buttons inside cannot swallow the press; once it fires, the panel's own touch is
     * cancelled.
     */
    private inner class HoldFrame(panel: View, private val onHold: () -> Unit) : FrameLayout(context) {
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var held = false
        private val fire = Runnable {
            held = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onHold()
        }

        init { addView(panel, LayoutParams(-1, -1)) }

        /** Starts the hold on a press and calls it off once the finger moves, lifts or a scroll takes the touch. */
        private fun track(event: android.view.MotionEvent) {
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    held = false
                    downX = event.x
                    downY = event.y
                    removeCallbacks(fire)
                    postDelayed(fire, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                android.view.MotionEvent.ACTION_MOVE ->
                    if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) removeCallbacks(fire)
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> removeCallbacks(fire)
            }
        }

        override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
            track(event)
            return held
        }

        // A press on a part of the panel nothing else takes (its header, empty space) lands here, and then so does
        // the rest of the gesture: without taking it, a swipe that started there would never call the hold off.
        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            if (!held) track(event)
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP || event.actionMasked == android.view.MotionEvent.ACTION_CANCEL) held = false
            return true
        }

        // A child with a hold of its own (a widget's chip) asks for the touch: the panel's hold stands aside.
        override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
            if (disallow) removeCallbacks(fire)
            super.requestDisallowInterceptTouchEvent(disallow)
        }

        override fun onDetachedFromWindow() { removeCallbacks(fire); super.onDetachedFromWindow() }
    }

    /** One line of a menu: a choice, or with no [run] a section heading. A [current] choice is marked and inert. */
    /** With [edit], the row offers add (its [run]) and edit as two equal buttons, in place of a tap on the row. */
    /** [inline] choices that follow each other share one line (the sizes). */
    private class Choice(val label: String, val note: String? = null, val current: Boolean = false, val run: (() -> Unit)? = null,
                         val edit: (() -> Unit)? = null, val inline: Boolean = false)

    private fun heading(label: String) = Choice(label)
    private fun choice(label: String, note: String? = null, run: () -> Unit) = Choice(label, note, run = run)

    /**
     * A menu over the home: a card on the paper with a soft shadow and a hairline edge, its title in bold, then
     * sections of choices under small dim names. A section with no name is a hairline, setting remove apart.
     */
    private fun menu(title: String, choices: List<Choice>, note: String? = null) {
        chooser.removeAllViews()
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(paper); setStroke(kit.thin, kit.hair) }
            elevation = dp(10).toFloat()
            setPadding(dp(22), dp(20), dp(22), dp(10))
            isClickable = true
            addView(kit.ruleHeader(title, note?.let { kit.text(it) }), LinearLayout.LayoutParams(-1, -2))
        }
        var row: LinearLayout? = null
        choices.forEach { choice ->
            if (!choice.inline) row = null
            if (choice.run == null && !choice.current) {
                if (choice.label.isEmpty()) list.addView(View(context).apply { setBackgroundColor(kit.hair) },
                    LinearLayout.LayoutParams(-1, kit.thin).apply { topMargin = dp(8) })
                else list.addView(kit.label(choice.label, kit.dim), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
                return@forEach
            }
            if (choice.inline) {
                val line = row ?: LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    .also { row = it; list.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }
                // The current size is marked like a terminal's cursor line: › 2×2.
                line.addView(kit.text((if (choice.current) "› " else "  ") + choice.label, MonoKit.BASE_SP + 1).apply {
                    setPadding(0, dp(4), 0, dp(4))
                    kit.chosen(this, choice.current)
                    if (!choice.current) {
                        isClickable = true
                        setOnClickListener { chooser.visibility = GONE; choice.run?.invoke() }
                    }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(24) })
                return@forEach
            }
            list.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(40)
                addView(kit.text(choice.label, MonoKit.BASE_SP + 1).apply { if (choice.current) setTypeface(face, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
                choice.note?.let { addView(kit.text(it, MonoKit.SMALL_SP, kit.dim)) }
                if (choice.edit != null) {
                    listOf(context.getString(R.string.terminal_home_action_add) to choice.run, context.getString(R.string.terminal_home_action_edit) to choice.edit).forEach { (label, run) ->
                        addView(kit.text(label, MonoKit.SMALL_SP).apply {
                            gravity = Gravity.CENTER
                            kit.pressable(this, framed = true)
                            setOnClickListener { chooser.visibility = GONE; run?.invoke() }
                        }, LinearLayout.LayoutParams(dp(52), dp(30)).apply { marginStart = dp(6) })
                    }
                } else if (!choice.current) {
                    kit.pressable(this, framed = false)
                    setOnClickListener { chooser.visibility = GONE; choice.run?.invoke() }
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        chooser.addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            // Room around the card for its shadow.
            clipToPadding = false
            setPadding(0, dp(16), 0, dp(16))
            addView(list)
        }, LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(36), dp(16), dp(36), dp(16)) })
        chooser.visibility = VISIBLE
    }

    /**
     * A held panel's menu, in sections: its sizes, moving it up or down the page, the panels to swap it for (a panel
     * shown elsewhere trades places, since only terminals repeat), and remove. A terminal offers its window in place
     * of swapping.
     */
    private fun hold(page: Int, slot: Int, panel: MonoPanel) {
        val item = pages.getOrNull(page)?.getOrNull(slot) ?: return
        val window = (panel as? MonoTermPanel)?.window
        val choices = ArrayList<Choice>()
        val script = if (item.kind == MonoLayout.Kind.LUA) ohi.andre.consolelauncher.managers.lua.LuaWidgetManager.readScript(item.widget) else null
        val sizes = if (item.kind == MonoLayout.Kind.LUA) LuaPanel.sizes(script) else item.kind.sizes
        if (sizes.size > 1) {
            choices += heading(context.getString(R.string.mono_menu_size))
            sizes.forEach { (columns, rows) ->
                val current = item.columns == columns && item.rows == rows
                val next = MonoLayout.replace(pages, page, slot, MonoLayout.Item(item.kind, columns, rows, window, item.widget, item.options))
                // A size the page has no room for is left out, so a 4×2 is always a true 4×2.
                if (!current && !fits(next, page)) return@forEach
                choices += Choice("$columns×$rows", current = current, run = { save(next) }, inline = true)
            }
        }
        // Up or down only when it would land somewhere else on screen.
        val up = MonoLayout.canMove(pages, page, slot, -1)
        val down = MonoLayout.canMove(pages, page, slot, 1)
        if (up || down) {
            choices += heading(context.getString(R.string.mono_menu_move))
            if (up) choices += choice(context.getString(R.string.mono_move_up)) { save(MonoLayout.move(pages, page, slot, -1)) }
            if (down) choices += choice(context.getString(R.string.mono_move_down)) { save(MonoLayout.move(pages, page, slot, 1)) }
        }
        if (panel is MonoTermPanel) {
            choices += heading(context.getString(R.string.mono_term_title).lowercase(java.util.Locale.getDefault()))
            choices += choice(context.getString(R.string.mono_term_window)) { panel.chooseWindow() }
        } else if (item.kind == MonoLayout.Kind.LUA) {
            // The widget's own choices, each under its name; colour picks mean nothing in one ink, so they stay out.
            ohi.andre.consolelauncher.managers.lua.LuaWidgetManager.options(script)
                .filter { option -> option.choices != null && !option.choices.all { it in COLOUR_WORDS } }
                .forEach { option ->
                    val value = item.options[option.key] ?: option.default
                    choices += heading(option.key)
                    option.choices!!.forEach { pick ->
                        // A face drawn only four cells wide widens its panel to take it, as Terminal adds it.
                        val wide = option.key == "face" && pick in LuaPanel.wideFaces(script) && item.columns < 4
                        val next = MonoLayout.replace(pages, page, slot, MonoLayout.Item(item.kind, if (wide) 4 else item.columns,
                            if (wide) maxOf(2, item.rows) else item.rows, widget = item.widget, options = item.options + (option.key to pick)))
                        choices += Choice(pick, if (fits(next, page)) null else context.getString(R.string.mono_no_room_note),
                            current = pick == value, run = { if (fits(next, page)) save(next) else noRoom() })
                    }
                }
            // Typed options (a city, a feed, a station): the current value, tapped to change it.
            ohi.andre.consolelauncher.managers.lua.LuaWidgetManager.options(script).filter { it.choices == null }.forEach { option ->
                val value = item.options[option.key] ?: option.default
                choices += heading(option.key.replace('_', ' '))
                choices += choice(value.ifBlank { "—" }) {
                    ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showInput(context, option.key.replace('_', ' '), value.ifBlank { option.default },
                        context.getString(R.string.terminal_home_settings_apply), context.getString(android.R.string.cancel)) { typed ->
                        val text = typed?.trim().orEmpty()
                        if (text.isNotEmpty()) save(MonoLayout.replace(pages, page, slot, MonoLayout.Item(item.kind, item.columns, item.rows,
                            widget = item.widget, options = item.options + (option.key to text))))
                    }
                }
            }
        } else {
            choices += heading(context.getString(R.string.mono_menu_swap))
            MonoLayout.Kind.entries.filter { it != MonoLayout.Kind.TERM && it != MonoLayout.Kind.LUA && it != item.kind }.forEach { kind ->
                val shownOn = pages.indexOfFirst { items -> items.any { it.kind == kind } }
                val note = when {
                    shownOn < 0 -> null
                    pager != null -> context.getString(R.string.mono_menu_on_page, shownOn + 1)
                    else -> context.getString(R.string.mono_menu_shown)
                }
                choices += choice(kind.key, note) { save(MonoLayout.swap(pages, page, slot, kind)) }
            }
        }
        choices += heading("")
        if (item.kind == MonoLayout.Kind.LUA && ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.editable(context, item.widget))
            choices += choice(context.getString(R.string.terminal_home_action_edit)) { ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.edit(context, item.widget!!) }
        choices += choice(context.getString(R.string.mono_remove_panel)) { save(MonoLayout.remove(pages, page, slot)) }
        val title = if (panel is MonoTermPanel) context.getString(R.string.mono_term_title).lowercase(java.util.Locale.getDefault()) + (window?.let { w -> " " + (terms.windows.firstOrNull { it.first == w }?.second ?: w) } ?: "")
            else if (item.kind == MonoLayout.Kind.LUA) (ohi.andre.consolelauncher.managers.lua.LuaWidgetManager.getName(item.widget) ?: item.widget.orEmpty()).lowercase(java.util.Locale.getDefault())
            else item.kind.key
        menu(title, choices, "${item.columns}x${item.rows}")
    }

    /** The first 2×2 gap beside a page's panels; null when there is none. */
    private fun gapIn(items: List<MonoLayout.Item>) =
        MonoLayout.place(items + MonoLayout.Item(MonoLayout.Kind.QUICK)).last().takeIf { it.row + 2 <= MonoLayout.height(items) }

    /** The + on the command line: the add slot's list for the page in view, or the last one when all scroll as one. */
    private fun addToPage() {
        val page = pager?.page ?: pages.lastIndex
        chooseNew(page, gapIn(pages.getOrNull(page).orEmpty()) != null)
    }

    /** The add slot: any panel not on the home yet, or another terminal. */
    private fun chooseNew(page: Int, gap: Boolean) {
        val room = MonoLayout.PAGE_ROWS - MonoLayout.height(pages.getOrNull(page).orEmpty())
        // A full page has no add slot, but the + on the command line still opens the list there.
        val full = pager != null && !gap && room <= 0
        fun put(item: MonoLayout.Item) = if (full) noRoom() else save(MonoLayout.add(pages, page, item))
        menu(context.getString(R.string.mono_add_title), MonoLayout.missing(pages).map { kind ->
            if (kind == MonoLayout.Kind.TERM) {
                choice(context.getString(R.string.mono_add_terminal), if (full) context.getString(R.string.mono_no_room_note) else null) {
                    // A new terminal takes the room the page has left, when it can.
                    // A gap beside other panels takes a small one.
                    val size = when { gap -> 2 to 2; pager == null || room >= 4 -> 4 to 4; else -> 4 to 2 }
                    put(MonoLayout.Item(kind, size.first, size.second))
                }
            } else {
                // From a gap, a panel that also comes at 2×2 takes that size so it fits there.
                val size = (2 to 2).takeIf { gap && it in kind.sizes } ?: kind.sizes[0]
                choice(kind.key, if (full) context.getString(R.string.mono_no_room_note) else "${size.first}×${size.second}") { put(MonoLayout.Item(kind, size.first, size.second)) }
            }
        } + luaChoices(page, gap))
    }

    /**
     * The Lua widgets the add slot offers: those that ship with Re:TUI (installed on the pick, as Terminal's library
     * does) and your own. Any can repeat, each with its own options.
     */
    private fun luaChoices(page: Int, gap: Boolean): List<Choice> {
        val manager = ohi.andre.consolelauncher.managers.lua.LuaWidgetManager
        val bundled = ohi.andre.consolelauncher.managers.lua.BundledWidgets.entries(context)
        val shipped = bundled.map { it.id }.toSet()
        val own = manager.listIds().filterNotNull().filter { it !in shipped && manager.getScriptType(it) != "app" }
        /** The widget at its smallest size; null when the page has no room left for it. */
        fun placed(id: String, script: String?): List<List<MonoLayout.Item>>? {
            val sizes = LuaPanel.sizes(script)
            val size = (2 to 2).takeIf { gap && it in sizes } ?: sizes[0]
            return MonoLayout.add(pages, page, MonoLayout.Item(MonoLayout.Kind.LUA, size.first, size.second, widget = id)).takeIf { fits(it, page) }
        }
        fun add(id: String, script: String?) { placed(id, script)?.let(::save) ?: noRoom() }
        val full = context.getString(R.string.mono_no_room_note)
        val rows = arrayListOf(heading(context.getString(R.string.mono_add_widgets)),
            // Making one starts here too; after saving, the creator offers to put it on this page.
            choice(context.getString(R.string.widget_creator_new_widget), context.getString(R.string.widget_pane_create_hint)) {
                ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.open(context, null, ohi.andre.consolelauncher.managers.lua.WidgetPlacement.MONO)
            })
        // Your own first: after making one, it is what you came for.
        own.forEach { id ->
            val script = manager.readScript(id)
            rows += Choice((manager.getName(id) ?: id).lowercase(java.util.Locale.getDefault()), full.takeIf { placed(id, script) == null },
                run = { add(id, script) }, edit = { ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.edit(context, id) })
        }
        bundled.forEach { entry ->
            val sizes = LuaPanel.sizes(entry.script)
            val note = if (placed(entry.id, entry.script) == null) full else "${sizes[0].first}×${sizes[0].second}"
            rows += choice(entry.name.lowercase(java.util.Locale.getDefault()), note) {
                if (placed(entry.id, entry.script) == null) { noRoom(); return@choice }
                // Not there yet, or an unedited copy with a newer one shipped: the pick puts in the shipped script.
                val state = ohi.andre.consolelauncher.managers.lua.BundledWidgets.state(context, entry)
                if (state == ohi.andre.consolelauncher.managers.lua.BundledWidgets.State.NOT_INSTALLED ||
                    state == ohi.andre.consolelauncher.managers.lua.BundledWidgets.State.UPDATE) runCatching { ohi.andre.consolelauncher.managers.lua.BundledWidgets.install(context, entry) }
                    .exceptionOrNull()?.let { android.widget.Toast.makeText(context, it.message, android.widget.Toast.LENGTH_LONG).show(); return@choice }
                add(entry.id, manager.readScript(entry.id))
            }
        }
        return rows
    }

    /** Held page squares: add a page after this one, or remove this one. */
    private fun choosePages() {
        val page = pager?.page ?: return
        val rows = mutableListOf(choice(context.getString(R.string.mono_page_add)) {
            panelState["page"] = (page + 1).toString()
            save(MonoLayout.addPage(pages, page))
        })
        if (pages.size > 1) rows += choice(context.getString(R.string.mono_page_remove)) {
            panelState["page"] = (page - 1).coerceAtLeast(0).toString()
            save(MonoLayout.removePage(pages, page))
        }
        menu(context.getString(R.string.mono_pages_title), rows)
    }

    /** Puts [text] on the command line with the keyboard up, ready to finish. */
    private fun prefill(text: String) {
        input.requestFocus()
        input.setText(text)
        input.setSelection(input.text?.length ?: 0)
        showKeyboard()
    }

    private fun showResults(show: Boolean) {
        resultsScroll.visibility = if (show) VISIBLE else GONE
        liftForKeyboard()
        if (show) outputPanel.visibility = GONE else if (answerWaits) openOutput()
        if (show) lifted?.let { termEvents.drop(it) }
    }

    private fun showKeyboard() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }

    /** Leaves the input: clears it, closes the suggestions and puts the keyboard away. */
    fun closeInput() {
        input.text?.clear()
        input.clearFocus()
        requestFocus()
        input.setHint(R.string.mono_prompt_hint)
        showResults(false)
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)
    }

    private var echoedAt = 0L
    /** The command shown, as [CommandRun] numbers it (0 once its answer was closed), and the page it was typed on. */
    private var echoed = 0L
    private var echoedOn = 0
    /** Something came in while the panel had to stay away. */
    private var answerWaits = false
    private val quietClose = Runnable { if (outputLines.childCount == 0) closeOutput() }

    /** A command run from the command line: the output panel opens for its answer. */
    fun echo(command: String) {
        echoedAt = android.os.SystemClock.uptimeMillis()
        echoed = CommandRun.current
        echoedOn = pager?.page ?: 0
        answerWaits = false
        outputCommand.text = android.text.SpannableString("$ $command").apply {
            setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        outputLines.removeAllViews()
        outputCut = 0
        // To the top, and there it stays: a fling still running from the last answer would carry this one on.
        outputScroll.scrollTo(0, 0)
        outputScroll.fling(0)
        // Opens once the input has closed, which hides it.
        post { outputPanel.visibility = VISIBLE }
        handler.removeCallbacks(quietClose)
        handler.postDelayed(quietClose, QUIET_CLOSE_MS)
        // Commands like notes -add print nothing but change what the panels show; look again once they ran.
        handler.postDelayed({ if (isAttachedToWindow) refresh() }, 700L)
    }

    /** Output the launcher printed for the command shown here, [run]; background messages (weather updates) stay out. */
    fun output(text: CharSequence?, run: Long) {
        val value = text?.toString()?.trim().orEmpty()
        if (value.isEmpty() || !CommandRun.answers(run, echoed, android.os.SystemClock.uptimeMillis() - echoedAt, ANSWER_WINDOW_MS)) return
        val lines = value.lines()
        val shown = lines.take((OUTPUT_LINES - outputLines.childCount).coerceAtLeast(0))
        shown.forEach { outputLines.addView(kit.text(it, color = kit.dim)) }
        if (shown.size < lines.size) {
            // Past the limit the last line says how many more there were.
            outputCut += lines.size - shown.size
            if (outputLines.childCount > OUTPUT_LINES) outputLines.removeViewAt(OUTPUT_LINES)
            outputLines.addView(kit.text(context.resources.getQuantityString(R.plurals.surface_more_count, outputCut, outputCut), color = kit.dim))
        }
        openOutput()
    }

    /** Opens the panel; while one types, or is on another page than the command's, it waits until they are back. */
    private fun openOutput() {
        answerWaits = outputPanel.visibility != VISIBLE &&
            (input.hasFocus() || resultsScroll.visibility == VISIBLE || (pager?.page ?: 0) != echoedOn)
        if (!answerWaits) outputPanel.visibility = VISIBLE
    }

    /** Closed by hand, the panel stays closed whatever the command still prints: the next command opens it again. */
    private fun dismissOutput() {
        echoed = 0L
        echoedAt = 0L
        closeOutput()
    }

    private fun closeOutput() {
        handler.removeCallbacks(quietClose)
        outputPanel.visibility = GONE
    }

    /** Back closes the chooser, the input, then the answers; true when it did. */
    fun back(): Boolean {
        if (chooser.visibility == VISIBLE) { chooser.visibility = GONE; return true }
        lifted?.let { termEvents.drop(it); return true }
        if (input.hasFocus() || resultsScroll.visibility == VISIBLE) { closeInput(); return true }
        if (outputPanel.visibility == VISIBLE) { dismissOutput(); return true }
        return false
    }

    private fun dp(value: Int) = (value * kit.density).roundToInt()

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // Coming back to Home starts with the input closed and the keyboard away.
        if (hasWindowFocus && input.text.isNullOrEmpty()) { closeInput(); requestFocus() }
    }

    override fun onDetachedFromWindow() {
        DualScreen.unlisten(onScreensChanged)
        (parent as? View)?.removeOnLayoutChangeListener(onParentLayout)
        stop()
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    /** Suggestions and answers take what they need, up to about half the screen and never more than the panels' room. */
    private inner class CappedScroll : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val room = MeasureSpec.getSize(heightMeasureSpec)
            val cap = minOf((resources.displayMetrics.heightPixels * 0.45f).toInt(), room).coerceAtLeast(0)
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
        }
    }
}

/** The colour names a Lua option can offer; Mono hides such options, since it draws in one ink. */
private val COLOUR_WORDS = setOf("orange", "white", "gold", "red", "black", "accent", "text", "fg", "blue", "green", "pink", "purple", "yellow")
