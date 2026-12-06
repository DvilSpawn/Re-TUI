package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.app.ActivityCompat
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog
import ohi.andre.consolelauncher.managers.KeyboardShortcutManager
import ohi.andre.consolelauncher.managers.tasker.TaskerIntegrationManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior

/** The settings page's integrations: Keys long-press shortcuts, Tasker, and the music app the launcher controls. */
internal object PageIntegrations {
    private var key = 'a'

    fun integrations(act: Activity, k: HomeEditPopup.Kit, bg: Int) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(shortcuts(act, k, bg))
        addView(tasker(act, k))
    }

    // ── Keys shortcuts ────────────────────────────────────────────────────

    /** A letter grid; the chosen letter shows its two app slots. Dots mark letters that already open apps. */
    private fun shortcuts(act: Activity, k: HomeEditPopup.Kit, bg: Int) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(k.text(act.getString(R.string.themer_long_press_a_key_80497), k.ink, bold = true))
        addView(SettingsPane.note(act, k, act.getString(R.string.themer_hold_or_tap_a_letter_to_choose_up_to_two_apps_hold_that_ke_10a8c)))
        if (!KeyboardShortcutManager.keyboardInstalled(act)) addView(k.text(act.getString(R.string.themer_keys_app_required), k.accent))
        for (letters in listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")) {
            val row = LinearLayout(act).apply { gravity = Gravity.CENTER }
            for (c in letters) {
                val on = c == key
                val used = KeyboardShortcutManager.mappings(act, c).size
                row.addView(SettingsPane.reverse(k.text(c.uppercaseChar() + (if (used > 0) "•".repeat(used) else ""), if (on) bg else if (used > 0) k.accent else k.dim, bold = on), on, k).apply {
                    gravity = Gravity.CENTER
                    minWidth = SettingsPane.dp(act, 30); minHeight = SettingsPane.dp(act, 36)
                    contentDescription = act.getString(R.string.themer_app_shortcuts_b6cc6, c.uppercaseChar(), used)
                    setOnClickListener { key = c; HomeEditMode.repaint() }
                })
            }
            addView(row)
        }
        val mappings = KeyboardShortcutManager.mappings(act, key)
        repeat(KeyboardShortcutManager.MAX_PER_KEY) { slot ->
            val mapping = mappings.getOrNull(slot)
            addView(k.line(k.button(act.getString(R.string.themer_slot_13d02, slot + 1, mapping?.label ?: act.getString(R.string.themer_choose_app_8234e))) {
                pickShortcut(act, key, slot, mapping != null)
            }.apply { if (mapping == null) setTextColor(k.dim) }))
        }
    }

    private fun pickShortcut(act: Activity, key: Char, slot: Int, occupied: Boolean) {
        val apps = LauncherActivity.instance?.keyboardShortcutApps().orEmpty()
        if (apps.isEmpty()) { Toast.makeText(act, act.getString(R.string.themer_launcher_app_list_is_not_ready_return_home_and_reopen_sett_a05a4), Toast.LENGTH_SHORT).show(); return }
        val labels = mutableListOf<String?>()
        if (occupied) labels.add(act.getString(R.string.themer_clear_slot_e4ba8))
        apps.forEach { app -> labels.add((app.publicLabel ?: app.componentName?.packageName ?: act.getString(R.string.themer_app_fc4a6)) + " (" + app.componentName?.packageName.orEmpty() + ")") }
        TuixtDialog.showSearchableOptions(act, act.getString(R.string.themer_slot_aff9c, key.uppercaseChar(), slot + 1), labels,
            act.getString(R.string.themer_search_apps_ca3ce), TuixtDialog.ItemAction { which ->
                if (occupied && which == 0) KeyboardShortcutManager.clear(act, key, slot)
                else apps.getOrNull(which - if (occupied) 1 else 0)?.let { KeyboardShortcutManager.save(act, key, slot, it) }
                HomeEditMode.repaint()
            })
    }

    // ── Tasker ────────────────────────────────────────────────────────────

    private fun tasker(act: Activity, k: HomeEditPopup.Kit) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, SettingsPane.dp(act, 14), 0, 0)
        val tasker = TaskerIntegrationManager
        addView(k.text(act.getString(R.string.themer_tasker_integration_50a1b), k.ink, bold = true))
        addView(SettingsPane.note(act, k, buildString {
            append(act.getString(R.string.themer_tasker_551d9).trimStart()).append(if (tasker.isTaskerInstalled(act)) act.getString(R.string.themer_installed_32554) else act.getString(R.string.themer_not_installed_b81b3))
            append(act.getString(R.string.themer_permission_60b6d)).append(if (tasker.hasRunTasksPermission(act)) act.getString(R.string.themer_granted_5ae8e) else act.getString(R.string.themer_not_granted_fe998))
        }))
        val on = tasker.isEnabled(act)
        addView(k.line(toggle(act, k, on, act.getString(R.string.themer_enable_integration_f2a7e)) {
            tasker.setEnabled(act, !on)
            if (!on && tasker.isTaskerInstalled(act) && !tasker.hasRunTasksPermission(act)) {
                HomeEditMode.keepOpen()
                ActivityCompat.requestPermissions(act, arrayOf(TaskerIntegrationManager.TASKER_PERMISSION_RUN_TASKS), TASKER_PERMISSION_REQUEST)
            }
            HomeEditMode.repaint()
        }))
        val statuses = tasker.showTaskStatuses(act)
        addView(k.line(toggle(act, k, statuses, act.getString(R.string.themer_show_task_statuses_fee80)) {
            tasker.setShowTaskStatuses(act, !statuses); HomeEditMode.repaint()
        }))
        addView(k.line(
            k.button("▸ " + act.getString(R.string.themer_test_integration_b2a66)) {
                val result = tasker.execute(act, TaskerIntegrationManager.Request(TaskerIntegrationManager.ACTION_TERMINAL_OUTPUT,
                    text = act.getString(R.string.themer_tasker_integration_test_ok_dbfe7)))
                Toast.makeText(act, result.message, Toast.LENGTH_SHORT).show()
            },
            k.button("? " + act.getString(R.string.themer_setup_examples_7ef67)) {
                TuixtDialog.showConfirm(act, act.getString(R.string.themer_tasker_setup_e7f1d),
                    act.getString(R.string.themer_setup_1_enable_tasker_integration_in_retui_2_grant_the_tas_0fc35),
                    act.getString(R.string.themer_open_full_documentation_927ce), act.getString(R.string.portable_preset_done), TuixtDialog.ConfirmAction {
                        runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TASKER_HELP_URL))) }
                    })
            }))
    }

    private fun toggle(act: Activity, k: HomeEditPopup.Kit, on: Boolean, label: String, flip: () -> Unit) =
        k.button((if (on) "■ " else "□ ") + label) { flip() }.apply { setTextColor(if (on) k.accent else k.dim) }

    // ── music ─────────────────────────────────────────────────────────────

    /** Picks the music app from the installed apps rather than typing its package name. */
    fun music(act: Activity, k: HomeEditPopup.Kit) = k.line(k.button("▸ " + act.getString(R.string.themer_preferred_music_app_1e994)) {
        val pm = act.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .mapNotNull { it.activityInfo?.let { info -> it.loadLabel(pm).toString() to info.packageName } }
            .distinctBy { it.second }.sortedBy { it.first.lowercase() }
        val labels = mutableListOf<String?>(act.getString(R.string.themer_auto_detect_85cd1))
        apps.forEach { labels.add(it.first + " (" + it.second + ")") }
        TuixtDialog.showSearchableOptions(act, act.getString(R.string.themer_preferred_music_app_1e994), labels,
            act.getString(R.string.themer_search_apps_ca3ce), TuixtDialog.ItemAction { which ->
                val pkg = if (which == 0) "" else apps.getOrNull(which - 1)?.second ?: return@ItemAction
                SettingsPane.change(act, mapOf(Behavior.preferred_music_app to pkg), "set preferred_music_app " + SettingsPane.quote(pkg))
            })
    })

    private const val TASKER_PERMISSION_REQUEST = 205
    private const val TASKER_HELP_URL = "https://github.com/DvilSpawn/Re-TUI#tasker-integration"
}
