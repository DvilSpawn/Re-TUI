package ohi.andre.consolelauncher.commands.main.raw

import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack

/**
 * Opens the widget creator (`widget -creator [name]`). Otherwise retired: dock Lua scripts are modules (`module …`),
 * and Android AppWidgets live in the widgets pane (toolbar button).
 */
class widget : CommandAbstraction {
    override fun exec(pack: ExecutePack): String {
        val arg = pack.get(Any::class.java, 0)
        val input = arg?.toString()?.trim().orEmpty()
        val words = input.split(Regex("\\s+"), limit = 2)
        if (words[0].removePrefix("-").equals("creator", ignoreCase = true)) {
            ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.open(pack.context, words.getOrNull(1)?.trim())
            return pack.context.getString(R.string.widget_creator_opening)
        }
        val hint = if (input.isEmpty()) {
            "module -ls"
        } else if (input.startsWith("-")) {
            "module $input"
        } else {
            "module -$input"
        }
        return pack.context.getString(R.string.command_widget_widget_is_retired_dock_lua_scripts_use_mod_c12d8, hint)
    }

    override fun argType(): IntArray = intArrayOf(CommandAbstraction.PLAIN_TEXT)

    override fun priority(): Int = 2

    override fun helpRes(): Int = R.string.help_widget

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String =
        pack.context.getString(R.string.help_widget)

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String =
        pack.context.getString(R.string.help_widget)
}
