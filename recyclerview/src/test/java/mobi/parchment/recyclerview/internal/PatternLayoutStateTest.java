// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutStateTest {

    @Test
    public void logicalDirectionAndReverseLayoutResolveIndependentlyPerAxis() {
        final PatternLayoutState horizontal = new PatternLayoutState(false, 4, 1f);
        assertThat(horizontal.setUseLogicalDirection(true)).isTrue();
        assertThat(horizontal.setUseLogicalDirection(true)).isFalse();
        assertThat(horizontal.desiredReverseLayout(View.LAYOUT_DIRECTION_LTR)).isFalse();
        assertThat(horizontal.desiredReverseLayout(View.LAYOUT_DIRECTION_RTL)).isTrue();
        assertThat(horizontal.resolveLayoutDirection(View.LAYOUT_DIRECTION_RTL)).isTrue();
        assertThat(horizontal.isReverseLayout()).isTrue();
        assertThat(horizontal.orderSign()).isEqualTo(-1);

        assertThat(horizontal.setReverseLayout(true)).isTrue();
        assertThat(horizontal.desiredReverseLayout(View.LAYOUT_DIRECTION_RTL)).isFalse();
        assertThat(horizontal.resolveLayoutDirection(View.LAYOUT_DIRECTION_RTL)).isTrue();
        assertThat(horizontal.isReverseLayout()).isFalse();
        assertThat(horizontal.orderSign()).isEqualTo(1);

        final PatternLayoutState vertical = new PatternLayoutState(true, 4, 1f);
        assertThat(vertical.setUseLogicalDirection(true)).isFalse();
        assertThat(vertical.desiredReverseLayout(View.LAYOUT_DIRECTION_RTL)).isFalse();
    }

    @Test
    public void clampScrollMetricsAndPhysicalCoordinatesHandleShortLongAndReversedContent() {
        final PatternLayoutState state = new PatternLayoutState(true, 0, 1f);
        state.mContent = 80L;
        assertThat(state.clamp(10L, 200)).isZero();
        state.setStackFromEnd(true);
        assertThat(state.clamp(10L, 200)).isEqualTo(-120L);

        // 64-bit content scaling past Integer.MAX_VALUE preserves proportional scrollbar metrics.
        final long huge = (long) Integer.MAX_VALUE * 4L;
        state.mContent = huge;
        state.mOffset = huge / 2L;
        assertThat(state.scrollOffsetMetric(200)).isEqualTo(Integer.MAX_VALUE / 2);
        assertThat(state.metric(huge)).isEqualTo(Integer.MAX_VALUE);
        assertThat(state.scrollExtentMetric(200)).isEqualTo(50);

        state.mContent = 1000L;
        state.mOffset = 250L;
        state.mReverseLayout = true;
        assertThat(state.signedScrollOffset()).isEqualTo(-250L);
        assertThat(state.scrollOffsetMetric(200)).isEqualTo(550);
        assertThat(state.scrollExtentMetric(200)).isEqualTo(200);
        assertThat(state.physicalStart(30, 50, 200)).isEqualTo(120);
        assertThat(state.scrollDestination(-40, 200)).isEqualTo(290L);
        assertThat(state.leadingInset(new Rect(0, 120, 100, 170), new Rect(0, 10, 100, 210)))
                .isEqualTo(40);
    }

    @Test
    public void resolveLayoutOffsetHandlesPreLayoutPendingInitialAndSteadyStateModes() {
        final PatternViewportEngine engine = squareVerticalEngine(20, 100);
        final PatternLayoutState state = new PatternLayoutState(true, 0, 1f);
        state.mCount = 20;
        state.mContent = engine.totalLength();

        // Initial stackFromEnd anchors at content tail.
        state.setStackFromEnd(true);
        state.resolveLayoutOffset(engine, 200, false, RecyclerView.NO_POSITION, 0, null, -1);
        assertThat(state.offset()).isEqualTo(1800L);

        // Explicit pending jump with edge clears pending state on resolution.
        state.requestPosition(5, 25);
        state.resolveLayoutOffset(engine, 200, false, RecyclerView.NO_POSITION, 0, null, -1);
        assertThat(state.offset()).isEqualTo(475L);
        assertThat(state.hasPendingPosition()).isFalse();

        // Reversed pending jump aligns tileEnd against trailing edge.
        state.mReverseLayout = true;
        state.requestPosition(5, -15);
        state.resolveLayoutOffset(engine, 200, false, RecyclerView.NO_POSITION, 0, null, -1);
        assertThat(state.offset()).isEqualTo(600L - 200L - 15L);

        // Pre-layout preserves anchor inset relative to pre-layout tile start, or falls back to
        // backup offset when no attached child anchor exists.
        state.mReverseLayout = false;
        state.mOffset = 720L;
        state.backupForPreLayout();
        state.resolveLayoutOffset(engine, 200, true, 4, 30, null, -1);
        assertThat(state.offset()).isEqualTo(370L);
        state.resolveLayoutOffset(engine, 200, true, RecyclerView.NO_POSITION, 0, null, -1);
        assertThat(state.offset()).isEqualTo(720L);
        state.restoreAfterPreLayout();
        assertThat(state.offset()).isEqualTo(720L);
    }

    @Test
    public void saveAndRestoreRoundTripsAnchorPendingJumpFocusMemoryAndPolicyAnchorLifecycle() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = new RecyclerView(activity);
        final RecyclerView.LayoutManager layout = new StubLayoutManager();
        final PatternFocusMemory memory = new PatternFocusMemory();
        memory.remember(7, 70L, 42, false);

        final PatternLayoutState original = new PatternLayoutState(true, 0, 1f);
        original.mInitialAnchor = false;
        original.mAnchor = 6;
        original.mRemainder = 33L;
        original.mRestoredTile = 7;
        original.requestPosition(12, -19);

        final Bundle saved =
                original.saveInstanceState(host, layout, null, 200, memory, false, null);

        final PatternLayoutState restored = new PatternLayoutState(true, 0, 1f);
        final PatternFocusMemory restoredMemory = new PatternFocusMemory();
        assertThat(restored.restoreInstanceState((Parcelable) null, restoredMemory)).isFalse();
        assertThat(restored.restoreInstanceState(saved, restoredMemory)).isTrue();
        assertThat(restored.mInitialAnchor).isFalse();
        assertThat(restored.anchor()).isEqualTo(6);
        assertThat(restored.mRemainder).isEqualTo(33L);
        assertThat(restored.mPendingPosition).isEqualTo(12);
        assertThat(restored.mPendingEdge).isEqualTo(-19);
        assertThat(restored.mRestoredTile).isEqualTo(7);
        assertThat(restoredMemory.isRestorePending()).isFalse();

        // A restored policy anchor survives an initial empty layout (previousCount == 0),
        // then clears on a live non-empty -> empty transition.
        final Bundle withPolicy = new Bundle();
        final Bundle policyBundle = new Bundle();
        policyBundle.putInt("position", 4);
        policyBundle.putLong("id", RecyclerView.NO_ID);
        policyBundle.putInt("edge", 12);
        policyBundle.putBoolean("pinned", false);
        withPolicy.putBundle("policyAnchor", policyBundle);

        final PatternLayoutState awaiting = new PatternLayoutState(true, 0, 1f);
        assertThat(awaiting.restoreInstanceState(withPolicy, new PatternFocusMemory())).isTrue();
        assertThat(awaiting.hasPolicyAnchor()).isTrue();
        awaiting.resetForEmpty(0);
        assertThat(awaiting.hasPolicyAnchor()).isTrue();
        awaiting.clearPolicyAnchor();
        assertThat(awaiting.hasPolicyAnchor()).isFalse();
    }

    @Test
    public void adapterMutationReconciliationUpdatesAnchorAndFocusMemoryDeterministically() {
        final PatternLayoutState state = new PatternLayoutState(true, 0, 1f);
        final PatternFocusMemory memory = new PatternFocusMemory();
        final PatternSectionIndexCache cache = buildSimpleCache();
        state.mCount = 20;
        state.mAnchor = 10;
        memory.remember(10, 100L, View.NO_ID, true);

        state.onItemsAdded(4, 3, memory);
        assertThat(state.anchor()).isEqualTo(13);
        assertThat(memory.position()).isEqualTo(13);

        state.onItemsRemoved(5, 2, cache, memory);
        assertThat(state.anchor()).isEqualTo(11);
        assertThat(memory.position()).isEqualTo(11);

        // Moving the range containing anchor maps it into the destination slot.
        state.onItemsMoved(10, 2, 3, memory);
        assertThat(state.anchor()).isEqualTo(3);
        assertThat(memory.position()).isEqualTo(3);

        // Moving an earlier range past anchor shifts anchor backward.
        state.onItemsMoved(0, 10, 2, memory);
        assertThat(state.anchor()).isEqualTo(1);
        assertThat(memory.position()).isEqualTo(1);

        state.onItemsChanged(cache, memory);
        assertThat(cache.isRecoveringSectionAnchor()).isTrue();
        assertThat(memory.position()).isEqualTo(RecyclerView.NO_POSITION);
        assertThat(memory.id()).isEqualTo(100L);
    }

    @Test
    public void predictiveGuardsVisibilityInsetsDistanceAndPendingRestoreCoverEdgeBranches() {
        final PatternViewportEngine engine = squareVerticalEngine(10, 100);
        final PatternSectionIndexCache cache = buildSimpleCache();
        final PatternLayoutState state = new PatternLayoutState(true, 0, 1f);
        state.mCount = 10;
        state.mContent = engine.totalLength();
        state.mInitialAnchor = false;

        // supportsPredictiveAnimations: null engine, uncommitted cache, desiredReverse mismatch,
        // pending jump, restored tile, policy anchor, recovering anchor.
        assertThat(state.supportsPredictiveAnimations(null, cache, View.LAYOUT_DIRECTION_LTR))
                .isFalse();
        assertThat(state.supportsPredictiveAnimations(engine, cache, View.LAYOUT_DIRECTION_LTR))
                .isFalse();
        cache.measureAndCommit(10, 100, true, null, null, 0);
        assertThat(state.supportsPredictiveAnimations(engine, cache, View.LAYOUT_DIRECTION_LTR))
                .isTrue();

        state.mRestoredTile = 3;
        assertThat(state.supportsPredictiveAnimations(engine, cache, View.LAYOUT_DIRECTION_LTR))
                .isFalse();
        state.mRestoredTile = RecyclerView.NO_POSITION;

        cache.setRecoverSectionAnchor(true);
        assertThat(state.supportsPredictiveAnimations(engine, cache, View.LAYOUT_DIRECTION_LTR))
                .isFalse();
        cache.setRecoverSectionAnchor(false);

        final Bundle policyBundle = new Bundle();
        policyBundle.putInt("position", 2);
        policyBundle.putLong("id", RecyclerView.NO_ID);
        policyBundle.putInt("edge", 0);
        policyBundle.putBoolean("pinned", false);
        state.mPolicyAnchor = RecyclerPolicyAnchor.read(policyBundle);
        assertThat(state.supportsPredictiveAnimations(engine, cache, View.LAYOUT_DIRECTION_LTR))
                .isFalse();
        state.detachPolicyAnchor();
        assertThat(state.hasPolicyAnchor()).isTrue();

        // saveInstanceState with pending jump without edge, and with lookup + existing policy.
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = new RecyclerView(activity);
        final StubLayoutManager layout = new StubLayoutManager();
        final PatternFocusMemory memory = new PatternFocusMemory();
        final Bundle withPolicySaved =
                state.saveInstanceState(host, layout, engine, 200, memory, true, null);
        assertThat(withPolicySaved.getBundle("policyAnchor")).isNotNull();

        state.requestPosition(4, null);
        final Bundle pendingNoEdge =
                state.saveInstanceState(host, layout, engine, 200, memory, true, null);
        assertThat(pendingNoEdge.containsKey("pendingEdge")).isFalse();

        // restoreInstanceState preserves an already-queued pending jump.
        final PatternLayoutState preQueued = new PatternLayoutState(true, 0, 1f);
        preQueued.requestPosition(8, 12);
        assertThat(preQueued.restoreInstanceState(withPolicySaved, new PatternFocusMemory()))
                .isTrue();
        assertThat(preQueued.mPendingPosition).isEqualTo(8);

        // isPositionVisible, distanceToTileStart, rememberAnchor, and wasVisibleInPreLayout guards.
        assertThat(state.isPositionVisible(null, 0, 200)).isFalse();
        assertThat(state.isPositionVisible(engine, -1, 200)).isFalse();
        assertThat(state.isPositionVisible(engine, 10, 200)).isFalse();
        assertThat(state.isPositionVisible(engine, 0, 0)).isFalse();
        assertThat(state.distanceToTileStart(null, 0)).isZero();
        assertThat(state.distanceToTileStart(engine, -1)).isZero();
        assertThat(state.distanceToTileStart(engine, 10)).isZero();
        assertThat(state.distanceToTileStart(engine, 3)).isEqualTo(300L);
        assertThat(state.wasVisibleInPreLayout(new Rect(0, 0, 10, 10))).isTrue();
        state.rememberAnchor(null, cache);

        // Horizontal forward & reverse leadingInset overloads.
        final PatternLayoutState horizontal = new PatternLayoutState(false, 0, 1f);
        final Rect bounds = new Rect(20, 0, 70, 50);
        final Rect viewport = new Rect(10, 0, 210, 50);
        assertThat(horizontal.leadingInset(bounds, viewport)).isEqualTo(10);
        horizontal.mReverseLayout = true;
        assertThat(horizontal.leadingInset(bounds, viewport)).isEqualTo(140);
        assertThat(horizontal.leadingInset(bounds, layout)).isEqualTo(-70);
        horizontal.mReverseLayout = false;
        assertThat(horizontal.leadingInset(bounds, layout)).isEqualTo(20);
    }

    private static PatternViewportEngine squareVerticalEngine(
            final int itemCount, final int breadthPx) {
        final PatternViewportEngine.TileSpec tile = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(true, Collections.singletonList(tile));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(true, Collections.singletonList(group));
        return PatternViewportEngine.forChapters(template, new int[0], itemCount, breadthPx, 0, 1f);
    }

    private static PatternSectionIndexCache buildSimpleCache() {
        final PatternViewportEngine.TileSpec tile = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(true, Collections.singletonList(tile));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(true, Collections.singletonList(group));
        final PatternGroupUnits[] units =
                new PatternGroupUnits[] {
                    PatternGroupUnits.of(true, Collections.singletonList(tile))
                };
        return new PatternSectionIndexCache(
                true, 0, 1f, template, units, new NoLookupCompiler(), new NoOpRetryHost());
    }

    private static final class StubLayoutManager extends RecyclerView.LayoutManager {
        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(-2, -2);
        }
    }

    private static final class NoLookupCompiler
            implements PatternSectionIndexCache.SectionCompiler {
        @Override
        public boolean hasLookup() {
            return false;
        }

        @Override
        public PatternSectionIndexCache.CompiledSections readAndCompile(
                final List<? extends RecyclerView.Adapter<?>> children,
                final int[] counts,
                final int[] starts,
                final int expectedCount,
                final PatternSectionIndexCache.CancellationCheck cancellation) {
            return null;
        }
    }

    private static final class NoOpRetryHost implements PatternSectionIndexCache.RetryHost {
        @Override
        public RecyclerView.Adapter<?> currentAdapter() {
            return null;
        }

        @Override
        public void scheduleRetry(final Runnable retry) {}

        @Override
        public void cancelRetry(final Runnable retry) {}

        @Override
        public void requestRetryLayout() {}
    }
}
