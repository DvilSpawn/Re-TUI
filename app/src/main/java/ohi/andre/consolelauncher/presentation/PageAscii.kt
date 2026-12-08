package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Intent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.TuixtActivity
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.status.AsciiAnimationManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.tuils.AsciiArtTextView
import ohi.andre.consolelauncher.tuils.FigletFont
import ohi.andre.consolelauncher.tuils.TextArt
import ohi.andre.consolelauncher.tuils.Tuils
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * The ASCII art, made on the page so the preview stays in view: type text and pick a style (FIGlet fonts or block
 * letters), edit ascii.txt in place, or import a file. Every write is one undo step that puts the old art back.
 */
internal object PageAscii {
    /** What was typed and the style picked, kept across the page's rebuilds. */
    private var words = ""
    private var style = FigletFont.DEFAULT
    /** ascii.txt as it is being edited in place; null while the editor is closed. */
    private var draft: String? = null
    private const val EDIT_LIMIT = 64 * 1024
    private const val SAMPLE = "Re:TUI"

    private val file get() = File(Tuils.getFolder(), "ascii.txt")

    fun add(act: Activity, k: HomeEditPopup.Kit, bg: Int, body: LinearLayout) {
        val dp = { v: Int -> SettingsPane.dp(act, v) }
        val preview = AsciiArtTextView(act).apply { setPadding(0, dp(8), 0, dp(4)) }
        fun redraw() = preview.setAsciiFrame(TextArt.render(act, style, words.ifBlank { SAMPLE }),
            LauncherSettings.getColor(Theme.ascii_text_color), -1, 8)

        body.addView(SettingsPane.field(act, k, words, act.getString(R.string.settings_page_ascii_hint)) { typed -> words = typed; use(act) }.apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) { words = s?.toString().orEmpty(); redraw() }
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        redraw()
        body.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val flow = SettingsPane.FlowLayout(act, dp(6))
        for (name in TextArt.STYLES) flow.addView(SettingsPane.reverse(k.button(name) {
            style = name
            // A style is applied even with the box empty (the box can sit off screen): the home gets what the preview shows.
            use(act)
        }.apply { if (name == style) setTextColor(bg) }, name == style, k))
        body.addView(flow)
        body.addView(SettingsPane.note(act, k, act.getString(R.string.settings_page_ascii_note)))

        val editing = draft
        if (editing == null) {
            body.addView(k.action("✎ " + act.getString(R.string.settings_page_edit_file, "ascii.txt")) { openEditor(act) })
        } else {
            body.addView(EditText(act).apply {
                setText(editing)
                setTextColor(k.ink); typeface = android.graphics.Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setHorizontallyScrolling(true); gravity = Gravity.TOP or Gravity.START
                minLines = 4; maxLines = 14
                background = android.graphics.drawable.GradientDrawable().apply { setStroke(dp(1), k.dim) }
                setPadding(dp(8), dp(6), dp(8), dp(6))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) { draft = s?.toString().orEmpty() }
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            body.addView(k.line(
                k.button("✓ " + act.getString(R.string.settings_page_ascii_save)) {
                    val saved = draft.orEmpty()
                    draft = null
                    write(act, saved, "edit ascii.txt")
                },
                k.button("✕ " + act.getString(R.string.settings_page_ascii_cancel)) { draft = null; HomeEditMode.repaint() }))
        }
        body.addView(k.action("▾ " + act.getString(R.string.settings_page_ascii_import)) { import(act) })
    }

    /** Draws the typed text in the chosen style into ascii.txt. */
    private fun use(act: Activity) {
        val text = words.ifBlank { SAMPLE }
        val art = TextArt.render(act, style, text)
        if (art.isBlank()) { HomeEditMode.repaint(); return }
        write(act, art + "\n", "ascii " + SettingsPane.quote(text.trim()) + " -style " + SettingsPane.quote(style))
    }

    private fun openEditor(act: Activity) {
        val current = file
        if (current.length() > EDIT_LIMIT) {
            Toast.makeText(act, act.getString(R.string.settings_page_ascii_too_big), Toast.LENGTH_LONG).show()
            HomeEditMode.startTool(act, Intent(act, TuixtActivity::class.java).putExtra(TuixtActivity.PATH, current.absolutePath))
            return
        }
        draft = if (current.isFile) runCatching { current.readText() }.getOrDefault("") else ""
        HomeEditMode.repaint()
    }

    /** Writes ascii.txt, shows it on the home and keeps the old art for undo. */
    private fun write(act: Activity, content: String, command: String) {
        val target = file
        val before = if (target.isFile) runCatching { target.readText() }.getOrNull() else null
        try {
            target.parentFile?.mkdirs()
            Tuils.write(target, "", content)
        } catch (e: Exception) {
            Toast.makeText(act, act.getString(R.string.editor_tuixtactivity_could_not_write_ascii_txt_5d089, e.message), Toast.LENGTH_LONG).show()
            return
        }
        LauncherActivity.previewIfRunning()
        SettingsPane.changed(command) { _ ->
            runCatching { if (before == null) target.delete() else Tuils.write(target, "", before) }
            LauncherActivity.previewIfRunning()
        }
    }

    private fun import(act: Activity) {
        val request = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "text/html", "text/*", "application/octet-stream"))
        ToolPicker.pick(act, request) { code, data ->
            val uri = data?.data
            val here = LauncherActivity.instance?.takeIf { !it.isFinishing && !it.isDestroyed } ?: act
            if (code != Activity.RESULT_OK || uri == null) {
                Toast.makeText(here, here.getString(R.string.editor_tuixtactivity_ascii_import_cancelled_1ca68), Toast.LENGTH_SHORT).show()
                return@pick
            }
            PageTools.runFile(here, {
                val name = runCatching {
                    here.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment.orEmpty()
                val lower = name.lowercase()
                val html = lower.endsWith(".html") || lower.endsWith(".htm")
                require(html || lower.endsWith(".txt")) { here.getString(R.string.editor_tuixtactivity_choose_a_txt_or_html_ascii_file_4714f) }
                val kb = maxOf(32, LauncherSettings.getInt(Behavior.ascii_animation_max_file_kb))
                val limit = if (html) kb * 1024 * 16 else kb * 1024
                val bytes = ByteArrayOutputStream().also { out ->
                    checkNotNull(here.contentResolver.openInputStream(uri)) { here.getString(R.string.editor_tuixtactivity_unable_to_read_selected_file_8a911) }.use { input ->
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            require(total <= limit) { here.getString(R.string.editor_tuixtactivity_file_exceeds_kb_limit_9bba2, limit / 1024) }
                            out.write(buffer, 0, read)
                        }
                    }
                }.toByteArray()
                val text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                require(text.isNotBlank()) { here.getString(R.string.editor_tuixtactivity_ascii_import_failed_empty_file_65e17) }
                Triple(text, html, AsciiAnimationManager.supportedFrameCount(text))
            }) { front, result ->
                result.onSuccess { (text, html, frames) ->
                    write(front, text, "ascii -import")
                    val message = when {
                        frames < 2 -> front.getString(if (html) R.string.editor_tuixtactivity_imported_colored_ascii_html_9668a else R.string.editor_tuixtactivity_imported_ascii_txt_e5ed8)
                        LauncherSettings.getBoolean(Behavior.ascii_animation) -> front.getString(R.string.editor_tuixtactivity_imported_animated_ascii_frames_d5b9c, frames)
                        else -> front.getString(R.string.editor_tuixtactivity_imported_frames_enable_animated_ascii_to_p_6960c, frames)
                    }
                    Toast.makeText(front, message, Toast.LENGTH_LONG).show()
                }.onFailure { e ->
                    Toast.makeText(front, e.message ?: front.getString(R.string.editor_tuixtactivity_ascii_import_failed_73d26), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
