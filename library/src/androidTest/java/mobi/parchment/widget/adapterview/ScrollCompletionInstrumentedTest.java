// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
        final ReplacingRows rows = new ReplacingRows(Trigger.NEXT_FRAME, 2, true);
        harness.setAdapter(rows);
        harness.apply(rows);
        harness.settle();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertTrue(rows.mAccepted);
        assertEquals(Arrays.asList("old REPLACED", "new COMPLETED"), rows.mOutcomes);
        assertEquals(110, harness.children().topOfAdapterPosition(2));
    }

    @Test
    public void aSeekFromTouchReleaseMeasuresAndLandsOnTheNewRow() {
        checkGestureSeek(Trigger.RELEASE, true);
    }

    @Test
    public void aSeekWithoutACompletionFromTouchReleaseStillOwnsItsLanding() {
        checkGestureSeek(Trigger.RELEASE, false);
    }

    @Test
    public void aSeekFromATapMeasuresAndLandsOnTheNewRow() {
        checkGestureSeek(Trigger.TAP_SNAP, true);
    }

    @Test
    public void aSeekFromValidatingTheTappedRowSurvivesTheClickAndDefaultSnap() {
        checkGestureSeek(Trigger.TAP_CHECK, true);
    }

    private void checkGestureSeek(final Trigger trigger, final boolean withReceipt) {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(), R.layout.instrumented_alignment_bounded, 420, 320);
        final int target = 6;
        final ReplacingRows rows = new ReplacingRows(trigger, target, withReceipt);
        harness.setAdapter(rows);
        harness.apply(rows);
        assertEquals(-1, harness.children().indexOfAdapterPosition(target));
        if (trigger == Trigger.RELEASE) {
            harness.dragAndReleaseInDrawnSteps(160, 170, 160, 118, 4);
            assertTrue(rows.mTopAtRelease < 0);
            assertEquals(-1, rows.mTapped);
        } else {
            harness.tap(160, 250);
            assertEquals(2, rows.mTapped);
        }
        assertTrue("The adapter must issue its seek during ACTION_UP", rows.mAccepted);
        harness.settle();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        final List<String> expected =
                withReceipt ? Collections.singletonList("new COMPLETED") : Collections.emptyList();
        assertEquals(expected, rows.mOutcomes);
        assertEquals(110, harness.children().topOfAdapterPosition(target));
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> list() {
        return ParchmentViewHarness.attach(
                mActivity.getScenario(), R.layout.instrumented_settle_list_center, 420, 320);
    }

    private enum Trigger {
        NEXT_FRAME,
        RELEASE,
        TAP_CHECK,
        TAP_SNAP
    }

    private static final class ReplacingRows extends BaseAdapter
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>>,
                    View.OnTouchListener,
                    AdapterView.OnItemClickListener {
        private final FixedSizeAdapter mRows =
                new FixedSizeAdapter(
                        ApplicationProvider.getApplicationContext(),
                        120,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        100);
        private final List<String> mOutcomes = new ArrayList<>();
        private final Trigger mTrigger;
        private final int mTarget;
        private final ScrollCompletion mReceipt;
        private ListView<BaseAdapter> mHost;
        private boolean mSeekOnCount;
        private boolean mAccepted;
        private int mTopAtRelease;
        private int mTapped = -1;

        ReplacingRows(final Trigger trigger, final int target, final boolean withReceipt) {
            mTrigger = trigger;
            mTarget = target;
            mReceipt = withReceipt ? new Receipt("new", mOutcomes) : null;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> host) {
            mHost = host;
            if (mTrigger == Trigger.NEXT_FRAME) {
                assertTrue(host.smoothScrollToPosition(90, new Receipt("old", mOutcomes)));
                mSeekOnCount = true;
                return;
            }
            host.setOnTouchListener(this);
            host.setOnItemClickListener(this);
        }

        @Override
        public boolean onTouch(final View view, final MotionEvent event) {
            if (event.getActionMasked() != MotionEvent.ACTION_UP) return false;
            final AbstractAdapterView<?, ?> host = mHost;
            mTopAtRelease = host.sceneLayout().getViewForPosition(0).getTop();
            mSeekOnCount = mTrigger != Trigger.TAP_SNAP;
            try {
                // Scope the count callback to the actual release, before any later frame.
                return view.onTouchEvent(event);
            } finally {
                mSeekOnCount = false;
            }
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            assertEquals(mTrigger == Trigger.TAP_CHECK, mAccepted);
            mTapped = position;
            // The next count measures the snap to the tapped item.
            if (mTrigger == Trigger.TAP_SNAP) mSeekOnCount = true;
        }

        @Override
        public int getCount() {
            if (mSeekOnCount) {
                mSeekOnCount = false;
                mAccepted = mHost.smoothScrollToPosition(mTarget, mReceipt);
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
