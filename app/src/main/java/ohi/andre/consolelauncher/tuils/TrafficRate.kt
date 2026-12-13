package ohi.andre.consolelauncher.tuils

import android.net.TrafficStats
import android.os.SystemClock
import java.util.Locale

/** Bytes per second in and out, from Android's running totals. A gap over [maxGapMs] starts again: its average is not a live rate. */
class TrafficRate(private val maxGapMs: Long = 10_000) {
    var down = 0L; private set
    var up = 0L; private set
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastAt = 0L

    /** Measures since the last call; true when [down] and [up] are new. */
    fun sample(): Boolean = sample(TrafficStats.getTotalRxBytes(), TrafficStats.getTotalTxBytes(), SystemClock.elapsedRealtime())

    internal fun sample(rx: Long, tx: Long, now: Long): Boolean {
        if (rx < 0 || tx < 0) return false
        val elapsed = now - lastAt
        // Two refreshes close together would read as a burst or as nothing: keep the last rate.
        if (lastRx >= 0 && elapsed < MIN_GAP_MS) return false
        val fresh = lastRx >= 0 && elapsed <= maxGapMs
        down = if (fresh) (rx - lastRx).coerceAtLeast(0) * 1000 / elapsed else 0
        up = if (fresh) (tx - lastTx).coerceAtLeast(0) * 1000 / elapsed else 0
        lastRx = rx; lastTx = tx; lastAt = now
        return fresh
    }

    companion object {
        private const val MIN_GAP_MS = 500L

        /** False on devices that do not report traffic. */
        val supported: Boolean get() = TrafficStats.getTotalRxBytes() != TrafficStats.UNSUPPORTED.toLong()

        /** "1.2 MB/s", "240 kB/s" or "12 B/s". */
        fun label(bytes: Long): String = when {
            bytes >= 1_000_000 -> String.format(Locale.ROOT, "%.1f MB/s", bytes / 1_000_000.0)
            bytes >= 1_000 -> "${bytes / 1_000} kB/s"
            else -> "$bytes B/s"
        }
    }
}
