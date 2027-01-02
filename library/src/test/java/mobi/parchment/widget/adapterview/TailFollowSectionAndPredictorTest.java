// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.CancellationSignal;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.concurrent.Executor;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FakeClock;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedExtentRows;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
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
public final class TailFollowSectionAndPredictorTest {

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
    public void tailFollowCoversShrinkGuardsFixedHintedMeasuredExtentsAndAppends() {
        // 1. Standard vertical list with FixedExtentRows: near tail vs far from tail & append.
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final FixedExtentRows fixed = new FixedExtentRows(10, 200, 100);
        list.setAdapter(fixed);
        mount(list, 200, 300);

        final TailFollow<?> tail = new TailFollow<>(list.sceneLayout(), 250);
        assertThat(tail.consume()).isFalse();

        // At top (700px remaining > 250px threshold) -> not near tail.
        assertThat(tail.isNearTailForViewportShrink(300)).isFalse();

        // Scroll to last items -> within threshold via fixed extent and direct trailing cell.
        list.scrollToPosition(7);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        assertThat(tail.isNearTailForViewportShrink(300)).isTrue();

        // SnapToPosition blocks tail-follow shrink and append.
        list.setSnapAlignment(SnapAlignment.START);
        assertThat(tail.isNearTailForViewportShrink(300)).isFalse();
        fixed.mCount = 11;
        tail.onChanged(null, false);
        assertThat(tail.consume()).isFalse();
        list.setSnapAlignment(null);

        // Touching=true suppresses append; touching=false near tail arms mPending & consume().
        list.scrollToPosition(8);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        tail.reset();
        fixed.mCount = 12;
        tail.onChanged(null, true);
        assertThat(tail.consume()).isFalse();

        fixed.mCount = 13;
        tail.onChanged(null, false);
        assertThat(tail.consume()).isTrue();
        assertThat(tail.consume()).isFalse();

        // AdapterUpdate mapping preserves last position vs shifted position.
        list.scrollToPosition(10);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        tail.reset();
        fixed.mCount = 14;
        tail.onChanged(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return true;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return previous;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return UNCHANGED;
                    }
                },
                false);
        assertThat(tail.consume()).isTrue();
        fixed.mCount = 15;
        tail.onChanged(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return true;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return previous + 1;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return UNCHANGED;
                    }
                },
                false);
        assertThat(tail.consume()).isFalse();

        // 2. Hinted extent adapter (ItemExtentProvider) and unhinted measured fallback + circular
        // guard.
        final VerticalListView<Adapter> hintedList = new VerticalListView<>(mActivity);
        final HintedRows hinted = new HintedRows(8, true);
        hintedList.setAdapter(hinted);
        mount(hintedList, 200, 300);
        hintedList.scrollToPosition(4);
        ParchmentViewTestFixtures.layoutExactly(hintedList, 200, 300);
        final TailFollow<?> hintedTail = new TailFollow<>(hintedList.sceneLayout(), 250);
        assertThat(hintedTail.isNearTailForViewportShrink(300)).isTrue();

        // Unhinted adapter exercises TailFollow.measure() fallback and stale binding guard.
        final HintedRows unhinted = new HintedRows(8, false);
        hintedList.setAdapter(unhinted);
        ParchmentViewTestFixtures.layoutExactly(hintedList, 200, 300);
        hintedList.scrollToPosition(4);
        ParchmentViewTestFixtures.layoutExactly(hintedList, 200, 300);
        final TailFollow<?> measuredTail = new TailFollow<>(hintedList.sceneLayout(), 250);
        assertThat(measuredTail.isNearTailForViewportShrink(300)).isTrue();
        unhinted.mMutateOnNextBind = true;
        assertThat(measuredTail.measure(7)).isEqualTo(-1);

        // Circular list always returns false from isNearTailForViewportShrink.
        final CircularTailList circular = new CircularTailList(mActivity);
        circular.setAdapter(FixedRows.stable(10, 200, 100).withContext(mActivity));
        mount(circular, 200, 300);
        assertThat(new TailFollow<>(circular.sceneLayout(), 500).isNearTailForViewportShrink(300))
                .isFalse();
    }

    @Test
    public void sectionPreparationsMatchesBelongsToNullKeyAndNullResultBranches() {
        final SectionAdapter sections = new SectionAdapter(4, false);
        final PrepSectionAdapter sectionA = new PrepSectionAdapter("A");
        final PrepSectionAdapter sectionB = new PrepSectionAdapter("B");
        sections.insertSection(0, sectionA);
        sections.insertSection(1, sectionB);

        final SectionPreparations preps = new SectionPreparations(sections);
        final SectionPreparations.Input<?, ?> inputA0 = preps.key(0, 200, 100);
        final SectionPreparations.Input<?, ?> inputA0Same = preps.key(0, 200, 100);
        final SectionPreparations.Input<?, ?> inputA1 = preps.key(1, 200, 100);
        final SectionPreparations.Input<?, ?> inputB0 = preps.key(2, 200, 100);
        assertThat(inputA0).isNotNull();
        assertThat(inputA0.isCurrent()).isTrue();
        assertThat(preps.lane(inputA0)).isNotNull();
        assertThat(preps.executor(inputA0)).isNotNull();

        assertThat(preps.matches(inputA0, inputA0Same)).isTrue();
        assertThat(preps.matches(inputA0, inputA1)).isFalse();
        assertThat(preps.matches(inputA0, inputB0)).isFalse();

        // Differing key for same topology/section/local.
        sectionA.mKeySalt = 2;
        final SectionPreparations.Input<?, ?> inputA0NewKey = preps.key(0, 200, 100);
        assertThat(preps.matches(inputA0, inputA0NewKey)).isFalse();

        // Null key returns null Input.
        sectionA.mReturnNullKey = true;
        assertThat(preps.key(0, 200, 100)).isNull();
        sectionA.mReturnNullKey = false;

        // belongsTo checks both section identity and local index.
        final Object laneA = preps.lane(inputA0);
        assertThat(inputA0.belongsTo(laneA, 0)).isTrue();
        assertThat(inputA0.belongsTo(laneA, 1)).isFalse();
        assertThat(inputA0.belongsTo(new Object(), 0)).isFalse();

        // Prepare returning non-null vs null result and bind().
        final CancellationSignal signal = new CancellationSignal();
        final SectionPreparations.Result<?> prepared = preps.prepare(inputA0, signal);
        assertThat(prepared).isNotNull();
        assertThat(preps.bind(0, inputA0, null, mRoot, prepared, signal)).isNotNull();

        sectionA.mReturnNullContent = true;
        assertThat(preps.prepare(inputA0, signal)).isNull();
        sectionA.mReturnNullContent = false;

        // Topology change invalidates old input and mismatches new input.
        sections.insertSection(2, new PrepSectionAdapter("C"));
        assertThat(inputA0.isCurrent()).isFalse();
        final SectionPreparations.Input<?, ?> afterTopo = preps.key(0, 200, 100);
        assertThat(preps.matches(inputA0, afterTopo)).isFalse();
    }

    @Test
    public void scrollTrajectoryPredictorCoversOracleAndNullOverloadsAndInvalidPlanGuards() {
        final FakeClock clock = new FakeClock(1_000_000_000L);
        final ScrollAnimator animator = new ScrollAnimator(mActivity, true, clock);
        animator.flingBy(0f, 2400f);

        final long now = clock.nowNanos();
        // Exercise both null and non-null ScrollAnimator paths for all 4 static entry/exit
        // overloads.
        assertThat(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                100.0, now, 1000.0, 500_000_000L, null))
                .isGreaterThanOrEqualTo(0L);
        assertThat(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                100.0, now, 1000.0, 500_000_000L, animator))
                .isGreaterThanOrEqualTo(0L);
        assertThat(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                100.0, now, 1000.0, 500_000_000L, null, 0.0, 1000.0))
                .isGreaterThanOrEqualTo(0L);
        assertThat(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                100.0, now, 1000.0, 500_000_000L, animator, 0.0, 1000.0))
                .isGreaterThanOrEqualTo(0L);

        assertThat(
                        ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                100.0, 100, 300, now, 1000.0, 500_000_000L, null))
                .isGreaterThanOrEqualTo(0L);
        assertThat(
                        ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                100.0, 100, 300, now, 1000.0, 500_000_000L, animator))
                .isGreaterThanOrEqualTo(0L);
        assertThat(
                        ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                100.0, 100, 300, now, 1000.0, 500_000_000L, null, 0.0, 1000.0))
                .isGreaterThanOrEqualTo(0L);
        assertThat(
                        ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                100.0, 100, 300, now, 1000.0, 500_000_000L, animator, 0.0, 1000.0))
                .isGreaterThanOrEqualTo(0L);

        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(24);
        assertThat(
                        predictor.planSettlingCandidates(
                                null,
                                0,
                                100,
                                300,
                                now,
                                500.0,
                                300_000_000L,
                                1200.0,
                                null,
                                2_000_000L,
                                1_000_000L,
                                16_666_667L))
                .isZero();
        assertThat(
                        predictor.planSettlingCandidates(
                                WorkingRangeSnapshot.EMPTY,
                                0,
                                100,
                                300,
                                now,
                                500.0,
                                300_000_000L,
                                1200.0,
                                null,
                                2_000_000L,
                                1_000_000L,
                                16_666_667L))
                .isZero();

        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        tracker.update(null, ThermalGovernor.Tier.NOMINAL, 0, 2, 50, 300, 100, 1, 10, 12);
        final WorkingRangeSnapshot snapshot = tracker.getCurrentSnapshot();
        assertThat(
                        predictor.planSettlingCandidates(
                                snapshot,
                                0,
                                0,
                                300,
                                now,
                                500.0,
                                300_000_000L,
                                1200.0,
                                null,
                                2_000_000L,
                                1_000_000L,
                                16_666_667L))
                .isZero();
        assertThat(
                        predictor.planSettlingCandidates(
                                snapshot,
                                0,
                                100,
                                300,
                                now,
                                1000.0,
                                500_000_000L,
                                2000.0,
                                animator,
                                2_000_000L,
                                1_000_000L,
                                16_666_667L))
                .isPositive();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class HintedRows extends BaseAdapter implements ItemExtentProvider {
        private final int mCount;
        private final boolean mProvideHint;
        boolean mMutateOnNextBind;

        HintedRows(final int count, final boolean provideHint) {
            mCount = count;
            mProvideHint = provideHint;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup parent, final boolean isVertical) {
            return mProvideHint ? 100 : -1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (mMutateOnNextBind) {
                mMutateOnNextBind = false;
                notifyDataSetChanged();
            }
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
            return row;
        }
    }

    private static final class CircularTailList extends ListView<Adapter> {
        CircularTailList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes attrs =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout = new ListLayoutManager(this, this, recycler, attrs);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private static final class PrepSectionAdapter extends BaseAdapter
            implements ItemContentAdapter<String, String> {
        private final String mPrefix;
        int mKeySalt = 1;
        boolean mReturnNullKey;
        boolean mReturnNullContent;

        PrepSectionAdapter(final String prefix) {
            mPrefix = prefix;
        }

        @Override
        public int getCount() {
            return 2;
        }

        @Override
        public Object getItem(final int position) {
            return mPrefix + position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return Runnable::run;
        }

        @Override
        public String getItemPreparationKey(final int position, final int width, final int height) {
            return mReturnNullKey ? null : mPrefix + ":" + position + ":" + mKeySalt;
        }

        @Override
        public String prepareItemContent(final String key, final CancellationSignal cancellation) {
            return mReturnNullContent ? null : "prepared:" + key;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final String content) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setTag(content);
            return view;
        }
    }
}
