# Parchment documentation

[parchment.tinkernorth.com](https://parchment.tinkernorth.com/) is a static Astro site. The default guides target the artifacts available on Maven Central. [Next](https://parchment.tinkernorth.com/next/) previews a specific source revision and has separate install instructions. Search runs in the browser and loads its index on demand. Reading guides and following source links works with JavaScript disabled.

[Search aliases](src/data/search-aliases.json) map common terms to the corresponding pages and sections. Search indexes demos, guides, samples, shared pages, declared API members and XML attributes, grouping published, preview and shared results by relevance while preferring the current version on a tie. Try `carousel`, `GIF`, `sticky`, `overscroll`, `app:parchment_minLaneSize`, `multiBrowse` or a full signature such as `AbstractAdapterView.smoothScrollToPosition(int, ScrollCompletion)`. Each signature and field in the reference links to a collision-free anchor while existing numbered fragments still resolve via `member-aliases.json`. Use `/` or Ctrl/⌘ K to search and the arrow keys to choose a result.

## Work locally

Use Git, Node 26 with npm, Python 3.11 or newer and FFmpeg with H.264 (`libx264`) and GIF support on the PATH. Start in this directory.

```sh
npm run sources
npm ci --ignore-scripts
npm run dev
```

The first command fetches the public release tag and preview revision if they are missing. Astro reads the matching Markdown directly from Git. Development and production builds use [the artwork generator](scripts/assets.mjs) to create content-hashed responsive WebP crops and a compact homepage preview poster, losslessly compress the bundled Android TTFs to content-hashed WOFF2 fonts with base-path-safe `font-display: optional` `@font-face` rules and metric-matched local fallback faces (`size-adjust`, `ascent-override`, `descent-override`, `line-gap-override`), copy the licenses, and clean stale files in the ignored `public/assets` directory. Keep the crop widths and [responsive sizes](src/lib/artwork.mjs) in sync with the CSS. The browser selects the initial hero images directly from the HTML while deferring offscreen showcase thumbnails and full posters until the gallery approaches the viewport or is navigated to directly. Screenshots in `public/screens` come from the Android sample. Keep all screenshots free of personal data.

## Verify a change

```sh
npm run format
npm run check
node scripts/check-drift.mjs
python3 -B ../scripts/check_version_consistency.py
python3 -B -m unittest discover -s scripts -p '*_test.py' -v
python3 -B scripts/check_motion_integrity.py --check-gifs
python3 -B scripts/samples.py --check
python3 -B -m unittest discover -s tests/consumer -p '*_test.py'
./node_modules/.bin/playwright install --only-shell chromium webkit
npm run browser
npm run browser:webkit
npm run smoke
```

The output and artwork tests check links, `srcset` and font URLs, fragments, search coverage, version boundaries, canonical URLs, lossless WOFF2 font coverage (`cmap`, `name`, `maxp`), crop dimensions, the sitemap, funding accounts and the exact `<pre><code>` block inventory across every rendered guide page (`tests/guides.test.mjs`, classifying all 62 stable and 110 Next guide blocks by kind as `example`, `fragment`, `command` or `declaration`). `tests/consumer/check_test.py` and `tests/consumer/fixtures_test.py` unit-test manifest-driven consumer project generation, strict kind/language enforcement, shell syntax and pinned-revision repository path/activity checks, Java fragment template expansion, manifest generation and R8 mapping assertions. Playwright serves `dist` on loopback and tests navigation, responsive layouts, keyboard controls, search and accessibility in both color schemes; `npm run smoke` rehearses [the production smoke suite](tests/production.smoke.mjs) locally against `dist` (verifying setup installation, version switching, mobile keyboard menu return focus, selector-to-player Tab order, `#demo-depth` deep links and `Copy link`, compact phone zero-prefetch sample playback, API reference anchor navigation, and the isolated `/demos/` Motion Lab). Use `npm run preview` for manual inspection.

[Delivery tests](tests/delivery.spec.mjs) run in CI and locally across both Chromium (`npm run browser`) and WebKit (`npm run browser:webkit`), checking cold phone visits at 390 × 844 and a pixel ratio of 2.75 (`/` and `/next/` `<= 450 KB`, `/guides/adaptive/` and `/next/guides/adaptive/` `<= 350 KB`, `/guides/start/` `<= 100 KB`), desktop 1536 × 1080 zero-MP4 deferral, compact 648 × 432 phone video selection in both portrait (`390 × 844`) and landscape (`844 × 390`, `667 × 375`) vs full 810 × 540 desktop video across the homepage showcase and motion sample pages, zero unrequested MP4 downloads in quiet modes and on sample pages, rapid-switch bandwidth control (Arrow keys and mobile swipes transferring only initial and final clips plus immediate Play override), HTTP `206 Partial Content` Range seeking, warm-visit cache revalidation, opt-in GIF delivery, throttled layout stability (`CLS <= 0.01` and `< 1px` hydration geometry stability including `320 × 640` topbar collapse and sample pages), synchronous direct-link poster upgrades, and no-script imagery, native video and navigation. Recheck the artwork on a high-density display and try the gallery and sample pages with JavaScript disabled when changing media delivery.

To review a pull request without a local build, download the `documentation-preview` artifact from its documentation workflow within seven days. Extract the zip, then serve the directory containing `index.html` with a local static server that supports HTTP byte ranges. For example, from this project’s website directory run `./node_modules/.bin/vite preview --host 127.0.0.1 --outDir /absolute/path/to/extracted-preview --port 4391`. Visit [the local preview](http://127.0.0.1:4391/).

For the Android examples, set `ANDROID_HOME` to an SDK with platforms 37 and 37.1 and use JDK 21. Run both checks from `website/` after `npm run sources` and `npm ci --ignore-scripts`.

```sh
python3 -B tests/consumer/check.py
node tests/consumer/preview.mjs --verify-companions
```

The Ubuntu examples job uses `--verify-companions` to run `python3 -B scripts/verify_compose_consumer.py` in the pinned source checkout. Use Bash and Python 3.11 or later for this option. It builds the two Compose library clients, the four coroutines clients, and the Compose APK DEX-purity probe in isolated projects and removes their temporary repositories. It also runs `:showcase:assembleDebug` and verifies the showcase launcher APK with `scripts/check_showcase_apk.py` and `apkanalyzer`. No emulator is required for that check. Add `--offline` to reuse cached dependencies. The default preview check builds the guide, motion recipe and interactive lab examples.

Both checks extract Kotlin, Java, Gradle, shell and XML blocks from the rendered guide pages (using [versions.json](versions.json) and `tests/consumer/guides.mjs`) and assemble clean temporary Android apps independent of the library modules in this checkout. The first check validates all 62 stable guide blocks, all ten motion recipes, the Espresso testing snippets (`:bridge:compileDebugAndroidTestJavaWithJavac`) and the Compose wrapper release AAR (`:compose:assembleRelease`) against the published Maven Central artifacts (`stable.version`). The second stages the core and RecyclerView artifacts from the pinned `next.commit` revision in a temporary local Maven repository. It validates all 110 Next guide blocks, the ten shared motion recipes and five preview recipes, the Next grid guide’s standalone XML/Kotlin/Java activities, the exact [Java, Kotlin and XML samples](src/data/lab-snippets) shown in Next lab code panels, the Espresso testing snippets, and the Compose, Compose Native and Coroutines release AARs. Both checks compile every Java source with `-Xlint:all -Werror` and every Kotlin source with `allWarningsAsErrors = true` (adding `compileOnly(libs.androidx.annotation)` only when the target AAR still exposes `@RequiresApi` or `ViewportObservers.Source` on `AbstractAdapterView`, as in pre-hygiene `2.4.0` artifacts, and omitting it automatically for `3.0.0` and newer post-hygiene AARs), register every consumer activity in real `AndroidManifest.xml` files without synthetic keep rules to verify R8 minification (`:app:assembleRelease`, `:bridge:assembleRelease`) against Parchment’s packaged `consumer-rules.pro` and `mapping.txt`, and run non-vacuous Robolectric suites exercising adapters, async snapshots, XML inflation, fragments, bridge layouts, paired `RecyclerParallaxView`, adaptive thresholds, span lookups, sections, shelves, scrubbers, seek-by-ID, tail following and all ten motion effects. Use `--offline` only when the required artifacts are cached.

The two consumers also exercise the [viewport observer recipes](../docs/USAGE.md#independent-viewport-observers) from the working tree. The Kotlin and Java blocks must match the listener code in the staged tests. When a guide revision includes these examples, both blocks enter that track’s inventory and must match the same code.

## Update the content

- Edit the setup tutorials in `src/content`. See `src/lib/guide-catalog.mjs` for guide assembly and `src/lib/page-graph.mjs` for the mapping from pinned usage guides, Android samples and changelog sections to pages. Keep the default install path on Maven Central.
- Set the stable tag, publication date, peeled release commit, source preview commit, local development version, track labels and Maven artifact coordinates in [versions.json](versions.json) (consumed by `src/lib/paths.mjs`, `scripts/reference.py`, `scripts/check_reference.py` and `scripts/samples.py`). Run `npm run sources` to fetch both revisions and verify the release tag commit. Only advance stable after all published Maven artifacts can be consumed. Setup guides use `{{stable}}`, `{{nextRef}}`, `{{localVersion}}`, `{{group}}`, `{{core}}`, `{{bridge}}` and `{{sampleCheckoutNext}}`, rendered by the same Node module for the site and Android consumer tests.
- Run `python3 scripts/samples.py` to regenerate the sample index. Review the source links, example names and screenshots together.
- Follow the [API reference instructions](scripts/reference.md) to regenerate and verify declarations, supertypes and XML attributes from actual AARs via `python3 -B scripts/check_reference.py`. Keep the focused guide links in `src/lib/api.mjs` and the declared signatures in sync.
- Keep the three support links in `src/lib/paths.mjs` aligned with [the project funding accounts](../.github/FUNDING.yml).

## Compose browser checks

Both Chromium and WebKit exercise the [Next Compose guide](tests/website.spec.mjs) at 320 px. Keep the showcase, AndroidView host, keyboard, table, masonry and mosaic checks under the “Next Compose” prefix so the WebKit command includes them. Verify that all five Compose guide commands copy exactly, including the three lines for the showcase. Follow the staging link from Compose Native and Coroutines and check that copying the setup block preserves both Gradle commands. The consumer tests run the [mosaic plan command](https://parchment.tinkernorth.com/next/guides/compose/#check-the-sparse-mosaic-workload) from the pinned sources in a temporary directory. They check the launch counts and confirm that a second run preserves the existing plan.

Build the [gallery test APK](https://parchment.tinkernorth.com/next/guides/compose/#use-an-android-carousel-in-compose) from the revision in `versions.json`. Run the copied `CarouselHostTest` command on one connected device. Expect three passes covering dimensions, preset changes and cleanup. The keyboard exercise uses the separate native Compose renderer.

## Compose showcase launch

Use a device or disposable emulator running API 24 or later with JDK 21, Android SDK platforms 37 and 37.1, and `adb` on your path. From the root of the pinned Next revision, run the three commands in [Run the Compose Showcase](https://parchment.tinkernorth.com/next/guides/compose/#run-the-compose-showcase) to build, install, and launch `mobi.parchment.showcase/.ShowcaseActivity` across all seven offline stages (`G1–G6` plus `Custom Studio`) and the live 3-engine switcher.

## Compose keyboard capture

The [Next keyboard exercise](https://parchment.tinkernorth.com/next/guides/compose/#try-the-carousel-with-a-keyboard) uses [an unedited Android screenshot](public/screens/compose-carousel-focus.png). To repeat the capture, [build and open the development gallery](https://github.com/TinkerNorth/parchment/tree/6a792f596283dc1a5b2007c2e53f4fd4ed3bd5b1/examples/compose#run-the-gallery) on an Android 15 emulator at 904 × 1400 px, 420 dpi, normal text size and left-to-right layout. The strip spans 840 px (320 dp).

Choose **Masked carousel** and **Compose**. Tab to **5 prints**, press D-pad Center, then Tab once and Right four times. Verify that Print 05 has the white focus outline and that Print 04 remains partially visible. Run `adb exec-out screencap -p > public/screens/compose-carousel-focus.png` from the website directory with only this emulator connected. Inspect the entire image for personal data before updating the digest in `tests/guides.test.mjs`. The status bar clock can change between captures. Press Left four times and check that Print 01 regains focus.

## Compose masonry capture

The [Next masonry exercise](https://parchment.tinkernorth.com/next/guides/compose/#compare-masonry-after-scrolling) shows [the unedited Compose screen](public/screens/compose-masonry.png). Install the [gallery test APK at the captured revision](https://github.com/TinkerNorth/parchment/tree/79f0a41940554cae016d3709c6bf4fb9b4e31295/examples/compose#run-the-gallery) on one disposable Pixel 7 emulator running API 35. Use English, left-to-right layout, 420 dpi and default text size. The script checks for the original 1080 × 2400 px display, sets 904 × 1400 px for the captures and resets the size on exit. Run this script in Bash on the host to [open both renderers](https://github.com/TinkerNorth/parchment/tree/79f0a41940554cae016d3709c6bf4fb9b4e31295/examples/compose#open-the-masonry-comparison) from the top of the album.

```sh
(
    set -eu
    test "$(adb shell wm size | tr -d '\r')" = "Physical size: 1080x2400"
    trap 'adb shell wm size reset' EXIT
    adb shell wm size 904x1400
    folder=$(mktemp -d)
    printf 'Private captures in %s\n' "$folder"
    for renderer in views compose; do
        adb shell am start -S -W -n mobi.parchment.compose.test/mobi.parchment.compose.GalleryActivity \
            --es scene "masonry-$renderer" > "$folder/$renderer.txt"
        grep -Fx 'Status: ok' "$folder/$renderer.txt"
        grep -Fx 'LaunchState: COLD' "$folder/$renderer.txt"
        adb exec-out uiautomator dump /dev/tty > "$folder/$renderer.dump"
        adb exec-out screencap -p > "$folder/$renderer.png"
    done
)
```

Inspect both full images for personal data. Check **Masonry grid**, the selected renderer and the unchecked **5 prints** box. Each 420 px column shows the same artwork in both renderers. Teal **Print 01** starts on the left. Rust **Print 02** sits above purple **Print 03** on the right. The bottom edge crops the next two prints.

Run the [three scrolling checks](https://github.com/TinkerNorth/parchment/tree/79f0a41940554cae016d3709c6bf4fb9b4e31295/examples/compose#compare-scrolled-masonry) and the [justified rows comparison](https://github.com/TinkerNorth/parchment/tree/79f0a41940554cae016d3709c6bf4fb9b4e31295/examples/compose#scroll-justified-rows). Keep the launch replies and UI dumps private. Copy the unedited `compose.png` to `public/screens/compose-masonry.png`. Update its revision here and SHA-256 in `tests/guides.test.mjs`. Verify the dimensions and alternative text in both browsers.

## Motion gallery

The [homepage gallery](https://parchment.tinkernorth.com/#motion), sample pages, and [capture specification](capture/manifest.json) share the catalog in [demos.json](src/data/demos.json). A separate rendering app recorded the first ten demos with the bundled coastal illustrations. The [3.1.0 sample gallery](https://github.com/TinkerNorth/parchment/tree/3.1.0/sample) provides the corresponding published examples. Its source alone cannot reproduce that app. They illustrate behavior on Android 15 (API 35) and display a subtle capture note distinguishing deterministic layout walks / reverse loops from released touch gesture recordings. Crops, cards and labels are staged for a landscape viewport. The circular example uses six prints to make the wrap easy to see.

1. Record every clip’s scene, device geometry, crop, scroll stops or touch swipe script, hold parameters, poster timestamp, expected duration range, and approved SHA-256 digests in [capture/manifest.json](capture/manifest.json). Use [capture/encode.py](capture/encode.py) (`--dry-run`, `--clip <id>`, `--capture`) to plan a capture, record a supported scene or encode existing frames. Keep raw frames and temporary recordings outside Git. See [capture/README.md](capture/README.md) for the requirements of each capture method.
2. Keep a silent H.264 MP4 at 810 × 540, 30 fps, with the `moov` index before `mdat` (`+faststart`) for streaming. Save a representative 810 × 540 WebP poster and a 180 × 120 thumbnail in `public/motion` using the same base name and `-thumb` suffix.
3. Add the clip’s ID, benefit, sample and guide to `src/data/demos.json` in manifest order. The gallery reads `captureKind` and `captureLabel` from `capture/manifest.json`. Mark unreleased behavior with `"preview": true`. Check both documentation tracks. Link directly to a clip with `/#demo-<id>` or `/next/#demo-<id>`. Selecting a demo updates the URL hash and version switcher without adding history entries. Copy link shares the canonical clip URL (preserving the selected version and stripping query parameters), announces status updates, and falls back to a pre-selected readonly field when clipboard access is unavailable. Individual static `/samples/<sample>/` and `/next/samples/<sample>/` routes provide crawler-readable per-demo Open Graph cards (`810 × 540` poster and demo-specific metadata), while `#demo-<id>` deep-links directly into the interactive homepage gallery. General documentation pages share the composed `1200 × 630` landscape card in `public/social-card.png` (regenerated offline via `node scripts/social-card.mjs`).

    The player pauses off screen, in background tabs, and when covered by search, the mobile menu or the version switcher. With reduced motion or data saving, each new clip waits for an explicit play request. A manual pause takes precedence until the reader plays a demo again, and both the selected demo and manual pause state survive returning from guides via browser Back/Forward as well as switching between `/` and `/next/`. On portrait and landscape phones (`(max-width: 480px), (max-height: 480px)`), the homepage showcase and sample pages with video select compact 648 × 432 H.264 encodes instead of the full 810 × 540 desktop files. Sample pages defer MP4 downloads completely until explicit user activation (0 unrequested MP4 bytes on load) while preserving `<source media="not (scripting: enabled)">` native playback when JavaScript is disabled.

4. Development and production builds run [the GIF encoder](scripts/motion.mjs) and [the compact phone video encoder](scripts/compact.mjs). The downloadable GIFs in `public/gifs`, content-hashed 648 × 432 `+faststart` phone MP4s in `public/compact`, clip durations and FFmpeg build-signature metadata in `.astro/motion.json`, and compact manifest in `.astro/compact.json` are generated locally and in CI, with stale orphan files pruned automatically. Both encoder caches key on the script digest, input digest, and installed `ffmpeg -version` digest (with `motion.mjs` also pinning the structured FFmpeg build signature into `.astro/motion.json`) so FFmpeg upgrades invalidate cached GIFs and compact MP4s cleanly across macOS and Linux. Individual GIF downloads remain strictly opt-in (0 GIF requests during normal browsing) with visible sizes on both the showcase and sample pages. Commit only the 810 × 540 MP4, poster, thumbnail, and manifest metadata. Run `python3 -B scripts/check_motion_integrity.py --check-gifs` (also enforced in CI) to verify complete decode, resolution, zero audio, `+faststart`, frame cadence, duration, blank frames, loop seams, poster/thumbnail fidelity, and GIF structure. To create an optional single ZIP archive of generated GIFs on demand outside Git, run `python3 -B capture/encode.py --bundle-gifs /tmp/parchment-motion-gifs.zip`. Run the checks above and test a real download. The Playwright server supports HTTP byte ranges (`206 Partial Content`) so dragging the playhead exercises seeking.

## Interactive motion lab

The homepage keeps its curated ten-demo showcase lightweight. Side-by-side interactive comparisons live on dedicated routes (`/demos/` for stable and `/next/demos/` for Next) with isolated CSS and JavaScript (`src/styles/demos.css` and `src/scripts/demos.js`) so zero lab assets load on `/` or `/next/`. The browser models illustrate the controls below. Use the linked guides, Android samples and Android 15 recordings to check how each feature behaves on a device.

- **Snap vs Paging** applies the same input to two strips. The 0.35-card swipe and 2.6-card fling are browser examples. Android fling distance depends on velocity and friction.
- **Parallax On vs Off** compares a 0.55× backdrop with a fixed or 1:1 backdrop in the browser. Android’s `ParallaxView` uses paired scene geometry. Disabling motion holds each scene still until the next handoff.
- **Synchronized Plane & Card Scrubber** shows continuous `STRIP` travel and the midpoint handoff between successive scenes in `ONE_SCENE` mode.
- **Adaptive Reflow** crossing the exact `415 dp` (2 lanes) ↔ `416 dp` (3 lanes) boundary with live anchor coordinates
- Matched **Masonry vs Justified** photo gallery layout comparison
- **Reorder, Swipe-to-Dismiss & Undo** restoring dismissed items to their exact original index with live announcements
- **Independent Nested Shelves** (`ShelfStateStore`) retaining horizontal offsets across outer-feed virtualization and row recycling
- **Chapter Scrubber & Stable-ID Jump** (`SectionScrubber` + `smoothScrollToItemId`) following stable IDs across chapter mutations
- **Opt-in Gesture & Metric Overlays** (`#overlay-toggle`, default off) so clean presentation and unmodified Android footage downloads remain uncluttered
- **Android Edge Stretch, Fling Friction & Spring Evaluation** explains Parchment’s spline flings, `setFlingFriction` and the critically damped spring used as a fallback for reading-line snaps. Android’s `EdgeEffect` provides stretch on API 31+ and glow on API 21–30.

### Next-track interactive labs and tutorials

On `/next/demos/`, [NextMotionLabs.astro](src/components/NextMotionLabs.astro) mounts the Next-only interactive labs behind isolated assets ([demos-next.css](src/styles/demos-next.css) and [demos-next.js](src/scripts/demos-next.js)) backed by pure-ESM math modules ([spatial-math.mjs](src/lib/spatial-math.mjs), [carousel-math.mjs](src/lib/carousel-math.mjs), and [modern-lab.mjs](src/lib/modern-lab.mjs)) and synchronized Views/Compose code tabs ([TwinCodeTabs.astro](src/components/TwinCodeTabs.astro)) — keeping stable `/demos/` and both homepages free of Next lab bundles.

- **Spatial 3D Stage & Swipe Card Deck** (`#lab-spatial-3d`): all six GPU-composited 3D presets (`CoverFlow 3D`, `Cylindrical Wheel`, `3D Cube`, `Book Flip`, `Accordion Fold`, `Helix Depth`) with `SRC_ATOP` clipping comparison plus interactive 2D swipe card deck, in-card pin buttons, and undo.
- **Material 3 Carousel Lab** (`#lab-m3-carousel`): all five Material 3 presets (`Hero`, `Multi-Browse`, `Centered Hero`, `Uncontained`, `Full Screen`), vertical/circular modes, 100-item scale, mask parallax, four live canvas indicators, and auto-play.
- **Modern Interactions & Layouts Lab** (`#lab-modern-interactions`): pinch-to-zoom column morphing (`#lab-pinch-zoom`), 2D drag lasso (`#lab-drag-lasso`), foldable hinge splits (`#lab-foldable-hinge`), zero-jump prepend anchoring (`#lab-prepend-anchor`), collapsing chrome (`#lab-collapsing-chrome`), 1M-row `O(log K)` jumps (`#lab-million-rows`), 3-layer depth parallax (`#lab-depth-parallax`), and the twin showcases overview (`#twin-showcase-apps`).
- **Next-track hands-on tutorials:** Step-by-step Views + Compose Native guides in [spatial-3d.md](src/content/next/spatial-3d.md), [card-deck.md](src/content/next/card-deck.md), [m3-carousel.md](src/content/next/m3-carousel.md), [android-tv.md](src/content/next/android-tv.md), and [compose-native-start.md](src/content/next/compose-native-start.md), cross-linked to their corresponding labs, API types, and sample routes.

## Deploy

[The documentation workflow](../.github/workflows/website.yml) tests pull requests across site build/Playwright checks (including a local `npm run smoke` rehearsal), Android consumer examples, and AAR-derived API/XML reference verification (`check_reference.py`). Only a successful run of all three jobs on `main` can publish the static artifact to the `github-pages` environment. The deploy job alone gets the Pages and identity token permissions. Immediately after `deploy` succeeds on `main`, the `smoke` job runs `npm run smoke` with `PUBLISHED=1` against the live site, polling `/revision.txt` until the newly deployed commit SHA is served and verifying the live setup paths, keyboard menu and showcase navigation, `#demo-depth` + `Copy link` + byte-range delivery, compact phone zero-prefetch sample playback, API reference anchors, and isolated `/demos/` Motion Lab. The workflow can also be run manually on `main`.

GitHub Pages holds the custom domain setting. Public DNS maps `parchment.tinkernorth.com` to `tinkernorth.github.io`. Leave HTTPS enforcement enabled. Check the homepage, both setup paths, the version switch and the support links after deployment. To roll back, revert the site changes through a pull request and let the same checks publish the previous site. This workflow does not publish Android artifacts or create release tags.
