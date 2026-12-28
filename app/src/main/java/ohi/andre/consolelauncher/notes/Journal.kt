package ohi.andre.consolelauncher.notes

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** One timestamped block in a day of the journal. */
data class JournalEntry(val day: String, val time: String, val text: String)

/**
 * A day of the journal is a Markdown file, `2026-11-04.md`, with one `## HH:MM` section per entry. Days are
 * plain files so they stay readable and easy to export.
 */
object JournalFormat {
    private val heading = Regex("^## (\\d{2}:\\d{2})\\s*$")
    val dayPattern = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    val tag = Regex("(?<![\\p{L}\\p{N}_#])#([\\p{L}\\p{N}_-]+)")

    fun parse(day: String, markdown: String): List<JournalEntry> {
        val entries = mutableListOf<JournalEntry>()
        var time: String? = null
        val body = StringBuilder()
        fun flush() {
            time?.let { entries.add(JournalEntry(day, it, body.toString().trim('\n').trimEnd())) }
            body.setLength(0)
        }
        markdown.lines().forEach { line ->
            val match = heading.find(line)
            when {
                match != null -> { flush(); time = match.groupValues[1] }
                time != null -> body.append(line).append('\n')
            }
        }
        flush()
        return entries
    }

    fun render(day: String, entries: List<JournalEntry>): String = buildString {
        append("# ").append(day).append("\n")
        entries.forEach { append("\n## ").append(it.time).append("\n").append(it.text.trimEnd()).append("\n") }
    }

    fun day(time: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(time))
    fun clock(time: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(time))

    fun shift(day: String, days: Int): String {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day) ?: return day
        return Calendar.getInstance().run {
            this.time = parsed
            add(Calendar.DAY_OF_MONTH, days)
            day(timeInMillis)
        }
    }

    /** "wed 04 nov" */
    fun label(day: String): String {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day) ?: return day
        return SimpleDateFormat("EEE dd MMM", Locale.getDefault()).format(parsed).lowercase(Locale.getDefault())
    }

    fun tags(text: String): List<String> = tag.findAll(text).map { it.groupValues[1] }.toList()
}

class JournalStore(context: Context) {
    companion object {
        val lock = Any()
        @Volatile var revision = 0L
            private set
    }

    private val root = File(context.filesDir, "journal")

    fun days(): List<String> = root.list()?.filter { it.endsWith(".md") }?.map { it.removeSuffix(".md") }
        ?.filter { JournalFormat.dayPattern.matches(it) }?.sorted().orEmpty()

    fun load(day: String): List<JournalEntry> = synchronized(lock) {
        val file = file(day)
        if (!file.baseFile.exists()) return emptyList()
        JournalFormat.parse(day, file.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    fun append(time: Long, text: String) {
        if (text.isBlank()) return
        val day = JournalFormat.day(time)
        synchronized(lock) { write(day, (load(day) + JournalEntry(day, JournalFormat.clock(time), text.trimEnd()))
            .sortedBy { it.time }) }
    }

    fun replace(entry: JournalEntry, text: String?) = synchronized(lock) {
        val entries = load(entry.day).toMutableList()
        val index = entries.indexOf(entry)
        if (index < 0) return
        if (text.isNullOrBlank()) entries.removeAt(index) else entries[index] = entry.copy(text = text.trimEnd())
        write(entry.day, entries)
    }

    fun search(query: String): List<JournalEntry> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return days().reversed().flatMap { day -> load(day).filter { JournalImages.strip(it.text).contains(q, ignoreCase = true) }.reversed() }
    }

    private fun write(day: String, entries: List<JournalEntry>) {
        val file = file(day)
        if (entries.isEmpty()) {
            file.delete()
            revision++
            return
        }
        check(root.isDirectory || root.mkdirs())
        val out = file.startWrite()
        try {
            out.write(JournalFormat.render(day, entries).toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
            revision++
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private fun file(day: String): AtomicFile {
        require(JournalFormat.dayPattern.matches(day)) { "Invalid journal day" }
        return AtomicFile(File(root, "$day.md"))
    }
}

/**
 * Images attached to the journal live next to the day files, under `journal/assets/<day>/`, and entries point at
 * them with a relative Markdown line, `![](assets/2026-11-04/<id>.jpg)`. Images moved over from the old notes
 * library keep their library paths.
 */
object JournalImages {
    val line = Regex("^!\\[([^]]*)]\\(([^)\\s]+)\\)\\s*$")
    private val any = Regex("!\\[[^]]*]\\(([^)\\s]+)\\)")
    private const val MAX_SIDE = 2048

    fun paths(text: String): Set<String> = any.findAll(text).map { it.groupValues[1] }.toSet()

    fun strip(text: String): String = any.replace(text, "")

    /** The private file behind a path, only inside the journal's assets or the old library's images. */
    fun file(context: Context, path: String): File? = runCatching {
        val files = context.filesDir
        val candidate = (if (path.startsWith("assets/")) File(files, "journal/$path") else File(files, path)).canonicalFile
        val roots = listOf(File(files, "journal/assets"), File(files, "notes-library/.assets"), File(files, "images"))
            .map(File::getCanonicalFile)
        candidate.takeIf { file -> file.isFile && roots.any { file.path.startsWith(it.path + File.separator) } }
    }.getOrNull()

    /** Copies a picked or captured image into today's assets: upright, at most 2048px on its long side, as JPEG. */
    fun import(context: Context, source: android.net.Uri, day: String): String? {
        require(JournalFormat.dayPattern.matches(day))
        val dir = File(context.filesDir, "journal/assets/$day").apply { mkdirs() }
        val name = "${java.util.UUID.randomUUID()}.jpg"
        val temp = File(context.cacheDir, "journal-import-$name")
        return try {
            context.contentResolver.openInputStream(source)?.use { input -> temp.outputStream().use(input::copyTo) } ?: return null
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(temp.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            var bitmap = android.graphics.BitmapFactory.decodeFile(temp.path,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val scale = MAX_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height)
            val matrix = android.graphics.Matrix()
            if (scale < 1f) matrix.postScale(scale, scale)
            val degrees = turn(android.media.ExifInterface(temp.path))
            if (degrees != 0f) matrix.postRotate(degrees)
            if (!matrix.isIdentity) bitmap = android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            File(dir, name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
            "assets/$day/$name"
        } catch (e: Exception) {
            File(dir, name).delete()
            null
        } finally {
            temp.delete()
        }
    }

    /** How far, in degrees, a photo has to be turned to stand upright. */
    internal fun turn(exif: android.media.ExifInterface): Float = when (exif.getAttributeInt(
        android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }

    /** The size a [width] x [height] picture is drawn at inside [maxWidth] x [maxHeight]; never enlarged. */
    internal fun fit(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
        val scale = minOf(maxWidth.toFloat() / width, maxHeight.toFloat() / height, 1f)
        return Math.round(width * scale).coerceAtLeast(1) to Math.round(height * scale).coerceAtLeast(1)
    }

    /** An attached image in a text: takes its place at once from the file's header, and shows when [load] has read it. */
    class Picture(val file: File, width: Int, height: Int) : android.graphics.drawable.Drawable() {
        var image: android.graphics.drawable.BitmapDrawable? = null
        internal var asked = false

        init { setBounds(0, 0, width, height) }

        override fun draw(canvas: android.graphics.Canvas) { image?.draw(canvas) }
        override fun getIntrinsicWidth() = bounds.width()
        override fun getIntrinsicHeight() = bounds.height()
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    fun picture(file: File, maxWidth: Int, maxHeight: Int = Int.MAX_VALUE): Picture? {
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        val (width, height) = fit(options.outWidth, options.outHeight, maxWidth.coerceAtLeast(1), maxHeight.coerceAtLeast(1))
        return Picture(file, width, height)
    }

    private val reader = java.util.concurrent.ThreadPoolExecutor(1, 1, 5, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue<Runnable>()).apply { allowCoreThreadTimeOut(true) }

    private fun pictures(view: android.widget.TextView) =
        (view.text as? android.text.Spanned)?.let { it.getSpans(0, it.length, android.text.style.ImageSpan::class.java) }.orEmpty()

    /** Reads the pictures in [view]'s text off the main thread, one at a time, and shows each as it is ready. */
    fun load(view: android.widget.TextView, onLoaded: (Picture) -> Unit = {}) {
        val host = java.lang.ref.WeakReference(view)
        val resources = view.resources
        fun gone() = host.get()?.let { (it.context as? android.app.Activity)?.isDestroyed == true } ?: true
        for (picture in pictures(view).mapNotNull { it.drawable as? Picture }) {
            if (picture.image != null || picture.asked) continue
            picture.asked = true
            reader.execute {
                val image = if (gone()) null else runCatching { read(resources, picture) }.getOrNull()
                if (image != null) view(host) { shown ->
                    picture.image = image
                    onLoaded(picture)
                    // Setting the span again redraws its line; selectable text ignores a plain invalidate.
                    val text = shown.text as? android.text.Spannable
                    if (text == null) shown.invalidate()
                    else pictures(shown).filter { it.drawable === picture }.forEach {
                        text.setSpan(it, text.getSpanStart(it), text.getSpanEnd(it), text.getSpanFlags(it))
                    }
                }
            }
        }
    }

    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private fun view(host: java.lang.ref.WeakReference<android.widget.TextView>, action: (android.widget.TextView) -> Unit) {
        main.post { host.get()?.let(action) }
    }

    /** The picture held in memory at the size it is drawn rather than the size it was saved. */
    private fun read(resources: android.content.res.Resources, picture: Picture): android.graphics.drawable.BitmapDrawable? {
        val width = picture.bounds.width()
        val height = picture.bounds.height()
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(picture.file.path, options)
        var sample = 1
        while (options.outWidth / (sample * 2) >= width && options.outHeight / (sample * 2) >= height) sample *= 2
        val decoded = android.graphics.BitmapFactory.decodeFile(picture.file.path,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val bitmap = android.graphics.Bitmap.createScaledBitmap(decoded, width, height, true)
        if (bitmap !== decoded) decoded.recycle()
        return android.graphics.drawable.BitmapDrawable(resources, bitmap).apply { setBounds(0, 0, width, height) }
    }

    /** Deletes journal images no entry points at any more; [keep] guards ones a draft still holds. */
    fun prune(context: Context, store: JournalStore, keep: Set<String> = emptySet()) {
        val root = File(context.filesDir, "journal/assets")
        root.listFiles()?.filter(File::isDirectory)?.forEach { dir ->
            val day = dir.name
            if (!JournalFormat.dayPattern.matches(day)) return@forEach
            val used = store.load(day).flatMap { paths(it.text) }.toSet() + keep
            dir.listFiles()?.forEach { file -> if ("assets/$day/${file.name}" !in used) file.delete() }
            if (dir.listFiles()?.isEmpty() == true) dir.delete()
        }
    }
}
