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
| `kotlin` | `2.4.21` | `examples/compose/gradle/libs.versions.toml` |
| `coroutinesStdlib` | `2.2.10` | `examples/compose/gradle/libs.versions.toml` |
| `coroutines` | `1.9.0` | `examples/compose/gradle/libs.versions.toml` |
| `composeBom` | `2026.12.00` | `examples/compose/gradle/libs.versions.toml` |
| `adpfNdk` | `CMake 3.22.1+ (ANDROID_STL=none, ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON; dynamic NDK via parchmentNdkVersion / ANDROID_NDK_LATEST_HOME / ANDROID_NDK_HOME)` | `adpf/build.gradle.kts` |

## Artifact compatibility table

| Artifact | Module | Distribution | `minSdk` | `compileSdk` | Java target | Kotlin floor / metadata | Runtime transitive dependencies | Native / 16 KB alignment |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `parchment` | `:library` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (pure Java) | Zero runtime dependencies (`androidx.annotation` is `compileOnly`) | None (pure Java) |
| `parchment-recyclerview` | `:recyclerview` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (pure Java) | `parchment`, `androidx.recyclerview:recyclerview:1.4.0`, `androidx.customview:customview-poolingcontainer:1.1.0` | None (pure Java) |
| `parchment-adpf` | `:adpf` | Maven Central (`3.1.0`) | `21` | `37` | `17` | None (Java + C11 JNI) | `parchment` (`androidx.annotation` is `compileOnly`) | C11 JNI (`ANDROID_STL=none`, `arm64-v8a`/`x86_64`/`armeabi-v7a`/`x86`, 16 KB ELF64 `Align 0x4000`, active on API 36+) |
| `parchment-layout-compiler` | `:layout-compiler` | Maven Central (`3.1.0`, plugin `mobi.parchment.layout-compiler`) | `N/A` | `N/A` | `17` | None (pure Java Gradle plugin) | Zero runtime dependencies (Gradle & AGP `9.5.3` compile-only APIs) | None (pure Java) |
| `parchment-coroutines` | `coroutines` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `21` | `37` | `17` | Kotlin `2.2` language/API (`kotlin-stdlib:2.2.10`), built with Kotlin `2.4.21` | `parchment`, `kotlin-stdlib:2.2.10`, `kotlinx-coroutines-core:1.9.0`, `kotlinx-coroutines-android:1.9.0` (`checks/consumers/coroutines.tsv`) | None (pure Kotlin) |
| `parchment-compose` | `compose` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) | `24` | `37.1` | `17` | Kotlin `2.4.21`, Compose BOM `2026.12.00` | `parchment`, Compose BOM `2026.12.00` (`runtime`, `ui`, `runtime-saveable`); zero `foundation`/`recyclerview`/`paging` (`checks/consumers/compose.tsv`) | None (pure Kotlin) |

## Tested consumer matrix

- **Upgrade compatibility emulators (`.github/workflows/upgrade.yml`):** Unmodified and
  recompiled Android consumer APKs (`checks/upgrade/`) verified across API **21**, **23**,
  **35**, and **37** covering both `:library` (`core`) and `:recyclerview` (`bridge`).
- **Android CI device shards (`.github/workflows/android-ci.yml`):** Instrumented tests
  and starter APK launch verification run on API **35** emulators across two shards with
  exact JUnit XML inventory verification.
- **Isolated offline consumer builds (`scripts/verify_consumer_archives.py` and
  `scripts/verify_compose_consumer.py`):**
  - Published artifacts (`parchment`, `parchment-recyclerview`, `parchment-adpf`,
    `parchment-layout-compiler` + Gradle plugin marker) verified in offline consumer builds.
  - `parchment-coroutines` verified across **both** Maven `.pom` and Gradle `.module`
    metadata with both the bundled Kotlin **2.2** consumer compiler (`mv=[2,2,0]`) and the
    current Kotlin **2.4.21** consumer compiler (`mv=[2,4,0]`).
  - `parchment-compose` verified across **both** Maven `.pom` and Gradle `.module`
    metadata, confirming compiled `invokestatic` bytecode calls and exact classpath graphs
    against `checks/consumers/compose.tsv` and `checks/consumers/coroutines.tsv`.
- **Native 16 KB page-size readiness (`:adpf`):** `scripts/check_maven_archives.py` verifies
  all four ABIs (`arm64-v8a`, `x86_64`, `armeabi-v7a`, `x86`), 16 KB power-of-two `PT_LOAD`
  alignment (`0x4000`) and mmap congruence on 64-bit ELF binaries, and zero stray `.so`
  libraries in pure-Java AARs.

## Upcoming staged artifacts

Planned companion modules such as a native Compose renderer module and an optional bill of
materials remain in development and are not published on Maven Central. They stay out of
published installation instructions and out of the verified compatibility table above until
their build scripts, consumer tests, and release verification gates are merged.
