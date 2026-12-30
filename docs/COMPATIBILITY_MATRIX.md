# Artifact compatibility matrix

This page records the verified build, runtime, and consumer compatibility floor for every
Parchment artifact in this repository. Values in the tables below are checked directly
against the version catalogs, module build scripts, and `website/versions.json` by
`scripts/check_compatibility_matrix.py`.

## Shared build toolchain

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

| Artifact | Module | Distribution | `minSdk` | `compileSdk` | Java target | Kotlin floor / metadata | Runtime transitive dependencies | Native / 16 KB alignment |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `parchment` | `:library` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (pure Java) | Zero runtime dependencies (`androidx.annotation` is `compileOnly`) | None (pure Java) |
| `parchment-recyclerview` | `:recyclerview` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (pure Java) | `parchment`, `androidx.recyclerview:recyclerview:1.4.0`, `androidx.customview:customview-poolingcontainer:1.1.0` | None (pure Java) |
| `parchment-adpf` | `:adpf` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (Java + C11 JNI) | `parchment` (`androidx.annotation` is `compileOnly`) | C11 JNI (`ANDROID_STL=none`, `arm64-v8a`/`x86_64`/`armeabi-v7a`/`x86`, 16 KB ELF64 `Align 0x4000`, active on API 36+) |
| `parchment-layout-compiler` | `:layout-compiler` | Maven Central (`3.1.0`, plugin `mobi.parchment.layout-compiler`) | `N/A` | `N/A` | `17` | None (pure Java Gradle plugin) | Zero runtime dependencies (Gradle & AGP `9.5.3` compile-only APIs) | None (pure Java) |
| `parchment-coroutines` | `coroutines` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `21` | `37` | `17` | Kotlin `2.3` language/API (`kotlin-stdlib:2.2.21`), built with Kotlin `2.4.21` | `parchment`, `kotlin-stdlib:2.2.21`, `kotlinx-coroutines-core:1.11.0`, `kotlinx-coroutines-android:1.11.0` (`checks/consumers/coroutines.tsv`) | None (pure Kotlin) |
| `parchment-compose` | `compose` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `24` | `37.1` | `17` | Kotlin `2.4.21`, Compose BOM `2026.12.00` | `parchment`, Compose BOM `2026.12.00` (`runtime`, `ui`, `runtime-saveable`), `androidx.core:core:1.20.0`, `androidx.customview:customview-poolingcontainer:1.1.0`; zero `foundation`/`recyclerview`/`paging` (`checks/consumers/compose.tsv`) | None (pure Kotlin) |
| `parchment-compose-native` | `compose-native` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `24` | `37.1` | `17` | Kotlin `2.4.21`, Compose BOM `2026.12.00` | `parchment`, Compose BOM `2026.12.00` (`runtime`, `ui`, `foundation`, `saveable`, `animation`); embeds `lint.jar` and `proguard.txt`; zero `parchment-compose`/`recyclerview`/`paging` (`checks/consumers/compose-native.tsv`) | None (pure Kotlin) |
| `parchment-bom` | `:bom` | Source-staged (pre-release; not on Maven Central) | `N/A` | `N/A` | `N/A` | None (Gradle `java-platform` constraints-only BOM) | Version constraints for `parchment`, `parchment-recyclerview`, `parchment-adpf`, `parchment-layout-compiler`, `parchment-compose`, `parchment-compose-native`, and `parchment-coroutines` | None (metadata-only platform) |

## Tested consumer matrix

- **Upgrade compatibility emulators (`.github/workflows/upgrade.yml`):** Unmodified and
  recompiled Android consumer APKs (`checks/upgrade/`) verified across API **21**, **23**,
  **35**, and **37** covering both `:library` (`core`) and `:recyclerview` (`bridge`) in a
  4-way parallel matrix (`2.4.0`, `3.0.0`, `3.1.0`, `source`).
- **Android CI device shards (`.github/workflows/android-ci.yml`):** Instrumented
  tests across `:library`, `:adpf`, `examples/compose`, and `:showcase`
  (`G1–G6`) plus Showcase APK cold-launch verification run on API **35** emulators across six
  parallel shards (4 `:library` + 2 Compose) with exact JUnit XML inventory verification.
- **Isolated offline consumer builds (`scripts/verify_consumer_archives.py`,
  `scripts/verify_compose_consumer.py`, `scripts/verify_compose_native_consumer.py`, and
  `scripts/verify_bom_consumer.py`):**
  - Published artifacts (`parchment`, `parchment-recyclerview`, `parchment-adpf`,
    `parchment-layout-compiler` + Gradle plugin marker) verified in offline consumer builds.
  - `parchment-coroutines` verified across **both** Maven `.pom` and Gradle `.module`
    metadata with both the bundled Kotlin **2.2** consumer compiler (`mv=[2,2,0]`) and the
    current Kotlin **2.4.21** consumer compiler (`mv=[2,4,0]`).
  - `parchment-compose` verified across **both** Maven `.pom` and Gradle `.module`
    metadata, confirming compiled `invokestatic` bytecode calls, zero Compose Foundation
    leakage, exact classpath graphs against `checks/consumers/compose.tsv` and
    `checks/consumers/coroutines.tsv`, and isolated non-launcher `checks/compose/apk`
    DEX purity via `apkanalyzer`.
  - `parchment-compose-native` verified across **both** Maven `.pom` and Gradle `.module`
    metadata, confirming compiled `invokestatic` bytecode calls, sibling zero-Foundation
    isolation, and exact classpath graphs against `checks/consumers/compose-native.tsv`.
  - `parchment-bom` verified via `scripts/check_bom_artifact.py` and
    `scripts/verify_bom_consumer.py` confirming a pure constraints-only `java-platform`
    publication with seven aligned constraints and zero direct dependencies.
    Both metadata formats compile the three Kotlin readers together and resolve
    the compiler JAR in a separate configuration.
- **AAR extras, footprint budgets, Kotlin KDoc, and offline rehearsal:**
  - `scripts/check_aar_extras.py` validates bundled ART `baseline-prof.txt` profiles in
    `library`, `recyclerview`, `compose`, `compose-native`, and `coroutines` and embedded Android Lint
    `lint.jar` (`lint/` composite build) in `library`, `recyclerview`, `adpf`, `compose`,
    `compose-native`, and `coroutines` (alongside consumer R8 `proguard.txt` rules in `library`,
    `recyclerview`, `adpf`, `coroutines`, `compose`, and `compose-native`).
  - `scripts/check_footprint_budgets.py` enforces empirical archive byte, `d8` DEX method,
    per-ABI native `.so`, and `gradle.lockfile` runtime dependency budgets across all eight
    modules (`checks/budgets/footprint.json`).
  - `scripts/check_kotlin_kdoc.py --strict` verifies complete KDoc coverage across all
    public Kotlin declarations in `coroutines`, `compose`, and `compose-native`.
  - `scripts/rehearse_release_gates.py` runs all automated offline release-readiness gates
    against a staged repository while explicitly reporting maintainer signing/publication,
    Stable docs promotion, physical hardware cadence trials, and manual TalkBack/Switch
    Access checks as pending.
- **Native 16 KB page-size readiness (`:adpf`):** `scripts/check_maven_archives.py` and
  `scripts/check_16kb_alignment.py` verify all four ABIs (`arm64-v8a`, `x86_64`,
  `armeabi-v7a`, `x86`), 16 KB power-of-two `PT_LOAD` alignment (`0x4000`) and mmap
  congruence on 64-bit ELF binaries, and zero stray `.so` libraries in pure-Java AARs.
- **Android TV & Google TV compatibility:** All eight artifacts support Android TV and
  Google TV form factors with zero `androidx.leanback` or `androidx.tv` runtime
  dependencies — covering `:library` (API 21+ D-pad, confirm/shoulder/channel keys,
  joystick/gamepad input, `SoundEffectConstants`, HDMI `Display.Mode` refresh-rate
  invalidation, and `saveLayer`-free GPU shading), `:recyclerview` (API 21+ smooth TV
  focus-keyline scrolling and pinned-header clearance), `:adpf` (API 21+ with split
  CPU/GPU Power HAL circuit breakers on API 36+), `:layout-compiler` (TV XML attribute
  codegen), `:lint` (Leanback manifest-gated `ParchmentTvBlocksDescendants` check),
  `:coroutines` (API 21+ `activePlaybackFocus` and bounded `workingRangeEvents`), and
  `:parchment-compose` / `:parchment-compose-native` (API 24+ `FOCUS_AFTER_DESCENDANTS`,
  `LazyLayoutPinnableItem`, `ParchmentPivotBringIntoViewSpec`, and 10-foot 3D/deck/carousel
  controls). Automated Robolectric TV (`w960dp-h540dp-land-television-xhdpi`) and emulator
  instrumented suites verify focus, gamepad, carousel, and 3D behavior; physical TV remote,
  gamepad, and TV TalkBack checks remain explicitly tracked under the manual
  [A5-HUMAN accessibility protocol](testing/A5_HUMAN_ACCESSIBILITY_PROTOCOL.md).

## Release promotion boundary

`parchment-coroutines`, `parchment-compose`, `parchment-compose-native`, and `parchment-bom`
are source-staged in this repository and are **not** yet published on Maven Central. They
remain out of published Stable (`3.1.0`) installation instructions until maintainer signing,
Maven Central publication, release tagging, and Stable documentation promotion are executed.
