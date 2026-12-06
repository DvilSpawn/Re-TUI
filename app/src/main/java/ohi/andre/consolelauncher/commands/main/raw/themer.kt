package ohi.andre.consolelauncher.commands.main.raw

import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.commands.main.MainPack
import ohi.andre.consolelauncher.tuils.Tuils

class themer : CommandAbstraction {
    override fun exec(pack: ExecutePack): String {
        val context = (pack as MainPack).context
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ohi.andre.consolelauncher.presentation.HomeEditMode.openSettingsFrom(context, null)
        }
        return Tuils.EMPTYSTRING
    }

    override fun argType(): IntArray = intArrayOf()

    override fun priority(): Int = 3

    override fun helpRes(): Int = 0

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String? = null

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String? = null
}
