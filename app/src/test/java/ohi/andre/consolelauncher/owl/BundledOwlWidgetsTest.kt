package ohi.andre.consolelauncher.owl

import dev.omalauncher.widgets.lang.Compiler
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every widget shipped in assets/owl compiles and runs on Re:TUI as it is. */
class BundledOwlWidgetsTest {
    private val dir = File("src/main/assets/owl")

    @Test
    fun bundledWidgetsCompile() {
        val files = dir.listFiles { f -> f.extension == "owl" }.orEmpty()
        assertTrue("no bundled widgets in ${dir.absolutePath}", files.isNotEmpty())
        for (f in files) {
            val program = Compiler.compile(f.readText())
            assertFalse("${f.name} needs Linux", program.needsLinux)
            val gaps = OwlSupport.gaps(program, f.readText())
            assertTrue("${f.name} needs $gaps", gaps.isEmpty())
            assertTrue("${f.name} has nothing to draw", program.root.isNotEmpty())
        }
    }

    /** With OWL_STORE pointing at a checkout of the widget store: how much of it runs. Prints only; never fails. */
    @Test
    fun storeCoverage() {
        val root = System.getenv("OWL_STORE")?.let(::File)?.takeIf { it.isDirectory } ?: return
        val gaps = HashMap<String, Int>()
        var total = 0; var runs = 0
        root.walkTopDown().filter { it.name == "widget.owl" }.forEach { f ->
            total++
            val missing = runCatching { f.readText().let { OwlSupport.gaps(Compiler.compile(it), it) } }.getOrElse { listOf("compile error") }
            // What's missing is counted for widgets that need no Linux: the gaps worth closing next.
            if (missing.isEmpty()) runs++ else if ("Linux packages" !in missing) missing.forEach { gaps[it] = (gaps[it] ?: 0) + 1 }
        }
        println("OWL store: $runs of $total run on Re:TUI")
        gaps.entries.sortedByDescending { it.value }.take(20).forEach { println("OWL gap ${it.value} ${it.key}") }
    }
}
