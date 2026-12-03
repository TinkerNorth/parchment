# Third-party attributions

The library has no runtime dependencies. The compile-time, test, and sample
dependencies below are resolved from Maven Central and Google Maven at the
versions pinned in `gradle/libs.versions.toml`.

## Library and sample (compile-time only)

- **androidx.annotation** (Apache-2.0): nullability and threading annotations.
  `compileOnly`, so nothing is added to consumers' classpaths.

## Tests

- **JUnit 4** (EPL-1.0)
- **Robolectric** (MIT): JVM Android framework for the unit tests.
- **AssertJ** (Apache-2.0)
- **androidx.test** core, ext:junit, runner, rules, and Espresso (Apache-2.0):
  instrumented test runner and utilities.

## Sample app

The sample uses Glide for asynchronous image decoding and memory and disk caching. Its BSD and third-party notices ship with the app. [Glide license](sample/src/main/assets/licenses/Glide-LICENSE.txt)

The sample ships its coastal illustrations in the APK. It uses the Inter and
Roboto Mono typefaces under the SIL Open Font License 1.1 and colors from the
MIT-licensed Nord palette. The notices ship with the app.
[Inter license](sample/src/main/assets/licenses/Inter-OFL.txt) ·
[Roboto Mono license](sample/src/main/assets/licenses/RobotoMono-OFL.txt) ·
[Nord license](sample/src/main/assets/licenses/Nord-MIT.txt)

## Build

- **Android Gradle Plugin** (Apache-2.0)
- **Spotless** with **google-java-format** (Apache-2.0)
- **Gradle** (Apache-2.0) and the **Foojay toolchain resolver** (Apache-2.0)
- **Vanniktech Gradle Maven Publish Plugin** (Apache-2.0) builds and signs the Maven publication.
