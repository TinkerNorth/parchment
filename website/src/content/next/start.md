# Try the source build

This version previews Parchment changes in source. For a published dependency, [add Parchment 2.4.0 to an app](/guides/start/) or [keep an existing RecyclerView](/guides/bridge/).

## Run the matching app

The gallery revision below includes the new layout code and the sample changes in [PR #207](https://github.com/TinkerNorth/parchment/pull/207). Install Android SDK 37, use a JDK 17 or newer launcher, and connect an Android device or start an emulator.

```sh
git clone https://github.com/TinkerNorth/parchment.git
cd parchment
git fetch origin 0ef323559b2a89351eee2abadfde0d6f7b04f76c
git checkout --detach 0ef323559b2a89351eee2abadfde0d6f7b04f76c
./gradlew :sample:installDebug
```

Open **Layouts → Configure a grid** and rotate the device. Look for an extra column as the preview gets wider. [Explore the sizing rule](/next/guides/adaptive/).

## Test a feature from your own app

Use a separate checkout and try a local build in a development branch of your app. The following command stages both artifacts under a distinct local version in a dedicated directory. It leaves the published 2.4.0 artifacts alone.

```sh
./gradlew -PVERSION_NAME=2.5.0-local -Dmaven.repo.local="$PWD/build/dev-maven" \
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
            content { includeGroup("mobi.parchment") }
        }
    }
}
```

Set the app's `compileSdk` to at least 37. In the app module's `build.gradle.kts` choose the native library for a Parchment view.

```kotlin
dependencies {
    implementation("mobi.parchment:parchment:2.5.0-local")
}
```

For AndroidX use `mobi.parchment:parchment-recyclerview:2.5.0-local` instead. The bridge includes the matching core dependency. Both versions here are local labels. Remove the temporary repository and switch to a published coordinate before shipping your app.
