package ohi.andre.consolelauncher.owl

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * OmaLauncher's widget store, as of one commit we've checked: the list ships in assets/owl/store.json, and a widget's
 * file is downloaded from that same commit when it's added, then kept only if it matches the list's checksum.
 */
object OwlStore {
    /** The store commit the list was made from. Moving it means making the list again (OwlStoreManifestTool). */
    const val PIN = "8f16486afe94de3d53964225c3cd85594a9ec06f"
    private const val RAW = "https://raw.githubusercontent.com/SimonSchubert/omarchy-widgets/$PIN/widgets/"
    private const val MAX_BYTES = 4 shl 20

    class Entry(
        val id: String,
        val name: String,
        val description: String,
        val category: String,
        val size: Pair<Int, Int>,
        val minSize: Pair<Int, Int>,
        val online: Boolean,
        val hosts: List<String>,
        val sha256: String,
    ) {
        /** Its file name here: author--name.owl, as bundled widgets are named. */
        val file get() = id.replace("/", "--") + ".owl"
    }

    private var cached: List<Entry>? = null
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun entries(context: Context): List<Entry> = cached ?: runCatching {
        val json = JSONObject(context.assets.open("owl/store.json").bufferedReader().use { it.readText() })
        val list = json.getJSONArray("widgets")
        (0 until list.length()).map { i ->
            val o = list.getJSONObject(i)
            fun pair(k: String) = o.getJSONArray(k).let { it.getInt(0) to it.getInt(1) }
            val hosts = o.getJSONArray("hosts")
            Entry(o.getString("id"), o.getString("name"), o.getString("description"), o.getString("category"),
                pair("size"), pair("minSize"), o.getBoolean("online"), (0 until hosts.length()).map(hosts::getString), o.getString("sha256"))
        }
    }.getOrElse { android.util.Log.w("OwlStore", "store.json: ${it.message}"); emptyList() }.also { cached = it }

    fun entry(context: Context, file: String) = entries(context).firstOrNull { it.file == file }

    /** Where downloaded widgets are kept. */
    fun dir(context: Context) = File(context.filesDir, "owl")

    fun downloaded(context: Context, file: String) = File(dir(context), file).isFile

    /** Downloads [e] unless it's already here; [done] runs on the main thread, true once the file is in place. */
    fun download(context: Context, e: Entry, done: (Boolean) -> Unit) {
        val target = File(dir(context), e.file)
        if (target.isFile) { done(true); return }
        io.execute {
            val ok = runCatching {
                val c = URL(RAW + e.id + "/widget.owl").openConnection() as HttpURLConnection
                val bytes = try {
                    c.connectTimeout = 15_000; c.readTimeout = 15_000
                    c.setRequestProperty("User-Agent", "Re-TUI")
                    check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
                    c.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
                        while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); check(out.size() <= MAX_BYTES) { "too big" } }
                        out.toByteArray()
                    }
                } finally { c.disconnect() }
                val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                check(sha == e.sha256) { "checksum doesn't match the list" }
                target.parentFile?.mkdirs()
                val part = File(target.path + ".part"); part.writeBytes(bytes); check(part.renameTo(target))
            }.onFailure { android.util.Log.w("OwlStore", "${e.id}: ${it.message}") }.isSuccess
            main.post { done(ok) }
        }
    }
}
