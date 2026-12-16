package ohi.andre.consolelauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * UIManager's init blocks build the modes, and the modes read UIManager's properties through the mode host. A
 * property with a value or a delegate declared below the first init block is still null at that point, so the
 * launcher crashes on start. Keep every such property above the first init block.
 */
class UIManagerInitOrderTest {
    private val declaration = Regex("""^    (?:[a-z@][\w@()".]* )*(?:val|var) \w+.*(?:=|\bby\b)""")

    @Test fun noStoredPropertyBelowTheFirstInitBlock() {
        val path = "src/main/java/ohi/andre/consolelauncher/UIManager.kt"
        val source = listOf(File(path), File("app/$path")).first { it.exists() }
        val lines = source.readLines()
        val firstInit = lines.indexOfFirst { it.startsWith("    init {") }
        assertTrue("no init block found", firstInit >= 0)
        val late = lines.withIndex().drop(firstInit)
            .filter { (_, line) -> declaration.containsMatchIn(line) && !line.contains(" get()") }
            .map { (i, line) -> "${i + 1}: ${line.trim()}" }
        assertTrue("Declared below the first init block, still null while it runs:\n" + late.joinToString("\n"), late.isEmpty())
    }
}
