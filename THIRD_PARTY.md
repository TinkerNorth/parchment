# Third-party attributions

The core `:library` (`mobi.parchment:parchment`) has no runtime dependencies.
Compile-time, optional companion, source-staged Jetpack/Lint, test, sample,
build, and documentation-site dependencies below are resolved at the versions
pinned in [`gradle/libs.versions.toml`](gradle/libs.versions.toml),
[`examples/compose/gradle/libs.versions.toml`](examples/compose/gradle/libs.versions.toml),
and [`website/package.json`](website/package.json).

## Core library (`:library`, compile-time only)

- **androidx.annotation** (Apache-2.0): nullability and threading annotations.
  `compileOnly`, so nothing is added to consumers' classpaths.

## Published companion modules (`:recyclerview`, `:adpf`, `:layout-compiler`)

- **`:recyclerview` (`mobi.parchment:parchment-recyclerview`):**
  - **androidx.recyclerview** (Apache-2.0): `RecyclerView` host and layout manager APIs.
  - **androidx.customview:customview-poolingcontainer** (Apache-2.0): pooling lifecycle notifications.
  - **androidx.paging** (`paging-runtime`, Apache-2.0): unit tests only.
- **`:adpf` (`mobi.parchment:parchment-adpf`):**
  - **androidx.annotation** (Apache-2.0, `compileOnly`).
  - Pure C11 JNI (`ANDROID_STL=none`, zero C++ STL runtime, linking only platform `libdl.so` and `libc.so`).
- **`:layout-compiler` (`mobi.parchment:parchment-layout-compiler`):**
  - **Android Gradle Plugin API** (`com.android.tools.build:gradle-api`, Apache-2.0, `compileOnly`); zero runtime transitive dependencies.

## Source-staged Jetpack and Lint modules (`:compose`, `:compose-native`, `:coroutines`, `:lint`, `examples/compose`)

- **Kotlin standard library and Kotlin Compose compiler plugin** (Apache-2.0).
- **kotlinx.coroutines** (`kotlinx-coroutines-core`, `kotlinx-coroutines-android`, Apache-2.0): Flow and suspend helpers in `:coroutines` and Compose tests.
- **Jetpack Compose** (`androidx.compose:compose-bom` — `runtime`, `ui`, `runtime-saveable`, plus `foundation` and `animation` in `:compose-native`, and `ui-tooling-preview` in `examples/compose/showcase`, Apache-2.0).
- **androidx.core:core**, **androidx.customview:customview-poolingcontainer**, and **androidx.activity:activity** (Apache-2.0): View interop, pooling lifecycle, and showcase host activity.
- **androidx.paging** (`paging-common`, `paging-runtime`, Apache-2.0): optional `checks/paging` fixture only.
- **Android Lint APIs** (`com.android.tools.lint:lint-api`, `lint-checks`, `lint`, `lint-tests`, Apache-2.0) and **Guava** (`com.google.guava:guava`, Apache-2.0, compile/test constraint): embedded `:lint` detectors and tests.
- **ktlint** / **ktlint-gradle** (MIT) and **Detekt** (Apache-2.0): Kotlin formatting and static analysis in `examples/compose`.

## Tests

- **JUnit 4** (EPL-1.0)
- **Robolectric** (MIT): JVM Android framework for unit tests.
- **AssertJ** (Apache-2.0)
- **androidx.test** `core`, `ext:junit`, `runner`, `rules`, and **Espresso** (Apache-2.0):
  instrumented test runner and utilities.
- **Gradle TestKit** (Apache-2.0): plugin tests in `:layout-compiler`.

## Sample apps (`:sample` and `examples/compose/showcase`)

The `:sample` app uses Glide for asynchronous image decoding and memory and disk caching. Its BSD and third-party notices ship with the app. [Glide license](sample/src/main/assets/licenses/Glide-LICENSE.txt)

Both `:sample` and `examples/compose/showcase` ship the coastal illustrations in
their APKs and use the Inter and Roboto Mono typefaces under the SIL Open Font
License 1.1 and colors from the MIT-licensed Nord palette. The notices ship
with the app.
[Inter license](sample/src/main/assets/licenses/Inter-OFL.txt) ·
[Roboto Mono license](sample/src/main/assets/licenses/RobotoMono-OFL.txt) ·
[Nord license](sample/src/main/assets/licenses/Nord-MIT.txt)

## Build

- **Android Gradle Plugin** (Apache-2.0)
- **Spotless** with **google-java-format** (Apache-2.0)
- **Gradle** (Apache-2.0) and the **Foojay toolchain resolver** (Apache-2.0)
- **Vanniktech Gradle Maven Publish Plugin** (Apache-2.0) builds and signs the Maven publication.

## Documentation website (`website/`)

Static site build, browser, accessibility, and asset tooling pinned in
`website/package-lock.json`:

- **Astro** (MIT), **markdown-it** (MIT), and **Vite** (MIT)
- **Prettier** and **prettier-plugin-astro** (MIT)
- **Playwright** (`@playwright/test`, Apache-2.0) and **axe-core** (`@axe-core/playwright`, MPL-2.0)
- **Sharp** (Apache-2.0) and **wawoff2** (MIT)
