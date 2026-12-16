package ohi.andre.consolelauncher.managers.lua

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process

/**
 * The one thread every home widget's script runs on. The screen only draws what they return, so a page of widgets
 * starting at once (after a setting is saved, say) never holds up a frame. Scripts take turns, in the order asked.
 */
object LuaWorker {
    private val thread = HandlerThread("lua-widgets", Process.THREAD_PRIORITY_DEFAULT).apply { start() }
    val looper: Looper get() = thread.looper
    private val handler = Handler(thread.looper)

    fun run(work: () -> Unit) { handler.post(work) }
}
