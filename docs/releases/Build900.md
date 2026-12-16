# Re:TUI 7 — Build 900

Released 16 December 2026.

Re:TUI 7 puts all settings on one page with a live preview of your home screen, turns Terminal mode's home into a widget grid with 25 built-in widgets, ships every wallpaper inside the app with nine new pixel scenes, and lets you choose which parts of a preset to apply and undo it afterwards. The app is now called Re:TUI everywhere.

## Settings page

- Settings is one page with a live preview of your home screen. Tap a part of the preview to open its settings. Changes show at once, and [u]ndo takes them back.
- `settings` opens the page, `settings look` opens a tab and `settings clock format` searches. The `/` button searches every setting from any section. ([#33](https://github.com/DvilSpawn/Re-TUI/issues/33))
- `set battery_format %v%` changes one setting from the command line. `style clock` lists ready-made looks for a part, and `style clock day` applies one.
- The page works in every mode. Sideways, the preview takes the left half and the settings the right.
- Classic and Search now have the ⚙ tab on the input bar, as Terminal does. It opens the page at the current mode's section.
- `edit` puts the home screen into edit mode: each part you can change gets an outline with its name. Tap the name to change that part where it is. `edit clock`, `edit output` and so on open one part directly.
- Fonts are shown in their own face. Tap one to use it, hold an imported one to delete it.
- Frames apply live, and eight example frame packs are ready to try in look/frames.
- more/integrations holds the Keys shortcut grid, the music app picker and Tasker. more/system holds language packs, backup, restore and the crash log.
- The page and the launcher's other windows take their colours from your home screen's background, output text and input text, and adjust them until they read well. The separate settings colours are gone.
- Leaving the page saves what you typed in an open box.
- The old settings screens, the Settings Hub and `settings -old` are removed. Everything they held is on the page.

## Widgets and Lua

- Terminal mode's home is a grid. Tap + to add Termux sessions, panels and widgets. Hold a tile to move, resize or set it up. Sideways, the grid splits into two halves.
- 25 widgets come with the app and work on Terminal's grid and as Mono panels. Some have several faces.
  - On the phone: clock, system, calendar, now playing, notifications, year, habits, focus and koi.
  - Online: weather, scores, feeds, markets, quote or word of the day, picture of the day and departures.
  - With Termux: coding agents, Tailscale, SSH server, server status, scripts, notes, offline wiki and yt-dlp.
  - My apps: only the apps you pick, as chips. Use + add to pick them, hold one to move or remove it. They are kept in an app group, `home` unless you pick another.
- The add pane is full screen, with a live preview of each widget and a dropdown to pick its face.
- Lua modules and widgets now run on Lua 5.4, through LuaJava, in place of LuaJ.
- Lua widgets can draw on a canvas.
- New Lua calls: `system.memory`, `system.storage` and `system.snapshot`, and `termux.run` and `termux.status`, which only work once you allow the Termux permission.
- `os.date` and `date.format` take every strftime code, `"*t"` tables and `"!"` for UTC.
- Widgets run off the main thread, so the home stutters much less.

## Modes

- Classic: when the keyboard is up and the output has too little room, low-use status lines fold away (unlock counter, weather, network, notes, in that order) and come back when there is room.
- Classic: the unified pane is one frame with a live network graph and meters. It stays in Classic; Search and Terminal no longer get its frame.
- The tabs on the input bar float over what sits above the bar, in every mode.
- Terminal: search results float over the pane instead of pushing it up.
- Terminal: the wallpaper gets a dim veil by default. When the screen is wide, the fetch puts the ASCII art beside the details.
- Mono: page numbers sit in the status strip, and a + after them adds a page. Page swipes are smooth.
- Dot: while music plays, a ring around the dot fills with the track, with previous, play and next on it. Tap the dot and they move aside for the dial. Hold the dot for your apps and double-tap it to search, as before.

## Wallpapers

- All 23 wallpapers are part of the app, so there is nothing to download.
- New pixel wallpapers: Numeral, Iron Filings, Night Sky, Circuit, Fluid, BZ Reaction, Crown Shyness, Storm and Horizon.
- Blossoms replaces Sakura. If you used Sakura, you now have Blossoms.
- Topo Noise is redrawn in dots. Astro Chart runs on the pixel renderer.
- These wallpapers can use your theme's colours, a preset's or your own.
- The wall tab on the settings page picks the source: Re:TUI, a picture or a live wallpaper. For Re:TUI, pick a scene (six recommended ones come first) and change its look and colour right there. Preview opens it full screen.
- Pixel wallpapers drop to 4 fps in battery saver, and wallpapers draw on their own thread.

## Presets

- Applying a preset asks which parts to use: colours, look, mode, Mono, behaviour and wallpaper. Parts the preset doesn't have are greyed out.
- Each part you apply replaces that part completely, so nothing from the previous preset is left behind. Behaviour settings are added on top of yours.
- `preset -undo` puts back your setup from before the last apply or reset.
- `preset -reset`, or Reset to Defaults in look/presets, sets the parts you tick back to a fresh install's look.
- Downloading or importing a preset you already have asks first: Replace updates it in place, Keep both saves a numbered copy beside it. Community presets are recognised even after you rename them.
- A shared preset can carry your ASCII art and a picture wallpaper, only if you tick them. When you share behaviour settings, only the ones that are part of the look start ticked.
- Presets saved before V7 still work.
- Community presets bring their ASCII art, and ASCII effects keep the art's colour.

## Search and the command line

- A name typed with a slip or only partly, such as `play strore` or `whatsap`, opens the app when one app clearly fits. If several could, nothing opens. The idea comes from mcographics' Netrunner-Launcher.
- In Search mode, an app whose name holds every typed word comes before guesses, so `pay store` shows Play Store first.
- `search_results_border_color` sets the outline of the result cards on its own, so Classic's chips keep theirs.
- As you type, the rest of an earlier command shows dimmed after the cursor. Tap it, or press the right arrow, to use it. Enter only runs what you typed. The idea comes from Luna-Davis' fork of T-UI.
- Commands, aliases and apps take your accent colour, and a first word that matches nothing takes your error colour.
- Your last 200 commands are still there after a restart. They stay on this phone, out of backups and presets. `clear -history` forgets them.

## Lock

- Double-tap lock on Android 9 and later uses a small accessibility service that locks like the power button, so fingerprint and face unlock keep working. It reads no screen content. The first double tap explains it. Device admin is still there if you prefer it.
- Double-tap lock and the double-tap command work on empty space in every mode, and on the black around the dot in Dot mode. Buttons, chips, the command line and widgets you tap keep their own taps.

## Fixes

- Apps named after a command open properly: `open ` still offers Open Camera, and tapping an app's line in the output opens that app. ([#38](https://github.com/DvilSpawn/Re-TUI/issues/38))
- When Re:TUI Files is not installed, `files`, `ls`, `open`, `share` and `cd` say so and where to get it, instead of "file not found". ([#38](https://github.com/DvilSpawn/Re-TUI/issues/38))
- The network line can show live speeds with `%rxrate` and `%txrate`, and the global or link-local IPv6 address with `%ip6a` and `%ip6b`. Add them in `network_info_format`. ([#39](https://github.com/DvilSpawn/Re-TUI/issues/39), [#40](https://github.com/DvilSpawn/Re-TUI/issues/40))
- `font_size_offset` resizes every status line, not only the battery.
- Closed home screens free their memory, and less is drawn per frame.
- Photos in the journal and notes use far less memory, and the journal opens at once on photo-heavy days.
- `music -play`, `-next` and `-previous` control a podcast or your other music app when that is what's playing.
- Music: play works after the first songs are added, and track length shows as soon as it is known.
- Changing a setting while in Mono no longer saves Mono's colours over your own.
- Enter on a hardware keyboard works in the calculator, the file console, the app drawer's filter and note fields.
- Tapping below your notes opens the list instead of ticking the last note.
- The launcher's own screens get a clear navigation bar instead of a white strip on some phones.
- The idle cursor stops blinking after 30 seconds.
- A fresh install's ASCII art spells RE:TUI, and ASCII art as wide as the screen keeps a side margin.
- Without a location set, the weather line tells you how to set one.
- Language packs made for earlier versions still load; texts that no longer exist are skipped.
- The ongoing notification no longer risks closing the launcher when Android refuses to show it.
- Restoring a backup keeps your wallpaper pictures and calculator engines.

## Removed

- The old settings screens, the Settings Hub and `settings -old`.
- Wallpaper pack downloads and the pack gallery. Every scene ships in the app.
- Sakura, replaced by Blossoms.
