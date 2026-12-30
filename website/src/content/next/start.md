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

To try the XML layout compiler from source, add `includeBuild("/absolute/path/to/parchment/layout-compiler")` to the consuming project's `pluginManagement` block in `settings.gradle.kts`. Point it at the same checkout you used to stage core. In the Android module's `plugins` block, apply `id("mobi.parchment.layout-compiler")` without a version.

For API 36+ workload hints, stage the optional `:adpf` module. Published releases of `parchment-adpf` and `mobi.parchment.layout-compiler` are also available on Maven Central.

## Try the preview in another app

To try the Kotlin libraries, use JDK 21 and Android SDK platforms 37 and 37.1. Run both commands from the root of the [matching checkout](#run-the-matching-app). The first stages core and the Parchment BOM. The second stages the three Kotlin libraries in the same private Maven directory.

```sh
./gradlew -PVERSION_NAME={{localVersion}} -Dmaven.repo.local="$PWD/build/dev-maven" \
    :library:publishToMavenLocal :bom:publishToMavenLocal
./gradlew -p examples/compose -PVERSION_NAME={{localVersion}} -Dmaven.repo.local="$PWD/build/dev-maven" \
    :parchment-compose:publishToMavenLocal :parchment-compose-native:publishToMavenLocal \
    :parchment-coroutines:publishToMavenLocal
```

Use the [local repository settings above](#test-a-feature-from-your-own-app). In the app module, add `implementation(platform("{{group}}:parchment-bom:{{localVersion}}"))` and remove any forced `{{stable}}` version. [Choose the library for your screen](/next/guides/compose/#choose-between-views-and-compose) and add it under `{{group}}` without a version. For instance, use `implementation("{{group}}:parchment-compose-native")` for composable rows. Both Compose libraries need Compose enabled and compile SDK 37.1. The coroutines library also works with Views alone on compile SDK 37.

The BOM aligns seven Parchment artifacts. If your app uses the RecyclerView bridge or ADPF, also stage `:recyclerview:publishToMavenLocal` or `:adpf:publishToMavenLocal` in the first command. AndroidX Paging and the Compose BOM have their own versions.
