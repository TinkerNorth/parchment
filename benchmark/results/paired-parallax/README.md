# Paired adapter release measurements

The four configurations use the same 1,200 foreground records, 64 × 128 px text cards, 480 px viewport, adapter cache and input driver. A 32 px panel exposes the separate 96 × 128 px background cards. The static, strip and isolated configurations use the same background adapter and the same two-plane host. The static configuration maps the entire foreground to the first background, with a single start landmark. The static arm still runs the projector on every committed pose. Comparing it with a moving arm measures the added motion and placement work inside the same host. All four configurations use exact fixed-extent metadata.

On the reviewed library, sixteen distant selections cost the same 100 foreground binds in every arm. The strip bound six background rows per jump. The isolated arm reused its two alternating rows. The host-GPU steady control recorded 0.23 ms P95 layout plus draw for the strip. Total duration was sensitive to renderer and shared host load, and the software-rendered foreground-only runs frequently missed deadlines. The input probe separately joins events to virtual compositor timestamps.

Each timing trial starts a fresh process, warms the foreground with a short forward and backward scroll, and resets per-plane operation counters. In the full matrices, one run of each arm also warms the workload before the four measured blocks. Launch order rotates across the four arms. The driver checks foreground rectangles, reversal, distance and destination. An independent calculation checks the first painted background's ordinal and leading coordinate. The full timing matrices use a single candidate APK on both displays. Its SHA-256 is recorded in each raw row.

## Foreground and background work

Each steady workload travels 384 px in 48 eight-pixel steps. A reversal travels 192 px each way. A jump workload makes 16 immediate selections alternating between foreground ordinals 900 and 60, covering 864,000 px including the initial jump.

| Configuration | First-layout foreground / background binds | Steady foreground / background binds | Reverse foreground / background binds | 16 jumps foreground / background binds | Background rows attached after jumps |
| --- | ---: | ---: | ---: | ---: | ---: |
| Foreground alone | 9 / 0 | 4 / 0 | 2 / 0 | 100 / 0 | 0 |
| Static background | 9 / 5 | 4 / 0 | 2 / 0 | 100 / 0 | 5 |
| Paired strip | 9 / 6 | 4 / 5 | 2 / 4 | 100 / 96 | 6 |
| One scene | 9 / 1 | 4 / 5 | 2 / 4 | 100 / 2 | 1 |

The strip bound six destination cells per deep jump. The one-scene arm reused the two alternating backgrounds after binding them. The raw samples include creates, measures, layouts and extent-provider reads separately for each plane. First-layout reads include index initialization. The fixed-extent provider supplies one scalar. The variable-extent prefix index has a different cold cost and its existing experiment records the per-row reads. [Variable-row index measurements](../../README.md#variable-row-pixel-jumps)

The panel also sets the geometric exposure of the additional paint. A filled strip covers 480 × 128 px of the stage, of which the foreground covers 480 × 96 px. At most one 96 × 128 px card paints in the isolated arm, with 96 × 96 px behind the foreground. These areas describe layout overlap. Actual fragment writes depend on renderer occlusion, blending and the surfaces involved.

## Frame and memory results

Each timing entry is the median of individual trial percentiles. The deadline column sums Android's missed-deadline counts and valid reports. Only blocks with four complete, geometry-matched arms contribute timing. All samples, including warmups and any missing reports, remain in the JSON Lines. PSS is the whole app process's proportional set size after the timed workload. Layout + draw measures those two FrameMetrics stages. Synchronous scroll callbacks can resolve geometry before those stages. GPU_DURATION includes the virtual renderer's work. TOTAL_DURATION also includes scheduling and queued work.

### API 35 at 60 Hz

The 1080 × 2400 px ARM64 emulator used SwiftShader software rendering and advertised and reported 60.000004 Hz. All 48 measured trials supplied complete timing, with 1,758 valid frame reports. [60 Hz raw samples](api35-60hz.jsonl)

| Workload | Arm | Matched runs | Total P95 / P99 ms | Layout + draw P95 ms | GPU P95 ms | Missed deadlines | Process PSS MiB |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| steady | foreground | 4 | 172.7 / 183.7 | 0.30 | 60.8 | 97/189 | 18.7 |
| steady | static | 4 | 221.9 / 276.1 | 0.23 | 74.8 | 104/185 | 19.1 |
| steady | strip | 4 | 284.3 / 339.5 | 0.41 | 88.8 | 167/186 | 19.3 |
| steady | isolated | 4 | 215.0 / 246.5 | 0.40 | 75.7 | 145/186 | 19.0 |
| reverse | foreground | 4 | 141.1 / 165.9 | 0.22 | 56.0 | 151/191 | 18.8 |
| reverse | static | 4 | 166.8 / 188.0 | 0.21 | 59.4 | 152/190 | 19.1 |
| reverse | strip | 4 | 206.9 / 231.6 | 0.21 | 68.2 | 156/190 | 19.2 |
| reverse | isolated | 4 | 184.6 / 214.8 | 0.21 | 58.2 | 145/189 | 19.0 |
| jump | foreground | 4 | 130.9 / 130.9 | 1.58 | 81.4 | 61/63 | 19.1 |
| jump | static | 4 | 105.4 / 105.4 | 3.02 | 58.1 | 62/62 | 19.3 |
| jump | strip | 4 | 150.4 / 150.4 | 5.28 | 57.0 | 63/63 | 20.1 |
| jump | isolated | 4 | 88.2 / 88.2 | 1.26 | 57.0 | 63/64 | 19.2 |

### API 37 at 120 Hz

The 1080 × 2424 px ARM64 virtual display booted with a 120 Hz vsync. Android exposed a 120.00001 Hz display mode, and the activity reported 120.000008 Hz during the trials. Each configuration uses the same physical-pixel stage dimensions as the 60 Hz run. [120 Hz raw samples](api37-120hz.jsonl)

| Workload | Arm | Matched runs | Total P95 / P99 ms | Layout + draw P95 ms | GPU P95 ms | Missed deadlines | Process PSS MiB |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| steady | foreground | 4 | 200.1 / 239.9 | 0.11 | 74.9 | 164/188 | 26.5 |
| steady | static | 4 | 237.9 / 298.5 | 0.17 | 107.8 | 166/191 | 26.8 |
| steady | strip | 4 | 267.4 / 308.7 | 0.18 | 118.9 | 169/192 | 26.9 |
| steady | isolated | 4 | 259.5 / 306.7 | 0.85 | 105.9 | 161/190 | 26.7 |
| reverse | foreground | 3 | 234.6 / 275.2 | 0.40 | 110.1 | 121/143 | 26.4 |
| reverse | static | 3 | 124.8 / 262.1 | 0.24 | 60.5 | 107/142 | 26.5 |
| reverse | strip | 3 | 143.3 / 191.2 | 0.43 | 49.9 | 94/144 | 26.6 |
| reverse | isolated | 3 | 159.8 / 200.8 | 0.12 | 69.7 | 107/141 | 26.5 |
| jump | foreground | 4 | 118.3 / 118.3 | 2.85 | 85.1 | 51/64 | 26.2 |
| jump | static | 4 | 148.5 / 148.5 | 2.87 | 66.4 | 56/63 | 26.6 |
| jump | strip | 4 | 91.8 / 91.8 | 2.90 | 61.1 | 58/63 | 27.1 |
| jump | isolated | 4 | 83.1 / 83.1 | 10.71 | 44.3 | 58/63 | 26.6 |

One measured reversal trial dropped a frame report, excluding its four-arm block from the timing summary. All 48 measured trials passed the geometry checks. The 1080 px trials used a shared host whose one-minute load varied from 22.8 to 37.8 in the 60 Hz matrix and from 38.7 to 73.7 in the 120 Hz matrix. Software rendering and scheduling contributed substantial delay even in the foreground-only arm. The configured display rate describes vsync delivery, while the deadlines column measures how often this workload finished in time.

### Smaller 120 Hz framebuffer

The same API 37 virtual device and release APK repeated the steady workload with a 600 × 1000 logical display. The stage kept its 480 px width and identical card geometry. All sixteen measured trials produced complete timing. Median virtual-GPU and total P95 durations fell for each arm. The recorded one-minute host load also fell to 33.7–38.3. Substantial delays persisted in the foreground-only control, which missed 157 of 191 deadlines. [Smaller-display raw samples](api37-small-steady.jsonl)

| Workload | Arm | Matched runs | Total P95 / P99 ms | Layout + draw P95 ms | GPU P95 ms | Missed deadlines | Process PSS MiB |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| steady | foreground | 4 | 172.6 / 188.1 | 0.39 | 69.9 | 157/191 | 25.9 |
| steady | static | 4 | 141.0 / 156.9 | 0.13 | 59.7 | 141/191 | 26.2 |
| steady | strip | 4 | 146.3 / 171.0 | 0.14 | 59.9 | 126/192 | 26.4 |
| steady | isolated | 4 | 181.1 / 216.1 | 0.30 | 70.1 | 137/192 | 26.3 |

### Final reviewed library on the host GPU

With library commit `cc2880f4e7ff485c490ec2035714fd80cb82552e`, the release APK SHA-256 was `eb41f8043431ce960bdcd946c79a570f4849058484a97f802f727624dd317ca5`. The API 37 emulator kept its native 1080 × 2424 px display, selected 60 Hz and used the Apple M1 Max through the emulator's OpenGL ES Translator. All four arms completed one warmup and two measured trials for steady travel and deep jumps. All sixteen measured trials reproduced the foreground and background bind counts above and supplied complete timing. Two timing samples per arm characterize this run. They provide limited precision for comparing small differences between arms. [Final library release controls](api37-head-host-60hz.jsonl)

| Workload | Arm | Matched runs | Total P95 / P99 ms | Layout + draw P95 ms | GPU P95 ms | Missed deadlines | Process PSS MiB |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| steady | foreground | 2 | 60.8 / 70.6 | 0.24 | 36.0 | 14/95 | 24.7 |
| steady | static | 2 | 43.6 / 60.6 | 0.19 | 31.4 | 8/95 | 25.2 |
| steady | strip | 2 | 49.2 / 56.3 | 0.23 | 29.6 | 9/94 | 25.1 |
| steady | isolated | 2 | 41.5 / 47.4 | 0.13 | 31.0 | 7/96 | 25.1 |
| jump | foreground | 2 | 50.1 / 50.1 | 3.60 | 32.1 | 29/32 | 24.9 |
| jump | static | 2 | 53.6 / 53.6 | 0.82 | 41.2 | 30/31 | 25.4 |
| jump | strip | 2 | 31.5 / 31.5 | 1.31 | 26.7 | 31/32 | 26.1 |
| jump | isolated | 2 | 36.4 / 36.4 | 0.76 | 23.7 | 32/32 | 25.3 |

The earlier full matrices and smaller-framebuffer control all used the identical development APK `2da337239c4c930e02c746f5ea5079fbdb3a12bae40a28ec7abe13de477a7a76`. They preceded the final binding-generation ownership change. The 120 Hz input capture added input forwarding and cache instrumentation in APK `1bdadec8f25a18b41ee808218d38220d3f8867063860abd80ab5aa7e71404ed9`.

## Independent input, stationary holds and retention

The instrumentation producer injected 17 changing MOVEs at 47 ms intervals, followed by six stationary MOVEs and release. These trials record delivered input, geometry at draw, FrameMetrics window tokens and Perfetto SurfaceFlinger display-frame ends. For a final-event measurement the replay requires the settled foreground offset to appear after the last changing input dispatch and before pointer-up. The reported endpoint latency belongs to the virtual compositor. Physical touch hardware and panel scanout require separate measurement.

### 120 Hz virtual presentation

On the 600 × 1000 software-rendered control, all four arms exposed the final settled offset in a resolved display frame. Some intermediate window tokens lacked an attributable display-frame end, so none of the four complete per-MOVE latency sequences qualified. The table reports the independently verifiable endpoint for each arm. A stationary hold produced zero application draws in all four trials. [120 Hz replayable input records](api37-input-120hz.jsonl)

| Arm | Changing MOVEs delivered / requested | Final event to presentation | Final dispatch to presentation | App draws during stationary hold |
| --- | ---: | ---: | ---: | ---: |
| foreground | 13/17 | 106.1 ms | 64.2 ms | 0 |
| static | 13/17 | 136.5 ms | 111.4 ms | 0 |
| strip | 17/17 | 80.8 ms | 73.8 ms | 0 |
| isolated | 12/17 | 97.7 ms | 85.0 ms | 0 |

Each arm finished that gesture with nine attached foreground rows and one detached row bound in its foreground cache. The static, strip and isolated backgrounds had respectively five, six and one attached rows, with zero, one and two more rows in their bound caches. Both recyclers reported zero typed scrap at this endpoint.

### 60 Hz virtual presentation

The reviewed library ran this trace on the 1080 × 2424 host-GPU emulator. Its foreground endpoint had a resolved display-frame end at 47 ms spacing. The other three traces each lacked a compositor timestamp or window frame for that final offset. All four held stationary without another application draw. [60 Hz replayable input records](api37-input-host-60hz.jsonl)

| Arm | Changing MOVEs delivered / requested | Final event to presentation | Final dispatch to presentation | App draws during stationary hold |
| --- | ---: | ---: | ---: | ---: |
| foreground | 16/17 | 35.6 ms | 19.3 ms | 0 |
| static | 16/17 | Unresolved | Unresolved | 0 |
| strip | 17/17 | Unresolved | Unresolved | 0 |
| isolated | 17/17 | Unresolved | Unresolved | 0 |

A second 60 Hz pass separated the changing MOVEs by 120 ms. All four arms received all 17 events and produced zero application draws during their stationary holds. The final draw timestamps lacked exact window-frame matches in all four traces. Those endpoints remain unresolved. The frame-duration tables and these end-to-end input measurements use separate clocks and attribution criteria. [Wider-spacing 60 Hz replay records](api37-input-host-60hz-spaced.jsonl)

## Projection allocations

A warmed ARM64 HotSpot 25.0.4 thread performed two million resolutions with 4,096 scenes. The ordinal and stable-key runs each allocated **0 bytes** and produced the same checksum, 381432184312. The measured loops consumed 74,179,000 ns and 98,121,000 ns of host thread CPU time, or 37 ns and 49 ns per resolution respectively. The probe uses a real projector and constant-time test planes. It includes lookup of the warmed key map. Adapter binding, Android drawing and construction of a changed key map occur outside this measurement. [Allocation probe source](ProjectionAllocations.java)

```sh
./gradlew :library:assembleRelease
classes=$(mktemp -d)
unzip -p library/build/outputs/aar/library-release.aar classes.jar > "$classes/library.jar"
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
annotation=$(sed -n 's/^androidxAnnotation = "\([^"]*\)"$/\1/p' gradle/libs.versions.toml)
annotations=$(find "$cache/androidx.annotation/annotation-jvm/$annotation" -name "annotation-jvm-$annotation.jar" -print -quit)
kotlin=$(sed -n 's/^kotlin = "\([^"]*\)"$/\1/p' gradle/libs.versions.toml)
stdlib=$(find "$cache/org.jetbrains.kotlin/kotlin-stdlib/$kotlin" -name "kotlin-stdlib-$kotlin.jar" -print -quit)
javac -Xlint:all -Werror -cp "$classes/library.jar:$annotations:$stdlib" -d "$classes" benchmark/results/paired-parallax/ProjectionAllocations.java &&
java -cp "$classes:$classes/library.jar" mobi.parchment.widget.adapterview.ProjectionAllocations
```

## Pixel 8 sample gallery

The USB debug build ran on a physical Pixel 8 at 1080 × 2400, 420 dpi and 120 Hz with the animator duration scale at 1. On the previous build (`a034923`), the Headland passage print stayed stationary while the foreground moved through Spruce Reach. A separate timing run of four slow drags recorded zero missed frames.

| Headland passage | Previous build | Updated strip |
| --- | --- | --- |
| A steady 135 px finger movement beyond touch slop | Five consecutive steps through Spruce Reach left the print stationary while the caption moved | The print moved 101–102 px per full step in both directions |

To reproduce the motion check, start at Signal Point, drag horizontally in 135 px increments and match the textured region in successive screenshots. Check the caption or its bounds for foreground movement. Exclude the initial touch slop when comparing the 3:4 distance ratio. The sample’s `AtlasStripMotionTest` separately measures attached children in both planes to the finite endpoints and back in portrait and landscape. [Per-step Pixel measurements](pixel8-headland-motion.csv)

Each timing run used four 700 ms drags or four 75 ms flings, including reversals. Android’s `gfxinfo` counters were reset before each run. Two runs per gesture and walk produced the following counts. The on-demand matrix used the resource-ID version of the gradient. The delivered build supplies the same gradient as a framework drawable. [Per-run frame counts](pixel8-gallery-frames.csv)

| Walk | Previous missed / rendered | On-demand missed / rendered |
| --- | ---: | ---: |
| Headland passage | 2 / 1,544 | 3 / 1,799 |
| Collector’s notes | 1 / 1,215 | 3 / 1,181 |
| Contact sheets | 5 / 1,504 | 4 / 1,533 |
| Tide pool descent | 0 / 1,131 | 0 / 1,150 |

The overall deadline rates were 0.15% and 0.18%. The reproducible improvement was the removal of the visual pause. A separate first-fling trace exposed 3.39 ms and 6.24 ms spent inflating a new text caption about 0.2 seconds after release. Preparing up to two captions during separate idle opportunities eliminated caption inflation from both repeated drags and flings.

In the delivered APK, six cold-process flings produced eight Glide worker decode slices, the longest lasting 17.64 ms. The same six flings with a warm memory cache produced zero artwork decode slices. On an API 35 emulator, a loopback server delivered the WebPs one byte at a time while the foreground moved from Signal Point into Fog Arch. The gradient filled the tile, then the print appeared without a change in foreground bounds after the remaining bytes arrived. With normal delivery and empty disk and memory caches, the sample fetched all six images. Repeating the route after a process restart rendered identical opening pixels with zero additional HTTP requests.

## Reproduce

Build the candidate benchmark and run each command against one explicitly selected Android virtual device. Leave the global animator duration scale above zero. The runner checks this setting because reduced motion deliberately switches the strip to isolated cuts. Use the final library with `--workload steady --workload jump --repetitions 2` for the host-GPU controls. To reproduce the smaller-framebuffer experiment, use `adb -s "$SERIAL" shell wm size 600x1000` on the disposable emulator and select `--workload steady`. Use a fresh output file for each capture. The two timing matrices used the same APK and SwiftShader, with separate API 35 and API 37 system images. OS version, graphics scheduling and concurrent host load affect total frame duration. Compare configurations within a matrix.

```sh
./gradlew --offline :benchmark:assembleRelease
SERIAL=emulator-5582
apk=benchmark/build/outputs/apk/release/benchmark-release.apk
python3 scripts/paired_parallax_benchmark.py --serial "$SERIAL" --apk "$apk" --output timing.jsonl
python3 benchmark/results/paired-parallax/summary.py timing.jsonl
python3 scripts/paired_parallax_benchmark.py --serial "$SERIAL" --apk "$apk" \
    --input --input-gap 47 --repetitions 1 --output input.jsonl
```

The emulator accepts `-vsync-rate 120` at startup. For the 120 Hz run, Android's minimum and peak refresh-rate settings were both 120. The raw files include both the Android display mode and the rate the activity observed. The input probe needs API 36 or later and the Perfetto classes distributed with Android Studio. [Frame timing and compositor attribution](../../phase-trace/README.md)
