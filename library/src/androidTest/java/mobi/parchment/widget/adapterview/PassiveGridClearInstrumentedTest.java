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
import android.widget.Adapter;
import android.widget.BaseAdapter;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PassiveGridClearInstrumentedTest {
    private static final int LTR = View.LAYOUT_DIRECTION_LTR;
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;
    private static final int LANES = 3;
    private static final int LANE = 120;
    private static final int GAP = 4;
    private static final int WIDTH = LANES * LANE + (LANES - 1) * GAP;
    private static final int FIXED = 108;
    private static final int SHORT = 96;
    private static final int TALL = 120;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;
    private AbstractAdapterView<Items, Group> mPlane;
    private LayoutManager<Group> mLayout;
    private AdapterViewManager mViews;
    private final ArrayList<Item> mBindings = new ArrayList<>();
    private Phase mPhase;
    private int mBindsAtClear;
    private boolean mFlipDirection;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(activity -> mActivity = activity);
    }

    @Test
    @UiThreadTest
    public void directionChangeWhileRemeasuringAClippedSiblingDiscardsTheRetainedGroup() {
        mount();
        layout(LTR);
        mLayout.mPassive.sceneGeometry().observe(0, FIXED);
        mPlane.placeScene(0, -SHORT, true, false, FIXED / 2);
        assertEquals(LANES, mBindings.size());
        assertEquals(2, mPlane.getChildCount());
        assertNull(mBindings.get(1).getParent());
        mPhase = Phase.PROBE;
        mFlipDirection = true;
        mPlane.setLayoutDirection(RTL);
        measure();
        assertEquals(LTR, mPlane.getLayoutDirection());
        assertEmpty();
        layout(LTR);
        assertEquals(FIXED, mLayout.mPassive.sceneGeometry().extent(0));
        assertRetry(LTR);
    }

    @Test
    @UiThreadTest
    public void directionChangeDuringLookupDiscardsTheOldMaximum() {
        checkDirectionChange(Phase.PROBE);
    }

    @Test
    @UiThreadTest
    public void directionChangeDuringAdditionReleasesThePartialRow() {
        checkDirectionChange(Phase.ADD);
    }

    private void checkDirectionChange(final Phase phase) {
        mount();
        mPhase = phase;
        mFlipDirection = true;
        if (phase == Phase.PROBE) {
            assertEquals(-1L, mLayout.mPassive.sceneGeometry().extent(0));
            assertEquals(2, mBindings.size());
        } else {
            mLayout.mPassive.sceneGeometry().observe(0, TALL);
            place();
            assertEquals(LANES, mBindings.size());
        }
        assertEquals(LTR, mPlane.getLayoutDirection());
        assertEmpty();
        layout(LTR);
        assertEquals(FIXED, mLayout.mPassive.sceneGeometry().extent(0));
        assertRetry(LTR);
        mPlane.clearScene();
        assertEmpty();
    }

    @Test
    @UiThreadTest
    public void clearDuringSecondLookupBindStopsBeforeTheThirdMember() {
        checkClear(Phase.BIND, true);
    }

    @Test
    @UiThreadTest
    public void clearDuringSecondLookupMeasureDiscardsThePartialMaximum() {
        checkClear(Phase.PROBE, true);
    }

    @Test
    @UiThreadTest
    public void clearDuringSecondVisibleBindStopsBeforeTheThirdMember() {
        checkClear(Phase.BIND, false);
    }

    @Test
    @UiThreadTest
    public void clearDuringSecondVisibleProbeStopsBeforeTheThirdMember() {
        checkClear(Phase.PROBE, false);
    }

    @Test
    @UiThreadTest
    public void clearDuringSecondAdditionRetiresTheGroupBeforeLayout() {
        checkClear(Phase.ADD, false);
    }

    @Test
    @UiThreadTest
    public void clearDuringSecondAttachedMeasureRetiresTheGroupBeforeLayout() {
        checkClear(Phase.ATTACHED, false);
    }

    private void checkClear(final Phase phase, final boolean lookup) {
        mount();
        mPhase = phase;
        final int generation = mLayout.bindingGeneration();
        final int clears = mLayout.passiveClearCount();
        if (lookup) {
            assertEquals(-1L, mLayout.mPassive.sceneGeometry().extent(0));
        } else {
            // Skip the detached lookup so the clear lands in the visible group factory.
            mLayout.mPassive.sceneGeometry().observe(0, TALL);
            place();
        }
        final boolean entering = phase == Phase.ADD || phase == Phase.ATTACHED;
        assertEquals("Bindings at " + phase, entering ? LANES : 2, mBindsAtClear);
        assertEquals("Bound another member after clear", mBindsAtClear, mBindings.size());
        assertEquals(generation, mLayout.bindingGeneration());
        assertTrue(mLayout.passiveClearCount() > clears);
        for (int index = 0; index < mBindsAtClear; index++) {
            final Item item = mBindings.get(index);
            assertEquals(index, item.mPosition);
            assertEquals(entering && index < 2 ? 1 : 0, item.mAttaches);
            assertEquals(0, item.mLayouts);
        }
        final Item middle = mBindings.get(1);
        assertEquals(phase == Phase.BIND ? 0 : 1, middle.mProbes);
        assertEquals(phase == Phase.ATTACHED ? 1 : 0, middle.mAttachedMeasures);
        assertEmpty();

        // A same-direction retry must probe all three again. A flip changes the tallest member.
        final int direction = lookup ? RTL : LTR;
        if (!lookup) layout(direction);
        final int extent = direction == RTL ? TALL : FIXED;
        assertEquals(extent, mLayout.mPassive.sceneGeometry().extent(0));
        assertEquals(mBindsAtClear + LANES, mBindings.size());
        for (int index = mBindsAtClear; index < mBindings.size(); index++) {
            assertEquals(0, mBindings.get(index).mAttaches);
            assertEquals(0, mBindings.get(index).mLayouts);
        }
        assertEmpty();
        assertRetry(direction);
        assertEquals(extent, mLayout.mPassive.sceneGeometry().extent(0));
        mPlane.clearScene();
        assertEmpty();
    }

    private void assertRetry(final int direction) {
        final int first = mBindings.size();
        place();
        assertEquals(first + LANES, mBindings.size());
        assertEquals(LANES, mPlane.getChildCount());
        assertEquals(LANES, mViews.viewportCount());
        for (int index = 0; index < LANES; index++) {
            final Item item = mBindings.get(first + index);
            final int resolved = index == 1 ? direction : LTR;
            assertEquals(index, item.mPosition);
            assertSame(item, mPlane.getChildAt(index));
            assertSame(item, mLayout.getViewForPosition(index));
            assertTrue(item.isAttachedToWindow());
            assertEquals(0, item.mUnbinds);
            assertEquals(0, item.mReleases);
            assertEquals(1, item.mAttaches);
            assertEquals(1, item.mLayouts);
            assertEquals(resolved, item.mMeasuredDirection);
            assertEquals(resolved, item.mPlacedDirection);
            assertEquals(index * (LANE + GAP), item.getLeft());
            assertEquals(0, item.getTop());
            assertEquals(LANE, item.getWidth());
            final int inherited = direction == RTL ? TALL : SHORT;
            assertEquals(index == 1 ? inherited : FIXED, item.getHeight());
        }
    }

    private void assertEmpty() {
        assertEquals(0, mPlane.getChildCount());
        assertEquals(0, mViews.viewportCount());
        assertNull(mLayout.mPassive.drawnScene(0));
        for (final Item item : mBindings) {
            assertNull(item.getParent());
            assertFalse(item.isAttachedToWindow());
            assertFalse(mViews.isAttached(item));
            assertFalse(mViews.isInViewport(item));
            assertEquals(item.mAttaches, item.mDetaches);
            assertEquals(1, item.mUnbinds);
            assertEquals(1, item.mReleases);
        }
    }

    private void mount() {
        final int resource = R.layout.instrumented_adaptive_grid_vertical;
        final View root =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        final GridView<Items> grid = root.findViewById(R.id.parchment_view);
        grid.setPadding(0, 0, 0, 0);
        grid.setFixedLaneCount(LANES);
        mPlane = grid;
        mPlane.setSceneHost(null, true);
        final Items items = new Items();
        mPlane.setAdapter(items);
        mPlane.setOnHierarchyChangeListener(items);
        mActivity.content().addView(mPlane, WIDTH, FIXED);
        layout(RTL);
        mLayout = mPlane.sceneLayout();
        mViews = mLayout.getAdapterViewManager();
        assertTrue(mPlane.isAttachedToWindow());
        assertTrue(mBindings.isEmpty());
    }

    private void layout(final int direction) {
        mPlane.setLayoutDirection(direction);
        measure();
        mPlane.layout(0, 0, WIDTH, FIXED);
        assertEquals(direction, mPlane.getLayoutDirection());
    }

    private void measure() {
        mPlane.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(FIXED, View.MeasureSpec.EXACTLY));
    }

    private void place() {
        mPlane.placeScene(0, 0, true, false, FIXED / 2);
    }

    private enum Phase {
        BIND,
        PROBE,
        ADD,
        ATTACHED
    }

    private final class Items extends BaseAdapter implements ViewGroup.OnHierarchyChangeListener {
        @Override
        public int getCount() {
            return LANES;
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
        public int getItemViewType(final int position) {
            // Each retired binding must unbind and release immediately, including probes.
            return Adapter.IGNORE_ITEM_VIEW_TYPE;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Item item = new Item(position);
            mBindings.add(item);
            item.clearOnce(Phase.BIND);
            return item;
        }

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            ((Item) child).clearOnce(Phase.ADD);
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {}
    }

    private final class Item extends View implements RowLifecycle {
        private final int mPosition;
        private int mProbes;
        private int mAttachedMeasures;
        private int mAttaches;
        private int mDetaches;
        private int mLayouts;
        private int mUnbinds;
        private int mReleases;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mPlacedDirection = LAYOUT_DIRECTION_INHERIT;

        Item(final int position) {
            super(mActivity);
            mPosition = position;
            if (position != 1) setLayoutDirection(LTR);
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            position == 1 ? ViewGroup.LayoutParams.WRAP_CONTENT : FIXED));
        }

        void clearOnce(final Phase phase) {
            if (mPosition != 1 || phase != mPhase || mBindsAtClear != 0) return;
            mBindsAtClear = mBindings.size();
            if (mFlipDirection) mPlane.setLayoutDirection(LTR);
            else mPlane.clearScene();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttaches++;
            // Force a fresh measurement even when the detached RTL result was reusable.
            if (mPosition == 1 && mPhase == Phase.ATTACHED && mBindsAtClear == 0) {
                setLayoutDirection(LTR);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            mDetaches++;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasuredDirection = getLayoutDirection();
            final int desired = mMeasuredDirection == RTL ? TALL : SHORT;
            setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(desired, height));
            if (isAttachedToWindow()) {
                mAttachedMeasures++;
                clearOnce(Phase.ATTACHED);
            } else {
                mProbes++;
                clearOnce(Phase.PROBE);
            }
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
            mPlacedDirection = getLayoutDirection();
        }

        @Override
        public void onRowUnbound() {
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }
}
