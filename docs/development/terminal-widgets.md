# Terminal widgets and faces (parked)

Parked 2026-12-07 to focus on the core launcher. Nothing is built yet.

## Idea

Terminal mode becomes pages. The terminal pane stays the page Terminal opens on;
faces (one full-page widget) and widget pages sit left and right of it, with an
empty page at the edge to add a new one. Widgets come from the OmaLauncher OWL
catalogue (omarchy-widgets, mostly MIT) instead of waiting for users to write modules.

## What OmaLauncher does (read from its source)

- Grid: a column setting (default 6); rows make cells square (cell at most 4x
  taller than wide); each tile is an absolute cell (x, y, w, h), no overlaps;
  gaps in and out. A face fills its page alone.
- Layout lives in an editable `home/layout.toml`, watched both ways; bad entries
  are reported, unknown keys kept, tiles rescaled when the column count changes.
- Hold a tile: select it (haptic) with an edit bar (edit, share, remove). Drag the
  middle to move, snapping to free cells; drop on a tile to swap; hold at the screen
  edge 600 ms to turn the page. Drag a selected tile's edges to resize, snapped to
  grid lines, respecting the widget's min size, never overlapping.
- Hold empty space: a menu (create with agent, browse store, theme strip).
- Pages screen: pages left to right, drag the handle to reorder; removing a page
  moves its files to `.removed/`.
- Store: category tabs, search, new, installed, updates; edited widgets are held
  back from updates.
- A widget runs only while its page or a neighbour is on screen.
- Rendering is Compose; the OWL language module (about 8.3k lines, plain Kotlin,
  no deps) is separate.

## Plan for Re:TUI

1. Vendor the OWL language module, pinned to one level; store entries carry their
   level.
2. Own View/Canvas renderer and runtime (no Compose). Phases: basic nodes (86
   widgets), then Canvas (about 200 more), then shell widgets through Termux.
3. Theme: OWL colour names (background, foreground, accent, muted, surface,
   border, selection, terminal colours) map to Re:TUI theme keys; the user's font
   and text size; tile borders drawn with the user's frame pack.
4. Fixed colours: 261 of 422 widgets and 44 of 66 faces use theme names only; ship
   those first and label the rest "own colours" in the store. Most apps (80 of 82)
   use fixed colours: leave apps out at first.
5. Grid and gestures as above (phone default 4 columns); edit bar = settings,
   remove, share, where settings opens our settings page with the widget lit.
6. A pages section in settings with reorder and remove (removed pages go to old/).
7. Skip: agent buttons, Linux, shader/terminal/browser widgets; skip the one
   CC BY-ND widget.

Mockups (WidgetsA/B/C/Edit boards):
https://claude.ai/artifact/CjP6N1uh7WvLmbcMaP5MQu — to be redrawn for the pages model.
