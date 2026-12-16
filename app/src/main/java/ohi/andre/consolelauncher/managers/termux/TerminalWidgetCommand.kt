package ohi.andre.consolelauncher.managers.termux

/** The command that runs a bundled widget script inline. */
object TerminalWidgetCommand {
    fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
    fun create(source: String, mode: String, location: String) =
        "bash -c ${quote(source)} retui-widget ${quote(mode)} ${quote(location)}"
}
