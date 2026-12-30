# Reproducible motion capture

[manifest.json](manifest.json) describes all 15 motion clips in `website/public/motion/`. Stable shows ten phone clips. Next adds four phone clips and a Google TV recording.

The top-level `sampleRef` tracks the current Next sample catalog. Update it alongside `next.commit` in [versions.json](../versions.json). Each clip keeps its own historical `sampleRef`, the sample snapshot associated with that media. Changing the catalog alone does not change the source or checksums of a recording. The first ten clips used a separate rendering project. Their reference sample revision alone cannot reproduce its APK.

## Capture methods

| Capture kind            | Clips                                                                                             | How it works                                                                                  |
| ----------------------- | ------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| `scripted-reverse-loop` | `depth`, `carousel`, `parallax`, `mosaic`, `pinned`, `scenes`, `coverflow`, `cube`, `carousel-m3` | Capture a scroll sequence with PixelCopy and play the interior frames back in reverse.        |
| `scripted-loop`         | `loop`, `deck`                                                                                    | Trim the six-print circular wrap to 228 frames and the swipe and undo sequence to 217 frames. |
| `released-gesture`      | `stretch`, `snap`, `paging`                                                                       | Record Android touch gestures with `screenrecord`.                                            |
| `released-gesture`      | `tv-browse`                                                                                       | Launch Leanback, warm both rails, then record ten D-pad presses with `screenrecord`.          |

## Inspect commands

Run these commands from the repository root to preview all 15 recipes or just one. Dry runs need no device, raw captures or FFmpeg installation.

```sh
python3 -B website/capture/encode.py --dry-run --capture
python3 -B website/capture/encode.py --dry-run --capture --clip tv-browse
```

## Capture on a disposable emulator

Use the device profile and application for the selected clip. Pass `--serial <adb-serial>` or set `ANDROID_SERIAL` when multiple devices are attached. The helper changes the display size and density. Scripted walks clear logcat and touch recordings can toggle the touch indicator.

- Phone clips use Android 15 (API 35) at 960 × 1440 px and 320 dpi, with a centered 960 × 640 px stage. The ten original recipes target the temporary `mobi.parchment.motiondemo` application, which is outside this repository. The four newer recipes use the debug capture hooks in `mobi.parchment.sample`. Use `--app-id` to select a compatible build with a different application ID.
- The TV recording uses a Google TV emulator running Android 16 (API 36) at 1920 × 1080 px and 320 dpi. Each `pauseAfterSec` applies after every key press, including repeated keys. The approved recording retains frames 15 through 283 at 30 fps. The encoder centers the 810 × 456 px picture on an 810 × 540 px canvas. Check the trim and loop seam again after recording on another device.

For example, install the debug sample from the TV clip’s referenced checkout, then run the helper from the website repository. Keep raw recordings and review outputs in separate temporary directories.

```sh
work=$(mktemp -d)
python3 -B website/capture/encode.py --capture --clip tv-browse --input-dir "$work/raw" --output-dir "$work/review"
```

To re-encode the raw recording without connecting a device, omit `--capture`.

```sh
python3 -B website/capture/encode.py --clip tv-browse --input-dir "$work/raw" --output-dir "$work/review"
```

Never commit raw JPEG frame folders, uncropped `screenrecord` recordings, or generated GIF bundles. Only commit the final silent `810×540` 30 fps H.264 MP4s (`+faststart`), `810×540` WebP posters, `180×120` WebP thumbnails, and updated `manifest.json` reference metadata after visual review.

## Verify media integrity

The documentation workflow checks the capture recipes without a device. Run the same checks locally after building the site to generate the GIFs.

```sh
python3 -B -m unittest discover -s website/scripts -p '*_test.py'
python3 -B website/scripts/check_motion_integrity.py --check-gifs
```

The checks cover the following properties.

1. Exact 1-to-1 sync across `website/capture/manifest.json`, `website/src/data/demos.json`, `website/public/motion/`, and `website/public/gifs/`.
2. Zero-error full decode (`ffmpeg -v error -xerror`) for every MP4, poster, thumbnail, and GIF.
3. Exact stream properties (`810×540` H.264 8-bit 4:2:0, `30 fps`, `0` audio streams, `+faststart` with `moov` strictly before `mdat`, `810×540` WebP poster, `180×120` WebP thumb, `390×260` `15 fps` infinite-loop GIF).
4. Strictly monotonic per-frame PTS cadence without stalls/gaps and duration matching the manifest range.
5. Full-frame blank, black, white, and constant-color detection across every decoded MP4 frame.
6. Loop-seam continuity (first-vs-last frame RGB MAD) on every clip that requires a seamless loop, including `tv-browse`.
7. Poster and thumbnail visual fidelity against the MP4 frame at `posterTimestampSec`.
8. Encoder-pinned cache consistency in `website/.astro/motion.json` (the installed `ffmpeg -version` build signature digest is hashed into every GIF cache key in `website/scripts/motion.mjs`).

## Build an optional GIF archive on demand

The homepage and sample pages keep individual GIF downloads optional with visible sizes and never bundle or prefetch GIFs on landing. For offline sharing, generate an archive of all 15 GIFs outside Git after running `npm run prebuild` in `website/`. Use repeated `--clip` arguments for a subset.

```sh
python3 -B website/capture/encode.py --bundle-gifs /tmp/parchment-motion-gifs.zip
```

The archive contains `parchment-<id>.gif` for each selected clip alongside `SHA256SUMS.txt` and `manifest.json`. The archive records both the catalog revision and each clip’s own sample snapshot.
