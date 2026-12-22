// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static android.view.View.LAYOUT_DIRECTION_LTR;
import static android.view.View.LAYOUT_DIRECTION_RTL;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class GridDirectionTest {
    private static final int SIZE = 240;
    private static final int HEIGHT = 180;
    private static final int LTR_SIZE = 96;
    private static final int FIXED = 108;
    private static final int RTL_SIZE = 120;
    private static final int TARGET = 33;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    @Before
    public void enableRtl() {
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
    }

    @Test
    public void uniformCenterJumpReusesTheTallRtlTargetBoundForTheProbe() {
        checkJump(false, TARGET);
    }

    @Test
    public void uniformCenterJumpToAShortItemIncludesItsTallerRtlSibling() {
        checkJump(false, TARGET - 1);
    }

    @Test
    public void spanningCenterJumpToAShortItemIncludesItsTallerRtlSibling() {
        checkJump(true, TARGET - 1);
    }

    private void checkJump(final boolean spans, final int selected) {
        final GridView<Cards> grid =
                View.inflate(mActivity, R.layout.settle_grid_center, null)
                        .findViewById(R.id.settle_grid);
        final Cards cards = new Cards(TARGET);
        if (spans) {
            grid.setFixedLaneCount(3);
            grid.setSpanSizeLookup(cards);
        }
        mount(grid, cards, LAYOUT_DIRECTION_RTL);
        layout(grid, SIZE, SIZE);
        assertThat(child(grid, 0).getTop()).isEqualTo(72);
        assertThat(cards.mTargetBinds).isZero();
        final int binds = cards.mBinds;
        grid.setSelection(selected);
        assertThat(cards.mBinds).isEqualTo(binds);
        layout(grid, SIZE, SIZE);

        assertThat(grid.getSelectedItemPosition()).isEqualTo(selected);
        assertThat(child(grid, selected).isSelected()).isTrue();
        assertThat(child(grid, TARGET - 1).getTop()).isEqualTo(60);
        assertThat(child(grid, TARGET - 1).getHeight()).isEqualTo(FIXED);
        final View tall = child(grid, TARGET);
        assertThat(tall.getTop()).isEqualTo(60);
        assertThat(tall.getHeight()).isEqualTo(RTL_SIZE);
        assertThat(child(grid, TARGET + 1).getTop()).isEqualTo(tall.getBottom() + 10);
        assertThat(cards.mTargetAttaches).isOne();
        assertThat(cards.mTargetBinds).isOne();
    }

    @Test
    public void simultaneousDirectionChangeAndCenterJumpUsesTheNewHeightOfADrawnSibling() {
        final GridView<Cards> grid =
                View.inflate(mActivity, R.layout.settle_grid_center, null)
                        .findViewById(R.id.settle_grid);
        final Cards cards = new Cards(3);
        mount(grid, cards, LAYOUT_DIRECTION_LTR);
        layout(grid, SIZE, SIZE);
        final View sibling = child(grid, 3);
        grid.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        grid.setSelection(2);
        layout(grid, SIZE, SIZE);
        assertThat(child(grid, 3)).isSameAs(sibling);
        assertThat(sibling.getHeight()).isEqualTo(RTL_SIZE);
        assertThat(sibling.getTop()).isEqualTo(60);
        assertThat(cards.mTargetBinds).isOne();
    }

    @Test
    public void wrappedBreadthIncludesTheDetachedRtlCardBeforeFirstLayout() {
        final GridView<Cards> grid = new GridView<>(mActivity);
        final Cards cards = new Cards(1);
        grid.setFixedLaneCount(2);
        mount(grid, cards, LAYOUT_DIRECTION_RTL);
        final int cap = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.AT_MOST);
        grid.measure(cap, exact(HEIGHT));

        assertThat(grid.getMeasuredWidth()).isEqualTo(FIXED + RTL_SIZE);
        assertThat(grid.getChildCount()).isZero();
        assertThat(cards.mTargetAttaches).isZero();
        assertThat(cards.mBinds).isEqualTo(4);
    }

    @Test
    public void skippedRowContributesItsRtlMaximumInBothDirectionsWithoutAttachment() {
        final GridView<Cards> grid = adaptiveGrid();
        final Cards cards = new Cards(TARGET);
        mount(grid, cards, LAYOUT_DIRECTION_RTL);
        layout(grid, 415, HEIGHT);
        final AbstractAdapterView<?, ?> host = grid;
        final int step = LTR_SIZE + 12;
        final int tallStep = RTL_SIZE + 12;
        final int clip = 9;
        host.scrollForInput(-(TARGET / 2 * step + tallStep + clip));
        assertThat(child(grid, TARGET + 1).getTop()).isEqualTo(-clip);
        assertThat(cards.mTargetAttaches).isZero();

        host.scrollForInput(2 * step + tallStep);
        assertThat(child(grid, TARGET - 5).getTop()).isEqualTo(-clip);
        assertThat(cards.mTargetAttaches).isZero();
    }

    private GridView<Cards> adaptiveGrid() {
        final View root = View.inflate(mActivity, R.layout.adaptive_grid, null);
        return root.findViewById(R.id.adaptive_grid);
    }

    @Test
    public void adaptiveRegroupingUsesTheNewMaximumWhenDirectionChangesAtTheThreshold() {
        final GridView<Cards> grid = adaptiveGrid();
        final Cards cards = new Cards(1);
        mount(grid, cards, LAYOUT_DIRECTION_LTR);
        layout(grid, 415, HEIGHT);
        assertThat(child(grid, 1).getWidth()).isEqualTo(185);
        assertThat(child(grid, 2).getTop()).isEqualTo(FIXED + 12);

        grid.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        layout(grid, 416, HEIGHT);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(3);
        assertThat(child(grid, 1).getWidth()).isEqualTo(120);
        assertThat(child(grid, 1).getHeight()).isEqualTo(RTL_SIZE);
        assertThat(child(grid, 2).getTop()).isZero();
        assertThat(child(grid, 3).getTop()).isEqualTo(RTL_SIZE + 12);

        grid.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        layout(grid, 415, HEIGHT);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(2);
        assertThat(child(grid, 1).getHeight()).isEqualTo(LTR_SIZE);
        assertThat(child(grid, 2).getTop()).isEqualTo(FIXED + 12);
    }

    @Test
    public void customRecyclerStillReturnsMeasuredMembersThroughItsPublicOverride() {
        final GridView<Cards> grid = new CustomGrid(mActivity);
        mount(grid, new Cards(1), LAYOUT_DIRECTION_RTL);
        layout(grid, SIZE, HEIGHT);
        final RecordingRecycler recycler =
                (RecordingRecycler) grid.sceneLayout().getAdapterViewManager();
        assertThat(recycler.mCalls).isEqualTo(4);
    }

    private static final class CustomGrid extends GridView<Cards> {
        CustomGrid(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<Group> getAdapterViewInitializer(
                final Context context, final AttributeSet attrs) {
            final RecordingRecycler recycler = new RecordingRecycler();
            final GridLayoutManagerAttributes attributes =
                    new GridLayoutManagerAttributes(
                            2,
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.start,
                            false,
                            0,
                            false,
                            false,
                            true,
                            true,
                            false,
                            false,
                            false);
            final GridLayoutManager layout =
                    new GridLayoutManager(this, this, recycler, attributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private void mount(final GridView<Cards> grid, final Cards cards, final int direction) {
        grid.setLayoutDirection(direction);
        grid.setAdapter(cards);
        mActivity.setContentView(grid);
        assertThat(grid.getLayoutDirection()).isEqualTo(direction);
    }

    private static View child(final GridView<?> grid, final int position) {
        final View view = grid.sceneLayout().getViewForPosition(position);
        assertThat(view).as("item %s", position).isNotNull();
        return view;
    }

    private static void layout(final View view, final int width, final int height) {
        view.measure(exact(width), exact(height));
        view.layout(0, 0, width, height);
    }

    private static int exact(final int size) {
        return View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
    }

    private static final class RecordingRecycler extends AdapterViewManager {
        private int mCalls;

        @Override
        public View getView(
                final ViewGroup host, final int position, final int width, final int height) {
            mCalls++;
            final View card = super.getView(host, position, width, height);
            assertThat(card.getParent()).isNull();
            assertThat(card.getMeasuredWidth()).isEqualTo(SIZE / 2);
            assertThat(card.getMeasuredHeight()).isEqualTo(position == 0 ? FIXED : LTR_SIZE);
            return card;
        }
    }

    private static final class Cards extends BaseAdapter implements GridSpanSizeLookup {
        private final int mTarget;
        private int mBinds;
        private int mTargetBinds;
        private int mTargetAttaches;

        Cards(final int target) {
            mTarget = target;
        }

        @Override
        public int getSpanSize(final int position, final int lanes) {
            return position % 2 + 1;
        }

        @Override
        public int getCount() {
            return 64;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            if (position == mTarget) mTargetBinds++;
            return new Card(parent.getContext(), this, position);
        }
    }

    private static final class Card extends View {
        private final Cards mCards;
        private final int mPosition;

        Card(final Context context, final Cards cards, final int position) {
            super(context);
            mCards = cards;
            mPosition = position;
            if (position != cards.mTarget) setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setLayoutParams(new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            final int desired = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? RTL_SIZE : LTR_SIZE;
            final int size = mPosition == mCards.mTarget - 1 ? FIXED : desired;
            setMeasuredDimension(resolveSize(size, width), resolveSize(size, height));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (mPosition == mCards.mTarget) mCards.mTargetAttaches++;
        }
    }
}
