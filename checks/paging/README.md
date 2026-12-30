# Paging through ParchmentList

Run this optional Robolectric test from the repository root. The Compose build
includes the project only with `-PcheckPaging=true`. Paging Common is a test
dependency. The fixture has no production sources.

```sh
./gradlew --no-configuration-cache -p examples/compose -PcheckPaging=true --warning-mode=fail :paging-check:ktlintCheck detekt
./gradlew --no-configuration-cache -p examples/compose -PcheckPaging=true :paging-check:testDebugUnitTest :paging-check:lintDebug
```

The first test taps a Compose retry control and the same native row before and
after its placeholder fills. It refreshes the data, checks the new click
target, then removes the screen during a pending load.

The second test starts on the last page. A failed prepend offers a retry.
The first row stays disabled while the earlier page loads. After the retry,
tapping that same position opens photo zero. The last page stays visible.

[OwnerScrollTest](src/test/java/test/parchment/paging/OwnerScrollTest.kt)
uses a fixed Paging snapshot and the coroutines companion. It stops the screen
while the list scrolls to row 70. The wait ends immediately and the list
finishes scrolling without notifying the stopped screen. Restarting reads the
current viewport once. Only a new command to row 40 renders a result.
The consumer fixture supplies AndroidX Lifecycle.

The presenter translates all five sealed `PagingDataEvent` subtypes into
`IncrementalAdapter` notifications: `Append`, `Prepend`, `DropPrepend`, and
`DropAppend` emit granular `notifyItemRangeInserted`, `notifyItemRangeRemoved`,
and `notifyItemRangeChanged` calls (structural edits before range changes so
attached views remap before rebinding), while `Refresh` emits
`notifyDataSetChanged()`. A row position can refer to a different photo after a
refresh.
