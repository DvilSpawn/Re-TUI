package ohi.andre.consolelauncher.commands.main.raw

import java.util.Locale
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.commands.main.MainPack
import ohi.andre.consolelauncher.commands.main.specific.ParamCommand
import ohi.andre.consolelauncher.commands.tuixt.PresetPartsSheet
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog
import ohi.andre.consolelauncher.managers.preset.PresetManager
import ohi.andre.consolelauncher.managers.preset.PresetWallpaper
import ohi.andre.consolelauncher.managers.preset.PresetWallpaperPickerActivity
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.tuils.interfaces.Reloadable

class preset : ParamCommand() {
    private enum class Param : ohi.andre.consolelauncher.commands.main.Param {
        save {
            override fun exec(pack: ExecutePack): String {
                val name = pack.getString()!!
                val context = pack.context
                PresetPartsSheet.askSave(context, name) { parts ->
                    val message = try {
                        if (PresetManager.save(context, name, parts) == PresetWallpaper.Saved.UNKNOWN)
                            PresetWallpaperPickerActivity.ask(context, name.trim())
                        context.getString(R.string.command_preset_saved_preset_4a339, name.trim())
                    } catch (e: Exception) {
                        e.message ?: context.getString(R.string.output_error)
                    }
                    if (context is Reloadable) context.addMessage("preset", message)
                }
                return context.getString(R.string.command_preset_choose_parts, name.trim())
            }

            override fun args(): IntArray = intArrayOf(CommandAbstraction.PRESET_NAME)
        },
        apply {
            override fun exec(pack: ExecutePack): String {
                val name = pack.getString()!!
                val context = pack.context
                // The parts checklist first: what this preset replaces, what it leaves as yours.
                PresetPartsSheet.askApply(context, name) { parts -> Apply.report(context, Apply.applyParts(context, name, parts)) }
                return context.getString(R.string.preset_apply_title, name.trim())
            }

            override fun args(): IntArray = intArrayOf(CommandAbstraction.PRESET_NAME)
        },
        duplicate {
            override fun exec(pack: ExecutePack): String {
                val sourceName = pack.getString()!!
                TuixtDialog.showInput(
                    pack.context,
                    pack.context.getString(R.string.command_preset_duplicate_preset_76c16),
                    pack.context.getString(R.string.command_preset_new_preset_name_0ee29),
                    pack.context.getString(R.string.command_preset_duplicate_972d5),
                    pack.context.getString(R.string.command_preset_cancel_77dfd),
                    TuixtDialog.InputAction { value ->
                        val message = try {
                            val duplicated = PresetManager.duplicate(sourceName, value.orEmpty())
                            pack.context.getString(R.string.command_preset_duplicated_as_0b74a, sourceName, duplicated)
                        } catch (e: Exception) {
                            e.message ?: pack.context.getString(R.string.output_error)
                        }
                        if (pack.context is Reloadable) {
                            (pack.context as Reloadable).addMessage("preset", message)
                        }
                    }
                )
                return pack.context.getString(R.string.command_preset_enter_a_name_for_the_duplicate_e815f)
            }

            override fun args(): IntArray = intArrayOf(CommandAbstraction.SAVED_PRESET_NAME)
        },
        undo {
            override fun exec(pack: ExecutePack): String = try {
                PresetManager.undo()
                pack.context.getString(R.string.command_preset_undone)
            } catch (e: Exception) {
                e.message ?: pack.context.getString(R.string.output_error)
            }

            override fun args(): IntArray = IntArray(0)
        },
        reset {
            override fun exec(pack: ExecutePack): String {
                val context = pack.context
                PresetPartsSheet.askReset(context) { parts ->
                    Apply.report(context, try { PresetPartsSheet.summary(context, PresetManager.reset(parts)) } catch (e: Exception) {
                        e.message ?: context.getString(R.string.output_error)
                    })
                }
                return context.getString(R.string.preset_reset_title)
            }

            override fun args(): IntArray = IntArray(0)
        },
        ls {
            override fun exec(pack: ExecutePack): String {
                val list = PresetManager.listAllPresetNames()
                if (list.isEmpty()) return pack.context.getString(R.string.command_preset_no_presets_found_a6efc)
                return Tuils.toPlanString(list, "\n")
            }

            override fun args(): IntArray = IntArray(0)
        },
        market {
            override fun exec(pack: ExecutePack): String? {
                pack.context.startActivity(android.content.Intent(pack.context,
                    ohi.andre.consolelauncher.commands.tuixt.PresetMarketplaceActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                return null
            }

            override fun args(): IntArray = IntArray(0)
        },
        rm {
            override fun exec(pack: ExecutePack): String {
                val name = pack.getString()!!
                return try {
                    PresetManager.remove(name)
                    pack.context.getString(R.string.command_preset_preset_removed_0fa34, name.trim())
                } catch (e: Exception) {
                    e.message ?: pack.context.getString(R.string.output_error)
                }
            }

            override fun args(): IntArray = intArrayOf(CommandAbstraction.PRESET_NAME)
        };

        override fun label(): String = Tuils.MINUS + name.replace("_", "")

        override fun onNotArgEnough(pack: ExecutePack, n: Int): String =
            pack.context.getString(R.string.help_preset)

        override fun onArgNotFound(pack: ExecutePack, index: Int): String =
            pack.context.getString(R.string.help_preset)

        companion object {
            fun get(p: String): Param? {
                val value = p.lowercase(Locale.ROOT)
                val ps = entries
                for (p1 in ps) {
                    if (value.endsWith(p1.label())) {
                        return p1
                    }
                }
                return null
            }

            fun labels(): Array<String> {
                val ps = entries
                val ss = Array(ps.size) { "" }
                for (count in ps.indices) {
                    ss[count] = ps[count].label()
                }
                return ss
            }
        }
    }

    override fun params(): Array<String> = Param.labels()

    internal object Apply {
        /** Applies the chosen [parts] of preset [name], its wallpaper too when that part was chosen. */
        fun applyParts(context: android.content.Context, name: String, parts: Set<PresetManager.Part>): String = try {
            val result = PresetManager.apply(name, parts)
            PresetPartsSheet.offerDefaultLook(context, name, result) { report(context, it) }
            val wallpaper = if (PresetManager.Part.WALLPAPER in result.parts)
                runCatching { PresetManager.applyWallpaper(context, name) }.exceptionOrNull() else null
            listOfNotNull(context.getString(R.string.command_preset_preset_applied_0611f, name.trim()),
                PresetPartsSheet.summary(context, result), wallpaper?.let { it.message ?: context.getString(R.string.output_error) })
                .joinToString("\n")
        } catch (e: Exception) {
            e.message ?: context.getString(R.string.output_error)
        }

        fun report(context: android.content.Context, message: String) {
            if (context is Reloadable) context.addMessage("preset", message)
        }
    }

    override fun paramForString(pack: MainPack, param: String): ohi.andre.consolelauncher.commands.main.Param? =
        Param.get(param)

    override fun priority(): Int = 4

    override fun helpRes(): Int = R.string.help_preset

    override fun doThings(pack: ExecutePack): String? = null

    companion object {
        internal const val MARKETPLACE_URL = "https://re-tui.pages.dev/marketplace"
    }
}
