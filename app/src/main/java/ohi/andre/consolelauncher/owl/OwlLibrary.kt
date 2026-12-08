package ohi.andre.consolelauncher.owl

import android.content.Context
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Program
import kotlin.math.roundToInt

/** The OWL widgets that ship in the app (assets/owl), compiled once each. */
object OwlLibrary {
    private const val DIR = "owl"
    private val programs = HashMap<String, Program?>()

    fun files(context: Context): List<String> =
        context.assets.list(DIR).orEmpty().filter { it.endsWith(".owl") }.sorted()

    fun program(context: Context, file: String): Program? = programs.getOrPut(file) {
        runCatching { Compiler.compile(context.assets.open("$DIR/$file").bufferedReader().use { it.readText() }) }
            .onFailure { android.util.Log.w("OwlLibrary", "$file: ${it.message}") }
            .getOrNull()
    }

    fun description(program: Program) = program.meta["description"]?.toString().orEmpty()

    /**
     * The sizes a widget may take on a grid [columns] wide. OWL sizes count OmaLauncher's six-column grid; ours has
     * fewer, wider cells, so they scale down, from the widget's smallest size up to the full width and six rows.
     */
    fun sizes(program: Program, columns: Int): List<Pair<Int, Int>> {
        fun scale(n: Int) = (n * columns / 6.0).roundToInt().coerceIn(1, columns)
        val (w, h) = program.size?.let { scale(it.first) to scale(it.second) } ?: (columns / 2 to columns / 2)
        val minW = scale(program.minSize.first).coerceAtMost(w)
        val minH = scale(program.minSize.second).coerceAtMost(h)
        val all = (minW..columns).flatMap { x -> (minH..6).map { y -> x to y } }
        // The usual size first: a new tile takes it.
        return listOf(w to h) + all.filter { it != w to h }
    }
}
