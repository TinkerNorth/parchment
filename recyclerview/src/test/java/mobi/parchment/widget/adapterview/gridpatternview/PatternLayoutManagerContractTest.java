// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.recyclerview.internal.PatternSectionIndexCache;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerContractTest {

    @Test
    public void constructorValidatesOrientationSpacingRatioAndNonEmptyDrawableGroups() {
        final List<GridPatternGroupDefinition> valid =
                Collections.singletonList(
                        new GridPatternGroupDefinition(
                                true,
                                Collections.singletonList(
                                        new GridPatternItemDefinition(0, 0, 1, 1))));
        assertThatThrownBy(() -> new PatternLayoutManager(99, 0, 1f, valid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PatternLayoutManager(RecyclerView.VERTICAL, -1, 1f, valid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> new PatternLayoutManager(RecyclerView.VERTICAL, 0, Float.NaN, valid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new PatternLayoutManager(
                                RecyclerView.VERTICAL, 0, Float.POSITIVE_INFINITY, valid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PatternLayoutManager(RecyclerView.VERTICAL, 0, 0f, valid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new PatternLayoutManager(
                                RecyclerView.VERTICAL, 0, 1f, Collections.emptyList()))
                .isInstanceOf(IllegalArgumentException.class);

        final GridPatternGroupDefinition emptyGroup =
                new GridPatternGroupDefinition(true, Collections.emptyList());
        assertThatThrownBy(() ->
                        new PatternLayoutManager(
                                RecyclerView.VERTICAL,
                                0,
                                1f,
                                Collections.singletonList(emptyGroup)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void wrongAxisScrollMetricsCommittedScenesAndLifecycleGuardsBehaveCorrectly() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final OverrideRecyclerView host = new OverrideRecyclerView(activity);
        root.addView(host);

        final PatternLayoutManager vertical = singlePattern(true);
        // Before layout: media tile dimensions return 0; setUseLogicalDirection on vertical is
        // ignored; onRestoreInstanceState(null) is a no-op.
        assertThat(vertical.mediaTileWidth(0)).isZero();
        assertThat(vertical.mediaTileHeight(0)).isZero();
        vertical.setUseLogicalDirection(true);
        vertical.onRestoreInstanceState(null);

        final SimpleAdapter unstable = new SimpleAdapter(12, false);
        host.setItemAnimator(null);
        host.setLayoutManager(vertical);
        host.setAdapter(unstable);
        layout(host, 100, 200);

        final RecyclerView.State state = new RecyclerView.State();
        // Wrong-axis scroll & metrics on vertical layout manager all return 0.
        assertThat(vertical.scrollHorizontallyBy(50, null, state)).isZero();
        assertThat(vertical.computeHorizontalScrollOffset(state)).isZero();
        assertThat(vertical.computeHorizontalScrollRange(state)).isZero();
        assertThat(vertical.computeHorizontalScrollExtent(state)).isZero();

        // smoothScrollToPosition with empty state returns early without starting a scroller.
        vertical.smoothScrollToPosition(host, new RecyclerView.State(), 0);
        assertThat(vertical.isSmoothScrolling()).isFalse();

        // CommittedScenes.key() throws on unstable IDs; committedScenes() gates detached/wrong
        // host/computingLayout/pendingUpdates/viewport resize.
        final PatternLayoutManager.CommittedScenes scenes = vertical.committedScenes(host);
        assertThat(scenes).isNotNull();
        assertThatThrownBy(() -> scenes.key(0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("stable adapter IDs");

        host.mComputingLayout = Boolean.TRUE;
        assertThat(vertical.committedScenes(host)).isNull();
        host.mComputingLayout = null;
        host.mPendingUpdates = Boolean.TRUE;
        assertThat(vertical.committedScenes(host)).isNull();
        host.mPendingUpdates = null;
        assertThat(vertical.committedScenes(new RecyclerView(activity))).isNull();

        // Resizing viewport creates a refreshed CommittedScenes snapshot.
        layout(host, 100, 240);
        assertThat(vertical.committedScenes(host)).isNotSameAs(scenes);

        // Non-chapter accessibility action delegates through resolveScrollAction on reversed
        // layout.
        vertical.setReverseLayout(true);
        layout(host, 100, 240);
        vertical.performAccessibilityAction(
                null, state, AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD, null);

        // Detached section structure mutation invalidates section cache.
        vertical.setSectionLayoutLookup(child -> SectionLayout.rows());
        root.removeView(host);
        assertThat(vertical.committedScenes(host)).isNull();
        vertical.onItemsAdded(host, 0, 1);

        // Horizontal manager wrong-axis vertical scroll & metrics all return 0.
        final PatternLayoutManager horizontal = singlePattern(false);
        final RecyclerView hHost = new RecyclerView(activity);
        root.addView(hHost);
        hHost.setItemAnimator(null);
        hHost.setLayoutManager(horizontal);
        hHost.setAdapter(new SimpleAdapter(12, true));
        layout(hHost, 200, 100);
        assertThat(horizontal.scrollVerticallyBy(50, null, state)).isZero();
        assertThat(horizontal.computeVerticalScrollOffset(state)).isZero();
        assertThat(horizontal.computeVerticalScrollRange(state)).isZero();
        assertThat(horizontal.computeVerticalScrollExtent(state)).isZero();

        // Setting lookup while a pending position is queued skips capturing a policy anchor.
        horizontal.scrollToPosition(5);
        horizontal.setSectionLayoutLookup(child -> SectionLayout.grid(2));
        layout(hHost, 200, 100);
        assertThat(horizontal.findViewByPosition(5)).isNotNull();

        // Switching away from horizontal manager to LinearLayoutManager clears stale host in
        // syncHostAndAdapter when re-used later.
        hHost.setLayoutManager(new LinearLayoutManager(activity));
        final RecyclerView secondHost = new RecyclerView(activity);
        root.addView(secondHost);
        secondHost.setAdapter(new SimpleAdapter(6, false));
        secondHost.setLayoutManager(horizontal);
        layout(secondHost, 200, 100);
        assertThat(horizontal.getChildCount()).isPositive();
    }

    @Test
    public void sectionBridgeCoversHeaderOnlyMosaicEqualLaneSharingCancellationAndDecorations() {
        final List<GridPatternGroupDefinition> fallbackDefs =
                Collections.singletonList(
                        new GridPatternGroupDefinition(
                                true,
                                Collections.singletonList(
                                        new GridPatternItemDefinition(0, 0, 1, 1))));
        final SectionBridge bridge = new SectionBridge(true, fallbackDefs, Runnable::run);

        // Null lookup returns null immediately.
        assertThat(
                        bridge.readAndCompile(
                                Collections.singletonList(new SimpleAdapter(2, false)),
                                new int[1],
                                new int[2],
                                2,
                                () -> false))
                .isNull();

        // SectionLayout with header-only (maxBody == 0), shared equal-lane layout across two
        // sections of growing sizes, multi-group repeating mosaic, and non-equal-lane custom tile.
        final SimpleAdapter headerOnly = new SimpleAdapter(1, false);
        final SimpleAdapter smallGrid = new SimpleAdapter(2, false);
        final SimpleAdapter bigGrid = new SimpleAdapter(6, false);
        final SimpleAdapter multiMosaic = new SimpleAdapter(8, false);
        final SimpleAdapter emptySec = new SimpleAdapter(0, false);

        final SectionLayout sharedGrid = SectionLayout.grid(3);
        final GridPatternGroupDefinition mosaicGroupA =
                new GridPatternGroupDefinition(
                        true,
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 2, 1),
                                new GridPatternItemDefinition(0, 1, 1, 1)));
        final GridPatternGroupDefinition mosaicGroupB =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 2)));
        final SectionLayout repeatingMosaic = SectionLayout.mosaic(mosaicGroupA, mosaicGroupB);

        bridge.setLookup(child -> {
            if (child == headerOnly) return SectionLayout.rows().withHeader(40);
            if (child == smallGrid || child == bigGrid) return sharedGrid;
            if (child == multiMosaic) return repeatingMosaic;
            return null;
        });

        final List<RecyclerView.Adapter<?>> children =
                Arrays.asList(headerOnly, smallGrid, bigGrid, multiMosaic, emptySec);
        final int[] counts = new int[children.size()];
        final int[] starts = new int[children.size() + 1];
        final PatternSectionIndexCache.CompiledSections compiled =
                bridge.readAndCompile(children, counts, starts, 17, () -> false);
        assertThat(compiled).isNotNull();

        // Mismatched expected count or cancelled check returns null.
        assertThat(bridge.readAndCompile(children, counts, starts, 99, () -> false)).isNull();
        assertThat(bridge.readAndCompile(children, counts, starts, 17, () -> true)).isNull();

        // Horizontal SectionBridge with non-equal-lane tile exercises horizontal isEqualLaneGrid.
        final SectionBridge horizBridge =
                new SectionBridge(
                        false,
                        Collections.singletonList(
                                new GridPatternGroupDefinition(
                                        false,
                                        Collections.singletonList(
                                                new GridPatternItemDefinition(0, 0, 1, 1)))),
                        Runnable::run);
        final GridPatternGroupDefinition offsetHoriz =
                new GridPatternGroupDefinition(
                        false,
                        Collections.singletonList(new GridPatternItemDefinition(1, 0, 1, 1)));
        horizBridge.setLookup(child -> SectionLayout.mosaic(offsetHoriz));
        final List<RecyclerView.Adapter<?>> hChildren =
                Collections.singletonList(new SimpleAdapter(4, false));
        assertThat(horizBridge.readAndCompile(hChildren, new int[1], new int[2], 4, () -> false))
                .isNotNull();

        // commitDecorations handles null snapshot cleanly.
        bridge.commitDecorations(null, 100, 0, 1f, 0L, null, false);

        // Decorated ConcatAdapter mounted on PatternLayoutManager covers decoration breadth cache.
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView rv = new RecyclerView(activity);
        activity.setContentView(rv);
        final PatternLayoutManager decoratedLayout = singlePattern(true);
        final SectionDecoration deco = new SectionDecoration() {};
        decoratedLayout.setSectionLayoutLookup(child -> SectionLayout.rows().withDecoration(deco));
        rv.setItemAnimator(null);
        rv.setLayoutManager(decoratedLayout);
        rv.setAdapter(new ConcatAdapter(new SimpleAdapter(4, false), new SimpleAdapter(4, false)));
        layout(rv, 100, 200);
        layout(rv, 120, 200);
        assertThat(decoratedLayout.getChildCount()).isPositive();
    }

    private static PatternLayoutManager singlePattern(final boolean vertical) {
        final GridPatternGroupDefinition single =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                0,
                1f,
                Collections.singletonList(single));
    }

    private static void layout(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static final class OverrideRecyclerView extends RecyclerView {
        Boolean mComputingLayout;
        Boolean mPendingUpdates;

        OverrideRecyclerView(final Activity activity) {
            super(activity);
        }

        @Override
        public boolean isComputingLayout() {
            return mComputingLayout != null
                    ? mComputingLayout.booleanValue()
                    : super.isComputingLayout();
        }

        @Override
        public boolean hasPendingAdapterUpdates() {
            return mPendingUpdates != null
                    ? mPendingUpdates.booleanValue()
                    : super.hasPendingAdapterUpdates();
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class SimpleAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final int mCount;

        SimpleAdapter(final int count, final boolean stableIds) {
            mCount = count;
            setHasStableIds(stableIds);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return hasStableIds() ? position : RecyclerView.NO_ID;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            return new SimpleHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }
}
