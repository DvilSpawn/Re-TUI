-keep public class ohi.andre.consolelauncher.commands.main.raw.** { *; }
-keep public class ohi.andre.consolelauncher.commands.main.specific.** { *; }
-keep public class ohi.andre.consolelauncher.commands.tuixt.raw.** { *; }
-keep public class ohi.andre.consolelauncher.tuils.GenericFileProvider { *; }
-keep public class ohi.andre.consolelauncher.tuils.PrivateIOReceiver { *; }
-keep public class ohi.andre.consolelauncher.tuils.PublicIOReceiver { *; }
-keep class !ohi.andre.consolelauncher.managers.termux.TermuxWorkspaceSsh**,!ohi.andre.consolelauncher.managers.termux.TermuxWorkspaceActivity**,ohi.andre.consolelauncher.managers.** { *; }
-keep class ohi.andre.consolelauncher.tuils.libsuperuser.**
-keep class ohi.andre.consolelauncher.managers.suggestions.HideSuggestionViewValues
-keep public class it.andreuzzi.comparestring2.**
-keep class ohi.andre.consolelauncher.integrations.tasker.** { *; }

-dontwarn ohi.andre.consolelauncher.commands.main.raw.**

-dontwarn javax.annotation.**
-dontwarn javax.inject.**
-dontwarn javax.script.**
-dontwarn sun.misc.Unsafe

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

-dontwarn org.htmlcleaner.**
-dontwarn com.jayway.jsonpath.**
-dontwarn org.slf4j.**

-dontwarn org.jdom2.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**

# LuaJava: the native Lua library calls these classes and the JFunction method by name.
-keep class party.iroiro.luajava.** { *; }
-keep class * implements party.iroiro.luajava.JFunction { *; }
-keep class com.badlogic.gdx.jnigen.** { *; }
-dontwarn party.iroiro.luajava.**
