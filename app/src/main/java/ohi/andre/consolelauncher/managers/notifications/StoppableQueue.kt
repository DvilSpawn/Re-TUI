package ohi.andre.consolelauncher.managers.notifications

import java.util.Queue
import java.util.concurrent.ArrayBlockingQueue

/** Work for the notification thread. Once stopped it drops what is offered: Android may deliver after the service ended. */
internal class StoppableQueue<T : Any>(private val capacity: Int) {
    @Volatile private var items: Queue<T>? = null

    val running get() = items != null

    fun start() { items = ArrayBlockingQueue(capacity) }
    fun stop() { items = null }
    fun clear() { items?.clear() }
    fun offer(item: T): Boolean = items?.offer(item) == true
    fun poll(): T? = items?.poll()
    fun isEmpty(): Boolean = items?.isEmpty() != false
}
