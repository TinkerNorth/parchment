# Testing collections with Espresso

Use these actions in Android instrumentation tests to follow a particular record through a collection, wait for a scroll to finish, or check how much of a tile the user could see. Copy the sources from the Parchment revision your app builds against into your app module’s `src/androidTest/java/mobi/parchment/testing/` directory.

- Native collections use [ParchmentActions.java](../library/src/androidTest/java/mobi/parchment/testing/ParchmentActions.java).
- For a RecyclerView, also copy [PatternActions.java](../library/src/androidTest/java/mobi/parchment/testing/PatternActions.java). Patterned seeks require the `parchment-recyclerview` bridge.

Add Espresso to the app’s instrumentation classpath. An app already using Espresso can keep its existing test runner and dependency versions.

```kotlin
android {
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}
dependencies {
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
}
```

## Find a print by its stable ID

Give the adapter stable IDs and open the gallery in the test. This example waits for the requested record to reach the center of a native list, grid or patterned collection, then checks that at least half its area is visible continuously for 150 ms.

```java
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withId;

import mobi.parchment.testing.ParchmentActions;
import mobi.parchment.widget.adapterview.SnapAlignment;

// Inside the test, after launching the activity.
final long printId = 37L;
onView(withId(R.id.gallery)).perform(
        ParchmentActions.scrollToStableId(printId, new SnapAlignment(.5f, .5f), 8000),
        ParchmentActions.awaitVisibleTile(printId, .5, 150, 2000));
```

The seek waits for its own completion callback. A rejected, interrupted, detached or superseded request fails the action. Use `awaitSettled(timeoutMillis)` after gestures or other actions when a resting, laid-out collection is enough. It also accepts an empty collection.

## Check a patterned RecyclerView

```java
onView(withId(R.id.prints)).perform(
        PatternActions.scrollToStableId(printId, 8000),
        PatternActions.awaitSettled(2000),
        PatternActions.awaitVisibleTile(printId, .5, 150, 2000));
```

The patterned action resolves the ID on the current adapter, uses the manager’s positional scroll with completion, then checks the attached tile’s actual ID. Implement `StableIdLookup` for direct lookup in a large adapter. For other stable adapters, the action searches in batches and gives the main thread time to process queued events between batches. Lookup and motion share the supplied timeout. A change to the adapter during a seek can make that request fail.

Both visibility actions use the collection’s clipping and exposure observation. The fraction ranges from 0 to 1. A threshold of 0 still requires visible pixels. Dwell and timeout values are milliseconds. The action pumps the main looper while waiting and releases its observation when it finishes or fails. Each action’s failure reports its operation, host and reason. The runnable [instrumentation cases](../library/src/androidTest/java/mobi/parchment/testing/CollectionActionsInstrumentedTest.java) cover an interrupted seek and a partly visible tile.
