// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternSnapHelperTest {

    @Test
    public void attachRejectsDuplicateFlingListenerRollsBackOnFailureAndSwitchesHosts() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final TrackingRecyclerView hostA = new TrackingRecyclerView(activity);
        final TrackingRecyclerView hostB = new TrackingRecyclerView(activity);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(hostA);
        root.addView(hostB);
        mount(hostA, true, 12);
        mount(hostB, false, 12);

        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(hostA);
        // Re-attaching to the same host is a no-op.
        final int listenersBefore = hostA.mScrollListeners.size();
        snap.attachToRecyclerView(hostA);
        assertThat(hostA.mScrollListeners).hasSize(listenersBefore);

        // Attaching another helper when host already has an OnFlingListener throws.
        final PatternSnapHelper conflicting = new PatternSnapHelper();
        assertThatThrownBy(() -> conflicting.attachToRecyclerView(hostA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OnFlingListener");

        // Failure inside super.attachToRecyclerView removes PatternSnapHelper's own scroll
        // listener before rethrowing (leaving only SnapHelper's internal listener if registered).
        final TrackingRecyclerView failingHost = new TrackingRecyclerView(activity);
        failingHost.mFailOnSetFling = true;
        final PatternSnapHelper rollbackSnap = new PatternSnapHelper();
        assertThatThrownBy(() -> rollbackSnap.attachToRecyclerView(failingHost))
                .isInstanceOf(IllegalStateException.class);
        assertThat(failingHost.mRemovedListeners).hasSize(1);

        // Moving snap helper from hostA to hostB detaches listener from hostA and attaches hostB.
        snap.attachToRecyclerView(hostB);
        assertThat(hostA.mScrollListeners).isEmpty();
        assertThat(hostB.mScrollListeners).isNotEmpty();
        assertThat(snap.getScrollItemState().getCurrentPosition()).isZero();
        snap.attachToRecyclerView(null);
    }

    @Test
    public void getScrollItemStateCoversActiveLayoutGuardsDraggingSettlingAndCorrection() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final TrackingRecyclerView host = new TrackingRecyclerView(activity);
        root.addView(host);
        final SimpleAdapter adapter = mount(host, true, 20);
        final PatternLayoutManager layout = (PatternLayoutManager) host.getLayoutManager();

        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(host);
        assertThat(snap.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);

        // Dragging reports ScrollState.dragging with settled position preserved.
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_DRAGGING;
        host.dispatchScrollState(RecyclerView.SCROLL_STATE_DRAGGING);
        final ScrollItemState dragging = snap.getScrollItemState();
        assertThat(dragging.getScrollState()).isEqualTo(ScrollState.dragging);
        assertThat(dragging.getSettledPosition()).isZero();

        // Corrective snap: scroll listener sees IDLE event while host is already SETTLING.
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        host.dispatchScrollState(RecyclerView.SCROLL_STATE_IDLE);
        final ScrollItemState correcting = snap.getScrollItemState();
        assertThat(correcting.getScrollState()).isEqualTo(ScrollState.settling);
        assertThat(correcting.getTargetPosition()).isZero();

        // Settling event preserves correction; adapter shrink beyond target clamps target to -1.
        host.dispatchScrollState(RecyclerView.SCROLL_STATE_SETTLING);
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_IDLE;
        host.smoothScrollToPosition(15);
        // While smooth scrolling with host reporting IDLE, getScrollItemState stays settling.
        final ScrollItemState smoothIdle = snap.getScrollItemState();
        assertThat(smoothIdle.getScrollState()).isEqualTo(ScrollState.settling);
        assertThat(smoothIdle.getTargetPosition()).isEqualTo(15);

        // Changing adapter invalidates settled position while settling, and null/small adapter
        // clamps out-of-range target.
        final SimpleAdapter smaller = new SimpleAdapter(5);
        host.setAdapter(smaller);
        host.mPendingUpdatesOverride = Boolean.FALSE;
        final ScrollItemState afterSwap = snap.getScrollItemState();
        assertThat(afterSwap.getSettledPosition()).isEqualTo(RecyclerView.NO_POSITION);
        assertThat(afterSwap.getTargetPosition()).isEqualTo(RecyclerView.NO_POSITION);

        // Mutating itemVersion on the same adapter also invalidates settled position.
        host.setAdapter(adapter);
        host.stopScroll();
        host.mPendingUpdatesOverride = null;
        layout(host, 100, 200);
        assertThat(snap.getScrollItemState().getSettledPosition()).isZero();
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_DRAGGING;
        layout.onItemsChanged(host);
        assertThat(snap.getScrollItemState().getSettledPosition())
                .isEqualTo(RecyclerView.NO_POSITION);

        // Active layout guards: pending updates, replaced fling listener, LinearLayoutManager,
        // and detached window all return EMPTY.
        host.mScrollStateOverride = null;
        host.mPendingUpdatesOverride = Boolean.TRUE;
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
        host.mPendingUpdatesOverride = null;

        host.setOnFlingListener(null);
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
        host.setOnFlingListener(snap);

        host.setLayoutManager(new LinearLayoutManager(activity));
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);

        // Corrective snap when findSnapView returns null (non-PatternLayoutManager) sets -1.
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        host.dispatchScrollState(RecyclerView.SCROLL_STATE_IDLE);
        host.mScrollStateOverride = null;

        host.setLayoutManager(layout);
        root.removeView(host);
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
    }

    @Test
    public void nonPatternLayoutHorizontalAndPinnedFallbackCoverSnapHelperCalculations() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final LinearLayoutManager linear = new LinearLayoutManager(activity);
        final PatternSnapHelper snap = new PatternSnapHelper();
        final View orphan = new View(activity);

        assertThat(snap.findSnapView(linear)).isNull();
        assertThat(snap.findTargetSnapPosition(linear, 500, 500))
                .isEqualTo(RecyclerView.NO_POSITION);
        assertThat(snap.calculateDistanceToFinalSnap(linear, orphan)).containsExactly(0, 0);

        // Horizontal PatternLayoutManager uses x distance and vx fling velocity.
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final TrackingRecyclerView horizontal = new TrackingRecyclerView(activity);
        root.addView(horizontal);
        mount(horizontal, false, 15);
        final PatternLayoutManager hLayout = (PatternLayoutManager) horizontal.getLayoutManager();
        horizontal.scrollBy(30, 0);
        final View nearest = snap.findSnapView(hLayout);
        assertThat(nearest).isNotNull();
        final int[] dist = snap.calculateDistanceToFinalSnap(hLayout, nearest);
        assertThat(dist[0]).isNotZero();
        assertThat(dist[1]).isZero();
        assertThat(snap.findTargetSnapPosition(hLayout, 900, 0)).isEqualTo(1);

        // Unattached view with invalid layout position returns [0, 0].
        final RecyclerView.LayoutParams badParams = new RecyclerView.LayoutParams(10, 10);
        orphan.setLayoutParams(badParams);
        final View removed = hLayout.getChildAt(0);
        hLayout.removeView(removed);
        // Layout position of a detached/non-child view without valid position yields safe [0, 0]
        // or bounded result when queried on a pinned header layout.
        final TrackingRecyclerView pinnedHost = new TrackingRecyclerView(activity);
        root.addView(pinnedHost);
        final GridPatternGroupDefinition single =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        final PatternLayoutManager pinnedLayout =
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(single));
        pinnedLayout.setSectionLayoutLookup(child -> SectionLayout.rows().withPinnedHeader(40));
        pinnedHost.setItemAnimator(null);
        pinnedHost.setLayoutManager(pinnedLayout);
        pinnedHost.setAdapter(new SimpleAdapter(10));
        layout(pinnedHost, 100, 200);
        // Scroll so the pinned header's natural origin is off-screen while body tiles remain.
        pinnedHost.scrollBy(0, 80);
        final View pinnedSnap = snap.findSnapView(pinnedLayout);
        assertThat(pinnedSnap).isNotNull();
        assertThat(pinnedLayout.getPosition(pinnedSnap)).isGreaterThan(0);
    }

    private static SimpleAdapter mount(
            final RecyclerView host, final boolean vertical, final int count) {
        final GridPatternGroupDefinition single =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        final PatternLayoutManager layout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        0,
                        1f,
                        Collections.singletonList(single));
        final SimpleAdapter adapter = new SimpleAdapter(count);
        host.setItemAnimator(null);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        layout(host, vertical ? 100 : 200, vertical ? 200 : 100);
        return adapter;
    }

    private static void layout(final RecyclerView host, final int width, final int height) {
        host.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, width, height);
    }

    private static final class TrackingRecyclerView extends RecyclerView {
        final List<OnScrollListener> mScrollListeners = new ArrayList<>();
        final List<OnScrollListener> mRemovedListeners = new ArrayList<>();
        boolean mFailOnSetFling;
        Integer mScrollStateOverride;
        Boolean mPendingUpdatesOverride;

        TrackingRecyclerView(final Activity activity) {
            super(activity);
        }

        @Override
        public void addOnScrollListener(final OnScrollListener listener) {
            mScrollListeners.add(listener);
            super.addOnScrollListener(listener);
        }

        @Override
        public void removeOnScrollListener(final OnScrollListener listener) {
            mScrollListeners.remove(listener);
            mRemovedListeners.add(listener);
            super.removeOnScrollListener(listener);
        }

        @Override
        public void setOnFlingListener(final OnFlingListener onFlingListener) {
            if (mFailOnSetFling && onFlingListener != null) {
                throw new IllegalStateException("simulated fling failure");
            }
            super.setOnFlingListener(onFlingListener);
        }

        @Override
        public int getScrollState() {
            return mScrollStateOverride != null
                    ? mScrollStateOverride.intValue()
                    : super.getScrollState();
        }

        @Override
        public boolean hasPendingAdapterUpdates() {
            return mPendingUpdatesOverride != null
                    ? mPendingUpdatesOverride.booleanValue()
                    : super.hasPendingAdapterUpdates();
        }

        void dispatchScrollState(final int state) {
            for (final OnScrollListener listener : new ArrayList<>(mScrollListeners)) {
                listener.onScrollStateChanged(this, state);
            }
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View view) {
            super(view);
        }
    }

    private static final class SimpleAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final int mCount;

        SimpleAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            return new SimpleHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }
}
