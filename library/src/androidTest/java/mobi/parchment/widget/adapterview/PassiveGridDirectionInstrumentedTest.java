// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PassiveGridDirectionInstrumentedTest {
    private static final int LTR = View.LAYOUT_DIRECTION_LTR;
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;
    private static final int LANE = 120;
    private static final int GAP = 4;
    private static final int SHORT = 96;
    private static final int FIXED = 108;
    private static final int LONG = 120;
    private static final int START = 7;
    private static final int END = 19;
    private static final int BUTTON = 32;
    private static final int BACK_TOP = 48;
    private static final int COUNT = 8;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;
    private ParallaxView mHost;
    private AbstractAdapterView<Items, Group> mFront;
    private AbstractAdapterView<Items, Group> mBack;
    private boolean mVertical;
    private boolean mSpans;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(activity -> mActivity = activity);
    }

    @Test
    @UiThreadTest
    public void firstPassiveRowInheritsRtlBeforeChoosingTheTallestMember() {
        mountPair(true, false, RTL, 1);
        assertPair(0, RTL);
    }

    @Test
    @UiThreadTest
    public void firstPassiveColumnInheritsRtlBeforeChoosingTheWidestMember() {
        mountPair(false, false, RTL, 1);
        assertPair(0, RTL);
    }

    @Test
    @UiThreadTest
    public void spanningRowEntersInRtlAndTheOriginalPairReturns() {
        checkEntry(true);
    }

    @Test
    @UiThreadTest
    public void spanningColumnEntersInRtlAndTheOriginalPairReturns() {
        checkEntry(false);
    }

    private void checkEntry(final boolean vertical) {
        // The first inherited item is in the next band. An initial failure cannot mask entry.
        mountPair(vertical, true, RTL, 3);
        assertPair(0, RTL);
        assertNull(mBack.sceneLayout().getViewForPosition(3));
        final int pitch = LONG + GAP;
        assertEquals(-pitch, mFront.scrollForInput(-pitch));
        assertPair(2, RTL);
        assertNull(mBack.sceneLayout().getViewForPosition(1));
        assertEquals(pitch, mFront.scrollForInput(pitch));
        assertPair(0, RTL);
    }

    @Test
    @UiThreadTest
    public void retainedRowChangesItsTallestMemberTwice() {
        checkFlip(true, false);
    }

    @Test
    @UiThreadTest
    public void retainedSpanningColumnChangesItsWidestMemberTwice() {
        checkFlip(false, true);
    }

    private void checkFlip(final boolean vertical, final boolean spans) {
        mountPair(vertical, spans, LTR, 1);
        assertPair(0, LTR);
        final Item fixed = item(mBack, 0);
        final Item inherited = item(mBack, 1);
        final int fixedMeasures = fixed.mMeasures;
        int measures = inherited.mMeasures;
        final int binds = mBack.getAdapter().mBinds;
        for (final int direction : new int[] {RTL, LTR}) {
            mHost.setLayoutDirection(direction);
            layout(mHost);
            assertPair(0, direction);
            assertSame(fixed, item(mBack, 0));
            assertSame(inherited, item(mBack, 1));
            assertEquals(binds, mBack.getAdapter().mBinds);
            assertEquals(fixedMeasures, fixed.mMeasures);
            assertEquals(++measures, inherited.mMeasures);
        }
    }

    @Test
    @UiThreadTest
    public void clippedSpanningSiblingRewrapsWhileDetachedAndEntersOnTheSameRow() {
        checkRetained(true, true);
    }

    @Test
    @UiThreadTest
    public void clippedCenteredSiblingRewrapsWhileDetachedAndEntersOnTheSameColumn() {
        checkRetained(false, false);
    }

    private void checkRetained(final boolean vertical, final boolean spans) {
        mVertical = vertical;
        mSpans = spans;
        mBack = plane(mActivity.content(), BACK_TOP, 1);
        mBack.setLayoutDirection(LTR);
        mBack.setSceneHost(null, true);
        mount(mBack);
        final LayoutManager<Group> layout = mBack.sceneLayout();
        // Seed only the known LTR maximum so the first lookup needs no second binding.
        layout.mPassive.sceneGeometry().observe(0, FIXED);
        final int start = -SHORT - (vertical ? 0 : (FIXED - SHORT) / 2);
        place(start);
        assertEquals(1, mBack.getChildCount());
        final Item fixed = item(mBack, 0);
        final Item clipped = (Item) layout.mPassive.drawnScene(0).getView(1);
        assertEquals(2, mBack.getAdapter().mBinds);
        assertNull(layout.getViewForPosition(1));
        assertNull(clipped.getParent());
        assertEquals(0, clipped.mAttaches);
        assertEquals(SHORT, extent(clipped));

        mBack.setLayoutDirection(RTL);
        layout(mBack);
        assertNull(clipped.getParent());
        assertEquals(0, clipped.mAttaches);
        assertEquals(LONG, extent(clipped));
        assertEquals(LONG, layout.mPassive.sceneGeometry().extent(0));
        place(start);
        assertSame(fixed, item(mBack, 0));
        assertSame(clipped, item(mBack, 1));
        assertEquals(1, clipped.mAttaches);
        assertBand(mBack, 0, RTL, start, null);
        final int measures = clipped.mMeasures;
        final int layouts = clipped.mLayouts;
        place(start + 1);
        assertBand(mBack, 0, RTL, start + 1, null);
        place(start);
        assertBand(mBack, 0, RTL, start, null);
        assertSame(clipped, item(mBack, 1));
        assertEquals(2, mBack.getAdapter().mBinds);
        assertEquals(1, clipped.mAttaches);
        assertEquals(measures, clipped.mMeasures);
        assertEquals(layouts, clipped.mLayouts);
    }

    private int extent(final Item item) {
        return mVertical ? item.getMeasuredHeight() : item.getMeasuredWidth();
    }

    private void place(final int start) {
        mBack.placeScene(0, start, true, false, FIXED / 2);
    }

    private void mountPair(
            final boolean vertical,
            final boolean spans,
            final int direction,
            final int inheritFrom) {
        mVertical = vertical;
        mSpans = spans;
        mHost = new ParallaxView(mActivity);
        mHost.setLayoutDirection(direction);
        mHost.setOptions(
                new ParallaxOptions.Builder().alignment(ParallaxOptions.Alignment.START).build());
        mBack = plane(mHost, BACK_TOP, inheritFrom);
        // Keep the foreground explicit so its measurements cannot hide a passive regression.
        mFront = plane(mHost, 0, COUNT);
        mHost.addView(mBack);
        mHost.addView(mFront);
        mount(mHost);
        assertEquals(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                mBack.getImportantForAccessibility());
    }

    private GridView<Items> plane(final ViewGroup parent, final int top, final int inheritFrom) {
        final int resource =
                mVertical
                        ? R.layout.instrumented_adaptive_grid_vertical
                        : R.layout.instrumented_adaptive_grid_horizontal;
        final View root = mActivity.getLayoutInflater().inflate(resource, parent, false);
        final GridView<Items> grid = root.findViewById(R.id.parchment_view);
        grid.setPadding(0, 0, 0, 0);
        grid.setFixedLaneCount(mSpans ? 3 : 2);
        if (mSpans) grid.setSpanSizeLookup((position, count) -> 1 + position % 2);
        grid.setAdapter(new Items(mVertical, top, inheritFrom));
        return grid;
    }

    private void mount(final View view) {
        final int breadth = (mSpans ? 3 : 2) * (LANE + GAP) - GAP;
        mActivity.content().addView(view, mVertical ? breadth : FIXED, mVertical ? FIXED : breadth);
        layout(view);
        assertTrue(mBack.isAttachedToWindow());
        assertEquals(mVertical, mBack.sceneLayout().isVerticalScroll());
    }

    private static void layout(final View view) {
        final ViewGroup.LayoutParams params = view.getLayoutParams();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, params.width, params.height);
    }

    private void assertPair(final int first, final int direction) {
        assertEquals(mHost.getLayoutDirection(), mFront.getLayoutDirection());
        assertEquals(mHost.getLayoutDirection(), mBack.getLayoutDirection());
        final Bitmap image =
                Bitmap.createBitmap(mHost.getWidth(), mHost.getHeight(), Bitmap.Config.ARGB_8888);
        mHost.draw(new Canvas(image));
        assertBand(mFront, first, RTL, 0, image);
        assertBand(mBack, first, direction, 0, image);
    }

    private static Item item(final AbstractAdapterView<Items, Group> plane, final int position) {
        final Item item = (Item) plane.sceneLayout().getViewForPosition(position);
        assertNotNull("Missing item " + position, item);
        assertSame(plane, item.getParent());
        assertTrue(item.isAttachedToWindow());
        assertEquals(position, plane.getPositionForView(item.getChildAt(0)));
        return item;
    }

    private void assertBand(
            final AbstractAdapterView<Items, Group> plane,
            final int first,
            final int direction,
            final int start,
            final Bitmap image) {
        final int band = direction == RTL ? LONG : FIXED;
        assertEquals(2, plane.getChildCount());
        for (int index = 0; index < 2; index++) {
            final int position = first + index;
            final String label = (plane == mBack ? "Background " : "Foreground ") + position;
            final Item item = item(plane, position);
            final int resolved = index == 0 ? LTR : direction;
            final int size = index == 0 ? FIXED : direction == RTL ? LONG : SHORT;
            final int breadth = mSpans && index == 1 ? 2 * LANE + GAP : LANE;
            final int lane = index * (LANE + GAP);
            final int edge = mVertical ? start : start + (band - size) / 2;
            final int left = mVertical ? lane : edge;
            final int top = mVertical ? edge : lane;
            final int width = mVertical ? breadth : size;
            final int inset = plane == mBack ? BACK_TOP : 0;
            final int x = resolved == RTL ? width - START - BUTTON : START;
            assertSame(label, item, plane.getChildAt(index));
            assertEquals(label + " measure", resolved, item.mMeasuredDirection);
            assertEquals(label + " layout", resolved, item.mPlacedDirection);
            assertEquals(label, size, extent(item));
            assertEquals(label, width, item.getWidth());
            assertEquals(label, mVertical ? size : breadth, item.getHeight());
            assertEquals(label, left, item.getLeft());
            assertEquals(label, top, item.getTop());
            assertEquals(label, resolved == RTL ? END : START, item.getPaddingLeft());
            assertEquals(label, resolved, item.getChildAt(0).getLayoutDirection());
            assertEquals(label, LTR, item.getChildAt(1).getLayoutDirection());
            assertEquals(label, x, item.getChildAt(0).getLeft());
            assertEquals(label, inset, item.getChildAt(0).getTop());
            assertEquals(
                    label, resolved == RTL ? x - BUTTON : x + BUTTON, item.getChildAt(1).getLeft());
            if (image != null) {
                final int pixel = image.getPixel(left + x + BUTTON / 2, top + inset + BUTTON / 2);
                assertEquals(label, color(inset, position), pixel);
            }
        }
        assertEquals(band, plane.sceneLayout().mPassive.sceneGeometry().extent(first / 2));
    }

    private static int color(final int top, final int position) {
        return (top == BACK_TOP ? Color.BLUE : Color.RED) | (position << 8);
    }

    private static final class Items extends BaseAdapter {
        private final boolean mVertical;
        private final int mTop;
        private final int mInheritFrom;
        private int mBinds;

        Items(final boolean vertical, final int top, final int inheritFrom) {
            mVertical = vertical;
            mTop = top;
            mInheritFrom = inheritFrom;
        }

        @Override
        public int getCount() {
            return COUNT;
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
            final Item item =
                    recycled == null
                            ? new Item(parent.getContext(), mVertical, mTop)
                            : (Item) recycled;
            final boolean fixed = position % 2 == 0;
            final int extent = fixed ? FIXED : ViewGroup.LayoutParams.WRAP_CONTENT;
            final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
            item.setLayoutDirection(
                    fixed ? LTR : position < mInheritFrom ? RTL : View.LAYOUT_DIRECTION_INHERIT);
            item.getChildAt(0).setBackgroundColor(color(mTop, position));
            item.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mVertical ? fill : extent, mVertical ? extent : fill));
            return item;
        }
    }

    private static final class Item extends LinearLayout {
        private final boolean mVertical;
        private int mAttaches;
        private int mMeasures;
        private int mLayouts;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mPlacedDirection = LAYOUT_DIRECTION_INHERIT;

        Item(final Context context, final boolean vertical, final int top) {
            super(context);
            mVertical = vertical;
            setOrientation(HORIZONTAL);
            setBaselineAligned(false);
            setPaddingRelative(START, top, END, 0);
            final Button first = new Button(context);
            first.setBackgroundTintList(null);
            addView(first, BUTTON, BUTTON);
            final Button explicit = new Button(context);
            explicit.setLayoutDirection(LTR);
            addView(explicit, BUTTON, BUTTON);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttaches++;
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            final int desired = mMeasuredDirection == RTL ? LONG : SHORT;
            final int extent = resolveSize(desired, mVertical ? height : width);
            final int exact = MeasureSpec.makeMeasureSpec(extent, MeasureSpec.EXACTLY);
            super.onMeasure(mVertical ? width : exact, mVertical ? exact : height);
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
            super.onLayout(changed, left, top, right, bottom);
        }
    }
}
