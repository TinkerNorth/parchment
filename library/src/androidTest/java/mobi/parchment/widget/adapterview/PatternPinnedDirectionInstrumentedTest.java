// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternPinnedDirectionInstrumentedTest
        implements ActivityAction<HarnessActivity> {
    private static final int WIDTH = 244;
    private static final int HEIGHT = 240;
    private static final int HEADER = 48;
    private static final int START = 7;
    private static final int END = 19;
    private static final int BUTTON = 32;
    private static final int SECTION_SIZE = 10_001;
    private static final int TARGET = SECTION_SIZE + 6_001;
    private static final int STEP = 16;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private final Cards mSecond = new Cards();
    private GridPatternView<SectionAdapter> mGrid;

    @Before
    public void inflateGrid() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        final int resource = R.layout.instrumented_chapter_pattern_vertical;
        final View root = activity.getLayoutInflater().inflate(resource, activity.content(), false);
        mGrid = root.findViewById(R.id.parchment_view);
        mGrid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        activity.content().addView(mGrid, WIDTH, HEIGHT);
    }

    @Test
    @UiThreadTest
    public void distantJumpMeasuresTheSecondHeadingInRtlWithoutDrawingItsCell() {
        final Heading heading = jumpIntoSecondSection();
        assertPinned(heading, View.LAYOUT_DIRECTION_RTL, HEADER);
        assertEquals(1, heading.mMeasures);
    }

    @Test
    @UiThreadTest
    public void pinnedHeadingRemeasuresOncePerDirectionChangeAndNeverOnScroll() {
        final Heading heading = jumpIntoSecondSection();
        final int measures = heading.mMeasures;
        mGrid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layout();
        assertPinned(heading, View.LAYOUT_DIRECTION_LTR, HEADER);
        assertEquals(measures + 1, heading.mMeasures);

        mGrid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout();
        assertPinned(heading, View.LAYOUT_DIRECTION_RTL, HEADER);
        assertEquals(measures + 2, heading.mMeasures);

        assertEquals(STEP, mGrid.scrollByPixels(STEP));
        assertPinned(heading, View.LAYOUT_DIRECTION_RTL, HEADER - STEP);
        assertEquals(-STEP, mGrid.scrollByPixels(-STEP));
        assertPinned(heading, View.LAYOUT_DIRECTION_RTL, HEADER);
        assertEquals(measures + 2, heading.mMeasures);
    }

    @Test
    @UiThreadTest
    public void replacingTheAdapterWhenClearingSelectionNeverLaysOutTheOldHeading() {
        final SectionAdapter replacement = new SectionAdapter(4, false);
        replacement.insertSection(0, new Cards());
        final ReplacingHeading heading = new ReplacingHeading(mGrid, replacement);
        mSecond.mCustomHeading = heading;
        jump();
        assertSame(replacement, mGrid.getAdapter());
        assertEquals(0, heading.getHeight());
        assertFalse(heading.isAttachedToWindow());
        mGrid.requestLayout();
        layout();
        assertTrue(mGrid.getChildCount() > 0);
    }

    private Heading jumpIntoSecondSection() {
        jump();
        final Heading heading = (Heading) mGrid.sceneLayout().getViewForPosition(SECTION_SIZE);
        assertNotNull(heading);
        return heading;
    }

    private void jump() {
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, new Cards());
        sections.insertSection(1, mSecond);
        mGrid.setAdapter(sections);
        mGrid.setSectionLayoutLookup(new Layouts());
        layout();
        assertEquals(0, mSecond.mBinds);
        mGrid.scrollToPosition(TARGET);
        layout();
        assertTrue(mSecond.mBinds < 30);
    }

    private void layout() {
        final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        mGrid.measure(width, height);
        mGrid.layout(0, 0, WIDTH, HEIGHT);
    }

    private void assertPinned(final Heading heading, final int direction, final int bodyTop) {
        final LayoutManager<?> layout = mGrid.sceneLayout();
        assertFalse(layout.isPositionDrawn(SECTION_SIZE));
        assertSame(heading, layout.getPinnedHeading());
        assertEquals(1, mSecond.mHeadingBinds);
        assertTrue(heading.isAttachedToWindow());
        assertEquals(0, heading.getTop());
        assertEquals(HEADER, heading.getHeight());
        assertEquals(BUTTON, heading.getMeasuredHeight());
        assertEquals(WIDTH, heading.getWidth());
        final View body = layout.getViewForPosition(TARGET);
        assertNotNull(body);
        assertEquals(bodyTop, body.getTop());
        assertEquals(direction, heading.mMeasuredDirection);
        assertEquals(direction, heading.mLayoutDirection);
        final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
        assertEquals(rtl ? END : START, heading.getPaddingLeft());
        assertEquals(rtl ? START : END, heading.getPaddingRight());
        final View button = heading.getChildAt(0);
        assertEquals(direction, button.getLayoutDirection());
        assertEquals(rtl ? WIDTH - START - BUTTON : START, button.getLeft());
    }

    private static final class Layouts implements SectionLayoutLookup<Adapter> {
        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return SectionLayout.grid(2).withPinnedHeader(HEADER);
        }
    }

    private static final class Cards extends BaseAdapter {
        private View mCustomHeading;
        private int mBinds;
        private int mHeadingBinds;

        @Override
        public int getCount() {
            return SECTION_SIZE;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == 0 ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            if (position == 0) mHeadingBinds++;
            if (position == 0 && mCustomHeading != null) return mCustomHeading;
            if (recycled != null) return recycled;
            final Context context = parent.getContext();
            return position == 0 ? new Heading(context) : new View(context);
        }
    }

    private static final class ReplacingHeading extends View {
        private final GridPatternView<SectionAdapter> mGrid;
        private final SectionAdapter mReplacement;

        ReplacingHeading(
                final GridPatternView<SectionAdapter> grid, final SectionAdapter replacement) {
            super(grid.getContext());
            mGrid = grid;
            mReplacement = replacement;
            setSelected(true);
        }

        @Override
        public void setSelected(final boolean selected) {
            super.setSelected(selected);
            if (!selected && getParent() == mGrid) mGrid.setAdapter(mReplacement);
        }
    }

    private static final class Heading extends LinearLayout {
        private int mMeasures;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mLayoutDirection = LAYOUT_DIRECTION_INHERIT;

        Heading(final Context context) {
            super(context);
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            setOrientation(HORIZONTAL);
            setPaddingRelative(START, 0, END, 0);
            addView(new Button(context), BUTTON, BUTTON);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(width, height);
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayoutDirection = getLayoutDirection();
            super.onLayout(changed, left, top, right, bottom);
        }
    }
}
