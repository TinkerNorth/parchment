# Parchment BOM (`:bom`)

The `:bom` module defines a pure constraints-only Gradle `java-platform` Bill of
Materials (`mobi.parchment:parchment-bom`) that aligns Parchment artifacts to a
single release version without introducing any direct transitive dependencies.

> **Source-staged pre-release.** `parchment-bom` is staged in this repository
> and is **not** yet published on Maven Central. Keep it out of published
> Stable installation instructions until maintainer signing and release
> promotion. See the [Artifact compatibility matrix](../docs/COMPATIBILITY_MATRIX.md).

## Usage

Import the platform in `dependencies` and omit explicit version numbers on the
Parchment artifacts you opt into (replace `<version>` with a locally staged
version such as `0.0.0-bom-test` when testing from source, or a published
release version once promoted):

```kotlin
// build.gradle.kts
dependencies {
    implementation(platform("mobi.parchment:parchment-bom:<version>"))
    implementation("mobi.parchment:parchment")
    implementation("mobi.parchment:parchment-recyclerview")
}
```

Because `bom/build.gradle.kts` intentionally omits
`javaPlatform.allowDependencies()`, `parchment-bom` publishes only dependency
constraints (`<dependencyManagement>` in Maven POMs and `dependencyConstraints`
in Gradle Module Metadata). Importing it never pulls unrequested optional
companions onto a consumer classpath.

## Aligned artifacts

Currently constrained in [`bom/build.gradle.kts`](build.gradle.kts):

| Coordinate | Role |
| --- | --- |
| `mobi.parchment:parchment` | Core pure-Java Android Views library (`:library`) |
| `mobi.parchment:parchment-recyclerview` | Optional AndroidX `RecyclerView` pattern bridge (`:recyclerview`) |
| `mobi.parchment:parchment-adpf` | Optional Android 16+ ADPF workload hint companion (`:adpf`) |
| `mobi.parchment:parchment-layout-compiler` | Optional build-time XML-to-`TypedViewFactory` Gradle plugin (`:layout-compiler`) |
| `mobi.parchment:parchment-compose` | Compose wrappers for Parchment Views |
| `mobi.parchment:parchment-compose-native` | Native Compose layouts and motion |
| `mobi.parchment:parchment-coroutines` | Coroutine and Flow APIs for Parchment Views |

All seven constraints use the candidate version. The three Kotlin companions
and the BOM are staged locally. The [stable installation guide](../README.md)
tracks the four artifacts already on Maven Central.

## Local staging and verification

Stage both Gradle builds in one temporary Maven repository and verify the
candidate with [`scripts/verify_bom_consumer.py`](../scripts/verify_bom_consumer.py):

```sh
python3 -B scripts/verify_bom_consumer.py
```

The verifier compiles all three Kotlin readers together with the six Android
libraries, once with Gradle Module Metadata (`.module`) and once with Maven POMs
(`.pom`). Separate configurations check the platform alone, the RecyclerView
bridge, ADPF and the compiler JAR. Each requests only the BOM by version.
To reuse an existing staging repository, pass `--repo-dir <path> --version <version>`.

Pass `--offline` to reuse cached Gradle dependencies, or run
[`scripts/check_bom_artifact.py`](../scripts/check_bom_artifact.py) against a
pre-staged release repository to validate that the BOM POM and `.module`
metadata declare zero direct dependencies and align every expected constraint.
