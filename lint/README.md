# Parchment Android Lint checks (`:lint`)

The `:lint` included build (`mobi.parchment:parchment-lint`) provides seven
Android Lint detectors registered by
[`ParchmentIssueRegistry`](src/main/java/mobi/parchment/lint/ParchmentIssueRegistry.java)
(`Lint-Registry-v2`, minimum Lint API `14`).

## Embedded `lintPublish` integration

Parchment embeds `lint.jar` directly inside its Android library AARs via
`lintPublish` (`:library`, `:recyclerview`, `:adpf`, `:parchment-compose`, and
`:parchment-compose-native`). Consuming any of those AARs activates the
detectors automatically in Android Studio and `./gradlew lint` with **zero**
extra Gradle dependencies and **zero** runtime overhead in app APKs.

To run the detector test suite
([`ParchmentLintDetectorsTest.java`](src/test/java/mobi/parchment/lint/ParchmentLintDetectorsTest.java))
from this checkout:

```sh
./gradlew :lint:check
```

## Detector catalog

| Issue ID | Default severity | Category | Summary |
| --- | --- | --- | --- |
| [`ParchmentUnrememberedAdapter`](#parchmentunrememberedadapter) | Warning | Performance | `Adapter` or `ParallaxLayers` allocated inside `@Composable` without `remember` |
| [`ParchmentUnrememberedState`](#parchmentunrememberedstate) | Warning | Performance | `ParchmentState`, `ShelfStateStore`, `ParchmentSelectionState`, `ParchmentPattern`, or `Parchment*Controller` constructed inside `@Composable` without `remember` / `rememberSaveable` |
| [`ParchmentConstantShelfId`](#parchmentconstantshelfid) | Error | Correctness | Constant numeric host ID or `ShelfStateStore.bind(...)` key used inside a loop, repeating lambda, or adapter bind method |
| [`ParchmentMutatedPatternDefinition`](#parchmentmutatedpatterndefinition) | Warning | Correctness | `GridPatternGroupDefinition.addGridPatternItemDefinition(...)` called after registering the definition |
| [`ParchmentUnclosedAdpfSink`](#parchmentunclosedadpfsink) | Warning | Correctness | `AdpfWorkloadHintSink.create()` not paired with `close()`, `use { }`, `try`-with-resources, or `DisposableEffect` cleanup |
| [`ParchmentDuplicateHostController`](#parchmentduplicatehostcontroller) | Error | Correctness | Same single-owner `ParchmentHostController` or `ParchmentState` attached to sibling hosts in one non-exclusive scope |
| [`ParchmentMissingStableKey`](#parchmentmissingstablekey) | Warning | Correctness | `Modifier.animateItem(...)` used in `LazyParchment*` `items(...)` / `itemsIndexed(...)` without a non-null `key` |

---

### `ParchmentUnrememberedAdapter`

- **Severity:** Warning · **Category:** Performance (priority 7)
- **Detector:** [`ParchmentUnrememberedAdapterDetector.java`](src/main/java/mobi/parchment/lint/ParchmentUnrememberedAdapterDetector.java)
- **Description:** Allocating an `Adapter`, `BaseAdapter`, `ListAdapter`, or
  `ParallaxLayers` directly inside a `@Composable` (inline or via an
  unremembered local variable) forces `Parchment*` View hosts to rebind and
  discard recycled views on every recomposition.

**Bad:**

```kotlin
@Composable
fun PrintFeed(items: List<Print>) {
    val state = rememberShelfStateStore()
    ParchmentList(listId = 1L, adapter = PrintAdapter(items), state = state)
}
```

**Good:**

```kotlin
@Composable
fun PrintFeed(items: List<Print>) {
    val state = rememberShelfStateStore()
    val adapter = remember { PrintAdapter() }
    SideEffect { adapter.submit(items) }
    ParchmentList(listId = 1L, adapter = adapter, state = state)
}
```

- **Suppress ID:** `@Suppress("ParchmentUnrememberedAdapter")`

---

### `ParchmentUnrememberedState`

- **Severity:** Warning · **Category:** Performance (priority 7)
- **Detector:** [`ParchmentUnrememberedStateDetector.java`](src/main/java/mobi/parchment/lint/ParchmentUnrememberedStateDetector.java)
- **Description:** Constructing `ParchmentState`, `ShelfStateStore`,
  `ParchmentSelectionState`, `ParchmentPattern` (including `parchmentPattern { ... }`
  and `ParchmentPattern.vertical`/`horizontal`/`groups`), or any
  `Parchment*Controller` directly inside a `@Composable` resets scroll or
  selection state or rebuilds pattern geometry on every recomposition.

**Bad:**

```kotlin
@Composable
fun MosaicScreen(prints: List<Print>) {
    val state = ParchmentState()
    val pattern = parchmentPattern { group(GridPatternItemDefinition(0, 0, 2, 2)) }
    LazyParchmentPattern(pattern = pattern, state = state) { /* ... */ }
}
```

**Good:**

```kotlin
@Composable
fun MosaicScreen(prints: List<Print>) {
    val state = rememberParchmentState()
    val pattern = remember { parchmentPattern { group(GridPatternItemDefinition(0, 0, 2, 2)) } }
    LazyParchmentPattern(pattern = pattern, state = state) { /* ... */ }
}
```

- **Suppress ID:** `@Suppress("ParchmentUnrememberedState")`

---

### `ParchmentConstantShelfId`

- **Severity:** Error · **Category:** Correctness (priority 8)
- **Detector:** [`ParchmentConstantShelfIdDetector.java`](src/main/java/mobi/parchment/lint/ParchmentConstantShelfIdDetector.java)
- **Description:** Passing a constant numeric literal for `shelfId`, `listId`,
  `gridId`, `carouselId`, `pairId`, or `ShelfStateStore.bind(key, ...)` inside
  a loop, repeating `items { ... }` / pager lambda, `getView`, or
  `onBindViewHolder` causes every sibling host to collide on the same
  `ShelfStateStore` slot.

**Bad:**

```kotlin
items(shelves, key = { it.id }) { shelf ->
    ParchmentShelf(shelfId = 1L, adapter = shelf.adapter, state = store)
}
```

**Good:**

```kotlin
items(shelves, key = { it.id }) { shelf ->
    ParchmentShelf(shelfId = shelf.id, adapter = shelf.adapter, state = store)
}
```

- **Suppress ID:** `@Suppress("ParchmentConstantShelfId")` (Kotlin) / `@SuppressWarnings("ParchmentConstantShelfId")` (Java)

---

### `ParchmentMutatedPatternDefinition`

- **Severity:** Warning · **Category:** Correctness (priority 7)
- **Detector:** [`ParchmentMutatedPatternDefinitionDetector.java`](src/main/java/mobi/parchment/lint/ParchmentMutatedPatternDefinitionDetector.java)
- **Description:** `GridPatternGroupDefinition` must be treated as immutable
  once registered with `addGridPatternGroupDefinition`, `PatternLayoutManager`,
  `SectionLayout.mosaic`, or `ParchmentPattern`. Calling
  `addGridPatternItemDefinition(...)` afterward can desynchronize cached
  pattern geometry and lookup tables.

**Bad:**

```java
final GridPatternGroupDefinition group = new GridPatternGroupDefinition();
group.addGridPatternItemDefinition(new GridPatternItemDefinition(0, 0, 2, 2));
patternView.addGridPatternGroupDefinition(group);
group.addGridPatternItemDefinition(new GridPatternItemDefinition(0, 2, 1, 1));
```

**Good:**

```java
final GridPatternGroupDefinition group = new GridPatternGroupDefinition();
group.addGridPatternItemDefinition(new GridPatternItemDefinition(0, 0, 2, 2));
group.addGridPatternItemDefinition(new GridPatternItemDefinition(0, 2, 1, 1));
patternView.addGridPatternGroupDefinition(group);
```

- **Suppress ID:** `@SuppressWarnings("ParchmentMutatedPatternDefinition")` (Java) / `@Suppress("ParchmentMutatedPatternDefinition")` (Kotlin)

---

### `ParchmentUnclosedAdpfSink`

- **Severity:** Warning · **Category:** Correctness (priority 7)
- **Detector:** [`ParchmentUnclosedAdpfSinkDetector.java`](src/main/java/mobi/parchment/lint/ParchmentUnclosedAdpfSinkDetector.java)
- **Description:** `AdpfWorkloadHintSink.create()` holds native ADPF
  `APerformanceHintSession` resources on API 36+ and must be closed via
  `close()` when the screen or view is torn down (for example in `onDestroy()`,
  `onDetachedFromWindow()`, `try`-with-resources, Kotlin `use { }`, or
  `DisposableEffect.onDispose`), unless returned to a caller that owns its
  lifecycle.

**Bad:**

```java
final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
listView.setWorkloadHintSink(sink);
// Missing sink.close() in onDestroy() / onDetachedFromWindow()
```

**Good:**

```java
// Field closed in onDestroy():
mWorkloadHintSink = AdpfWorkloadHintSink.create();
listView.setWorkloadHintSink(mWorkloadHintSink);

@Override
protected void onDestroy() {
    listView.setWorkloadHintSink(null);
    if (mWorkloadHintSink != null) {
        mWorkloadHintSink.close();
        mWorkloadHintSink = null;
    }
    super.onDestroy();
}
```

- **Suppress ID:** `@SuppressWarnings("ParchmentUnclosedAdpfSink")` (Java) / `@Suppress("ParchmentUnclosedAdpfSink")` (Kotlin)

---

### `ParchmentDuplicateHostController`

- **Severity:** Error · **Category:** Correctness (priority 9)
- **Detector:** [`ParchmentDuplicateHostControllerDetector.java`](src/main/java/mobi/parchment/lint/ParchmentDuplicateHostControllerDetector.java)
- **Description:** `ParchmentHostController` subclasses and `ParchmentState`
  enforce strict single-owner attachment and throw `IllegalStateException` if
  attached to two active hosts simultaneously. Create a dedicated controller or
  state per sibling host. Mutually exclusive `if`/`else` or `when` branches and
  multi-host `ShelfStateStore` instances are allowed.

**Bad:**

```kotlin
@Composable
fun TwoLists(first: Adapter, second: Adapter) {
    val controller = rememberParchmentListController()
    Column {
        ParchmentList(1L, first, controller)
        ParchmentList(2L, second, controller)
    }
}
```

**Good:**

```kotlin
@Composable
fun TwoLists(first: Adapter, second: Adapter) {
    val firstController = rememberParchmentListController()
    val secondController = rememberParchmentListController()
    Column {
        ParchmentList(1L, first, firstController)
        ParchmentList(2L, second, secondController)
    }
}
```

- **Suppress ID:** `@Suppress("ParchmentDuplicateHostController")`

---

### `ParchmentMissingStableKey`

- **Severity:** Warning · **Category:** Correctness (priority 7)
- **Detector:** [`ParchmentMissingStableKeyDetector.java`](src/main/java/mobi/parchment/lint/ParchmentMissingStableKeyDetector.java)
- **Description:** `Modifier.animateItem(...)` inside a `LazyParchment*`
  `items(...)` or `itemsIndexed(...)` block requires a non-null `key = { ... }`
  provider so placement, fade-in, and fade-out animations track items reliably
  across insertions, removals, and reorders.

**Bad:**

```kotlin
LazyParchmentList(state = state) {
    items(prints) { print ->
        PrintRow(print, modifier = Modifier.animateItem())
    }
}
```

**Good:**

```kotlin
LazyParchmentList(state = state) {
    items(prints, key = { it.id }) { print ->
        PrintRow(print, modifier = Modifier.animateItem())
    }
}
```

- **Suppress ID:** `@Suppress("ParchmentMissingStableKey")`

---

## Suppressing via `lint.xml`

To adjust severity or ignore a specific detector across a module, add an entry
to your module's `lint.xml`:

```xml
<lint>
    <issue id="ParchmentUnrememberedAdapter" severity="error" />
</lint>
```

For packaging and compatibility across all Parchment artifacts, see the
[Artifact compatibility matrix](../docs/COMPATIBILITY_MATRIX.md).
