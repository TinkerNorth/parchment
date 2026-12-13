# Reproducible motion capture

[manifest.json](manifest.json) is the tracked specification for all ten motion clips in `website/public/motion/`. It records the pinned Android sample revision (`0ef323559b2a89351eee2abadfde0d6f7b04f76c`), target device geometry (`960×1440` portrait display at 2× / 320 dpi with a centered `960×640` stage cropped at `960:640:0:400`, Android 15 / API 35), scene launch extras, exact scroll stops or touch gesture scripts, hold stabilization periods, H.264 / WebP encoding parameters, poster timestamps, expected durations, loop-seam requirements, and approved SHA-256 reference digests.

## Capture kinds

The site labels every clip with its capture method so readers can distinguish deterministic layout walks from released touch recordings:

| Capture kind            | Site label                                  | Clips                                                         | How it is produced                                                                                                 |
| ----------------------- | ------------------------------------------- | ------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| `scripted-reverse-loop` | `Deterministic layout walk (reverse loop)`  | `depth`, `carousel`, `parallax`, `mosaic`, `pinned`, `scenes` | Attached view scrolled via `scrollByPixels`, captured with `PixelCopy`, reversed back to start (`mode: "return"`). |
| `scripted-loop`         | `Deterministic circular loop`               | `loop`                                                        | Attached circular `ListView` (6 prints) scrolled one full wrap and trimmed at frame 228 (`mode: "loop"`).          |
| `released-gesture`      | `Released touch gesture recording (API 35)` | `stretch`, `snap`, `paging`                                   | Live Android `screenrecord` while executing released `adb shell input swipe` gestures (`mode: "live"`).            |

## Inspect commands (dry run)

Run from the repository root (or from `website/`):

```sh
python3 -B website/capture/encode.py --dry-run
python3 -B website/capture/encode.py --dry-run --capture --clip stretch
```

No workstation paths or hardcoded device serials are embedded. Pass `--serial <adb-serial>` or set `ANDROID_SERIAL` when multiple devices are attached.

## Re-capture and re-encode

Keep raw frame folders and uncropped `screenrecord` MP4s outside the Git checkout (for example in a temporary directory):

```sh
python3 -B website/capture/encode.py --capture --clip depth --input-dir /tmp/parchment-raw
```

To re-encode existing raw captures into `website/public/motion/` (applying any manifest `hold` stop stabilization in a temporary staging directory):

```sh
python3 -B website/capture/encode.py --input-dir /tmp/parchment-raw --output-dir website/public/motion --clip depth
```

Never commit raw JPEG frame folders, uncropped `screenrecord` recordings, or generated GIF bundles. Only commit the final silent `810×540` 30 fps H.264 MP4s (`+faststart`), `810×540` WebP posters, `180×120` WebP thumbnails, and updated `manifest.json` reference metadata after visual review.

## Verify media integrity

The integrity gate runs automatically in CI (`.github/workflows/website.yml`) and locally using only Python’s standard library and `ffmpeg`:

```sh
python3 -B -m unittest discover -s website/scripts -p '*_test.py'
python3 -B website/scripts/check_motion_integrity.py --check-gifs
```

It verifies:

1. Exact 1-to-1 sync across `website/capture/manifest.json`, `website/src/lib/motion.mjs`, `website/public/motion/`, and `website/public/gifs/`.
2. Zero-error full decode (`ffmpeg -v error -xerror`) for every MP4, poster, thumbnail, and GIF.
3. Exact stream properties (`810×540` H.264 8-bit 4:2:0, `30 fps`, `0` audio streams, `+faststart` with `moov` strictly before `mdat`, `810×540` WebP poster, `180×120` WebP thumb, `390×260` `15 fps` infinite-loop GIF).
4. Strictly monotonic per-frame PTS cadence without stalls/gaps and duration matching the manifest range.
5. Full-frame blank, black, white, and constant-color detection across every decoded MP4 frame.
6. Loop-seam continuity (first-vs-last frame RGB MAD) on every `return` and `loop` clip.
7. Poster and thumbnail visual fidelity against the MP4 frame at `posterTimestampSec`.
8. Encoder-pinned cache consistency in `website/.astro/motion.json` (the installed `ffmpeg -version` build signature digest is hashed into every GIF cache key in `website/scripts/motion.mjs`).

## Build an optional GIF archive on demand

The homepage and sample pages keep individual GIF downloads optional with visible sizes and never bundle or prefetch GIFs on landing. When a single archive of all ten GIFs is needed for offline sharing or release attachment, generate it on demand outside Git after building the site (`npm run prebuild` in `website/`):

```sh
python3 -B website/capture/encode.py --bundle-gifs /tmp/parchment-motion-gifs.zip
```

The archive contains `parchment-<id>.gif` for each selected clip alongside `SHA256SUMS.txt` and `manifest.json`.
