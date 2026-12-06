package ohi.andre.consolelauncher.commands.main.raw

import android.app.Activity
import android.os.Handler
import android.os.Looper
import java.util.Locale
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.presentation.HomeEditMode
import ohi.andre.consolelauncher.tuils.Tuils

/** `edit` shows ✎ on every part of the home screen you can change; `edit clock` opens the clock's editor right there. */
class edit : CommandAbstraction {
    override fun exec(pack: ExecutePack): String {
        val word = pack.getString()?.trim()?.lowercase(Locale.US).orEmpty()
        return run(pack, word)
    }

    private fun run(pack: ExecutePack, word: String): String {
        val context = pack.context
        val activity = context as? Activity ?: LauncherActivity.instance ?: return Tuils.EMPTYSTRING
        val main = Handler(Looper.getMainLooper())
        when (word) {
            "", "-on", "on" -> {
                main.post { HomeEditMode.enter(activity) }
                // Nothing printed: output would open the tray under the frame.
                return Tuils.EMPTYSTRING
            }
            "done", "-off", "off", "exit" -> {
                main.post { HomeEditMode.exit() }
                return Tuils.EMPTYSTRING
            }
        }
        val part = HomeEditMode.part(word)
        if (part != null) { main.post { HomeEditMode.open(part) }; return Tuils.EMPTYSTRING }
        // Not a part on this home screen: any section of the settings page (edit notifications, edit look).
        if (ohi.andre.consolelauncher.presentation.SettingsPane.find(word) != null) {
            main.post { HomeEditMode.openSettings(activity, word) }
            return Tuils.EMPTYSTRING
        }
        return context.getString(R.string.home_edit_unknown, word, HomeEditMode.parts().joinToString(", ") { it.id })
    }

    override fun argType(): IntArray = intArrayOf(CommandAbstraction.PLAIN_TEXT)

    override fun priority(): Int = 4

    override fun helpRes(): Int = R.string.help_edit

    override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String = pack.context.getString(R.string.help_edit)

    override fun onNotArgEnough(pack: ExecutePack, nArgs: Int): String = run(pack, "")
}
