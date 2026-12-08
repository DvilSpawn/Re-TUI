package ohi.andre.consolelauncher.owl

import dev.omalauncher.widgets.lang.Builtins
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.WNode

/**
 * What Re:TUI can run of OWL. The compiler knows the whole language; the renderer and the data behind it know less.
 * A widget that uses anything outside these lists is shown as not available instead of drawing half of itself.
 */
object OwlSupport {
    val ELEMENTS = setOf("Column", "Row", "Flow", "Grid", "Box", "Text", "Button", "Progress", "Ring", "Sparkline", "Canvas", "Spacer", "Image", "Input")
    val DRAW_OPS = setOf("rect", "circle", "arc", "line", "path", "text", "translate", "rotate", "scale", "clip", "layer", "image", "sprite")
    val SOURCES = setOf("clock", "http", "android.battery")
    /** The actions (statements a handler runs) Re:TUI carries out; OWL's others are in Builtins.actions. */
    val ACTIONS = setOf("url", "refresh", "screen", "close", "copy", "share", "androidApp", "haptic")
    private val CALLS by lazy { Regex("\\b(" + Builtins.actions.keys.filter { it !in ACTIONS }.joinToString("|") + ")\\s*\\(") }

    /**
     * onLongPress is left to the home screen, which holds a tile to edit it, as OmaLauncher does where it must; onPull
     * (pull a scrolled list to refresh) never comes, since tiles don't scroll, and the widget's timers refresh it anyway.
     */
    val HANDLERS = setOf("onTap", "onLongPress", "onDrag", "onDragEnd", "onChange", "onSubmit", "onPull")

    private val HOST = Regex("""https?://([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+)""")

    /** The web hosts written out in a widget's source: what it says it will contact, shown before it may. */
    fun hosts(source: String): List<String> = HOST.findAll(source).map { it.groupValues[1].lowercase() }.distinct().sorted().toList()

    /** Comments start at a // after a space or a line's start, so a URL's // stays. */
    private val COMMENT = Regex("""(^|\s)//.*""", RegexOption.MULTILINE)
    private fun stripComments(text: String) = text.replace(COMMENT, "$1")

    /** Whether the widget goes online at all, even to a server only known once it runs. */
    fun online(program: Program, source: String) =
        hosts(source).isNotEmpty() || program.globals.any { it is Global.Source && (it.kind == "http" || it.kind == "ws") }

    /** Everything [program] needs that Re:TUI doesn't have yet; empty when it can run. */
    fun gaps(program: Program, source: String? = null): List<String> {
        val out = linkedSetOf<String>()
        // Actions aren't kept in the compiled program, so they're found in the source: a call by an action's name.
        source?.let { text -> CALLS.findAll(stripComments(text)).forEach { out += it.groupValues[1] + "()" } }
        if (program.needsLinux) out += "Linux packages"
        fun walk(nodes: List<WNode>) {
            for (n in nodes) when (n) {
                is WNode.Element -> {
                    if (n.kind !in ELEMENTS) out += n.kind
                    n.handlers.keys.filter { it !in HANDLERS }.forEach { out += it }
                    walk(n.children)
                }
                is WNode.If -> { walk(n.then); walk(n.orElse) }
                is WNode.For -> walk(n.body)
                is WNode.Lets -> walk(n.children)
                is WNode.Use -> walk(n.body)
                is WNode.Draw -> { if (n.op !in DRAW_OPS) out += n.op; n.children?.let(::walk) }
            }
        }
        walk(program.root)
        program.screen?.let(::walk)
        program.globals.filterIsInstance<Global.Source>().filter { it.kind !in SOURCES && !it.optional }.forEach { out += it.kind }
        return out.toList()
    }
}
