// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ScrollCompletionInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void aReplacedSeekAndOneInterruptedAfterPixelsMoveEachDeliverOnce() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = list();
        harness.setAdapter(
                new FixedSizeAdapter(
                        ApplicationProvider.getApplicationContext(),
                        500,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        100));
        final Journey journey = new Journey();
        harness.apply(journey);
        harness.settle();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertTrue(journey.mDistance > 0);
        assertEquals(
                Arrays.asList("initial REPLACED", "moving INTERRUPTED", "final COMPLETED"),
                journey.mOutcomes);
        assertEquals(110, harness.children().topOfAdapterPosition(9));
    }

    @Test
    public void aNewRequestFromAnAdapterCountGetsItsOwnReceiptAndPhysicalLanding() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = list();
        final ReplacingRows rows = new ReplacingRows();
        harness.setAdapter(rows);
        harness.apply(rows);
        harness.settle();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertEquals(Arrays.asList("old REPLACED", "new COMPLETED"), rows.mOutcomes);
        assertEquals(110, harness.children().topOfAdapterPosition(2));
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> list() {
        return ParchmentViewHarness.attach(
                mActivity.getScenario(), R.layout.instrumented_settle_list_center, 420, 320);
    }

    private static final class ReplacingRows extends BaseAdapter
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final FixedSizeAdapter mRows =
                new FixedSizeAdapter(
                        ApplicationProvider.getApplicationContext(),
                        120,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        100);
        private final List<String> mOutcomes = new ArrayList<>();
        private ListView<BaseAdapter> mHost;

        @Override
        public void setUp(final ListView<BaseAdapter> host) {
            assertTrue(host.smoothScrollToPosition(90, new Receipt("old", mOutcomes)));
            mHost = host;
        }

        @Override
        public int getCount() {
            final ListView<BaseAdapter> host = mHost;
            if (host != null) {
                mHost = null;
                assertTrue(host.smoothScrollToPosition(2, new Receipt("new", mOutcomes)));
            }
            return mRows.getCount();
        }

        @Override
        public Object getItem(final int position) {
            return mRows.getItem(position);
        }

        @Override
        public long getItemId(final int position) {
            return mRows.getItemId(position);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return mRows.getView(position, recycled, parent);
        }
    }

    private static final class Journey
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>>, OnScrollListener {
        private final List<String> mOutcomes = new ArrayList<>();
        private int mDistance;

        @Override
        public void setUp(final ListView<BaseAdapter> host) {
            host.setOnScrollListener(this);
            assertTrue(host.smoothScrollToPosition(300, new Receipt("initial", mOutcomes)));
            assertTrue(host.smoothScrollToPosition(200, new Resume(host, mOutcomes)));
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> host, final int distance) {
            if (distance == 0) return;
            mDistance += Math.abs(distance);
            host.setOnScrollListener(null);
            host.stopScroll();
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> host, final ScrollState state) {}
    }

    private static final class Resume implements ScrollCompletion {
        private final ListView<BaseAdapter> mHost;
        private final List<String> mOutcomes;

        Resume(final ListView<BaseAdapter> host, final List<String> outcomes) {
            mHost = host;
            mOutcomes = outcomes;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mOutcomes.add("moving " + outcome.name());
            mHost.smoothScrollToPosition(9, new Receipt("final", mOutcomes));
        }
    }

    private static final class Receipt implements ScrollCompletion {
        private final String mName;
        private final List<String> mOutcomes;

        Receipt(final String name, final List<String> outcomes) {
            mName = name;
            mOutcomes = outcomes;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mOutcomes.add(mName + " " + outcome.name());
        }
    }
}
