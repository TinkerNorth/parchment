# Contributing to Parchment

Start with [local setup](#getting-set-up) and [the checks](#running-the-checks).
For a candidate build, follow the [release rehearsal](#preparing-a-release).

## Code of conduct

This project follows the [Contributor Covenant](CODE_OF_CONDUCT.md).
By participating, you agree to uphold it. Report unacceptable behavior
to `security@tinkernorth.com`.

## Getting set up

Run commands from the repository root. For the full Android host checks, install
the following tools.

- Git, Bash and HotSpot JDK 21. Set `JAVA_HOME` and put its `bin` first on
  `PATH` for the JVM allocation benchmark, release and upgrade checks. The
  wrapper can start on JDK 17. Both builds select a JDK 21 daemon and target
  Java 17 for library bytecode. Use Android Studio with the AGP version in
  [the shared catalog](gradle/libs.versions.toml) if you prefer an IDE.
- Android SDK platforms **37** and **37.1** (Compose uses minor API level 1),
  Build Tools including `d8`, Platform Tools including `adb`, and the latest
  Command-line Tools including `apkanalyzer`. Set `ANDROID_HOME` to the SDK.
- The Android NDK and CMake **3.22.1+**. The host gate assembles `:adpf` and
  builds `libparchment_adpf.so` for four ABIs. To select a side-by-side NDK,
  pass `-PparchmentNdkVersion=<revision>` to Gradle. Otherwise
  [ADPF](adpf/build.gradle.kts) reads the first nonblank value of
  `ANDROID_NDK_LATEST_HOME` and `ANDROID_NDK_HOME`. Use an absolute NDK
  path with a valid `Pkg.Revision` in `source.properties`.
- Python 3.11+ with PyYAML, `gitleaks` and `osv-scanner`. Use the versions
  pinned in [the security workflow](.github/workflows/_security.yml).
  The [mosaic clock tests](checks/mosaic-trial/README.md#rebuild-the-optional-clock-sampler)
  also need a C17 compiler named `cc`, POSIX headers and a 64-bit `time_t`.
  Building the optional Android sampler uses the NDK.

Open the repository root for the Java libraries, sample, benchmark and BOM.
Open **`examples/compose` separately** for the gallery, Showcase and three
Kotlin libraries. Its [settings](examples/compose/settings.gradle.kts) include
the root build and substitute the checkout's core and RecyclerView bridge.
Both builds use the root wrapper, version catalog and Foojay resolver.
Each has its own `gradle.properties`. Only the root enables the configuration
cache by default.
Allow network access for the first toolchain and dependency downloads.

```bash
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
python3 -c 'import tomllib, yaml'
./gradlew help
./gradlew -p examples/compose help
scripts/setup-hooks.sh
```

The last command points Git at the in-tree hooks. The pre-commit hook checks
the SPDX header on staged Java and Kotlin files. If `google-java-format` is
installed, the hook checks its version against the catalog, runs
`google-java-format --aosp -i` and re-stages each affected Java file in full.
Keep that in mind if you stage only part of a file.

For site work, follow the [website setup](website/README.md#work-locally).

The [original Eclipse tutorial](docs/history/eclipse.md) covers the 2014 layout.

## License headers

Start every Java and Kotlin (`.kt`) source file with the project license
header, including consumer fixtures and website examples.

```
// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
```

Use `config/spotless/license-header.java` as the template.
`./gradlew spotlessApply` adds it to Java sources. For Kotlin, Spotless
checks the header without rewriting copyright or license notices.
Preserve existing notices and keep all contributed code under Apache-2.0.

## Style

### Java

- google-java-format in AOSP mode (4-space indent, 100 columns). Spotless is
  authoritative: `./gradlew spotlessApply` to fix, `spotlessCheck` to verify.
- `javac` runs with `-Xlint:all -Werror`, and `javadoc` runs with
  `-Xdoclint:all -Werror`. Fix the warning rather than suppressing it; when a
  suppression is the honest answer (an unchecked cast the type system cannot
  express), scope it to the smallest element and say why in a comment.
- Android Lint runs with `warningsAsErrors` and no baseline. A lint issue
  that is genuinely inapplicable is silenced in the module's `lint.xml` with
  a comment explaining what makes it inapplicable.
- The library has no runtime dependencies and must stay that way.
  `androidx.annotation` is `compileOnly`.
- Prefer a test to a comment. Behaviour that needs explaining gets a test
  named for the behaviour; a comment is the last resort for a constraint
  that cannot be tested (a platform quirk, a build-tool limitation), states
  why in one or two lines, and never narrates what the next line does.
- Check all published Maven modules before changing an API. Supported contracts include
  the native views and XML attributes, adapters, layout and section definitions,
  listeners, gesture and accessibility callbacks, saved state, parallax configuration
  and the optional [RecyclerView bridge](recyclerview/README.md). Review the
  [reference policy](website/scripts/reference.md) and [adapter guide](docs/ADAPTER_UPDATES.md).
  Some engine classes have public visibility for historical reasons. Check published
  consumers and subclass hooks before removing or narrowing a declaration.

### Kotlin in the standalone Android build

The standalone build includes the Compose gallery, the Showcase app, and the
source-staged [Native Compose](compose-native/README.md) (`:parchment-compose-native`),
[Compose](compose/README.md) (`:parchment-compose`), and
[viewport Flow](coroutines/README.md) (`:parchment-coroutines`) libraries. All
three libraries use explicit Kotlin API mode (`-Xexplicit-api=strict`). Document
public declarations, including type parameters, parameters or constructor
properties, and non-`Unit` return values.

Keep the Kotlin compiler and Compose plugin at `2.4.21` while evaluating
upgrades. Kotlin `2.5.0` reports false-positive `CAN_BE_VAL` warnings in
`init` blocks under extra warnings (KT-90674). Warnings fail this build.
The sample's `kotlinBom = "2.5.0"` aligns dependencies independently.
[Coroutines](coroutines/build.gradle.kts) currently sets Kotlin language and
API version `2.3` and declares stdlib `2.2.21`. Test both consumer compilers
before changing those pins.

These commands isolate the standalone checks in
[`scripts/android-gates.sh`](scripts/android-gates.sh). Run the strict Gradle
warning check separately, before compilation loads the included Java build's
bundled Kotlin plugin and its deprecated `Configuration.setVisible` call.

```sh
python3 -B scripts/check_kotlin_kdoc.py --strict --require-tags
./gradlew --warning-mode=fail --no-configuration-cache -p examples/compose \
  -PcheckConsumerFixtures=true -PcheckPaging=true -PcheckMosaicTrial=true help ktlintCheck detekt
./gradlew -p examples/compose -PcheckPaging=true -PcheckMosaicTrial=true \
  checkMosaicInputs lintDebug compileDebugAndroidTestKotlin \
  :parchment-compose:testDebugUnitTest --rerun :parchment-compose:assembleRelease \
  :parchment-compose-native:testDebugUnitTest --rerun \
  :parchment-coroutines:testDebugUnitTest --rerun :parchment-coroutines:assembleRelease \
  :paging-check:testDebugUnitTest --rerun \
  :mosaic-trial:checkMosaicTrialInputs :mosaic-trial:testDebugUnitTest --rerun \
  :mosaic-trial:lintRelease :mosaic-trial:assembleRelease \
  :parchment-compose:checkComposeInputs :showcase:testDebugUnitTest --rerun \
  :showcase:lintDebug :showcase:lintRelease :showcase:assembleDebug
python3 -B scripts/jvm_reports.py
./gradlew -p examples/compose -PcheckPaging=true -PcheckMosaicTrial=true \
  -PparchmentComposeMetrics=true \
  :parchment-compose-native:compileReleaseKotlin --rerun :parchment-compose-native:assembleRelease \
  :showcase:compileReleaseKotlin --rerun :showcase:assembleRelease
```

Keep metrics in the release-only invocation. Test compilations share the same
report filenames. The metrics flag disables build-cache reuse for Kotlin tasks.
The host gate checks the reports and inspects both Showcase APK variants.
For checkouts with the optional [Compose benchmark](benchmark/README.md),
enable `:benchmark-compose` with `-PenableComposeBenchmark=true`. The
`:parchment-compose-native:allocBenchmark` task measures JVM allocations.
Compare results only with matching JVMs and flags.

`:parchment-compose:checkComposeInputs` checks the Kotlin compiler, Compose
plugin, and `:parchment-compose` compile and runtime dependencies for both
build types, confirming Compose Foundation, RecyclerView, and Paging stay off
its dependency graph. Review [dependency locks](#updating-dependency-locks)
after intentional changes.
The debug Android test runtime has its own locked configuration. The
runner and JUnit extension belong only to `androidTest`. Verify the
installed app with the [Showcase instructions](examples/compose/README.md#run-the-showcase).

The host gate runs `python3 -B scripts/jvm_reports.py --host` after both
builds. It checks the three Kotlin libraries, Paging and mosaic fixtures,
Showcase, both benchmarks, the Views library, RecyclerView, ADPF, sample,
layout compiler and lint. Omit `--host` for the standalone checks above.
Keep each test class in its own file. Use the original annotation names.
In Kotlin library tests declare Robolectric SDKs as an ascending list on
the class. For `@Config(sdk = [35, 36])`, the XML must
contain both `method[35]` and `method`. A filtered run, ignored method,
skipped case, duplicate or stale test name fails verification. Android CI
keeps selected XML and HTML reports in `test-results` for seven days. Device
shard reports have a separate check.

When a test reads a source file, guide, XML include or native implementation
directly, declare that file as a Gradle test input. Verify an unchanged run
can reuse the result and editing the input runs the test again. The layout
compiler tracks the sample's layout directory because an included file can
change a generated factory without changing the top-level layout.

The shared checks opt into the [Paging test](checks/paging/README.md) and
[private mosaic trial](checks/mosaic-trial/README.md). The regular example
build leaves both projects out. The host gate also tests the APK checkers
and inspects the manifests and classes in the trial release APK and the
Showcase debug and release APKs (`scripts/check_showcase_apk.py`). It looks for `apkanalyzer` on
`PATH` or in the SDK's `cmdline-tools/latest/bin` under
`ANDROID_HOME` or `ANDROID_SDK_ROOT`. These APKs stay local to the build.
Android CI keeps the Showcase app's lint and ktlint reports in `lint-results`.

Run `./gradlew -p examples/compose ktlintFormat` to format the example and
its Kotlin build scripts. Add `-PcheckConsumerFixtures=true` to check or format
the upgrade app and client Kotlin sources and Gradle scripts, the activities under
`website/recipes/com/example/coast`, the guide tests under
`website/tests/consumer/app/src/test` and `website/tests/consumer/bridge/src/test`,
the Compose and coroutines readers in `checks/compose` and `checks/coroutines`,
and their shared Gradle scripts in `checks/consumers`.
The runners compile these fixtures in temporary projects. They stay off
the example's classpath. The checks also cover the intentionally invalid
Kotlin probe in `checks/upgrade/contracts`. The upgrade suite separately
requires both compiler diagnostics at their exact source positions.

Run `python3 -B scripts/verify_compose_consumer.py` (with `apkanalyzer` on
`PATH` or under `$ANDROID_HOME/cmdline-tools/latest/bin`) to reproduce the
six isolated library consumer builds plus the isolated non-launcher
`checks/compose/apk` DEX-purity check (`scripts/check_compose_apk.py`),
which confirms zero Compose Foundation, RecyclerView, or Paging classes
enter a packaged `:parchment-compose` consumer APK. The
[coroutines checks](coroutines/README.md#compile-a-plain-android-consumer)
exercise both the Android plugin’s bundled Kotlin compiler and the version
in the shared catalog. Keep the two consumer configurations distinct
when updating the compiler or standard library.

The verifier checks release compile and runtime dependencies separately
against `checks/consumers/compose.tsv` and `checks/consumers/coroutines.tsv`.
Each reader requests only its companion and the Kotlin standard library
added by the plugin. The checks cover requested versions, every selected
external module and version, and each artifact’s filename and number of
occurrences. In the tables, `api` applies to both classpaths and `runtime`
adds runtime dependencies. The `metadata-api` row applies to both classpaths
only with Gradle metadata. A dash marks a module without an artifact.
The `{stdlib}` value follows the compiler selected for the coroutines reader.
For an intentional dependency change, explain the affected rows in the PR,
update the relevant table and rerun all six builds.

The same command checks the private release AARs and sources. Package purity,
bytecode owner alignment, and Kotlin public API anchors are enforced by
`scripts/check_companion_payloads.py` (and `scripts/verify_compose_native_consumer.py`
for `:parchment-compose-native`), while binary API compatibility for published
modules is gated by `scripts/check_public_abi.py` against `checks/abi/3.1.0/`.
Keep gallery activities, measurements and tests in their own source sets.
Review changed manifest requirements, resources and consumer rules separately.

Detekt checks source syntax across all source sets, including tests. Rules
requiring type resolution need each variant's compile classpath and do not run
in this check. Composable names follow Compose conventions. The example enables
extra Kotlin warnings and return value checks. Compiler and Android lint
warnings fail the build. Keep these checks free of baselines.

Prefer immutable values, named steps and one flow per function. Give stored
callbacks a name and use function references. Keep Compose content blocks
small enough to see which state drives them. Apply the same rules to tests.
Reproduce a failure before fixing it and verify observable behavior on a device
when measurement, attachment or composition lifetime matters.

### Shape of the code

These rules are older than the tooling and are enforced in review, not by
a gate.

- **As immutable and as static as possible.** Every field, local, and
  parameter is `final` unless it must change; a field that must change is
  the exception that needs a reason. Nested classes are `static` unless
  they need the outer instance, and a class that has no reason to be
  extended is `final`. Values that never change are `static final`
  constants with a name, not literals in the middle of a method.
- **Member variables start with `m`.** `mOffset`, `mCells`,
  `mScrollAnimator`. Constants are `UPPER_SNAKE_CASE`; parameters and locals
  have no prefix. This is how you tell, at the point of use, whether a value
  is state or scratch.
- **No anonymous methods.** No anonymous inner classes and no lambdas, in
  library, sample, or test code. A callback is a named class (usually a
  `private static final` nested class that takes what it needs through its
  constructor), so it can be found, tested, and read on its own.
  `AnimationFrameRunnable` in `AbstractAdapterView` is the pattern.
- **Split values into simple, named steps.** One operation per line, with
  the result in a `final` local named for what it is, even when that looks
  verbose:

  ```java
  final int cellSize = getCellSize(cell);
  final int cellEnd = cellStart + cellSize;
  final boolean cellIsOffScreenBehind = cellEnd < 0;
  ```

  not `if (cellStart + getCellSize(cell) < 0)`. The names are the
  documentation; the debugger can show each value; and a test can pin each
  step.
- **One method, one flow.** When a method would hold two algorithms chosen
  by a condition, the condition dispatches to two named things that each do
  one thing -- two methods, or two strategies that each hold one algorithm --
  and the dispatcher does nothing else:

  ```java
  public static <Cell> PageIntervalInterface<Cell> getPageIntervalInterface(
          final int viewPagerInterval) {
      if (pagesByCellCount(viewPagerInterval)) {
          return new CellCountPageInterval<Cell>(viewPagerInterval);
      }
      return new ViewportPageInterval<Cell>();
  }
  ```

  not an early return with the second algorithm falling through underneath
  it. The name says which algorithm it is, not which branch it came from, so
  the dispatcher reads as a table of contents and each algorithm can be read
  and tested on its own. A guard clause is not an algorithm: do not invent
  indirection where there is only one flow.

### Layout engine

`LayoutManager` and its subclasses are the hot path: they run on every
scroll frame.

- No allocation per frame. Cells and view lists are reused; look at
  `AdapterViewManager` before adding a collection.
- Everything orientation-specific goes through `ScrollDirectionManager`.
  If you find yourself writing `getLeft()` or `getTop()` in a layout
  manager, you are about to break the other orientation.
- Snap behaviour lives in `snapposition/`. A new snap mode is a new
  `SnapPositionInterface` implementation plus an enum value, not a branch
  in `LayoutManager`.
- Paging behaviour lives in `pageinterval/`. A new way of deciding what a
  page is is a new `PageIntervalInterface` implementation picked by
  `PageIntervalSelector`, not a branch in `LayoutManager`. The strategy is
  chosen once from `parchment_viewPagerInterval` and takes what it needs as
  parameters, so none of it needs package-private access to test.
- Circular scrolling wraps positions in the layout engine. Never leak
  wrapped positions to the adapter.

## Tests

Use the [test map](docs/testing/TEST_MAP.md) to trace a behavior from the
shared engine through its host and an attached screen. Search by class or
method with `python3 -B scripts/test_inventory.py focus`.

- `library/src/test`: Robolectric unit tests for the layout managers, snap
  positions, recycler, and the inflated `ListView`. They run on the JDK 21
  daemon against the Android API in `library/src/test/resources/robolectric.properties`.
  The version catalog pins Robolectric.
- `library/src/androidTest`: instrumented smoke tests that inflate a view
  from XML and lay it out on a real framework. CI runs them on an API 35
  emulator. See [local device selection](#running-the-checks) before
  connecting hardware.
- A layout-engine change needs a unit test in the matching
  `*LayoutManagerTest`; a change to attribute parsing or inflation needs
  coverage in `HorizontalListViewTest` or the instrumented test.
- [Sample journeys](sample/src/androidTest/java/mobi/parchment/sample)
  cover gallery accessibility, artwork, editing, playback and scrolling.
  Run the sample suite with
  `./gradlew :sample:connectedDebugAndroidTest` on a dedicated emulator.

### Test-driven, every flow

- **Write the test first and watch it fail.** A fix starts with a test that
  reproduces the bug on the current code; a feature starts with a test that
  describes the behaviour. Red, then green. Say in the PR which tests failed
  before the change; a test that never failed has not proven anything.
- **Cover every flow, not every line.** Line coverage is not the target.
  Each branch of each new condition, each early return, each end of a clamp
  or a loop, and each state a state machine can be in when the new code runs
  gets its own case, named for the behaviour
  (`centerSnap_lastCellPulledPastTheCenter_isHeldAtTheCenter`). If a branch
  has no test, either it is dead and goes, or it needs one.
- **Assume nothing; validate with a test.** A claim about how the framework
  behaves (`Scroller.setFinalX` after a fling, what `measure` skips, what a
  posted runnable does on a detached view) or about what an existing method
  returns is confirmed by a test, not by reading a comment or a docstring.
  Keep the test if it pins a dependency; delete it if it was only a probe.
- **Test at the level where the behaviour lives.** Layout maths in the
  `*LayoutManagerTest` harnesses (a `LinearLayout` implementing
  `AdapterViewHandler` and a named adapter class), animator state in
  `AdapterAnimatorTest`, frame scheduling on an attached view in
  `AnimationFrameSchedulingTest`, and anything that depends on the real
  framework in `library/src/androidTest`.
- **Tests follow the same shape rules as the code.** Named nested classes
  instead of lambdas, `final` locals, one asserted step at a time.

If `user.home` contains a space, Robolectric can fail to load its native
runtime. The [shared test configuration](build-logic/src/main/kotlin/mobi/parchment/buildlogic/AndroidTestConventions.kt)
automatically points affected test JVMs at a gitignored `.robolectric/` in
the corresponding build root. It also disables escape analysis so HotSpot
cannot optimize away allocations measured by the JVM tests.

### Check prefetch during a fling

The [working range test](library/src/test/observers/java/mobi/parchment/widget/adapterview/WorkingRangeAndParallaxPrefetchTest.java)
advances the fling by one frame. Pause the next animation callback before
draining the main looper, then execute the submitted tasks on a background
thread. Otherwise the list can reach its destination and cancel the work
before the worker runs. Check the frame timestamp and the items actually
prepared against both the predicted landing range and the worker-only
preload candidates.

```sh
./gradlew :library:testDebugUnitTest --rerun \
  --tests 'mobi.parchment.widget.adapterview.WorkingRangeAndParallaxPrefetchTest.settlingFling_prioritizesLandingZoneSkipsUncatchableAndClearsOnStop'
```

## Branching & PRs

- All changes land on `main` via pull request.
- Commit messages and pull request descriptions name the change, its author,
  and the verification. Omit tool attribution and generated co-author trailers.
- Use the PR template (`.github/pull_request_template.md`) to describe the
  change and the tests you ran. Call out anything that changes an XML
  attribute or a public method signature: that is a breaking change for
  every consumer's layouts.
- Keep commits focused; squash noisy fixup commits before review.

## Running the checks

Start with the host gates. The first command runs the local security checks,
Android build, tests, archive checks and private Maven staging. The second
reproduces the separate CI job for the BOM, ADPF, compiler and R8 consumers.

```sh
scripts/ci-local.sh --no-instrumented
scripts/android-gates.sh consumers
```

Missing security tools fail the local runner. `--allow-missing` reports
skips, which leave those checks outstanding.

### Device selection and diagnostics

For instrumentation, start an unlocked, disposable API 35 emulator and pick
its serial from `adb devices`. For example, run
`ANDROID_SERIAL=emulator-5554 scripts/ci-local.sh --with-instrumented`.
The default runner picks an online `emulator-<digits>` with
`ro.kernel.qemu=1` and skips instrumentation if no emulator is available.
`--with-instrumented` requires an eligible target. For dedicated physical
test hardware, select its serial with `ANDROID_SERIAL` and explicitly add
`--allow-physical-device`. Direct Gradle and `scripts/android-gates.sh`
commands bypass this selection guard. Disconnect other devices before using
them.

After the Compose and Showcase device tests, API 35 shard 5 installs the Showcase
app on its emulator, resolves the launcher intent, and checks that a cold start
renders cleanly. To run just this check, add the SDK's `cmdline-tools/latest/bin`
to `PATH`, start a clean, unlocked emulator, and run
`./gradlew -p examples/compose :showcase:assembleDebug` followed by
`python3 -B scripts/check_showcase_launch.py`.
Set `ANDROID_SERIAL` if more than one device is connected. The check verifies
the APK before installing, refuses to replace an existing app, and removes
its fresh installation when the check finishes. The Showcase device tests
have a separate HTML report in `showcase-test-results` for seven days.
Shard 5 must also supply their raw XML in the `showcase` report directory.

Activity recreation alone does not prove process recovery. To test it
separately on the disposable emulator, use the [Showcase instructions](examples/compose/README.md)
for `python3 -B scripts/check_showcase_launch.py --verify-process-death`
when available. Check that the old process exits, the PID changes and the
selected engine survives. The underlying
[`verify_process_death.py`](scripts/verify_process_death.py) clears logcat,
backgrounds the task and waits for the cached state before `am kill`.

The hosted per-shard artifacts (`instrumented-test-results-0` through
`instrumented-test-results-5`, `compose-consumer-test-results-0`,
`compose-consumer-test-results-5`, `showcase-test-results`, and
`adpf-test-results`) include each API 35 shard’s HTML test reports and
`input-windows/timeline.log`, while `instrumented-test-results` holds the merged
and verified JUnit XML produced by `scripts/android_reports.py`. Find the failing
test’s `TestRunner` entry and read the
surrounding `input_focus`, keyguard, and display events to see which window held input
focus. Compare the same timestamps in `dispatch.log` for the system’s active window,
focus-request result, and input layers belonging to the test activity. The accompanying
`before.txt` and `after.txt` record the focused app and display power at each end
of the run. If the disposable emulator’s AOSP or Pixel launcher owns a system
ANR dialog before the suite, CI restarts that launcher and records its input focus in
`launcher-recovery.txt`. To collect the timeline on a local emulator, run
`scripts/record-input-windows.sh scripts/android-gates.sh instrumented` (or
`scripts/record-input-windows.sh scripts/android-gates.sh shard 0` for a single shard).

### Updating dependency locks

After an intentional dependency change, regenerate the affected
`gradle.lockfile` files. The root task resolves debug and release runtime
classpaths for `:library`, `:recyclerview`, `:adpf`, `:benchmark` and `:sample`.
The core must keep zero runtime dependencies. The BOM carries only constraints.
Name each standalone project explicitly so the report includes subprojects.

```sh
./gradlew --no-configuration-cache resolveRuntimeDependencies --write-locks
./gradlew --no-configuration-cache :layout-compiler:dependencies :lint:dependencies --write-locks
./gradlew --no-configuration-cache -p examples/compose -PcheckPaging=true -PcheckMosaicTrial=true \
  :dependencies :showcase:dependencies :parchment-compose:dependencies \
  :parchment-compose-native:dependencies :parchment-coroutines:dependencies \
  :paging-check:dependencies :mosaic-trial:dependencies --write-locks
```

For the optional Compose benchmark, include `-PenableComposeBenchmark=true`
and `:benchmark-compose:dependencies` in the last command.

Catalog resolution also produces `settings-gradle.lockfile`,
`examples/compose/settings-gradle.lockfile` and `lint/settings-gradle.lockfile`.
To refresh just those settings, evaluate each build with lock writing enabled.
Keep generated `empty=incomingCatalogForLibs0` entries.

```sh
./gradlew --no-configuration-cache help --write-locks
./gradlew --no-configuration-cache -p examples/compose help --write-locks
./gradlew --no-configuration-cache -p lint help --write-locks
```

Review the lockfile diff, the [consumer graphs](checks/consumers/) and
[third-party notices](THIRD_PARTY.md). Review new licenses before running
`python3 -B scripts/check_third_party.py --write`. Verify the inventory without
`--write`, then rerun the host and consumer checks without `--write-locks`.

## What CI runs

- [`android-ci.yml`](.github/workflows/android-ci.yml) runs the host and
  consumer gates and six API 35 emulator shards. Shards 0 and 5 cover the
  Compose consumer and 1–4 cover the library. Shard 1 adds ADPF, shard 4
  adds the sample journeys and shard 5 adds Showcase and its cold launch.
  The `Instrumented tests (emulator)` job checks merged
  JUnit XML with `scripts/android_reports.py`. Missing, unexpectedly skipped,
  duplicated, errored or failed tests fail verification.
- On PRs, [`ci_scope.py`](scripts/ci_scope.py) classifies the tested merge.
  Only changes confined to approved documentation and site paths take the
  `docs-only` route. It checks root Markdown, versions and the compatibility
  matrix and reports required build and emulator statuses. Ambiguous changes,
  code, scripts, build inputs and workflows take the full route, including
  [release rehearsal](#verify-the-pr-rehearsal). Pushes to `main` run Android
  checks without the PR rehearsal.
- [`website.yml`](.github/workflows/website.yml) lists the PR and push paths
  that trigger site checks. It verifies pinned sources, guide drift, npm
  dependencies, catalogs and formatting, builds Astro and tests the output,
  project docs, fresh Android guide consumers, Chromium and WebKit. Eligible
  pushes to `main` deploy Pages and run the live smoke suite. After site
  setup, check repository Markdown locally with
  `cd website && node scripts/check-drift.mjs && npm run check`.
- [`version-consistency.yml`](.github/workflows/version-consistency.yml)
  checks the compatibility matrix, build and sample version, release notes
  and published installation examples for core, RecyclerView, ADPF and the
  layout compiler.
- [`upgrade.yml`](.github/workflows/upgrade.yml) covers changes to the upgrade
  fixtures, modules and build inputs. It also runs on dispatch and gates releases.
  The private repository stages the preview version from `website/versions.json`
  without its `-local` suffix. A release tag must match that version.
  The [upgrade checks](checks/upgrade/README.md) freeze Java and Kotlin clients
  against 2.4.0, 3.0.0 and 3.1.0, swap in candidate binaries and recompile.
  The 3.1.0 checks include ADPF and the host-side layout compiler. Robolectric
  runs the client checks on API 24, 35 and 37. With each published core,
  the benchmark checks frame delivery on API 35 and cache counts on API 36. API 21, 23, 35 and 37 emulators run 34 debug
  and R8-minified APKs each. API 35 and 37 also run four
  [Kotlin coexistence APKs](checks/upgrade/coexist/README.md) with a frozen
  3.1.0 client, the staged BOM and the three Kotlin companions.
- `release.yml` validates a version tag, runs build and security checks,
  verifies the packaged artifacts, and publishes the signed Maven artifacts
  and the associated GitHub release. See [Preparing a release](#preparing-a-release).

Security checks run on pull requests.

- `security.yml` checks action pins and allowlist expiry, runs OSV-Scanner
  and gitleaks, and invokes GitHub `dependency-review-action` on PRs.
- `codeql.yml` runs the CodeQL security-extended and security-and-quality
  query packs. Reproduce the traced compilations with
  `bash scripts/codeql-build.sh` for `java-kotlin` and
  `bash scripts/codeql-cpp-build.sh` for ADPF's native `c-cpp` code.
  The Android build traces the Views benchmark alongside the library
  and sample so analysis includes its real callback implementations.
  The standalone Compose build includes Showcase, Paging, the mosaic trial,
  JVM tests and Android tests. Its `checkAnalysisSources` task requires
  fresh compiler runs and checks
  every Kotlin source against the compiler inputs of its own module.
  The isolated consumer builds run separately in Android CI.

For transient Maven Central HTTP 429 errors, CI uses
[`scripts/gradle-with-maven-retry.sh`](scripts/gradle-with-maven-retry.sh)
for builds and staging. It retries only isolated download failures. Never
wrap a Central upload in an automatic retry.

Wait for every PR check to pass before merging, including the release rehearsal,
inventory verification, and version consistency. Branch protection requires the
build, emulator, CodeQL, and security checks. On Android pull requests the
required `build` check verifies the host build, isolated consumers, Maven
staging, hardening dry run and inventory. The inventory compares each signed
payload with its original staging input. Verified docs-only pull requests
skip the heavy Android and publication jobs.

## Preparing a release

### Rehearse the eight artifacts locally

Leave `VERSION_NAME` and Stable at `3.1.0`. Use JDK 21 and a clean environment
without signing keys or Maven Central credentials. Run the following after
the [host and consumer checks](#running-the-checks). Staging replaces the
previous inputs in `build/release-inputs/`.

```sh
python3 -B scripts/check_version_consistency.py
python3 -B scripts/check_compatibility_matrix.py
python3 -B scripts/release_manifest.py --publish-local-tasks
scripts/stage-release.sh -PVERSION_NAME=3.2.0
```

The [manifest](scripts/parchment_verify/manifest.py) drives two Gradle
invocations. The root supplies `:library`, `:recyclerview`, `:adpf`, the
included `:layout-compiler` and `:bom`. `examples/compose` supplies
`:parchment-compose`, `:parchment-compose-native` and `:parchment-coroutines`.
Expect six AARs, one compiler JAR and a metadata-only BOM, plus the compiler's
plugin marker POM. Each module has a POM and Gradle `.module` metadata. The
BOM aligns exactly the seven other modules.

The rehearsal compares the Java and Kotlin sources with their source JARs,
checks public Java types and legacy 2.4.0 bookmarks, and validates Javadoc and
Dokka links, version labels and search targets. Extract a documentation JAR
and open `index.html` to browse offline. The RecyclerView docs include core
types. A local HTTP server can serve Dokka search assets if your browser
restricts local files. Offline consumers resolve the archives independently
through Gradle module metadata and through Maven POMs. During staging Gradle
resolves the Compose BOM from the version catalog for the POM consumer.
The verifier checks it against `checks/consumers/compose-bom.sha256` before
copying it into the isolated repository. The BOM stays out of the release inputs.

Staging removes its temporary repository on exit. It leaves a flat directory
of Maven files and per-module CycloneDX inventories. To keep a private Maven
repository for the offline report, use a fresh directory for both builds.

```sh
repo=$(mktemp -d) || exit 1
./gradlew "-Dmaven.repo.local=$repo" -PVERSION_NAME=3.2.0 \
  :library:publishToMavenLocal :recyclerview:publishToMavenLocal :adpf:publishToMavenLocal \
  :layout-compiler:publishToMavenLocal :bom:publishToMavenLocal
./gradlew -p examples/compose "-Dmaven.repo.local=$repo" -PVERSION_NAME=3.2.0 \
  -PparchmentComposeMetrics=true :parchment-compose-native:compileReleaseKotlin --rerun \
  :parchment-compose:publishToMavenLocal :parchment-compose-native:publishToMavenLocal \
  :parchment-coroutines:publishToMavenLocal
```

### Verify the PR rehearsal

On Android PRs, [Android CI](.github/workflows/android-ci.yml) derives the
candidate from `next.localVersion` without the `-local` suffix. The
[hardening dry run](.github/workflows/_release_harden.yml) uses Syft to
include the staged inventories in SPDX and CycloneDX SBOMs. Grype scans
the SPDX SBOM with `--fail-on high`, including unfixed high and critical
findings. Inspect `grype-sarif` on failure. The job creates `SHA256SUMS`
and signs and verifies every input and the checksums with a throwaway key.
The inventory job verifies the resulting `release-bundle`. A docs-only
fast path supplies no rehearsal evidence.

For a full offline report, unpack the matching PR's `release-bundle` into
a fresh `build/release-bundle/` so `SHA256SUMS` is directly inside it.
Match the commit and candidate version. Use the same JDK distribution and
patch version, NDK revision and build environment as the staging job.
JDK updates can change the scripts bundled with Javadoc, and NDK updates
can change all four native binaries. These changes also affect Gradle
metadata and component inventory hashes. Investigate any difference before
proceeding.

```sh
python3 -B scripts/check_release_inventory.py build/release-bundle --version 3.2.0 \
  --compare-rebuilt build/release-inputs
python3 -B scripts/rehearse_release_gates.py --full --repo "$repo" --version 3.2.0 \
  --release-bundle build/release-bundle --compose-metrics-dir compose-native/build/compose-metrics \
  --report-json build/release-report.json
```

Require exit 0 and `PASS_AUTOMATED_PENDING_MANUAL` with eight staged modules,
ten automated passes and zero skips. Full mode uses the Stable ABI snapshots,
checks the staged Compose Native archive against the compiler report, requires
the applicable ART profiles and lint rules, and runs the checked-in footprint
budgets with D8. The release-only build above writes metrics alongside the
rebuilt AAR. The host gate and full rehearsal both use `--require-complete`
to compare those reports with the archive. Confirm the source revision and
build inputs separately. Matching declaration counts and names alone cannot
establish where a report came from.

Without `--full`, a successful run exits 0 with `PASS_DIAGNOSTIC_ONLY` even
when all requested checks pass. Use `checks_passed` for targeted automation.
Only a successful full run sets `automated_passed` to true.

Run the
[upgrade matrix](checks/upgrade/README.md) and [coexistence checks](checks/upgrade/coexist/README.md)
separately. A host report leaves emulator runs, [physical cadence trials](benchmark/README.md)
and [human accessibility review](docs/testing/A5_HUMAN_ACCESSIBILITY_PROTOCOL.md)
outstanding. Record those results separately from signing and promotion.

### Maintainer release and promotion

1. **Prepare the cut only with maintainer approval.** In a dedicated PR,
   set `VERSION_NAME=3.2.0` in `gradle.properties` and put
   `## [3.2.0] - In preparation` first in `CHANGELOG.md`. Keep Stable and
   the published install examples on the previous release. Run
   `python3 -B scripts/check_version_consistency.py 3.2.0` and
   `python3 -B scripts/release_notes.py 3.2.0`, then review all release gates.
2. **Tag the approved commit.** A maintainer pushing the bare `3.2.0` tag
   starts the [release workflow](.github/workflows/release.yml). It validates
   the tag and notes, runs build, security and upgrade checks, then uses
   keyless Sigstore signing and generates SLSA provenance. Before uploading
   missing publications, it compares a fresh staging run against the bundle
   in both directions, including file names and bytes. Only the upload step
   receives Maven Central credentials and the PGP signing key. The workflow
   publishes the GitHub release with the verified bundle and provenance.
3. **Promote in a separate PR after approval.** Verify all eight artifacts
   and the plugin marker in a clean consumer resolving Parchment exclusively
   from Central. Date the changelog. Update installation examples in the root,
   RecyclerView, ADPF, compiler, Compose, Native Compose, coroutines and BOM
   READMEs. Update the [compatibility matrix](docs/COMPATIBILITY_MATRIX.md),
   `check_compatibility_matrix.py`, `check_version_consistency.py` and their
   tests together. Set Stable to `3.2.0`, Next to `3.3.0-local` and pin
   the date and revisions in [`website/versions.json`](website/versions.json).
   Update the site's artifact mapping, `reference.py` and published
   [reference checksums](website/scripts/reference.md) before regeneration.

Verify the promotion from the repository root after [site setup](website/README.md#work-locally).

```sh
(cd website && npm run sources)
python3 -B website/scripts/samples.py
python3 -B website/scripts/check_reference.py --write
python3 -B scripts/check_version_consistency.py
python3 -B scripts/check_compatibility_matrix.py
python3 -B website/scripts/reference_test.py
python3 -B website/scripts/samples.py --check
(cd website && node scripts/check-drift.mjs && npm run check)
python3 -B website/tests/consumer/check.py
node website/tests/consumer/preview.mjs --verify-companions
```

### Rollback, abort, and promotion boundary

- **Promotion boundary.** Keep the current published Maven Central release
  (`3.1.0`) live and default on the documentation site and in `README.md`,
  `recyclerview/README.md`, `adpf/README.md`, and `layout-compiler/README.md`
  until explicit maintainer promotion approval and all
  eight module coordinates (`mobi.parchment:parchment`,
  `mobi.parchment:parchment-recyclerview`, `mobi.parchment:parchment-adpf`,
  `mobi.parchment:parchment-layout-compiler`, `mobi.parchment:parchment-compose`,
  `mobi.parchment:parchment-compose-native`, `mobi.parchment:parchment-coroutines`
  and `mobi.parchment:parchment-bom` plus Gradle plugin marker
  `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`)
  resolve cleanly from Maven Central.
- **Pre-publish abort and retry.** If a release run fails or is aborted before
  publication finishes, do not bypass checks or publish partial artifacts.
  Check the deployment status and allow any pending Central publication to
  propagate. For an approved retry, set `tag` to the existing release version.
  A maintainer can dispatch
  `gh workflow run release.yml --ref "$tag" -f tag="$tag"` using the same tag
  for the workflow ref and input.
  [`scripts/pending_publications.py`](scripts/pending_publications.py) checks
  Central against the verified bundle. It skips byte-identical publications
  and schedules only wholly absent ones. A partial module, missing marker
  alongside a published compiler, mismatched bytes or unresolved HTTP error
  stops the run. Investigate before retrying. After the uploads, the workflow
  reads each file back from Central and compares it with the signed bundle
  before publishing the GitHub release. During propagation it retries missing
  files for up to 15 minutes. A checksum mismatch stops verification immediately.
  If a group has already appeared on Central, leave it there while checking
  the remaining coordinates. Never delete or force-move a
  pushed version tag after external systems or Sigstore Rekor transparency
  logs observe it. For a defective commit, leave the tag intact, mark any
  draft accordingly and cut the next version from a fixed commit.
- **Post-publish rollback.** Maven Central artifacts and Sigstore transparency
  log entries are immutable and cannot be overwritten or deleted once published.
  If a serious regression is discovered after publication, advise consumers to
  pin back to the prior unaffected version where available. Document it in
  [`CHANGELOG.md`](CHANGELOG.md) and the GitHub release notes. Keep the site
  on the unaffected release. If reverting a promotion, align the newest dated
  changelog heading, all published install examples and `website/versions.json`
  for `scripts/check_version_consistency.py`. Record the regression under
  `## [Unreleased]` or the incoming patch heading. Ship a forward patch
  release (`X.Y.(Z+1)`) through the full verified pipeline.

## Security

### Adding a vulnerability allowlist entry

Open a PR against [`.security/allowlist.yaml`](.security/allowlist.yaml).
Give the `cve`, a specific `reason` explaining reachability or mitigation,
an accountable `owner` and an `expires` date at most 90 days out. CI rejects
missing fields and expired entries. OSV exceptions do not waive the separate
Grype check on the staged release.

### Running security checks locally

Run these independently to investigate a local failure. Use a full checkout
for the history scan. Set `OSV_SCANNER` if its binary is outside `PATH`.

```sh
sh scripts/check-action-pins.sh
python3 -B scripts/security-allowlist.py check
bash scripts/osv-scan.sh -- .
gitleaks git --config=.gitleaks.toml --redact --exit-code=1 .
```

For a dependency finding, identify the affected lockfile and upgrade or
remove the dependency, then regenerate locks and rerun the scans. For an
exposed credential, revoke or rotate it and follow [SECURITY.md](SECURITY.md)
privately. Keep secrets out of reports and PRs. GitHub runs dependency
review and CodeQL separately.

### Gradle dependency verification (`gradle/verification-metadata.xml`)

This file is generated locally and excluded by `.gitignore`. When you intentionally add or upgrade a
dependency, you can regenerate verification metadata so transitive jar
tampering fails resolution, and diff it as a review aid:

```bash
./gradlew --write-verification-metadata sha256 \
  :library:assembleRelease :recyclerview:assembleRelease \
  :sample:assembleDebug :library:test :recyclerview:test
```

## Reporting bugs

Use the issue templates under `.github/ISSUE_TEMPLATE/`. Include the XML
for the Parchment view, what the adapter returns, the Android version, and
a stack trace or screen recording. A failing `*LayoutManagerTest` case is
the fastest way to get a layout bug fixed.
