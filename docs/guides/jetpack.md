# Choose a Jetpack integration

**Parchment 3.1.0 is on Maven Central.** For an app shipping today, use
[the published setup](../../README.md) and keep the Android adapter. You can
already embed a View with Compose's `AndroidView`. The three Kotlin libraries
and the [Parchment BOM](../../bom/README.md) below are **3.2.0 source previews**
available through local staging only.

| What does your screen render? | Choose | Device / compile SDK |
| --- | --- | --- |
| An existing Android adapter inside Compose | [`parchment-compose`](../../compose/README.md) hosts the View and preserves its adapter. Compose Foundation is optional. | 24+ / 37.1 |
| Composable rows or tiles | [`parchment-compose-native`](../../compose-native/README.md) lays out keyed items with Foundation `LazyLayout`. | 24+ / 37.1 |
| Android Views with Kotlin collectors or suspending scrolls | [`parchment-coroutines`](../../coroutines/README.md) adds extensions on the View. Compose is optional. | 21+ / 37 |

To compare the two Compose paths before changing an app, run the
[comparison gallery](../../examples/compose/README.md#run-the-gallery).
The [standalone Gradle build](../../examples/compose/settings.gradle.kts) resolves
the Kotlin projects and the matching Java core from this checkout.

## Try the preview in another app

Use the [build prerequisites](../../CONTRIBUTING.md#getting-set-up) and run
both commands from the Parchment root. They write to the same private Maven
directory. `3.2.0-local` keeps the preview separate from the published release.

```sh
./gradlew -PVERSION_NAME=3.2.0-local -Dmaven.repo.local="$PWD/build/dev-maven" \
    :library:publishToMavenLocal :bom:publishToMavenLocal
./gradlew -p examples/compose -PVERSION_NAME=3.2.0-local -Dmaven.repo.local="$PWD/build/dev-maven" \
    :parchment-compose:publishToMavenLocal :parchment-compose-native:publishToMavenLocal \
    :parchment-coroutines:publishToMavenLocal
```

In the app's `settings.gradle.kts`, add this repository to the existing
`dependencyResolutionManagement.repositories` block alongside `google()` and
`mavenCentral()`. Replace the path with the absolute directory from above.

```kotlin
maven {
    url = uri("/absolute/path/to/parchment/build/dev-maven")
    content { includeGroup("mobi.parchment") }
}
```

In the app module's `build.gradle.kts`, choose the library from the table.
This example assumes Compose is enabled and uses the native layouts.

```kotlin
dependencies {
    implementation(platform("mobi.parchment:parchment-bom:3.2.0-local"))
    implementation("mobi.parchment:parchment-compose-native")
}
```

The BOM constrains seven Parchment artifacts. Each Kotlin library brings in
core. Remove any forced `3.1.0` pin while testing. If your app also uses the
RecyclerView bridge or ADPF, add `:recyclerview:publishToMavenLocal` or
`:adpf:publishToMavenLocal` to the first command so the aligned version exists.
The Compose BOM and AndroidX Paging have separate versions. See the
[compatibility matrix](../COMPATIBILITY_MATRIX.md) for the tested toolchain.

## Move a screen in stages

1. **Keep the adapter.** Use a stable list or shelf ID and one
   [controller](../../compose/README.md#controllers-item-callbacks-and-prefetch)
   per mounted host. Keep that ID across recreation. Share a state store across
   shelves. Give each shelf a different ID.
2. **Move item content to Compose.** Keep the model's stable ID as the native
   item's `Long` key. Replace the adapter with an `items` block and hoist
   `rememberParchmentState()` per layout. If switching renderers mid-session,
   transfer a model ID and resolve its new index. Each renderer owns its saved
   state and measures its own pixel offsets.
3. **Check the boundaries.** For an app bar or pull-to-refresh parent, opt the
   [View host into nested scrolling](../../compose/README.md#shelf-state-and-same-axis-nested-scrolling).
   Native layouts use Compose nested scrolling directly. Test a fling into the
   first item, a keyboard resize and a return to a focused shelf.
   [Native host tests](../../compose-native/src/test/java/mobi/parchment/compose/lazy/interactions/NativeMaterial3PullToRefreshAndTopAppBarTest.kt)
   exercise parent handoff. The [Paging 3 guide](paging3.md) covers loading,
   placeholders and restoring the reading position across prepends.
