# Load a Parchment collection with Paging 3

Paging owns the data and load states. Parchment lays out the current rows.
There is no `parchment-paging` artifact. Choose one path for each screen.

| Screen | Parchment | App dependency |
| --- | --- | --- |
| [Android View](#android-view) | `parchment` 3.1.0 or the staged core | `androidx.paging:paging-common:3.3.6` and `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0` |
| [Adapter hosted in Compose](#adapter-hosted-in-compose) | `parchment-compose` preview | Same as the View |
| [Native Compose](#native-compose) | `parchment-compose-native` preview | `androidx.paging:paging-compose:3.3.6` |

Use the [published installation](../../README.md) or
[stage the 3.2.0 preview](jetpack.md#try-the-preview-in-another-app). The
examples take a stable `Flow<PagingData<Long>>` of unique, nonnegative photo
IDs, typically `pager.flow.cachedIn(viewModelScope)`. Construct the `Pager`
once per query. Start with `PagingConfig(pageSize = 24, prefetchDistance = 6,
enablePlaceholders = true)` if the source reports counts before and after
each page. Keep one collector per presenter.

## Android View

Copy [ParchmentPagingPresenter.kt](../../checks/paging/src/test/java/test/parchment/paging/ParchmentPagingPresenter.kt)
into the app and change its package to `example.photos`. It uses only Paging
Common and core. The class is internal to the test fixture. Keep the adapter
and presenter in the same app module.

```kotlin
package example.photos

import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.TextView
import androidx.paging.PagingData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.listview.ListView

internal class PhotoRows : IncrementalAdapter() {
    val pages = ParchmentPagingPresenter<Long>(this)

    override fun getCount(): Int = pages.size
    override fun getItem(position: Int): Long? = pages.peek(position)
    override fun getItemId(position: Int): Long = getItem(position) ?: AdapterView.INVALID_ROW_ID
    override fun areAllItemsEnabled(): Boolean = false
    override fun isEnabled(position: Int): Boolean = getItem(position) != null

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView as? TextView ?: TextView(parent.context)
        val id = pages[position]
        row.text = if (id == null) "Loading…" else "Photo $id"
        row.isEnabled = id != null
        return row
    }
}

internal suspend fun showPhotos(
    list: ListView<Adapter>,
    rows: PhotoRows,
    feed: Flow<PagingData<Long>>,
) = withContext(Dispatchers.Main.immediate) {
    list.adapter = rows
    try {
        feed.collectLatest(rows.pages::collectFrom)
    } finally {
        if (list.adapter === rows) list.adapter = null
    }
}
```

Call `showPhotos` from the view's lifecycle scope. Cancel the job when that
view goes away. Use `peek` for lookups and `pages[position]` while binding so
Paging receives access hints. A placeholder can become a different photo
after refresh. Rebind click targets and clear them on null rows, as in
[PhotoRows.kt](../../checks/paging/src/test/java/test/parchment/paging/PhotoRows.kt).
Leave `hasStableIds()` false with these placeholders, which all return the
same invalid ID. With placeholders disabled and unique persistent IDs, override
`hasStableIds()` to return `true` for ID-based restoration.

## Adapter hosted in Compose

Reuse the preceding adapter in a separate Kotlin file. Let the composition
own collection here. A second `showPhotos` job would collect the same feed twice.

```kotlin
package example.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.rememberShelfStateStore

@Composable
internal fun PhotoList(id: Long, feed: Flow<PagingData<Long>>, modifier: Modifier = Modifier) {
    val rows = remember(id) { PhotoRows() }
    LaunchedEffect(rows, feed) { feed.collectLatest(rows.pages::collectFrom) }
    ParchmentList(id, rows, rememberShelfStateStore(), modifier)
}
```

Use a distinct `id` per collection. Observe `rows.pages.loadStateFlow` for
refresh, prepend and append errors. Call `rows.pages.retry()` to retry a
failed load or `rows.pages.refresh()` to request a new generation. The
[gallery fixture](../../checks/paging/src/test/java/test/parchment/paging/Gallery.kt)
keeps these controls outside the list so even an empty screen can retry.

## Native Compose

Use [`LazyPagingItems`](https://developer.android.com/reference/kotlin/androidx/paging/compose/LazyPagingItems)
directly. Read the immutable snapshot for count and keys. Index the live
collection only in item content. Key lookups may visit rows far outside the
viewport, where a load hint would be premature.

```kotlin
package example.photos

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.Flow
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy

@Composable
internal fun PhotoFeed(feed: Flow<PagingData<Long>>, modifier: Modifier = Modifier) {
    val pages = feed.collectAsLazyPagingItems()
    val snapshot = pages.itemSnapshotList
    LazyParchmentList(
        modifier = modifier,
        prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
    ) {
        items(
            count = snapshot.size,
            key = { index -> snapshot[index] ?: -2L - index },
        ) { index ->
            val id = pages[index]
            BasicText(
                text = if (id == null) "Loading…" else "Photo $id",
                modifier = Modifier.fillMaxWidth().height(56.dp),
            )
        }
    }
}
```

Nonnegative IDs leave `-1L` free for a footer and `-2L` downward for temporary
placeholder keys. Give separators and headers their own unique IDs. For an
existing Paging `itemKey` factory returning `Any`, adapt it with
`key = { index -> parchmentStableKey(pagingKey(index)) }` from
[`mobi.parchment.compose.lazy`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSnapshot.kt).
Hashes can collide. Prefer explicit numeric IDs when available. Use
`pages.loadState`, `pages.retry()` and `pages.refresh()` for the controls.

## Check updates and scroll position

- **Fill and eviction.** The presenter reads the new count before dispatching
  updates. Append, prepend and drop events change structure before rebinding
  affected slots. Refresh invalidates the whole data set. A `DropPrepend`
  from a bounded `maxSize` must never look like new rows arriving at zero.
  The [View tests](../../checks/paging/src/test/java/test/parchment/paging/ViewsPagingPrefetchAndSectionSeparatorTest.kt)
  cover this with and without placeholders, item prefetch and a section header.
- **Reading while new items arrive.** Native Compose defaults to
  `PIN_START_IF_AT_START` to show new items when already at the start. The
  example keeps the previous visible item in place even there. Use
  `onPrepend` for a new-items action and respect `firstNewItemIndex`, which
  can be 1 after a fixed header. Keep a trailing load indicator keyed across
  appends. The [native tests](../../checks/paging/src/test/java/test/parchment/paging/ComposeNativeLazyPagingItemsTest.kt)
  drive a real `Pager` through a test `PagingDataPresenter` backed by Paging
  Common. They exercise footer appends, separator merges, eviction and reorder
  without taking an AndroidX Paging Compose dependency.

[Run the Paging checks](../../checks/paging/README.md) from the checkout root.
