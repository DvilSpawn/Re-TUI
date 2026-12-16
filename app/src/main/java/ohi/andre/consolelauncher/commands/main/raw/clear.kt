@file:Suppress("DEPRECATION")

package ohi.andre.consolelauncher.commands.main.raw

import android.content.Intent
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.UIManager
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.managers.terminal.CommandHistoryStore

class clear : CommandAbstraction {
    override fun exec(pack: ExecutePack): String? {
        val option = pack.args?.firstOrNull()?.toString()?.trim().orEmpty()
        if (option == "-history") {
            CommandHistoryStore.clear(pack.context)
            return pack.context.getString(R.string.command_clear_history_cleared)
        }
        if (option.isNotEmpty()) return pack.context.getString(R.string.help_clear)
        return clearScreen(pack)
    }

    private fun clearScreen(pack: ExecutePack): String? {
        LocalBroadcastManager.getInstance(pack.context.applicationContext)
            .sendBroadcast(Intent(UIManager.ACTION_CLEAR))
        return null
    }

    override fun argType(): IntArray = intArrayOf(CommandAbstraction.PLAIN_TEXT)

    override fun priority(): Int = 2

    override fun helpRes(): Int = R.string.help_clear

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String? = null

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String? = clearScreen(pack)
}
