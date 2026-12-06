package ohi.andre.consolelauncher.commands.main.raw

import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.commands.main.MainPack
import ohi.andre.consolelauncher.tuils.Tuils

class settings : CommandAbstraction {
    override fun exec(pack: ExecutePack): String {
        return openSettings(pack, pack.getString().trim())
    }

    override fun argType(): IntArray = intArrayOf(CommandAbstraction.PLAIN_TEXT)

    override fun priority(): Int = 3

    override fun helpRes(): Int = R.string.help_settings

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String = pack.context.getString(R.string.help_settings)

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String = openSettings(pack, "")

    companion object {
        /** `settings` opens the settings page over the home screen; `settings look` a tab, `settings clock format` a search. */
        private fun openSettings(pack: ExecutePack, query: String): String {
            val context = pack.context
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                ohi.andre.consolelauncher.presentation.HomeEditMode.openSettingsFrom(context, query.ifEmpty { null })
            }
            return Tuils.EMPTYSTRING
        }
    }
}
