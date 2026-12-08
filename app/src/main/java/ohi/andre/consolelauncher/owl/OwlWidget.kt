package ohi.andre.consolelauncher.owl

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import dev.omalauncher.widgets.lang.Budget
import dev.omalauncher.widgets.lang.Env
import dev.omalauncher.widgets.lang.Ev
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Host
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.PersistedValues
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.TriggerKind
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.WidgetError
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.lang.num
import dev.omalauncher.widgets.lang.textFields
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * One running OWL widget: its values, the sources that feed them, and its triggers. Nothing redraws on its own; a
 * change calls each of [listeners] once per main-thread turn, and the view builds again from the program.
 */
class OwlWidget(
    private val context: Context,
    val program: Program,
    private val colors: (String) -> Int?,
    private val saved: android.content.SharedPreferences,
    private val key: String,
    /** Whether the person let this widget contact a host; anything else is held back and listed in [blocked]. */
    private val hostAllowed: (String) -> Boolean,
) : Host {
    val root: Env = Env.root(this)
    override val budget = Budget()
    /** The views drawing this widget: its tile, and its screen page while that's open. */
    val listeners = mutableListOf<() -> Unit>()
    /** Opens and closes the widget's screen page (`screen()` and `close()`); the home screen shows it. */
    var onScreen: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    /** For touch feedback (`haptic()`). */
    var view: android.view.View? = null
    /** The last problem the widget ran into, for its settings sheet. */
    var problem: String? = null
        private set
    /** Hosts the widget tried to reach without leave, for its settings sheet to offer. */
    val blocked = linkedSetOf<String>()

    /** False, with the host noted, when [url] goes somewhere the person hasn't allowed. */
    private fun mayReach(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull() ?: return false
        if (hostAllowed(host)) return true
        if (blocked.add(host)) report("wants to reach $host, which you haven't allowed")
        return false
    }

    private val globals = program.globals
    private val values = arrayOfNulls<Value>(globals.size)
    /** Which change a `let` was last worked out at; any write moves [generation] on. */
    private val letAt = IntArray(globals.size) { -1 }
    private var generation = 0
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val persisted = PersistedValues.slots(program)
    private val seen = HashMap<Int, Value>()
    private var running = false
    private var changePosted = false
    private val started = System.nanoTime()

    init {
        globals.forEachIndexed { i, g ->
            values[i] = when (g) {
                is Global.Asset -> g.value
                is Global.Sampled -> if (g.prev) Null else Lst(emptyList())
                else -> Null
            }
        }
        globals.forEachIndexed { i, g -> if (g is Global.State) values[i] = eval(g.init, root, g.name) }
        saved.getString(key, null)?.let { text -> PersistedValues.decode(program, text, now()).forEach { (i, v) -> values[i] = v } }
    }

    fun eval(ev: Ev, env: Env, where: String): Value {
        ev.const?.let { return it }
        return try {
            budget.eval(ev, env)
        } catch (e: WidgetError) {
            report("$where: ${e.message}"); Null
        } catch (e: RuntimeException) {
            report("$where: $e"); Null
        } catch (e: StackOverflowError) {
            report("$where: too deeply nested"); Null
        }
    }

    override fun read(slot: Int): Value {
        val g = globals[slot]
        if (g is Global.Let && letAt[slot] != generation) {
            letAt[slot] = generation
            values[slot] = eval(g.value, root, g.name)
        }
        return values[slot] ?: Null
    }

    override fun write(slot: Int, value: Value) {
        if (values[slot] == value) return
        values[slot] = value
        generation++
        changed()
    }

    override fun theme(name: String): Int? = colors(name)

    /** The tile in OmaLauncher's six-column cells, then its size in dp; null until it has been laid out. */
    private val tileSize = arrayOfNulls<Double>(4)

    fun setTile(cols: Int, rows: Int, widthDp: Double, heightDp: Double) {
        val now = arrayOf<Double?>(cols.toDouble(), rows.toDouble(), widthDp, heightDp)
        if (now.contentEquals(tileSize)) return
        now.copyInto(tileSize)
        generation++
        changed()
    }

    override fun tile(name: String): Value {
        val metrics = context.resources.displayMetrics
        val v = when (name) {
            "linux" -> return bool(false)
            "cols" -> tileSize[0]
            "rows" -> tileSize[1]
            "tileWidth" -> tileSize[2]
            "tileHeight" -> tileSize[3]
            "screenWidth" -> (metrics.widthPixels / metrics.density).toDouble()
            "screenHeight" -> (metrics.heightPixels / metrics.density).toDouble()
            else -> null
        }
        return v?.let { Num(Math.round(it).toDouble()) } ?: Null
    }

    override fun time(): Double = (System.nanoTime() - started) / 1e9

    override fun act(name: String, args: List<Value>) {
        when (name) {
            "url", "web", "open" -> args.firstOrNull()?.toString()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { link ->
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            "refresh" -> refresh()
            "screen" -> if (program.screen != null) onScreen?.invoke()
            "close" -> onClose?.invoke()
            "copy" -> args.firstOrNull()?.toString()?.let { text ->
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText(program.name, text))
            }
            "share" -> args.firstOrNull()?.toString()?.let { text ->
                runCatching {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            "androidApp" -> args.firstOrNull()?.toString()?.let { pkg ->
                context.packageManager.getLaunchIntentForPackage(pkg.substringBefore('/'))?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            "haptic" -> view?.performHapticFeedback(when (args.firstOrNull()?.toString()) {
                "light" -> android.view.HapticFeedbackConstants.CLOCK_TICK
                "strong" -> android.view.HapticFeedbackConstants.LONG_PRESS
                else -> android.view.HapticFeedbackConstants.VIRTUAL_KEY
            })
            else -> report("$name isn't available on Re:TUI yet")
        }
    }

    override fun report(message: String) {
        problem = message
        android.util.Log.w("OwlWidget", "${program.name}: $message")
    }

    /** Runs the widget's sources and timed triggers; call [stop] when it leaves the screen. */
    fun start() {
        if (running) return
        running = true
        globals.forEachIndexed { slot, g -> if (g is Global.Source) fetch(slot, g) }
        program.triggers.forEachIndexed { i, t ->
            if (t.kind == TriggerKind.EVERY) {
                val ms = ((t.expr.const?.num() ?: 60.0) * 1000).toLong().coerceAtLeast(1000)
                main.postDelayed(object : Runnable {
                    override fun run() {
                        if (!running) return
                        fire { t.action.run(root, emptyList()) }
                        main.postDelayed(this, ms)
                    }
                }, ms)
            }
        }
        watch()
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        save()
    }

    fun release() {
        stop(); io.shutdownNow()
    }

    /** Fetches every source again now. */
    fun refresh() {
        if (!running) return
        images.keys.filter { it.startsWith("https://") }.forEach { images.remove(it) }
        main.removeCallbacksAndMessages(SOURCE_TOKEN)
        globals.forEachIndexed { slot, g -> if (g is Global.Source) fetch(slot, g) }
    }

    /** A user action (a tap, a button) on the main thread; values it changes redraw once afterwards. */
    fun fire(action: () -> Unit) {
        try {
            budget.run(action)
        } catch (e: WidgetError) {
            report(e.message ?: "error")
        } catch (e: RuntimeException) {
            report(e.toString())
        }
    }

    private fun fetch(slot: Int, g: Global.Source) {
        if (!running) return
        val wait = (g.every * 1000).toLong().coerceAtLeast(1000)
        fun again(ms: Long) { main.postAtTime({ fetch(slot, g) }, SOURCE_TOKEN, android.os.SystemClock.uptimeMillis() + ms) }
        when {
            g.kind == "clock" -> {
                write(slot, Num(Math.floor(System.currentTimeMillis() / 1000.0)))
                sample()
                again(wait - System.currentTimeMillis() % wait)
            }
            g.kind == "http" -> {
                val url = eval(g.arg ?: return, root, g.name)
                if (url == Null || !mayReach(url.toString())) return again(wait)
                val headers = g.headers?.let { eval(it, root, g.name) }.textFields()
                io.execute {
                    val result = runCatching { get(url.toString(), headers, g.timeout) }
                    main.post {
                        if (!running) return@post
                        result.onSuccess { (code, body) ->
                            val out = if (g.json) Json.parseOrText(body) else Str(body)
                            if (g.status) write(slot, Obj(mapOf("out" to out, "code" to Num(code.toDouble()), "ok" to bool(code in 200..299))))
                            else if (code in 200..299) write(slot, out) else report("${g.name}: HTTP $code")
                            sample()
                        }.onFailure { report("${g.name}: ${it.message}") }
                        again(if (result.isSuccess) wait else minOf(wait, RETRY_MS))
                    }
                }
            }
            g.kind == "android.battery" -> {
                write(slot, battery()); sample(); again(maxOf(wait, 60_000))
            }
            else -> {
                if (!g.optional) report("${g.name}: ${g.kind} isn't available on Re:TUI yet")
            }
        }
    }

    private fun get(url: String, headers: Map<String, String>, timeout: Int): Pair<Int, String> {
        require(url.startsWith("https://") || url.startsWith("http://")) { "only web addresses can be fetched" }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeout * 1000; c.readTimeout = timeout * 1000
            c.setRequestProperty("User-Agent", "Re-TUI")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val bytes = stream?.use { it.readNBytesCapped(MAX_BODY) } ?: ByteArray(0)
            return code to String(bytes, Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCapped(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buf); if (n < 0) break
            out.write(buf, 0, minOf(n, limit - out.size()))
        }
        return out.toByteArray()
    }

    private val images = LinkedHashMap<String, Bitmap?>()
    private val loading = HashSet<String>()

    /** An image by its OWL source; null until it has loaded, and the widget draws again once it has. */
    fun image(src: String): Bitmap? {
        if (images.containsKey(src)) return images[src]
        if (src.isEmpty() || src in loading) return null
        if (src.startsWith("https://") && !mayReach(src)) return null
        loading.add(src)
        try {
            io.execute {
                val b = runCatching { decodeImage(src) }.getOrNull()
                main.post {
                    loading.remove(src)
                    if (images.size >= MAX_IMAGES) images.remove(images.keys.first())
                    images[src] = b
                    if (b == null) report("image '$src' couldn't be loaded") else changed()
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            loading.remove(src)
        }
        return null
    }

    private fun decodeImage(src: String): Bitmap? {
        val bytes = when {
            src.startsWith("asset:") -> program.asset(src.removePrefix("asset:"))
            src.startsWith("https://") -> download(src)
            src.startsWith("app:") -> return appIcon(src.removePrefix("app:"))
            else -> null
        } ?: return null
        if (looksLikeSvg(bytes)) { main.post { report("SVG images aren't drawn on Re:TUI yet") }; return null }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_SIDE) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun download(url: String): ByteArray? {
        if (program.level < 8) return null
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "Re-TUI")
            if (c.responseCode !in 200..299) return null
            return c.inputStream.use { it.readNBytesCapped(MAX_IMAGE_BYTES) }
        } finally {
            c.disconnect()
        }
    }

    private fun appIcon(pkg: String): Bitmap? {
        val d = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull() ?: return null
        val side = (48 * context.resources.displayMetrics.density).toInt()
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { b ->
            d.setBounds(0, 0, side, side); d.draw(android.graphics.Canvas(b))
        }
    }

    private fun looksLikeSvg(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, 256), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return head.startsWith("<")
    }

    private fun battery(): Value {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return Obj(mapOf("level" to Num(level * 100.0 / scale), "charging" to bool(charging)))
    }

    private fun sample() {
        globals.forEachIndexed { i, g ->
            if (g !is Global.Sampled) return@forEachIndexed
            val v = eval(g.of, root, g.name)
            if (v == Null) return@forEachIndexed
            if (g.prev) {
                val last = seen[-1 - i]
                if (last != v) { write(i, last ?: Null); seen[-1 - i] = v }
            } else {
                write(i, Lst(((values[i] as? Lst)?.items.orEmpty() + v).takeLast(g.keep)))
            }
        }
    }

    /** `when` and `on` triggers look at their values after every change. */
    private fun watch() {
        program.triggers.forEachIndexed { i, t ->
            when (t.kind) {
                TriggerKind.WHEN -> {
                    val now = eval(t.expr, root, "when").truthy
                    val was = seen[i]?.truthy ?: false
                    seen[i] = bool(now)
                    if (now && !was) fire { t.action.run(root, emptyList()) }
                }
                TriggerKind.ON -> {
                    val v = eval(t.expr, root, "on")
                    if (v == Null) return@forEachIndexed
                    val old = seen[i]
                    seen[i] = v
                    if (old != null && old != v) fire { t.action.run(root, listOf(v, old)) }
                    else if (old == null && t.first) fire { t.action.run(root, listOf(v, Null)) }
                }
                else -> Unit
            }
        }
    }

    private fun changed() {
        if (changePosted) return
        changePosted = true
        main.post {
            changePosted = false
            if (running) watch()
            listeners.toList().forEach { it() }
        }
    }

    private fun save() {
        if (persisted.isEmpty()) return
        saved.edit().putString(key, PersistedValues.encode(program, persisted.map { read(it) }, System.currentTimeMillis() / 1000)).apply()
    }

    private fun now() = System.currentTimeMillis() / 1000.0

    private companion object {
        val SOURCE_TOKEN = Any()
        const val RETRY_MS = 30_000L
        const val MAX_BODY = 2 shl 20
        const val MAX_IMAGES = 64
        const val MAX_IMAGE_SIDE = 1080
        const val MAX_IMAGE_BYTES = 8 shl 20
    }
}
