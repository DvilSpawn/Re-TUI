package ohi.andre.consolelauncher.managers.modes

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import ohi.andre.consolelauncher.BuildConfig
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.settings.AppearanceSettings
import ohi.andre.consolelauncher.managers.settings.ThemeColorResolver
import ohi.andre.consolelauncher.managers.status.AsciiAnimationManager
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.AsciiArtTextView
import ohi.andre.consolelauncher.tuils.LauncherFontScale
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.tuils.asciifx.AsciiEffects
import java.io.File
import kotlin.math.roundToInt

/**
 * The top of the terminal pane: a fetch the launcher prints itself (no Termux), with the user's ascii.txt above the
 * details and the theme's colours below, then the live lines ([now]) that update in place.
 */
internal class TerminalFetchView(context: Context, private val apps: () -> Int, private val now: () -> List<Pair<String, String>>) :
    LinearLayout(context) {
    private val art = AsciiArtTextView(context)
    private var anim: AsciiAnimationManager? = null
    private val details = LinearLayout(context).apply { orientation = VERTICAL }
    private val live = LinearLayout(context).apply { orientation = VERTICAL }
    /** The details and live lines: under the art, or beside it once the fetch is wide (a phone held sideways). */
    private val info = LinearLayout(context).apply { orientation = VERTICAL }
    private val tick = object : Runnable {
        override fun run() { refreshLive(); postDelayed(this, 30_000L) }
    }

    init {
        orientation = VERTICAL
        // Little below: the first tiles' own half gap makes up the 8dp that parts every row of tiles.
        setPadding(dp(4), dp(8), dp(4), dp(4))
        info.addView(details, LayoutParams(-1, -2))
        info.addView(live, LayoutParams(-1, -2).apply { topMargin = dp(12) })
        addView(art, LayoutParams(-1, -2))
        addView(info, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        refresh()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wide = MeasureSpec.getSize(widthMeasureSpec) >= dp(WIDE_DP)
        if (wide != (orientation == HORIZONTAL)) {
            orientation = if (wide) HORIZONTAL else VERTICAL
            // The art fits its text to its width, so beside the details it takes a share of the line, not its own size.
            art.layoutParams = if (wide) LayoutParams(0, -2, 1f) else LayoutParams(-1, -2)
            // Halves with the tiles' 8dp gap between, so the details start where the pane's right half of tiles does.
            info.layoutParams = if (wide) LayoutParams(0, -2, 1f).apply { marginStart = dp(8) } else LayoutParams(-1, -2).apply { topMargin = dp(8) }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }


    private val key get() = ThemeColorResolver.color(Theme.input_text_color)
    private val value get() = ThemeColorResolver.color(Theme.output_text_color)

    /** Everything again: the art, the details and the colours (theme or settings changed, or the pane came back). */
    private var appsValue: TextView? = null

    fun refresh() {
        val asciiColor = ThemeColorResolver.color(Theme.ascii_text_color)
        val file = File(Tuils.getFolder(), "ascii.txt")
        anim?.stop()
        // The same frames and intro effect as Classic's ASCII line, from the same settings.
        anim = AsciiAnimationManager(XMLPrefsManager.getInt(Behavior.ascii_animation_frame_delay_ms).toLong(), asciiColor) { _, frame -> showArt(frame, asciiColor) }
        val text = if (file.exists()) runCatching { anim!!.load(file, XMLPrefsManager.getBoolean(Behavior.ascii_animation)) }.getOrNull() else null
        art.visibility = if (text.isNullOrBlank()) GONE else VISIBLE
        showArt(text, asciiColor)
        if (windowVisibility == VISIBLE) playArt()

        details.removeAllViews()
        val appsLabel = context.getString(R.string.term_fetch_apps)
        val user = XMLPrefsManager.get(Ui.username).ifBlank { "user" }
        val device = XMLPrefsManager.get(Ui.deviceName).ifBlank { Build.MODEL }
        details.addView(line("$user@$device", key))
        details.addView(line("─".repeat((user.length + device.length + 1).coerceIn(8, 28)), dim(value)))
        val font = if (AppearanceSettings.useSystemFont()) "system" else AppearanceSettings.fontFile()?.substringAfterLast('/')?.substringBeforeLast('.').orEmpty().ifBlank { "system" }
        listOf(
            R.string.term_fetch_launcher to "v${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}",
            R.string.term_fetch_android to Build.VERSION.RELEASE,
            R.string.term_fetch_device to "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            R.string.term_fetch_uptime to uptime(),
            R.string.term_fetch_battery to battery(),
            R.string.term_fetch_memory to memory(),
            R.string.term_fetch_storage to storage(),
            R.string.term_fetch_apps to apps().toString(),
            R.string.term_fetch_font to font
        ).map { (label, text) -> context.getString(label) to text }.chunked(2).forEach { pair ->
            // Two pairs to a line, so the fetch leaves the terminals more of the pane.
            details.addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                pair.forEach { (label, text) ->
                    val row = row(label, text, width = 7)
                    if (label == appsLabel) appsValue = row.getChildAt(1) as? TextView
                    addView(row, LayoutParams(0, -2, 1f))
                }
                // The odd line's free half holds the theme's colours, so they take no line of their own.
                if (pair.size == 1) addView(android.widget.FrameLayout(context).apply {
                    addView(swatches(), android.widget.FrameLayout.LayoutParams(-2, dp(11), Gravity.CENTER_VERTICAL))
                }, LayoutParams(0, -1, 1f))
            })
        }

        refreshLive()
    }

    /** The live lines only: time, weather, music, the next alarm. */
    /** The theme's colours, each shown once, in one strip; sixteen still fit half a phone's width. */
    private fun swatches() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        listOf(Theme.device_text_color, Theme.battery_text_high, Theme.ascii_text_color, Theme.time_text_color,
            Theme.storage_text_color, Theme.ram_text_color, Theme.network_info_text_color, Theme.weather_text_color,
            Theme.input_text_color, Theme.output_text_color, Theme.cursor_color, Theme.enter_icon_color,
            Theme.unlock_counter_text_color, Theme.battery_text_medium, Theme.battery_text_low, Theme.session_info_text_color)
            .map { ThemeColorResolver.color(it) }.distinct()
            .forEach { color -> addView(View(context).apply { setBackgroundColor(color) }, LayoutParams(dp(12), -1)) }
    }

    fun refreshLive() {
        live.removeAllViews()
        now().forEach { (label, text) -> live.addView(row(label, text, width = 6)) }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); stopArt(); super.onDetachedFromWindow() }

    /** Home shown again: frames run and the intro effect plays; hidden, both stop. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) playArt() else stopArt()
    }

    private fun showArt(text: CharSequence?, asciiColor: Int) {
        art.setAsciiFrame(text?.toString(), (text as? AsciiAnimationManager.AsciiFrameText)?.color() ?: asciiColor, -1,
            XMLPrefsManager.getInt(Ui.ascii_pane_height_rows), (text as? AsciiAnimationManager.AsciiFrameText)?.colors())
    }

    private fun playArt() {
        val manager = anim ?: return
        manager.start()
        if (manager.animated) return
        art.playEffect(XMLPrefsManager.get(Behavior.ascii_effect), XMLPrefsManager.getInt(Behavior.ascii_effect_loop_seconds).coerceAtLeast(0),
            speed = AsciiEffects.speed(XMLPrefsManager.get(Behavior.ascii_effect_speed)))
    }

    private fun stopArt() { anim?.stop(); art.stopEffect() }

    /** The app list loads after the pane is built, and changes on installs, so its count updates on its own. */
    fun refreshApps() {
        appsValue?.text = apps().toString()
    }

    private fun row(label: String, text: String, width: Int = 9) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.TOP
        addView(line(label, key).apply { minEms = width / 2 + 2 }, LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        // One line, cut short: a long value wrapped or ran into the next column ("Re:TUI 7 · 900Android").
        addView(line(text, value).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
            LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
    }

    private fun line(text: String, color: Int) = TextView(context).apply {
        this.text = text
        setTextColor(color)
        typeface = Tuils.getTypeface(context)
        LauncherFontScale.setBaseSize(this, 12f, LauncherFontScale.offsetSp())
        includeFontPadding = false
        setPadding(0, dp(1), 0, dp(1))
        ellipsize = TextUtils.TruncateAt.END
        maxLines = 2
    }

    private fun dim(color: Int) = (color and 0x00FFFFFF) or (((color ushr 24) * 0.55f).roundToInt() shl 24)

    private fun uptime(): String {
        val minutes = SystemClock.elapsedRealtime() / 60_000
        val days = minutes / 1440; val hours = minutes / 60 % 24; val mins = minutes % 60
        return listOfNotNull(days.takeIf { it > 0 }?.let { "${it}d" }, hours.takeIf { it > 0 || days > 0 }?.let { "${it}h" }, "${mins}m").joinToString(" ")
    }

    private fun battery(): String = runCatching {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return ""
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / status.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val charging = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1).let { it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL }
        "$level%" + if (charging) " · " + context.getString(R.string.term_fetch_charging) else ""
    }.getOrDefault("")

    private fun memory(): String = runCatching {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        "%.1f / %.1f GiB".format((info.totalMem - info.availMem) / GIB, info.totalMem / GIB)
    }.getOrDefault("")

    private fun storage(): String = runCatching {
        val stat = StatFs(Environment.getDataDirectory().path)
        "%.0f / %.0f GB".format((stat.totalBytes - stat.availableBytes) / 1e9, stat.totalBytes / 1e9)
    }.getOrDefault("")

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val GIB = 1024.0 * 1024.0 * 1024.0
        /** From this width the art and the details sit side by side. */
        const val WIDE_DP = 600
    }
}
