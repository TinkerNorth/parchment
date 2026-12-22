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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PassiveListDirectionInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int LTR = View.LAYOUT_DIRECTION_LTR;
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;
    private static final int INHERIT = View.LAYOUT_DIRECTION_INHERIT;
    private static final int WIDTH = 240;
    private static final int LTR_HEIGHT = 96;
    private static final int RTL_HEIGHT = 120;
    private static final int START = 7;
    private static final int END = 19;
    private static final int BUTTON = 32;
    private static final int FRONT_TOP = 0;
    private static final int BACK_TOP = 48;
    private static final int COUNT = 8;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;
    private ParallaxView mHost;
    private AbstractAdapterView<BaseAdapter, ?> mFront;
    private AbstractAdapterView<BaseAdapter, ?> mBack;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @Test
    @UiThreadTest
    public void passiveRowInheritsRtlBeforeItsFirstMeasureAndLayout() {
        mount(RTL, RTL, INHERIT, INHERIT);
        assertPair(0, RTL, RTL);
    }

    @Test
    @UiThreadTest
    public void newlyVisiblePassiveRowInheritsRtlAndThePreviousSceneReturns() {
        // Pin the foreground and the initial background so only the entering row inherits.
        mount(RTL, RTL, RTL, INHERIT);
        assertPair(0, RTL, RTL);
        assertNull(mBack.sceneLayout().getViewForPosition(1));
        assertEquals(-RTL_HEIGHT, mFront.scrollForInput(-RTL_HEIGHT));
        assertPair(1, RTL, RTL);
        assertEquals(RTL_HEIGHT, mFront.scrollForInput(RTL_HEIGHT));
        assertPair(0, RTL, RTL);
    }

    @Test
    @UiThreadTest
    public void bothPlanesRewrapInheritedRowsWhenTheHostChangesDirection() {
        mount(LTR, INHERIT, INHERIT, INHERIT);
        assertPair(0, LTR, LTR);
        mHost.setLayoutDirection(RTL);
        layout();
        assertPair(0, RTL, RTL);
        mHost.setLayoutDirection(LTR);
        layout();
        assertPair(0, LTR, LTR);
    }

    @Test
    @UiThreadTest
    public void explicitLtrBackgroundKeepsItsShorterHeightInsideRtl() {
        mount(RTL, RTL, LTR, LTR);
        assertPair(0, RTL, LTR);
    }

    @Test
    @UiThreadTest
    public void explicitRtlBackgroundKeepsItsTallerHeightInsideLtr() {
        mount(LTR, LTR, RTL, RTL);
        assertPair(0, LTR, RTL);
    }

    private void mount(
            final int direction, final int front, final int firstBack, final int remainingBack) {
        mHost = new ParallaxView(mActivity);
        mHost.setLayoutDirection(direction);
        // The first row starts at zero even when reduced motion isolates the background.
        mHost.setOptions(
                new ParallaxOptions.Builder().alignment(ParallaxOptions.Alignment.START).build());
        mBack = plane(new Rows(BACK_TOP, firstBack, remainingBack));
        mFront = plane(new Rows(FRONT_TOP, front, front));
        mHost.addView(mBack);
        mHost.addView(mFront);
        mActivity.content().addView(mHost, WIDTH, RTL_HEIGHT);
        layout();
        assertEquals(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                mBack.getImportantForAccessibility());
    }

    private AbstractAdapterView<BaseAdapter, ?> plane(final Rows rows) {
        final LayoutInflater inflater = LayoutInflater.from(mActivity);
        final View root = inflater.inflate(R.layout.instrumented_surface_list, mHost, false);
        final AbstractAdapterView<BaseAdapter, ?> plane = root.findViewById(R.id.parchment_view);
        plane.setAdapter(rows);
        return plane;
    }

    private void layout() {
        final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(RTL_HEIGHT, View.MeasureSpec.EXACTLY);
        mHost.measure(width, height);
        mHost.layout(0, 0, WIDTH, RTL_HEIGHT);
    }

    private void assertPair(final int position, final int front, final int back) {
        assertEquals(mHost.getLayoutDirection(), mFront.getLayoutDirection());
        assertEquals(mHost.getLayoutDirection(), mBack.getLayoutDirection());
        assertRow(mBack, position, back, BACK_TOP);
        assertRow(mFront, position, front, FRONT_TOP);
        final Bitmap image = Bitmap.createBitmap(WIDTH, RTL_HEIGHT, Bitmap.Config.ARGB_8888);
        mHost.draw(new Canvas(image));
        final int blue = image.getPixel(firstLeft(back) + BUTTON / 2, BACK_TOP + BUTTON / 2);
        final int red = image.getPixel(firstLeft(front) + BUTTON / 2, FRONT_TOP + BUTTON / 2);
        assertEquals(Color.BLUE, blue);
        assertEquals(Color.RED, red);
    }

    private static int firstLeft(final int direction) {
        return direction == RTL ? WIDTH - START - BUTTON : START;
    }

    private static void assertRow(
            final AbstractAdapterView<BaseAdapter, ?> plane,
            final int position,
            final int direction,
            final int top) {
        final String label = (top == BACK_TOP ? "Background " : "Foreground ") + position;
        final Row row = (Row) plane.sceneLayout().getViewForPosition(position);
        assertNotNull(label, row);
        assertTrue(label, row.isAttachedToWindow());
        assertSame(label, plane, row.getParent());
        assertEquals(label + " during measure", direction, row.mMeasuredDirection);
        assertEquals(label + " during layout", direction, row.mPlacedDirection);
        assertEquals(label, direction, row.getLayoutDirection());
        final int height = direction == RTL ? RTL_HEIGHT : LTR_HEIGHT;
        assertEquals(label, height, row.getMeasuredHeight());
        assertEquals(label, 0, row.getTop());
        assertEquals(label, height, row.getBottom());
        assertEquals(label, WIDTH, row.getWidth());
        assertEquals(label, direction == RTL ? END : START, row.getPaddingLeft());
        final View first = row.getChildAt(0);
        final View second = row.getChildAt(1);
        final int left = firstLeft(direction);
        assertEquals(label, position, plane.getPositionForView(first));
        assertEquals(label, direction, first.getLayoutDirection());
        assertEquals(label, direction, second.getLayoutDirection());
        assertEquals(label, top, first.getTop());
        assertEquals(label, left, first.getLeft());
        assertEquals(label, direction == RTL ? left - BUTTON : left + BUTTON, second.getLeft());
    }

    private static final class Rows extends BaseAdapter {
        private final int mTop;
        private final int mFirstDirection;
        private final int mRemainingDirection;

        Rows(final int top, final int first, final int remaining) {
            mTop = top;
            mFirstDirection = first;
            mRemainingDirection = remaining;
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
            final Row row = recycled == null ? new Row(parent.getContext(), mTop) : (Row) recycled;
            row.setLayoutDirection(position == 0 ? mFirstDirection : mRemainingDirection);
            return row;
        }
    }

    private static final class Row extends LinearLayout {
        private int mMeasuredDirection = INHERIT;
        private int mPlacedDirection = INHERIT;

        Row(final Context context, final int top) {
            super(context);
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            setOrientation(HORIZONTAL);
            setBaselineAligned(false);
            setPaddingRelative(START, top, END, 0);
            final Button first = new Button(context);
            first.setBackgroundTintList(null);
            first.setBackgroundColor(top == BACK_TOP ? Color.BLUE : Color.RED);
            addView(first, BUTTON, BUTTON);
            addView(new Button(context), BUTTON, BUTTON);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasuredDirection = getLayoutDirection();
            final int desired = mMeasuredDirection == RTL ? RTL_HEIGHT : LTR_HEIGHT;
            final int extent = resolveSize(desired, height);
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(extent, MeasureSpec.EXACTLY));
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mPlacedDirection = getLayoutDirection();
            super.onLayout(changed, left, top, right, bottom);
        }
    }
}
