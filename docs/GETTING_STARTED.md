# Getting Started with Re:TUI

New installations start with a required, three-page setup. Nothing is applied
until you tap **Build my launcher** on the last page. Existing completed
installations are not asked to set up again.

## 1. Welcome and quick guide

**Welcome to Re:TUI** shows four things to know first:

- **open an app:** type its name
- **go faster:** tap a suggestion
- **get help:** type `help`
- **change it:** type `settings`

New installations cannot skip setup or leave it for later; Android's Back only
shows a reminder here. You can still press Home or switch apps, and setup
carries on when you return.

## 2. Configuration

**Set up your launcher** saves your choices as you go, without applying them.
**Back** returns to the first page. Closing or restarting the app keeps your
page, choices and scroll position.

**Basic** turns on the app drawer (swipe up), module dock, widget button and
double-tap to lock. Notifications, weather, unlock count, Termux, Tasker, sounds
and effects stay off.

**Advanced** adds a switch for each of these under **Features** and **Effects**.
Its **App drawer** switch also adds a toolbar button. **Termux shortcut** and
**Tasker** appear only when those apps are installed, and do not grant Android
permissions.

Double-tap to lock asks for Android access on first use: accessibility or device
admin on Android 9 and later, device admin on older versions.

**Use my wallpaper's colours** applies your current wallpaper's colours once; it
does not follow later wallpaper changes. If the wallpaper cannot be read,
Android 12 and later use the system colours instead.

**Border** can be **Dashed**, **Solid** or **None**, previewed on the setup pane,
buttons and switches. Dashed shows sliders for stroke width (0.5–8 dp) and gap
(1–24 dp), starting at 1.5 dp and 4 dp; switching away and back keeps your
values. Solid has no gap. None removes the outlines, but selected buttons keep
their fill and check mark.

**Make Re:TUI my Home app** is on by default in both Basic and Advanced. Android
asks you to confirm after the build, or opens its Home app settings, but only if
Re:TUI is not your Home app yet.

## 3. Thank you and build

**Ready to build** thanks you, then sums up your setup, wallpaper, border,
features and Home app choices, plus effects when one is on. **Back** lets you
change them.

**Build my launcher** shows a log of seven stages, each marked `OK` when done,
and a progress bar with a percentage, then `SYSTEM ONLINE` and `WELCOME HOME`.
When there is room, a small drawing of the home screen builds up below. On a low
screen, such as a phone held sideways, the log sits beside the title and bar,
without the drawing.

Your settings are applied before the launcher opens. If the build fails, your
choices are kept and you can try again. If the app restarts during the build,
the build starts again. Turning off animations in Android removes the added
delay.

You can change everything later in Settings. Setup does not change the launcher
mode.

## Preview without changing your launcher

Run `guide -startup-test` to try all three pages and the build animation. Each
page says **Preview only — changing switches here will not alter your
launcher.** The preview does not touch your real setup progress or launcher
settings, and Android does not ask about the Home app. **End preview** on the
first page closes it; **Finish preview** on the last page plays the build.

## Installation and recovery

- Completion is recorded explicitly, not inferred from APK update timestamps.
  An update before the first launch does not count as completed onboarding.
- Existing configuration without startup metadata is treated as a legacy
  installation, so upgrading does not overwrite a configured launcher.
- An incomplete older startup is upgraded to the welcome page while retaining
  its staged choices.
- Personal backups include real startup progress/completion, but not previews.

The older screenshots under `images/getting-started/` document version 3 and
are not examples of this three-page flow.
