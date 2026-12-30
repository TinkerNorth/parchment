// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.DataSetObserver;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Exercise adapter callbacks inside a real window and check the rows the user can see. */
@RunWith(AndroidJUnit4.class)
public final class AdapterReplacementInstrumentedTest {
    private static final int WIDTH = 240;
    private static final int HEIGHT = 80;
    private static final int VISIBLE_ROWS = 3;
    private static final long FIRST_ID = 100L;
    private static final long NEXT_ID = 200L;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private final Rows mFirst = new Rows(FIRST_ID, Color.RED);
    private final Rows mNext = new Rows(NEXT_ID, Color.BLUE);
    private ParchmentViewHarness<ListView<BaseAdapter>> mHost;
    private Card mInterrupted;

    @Before
    public void attachList() {
        mHost =
                ParchmentViewHarness.attach(
                        mRule.getScenario(),
                        R.layout.instrumented_surface_list,
                        WIDTH,
                        HEIGHT * VISIBLE_ROWS);
        mHost.apply(AdapterReplacementInstrumentedTest::configure);
    }

    private static void configure(final ListView<BaseAdapter> list) {
        ParchmentViewHarness.excludeDefaultFocusHighlight(list);
        list.setItemAnimationsEnabled(false);
        list.setItemPrefetchEnabled(false);
    }

    @Test
    public void aTwiceRefreshedStableRowAndItsNewSiblingReceiveOnlyTheirOwnTaps() {
        final RevisedRows rows = new RevisedRows();
        mHost.setAdapter(rows);
        mHost.apply(rows::listen);
        checkBindingsAndTap(rows, 0, FIRST_ID);
        mHost.apply(rows::refresh);
        checkBindingsAndTap(rows, 1, FIRST_ID);
        mHost.apply(rows::refresh);
        checkBindingsAndTap(rows, 2, FIRST_ID);
        mHost.apply(rows::append);
        checkBindingsAndTap(rows, 3, FIRST_ID, FIRST_ID + 1);
        mHost.apply(rows::shrink);
        checkBindingsAndTap(rows, 4, FIRST_ID);
    }

    private void checkBindingsAndTap(
            final RevisedRows rows, final int revision, final long... ids) {
        mHost.apply(rows::checkBindings);
        final LaidOutChildren drawn = mHost.children();
        assertEquals(ids.length, drawn.count());
        for (int index = 0; index < ids.length; index++) {
            final int before = rows.mTaps;
            final int child = drawn.indexOfAdapterPosition(index);
            assertTrue(child >= 0);
            final int x = drawn.left(child) + drawn.width(child) / 2;
            final int y = drawn.top(child) + drawn.height(child) / 2;
            mHost.tap(x, y);
            assertEquals("Tapped " + index + " in " + drawn, before + 1, rows.mTaps);
            assertEquals(ids[index], rows.mTappedId);
            assertEquals(index, rows.mTappedPosition);
            assertEquals(ids[index] + "/" + revision, rows.mTappedLabel);
        }
    }

    private static final class RevisedRows extends Rows implements AdapterView.OnItemClickListener {
        private int mRevision;
        private int mSize = 1;
        private int mTaps;
        private long mTappedId;
        private int mTappedPosition;
        private CharSequence mTappedLabel;

        RevisedRows() {
            super(FIRST_ID, Color.RED);
        }

        void listen(final ListView<BaseAdapter> list) {
            list.setOnItemClickListener(this);
        }

        void refresh(final ListView<BaseAdapter> list) {
            mRevision++;
            notifyDataSetChanged();
        }

        void append(final ListView<BaseAdapter> list) {
            mSize++;
            refresh(list);
        }

        void shrink(final ListView<BaseAdapter> list) {
            mSize--;
            refresh(list);
        }

        @Override
        public int getCount() {
            return mSize;
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final View row = super.getView(position, reusable, parent);
            row.setContentDescription(getItemId(position) + "/" + mRevision);
            return row;
        }

        void checkBindings(final ListView<BaseAdapter> list) {
            assertEquals(mSize, list.getChildCount());
            if (mSize == 2) assertNotSame(list.getChildAt(0), list.getChildAt(1));
            for (int index = 0; index < mSize; index++) {
                final View child = list.getChildAt(index);
                assertEquals(index, list.getPositionForView(child));
                assertEquals(FIRST_ID + index, child.getTag());
                assertEquals((FIRST_ID + index) + "/" + mRevision, child.getContentDescription());
            }
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            mTaps++;
            mTappedId = id;
            mTappedPosition = position;
            mTappedLabel = row.getContentDescription();
        }
    }

    @Test
    public void replacingDuringRegistrationKeepsTheWinningFeedLive() {
        mHost.setAdapter(mFirst);
        mHost.apply(this::swapDuringRegistration);
        checkReplacement();
        mHost.apply(this::refresh);
        mHost.apply(this::checkRows);
        assertEquals(9, mHost.surface().count());
        assertEquals(Color.GREEN, mHost.paint().colourAt(WIDTH / 2, HEIGHT / 2));
    }

    private void swapDuringRegistration(final ListView<BaseAdapter> list) {
        final Rows intermediate = new Rows(300L, Color.YELLOW);
        intermediate.mOnRegister = this::replace;
        list.swapAdapter(intermediate, true);
        assertSame(mNext, list.getAdapter());
        assertEquals(0, mFirst.mObservers);
        assertEquals(0, intermediate.mObservers);
        assertEquals(1, mNext.mObservers);
    }

    private void refresh(final ListView<BaseAdapter> list) {
        mNext.mCount++;
        mNext.mColor = Color.GREEN;
        mNext.notifyDataSetChanged();
    }

    @Test
    public void replacementSelectionSurvivesAnInterruptedCheckedIdRestore() {
        mHost.setAdapter(mFirst);
        mHost.apply(this::restoreSelection);
        checkReplacement();
        mHost.apply(AdapterReplacementInstrumentedTest::checkSelection);
    }

    private void restoreSelection(final ListView<BaseAdapter> list) {
        list.setMultiSelectEnabled(true);
        mFirst.mOnId = this::replaceAndCheck;
        list.restoreCheckedItemIds(new long[] {FIRST_ID + 1});
    }

    private void replaceAndCheck() {
        replace();
        mHost.view().setItemChecked(2, true);
    }

    private static void checkSelection(final ListView<BaseAdapter> list) {
        assertArrayEquals(new long[] {NEXT_ID + 2}, list.getCheckedItemIds());
        assertFalse(list.isItemChecked(1));
        assertTrue(list.isItemChecked(2));
        final View selected = list.findViewWithTag(NEXT_ID + 2);
        assertNotNull(selected);
        assertTrue(selected.isActivated());
    }

    @Test
    public void aStableIdReadAfterStagedBindingCannotPublishAnObsoleteRow() {
        final StagedRows staged = new StagedRows(this::replace);
        mHost.setAdapter(staged);
        checkReplacement();
        checkRetired(staged.mFirstBound);
    }

    @Test
    public void replacingDuringRemeasurementRetiresTheOldRowAfterMeasurementReturns() {
        mHost.setAdapter(mFirst);
        assertEquals(Color.RED, mHost.paint().colourAt(WIDTH / 2, HEIGHT / 2));
        mHost.apply(this::remeasureFirstRow);
        checkReplacement();
        checkRetired(mInterrupted);
    }

    private void remeasureFirstRow(final ListView<BaseAdapter> list) {
        mInterrupted = (Card) list.getChildAt(0);
        mInterrupted.mOnMeasure = this::replace;
        mInterrupted.requestLayout();
    }

    private static void checkRetired(final Card row) {
        assertNotNull(row);
        assertFalse(row.mRetiredDuringMeasure);
        assertEquals(1, row.mUnbinds);
        assertEquals(1, row.mReleases);
        assertFalse(row.isAttachedToWindow());
    }

    private void replace() {
        mHost.view().setAdapter(mNext);
    }

    private void checkReplacement() {
        mHost.apply(this::checkRows);
        assertEquals(Color.BLUE, mHost.paint().colourAt(WIDTH / 2, HEIGHT / 2));
    }

    private void checkRows(final ListView<BaseAdapter> list) {
        assertSame(mNext, list.getAdapter());
        assertEquals(mNext.mCount, list.getCount());
        assertEquals(0, list.getFirstVisiblePosition());
        for (int position = 0; position < VISIBLE_ROWS; position++) {
            final long id = NEXT_ID + position;
            final View row = list.findViewWithTag(id);
            assertNotNull(row);
            assertEquals(position, list.getPositionForView(row));
            assertEquals(id, list.getItemIdAtPosition(position));
            assertEquals(position * HEIGHT, row.getTop());
            assertEquals(HEIGHT, row.getHeight());
        }
    }

    @Test
    public void shrinkingASectionDuringIdLookupExposesTheSiblingAtItsNewPosition() {
        mHost.apply(this::shrinkBeforeAttachment);
        mHost.apply(AdapterReplacementInstrumentedTest::checkSibling);
        assertEquals(Color.RED, mHost.paint().colourAt(WIDTH / 2, HEIGHT / 2));
        assertEquals(Color.BLUE, mHost.paint().colourAt(WIDTH / 2, HEIGHT + HEIGHT / 2));
    }

    private void shrinkBeforeAttachment(final ListView<BaseAdapter> list) {
        final SectionAdapter sections = new SectionAdapter(2, true);
        sections.insertSection(0, mFirst, 4);
        sections.insertSection(1, mNext, 7);
        mFirst.mOnId = this::shrink;
        assertEquals(-1, sections.positionForStableId(NEXT_ID + 1));
        assertEquals(2, sections.positionForStableId(NEXT_ID + 1));
        list.setAdapter(sections);
        list.restoreCheckedItemIds(new long[] {NEXT_ID + 1});
    }

    private void shrink() {
        mFirst.mCount = 1;
        mFirst.notifyDataSetChanged();
    }

    private static void checkSibling(final ListView<BaseAdapter> list) {
        assertEquals(9, list.getCount());
        final View sibling = list.findViewWithTag(NEXT_ID + 1);
        assertNotNull(sibling);
        assertEquals(2, list.getPositionForView(sibling));
        assertEquals(2 * HEIGHT, sibling.getTop());
        assertTrue(sibling.isActivated());
    }

    private static class Rows extends IncrementalAdapter {
        private final long mStart;
        private int mColor;
        private int mCount = 8;
        private int mObservers;
        private Runnable mOnRegister;
        Runnable mOnId;

        Rows(final long start, final int color) {
            mStart = start;
            mColor = color;
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            super.registerDataSetObserver(observer);
            mObservers++;
            final Runnable action = mOnRegister;
            mOnRegister = null;
            if (action != null) action.run();
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            super.unregisterDataSetObserver(observer);
            mObservers--;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public Long getItem(final int position) {
            return mStart + position;
        }

        @Override
        public long getItemId(final int position) {
            final Runnable action = mOnId;
            mOnId = null;
            if (action != null) action.run();
            return mStart + position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card = recycled == null ? new Card(parent.getContext()) : recycled;
            card.setTag(getItem(position));
            card.setBackgroundColor(mColor);
            return card;
        }
    }

    private static final class StagedRows extends Rows implements StagedAdapter {
        private final Runnable mReplace;
        private Card mFirstBound;

        StagedRows(final Runnable replace) {
            super(FIRST_ID, Color.RED);
            mReplace = replace;
        }

        @Override
        public View createView(final Context context, final ViewGroup parent, final int type) {
            return new Card(context);
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            getView(position, view, parent);
            if (mFirstBound == null) {
                mFirstBound = (Card) view;
                mOnId = mReplace;
            }
        }
    }

    private static final class Card extends View implements RowLifecycle {
        private Runnable mOnMeasure;
        private boolean mMeasuring;
        private boolean mRetiredDuringMeasure;
        private int mUnbinds;
        private int mReleases;

        Card(final Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(WIDTH, HEIGHT));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasuring = true;
            try {
                final Runnable action = mOnMeasure;
                mOnMeasure = null;
                if (action != null) action.run();
                super.onMeasure(width, height);
            } finally {
                mMeasuring = false;
            }
        }

        @Override
        public void onRowUnbound() {
            mRetiredDuringMeasure |= mMeasuring;
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            mRetiredDuringMeasure |= mMeasuring;
            mReleases++;
        }
    }
}
