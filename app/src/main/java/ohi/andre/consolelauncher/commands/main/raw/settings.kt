package ohi.andre.consolelauncher.commands.main.raw

import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.commands.main.MainPack
import ohi.andre.consolelauncher.commands.tuixt.ThemerActivity
import ohi.andre.consolelauncher.tuils.Tuils

class settings : CommandAbstraction {
    override fun exec(pack: ExecutePack): String {
        val query = pack.getString().trim()
        // The old settings screen stays reachable until everything in it has moved to the page.
        if (query == "-old" || query.startsWith("-old ")) {
            pack.context.startActivity(ThemerActivity.launchIntent(pack.context, ThemerActivity.SECTION_HOME)
                .putExtra(ThemerActivity.EXTRA_QUERY, query.removePrefix("-old").trim()))
            return Tuils.EMPTYSTRING
        }
        return openSettings(pack, query)
    }

    override fun argType(): IntArray = intArrayOf(CommandAbstraction.PLAIN_TEXT)

    override fun priority(): Int = 3

    override fun helpRes(): Int = R.string.help_settings

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String = pack.context.getString(R.string.help_settings)

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String = openSettings(pack, "")

    companion object {
        /** `settings` opens the settings page over the home screen; `settings look` a tab, `settings clock format` a search. */
        private fun openSettings(pack: ExecutePack, query: String): String {
            val activity = pack.context as? android.app.Activity ?: LauncherActivity.instance
            if (activity is LauncherActivity) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    ohi.andre.consolelauncher.presentation.HomeEditMode.openSettings(activity, query.ifEmpty { null })
                }
                return Tuils.EMPTYSTRING
            }
            pack.context.startActivity(ThemerActivity.launchIntent(pack.context, ThemerActivity.SECTION_HOME).putExtra(ThemerActivity.EXTRA_QUERY, query))
            return Tuils.EMPTYSTRING
        }
    }
}
