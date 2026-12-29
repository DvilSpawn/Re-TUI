package ohi.andre.consolelauncher.tuils

import java.util.concurrent.atomic.AtomicLong

/**
 * Which typed command the work on this thread is for, so that what it prints can be told from background messages
 * however late it comes. [Tuils.sendOutput] signs output with it, and it is set again while that output is shown.
 */
object CommandRun {
    // From the clock, so a number kept outside the app (a Termux result) never fits a later process's command.
    private val last = AtomicLong(System.currentTimeMillis())
    private val here = ThreadLocal<Long>()

    /** 0 when it is for none. */
    var current: Long
        get() = here.get() ?: 0L
        set(value) = here.set(value)

    fun next(): Long = last.incrementAndGet()

    inline fun within(run: Long, block: () -> Unit) {
        val before = current
        current = run
        try { block() } finally { current = before }
    }

    /**
     * Whether output signed [run] answers [command], typed [age] ms ago. Unsigned, it could be a background message as
     * well: then it only counts within [window].
     */
    fun answers(run: Long, command: Long, age: Long, window: Long): Boolean =
        if (run != 0L) run == command else age <= window
}
