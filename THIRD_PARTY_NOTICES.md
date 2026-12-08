# Third-party notices

## Android runtime libraries

The pinned runtime inventory is `third_party/runtime-libraries.json`, including
transitive components and metadata/BOM entries. Full texts and source copyright
notices for CompareString2 1.0.9 (Francesco Andreuzzi, 2019), LuaJ 3.0.1,
SLF4J 2.0.17 (QOS.ch, 2004-2022), HtmlCleaner 2.29, JDOM 2.0.6.1, ASM 9.7.1
and jsoup 1.22.1 are in the corresponding `LICENSES/` files. LuaJ, HtmlCleaner
and ASM notices retain the distinct copyright headers from their exact published
source JARs; source filenames identify their origin.

AndroidX/Android Open Source Project, JetBrains Kotlin/coroutines/annotations,
Google Guava/ZXing, Square OkHttp/Okio, JsonPath/json-smart and JSpecify runtime
components use Apache-2.0; the full text is in
`LICENSES/Material-Symbols-Apache-2.0.txt`. The manifest gives exact coordinates
and upstream links. OkHttp's Public Suffix List data separately retains MPL-2.0
and its source-access notice in `LICENSES/Public-Suffix-*`.

The existing notice asset bundle packages these texts, the runtime inventory
and third-party source instructions with both APK and AAB builds. Build validation
rejects a changed release dependency graph until its notice inventory is reviewed.
An inventory entry is not a grant to relicense third-party components.

## Tasker Plugin Library

Tasker Plugin Library 0.4.10, João Dias and contributors, is included under GPLv3.
See `LICENSES/Tasker-GPL-3.0.txt` and `third_party/README.md` for matching source
and build-material delivery. The source-bundle tool verifies the pinned upstream
revision against all 32 source files in the exact published sources JAR.

Source: https://github.com/joaomgcd/TaskerPluginSample

## Tabler Icons

The 11 `remember_ic_tree_*` vectors with Tabler source comments adapt the outline
icons folder, folder-plus, file-text, trash, share, plus, check, x, chevron-right,
chevron-down and edit. Re:TUI converted their SVG paths to Android vector XML.

Copyright (c) 2020-2026 Paweł Kuna. MIT License; full copyright and grant:
`LICENSES/Tabler-MIT.txt`. Source: https://github.com/tabler/tabler-icons

## libsuperuser

The inherited `Shell` and `StreamGobbler` implementation was ported to Kotlin
and adapted for Re:TUI; `ShellHolder` is the Launcher's integration adapter.
Original libsuperuser copyright: Jorrit "Chainfire" Jongma and contributors.
The original Shell notice names 2012-2015; current upstream StreamGobbler names
2012-2019. Copyright headers remain in the modified files.

Apache-2.0; full license in `LICENSES/Material-Symbols-Apache-2.0.txt`.
Source: https://github.com/Chainfire/libsuperuser

## VT323 Regular

Mono mode's typeface is VT323 Regular 2.000, bundled unmodified under SIL Open
Font License 1.1; redistribution with the required notices is permitted. The
font retains its own license, not the code's GPL.

Copyright 2011, The VT323 Project Authors (peter.hull@oikoi.com). The license
text is in `LICENSES/VT323-OFL.txt`, also packaged in the app.

Source: https://github.com/google/fonts/tree/main/ofl/vt323

## d3-celestial star data

The Night Sky wallpaper's star positions and constellation figures
(`assets/night-sky/sky.json`) are reduced from the data files of d3-celestial,
which derive from the Yale Bright Star Catalogue. Used under the BSD 3-Clause
license.

Copyright (c) 2015, Olaf Frohn. All rights reserved. The license text is in
`LICENSES/d3-celestial-BSD-3-Clause.txt`, also packaged in the app.

Source: https://github.com/ofrohn/d3-celestial

## JetBrains Mono Nerd Font Regular

The default bundled typeface is JetBrains Mono Nerd Font Regular: JetBrains
Mono 2.304, patched by Nerd Fonts v3.5.1. The font is bundled unmodified under
SIL Open Font License 1.1; commercial use and redistribution with the required
notices are permitted. The font retains its own license, not the code's GPL.

Copyright 2020 The JetBrains Mono Project Authors. Nerd Fonts contributions:
Ryan L McIntyre and contributors. The patch includes additional icon sets;
their attribution, licenses and exact download provenance are preserved in
`LICENSES/JetBrainsMonoNerdFont/`. These notices are also packaged in the app.
Font Logos 1.3.0 includes an Unlicense grant despite the release README's
outdated "unlicensed" label. Brand glyphs do not grant trademark rights.

Sources: https://github.com/JetBrains/JetBrainsMono and
https://github.com/ryanoasis/nerd-fonts/releases/tag/v3.5.1.

This replaces the inherited Lucida Console asset in current builds; removing
that asset does not remove it from earlier Git revisions or published binaries.

## FIGlet fonts

The ASCII art's "type text" styles bundle the FIGlet fonts Small, Standard,
Slant, Mini, Shadow, Big, Lean, Script and SmSlant (`app/src/main/assets/figlet/`)
by Glenn Chappell and Ian Chai, with later changes by Paul Burton, John Cowan
and Bruce Jakeway, from
the FIGlet distribution (https://github.com/cmatsuoka/figlet). Each font is
bundled unmodified and keeps its header, which permits modification as long as
the modifier's name is placed on a comment line. The renderer is Re:TUI's own
code.

## TerminalTextEffects

The ASCII effects (`tuils/asciifx/`) are a Kotlin port of the effect engine and
the print, decrypt, slide, wipe, rain and waves effects of TerminalTextEffects
by ChrisBuilds (https://github.com/ChrisBuilds/terminaltexteffects), MIT
License, Copyright (c) 2023 ChrisBuilds:

> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

## Maintainer-authored sounds and imagery

On 2026-10-11 the maintainer confirmed the bundled launcher WAV sounds and
Re:TUI branding/avatar/podcast images are their own creations. Their authorship
record and its limits are in `docs/asset-provenance.md`; project-authored assets
are covered by the project's GPL-3.0-or-later license. This does not establish
authorship of inherited action icons, Notes formatting icons or third-party logos,
and does not grant trademark rights.

## Google Material Symbols

The 63 Material vectors, including Notes formatting and toolbar/window controls,
adapt Google's outlined/rounded Material Symbols.
The SVG coordinate origin is translated into an Android vector viewport; paths
are unchanged. Existing resource dimensions and the resize-arrow rotation wrapper
are retained. Per-file source URLs/SVG hashes and modified-output hashes are in
`third_party/material-icons.json`, pinned to revision
`49d4db35df873165d6bd6ba09b063c7dafbac2f4`.

The former unverified Notes formatting PNGs and support brand-logo vectors are
not included in current builds; see "Brand marks" for the official replacements. The block-letter wordmark and
two tree connectors are independently authored Re:TUI geometric paths under the
project GPL-3.0-or-later license, not extracted font outlines; exact hashes are in
`third_party/project-vector-icons.json`.

Source: https://github.com/google/material-design-icons/tree/master/symbols/web
License: Apache-2.0; see `LICENSES/Material-Symbols-Apache-2.0.txt`.

## Brand marks

The GitHub, Discord and Reddit marks in the System & Support footer are official
artwork from each owner's brand pages, used only as buttons linking to this
project's pages on those services
(https://brand.github.com/foundations/logo,
https://redditbrand.lingoapp.com/s/Logo-d9x3n2/). GITHUB and the Invertocat logo
design are trademarks of GitHub, Inc.; Discord and its symbol are trademarks of
Discord Inc.; Reddit and the Snoo logo are trademarks of Reddit, Inc. These marks
are not covered by the project license and no trademark rights are granted. Source
and hashes are in `third_party/brand-icons.json`.

## Qalculate native engine

Re:TUI uses an independently authored GPL-3.0-or-later JNI bridge and native build
recipe. Jost Herkenhoff's Android wrapper, generated bindings and Maven artifact
are no longer included. All native inputs are pinned in `native/qalculate/sources.json`.

- **libqalculate 5.8.2**, Hanna Knutsson and contributors: GPL-2.0-or-later;
  distributed here under the GPLv3 option. https://github.com/Qalculate/libqalculate
  See `LICENSES/Qalculate-GPL-2.0.txt` and the source headers.
- **GMP 6.3.0**, Free Software Foundation and contributors: LGPL-3.0-or-later OR
  GPL-2.0-or-later; using the GPLv3 option. https://gmplib.org/
  See `LICENSES/GMP-GPL-3.0.txt` and the original archive's notices.
- **MPFR 4.2.2**, Free Software Foundation and contributors: LGPL-3.0-or-later;
  combined under GPLv3 as permitted by LGPLv3 section 3. https://www.mpfr.org/
  See `LICENSES/MPFR-LGPL-3.0.txt` and the project's GPLv3 text in `LICENSE`.
- **libxml2 2.15.1**, Daniel Veillard and the Libxml2 contributors: MIT-style
  license, with per-file notices retained in the source archive.
  https://gitlab.gnome.org/GNOME/libxml2 See `LICENSES/libxml2-MIT.txt`.
- **LLVM libc++ runtime**, from Android NDK 27.1.12297006: Apache-2.0 with LLVM
  exceptions. See `LICENSES/LLVM-Apache-2.0-with-exceptions.txt` and the complete
  pinned NDK notices in `LICENSES/Android-NDK-NOTICE.toolchain.txt` (including
  earlier runtime notices). https://github.com/llvm/llvm-project/tree/main/libcxx

The original MIT notice for Re:TUI is retained in `LICENSES/MIT-original.txt`.
Neither the project license nor this bridge changes third-party artwork terms.

See `native/qalculate/README.md` for exact build inputs, our Android cancellation
patch and source-bundle generation. Distribute the matching complete source and
build materials with a public release; optional runtime activation does not
remove source obligations for the native engine packaged in the APK.

## CraftPix sky with clouds

The Clouds wallpaper uses the original PNG layers of all eight skies from CraftPix's
Free Sky with Clouds Background Pixel Art Set, supplied by the user.

License: https://craftpix.net/file-licenses/ (Freebie Products).
The artwork is bundled for in-app rendering; it is not offered for image export.
These images remain subject to the CraftPix license, not the repository's code license.
Source: https://craftpix.net/freebies/free-sky-with-clouds-background-pixel-art-set/.
The maintainer closed the clouds follow-up on 2026-10-12 and directed that these
assets remain bundled, with creator coordination maintainer-owned. The evidence
and closure record are in `docs/clouds-licensing.md`; this does not relicense the
artwork under GPL or establish rights from the separate four-background listing.

## topowall

The Re:TUI Topo Noise wallpaper adapts topowall's contour-wallpaper concept
to a local seeded noise heightmap and Android Canvas renderer.

Source: https://github.com/gonzalezerik/topowall

MIT License

Copyright (c) 2026 Erik Gonzalez

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## matrix-rain-view

The Re:TUI Matrix Rain wallpaper is an adaptation of MatrixRainView by Boy Offi9,
based on upstream revision `744a8900e10d1ccfb2a57a8e1d634346d93119df`.

Source: https://github.com/boy-offi9-inc/matrix-rain-view

MIT License

Copyright (c) 2026 Boy Offi9

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## Sprout Lands Premium UI Pack

The built-in **Sprout Lands — Art by Cup Nooble** frame pack contains modified
UI assets from the [Sprout Lands UI Pack](https://cupnooble.itch.io/sprout-lands-ui-pack).

Copyright and artwork credit: **Cup Nooble**.

The premium-pack terms supplied with the artwork allow modification and use in
commercial and non-commercial software. They prohibit NFTs, AI training,
reselling, or redistributing the asset pack itself. Projects made with the
assets may be distributed and may be open source when this attribution and the
licensing terms are included.

The original downloaded Premium UI Pack readme is preserved in
`LICENSES/Sprout-Lands-Premium-UI-Readme.txt` (line endings normalized).
Its explicit open-source-project permission was verified on 2026-10-11;
provenance and original-file checksum are recorded in `docs/asset-provenance.md`.

The Launcher keeps the bundled artwork read-only and excludes its image payloads
from exported frame packs, presets, shareable configurations, and backups.

## Material Symbols Rounded

The compact unified-status controls and calculator tabs include a subset of Material Symbols
Rounded by Google LLC.

Source: https://github.com/google/material-design-icons

Licensed under the Apache License, Version 2.0:
https://www.apache.org/licenses/LICENSE-2.0

## Nagomi

Copyright 2026 Mayank Kadam (https://github.com/msk1039).

Source: https://github.com/msk1039/nagomi
Demo: https://nagomi-blue.vercel.app/
Revision: `01e93a410c0a317ee0a2b81e84a71e54a6db81d0`

The Nagomi wallpaper adapts the original koi simulation, spine/body geometry,
markings, palettes, small-fish schooling, lotus leaves and flowers, duckweed,
water shader and pond-bed appearance for Android. Re:TUI adds
notification-driven fish, local photo backgrounds and native wallpaper lifecycle
handling. The settings page links to both the source and original experience.

Upstream uses [PolyForm Noncommercial 1.0.0](LICENSES/Nagomi-PolyForm-Noncommercial.txt).
The Re:TUI maintainer confirmed additional author permission on 2026-09-29 for
this adaptation in the paid Google Play and free GPL-3.0-or-later distributions.
On 2026-10-11 the maintainer confirmed the explicit verbal permission also covers
other people modifying and redistributing the adaptation, including commercial
GPL forks, for the adapted code and artwork described above.
This records that confirmation, not a verbatim grant or a change to the license
of the upstream repository. The full upstream license and required notice are
also included in the installed wallpaper page under Credits & license.

See [adaptation details](docs/nagomi.md).

## OWL widget language and widget store

Terminal home runs OWL widgets. The OWL compiler and runtime values
(app/src/main/java/dev/omalauncher/widgets/lang) are copied from OmaLauncher at
commit 9ae330b, with two small changes so they build on Re:TUI's Kotlin version.
The widgets in app/src/main/assets/owl are copied unchanged from the OmaLauncher
widget store at commit 8f16486a; each file's name starts with its author:
simonschubert (analog clock, focus, hacker news, picture of the day, year
progress), daileng (note) and meaniegit (otter). app/src/main/assets/owl/store.json
lists further widgets from that store commit (names, descriptions, sizes,
checksums); Re:TUI downloads one only when it's added.

Source: https://github.com/SimonSchubert/omalauncher
Store: https://github.com/SimonSchubert/omarchy-widgets

MIT License

Copyright (c) 2026 Simon Schubert and contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.


## Module catalogue references

The Todo, Daily Habits, Focus Timer, Bookmarks and Year Progress Lua modules
were implemented for Re:TUI using the SimonSchubert/omarchy-widgets catalogue
as a feature reference. The upstream catalogue is MIT-licensed, copyright
(c) 2026 Simon Schubert and contributors. Reference links are recorded in
`docs/MODULE_LIBRARY.md` and the module metadata; the upstream MIT notice is
retained alongside the hosted catalogue at `modules/LICENSE`.

## Termux terminal engine

The workspace uses the terminal-emulator sources from Termux 0.118.3, pinned at `5b657c6adf4304e5198951ce815fe0205dcac29c`, under `third_party/termux/`. Execution remains in the installed Termux app. See `LICENSES/Termux-Terminal-Emulator.txt`.

## JSch SSH client

The experimental local Termux connection uses the maintained JSch fork, `com.github.mwiede:jsch:2.28.8`. Upstream copyright notices and terms are retained in `LICENSES/JSch-BSD.txt`, bundled JZlib BSD terms in `LICENSES/JSch-JZlib-BSD.txt`, and bundled jBCrypt ISC terms in `LICENSES/JSch-jBCrypt-ISC.txt`. Source: https://github.com/mwiede/jsch .

## Android Java library compatibility

Android builds use `com.android.tools:desugar_jdk_libs:2.1.5` to make JSch's Java stream APIs available on Android 6 (API 23). This generated compatibility runtime is resolved through Gradle's `coreLibraryDesugaring` configuration rather than the normal app runtime classpath. It is a subset of OpenJDK, distributed under GPL version 2 with the Classpath Exception; see `LICENSES/Desugar-OpenJDK-GPL-2.0-Classpath.txt`. Source and version history: https://github.com/google/desugar_jdk_libs .
