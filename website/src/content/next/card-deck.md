# Build a swipeable card deck

Create an interactive 2D swipe-to-dismiss card deck with live **LIKE** / **NOPE** / **SUPER** drag progress overlays, clickable in-card pin buttons, peeking background-card tap-to-focus, multi-step undo, and saved state across configuration changes in both **Android Views** and **Jetpack Compose Native**. Try the swipe physics, pin button, and undo flow in the [Spatial 3D & Card Deck lab](/next/demos/#lab-spatial-3d).

If you have not staged the preview artifacts yet, follow [Try the source build](/next/guides/start/#test-a-feature-from-your-own-app) first.

![Android 15 screenshot of the Android Views Swipeable Card Deck showing stacked coastal folio cards and action controls.](/screens/card-deck.png)

## Android Views setup

### 1. Declare the deck host and swipe badges

Place a Parchment [ListView](/next/api/ListView/) inside a `FrameLayout` with `android:clipChildren="false"` so the front card can rotate and travel past the host bounds during a 2D drag, paired with `LIKE`, `NOPE`, and `SUPER` overlay badges. Save this as `res/layout/swipe_card_deck.xml`:

```xml
<FrameLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:clipChildren="false">

    <mobi.parchment.widget.adapterview.listview.ListView
        android:id="@+id/card_deck"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:clipChildren="false"
        android:clipToPadding="false"
        p:parchment_orientation="vertical" />

    <TextView
        android:id="@+id/badge_like"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="top|start"
        android:layout_margin="20dp"
        android:alpha="0"
        android:text="LIKE" />

    <TextView
        android:id="@+id/badge_nope"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="top|end"
        android:layout_margin="20dp"
        android:alpha="0"
        android:text="NOPE" />

    <TextView
        android:id="@+id/badge_super"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="bottom|center_horizontal"
        android:layout_margin="20dp"
        android:alpha="0"
        android:text="SUPER" />
</FrameLayout>
```

### 2. Attach `cardDeckStack()` and `CardDeckTouchController`

Pair [CardTransformPresets](/next/api/CardTransformPresets/) `cardDeckStack()` with [CardDeckTouchController](/next/api/CardDeckTouchController/). Enable left (`NOPE`), right (`LIKE`), and up (`SUPER`) swipes while keeping downward drags disabled, observe live normalized progress in `[-1f, 1f]`, wire dismiss/undo/focus callbacks, keep in-card buttons clickable, and restore dismissed cards with `undoLastDismiss()`:

```java
deckList.setItemMotionPolicy(CardTransformPresets.cardDeckStack());

final CardDeckTouchController deck = new CardDeckTouchController();
deck.setAllowedDirections(true, true, true, false);
deck.setTapBackgroundToFocusEnabled(true);
deck.setOnSwipeProgressListener(
        (position, progressX, progressY, direction) -> {
            likeBadge.setAlpha(Math.min(1f, Math.max(0f, progressX * 1.6f)));
            nopeBadge.setAlpha(Math.min(1f, Math.max(0f, -progressX * 1.6f)));
            superBadge.setAlpha(Math.min(1f, Math.max(0f, -progressY * 1.6f)));
        });
deck.setOnCardDismissedListener(dismissListener);
deck.setOnCardUndoListener(undoListener);
deck.setOnCardFocusListener(focusListener);
deck.attach(deckList);

// Child buttons inside the top card stay clickable because CardDeckTouchController
// only captures a drag once pointer movement passes touch slop along an allowed axis.
pinButton.setOnClickListener(view -> onTogglePin.run());

// Undo restores the most recently dismissed card from the O(1) bounded undo stack.
if (deck.canUndo()) {
    deck.undoLastDismiss();
}
```

How each gesture behaves:

- **2D drag with rotational torque and spring snap-back:** Dragging past touch slop peels the front card with tilt up to `getMaxTiltDegrees()` (`16°` by default) while scaling up the next card behind it. Releasing below `getDismissThresholdFraction()` (`0.38f` by default) and velocity threshold snaps the card back with a critically damped zero-overshoot spring.
- **Clickable in-card buttons (like ★ Pin):** Because touch interception waits until pointer movement exceeds touch slop along an allowed direction, taps on child buttons inside the front card fire their `OnClickListener` cleanly without starting an accidental swipe.
- **Peeking background card tap-to-focus:** With `setTapBackgroundToFocusEnabled(true)` (enabled by default), tapping any visible card stacked behind the top card invokes `bringToFront(position)` and notifies `OnCardFocusListener.onCardFocused(position, itemId)`.
- **Programmatic actions and accessibility:** Call `deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT)` (or `LEFT` / `UP` / `DOWN`) from toolbar buttons, `deck.undoLastDismiss()` to pop the O(1) bounded ring buffer (`DEFAULT_UNDO_CAPACITY = 64`), and `deck.detach()` in `onDestroy()`. TalkBack exposes directional dismiss and undo actions automatically.

### 3. State restoration across configuration changes

`CardDeckTouchController` serializes its bounded O(1) undo history and focused card position into a `Bundle` via `saveState()` and restores it via `restoreState(Bundle)`. Pair `deck.saveState()` / `deck.restoreState(...)` with your adapter’s remaining card order inside `onSaveInstanceState(Bundle)` and `onCreate(Bundle)`:

```java
// Inside onSaveInstanceState(Bundle outState):
outState.putBundle("deckController", deck.saveState());
outState.putLongArray("deckOrder", deckOrderIds);

// Inside onCreate(Bundle savedInstanceState), after creating deck:
if (savedInstanceState != null) {
    final long[] restoredOrder = savedInstanceState.getLongArray("deckOrder");
    if (restoredOrder != null) {
        deckOrderIds = restoredOrder;
    }
    deck.restoreState(savedInstanceState.getBundle("deckController"));
}
```

## Jetpack Compose Native twin

In `:parchment-compose-native`, `LazyParchmentCardDeck` lazily composes only the top `visibleDepth + 1` cards, drives 2D peels and `BlendMode.SrcAtop` depth shading in graphics layers with zero recompositions, supports peeking background card tap-to-focus out of the box, and persists `topIndex` plus multi-step undo history automatically into a `Bundle` via `rememberParchmentCardDeckState()` (`ParchmentCardDeckState.Saver`):

```kotlin
val deckState = rememberParchmentCardDeckState()
val directions = remember {
    setOf(
        ParchmentCardSwipeDirection.LEFT,
        ParchmentCardSwipeDirection.RIGHT,
        ParchmentCardSwipeDirection.UP,
    )
}

LazyParchmentCardDeck(
    state = deckState,
    visibleDepth = 3,
    allowedDirections = directions,
    onCardDismissed = { index, key, direction ->
        onDismissed(index, key, direction)
    },
    modifier = Modifier.fillMaxWidth().height(360.dp),
) {
    items(count = cards.size, key = { cards[it].id }) { index ->
        val card = cards[index]
        DeckCard(
            card = card,
            onPinClick = { onTogglePin(card.id) },
        )
    }
}

DeckActionBar(
    canUndo = deckState.canUndo,
    onNope = { deckState.dismiss(ParchmentCardSwipeDirection.LEFT) },
    onLike = { deckState.dismiss(ParchmentCardSwipeDirection.RIGHT) },
    onSuperLike = { deckState.dismiss(ParchmentCardSwipeDirection.UP) },
    onUndo = { deckState.undo() },
    onReset = { deckState.reset() },
)
```

To drive live **LIKE**, **NOPE**, and **SUPER** overlay indicators in Compose without recomposing card content, read `deckState.swipeProgressX`, `deckState.swipeProgressY`, and `deckState.activeSwipeDirection` inside a `Modifier.graphicsLayer { ... }` block on the overlay badges.

![Android 15 screenshot of the Jetpack Compose Showcase Card Deck stage with swipeable cards and undo controls.](/screens/compose-showcase-deck.png)

## Explore further

- Test swiping, pinning, peeking card focus, and multi-step undo interactively in the [Spatial 3D & Card Deck lab](/next/demos/#lab-spatial-3d).
- Open the [Spatial 3D gallery sample](/next/samples/spatial-3d-gallery/) in **Card Deck** mode to try the full Android Views implementation (`SpatialGalleryActivity`).
- Read the [Interactive card decks reference](/next/guides/interactive-card-decks/) or continue to [Build Material 3 masked carousels](/next/guides/m3-carousel/).
