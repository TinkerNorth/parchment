// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Arrays;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PassiveGridAdmissionInstrumentedTest {
    private static final int LTR = View.LAYOUT_DIRECTION_LTR;
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;
    private static final int LANE = 120;
    private static final int GAP = 4;
    private static final int HEIGHT = 3 * LANE + 2 * GAP;
    private static final int WIDTH = 108;
    private static final int SHORT = 96;
    private static final int LONG = 120;
    private static final int START = WIDTH - (LONG - SHORT) / 2;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;
    private AbstractAdapterView<Items, Group> mPlane;
    private LayoutManager<Group> mLayout;
    private Item[] mBindings;
    private final ArrayList<Integer> mAdds = new ArrayList<>();

    private enum Change {
        NONE,
        SHRINK,
        GROW
    }

    private Change mChange;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(activity -> mActivity = activity);
    }

    @Test
    @UiThreadTest
    public void shrinkingMiddleMemberAdmitsTheFirstBeforeTheMarkerAndBeforeLayout() {
        mount(Change.SHRINK);
        place(START, 0f);

        // Initially both short siblings start at x = 108. Only member 1 can enter.
        // Its attachment changes the maximum, exposing both siblings at x = 96.
        assertEquals(Arrays.asList(1, 0, 2), mAdds);
        assertEquals(SHORT, mBindings[0].mWidthAtAttach);
        assertEquals(LONG, mBindings[1].mWidthAtAttach);
        assertEquals(1, mBindings[1].mAttachedMeasures);
        assertEquals(SHORT, mLayout.mPassive.sceneGeometry().extent(0));
        assertOrder(0, 1, 2);
        for (final Item item : mBindings) {
            assertEquals(1, item.mLayouts);
            assertEquals(START, item.getLeft());
            assertEquals(SHORT, item.getWidth());
        }
    }

    @Test
    @UiThreadTest
    public void aShrinkingColumnExposesTheNextColumnInTheSameFrame() {
        mount(Change.SHRINK, 6);
        mLayout.mPassive.sceneGeometry().observe(1, SHORT);
        mPlane.placeScene(0, 0, false, false, WIDTH / 2);
        assertEquals(SHORT, mLayout.mPassive.sceneGeometry().extent(0));
        assertEquals(6, mPlane.getChildCount());
        for (int index = 0; index < mBindings.length; index++) {
            final Item item = mBindings[index];
            assertSame(item, mPlane.getChildAt(index));
            assertEquals(1, item.mAttaches);
            assertEquals(1, item.mLayouts);
            assertEquals(index < 3 ? 0 : SHORT + GAP, item.getLeft());
        }
    }

    @Test
    @UiThreadTest
    public void explicitMiddleCardCanChooseToInheritRtlWhenAdded() {
        mount(Change.GROW);
        place(0, 0f);
        assertEquals(SHORT, mBindings[1].mWidthAtAttach);
        assertEquals(1, mBindings[1].mAttachedMeasures);
        assertEquals(LONG, mLayout.mPassive.sceneGeometry().extent(0));
        assertOrder(0, 1, 2);
        assertEquals(LONG, mBindings[1].getWidth());
        assertEquals(0, mBindings[1].getLeft());
        assertEquals((LONG - SHORT) / 2, mBindings[0].getLeft());
        assertEquals((LONG - SHORT) / 2, mBindings[2].getLeft());
    }

    @Test
    @UiThreadTest
    public void fractionalEntryInsertsTheFirstMemberAheadOfTwoRetainedSiblings() {
        mount(Change.NONE);
        place(START, 0f);
        final Item first = mBindings[0];
        assertEquals(Arrays.asList(1, 2), mAdds);
        assertClipped(first);
        assertEquals(0, first.mAttaches);

        place(START, -0.4f);
        assertEquals(Arrays.asList(1, 2, 0), mAdds);
        assertOrder(0, 1, 2);
        assertEquals(WIDTH, first.getLeft());
        assertEquals(1, first.mAttachedMeasures);
        final int measures = first.mMeasures;
        final int layouts = first.mLayouts;
        for (int shift = 1; shift >= 0; shift--) {
            place(START - shift, -0.4f);
            assertOrder(0, 1, 2);
            assertEquals(WIDTH - shift, first.getLeft());
            assertEquals(measures, first.mMeasures);
            assertEquals(layouts, first.mLayouts);
        }
        place(START, 0f);
        assertClipped(first);
        assertEquals(1, first.mAttaches);
        assertEquals(Arrays.asList(1, 2, 0), mAdds);
    }

    private void assertClipped(final Item first) {
        assertOrder(1, 2);
        assertSame(first, mLayout.mPassive.drawnScene(0).getView(0));
        assertNull(mLayout.getViewForPosition(0));
        assertNull(first.getParent());
        assertFalse(first.isAttachedToWindow());
        assertEquals(WIDTH, first.getLeft());
        assertEquals(SHORT, first.getMeasuredWidth());
        assertEquals(LONG, mLayout.mPassive.sceneGeometry().extent(0));
    }

    private void assertOrder(final int... positions) {
        assertEquals(positions.length, mPlane.getChildCount());
        assertEquals(positions.length, mLayout.getAdapterViewManager().viewportCount());
        for (int index = 0; index < positions.length; index++) {
            final int position = positions[index];
            final Item item = mBindings[position];
            assertSame(item, mPlane.getChildAt(index));
            assertSame(item, mLayout.getViewForPosition(position));
            assertEquals(position, mPlane.getPositionForView(item));
            assertTrue(item.isAttachedToWindow());
            assertEquals(1, item.mAttaches);
            final int direction =
                    position == 0 || (position == 1 && mChange != Change.SHRINK) ? RTL : LTR;
            assertEquals(direction, item.mMeasuredDirection);
            assertEquals(direction, item.mFirstAttachedDirection);
            assertEquals(position * (LANE + GAP), item.getTop());
            assertEquals(LANE, item.getHeight());
        }
    }

    private void mount(final Change change) {
        mount(change, 3);
    }

    private void mount(final Change change, final int count) {
        mBindings = new Item[count];
        mChange = change;
        final int resource = R.layout.instrumented_adaptive_grid_horizontal;
        final View root =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        final GridView<Items> grid = root.findViewById(R.id.parchment_view);
        grid.setFixedLaneCount(3);
        grid.setPadding(0, 0, 0, 0);
        mPlane = grid;
        mPlane.setLayoutDirection(RTL);
        mPlane.setSceneHost(null, true);
        final Items items = new Items();
        mPlane.setAdapter(items);
        mPlane.setOnHierarchyChangeListener(items);
        mActivity.content().addView(mPlane, WIDTH, HEIGHT);
        mPlane.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        mPlane.layout(0, 0, WIDTH, HEIGHT);
        assertTrue(mPlane.isAttachedToWindow());
        mLayout = mPlane.sceneLayout();
        // Seed the detached maximum to isolate admission of exactly one group.
        mLayout.mPassive.sceneGeometry().observe(0, change == Change.GROW ? SHORT : LONG);
    }

    private void place(final int start, final float residual) {
        mPlane.placeScene(0, start, true, false, WIDTH / 2, residual);
    }

    private final class Items extends BaseAdapter implements ViewGroup.OnHierarchyChangeListener {
        @Override
        public int getCount() {
            return mBindings.length;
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
            assertNull("Rebound member " + position, mBindings[position]);
            mBindings[position] = new Item(position);
            return mBindings[position];
        }

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            mAdds.add(((Item) child).mPosition);
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {}
    }

    private final class Item extends View {
        private final int mPosition;
        private int mWidthAtAttach;
        private int mAttaches;
        private int mMeasures;
        private int mAttachedMeasures;
        private int mLayouts;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mFirstAttachedDirection = LAYOUT_DIRECTION_INHERIT;

        Item(final int position) {
            super(mActivity);
            mPosition = position;
            if (position == 2 || (position == 1 && mChange == Change.GROW)) setLayoutDirection(LTR);
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttaches++;
            mWidthAtAttach = getMeasuredWidth();
            if (mPosition == 1) {
                if (mChange == Change.SHRINK) setLayoutDirection(LTR);
                if (mChange == Change.GROW) setLayoutDirection(LAYOUT_DIRECTION_INHERIT);
            }
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            if (isAttachedToWindow()) mAttachedMeasures++;
            mMeasuredDirection = getLayoutDirection();
            final boolean wide =
                    (mPosition == 1 && mMeasuredDirection == RTL)
                            || (mPosition == 2 && mChange == Change.NONE);
            setMeasuredDimension(
                    resolveSize(wide ? LONG : SHORT, width), MeasureSpec.getSize(height));
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
            if (isAttachedToWindow() && mFirstAttachedDirection == LAYOUT_DIRECTION_INHERIT) {
                mFirstAttachedDirection = getLayoutDirection();
            }
        }
    }
}
