package ohi.andre.consolelauncher.presentation

import android.content.Context
import android.os.SystemClock
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The status pane refreshes several times a second. Asking Android for the time format reads the 12/24-hour
 * setting through a Binder call each time, so the formats are kept and looked up again at most once a minute
 * (a changed setting shows within a minute) or when the locale changes.
 */
class UnifiedStatusFormats(private val maxAgeMs: Long = 60_000L) {
    private var locale: Locale? = null
    private var timeAt = 0L
    private var time: DateFormat? = null
    private var date: DateFormat? = null

    fun time(context: Context): DateFormat {
        val now = SystemClock.elapsedRealtime()
        val current = time
        // A format keeps the zone it was made in; travel changes the default zone.
        if (current != null && locale == Locale.getDefault() && now - timeAt < maxAgeMs) return current.also { it.timeZone = TimeZone.getDefault() }
        if (locale != Locale.getDefault()) { locale = Locale.getDefault(); date = null }
        timeAt = now
        return android.text.format.DateFormat.getTimeFormat(context).also { time = it }
    }

    fun date(): DateFormat {
        if (locale != Locale.getDefault()) { locale = Locale.getDefault(); time = null }
        return (date ?: SimpleDateFormat("EEE d MMM", Locale.getDefault()).also { date = it }).also { it.timeZone = TimeZone.getDefault() }
    }
}
