# Terminal home widgets

Terminal mode is one scrolling page: the fetch at the top, then a free 4-column
grid of square cells holding terminal sessions and widgets.

## Built

- Grid: sessions are full width and fixed height (move only); widgets come in the
  sizes their kind allows. Hold a tile to move it; drop on one tile to swap, else the
  others reflow. Tiles settle upward after every change.
- Resize: drag a handle; the tile snaps to the nearest size the kind allows (halfway
  is enough). Handles only show on sides that can change. While a tile is held,
  the band around its side handles is excluded from the system back gesture.
- Add sheet (the + on the status line): tabs session / widget / library. Session:
  shell, clock, weather, dashboard, command (fields open in place), running Termux
  windows to attach, setup. Widget: the built-in panels, with size and "on home".
- Built-in widgets are Mono's panels, coloured by the Terminal theme.

## Next

1. Widget settings: a settings button on the edit bar opens a sheet with what that
   widget uses (location, 12/24h, player, calendars, apps). Sessions get rename,
   command and height. Mockup first.
2. OWL renderer: run OmaLauncher's widget catalogue (OWL files) unchanged.
   - Vendor the OWL language module (about 8.3k lines, plain Kotlin), pinned to one
     level; store entries carry their level.
   - Our own View/Canvas renderer (Re:TUI has no Compose): basic nodes first, then
     Canvas. About 218-238 of the 431 widgets need no Linux.
   - OWL colour names map to the Terminal theme; tiles use the user's frame pack.
   - Widgets declare their own settings; the settings sheet shows them.
3. Library tab: browse the catalogue. Each widget shows ready, needs Termux, or
   not available on Android.
4. Termux bridge: the 193 widgets that need Arch packages run their shell commands
   through the Terminal mode's Termux connection where Termux has the tools.
5. Later: shader, terminal and browser widgets.

## Credit and licences

- Each widget keeps its own author: credit per widget ("ported from OmaLauncher's
  widget store, (c) author, MIT") with a link to the original, plus an entry in
  THIRD_PARTY_NOTICES.md for the OWL module and renderer sources we take.
- Apache-2.0 widgets (2): include the licence and any NOTICE file.
- Skip the CC BY-ND sprite pack (no modified versions allowed).
- Credit, not branding: no "OmaLauncher widgets" tab or logo that suggests
  endorsement.
- Updates: track the upstream version of each widget so changes can be picked up.
