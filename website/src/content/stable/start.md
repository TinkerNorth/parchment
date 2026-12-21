# Build your first list

Put three place names in a horizontal strip with 10dp gaps and snapping. This guide uses Parchment {{stable}} in an existing Android Views app. If you already have a `RecyclerView` and want to keep its adapter, follow the [RecyclerView guide](/guides/bridge/).

Building a Compose screen? [Compare Views, AndroidView and native Compose examples](/guides/compose/).

## Add the dependency

In `settings.gradle.kts`, check that the repositories for app dependencies include Maven Central. Keep the repositories your project already uses.

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

In the app module’s `build.gradle.kts`, merge these settings into the existing blocks. Parchment requires `compileSdk` 37 or higher and runs on Android 5.0 (API 21) or later. Keep higher values if your app already uses them. You can leave `targetSdk` unchanged.

```kotlin
android {
    compileSdk = 37
    defaultConfig {
        minSdk = 21
    }
}

dependencies {
    implementation("{{core}}:{{stable}}")
}
```

Sync the project. The core artifact includes lists, fixed and adaptive grids, pattern mosaics, masonry and justified photo galleries, masked carousels, and paired parallax.

## Create the strip

Save this file as `app/src/main/res/layout/coast.xml`. The fully qualified tag selects Parchment’s [ListView](/api/ListView/). The `p` namespace gives the layout access to its attributes.

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:id="@+id/coast"
    android:layout_width="match_parent"
    android:layout_height="120dp"
    p:parchment_orientation="horizontal"
    p:parchment_cellSpacing="10dp"
    p:parchment_snapToPosition="true" />
```

This list is the root of a small example screen. To put the strip inside another layout, place the same tag inside its parent and keep your screen’s existing `setContentView` call.

## Bind the labels

Choose one language. The examples assume the app namespace and the activity package are both `com.example.coast`. Use your app’s package and the activity name registered in its manifest. If the activity lives outside the app namespace, import the app’s `R` class too.

### Kotlin

```kotlin
package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.listview.ListView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.coast)

        val coast = findViewById<ListView<ArrayAdapter<String>>>(R.id.coast)
        val names = arrayOf("Signal Point", "Fog Arch", "Spruce Reach")
        coast.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
    }
}
```

### Java

```java
package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class MainActivity extends Activity {
    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.coast);

        final ListView<ArrayAdapter<String>> coast = findViewById(R.id.coast);
        final String[] names = {"Signal Point", "Fog Arch", "Spruce Reach"};
        coast.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
    }
}
```

`ArrayAdapter` creates one Android text view for each visible label. Parchment positions those views and gives the adapter a chance to reuse them as you scroll.

## Try the scroll behavior

Run the app and look for **Signal Point**, **Fog Arch** and **Spruce Reach** in that order. Add more names if the strip fits all three. Drag horizontally and release.

- To bring the nearest label to the middle after a drag, add `p:parchment_snapPosition="center"`.
- To let the strip stop between labels, set `p:parchment_snapToPosition="false"`.
- To make a vertical list, set `p:parchment_orientation="vertical"` and `android:layout_height="match_parent"`. The same adapter works in either direction.

## Check a problem

| Symptom                                                 | What to check                                                                                                                        |
| ------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| Gradle cannot resolve Parchment                         | Check `mavenCentral()` under `dependencyResolutionManagement` and the version in the app module.                                     |
| The build reports a minimum compile SDK of 37           | Install Android SDK Platform 37 or later and set `compileSdk` in the consuming module. Raising `minSdk` does not address this error. |
| Android Studio rejects the type parameter on `ListView` | Check the import. It must end in `widget.adapterview.listview.ListView`. Android’s `android.widget.ListView` is a different class.   |
| The view lookup fails                                   | Inflate the layout containing `@+id/coast` before looking up `R.id.coast`. For a fragment, search from its inflated root view.       |

Next, [place the same data in a grid](/guides/grid/), [handle adapter updates](/guides/adapters/) or [browse the sample app](/samples/).
