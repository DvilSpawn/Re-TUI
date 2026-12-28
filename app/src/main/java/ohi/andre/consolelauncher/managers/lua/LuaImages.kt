package ohi.andre.consolelauncher.managers.lua

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Pictures a canvas's `image` op draws: fetched once, shrunk to at most [EDGE] pixels on the long side, kept in
 * memory and on disk (a day), so a picture of the day costs one download a day and nothing while it sits on home.
 */
internal object LuaImages {
    private const val EDGE = 256
    private const val MAX_BYTES = 6L * 1024 * 1024
    private const val DISK_DAYS_MS = 24L * 60 * 60 * 1000
    private const val RETRY_MS = 60_000L
    private val memory = LruCache<String, Bitmap>(8)
    private val loading = HashSet<String>()
    private val waiting = HashMap<String, MutableList<() -> Unit>>()
    /** When a picture last could not be had: a drawing that asks again soon after is not worth another try. */
    private val failed = HashMap<String, Long>()
    private val main = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    private val client = OkHttpClient()

    /** A picture the widget creator kept on the phone: `local:<name>`, read from its own folder, never fetched. */
    const val LOCAL = "local:"
    private val LOCAL_NAME = Regex("[0-9a-f]{8,64}\\.png")

    /** Where the creator keeps its pictures (beside the widgets, in a folder no widget is listed from). */
    fun localDir(): File = File(LuaWidgetManager.widgetsDir(), "creator-pictures")

    fun localFile(url: String): File? = url.removePrefix(LOCAL).takeIf { url.startsWith(LOCAL) && LOCAL_NAME.matches(it) }?.let { File(localDir(), it) }

    /** Keeps [bitmap], shrunk as a fetched picture is, as a local picture and gives its url. */
    fun saveLocal(bitmap: Bitmap): String {
        val scale = EDGE.toFloat() / maxOf(bitmap.width, bitmap.height)
        val small = if (scale >= 1f) bitmap else Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val name = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) } + ".png"
        val file = File(localDir().apply { mkdirs() }, name)
        if (!file.exists()) file.writeBytes(bytes)
        synchronized(this) { failed.remove(LOCAL + name) }
        return LOCAL + name
    }

    /** The picture at [url] if it is ready; otherwise starts loading it and calls [ready] once it is. */
    fun get(context: Context, url: String, ready: () -> Unit): Bitmap? {
        memory.get(url)?.let { return it }
        synchronized(this) {
            failed[url]?.let { if (SystemClock.elapsedRealtime() - it < RETRY_MS) return null }
            waiting.getOrPut(url) { ArrayList() } += ready
            if (!loading.add(url)) return null
        }
        localFile(url)?.let { local ->
            disk.execute { done(url, runCatching { local.readBytes() }.getOrNull()?.let(::decode)) }
            return null
        }
        val file = File(File(context.cacheDir, "lua-images").apply { mkdirs() }, key(url))
        disk.execute {
            val cached = file.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < DISK_DAYS_MS }
                ?.let { decode(it.readBytes()) }
            if (cached != null) { done(url, cached); return@execute }
            client.newCall(Request.Builder().url(url).header("User-Agent", LuaWidgetEngine.WIDGET_USER_AGENT).build()).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = done(url, null)
                override fun onResponse(call: Call, response: Response) {
                    val bytes = response.use { r ->
                        val body = r.body ?: return@use null
                        if (!r.isSuccessful || body.contentLength() > MAX_BYTES) null else body.bytes().takeIf { it.size <= MAX_BYTES }
                    }
                    val bitmap = bytes?.let(::decode)
                    if (bitmap != null) runCatching { file.writeBytes(bytes) }
                    done(url, bitmap)
                }
            })
        }
        return null
    }

    private fun done(url: String, bitmap: Bitmap?) {
        if (bitmap != null) memory.put(url, bitmap)
        val calls = synchronized(this) {
            if (bitmap != null) failed.remove(url) else failed[url] = SystemClock.elapsedRealtime()
            loading.remove(url); waiting.remove(url).orEmpty()
        }
        // A picture kept on the phone that is gone stays gone; one from the web may come once the network is back.
        if (bitmap != null) main.post { calls.forEach { it() } }
        else if (!url.startsWith(LOCAL)) main.postDelayed({ calls.forEach { it() } }, RETRY_MS)
    }

    /** Decodes at a sample size near [EDGE], then scales the rest of the way. */
    private fun decode(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= EDGE) sample *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = EDGE.toFloat() / maxOf(raw.width, raw.height)
        if (scale >= 1f) raw else Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
    }.getOrNull()

    private fun key(url: String) = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
}
