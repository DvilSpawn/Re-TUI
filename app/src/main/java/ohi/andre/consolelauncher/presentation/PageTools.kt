package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.app.ProgressDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.InputType
import android.view.MotionEvent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.PresetPartsSheet
import ohi.andre.consolelauncher.commands.tuixt.TuixtActivity
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog
import ohi.andre.consolelauncher.localization.LanguagePacks
import ohi.andre.consolelauncher.managers.file.FileOperationCancellation
import ohi.andre.consolelauncher.managers.preset.PresetManager
import ohi.andre.consolelauncher.managers.backup.BackupManager
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.tuils.displayMessage
import java.io.File
import java.util.concurrent.CancellationException

/**
 * The settings page's tools that are actions rather than settings: presets (save, share, import, reset, remove),
 * backup and restore, language packs, the crash log, the project's links, the credits opt-in, and the alias and
 * feed files. Dialogs are the launcher's own [TuixtDialog]s, shown over the page; file pickers go through
 * [ToolPicker]. Everything here used to live in the old settings screen.
 */
internal object PageTools {
    /** The tools shown at the top of [path], if it has any. */
    fun addFor(path: String, act: Activity, k: HomeEditPopup.Kit, bg: Int, body: LinearLayout) {
        when (path) {
            "look/presets" -> body.addView(presets(act, k))
            "look/fonts" -> body.addView(fonts(act, k, bg))
            "look/frames" -> body.addView(PageFrames.frames(act, k, bg))
            "more/integrations" -> body.addView(PageIntegrations.integrations(act, k, bg))
            "more/music" -> body.addView(PageIntegrations.music(act, k))
            "more/system" -> body.addView(system(act, k))
            "more/commands" -> body.addView(k.line(k.button("▸ " + act.getString(R.string.settings_page_edit_file, "alias.txt")) { editFile(act, "alias.txt") }))
            "more/rss" -> body.addView(k.line(k.button("▸ " + act.getString(R.string.settings_page_edit_file, "rss.xml")) { editFile(act, "rss.xml") }))
        }
    }

    private fun col(act: Activity) = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    private fun toast(context: Context, message: String?, long: Boolean = false) =
        Toast.makeText(context, message ?: context.getString(R.string.output_error), if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    /** The launcher in front now: a picker or dialog answer can arrive after the launcher was rebuilt. */
    private fun front(act: Activity): Activity = LauncherActivity.instance?.takeIf { !it.isFinishing && !it.isDestroyed } ?: act

    // ── presets ───────────────────────────────────────────────────────────

    private fun presets(act: Activity, k: HomeEditPopup.Kit) = col(act).apply {
        addView(k.line(
            k.button("+ " + act.getString(R.string.hub_save_current_as_preset)) { savePreset(act) },
            k.button("▴ " + act.getString(R.string.hub_create_shareable_configuration)) { share(act) }))
        addView(k.line(
            k.button("▾ " + act.getString(R.string.portable_preset_import)) {
                HomeEditMode.startTool(act, Intent(act, ohi.andre.consolelauncher.commands.tuixt.PresetImportActivity::class.java).setAction(Intent.ACTION_MAIN))
            },
            k.button("◈ " + act.getString(R.string.preset_market_title)) {
                HomeEditMode.startTool(act, Intent(act, ohi.andre.consolelauncher.commands.tuixt.PresetMarketplaceActivity::class.java))
            }))
        addView(k.line(
            k.button("↺ " + act.getString(R.string.hub_reset_preset)) {
                PresetPartsSheet.askReset(act) { parts ->
                    val message = try { PresetPartsSheet.summary(act, PresetManager.reset(parts)) } catch (e: Exception) { e.displayMessage(act) }
                    SettingsPane.say("preset -reset")
                    toast(act, message, long = true)
                    LauncherActivity.instance?.refreshUiInPlace()
                }
            },
            k.button("✕ " + act.getString(R.string.hub_remove_preset)) { removePreset(act) }))
    }

    private fun savePreset(act: Activity) {
        TuixtDialog.showInput(act, act.getString(R.string.themer_save_preset_008df), act.getString(R.string.themer_preset_name_eb39e),
            act.getString(R.string.themer_save_efc00), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.InputAction { value ->
                val name = value?.trim().orEmpty()
                if (name.isEmpty()) return@InputAction
                PresetPartsSheet.askSave(act, name) { parts ->
                    try {
                        val saved = PresetManager.save(act, name, parts)
                        SettingsPane.say("preset -save " + SettingsPane.quote(name))
                        toast(act, act.getString(R.string.themer_preset_saved_bb391))
                        if (saved == ohi.andre.consolelauncher.managers.preset.PresetWallpaper.Saved.UNKNOWN)
                            ohi.andre.consolelauncher.managers.preset.PresetWallpaperPickerActivity.ask(act, name)
                        HomeEditMode.repaint()
                    } catch (e: Exception) { toast(act, e.displayMessage(act)) }
                }
            })
    }

    private fun removePreset(act: Activity) {
        val saved = PresetManager.listSavedPresetFolders().filterNotNull()
        if (saved.isEmpty()) { toast(act, act.getString(R.string.settings_page_presets_none_saved)); return }
        TuixtDialog.showOptions(act, act.getString(R.string.themer_remove_preset_2d12c), saved.toMutableList<String?>(), TuixtDialog.ItemAction { which ->
            val name = saved.getOrNull(which) ?: return@ItemAction
            TuixtDialog.showConfirm(act, act.getString(R.string.themer_remove_preset_2d12c), act.getString(R.string.themer_remove_436e1, name),
                act.getString(R.string.themer_remove_e9639), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction {
                    try {
                        PresetManager.remove(name)
                        SettingsPane.say("preset -rm " + SettingsPane.quote(name))
                        toast(act, act.getString(R.string.themer_preset_removed_3a121))
                        HomeEditMode.repaint()
                    } catch (e: Exception) { toast(act, e.displayMessage(act)) }
                })
        })
    }

    /** A shareable package of the current look or a saved preset, saved where the user picks, then offered to share. */
    private fun share(act: Activity) {
        val presets = PresetManager.listSavedPresetFolders().filterNotNull()
        val options = mutableListOf<String?>(act.getString(R.string.themer_current_active_look_ffd5a))
        presets.forEach { options.add(act.getString(R.string.themer_preset_f6b28, it)) }
        TuixtDialog.showOptions(act, act.getString(R.string.themer_shareable_source_06d7c), options, TuixtDialog.ItemAction { which ->
            val preset = if (which == 0) null else presets.getOrNull(which - 1)
            // The same parts checklist as the marketplace's Share mine, so both make the same package.
            val sheet = PresetPartsSheet.share(act, preset, act.getString(R.string.command_preset_parts_note), extras = true)
            TuixtDialog.showContent(act, act.getString(R.string.share_what), sheet.sheet.view,
                act.getString(R.string.themer_continue_2e026), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction {
                    val labels = sheet.labels?.takeIf { it.isNotEmpty() }
                    val layout = sheet.layout; val ascii = sheet.ascii; val wallpaper = sheet.wallpaper
                    val request = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(BackupManager.PRESET_MIME).putExtra(Intent.EXTRA_TITLE, BackupManager.defaultShareableConfigurationName(preset))
                    ToolPicker.pick(act, request) { code, data ->
                        val uri = data?.data
                        val here = front(act)
                        if (code != Activity.RESULT_OK || uri == null) { toast(here, here.getString(R.string.themer_configuration_export_cancelled_92e07)); return@pick }
                        runFile(here, {
                            try { BackupManager.exportShareableConfiguration(here, uri, preset, labels, layout, ascii, wallpaper) }
                            catch (e: Exception) { deleteDocument(here, uri); throw e }
                        }) { a, result ->
                            result.fold(onSuccess = { cached ->
                                TuixtDialog.showConfirm(a, a.getString(R.string.portable_preset_share), a.getString(R.string.portable_preset_exported),
                                    a.getString(R.string.portable_preset_share), a.getString(R.string.portable_preset_done), TuixtDialog.ConfirmAction { sendPreset(a, cached) })
                            }, onFailure = { toast(a, it.displayMessage(a) ?: a.getString(R.string.themer_configuration_export_failed_36f82), long = true) })
                        }
                    }
                })
        })
    }

    private fun sendPreset(act: Activity, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = BackupManager.PRESET_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri("Re:TUI preset", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        HomeEditMode.startTool(act, Intent.createChooser(send, act.getString(R.string.portable_preset_share)))
    }

    // ── fonts ─────────────────────────────────────────────────────────────

    private val fontsDir get() = File(Tuils.getFolder(), "fonts").apply { mkdirs() }
    private fun isFont(name: String) = name.lowercase().let { it.endsWith(".ttf") || it.endsWith(".otf") }

    /** Every font, each in its own face; tap to use it (undoable like any setting), hold an imported one to delete it. */
    private fun fonts(act: Activity, k: HomeEditPopup.Kit, bg: Int) = col(act).apply {
        val system = LauncherSettings.own(Ui.system_font).toBoolean()
        val current = LauncherSettings.own(Ui.font_file).trim()
        val flow = SettingsPane.FlowLayout(act, SettingsPane.dp(act, 6))
        fun add(label: String, face: android.graphics.Typeface?, on: Boolean, file: File?, use: () -> Unit) {
            flow.addView(SettingsPane.reverse(k.button(label) { use() }.apply {
                if (face != null) typeface = face
                setTextColor(if (on) bg else k.ink)
                if (file != null) setOnLongClickListener { deleteFont(act, file, !system && current == file.name); true }
            }, on, k))
        }
        add(act.getString(R.string.themer_system_29d43), android.graphics.Typeface.DEFAULT, system, null) {
            SettingsPane.change(act, mapOf(Ui.system_font to "true", Ui.font_file to ""), "set system_font true")
        }
        add(Tuils.BUNDLED_FONT_NAME, runCatching { android.graphics.Typeface.createFromAsset(act.assets, Tuils.BUNDLED_FONT_ASSET) }.getOrNull(),
            !system && current.isEmpty(), null) {
            sweepRootFonts()
            SettingsPane.change(act, mapOf(Ui.system_font to "false", Ui.font_file to ""), "set font_file \"\"")
        }
        (fontsDir.listFiles { _, n -> isFont(n) } ?: emptyArray()).sortedBy { it.name.lowercase() }.forEach { file ->
            add(file.nameWithoutExtension, runCatching { android.graphics.Typeface.createFromFile(file) }.getOrNull(), !system && current == file.name, file) {
                useFont(act, file)
            }
        }
        addView(flow)
        addView(k.line(k.button("+ " + act.getString(R.string.hub_import_font)) { importFont(act) }))
        addView(SettingsPane.note(act, k, act.getString(R.string.settings_page_fonts_hold)))
    }

    private fun useFont(act: Activity, file: File) {
        try { android.graphics.Typeface.createFromFile(file) }
        catch (e: Exception) { toast(act, act.getString(R.string.themer_could_not_preview_font_c979a, e.displayMessage(act)), long = true); return }
        SettingsPane.change(act, mapOf(Ui.system_font to "false", Ui.font_file to file.name), "set font_file " + SettingsPane.quote(file.name))
    }

    /** Loose fonts in the launcher folder win when no font is named; the bundled one needs them out of the way. */
    private fun sweepRootFonts() = Tuils.getFolder()?.listFiles()?.filter { it.isFile && isFont(it.name) }?.forEach { Tuils.insertOld(it) }

    private fun deleteFont(act: Activity, file: File, active: Boolean) {
        if (active) { toast(act, act.getString(R.string.themer_select_and_save_another_font_before_deleting_the_active_fo_add4a), long = true); return }
        TuixtDialog.showConfirm(act, act.getString(R.string.themer_delete_font_bdc67), act.getString(R.string.themer_delete_137cd, file.name),
            act.getString(R.string.themer_delete_f6fdb), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction {
                File(Tuils.getFolder(), file.name).takeIf { it.isFile }?.let { Tuils.insertOld(it) }
                toast(act, act.getString(if (!file.exists() || file.delete()) R.string.themer_font_deleted_3f979 else R.string.themer_could_not_delete_font_559bc))
                HomeEditMode.repaint()
            })
    }

    private fun importFont(act: Activity) {
        val request = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-otf",
                "application/vnd.ms-opentype", "application/font-sfnt", "application/octet-stream"))
        ToolPicker.pick(act, request) { code, data ->
            val uri = data?.data
            val here = front(act)
            if (code != Activity.RESULT_OK || uri == null) { toast(here, here.getString(R.string.themer_font_import_cancelled_ae79a)); return@pick }
            runFile(here, {
                val shown = runCatching {
                    here.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment ?: "font.ttf"
                val name = shown.replace('\\', '/').substringAfterLast('/').trim()
                    .replace(Regex("[^A-Za-z0-9._ -]"), "_").replace(Regex("\\s+"), "_").ifEmpty { "font.ttf" }
                require(isFont(name)) { here.getString(R.string.themer_choose_a_ttf_or_otf_font_file_7d188) }
                var dest = File(fontsDir, name)
                var n = 2
                while (dest.exists()) { dest = File(fontsDir, name.substringBeforeLast('.') + "-" + n++ + "." + name.substringAfterLast('.')) }
                try {
                    here.contentResolver.openInputStream(uri).use { input ->
                        checkNotNull(input) { here.getString(R.string.themer_unable_to_read_selected_font_857be) }
                        java.io.FileOutputStream(dest).use { out -> copyFontStream(input, out) }
                    }
                    check(dest.length() > 0L) { here.getString(R.string.themer_font_import_failed_empty_file_a88dd) }
                    android.graphics.Typeface.createFromFile(dest)
                    FileOperationCancellation.check()
                    dest
                } catch (e: Exception) { dest.delete(); throw e }
            }) { a, result ->
                result.fold(onSuccess = { toast(a, a.getString(R.string.themer_font_imported_84bdf)); useFont(a, it) },
                    onFailure = { toast(a, a.getString(R.string.themer_font_import_failed_2185f, it.displayMessage(a)), long = true) })
            }
        }
    }

    // ── system ────────────────────────────────────────────────────────────

    private fun system(act: Activity, k: HomeEditPopup.Kit) = col(act).apply {
        addView(k.line(
            k.button("▴ " + act.getString(R.string.hub_backup)) { backup(act) },
            k.button("▾ " + act.getString(R.string.hub_restore)) { restore(act) }))
        addView(k.line(
            k.button("▸ " + act.getString(R.string.language_packs_title)) {
                HomeEditMode.startTool(act, Intent(act, ohi.andre.consolelauncher.localization.LanguagePackActivity::class.java))
            },
            k.button("▸ " + act.getString(R.string.hub_view_crash_log)) { crashLog(act) }))
        val credits = ohi.andre.consolelauncher.managers.RetuiCreditManager.isDystopiaEnabled(act)
        addView(k.line(k.button((if (credits) "■ " else "□ ") + act.getString(R.string.hub_sign_up_for_retui_credits)) { credits(act, credits) }
            .apply { setTextColor(if (credits) k.accent else k.dim) }))
        addView(k.text(act.getString(R.string.settings_page_community), k.dim).apply { setPadding(0, SettingsPane.dp(act, 10), 0, 0) })
        addView(SettingsPane.FlowLayout(act, SettingsPane.dp(act, 6)).apply {
            addView(k.button("★ " + act.getString(R.string.hub_rate_the_app)) { rate(act) })
            addView(k.button("▸ " + act.getString(R.string.hub_send_feedback)) { feedback(act) })
            addView(k.button(act.getString(R.string.hub_github)) { open(act, GITHUB_URL) })
            addView(k.button(act.getString(R.string.hub_discord)) { open(act, DISCORD_URL) })
            addView(k.button(act.getString(R.string.hub_reddit)) { open(act, REDDIT_URL) })
            addView(k.button(act.getString(R.string.hub_learn_more)) { open(act, LEARN_MORE_URL) })
        })
    }

    private fun backup(act: Activity) {
        TuixtDialog.showOptions(act, act.getString(R.string.themer_backup_protection_6fea3),
            mutableListOf<String?>(act.getString(R.string.themer_encrypt_with_password_1b2c0), act.getString(R.string.themer_export_without_password_159da)),
            TuixtDialog.ItemAction { which -> if (which == 0) backupPassword(act) else pickBackup(act, null) })
    }

    private fun backupPassword(act: Activity) {
        val content = col(act)
        val password = passwordField(act, act.getString(R.string.themer_password_8be3c))
        val confirm = passwordField(act, act.getString(R.string.themer_confirm_password_4a7c5))
        content.addView(password); content.addView(confirm)
        TuixtDialog.showContent(act, act.getString(R.string.themer_backup_password_f6bc2), content,
            act.getString(R.string.themer_export_f3e4f), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction {
                val first = password.text.toString()
                when {
                    first.isEmpty() -> { toast(act, act.getString(R.string.themer_password_is_required_99234)); again { backupPassword(act) } }
                    first != confirm.text.toString() -> { toast(act, act.getString(R.string.themer_passwords_do_not_match_f7c3c)); again { backupPassword(act) } }
                    else -> pickBackup(act, first)
                }
            })
    }

    private fun pickBackup(act: Activity, password: String?) {
        val request = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE, BackupManager.defaultBackupName())
        ToolPicker.pick(act, request) { code, data ->
            val uri = data?.data
            val here = front(act)
            if (code != Activity.RESULT_OK || uri == null) { toast(here, here.getString(R.string.themer_backup_cancelled_8ae7e)); return@pick }
            runFile(here, {
                try { BackupManager.exportBackup(here, uri, password) } catch (e: Exception) { deleteDocument(here, uri); throw e }
            }) { a, result ->
                SettingsPane.say("backup")
                toast(a, result.fold(onSuccess = { a.getString(R.string.themer_backup_exported_and_verified_52e08) },
                    onFailure = { it.displayMessage(a) ?: a.getString(R.string.themer_backup_failed_7fd26) }), long = true)
            }
        }
    }

    private fun restore(act: Activity) {
        val request = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/octet-stream"))
        ToolPicker.pick(act, request) { code, data ->
            val uri = data?.data
            val here = front(act)
            if (code != Activity.RESULT_OK || uri == null) { toast(here, here.getString(R.string.themer_restore_cancelled_56adf)); return@pick }
            runCatching {
                if (data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                    here.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runFile(here, { BackupManager.isEncryptedBackup(here, uri) }) { a, result ->
                result.fold(onSuccess = { encrypted -> if (encrypted) restorePassword(a, uri) else restoreFrom(a, uri, null) },
                    onFailure = { toast(a, it.displayMessage(a) ?: a.getString(R.string.themer_restore_failed_0f5f0), long = true) })
            }
        }
    }

    private fun restorePassword(act: Activity, uri: Uri) {
        val content = col(act)
        val password = passwordField(act, act.getString(R.string.themer_backup_password_d96a6))
        content.addView(password)
        TuixtDialog.showContent(act, act.getString(R.string.themer_restore_password_3ba9b), content,
            act.getString(R.string.themer_restore_3cbe6), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction {
                val value = password.text.toString()
                if (value.isEmpty()) { toast(act, act.getString(R.string.themer_password_is_required_99234)); again { restorePassword(act, uri) } }
                else restoreFrom(act, uri, value)
            })
    }

    private fun restoreFrom(act: Activity, uri: Uri, password: String?) {
        runFile(act, {
            val imported = BackupManager.importBackup(act, uri, password)
            if (imported == null) {
                LanguagePacks.initialize(act.applicationContext)
                val selected = act.getSharedPreferences("launcher-language", Context.MODE_PRIVATE).getString("active", "").orEmpty()
                val available = selected in setOf("", "en") || LanguagePacks.installed().any { it.id == selected }
                LanguagePacks.select(if (available) selected else "en")
            }
            imported
        }) { a, result ->
            result.fold(onSuccess = { imported ->
                if (imported != null) {
                    toast(a, a.getString(R.string.themer_preset_imported_dc305, imported), long = true)
                    HomeEditMode.repaint()
                } else {
                    // Everything changed: the launcher starts again from the restored files.
                    toast(a, a.getString(R.string.themer_backup_restored_reloading_49aae))
                    XMLPrefsManager.dispose()
                    XMLPrefsManager.loadCommons(a)
                    LauncherSettings.refreshFromLoadedPrefs()
                    HomeEditMode.exit()
                    (a as? LauncherActivity)?.reload()
                }
            }, onFailure = {
                toast(a, it.displayMessage(a) ?: a.getString(R.string.themer_restore_failed_0f5f0), long = true)
                if (password != null) restorePassword(a, uri)
            })
        }
    }

    private fun crashLog(act: Activity) {
        val crash = File(Tuils.getFolder(), "crash.txt")
        if (!crash.exists() || crash.length() == 0L) { toast(act, act.getString(R.string.themer_no_crash_log_found_79ebe)); return }
        HomeEditMode.startTool(act, Intent(act, TuixtActivity::class.java).putExtra(TuixtActivity.PATH, crash.absolutePath))
    }

    private fun editFile(act: Activity, name: String) =
        HomeEditMode.startTool(act, Intent(act, TuixtActivity::class.java).putExtra(TuixtActivity.PATH, File(Tuils.getFolder(), name).absolutePath))

    // ── credits ───────────────────────────────────────────────────────────

    /** Re:TUI credits (breach keys, puzzles): off with a tap, on only by holding the fingerprint for three seconds. */
    private fun credits(act: Activity, on: Boolean) {
        val credits = ohi.andre.consolelauncher.managers.RetuiCreditManager
        if (on) {
            credits.setDystopiaEnabled(act, false)
            ohi.andre.consolelauncher.managers.apps.LockdownManager.getInstance(act).stop(act.getString(R.string.themer_lockdown_disabled_5cdbb))
            toast(act, act.getString(R.string.themer_retui_credits_disabled_e91ca))
            HomeEditMode.repaint()
            return
        }
        val k = HomeEditPopup.Kit(act)
        TuixtDialog.showCustom(act, act.getString(R.string.themer_sign_up_for_retui_credits_99c9d), TuixtDialog.ContentFactory { dialog ->
            val content = col(act).apply { gravity = android.view.Gravity.CENTER }
            content.addView(k.text(act.getString(R.string.themer_enables_local_retui_credits_breach_keys_breach_puzzles_pai_408b6), k.ink)
                .apply { gravity = android.view.Gravity.CENTER; setPadding(0, 0, 0, SettingsPane.dp(act, 14)) })
            content.addView(k.text(act.getString(R.string.themer_hold_fingerprint_for_3_seconds_4acf7), k.accent, bold = true)
                .apply { gravity = android.view.Gravity.CENTER; setPadding(0, 0, 0, SettingsPane.dp(act, 10)) })
            val handler = Handler(Looper.getMainLooper())
            val enable = Runnable {
                credits.setDystopiaEnabled(act, true)
                dialog?.dismiss()
                toast(act, act.getString(R.string.themer_retui_credits_enabled_1000_fake_credits_granted_51fe4))
                HomeEditMode.repaint()
            }
            val print = android.widget.ImageButton(act).apply {
                setImageResource(R.drawable.ic_dystopia_fingerprint_24)
                setColorFilter(k.accent, android.graphics.PorterDuff.Mode.SRC_IN)
                background = null
                val pad = SettingsPane.dp(act, 18); setPadding(pad, pad, pad, pad)
                contentDescription = act.getString(R.string.themer_hold_to_sign_up_for_retui_credits_cc650)
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            ohi.andre.consolelauncher.managers.apps.FocusFrictionStyle.vibrate(act, HOLD_PATTERN)
                            handler.postDelayed(enable, HOLD_MS)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            handler.removeCallbacks(enable)
                            ohi.andre.consolelauncher.managers.apps.FocusFrictionStyle.cancelVibration(act)
                            v.isPressed = false
                            if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                        }
                    }
                    true
                }
            }
            content.addView(print, LinearLayout.LayoutParams(SettingsPane.dp(act, 88), SettingsPane.dp(act, 88)))
            content
        })
    }

    // ── links ─────────────────────────────────────────────────────────────

    private fun open(act: Activity, url: String) {
        try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (e: ActivityNotFoundException) { toast(act, act.getString(R.string.themer_no_browser_app_found_e360b)) }
    }

    private fun rate(act: Activity) {
        try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$STORE_ID"))) }
        catch (e: ActivityNotFoundException) { open(act, "https://play.google.com/store/apps/details?id=$STORE_ID") }
    }

    private fun feedback(act: Activity) {
        val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$FEEDBACK_EMAIL")).putExtra(Intent.EXTRA_EMAIL, arrayOf(FEEDBACK_EMAIL))
        try { act.startActivity(Intent(mail).setPackage("com.google.android.gm")) }
        catch (e: ActivityNotFoundException) {
            try { act.startActivity(mail) } catch (e2: ActivityNotFoundException) { toast(act, act.getString(R.string.themer_no_email_app_found_198b3)) }
        }
    }

    // ── shared ────────────────────────────────────────────────────────────

    private fun passwordField(act: Activity, hint: String) = EditText(act).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val k = HomeEditPopup.Kit(act)
        setTextColor(k.ink); setHintTextColor(k.dim); typeface = k.font
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = SettingsPane.dp(act, 10) }
    }

    /** Shows a dialog again once the one closing has gone. */
    private fun again(show: () -> Unit) = Handler(Looper.getMainLooper()).postDelayed(show, 250)

    private fun deleteDocument(context: Context, uri: Uri) {
        try { if (!DocumentsContract.deleteDocument(context.contentResolver, uri)) context.contentResolver.delete(uri, null, null) }
        catch (_: Exception) { runCatching { context.contentResolver.delete(uri, null, null) } }
    }

    /**
     * Runs file work off the main thread behind a progress dialog that can cancel it, then [done] on the main thread
     * with the launcher in front at that moment.
     */
    @Suppress("DEPRECATION")
    fun <T> runFile(act: Activity, work: () -> T, done: (Activity, Result<T>) -> Unit) {
        val token = FileOperationCancellation.Token()
        val progress = ProgressDialog(act).apply {
            setMessage(act.getString(R.string.settings_file_operation_working))
            isIndeterminate = true
            setCancelable(false)
            setButton(android.content.DialogInterface.BUTTON_NEGATIVE, act.getString(R.string.editor_tuixtactivity_cancel_1507c)) { _, _ -> }
        }
        runCatching { progress.show() }
        progress.getButton(android.content.DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
            if (token.requestCancellation()) progress.setMessage(act.getString(R.string.settings_file_operation_cancelling))
        }
        Thread {
            val result = runCatching { FileOperationCancellation.run(token) { work().also { token.markCompleted() } } }
            Handler(Looper.getMainLooper()).post {
                runCatching { progress.dismiss() }
                val here = front(act)
                if (result.exceptionOrNull() is CancellationException) toast(here, here.getString(R.string.settings_file_operation_cancelled))
                else done(here, result)
            }
        }.start()
    }

    private const val MAX_FONT_BYTES = 8L * 1024 * 1024

    /** Copies an imported font, refusing one over [maxBytes] before writing past it. */
    internal fun copyFontStream(input: java.io.InputStream, output: java.io.OutputStream, maxBytes: Long = MAX_FONT_BYTES) {
        try { FileOperationCancellation.copy(input, output, maxBytes) }
        catch (error: java.io.IOException) {
            if (error.message?.startsWith("File exceeds ") == true) throw ohi.andre.consolelauncher.tuils.LocalizedArgumentException(R.string.settings_font_too_large)
            throw error
        }
    }

    private const val STORE_ID = "com.dvil.tui_renewed"
    private const val GITHUB_URL = "https://github.com/DvilSpawn/Re-TUI.git"
    private const val DISCORD_URL = "https://discord.gg/dF2QXWB3ee"
    private const val REDDIT_URL = "https://www.reddit.com/r/RE_TUI_launcher/"
    private const val FEEDBACK_EMAIL = "DvilSpawn@gmail.com"
    private const val LEARN_MORE_URL = "https://re-tui.pages.dev"
    private val HOLD_PATTERN = longArrayOf(0L, 55L, 945L, 55L, 945L, 55L)
    private const val HOLD_MS = 3000L
}
