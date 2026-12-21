package ohi.andre.consolelauncher.managers.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoppableQueueTest {
    private val queue = StoppableQueue<String>(2)

    @Test fun aNotificationAfterTheServiceStoppedIsDropped() {
        queue.start()
        queue.offer("before")
        queue.stop()
        assertFalse(queue.offer("after"))
        assertFalse(queue.running)
        assertTrue(queue.isEmpty())
        assertNull(queue.poll())
    }

    @Test fun startingAgainBeginsEmpty() {
        queue.start()
        queue.offer("old")
        queue.stop()
        queue.start()
        assertTrue(queue.isEmpty())
        assertTrue(queue.offer("new"))
        assertEquals("new", queue.poll())
    }
}
