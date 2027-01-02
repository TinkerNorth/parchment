// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternFocusNavigatorTest {

    @Test
    public void
            requestChildRectangleClearingHeaderCoversAxesReverseImmediateAndFocusedVisibility() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecordingRecyclerView host = new RecordingRecyclerView(activity);
        final StubLayoutManager layout = new StubLayoutManager();
        activity.setContentView(host);
        host.setLayoutManager(layout);
        host.setAdapter(new SimpleAdapter(4, true));
        host.setPadding(10, 10, 10, 10);
        host.measure(
                View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 220, 220);

        final View child = layout.getChildAt(0);
        assertThat(child).isNotNull();
        final Rect vRect = new Rect(0, 0, 100, 60);
        final Rect hRect = new Rect(0, 0, 60, 100);

        // 1) Already clear of pinned header -> dx == 0 && dy == 0 -> returns false.
        child.layout(10, 80, 110, 140);
        assertThat(clearHeader(layout, host, child, vRect, true, false, true, false)).isFalse();
        assertThat(host.mScrollCalls).isZero();

        // 2) Vertical forward immediate=false -> smoothScrollBy clears top header.
        child.layout(10, 20, 110, 80);
        assertThat(clearHeader(layout, host, child, vRect, false, false, true, false)).isTrue();
        assertThat(host.mSmoothScrollCalls).isEqualTo(1);
        assertThat(host.mLastDy).isEqualTo(-30);

        // 3) Vertical reverseLayout=true clears bottom header.
        child.layout(10, 140, 110, 200);
        assertThat(clearHeader(layout, host, child, vRect, true, false, true, true)).isTrue();
        assertThat(host.mScrollCalls).isEqualTo(1);
        assertThat(host.mLastDy).isEqualTo(30);

        // 4) Horizontal reverseLayout=false clears left header; reverseLayout=true clears right.
        child.layout(20, 10, 80, 110);
        assertThat(clearHeader(layout, host, child, hRect, true, false, false, false)).isTrue();
        assertThat(host.mLastDx).isEqualTo(-30);

        child.layout(140, 10, 200, 110);
        assertThat(clearHeader(layout, host, child, hRect, false, false, false, true)).isTrue();
        assertThat(host.mLastDx).isEqualTo(30);

        // 5) focusedChildVisible=true with no focused child aborts.
        host.mFocusedChildOverride = null;
        child.layout(10, 20, 110, 80);
        assertThat(clearHeader(layout, host, child, vRect, true, true, true, false)).isFalse();

        // 6) focusedChildVisible=true where focused child stays inside viewport allows scroll.
        final View focused = layout.getChildAt(1);
        host.mFocusedChildOverride = focused;
        focused.layout(30, 80, 130, 140);
        assertThat(clearHeader(layout, host, child, vRect, true, true, true, false)).isTrue();

        // 7) Focused child pushed outside each of the 4 edges aborts scroll.
        focused.layout(30, 190, 130, 210);
        assertThat(clearHeader(layout, host, child, vRect, true, true, true, false)).isFalse();

        child.layout(10, 140, 110, 200);
        focused.layout(30, 10, 130, 30);
        assertThat(clearHeader(layout, host, child, vRect, true, true, true, true)).isFalse();

        child.layout(20, 10, 80, 110);
        focused.layout(190, 30, 210, 130);
        assertThat(clearHeader(layout, host, child, hRect, true, true, false, false)).isFalse();

        child.layout(140, 10, 200, 110);
        focused.layout(10, 30, 30, 130);
        assertThat(clearHeader(layout, host, child, hRect, true, true, false, true)).isFalse();
    }

    @Test
    public void findNextOffscreenFocusHandlesGuardsBoundariesAndBackwardMultiChunkSearch() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = new RecyclerView(activity);
        final StubLayoutManager layout = new StubLayoutManager();
        final SimpleAdapter adapter = new SimpleAdapter(6, true);
        activity.setContentView(host);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        host.measure(
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 100, 100);

        final PatternFocusNavigator.SearchHost noOpHost =
                new PatternFocusNavigator.SearchHost() {
                    @Override
                    public void fillChunk(
                            final RecyclerView.Recycler recycler,
                            final long chunkStart,
                            final long chunkEnd,
                            final boolean preLayout) {}

                    @Override
                    public boolean isPositionVisible(final int position) {
                        return position == 0;
                    }
                };
        final RecyclerView.State state = new RecyclerView.State();

        // Guard checks: zero viewport, orthogonal direction, empty layout, null first child.
        assertThat(findOffscreen(layout, noOpHost, null, View.FOCUS_DOWN, state, 0L, 0)).isNull();
        assertThat(findOffscreen(layout, noOpHost, null, View.FOCUS_LEFT, state, 0L, 100)).isNull();
        assertThat(
                        findOffscreen(
                                new EmptyLayoutManager(),
                                noOpHost,
                                null,
                                View.FOCUS_DOWN,
                                state,
                                0L,
                                100))
                .isNull();
        assertThat(
                        findOffscreen(
                                new NullChildLayoutManager(),
                                noOpHost,
                                null,
                                View.FOCUS_DOWN,
                                state,
                                0L,
                                100))
                .isNull();

        // Forward and backward content boundary breaks.
        assertThat(
                        findOffscreen(
                                layout,
                                noOpHost,
                                layout.getChildAt(0),
                                View.FOCUS_DOWN,
                                state,
                                500L,
                                100))
                .isNull();
        assertThat(
                        findOffscreen(
                                layout,
                                noOpHost,
                                layout.getChildAt(0),
                                View.FOCUS_UP,
                                state,
                                0L,
                                100))
                .isNull();

        // Backward search with null focused view expands backward chunks and stops at boundary.
        final int[] chunksFilled = new int[1];
        final PatternFocusNavigator.SearchHost countingHost =
                new PatternFocusNavigator.SearchHost() {
                    @Override
                    public void fillChunk(
                            final RecyclerView.Recycler recycler,
                            final long chunkStart,
                            final long chunkEnd,
                            final boolean preLayout) {
                        chunksFilled[0]++;
                    }

                    @Override
                    public boolean isPositionVisible(final int position) {
                        return true;
                    }
                };
        for (int i = 0; i < layout.getChildCount(); i++) {
            layout.getChildAt(i).setFocusable(false);
        }
        assertThat(findOffscreen(layout, countingHost, null, View.FOCUS_UP, state, 200L, 100))
                .isNull();
        assertThat(chunksFilled[0]).isEqualTo(2);
    }

    @Test
    public void pinnedHeaderClearanceAndFocusedCandidateGuardsHandleEdgeInputs() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View row = new View(activity);
        final StubLayoutManager layout = new StubLayoutManager();
        final PatternViewportEngine engine = squareVerticalEngine(10, 100);
        final PatternViewportEngine pinnedEngine =
                PatternViewportEngine.forSections(
                        PatternViewportEngine.Template.of(
                                true,
                                Collections.singletonList(
                                        PatternViewportEngine.GroupSpec.of(
                                                true,
                                                Collections.singletonList(
                                                        new PatternViewportEngine.TileSpec(
                                                                0, 0, 1, 1))))),
                        new int[] {10},
                        new PatternViewportEngine.SectionSpec[] {
                            PatternViewportEngine.SectionSpec.grid(1, 48, true, 0)
                        },
                        100,
                        0,
                        1f);
        final PatternPinnedHeader pinned = pinnedEngine.pinnedHeaderAt(0L);

        assertThat(PatternFocusNavigator.pinnedHeaderClearanceFor(layout, null, row, 0L, 200))
                .isZero();
        assertThat(PatternFocusNavigator.pinnedHeaderClearanceFor(layout, pinned, null, 0L, 200))
                .isZero();

        // Guard cases and forward/backward/zero-delta movement checks.
        assertThat(movingToward(row, null, 5, engine, 0L, 50L)).isFalse();
        assertThat(movingToward(row, row, -1, engine, 0L, 50L)).isFalse();
        assertThat(movingToward(row, row, 10, engine, 0L, 50L)).isFalse();
        assertThat(movingToward(row, row, 5, null, 0L, 50L)).isFalse();
        assertThat(movingToward(row, row, 5, engine, 0L, 50L)).isTrue();
        assertThat(movingToward(row, row, 1, engine, 0L, 50L)).isFalse();
        assertThat(movingToward(row, row, 0, engine, 400L, 300L)).isTrue();
        assertThat(movingToward(row, row, 5, engine, 400L, 300L)).isFalse();
        assertThat(movingToward(row, row, 5, engine, 300L, 300L)).isFalse();
    }

    private static boolean clearHeader(
            final RecyclerView.LayoutManager layout,
            final RecyclerView host,
            final View child,
            final Rect rect,
            final boolean immediate,
            final boolean focusedChildVisible,
            final boolean vertical,
            final boolean reverseLayout) {
        return PatternFocusNavigator.requestChildRectangleClearingHeader(
                layout,
                host,
                child,
                rect,
                immediate,
                focusedChildVisible,
                vertical,
                reverseLayout,
                40);
    }

    private static View findOffscreen(
            final RecyclerView.LayoutManager layout,
            final PatternFocusNavigator.SearchHost host,
            final View focused,
            final int direction,
            final RecyclerView.State state,
            final long offset,
            final int viewportSize) {
        return PatternFocusNavigator.findNextOffscreenFocus(
                layout,
                host,
                focused,
                direction,
                null,
                state,
                true,
                false,
                offset,
                600L,
                viewportSize);
    }

    private static boolean movingToward(
            final View row,
            final View focusedChild,
            final int position,
            final PatternViewportEngine engine,
            final long previousOffset,
            final long nextOffset) {
        return PatternFocusNavigator.isFocusedCandidateMovingTowardViewport(
                row, focusedChild, position, engine, 10, previousOffset, nextOffset, 200);
    }

    private static PatternViewportEngine squareVerticalEngine(
            final int count, final int breadthPx) {
        final PatternViewportEngine.TileSpec tile = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(true, Collections.singletonList(tile));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(true, Collections.singletonList(group));
        return PatternViewportEngine.forChapters(template, new int[0], count, breadthPx, 0, 1f);
    }

    private static final class RecordingRecyclerView extends RecyclerView {
        int mScrollCalls;
        int mSmoothScrollCalls;
        int mLastDx;
        int mLastDy;
        View mFocusedChildOverride;

        RecordingRecyclerView(final Activity activity) {
            super(activity);
        }

        @Override
        public View getFocusedChild() {
            return mFocusedChildOverride;
        }

        @Override
        public void scrollBy(final int x, final int y) {
            mScrollCalls++;
            mLastDx = x;
            mLastDy = y;
        }

        @Override
        public void smoothScrollBy(final int dx, final int dy) {
            mSmoothScrollCalls++;
            mLastDx = dx;
            mLastDy = dy;
        }
    }

    private static final class StubLayoutManager extends RecyclerView.LayoutManager {
        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(100, 100);
        }

        @Override
        public void onLayoutChildren(
                final RecyclerView.Recycler recycler, final RecyclerView.State state) {
            detachAndScrapAttachedViews(recycler);
            final int count = Math.min(2, state.getItemCount());
            for (int i = 0; i < count; i++) {
                final View child = recycler.getViewForPosition(i);
                addView(child);
                measureChildWithMargins(child, 0, 0);
                layoutDecoratedWithMargins(child, 10, 10 + i * 60, 110, 70 + i * 60);
            }
        }
    }

    private static final class EmptyLayoutManager extends RecyclerView.LayoutManager {
        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(-2, -2);
        }
    }

    private static final class NullChildLayoutManager extends RecyclerView.LayoutManager {
        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(-2, -2);
        }

        @Override
        public int getLayoutDirection() {
            return View.LAYOUT_DIRECTION_LTR;
        }

        @Override
        public int getChildCount() {
            return 1;
        }

        @Override
        public View getChildAt(final int index) {
            return null;
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View view) {
            super(view);
        }
    }

    private static final class SimpleAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final int mCount;
        private final boolean mFocusable;

        SimpleAdapter(final int count, final boolean focusable) {
            mCount = count;
            mFocusable = focusable;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View view = new View(parent.getContext());
            view.setFocusable(mFocusable);
            return new SimpleHolder(view);
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }
}
