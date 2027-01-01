> For 1.0.1 see [the new verification report](../TEST-REPORT.md) and [device checklist](../CHECKLIST.md).

# Testing Graphite

Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`. Unit tests cover pressure-dependent pigment removal, directional transfer, pen gating, lighting and viewport calculations.

The 0.6.7 baseline previously passed 26 JVM tests, assembled its test APK and reported zero lint errors. Its desktop synthetic benchmark used Windows, Java and Skiko; the median 320-point blending workload fell from 95.7592 ms to 59.6017 ms. The raw profiles and images remain in `qa/bench`. These measurements are not end-to-end Android or S Pen latency.

**0.6.8 preparation result:** 26/26 JVM tests passed, both APKs built, lint 0 errors and 11 warnings (dependency versions, target SDK, orientation, backups, unused resources and an internationalization heuristic). Signature and 16 KiB APK alignment verified. No physical device or emulator was used.

## On-device checks (Android 15+)

Use a separate debug installation. Connect an authorized Android test device and run `./gradlew :app:connectedDebugAndroidTest`. The suite sends synthetic touches and creates an exported PNG. Test real handwriting, pressure variation, side-button erasing, directional smudging, fullscreen transitions, paper switching and export manually as well; test both device language settings. Physical S Pen performance has not yet been established across devices.

See the bilingual historical note in `docs/archive`. The original private release notes are not published. Some historical benchmark scripts expect earlier source distributions which are not bundled in this repository. Do not treat legacy output as a current build test.
