package ohi.andre.consolelauncher.owl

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
    /** onLongPress is left to the home screen, which holds a tile to edit it, as OmaLauncher does where it must. */
    val HANDLERS = setOf("onTap", "onLongPress", "onDrag", "onDragEnd", "onChange", "onSubmit")

    /** Everything [program] needs that Re:TUI doesn't have yet; empty when it can run. */
    fun gaps(program: Program): List<String> {
        val out = linkedSetOf<String>()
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
        program.globals.filterIsInstance<Global.Source>().filter { it.kind !in SOURCES && !it.optional }.forEach { out += it.kind }
        return out.toList()
    }
}
