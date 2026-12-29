// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import mobi.parchment.recyclerview.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class RecyclerParallaxViewTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final FrameLayout mRoot = new FrameLayout(mActivity);
    private final RecyclerParallaxView mStage = new RecyclerParallaxView(mActivity);
    private final RecyclerView mRecycler = new RecyclerView(mActivity);
    private final Cards mCards = new Cards(40);
    private final Scenes mScenes = new Scenes(40);
    private ListView<Scenes> mBackground;
    private PatternLayoutManager mLayout;
    private boolean mVertical;
    private int mBreadth = 120;

    @Test
    public void verticalSourcePreservesPhysicalOffsetsAndTheFocusedForegroundButton() {
        checkAxis(true, false);
    }

    @Test
    public void horizontalRtlSourceUsesTheAuthoredPhysicalAxis() {
        checkAxis(false, true);
    }

    @Test
    public void verticalRtlSourcePreservesPhysicalCoordinates() {
        checkAxis(true, true);
    }

    private void checkAxis(final boolean vertical, final boolean rtl) {
        mount(vertical, rtl);
        assertThat(start(background(0))).isEqualTo(7);
        final View button = mRecycler.findViewHolderForAdapterPosition(1).itemView;
        assertThat(button.requestFocus()).isTrue();
        scroll(54);
        assertThat(start(background(1))).isEqualTo(51);
        assertThat(mStage.findFocus()).isSameAs(button);
        assertThat(mBackground.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        assertThat(mBackground.getDescendantFocusability())
                .isEqualTo(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        scroll(-54);
        assertThat(start(background(0))).isEqualTo(7);
        mLayout.scrollToPosition(10);
        layout();
        assertThat(start(background(10))).isEqualTo(7);
        mBreadth = 140;
        layout();
        scroll(64);
        assertThat(start(background(11))).isEqualTo(51);
        assertThat(mRecycler.getAdapter()).isSameAs(mCards);
        assertThat(mRecycler.getLayoutManager()).isSameAs(mLayout);
    }

    @Test
    public void aColdJumpOnlyBindsBothLandingWindows() {
        mScenes.mCount = 100000000;
        mCards.mCount = mScenes.mCount;
        mount(true, false);
        mCards.mBinds = 0;
        mScenes.mBinds = 0;
        mLayout.scrollToPosition(60000000);
        layout();
        assertThat(start(background(60000000))).isEqualTo(7);
        assertThat(mCards.mBinds).isLessThan(9);
        assertThat(mScenes.mBinds).isLessThan(9);
        final int front = mCards.mBinds, back = mScenes.mBinds;
        for (int i = 0; i < 12; i++) drawFrame();
        assertThat(mCards.mBinds).isEqualTo(front);
        assertThat(mScenes.mBinds).isEqualTo(back);
    }

    @Test
    public void unknownManagerOrEmptyDataReleasesDecorationAndCompatibleRebindRecovers() {
        mount(true, false);
        mRecycler.setLayoutManager(new LinearLayoutManager(mActivity));
        layout();
        assertThat(mBackground.getChildCount()).isZero();
        mRecycler.setLayoutManager(mLayout);
        layout();
        assertThat(background(0)).isNotNull();
        mCards.mCount = 0;
        mCards.notifyDataSetChanged();
        layout();
        assertThat(mBackground.getChildCount()).isZero();
        mCards.mCount = 40;
        mCards.notifyDataSetChanged();
        layout();
        assertThat(background(0)).isNotNull();
        mStage.setPlanes(null, mRecycler);
        assertThat(mBackground.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        assertThat(mBackground.getDescendantFocusability())
                .isEqualTo(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        assertThat(mRecycler.getParent()).isSameAs(mStage);
    }

    @Test
    public void anUnknownManagerIsRejectedBeforeChangingInstalledPlanes() {
        mount(true, false);
        final RecyclerView bad = new RecyclerView(mActivity);
        bad.setLayoutManager(new LinearLayoutManager(mActivity));
        try {
            mStage.setPlanes(mBackground, bad);
            throw new AssertionError("expected incompatible foreground");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessageContaining("PatternLayoutManager");
        }
        assertThat(mStage.getChildAt(1)).isSameAs(mRecycler);
        assertThat(bad.getParent()).isNull();
    }

    @Test
    public void aRemovalListenerCanInstallANewForegroundBeforeTheOriginalPairIsCleared() {
        mount(true, false);
        final RecyclerView replacement = new RecyclerView(mActivity);
        mStage.setOnHierarchyChangeListener(new ReplaceOnChange(mStage, mRecycler, replacement));
        mStage.setPlanes(null, null);
        assertThat(mStage.getChildCount()).isOne();
        assertThat(mStage.getChildAt(0)).isSameAs(replacement);
        assertThat(mBackground.getParent()).isNull();
        assertThat(mRecycler.getParent()).isNull();
    }

    @Test
    public void aBackgroundAdditionListenerCanReplaceThePendingForeground() {
        mount(true, false);
        mStage.setPlanes(null, null);
        final RecyclerView replacement = new RecyclerView(mActivity);
        mStage.setOnHierarchyChangeListener(new ReplaceOnChange(mStage, mBackground, replacement));
        mStage.setPlanes(mBackground, mRecycler);
        assertThat(mStage.getChildCount()).isOne();
        assertThat(mStage.getChildAt(0)).isSameAs(replacement);
        assertThat(mBackground.getParent()).isNull();
        assertThat(mRecycler.getParent()).isNull();
    }

    private static final class ReplaceOnChange implements ViewGroup.OnHierarchyChangeListener {
        private final RecyclerParallaxView mStage;
        private final View mTrigger;
        private final RecyclerView mReplacement;

        ReplaceOnChange(
                final RecyclerParallaxView stage,
                final View trigger,
                final RecyclerView replacement) {
            mStage = stage;
            mTrigger = trigger;
            mReplacement = replacement;
        }

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            replace(child);
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            replace(child);
        }

        private void replace(final View child) {
            if (child != mTrigger) return;
            mStage.setOnHierarchyChangeListener(null);
            mStage.setPlanes(null, mReplacement);
        }
    }

    @Test
    public void keyCallbacksCanWithdrawTheForegroundAndAReplacementStartsCleanly() {
        mount(true, false);
        mCards.mOnKey = new RemovePlanes(mStage);
        mStage.setOptions(
                new ParallaxOptions.Builder()
                        .sceneMap(new ParallaxSceneMap(new long[] {0, 1}, new long[] {0, 1}))
                        .build());
        layout();
        assertThat(mStage.getChildCount()).isZero();
        mStage.setPlanes(mBackground, mRecycler);
        mStage.setOptions(ParallaxOptions.DEFAULT);
        layout();
        assertThat(mBackground.getChildCount()).isPositive();
    }

    @Test
    public void keyedScenesFollowChangedStableIdsInTheSameSizeAdapterAndRevealMissingMappings() {
        mount(true, false);
        mStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .sceneMap(new ParallaxSceneMap(new long[] {0, 1}, new long[] {9, 10}))
                        .build());
        layout();
        assertThat(start(background(9))).isEqualTo(7);
        mCards.mFirstKey = 400;
        mCards.notifyItemChanged(0, "new identity");
        layout();
        assertThat(mBackground.getChildCount()).isZero();
        mCards.mFirstKey = 0;
        mCards.notifyItemChanged(0, "return");
        layout();
        assertThat(start(background(9))).isEqualTo(7);
    }

    @Test
    public void backgroundVisibilityAndDetachedAdapterReplacementDoNotExposeOldBindings() {
        mount(true, false);
        mRecycler.setVisibility(View.INVISIBLE);
        drawFrame();
        assertThat(mBackground.getChildCount()).isZero();
        mRecycler.setVisibility(View.VISIBLE);
        drawFrame();
        assertThat(background(0)).isNotNull();
        mRoot.removeView(mStage);
        final Cards replacement = new Cards(40);
        mRecycler.setAdapter(replacement);
        assertThat(mCards.hasObservers()).isFalse();
        mRoot.addView(mStage, new FrameLayout.LayoutParams(120, 240));
        layout();
        assertThat(background(0)).isNotNull();
        mStage.setMotionEnabled(false);
        layout();
        assertThat(mBackground.getChildCount()).isOne();
        scroll(22);
        assertThat(start(background(0))).isEqualTo(7);
        scroll(75);
        assertThat(start(background(1))).isEqualTo(7);
        mStage.setPlanes(null, null);
        mRecycler.setAdapter(null);
        assertThat(replacement.hasObservers()).isFalse();
    }

    @Test
    public void sparseGroupsAndPartialTailProjectTheSameActualRowsAsANativePair() {
        mScenes.mCount = 4;
        mCards.mCount = 7;
        mount(true, false);
        final List<GridPatternItemDefinition> tiles =
                Arrays.asList(
                        new GridPatternItemDefinition(1, 0, 1, 1),
                        new GridPatternItemDefinition(2, 1, 1, 1));
        mLayout =
                new PatternLayoutManager(
                        RecyclerView.VERTICAL,
                        8,
                        1,
                        Collections.singletonList(new GridPatternGroupDefinition(true, tiles)));
        mRecycler.setLayoutManager(mLayout);
        layout();
        final ParallaxView nativeStage = new ParallaxView(mActivity);
        final GridPatternView<Scenes> nativeFront =
                View.inflate(mActivity, R.layout.external_native_pattern, null)
                        .findViewById(R.id.external_native_pattern);
        nativeFront.addGridPatternGroupDefinition(tiles);
        nativeFront.setPadding(9, 7, 11, 13);
        nativeFront.setAdapter(new Scenes(7));
        final ListView<Scenes> nativeBack =
                View.inflate(mActivity, R.layout.external_parallax_vertical, null)
                        .findViewById(R.id.external_scene_background);
        nativeBack.setPadding(9, 7, 11, 13);
        final Scenes nativeScenes = new Scenes(4);
        nativeScenes.mVertical = true;
        nativeBack.setAdapter(nativeScenes);
        nativeStage.setOptions(mStage.getOptions());
        nativeStage.addView(nativeBack);
        nativeStage.addView(nativeFront);
        nativeStage.measure(
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY));
        nativeStage.layout(0, 0, 120, 240);
        for (final int delta : new int[] {0, 45, 110, 185, 500, -125, -500}) {
            ((AbstractAdapterView<?, ?>) nativeFront).scrollForInput(-delta);
            scroll(delta);
            assertThat(positions(mBackground))
                    .as("scroll delta " + delta)
                    .isEqualTo(positions(nativeBack));
        }
    }

    private static Map<Integer, Integer> positions(final ListView<Scenes> plane) {
        final Map<Integer, Integer> result = new TreeMap<>();
        for (int i = 0; i < plane.getChildCount(); i++) {
            final View v = plane.getChildAt(i);
            result.put(plane.getPositionForView(v), v.getTop());
        }
        return result;
    }

    @Test
    public void idleSectionPolicyReplacementReprojectsTheCommittedGroupCount() {
        mScenes.mCount = 20;
        mount(true, false);
        assertThat(mBackground.getChildCount()).isZero();
        mLayout.setSectionLayoutLookup(new TwoLanes());
        layout();
        assertThat(start(background(0))).isEqualTo(7);
        mLayout.scrollToPosition(12);
        layout();
        assertThat(start(background(6))).isEqualTo(7);
        mLayout.setSectionLayoutLookup(null);
        layout();
        assertThat(mBackground.getChildCount()).isZero();
    }

    private static final class TwoLanes implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return SectionLayout.grid(2);
        }
    }

    @Test
    public void replacingTheRecyclerAdapterFromABackgroundBindRetiresTheOldPose() {
        mount(true, false);
        final Cards replacement = new Cards(39);
        mScenes.mOnBind = new ReplaceCards(mRecycler, replacement);
        mLayout.scrollToPosition(8);
        layout();
        assertThat(mRecycler.getAdapter()).isSameAs(replacement);
        assertThat(mBackground.getChildCount()).isZero();
        mScenes.mCount = 39;
        mScenes.notifyDataSetChanged();
        layout();
        assertThat(mBackground.getChildCount()).isPositive();
    }

    private static final class ReplaceCards implements Runnable {
        final RecyclerView mRecycler;
        final Cards mCards;

        ReplaceCards(final RecyclerView recycler, final Cards cards) {
            mRecycler = recycler;
            mCards = cards;
        }

        @Override
        public void run() {
            assertThat(mRecycler.isComputingLayout()).isFalse();
            mRecycler.setAdapter(mCards);
        }
    }

    @Test
    public void aDuplicateLiveSceneKeyPropagatesAndTheStageCanBeReconfigured() {
        mount(true, false);
        mCards.mFirstKey = 1;
        mStage.setOptions(
                new ParallaxOptions.Builder()
                        .sceneMap(new ParallaxSceneMap(new long[] {1}, new long[] {0}))
                        .build());
        try {
            layout();
            throw new AssertionError("Expected duplicate scene key");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessageContaining("Duplicate foreground scene key");
        }
        mStage.setOptions(ParallaxOptions.DEFAULT);
        layout();
        assertThat(mBackground.getChildCount()).isPositive();
    }

    @Test
    public void aWorkerCannotRemovePlanesOrInstallMotionSettings() throws InterruptedException {
        mount(true, false);
        final WorkerUpdate update = new WorkerUpdate(mStage);
        final Thread worker = new Thread(update);
        worker.start();
        worker.join(3000);
        assertThat(update.mFailure).isInstanceOf(IllegalStateException.class);
        assertThat(mStage.getChildCount()).isEqualTo(2);
    }

    private static final class WorkerUpdate implements Runnable {
        final RecyclerParallaxView mStage;
        RuntimeException mFailure;

        WorkerUpdate(final RecyclerParallaxView stage) {
            mStage = stage;
        }

        @Override
        public void run() {
            try {
                mStage.setPlanes(null, null);
            } catch (final RuntimeException expected) {
                mFailure = expected;
            }
        }
    }

    @Test
    public void attachingTheExistingStartSnapHelperUpdatesAnIdleReadingLine() {
        mount(true, false);
        mStage.setOptions(
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.GUTTERS).build());
        mLayout.scrollToPosition(5);
        layout();
        final int freeStart = start(background(5));
        new PatternSnapHelper().attachToRecyclerView(mRecycler);
        drawFrame();
        assertThat(start(background(5))).isEqualTo(7);
        assertThat(freeStart).isNotEqualTo(7);
    }

    @Test
    public void hardwarePreDrawDeduplicatesRedundantOnPreDrawAndResetsWhenDisabled() {
        mount(true, false);
        assertThat(start(background(0))).isEqualTo(7);

        // Scroll foreground without dispatching VTO pre-draw yet; background has not moved.
        mRecycler.scrollBy(0, 54);
        assertThat(start(background(0))).isEqualTo(7);

        // Hardware pre-draw syncs foreground pose once immediately.
        mStage.syncForegroundBeforePreDraw();
        assertThat(start(background(1))).isEqualTo(51);

        // Scroll again before the same frame's VTO onPreDraw fires: the deduplicated onPreDraw
        // consumes the hardware-synced latch without double-syncing, and the next frame's
        // onPreDraw syncs normally.
        mRecycler.scrollBy(0, 108);
        drawFrame();
        assertThat(start(background(1))).isEqualTo(51);
        drawFrame();
        assertThat(start(background(2))).isEqualTo(51);

        // Disabling hardware background plane immediately clears the latch so the next onPreDraw
        // syncs without missing a frame.
        mStage.syncForegroundBeforePreDraw();
        mStage.setHardwareBackgroundPlaneEnabled(false);
        mRecycler.scrollBy(0, -162);
        drawFrame();
        assertThat(start(background(0))).isEqualTo(7);
    }

    @Test
    public void reparentingAndDetachingRemovesPreDrawObserverCleanlyWithoutLeaking() {
        mount(true, false);
        assertThat(start(background(0))).isEqualTo(7);

        // Repeated detach/reattach cycles must remove pre-draw observers cleanly from live
        // ViewTreeObserver instances and leave zero ghost listeners after final detach.
        for (int cycle = 0; cycle < 4; cycle++) {
            mRoot.removeView(mStage);
            final int bindsBefore = mScenes.mBinds;
            mRoot.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(mScenes.mBinds).isEqualTo(bindsBefore);
            mRoot.addView(mStage, new FrameLayout.LayoutParams(120, 240));
            layout();
            assertThat(start(background(0))).isEqualTo(7);
        }

        // Move stage into a fresh Activity window (different ViewTreeObserver) and verify both the
        // old window's observer and the new window's observer after detach perform zero work.
        mRoot.removeView(mStage);
        final Activity secondActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout secondRoot = new FrameLayout(secondActivity);
        secondActivity.setContentView(secondRoot);
        secondRoot.addView(mStage, new FrameLayout.LayoutParams(120, 240));
        layout();
        mLayout.scrollToPosition(5);
        layout();
        assertThat(start(background(5))).isEqualTo(7);

        secondRoot.removeView(mStage);
        final int bindsAfterDetach = mScenes.mBinds;
        mRoot.getViewTreeObserver().dispatchOnPreDraw();
        secondRoot.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(mScenes.mBinds).isEqualTo(bindsAfterDetach);
    }

    private static final class RemovePlanes implements Runnable {
        final RecyclerParallaxView mStage;

        RemovePlanes(final RecyclerParallaxView stage) {
            mStage = stage;
        }

        @Override
        public void run() {
            mStage.setPlanes(null, null);
        }
    }

    private void mount(final boolean vertical, final boolean rtl) {
        mVertical = vertical;
        final int resource =
                vertical
                        ? R.layout.external_parallax_vertical
                        : R.layout.external_parallax_horizontal;
        mBackground =
                View.inflate(mActivity, resource, null)
                        .findViewById(R.id.external_scene_background);
        mScenes.mVertical = vertical;
        mBackground.setAdapter(mScenes);
        mBackground.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        mBackground.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mLayout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        8,
                        1,
                        Collections.singletonList(
                                new GridPatternGroupDefinition(
                                        vertical,
                                        Collections.singletonList(
                                                new GridPatternItemDefinition(0, 0, 1, 1)))));
        mRecycler.setLayoutManager(mLayout);
        mRecycler.setItemAnimator(null);
        mRecycler.setAdapter(mCards);
        mStage.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        mRecycler.setPadding(
                vertical ? 9 : 7, vertical ? 7 : 9, vertical ? 11 : 13, vertical ? 13 : 11);
        mBackground.setPadding(
                vertical ? 9 : 7, vertical ? 7 : 9, vertical ? 11 : 13, vertical ? 13 : 11);
        mStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .build());
        mStage.setPlanes(mBackground, mRecycler);
        mActivity.setContentView(mRoot);
        mRoot.addView(
                mStage, new FrameLayout.LayoutParams(vertical ? 120 : 240, vertical ? 240 : 120));
        layout();
    }

    private void layout() {
        final int w = mVertical ? mBreadth : 240, h = mVertical ? 240 : mBreadth;
        mStage.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        mStage.layout(0, 0, w, h);
        drawFrame();
    }

    private void drawFrame() {
        mStage.getViewTreeObserver().dispatchOnPreDraw();
    }

    private void scroll(final int delta) {
        mRecycler.scrollBy(mVertical ? 0 : delta, mVertical ? delta : 0);
        drawFrame();
    }

    private int start(final View v) {
        return mVertical ? v.getTop() : v.getLeft();
    }

    private View background(final int pos) {
        for (int i = 0; i < mBackground.getChildCount(); i++) {
            final View view = mBackground.getChildAt(i);
            if (mBackground.getPositionForView(view) == pos) return view;
        }
        throw new AssertionError(
                "Missing background position "
                        + pos
                        + " in "
                        + mBackground.getChildCount()
                        + " rows");
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View view) {
            super(view);
        }
    }

    private static final class Cards extends RecyclerView.Adapter<Holder> {
        int mCount, mBinds;
        Runnable mOnKey;
        long mFirstKey;

        Cards(final int count) {
            mCount = count;
            setHasStableIds(true);
        }

        @Override
        public long getItemId(final int position) {
            if (mOnKey != null) {
                final Runnable action = mOnKey;
                mOnKey = null;
                action.run();
            }
            return position == 0 ? mFirstKey : position;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final Button button = new Button(parent.getContext());
            button.setFocusableInTouchMode(true);
            return new Holder(button);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int pos) {
            mBinds++;
            holder.itemView.setTag(pos);
        }
    }

    private static final class Scenes extends IncrementalAdapter
            implements FixedItemExtentProvider {
        int mCount, mBinds;
        boolean mVertical;
        Runnable mOnBind;

        Scenes(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int pos) {
            return pos;
        }

        @Override
        public long getItemId(final int pos) {
            return pos;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return 80;
        }

        @Override
        public View getView(final int pos, final View recycled, final ViewGroup parent) {
            mBinds++;
            if (mOnBind != null) {
                final Runnable run = mOnBind;
                mOnBind = null;
                run.run();
            }
            final View view = recycled == null ? new View(parent.getContext()) : recycled;
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(mVertical ? -1 : 80, mVertical ? 80 : -1));
            return view;
        }
    }
}
