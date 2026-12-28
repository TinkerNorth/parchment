# Try the source build

This version previews Parchment changes in source. For a published dependency, [add Parchment {{stable}} to an app](/guides/start/) or [keep an existing RecyclerView](/guides/bridge/).

Building a Compose screen? Stop after `git checkout --detach` below to [run the Compose Showcase](/next/guides/compose/#run-the-compose-showcase), explore [Parchment Native Compose](/next/guides/compose-native/), or [compare Views, AndroidView and native Compose examples](/next/guides/compose/).

## Run the matching app

Use the same revision for the sample app and your local dependencies. For Kotlin checks without a device, stop after `git checkout --detach` and [check the Kotlin libraries](/next/guides/compose/#check-the-kotlin-libraries).

To install the sample, use Android SDK 37, a JDK 17 or newer launcher and a connected Android device or emulator.

```sh
{{sampleCheckoutNext}}
```

Open **Layouts → Configure a grid** and rotate the device. Look for an extra column as the preview gets wider. [Explore the sizing rule](/next/guides/adaptive/).

## Test a feature from your own app

Use a separate checkout and try a local build in a development branch of your app. The following command stages core and the RecyclerView bridge under a local version in a dedicated directory. It leaves the published {{stable}} artifacts alone. The Compose and coroutines projects have their own source checks above.

```sh
./gradlew -PVERSION_NAME={{localVersion}} -Dmaven.repo.local="$PWD/build/dev-maven" \
    :library:publishToMavenLocal :recyclerview:publishToMavenLocal
```

In the consuming project's `settings.gradle.kts`, put the absolute path to that directory in your repositories. Restrict the local source to Parchment's Maven group.

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("/absolute/path/to/parchment/build/dev-maven")
            content { includeGroup("{{group}}") }
        }
    }
}
```

Set the app's `compileSdk` to at least 37. In the app module's `build.gradle.kts` choose the native library for a Parchment view.

```kotlin
dependencies {
    implementation("{{core}}:{{localVersion}}")
}
```

For a RecyclerView adapter, use `{{bridge}}:{{localVersion}}` instead. The bridge includes the matching core dependency. Both versions here are local labels. Remove the temporary repository and switch to a published coordinate before shipping your app.

Optional source-preview modules are also available in the same checkout: stage `:bom` alongside `:library` to test the `parchment-bom` alignment platform, stage `:adpf` to test unreleased changes to the `parchment-adpf` API 36+ ADPF workload hint companion, or include `layout-compiler` via `includeBuild("layout-compiler")` to test unreleased changes to the `mobi.parchment.layout-compiler` build-time XML codegen plugin (published releases of `parchment-adpf` and `mobi.parchment.layout-compiler` are also available on Maven Central).
