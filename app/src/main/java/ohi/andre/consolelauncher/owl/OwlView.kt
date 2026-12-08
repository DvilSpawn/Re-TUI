package ohi.andre.consolelauncher.owl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import dev.omalauncher.widgets.lang.Action
import dev.omalauncher.widgets.lang.Builtins
import dev.omalauncher.widgets.lang.Sprite
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Env
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.WNode
import dev.omalauncher.widgets.lang.num
import dev.omalauncher.widgets.lang.text
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Draws an [OwlWidget] with plain Android views. Each change builds the tree again from the program; views are kept
 * by their place in the tree, so a rebuild moves nothing that didn't change.
 */
class OwlView(
    context: Context,
    val widget: OwlWidget,
    private val face: Typeface?,
    /** The tile's size in OmaLauncher's six-column cells, which widgets read as `cols` and `rows`. */
    private val cells: () -> Pair<Int, Int>,
    /** What to draw: the tile, or the widget's full screen page (its `screen { }`). */
    private val screen: Boolean = false,
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private var kept = HashMap<String, View>()
    private var next = HashMap<String, View>()
    private val content = FrameLayout(context)
    private val touches = java.util.WeakHashMap<View, Touch>()

    init {
        addView(content, LayoutParams(-1, -1))
        widget.listeners += redraw
        if (!screen) widget.view = this
        if (!screen) widget.program.onTap?.let { tap -> setOnTouchListener(Touch().also { it.tap = tap }) }
        render()
    }

    private val redraw: () -> Unit get() = ::render

    /** Stops drawing for the widget; for a screen page once it's closed. */
    fun release() { widget.listeners -= redraw }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (screen) return
        val (cols, rows) = cells()
        widget.setTile(cols, rows, (w / density).toDouble(), (h / density).toDouble())
    }

    private fun dp(v: Double) = (v * density).toInt()
    private fun color(v: Value?): Int? = v?.let { Builtins.argb(it, widget) }
    private fun theme(name: String, fallback: Int) = widget.theme(name) ?: fallback

    fun render() {
        next = HashMap()
        val pad = dp(widget.program.padding)
        val root = layout("root", OwlLayout.Mode.COLUMN).apply { setPadding(pad, pad, pad, pad); gap = 0 }
        val kids = Kids(OwlLayout.Mode.COLUMN)
        build(if (screen) widget.program.screen.orEmpty() else widget.program.root, widget.root, kids, "r")
        place(root, kids.views)
        if (content.getChildAt(0) !== root) { content.removeAllViews(); content.addView(root, LayoutParams(-1, -1)) }
        kept = next
    }

    private fun <T : View> reuse(key: String, make: () -> T): T {
        @Suppress("UNCHECKED_CAST")
        val v = (kept[key] as? T) ?: make()
        next[key] = v
        return v
    }

    private fun layout(key: String, mode: OwlLayout.Mode) =
        reuse(key) { OwlLayout(context, mode) }.takeIf { it.mode == mode } ?: OwlLayout(context, mode).also { next[key] = it }

    /** The views one container gets in a build, in order. */
    private class Kids(val mode: OwlLayout.Mode) { val views = ArrayList<View>() }

    /**
     * Gives [group] exactly [views], touching only what moved: a view taken off the screen loses its focus, and a
     * field being typed in would lose the keyboard on every keystroke.
     */
    private fun place(group: ViewGroup, views: List<View>) {
        if (group.childCount == views.size && views.indices.all { group.getChildAt(it) === views[it] }) return
        val wanted = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<View, Boolean>()).apply { addAll(views) }
        for (i in group.childCount - 1 downTo 0) if (group.getChildAt(i) !in wanted) group.removeViewAt(i)
        views.forEachIndexed { i, v ->
            if (i < group.childCount && group.getChildAt(i) === v) return@forEachIndexed
            (v.parent as? ViewGroup)?.removeView(v)
            group.addView(v, i)
        }
    }

    private fun build(nodes: List<WNode>, env: Env, parent: Kids, path: String) {
        nodes.forEachIndexed { i, n -> node(n, env, parent, "$path.$i") }
    }

    private fun node(n: WNode, env: Env, parent: Kids, path: String) {
        when (n) {
            is WNode.Element -> element(n, env, parent, path)
            is WNode.If -> {
                val yes = widget.eval(n.cond, env, "if").truthy
                build(if (yes) n.then else n.orElse, env, parent, "$path${if (yes) "t" else "f"}")
            }
            is WNode.For -> Builtins.iterable(widget.eval(n.list, env, "for")).forEachIndexed { i, v ->
                val child = env.child(v, Num(i.toDouble()))
                val k = n.key?.let { widget.eval(it, child, "for key").toString() } ?: i.toString()
                build(n.body, child, parent, "$path[$k]")
            }
            is WNode.Lets -> build(n.children, env.lets(n.values), parent, path)
            is WNode.Use -> {
                val inner = Env(widget, widget.root, Array<() -> Value>(n.args.size) { i -> { widget.eval(n.args[i], env, n.component) } })
                if (n.wrapper.isEmpty()) build(n.body, inner, parent, path)
                else element(WNode.Element("Box", n.wrapper, emptyMap(), emptyMap(), emptyList(), n.pos), env, parent, path) { box -> build(n.body, inner, box, "$path.u") }
            }
            is WNode.Draw -> Unit
        }
    }

    private fun element(el: WNode.Element, env: Env, parent: Kids, path: String, fillBox: ((Kids) -> Unit)? = null) {
        fun prop(name: String): Value? = el.props[name]?.let { widget.eval(it, env, "${el.kind}.$name") }
        fun num(name: String) = prop(name)?.num()
        if (el.props.containsKey("visible") && prop("visible")?.truthy == false) return
        val view: View = when (el.kind) {
            "Column", "Row", "Flow", "Grid", "Box" -> {
                val mode = when (el.kind) {
                    "Column" -> OwlLayout.Mode.COLUMN
                    "Row" -> if (prop("wrap")?.truthy == true) OwlLayout.Mode.FLOW else OwlLayout.Mode.ROW
                    "Flow" -> OwlLayout.Mode.FLOW
                    "Grid" -> OwlLayout.Mode.GRID
                    else -> OwlLayout.Mode.BOX
                }
                layout(path, mode).apply {
                    gap = dp(num("gap") ?: if (el.kind == "Column") 4.0 else 8.0)
                    justify = prop("justify")?.toString(); align = prop("align")?.toString()
                    columns = num("columns")?.toInt() ?: 2
                    val kids = Kids(mode)
                    if (fillBox != null) fillBox(kids) else build(el.children, env, kids, path)
                    place(this, kids.views)
                }
            }
            "Text" -> reuse(path) { TextView(context) }.apply {
                val style = prop("style")?.toString()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (num("fontSize") ?: when (style) { "huge" -> 44.0; "title" -> 20.0; "small", "label" -> 11.0; else -> 13.0 }).toFloat())
                setTextColor(color(prop("color")) ?: theme(if (style == "muted" || style == "label") "muted" else "foreground", Color.WHITE))
                typeface = face
                val bold = prop("bold")?.truthy == true || (num("fontWeight") ?: 400.0) >= 600
                setTypeface(face, (if (bold) Typeface.BOLD else 0) or (if (prop("italic")?.truthy == true) Typeface.ITALIC else 0))
                text = prop("spans")?.let { spans -> Builtins.iterable(spans).joinToString("") { (it as? Obj)?.fields?.get("text")?.text() ?: it.text() } } ?: prop("text")?.text().orEmpty()
                maxLines = num("maxLines")?.toInt()?.coerceAtLeast(1) ?: if (style == "huge" || style == "title") 1 else Int.MAX_VALUE
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                gravity = when (prop("align")?.toString()) { "center" -> Gravity.CENTER_HORIZONTAL; "end" -> Gravity.END; else -> Gravity.START }
            }
            "Button" -> reuse(path) { TextView(context) }.apply {
                val c = color(prop("color")) ?: theme("accent", Color.WHITE)
                text = prop("text")?.text().orEmpty(); setTextColor(c); typeface = face; maxLines = 1
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); gravity = Gravity.CENTER; includeFontPadding = false
                setPadding(dp(10.0), dp(6.0), dp(10.0), dp(6.0))
                background = GradientDrawable().apply { setStroke(dp(1.0).coerceAtLeast(1), c); cornerRadius = dp(num("radius") ?: 0.0).toFloat() }
            }
            "Progress", "Ring", "Sparkline" -> reuse(path) { Gauge(context) }.apply {
                kind = el.kind
                value = (num("value") ?: 0.0).toFloat(); max = (num("max") ?: if (el.kind == "Ring") 1.0 else 100.0).toFloat()
                thickness = dp(num("thickness") ?: if (el.kind == "Ring") 6.0 else 2.0).toFloat()
                start = (num("start") ?: 0.0).toFloat(); sweep = (num("sweep") ?: 360.0).toFloat()
                fg = color(prop("color")) ?: theme("accent", Color.WHITE); track = color(prop("track")) ?: theme("surface", 0x33FFFFFF)
                points = prop("values")?.let { v -> Builtins.iterable(v).mapNotNull { it.num()?.toFloat() } }.orEmpty()
                lo = num("min")?.toFloat(); hi = num("max")?.toFloat()
                area = prop("area")?.let { a -> if (a.truthy) (color(a) ?: (fg and 0xFFFFFF) or 0x33000000) else null }
                invalidate()
            }
            "Canvas" -> reuse(path) { Sketch(context) }.apply { nodes = el.children; this.env = env; invalidate() }
            "Spacer" -> reuse(path) { View(context) }
            "Image" -> reuse(path) { ImageView(context).apply { adjustViewBounds = true } }.apply {
                val bitmap = prop("src")?.takeIf { it != Null }?.toString()?.let(widget::image)
                setImageBitmap(bitmap)
                scaleType = when (prop("fit")?.toString()) { "cover" -> ImageView.ScaleType.CENTER_CROP; "fill" -> ImageView.ScaleType.FIT_XY; else -> ImageView.ScaleType.FIT_CENTER }
                val tint = color(prop("tint")) ?: if (bitmap?.config == Bitmap.Config.ALPHA_8) theme("foreground", Color.WHITE) else null
                if (tint != null) setColorFilter(tint, PorterDuff.Mode.SRC_IN) else clearColorFilter()
                contentDescription = prop("label")?.toString()
            }
            "Input" -> reuse(path) { Field(context) }.apply {
                onEdit = el.handlers["onChange"]; onSubmit = el.handlers["onSubmit"]; this.env = env
                clearOnSubmit = prop("clear")?.truthy == true
                underline = prop("underline")?.truthy != false
                val password = prop("password")?.truthy == true
                val lines = if (password) 1 else (num("lines")?.toInt() ?: 1).coerceIn(1, 100)
                val type = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    else InputType.TYPE_CLASS_TEXT or (if (lines > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
                if (inputType != type) inputType = type
                if (maxLines != lines) { setLines(1); maxLines = lines; isSingleLine = lines == 1 }
                imeOptions = if (onSubmit != null) EditorInfo.IME_ACTION_SEND else EditorInfo.IME_ACTION_DONE
                typeface = face
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (num("fontSize") ?: 13.0).toFloat())
                setTextColor(color(prop("color")) ?: theme("foreground", Color.WHITE))
                setHintTextColor(theme("muted", Color.GRAY))
                accent = theme("accent", Color.WHITE); idle = theme("border", Color.GRAY)
                hint = prop("placeholder")?.takeIf { it != Null }?.toString().orEmpty()
                prop("text")?.takeIf { it != Null }?.text()?.let { given -> if (given != text.toString()) set(given) }
            }
            else -> {
                widget.report("${el.kind} isn't drawn on Re:TUI yet")
                return
            }
        }
        common(el, view, ::prop, parent, env)
        parent.views += view
    }

    /** What every element shares: size, padding, background and border, opacity, and taps. */
    private fun common(el: WNode.Element, view: View, prop: (String) -> Value?, parent: Kids, env: Env) {
        val lp = OwlLayout.Params()
        prop("size")?.num()?.let { lp.fixedWidth = dp(it); lp.fixedHeight = dp(it) }
        prop("width")?.num()?.let { lp.fixedWidth = dp(it) }
        prop("height")?.num()?.let { lp.fixedHeight = dp(it) }
        when (val fill = prop("fill")) {
            null -> {}
            else -> if (fill.toString() == "width") lp.fillWidth = true else if (fill.toString() == "height") lp.fillHeight = true else if (fill.truthy) { lp.fillWidth = true; lp.fillHeight = true }
        }
        lp.weight = prop("weight")?.num()?.toFloat() ?: 0f
        val sized = lp.fixedWidth != null || lp.fixedHeight != null || lp.fillWidth || lp.fillHeight || lp.weight > 0f
        // Unsized, these take the width they're given, as in OmaLauncher.
        if (!sized && (el.kind == "Text" && parent.mode == OwlLayout.Mode.COLUMN || el.kind == "Input")) lp.fillWidth = true
        if (!sized && el.kind == "Progress") { lp.fillWidth = true; lp.fixedHeight = dp(8.0) }
        if (!sized && el.kind == "Sparkline") { lp.fillWidth = true; lp.fixedHeight = dp(48.0) }
        if (!sized && el.kind == "Ring") { lp.fixedWidth = dp(64.0); lp.fixedHeight = dp(64.0) }
        if (!sized && el.kind == "Canvas") { lp.fillWidth = true; lp.fillHeight = true }
        view.layoutParams = lp
        val pad = prop("padding")
        val p = pad?.num()?.let { listOf(it, it, it, it) } ?: (pad as? Lst)?.items?.mapNotNull { it.num() }?.let { if (it.size == 2) listOf(it[0], it[1], it[0], it[1]) else it.takeIf { l -> l.size == 4 } }
        if (p != null) view.setPadding(dp(p[0]), dp(p[1]), dp(p[2]), dp(p[3]))
        else if (view is OwlLayout) view.setPadding(0, 0, 0, 0)
        if (el.kind != "Button" && el.kind != "Input") {
            val bg = color(prop("background")); val border = prop("border")?.num() ?: 0.0
            view.background = if (bg != null || border > 0) GradientDrawable().apply {
                setColor(bg ?: Color.TRANSPARENT)
                cornerRadius = dp(prop("radius")?.num() ?: 0.0).toFloat()
                if (border > 0) setStroke(dp(border).coerceAtLeast(1), color(prop("borderColor")) ?: theme("border", Color.GRAY))
            } else null
        }
        view.alpha = (prop("opacity")?.num() ?: 1.0).toFloat().coerceIn(0f, 1f)
        view.rotation = (prop("rotation")?.num() ?: 0.0).toFloat()
        (prop("scale")?.num() ?: 1.0).toFloat().let { view.scaleX = it; view.scaleY = it }
        (prop("offset") as? Lst)?.items?.let { o -> view.translationX = dp(o.getOrNull(0)?.num() ?: 0.0).toFloat(); view.translationY = dp(o.getOrNull(1)?.num() ?: 0.0).toFloat() }
        // A handler runs in the environment its element was built in (a for loop's item, say).
        val tap = el.handlers["onTap"]; val drag = el.handlers["onDrag"]
        if (el.kind == "Input") return
        if (tap == null && drag == null) { if (touches.remove(view) != null) view.setOnTouchListener(null); return }
        // One listener per view, kept across rebuilds: a new one mid-gesture wouldn't know where the finger went down.
        val touch = touches.getOrPut(view) { Touch().also(view::setOnTouchListener) }
        touch.env = env; touch.tap = tap; touch.drag = drag; touch.end = el.handlers["onDragEnd"]; touch.axis = prop("drag")?.toString()
    }

    /**
     * Taps and drags as OWL reports them: where, in dp from the element's corner; a drag's steps; and its speed when
     * the finger lifts. A drag takes the touch from the scrolling home only once it is clearly one.
     */
    private inner class Touch : OnTouchListener {
        var env: Env = widget.root; var tap: Action? = null; var drag: Action? = null; var end: Action? = null; var axis: String? = null
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f
        private var dragging = false
        private var tracker: android.view.VelocityTracker? = null

        private fun run(a: Action, vararg px: Float) = widget.fire { a.run(env, px.map { Num((it / density).toDouble()) }) }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; dragging = false
                    tracker?.recycle(); tracker = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(e)
                    val dx = e.x - downX; val dy = e.y - downY
                    if (!dragging && drag != null) {
                        dragging = when (axis) {
                            "horizontal" -> abs(dx) > slop && abs(dx) > abs(dy)
                            "vertical" -> abs(dy) > slop && abs(dy) > abs(dx)
                            else -> hypot(dx, dy) > slop
                        }
                        if (dragging) { v.parent?.requestDisallowInterceptTouchEvent(true); lastX = e.x; lastY = e.y }
                    }
                    val drag = drag
                    if (dragging && drag != null) {
                        run(drag, if (axis == "vertical") 0f else e.x - lastX, if (axis == "horizontal") 0f else e.y - lastY, e.x, e.y)
                        lastX = e.x; lastY = e.y
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        tracker?.computeCurrentVelocity(1000)
                        end?.let { run(it, tracker?.xVelocity ?: 0f, tracker?.yVelocity ?: 0f) }
                    } else if (tap?.takeIf { hypot(e.x - downX, e.y - downY) < slop } != null) {
                        v.performClick(); run(tap!!, e.x, e.y)
                    }
                    tracker?.recycle(); tracker = null
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) end?.let { run(it, 0f, 0f) }
                    dragging = false; tracker?.recycle(); tracker = null
                }
            }
            return true
        }
    }

    /** OWL's Input: a plain field with an underline, reporting each edit and the keyboard's send. */
    private inner class Field(context: Context) : EditText(context) {
        var onEdit: Action? = null; var onSubmit: Action? = null; var env: Env = widget.root
        var clearOnSubmit = false; var underline = true; var accent = Color.WHITE; var idle = Color.GRAY
        private var quiet = false
        private val line = Paint()

        init {
            background = null
            setPadding(0, (4 * density).toInt(), 0, (6 * density).toInt())
            includeFontPadding = false
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (quiet) return
                    onEdit?.let { h -> widget.fire { h.run(env, listOf(Str(s.toString()))) } }
                }
            })
            setOnEditorActionListener { _, action, event ->
                val send = action == EditorInfo.IME_ACTION_SEND || action == EditorInfo.IME_ACTION_DONE || event?.keyCode == KeyEvent.KEYCODE_ENTER
                if (!send) return@setOnEditorActionListener false
                onSubmit?.let { h -> widget.fire { h.run(env, listOf(Str(text.toString()))) } }
                if (clearOnSubmit) setText("")
                if (onSubmit == null || action == EditorInfo.IME_ACTION_DONE) { clearFocus(); hideKeyboard() }
                true
            }
        }

        /** The widget's own value for the field, without reporting it back as an edit. */
        fun set(value: String) { quiet = true; setText(value); setSelection(value.length); quiet = false }

        private fun hideKeyboard() {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!underline) return
            line.color = if (isFocused) accent else idle
            val w = density.coerceAtLeast(1f)
            canvas.drawRect(scrollX.toFloat(), height - w, scrollX + width.toFloat(), height.toFloat(), line)
        }
    }

    /** Progress bar, ring or sparkline. */
    private class Gauge(context: Context) : View(context) {
        var kind = "Progress"; var value = 0f; var max = 100f; var thickness = 6f; var start = 0f; var sweep = 360f
        var fg = Color.WHITE; var track = 0x33FFFFFF; var points = emptyList<Float>(); var lo: Float? = null; var hi: Float? = null; var area: Int? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val f = (value / max.coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
            when (kind) {
                "Progress" -> {
                    paint.style = Paint.Style.FILL
                    paint.color = track; canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                    paint.color = fg; canvas.drawRect(0f, 0f, width * f, height.toFloat(), paint)
                }
                "Ring" -> {
                    val d = min(width, height) - thickness
                    val r = RectF((width - d) / 2, (height - d) / 2, (width + d) / 2, (height + d) / 2)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = thickness; paint.strokeCap = Paint.Cap.ROUND
                    paint.color = track; canvas.drawArc(r, start - 90f, sweep, false, paint)
                    if (f > 0f) { paint.color = fg; canvas.drawArc(r, start - 90f, sweep * f, false, paint) }
                }
                "Sparkline" -> {
                    if (points.size < 2) return
                    val low = lo ?: 0f
                    val high = hi ?: (low + (points.max() - low) * 1.15f).coerceAtLeast(low + 1f)
                    val path = Path()
                    points.forEachIndexed { i, v ->
                        val x = width.toFloat() * i / (points.size - 1)
                        val y = height * (1 - ((v - low) / (high - low)).coerceIn(0f, 1f))
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    area?.let { a ->
                        paint.style = Paint.Style.FILL; paint.color = a
                        canvas.drawPath(Path(path).apply { lineTo(width.toFloat(), height.toFloat()); lineTo(0f, height.toFloat()); close() }, paint)
                    }
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = thickness; paint.strokeCap = Paint.Cap.ROUND; paint.color = fg
                    canvas.drawPath(path, paint)
                }
            }
        }
    }

    /** OWL's Canvas: its drawing calls in dp, worked out again on every draw. */
    private inner class Sketch(context: Context) : View(context) {
        var nodes: List<WNode> = emptyList()
        var env: Env = widget.root
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pixels = Paint()
        private val sprites = java.util.IdentityHashMap<Value, Sprite>()
        private var ops = 0

        override fun onDraw(canvas: Canvas) {
            ops = 0
            val inner = env.child(Num((width / density).toDouble()), Num((height / density).toDouble()))
            canvas.save(); canvas.scale(density, density)
            widget.fire { paint(canvas, nodes, inner) }
            canvas.restore()
            if (widget.program.animated && isShown) postInvalidateOnAnimation()
        }

        private fun paint(canvas: Canvas, list: List<WNode>, env: Env) {
            for (n in list) when (n) {
                is WNode.Draw -> draw(canvas, n, env)
                is WNode.If -> paint(canvas, if (widget.eval(n.cond, env, "if").truthy) n.then else n.orElse, env)
                is WNode.For -> Builtins.iterable(widget.eval(n.list, env, "for")).forEachIndexed { i, v -> paint(canvas, n.body, env.child(v, Num(i.toDouble()))) }
                is WNode.Lets -> paint(canvas, n.children, env.lets(n.values))
                else -> Unit
            }
        }

        private fun draw(canvas: Canvas, n: WNode.Draw, env: Env) {
            if (++ops > MAX_OPS) return
            val firstIsValue = n.op in setOf("path", "text", "image", "sprite", "scene", "model")
            val first = if (firstIsValue) widget.eval(n.args[0], env, n.op) else Null
            val v = FloatArray(n.args.size) { i -> if (firstIsValue && i == 0) 0f else (widget.eval(n.args[i], env, n.op).num() ?: 0.0).toFloat() }
            fun named(k: String) = n.named[k]?.let { widget.eval(it, env, "${n.op}.$k") }
            fun opt(i: Int) = v.getOrElse(i) { 0f }
            when (n.op) {
                "translate" -> { canvas.save(); canvas.translate(v[0], v[1]); paint(canvas, n.children.orEmpty(), env); canvas.restore(); return }
                "rotate" -> { canvas.save(); canvas.rotate(v[0], opt(1), opt(2)); paint(canvas, n.children.orEmpty(), env); canvas.restore(); return }
                "scale" -> { canvas.save(); canvas.scale(v[0], if (v.size > 1) v[1] else v[0], opt(2), opt(3)); paint(canvas, n.children.orEmpty(), env); canvas.restore(); return }
                "clip" -> { canvas.save(); canvas.clipRect(v[0], v[1], v[0] + v[2], v[1] + v[3]); paint(canvas, n.children.orEmpty(), env); canvas.restore(); return }
                "layer" -> {
                    val a = v[0].coerceIn(0f, 1f); if (a <= 0f) return
                    canvas.saveLayerAlpha(null, (a * 255).toInt()); paint(canvas, n.children.orEmpty(), env); canvas.restore(); return
                }
                "sprite" -> {
                    val sprite = sprites.getOrPut(first) { if (sprites.size >= MAX_SPRITES) sprites.clear(); Sprite.parse(first) }
                    ops += sprite.size
                    if (ops > MAX_OPS) return
                    val x = v[1]; val y = v[2]; val px = v[3]
                    val palette = (named("palette") as? Obj)?.fields
                    val brushes = HashMap<Char, Int?>()
                    val plain = color(named("fill") ?: named("color")) ?: theme("foreground", Color.WHITE)
                    for (i in 0 until sprite.size) {
                        val letter = sprite.letters[i]
                        val c = if (palette == null) plain else brushes.getOrPut(letter) { palette[letter.toString()]?.let(::color) } ?: continue
                        pixels.color = c
                        val col = sprite.runs[3 * i]; val row = sprite.runs[3 * i + 1]; val run = sprite.runs[3 * i + 2]
                        canvas.drawRect(x + col * px, y + row * px, x + (col + run) * px, y + (row + 1) * px, pixels)
                    }
                    return
                }
                "image" -> {
                    if (first == Null) return
                    val bitmap = widget.image(first.toString()) ?: return
                    val tint = color(named("color")) ?: if (bitmap.config == Bitmap.Config.ALPHA_8) theme("foreground", Color.WHITE) else null
                    pixels.colorFilter = tint?.let { PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN) }
                    pixels.isFilterBitmap = true
                    canvas.drawBitmap(bitmap, null, RectF(v[1], v[2], v[1] + v[3], v[2] + v[4]), pixels)
                    pixels.colorFilter = null
                    return
                }
                "text" -> {
                    text.typeface = face; text.textSize = (named("size")?.num() ?: 13.0).toFloat()
                    text.isFakeBoldText = named("bold")?.truthy == true
                    text.color = color(named("color") ?: named("fill")) ?: theme("foreground", Color.WHITE)
                    val s = first.text(); val w = text.measureText(s)
                    val x = when (named("align")?.toString()) { "center" -> v[1] - w / 2; "end" -> v[1] - w; else -> v[1] }
                    val fm = text.fontMetrics
                    canvas.drawText(s, x, v[2] - (fm.ascent + fm.descent) / 2, text)
                    return
                }
            }
            val width = named("width")?.num()?.toFloat() ?: 1f
            val cap = when (named("cap")?.toString()) { "round" -> Paint.Cap.ROUND; "square" -> Paint.Cap.SQUARE; else -> Paint.Cap.BUTT }
            val stroke = color(named("stroke"))
            val fill = color(named("fill")) ?: if (stroke == null) color(named("color")) ?: theme("foreground", Color.WHITE) else null
            fun each(block: () -> Unit) {
                if (fill != null && !(n.op == "path" && "fill" !in n.named)) { paint.style = Paint.Style.FILL; paint.color = fill; block() }
                if (stroke != null) { paint.style = Paint.Style.STROKE; paint.strokeWidth = width; paint.strokeCap = cap; paint.color = stroke; block() }
            }
            when (n.op) {
                "rect" -> { val r = named("radius")?.num()?.toFloat() ?: 0f; each { canvas.drawRoundRect(v[0], v[1], v[0] + v[2], v[1] + v[3], r, r, paint) } }
                "circle" -> each { canvas.drawCircle(v[0], v[1], v[2], paint) }
                "arc" -> each { canvas.drawArc(v[0] - v[2], v[1] - v[2], v[0] + v[2], v[1] + v[2], v[3] - 90f, v[4], paint.style == Paint.Style.FILL, paint) }
                "line" -> {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = width; paint.strokeCap = cap; paint.color = stroke ?: fill ?: Color.WHITE
                    canvas.drawLine(v[0], v[1], v[2], v[3], paint)
                }
                "path" -> {
                    val pts = Builtins.iterable(first).mapNotNull { p ->
                        when (p) {
                            is Lst -> p.items.takeIf { it.size >= 2 }?.let { (it[0].num() ?: 0.0).toFloat() to (it[1].num() ?: 0.0).toFloat() }
                            is Obj -> (p.fields["x"]?.num() ?: 0.0).toFloat() to (p.fields["y"]?.num() ?: 0.0).toFloat()
                            else -> null
                        }
                    }
                    if (pts.size < 2) return
                    val path = Path().apply { pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }; if (named("closed")?.truthy == true) close() }
                    each { canvas.drawPath(path, paint) }
                }
                else -> widget.report("${n.op} isn't drawn on Re:TUI yet")
            }
        }
    }

    private companion object {
        const val MAX_OPS = 20_000
        const val MAX_SPRITES = 64
    }
}
