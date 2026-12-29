# Third-party attributions

The core `:library` has no external runtime dependencies. For a specific
module, start with the [dependency inventory](docs/third-party/inventory.md).
It lists exact versions and licenses for the direct and transitive entries in
the Gradle and website lockfiles, plus versioned libraries from the
[Gradle catalog](gradle/libs.versions.toml). Follow the lockfile links to
distinguish runtime dependencies from compiler, unit test and device test
inputs. Gradle locks cover only the configurations that enable locking.

## Android modules

[AndroidX](https://github.com/androidx/androidx), Android build tools,
Kotlin and [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines)
use Apache-2.0. The versions below describe this source tree.

| Module | Dependency and purpose |
| --- | --- |
| `:library` and `:adpf` | AndroidX Annotation 1.11.0 is `compileOnly`. The ADPF companion uses C11 JNI, the platform dynamic loader and libc, with `ANDROID_STL=none`. |
| `:recyclerview` | RecyclerView 1.4.0 supplies the public host APIs. CustomView PoolingContainer 1.1.0 supplies lifecycle callbacks. Paging Runtime 3.3.6 is a unit test dependency. |
| `:coroutines` | Kotlin stdlib 2.2.21 and coroutines Core 1.11.0 are API dependencies. Coroutines Android 1.11.0 supplies the main dispatcher. |
| `:compose` | Compose BOM 2026.12.00 selects Runtime, UI and Runtime Saveable 1.13.1. The View host also uses AndroidX Core 1.20.0 and PoolingContainer 1.1.0. |
| `:compose-native` | The same Compose BOM selects Runtime, UI, Runtime Saveable, Foundation and Animation 1.13.1. |
| `:layout-compiler` | Android Gradle Plugin API 9.5.3 is `compileOnly`. The [plugin lock](layout-compiler/gradle.lockfile) includes Kotlin tooling 2.2.10 and ASM 9.9 on the compile classpath. |
| `:lint` | Embedded detectors compile against Lint API and Checks 32.5.3. Lint and Lint Tests 32.5.3 run detector tests. The [build](lint/build.gradle.kts) constrains Guava to 33.8.0-jre. |
| `:bom` | [Seven constraints](bom/build.gradle.kts) align Parchment modules. The platform contains no third-party runtime code. |

Kotlin versions vary by classpath. The Compose builds use stdlib 2.4.21.
The RecyclerView and Views benchmark locks resolve 1.8.22, the Lint
compile lock resolves 2.2.10 and the sample uses the Kotlin BOM and stdlib
2.5.0. Coroutines 1.6.4 and 1.9.0 also occur transitively.

### Compiler and parser notices

- [ASM](https://asm.ow2.io/license.html) carries the
  [BSD-3-Clause notice](docs/third-party/asm.txt) of INRIA and France Telecom.
  Both compiler and Lint locks include `org.ow2.asm:asm:9.9`. Lint also
  includes `asm-tree` and `asm-commons` 9.9. The Paging, showcase and
  Compose benchmark JVM tests resolve all three at 9.11.1.
- The [Lint compile lock](lint/gradle.lockfile) includes
  `net.sf.kxml:kxml2:2.3.0`. Its [POM](https://central.sonatype.com/artifact/net.sf.kxml/kxml2)
  describes `org.kxml2` as BSD style and the `org.xmlpull.v1` API as public
  domain. Stefan Haustein's [source notices](docs/third-party/kxml2.txt)
  contain the MIT-style permission grant.

## Sample apps and website assets

The [sample](sample/build.gradle.kts) uses Glide 5.0.7 for image loading and
caching. Its [bundled license](sample/src/main/assets/licenses/Glide-LICENSE.txt)
covers Google's BSD terms, the Apache-2.0 disk cache, the MIT GIF decoder
and the separate GIF encoder and NeuQuant notices.

The sample and [Compose showcase](examples/compose/showcase/build.gradle.kts)
share the coastal artwork, fonts and colors. Both package the following
notices in `assets/licenses/`. The website's [asset build](website/scripts/assets.mjs)
converts the same fonts to WOFF2 and copies both font notices.

| Asset | Attribution | License |
| --- | --- | --- |
| Inter Regular and Semibold 4.001 | © 2016 The Inter Project Authors | [SIL OFL 1.1](sample/src/main/assets/licenses/Inter-OFL.txt) |
| Roboto Mono Semibold 3.001 | © 2015 The Roboto Mono Project Authors | [SIL OFL 1.1](sample/src/main/assets/licenses/RobotoMono-OFL.txt) |
| Nord palette | © 2016–present Sven Greb | [MIT](sample/src/main/assets/licenses/Nord-MIT.txt) |

## Tests, examples and benchmarks

- JVM tests use JUnit 4.13.2 (EPL-1.0), Hamcrest 1.3 (BSD-3-Clause),
  [AssertJ](https://github.com/assertj/assertj) 3.27.7 (Apache-2.0) and
  Robolectric 4.18.1 (MIT). Robolectric's `nativeruntime-dist-compat`
  1.0.20 has its own Apache-2.0 license. Gradle TestKit tests the layout plugin.
- [AndroidX Test](https://github.com/android/android-test) Core, Runner and
  Rules 1.7.0, Ext JUnit 1.3.0 and Espresso 3.7.0 use Apache-2.0.
  Compose tests also use UI Test JUnit4 and UI Test Manifest 1.13.1,
  Activity Compose 1.13.0 and Material 3 1.5.0.
- The showcase uses Activity 1.13.0 and UI Tooling Preview 1.13.1.
  The opt-in Compose benchmark uses Activity Compose and Coroutines
  Android 1.11.0. The Views benchmark uses RecyclerView 1.4.0.
  The Mosaic trial uses Activity and Foundation. The
  [Paging fixture](checks/paging/build.gradle.kts) uses Paging Common 3.3.6.
- The JVM test locks include Guava 33.7.2-jre or 33.8.0-jre, sqlite4java
  [1.0.392](https://repo.maven.apache.org/maven2/com/almworks/sqlite4java/sqlite4java/1.0.392/sqlite4java-1.0.392.pom)
  and Conscrypt 2.8.0 (Apache-2.0). See the inventory for the separate
  notices for ICU4J, Bouncy Castle and the Java EE annotations API.

## Build and analysis

- [Gradle and TestKit 9.9.4](gradle/wrapper/gradle-wrapper.properties),
  [Foojay toolchain resolver 1.0.0](https://github.com/gradle/foojay-toolchains),
  Android Gradle Plugin 9.5.3, Kotlin and Compose compiler plugins 2.4.21,
  Dokka 2.3.1 and Vanniktech Maven Publish 0.37.0 use Apache-2.0.
- Spotless 8.12.0, [google-java-format 2.0.0](https://github.com/google/google-java-format)
  and [Detekt 1.23.8](https://github.com/detekt/detekt) use Apache-2.0.
  [ktlint 1.5.0](https://github.com/ktlint/ktlint) and
  [ktlint-gradle 14.2.0](https://github.com/JLLeitschuh/ktlint-gradle) use MIT.

## Website tooling

The [website manifest](website/package.json) pins Astro 7.5.3, markdown-it
15.2.1, Vite 8.4.6, Prettier 3.10.3, prettier-plugin-astro 1.1.2 and
wawoff2 2.0.1 (MIT). Playwright 1.66.1 (Apache-2.0) runs browser tests
with `@axe-core/playwright` and axe-core 4.14.1 (MPL-2.0).

### Sharp and libvips

Sharp 0.35.6 (© 2013 Lovell Fuller and others, Apache-2.0) processes images
during the website build. The [npm lock](website/package-lock.json) includes
optional native and WebAssembly packages for multiple platforms. The site
serves the resulting images. These tools are outside the Android artifacts.

- [libvips](https://github.com/libvips/libvips) uses LGPL-2.1-or-later.
  The ten `@img/sharp-libvips-*` packages at 1.3.5 declare
  **LGPL-3.0-or-later**. The audited macOS arm64 package's `versions.json`
  identifies libvips 8.18.8. Its README lists each bundled library and license.
- The three `@img/sharp-win32-*` 0.35.6 packages declare
  `Apache-2.0 AND LGPL-3.0-or-later`. The `@img/sharp-wasm32` 0.35.6 package
  declares `Apache-2.0 AND LGPL-3.0-or-later AND MIT`.
- See the [packaging source](https://github.com/lovell/sharp-libvips),
  [native library notices](https://github.com/lovell/sharp-libvips/blob/main/THIRD-PARTY-NOTICES.md)
  and [GNU LGPL v3](https://spdx.org/licenses/LGPL-3.0-or-later.html). For an
  installed platform, use its package README and version manifest to
  identify the native components.

## Updating the inventory

Run `python3 -B scripts/check_third_party.py` from the repository root with
Python 3.11 or newer. The check runs offline. When a dependency changes, follow these steps.

1. Review the affected versions, scopes and upstream notices. For Maven
   artifacts, check the POM, its parent and the source or packaged licenses.
   Update [reviewed coordinates](docs/third-party/gradle-licenses.toml) for
   each added or removed version. npm license expressions come directly
   from the lockfile.
2. Update the summaries above, including independently configured build
   tools and assets. Check the notices in any affected app or website output.
3. Run `python3 -B scripts/check_third_party.py --write`, review the inventory
   diff and rerun the check. The generator rejects unreviewed Maven versions
   and missing npm license fields.
