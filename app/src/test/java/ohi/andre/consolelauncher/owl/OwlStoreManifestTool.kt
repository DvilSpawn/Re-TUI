package ohi.andre.consolelauncher.owl

import dev.omalauncher.widgets.lang.Compiler
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Writes assets/owl/store.json: the store widgets Re:TUI offers, read from a checkout of the widget store at the
 * commit OwlStore.PIN names. Runs only when asked:
 *
 *   OWL_STORE=<checkout> OWL_STORE_WRITE=1 ./gradlew :app:testPlaystoreDebugUnitTest --tests '*OwlStoreManifestTool'
 *
 * A widget is listed when it compiles, needs no Linux, and passes [OwlSupport.gaps]; bundled ones and [SKIP] stay out.
 */
class OwlStoreManifestTool {
    /** Left out on purpose: recreations of someone else's game. */
    private val SKIP = setOf("madmasx/dino", "missingpackage/2048")

    @Test
    fun write() {
        val root = System.getenv("OWL_STORE")?.let(::File)?.takeIf { it.isDirectory && System.getenv("OWL_STORE_WRITE") == "1" } ?: return
        val head = ProcessBuilder("git", "-C", root.path, "rev-parse", "HEAD").start().inputStream.bufferedReader().readText().trim()
        check(head == OwlStore.PIN) { "the checkout is at $head, OwlStore.PIN is ${OwlStore.PIN}" }
        val bundled = File("src/main/assets/owl").listFiles().orEmpty().map { it.nameWithoutExtension.replace("--", "/") }.toSet()
        val rows = File(root, "widgets").walkTopDown().filter { it.name == "widget.owl" }.sortedBy { it.path }.mapNotNull { f ->
            val id = f.parentFile.relativeTo(File(root, "widgets")).path
            if (id in SKIP || id in bundled) return@mapNotNull null
            val text = f.readText()
            val program = runCatching { Compiler.compile(text) }.getOrNull() ?: return@mapNotNull null
            if (OwlSupport.gaps(program, text).isNotEmpty()) return@mapNotNull null
            val (w, h) = program.size ?: (3 to 3)
            val sha = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
            val hosts = OwlSupport.hosts(text).joinToString(",") { q(it) }
            "  {\"id\":${q(id)},\"name\":${q(program.name)},\"description\":${q(program.meta["description"]?.toString().orEmpty())}," +
                "\"category\":${q(program.meta["category"]?.toString() ?: "other")},\"size\":[$w,$h],\"minSize\":[${program.minSize.first},${program.minSize.second}]," +
                "\"online\":${OwlSupport.online(program, text)},\"hosts\":[$hosts],\"sha256\":${q(sha)}}"
        }.toList()
        File("src/main/assets/owl/store.json").writeText("{\"pin\":${q(head)},\"widgets\":[\n${rows.joinToString(",\n")}\n]}\n")
        println("OWL manifest: ${rows.size} widgets")
    }

    private fun q(s: String) = buildString {
        append('"')
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
        }
        append('"')
    }
}
