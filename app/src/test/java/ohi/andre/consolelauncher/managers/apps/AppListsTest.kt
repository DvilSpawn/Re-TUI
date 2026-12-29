package ohi.andre.consolelauncher.managers.apps

import android.content.SharedPreferences
import android.os.UserHandle
import android.util.AtomicFile
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import ohi.andre.consolelauncher.managers.apps.AppsManager.LaunchInfo
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsList
import ohi.andre.consolelauncher.managers.xml.options.Apps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The lists AppsManager makes from apps.xml, while other threads read and change them. */
class AppListsTest {
    private val folder = Files.createTempDirectory("app-lists").toFile()
    private val file = folder.resolve(AppsManager.PATH)
    private val previous = AppsManager.instance
    private val other = Executors.newSingleThreadExecutor()
    private lateinit var manager: AppsManager

    @Before fun setUp() { manager = manager(); AppsManager.instance = manager }
    @After fun tearDown() {
        // A fill still running would lose its folder, and would hide apps in the next test's groups.
        other.shutdown()
        other.awaitTermination(1, TimeUnit.MINUTES)
        AppsManager.instance = previous
        folder.deleteRecursively()
    }

    @Test fun groupsAreCompleteAndSortedWithHiddenAppsListedAfterThem() {
        write(GROUPS.associateWith { listOf(1, 2, 3) }, hidden = 20..59)
        repeat(50) {
            manager.fill(apps())
            assertEquals(GROUPS.sorted(), manager.groups.map { it.name() })
            for (group in manager.groups) assertEquals(listOf(1, 2, 3).map { id(it) }, group.apps.map { it.write() })
            assertEquals((20..59).map { id(it) }, manager.hiddenApps().map { it.write() })
            assertEquals((0..19).map { id(it) } + (0..9).map { id(it, WORK) }, manager.shownApps().map { it.write() }.sorted())
        }
    }

    @Test fun aHiddenAppComesBackInItsGroupWhenShown() {
        write(mapOf("daily" to listOf(1, 2, 3)), hidden = 2..2, hiddenFirst = true)
        manager.fill(apps())
        assertEquals(listOf(1, 3).map { id(it) }, manager.groups.single().shown().map { it.write() })

        manager.showActivity(manager.hiddenApps().single())
        assertEquals(listOf(1, 2, 3).map { id(it) }, manager.groups.single().shown().map { it.write() })
        manager.hideActivity(manager.shownApps().first { it.write() == id(1) })
        assertEquals(listOf(2, 3).map { id(it) }, manager.groups.single().shown().map { it.write() })
    }

    @Test(timeout = HUNG) fun listsCanBeReadWhileTheyAreFilledAndChanged() {
        write(GROUPS.associateWith { listOf(1, 2, 3) }, hidden = 20..59)
        manager.fill(apps())
        val shown = ((0..19).map { id(it) } + (0..9).map { id(it, WORK) }).sorted()
        val enough = AtomicBoolean()
        val changes = other.submit {
            while (!enough.get()) {
                manager.fill(apps())
                manager.addAppToGroup("daily", manager.shownApps().first { it.write() == id(5) })
                manager.removeAppFromGroup("daily", manager.shownApps().first { it.write() == id(5) })
                manager.createGroup("extra")
                manager.removeGroup("extra")
            }
        }
        var changedWhileReading = 0
        try {
            while (changedWhileReading < 50 && !changes.isDone) {
                val before = manager.groups
                val names = manager.groups.asSequence().map { it.name() }.toList()
                assertEquals(GROUPS.sorted(), names - "extra")
                for (group in manager.groups) for (app in group.apps) app.publicLabel!!.length
                assertEquals(shown, manager.shownApps().asSequence().map { it.write() }.toList().sorted())
                assertEquals(40, manager.hiddenApps().size)
                manager.unlistedLabels()
                assertEquals(Apps.values().size, manager.getValues().values().size)
                if (manager.groups !== before) changedWhileReading++
            }
        } finally { enough.set(true) }
        changes.get()
    }

    @Test(timeout = HUNG) fun hidingAndShowingDuringAFillIsNotLost() {
        write(mapOf("daily" to listOf(1, 2, 3)), hidden = IntRange.EMPTY)
        manager.fill(apps())
        repeat(100) { round ->
            val app = id(round % 10)
            for (hidden in listOf(listOf(app), emptyList())) {
                val reads = AtomicFile.reads
                val fill = other.submit { manager.fill(apps()) }
                // Every second round the fill has already opened the file when the change comes.
                if (round % 2 == 1) while (AtomicFile.reads == reads && !fill.isDone) Thread.yield()
                if (hidden.isEmpty()) manager.showActivity(manager.hiddenApps().single())
                else manager.hideActivity(manager.shownApps().first { it.write() == app })
                do assertHidden(hidden) while (!fill.isDone)
                fill.get()
                assertHidden(hidden)
                // And one that starts after the change.
                manager.fill(apps())
                assertHidden(hidden)
            }
        }
    }

    /** Each side is stopped halfway, between apps.xml and the lists, for the other to come in: it has to wait instead. */
    @Test(timeout = HUNG) fun aFillAndAHideTakeTurns() {
        write(mapOf("daily" to listOf(1, 2, 3)), hidden = IntRange.EMPTY)
        manager.fill(apps())

        val reads = AtomicFile.reads
        val filling = Halfway()
        val apps = object : ArrayList<LaunchInfo>(apps()) {
            override fun iterator(): MutableIterator<LaunchInfo> {
                if (AtomicFile.reads > reads) filling.stop()
                return super.iterator()
            }
        }
        val fill = other.submit { manager.fill(apps) }
        filling.meanwhile { manager.hideActivity(manager.shownApps().first { it.write() == id(1) }) }
        fill.get()
        assertHidden(listOf(id(1)))

        val hiding = Halfway()
        val app = object : LaunchInfo(manager.shownApps().first { it.write() == id(2) }) {
            // First compared when the lists are changed, after the file is written.
            override fun equals(other: Any?): Boolean { hiding.stop(); return super.equals(other) }
        }
        val hide = other.submit { manager.hideActivity(app) }
        hiding.meanwhile { manager.fill(apps()) }
        hide.get()
        assertHidden(listOf(id(1), id(2)))
    }

    @Test fun savedEntriesMatchAsLaunchInfoDoes() {
        val saved = listOf(id(1), id(2, WORK), id(1), "com.app03-com.app03.Main", "com.app04", "com.app05/com.app05.Main",
            "profile0-com.app06", "profilex-com.app07-com.app07.Main", "profile5-com.app08-com.app08.Main", "", id(9))
        file.writeText("<APPS><daily apps=\"${saved.joinToString(";")}\"/></APPS>")
        val apps = apps()
        manager.fill(ArrayList(apps))
        val matched = saved.distinct().mapNotNull { entry -> apps.firstOrNull { it.`is`(entry) }?.write() }
        assertEquals(listOf(id(1), id(2, WORK), id(9)), matched)
        assertEquals(matched, manager.groups.single().apps.map { it.write() })
    }

    /** One place where a thread stops once, until the other one is done or has clearly been kept waiting. */
    private class Halfway {
        private val reached = CountDownLatch(1)
        private val done = CountDownLatch(1)

        fun stop() { reached.countDown(); done.await(200, TimeUnit.MILLISECONDS); done.countDown() }
        fun meanwhile(work: () -> Unit) { reached.await(); work(); done.countDown() }
    }

    /** Exactly [hidden] of [apps] are hidden, and every other app is shown once, in the group too. */
    private fun assertHidden(hidden: List<String>) {
        assertEquals(hidden, manager.hiddenApps().map { it.write() })
        assertEquals((apps().map { it.write() } - hidden).sorted(), manager.shownApps().map { it.write() }.sorted())
        assertEquals(listOf(1, 2, 3).map { id(it) } - hidden, manager.groups.single().shown().map { it.write() })
    }

    /** 60 apps, and the first ten once more in a work profile. */
    private fun apps(): MutableList<LaunchInfo> = ((0..59).map { app(it, 0L) } + (0..9).map { app(it, WORK) }).toMutableList()

    private fun app(n: Int, serial: Long) =
        LaunchInfo(pkg(n), pkg(n) + ".Main", "App $n $serial", USER, serial, serial == 0L)

    private fun write(groups: Map<String, List<Int>>, hidden: IntRange, hiddenFirst: Boolean = false) {
        val parts = listOf(
            groups.entries.joinToString("") { (name, apps) -> "<$name apps=\"${apps.joinToString(";") { id(it) }}\"/>" },
            hidden.joinToString("") { "<${id(it)} show=\"false\"/>" })
        file.writeText("<APPS>" + (if (hiddenFirst) parts.reversed() else parts).joinToString("") + "</APPS>")
    }

    /** An AppsManager without its constructor, which needs a running launcher. */
    private fun manager(): AppsManager {
        val made = UNSAFE.allocateInstance(AppsManager::class.java) as AppsManager
        val preferences = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, _ ->
            check(method.name == "getAll"); emptyMap<String, Any>()
        }
        for ((name, value) in mapOf("NAME" to "APPS", "SHOW_ATTRIBUTE" to "show", "APPS_ATTRIBUTE" to "apps",
            "BGCOLOR_ATTRIBUTE" to "bgColor", "FORECOLOR_ATTRIBUTE" to "foreColor", "file" to file, "preferences" to preferences,
            "groups" to ArrayList<Any>(), "hiddenApps" to ArrayList<Any>(), "privateShownApps" to ArrayList<Any>(),
            "privateHiddenApps" to ArrayList<Any>(), "prefsList" to XMLPrefsList()))
            AppsManager::class.java.getDeclaredField(name).apply { isAccessible = true }.set(made, value)
        return made
    }

    private companion object {
        const val WORK = 10L
        /** Far more than a slow machine needs: only a real deadlock takes this long. */
        const val HUNG = 300_000L
        val GROUPS = listOf("work", "daily", "games") + (10..30).map { "group$it" }
        val UNSAFE = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
        val USER = UNSAFE.allocateInstance(UserHandle::class.java) as UserHandle

        fun pkg(n: Int) = "com.app%02d".format(n)
        fun id(n: Int, serial: Long = 0L) = "profile$serial-${pkg(n)}-${pkg(n)}.Main"
    }
}
