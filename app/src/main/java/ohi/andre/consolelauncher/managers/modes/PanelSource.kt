package ohi.andre.consolelauncher.managers.modes

import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.apps.AppsManager
import ohi.andre.consolelauncher.managers.modules.ReminderManager
import ohi.andre.consolelauncher.managers.time.ClockManager
import ohi.andre.consolelauncher.mono.MonoHomeView

private const val PANEL_TOP_APPS = 15

/** The data Mono's panels draw from, read from the mode's host; Mono's home and Terminal's grid both place them. */
internal fun HomeModeHost.panelSource(run: (String) -> Unit, settingsPath: String): MonoHomeView.Source {
    val host = this
    val apps = host.pack.appsManager
    val launch = { app: AppsManager.LaunchInfo ->
        MonoHomeView.Action(app.publicLabel.orEmpty()) {
            apps.open(host.context, app)
        }
    }
    return MonoHomeView.Source(
        directory = {
            val home = android.os.Environment.getExternalStorageDirectory().absolutePath
            // VT323's tilde sits high and reads like an N on its own, so home always shows as ~/.
            val path = host.pack.currentDirectory.absolutePath
            if (path.startsWith(home)) "~/" + path.removePrefix(home).trimStart('/') else path
        },
        weather = {
            listOfNotNull(host.weatherDetails?.substringBefore(" · ")?.trim()?.takeIf { it.isNotEmpty() },
                host.weatherCondition?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" · ").ifEmpty { null }
        },
        weatherSymbol = { host.weatherSymbol },
        music = { host.music?.let { MonoHomeView.Music(it.title, it.artist, it.playing) } },
        notifications = {
            host.notifications.filter { !it.groupSummary }.sortedByDescending { it.time }.map { n ->
                // The phone's own 12- or 24-hour clock, as everywhere else.
                val time = android.text.format.DateFormat.getTimeFormat(host.context).format(java.util.Date(n.time))
                val what = listOfNotNull(n.title?.takeIf { it.isNotBlank() }, n.body?.takeIf { it.isNotBlank() } ?: n.text)
                    .joinToString(": ").replace('\n', ' ')
                MonoHomeView.Action(
                    "$time  ${(n.appName ?: n.pkg).orEmpty().lowercase(java.util.Locale.getDefault())}  $what") {
                    // The shared sender sets what Android 14+ needs to open the app from the home screen.
                    runCatching { ohi.andre.consolelauncher.tuils.Tuils.sendPendingIntent(host.context, n.pendingIntent) }
                }
            }
        },
        reminders = {
            runCatching { ReminderManager.list(host.context) }.getOrDefault(mutableListOf())
                .filter { it.atMillis >= System.currentTimeMillis() }.sortedBy { it.atMillis }.map { reminder ->
                    ReminderManager.formatWhen(host.context, reminder.atMillis) + "  " + reminder.title.orEmpty()
                }
        },
        clock = {
            val clock = ClockManager.getInstance(host.context)
            fun span(ms: Long): String {
                val s = (ms / 1000).coerceAtLeast(0)
                return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
            }
            listOfNotNull(
                when {
                    clock.isTimerRunning -> host.context.getString(R.string.mono_timer_running, span(clock.timerRemainingMillis))
                    clock.isTimerPaused -> host.context.getString(R.string.mono_timer_paused, span(clock.timerRemainingMillis))
                    else -> null
                },
                when {
                    clock.isStopwatchRunning -> host.context.getString(R.string.mono_stopwatch_running, span(clock.stopwatchElapsedMillis))
                    clock.isStopwatchPaused -> host.context.getString(R.string.mono_stopwatch_paused, span(clock.stopwatchElapsedMillis))
                    else -> null
                }
            )
        },
        appTabs = {
            val tabs = ArrayList<MonoHomeView.Tab>()
            val top = runCatching {
                (HomeApps.picks(apps) + apps.rankedApps(AppsManager.Ranking.MOST_USED, PANEL_TOP_APPS).map { it.first } +
                    apps.shownApps().sortedBy { it.publicLabel?.lowercase(java.util.Locale.getDefault()) })
                    .distinctBy { it.write() }.take(PANEL_TOP_APPS)
            }.getOrDefault(emptyList())
            tabs += MonoHomeView.Tab(host.context.getString(R.string.mono_apps_top), top.map(launch))
            runCatching { apps.groups.toList() }.getOrDefault(emptyList()).map { it.name to it.shown() }.filter { it.second.isNotEmpty() }.forEach { (name, members) ->
                tabs += MonoHomeView.Tab(name, members.map(launch))
            }
            tabs
        },
        run = run,
        openApps = { host.appDrawer() },
        openWidgets = { host.widgetDrawer() },
        openSettings = {
            ohi.andre.consolelauncher.presentation.HomeEditMode.openSettingsFrom(host.context, settingsPath)
        }
    )
}
