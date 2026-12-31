<div align="center">
  <img src="docs/art/grafit-cover.png" alt="Graphite — a quiet place to put pencil to paper" width="100%">

  **A quiet pencil studio for stylus-equipped Android phones and tablets.**

  A sheet of real-looking paper. A pencil that responds to your hand.  
  A warm pool of light, just where you need it.

  Android 15+ · Pressure & tilt · [English](README.md) / [Русский](README.ru.md) · Works offline

  [Get started](#get-started) · [How it feels](#how-it-feels) · [Build from source](#build-from-source) · [Contribute](CONTRIBUTING.md)
</div>

## A slower, softer kind of digital canvas

Graphite is an intimate sketching and handwriting app for people who miss the feel of a pencil on paper. Instead of a canvas covered in controls, it offers one page, a small set of familiar tools, and a little pool of desk-lamp light that follows your stylus.

Draw thin graphite lines. Tilt the pen to shade. Let the pencil marks settle into the grain of recycled paper. Press the side button to erase; choose the blending stump and carry a little graphite across the page. When you start drawing, the controls fade out of the way.

There are no accounts, online services or ads. The app is designed around local drawing and a calm, uncluttered workspace.

## How it feels

| **Three pencils** | **Three kinds of paper** | **A light of your own** |
| --- | --- | --- |
| 2H, HB and 2B, with pressure-responsive strokes and tilt shading. | Recycled paper, smooth kraft and cream watercolor paper. Graphite uses the same fixed paper grain. | A movable pool of light, adjustable brightness and warm-to-cool temperature. |

| **Rework, don't just erase** | **One page at a time** |
| --- | --- |
| Pressure-sensitive erasing, directional graphite blending and separate animated debris. Undo and redo. | Stylus-first input, pinch-to-zoom and pan, distraction-free writing and PNG export to your gallery. |

### A closer look at graphite

<table>
<tr><td align="center"><img src="qa/bench/before.png" width="100%" alt="Graphite line before blending"><br><small>Before blending</small></td>
<td align="center"><img src="qa/bench/v67-right-90.png" width="100%" alt="Graphite transferred to the right"><br><small>After a high-pressure pass to the right</small></td>
<td align="center"><img src="qa/bench/v67-left-90.png" width="100%" alt="Graphite transferred to the left"><br><small>After a high-pressure pass to the left</small></td></tr>
</table>

*Actual desktop renderer samples from the 0.6.7 test bench, not Android screenshots. On-device rendering and stylus feel still need broader testing.*

## Get started

Graphite targets **Android 15 and later (API 35+)**. A compatible stylus is required to draw; pressure and tilt require corresponding stylus support. Fingers are used for zoom and navigation, not drawing. S Pen is the primary design target; compatibility with other styluses and tablets has not yet been broadly verified. The current build is an early preview, not a Play Store release.

Android chooses English or Russian from the device language; switch it independently in Android Settings → Apps → Graphite → Language where available.

1. Download the test APK from the [Releases page](https://github.com/Shnublic/graphite/releases), or build the project below.
2. Select a pencil grade and paper from the small toolbar. Draw with your stylus.
3. Hold the stylus side button to temporarily erase; select **Blending stump** to transfer graphite.
4. Use the sheet menu for **Light and zoom**, undo/redo, and **Save PNG to gallery**.

A sheet is held in memory. **Export your artwork before closing the app or changing configuration.** Export includes the paper and graphite but not the toolbar or lamp effect; it is not an editable project file. Larger pages are scaled to the export limit.

## Build from source

Requirements: JDK 17 or newer, Gradle 9.4.1, Android SDK Platform 37.0, Build Tools 36.0.0, and a recent Android Studio that supports AGP 9.2.1. Install the SDK using Android Studio's SDK Manager, then set `ANDROID_HOME` and `JAVA_HOME`.

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

On Windows use `gradlew.bat`. The output is `app/build/outputs/apk/debug/app-debug.apk`. This debug build is for testing. Public preview APKs use a debug signature; future builds may use a different key. Export artwork before uninstalling an incompatible preview.

Graphite uses native Android views, Jetpack Ink for stylus strokes, and its own localized pressure-sensitive erasure, transfer, paper and lighting logic. See [testing notes](docs/TESTING.md) and [third-party notices](THIRD_PARTY_NOTICES.md).

## Project status

Graphite is a small, evolving open-source app. The focus is feel and reliability rather than feature count. Known limitations include in-memory pages, incomplete physical-device coverage, and hardware-dependent stylus behavior. Feedback from Android stylus users is welcome, especially about paper grain, pressure, latency, and accessibility.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) ([Русский](CONTRIBUTING.ru.md)). Please include your Android version, device and stylus model with reproduction steps when reporting a bug. Do not include private artwork.

## License

[Apache License 2.0](LICENSE) for the application code. Bundled paper textures are separately provided under CC0 1.0; see [third-party notices](THIRD_PARTY_NOTICES.md).

<p align="center"><a href="https://github.com/Shnublic"><img src="docs/art/shnublic-avatar.png" alt="Shnublic" width="72"></a></p>

<p align="center"><em>Made by Shnublic with a fondness for quiet tools, warm lamplight, and the little imperfections of paper.</em></p>
