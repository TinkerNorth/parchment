// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Keep the same clipped message on screen while earlier messages change size and position. */
@RunWith(AndroidJUnit4.class)
public final class ListPrependInstrumentedTest {
    private static final int WIDTH = 240;
    private static final int HEIGHT = 100;
    private static final int CLIP = 11;
    private static final int READER = 45;
    private static final int RESIZED = 18;
    private static final int ORIGINAL_HEIGHT = 120;
    private static final int NEW_HEIGHT = 36;
    private static final int INITIAL_OFFSET = READER * HEIGHT + ORIGINAL_HEIGHT - HEIGHT + CLIP;
    private static final int SHIFTED_OFFSET = READER * HEIGHT + NEW_HEIGHT + CLIP;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private final Messages mMessages = new Messages();
    private ParchmentViewHarness<ListView<BaseAdapter>> mHost;
    private int mCallbacks;

    @Test
    public void aNewPrefixIndexReportsTheCorrectOffsetInsideBothPrependCallbacks() {
        checkNestedPrepend(false);
    }

    @Test
    public void individualExtentsReplaceTheOldPrefixWithoutMovingTheReader() {
        checkNestedPrepend(true);
    }

    private void checkNestedPrepend(final boolean prefix) {
        open(prefix);
        mHost.apply(this::resizeAndPrepend);
        assertEquals(2, mCallbacks);
        mHost.apply(this::checkAnchor);
        assertEquals(Color.BLUE, mHost.paint().colourAt(WIDTH / 2, 0));
        mHost.apply(this::seekResizedMessage);
        final int position = RESIZED + 2;
        assertEquals(position, mHost.surface().firstVisiblePosition());
        assertEquals(0, mHost.children().topOfAdapterPosition(position));
        assertEquals(NEW_HEIGHT, mHost.children().topOfAdapterPosition(position + 1));
    }

    private void open(final boolean prefix) {
        mMessages.mPrefix = prefix;
        mHost =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), R.layout.instrumented_surface_list, WIDTH, 192);
        mHost.apply(this::install);
        mHost.apply(ListPrependInstrumentedTest::readHistory);
        assertEquals(READER, mHost.surface().firstVisiblePosition());
        assertEquals(-CLIP, mHost.children().topOfAdapterPosition(READER));
        assertEquals(Color.BLUE, mHost.paint().colourAt(WIDTH / 2, 0));
    }

    private void install(final ListView<BaseAdapter> list) {
        ParchmentViewHarness.excludeDefaultFocusHighlight(list);
        list.setItemAnimationsEnabled(false);
        list.setItemPrefetchEnabled(false);
        list.setAdapter(mMessages);
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
    }

    private static void readHistory(final ListView<BaseAdapter> list) {
        assertEquals(INITIAL_OFFSET, list.scrollByPixels(INITIAL_OFFSET));
    }

    private void resizeAndPrepend(final ListView<BaseAdapter> list) {
        list.setOnPrependAnchorListener(this::afterPrepend);
        mMessages.mHeight = NEW_HEIGHT;
        mMessages.mPrefix = !mMessages.mPrefix;
        mMessages.prepend();
    }

    private void afterPrepend(final int count, final int first) {
        assertEquals(1, count);
        assertEquals(0, first);
        mCallbacks++;
        final ListView<BaseAdapter> list = mHost.view();
        assertEquals(READER + mCallbacks, list.getFirstVisiblePosition());
        final long expected = mCallbacks == 1 ? SHIFTED_OFFSET : SHIFTED_OFFSET + HEIGHT;
        assertEquals(expected, list.getScrollOffsetPixels());
        if (mCallbacks == 1) mMessages.prepend();
    }

    private void checkAnchor(final ListView<BaseAdapter> list) {
        assertEquals(SHIFTED_OFFSET + HEIGHT, list.getScrollOffsetPixels());
        checkReader(list, READER + 2);
    }

    private void seekResizedMessage(final ListView<BaseAdapter> list) {
        final int distance = (RESIZED + 2) * HEIGHT - (SHIFTED_OFFSET + HEIGHT);
        assertEquals(distance, list.scrollByPixels(distance));
    }

    @Test
    public void aPayloadFromThePrefixQueryRepaintsTheShiftedMessageOnly() {
        open(false);
        mHost.apply(this::editWhilePrepending);
        mHost.apply(ListPrependInstrumentedTest::checkEditedMessage);
        assertEquals(Color.GREEN, mHost.paint().colourAt(WIDTH / 2, HEIGHT - CLIP - 1));
        assertEquals(Color.RED, mHost.paint().colourAt(WIDTH / 2, HEIGHT - CLIP));
    }

    private void editWhilePrepending(final ListView<BaseAdapter> list) {
        mMessages.mEditOnPrefix = true;
        mMessages.mPrefix = true;
        mMessages.prepend();
    }

    private static void checkEditedMessage(final ListView<BaseAdapter> list) {
        assertEquals(INITIAL_OFFSET + HEIGHT, list.getScrollOffsetPixels());
        checkReader(list, READER + 1);
    }

    private static void checkReader(final ListView<BaseAdapter> list, final int position) {
        final View row = list.findViewWithTag((long) READER);
        assertNotNull(row);
        assertEquals(position, list.getPositionForView(row));
        assertEquals(position, list.getFirstVisiblePosition());
        assertEquals(READER, list.getItemIdAtPosition(position));
        assertEquals(-CLIP, row.getTop());
    }

    private static final class Messages extends IncrementalAdapter implements ItemExtentProvider {
        private int mInserted;
        private int mHeight = ORIGINAL_HEIGHT;
        private boolean mPrefix;
        private boolean mEditOnPrefix;
        private int mReaderColor = Color.BLUE;

        void prepend() {
            mInserted++;
            notifyItemRangeInserted(0, 1);
        }

        @Override
        public int getCount() {
            return 1000 + mInserted;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return position - mInserted;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return getItemId(position) == RESIZED ? mHeight : HEIGHT;
        }

        @Override
        public long getItemExtentGeneration() {
            return mInserted;
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            if (!mPrefix) return -1L;
            if (mEditOnPrefix) {
                mEditOnPrefix = false;
                mReaderColor = Color.GREEN;
                notifyItemRangeChanged(READER + mInserted, 1, mReaderColor);
            }
            final int correction = end > RESIZED + mInserted ? mHeight - HEIGHT : 0;
            return (long) end * HEIGHT + correction;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(WIDTH, getItemExtent(position, parent, true)));
            row.setTag(getItemId(position));
            row.setBackgroundColor(getItemId(position) == READER ? mReaderColor : Color.RED);
            return row;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            view.setBackgroundColor((Integer) payload);
            return view;
        }
    }
}
