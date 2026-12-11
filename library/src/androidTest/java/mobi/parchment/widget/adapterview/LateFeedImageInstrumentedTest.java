// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class LateFeedImageInstrumentedTest {
    private static final int BREADTH = 160;
    private static final int LENGTH = 64;
    private static final int VIEWPORT = 192;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void aLateVerticalImageKeepsTheReadersRowAtTheSamePaddedEdge() {
        exercise(true);
    }

    @Test
    public void aLateHorizontalImageAfterPrependKeepsTheReadersRowAtTheSamePaddedEdge() {
        exercise(false);
    }

    private void exercise(final boolean vertical) {
        final int layout =
                vertical
                        ? R.layout.instrumented_surface_list
                        : R.layout.instrumented_cell_spacing_horizontal;
        final ParchmentViewHarness<ListView<BaseAdapter>> host =
                ParchmentViewHarness.attach(
                        mRule.getScenario(),
                        layout,
                        vertical ? BREADTH : VIEWPORT,
                        vertical ? VIEWPORT : BREADTH);
        final Feed feed = new Feed(vertical);
        host.setAdapter(feed);
        host.apply(new SetPadding(vertical));
        final Reader reader = new Reader(vertical);
        host.apply(reader);
        host.apply(new DeliverImage(reader, feed));
        host.apply(new CheckReader(reader));
    }

    private static final class SetPadding
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final boolean mVertical;

        SetPadding(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            if (mVertical) list.setPadding(0, 7, 0, 9);
            else list.setPadding(7, 0, 9, 0);
        }
    }

    private static final class Reader
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final boolean mVertical;
        private ImageView mFirst, mReading;
        private long mKey;
        private int mEdge;

        Reader(final boolean vertical) {
            mVertical = vertical;
        }

        int start(final View view) {
            return mVertical ? view.getTop() : view.getLeft();
        }

        int end(final View view) {
            return mVertical ? view.getBottom() : view.getRight();
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            final int step = start(list.getChildAt(1)) - start(list.getChildAt(0));
            ((AbstractAdapterView<?, ?>) list).scrollForInput(-(step + 16));
            mFirst = (ImageView) list.getChildAt(0);
            mReading = (ImageView) list.getChildAt(1);
            mKey = list.getItemIdAtPosition(list.getPositionForView(mReading));
            assertTrue(start(mFirst) < 7 && end(mFirst) > 7);
            assertTrue(mReading.requestFocusFromTouch());
            mEdge = start(mReading);
        }
    }

    private static final class DeliverImage
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Reader mReader;
        private final Feed mFeed;

        DeliverImage(final Reader reader, final Feed feed) {
            mReader = reader;
            mFeed = feed;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            if (!mReader.mVertical) {
                mFeed.mPrepended = true;
                mFeed.notifyItemRangeInserted(0, 1);
            }
            final int position = list.getPositionForView(mReader.mFirst);
            mFeed.mExpanded = mFeed.getItemId(position);
            mReader.mFirst.setImageDrawable(new Photo(mReader.mVertical, LENGTH * 2));
        }
    }

    private static final class CheckReader
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Reader mReader;

        CheckReader(final Reader reader) {
            mReader = reader;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            assertEquals(LENGTH * 2, mReader.end(mReader.mFirst) - mReader.start(mReader.mFirst));
            assertEquals(
                    mReader.mKey,
                    list.getItemIdAtPosition(list.getPositionForView(mReader.mReading)));
            assertSame(mReader.mReading, list.findFocus());
            assertEquals(mReader.mEdge, mReader.start(mReader.mReading));
        }
    }

    private static final class Photo extends ColorDrawable {
        private final boolean mVertical;
        private final int mLength;

        Photo(final boolean vertical, final int length) {
            super(Color.GRAY);
            mVertical = vertical;
            mLength = length;
        }

        @Override
        public int getIntrinsicWidth() {
            return mVertical ? BREADTH : mLength;
        }

        @Override
        public int getIntrinsicHeight() {
            return mVertical ? mLength : BREADTH;
        }
    }

    private static final class Feed extends IncrementalAdapter {
        private final boolean mVertical;
        private boolean mPrepended;
        private long mExpanded = -1;

        Feed(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public int getCount() {
            return mPrepended ? 13 : 12;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mPrepended ? 99L + position : 100L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final ImageView image =
                    convertView == null
                            ? new ImageView(parent.getContext())
                            : (ImageView) convertView;
            if (convertView == null) {
                image.setAdjustViewBounds(true);
                image.setFocusableInTouchMode(true);
                final int fill = ViewGroup.LayoutParams.MATCH_PARENT,
                        wrap = ViewGroup.LayoutParams.WRAP_CONTENT;
                image.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                mVertical ? fill : wrap, mVertical ? wrap : fill));
            }
            image.setImageDrawable(
                    new Photo(mVertical, getItemId(position) == mExpanded ? LENGTH * 2 : LENGTH));
            return image;
        }
    }
}
