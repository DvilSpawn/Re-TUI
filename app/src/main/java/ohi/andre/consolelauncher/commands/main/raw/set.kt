package ohi.andre.consolelauncher.commands.main.raw

import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.settings.StatusRowResolver
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.Tuils

/** `set battery_format %v%`: the short form of `config -set`, and what the settings page's prompt shows for each change. */
class set : CommandAbstraction {
    override fun exec(pack: ExecutePack): String {
        val save = pack.getPrefsSave()
        val value = pack.getString().orEmpty()
        rejectedValue {
            if (save is Ui && StatusRowResolver.isStatusIndex(save)) LauncherSettings.setStatusIndex(pack.context, save, value)
            else if (value.isEmpty()) LauncherSettings.erase(pack.context, save)
            else LauncherSettings.set(pack.context, save, value)
        }?.let { return it }
        return save.label() + " -> " + value.ifEmpty { Tuils.EMPTYSTRING }
    }

    override fun argType(): IntArray = intArrayOf(CommandAbstraction.CONFIG_ENTRY, CommandAbstraction.PLAIN_TEXT)

    override fun priority(): Int = 3

    override fun helpRes(): Int = R.string.help_set

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String = pack.context.getString(R.string.help_set)

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String = pack.context.getString(R.string.help_set)
}
