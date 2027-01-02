// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class CollapsingChromeTrackerTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void attachValidatesArgumentsAndCapturesInitialExactOffset() {
        final OffsetControlledList list = new OffsetControlledList(mActivity);
        list.setAdapter(FixedRows.stable(20, 200, 100).withContext(mActivity));
        mount(list, 200, 300);

        assertThatNullPointerException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(null, 100f, 10f, 10f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, 0f, 10f, 10f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, Float.NaN, 10f, 10f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, 100f, -1f, 10f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        CollapsingChromeTracker.attach(
                                list, 100f, Float.POSITIVE_INFINITY, 10f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, 100f, 10f, -1f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, 100f, 10f, Float.NaN, null));

        list.mLayout.mOverrideOffset = 50L;
        final CollapsingChromeTracker tracker =
                CollapsingChromeTracker.attach(list, 100f, 20f, 20f, null);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.5f, within(1e-5f));
        assertThat(tracker.isChromeVisible()).isTrue();
        assertThat(tracker.isSnapHeaderToNearestEdge()).isFalse();
        tracker.close();
        tracker.close();
    }

    @Test
    public void handleScrolledCoversExactUnknownReversedHysteresisAndSnapBiasPaths() {
        final OffsetControlledList list = new OffsetControlledList(mActivity);
        list.setAdapter(FixedRows.stable(20, 200, 100).withContext(mActivity));
        mount(list, 200, 300);

        final List<String> events = new ArrayList<>();
        list.mLayout.mOverrideOffset = AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        final CollapsingChromeTracker tracker =
                CollapsingChromeTracker.attach(
                        list,
                        100f,
                        30f,
                        20f,
                        (progress, visible) -> events.add(progress + ":" + visible));

        // 1. Unknown exact offset fallback: displacement == 0, normal down, hide threshold, up,
        // show threshold.
        tracker.handleScrolled(list, 0);
        assertThat(tracker.getCollapseProgress()).isZero();
        tracker.handleScrolled(list, -40);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.4f, within(1e-5f));
        assertThat(tracker.isChromeVisible()).isFalse();

        // Scroll down again while already hidden; scroll up below threshold, then cross threshold.
        tracker.handleScrolled(list, -10);
        assertThat(tracker.isChromeVisible()).isFalse();
        tracker.handleScrolled(list, 10);
        assertThat(tracker.isChromeVisible()).isFalse();
        tracker.handleScrolled(list, 15);
        assertThat(tracker.isChromeVisible()).isTrue();

        // Integer.MIN_VALUE displacement clamps safely without overflow.
        tracker.handleScrolled(list, Integer.MIN_VALUE);
        assertThat(tracker.getCollapseProgress()).isEqualTo(1f);

        // Reset triggers callback when dirty, and does not re-notify when already clean.
        final int beforeReset = events.size();
        tracker.reset();
        assertThat(events).hasSize(beforeReset + 1);
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();
        tracker.reset();
        assertThat(events).hasSize(beforeReset + 1);

        // 2. Exact offset transitions: first scroll without mHasLastExactOffset uses displacement
        // (0, non-zero, MIN_VALUE).
        list.mLayout.mOverrideOffset = 40L;
        tracker.handleScrolled(list, 0);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.4f, within(1e-5f));

        tracker.reset();
        list.mLayout.mOverrideOffset = 35L;
        tracker.handleScrolled(list, -35);
        assertThat(tracker.isChromeVisible()).isFalse();

        tracker.reset();
        list.mLayout.mOverrideOffset = 60L;
        tracker.handleScrolled(list, Integer.MIN_VALUE);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.6f, within(1e-5f));

        // 3. Snap-to-nearest-edge: discrete idle postDelayed snaps >= 0.5 to 1f, then scroll
        // adjusts mHeaderSnapBiasPx.
        tracker.setSnapHeaderToNearestEdge(true);
        assertThat(tracker.isSnapHeaderToNearestEdge()).isTrue();
        list.mLayout.mOverrideOffset = 65L;
        tracker.handleScrolled(list, -5);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertThat(tracker.getCollapseProgress()).isEqualTo(1f);

        // Scrolling slightly forward while snapped at 1f with offset < collapseRangePx updates
        // bias.
        list.mLayout.mOverrideOffset = 80L;
        tracker.handleScrolled(list, -15);
        assertThat(tracker.getCollapseProgress()).isEqualTo(1f);

        // Scrolling past collapseRangePx clears bias.
        list.mLayout.mOverrideOffset = 150L;
        tracker.handleScrolled(list, -70);
        assertThat(tracker.getCollapseProgress()).isEqualTo(1f);

        // Snap downward (< 0.5 -> 0f) on scrollState drag -> idle transition, then scroll back to
        // effective <= 0.
        tracker.reset();
        list.mLayout.mOverrideOffset = 30L;
        tracker.handleScrolled(list, -30);
        tracker.handleScrollStateChanged(ScrollState.dragging);
        tracker.handleScrollStateChanged(ScrollState.idle);
        assertThat(tracker.getCollapseProgress()).isZero();

        // Scroll slightly back with positive offset: effective <= 0 updates bias to offset.
        list.mLayout.mOverrideOffset = 20L;
        tracker.handleScrolled(list, 10);
        assertThat(tracker.getCollapseProgress()).isZero();

        // Scroll all the way back to offset <= 0 clears bias and restores visible chrome.
        list.mLayout.mOverrideOffset = 0L;
        tracker.handleScrolled(list, 20);
        assertThat(tracker.isChromeVisible()).isTrue();

        // Disabling snap cancels any pending runnable.
        list.mLayout.mOverrideOffset = 45L;
        tracker.handleScrolled(list, -45);
        tracker.setSnapHeaderToNearestEdge(false);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.45f, within(1e-5f));

        // Closed tracker ignores scrolled, items changed, state changed, and snapHeaderIfNeeded.
        tracker.close();
        final int afterClose = events.size();
        tracker.handleScrolled(list, -20);
        tracker.handleScrollItemsChanged(list, ScrollItemState.EMPTY);
        tracker.handleScrollStateChanged(ScrollState.dragging);
        tracker.snapHeaderIfNeeded();
        assertThat(events).hasSize(afterClose);

        // 4. Reversed layout normalizes negative raw exact offsets (including Long.MIN_VALUE
        // guard).
        final OffsetControlledList reversed = new OffsetControlledList(mActivity);
        reversed.setReverseLayout(true);
        reversed.setAdapter(FixedRows.stable(20, 200, 100).withContext(mActivity));
        mount(reversed, 200, 300);
        reversed.mLayout.mOverrideOffset = -50L;
        final CollapsingChromeTracker revTracker =
                CollapsingChromeTracker.attach(reversed, 100f, 20f, 20f, null);
        assertThat(revTracker.getCollapseProgress()).isCloseTo(0.5f, within(1e-5f));
        revTracker.close();
    }

    @Test
    public void handleScrollItemsChangedCoversEmptyAdapterSwapExactAndUnknownOffsets() {
        final OffsetControlledList list = new OffsetControlledList(mActivity);
        final FixedRows adapterA = FixedRows.stable(20, 200, 100).withContext(mActivity);
        list.setAdapter(adapterA);
        mount(list, 200, 300);

        final List<String> events = new ArrayList<>();
        final CollapsingChromeTracker tracker =
                CollapsingChromeTracker.attach(
                        list,
                        100f,
                        20f,
                        20f,
                        (progress, visible) -> events.add(progress + ":" + visible));

        // Move to hidden chrome & non-zero progress.
        list.mLayout.mOverrideOffset = 60L;
        tracker.handleScrolled(list, -60);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.6f, within(1e-5f));
        assertThat(tracker.isChromeVisible()).isFalse();

        // Same adapter, same exact offset -> early return (no duplicate event).
        final int countBefore = events.size();
        tracker.handleScrollItemsChanged(list, list.getScrollItemState());
        assertThat(events).hasSize(countBefore);

        // Same adapter, exact offset changed back to 0 -> updates progress to 0 and restores
        // visibility.
        list.mLayout.mOverrideOffset = 0L;
        tracker.handleScrollItemsChanged(list, list.getScrollItemState());
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();

        // Exact offset changed to positive value without adapter swap -> updates progress, keeps
        // visibility.
        list.mLayout.mOverrideOffset = 50L;
        tracker.handleScrollItemsChanged(list, list.getScrollItemState());
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.5f, within(1e-5f));

        // Empty state resets progress & chrome visibility; repeated empty does not re-notify.
        tracker.handleScrolled(list, -30);
        final int beforeEmpty = events.size();
        tracker.handleScrollItemsChanged(list, ScrollItemState.EMPTY);
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();
        assertThat(events).hasSize(beforeEmpty + 1);
        tracker.handleScrollItemsChanged(list, ScrollItemState.EMPTY);
        assertThat(events).hasSize(beforeEmpty + 1);

        // Unknown exact offset path: same adapter does nothing, swapped adapter with pos <= 0
        // resets.
        list.mLayout.mOverrideOffset = AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        tracker.handleScrolled(list, -40);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.4f, within(1e-5f));
        assertThat(tracker.isChromeVisible()).isFalse();

        final ScrollItemState atTop = new ScrollItemState(0, 0, 20, ScrollState.idle);
        final ScrollItemState scrolledState = new ScrollItemState(5, 5, 20, ScrollState.idle);

        // Same adapter with unknown offset leaves progress untouched.
        tracker.handleScrollItemsChanged(list, atTop);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.4f, within(1e-5f));

        // Swapped adapter with currentPosition > 0 leaves progress untouched.
        list.setAdapter(FixedRows.stable(20, 200, 100).withContext(mActivity));
        tracker.handleScrollItemsChanged(list, scrolledState);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.4f, within(1e-5f));

        // Swapped adapter with currentPosition <= 0 resets progress and restores chrome visible.
        list.setAdapter(FixedRows.stable(20, 200, 100).withContext(mActivity));
        tracker.handleScrollItemsChanged(list, atTop);
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();

        tracker.close();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class ControllableOffsetLayout extends ListLayoutManager {
        long mOverrideOffset = 0L;

        ControllableOffsetLayout(final ListView<Adapter> host, final AdapterViewManager recycler) {
            super(
                    host,
                    host,
                    recycler,
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true));
        }

        @Override
        long exactScrollOffset() {
            return mOverrideOffset;
        }
    }

    private static final class OffsetControlledList extends ListView<Adapter> {
        ControllableOffsetLayout mLayout;

        OffsetControlledList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            mLayout = new ControllableOffsetLayout(this, recycler);
            return createAdapterViewInitializer(context, false, recycler, mLayout, true, null, 0);
        }
    }
}
