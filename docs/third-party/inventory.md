# Third-party dependency inventory

See [third-party attributions](../../THIRD_PARTY.md) for scope, source notices
and review instructions. Regenerate with `python3 scripts/check_third_party.py --write`.

## Gradle

| Lockfile | Coordinates | Empty configurations |
| --- | ---: | --- |
| [adpf/gradle.lockfile](../../adpf/gradle.lockfile) | 0 | debugRuntimeClasspath, releaseRuntimeClasspath |
| [benchmark/gradle.lockfile](../../benchmark/gradle.lockfile) | 28 | — |
| [checks/mosaic-trial/gradle.lockfile](../../checks/mosaic-trial/gradle.lockfile) | 90 | — |
| [checks/paging/gradle.lockfile](../../checks/paging/gradle.lockfile) | 126 | — |
| [compose/gradle.lockfile](../../compose/gradle.lockfile) | 80 | — |
| [compose-native/gradle.lockfile](../../compose-native/gradle.lockfile) | 90 | — |
| [coroutines/gradle.lockfile](../../coroutines/gradle.lockfile) | 6 | — |
| [examples/compose/benchmark-compose/gradle.lockfile](../../examples/compose/benchmark-compose/gradle.lockfile) | 129 | — |
| [examples/compose/gradle.lockfile](../../examples/compose/gradle.lockfile) | 125 | — |
| [examples/compose/settings-gradle.lockfile](../../examples/compose/settings-gradle.lockfile) | 0 | incomingCatalogForLibs0 |
| [examples/compose/showcase/gradle.lockfile](../../examples/compose/showcase/gradle.lockfile) | 147 | — |
| [layout-compiler/gradle.lockfile](../../layout-compiler/gradle.lockfile) | 10 | runtimeClasspath |
| [library/gradle.lockfile](../../library/gradle.lockfile) | 0 | debugRuntimeClasspath, releaseRuntimeClasspath |
| [lint/gradle.lockfile](../../lint/gradle.lockfile) | 29 | runtimeClasspath |
| [lint/settings-gradle.lockfile](../../lint/settings-gradle.lockfile) | 0 | incomingCatalogForLibs0 |
| [recyclerview/gradle.lockfile](../../recyclerview/gradle.lockfile) | 28 | — |
| [sample/gradle.lockfile](../../sample/gradle.lockfile) | 47 | — |
| [settings-gradle.lockfile](../../settings-gradle.lockfile) | 0 | incomingCatalogForLibs0 |

Each directory identifies the lockfile above. Follow it for the exact compile,
runtime or test configuration. The label `catalog` marks explicit version
pins in the [library catalog](../../gradle/libs.versions.toml).
Versionless Compose aliases take their versions from the locked graph.

| Maven coordinate | Reviewed license or notice | Lock directories and pins |
| --- | --- | --- |
| `androidx.activity:activity-compose:1.13.0` | Apache-2.0 | examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, catalog |
| `androidx.activity:activity-ktx:1.13.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.activity:activity-ktx:1.7.0` | Apache-2.0 | compose, compose-native, examples/compose |
| `androidx.activity:activity:1.13.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, catalog |
| `androidx.activity:activity:1.7.0` | Apache-2.0 | compose, compose-native, examples/compose |
| `androidx.activity:activity:1.7.2` | Apache-2.0 | sample |
| `androidx.annotation:annotation-experimental:1.4.0` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.annotation:annotation-experimental:1.4.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.annotation:annotation-jvm:1.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.annotation:annotation-jvm:1.8.1` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.annotation:annotation:1.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.annotation:annotation:1.11.0` | Apache-2.0 | catalog |
| `androidx.annotation:annotation:1.8.1` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.arch.core:core-common:2.2.0` | Apache-2.0 | benchmark, checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, recyclerview, sample |
| `androidx.arch.core:core-runtime:2.2.0` | Apache-2.0 | benchmark, checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, recyclerview, sample |
| `androidx.autofill:autofill:1.0.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.collection:collection-jvm:1.4.2` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.collection:collection-jvm:1.6.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.collection:collection-ktx:1.6.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.collection:collection:1.4.2` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.collection:collection:1.6.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.animation:animation-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.animation:animation-core-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.animation:animation-core:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.animation:animation:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.foundation:foundation-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.foundation:foundation-layout-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.foundation:foundation-layout:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.foundation:foundation:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.material3:material3-android:1.5.0` | Apache-2.0 | examples/compose |
| `androidx.compose.material3:material3-ripple-android:1.5.0` | Apache-2.0 | examples/compose |
| `androidx.compose.material3:material3-ripple:1.5.0` | Apache-2.0 | examples/compose |
| `androidx.compose.material3:material3:1.5.0` | Apache-2.0 | examples/compose |
| `androidx.compose.material:material-ripple-android:1.13.1` | Apache-2.0 | examples/compose |
| `androidx.compose.material:material-ripple:1.13.1` | Apache-2.0 | examples/compose |
| `androidx.compose.runtime:runtime-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.runtime:runtime-annotation-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.runtime:runtime-annotation:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.runtime:runtime-retain-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.runtime:runtime-retain:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.runtime:runtime-saveable-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.runtime:runtime-saveable:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.runtime:runtime:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-geometry-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-geometry:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-graphics-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-graphics:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-test-android:1.13.1` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-test-junit4-android:1.13.1` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-test-junit4:1.13.1` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-test-manifest:1.13.1` | Apache-2.0 | examples/compose/showcase |
| `androidx.compose.ui:ui-test:1.13.1` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-text-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-text:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-tooling-preview-android:1.13.1` | Apache-2.0 | examples/compose/showcase |
| `androidx.compose.ui:ui-tooling-preview:1.13.1` | Apache-2.0 | examples/compose/showcase |
| `androidx.compose.ui:ui-unit-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-unit:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-util-android:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui-util:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose.ui:ui:1.13.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.compose:compose-bom:2026.12.00` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, catalog |
| `androidx.concurrent:concurrent-futures-ktx:1.2.0` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `androidx.concurrent:concurrent-futures:1.1.0` | Apache-2.0 | benchmark, checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, recyclerview, sample |
| `androidx.concurrent:concurrent-futures:1.2.0` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `androidx.core:core-ktx:1.13.0` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.core:core-ktx:1.19.0` | Apache-2.0 | compose-native, examples/compose/benchmark-compose |
| `androidx.core:core-ktx:1.20.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, examples/compose, examples/compose/showcase |
| `androidx.core:core-viewtree:1.0.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.core:core:1.13.0` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.core:core:1.19.0` | Apache-2.0 | compose-native, examples/compose/benchmark-compose |
| `androidx.core:core:1.20.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, examples/compose, examples/compose/showcase, catalog |
| `androidx.customview:customview-poolingcontainer:1.0.0` | Apache-2.0 | benchmark, compose-native, examples/compose/benchmark-compose |
| `androidx.customview:customview-poolingcontainer:1.1.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, examples/compose, examples/compose/showcase, recyclerview, sample, catalog |
| `androidx.customview:customview:1.0.0` | Apache-2.0 | benchmark, examples/compose, recyclerview, sample |
| `androidx.emoji2:emoji2:1.7.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.exifinterface:exifinterface:1.3.6` | Apache-2.0 | sample |
| `androidx.fragment:fragment:1.6.1` | Apache-2.0 | sample |
| `androidx.graphics:graphics-path:1.1.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.graphics:graphics-shapes-android:1.0.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.graphics:graphics-shapes:1.0.1` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.interpolator:interpolator:1.0.0` | Apache-2.0 | benchmark, checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, recyclerview, sample |
| `androidx.lifecycle:lifecycle-common-java8:2.10.0` | Apache-2.0 | examples/compose |
| `androidx.lifecycle:lifecycle-common-jvm:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-common:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-common:2.6.2` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.lifecycle:lifecycle-livedata-core:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-livedata-core:2.6.2` | Apache-2.0 | sample |
| `androidx.lifecycle:lifecycle-livedata:2.6.2` | Apache-2.0 | sample |
| `androidx.lifecycle:lifecycle-process:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-runtime-android:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-runtime-compose-android:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-runtime-compose:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-runtime-ktx-android:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-runtime-ktx:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-runtime:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-runtime:2.6.2` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.lifecycle:lifecycle-viewmodel-android:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-viewmodel-savedstate-android:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-viewmodel-savedstate:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-viewmodel-savedstate:2.6.2` | Apache-2.0 | sample |
| `androidx.lifecycle:lifecycle-viewmodel:2.10.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.lifecycle:lifecycle-viewmodel:2.6.2` | Apache-2.0 | sample |
| `androidx.loader:loader:1.0.0` | Apache-2.0 | sample |
| `androidx.navigationevent:navigationevent-android:1.1.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.navigationevent:navigationevent-compose-android:1.1.0` | Apache-2.0 | examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.navigationevent:navigationevent-compose:1.1.0` | Apache-2.0 | examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.navigationevent:navigationevent:1.1.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.paging:paging-common-android:3.3.6` | Apache-2.0 | checks/paging |
| `androidx.paging:paging-common:3.3.6` | Apache-2.0 | checks/paging, catalog |
| `androidx.paging:paging-runtime:3.3.6` | Apache-2.0 | catalog |
| `androidx.profileinstaller:profileinstaller:1.3.1` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.profileinstaller:profileinstaller:1.4.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.recyclerview:recyclerview:1.4.0` | Apache-2.0 | benchmark, examples/compose, recyclerview, sample, catalog |
| `androidx.savedstate:savedstate-android:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.savedstate:savedstate-compose-android:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.savedstate:savedstate-compose:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.savedstate:savedstate-ktx:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.savedstate:savedstate:1.2.1` | Apache-2.0 | sample |
| `androidx.savedstate:savedstate:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.startup:startup-runtime:1.1.1` | Apache-2.0 | benchmark, checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, recyclerview, sample |
| `androidx.test.espresso:espresso-core:3.7.0` | Apache-2.0 | examples/compose, examples/compose/showcase, catalog |
| `androidx.test.espresso:espresso-idling-resource:3.7.0` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.test.ext:junit:1.3.0` | Apache-2.0 | examples/compose, examples/compose/showcase, catalog |
| `androidx.test.services:storage:1.6.0` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `androidx.test:core:1.7.0` | Apache-2.0 | examples/compose, examples/compose/showcase, catalog |
| `androidx.test:monitor:1.8.0` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.test:rules:1.7.0` | Apache-2.0 | catalog |
| `androidx.test:runner:1.7.0` | Apache-2.0 | examples/compose, examples/compose/showcase, catalog |
| `androidx.tracing:tracing:1.0.0` | Apache-2.0 | benchmark, recyclerview, sample |
| `androidx.tracing:tracing:1.2.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.vectordrawable:vectordrawable-animated:1.1.0` | Apache-2.0 | sample |
| `androidx.vectordrawable:vectordrawable:1.1.0` | Apache-2.0 | sample |
| `androidx.versionedparcelable:versionedparcelable:1.1.1` | Apache-2.0 | benchmark, checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, recyclerview, sample |
| `androidx.viewpager:viewpager:1.0.0` | Apache-2.0 | sample |
| `androidx.window:window-core-android:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.window:window-core:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `androidx.window:window:1.5.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `com.almworks.sqlite4java:sqlite4java:1.0.392` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `com.android.tools.build:gradle-api:9.5.3` | Apache-2.0 | layout-compiler, catalog |
| `com.android.tools.build:gradle-common-api:9.5.3` | Apache-2.0 | layout-compiler |
| `com.android.tools.build:gradle:9.5.3` | Apache-2.0 | catalog |
| `com.android.tools.build:manifest-merger:32.5.3` | Apache-2.0 | lint |
| `com.android.tools.external.com-intellij:intellij-core:32.5.3` | Apache-2.0 | lint |
| `com.android.tools.external.com-intellij:kotlin-compiler:32.5.3` | Apache-2.0 | lint |
| `com.android.tools.external.org-jetbrains:uast:32.5.3` | Apache-2.0 | lint |
| `com.android.tools.layoutlib:layoutlib-api:32.5.3` | Apache-2.0 | lint |
| `com.android.tools.lint:lint-api:32.5.3` | Apache-2.0 | lint |
| `com.android.tools.lint:lint-checks:32.5.3` | Apache-2.0 | lint |
| `com.android.tools.lint:lint-model:32.5.3` | Apache-2.0 | lint |
| `com.android.tools:annotations:32.5.3` | Apache-2.0 | lint |
| `com.android.tools:common:32.5.3` | Apache-2.0 | lint |
| `com.android.tools:repository:32.5.3` | Apache-2.0 | lint |
| `com.android.tools:sdk-common:32.5.3` | Apache-2.0 | lint |
| `com.android.tools:sdklib:32.5.3` | Apache-2.0 | lint |
| `com.github.bumptech.glide:annotations:5.0.7` | [Glide notices](../../sample/src/main/assets/licenses/Glide-LICENSE.txt) | sample |
| `com.github.bumptech.glide:disklrucache:5.0.7` | [Glide notices](../../sample/src/main/assets/licenses/Glide-LICENSE.txt) | sample |
| `com.github.bumptech.glide:gifdecoder:5.0.7` | [Glide notices](../../sample/src/main/assets/licenses/Glide-LICENSE.txt) | sample |
| `com.github.bumptech.glide:glide:5.0.7` | [Glide notices](../../sample/src/main/assets/licenses/Glide-LICENSE.txt) | sample, catalog |
| `com.google.auto.value:auto-value-annotations:1.11.1` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `com.google.code.findbugs:jsr305:3.0.2` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `com.google.errorprone:error_prone_annotations:2.30.0` | Apache-2.0 | examples/compose |
| `com.google.errorprone:error_prone_annotations:2.50.0` | Apache-2.0 | examples/compose/benchmark-compose, examples/compose/showcase |
| `com.google.errorprone:error_prone_annotations:2.52.0` | Apache-2.0 | checks/paging, lint |
| `com.google.guava:failureaccess:1.0.3` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase, lint |
| `com.google.guava:guava:33.7.2-jre` | Apache-2.0 | examples/compose/benchmark-compose, examples/compose/showcase |
| `com.google.guava:guava:33.8.0-jre` | Apache-2.0 | checks/paging, lint |
| `com.google.guava:listenablefuture:1.0` | Apache-2.0 | benchmark, checks/mosaic-trial, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, recyclerview, sample |
| `com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase, lint |
| `com.google.j2objc:j2objc-annotations:3.1` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase, lint |
| `com.google.testparameterinjector:test-parameter-injector:1.25` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `com.ibm.icu:icu4j:79.1` | [Unicode-3.0](https://raw.githubusercontent.com/unicode-org/icu/maint/maint-79/LICENSE) | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `com.vanniktech:gradle-maven-publish-plugin:0.37.0` | Apache-2.0 | catalog |
| `commons-io:commons-io:2.16.1` | Apache-2.0 | lint |
| `io.gitlab.arturbosch.detekt:detekt-cli:1.23.8` | Apache-2.0 | catalog |
| `javax.annotation:javax.annotation-api:1.3.2` | [CDDL + GPLv2 with Classpath exception](https://github.com/javaee/javax.annotation/blob/master/LICENSE) | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `javax.inject:javax.inject:1` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `junit:junit:4.13.2` | EPL-1.0 | checks/paging, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase, catalog |
| `net.sf.kxml:kxml2:2.3.0` | [kxml2 and XmlPull](kxml2.txt) | lint |
| `org.assertj:assertj-core:3.27.7` | Apache-2.0 | catalog |
| `org.bouncycastle:bc-jdk18on-bom:1.86.2` | [Bouncy Castle Licence](https://www.bouncycastle.org/licence.html) | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.bouncycastle:bcprov-jdk18on:1.86` | [Bouncy Castle Licence](https://www.bouncycastle.org/licence.html) | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.conscrypt:conscrypt-openjdk-uber:2.8.0` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.hamcrest:hamcrest-core:1.3` | BSD-3-Clause | checks/paging, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `org.hamcrest:hamcrest-library:1.3` | BSD-3-Clause | examples/compose, examples/compose/showcase |
| `org.jetbrains.dokka:dokka-gradle-plugin:2.3.1` | Apache-2.0 | catalog |
| `org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.4.21` | Apache-2.0 | catalog |
| `org.jetbrains.kotlin:kotlin-bom:2.5.0` | Apache-2.0 | sample, catalog |
| `org.jetbrains.kotlin:kotlin-build-tools-api:2.2.10` | Apache-2.0 | layout-compiler |
| `org.jetbrains.kotlin:kotlin-gradle-plugin-annotations:2.2.10` | Apache-2.0 | layout-compiler |
| `org.jetbrains.kotlin:kotlin-gradle-plugin-api:2.2.10` | Apache-2.0 | layout-compiler |
| `org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21` | Apache-2.0 | catalog |
| `org.jetbrains.kotlin:kotlin-gradle-plugins-bom:2.2.10` | Apache-2.0 | layout-compiler |
| `org.jetbrains.kotlin:kotlin-native-utils:2.2.10` | Apache-2.0 | layout-compiler |
| `org.jetbrains.kotlin:kotlin-reflect:2.2.10` | Apache-2.0 | lint |
| `org.jetbrains.kotlin:kotlin-stdlib-common:1.8.22` | Apache-2.0 | benchmark, recyclerview |
| `org.jetbrains.kotlin:kotlin-stdlib-common:2.5.0` | Apache-2.0 | sample |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.2.10` | Apache-2.0 | lint |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.5.0` | Apache-2.0 | sample |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.2.10` | Apache-2.0 | lint |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.5.0` | Apache-2.0 | sample |
| `org.jetbrains.kotlin:kotlin-stdlib:1.8.22` | Apache-2.0 | benchmark, recyclerview |
| `org.jetbrains.kotlin:kotlin-stdlib:2.2.10` | Apache-2.0 | lint |
| `org.jetbrains.kotlin:kotlin-stdlib:2.2.21` | Apache-2.0 | coroutines, catalog |
| `org.jetbrains.kotlin:kotlin-stdlib:2.4.21` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlin:kotlin-stdlib:2.5.0` | Apache-2.0 | sample |
| `org.jetbrains.kotlin:kotlin-tooling-core:2.2.10` | Apache-2.0 | layout-compiler |
| `org.jetbrains.kotlin:kotlin-util-io:2.2.10` | Apache-2.0 | layout-compiler |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, coroutines, examples/compose/benchmark-compose, catalog |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.6.4` | Apache-2.0 | benchmark, recyclerview, sample |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0` | Apache-2.0 | compose, compose-native, examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.11.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, coroutines, examples/compose/benchmark-compose |
| `org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.6.4` | Apache-2.0 | benchmark, recyclerview, sample |
| `org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.9.0` | Apache-2.0 | compose, compose-native, examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.11.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, coroutines, examples/compose/benchmark-compose |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.6.4` | Apache-2.0 | benchmark, recyclerview, sample |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0` | Apache-2.0 | compose, compose-native, examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, coroutines, examples/compose/benchmark-compose, catalog |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.6.4` | Apache-2.0 | benchmark, recyclerview, sample |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0` | Apache-2.0 | compose, compose-native, examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test-jvm:1.9.0` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0` | Apache-2.0 | examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-serialization-bom:1.7.3` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.7.3` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `org.jetbrains.kotlinx:kotlinx-serialization-core:1.7.3` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `org.jetbrains:annotations:13.0` | Apache-2.0 | benchmark, lint, recyclerview, sample |
| `org.jetbrains:annotations:23.0.0` | Apache-2.0 | checks/mosaic-trial, checks/paging, compose, compose-native, coroutines, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `org.jlleitschuh.gradle:ktlint-gradle:14.2.0` | MIT | catalog |
| `org.jspecify:jspecify:1.0.0` | Apache-2.0 | checks/mosaic-trial, compose, compose-native, examples/compose/benchmark-compose, examples/compose, examples/compose/showcase |
| `org.jspecify:jspecify:1.0.1` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase, lint |
| `org.ow2.asm:asm-commons:9.11.1` | [BSD-3-Clause](asm.txt) | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.ow2.asm:asm-commons:9.9` | [BSD-3-Clause](asm.txt) | lint |
| `org.ow2.asm:asm-tree:9.11.1` | [BSD-3-Clause](asm.txt) | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.ow2.asm:asm-tree:9.9` | [BSD-3-Clause](asm.txt) | lint |
| `org.ow2.asm:asm:9.11.1` | [BSD-3-Clause](asm.txt) | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.ow2.asm:asm:9.9` | [BSD-3-Clause](asm.txt) | layout-compiler, lint |
| `org.robolectric:annotations:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:junit:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:nativeruntime-dist-compat:1.0.20` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:nativeruntime:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:pluginapi:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:plugins-maven-dependency-resolver:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:resources:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:robolectric:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase, catalog |
| `org.robolectric:sandbox:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:shadowapi:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:shadows-framework:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:utils-reflector:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.robolectric:utils:4.18.1` | MIT | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |
| `org.yaml:snakeyaml:2.7` | Apache-2.0 | checks/paging, examples/compose/benchmark-compose, examples/compose/showcase |

## Website

The [npm lockfile](../../website/package-lock.json) lists 336 external
package locations, including nested and optional platform packages. Counts
combine matching locations. License expressions come from the lockfile.

| Package | Version | License | Dependency | Locations |
| --- | --- | --- | --- | ---: |
| `@astrojs/compiler-binding` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-android-arm64` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-android-arm64` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-darwin-arm64` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-darwin-arm64` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-darwin-x64` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-darwin-x64` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-arm64-gnu` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-arm64-gnu` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-arm64-musl` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-arm64-musl` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-x64-gnu` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-x64-gnu` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-x64-musl` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-linux-x64-musl` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-wasm32-wasi` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-wasm32-wasi` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-win32-arm64-msvc` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-win32-arm64-msvc` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-win32-x64-msvc` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-binding-win32-x64-msvc` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/compiler-rs` | 0.5.3 | MIT | transitive | 1 |
| `@astrojs/compiler-rs` | 0.6.0 | MIT | transitive | 1 |
| `@astrojs/internal-helpers` | 0.14.1 | MIT | transitive | 1 |
| `@astrojs/markdown-satteri` | 0.5.1 | MIT | transitive | 1 |
| `@astrojs/prism` | 4.1.2 | MIT | transitive | 1 |
| `@astrojs/runtime` | 0.1.5 | MIT | transitive | 1 |
| `@astrojs/telemetry` | 3.4.2 | MIT | transitive | 1 |
| `@astrojs/vite-plugin-astro` | 0.1.8 | MIT | transitive | 1 |
| `@axe-core/playwright` | 4.14.1 | MPL-2.0 | direct dev | 1 |
| `@babel/helper-string-parser` | 7.29.17 | MIT | transitive | 1 |
| `@babel/helper-validator-identifier` | 7.29.17 | MIT | transitive | 1 |
| `@babel/parser` | 7.29.19 | MIT | transitive | 1 |
| `@babel/types` | 7.29.18 | MIT | transitive | 1 |
| `@bruits/satteri-android-arm64` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-darwin-arm64` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-darwin-x64` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-freebsd-x64` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-linux-arm64-gnu` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-linux-arm64-musl` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-linux-x64-gnu` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-linux-x64-musl` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-wasm32-wasi` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-win32-arm64-msvc` | 0.11.7 | MIT | transitive | 1 |
| `@bruits/satteri-win32-x64-msvc` | 0.11.7 | MIT | transitive | 1 |
| `@capsizecss/unpack` | 4.0.1 | MIT | transitive | 1 |
| `@clack/core` | 1.6.0 | MIT | transitive | 1 |
| `@clack/prompts` | 1.9.0 | MIT | transitive | 1 |
| `@emnapi/core` | 1.11.1 | MIT | transitive | 1 |
| `@emnapi/core` | 1.11.3 | MIT | transitive | 1 |
| `@emnapi/core` | 2.0.0-beta.3 | MIT | transitive | 1 |
| `@emnapi/runtime` | 1.11.1 | MIT | transitive | 1 |
| `@emnapi/runtime` | 1.11.3 | MIT | transitive | 2 |
| `@emnapi/runtime` | 2.0.0-beta.3 | MIT | transitive | 1 |
| `@emnapi/wasi-threads` | 1.2.2 | MIT | transitive | 1 |
| `@emnapi/wasi-threads` | 1.2.3 | MIT | transitive | 1 |
| `@emnapi/wasi-threads` | 2.2.0 | MIT | transitive | 1 |
| `@img/colour` | 1.1.0 | MIT | transitive | 1 |
| `@img/sharp-darwin-arm64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-darwin-x64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-freebsd-wasm32` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-libvips-darwin-arm64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-darwin-x64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linux-arm` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linux-arm64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linux-ppc64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linux-riscv64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linux-s390x` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linux-x64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linuxmusl-arm64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-libvips-linuxmusl-x64` | 1.3.5 | LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-linux-arm` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-linux-arm64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-linux-ppc64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-linux-riscv64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-linux-s390x` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-linux-x64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-linuxmusl-arm64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-linuxmusl-x64` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-wasm32` | 0.35.6 | Apache-2.0 AND LGPL-3.0-or-later AND MIT | transitive | 1 |
| `@img/sharp-webcontainers-wasm32` | 0.35.6 | Apache-2.0 | transitive | 1 |
| `@img/sharp-win32-arm64` | 0.35.6 | Apache-2.0 AND LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-win32-ia32` | 0.35.6 | Apache-2.0 AND LGPL-3.0-or-later | transitive | 1 |
| `@img/sharp-win32-x64` | 0.35.6 | Apache-2.0 AND LGPL-3.0-or-later | transitive | 1 |
| `@jridgewell/sourcemap-codec` | 1.6.0 | MIT | transitive | 1 |
| `@napi-rs/wasm-runtime` | 1.3.0 | MIT | transitive | 1 |
| `@oslojs/encoding` | 1.1.0 | MIT | transitive | 1 |
| `@oxc-project/types` | 0.163.0 | MIT | transitive | 2 |
| `@oxc-project/types` | 0.164.0 | MIT | transitive | 1 |
| `@playwright/test` | 1.66.1 | Apache-2.0 | direct dev | 1 |
| `@prettier/parse-srcset` | 3.1.0 | MIT | transitive | 1 |
| `@rolldown/binding-android-arm-eabi` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-android-arm-eabi` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-android-arm64` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-android-arm64` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-darwin-arm64` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-darwin-arm64` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-darwin-x64` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-darwin-x64` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-freebsd-x64` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-freebsd-x64` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-linux-arm-gnueabihf` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-linux-arm-gnueabihf` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-linux-arm64-gnu` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-linux-arm64-gnu` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-linux-arm64-musl` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-linux-arm64-musl` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-linux-ppc64-gnu` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-linux-ppc64-gnu` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-linux-s390x-gnu` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-linux-s390x-gnu` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-linux-x64-gnu` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-linux-x64-gnu` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-linux-x64-musl` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-linux-x64-musl` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-openharmony-arm64` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-openharmony-arm64` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-wasm32-wasi` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-wasm32-wasi` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-win32-arm64-msvc` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-win32-arm64-msvc` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/binding-win32-x64-msvc` | 1.5.1 | MIT | transitive | 2 |
| `@rolldown/binding-win32-x64-msvc` | 1.6.0 | MIT | transitive | 1 |
| `@rolldown/pluginutils` | 1.1.2 | MIT | transitive | 1 |
| `@shikijs/core` | 4.8.2 | MIT | transitive | 1 |
| `@shikijs/engine-javascript` | 4.8.2 | MIT | transitive | 1 |
| `@shikijs/engine-oniguruma` | 4.8.2 | MIT | transitive | 1 |
| `@shikijs/langs` | 4.8.2 | MIT | transitive | 1 |
| `@shikijs/primitive` | 4.8.2 | MIT | transitive | 1 |
| `@shikijs/themes` | 4.8.2 | MIT | transitive | 1 |
| `@shikijs/types` | 4.8.2 | MIT | transitive | 1 |
| `@shikijs/vscode-textmate` | 10.1.0 | MIT | transitive | 1 |
| `@tybys/wasm-util` | 0.10.5 | MIT | transitive | 1 |
| `@types/estree` | 1.0.11 | MIT | transitive | 1 |
| `@types/estree-jsx` | 1.0.5 | MIT | transitive | 1 |
| `@types/hast` | 3.0.5 | MIT | transitive | 1 |
| `@types/mdast` | 4.0.4 | MIT | transitive | 1 |
| `@types/nlcst` | 2.0.3 | MIT | transitive | 1 |
| `@types/unist` | 3.0.3 | MIT | transitive | 1 |
| `@ungap/structured-clone` | 1.4.1 | ISC | transitive | 1 |
| `am-i-vibing` | 0.5.0 | MIT | transitive | 1 |
| `anymatch` | 3.1.3 | ISC | transitive | 1 |
| `argparse` | 2.0.1 | Python-2.0 | transitive | 1 |
| `argparse` | 3.0.4 | PSF-2.0 | transitive | 1 |
| `aria-query` | 5.3.2 | Apache-2.0 | transitive | 1 |
| `astro` | 7.5.3 | MIT | direct | 1 |
| `axe-core` | 4.14.1 | MPL-2.0 | transitive | 1 |
| `axobject-query` | 4.1.0 | Apache-2.0 | transitive | 1 |
| `bail` | 2.0.2 | MIT | transitive | 1 |
| `boolbase` | 2.0.0 | ISC | transitive | 1 |
| `ccount` | 2.0.1 | MIT | transitive | 1 |
| `character-entities-html4` | 2.1.0 | MIT | transitive | 1 |
| `character-entities-legacy` | 3.0.0 | MIT | transitive | 1 |
| `chokidar` | 5.0.0 | MIT | transitive | 1 |
| `ci-info` | 4.5.0 | MIT | transitive | 1 |
| `clsx` | 2.1.1 | MIT | transitive | 1 |
| `comma-separated-tokens` | 2.0.3 | MIT | transitive | 1 |
| `commander` | 11.1.0 | MIT | transitive | 1 |
| `common-ancestor-path` | 2.0.0 | BlueOak-1.0.0 | transitive | 1 |
| `cookie` | 2.0.2 | MIT | transitive | 1 |
| `cookie-es` | 1.2.3 | MIT | transitive | 1 |
| `crossws` | 0.3.5 | MIT | transitive | 1 |
| `css-select` | 7.0.0 | BSD-2-Clause | transitive | 1 |
| `css-tree` | 2.2.1 | MIT | transitive | 1 |
| `css-tree` | 3.2.1 | MIT | transitive | 1 |
| `css-what` | 8.1.0 | BSD-2-Clause | transitive | 1 |
| `csso` | 5.0.5 | MIT | transitive | 1 |
| `defu` | 6.1.7 | MIT | transitive | 1 |
| `dequal` | 2.0.3 | MIT | transitive | 1 |
| `destr` | 2.0.5 | MIT | transitive | 1 |
| `detect-libc` | 2.1.2 | Apache-2.0 | transitive | 1 |
| `devalue` | 6.0.4 | MIT | transitive | 1 |
| `devlop` | 1.1.0 | MIT | transitive | 1 |
| `diff` | 9.0.0 | BSD-3-Clause | transitive | 1 |
| `dom-serializer` | 3.2.0 | MIT | transitive | 1 |
| `domelementtype` | 3.0.0 | BSD-2-Clause | transitive | 1 |
| `domhandler` | 6.0.1 | BSD-2-Clause | transitive | 1 |
| `domutils` | 4.1.2 | BSD-2-Clause | transitive | 1 |
| `dset` | 3.1.4 | MIT | transitive | 1 |
| `entities` | 8.1.0 | BSD-2-Clause | transitive | 1 |
| `entities` | 9.0.0 | BSD-2-Clause | transitive | 1 |
| `es-module-lexer` | 3.0.5 | MIT | transitive | 1 |
| `esrap` | 2.4.2 | MIT | transitive | 1 |
| `extend` | 3.0.2 | MIT | transitive | 1 |
| `fast-string-truncated-width` | 3.0.3 | MIT | transitive | 1 |
| `fast-string-width` | 3.0.2 | MIT | transitive | 1 |
| `fast-wrap-ansi` | 0.2.4 | MIT | transitive | 1 |
| `fdir` | 6.5.0 | MIT | transitive | 1 |
| `flattie` | 1.1.1 | MIT | transitive | 1 |
| `fnv1a-64` | 0.1.2 | MIT | transitive | 1 |
| `fontace` | 0.4.1 | MIT | transitive | 1 |
| `fontkitten` | 1.0.3 | MIT | transitive | 1 |
| `fsevents` | 2.3.3 | MIT | transitive | 1 |
| `get-tsconfig` | 5.0.0-beta.7 | MIT | transitive | 1 |
| `github-slugger` | 2.0.0 | ISC | transitive | 1 |
| `h3` | 1.15.11 | MIT | transitive | 1 |
| `hast-util-to-html` | 9.0.7 | MIT | transitive | 1 |
| `hast-util-whitespace` | 3.0.0 | MIT | transitive | 1 |
| `html-escaper` | 3.0.3 | MIT | transitive | 1 |
| `html-void-elements` | 3.0.0 | MIT | transitive | 1 |
| `http-cache-semantics` | 4.3.0 | BSD-2-Clause | transitive | 1 |
| `iron-webcrypto` | 1.2.1 | MIT | transitive | 1 |
| `is-docker` | 4.0.0 | MIT | transitive | 1 |
| `is-plain-obj` | 4.1.0 | MIT | transitive | 1 |
| `jsonc-parser` | 3.3.1 | MIT | transitive | 1 |
| `lightningcss` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-android-arm64` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-darwin-arm64` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-darwin-x64` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-freebsd-x64` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-linux-arm-gnueabihf` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-linux-arm64-gnu` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-linux-arm64-musl` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-linux-x64-gnu` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-linux-x64-musl` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-win32-arm64-msvc` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `lightningcss-win32-x64-msvc` | 1.33.0 | MPL-2.0 | transitive | 1 |
| `linkify-it` | 6.1.2 | MIT | transitive | 1 |
| `lru-cache` | 11.6.0 | BlueOak-1.0.0 | transitive | 1 |
| `magic-string` | 1.5.3 | MIT | transitive | 1 |
| `magicast` | 0.5.5 | MIT | transitive | 1 |
| `markdown-it` | 15.2.1 | MIT | direct | 1 |
| `mdast-util-to-hast` | 13.2.2 | MIT | transitive | 1 |
| `mdn-data` | 2.0.28 | CC0-1.0 | transitive | 1 |
| `mdn-data` | 2.27.1 | CC0-1.0 | transitive | 1 |
| `mdurl` | 2.1.0 | MIT | transitive | 1 |
| `micromark-util-character` | 2.1.1 | MIT | transitive | 1 |
| `micromark-util-encode` | 2.0.1 | MIT | transitive | 1 |
| `micromark-util-sanitize-uri` | 2.0.1 | MIT | transitive | 1 |
| `micromark-util-symbol` | 2.0.1 | MIT | transitive | 1 |
| `micromark-util-types` | 2.0.3 | MIT | transitive | 1 |
| `mri` | 1.2.0 | MIT | transitive | 1 |
| `mrmime` | 2.0.1 | MIT | transitive | 1 |
| `nanoid` | 3.3.20 | MIT | transitive | 1 |
| `napi-windows-process-start-time` | 0.1.0 | MIT | transitive | 1 |
| `neotraverse` | 1.0.2 | MIT | transitive | 1 |
| `nlcst-to-string` | 4.0.0 | MIT | transitive | 1 |
| `node-fetch-native` | 1.6.7 | MIT | transitive | 1 |
| `node-mock-http` | 1.0.5 | MIT | transitive | 1 |
| `normalize-path` | 3.0.0 | MIT | transitive | 1 |
| `nth-check` | 3.0.1 | BSD-2-Clause | transitive | 1 |
| `obug` | 3.0.0 | MIT | transitive | 1 |
| `ofetch` | 1.5.1 | MIT | transitive | 1 |
| `oniguruma-parser` | 0.12.2 | MIT | transitive | 1 |
| `oniguruma-to-es` | 4.3.6 | MIT | transitive | 1 |
| `p-limit` | 7.3.3 | MIT | transitive | 1 |
| `p-queue` | 10.0.0 | MIT | transitive | 1 |
| `package-manager-detector` | 1.10.0 | MIT | transitive | 1 |
| `piccolore` | 0.1.3 | ISC | transitive | 1 |
| `picocolors` | 1.1.1 | ISC | transitive | 1 |
| `picomatch` | 2.3.2 | MIT | transitive | 1 |
| `picomatch` | 4.0.7 | MIT | transitive | 1 |
| `playwright` | 1.66.1 | Apache-2.0 | transitive | 1 |
| `playwright-core` | 1.66.1 | Apache-2.0 | transitive | 1 |
| `postcss` | 8.5.35 | MIT | transitive | 1 |
| `prettier` | 3.10.3 | MIT | direct dev | 1 |
| `prettier-plugin-astro` | 1.1.2 | MIT | direct dev | 1 |
| `prismjs` | 1.30.0 | MIT | transitive | 1 |
| `process-ancestry` | 0.1.0 | MIT | transitive | 1 |
| `property-information` | 7.2.0 | MIT | transitive | 1 |
| `punycode.js` | 2.3.1 | MIT | transitive | 1 |
| `radix3` | 1.1.2 | MIT | transitive | 1 |
| `readdirp` | 5.1.1 | MIT | transitive | 1 |
| `regex` | 6.1.0 | MIT | transitive | 1 |
| `regex-recursion` | 6.0.2 | MIT | transitive | 1 |
| `regex-utilities` | 2.3.0 | MIT | transitive | 1 |
| `resolve-pkg-maps` | 1.0.0 | MIT | transitive | 1 |
| `retext-smartypants` | 6.2.0 | MIT | transitive | 1 |
| `rolldown` | 1.5.1 | MIT | transitive | 2 |
| `rolldown` | 1.6.0 | MIT | transitive | 1 |
| `s.color` | 0.0.15 | MIT | transitive | 1 |
| `sass-formatter` | 0.8.0 | MIT | transitive | 1 |
| `satteri` | 0.11.7 | MIT | transitive | 1 |
| `sax` | 1.6.1 | BlueOak-1.0.0 | transitive | 1 |
| `semver` | 7.8.6 | ISC | transitive | 1 |
| `sharp` | 0.35.6 | Apache-2.0 | direct dev | 1 |
| `shiki` | 4.8.2 | MIT | transitive | 1 |
| `sisteransi` | 2.0.1 | MIT | transitive | 1 |
| `smol-toml` | 1.9.1 | BSD-3-Clause | transitive | 1 |
| `source-map-js` | 1.3.0 | BSD-3-Clause | transitive | 1 |
| `space-separated-tokens` | 2.0.2 | MIT | transitive | 1 |
| `stringify-entities` | 4.0.5 | MIT | transitive | 1 |
| `suf-log` | 2.5.3 | MIT | transitive | 1 |
| `svgo` | 4.1.0 | MIT | transitive | 1 |
| `tiny-inflate` | 1.0.3 | MIT | transitive | 1 |
| `tinyclip` | 1.0.3 | MIT | transitive | 1 |
| `tinyexec` | 1.5.1 | MIT | transitive | 1 |
| `tinyglobby` | 0.2.17 | MIT | transitive | 1 |
| `tinyps` | 0.5.2 | MIT | transitive | 1 |
| `trim-lines` | 3.0.1 | MIT | transitive | 1 |
| `trough` | 2.2.0 | MIT | transitive | 1 |
| `tslib` | 2.9.1 | 0BSD | transitive | 1 |
| `uc.micro` | 3.0.0 | MIT | transitive | 1 |
| `ufo` | 1.6.4 | MIT | transitive | 1 |
| `ultrahtml` | 1.7.0 | MIT | transitive | 1 |
| `uncrypto` | 0.1.3 | MIT | transitive | 1 |
| `undici` | 8.14.1 | MIT | transitive | 1 |
| `unified` | 11.0.5 | MIT | transitive | 1 |
| `unifont` | 1.1.0 | MIT | transitive | 1 |
| `unist-util-is` | 6.0.1 | MIT | transitive | 1 |
| `unist-util-position` | 5.0.0 | MIT | transitive | 1 |
| `unist-util-stringify-position` | 4.0.0 | MIT | transitive | 1 |
| `unist-util-visit` | 5.2.0 | MIT | transitive | 1 |
| `unist-util-visit-parents` | 6.1.0 | MIT | transitive | 1 |
| `unstorage` | 1.17.6 | MIT | transitive | 1 |
| `verkit` | 0.5.0 | MIT | transitive | 1 |
| `vfile` | 6.0.3 | MIT | transitive | 1 |
| `vfile-message` | 4.0.4 | MIT | transitive | 1 |
| `vite` | 8.4.6 | MIT | direct dev | 1 |
| `vitefu` | 1.1.4 | MIT | transitive | 1 |
| `wawoff2` | 2.0.1 | MIT | direct dev | 1 |
| `xxhash-wasm` | 1.1.0 | MIT | transitive | 1 |
| `yaml` | 2.9.1 | ISC | transitive | 1 |
| `yocto-queue` | 1.2.2 | MIT | transitive | 1 |
| `zod` | 4.6.7 | MIT | transitive | 1 |
| `zwitch` | 2.0.4 | MIT | transitive | 1 |
