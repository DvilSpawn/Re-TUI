package ohi.andre.consolelauncher.sidebar

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.presentation.HomeAppearance
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draws over other apps as part of the screen bezel: the edge sidebar when it is on (tap the tab to open the
 * dock; hold it or swipe in to slide onto an action), and the timer, stopwatch and podcast pills while any
 * is running, whether or not the sidebar is on.
 */
class EdgeSidebarService : Service() {
    companion object {
        /** Frames given to the screen to catch up with an emptied or a moved window, whose drawing and place travel apart. */
        private const val SETTLE_FRAMES = 3
        /** Frames a new window has to draw before the system shows it. */
        private const val COVER_FRAMES = 1
        /** Below this the sidebar text is hard to read on its bezel. */
        private const val MIN_CONTRAST = 3.0
        private const val CHANNEL = "edge_sidebar"
        private const val NOTIFICATION_ID = 7501
        private const val ACTION_TURN_OFF = "ohi.andre.consolelauncher.sidebar.TURN_OFF"
        private const val KEY_FRACTION = "fraction"
        private const val KEY_FOCUS = "stack_focus"
        private const val DEFAULT_FRACTION = 0.4f
        @Volatile private var running = false

        fun start(context: Context) {
            // Called again while running to pick up a changed side or theme.
            runCatching { ContextCompat.startForegroundService(context, Intent(context, EdgeSidebarService::class.java)) }
        }

        fun stop(context: Context) {
            if (!running) return
            context.stopService(Intent(context, EdgeSidebarService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var windows: WindowManager
    /** The resting stack: the sidebar's tab and everything running, in one window. */
    private var tab: EdgeStackView? = null
    /** The open dock: its own window over the tab, added when opening and removed once closed. */
    private var panel: EdgeDockView? = null
    private val open get() = panel != null
    private var tabParams: WindowManager.LayoutParams? = null
    private var centerY = 0
    /** The stack is being dragged or on its way to the edge it was dropped at. */
    private var drag: StackDrag? = null
    /** The settings revision the windows were last built from. */
    private var builtRevision: Long? = null
    private var builtSidebar = false
    /** Tab and pill positions the windows were last built from; a restored backup changes them without a settings revision. */
    private var builtLayout: Map<String, *>? = null
    private val prefs by lazy { getSharedPreferences("edge_sidebar", MODE_PRIVATE) }

    private val pillsChanged: () -> Unit = { main.post { syncStack() } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        windows = getSystemService(WINDOW_SERVICE) as WindowManager
        if (!XMLPrefsManager.commonsLoaded) XMLPrefsManager.loadCommons(this)
        EdgePills.addListener(pillsChanged)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIFICATION_ID, notification())
        if (intent?.action == ACTION_TURN_OFF) {
            // Saving the setting runs EdgeSidebar.sync, which stops the service or keeps it for running pills.
            LauncherSettings.set(this, Behavior.edge_sidebar, "false")
            return START_NOT_STICKY
        }
        val sidebar = EdgeSidebar.enabled()
        if ((!sidebar && !EdgePills.active()) || !EdgeSidebar.canDraw(this)) { stopSelf(); return START_NOT_STICKY }
        val revision = LauncherSettings.currentRevision()
        val layout = prefs.all
        if (edgeSidebarNeedsRebuild(sidebar, builtSidebar, builtRevision, revision) || layout != builtLayout) {
            builtRevision = revision
            builtSidebar = sidebar
            builtLayout = layout
            showStack()
        } else syncStack()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (tab != null) showStack()
    }

    override fun onDestroy() {
        running = false
        EdgePills.removeListener(pillsChanged)
        removeDock()
        super.onDestroy()
    }

    private fun removeDock() {
        drag?.end()
        panel?.let { runCatching { windows.removeView(it) } }
        tab?.let { runCatching { windows.removeView(it) } }
        tab = null; panel = null; tabParams = null; raster = null
    }

    private fun dockView() = EdgeDockView(this, EdgeSidebar.onRightEdge(this)).apply {
        val appearance = HomeAppearance.saved()
        val (bezel, ink) = sidebarColors(appearance)
        bezelColor = bezel
        iconColor = ink
        accentColor = EdgeSidebar.pillColor(appearance)
        pillAlpha = EdgeSidebar.pillAlpha()
        items = dockItems(iconColor)
        contentDescription = getString(R.string.edge_sidebar_handle)
        setOnTouchListener(DockTouch())
    }

    /** With tabs under the sidebar the dock grows upward from them, so they stay where they are and in view. */
    private fun dockParams(view: EdgeDockView, width: Int, height: Int) = overlayParams(width, height).apply {
        gravity = Gravity.TOP or if (EdgeSidebar.onRightEdge(this@EdgeSidebarService)) Gravity.END else Gravity.START
        val below = tab?.sidebarBottom()
        view.growsUp = below != null
        y = if (below != null) ((tabParams?.y ?: 0) + below - height + view.bottomInset).toInt().coerceAtLeast(0) else centerY - height / 2
    }

    /**
     * The bezel and the text on it, as set in the sidebar settings, with the bezel at the chosen opacity. Left on
     * auto, the sidebar is a black bezel with the theme's text, unless that text would not show on black (dark ink,
     * as in Mono on light paper): then it inverts, an ink bezel with the background's colour on it, so the pill still
     * stands out against a light home.
     */
    private fun sidebarColors(appearance: HomeAppearance): Pair<Int, Int> {
        val (bezel, ink) = autoColors(appearance, EdgeSidebar.customColor(Behavior.edge_sidebar_color), EdgeSidebar.customColor(Behavior.edge_sidebar_text_color))
        val alpha = (android.graphics.Color.alpha(bezel) * EdgeSidebar.opacity()).toInt()
        return androidx.core.graphics.ColorUtils.setAlphaComponent(bezel, alpha) to ink
    }

    private fun autoColors(appearance: HomeAppearance, bezel: Int?, text: Int?): Pair<Int, Int> {
        if (bezel != null && text != null) return bezel to text
        if (bezel != null) {
            // Only the bezel was picked: the theme's text if it shows on it, else black or white.
            val themed = appearance.color(Theme.output_text_color) or 0xFF000000.toInt()
            val solid = bezel or 0xFF000000.toInt()
            return bezel to when {
                androidx.core.graphics.ColorUtils.calculateContrast(themed, solid) >= MIN_CONTRAST -> themed
                androidx.core.graphics.ColorUtils.calculateLuminance(solid) > 0.179 -> android.graphics.Color.BLACK
                else -> android.graphics.Color.WHITE
            }
        }
        if (text != null) return android.graphics.Color.BLACK to text
        val text = appearance.color(Theme.output_text_color) or 0xFF000000.toInt()
        if (androidx.core.graphics.ColorUtils.calculateContrast(text, android.graphics.Color.BLACK) >= MIN_CONTRAST) return android.graphics.Color.BLACK to text
        val paper = appearance.color(Theme.terminal_window_background_color) or 0xFF000000.toInt()
        return if (androidx.core.graphics.ColorUtils.calculateContrast(paper, text) >= MIN_CONTRAST) text to paper
            else android.graphics.Color.BLACK to android.graphics.Color.WHITE
    }

    private fun stackView() = EdgeStackView(this, EdgeSidebar.onRightEdge(this)).apply {
        val appearance = HomeAppearance.saved()
        val (bezel, ink) = sidebarColors(appearance)
        bezelColor = bezel
        textColor = ink
        accentColor = EdgeSidebar.pillColor(appearance)
        pillAlpha = EdgeSidebar.pillAlpha()
        typeface = ohi.andre.consolelauncher.tuils.Tuils.getTypeface(this@EdgeSidebarService)
        fun icon(res: Int) = ContextCompat.getDrawable(this@EdgeSidebarService, res)!!.mutate().apply { setTint(textColor) }
        icons = mapOf(null to icon(R.drawable.ic_edge_home), EdgePills.Kind.TIMER to icon(R.drawable.ic_edge_timer),
            EdgePills.Kind.STOPWATCH to icon(R.drawable.ic_edge_stopwatch), EdgePills.Kind.PODCAST to icon(R.drawable.podcast_24))
        contentDescription = getString(R.string.edge_sidebar_handle)
        setOnTouchListener(StackTouch())
    }

    private fun showStack() {
        removeDock()
        centerY = centerFor(prefs.getFloat(KEY_FRACTION, DEFAULT_FRACTION))
        val view = stackView()
        val pills = visiblePills()
        applyState(view, pills)
        if (pills.isEmpty() && !EdgeSidebar.enabled()) return
        val layout = overlayParams(view.windowWidth, view.windowHeight).apply {
            gravity = Gravity.TOP or if (view.rightEdge) Gravity.END else Gravity.START
            y = centerY - height / 2
        }
        runCatching { windows.addView(view, layout) }.onSuccess { tab = view; tabParams = layout }
    }

    private fun visiblePills() = if (EdgeSidebar.canDraw(this)) EdgePills.pills() else emptyList()

    private fun savedFocus() = prefs.getString(KEY_FOCUS, null)?.let { name -> EdgePills.Kind.entries.firstOrNull { it.name == name } }

    private fun applyState(view: EdgeStackView, pills: List<EdgePills.Pill>) {
        val sidebar = EdgeSidebar.enabled()
        val kinds = pills.map { it.kind }
        view.show(edgeStackSegments(sidebar, kinds, edgeStackFocus(sidebar, kinds, savedFocus())), pills)
    }

    /** Matches the stack to what is running; the window follows its size, keeping the stack's centre still. */
    private fun syncStack() {
        if (!running) return
        val pills = visiblePills()
        if (!EdgeSidebar.enabled() && pills.isEmpty()) { removeDock(); stopSelf(); return }
        // Going in or coming out it stays as it is; it catches up while it is inside, and once it has landed.
        if (drag?.hidden == false) return
        val view = tab ?: return showStack()
        val layout = tabParams ?: return
        applyState(view, pills)
        if (layout.width != view.windowWidth || layout.height != view.windowHeight) {
            closeDock()
            layout.width = view.windowWidth
            layout.height = view.windowHeight
            layout.y = centerY - layout.height / 2
            runCatching { windows.updateViewLayout(view, layout) }
        }
    }

    private fun focus(kind: EdgePills.Kind?) {
        prefs.edit().putString(KEY_FOCUS, kind?.name).apply()
        builtLayout = prefs.all
        syncStack()
    }

    private fun screenHeight() = if (Build.VERSION.SDK_INT >= 30) windows.currentWindowMetrics.bounds.height()
        else resources.displayMetrics.heightPixels
    /** The screen's width without a camera cutout or a navigation bar beside it. */
    private fun usableWidth() = if (Build.VERSION.SDK_INT >= 30) windows.currentWindowMetrics.run {
        val beside = windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        bounds.width() - beside.left - beside.right
    } else resources.displayMetrics.widthPixels
    /** What the liquid is traced on, kept from the first touch on: a drag has no time to make it. */
    private var raster: EdgeLiquid.Raster? = null
    private fun raster() = raster ?: resources.displayMetrics.density.let { EdgeLiquid.Raster(usableWidth() / it, screenHeight() / it) }.also { raster = it }
    private val margin get() = (56 * resources.displayMetrics.density).toInt()

    /** The tab's centre for a position along the edge, 0 at the top and 1 at the bottom, like the timer pill. */
    private fun centerFor(fraction: Float) = margin + (fraction.coerceIn(0f, 1f) * (screenHeight() - 2 * margin)).toInt()

    /**
     * One drag of the stack: it goes into its edge, comes out as a liquid, follows the finger, sinks into the edge
     * nearer the finger at its height and comes out there as the stack again. The stack and the liquid each have a
     * window, and never show at the same time.
     */
    private inner class StackDrag(private val view: EdgeStackView, private val layout: WindowManager.LayoutParams) : Choreographer.FrameCallback {
        private val density = resources.displayMetrics.density
        private val height = (raster().height * density).roundToInt()
        private val at = IntArray(2).also(view::getLocationOnScreen)
        /** The edges the stack can stand on: in landscape they can be beside a camera cutout or a navigation bar. */
        private val wide = (raster().width * density).roundToInt()
        private val originX = if (view.rightEdge) at[0] + view.width - wide else at[0]
        /** From the stack's place in its window's own measure to its place on screen, past the status bar. */
        private val inset = at[1] + view.height / 2 - centerY
        private val liquid = EdgeLiquid(raster(), view.stackWidth / density, view.stackHeight / density, view.rightEdge, (centerY + inset) / density)
        private val cover = EdgeLiquidView(this@EdgeSidebarService, liquid, view, originX, wide)
        private var fingerX = 0f
        private var fingerY = 0f
        private var last = 0L
        private var frames = 0
        /** Frames since the stack went in. */
        private var empty = 0
        /** Whether the finger let go, and of which edge. */
        private var released = false
        private var right = view.rightEdge
        /** Frames since its window was sent to its new place, -1 before; and since it got there. */
        private var sent = -1
        private var arrived = 0
        private var clear = false
        private var fromX = 0
        private var fromY = 0

        /** Whether nothing of the stack shows, so that its window can change. */
        val hidden get() = empty > SETTLE_FRAMES && !comingOut
        val comingOut get() = liquid.phase == EdgeLiquid.Phase.OUT || liquid.phase == EdgeLiquid.Phase.REST

        init { Choreographer.getInstance().postFrameCallback(this) }

        private fun open() {
            if (drag !== this || released) return
            runCatching { windows.addView(cover, overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT).apply {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                gravity = Gravity.TOP or Gravity.START
                // Over the system bars too: the stack can rest partly under the navigation bar.
                if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            }) }
        }

        fun move(x: Float, y: Float) { fingerX = x - originX; fingerY = y; liquid.move(fingerX / density, fingerY / density) }

        fun release() {
            if (released || tab !== view) return
            released = true
            right = edgeStackOnRight(fingerX, wide)
            centerY = edgeStackCenter(fingerY - inset, margin, height)
            liquid.release(right, (centerY + inset) / density)
            prefs.edit().putString("side", if (right) "right" else "left")
                .putFloat(KEY_FRACTION, ((centerY - margin).toFloat() / (height - 2 * margin)).coerceIn(0f, 1f)).apply()
            builtLayout = prefs.all
        }

        /** Leaves the stack as it rests, wherever its window is. */
        fun end() {
            if (drag === this) drag = null
            Choreographer.getInstance().removeFrameCallback(this)
            runCatching { windows.removeView(cover) }
            view.rest()
        }

        /**
         * With the liquid gone, touches reach what is under its window again: the system stops them at a window it takes
         * for one that shows something. Taking it away costs a frame, which can wait until the stack is out.
         */
        private fun letThrough() {
            clear = true
            runCatching { windows.updateViewLayout(cover, (cover.layoutParams as WindowManager.LayoutParams).apply { alpha = 0f }) }
        }

        override fun doFrame(now: Long) {
            val seconds = if (last == 0L) 1f / 90 else ((now - last) / 1e9f).coerceAtMost(.034f)
            last = now
            // Bringing up a window takes a few frames' time; the stack is on its way in by then.
            if (++frames == 2) view.post { open() }
            liquid.ready = released || cover.drawn > 0
            if (liquid.phase == EdgeLiquid.Phase.GONE) {
                // Let go before the liquid was out, the stack only changes places.
                if (!released) { if (cover.drawn > COVER_FRAMES) liquid.swellOut() }
                else if (!clear) letThrough()
                else if (arrived > SETTLE_FRAMES) { syncStack(); liquid.comeOut(view.stackWidth / density) }
            }
            liquid.advance(seconds)
            when (liquid.phase) {
                EdgeLiquid.Phase.REST -> { end(); syncStack(); return }
                EdgeLiquid.Phase.IN, EdgeLiquid.Phase.OUT -> Unit
                else -> { empty++; if (cover.drawn > 0) cover.refresh() }
            }
            view.stand(liquid.tabOut * density, liquid.tabLength)
            if (released && hidden) moveStack()
            if (drag === this) Choreographer.getInstance().postFrameCallback(this)
        }

        /** Takes the stack's empty window to where it will come out, and counts the frames since it is really there. */
        private fun moveStack() {
            if (sent < 0) {
                view.getLocationOnScreen(at); fromX = at[0]; fromY = at[1]
                val gravity = Gravity.TOP or if (right) Gravity.END else Gravity.START
                val y = centerY - layout.height / 2
                // Nothing to wait for where it already is.
                if (gravity == layout.gravity && y == layout.y) arrived = 1
                view.rightEdge = right
                layout.gravity = gravity; layout.y = y
                runCatching { windows.updateViewLayout(view, layout) }
            }
            sent++
            view.getLocationOnScreen(at)
            // Without the permission to draw over other apps it never gets there.
            if (arrived > 0 || at[0] != fromX || at[1] != fromY || sent > 30) arrived++
        }
    }

    private fun dockItems(tint: Int): List<EdgeDockView.Item> {
        fun icon(res: Int) = ContextCompat.getDrawable(this, res)!!.mutate().apply { setTint(tint) }
        val quick = EdgeSidebar.quickAppIcon(this) ?: icon(R.drawable.ic_toolbar_note_24)
        return listOf(
            EdgeDockView.Item(EdgeSidebar.Action.SEARCH, icon(R.drawable.ic_toolbar_search_24), getString(R.string.edge_sidebar_search)),
            EdgeDockView.Item(EdgeSidebar.Action.TERMINAL, icon(R.drawable.ic_toolbar_terminal_24), getString(R.string.edge_sidebar_terminal)),
            EdgeDockView.Item(EdgeSidebar.Action.QUICK_APP, quick, getString(R.string.edge_sidebar_quick_app))
        )
    }

    private fun openDock() {
        if (open || tab == null || !EdgeSidebar.enabled()) return
        val view = dockView()
        val layout = dockParams(view, view.windowWidth, view.windowHeight).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        // It starts as the resting tab's exact shape, so adding it over the tab shows no change until it grows.
        runCatching { windows.addView(view, layout) }.onSuccess {
            panel = view
            // Once the dock has drawn over it; the dock starts with the same pill, so nothing flickers.
            view.postOnAnimation { if (panel === view) tab?.docked = true }
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            view.animateTo(1f)
        }
    }

    private fun closeDock() {
        val view = panel ?: return
        panel = null
        view.highlighted = null
        view.animateTo(0f) { tab?.docked = false; view.postOnAnimation { runCatching { windows.removeView(view) } } }
    }

    /** The action under a screen point; a hold that opens the dock keeps reporting to the tab, so touches are mapped from raw coordinates. */
    private fun actionAt(rawX: Float, rawY: Float): EdgeSidebar.Action? {
        val view = panel ?: return null
        val at = IntArray(2).also(view::getLocationOnScreen)
        return view.actionAt(rawX - at[0], rawY - at[1])
    }

    /** On the open dock: tap an action, or anywhere else to close it. */
    private inner class DockTouch : View.OnTouchListener {
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> closeDock()
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> panel?.highlighted = actionAt(event.rawX, event.rawY)
                MotionEvent.ACTION_UP -> actionAt(event.rawX, event.rawY)?.let(::choose) ?: closeDock()
                MotionEvent.ACTION_CANCEL -> panel?.highlighted = null
            }
            return true
        }
    }

    /**
     * On the stack: tap the sidebar to open it, tap a small tab to focus it, and use the focused item's pause button
     * (hold it to end a timer or stopwatch). Holding anywhere else opens the sidebar and lets the finger slide onto an
     * action, whichever tab is in focus. Dragging moves the whole stack, even to the other edge.
     */
    private inner class StackTouch : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@EdgeSidebarService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var hit: EdgeStackView.Hit? = null
        private var sliding = false
        private var dismissed = false
        private var ignored = false
        private val hold = Runnable {
            val button = hit as? EdgeStackView.Hit.Button
            if (button != null) {
                if (button.kind != EdgePills.Kind.PODCAST) {
                    dismissed = true
                    tab?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    EdgePills.dismiss(this@EdgeSidebarService, button.kind)
                }
            } else if (EdgeSidebar.enabled()) { sliding = true; openDock() }
        }

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; sliding = false; dismissed = false
                    // Still sinking in where it was dropped, the stack cannot be taken yet; coming out, it can.
                    if (drag != null && drag?.comingOut == false) { ignored = true; return true }
                    drag?.let { it.end(); syncStack() }
                    ignored = open
                    if (ignored) { closeDock(); return true }
                    hit = (v as EdgeStackView).hitAt(event.y)
                    raster()
                    main.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (ignored) return true
                    if (!open && !dismissed && drag == null && (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)) {
                        main.removeCallbacks(hold)
                        drag = StackDrag(v as EdgeStackView, tabParams ?: return true)
                    }
                    drag?.move(event.rawX, event.rawY)
                    if (open) panel?.highlighted = actionAt(event.rawX, event.rawY)
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(hold)
                    if (ignored) return true
                    when {
                        drag != null -> drag?.release()
                        dismissed -> Unit
                        sliding -> actionAt(event.rawX, event.rawY)?.let(::choose) ?: run { panel?.highlighted = null }
                        else -> tap()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    drag?.release()
                    panel?.highlighted = null
                }
            }
            return true
        }

        private fun tap() {
            when (val target = hit) {
                EdgeStackView.Hit.Sidebar -> openDock()
                is EdgeStackView.Hit.Tab -> focus(target.kind)
                is EdgeStackView.Hit.Button -> EdgePills.toggle(this@EdgeSidebarService, target.kind)
                is EdgeStackView.Hit.Body -> EdgePills.open(this@EdgeSidebarService, target.kind)
                null -> Unit
            }
        }
    }

    private fun choose(action: EdgeSidebar.Action) {
        panel?.highlighted = action
        closeDock()
        runCatching { EdgeSidebar.run(this, action) }
    }

    @Suppress("DEPRECATION")
    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    )

    private fun notification(): android.app.Notification {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.edge_sidebar_channel), NotificationManager.IMPORTANCE_MIN))
        val immutable = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val turnOff = PendingIntent.getService(this, 0,
            Intent(this, EdgeSidebarService::class.java).setAction(ACTION_TURN_OFF), immutable or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(if (EdgeSidebar.enabled()) R.string.edge_sidebar_notification else R.string.edge_pills_notification))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setShowWhen(false)
            .apply { if (EdgeSidebar.enabled()) addAction(0, getString(R.string.edge_sidebar_turn_off), turnOff) }
            .build()
    }

}

/** Whether the windows need building again: the tab is missing or unwanted, or the settings moved on since the last build. */
internal fun edgeSidebarNeedsRebuild(sidebarOn: Boolean, tabPresent: Boolean, builtRevision: Long?, revision: Long): Boolean =
    sidebarOn != tabPresent || builtRevision != revision

/** Where the stack's centre goes for a drag to [y]: never nearer to the top or bottom of the screen than [margin]. */
internal fun edgeStackCenter(y: Float, margin: Int, screenHeight: Int): Int = y.toInt().coerceIn(margin, screenHeight - margin)

/** The edge for a finger at [x]: the one on its side of the screen's middle. */
internal fun edgeStackOnRight(x: Float, screenWidth: Int): Boolean = x > screenWidth / 2f
