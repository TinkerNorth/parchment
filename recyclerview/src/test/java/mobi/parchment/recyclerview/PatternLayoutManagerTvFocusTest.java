// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcelable;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerTvFocusTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final RecyclerView mView = new RecyclerView(mActivity);

    @Before
    public void setUp() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @Test
    public void scroll_protectsOffscreenFocusedCandidateMovingTowardViewportAndRecyclesDeparting() {
        // Items 0..1 are visible (each 100px tall in a 200px viewport); items 2..4 are
        // non-focusable spacer/header tiles (300px = 1.5 viewports); item 5 is focusable.
        final SparseFocusAdapter adapter =
                new SparseFocusAdapter(20) {
                    @Override
                    boolean isFocusablePosition(final int position) {
                        return position <= 1 || position >= 5;
                    }
                };
        final PatternLayoutManager layout = singleVertical();
        mount(layout, adapter, 100, 200);

        final View tile1 = layout.findViewByPosition(1);
        assertThat(tile1).isNotNull();
        assertThat(tile1.requestFocus()).isTrue();

        final View candidate = mView.focusSearch(tile1, View.FOCUS_DOWN);
        assertThat(candidate).isNotNull();
        assertThat(layout.getPosition(candidate)).isEqualTo(5);
        assertThat(candidate.requestFocus()).isTrue();
        assertThat(mView.findFocus()).isSameAs(candidate);

        // Incremental smooth-scroll frames toward tile 5 (at y = 500..600) must NOT recycle it
        // while it is still off-screen ahead of the viewport.
        mView.scrollBy(0, 80);
        assertThat(layout.findViewByPosition(5)).isSameAs(candidate);
        assertThat(candidate.hasFocus()).isTrue();

        mView.scrollBy(0, 120);
        assertThat(layout.findViewByPosition(5)).isSameAs(candidate);
        assertThat(candidate.hasFocus()).isTrue();

        // Once scrolled into view, it remains the same focused View instance.
        mView.scrollBy(0, 200);
        assertThat(layout.findViewByPosition(5)).isSameAs(candidate);
        assertThat(candidate.hasFocus()).isTrue();

        // Scrolling far AWAY from tile 5 still recycles it cleanly so it never leaks.
        mView.scrollBy(0, 600);
        assertThat(layout.findViewByPosition(5)).isNull();
    }

    @Test
    public void focusKeyline_dpadFocusCancelsInFlightSmoothScrollerAndAlignsImmediately() {
        final SparseFocusAdapter adapter = new SparseFocusAdapter(40);
        final PatternLayoutManager layout = singleHorizontal();
        mount(layout, adapter, 200, 100);
        layout.setFocusAlignment(SnapAlignment.CENTER);
        layout.scrollToPositionWithOffset(10, 0);
        layout(200, 100);

        final List<ScrollCompletion.Outcome> outcomes = new ArrayList<>();
        assertThat(layout.smoothScrollToPosition(35, outcomes::add)).isTrue();
        assertThat(layout.isSmoothScrolling()).isTrue();

        // D-pad moves focus to tile 11 while the smooth scroller is in flight.
        final View tile11 = layout.findViewByPosition(11);
        assertThat(tile11).isNotNull();
        assertThat(tile11.requestFocus()).isTrue();

        assertThat(layout.isSmoothScrolling()).isFalse();

        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        assertThat(outcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);
        assertThat(mView.findFocus()).isSameAs(tile11);
        assertThat(tile11.getLeft()).isEqualTo(50);
    }

    @Test
    public void focusKeyline_setFocusAlignmentDuringSmoothScrollAwaitsIdleAndAligns() {
        final SparseFocusAdapter adapter = new SparseFocusAdapter(40);
        final PatternLayoutManager layout = singleHorizontal();
        mount(layout, adapter, 200, 100);
        layout.scrollToPositionWithOffset(10, 0);
        layout(200, 100);

        final View tile11 = layout.findViewByPosition(11);
        assertThat(tile11).isNotNull();
        assertThat(tile11.requestFocus()).isTrue();

        // Start a short smooth scroll to tile 12, then install focus alignment while settling.
        mView.smoothScrollToPosition(12);
        assertThat(layout.isSmoothScrolling()).isTrue();
        layout.setFocusAlignment(SnapAlignment.CENTER);

        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        assertThat(mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(mView.findFocus()).isSameAs(tile11);
        assertThat(tile11.getLeft()).isEqualTo(50);
    }

    @Test
    public void onFocusSearchFailed_crossesTallNonFocusableHeadersUpToThreeViewportsAndRecycles() {
        // Viewport is 200px tall (2 tiles). Tiles 2..6 (5 tiles = 500px = 2.5 viewports) are
        // non-focusable section headers/banners; tile 7 is focusable.
        final SparseFocusAdapter adapter =
                new SparseFocusAdapter(30) {
                    @Override
                    boolean isFocusablePosition(final int position) {
                        return position <= 1 || position == 7;
                    }
                };
        final PatternLayoutManager layout = singleVertical();
        mount(layout, adapter, 100, 200);
        final int visibleBefore = layout.getChildCount();
        final View tile1 = layout.findViewByPosition(1);
        assertThat(tile1).isNotNull();
        assertThat(tile1.requestFocus()).isTrue();

        final View forward = mView.focusSearch(tile1, View.FOCUS_DOWN);
        assertThat(forward).isNotNull();
        assertThat(layout.getPosition(forward)).isEqualTo(7);
        // Only the visible views plus the kept nextFocus candidate remain attached.
        assertThat(layout.getChildCount()).isEqualTo(visibleBefore + 1);
        for (int pos = 2; pos <= 6; pos++) {
            assertThat(layout.findViewByPosition(pos)).isNull();
        }

        // Scroll to tile 7 and search backward across the same 2.5-viewport non-focusable gap.
        layout.scrollToPositionWithOffset(7, 0);
        layout(100, 200);
        final View tile7 = layout.findViewByPosition(7);
        assertThat(tile7).isNotNull();
        assertThat(tile7.requestFocus()).isTrue();
        final View backward = mView.focusSearch(tile7, View.FOCUS_UP);
        assertThat(backward).isNotNull();
        assertThat(layout.getPosition(backward)).isEqualTo(1);
        for (int pos = 2; pos <= 6; pos++) {
            assertThat(layout.findViewByPosition(pos)).isNull();
        }

        // Beyond 3 viewports (tiles 8..29 all non-focusable), search stops cleanly without leaking.
        layout.scrollToPositionWithOffset(7, 0);
        layout(100, 200);
        final int visibleAtSeven = layout.getChildCount();
        final View tile7Again = layout.findViewByPosition(7);
        assertThat(tile7Again).isNotNull();
        assertThat(tile7Again.requestFocus()).isTrue();
        assertThat(mView.focusSearch(tile7Again, View.FOCUS_DOWN)).isNull();
        assertThat(layout.getChildCount()).isEqualTo(visibleAtSeven);
    }

    @Test
    public void pinnedHeaderClearance_alignsBodyTilesBelowElevatedPinnedHeader() {
        final HeadingAdapter section = new HeadingAdapter(20);
        final PatternLayoutManager layout = singleVertical();
        layout.setSectionLayoutLookup(new FixedLookup(SectionLayout.grid(2).withPinnedHeader(48)));
        mView.setPadding(0, 10, 0, 10);
        mount(layout, new ConcatAdapter(section), 200, 220);

        // Scroll so header 0 is pinned at [10, 58] and body row (positions 3, 4) starts partially
        // behind the pinned header.
        mView.scrollBy(0, 180);
        final View header = layout.findViewByPosition(0);
        assertThat(header).isNotNull();
        assertThat(header.getTop()).isEqualTo(10);
        assertThat(header.getBottom()).isEqualTo(58);

        final View bodyTile = layout.findViewByPosition(3);
        assertThat(bodyTile).isNotNull();
        assertThat(bodyTile.getTop()).isLessThan(58);

        // 1. Without focus keyline: requestChildRectangleOnScreen clears the 48px pinned header.
        final Rect fullTile = new Rect(0, 0, bodyTile.getWidth(), bodyTile.getHeight());
        assertThat(layout.requestChildRectangleOnScreen(mView, bodyTile, fullTile, true, false))
                .isTrue();
        assertThat(bodyTile.getTop()).isEqualTo(58);

        // 2. With SnapAlignment.START focus keyline: body tile aligns to paddingTop + 48 (58).
        mView.scrollBy(0, 30);
        assertThat(bodyTile.getTop()).isLessThan(58);
        layout.setFocusAlignment(SnapAlignment.START);
        assertThat(bodyTile.requestFocus()).isTrue();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        assertThat(bodyTile.getTop()).isEqualTo(58);

        // 3. Focusing the pinned header itself keeps the header at paddingTop (10), not pushed
        // below itself.
        assertThat(header.requestFocus()).isTrue();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        assertThat(header.getTop()).isEqualTo(10);
    }

    @Test
    public void pinnedHeaderClearance_alignsScrolledDescendantIgnoringFocusScaleAndTranslation() {
        final PatternLayoutManager layout = singleVertical();
        layout.setSectionLayoutLookup(new FixedLookup(SectionLayout.grid(2).withPinnedHeader(48)));
        mView.setPadding(0, 10, 0, 10);
        mount(layout, new ConcatAdapter(new StableButtonAdapter(20)), 200, 220);
        mView.scrollBy(0, 180);
        final View header = layout.findViewByPosition(0);
        final View row = layout.findViewByPosition(3);
        final Button button = row.findViewById(android.R.id.button1);
        row.scrollTo(0, 7);
        row.setScaleY(1.2f);
        button.setScaleY(1.5f);
        button.setTranslationY(13f);
        layout.setFocusAlignment(SnapAlignment.START);
        assertThat(button.requestFocus()).isTrue();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        assertThat(mView.findFocus()).isSameAs(button);
        assertThat(header.getBottom()).isEqualTo(58);
        assertThat(row.getScrollY()).isEqualTo(7);
        assertThat(row.getTop() + button.getTop() - row.getScrollY()).isEqualTo(header.getBottom());
    }

    @Test
    public void focusKeyline_usesReverseLayoutForFromEndOnVerticalAndHorizontalAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final SparseFocusAdapter adapter = new SparseFocusAdapter(20);
            final PatternLayoutManager layout = vertical ? singleVertical() : singleHorizontal();
            layout.setReverseLayout(true);
            mount(layout, adapter, vertical ? 100 : 200, vertical ? 200 : 100);
            layout.scrollToPositionWithOffset(6, 0);
            layout(vertical ? 100 : 200, vertical ? 200 : 100);

            // Under reverseLayout, SnapAlignment.START (fromEnd = true) aligns the focused tile's
            // logical start edge to the physical trailing edge (bottom = 200 or right = 200).
            final View tile6 = layout.findViewByPosition(6);
            assertThat(tile6).isNotNull();
            assertThat(tile6.requestFocus()).isTrue();
            layout.setFocusAlignment(SnapAlignment.START);
            ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

            assertThat(vertical ? tile6.getBottom() : tile6.getRight()).isEqualTo(200);
        }
    }

    @Test
    public void focusKeyline_smoothPivotsCancelsOnRapidDpadAndHonorsReducedMotion() {
        final SparseFocusAdapter adapter = new SparseFocusAdapter(30);
        final PatternLayoutManager layout = singleHorizontal();
        mount(layout, adapter, 200, 100);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        layout.scrollToPositionWithOffset(10, 0);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        layout.setFocusAlignment(SnapAlignment.CENTER);

        final List<Integer> states = new ArrayList<>();
        final View tile10 = layout.findViewByPosition(10);
        final View tile11 = layout.findViewByPosition(11);
        assertThat(tile10).isNotNull();
        assertThat(tile11).isNotNull();
        final boolean[] interruptedMidPivot = {false};
        mView.addOnScrollListener(
                new RecyclerView.OnScrollListener() {
                    @Override
                    public void onScrollStateChanged(final RecyclerView view, final int state) {
                        states.add(state);
                        if (state == RecyclerView.SCROLL_STATE_SETTLING
                                && !interruptedMidPivot[0]) {
                            interruptedMidPivot[0] = true;
                            // Rapid D-pad press to tile 10 mid-pivot must cancel prior focus
                            // pivot immediately and pivot cleanly to tile 10.
                            assertThat(tile10.requestFocus()).isTrue();
                            assertThat(view.getScrollState())
                                    .isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
                        }
                    }
                });

        // Normal motion: focusing tile 11 enters SCROLL_STATE_SETTLING (smooth pivot), then rapid
        // D-pad to tile 10 cancels it and centers tile 10.
        assertThat(tile11.requestFocus()).isTrue();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        assertThat(interruptedMidPivot[0]).isTrue();
        assertThat(states).contains(RecyclerView.SCROLL_STATE_SETTLING);
        assertThat(mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(mView.findFocus()).isSameAs(tile10);
        assertThat(tile10.getLeft()).isEqualTo(50);

        // Reduced motion: aligns instantaneously without entering SCROLL_STATE_SETTLING.
        states.clear();
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        final View tile11Again = layout.findViewByPosition(11);
        assertThat(tile11Again).isNotNull();
        assertThat(tile11Again.requestFocus()).isTrue();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        assertThat(states).isEmpty();
        assertThat(mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(tile11Again.getLeft()).isEqualTo(50);
    }

    @Test
    public void focusMemory_persistsFocusedStableIdWithoutSectionLookupAcrossRecreation() {
        try (ActivityController<PlainFocusActivity> controller =
                Robolectric.buildActivity(PlainFocusActivity.class).setup()) {
            controller.get().size();
            final RecyclerView initial = controller.get().mCollection;
            initial.scrollBy(0, 300);
            final View tile4 = initial.getLayoutManager().findViewByPosition(4);
            assertThat(tile4).isNotNull();
            final Button button = tile4.findViewById(android.R.id.button1);
            assertThat(button.requestFocus()).isTrue();
            assertThat(initial.findFocus()).isSameAs(button);

            controller.recreate();
            controller.get().size();
            final RecyclerView restored = controller.get().mCollection;
            assertThat(restored).isNotSameAs(initial);
            final View restoredTile4 = restored.getLayoutManager().findViewByPosition(4);
            assertThat(restoredTile4).isNotNull();
            assertThat(restored.findFocus())
                    .isSameAs(restoredTile4.findViewById(android.R.id.button1));
            assertThat(restored.getChildViewHolder(restoredTile4).getItemId()).isEqualTo(1004L);
        }
    }

    @Test
    public void focusMemory_reentryReturnsToLastFocusedTileInsteadOfFirstChild() {
        final PatternLayoutManager layout = singleVertical();
        final Button sidebar = mountWithSidebar(layout, new SparseFocusAdapter(20));
        final View tile1 = layout.findViewByPosition(1);
        assertThat(tile1).isNotNull();
        assertThat(tile1.requestFocus()).isTrue();
        assertThat(sidebar.requestFocus()).isTrue();
        assertThat(mView.hasFocus()).isFalse();
        assertThat(reentryCandidates()).containsExactly(tile1);
    }

    @Test
    public void focusMemory_removingTheRememberedItemReleasesItsSlotAndStableId() {
        final PatternLayoutManager layout = singleVertical();
        final SparseFocusAdapter adapter = new SparseFocusAdapter(20);
        final Button sidebar = mountWithSidebar(layout, adapter);
        final View tile1 = layout.findViewByPosition(1);
        assertThat(tile1.requestFocus()).isTrue();
        assertThat(sidebar.requestFocus()).isTrue();
        assertThat(reentryCandidates()).containsExactly(tile1);

        final long removedId = adapter.mIds.remove(1);
        adapter.notifyItemRemoved(1);
        layout(100, 200);
        assertThat(adapter.getItemId(1)).isNotEqualTo(removedId);
        assertThat(reentryCandidates())
                .contains(layout.findViewByPosition(0), layout.findViewByPosition(1));

        // An unrelated insertion reuses the old ID. A stale stable-id preference would now
        // hide the other visible tile from focus search.
        adapter.mIds.add(0, removedId);
        adapter.notifyItemInserted(0);
        layout.scrollToPositionWithOffset(0, 0);
        layout(100, 200);
        assertThat(sidebar.isFocused()).isTrue();
        assertThat(mView.getChildViewHolder(layout.findViewByPosition(0)).getItemId())
                .isEqualTo(removedId);
        assertThat(reentryCandidates())
                .contains(layout.findViewByPosition(0), layout.findViewByPosition(1));
    }

    @Test
    public void focusMemory_restoresTheButtonAfterPreAttachStateAndZeroHeightLayout() {
        final PatternLayoutManager layout = singleVertical();
        mount(layout, new StableButtonAdapter(20), 100, 200);
        mView.scrollBy(0, 300);
        final View original = layout.findViewByPosition(4).findViewById(android.R.id.button1);
        assertThat(original.requestFocus()).isTrue();
        final Parcelable saved = layout.onSaveInstanceState();
        mView.setLayoutManager(null);
        final PatternLayoutManager restored = singleVertical();
        restored.onRestoreInstanceState(saved);
        mView.setLayoutManager(restored);
        layout(100, 0);
        assertThat(restored.getChildCount()).isZero();
        layout(100, 200);
        shadowOf(Looper.getMainLooper()).idle();
        final View row = restored.findViewByPosition(4);
        assertThat(row).isNotNull();
        assertThat(mView.findFocus()).isSameAs(row.findViewById(android.R.id.button1));
    }

    @Test
    public void focusMemory_blockingDescendantsSuspendsRememberedReentry() {
        final PatternLayoutManager layout = singleVertical();
        final Button sidebar = mountWithSidebar(layout, new SparseFocusAdapter(20));
        final View tile = layout.findViewByPosition(1);
        assertThat(tile.requestFocus()).isTrue();
        assertThat(sidebar.requestFocus()).isTrue();
        assertThat(reentryCandidates()).containsExactly(tile);
        mView.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        assertThat(reentryCandidates()).doesNotContain(tile);
        mView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        assertThat(reentryCandidates()).containsExactly(tile);
    }

    @Test
    public void focusMemory_fallsBackWhenThePinnedHeadingFullyCoversTheRememberedTile() {
        final PatternLayoutManager layout = singleVertical();
        layout.setSectionLayoutLookup(new FixedLookup(SectionLayout.grid(1).withPinnedHeader(48)));
        final Button sidebar = mountWithSidebar(layout, new ConcatAdapter(new HeadingAdapter(20)));
        final View tile = layout.findViewByPosition(1);
        assertThat(tile.requestFocus()).isTrue();
        assertThat(sidebar.requestFocus()).isTrue();
        assertThat(reentryCandidates()).containsExactly(tile);
        mView.scrollBy(0, 100);
        assertThat(layout.findViewByPosition(1)).isSameAs(tile);
        final View header = layout.findViewByPosition(0);
        assertThat(tile.getBottom()).isEqualTo(header.getBottom());
        assertThat(tile.getTop()).isLessThan(header.getTop());
        assertThat(reentryCandidates()).contains(header, layout.findViewByPosition(2));
        mView.scrollBy(0, -1);
        assertThat(reentryCandidates()).containsExactly(tile);
    }

    private Button mountWithSidebar(
            final PatternLayoutManager layout, final RecyclerView.Adapter<?> adapter) {
        final LinearLayout container = new LinearLayout(mActivity);
        container.setOrientation(LinearLayout.HORIZONTAL);
        final Button sidebar = new Button(mActivity);
        sidebar.setFocusable(true);
        container.addView(sidebar, new LinearLayout.LayoutParams(60, 200));

        mView.setItemAnimator(null);
        mView.setLayoutManager(layout);
        mView.setAdapter(adapter);
        container.addView(mView, new LinearLayout.LayoutParams(100, 200));
        mActivity.setContentView(container);

        final int wSpec = View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY);
        final int hSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        container.measure(wSpec, hSpec);
        container.layout(0, 0, 160, 200);
        shadowOf(Looper.getMainLooper()).idle();
        return sidebar;
    }

    private ArrayList<View> reentryCandidates() {
        final ArrayList<View> focusables = new ArrayList<>();
        mView.addFocusables(focusables, View.FOCUS_RIGHT, View.FOCUSABLES_ALL);
        return focusables;
    }

    public static final class PlainFocusActivity extends Activity {
        RecyclerView mCollection;

        @Override
        protected void onCreate(final Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            final StableButtonAdapter adapter = new StableButtonAdapter(20);
            mCollection = new RecyclerView(this);
            mCollection.setId(android.R.id.list);
            mCollection.setItemAnimator(null);
            mCollection.setLayoutManager(singleVertical());
            mCollection.setAdapter(adapter);
            setContentView(mCollection, new ViewGroup.LayoutParams(100, 200));
        }

        void size() {
            mCollection.measure(
                    View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
            mCollection.layout(0, 0, 100, 200);
        }
    }

    private void mount(
            final PatternLayoutManager layout,
            final RecyclerView.Adapter<?> adapter,
            final int width,
            final int height) {
        mActivity.setContentView(mView, new ViewGroup.LayoutParams(width, height));
        mView.setItemAnimator(null);
        mView.setLayoutManager(layout);
        mView.setAdapter(adapter);
        layout(width, height);
    }

    private void layout(final int width, final int height) {
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    private static PatternLayoutManager singleVertical() {
        return single(true);
    }

    private static PatternLayoutManager singleHorizontal() {
        return single(false);
    }

    private static PatternLayoutManager single(final boolean vertical) {
        final GridPatternGroupDefinition row =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                0,
                1f,
                Collections.singletonList(row));
    }

    private static final class FixedLookup implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final SectionLayout mLayout;

        FixedLookup(final SectionLayout layout) {
            mLayout = layout;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return mLayout;
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View itemView) {
            super(itemView);
        }
    }

    private static class SparseFocusAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final List<Long> mIds = new ArrayList<>();

        SparseFocusAdapter(final int count) {
            for (int i = 0; i < count; i++) mIds.add(1000L + i);
            setHasStableIds(true);
        }

        boolean isFocusablePosition(final int position) {
            return true;
        }

        @Override
        public int getItemCount() {
            return mIds.size();
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View view = new View(parent.getContext());
            view.setLayoutParams(new RecyclerView.LayoutParams(-2, -2));
            return new SimpleHolder(view);
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {
            holder.itemView.setFocusable(isFocusablePosition(position));
        }
    }

    private static final class HeadingAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final int mCount;

        HeadingAdapter(final int count) {
            mCount = count;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View view = new View(parent.getContext());
            view.setFocusable(true);
            view.setLayoutParams(new RecyclerView.LayoutParams(-2, -2));
            return new SimpleHolder(view);
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }

    private static final class StableButtonAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final int mCount;

        StableButtonAdapter(final int count) {
            mCount = count;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return 1000L + position;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final FrameLayout frame = new FrameLayout(parent.getContext());
            final Button button = new Button(parent.getContext());
            button.setId(android.R.id.button1);
            button.setFocusable(true);
            frame.addView(button);
            return new SimpleHolder(frame);
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }
}
