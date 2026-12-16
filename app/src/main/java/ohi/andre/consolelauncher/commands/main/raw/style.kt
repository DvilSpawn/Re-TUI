package ohi.andre.consolelauncher.commands.main.raw

import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.managers.settings.StyleCards
import ohi.andre.consolelauncher.presentation.SettingsPane

/** `style clock day`: applies one of the ready-made looks the settings page shows as cards. `style clock` lists them. */
class style : CommandAbstraction {
    override fun exec(pack: ExecutePack): String {
        val words = pack.getString().orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val part = words.firstOrNull()?.lowercase() ?: return list(pack)
        val cards = StyleCards.of(part)
        if (cards.isEmpty()) return list(pack)
        val name = words.drop(1).joinToString(" ")
        if (name.isEmpty()) return pack.context.getString(R.string.style_list_part, part, cards.joinToString(", ") { it.name })
        val card = StyleCards.find(part, name) ?: return pack.context.getString(R.string.style_unknown, name, part, cards.joinToString(", ") { it.name })
        SettingsPane.applyCard(pack.context, part, card)
        return pack.context.getString(R.string.style_applied, part, card.name)
    }

    private fun list(pack: ExecutePack): String = pack.context.getString(R.string.style_parts, StyleCards.byPart.keys.joinToString(", "))

    override fun argType(): IntArray = intArrayOf(CommandAbstraction.PLAIN_TEXT)

    override fun priority(): Int = 3

    override fun helpRes(): Int = R.string.help_style

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String = pack.context.getString(R.string.help_style)

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String = list(pack)
}
