package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog
import ohi.andre.consolelauncher.tuils.displayMessage
import ohi.andre.consolelauncher.tuils.frame.FrameManager
import ohi.andre.consolelauncher.tuils.frame.FrameSpec
import ohi.andre.consolelauncher.tuils.frame.FrameTarget

/**
 * Image frames in the settings page: turn them on, pick or import a 9-slice frame per surface (or one for all),
 * tune its slices, and keep setups as packs. Edits stay staged in a [FrameManager.EditSession] until saved as a pack,
 * as they did in the old settings screen.
 */
internal object PageFrames {
    private var editing: FrameManager.EditSession? = null
    private var open: String? = null

    private fun session(act: Activity) = editing ?: FrameManager.beginEdit(act).also { editing = it }

    private fun toast(act: Activity, message: String?, long: Boolean = false) =
        Toast.makeText(act, message ?: act.getString(R.string.output_error), if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    private fun tryOr(act: Activity, block: () -> Unit) = try { block() } catch (e: Exception) { toast(act, e.displayMessage(act), long = true) }

    fun frames(act: Activity, k: HomeEditPopup.Kit, bg: Int) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val s = session(act)
        if (s.isStale()) {
            addView(SettingsPane.note(act, k, act.getString(R.string.frame_draft_stale)))
            addView(k.line(k.button("✕ " + act.getString(R.string.frame_draft_discard)) { discard(); HomeEditMode.repaint() }))
        }
        val enabled = FrameManager.isEnabled(act)
        addView(k.line(toggle(k, enabled, act.getString(R.string.themer_enable_custom_frames_c7fdd)) {
            FrameManager.setEnabled(act, !enabled)
            refresh(act, act.getString(if (!enabled) R.string.themer_custom_frames_enabled_4475d else R.string.themer_custom_frames_disabled_your_active_pack_is_preserved_a8170))
        }))
        addView(k.line(toggle(k, s.applyToAll, act.getString(R.string.themer_apply_one_frame_to_all_surfaces_aa400)) {
            tryOr(act) { s.applyToAll = !s.applyToAll; open = null; HomeEditMode.repaint() }
        }))
        addView(SettingsPane.note(act, k, act.getString(if (s.applyToAll) R.string.themer_import_a_square_3_x_3_png_or_a_retui_frame_file_the_import_f8690
            else R.string.themer_import_a_square_3_x_3_png_or_a_retui_frame_file_per_surfac_67740)))
        for (target in if (s.applyToAll) listOf(null) else FrameTarget.entries) addView(target(act, k, bg, s, target))
        addView(k.line(
            k.button("✓ " + act.getString(R.string.themer_save_frame_settings_796a7)) { save(act) }
                .apply { if (!s.hasChanges()) setTextColor(k.dim) },
            k.button("▾ " + act.getString(R.string.themer_import_ui_package_e6f87)) { importPackage(act) }))
        val packs = s.packs()
        if (packs.isNotEmpty()) {
            addView(k.text(act.getString(R.string.themer_frame_packs_086f2), k.ink, bold = true).apply { setPadding(0, SettingsPane.dp(act, 12), 0, 0) })
            val active = s.activePackId()
            for (pack in packs) {
                val on = pack.id == active
                val builtIn = FrameManager.isBuiltInPack(pack.id)
                addView(k.line(
                    SettingsPane.reverse(k.button((if (on) "● " else "○ ") + pack.name + "  " +
                        act.resources.getQuantityString(R.plurals.custom_frame_count, pack.assignments.size, pack.assignments.size)) {
                        if (!on) applyPack(act, pack)
                    }.apply { setTextColor(if (on) bg else k.ink) }, on, k),
                    *(if (builtIn) emptyArray() else arrayOf(k.button("✕") { deletePack(act, pack) }
                        .apply { contentDescription = act.getString(R.string.themer_delete_frame_pack_7c7f4) }))))
            }
        }
    }

    private fun toggle(k: HomeEditPopup.Kit, on: Boolean, label: String, flip: () -> Unit) =
        k.button((if (on) "■ " else "□ ") + label) { flip() }.apply { setTextColor(if (on) k.accent else k.dim) }

    /** One surface: its frame's picture, the frame list when opened, and import / edit / default. */
    private fun target(act: Activity, k: HomeEditPopup.Kit, bg: Int, s: FrameManager.EditSession, target: FrameTarget?) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, SettingsPane.dp(act, 8), 0, 0)
        val key = target?.id ?: "global"
        val expanded = open == key
        val preview = s.previewBitmap(target)
        val invalid = s.assignedFrameIsInvalid(target)
        val name = target?.let { act.getString(it.labelRes) } ?: act.getString(R.string.themer_all_surfaces_d0273)
        val row = LinearLayout(act).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        row.addView(ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            if (preview != null) setImageBitmap(preview) else visibility = View.GONE
            contentDescription = act.getString(R.string.themer_original_frame_png_preview_86c26)
        }, LinearLayout.LayoutParams(SettingsPane.dp(act, 52), SettingsPane.dp(act, 36)).apply { rightMargin = SettingsPane.dp(act, 8) })
        val chosen = when {
            invalid -> act.getString(R.string.themer_missing_or_corrupt_c7da0)
            s.selectedAssetId(target) == null -> act.getString(R.string.frame_selector_default)
            else -> s.assignedName(target) ?: act.getString(R.string.themer_imported_frame_651d9)
        }
        row.addView(k.button("$name: $chosen " + if (expanded) "▴" else "▾") { open = if (expanded) null else key; HomeEditMode.repaint() }
            .apply { if (invalid) setTextColor(k.accent) })
        addView(row)
        if (expanded) {
            val flow = SettingsPane.FlowLayout(act, SettingsPane.dp(act, 6))
            val selected = s.selectedAssetId(target)
            for (asset in listOf<FrameManager.FrameAsset?>(null) + s.assets()) {
                val on = asset?.id == selected
                flow.addView(SettingsPane.reverse(k.button(asset?.let { if (it.valid) it.name else "⚠ " + it.name } ?: act.getString(R.string.frame_selector_default)) {
                    if (asset?.valid == false) return@button
                    tryOr(act) { s.select(target, asset?.id); open = null; HomeEditMode.repaint() }
                }.apply { setTextColor(if (on) bg else if (asset?.valid == false) k.dim else k.ink) }, on, k))
            }
            addView(flow)
        }
        val has = s.hasAssignedFrame(target)
        addView(k.line(*listOfNotNull(
            k.button("▾ " + act.getString(if (has) R.string.themer_replace_c336f else R.string.themer_import_b034f)) { importFrame(act, target) },
            if (has) k.button("✎ " + act.getString(R.string.themer_edit_17865)) { edit(act, k, target) } else null,
            if (has) k.button("↺ " + act.getString(R.string.themer_use_default_8e95d)) {
                tryOr(act) { s.select(target, null); toast(act, act.getString(R.string.themer_default_border_selected_09de3)); HomeEditMode.repaint() }
            } else null).toTypedArray()))
    }

    private fun refresh(act: Activity, message: String) {
        toast(act, message)
        LauncherActivity.instance?.refreshUiInPlace()
        HomeEditMode.repaintSoon()
    }

    private fun discard() { editing?.discard(); editing = null }

    /** Saves the staged session and applies it to the home. */
    private fun persist(act: Activity, message: String) {
        val s = editing ?: return
        try { s.save(); editing = null; refresh(act, message) }
        catch (e: Exception) { toast(act, act.getString(R.string.themer_could_not_save_frame_settings_a3663, e.displayMessage(act)), long = true) }
    }

    private fun clean(act: Activity, message: String, then: (FrameManager.EditSession) -> Unit) {
        if (!session(act).hasChanges()) { then(session(act)); return }
        TuixtDialog.showConfirm(act, act.getString(R.string.themer_discard_unsaved_edits_a391b), message,
            act.getString(R.string.themer_discard_and_apply_bfec7), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction { discard(); then(session(act)) })
    }

    // ── packs ─────────────────────────────────────────────────────────────

    private fun save(act: Activity) {
        val s = session(act)
        val current = act.getString(R.string.themer_save_current_pack_72386)
        val create = act.getString(R.string.themer_create_new_pack_bc161)
        val choices = mutableListOf<String?>()
        if (s.currentPackId() != null) choices.add(current)
        choices.add(create)
        if (s.packs().any { !FrameManager.isBuiltInPack(it.id) }) choices.add(act.getString(R.string.themer_replace_existing_pack_8f193))
        TuixtDialog.showOptions(act, act.getString(R.string.themer_save_frame_settings_cd8c7), choices, TuixtDialog.ItemAction { which ->
            when (choices[which]) {
                current -> {
                    val pack = s.packs().firstOrNull { it.id == s.currentPackId() } ?: return@ItemAction
                    try { s.replacePack(pack.id); persist(act, act.getString(R.string.themer_saved_and_applied_57003, pack.name)) }
                    catch (e: Exception) { toast(act, act.getString(R.string.themer_could_not_save_frame_pack_55234, e.displayMessage(act)), long = true) }
                }
                create -> TuixtDialog.showValidatedForm(act, act.getString(R.string.themer_create_frame_pack_35416),
                    listOf(TuixtDialog.FormField("name", act.getString(R.string.themer_pack_name_20f8a), act.getString(R.string.themer_my_frame_pack_a0f31))),
                    act.getString(R.string.themer_create_6e157), act.getString(R.string.themer_cancel_77dfd),
                    TuixtDialog.FormValidator { values -> s.packNameError(values["name"].orEmpty())?.displayMessage(act) },
                    TuixtDialog.FormAction { values ->
                        try { s.createPack(values["name"].orEmpty()); persist(act, act.getString(R.string.themer_frame_pack_created_and_applied_7c5de)) }
                        catch (e: Exception) { toast(act, act.getString(R.string.themer_could_not_create_frame_pack_f8989, e.displayMessage(act)), long = true) }
                    })
                else -> replacePack(act)
            }
        })
    }

    private fun replacePack(act: Activity) {
        val s = session(act)
        val packs = s.packs().filterNot { FrameManager.isBuiltInPack(it.id) }
        TuixtDialog.showOptions(act, act.getString(R.string.themer_replace_frame_pack_f44f9), packs.map { it.name }.toMutableList<String?>(), TuixtDialog.ItemAction { index ->
            val pack = packs.getOrNull(index) ?: return@ItemAction
            TuixtDialog.showConfirm(act, act.getString(R.string.themer_replace_e9bb0, pack.name),
                act.getString(R.string.themer_replace_this_pack_with_the_complete_current_frame_setup_576ad),
                act.getString(R.string.themer_replace_a7cf7), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction {
                    try { s.replacePack(pack.id); persist(act, act.getString(R.string.themer_replaced_and_applied_997ba, pack.name)) }
                    catch (e: Exception) { toast(act, act.getString(R.string.themer_could_not_replace_frame_pack_5928b, e.displayMessage(act)), long = true) }
                })
        })
    }

    private fun applyPack(act: Activity, pack: FrameManager.FramePack) =
        clean(act, act.getString(R.string.themer_unsaved_element_edits_will_be_discarded_before_applying_98e49, pack.name)) { s ->
            try { s.applyPack(pack.id); persist(act, act.getString(R.string.themer_applied_56d65, pack.name)) }
            catch (e: Exception) { toast(act, act.getString(R.string.themer_could_not_apply_frame_pack_abfd3, e.displayMessage(act)), long = true) }
        }

    private fun deletePack(act: Activity, pack: FrameManager.FramePack) {
        val s = session(act)
        val message = buildString {
            append(act.getString(R.string.themer_delete_137cd, pack.name))
            if (s.activePackId() == pack.id) append(act.getString(R.string.themer_the_active_frame_setup_will_return_to_defaults_9a38a))
            if (s.hasChanges()) append(act.getString(R.string.themer_unsaved_element_edits_will_be_discarded_38d5f))
        }
        TuixtDialog.showConfirm(act, act.getString(R.string.themer_delete_frame_pack_7c7f4), message,
            act.getString(R.string.themer_delete_f6fdb), act.getString(R.string.themer_cancel_77dfd), TuixtDialog.ConfirmAction {
                if (s.hasChanges()) discard()
                try { session(act).deletePack(pack.id); persist(act, act.getString(R.string.themer_deleted_b89bd, pack.name)) }
                catch (e: Exception) { toast(act, act.getString(R.string.themer_could_not_delete_frame_pack_b1e2e, e.displayMessage(act)), long = true) }
            })
    }

    // ── imports ───────────────────────────────────────────────────────────

    private fun displayName(act: Activity, uri: Uri): String? = runCatching {
        act.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment

    private fun importFrame(act: Activity, target: FrameTarget?) {
        val request = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png", "application/zip", "application/octet-stream"))
        ToolPicker.pick(act, request) { code, data ->
            val here = LauncherActivity.instance ?: act
            val uri = data?.data
            if (code != Activity.RESULT_OK || uri == null) { toast(here, here.getString(R.string.themer_frame_import_cancelled_c8e8e)); return@pick }
            try {
                val asset = here.contentResolver.openInputStream(uri).use { input ->
                    session(here).importFrame(target, displayName(here, uri), requireNotNull(input) { here.getString(R.string.themer_unable_to_read_the_selected_frame_c6fec) })
                }
                toast(here, here.getString(R.string.themer_frame_imported_66bc7, asset.name))
                HomeEditMode.repaint()
            } catch (e: Exception) { toast(here, here.getString(R.string.themer_frame_import_failed_b43bd, e.displayMessage(here)), long = true) }
        }
    }

    private fun importPackage(act: Activity) = clean(act, act.getString(R.string.themer_importing_a_ui_package_installs_a_separate_saved_pack_disc_0b86a)) {
        val request = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/octet-stream"))
        ToolPicker.pick(act, request) { code, data ->
            val here = LauncherActivity.instance ?: act
            val uri = data?.data
            if (code != Activity.RESULT_OK || uri == null) { toast(here, here.getString(R.string.themer_ui_package_zip_import_cancelled_1451c)); return@pick }
            if (!FrameManager.isUiPackageZipName(displayName(here, uri).orEmpty())) { toast(here, here.getString(R.string.themer_choose_a_file_ending_in_retui_ui_zip_0571c), long = true); return@pick }
            try {
                val pack = here.contentResolver.openInputStream(uri).use { input ->
                    session(here).importUiPackageZip(requireNotNull(input) { here.getString(R.string.themer_unable_to_read_the_selected_ui_package_zip_ffc9a) })
                }
                persist(here, here.getString(R.string.themer_imported_tap_apply_when_ready_6eb44, pack.name))
            } catch (e: Exception) { toast(here, here.getString(R.string.themer_ui_package_zip_import_failed_f51b2, e.displayMessage(here)), long = true) }
        }
    }

    // ── slice editor ──────────────────────────────────────────────────────

    private fun edit(act: Activity, k: HomeEditPopup.Kit, target: FrameTarget?) {
        val s = session(act)
        val details = s.assignedDetails(target) ?: run { toast(act, act.getString(R.string.themer_this_frame_cannot_be_edited_73f23)); return }
        val spec = details.spec
        TuixtDialog.showCustom(act, act.getString(R.string.themer_edit_5fa4d, target?.let { act.getString(it.labelRes) } ?: act.getString(R.string.themer_all_surfaces_d0273)),
            TuixtDialog.ContentFactory { dialog ->
                val content = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
                content.addView(SettingsPane.note(act, k, act.getString(R.string.themer_x_px_changes_stay_staged_until_save_frame_settings_d0a46, details.name, details.width, details.height)))
                val sides = listOf(R.string.frame_left, R.string.frame_top, R.string.frame_right, R.string.frame_bottom)
                fun grid(title: Int, values: List<Number>, decimal: Boolean): List<EditText> {
                    content.addView(k.text(act.getString(title), k.accent, bold = true))
                    val row = LinearLayout(act)
                    return values.mapIndexed { i, v ->
                        val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(if (i > 0) SettingsPane.dp(act, 4) else 0, 0, 0, 0) }
                        column.addView(k.text(act.getString(sides[i]), k.dim).apply { textSize = 10f })
                        val input = EditText(act).apply {
                            setText(v.toString()); setSelectAllOnFocus(true); setTextColor(k.ink); typeface = k.font
                            inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
                        }
                        column.addView(input)
                        row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
                        input
                    }.also { content.addView(row) }
                }
                val border = grid(R.string.themer_border_size_dp_42fb4, listOf(spec.leftDp, spec.topDp, spec.rightDp, spec.bottomDp), true)
                val slice = grid(R.string.themer_image_slices_px_ff2d9, listOf(spec.leftPx, spec.topPx, spec.rightPx, spec.bottomPx), false)
                val modes = linkedMapOf("left" to spec.leftMode, "top" to spec.topMode, "right" to spec.rightMode, "bottom" to spec.bottomMode,
                    "center" to spec.centerMode, "filtering" to spec.filtering)
                val labels = mapOf("left" to R.string.frame_left, "top" to R.string.frame_top, "right" to R.string.frame_right,
                    "bottom" to R.string.frame_bottom, "center" to R.string.frame_center, "filtering" to R.string.frame_filtering)
                content.addView(k.text(act.getString(R.string.themer_drawing_4c495), k.accent, bold = true).apply { setPadding(0, SettingsPane.dp(act, 10), 0, 0) })
                val flow = SettingsPane.FlowLayout(act, SettingsPane.dp(act, 6))
                for (key in modes.keys) {
                    val choices = when (key) { "center" -> listOf("stretch", "tile", "none"); "filtering" -> listOf("nearest", "linear"); else -> listOf("tile", "stretch") }
                    fun label() = act.getString(R.string.frame_mode_label, act.getString(labels.getValue(key)), act.getString(when (modes.getValue(key)) {
                        "tile" -> R.string.frame_tile; "stretch" -> R.string.frame_stretch; "none" -> R.string.frame_none
                        "nearest" -> R.string.frame_nearest; else -> R.string.frame_linear }))
                    flow.addView(k.button(label()) {}.apply {
                        setOnClickListener { modes[key] = choices[(choices.indexOf(modes.getValue(key)) + 1) % choices.size]; text = label() }
                    })
                }
                content.addView(flow)
                val error = k.text("", k.accent).apply { visibility = View.GONE }
                content.addView(error)
                content.addView(k.line(
                    k.button(act.getString(R.string.themer_cancel_1507c)) { dialog?.dismiss() },
                    k.button("✓ " + act.getString(R.string.themer_apply_edits_ec4da)) {
                        try {
                            fun int(e: EditText) = requireNotNull(e.text.toString().toIntOrNull()) { act.getString(R.string.themer_slice_values_must_be_positive_whole_pixels_bcdc1) }
                            fun float(e: EditText) = requireNotNull(e.text.toString().toFloatOrNull()) { act.getString(R.string.themer_borders_must_be_between_0_and_256_dp_49480) }
                            val next = FrameSpec(int(slice[0]), int(slice[1]), int(slice[2]), int(slice[3]),
                                float(border[0]), float(border[1]), float(border[2]), float(border[3]),
                                modes.getValue("top"), modes.getValue("right"), modes.getValue("bottom"), modes.getValue("left"),
                                modes.getValue("center"), modes.getValue("filtering"))
                            FrameManager.frameSpecError(next, details.width, details.height)?.let { throw it }
                            s.updateFrameSpec(target, next)
                            dialog?.dismiss()
                            toast(act, act.getString(R.string.themer_frame_controls_updated_b0b31))
                            HomeEditMode.repaint()
                        } catch (e: Exception) {
                            error.text = e.displayMessage(act) ?: act.getString(R.string.themer_invalid_frame_settings_7301e)
                            error.visibility = View.VISIBLE
                        }
                    }))
                content
            })
    }
}
