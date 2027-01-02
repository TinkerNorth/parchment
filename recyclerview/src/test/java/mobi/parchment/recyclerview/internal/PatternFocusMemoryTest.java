// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.widget.adapterview.SnapAlignment;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternFocusMemoryTest {

    @Test
    public void rememberMutationsSaveAndFindTargetCoverFallbacksVisibilityAndBounds() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final RecyclerView host = new RecyclerView(activity);
        final SimpleLayoutManager layout = new SimpleLayoutManager();
        final RowAdapter adapter = new RowAdapter(6, true);
        root.addView(host);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        layout(host, 200, 300);

        final PatternFocusMemory memory = new PatternFocusMemory();
        // NO_POSITION is ignored.
        memory.remember(RecyclerView.NO_POSITION, 1L, View.NO_ID, true);
        assertThat(memory.hasMemory()).isFalse();

        // rememberChild null guards and valid capture (row vs descendant).
        final View row1 = layout.findViewByPosition(1);
        final View btn1 = row1.findViewById(android.R.id.button1);
        memory.rememberChild(null, layout, row1, btn1);
        memory.rememberChild(host, layout, null, btn1);
        memory.rememberChild(host, layout, row1, null);
        assertThat(memory.hasMemory()).isFalse();

        memory.rememberChild(host, layout, row1, btn1);
        assertThat(memory.position()).isEqualTo(1);
        assertThat(memory.id()).isEqualTo(101L);
        assertThat(memory.descendantId()).isEqualTo(android.R.id.button1);
        assertThat(memory.isRow()).isFalse();

        // onItemsRemoved: before, after, containing, and when empty.
        memory.onItemsRemoved(3, 1);
        assertThat(memory.position()).isEqualTo(1);
        memory.onItemsRemoved(0, 1);
        assertThat(memory.position()).isZero();
        memory.onItemsRemoved(0, 1);
        assertThat(memory.hasMemory()).isFalse();
        memory.onItemsRemoved(0, 1);

        // saveTo with null host vs live focus on row and descendant.
        memory.remember(2, 102L, android.R.id.button1, false);
        final Bundle fromNullHost = new Bundle();
        memory.saveTo(fromNullHost, null, layout);
        assertThat(fromNullHost.getInt("focusedPosition")).isEqualTo(2);

        btn1.requestFocus();
        final Bundle fromDescendant = new Bundle();
        memory.saveTo(fromDescendant, host, layout);
        assertThat(fromDescendant.getInt("focusedPosition")).isEqualTo(1);
        assertThat(fromDescendant.getBoolean("focusedIsRow")).isFalse();

        row1.setFocusableInTouchMode(true);
        row1.requestFocus();
        final Bundle fromRow = new Bundle();
        memory.saveTo(fromRow, host, layout);
        assertThat(fromRow.getBoolean("focusedIsRow")).isTrue();

        // findTarget guards: null host, empty itemCount, out-of-range position, invisible pos.
        final Rect viewport = new Rect(0, 0, 200, 300);
        assertThat(memory.findTarget(null, adapter, layout, 6, pos -> true, viewport)).isNull();
        assertThat(memory.findTarget(host, adapter, layout, 0, pos -> true, viewport)).isNull();

        // Stable ID lookup misses (nonexistent ID), falls back to mPosition; missing position ->
        // null.
        memory.remember(99, 9999L, View.NO_ID, true);
        assertThat(memory.findTarget(host, adapter, layout, 6, pos -> true, viewport)).isNull();

        // Stable ID lookup hits row 1, but visibility predicate returns false -> null.
        memory.remember(1, 101L, View.NO_ID, true);
        assertThat(memory.findTarget(host, adapter, layout, 6, pos -> false, viewport)).isNull();

        // Non-row with NO_ID descendantId falls back to row.
        memory.remember(1, RecyclerView.NO_ID, View.NO_ID, false);
        assertThat(memory.findTarget(host, adapter, layout, 6, pos -> true, null)).isSameAs(row1);

        // Non-row with missing descendant ID returns null.
        memory.remember(1, 101L, 0x123456, false);
        assertThat(memory.findTarget(host, adapter, layout, 6, pos -> true, viewport)).isNull();

        // Descendant hidden (INVISIBLE) returns null; visible outside laidOutViewport returns null.
        memory.remember(1, 101L, android.R.id.button1, false);
        btn1.setVisibility(View.INVISIBLE);
        assertThat(memory.findTarget(host, adapter, layout, 6, pos -> true, viewport)).isNull();
        btn1.setVisibility(View.VISIBLE);
        assertThat(memory.findTarget(host, adapter, layout, 6, pos -> true, new Rect(0, 0, 0, 0)))
                .isSameAs(btn1);
        assertThat(
                        memory.findTarget(
                                host,
                                adapter,
                                layout,
                                6,
                                pos -> true,
                                new Rect(500, 500, 600, 600)))
                .isNull();
        assertThat(memory.findTarget(host, adapter, layout, 6, pos -> true, viewport))
                .isSameAs(btn1);
    }

    @Test
    public void focusKeylineHandlesAwaitIdleScrollStatesReducedMotionAndNotOwnedHost() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final OverrideRecyclerView host = new OverrideRecyclerView(activity);
        activity.setContentView(host);
        final FakeKeylineHost keylineHost = new FakeKeylineHost();
        final PatternFocusKeyline keyline =
                new PatternFocusKeyline(
                        keylineHost, SnapAlignment.START, new PatternReducedMotion());

        // Null host request is safe; settling or smooth-scrolling defers until idle.
        keyline.scheduleOrAwaitIdle(null);
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        keyline.scheduleOrAwaitIdle(host);

        // Non-idle settling preserves awaiting-idle; dragging clears it; idle drains it.
        keyline.onScrollStateChanged(RecyclerView.SCROLL_STATE_SETTLING, host);
        keyline.onScrollStateChanged(RecyclerView.SCROLL_STATE_IDLE, host);
        keyline.onScrollStateChanged(RecyclerView.SCROLL_STATE_SETTLING, host);
        keyline.onScrollStateChanged(RecyclerView.SCROLL_STATE_DRAGGING, host);

        keylineHost.mSmoothScrolling = true;
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_IDLE;
        keyline.scheduleOrAwaitIdle(host);
        keylineHost.mSmoothScrolling = false;

        // distance() checks owned host, settling, and dragging states.
        final View child = new View(activity);
        keylineHost.mOwned = false;
        assertThat(keyline.distance(host, child)).isZero();
        keylineHost.mOwned = true;
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        assertThat(keyline.distance(host, child)).isZero();
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_DRAGGING;
        assertThat(keyline.distance(host, child)).isZero();

        // scroll() guards canScrollBy, fling/smooth-scroll immediate fallback, and smooth pivot.
        keylineHost.mCanScroll = false;
        keyline.scroll(host, 50);
        assertThat(host.mScrollByCalls).isZero();

        keylineHost.mCanScroll = true;
        keylineHost.mSmoothScrolling = true;
        keyline.scroll(host, 50);
        assertThat(host.mScrollByCalls).isEqualTo(1);

        // Smooth pivot on horizontal axis clears pivot flag if host remains idle.
        keylineHost.mSmoothScrolling = false;
        keylineHost.mVertical = false;
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_IDLE;
        keyline.scroll(host, 40);
        assertThat(keyline.isPivotScrolling()).isFalse();

        // Smooth pivot while host transitions to SETTLING keeps pivot flag true.
        host.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        keyline.scroll(host, 40);
        assertThat(keyline.isPivotScrolling()).isTrue();
        keyline.clearPivotScrolling();
        assertThat(keyline.isPivotScrolling()).isFalse();
    }

    @Test
    public void policyAnchorCaptureSaveRestoreOffsetAndResolveCoverEdgeBranches() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final RecyclerView host = new RecyclerView(activity);
        final SimpleLayoutManager layout = new SimpleLayoutManager();
        final RowAdapter adapter = new RowAdapter(6, true);
        root.addView(host);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        layout(host, 200, 300);

        final Rect viewport = new Rect(0, 0, 200, 300);
        final RecyclerPolicyAnchor.LeadingInsetMeasure inset = (b, v) -> b.top - v.top;

        // Null host or empty viewport returns null.
        assertThat(RecyclerPolicyAnchor.capture(null, layout, inset, viewport, null)).isNull();
        assertThat(RecyclerPolicyAnchor.capture(host, layout, inset, new Rect(), null)).isNull();
        assertThat(RecyclerPolicyAnchor.read(null)).isNull();

        // Capture with unnamed focused descendant produces null keyboard bundle on save().
        final View row0 = layout.findViewByPosition(0);
        final Button unnamed = new Button(activity);
        unnamed.setFocusableInTouchMode(true);
        ((ViewGroup) row0).addView(unnamed, new FrameLayout.LayoutParams(50, 50));
        unnamed.layout(0, 0, 50, 50);
        assertThat(unnamed.requestFocus()).isTrue();
        final PatternViewportEngine pinnedEngine = pinnedVerticalEngine(6);
        final PatternPinnedHeader pinnedHeader = pinnedEngine.pinnedHeaderAt(0L);
        final RecyclerPolicyAnchor unnamedAnchor =
                RecyclerPolicyAnchor.capture(host, layout, inset, viewport, pinnedHeader);
        assertThat(unnamedAnchor).isNotNull();
        assertThat(unnamedAnchor.save().getBundle("keyboard")).isNull();

        // offset() with pinned header matching vs mismatching fallback.
        assertThat(unnamedAnchor.offset(0, pinnedEngine, 300, 20L)).isEqualTo(20L);
        assertThat(unnamedAnchor.offset(2, pinnedEngine, 300, 20L)).isGreaterThanOrEqualTo(0L);

        // Capture with accessibility-focused nested view when no keyboard focus is present.
        final Button external = new Button(activity);
        external.setFocusableInTouchMode(true);
        root.addView(external);
        external.requestFocus();
        final View row2 = layout.findViewByPosition(2);
        final FocusableButton btn2 = row2.findViewById(android.R.id.button1);
        btn2.mA11yFocused = true;
        // Hide row 0 to cover visible() == false branch.
        row0.setVisibility(View.INVISIBLE);
        final RecyclerPolicyAnchor a11yAnchor =
                RecyclerPolicyAnchor.capture(host, layout, inset, viewport, null);
        assertThat(a11yAnchor).isNotNull();
        btn2.mA11yFocused = false;
        row0.setVisibility(View.VISIBLE);

        // Restored anchor resolves via stable ID (found and not-found) and unstable/null adapter.
        final Bundle saved = a11yAnchor.save();
        final RecyclerPolicyAnchor restored = RecyclerPolicyAnchor.read(saved);
        assertThat(restored.resolve(adapter, 6)).isEqualTo(2);
        assertThat(restored.resolve(null, 2)).isEqualTo(1);
        final Bundle missingId = new Bundle(saved);
        missingId.putLong("id", 99999L);
        final RecyclerPolicyAnchor restoredMissing = RecyclerPolicyAnchor.read(missingId);
        assertThat(restoredMissing.resolve(adapter, 6)).isEqualTo(2);

        // restoreFocus skips when host is null, no keyboard control, or external view owns focus.
        btn2.requestFocus();
        final RecyclerPolicyAnchor kbAnchor =
                RecyclerPolicyAnchor.capture(host, layout, inset, viewport, null);
        final RecyclerPolicyAnchor kbRestored = RecyclerPolicyAnchor.read(kbAnchor.save());
        kbRestored.restoreFocus(null, layout, viewport, true, 2);
        a11yAnchor.restoreFocus(host, layout, viewport, true, 2);
        external.requestFocus();
        kbRestored.restoreFocus(host, layout, viewport, false, 2);
        assertThat(external.isFocused()).isTrue();
        // When ownedKeyboard is true, restores focus to descendant via stable ID lookup.
        kbRestored.restoreFocus(host, layout, viewport, true, 2);
        assertThat(btn2.isFocused()).isTrue();

        // Missing stable ID holder returns null cleanly during restoreFocus.
        final Bundle missingKb = kbAnchor.save();
        missingKb.getBundle("keyboard").putLong("id", 77777L);
        RecyclerPolicyAnchor.read(missingKb).restoreFocus(host, layout, viewport, true, 2);
    }

    private static PatternViewportEngine pinnedVerticalEngine(final int count) {
        final PatternViewportEngine.TileSpec tile = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(true, Collections.singletonList(tile));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(true, Collections.singletonList(group));
        final PatternViewportEngine.SectionSpec[] specs =
                new PatternViewportEngine.SectionSpec[] {
                    PatternViewportEngine.SectionSpec.grid(1, 60, true, 0)
                };
        return PatternViewportEngine.forSections(template, new int[] {count}, specs, 200, 0, 1f);
    }

    private static void layout(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static final class FakeKeylineHost implements PatternFocusKeyline.Host {
        boolean mOwned = true;
        boolean mVertical = true;
        boolean mReverse;
        boolean mSmoothScrolling;
        boolean mCanScroll = true;

        @Override
        public boolean isOwnedHost(final RecyclerView view) {
            return mOwned;
        }

        @Override
        public boolean isVertical() {
            return mVertical;
        }

        @Override
        public boolean isReverseLayout() {
            return mReverse;
        }

        @Override
        public boolean isSmoothScrolling() {
            return mSmoothScrolling;
        }

        @Override
        public View pinnedHeadingView() {
            return null;
        }

        @Override
        public boolean canScrollBy(final int delta) {
            return mCanScroll;
        }
    }

    private static final class OverrideRecyclerView extends RecyclerView {
        Integer mScrollStateOverride;
        int mScrollByCalls;

        OverrideRecyclerView(final Activity activity) {
            super(activity);
        }

        @Override
        public int getScrollState() {
            return mScrollStateOverride != null
                    ? mScrollStateOverride.intValue()
                    : super.getScrollState();
        }

        @Override
        public void scrollBy(final int x, final int y) {
            mScrollByCalls++;
        }
    }

    private static final class SimpleLayoutManager extends RecyclerView.LayoutManager {
        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(200, 60);
        }

        @Override
        public void onLayoutChildren(
                final RecyclerView.Recycler recycler, final RecyclerView.State state) {
            detachAndScrapAttachedViews(recycler);
            for (int i = 0; i < Math.min(4, state.getItemCount()); i++) {
                final View child = recycler.getViewForPosition(i);
                addView(child);
                measureChildWithMargins(child, 0, 0);
                layoutDecoratedWithMargins(child, 0, i * 60, 200, (i + 1) * 60);
            }
        }
    }

    private static final class RowHolder extends RecyclerView.ViewHolder {
        RowHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class RowAdapter extends RecyclerView.Adapter<RowHolder> {
        private final int mCount;

        RowAdapter(final int count, final boolean stableIds) {
            mCount = count;
            setHasStableIds(stableIds);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return hasStableIds() ? 100L + position : RecyclerView.NO_ID;
        }

        @Override
        public RowHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final FrameLayout row = new FrameLayout(parent.getContext());
            final FocusableButton button = new FocusableButton(parent.getContext());
            button.setId(android.R.id.button1);
            button.setFocusableInTouchMode(true);
            row.addView(button, new FrameLayout.LayoutParams(100, 50));
            return new RowHolder(row);
        }

        @Override
        public void onBindViewHolder(final RowHolder holder, final int position) {}
    }

    private static final class FocusableButton extends Button {
        boolean mA11yFocused;

        FocusableButton(final android.content.Context context) {
            super(context);
        }

        @Override
        public boolean isAccessibilityFocused() {
            return mA11yFocused || super.isAccessibilityFocused();
        }
    }
}
