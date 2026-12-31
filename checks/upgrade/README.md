# Android consumer upgrade checks

Compile Java and Kotlin clients against the published 2.4.0, 3.0.0, and 3.1.0 artifacts,
then replace Parchment under them. Run from the repository root with Python 3.11+,
JDK 21, the Android SDK, and the pinned NDK and CMake versions used by ADPF.

```sh
python3 -B -m unittest discover -s checks/upgrade -p '*_test.py'
python3 -Bu checks/upgrade/check.py --serial emulator-5554
```

Use a disposable test emulator. Pass `--serial` once per target. The check installs
each APK, runs the activity and removes its own fixture. It refuses to replace an
existing fixture. Omitting `--serial` builds all 34 APKs and runs the host tests only.
`--offline` selects cached Gradle dependencies. Robolectric also needs its
API 24, 35, 36 and 37 runtime images available locally when disconnected. Online Gradle invocations
retry boundedly (up to five attempts with bounded 30 s / 60 s backoff) when Maven Central
returns HTTP 429.

## What the check proves

| Phase | Java and Kotlin clients compiled against | Installed library |
| --- | --- | --- |
| `control-2.4.0` | 2.4.0 (`baseline` source set) | 2.4.0 |
| `binary-2.4.0` | Same 2.4.0 client AAR bytes as `control-2.4.0` | Staged candidate |
| `control-3.0.0` | 3.0.0 (`candidate` source sets) | 3.0.0 |
| `binary-3.0.0` | Same 3.0.0 client AAR bytes as `control-3.0.0` | Staged candidate |
| `control-3.1.0` | 3.1.0 (`candidate` and `v31` source sets) | 3.1.0 |
| `binary-3.1.0` | Same 3.1.0 client AAR bytes as `control-3.1.0` | Staged candidate |
| `source` | Staged candidate (`candidate` and `v31` source sets) | Staged candidate |

Each phase covers core alone and the AndroidX bridge with its transitive core
dependency. The 3.1.0 control, binary swap and source phases also build an independent
ADPF client with its transitive core dependency. The runner has no client sources.
It takes a frozen AAR containing the adapters, probes, activity and resources. It resolves Parchment independently. For every
debug and release compile and runtime classpath, the check validates the artifact
coordinates and the SHA-256 of the resolved files. The published digests in
[check.py](check.py) pin the Maven Central artifacts for `2.4.0`
(`parchment` `3785e72f3e6dfc2f1d878b0f7fe7d4be94cdeda780bd5d0cbdd021b46f166df7`,
`parchment-recyclerview` `31601a8be19eff47f57d7e02512f74ae985040f522fb9368c32c03fbc0d880e9`),
`3.0.0`
(`parchment` `98a4db2a13d6bf7a89dd4c17b9792b2ac1b00051df8de6bcb9d72a2352a607c9`,
`parchment-recyclerview` `66fc6d2e7f05ac957a788ccc7f5f9e6f24fb94ff7fbfd9b0a4541af07991a569`),
and `3.1.0`
(`parchment` `90c5c28d38b1a577b757c3ebd8fa29b2b682a8ab565cb72bdec1baa02d7d7dd9`,
`parchment-recyclerview` `9354ef59e2a0734d07ffb70475b6e50d53cda7611e506b6047ed569b8812441c`,
`parchment-adpf` `1f9eaa9aeb26de457d54385c3d0bd5d1c161b4674c5e57951af8348ec75e9a25`,
`parchment-layout-compiler` `db3d69dc10845539ae70d92be639e46a24ab32758a0ae250850dfd0d262af5ae`).
Keep these baselines fixed when changing a release version. Add a separate baseline
intentionally if the supported upgrade policy changes.

Each control runs the [frame delivery and cache tests](../../benchmark/README.md#when-a-frame-report-is-complete)
against its verified core AAR. Seven frame delivery tests run on API 35. Three
cache tests run on API 36. The Android host build runs the same ten cases with
the current library. Historical results go to
`benchmark/build/upgrade/<track>` to preserve the full host reports. Each control
requires a fresh report from both suites with every expected case passing.

The candidate comes from all four modules' local Maven tasks in an isolated temporary
repository. It uses POM resolution and the exact publication candidate from
`website/versions.json` with the `-local` suffix removed. Tag runs fail if that
version differs from the release tag. Parchment
dependencies are restricted to that repository in candidate builds. No release
credentials, tags or uploads to Maven Central are involved.

Both Java (`-Xlint:all,-options,-classfile -Werror`) and Kotlin
(`allWarningsAsErrors = true`) compile cleanly across all phases with zero AndroidX
compile dependencies on the `core` flavor:

- **2.4.0 binary & source compatibility (all 7 phases):**
  - Two-plane `ParallaxView` in RTL (assigned as `FrameLayout`, configured with
    `ParallaxOptions.Builder` and `ParallaxSceneMap`), asserting passive background
    hiding (`IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS`, `FOCUS_BLOCK_DESCENDANTS`,
    and `addChildrenForAccessibility` exclusion), `AccessibilityNodeInfo` collection and
    item metadata, `ACTION_ACCESSIBILITY_FOCUS`, and real background projection when the
    foreground scrolls.
  - Real touch-drag nested scrolling (`ACTION_DOWN`/`MOVE`/`UP`) verifying
    `onStartNestedScroll`, `onNestedPreScroll`, `onNestedScroll`, and `onStopNestedScroll`.
  - Rotation and dimension reflow (`360x256` to `256x360`, activity `recreate()`, and
    Robolectric `Configuration` orientation change) preserving layout geometry and
    visible anchor.
  - Data changes during an active fling (`ScrollState.settling` verified before mutation,
    followed by real animation frames settling cleanly to `ScrollState.idle`) for both
    mutable `BaseAdapter` (`notifyDataSetChanged()`) and `IncrementalAdapter` granular
    range and payload updates.
  - [Kotlin payload notifications](client/src/main/java/test/parchment/upgrade/PayloadChanges.kt)
    drive a Java adapter through a partial bind followed by a null-payload full bind.
    Both updates must reuse the same row without an unbind or release. Let Kotlin
    infer the type of `changes` from the method reference. Adding `@Nullable` to the
    payload of `notifyItemRangeChanged` changes that type to `PayloadChanges<Any?>`,
    which cannot be returned as `PayloadChanges<Any>`. Adding `@NonNull` rejects
    the [documented full-bind call](../../docs/ADAPTER_UPDATES.md).
  - Overscroll edge feedback (`OVER_SCROLL_ALWAYS`) pulled past start and end edges,
    drawn to a canvas while held, and released cleanly.
  - Horizontal `ListView`, horizontal `GridView`, and horizontal `PatternLayoutManager`
    in `LAYOUT_DIRECTION_RTL`.
  - Saved-state parcel round-trip across `StableLayoutManagerState` (`hasStableIds() == true`),
    positional `LayoutManagerState` (`hasStableIds() == false`), and `PatternLayoutManager`
    `onSaveInstanceState`/`onRestoreInstanceState`.
  - [Selection after invalidation](client/src/main/java/test/parchment/upgrade/SelectionInvalidation.kt).
    A Java adapter empties its data and calls `notifyDataSetInvalidated()`.
    Inside `onNothingSelected`, a Kotlin listener must already see an invalid
    position and row ID, a null item and a null view. Refilling the adapter
    leaves selection empty until the client selects the replacement row.
  - Dedicated Java-caller bytecode coverage for `ListView`, `GridView`, `GridPatternView`,
    `ParallaxView`, `SectionAdapter`, `AsyncListAdapter`, `IncrementalAdapter`,
    `OnItemGestureListener`, `RowLifecycle`, `ItemContentAdapter`, `NestedFlingConnection`,
    `PatternLayoutManager`, `PatternSnapHelper`, `AndroidXNestedFling`, and XML/programmatic
    `PooledRowLayout`.
- **3.0.0 binary & source compatibility (3.0.0, 3.1.0, and `source` phases):**
  - Multi-selection `CheckedItemsState` (`setMultiSelectEnabled`, `setItemChecked`)
    and `SectionScrubber.SavedState` parcel round-trip under Debug and R8 Release.
  - `ShelfStateStore` 3-arg `bind`, horizontal scroll, `saveState()` `Bundle` parcel
    round-trip, fresh `ShelfStateStore.restoreState()`, anchor restoration on a fresh
    `ListView`, and `forget()`.
  - `CollectionEdgeEffectFactory` verifying `Gravity.TOP` and `Gravity.BOTTOM`
    `EdgeEffect` creation, `onPull`, `draw`, and `onRelease`.
  - Opt-in logical RTL mirroring (`setUseLogicalDirection(true)`) asserting right-edge
    placement coordinates on horizontal `ListView`, `GridView`, and `PatternLayoutManager`.
  - XML-inflated 3.0.0 views (`MasonryGridView`, `JustifiedGridView`,
    `MaskedCarouselView`, `SectionScrubber`, and `RecyclerParallaxView` on `bridge`) under
    Debug and R8-minified, resource-shrunk Release.
- **3.1.0 Java and Kotlin clients (`control-3.1.0`, `binary-3.1.0`, and `source` phases)**
  - The core client binds a horizontal shelf with the four-argument `ShelfStateStore.bind`,
    calls `swapAdapter` with a compatible adapter, checks the new row width, then clears
    the adapter and checks that no children remain.
  - [Two working-range observers](client/src/v31Core/kotlin/test/parchment/upgrade/WorkingRangeOwnership.kt)
    receive the shelf’s visible range immediately. Closing one subscription twice leaves
    the other active. Only that observer receives the empty range when the shelf detaches.
  - The bridge client toggles `RecyclerParallaxView.isHardwareBackgroundPlaneEnabled`
    and checks that the plane stays inactive while the stage is detached.
  - The ADPF client installs a real sink, exercises a CPU hint, clears the sink and
    verifies that closing it twice and sending another hint leaves it inactive. Devices
    without a compatible Power HAL exercise the no-op path. Both APK variants
    must contain the exact four JNI libraries from the resolved ADPF AAR.
  - The core client toggles touch prediction, fling layer caching and the parallax
    hardware plane. It also reads the card corner radius from XML, toggles shader
    masking, and exercises blur and downsampled blur fallback on a software canvas.
  - The candidate runner calls the new GPU default methods on a client that only
    implements the original `WorkloadHintSink` method. This checks the callback
    arguments after desugaring and shrinking on devices.
- **Recompiled candidate clients (`source`)**
  - A pending asynchronous list is superseded by an empty submission. The client
    checks both terminal callbacks, selection observer removal, snap settings,
    GPU burst dispatch and programmatic reordering.
  - The bridge checks predictive animations after layout and while a scroll is pending.

### Layout compiler upgrade

The [compiler client](client/src/compiler/java/test/parchment/compiler/CompileRow.java)
resolves the compiler JAR through the plugin marker POM. Its Gradle task checks
the selected coordinate and SHA-256 before compilation. The 3.1.0 client generates
a row factory from XML. The Android core client includes the resulting factory
in its frozen AAR and uses it to warm a shared row pool with `AsyncPoolWarmer`.
The compiler JAR stays on the build host.

The binary check also runs the same JVM client class against the candidate compiler
JAR and checks that the generated source uses the label resource. The source phase
recompiles the JVM client and regenerates and exercises the Android factory.

### Kotlin overrides in the 3.1.0 core client

[StagedInputs.kt](client/src/v31Core/kotlin/test/parchment/upgrade/StagedInputs.kt)
compiles two forms of Kotlin overrides accepted by the published Java interfaces.
One client always supplies a parent and a prepared payload. The other accepts a
nullable parent for standalone pool warming and a nullable payload for binding.
The probes only pass null to implementations that can handle it.

[AdapterSwap.kt](client/src/v31Core/kotlin/test/parchment/upgrade/AdapterSwap.kt)
reads an installed adapter through both a concrete list and its generic base type.
It reads a selected view after layout, then verifies that clearing the adapter
removes the selection. It also exercises removal through the Kotlin property,
Java setter, and `swapAdapter`.

Keep the existing compile-only AndroidX annotations on these interfaces. Adding
`@Nullable` to the parent and payload parameters with either AndroidX or JSpecify
would break the first client's overrides when recompiled, even with unchanged JVM
descriptors. Applying `@NullMarked` without marking the optional inputs would
reject the second client's null calls and prevent adapter removal. Run the
published, binary-swap, and recompiled clients before revising these contracts.

### Host and device coverage

Robolectric runs the debug client and recreation tracker suites on API 24, 35 and 37
(48 host tests per surface: 6 in `UpgradeTest` and 42 in `RecreationTrackerTest`).
The device runner uses framework instrumentation (`Application.ActivityLifecycleCallbacks`
for recreation tracking so API 21/23 `callActivityOnDestroy` monitor notifications do not
capture the dying activity, and `UiAutomation` for accessibility focus) so API 21 does not
depend on the minimum SDK of a test framework. Before each probe, `device.py` clears
device logcat and captures crash/tombstone logcat lines automatically if instrumentation
fails. Each device runs 17 debug and 17 R8-minified, resource-shrunk APKs. All APKs
are disposable test applications signed with a debug key.

See [Kotlin companion upgrades](coexist/README.md) for four additional APKs
covering the frozen 3.1.0 core client and all three versionless Kotlin companions.
These APKs use the staged BOM and exercise POM-only and Gradle metadata-only
resolution on API 24 and later.

### Kotlin nullability control

After exercising the valid clients, the runner adds
[two invalid Kotlin calls](contracts/test/parchment/upgrade/InvalidNulls.kt)
to the temporary core client. A second compilation against the same staged AAR must reject
returning an optional workload hint sink as required and passing null for the working range
specification. Both diagnostics must come from the expected expressions. If a type becomes
a platform type, a diagnostic disappears and the check fails. The invalid source never enters
a shipped or installed APK.

## Consumer R8 / ProGuard rules

`library/consumer-rules.pro` uses `-keepclassmembers` rather than unconditional `-keep`
rules so unused Parchment widgets shrink away in consumer apps, explicitly retains
`Parcelable.Creator` on retained `mobi.parchment.**` saved-state classes (even when a
consumer does not apply `proguard-android-optimize.txt`), and adds
`-dontwarn androidx.annotation.**` for zero-AndroidX consumers because
`androidx.annotation` is `compileOnly`. `recyclerview/consumer-rules.pro` independently
retains XML inflation constructors for `PooledRowLayout` and `RecyclerParallaxView` when
referenced.

Empirical single-`ListView` consumer APK measurement (`isMinifyEnabled = true`,
`isShrinkResources = true`):

| Ruleset | APK bytes | `classes.dex` bytes | Parchment DEX classes | `CREATOR` without default PG |
| --- | ---: | ---: | ---: | --- |
| Previous (`-keep` / `-keepclasseswithmembers`) | 124,827 | 193,588 | 152 | Stripped (`0` surviving; failed R8 without `-dontwarn`) |
| Hardened (`-keepclassmembers` + `CREATOR` + `-dontwarn`) | 76,071 (-39.1%) | 99,600 (-48.6%) | 72 (-52.6%) | All retained saved-state `CREATOR` fields survive (`67,039` B APK, `81,340` B DEX) |

Under strict R8 without `proguard-android-optimize.txt`, a `PatternLayoutManager`-only
bridge consumer shrinks `PooledRowLayout` and `RecyclerParallaxView` completely (116,528 B
APK, 173,904 B DEX, 13 Parchment classes), while inflating both from XML retains all of
their XML constructors (124,168 B APK, 189,504 B DEX, 25 Parchment classes).

## Repeat the installed checks without rebuilding

Use a new output directory. The manifest captures the hashes and sizes of all
APKs plus the client and library inputs. Check the device serial and expected API
before running.

```sh
python3 -Bu checks/upgrade/check.py --output build/upgrade-apks
python3 -B checks/upgrade/device.py build/upgrade-apks --serial emulator-5554 --api 35
```

[Consumer upgrade](../../.github/workflows/upgrade.yml) shares those APKs across API
21, 23, 35 and 37 emulators with animations disabled, upgraded `cmdline-tools` for API
37's `37.0` AVD metadata, `device.py --prepare-avd` normalization of AVD target, RAM, and
VM heap floors before boot, and `device.py` screen wakeup, API-gated keyguard dismissal
(`wm dismiss-keyguard` on API 26+, `KEYCODE_MENU` on API 21–25), and stay-awake setup. It
runs on relevant pull requests and manual dispatch. The release workflow requires the same
checks before hardening.

These are representative compatibility tests. They do not exhaust the supported
API or measure rendering speed. Keep the signature review, signed publication
checks and broader Android input, focus and scrolling suites alongside them.
