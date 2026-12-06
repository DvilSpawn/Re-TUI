package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.settings.FormatTokens
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.presentation.SettingsPane.FlowLayout
import ohi.andre.consolelauncher.presentation.SettingsPane.dp

/**
 * Edits a format string such as `[%t] %pkg: %[100][teal]title` without knowing the syntax: the format shows as
 * pieces (words you typed, and placeholders by what they stand for), tap one to move, change or remove it, and add
 * placeholders from the list of what this setting understands. The raw string stays one tap away, unchanged.
 */
internal object FormatEditor {
    /** The selected piece, by setting, so a rebuild keeps it. */
    private var selected: Pair<String, Int>? = null

    fun build(act: Activity, k: HomeEditPopup.Kit, bg: Int, s: XMLPrefsSave, value: String): View {
        val name = s.label().orEmpty()
        val tokens = FormatTokens.of(s)
        val pieces = FormatTokens.split(value, tokens).toMutableList()
        val chosen = selected?.takeIf { it.first == name && it.second in pieces.indices }?.second ?: -1
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

        fun save(next: List<String>, keep: Int = -1) {
            selected = if (keep >= 0) name to keep else null
            val joined = next.joinToString("")
            SettingsPane.change(act, mapOf(s to joined), "set $name ${SettingsPane.quote(joined)}")
        }

        // ▸ what it shows now
        col.addView(k.text(act.getString(R.string.settings_page_format_shows), k.dim).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) })
        col.addView(k.text(FormatTokens.sample(value, tokens).ifEmpty { "—" }, k.ink).apply {
            val pad = dp(act, 8); setPadding(pad, pad / 2, pad, pad / 2)
            background = GradientDrawable().apply { setStroke(dp(act, 1), k.dim) }
        })

        // The pieces, in order.
        col.addView(k.text(act.getString(R.string.settings_page_format_pieces), k.dim).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(0, dp(act, 8), 0, 0) })
        val flow = FlowLayout(act, dp(act, 6))
        pieces.forEachIndexed { i, raw ->
            val piece = FormatTokens.read(raw, tokens)
            val on = i == chosen
            val label = label(piece, tokens)
            val isText = piece is FormatTokens.Piece.Text
            flow.addView(SettingsPane.reverse(k.text(label, if (on) bg else if (isText) k.ink else k.accent), on, k).apply {
                val pad = dp(act, 6); setPadding(pad, pad, pad, pad)
                minHeight = dp(act, 36)
                if (!on) background = GradientDrawable().apply { setStroke(dp(act, 1), if (isText) k.dim else k.accent) }
                contentDescription = label
                setOnClickListener { selected = if (on) null else name to i; HomeEditMode.repaint() }
            })
        }
        if (pieces.isEmpty()) flow.addView(k.text(act.getString(R.string.settings_page_format_empty), k.dim))
        col.addView(flow)

        // What can be done with the selected piece.
        if (chosen >= 0) {
            val piece = FormatTokens.read(pieces[chosen], tokens)
            col.addView(k.line(
                k.button("←", act.getString(R.string.settings_page_format_left)) {
                    if (chosen > 0) save(pieces.toMutableList().apply { add(chosen - 1, removeAt(chosen)) }, chosen - 1)
                },
                k.button("→", act.getString(R.string.settings_page_format_right)) {
                    if (chosen < pieces.size - 1) save(pieces.toMutableList().apply { add(chosen + 1, removeAt(chosen)) }, chosen + 1)
                },
                k.button("✕ " + act.getString(R.string.settings_page_format_remove)) { save(pieces.toMutableList().apply { removeAt(chosen) }) }))
            when (piece) {
                is FormatTokens.Piece.Text -> col.addView(k.line(k.text(act.getString(R.string.settings_page_format_text), k.dim),
                    SettingsPane.field(act, k, piece.raw, "") { text -> save(pieces.toMutableList().apply { set(chosen, text) }, chosen) }
                        .apply { minWidth = dp(act, 180) }))
                is FormatTokens.Piece.Condition -> {
                    col.addView(k.line(k.text(FormatTokens.conditionMeaning(tokens) + ":", k.dim),
                        SettingsPane.field(act, k, piece.yes, "") { text -> save(pieces.toMutableList().apply { set(chosen, "%($text/${piece.no})") }, chosen) }
                            .apply { minWidth = dp(act, 140) }))
                    col.addView(k.line(k.text(act.getString(R.string.settings_page_format_otherwise), k.dim),
                        SettingsPane.field(act, k, piece.no, "") { text -> save(pieces.toMutableList().apply { set(chosen, "%(${piece.yes}/$text)") }, chosen) }
                            .apply { minWidth = dp(act, 140) }))
                }
                is FormatTokens.Piece.Recent -> {
                    col.addView(k.line(k.text(act.getString(R.string.settings_page_format_recent_count), k.dim),
                        k.button("−") { save(pieces.toMutableList().apply { set(chosen, "%t(${piece.item})${(piece.count - 1).coerceAtLeast(1)}") }, chosen) },
                        k.text(piece.count.toString(), k.ink, bold = true),
                        k.button("+") { save(pieces.toMutableList().apply { set(chosen, "%t(${piece.item})${piece.count + 1}") }, chosen) }))
                    col.addView(k.line(k.text(act.getString(R.string.settings_page_format_recent_item), k.dim),
                        SettingsPane.field(act, k, piece.item, "") { text -> save(pieces.toMutableList().apply { set(chosen, "%t($text)${piece.count}") }, chosen) }
                            .apply { minWidth = dp(act, 160) }))
                }
                is FormatTokens.Piece.Bar -> col.addView(k.line(k.text(act.getString(R.string.settings_page_format_bar_width), k.dim),
                    k.button("−") { save(pieces.toMutableList().apply { set(chosen, "%a${(piece.width - 1).coerceAtLeast(1)}${piece.fill}") }, chosen) },
                    k.text(piece.width.toString(), k.ink, bold = true),
                    k.button("+") { save(pieces.toMutableList().apply { set(chosen, "%a${piece.width + 1}${piece.fill}") }, chosen) }))
                is FormatTokens.Piece.Field -> if (name in FormatTokens.MODIFIABLE) {
                    // %[length][colour]field
                    val lengths = listOf(null, 20, 40, 100)
                    col.addView(k.text(act.getString(R.string.settings_page_format_length), k.dim).apply { setPadding(0, dp(act, 6), 0, 0) })
                    col.addView(FlowLayout(act, dp(act, 6)).apply {
                        for (n in lengths) {
                            val on = n == piece.length
                            addView(SettingsPane.reverse(k.button(n?.toString() ?: act.getString(R.string.settings_page_format_whole)) {
                                save(pieces.toMutableList().apply { set(chosen, FormatTokens.field(piece.field, n, piece.colour)) }, chosen)
                            }, on, k).apply { setTextColor(if (on) bg else k.dim) })
                        }
                    })
                    col.addView(k.text(act.getString(R.string.settings_page_format_colour), k.dim).apply { setPadding(0, dp(act, 6), 0, 0) })
                    col.addView(FlowLayout(act, dp(act, 6)).apply {
                        val none = piece.colour == null
                        addView(SettingsPane.reverse(k.button(act.getString(R.string.settings_page_format_line_colour)) {
                            save(pieces.toMutableList().apply { set(chosen, FormatTokens.field(piece.field, piece.length, null)) }, chosen)
                        }, none, k).apply { setTextColor(if (none) bg else k.dim) })
                        for (c in FormatTokens.COLOURS) {
                            val on = c.equals(piece.colour, ignoreCase = true)
                            val ink = runCatching { android.graphics.Color.parseColor(c) }.getOrDefault(k.ink)
                            addView(SettingsPane.reverse(k.button("● $c") {
                                save(pieces.toMutableList().apply { set(chosen, FormatTokens.field(piece.field, piece.length, c)) }, chosen)
                            }, on, k).apply { setTextColor(if (on) bg else ink) })
                        }
                    })
                }
            }
        }

        // Add: every placeholder this setting understands, then plain text and a new line.
        col.addView(k.text(act.getString(R.string.settings_page_format_add), k.dim).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(0, dp(act, 8), 0, 0) })
        val add = FlowLayout(act, dp(act, 6))
        val at = if (chosen >= 0) chosen + 1 else pieces.size
        for (token in tokens) {
            val code = when {
                token.code == "%(/)" || token.code == "%(+/)" -> "%(yes/no)"
                else -> token.code
            }
            add.addView(k.button("+ " + token.meaning) { save(pieces.toMutableList().apply { add(at, code) }, at) })
        }
        add.addView(k.button("+ " + act.getString(R.string.settings_page_format_add_text)) { save(pieces.toMutableList().apply { add(at, " ") }, at) })
        col.addView(add)
        return col
    }

    /** How a piece reads: placeholders by meaning, text in quotes with spaces made visible. */
    private fun label(piece: FormatTokens.Piece, tokens: List<FormatTokens.Token>): String = when (piece) {
        is FormatTokens.Piece.Text -> "\"" + piece.raw.replace(' ', '·') + "\""
        is FormatTokens.Piece.Field -> (piece.token?.meaning ?: piece.field) +
            (piece.length?.let { " ≤$it" } ?: "") + (piece.colour?.let { " ● $it" } ?: "")
        is FormatTokens.Piece.Condition -> FormatTokens.conditionMeaning(tokens) + " ? \"" + piece.yes + "\" : \"" + piece.no + "\""
        is FormatTokens.Piece.Recent -> "last ${piece.count}: " + piece.item
        is FormatTokens.Piece.Bar -> "bar ×${piece.width}"
    }.let { if (piece.raw == "%n") "⏎ new line" else it }
}
