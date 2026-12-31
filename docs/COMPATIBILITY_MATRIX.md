# Artifact compatibility matrix

**Stable 3.1.0** provides the core, RecyclerView bridge, ADPF and layout compiler.
The **3.2.0 source preview** also stages the three Kotlin libraries and the BOM.
Distribution records what consumers can install today. SDKs, toolchain pins and
packaging checks describe this checkout. Run
`python3 -B scripts/check_compatibility_matrix.py` from the root to check the
pins, distribution, SDK levels and BOM membership against the build and site.

## Shared build toolchain

The root and `examples/compose` Gradle daemons use JDK 21. The Java target
below is the bytecode level. See the [build prerequisites](../CONTRIBUTING.md#getting-set-up)
for Android SDK, NDK and CMake setup.

| Key | Value | Source of truth |
| --- | --- | --- |
| `stableVersion` | `3.1.0` | `website/versions.json` |
| `gradle` | `9.9.4` | `gradle/wrapper/gradle-wrapper.properties` |
| `agp` | `9.5.3` | `gradle/libs.versions.toml` |
| `javaTarget` | `17` | `gradle/libs.versions.toml` |
| `kotlin` | `2.4.21` | `gradle/libs.versions.toml` |
| `coroutinesStdlib` | `2.2.21` | `gradle/libs.versions.toml` |
| `coroutines` | `1.11.0` | `gradle/libs.versions.toml` |
| `composeBom` | `2026.12.00` | `gradle/libs.versions.toml` |
| `adpfNdk` | `CMake 3.22.1+ (ANDROID_STL=none, ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON; dynamic NDK via parchmentNdkVersion / ANDROID_NDK_LATEST_HOME / ANDROID_NDK_HOME)` | `adpf/build.gradle.kts` |

## Artifact compatibility table

The Kotlin module names below identify source directories. Run their Gradle
tasks with `./gradlew -p examples/compose` and project paths `:parchment-coroutines`,
`:parchment-compose` and `:parchment-compose-native`. The layout compiler runs
on the build host. The BOM supplies metadata only.

| Artifact | Module | Distribution | `minSdk` | `compileSdk` | Java target | Kotlin floor / metadata | Runtime transitive dependencies | Native / 16 KB alignment |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `parchment` | `:library` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (pure Java) | Zero runtime dependencies (`androidx.annotation` is `compileOnly`) | None (pure Java) |
| `parchment-recyclerview` | `:recyclerview` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (pure Java) | `parchment`, `androidx.recyclerview:recyclerview:1.4.0`, `androidx.customview:customview-poolingcontainer:1.1.0` | None (pure Java) |
| `parchment-adpf` | `:adpf` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (Java + C11 JNI) | `parchment` (`androidx.annotation` is `compileOnly`) | C11 JNI (`ANDROID_STL=none`, `arm64-v8a`/`x86_64`/`armeabi-v7a`/`x86`, 16 KB ELF64 `Align 0x4000`, active on API 36+) |
| `parchment-layout-compiler` | `:layout-compiler` | Maven Central (`3.1.0`, plugin `mobi.parchment.layout-compiler`) | `N/A` | `N/A` | `17` | None (pure Java Gradle plugin) | Zero runtime dependencies (Gradle & AGP `9.5.3` compile-only APIs) | None (pure Java) |
| `parchment-coroutines` | `coroutines` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `21` | `37` | `17` | Kotlin `2.3` language/API (`kotlin-stdlib:2.2.21`), built with Kotlin `2.4.21` | `parchment`, `kotlin-stdlib:2.2.21`, `kotlinx-coroutines-core:1.11.0`, `kotlinx-coroutines-android:1.11.0` (`checks/consumers/coroutines.tsv`) | None (pure Kotlin) |
| `parchment-compose` | `compose` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `24` | `37.1` | `17` | Kotlin `2.4.21`, Compose BOM `2026.12.00` | `parchment`, `kotlin-stdlib:2.4.21`, Compose BOM `2026.12.00` (`runtime`, `ui`, `runtime-saveable`), `androidx.core:core:1.20.0`, `androidx.customview:customview-poolingcontainer:1.1.0` (`checks/consumers/compose.tsv`) | None (pure Kotlin) |
| `parchment-compose-native` | `compose-native` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `24` | `37.1` | `17` | Kotlin `2.4.21`, Compose BOM `2026.12.00` | `parchment`, `kotlin-stdlib:2.4.21`, Compose BOM `2026.12.00` (`runtime`, `ui`, `foundation`, `runtime-saveable`, `animation`) (`checks/consumers/compose-native.tsv`) | None (pure Kotlin) |
| `parchment-bom` | `:bom` | Source-staged (pre-release; not on Maven Central) | `N/A` | `N/A` | `N/A` | None (Gradle `java-platform` constraints-only BOM) | Version constraints for `parchment`, `parchment-recyclerview`, `parchment-adpf`, `parchment-layout-compiler`, `parchment-compose`, `parchment-compose-native`, and `parchment-coroutines` | None (metadata-only platform) |

## Tested consumer matrix

| Check | Test environment | What must pass |
| --- | --- | --- |
| [Binary and source upgrades](../checks/upgrade/README.md) | Robolectric API 24, 35 and 37. Emulators API 21, 23, 35 and 37. | Each emulator runs 34 APKs, split evenly between debug and R8 release. Freeze core and bridge clients against 2.4.0, 3.0.0 and 3.1.0, swap candidate binaries under them and recompile. Include ADPF from 3.1.0 and test the layout compiler and plugin marker on the host. |
| [Benchmark controls](../checks/upgrade/README.md) | Robolectric API 35 and 36 | Verify frame report completion on API 35 and card counts on API 36 against each of the three published core libraries. Android CI runs the same checks against the candidate. |
| [Kotlin coexistence](../checks/upgrade/coexist/README.md) | Robolectric API 24, 35 and 37. Emulators API 35 and 37. | Four more APKs run the same frozen 3.1.0 core client with the candidate BOM and three versionless Kotlin companions. Test debug and R8 release in both POM-only and Gradle metadata-only modes. Compose requires API 24+. |
| [Android CI](../.github/workflows/android-ci.yml) | Six API 35 emulator shards | Shards 0 and 5 run the Compose consumer, 1–4 run core, 1 also runs ADPF, 4 adds the sample journeys, and 5 adds Showcase and its cold launch. `scripts/android_reports.py` checks the merged JUnit XML against the expected tests. |

### Isolated consumers

- [Archive resolution](../scripts/verify_consumer_archives.py) checks sources
  and documentation through both Gradle `.module` and Maven `.pom` metadata
  offline. The compiler probe resolves the plugin marker, generates a row
  factory and compiles it against the staged core.
- [Coroutines and Compose](../scripts/verify_compose_consumer.py) run both
  metadata modes. The coroutines readers compile with AGP's bundled Kotlin
  2.2 compiler (`mv=[2,2,0]`, resolved stdlib `2.2.21`) and Kotlin 2.4.21
  (`mv=[2,4,0]`, stdlib `2.4.21`). The verifier compares both classpaths
  with [coroutines.tsv](../checks/consumers/coroutines.tsv). The Compose
  host reader checks bytecode calls and [compose.tsv](../checks/consumers/compose.tsv).
  `apkanalyzer` checks that Foundation, RecyclerView and Paging stay out of
  the host consumer APK.
- [Native Compose](../scripts/verify_compose_native_consumer.py) checks
  compiled calls and [compose-native.tsv](../checks/consumers/compose-native.tsv)
  in both metadata modes. Native Compose uses Foundation independently of
  the Compose host. It brings in neither the host, RecyclerView nor Paging.
- **The BOM must constrain exactly seven modules.** Each of the other
  artifacts in the table appears once at the same version in the POM and
  each Gradle platform variant. The BOM adds zero direct dependencies and
  has no binary, sources or documentation JAR. The compiler plugin marker
  and embedded lint rules are outside the constraint set.
  [The artifact check](../scripts/check_bom_artifact.py) validates the
  metadata. [The consumer check](../scripts/verify_bom_consumer.py) imports
  the platform alone, compiles all three Kotlin readers together and resolves
  the compiler JAR in a separate configuration.

### Archive checks in the source preview

| AAR source modules | ART `baseline-prof.txt` | Embedded `lint.jar` | R8 `proguard.txt` |
| --- | --- | --- | --- |
| `library`, `recyclerview` | Required | Required | Required |
| `compose`, `compose-native` | Required | Required | Required |
| `coroutines` | Required | Required | Required |
| `adpf` | Optional | Required | Required |

[`check_aar_extras.py`](../scripts/check_aar_extras.py) checks the five
required ART profiles and the [lint rules](../lint/README.md) in all six
AARs, including `:parchment-coroutines`. [`check_maven_archives.py`](../scripts/check_maven_archives.py)
checks the six consumer rules files against their sources.

- **Native packaging.** ADPF ships `arm64-v8a`, `x86_64`, `armeabi-v7a` and
  `x86`. The archive and [16 KB alignment checks](../scripts/check_16kb_alignment.py)
  cover 64-bit ELF `PT_LOAD` alignment and file offset congruence. The pure
  Java AARs must contain no native libraries.
- **Size and dependencies.** [Footprint budgets](../checks/budgets/footprint.json)
  cover the six AARs, compiler and lint JARs. `scripts/check_footprint_budgets.py`
  checks archive bytes, locked runtime dependencies and, where applicable,
  `d8` method counts and per-ABI native library sizes.
- **Kotlin API docs.** `scripts/check_kotlin_kdoc.py --strict --require-tags`
  checks public declarations and parameter, property and return tags in
  the three Kotlin libraries.

### Android TV and Google TV

The runtime libraries have no `androidx.leanback` or `androidx.tv` dependency.
On API 21+, the source preview covers D-pad and gamepad input, confirm, shoulder
and channel keys, sound effects, refresh-rate changes, and RecyclerView focus
alignment with pinned headers. Coroutines exposes `activePlaybackFocus` and
bounded `workingRangeEvents`. ADPF uses separate CPU and GPU hint paths on
supported API 36+ devices. On API 24+, the Compose libraries cover descendant
focus, pinned items, pivot scrolling, carousels, card decks and 3D controls.

The compiler generates TV layout attributes and lint checks for
`ParchmentTvBlocksDescendants` in apps declaring Leanback support. Robolectric
TV and emulator tests exercise focus and gamepad behavior. Physical remotes,
gamepads and TV TalkBack still require the
[manual accessibility protocol](testing/A5_HUMAN_ACCESSIBILITY_PROTOCOL.md).

## Release promotion boundary

The [release runbook](../CONTRIBUTING.md#preparing-a-release) distinguishes
local staging, the PR hardening dry run and maintainer publication.
Use `scripts/rehearse_release_gates.py --full` for all automated checks.
Diagnostic runs report partial coverage. Both modes leave signing,
publication, Stable promotion, physical cadence trials and human accessibility
review pending. Keep the Kotlin libraries and BOM out of Stable installation
examples until Central serves all eight modules and the compiler plugin marker
and maintainers approve promotion.
