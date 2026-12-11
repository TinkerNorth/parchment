// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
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
public final class FollowTailInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void messagesFollowAtTheVerticalTailAndStayPutWhileReadingHistory() {
        exercise(true);
    }

    @Test
    public void horizontalMessagesResumeFollowingAtTheExactThreshold() {
        exercise(false);
    }

    private void exercise(final boolean vertical) {
        final int layout =
                vertical
                        ? R.layout.instrumented_surface_list
                        : R.layout.instrumented_cell_spacing_horizontal;
        final ParchmentViewHarness<ListView<BaseAdapter>> host =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), layout, vertical ? 160 : 240, vertical ? 240 : 160);
        final Messages messages = new Messages(vertical);
        host.setAdapter(messages);
        final Reader reader = new Reader(vertical);
        host.apply(reader);
        host.apply(new Append(messages));
        host.apply(new CheckReader(reader));
        host.apply(new Append(messages));
        host.apply(new CheckEnd(vertical, messages));
    }

    private static final class Reader
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        final boolean mVertical;
        View mMessage;
        int mEdge;

        Reader(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            if (mVertical) list.setPadding(0, 7, 0, 9);
            else list.setPadding(7, 0, 9, 0);
            list.setFollowTailThreshold(24);
            ((AbstractAdapterView<?, ?>) list).scrollForInput(-10000);
            ((AbstractAdapterView<?, ?>) list).scrollForInput(25);
            mMessage = list.getChildAt(1);
            mEdge = mVertical ? mMessage.getTop() : mMessage.getLeft();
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
            assertEquals(list, mReader.mMessage.getParent());
            assertEquals(
                    mReader.mEdge,
                    mReader.mVertical ? mReader.mMessage.getTop() : mReader.mMessage.getLeft());
            ((AbstractAdapterView<?, ?>) list).scrollForInput(-10000);
            ((AbstractAdapterView<?, ?>) list).scrollForInput(24);
        }
    }

    private static final class Append
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Messages mMessages;

        Append(final Messages messages) {
            mMessages = messages;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            final int previous = mMessages.mCount;
            mMessages.mCount += 3;
            mMessages.notifyItemRangeInserted(previous, 3);
        }
    }

    private static final class CheckEnd
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final boolean mVertical;
        private final Messages mMessages;

        CheckEnd(final boolean vertical, final Messages messages) {
            mVertical = vertical;
            mMessages = messages;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            final int last = mMessages.mCount - 1;
            assertEquals(last, list.getLastVisiblePosition());
            final View tail = list.findViewWithTag(mMessages.getItemId(last));
            assertNotNull(tail);
            assertEquals(240 - 9, mVertical ? tail.getBottom() : tail.getRight());
        }
    }

    private static final class Messages extends IncrementalAdapter {
        private final boolean mVertical;
        private int mCount = 20;

        Messages(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return 900L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView == null
                            ? new TextView(parent.getContext())
                            : (TextView) convertView;
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(mVertical ? 160 : 64, mVertical ? 64 : 160));
            row.setTag(getItemId(position));
            row.setText(Long.toString(getItemId(position)));
            return row;
        }
    }
}
