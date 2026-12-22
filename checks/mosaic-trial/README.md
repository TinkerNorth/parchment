# Sparse mosaic release trial

This private app runs the [same workload](../../examples/compose/README.md)
as the Android test. It compiles the example's internal mosaic layouts,
the two shared fixture files and one Activity. It has no gallery resources
or publication task. The standalone Compose build includes it only with
`-PcheckMosaicTrial=true`.

## Build and inspect

From the repository root, with Android SDK command-line tools on `PATH`,
run these checks. The release APK uses the local debug signing key for
installation. It is non-debuggable and allows shell profiling on API 31+.

```sh
./gradlew --no-configuration-cache --warning-mode=fail -p examples/compose \
  -PcheckMosaicTrial=true help ktlintCheck detekt
./gradlew --no-configuration-cache -p examples/compose -PcheckMosaicTrial=true \
  :mosaic-trial:checkMosaicTrialInputs :mosaic-trial:testDebugUnitTest \
  :mosaic-trial:lintRelease :mosaic-trial:assembleRelease
python3 -m unittest discover -s checks/mosaic-trial -p '*_test.py'
python3 checks/mosaic-trial/check_apk.py checks/mosaic-trial/build/outputs/apk/release/*.apk
```

## Run one renderer

Install the inspected APK on a test device and choose exactly one of
`View`, `AndroidView`, `groups` or `items`. Use a fresh launch for each.

```sh
adb install -r checks/mosaic-trial/build/outputs/apk/release/*.apk
adb shell am start -S -W -n mobi.parchment.measurement.mosaic/.MosaicTrialActivity --es renderer items
```

Read the `MosaicTrial` tag in logcat for that process. After a complete
sequence the Activity prints one JSON record per stop, in order, then
finishes. Interrupted sequences emit no rows. A ten-second watchdog bounds
a stalled sequence. The records describe callbacks, IDs and rectangles.
They do not measure elapsed time or verify displayed pixels. Hardware can
reuse a display list without calling a tile's draw callback again. Validate
the actual window separately before comparing any physical measurements.
