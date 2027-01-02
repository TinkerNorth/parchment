// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternSectionIndexCacheTest {

    @Test
    public void buildSectionSnapshotCoversEmptyHeaderOnlyFooterOnlyCustomAndFallbackRuns() {
        final SimpleAdapter emptySec = new SimpleAdapter(0, false);
        final SimpleAdapter headerOnly = new SimpleAdapter(1, false);
        final SimpleAdapter footerOnly = new SimpleAdapter(1, false);
        final SimpleAdapter fullSec = new SimpleAdapter(4, true);
        final SimpleAdapter fallbackSec = new SimpleAdapter(2, false);
        final ConcatAdapter concat =
                new ConcatAdapter(emptySec, headerOnly, footerOnly, fullSec, fallbackSec);

        final StubRetryHost retry = new StubRetryHost(concat);
        final PatternGroupUnits[] customUnits =
                new PatternGroupUnits[] {PatternGroupUnits.equalLanes(true, 2)};
        final StubCompiler compiler =
                new StubCompiler(
                        true,
                        (children, counts, starts, expected, cancel) -> {
                            final PatternViewportEngine.SectionSpec[] specs =
                                    new PatternViewportEngine.SectionSpec[children.size()];
                            final PatternGroupUnits[][] bodyUnits =
                                    new PatternGroupUnits[children.size()][];
                            if (children.size() == 1) {
                                counts[0] = children.get(0).getItemCount();
                                starts[1] = counts[0];
                                specs[0] = PatternViewportEngine.SectionSpec.grid(1, 0, false, 0);
                                return new PatternSectionIndexCache.CompiledSections(
                                        specs, bodyUnits, null);
                            }
                            for (int i = 0; i < children.size(); i++) {
                                counts[i] = children.get(i).getItemCount();
                                starts[i + 1] = starts[i] + counts[i];
                            }
                            specs[0] = PatternViewportEngine.SectionSpec.grid(1, 30, false, 20);
                            // Header + footer requested on count=1 -> only header fits.
                            specs[1] = PatternViewportEngine.SectionSpec.grid(1, 30, false, 20);
                            // Footer only on count=1 -> footer fits with body=0.
                            specs[2] = PatternViewportEngine.SectionSpec.grid(1, 0, false, 25);
                            // Header + body + footer with custom body units.
                            specs[3] = PatternViewportEngine.SectionSpec.grid(2, 30, false, 25);
                            bodyUnits[3] = customUnits;
                            // Fallback null spec uses template units.
                            specs[4] = null;
                            return new PatternSectionIndexCache.CompiledSections(
                                    specs, bodyUnits, null);
                        });
        final PatternSectionIndexCache cache = createCache(true, compiler, retry);

        // setChapterStarts with lookup active updates starts without invalidating (returns false).
        assertThat(cache.setChapterStarts(2, 5)).isFalse();
        assertThat(cache.setChapterStarts(2, 5)).isFalse();

        // Measure and commit builds all runs (header, body, footer, custom, fallback).
        cache.measureAndCommit(8, 100, true, null, concat, 0);
        final PatternSectionIndexCache.Snapshot snap = cache.layoutSnapshot();
        assertThat(snap).isNotNull();
        assertThat(snap.hasDecorations()).isFalse();
        assertThat(snap.unitsForGroup(0)).isNotNull();
        assertThat(snap.unitsForGroup(snap.engine().groupForPosition(3))).isSameAs(customUnits[0]);

        // Re-committing exact same snapshot and breadth hits fast path.
        assertThat(cache.measureAndCommit(8, 100, true, null, concat, 0)).isZero();

        // Remember section anchor on unstable and stable sections.
        cache.rememberSectionAnchor(0);
        cache.rememberSectionAnchor(3);

        // All-empty sections exercises runCount == 0 path in buildSectionSnapshot.
        final ConcatAdapter allEmpty = new ConcatAdapter(new SimpleAdapter(0, false));
        retry.mAdapter = allEmpty;
        cache.onAdapterReplaced();
        cache.measureAndCommit(0, 100, true, null, allEmpty, 0);
        assertThat(cache.layoutSnapshot()).isNotNull();
    }

    @Test
    public void sectionReadGuardsRecoveryRestoreRetryAndPendingChecksCoverFailurePaths() {
        final SimpleAdapter stableA = new SimpleAdapter(4, true);
        final SimpleAdapter stableB = new SimpleAdapter(4, true);
        final SimpleAdapter unstable = new SimpleAdapter(3, false);
        final ConcatAdapter concat = new ConcatAdapter(stableA, stableB);

        final StubRetryHost retry = new StubRetryHost(concat);
        final StubCompiler compiler =
                new StubCompiler(
                        true,
                        (children, counts, starts, expected, cancel) -> {
                            final PatternViewportEngine.SectionSpec[] specs =
                                    new PatternViewportEngine.SectionSpec[children.size()];
                            for (int i = 0; i < children.size(); i++) {
                                counts[i] = children.get(i).getItemCount();
                                starts[i + 1] = starts[i] + counts[i];
                                specs[i] = PatternViewportEngine.SectionSpec.grid(1, 0, false, 0);
                            }
                            return new PatternSectionIndexCache.CompiledSections(
                                    specs, new PatternGroupUnits[children.size()][], null);
                        });
        final PatternSectionIndexCache cache = createCache(true, compiler, retry);

        // Detached pending checks: null host -> true, host with pending updates -> true,
        // laid-out host without pending updates -> false.
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final boolean[] pending = new boolean[] {true};
        final RecyclerView rv =
                new RecyclerView(activity) {
                    @Override
                    public boolean hasPendingAdapterUpdates() {
                        return pending[0];
                    }
                };
        assertThat(cache.isSectionDataPending(false, null, concat)).isTrue();
        assertThat(cache.isSectionDataPending(false, rv, concat)).isTrue();
        pending[0] = false;
        assertThat(cache.isSectionDataPending(false, rv, concat)).isFalse();

        // Commit initial snapshot and remember anchor in stableB (index 5 -> local 1, id 101).
        cache.measureAndCommit(8, 100, true, rv, concat, 5);
        cache.rememberSectionAnchor(5);

        // Watch adapter notifications detach observer cleanly.
        stableA.notifyDataSetChanged();
        stableA.notifyItemInserted(0);
        stableA.notifyItemRemoved(0);
        stableA.notifyItemMoved(0, 1);

        // Section recovery when previous child is removed from ConcatAdapter -> returns mapped.
        concat.removeAdapter(stableB);
        cache.setRecoverSectionAnchor(true);
        assertThat(cache.measureAndCommit(4, 100, true, rv, concat, 2)).isEqualTo(2);

        // Section recovery when child becomes empty -> returns mapped.
        stableB.mCount = 0;
        concat.addAdapter(stableB);
        cache.measureAndCommit(4, 100, true, rv, concat, 0);
        cache.rememberSectionAnchor(0);
        stableA.mCount = 0;
        cache.setRecoverSectionAnchor(true);
        assertThat(cache.measureAndCommit(0, 100, true, rv, concat, 0)).isZero();

        // Section recovery when stable ID is missing -> returns mapped.
        stableA.mCount = 4;
        stableA.mIdOffset = 0;
        cache.measureAndCommit(4, 100, true, rv, concat, 2);
        cache.rememberSectionAnchor(2);
        stableA.mIdOffset = 9000;
        cache.setRecoverSectionAnchor(true);
        assertThat(cache.measureAndCommit(4, 100, true, rv, concat, 1)).isEqualTo(1);

        // Section recovery with unstable IDs clamps local position.
        retry.mAdapter = unstable;
        cache.onAdapterReplaced();
        cache.measureAndCommit(3, 100, true, rv, unstable, 2);
        cache.rememberSectionAnchor(2);
        unstable.mCount = 1;
        cache.setRecoverSectionAnchor(true);
        assertThat(cache.measureAndCommit(1, 100, true, rv, unstable, 0)).isZero();

        // Unfinished section read (mismatched count or null adapter or compiler returns null).
        retry.mAdapter = null;
        assertThat(cache.resolveRequested(5, true, rv, null, false)).isNull();
        assertThat(cache.resolveRequested(5, true, rv, null, true)).isNotNull();

        retry.mAdapter = unstable;
        assertThat(cache.resolveRequested(99, true, rv, unstable, false)).isNull();

        // Re-entrant query during readAndCompile returns chapter snapshot and schedules retry.
        cache.invalidate();
        final PatternSectionIndexCache[] ref = new PatternSectionIndexCache[] {cache};
        compiler.mFn =
                (children, counts, starts, expected, cancel) -> {
                    assertThat(ref[0].accessibilitySnapshot(1, true, rv, unstable)).isNotNull();
                    ref[0].invalidate();
                    return null;
                };
        assertThat(cache.resolveRequested(1, true, rv, unstable, false)).isNull();
        assertThat(retry.mLastRetry).isNotNull();
        // Run retry when uncommitted -> requests retry layout.
        retry.mLastRetry.run();
        assertThat(retry.mRetryLayouts).isEqualTo(1);
        // Commit version then run retry -> no-op.
        compiler.mHasLookup = false;
        cache.onLookupChanged(false);
        cache.measureAndCommit(1, 100, true, rv, unstable, 0);
        retry.mLastRetry.run();
        assertThat(retry.mRetryLayouts).isEqualTo(1);

        // findItemId edge cases (negative candidate, found via scan, not found).
        stableA.mIdOffset = 0;
        assertThat(PatternSectionIndexCache.findItemId(stableA, 4, -1, 102L)).isEqualTo(2);
        assertThat(PatternSectionIndexCache.findItemId(stableA, 4, 99, 99999L))
                .isEqualTo(RecyclerView.NO_POSITION);
    }

    @Test
    public void visibleSliceAndPrefetchPlannerCoverGuardsGrowthAndMultiTileLineTies() {
        // VisibleSlice guards & capacity growth past INITIAL_CAPACITY (16).
        final PatternViewportEngine.TileSpec unit = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(true, Collections.singletonList(unit));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(true, Collections.singletonList(group));
        final PatternViewportEngine engine =
                PatternViewportEngine.forChapters(template, new int[] {5, 10}, 30, 10, 0, 1f);

        final PatternGroupUnits.VisibleSlice slice = new PatternGroupUnits.VisibleSlice();
        assertThat(slice.capture(null, 0L, 100L, 0L)).isZero();
        assertThat(slice.capture(engine, 100L, 100L, 0L)).isZero();
        assertThat(slice.capture(engine, 500L, 600L, 0L)).isZero();
        assertThat(slice.capture(engine, 0L, 250L, 0L)).isEqualTo(25);
        assertThat(slice.position(24)).isEqualTo(24);

        // PatternPrefetchPlanner.collectInitial guards and stackFromEnd / different startLine.
        final List<Integer> positions = new ArrayList<>();
        final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry =
                (pos, dist) -> positions.add(pos);
        PatternPrefetchPlanner.collectInitial(
                0, -1, true, false, 0, true, engine, g -> null, registry);
        PatternPrefetchPlanner.collectInitial(
                5, -1, true, false, 0, true, null, g -> null, registry);
        assertThat(positions).isEmpty();
        PatternPrefetchPlanner.collectInitial(
                5,
                -1,
                true,
                true,
                0,
                true,
                engine,
                g -> PatternGroupUnits.fullBand(true, 1),
                registry);
        assertThat(positions).containsExactly(4);

        // Leading tile with earlier tile on a different startLine does not duplicate.
        positions.clear();
        final List<PatternViewportEngine.TileSpec> staggered =
                Arrays.asList(
                        new PatternViewportEngine.TileSpec(1, 0, 1, 1),
                        new PatternViewportEngine.TileSpec(0, 1, 1, 1));
        final PatternGroupUnits staggeredUnits = PatternGroupUnits.of(true, staggered);
        final PatternViewportEngine staggeredEngine =
                PatternViewportEngine.forChapters(
                        PatternViewportEngine.Template.of(
                                true,
                                Collections.singletonList(
                                        PatternViewportEngine.GroupSpec.of(true, staggered))),
                        new int[0],
                        4,
                        100,
                        0,
                        1f);
        PatternPrefetchPlanner.collectInitial(
                4, -1, false, false, 0, true, staggeredEngine, g -> staggeredUnits, registry);
        assertThat(positions).containsExactly(1);

        // collectAdjacent guards & 3-lane tie-breaking (at most 2 tiles registered) + attached
        // skip.
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View dummy = new View(activity);
        final RecyclerView.LayoutManager stubLm =
                new RecyclerView.LayoutManager() {
                    @Override
                    public RecyclerView.LayoutParams generateDefaultLayoutParams() {
                        return new RecyclerView.LayoutParams(-2, -2);
                    }

                    @Override
                    public View findViewByPosition(final int position) {
                        return position == 3 ? dummy : null;
                    }
                };
        positions.clear();
        PatternPrefetchPlanner.collectAdjacent(
                stubLm, null, 10, true, false, 0L, 300L, 50, registry);
        PatternPrefetchPlanner.collectAdjacent(
                stubLm, engine, 0, true, false, 0L, 300L, 50, registry);
        PatternPrefetchPlanner.collectAdjacent(
                stubLm, engine, 10, true, false, 0L, 300L, 0, registry);
        assertThat(positions).isEmpty();

        // 3 equal lanes per row -> 3 tiles tie at gap=0, only 2 registered (3rd skipped).
        final PatternViewportEngine.SectionSpec[] threeLanes =
                new PatternViewportEngine.SectionSpec[] {
                    PatternViewportEngine.SectionSpec.grid(3, 0, false, 0)
                };
        final PatternViewportEngine gridEngine =
                PatternViewportEngine.forSections(template, new int[] {12}, threeLanes, 90, 0, 1f);
        // Group 0 occupies [0, 30), group 1 (positions 3,4,5) occupies [30, 60), pos 3 is attached.
        PatternPrefetchPlanner.collectAdjacent(
                stubLm, gridEngine, 10, true, false, 0L, gridEngine.totalLength(), 30, registry);
        assertThat(positions).containsExactly(4, 5);

        // Backward adjacent when group 1 has 3 unbound tiles (6,7,8): skips 3rd tie.
        positions.clear();
        PatternPrefetchPlanner.collectAdjacent(
                stubLm, gridEngine, -10, true, false, 90L, gridEngine.totalLength(), 30, registry);
        assertThat(positions).containsExactly(6, 7);
    }

    private static PatternSectionIndexCache createCache(
            final boolean vertical,
            final PatternSectionIndexCache.SectionCompiler compiler,
            final PatternSectionIndexCache.RetryHost retryHost) {
        final PatternViewportEngine.TileSpec tile = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(vertical, Collections.singletonList(tile));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(vertical, Collections.singletonList(group));
        final PatternGroupUnits[] units =
                new PatternGroupUnits[] {
                    PatternGroupUnits.of(vertical, Collections.singletonList(tile))
                };
        return new PatternSectionIndexCache(vertical, 0, 1f, template, units, compiler, retryHost);
    }

    private interface CompileFn {
        PatternSectionIndexCache.CompiledSections compile(
                List<? extends RecyclerView.Adapter<?>> children,
                int[] counts,
                int[] starts,
                int expected,
                PatternSectionIndexCache.CancellationCheck cancel);
    }

    private static final class StubCompiler implements PatternSectionIndexCache.SectionCompiler {
        boolean mHasLookup;
        CompileFn mFn;

        StubCompiler(final boolean hasLookup, final CompileFn fn) {
            mHasLookup = hasLookup;
            mFn = fn;
        }

        @Override
        public boolean hasLookup() {
            return mHasLookup;
        }

        @Override
        public PatternSectionIndexCache.CompiledSections readAndCompile(
                final List<? extends RecyclerView.Adapter<?>> children,
                final int[] counts,
                final int[] starts,
                final int expectedCount,
                final PatternSectionIndexCache.CancellationCheck cancellation) {
            return mFn.compile(children, counts, starts, expectedCount, cancellation);
        }
    }

    private static final class StubRetryHost implements PatternSectionIndexCache.RetryHost {
        RecyclerView.Adapter<?> mAdapter;
        Runnable mLastRetry;
        int mRetryLayouts;

        StubRetryHost(final RecyclerView.Adapter<?> adapter) {
            mAdapter = adapter;
        }

        @Override
        public RecyclerView.Adapter<?> currentAdapter() {
            return mAdapter;
        }

        @Override
        public void scheduleRetry(final Runnable retry) {
            mLastRetry = retry;
        }

        @Override
        public void cancelRetry(final Runnable retry) {}

        @Override
        public void requestRetryLayout() {
            mRetryLayouts++;
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class SimpleAdapter extends RecyclerView.Adapter<SimpleHolder> {
        int mCount;
        long mIdOffset;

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
            return hasStableIds() ? 100L + mIdOffset + position : RecyclerView.NO_ID;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            return new SimpleHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }
}
