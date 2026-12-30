# Contributing to Parchment

Thanks for contributing. This document captures the conventions that are
not obvious from reading the code: the style gates, the layout-engine
rules, and what CI enforces.

## Code of conduct

This project follows the [Contributor Covenant](CODE_OF_CONDUCT.md).
By participating, you agree to uphold it. Report unacceptable behavior
to `security@tinkernorth.com`.

## Getting set up

```bash
# 1) Install Android Studio compatible with the AGP and SDK in gradle/libs.versions.toml; use JDK 17+
# 2) Open the project in Android Studio (Gradle sync downloads deps and the JDK 21 daemon)
# 3) Point git at the in-tree pre-commit hook
scripts/setup-hooks.sh
```

The pre-commit hook runs `google-java-format --aosp -i` (autofix, re-stages)
on staged Java files when the binary is installed, and always checks that
each staged Java file starts with the SPDX header. CI runs
`./gradlew spotlessCheck`, Android Lint, and the test suites, so anything
that slips locally fails the PR. `scripts/ci-local.sh` runs the same gates
through the same Android build script and stages the publication in a temporary local Maven repository.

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
internal [Native Compose](compose-native/README.md) (`:parchment-compose-native`),
[Compose](compose/README.md) (`:parchment-compose`), and
[viewport Flow](coroutines/README.md) (`:parchment-coroutines`) libraries. All
three libraries use explicit Kotlin API mode (`-Xexplicit-api=strict`).
Run these checks from the repository root.
The shared Android build runs them locally and on CI.

```sh
./gradlew --warning-mode=fail --no-configuration-cache -p examples/compose \
  -PcheckConsumerFixtures=true -PcheckPaging=true -PcheckMosaicTrial=true help ktlintCheck detekt
./gradlew -p examples/compose -PcheckPaging=true -PcheckMosaicTrial=true \
  checkMosaicInputs lintDebug compileDebugAndroidTestKotlin \
  :parchment-compose:assembleRelease \
  :parchment-compose-native:testDebugUnitTest --rerun :parchment-compose-native:assembleRelease \
  :parchment-coroutines:testDebugUnitTest --rerun :parchment-coroutines:assembleRelease \
  :paging-check:testDebugUnitTest --rerun \
  :mosaic-trial:checkMosaicTrialInputs :mosaic-trial:testDebugUnitTest --rerun \
  :mosaic-trial:lintRelease :mosaic-trial:assembleRelease \
  :parchment-compose:checkComposeInputs :showcase:lintDebug :showcase:lintRelease \
  :showcase:assembleDebug :showcase:assembleRelease
python3 -B scripts/jvm_reports.py
```

`:parchment-compose:checkComposeInputs` checks the Kotlin compiler, Compose
plugin, and `:parchment-compose` compile and runtime dependencies for both
build types, confirming Compose Foundation, RecyclerView, and Paging stay off
its dependency graph. After an intentional dependency change in `:showcase`,
run `./gradlew -p examples/compose :showcase:dependencies --write-locks`
and review `examples/compose/showcase/gradle.lockfile`.
The debug Android test runtime has its own locked configuration. The
runner and JUnit extension belong only to `androidTest`. Verify the
installed app with the [Showcase instructions](examples/compose/README.md#run-the-showcase).

The host gate reruns the four JVM test tasks (`:parchment-compose-native`,
`:parchment-coroutines`, `:paging-check`, and `:mosaic-trial`) and matches each
result to a JUnit declaration under `src/test`. Keep each test class in its own
file. Use the original annotation names and declare Robolectric SDKs as an
ascending list on the class. For `@Config(sdk = [35, 36])`, the XML must
contain both `method[35]` and `method`. A filtered run, ignored method,
skipped case, duplicate or stale test name fails verification. Android CI
keeps the four JVM suites' XML alongside the HTML in `test-results` for
seven days. Device shard reports have a separate check.

The shared checks opt into the [Paging test](checks/paging/README.md) and
[private mosaic trial](checks/mosaic-trial/README.md). The regular example
build leaves both projects out. The host gate also tests the APK checkers
and inspects the manifests and classes in the trial release and Showcase
debug APKs (`scripts/check_showcase_apk.py`). It looks for `apkanalyzer` on
`PATH` or in the SDK's `cmdline-tools/latest/bin` under
`ANDROID_HOME` or `ANDROID_SDK_ROOT`. Both APKs stay local to the build.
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
in the standalone catalog. Keep the two consumer configurations distinct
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

- `library/src/test`: Robolectric unit tests for the layout managers, snap
  positions, recycler, and the inflated `ListView`. They run on the JDK 21
  daemon against the Android API in `library/src/test/resources/robolectric.properties`.
  The version catalog pins Robolectric.
- `library/src/androidTest`: instrumented smoke tests that inflate a view
  from XML and lay it out on a real framework. CI runs them on an API 35
  emulator; locally, `scripts/ci-local.sh` runs them when a device is
  attached.
- A layout-engine change needs a unit test in the matching
  `*LayoutManagerTest`; a change to attribute parsing or inflation needs
  coverage in `HorizontalListViewTest` or the instrumented test.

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

Windows note: Robolectric cannot load its native runtime when the home
directory contains a space. The library build detects that and points the
test JVM at a gitignored `.robolectric/` cache in the repo root; nothing to
configure.

### Check prefetch during a fling

The [working range test](library/src/test/java/mobi/parchment/widget/adapterview/WorkingRangeAndParallaxPrefetchTest.java)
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

Run `scripts/ci-local.sh --with-instrumented` with an emulator connected for
the full local run. The default runs instrumentation when a device is
available. `--no-instrumented` selects the host gates. Missing security
tools fail the run unless `--allow-missing` is explicit. Install Python 3.11
or later with PyYAML, gitleaks, and OSV-Scanner. The versions used by CI
are pinned in [.github/workflows/_security.yml](.github/workflows/_security.yml).

The host tests for the [mosaic clock sampler](checks/mosaic-trial/README.md#rebuild-the-optional-clock-sampler)
need a C17 compiler named `cc`, POSIX headers and a 64-bit `time_t`.
They use scripted clocks and a test log sink. Only the optional Android
sampler build uses the NDK.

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

All five root Android modules (`:library`, `:recyclerview`, `:adpf`, `:benchmark`,
and `:sample`), the included `layout-compiler` and `lint` builds, and the
standalone Compose build modules (`examples/compose`, `examples/compose/showcase`,
`compose`, `compose-native`, `coroutines`, `checks/paging`, and
`checks/mosaic-trial`) lock their resolved dependencies in per-module
`gradle.lockfile` files. After an intentional dependency change, regenerate the
root Android module locks with
`./gradlew --no-configuration-cache resolveRuntimeDependencies --write-locks`,
regenerate included-build locks with
`./gradlew --no-configuration-cache :layout-compiler:dependencies --write-locks`
and `./gradlew --no-configuration-cache :lint:dependencies --write-locks`, and
regenerate standalone Compose locks with
`./gradlew --no-configuration-cache -p examples/compose -PcheckPaging=true -PcheckMosaicTrial=true dependencies --write-locks`
(or per-subproject `:dependencies --write-locks`), then review the diff and
rerun the gates. The core `:library` module ships without runtime dependencies.

## What CI runs

Build + style:

- `android-ci.yml` uses fail-safe pull-request change routing (`scripts/ci_scope.py`)
  to classify each tested merge commit as `docs-only` or `android`. Only pull requests
  whose every changed file is strictly in verified docs/website-only paths (never
  workflows, Gradle files, scripts, or Java/Kotlin/XML library, sample, benchmark,
  upgrade, recipe, or consumer sources) take the fast path, which verifies root
  Markdown hygiene and version consistency while keeping the required `build` and
  `Instrumented tests (emulator)` status checks green without deadlocking branch
  protection. Pushes to `main`, tags, manual/scheduled runs, and any code, build,
  workflow, script, or ambiguous PR run the full suite: formatting, lint, JVM tests,
  runtime locks, the library, RecyclerView bridge, benchmark and sample builds, strict
  Javadoc archives, Maven publication staging and offline consumer rehearsal on PRs,
  and six deterministic API 35 emulator shards (`API 35 shard 0` through `API 35 shard 5`,
  with the Compose consumer suite across shards 0 and 5, the library and ADPF suites
  across shards 1–4, and the Showcase suite plus cold-launch verification on shard 5). The
  `Instrumented tests (emulator)` aggregator verifies the shard JUnit XML
  reports with `scripts/android_reports.py`
  so any missing, unexpectedly skipped, duplicated, errored, or failed `@Test` fails
  the run, while guarding against spurious failures on cancelled runs. Gradle
  invocations across Android CI, release staging, CodeQL, reference checks, and
  consumer guide checks retry only pure transient Maven Central HTTP 429 responses
  through `scripts/gradle-with-maven-retry.sh`.
- `website.yml` runs on pull requests touching `website/**`, `docs/**`,
  `README.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`,
  `CODE_OF_CONDUCT.md`, `THIRD_PARTY.md`, `benchmark/README.md`, `library/**`,
  `recyclerview/**`, `adpf/**`, `bom/**`, `layout-compiler/**`, `lint/**`,
  `examples/**`, `compose/**`, `compose-native/**`, `coroutines/**`,
  `checks/compose/**`, `checks/compose-native/**`, `checks/coroutines/**`,
  `checks/consumers/**`, `checks/paging/**`, `checks/mosaic-trial/**`,
  `sample/src/main/**`,
  `sample/build.gradle.kts`, `gradle.properties`, `gradle/**`,
  `scripts/check_version_consistency*.py`, `.github/workflows/website.yml`,
  `.github/FUNDING.yml`, `.github/ISSUE_TEMPLATE/**`,
  `.github/pull_request_template.md`, `LICENSE`, and
  `scripts/gradle-with-maven-retry.sh` (and on pushes to `main` touching site inputs).
  It fetches pinned release and preview sources, verifies version consistency and
  working-tree guide drift (`scripts/check_version_consistency.py` and
  `website/scripts/check-drift.mjs`), audits npm dependencies, checks the API
  reference and sample catalogs, runs Prettier, builds the static Astro site,
  executes the manifest, output, and project-doc tests plus Chromium, WebKit, and
  rehearsed smoke Playwright suites, builds and runs both the published and staged
  preview Android setup guides in fresh consumer apps, deploys `website/dist` to
  GitHub Pages on pushes to `main`, and runs a post-deploy live `smoke` job
  (`website/tests/production.smoke.mjs`) verifying the published revision, keyboard
  menu and showcase Tab order, `#demo-depth` deep links and `Copy link`, compact
  phone zero-prefetch sample playback, API reference anchor navigation, and the
  isolated `/demos/` Motion Lab. Verify edits to repository Markdown locally with
  `cd website && node scripts/check-drift.mjs && npm run check`.
- `version-consistency.yml` checks the build version, release notes, and the
  `README.md`, `recyclerview/README.md`, `adpf/README.md`, and
  `layout-compiler/README.md` published installation examples. It
  also checks that the sample takes its version from the library’s
  `VERSION_NAME` property.
- `upgrade.yml` runs on pull requests touching `checks/upgrade/**`, `library/**`,
  `recyclerview/**`, or Gradle build files (and as a required job in `release.yml`).
  It compiles Java and Kotlin clients against published 2.4.0, 3.0.0, and 3.1.0 AARs,
  swaps in staged candidate AARs
  without recompiling, recompiles against the staged AARs, runs host Robolectric tests
  on API 24, 35, and 37, and exercises all 28 debug and R8-minified APKs on API 21, 23,
  35, and 37 emulators. See [consumer upgrade checks](checks/upgrade/README.md).
- `release.yml` validates a version tag, runs build and security checks,
  verifies the packaged artifacts, and publishes the signed Maven artifacts
  and the associated GitHub release. See [Preparing a release](#preparing-a-release).

Security checks run on pull requests.

- `security.yml`: action-pin lint, vulnerability allowlist expiry,
  OSV-Scanner, gitleaks secret scan, and GitHub `dependency-review-action`.
- `codeql.yml` runs the CodeQL `java-kotlin` security-extended and
  security-and-quality query packs. Run `bash scripts/codeql-build.sh`
  to reproduce the clean compilation steps. The standalone build includes
  the Showcase app, Paging, the mosaic trial, JVM tests and Android tests. Its
  `checkAnalysisSources` task requires fresh compiler runs and checks
  every Kotlin source against the compiler inputs of its own module.
  The isolated consumer builds run separately in Android CI.

Wait for every PR check to pass before merging, including the release rehearsal,
inventory verification, and version consistency. Branch protection requires the
build, emulator, CodeQL, and security checks. On Android pull requests the
required `build` check verifies the host build, isolated consumers, Maven
staging, hardening dry run and inventory. The inventory compares each signed
payload with its original staging input. Verified docs-only pull requests
skip the heavy Android and publication jobs.

## Preparing a release

Validate source and binary upgrades from the published 2.4.0, 3.0.0, and 3.1.0 artifacts.
The [consumer upgrade checks](checks/upgrade/README.md) retain compiled
Java and Kotlin clients and exercise debug and minified APKs across Android
versions. A host-only run leaves the device checks outstanding.

Set `VERSION_NAME` in `gradle.properties` and put the candidate first in
`CHANGELOG.md` with the heading `## [X.Y.Z] - In preparation`. The sample
uses the same Gradle property. Keep the `README.md`, `recyclerview/README.md`,
`adpf/README.md`, and `layout-compiler/README.md` installation examples on the
latest published Maven coordinate while the next
version is in preparation. Run `python3 scripts/check_version_consistency.py`
before opening the PR.

Run `scripts/stage-release.sh -PVERSION_NAME=3.2.0` with JDK 21 to rehearse the
candidate locally. The script creates a temporary Maven repository, builds the
root projects and the Kotlin companions under `examples/compose`, then stages
the verified files in `build/release-inputs/`. It uses no publishing credentials.
The eight modules are `:library`, `:recyclerview`, `:adpf`, `:layout-compiler`,
`:parchment-compose`, `:parchment-compose-native`, `:parchment-coroutines` and
`:bom`. The compiler also supplies the Gradle plugin marker POM.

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

The release inventory check covers the AARs, compiler JAR, sources, documentation,
POMs, Gradle `.module` files, marker POM, dependency inventories, checksums and
signature bundles. The BOM supplies metadata and seven constraints. Before
publishing, a fresh build must reproduce the same files and bytes.

Publishing is a separate maintainer action. A bare version tag on the
approved commit starts the [release workflow](.github/workflows/release.yml).
To retry publication for an existing tag, set `tag` to that release version and
run `gh workflow run release.yml --ref "$tag" -f tag="$tag"` from this checkout.
The workflow verifies both the selected ref and the input. Maven credentials
and the signing key come from the repository’s release secrets.

After Maven Central serves the eight modules and compiler plugin marker,
verify them in a clean Gradle app,
then record the publication date in `CHANGELOG.md`, update the `README.md`,
`recyclerview/README.md`, `adpf/README.md`, and `layout-compiler/README.md`
installation examples, and update the documentation
site’s release version, publication date, and pinned revisions in
[`website/versions.json`](website/versions.json) in one PR. Run `cd website && npm run sources` to fetch both revisions and
verify the release tag commit, refresh the sample catalog
(`python3 -B website/scripts/samples.py`) and API reference
(`python3 -B website/scripts/reference.py`; see
[website/scripts/reference.md](website/scripts/reference.md)), and verify with
`python3 -B scripts/check_version_consistency.py`,
`cd website && node scripts/check-drift.mjs && npm run check`,
`python3 -B website/scripts/reference_test.py`,
`python3 -B website/scripts/samples.py --check`,
`python3 website/tests/consumer/check.py`, and
`node website/tests/consumer/preview.mjs`.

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
  [`scripts/pending_publications.py`](scripts/pending_publications.py) checks
  Maven Central against the verified bundle before publishing, so
  `gh workflow run release.yml --ref "$tag" -f tag="$tag"` safely resumes an
  incomplete tag run and publishes only missing coordinates. Never delete or
  force-move a pushed version tag after external systems or Sigstore Rekor
  transparency logs observe it; if the tagged commit itself has a defect, leave
  the tag intact (or mark any draft GitHub release accordingly) and cut the next
  version from a fixed commit.
- **Post-publish rollback.** Maven Central artifacts and Sigstore transparency
  log entries are immutable and cannot be overwritten or deleted once published.
  If a serious regression is discovered after publication, advise consumers to
  pin back to the prior published version immediately, document the regression
  in [`CHANGELOG.md`](CHANGELOG.md) and the GitHub release notes, keep the docs
  site on the unaffected version (if reverting a promotion PR back to the prior
  published version while preparing a forward patch release, keep the newest
  dated `CHANGELOG.md` heading aligned with `README.md`,
  `recyclerview/README.md`, `adpf/README.md`, `layout-compiler/README.md`,
  and `website/versions.json` for `scripts/check_version_consistency.py`,
  and record the regression in the
  GitHub release notes and under `## [Unreleased]` or the incoming patch
  heading), and ship a forward patch release (`X.Y.(Z+1)`) through the full
  verified release pipeline.

## Security

### Adding a vulnerability allowlist entry

Open a PR that adds an entry to [`.security/allowlist.yaml`](.security/allowlist.yaml)
(see the schema in the file). Required fields: `cve`, `reason`, `owner`,
`expires`. CI rejects the PR if any field is missing or `expires` is in
the past.

### Running security checks locally

`scripts/ci-local.sh` runs the same action-pin, allowlist, vulnerability and
secret checks as CI. To run just the dependency scan, use
`bash scripts/osv-scan.sh -- .`. Set `OSV_SCANNER` to the OSV-Scanner binary
if it is installed outside your path. GitHub runs pull-request dependency
review and CodeQL.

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
