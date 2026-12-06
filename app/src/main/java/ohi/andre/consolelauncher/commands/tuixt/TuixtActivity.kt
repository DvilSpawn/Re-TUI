package ohi.andre.consolelauncher.commands.tuixt

import ohi.andre.consolelauncher.R
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.database.Cursor
import android.os.Bundle
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.graphics.Typeface
import ohi.andre.consolelauncher.tuils.FigletFont
import ohi.andre.consolelauncher.tuils.AsciiArtTextView
import ohi.andre.consolelauncher.tuils.asciifx.AsciiEffects
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.ConfirmAction
import ohi.andre.consolelauncher.commands.tuixt.TuixtLayout.addFoldAwareHost
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.borderColor
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.dp
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.rect
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleButton
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleInput
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.stylePanel
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.stylePaneScreen
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.surfaceColor
import ohi.andre.consolelauncher.managers.settings.LauncherSettings.refreshFromLoadedPrefs
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager.XMLPrefsRoot
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.applyFullscreen
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.requestNoTitleIfFullscreen
import ohi.andre.consolelauncher.tuils.Tuils
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import android.content.Intent
import java.util.ArrayList
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.settings.ThemeColorResolver
import ohi.andre.consolelauncher.managers.settings.LauncherSettings.getInt
import ohi.andre.consolelauncher.managers.net.SearchProviderManager
import ohi.andre.consolelauncher.managers.status.AsciiAnimationManager
import ohi.andre.consolelauncher.tuils.LauncherSystemUi
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import java.io.ByteArrayOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

class TuixtActivity : ohi.andre.consolelauncher.localization.LocalizedActivity() {
    private var file: File? = null
    private var recyclerView: RecyclerView? = null
    private var adapter: TuixtAdapter? = null
    private var xmlRoot: XMLPrefsRoot? = null
    private var originalRows: MutableList<TuixtAdapter.SettingsRow>? = null
    private var plainTextEditor: EditText? = null
    private var originalRawText: String? = null
    private var asciiSettingsMode = false
    private var monoSettingsMode = false
    /** The short settings list of Terminal mode; it shares mono's curated-list screen ([monoSettingsMode] is set too). */
    private var terminalSettingsMode = false
    /** Dot mode's short list, on the same curated screen. */
    private var dotSettingsMode = false
    private var appearancePreview: SettingsAppearancePreview? = null
    private var previewKeyboardVisible = false
    private var previewPanelViews: Pair<LinearLayout, TextView>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        requestNoTitleIfFullscreen(this)
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        applyFullscreen(this)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)

        val intent = getIntent()
        asciiSettingsMode = MODE_ASCII_SETTINGS == intent.getStringExtra(MODE)
        terminalSettingsMode = MODE_TERMINAL_SETTINGS == intent.getStringExtra(MODE)
        dotSettingsMode = MODE_DOT_SETTINGS == intent.getStringExtra(MODE)
        monoSettingsMode = MODE_MONO_SETTINGS == intent.getStringExtra(MODE) || terminalSettingsMode || dotSettingsMode
        val onlySection = intent.getStringExtra(ONLY_SECTION)
        val excludeSections = intent.getStringArrayListExtra(EXCLUDE_SECTION) ?: listOfNotNull(intent.getStringExtra(EXCLUDE_SECTION))
        val path = intent.getStringExtra(PATH)
        if (path == null && !asciiSettingsMode && !monoSettingsMode) {
            finish()
            return
        }
        file = when {
            asciiSettingsMode -> asciiFile
            // The mono list spans several files; it saves through the adapter, never through this file.
            monoSettingsMode -> File(Tuils.getFolder(), "mono")
            else -> File(path!!)
        }

        val screen = FrameLayout(this)
        stylePaneScreen(this, screen)
        screen.setFitsSystemWindows(false)
        ViewCompat.setOnApplyWindowInsetsListener(screen) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            previewKeyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            appearancePreview?.setAvailableHeight(view.height, previewKeyboardVisible)
            insets
        }
        val fileName = file!!.getName().lowercase(Locale.ROOT)
        val previewRoot = if (asciiSettingsMode || monoSettingsMode) null else XMLPrefsRoot.entries.firstOrNull { fileName == it.path() }
            ?.takeIf { it == XMLPrefsRoot.UI || it == XMLPrefsRoot.THEME || it == XMLPrefsRoot.BEHAVIOR || it == XMLPrefsRoot.TOOLBAR || it == XMLPrefsRoot.SUGGESTIONS }
        // In landscape the preview gets its own pane beside the settings instead of a strip above them.
        val previewSplit = if (previewRoot != null && TuixtLayout.usesPreviewSplit(this)) TuixtLayout.addPreviewSplit(this, screen) else null
        val contentHost = previewSplit?.second ?: addFoldAwareHost(this, screen, ViewGroup.LayoutParams.MATCH_PARENT)
        val viewport = FrameLayout(this)
        contentHost.addView(viewport, ViewGroup.LayoutParams(-1, -1))
        val surface = layoutInflater.inflate(R.layout.settings_surface, viewport, false)
        val root = surface.findViewById<LinearLayout>(R.id.settings_panel)
        stylePanel(this, root)
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            appearancePreview?.setAvailableHeight(bottom - top, previewKeyboardVisible)
        }
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val header = surface.findViewById<TextView>(R.id.settings_header)
        header.setText(
            when {
                asciiSettingsMode -> getString(R.string.editor_tuixtactivity_ascii_settings_4a299)
                terminalSettingsMode -> getString(R.string.term_settings_title)
                dotSettingsMode -> getString(R.string.dot_settings_title)
                monoSettingsMode -> getString(R.string.mono_settings_title)
                onlySection != null -> getString(R.string.editor_tuixtactivity_behavior_70e30, onlySection)
                else -> getString(R.string.editor_tuixtactivity_themer_93fef, file!!.getName())
            }
        )
        TuixtTheme.stylePaneHeader(this, header)
        viewport.addView(surface, FrameLayout.LayoutParams(-1, -1))
        ohi.andre.consolelauncher.help.PanelBackdrop.install(viewport)
        ohi.andre.consolelauncher.tuils.frame.TerminalBorderRuntime.bind(root, header)

        // RecyclerView
        recyclerView = RecyclerView(this)
        recyclerView!!.setLayoutParams(
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        recyclerView!!.setLayoutManager(LinearLayoutManager(this))
        if (asciiSettingsMode) {
            root.addView(buildAsciiActions())
        }
        if (monoSettingsMode) {
            root.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(this@TuixtActivity, 10f))
                addAsciiAction(this, getString(R.string.mono_settings_all)) {
                    ohi.andre.consolelauncher.presentation.HomeEditMode.openSettingsFrom(this@TuixtActivity, null)
                    finish()
                }
                // Terminal mode's fetch shows ascii.txt; change the art from here.
                if (terminalSettingsMode) addAsciiAction(this, getString(R.string.term_settings_ascii)) {
                    startActivity(android.content.Intent(this@TuixtActivity, TuixtActivity::class.java).putExtra(MODE, MODE_ASCII_SETTINGS))
                }
            })
        }
        root.addView(recyclerView)

        // Bottom Bar (Search + Buttons)
        val bottomBar = LinearLayout(this)
        bottomBar.setOrientation(LinearLayout.VERTICAL)
        bottomBar.setPadding(10, 10, 10, 10)
        bottomBar.setBackground(rect(this, surfaceColor(), borderColor(), 1.25f))

        // Search Box
        val searchBox = EditText(this)
        searchBox.setHint(getString(R.string.editor_tuixtactivity_search_settings_d25ad))
        styleInput(this, searchBox)
        bottomBar.addView(searchBox)

        // Action Buttons
        val btnLayout = LinearLayout(this)
        btnLayout.setOrientation(LinearLayout.HORIZONTAL)
        btnLayout.setPadding(0, 10, 0, 0)

        val btnCancel = TextView(this)
        btnCancel.setText(getString(R.string.editor_tuixtactivity_cancel_1507c))
        styleButton(this, btnCancel, false)
        btnCancel.setOnClickListener(View.OnClickListener { v: View? -> attemptClose() })
        btnLayout.addView(btnCancel)

        val spacer = View(this)
        spacer.setLayoutParams(LinearLayout.LayoutParams(0, 1, 1f))
        // Settings for the current home mode, or all of them; search always looks through all of them.
        modeToggle = TextView(this).also { toggle ->
            styleButton(this, toggle, false)
            toggle.visibility = View.GONE
            toggle.setOnClickListener {
                showAllModes = !showAllModes
                runCatching { getSharedPreferences(VIEW_PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ALL_MODES, showAllModes).apply() }
                applyModeFilter()
                filter(searchQuery)
            }
            btnLayout.addView(toggle, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 12 })
        }
        btnLayout.addView(spacer)

        val btnSave = TextView(this)
        btnSave.setText(getString(R.string.editor_tuixtactivity_save_50815))
        styleButton(this, btnSave, true)
        btnSave.setOnClickListener(View.OnClickListener { v: View? ->
            var saved = false
            var rawSettingsFile = false
            if (adapter != null) {
                try {
                    adapter!!.saveAll(this, recyclerView)
                    saved = true
                } catch (e: Exception) {
                    Toast.makeText(this, getString(R.string.editor_tuixtactivity_error_saving_540ec, e.message), Toast.LENGTH_LONG).show()
                }
            } else if (plainTextEditor != null) {
                try {
                    val currentText = plainTextEditor!!.getText().toString()
                    val target = checkNotNull(file)
                    if (target.canonicalFile.parentFile == Tuils.getFolder().canonicalFile &&
                        XMLPrefsRoot.entries.any { it.path == target.name }) {
                        rawSettingsFile = true
                        XMLPrefsManager.saveRawSettings(this, target, currentText)
                    } else {
                        val atomic = android.util.AtomicFile(target)
                        val output = atomic.startWrite()
                        try {
                            output.write(currentText.toByteArray(Charsets.UTF_8))
                            atomic.finishWrite(output)
                        } catch (error: Exception) { atomic.failWrite(output); throw error }
                    }
                    refreshFromLoadedPrefs()
                    originalRawText = currentText
                    saved = true
                } catch (e: Exception) {
                    Toast.makeText(this, getString(R.string.editor_tuixtactivity_error_saving_540ec, e.message), Toast.LENGTH_LONG).show()
                }
            }
            if (saved) {
                ThemeColorResolver.clearPreview()
                Toast.makeText(this, getString(R.string.editor_tuixtactivity_changes_saved_previewing_launcher_8e180), Toast.LENGTH_SHORT)
                    .show()
                if (plainTextEditor != null && !rawSettingsFile) LauncherActivity.previewIfRunning()
                appearancePreview?.onSaved()
                stylePaneScreen(this, screen)
                stylePanel(this, root)
                TuixtTheme.stylePaneHeader(this, header)
                previewPanelViews?.let { (panel, title) -> stylePanel(this, panel); TuixtTheme.stylePaneHeader(this, title) }
                styleInput(this, searchBox)
                styleButton(this, btnCancel, false)
                styleButton(this, btnSave, true)
                adapter?.restyleVisibleControls(recyclerView)
            }
        })
        btnLayout.addView(btnSave)

        bottomBar.addView(btnLayout)
        root.addView(bottomBar)

        // Load data
        for (rootEnum in XMLPrefsRoot.entries.toTypedArray()) {
            if (fileName == rootEnum.path()) {
                xmlRoot = rootEnum
                break
            }
        }

        if (asciiSettingsMode || monoSettingsMode) {
            originalRows = when {
                terminalSettingsMode -> buildTerminalSettingsRows()
                dotSettingsMode -> buildDotSettingsRows()
                monoSettingsMode -> buildMonoSettingsRows()
                else -> buildAsciiSettingsRows()
            }
            adapter = TuixtAdapter(originalRows!!.toMutableList(), null)
            recyclerView!!.setAdapter(adapter)
            adapter?.restoreDraftState(savedInstanceState?.getBundle("appearance_draft"))

            searchBox.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {
                }

                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                    filter(s.toString())
                }

                override fun afterTextChanged(s: Editable?) {}
            })
        } else if (xmlRoot != null) {
            allRows = buildRows(xmlRoot!!, file!!).filter {
                when {
                    onlySection != null -> it.section == onlySection
                    excludeSections.isNotEmpty() -> it.section !in excludeSections
                    else -> true
                }
            }
            showAllModes = runCatching { getSharedPreferences(VIEW_PREFS, MODE_PRIVATE).getBoolean(KEY_ALL_MODES, false) }.getOrDefault(false)
            originalRows = modeRows().toMutableList()
            modeToggle?.visibility = View.VISIBLE
            updateModeToggle()
            adapter = TuixtAdapter(
                originalRows!!.toMutableList(),
                file,
                ::openSearchProviders,
                accordionSections = true,
                initialSection = onlySection,
                onDraftChanged = { appearancePreview?.refresh() }
            )
            recyclerView!!.setAdapter(adapter)
            adapter?.restoreDraftState(savedInstanceState?.getBundle("appearance_draft"))
            if (previewRoot != null) {
                appearancePreview = SettingsAppearancePreview(this, { item -> adapter?.draftValue(item) }, { item -> adapter?.hasDraft(item) == true },
                    wholeHome = previewSplit != null).also {
                    val previewPanel = previewSplit?.let { split -> addPreviewPanel(split.first) }
                    if (previewPanel == null) root.addView(it, 0, LinearLayout.LayoutParams(-1, -2))
                    else { previewPanel.addView(it, LinearLayout.LayoutParams(-1, 0, 1f)); it.fillHeight() }
                    it.restorePage(savedInstanceState?.getInt("appearance_page") ?: 0)
                    it.refresh()
                }
            }
            if (xmlRoot == XMLPrefsRoot.THEME) {
                root.addView(buildResetAdvancedThemeAction(), 1)
            }

            searchBox.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {
                }

                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                    filter(s.toString())
                }

                override fun afterTextChanged(s: Editable?) {}
            })
        } else {
            recyclerView!!.setVisibility(View.GONE)
            searchBox.setVisibility(View.GONE)

            plainTextEditor = EditText(this)
            plainTextEditor!!.setLayoutParams(
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            )
            plainTextEditor!!.setGravity(Gravity.TOP)
            TuixtTheme.styleInput(this, plainTextEditor!!)

            try {
                val fis = FileInputStream(file)
                originalRawText = Tuils.convertStreamToString(fis)
                plainTextEditor!!.setText(originalRawText)
                fis.close()
            } catch (e: Exception) {
                originalRawText = ""
                plainTextEditor!!.setText("")
            }

            root.addView(plainTextEditor, 2)
            if (savedInstanceState?.containsKey("plain_text_draft") == true) {
                plainTextEditor?.setText(savedInstanceState.getString("plain_text_draft"))
            }
        }

        setContentView(screen)
        // Opened from settings search: show just that setting (clearing the box shows the whole page again).
        if (savedInstanceState == null && adapter != null) intent.getStringExtra(FOCUS)?.let { searchBox.setText(it) }
    }

    /** The landscape preview pane, framed like the settings panel beside it. */
    private fun addPreviewPanel(pane: FrameLayout): LinearLayout {
        val viewport = FrameLayout(this)
        pane.addView(viewport, ViewGroup.LayoutParams(-1, -1))
        val surface = layoutInflater.inflate(R.layout.settings_surface, viewport, false)
        val panel = surface.findViewById<LinearLayout>(R.id.settings_panel)
        val title = surface.findViewById<TextView>(R.id.settings_header)
        title.setText(R.string.settings_preview_title)
        stylePanel(this, panel)
        TuixtTheme.stylePaneHeader(this, title)
        viewport.addView(surface, FrameLayout.LayoutParams(-1, -1))
        ohi.andre.consolelauncher.help.PanelBackdrop.install(viewport)
        ohi.andre.consolelauncher.tuils.frame.TerminalBorderRuntime.bind(panel, title)
        previewPanelViews = panel to title
        return panel
    }

    override fun onResume() {
        super.onResume()
        applyFullscreen(this)
        adapter?.reloadSaved()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyFullscreen(this)
        }
    }

    private val asciiFile: File
        get() = File(Tuils.getFolder(), "ascii.txt")

    private fun buildAsciiActions(): View {
        val actions = LinearLayout(this)
        actions.setOrientation(LinearLayout.VERTICAL)
        actions.setPadding(0, 0, 0, dp(this, 10f))

        addAsciiAction(actions, getString(R.string.editor_tuixtactivity_ascii_txt_2739a)) {
            openAsciiTxt()
        }
        addAsciiAction(actions, getString(R.string.editor_tuixtactivity_import_ascii_txt_9b586)) {
            launchAsciiImportPicker()
        }
        addAsciiAction(actions, getString(R.string.editor_tuixtactivity_ascii_type_text)) {
            showAsciiTextSheet()
        }

        return actions
    }

    private fun addAsciiAction(container: LinearLayout, label: String, action: () -> Unit) {
        val button = TextView(this)
        button.setText(label)
        button.setGravity(Gravity.CENTER)
        styleButton(this, button, false)
        button.setOnClickListener { action() }

        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.setMargins(0, 0, 0, dp(this, 8f))
        container.addView(button, params)
    }

    private fun buildResetAdvancedThemeAction(): View {
        val button = TextView(this)
        button.text = getString(R.string.editor_tuixtactivity_reset_advanced_colors)
        styleButton(this, button, false)
        button.setOnClickListener {
            TuixtDialog.showConfirm(
                this,
                getString(R.string.editor_tuixtactivity_reset_advanced_colors),
                getString(R.string.editor_tuixtactivity_reset_advanced_colors_message),
                getString(R.string.editor_tuixtactivity_reset),
                getString(R.string.editor_tuixtactivity_keep_editing_ced7d),
                ConfirmAction { adapter?.resetAdvancedThemeColors() }
            )
        }
        button.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(this@TuixtActivity, 8f) }
        return button
    }

    private fun buildAsciiSettingsRows(): MutableList<TuixtAdapter.SettingsRow> {
        val rows: MutableList<TuixtAdapter.SettingsRow> = ArrayList()

        addSection(rows, getString(R.string.editor_tuixtactivity_ascii_txt_2739a))
        rows.add(TuixtAdapter.SettingsRow.setting(Ui.show_ascii, getString(R.string.editor_tuixtactivity_ascii_txt_2739a)))
        rows.add(TuixtAdapter.SettingsRow.setting(Ui.show_ascii_landscape, getString(R.string.editor_tuixtactivity_ascii_txt_2739a)))
        rows.add(TuixtAdapter.SettingsRow.setting(Ui.ascii_max_lines, getString(R.string.editor_tuixtactivity_ascii_txt_2739a)))
        rows.add(TuixtAdapter.SettingsRow.setting(Ui.ascii_pane_height_rows, getString(R.string.editor_tuixtactivity_ascii_txt_2739a)))

        addSection(rows, getString(R.string.editor_tuixtactivity_animation_62afd))
        rows.add(TuixtAdapter.SettingsRow.setting(Behavior.ascii_animation, getString(R.string.editor_tuixtactivity_animation_62afd)))
        rows.add(TuixtAdapter.SettingsRow.setting(Behavior.ascii_animation_frame_delay_ms, getString(R.string.editor_tuixtactivity_animation_62afd)))
        rows.add(TuixtAdapter.SettingsRow.setting(Behavior.ascii_animation_max_file_kb, getString(R.string.editor_tuixtactivity_animation_62afd)))
        rows.add(TuixtAdapter.SettingsRow.setting(Behavior.ascii_effect, getString(R.string.editor_tuixtactivity_animation_62afd)))
        rows.add(TuixtAdapter.SettingsRow.setting(Behavior.ascii_effect_speed, getString(R.string.editor_tuixtactivity_animation_62afd)))
        rows.add(TuixtAdapter.SettingsRow.setting(Behavior.ascii_effect_loop_seconds, getString(R.string.editor_tuixtactivity_animation_62afd)))

        addSection(rows, getString(R.string.editor_tuixtactivity_layout_972ad))
        rows.add(TuixtAdapter.SettingsRow.setting(Ui.ascii_index, getString(R.string.editor_tuixtactivity_layout_972ad)))
        rows.add(TuixtAdapter.SettingsRow.setting(Ui.ascii_status_alignment, getString(R.string.editor_tuixtactivity_layout_972ad)))

        addSection(rows, getString(R.string.editor_tuixtactivity_colors_88d5e))
        rows.add(TuixtAdapter.SettingsRow.setting(Theme.ascii_text_color, getString(R.string.editor_tuixtactivity_colors_88d5e)))
        rows.add(TuixtAdapter.SettingsRow.setting(Theme.ascii_status_background_color, getString(R.string.editor_tuixtactivity_colors_88d5e)))
        rows.add(TuixtAdapter.SettingsRow.setting(Theme.ascii_status_text_shadow_color, getString(R.string.editor_tuixtactivity_colors_88d5e)))

        return rows
    }

    /** Only what changes the mono home: everything else is overridden or hidden while mono is on. */
    private fun buildMonoSettingsRows(): MutableList<TuixtAdapter.SettingsRow> {
        val rows: MutableList<TuixtAdapter.SettingsRow> = ArrayList()
        for ((title, settings) in listOf(
            R.string.mono_settings_mode to listOf<XMLPrefsSave>(Behavior.launcher_mode),
            // Ink and paper only show under the custom preset; see TuixtAdapter.hiddenByDraft.
            R.string.mono_settings_preset to listOf(Behavior.mono_preset, Behavior.mono_ink_color, Behavior.mono_paper_color),
            R.string.mono_settings_home to listOf(Behavior.mono_layout_style, Behavior.mono_layout),
            R.string.mono_settings_screen to listOf(Behavior.enable_crt_filter, Ui.enable_crt_vignette),
            R.string.mono_settings_weather to listOf(Ui.show_weather, Behavior.weather_location,
                Behavior.weather_temperature_measure, Behavior.weather_update_time),
        )) {
            val section = getString(title)
            addSection(rows, section)
            settings.forEach { rows.add(TuixtAdapter.SettingsRow.setting(it, section)) }
        }
        return rows
    }

    /** Only what changes the dot home. */
    private fun buildDotSettingsRows(): MutableList<TuixtAdapter.SettingsRow> {
        val rows: MutableList<TuixtAdapter.SettingsRow> = ArrayList()
        for ((title, settings) in listOf(
            R.string.mono_settings_mode to listOf<XMLPrefsSave>(Behavior.launcher_mode),
            R.string.dot_settings_apps to listOf(Behavior.dot_apps),
            R.string.dot_settings_dot to listOf(Theme.dot_ink_color, Behavior.dot_blink, Behavior.dot_ripples),
            R.string.dot_settings_rings to listOf(Behavior.dot_dial, Behavior.dot_rings, Behavior.dot_notifications, Behavior.dot_hint),
            R.string.mono_settings_weather to listOf(Ui.show_weather, Behavior.weather_location,
                Behavior.weather_temperature_measure, Behavior.weather_update_time),
        )) {
            val section = getString(title)
            addSection(rows, section)
            settings.forEach { rows.add(TuixtAdapter.SettingsRow.setting(it, section)) }
        }
        return rows
    }

    /** Only what changes the terminal pane: its fetch, the colours it is drawn in, the sessions and the weather. */
    private fun buildTerminalSettingsRows(): MutableList<TuixtAdapter.SettingsRow> {
        val rows: MutableList<TuixtAdapter.SettingsRow> = ArrayList()
        for ((title, settings) in listOf(
            R.string.mono_settings_mode to listOf<XMLPrefsSave>(Behavior.launcher_mode),
            R.string.term_settings_fetch to listOf(Ui.username, Ui.deviceName, Theme.ascii_text_color),
            R.string.term_settings_colours to listOf(Theme.input_text_color, Theme.device_text_color, Theme.output_text_color,
                Theme.terminal_pill_color, Theme.terminal_pill2_color, Theme.terminal_overlay_color),
            R.string.term_settings_terminals to listOf(Theme.workspace_output_text_color, Theme.workspace_output_background_color),
            R.string.mono_settings_weather to listOf(Ui.show_weather, Behavior.weather_location,
                Behavior.weather_temperature_measure, Behavior.weather_update_time),
        )) {
            val section = getString(title)
            addSection(rows, section)
            settings.forEach { rows.add(TuixtAdapter.SettingsRow.setting(it, section)) }
        }
        return rows
    }

    private var allRows: List<TuixtAdapter.SettingsRow>? = null
    private var showAllModes = false
    private var modeToggle: TextView? = null
    private var searchQuery = ""

    /** [allRows] narrowed to the settings that change the current home mode, unless all are asked for. */
    private fun modeRows(): List<TuixtAdapter.SettingsRow> {
        val rows = allRows ?: return emptyList()
        if (showAllModes) return rows
        val mode = ohi.andre.consolelauncher.managers.settings.LauncherMode.current()
        val kept = rows.filter { it.sectionHeader || it.item == null || ohi.andre.consolelauncher.managers.settings.SettingModes.appliesTo(it.item, mode) }
        // Drop section headings left with nothing under them.
        return kept.filterIndexed { index, row -> !row.sectionHeader || kept.getOrNull(index + 1)?.let { !it.sectionHeader } == true }
    }

    private fun applyModeFilter() {
        if (allRows == null) return
        originalRows = modeRows().toMutableList()
        updateModeToggle()
    }

    private fun updateModeToggle() {
        val mode = ohi.andre.consolelauncher.managers.settings.LauncherMode.current()
        modeToggle?.text = if (showAllModes) getString(R.string.settings_mode_filter_all)
            else getString(R.string.settings_mode_filter_current, mode.replaceFirstChar { it.titlecase(Locale.getDefault()) })
        modeToggle?.contentDescription = getString(R.string.settings_mode_filter_description)
    }

    private fun filter(query: String) {
        searchQuery = query
        val rows = originalRows ?: return
        if (query.trim().isEmpty()) {
            adapter!!.updateRows(rows.toMutableList(), false)
            return
        }
        // Search finds every setting, marking the ones that do not change the current mode.
        allRows?.let { every ->
            val mode = ohi.andre.consolelauncher.managers.settings.LauncherMode.current()
            val lower = query.lowercase(Locale.getDefault())
            val found: MutableList<TuixtAdapter.SettingsRow> = ArrayList()
            var heading: TuixtAdapter.SettingsRow? = null
            for (row in every) {
                if (row.sectionHeader) { heading = row; continue }
                val item = row.item ?: continue
                val hit = item.label()!!.lowercase(Locale.getDefault()).contains(lower) ||
                    settingDisplayLabel(this, item).lowercase(Locale.getDefault()).contains(lower) ||
                    item.info(this).lowercase(Locale.getDefault()).contains(lower)
                if (!hit) continue
                if (heading != null && (found.isEmpty() || found.last().section != heading.section)) found.add(heading)
                found.add(row.copy(otherMode = !ohi.andre.consolelauncher.managers.settings.SettingModes.appliesTo(item, mode)))
            }
            adapter!!.updateRows(found, true)
            return
        }

        val filtered: MutableList<TuixtAdapter.SettingsRow> = ArrayList()
        var pendingSection: TuixtAdapter.SettingsRow? = null
        val lower = query.lowercase(Locale.getDefault())
        for (row in rows) {
            if (row.sectionHeader) {
                pendingSection = row
                continue
            }

            val item = row.item ?: continue
            val label = item.label()!!.lowercase(Locale.getDefault())
            val info = item.info(this).lowercase(Locale.getDefault())
            if (label.contains(lower) || info.contains(lower)) {
                if (pendingSection != null && (filtered.isEmpty() || filtered.last().section != pendingSection.section)) {
                    filtered.add(pendingSection)
                }
                filtered.add(row)
            }
        }
        adapter!!.updateRows(filtered, true)
    }

    private fun buildRows(root: XMLPrefsRoot, source: File): MutableList<TuixtAdapter.SettingsRow> {
        val showAnsiPalette = XMLPrefsManager.getBoolean(Behavior.show_tmux_workspace_button)
        val remaining: LinkedHashMap<String, XMLPrefsSave> = LinkedHashMap<String, XMLPrefsSave>()
        for (save in root.enums) {
            // Only hide the editor rows; saved ANSI colors and AUTO inheritance stay active.
            if (save is Theme && save.name.startsWith("ansi_") && !showAnsiPalette) {
                continue
            }
            if (save === Behavior.toggle_output_state || save === Behavior.qalculate) {
                continue
            }
            if (save === Ui.auto_color_pick) {
                continue
            }
            if (XMLPrefsManager.isAsciiArtSetting(save)) {
                continue
            }
            if (XMLPrefsManager.isAdvancedSuggestionSetting(save)) {
                continue
            }
            remaining[save.label()!!] = save
        }

        val groupedRows: LinkedHashMap<String, MutableList<XMLPrefsSave>> =
            LinkedHashMap<String, MutableList<XMLPrefsSave>>()
        try {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(source)
            val xmlRoot = doc.documentElement
            val children = xmlRoot.childNodes
            if (!hasSectionComments(children)) {
                val rows: MutableList<TuixtAdapter.SettingsRow> = ArrayList()
                addDefaultSectionRows(rows, remaining)
                return rows
            }

            var activeSection: String? = null
            for (index in 0..<children.length) {
                val node = children.item(index)
                if (node.nodeType == Node.COMMENT_NODE) {
                    val section = parseSectionComment(node.nodeValue)
                    if (section != null) {
                        activeSection = section
                    }
                } else if (node.nodeType == Node.ELEMENT_NODE) {
                    val element = node as Element
                    val save = remaining.remove(element.nodeName) ?: continue
                    // The code's sections win over older section comments in the file, so regrouping reaches every install.
                    val section = XMLPrefsManager.sectionFor(save)
                    addGroupedRow(groupedRows, section, save)
                }
            }
        } catch (ignored: Exception) {
        }

        for (save in remaining.values) {
            val section = XMLPrefsManager.sectionFor(save)
            addGroupedRow(groupedRows, section, save)
        }

        return flattenGroupedRows(groupedRows)
    }

    private fun addDefaultSectionRows(
        rows: MutableList<TuixtAdapter.SettingsRow>,
        remaining: LinkedHashMap<String, XMLPrefsSave>
    ) {
        val groupedRows: LinkedHashMap<String, MutableList<XMLPrefsSave>> =
            LinkedHashMap<String, MutableList<XMLPrefsSave>>()
        val iterator = remaining.entries.iterator()
        while (iterator.hasNext()) {
            val save = iterator.next().value
            val section = XMLPrefsManager.sectionFor(save)
            addGroupedRow(groupedRows, section, save)
            iterator.remove()
        }
        rows.addAll(flattenGroupedRows(groupedRows))
    }

    private fun hasSectionComments(children: org.w3c.dom.NodeList): Boolean {
        for (index in 0..<children.length) {
            val node = children.item(index)
            if (node.nodeType == Node.COMMENT_NODE && parseSectionComment(node.nodeValue) != null) {
                return true
            }
        }
        return false
    }

    private fun parseSectionComment(raw: String?): String? {
        val value = raw?.trim() ?: return null
        if (!value.startsWith("#")) {
            return null
        }
        val label = value.removePrefix("#").trim()
        return if (label.isEmpty()) null else label
    }

    private fun addSection(rows: MutableList<TuixtAdapter.SettingsRow>, section: String) {
        if (rows.isNotEmpty() && rows.last().section == section) {
            return
        }
        rows.add(TuixtAdapter.SettingsRow.section(section))
    }

    private fun addGroupedRow(
        rows: LinkedHashMap<String, MutableList<XMLPrefsSave>>,
        section: String,
        save: XMLPrefsSave
    ) {
        var bucket = rows[section]
        if (bucket == null) {
            bucket = ArrayList<XMLPrefsSave>()
            rows[section] = bucket
        }
        bucket.add(save)
    }

    private fun flattenGroupedRows(
        groupedRows: LinkedHashMap<String, MutableList<XMLPrefsSave>>
    ): MutableList<TuixtAdapter.SettingsRow> {
        val rows: MutableList<TuixtAdapter.SettingsRow> = ArrayList()
        for (entry in groupedRows.entries) {
            val section = entry.key
            addSection(rows, section)
            for (save in entry.value) {
                rows.add(TuixtAdapter.SettingsRow.setting(save, section))
            }
        }
        return rows
    }

    /**
     * Types text as FIGlet letters with a live preview; an effect chip plays that intro on the preview (tap it to
     * replay). Saving replaces ascii.txt (the old art goes to ascii.txt.bak) and keeps the chosen effect.
     */
    private fun showAsciiTextSheet() {
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        val input = EditText(this)
        input.hint = getString(R.string.editor_tuixtactivity_ascii_type_text_hint)
        input.isSingleLine = true
        styleInput(this, input)
        content.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        var font = FigletFont.DEFAULT
        var effect = LauncherSettings.get(Behavior.ascii_effect)?.takeIf { it in AsciiEffects.NAMES } ?: AsciiEffects.NONE
        var speed = LauncherSettings.get(Behavior.ascii_effect_speed)?.takeIf { it in AsciiEffects.SPEEDS } ?: "normal"
        fun chipRow(names: List<String>, chosen: () -> String, pick: (String) -> Unit): List<TextView> {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            val views = names.map { name ->
                TextView(this).also { chip ->
                    chip.text = name
                    chip.gravity = Gravity.CENTER
                    chip.setOnClickListener { pick(name) }
                    row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { marginEnd = dp(this@TuixtActivity, 6f) })
                }
            }
            content.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(0, dp(this@TuixtActivity, 10f), 0, 0)
                addView(row)
            })
            return views
        }

        val preview = AsciiArtTextView(this)
        preview.setPadding(0, dp(this, 12f), 0, 0)
        fun art(): String = FigletFont.load(this, font)?.render(input.text.toString().trim()).orEmpty()
        lateinit var fontChips: List<TextView>
        lateinit var effectChips: List<TextView>
        lateinit var speedChips: List<TextView>
        fun redraw(replay: Boolean) {
            fontChips.forEach { styleButton(this, it, it.text == font) }
            effectChips.forEach { styleButton(this, it, it.text == effect) }
            speedChips.forEach { styleButton(this, it, it.text == speed) }
            // Auto-fit, as in the ASCII pane: wide text shrinks to the sheet's width.
            preview.setAsciiFrame(art().ifEmpty { FigletFont.load(this, font)?.render("Re:TUI").orEmpty() },
                LauncherSettings.getColor(Theme.ascii_text_color), -1, PREVIEW_ROWS)
            if (replay) preview.playEffect(effect, speed = AsciiEffects.speed(speed))
        }
        fontChips = chipRow(FigletFont.BUNDLED, { font }) { font = it; redraw(true) }
        effectChips = chipRow(AsciiEffects.NAMES, { effect }) { effect = it; redraw(true) }
        speedChips = chipRow(AsciiEffects.SPEEDS, { speed }) { speed = it; redraw(true) }
        content.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        preview.setOnClickListener { preview.playEffect(effect, speed = AsciiEffects.speed(speed)) }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = redraw(false)
            override fun afterTextChanged(s: Editable?) = Unit
        })
        redraw(true)

        TuixtDialog.showContent(
            this,
            getString(R.string.editor_tuixtactivity_ascii_type_text_title),
            content,
            getString(R.string.editor_tuixtactivity_ascii_type_text_save),
            getString(R.string.editor_tuixtactivity_cancel_1507c),
            ConfirmAction { art().takeIf { it.isNotBlank() }?.let { saveAsciiText(it, effect, speed) } }
        )
    }

    private fun saveAsciiText(art: String, effect: String, speed: String) {
        val file = asciiFile
        try {
            file.parentFile?.mkdirs()
            if (file.exists()) file.copyTo(File(file.parentFile, "ascii.txt.bak"), overwrite = true)
            Tuils.write(file, "", art + "\n")
        } catch (e: Exception) {
            notifyAsciiImport(getString(R.string.editor_tuixtactivity_could_not_write_ascii_txt_5d089, e.message), true)
            return
        }
        // Typed art is meant to be seen: turn the ASCII pane on if it is off, and keep the effect it was previewed with.
        val changes = LinkedHashMap<XMLPrefsSave, String?>()
        if (!LauncherSettings.getBoolean(Ui.show_ascii)) changes[Ui.show_ascii] = "true"
        if (effect != LauncherSettings.get(Behavior.ascii_effect)) changes[Behavior.ascii_effect] = effect
        if (speed != LauncherSettings.get(Behavior.ascii_effect_speed)) changes[Behavior.ascii_effect_speed] = speed
        if (changes.isNotEmpty()) LauncherSettings.applyChanges(this, changes)
        reloadLauncherForAscii(getString(R.string.editor_tuixtactivity_ascii_type_text_saved))
    }

    private fun openAsciiTxt() {
        val file = asciiFile
        try {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            if (!file.exists()) {
                Tuils.write(file, "", "")
            }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.editor_tuixtactivity_could_not_create_ascii_txt_62630, e.message), Toast.LENGTH_LONG).show()
            return
        }

        val intent = Intent(this, TuixtActivity::class.java)
        intent.putExtra(PATH, file.absolutePath)
        startActivityForResult(intent, ASCII_TXT_REQUEST)
    }

    private fun openSearchProviders() {
        SearchProviderManager.load()
        val intent = Intent(this, TuixtActivity::class.java)
        intent.putExtra(PATH, SearchProviderManager.file().absolutePath)
        startActivityForResult(intent, LauncherActivity.TUIXT_REQUEST)
        overridePendingTransition(0, 0)
    }

    private fun launchAsciiImportPicker() {
        notifyAsciiImport(getString(R.string.editor_tuixtactivity_opening_ascii_file_picker_0304c), false)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.setType("*/*")
        intent.putExtra(
            Intent.EXTRA_MIME_TYPES,
            arrayOf<String>("text/plain", "text/html", "text/*", "application/octet-stream")
        )
        try {
            startActivityForResult(intent, ASCII_IMPORT_REQUEST)
        } catch (e: ActivityNotFoundException) {
            notifyAsciiImport(getString(R.string.editor_tuixtactivity_ascii_file_picker_is_unavailable_on_this_d_f32c0), true)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        Log.i("TUI-ASCII", "onActivityResult request=" + requestCode + " result=" + resultCode + " data=" + (data != null))
        if (requestCode == ASCII_TXT_REQUEST) {
            if (resultCode == SAVE_PRESSED) {
                reloadLauncherForAscii(getString(R.string.editor_tuixtactivity_ascii_txt_saved_55025))
            }
        } else if (requestCode == ASCII_IMPORT_REQUEST) {
            handleAsciiImportResult(resultCode, data)
        }
    }

    private fun handleAsciiImportResult(resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data == null || data.data == null) {
            notifyAsciiImport(getString(R.string.editor_tuixtactivity_ascii_import_cancelled_1ca68), false)
            return
        }

        val uri = data.data ?: return
        var sourceName = getDisplayName(uri)
        if (sourceName == null || sourceName.trim { it <= ' ' }.isEmpty()) {
            sourceName = uri.lastPathSegment
        }
        if (!isAsciiImportFileName(sourceName)) {
            notifyAsciiImport(getString(R.string.editor_tuixtactivity_choose_a_txt_or_html_ascii_file_4714f), true)
            return
        }

        val maxBytes = maxOf(32, getInt(Behavior.ascii_animation_max_file_kb)) * 1024
        val htmlSource = sourceName?.lowercase(Locale.ROOT)?.endsWith(".html") == true ||
            sourceName?.lowercase(Locale.ROOT)?.endsWith(".htm") == true
        val sourceLimit = if (htmlSource) maxBytes.coerceAtMost(Int.MAX_VALUE / 16) * 16 else maxBytes
        val text = try {
            decodeUtf8(readUriBytes(uri, sourceLimit))
        } catch (e: Exception) {
            notifyAsciiImport(
                if (e.message == null) getString(R.string.editor_tuixtactivity_ascii_import_failed_73d26) else getString(R.string.editor_tuixtactivity_ascii_import_failed_4b2e0, e.message),
                true
            )
            return
        }

        if (text.trim { it <= ' ' }.isEmpty()) {
            notifyAsciiImport(getString(R.string.editor_tuixtactivity_ascii_import_failed_empty_file_65e17), true)
            return
        }

        val frameCount = AsciiAnimationManager.supportedFrameCount(text)
        try {
            Tuils.write(asciiFile, "", text)
        } catch (e: Exception) {
            notifyAsciiImport(getString(R.string.editor_tuixtactivity_could_not_write_ascii_txt_5d089, e.message), true)
            return
        }

        val message = if (frameCount < 2) {
            if (htmlSource) getString(R.string.editor_tuixtactivity_imported_colored_ascii_html_9668a) else getString(R.string.editor_tuixtactivity_imported_ascii_txt_e5ed8)
        } else if (LauncherSettings.getBoolean(Behavior.ascii_animation)) {
            getString(R.string.editor_tuixtactivity_imported_animated_ascii_frames_d5b9c, frameCount)
        } else {
            getString(R.string.editor_tuixtactivity_imported_frames_enable_animated_ascii_to_p_6960c, frameCount)
        }
        reloadLauncherForAscii(message)
    }

    private fun readUriBytes(uri: Uri, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        getContentResolver().openInputStream(uri).use { input ->
            checkNotNull(input) { getString(R.string.editor_tuixtactivity_unable_to_read_selected_file_8a911) }
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) {
                    break
                }
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException(getString(R.string.editor_tuixtactivity_file_exceeds_kb_limit_9bba2, (maxBytes / 1024)))
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    private fun getDisplayName(uri: Uri): String? {
        var cursor: Cursor? = null
        try {
            cursor = getContentResolver().query(
                uri,
                arrayOf<String>(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )
            if (cursor != null && cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) {
                    return cursor.getString(index)
                }
            }
        } catch (ignored: Exception) {
        } finally {
            if (cursor != null) {
                cursor.close()
            }
        }
        return null
    }

    private fun decodeUtf8(bytes: ByteArray): String {
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }

    private fun isAsciiImportFileName(name: String?): Boolean {
        if (name == null) {
            return false
        }
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".txt") || lower.endsWith(".html") || lower.endsWith(".htm")
    }

    private fun reloadLauncherForAscii(message: String) {
        notifyAsciiImport(message, false)
        LauncherActivity.preview(this)
    }

    private fun notifyAsciiImport(message: String, error: Boolean) {
        if (error) {
            Log.w("TUI-ASCII", message)
        } else {
            Log.i("TUI-ASCII", message)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        attemptClose()
    }

    private fun attemptClose() {
        if (!hasUnsavedChanges()) {
            setResult(BACK_PRESSED)
            finish()
            overridePendingTransition(0, 0)
            return
        }

        TuixtDialog.showConfirm(
            this,
            getString(R.string.editor_tuixtactivity_discard_changes_f99ee),
            getString(R.string.editor_tuixtactivity_unsaved_settings_changes_will_be_lost_697a2),
            getString(R.string.editor_tuixtactivity_discard_36fff),
            getString(R.string.editor_tuixtactivity_keep_editing_ced7d),
            ConfirmAction {
                    setResult(BACK_PRESSED)
                finish()
                overridePendingTransition(0, 0)
            })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBundle("appearance_draft", adapter?.saveDraftState())
        outState.putInt("appearance_page", appearancePreview?.selectedPage() ?: 0)
        plainTextEditor?.let { outState.putString("plain_text_draft", it.text.toString()) }
        super.onSaveInstanceState(outState)
    }

    private fun hasUnsavedChanges(): Boolean {
        if (adapter != null && adapter!!.hasPendingChanges()) {
            return true
        }
        if (plainTextEditor != null) {
            return !TextUtils.equals(originalRawText, plainTextEditor!!.getText().toString())
        }
        return false
    }

    companion object {
        const val PATH: String = "path"
        const val MODE: String = "mode"
        const val MODE_ASCII_SETTINGS: String = "ascii_settings"
        const val MODE_MONO_SETTINGS: String = "mono_settings"
        const val MODE_TERMINAL_SETTINGS: String = "terminal_settings"
        const val MODE_DOT_SETTINGS: String = "dot_settings"

        /** The settings that matter in dot mode, opened by holding the black around the dot. */
        fun dotSettingsIntent(context: android.content.Context): android.content.Intent =
            android.content.Intent(context, TuixtActivity::class.java)
                .putExtra(MODE, MODE_DOT_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        private const val VIEW_PREFS = "settings_view"
        private const val KEY_ALL_MODES = "all_modes"

        /** The settings that matter in terminal mode, opened from the search bar's settings tab. */
        fun terminalSettingsIntent(context: android.content.Context): android.content.Intent =
            android.content.Intent(context, TuixtActivity::class.java)
                .putExtra(MODE, MODE_TERMINAL_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

        /** The settings that matter in mono mode, opened from the mono home's soft keys. */
        fun monoSettingsIntent(context: android.content.Context): android.content.Intent =
            android.content.Intent(context, TuixtActivity::class.java)
                .putExtra(MODE, MODE_MONO_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        private const val PREVIEW_ROWS = 7
        const val ONLY_SECTION: String = "only_section"
        const val FOCUS: String = "focus"
        const val EXCLUDE_SECTION: String = "exclude_section"
        const val ERROR_KEY: String = "error"
        const val BACK_PRESSED: Int = 2
        const val SAVE_PRESSED: Int = 3
        private const val ASCII_TXT_REQUEST: Int = 11
        private const val ASCII_IMPORT_REQUEST: Int = 12
    }
}
