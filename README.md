<div align="center">
  <img src="docs/art/grafit-cover.png" alt="Graphite — a quiet place to put pencil to paper" width="100%">
  
  **A quiet pencil notebook for stylus-equipped Android phones and tablets.**

  A textured sheet of paper, three familiar pencils, and a warm pool of light.  
  A small, personal space for notes, sketches, and the pleasure of writing.

  Android 15+ · Stylus-first · Offline · English / [Русский](README.ru.md)

  [Download](https://github.com/Shnublic/graphite/releases/latest) · [Features](#features) · [Getting started](#getting-started) · [Build from source](#build-from-source)
</div>

## A notebook that feels like your own

Graphite is for people who miss the feel of pencil on paper. The grain catches the graphite as you write; tilt the pen and the stroke changes character. Erase with the S Pen button, blend graphite across the paper, or let a gentle desk-lamp light follow the nib. Choose a cover for your notebook, open a page and leave the rest of the interface behind.

The experience is deliberately quiet: warm tones, familiar materials, simple tools, no account, ads, or internet connection required.

## Features

| Pencil and paper | A library of your own |
| --- | --- |
| 2H, HB and 2B; pressure and tilt on supported styluses; three paper textures; adjustable local lighting and optional pencil sound. | Notebooks, covers, blank/lined/grid/dot templates, screen/A5/A4 proportions; favorite notebooks, folders, search, trash and resume the last page. |
| **Work with graphite** | **Work with documents** |
| Pressure-sensitive erasing, directional graphite blending, eraser debris, undo/redo, lasso move/copy/cut, pen calibration and two-finger pan/zoom. | Import images and PDF pages for annotation; export flattened PNG or PDF; automatic local saves and ZIP backup/restore. |

### A glimpse of the app

<table>
<tr>
<td align="center"><img src="docs/screenshots/compact-library.png" width="100%" alt="Notebook library in English"><br><small>Library and recent page</small></td>
<td align="center"><img src="docs/screenshots/compact-create.png" width="100%" alt="Notebook creation in English"><br><small>Notebook cover and paper</small></td>
<td align="center"><img src="docs/screenshots/compact-settings.png" width="100%" alt="Local storage and backup settings in English"><br><small>Local storage and backup</small></td>
</tr>
</table>

*Actual Android View renders from the 1.0.1 layout tests, not concept art or physical-device screenshots. Example notebook titles are test data.*

### A closer look at graphite

<table>
<tr><td align="center"><img src="qa/bench/before.png" width="100%" alt="Graphite line before blending"><br><small>Before blending</small></td>
<td align="center"><img src="qa/bench/v67-right-90.png" width="100%" alt="Graphite transferred right"><br><small>Blending to the right</small></td>
<td align="center"><img src="qa/bench/v67-left-90.png" width="100%" alt="Graphite transferred left"><br><small>Blending to the left</small></td></tr>
</table>

*Actual desktop samples of the graphite transfer engine, retained from the 0.6.7 test bench. This is not a measurement of Android stylus latency.*

## Getting started

- **Android 15 or later** (API 35+). A compatible stylus is required to draw. S Pen is the primary design target; pressure, tilt and side-button support depend on hardware. Fingers navigate and zoom rather than draw. Other stylus and tablet combinations have not been comprehensively tested.
- Download the release APK from [Releases](https://github.com/Shnublic/graphite/releases/latest). This is a standalone APK, not a Play Store distribution.
- Create a notebook with a cover and paper template, then open a page. Select a pencil; long-press it for calibration. On narrow screens tap the pencil to choose its hardness. Use the lamp to change the light without changing the exported artwork.
- Long-press notebook or page cards for management actions. The launcher shortcut opens a quick note; an untouched shortcut sheet creates no record.
- English and Russian are supported; Android chooses the language from device settings. Where available, Android's app language settings allow an independent choice.

**Migrating from an earlier preview:** the public 1.0.1 release uses a different, dedicated release signing certificate from the old previews. Android cannot install an APK with a different signature over the same package. Export important work before changing installations. If your older build offers ZIP backup, save one and test restoration separately before removing anything. Earlier one-sheet previews may only offer PNG export. Do not remove your old app until you have verified your files.

If you installed the separate 1.0.1 Test-Safe preview, leave it installed alongside the full app. In the preview, export a ZIP backup through Settings to an external folder such as Downloads. Open the full release, restore the ZIP and open a restored notebook before uninstalling the preview. If upgrading the older public 0.6.8 with the same package name, export your drawings as PNG before uninstalling it; that early single-sheet release has no notebook ZIP migration.

## Local documents and backup

No login, cloud synchronization, analytics, or backend. Notes and imported originals are stored locally in the app. Wait for the save check mark before force-closing; a pending write may be lost if the process is killed. Save a ZIP from Settings and keep it outside the app. Restore adds copies rather than replacing your existing notebooks (512 MiB expanded limit); interrupted restores may leave some copies. Uninstalling removes private app data.

PDF import creates a sheet for each page, with a separate background that can be shown or hidden. PDF is rasterized; PNG and PDF exports flatten visible layers and graphite without display lighting. The lasso moves raster pigment; original strokes retain Ink samples. Arbitrary user-created layer stacks are not supported.

## Build from source

JDK 21, Android SDK Platform 37, Build Tools 36.0.0, Gradle 9.4.1 via the included wrapper; AGP 9.2.1.

```bash
./gradlew -PviewQA testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug assembleRelease
```

47 automated host tests passed in the accepted 1.0.1 build; Lint reported no errors. Device instrumentation was compiled but not run, and further real-device stylus testing is welcome. See the [verification report](TEST-REPORT.md) and [device checklist](CHECKLIST.md). Signing keys are not committed.

## Privacy and project

Graphite is a small open-source pencil notebook by **Shnublic**. Suggestions, device reports and reproducible bugs are welcome in [Issues](https://github.com/Shnublic/graphite/issues). See [Contributing](CONTRIBUTING.md), [changelog](CHANGELOG.md), [third-party notices](THIRD_PARTY_NOTICES.md) and [Apache-2.0 license](LICENSE).
