// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.testing;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.espresso.PerformException;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Collections;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CollectionActionsInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mScreen =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Before
    public void displayGallery() {
        mScreen.getScenario().onActivity(new Gallery());
    }

    @Test
    public void nativeSeeksBySignedIdThenWaitsForRealDwell() {
        final long id = id(31);
        onView(withId(R.id.consumer_actions_list))
                .perform(
                        ParchmentActions.scrollToStableId(id, new SnapAlignment(0, 0), 8000),
                        ParchmentActions.awaitSettled(2000),
                        ParchmentActions.awaitVisibleTile(id, .95, 150, 2000));
    }

    @Test
    public void patternedRecyclerCompletesAndShowsTheRequestedStableHolder() {
        final long id = id(19);
        onView(withId(R.id.consumer_actions_pattern))
                .perform(
                        PatternActions.scrollToStableId(id, 12000),
                        PatternActions.awaitSettled(2000),
                        PatternActions.awaitVisibleTile(id, .5, 120, 2000));
    }

    @Test
    public void aLargeLookupProcessesAnAdapterReplacementBeforeReadingTheOldTail() {
        final ReplacingRows rows = new ReplacingRows();
        mScreen.getScenario().onActivity(rows);
        final PerformException failure = assertThrows(PerformException.class, new MissingPrint());
        assertFalse("The search read the obsolete adapter to its end", rows.mReadTail);
        assertTrue(failure.getCause().getMessage().contains("changed"));
        onView(withId(R.id.consumer_actions_pattern))
                .perform(PatternActions.scrollToStableId(id(19), 12000));
    }

    private static final class MissingPrint implements ThrowingRunnable {
        @Override
        public void run() {
            onView(withId(R.id.consumer_actions_pattern))
                    .perform(PatternActions.scrollToStableId(77, 8000));
        }
    }

    @Test
    public void aFortyPercentSliverTimesOutAtTheHigherThreshold() {
        final PerformException failure =
                assertThrows(PerformException.class, new WaitForHalfOfSecondTile());
        assertTrue(failure.getMessage().contains("0.5"));
        assertTrue(failure.getCause().getMessage().contains("Timed out"));
        onView(withId(R.id.consumer_actions_list))
                .perform(ParchmentActions.awaitVisibleTile(id(1), .4, 40, 1000));
    }

    @Test
    public void stoppingAnAcceptedSeekReportsItsInterruptedOutcome() {
        mScreen.getScenario().onActivity(new StopAtFirstMovement());
        final PerformException failure =
                assertThrows(PerformException.class, new SeekNative(id(31)));
        assertTrue(failure.getCause().getMessage().contains("INTERRUPTED"));
        onView(withId(R.id.consumer_actions_list)).perform(ParchmentActions.awaitSettled(2000));
    }

    @Test
    public void aMissingIdReportsTheRejectedNativeRequest() {
        final PerformException failure = assertThrows(PerformException.class, new SeekNative(77));
        assertTrue(failure.getCause().getMessage().contains("77"));
    }

    private static final class WaitForHalfOfSecondTile implements ThrowingRunnable {
        @Override
        public void run() {
            onView(withId(R.id.consumer_actions_list))
                    .perform(ParchmentActions.awaitVisibleTile(id(1), .5, 40, 220));
        }
    }

    private static final class SeekNative implements ThrowingRunnable {
        private final long mId;

        SeekNative(final long id) {
            mId = id;
        }

        @Override
        public void run() {
            onView(withId(R.id.consumer_actions_list))
                    .perform(ParchmentActions.scrollToStableId(mId, new SnapAlignment(0, 0), 5000));
        }
    }

    private static final class StopAtFirstMovement
            implements ActivityAction<HarnessActivity>, OnScrollListener {
        @Override
        public void perform(final HarnessActivity activity) {
            final ListView<?> host = activity.findViewById(R.id.consumer_actions_list);
            host.setOnScrollListener(this);
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> host, final int delta) {
            if (delta != 0) {
                host.setOnScrollListener(null);
                host.stopScroll();
            }
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> host, final ScrollState state) {}
    }

    private static long id(final int position) {
        return Long.MIN_VALUE + position;
    }

    private static final class Gallery implements ActivityAction<HarnessActivity> {
        @Override
        public void perform(final HarnessActivity activity) {
            activity.getLayoutInflater()
                    .inflate(R.layout.instrumented_consumer_gallery, activity.content(), true);
            final ListView<BaseAdapter> list = activity.findViewById(R.id.consumer_actions_list);
            list.setAdapter(new NativeRows());
            final RecyclerView pattern = activity.findViewById(R.id.consumer_actions_pattern);
            final GridPatternGroupDefinition group =
                    new GridPatternGroupDefinition(
                            true,
                            Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
            pattern.setLayoutManager(
                    new PatternLayoutManager(
                            RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(group)));
            pattern.setAdapter(new RecyclerRows());
        }
    }

    private static final class NativeRows extends BaseAdapter {
        @Override
        public int getCount() {
            return 40;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return id(position);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(-1, 100));
            return row;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View row) {
            super(row);
        }
    }

    private static final class ReplacingRows extends RecyclerRows
            implements ActivityAction<HarnessActivity>, Runnable {
        private RecyclerView mHost;
        private volatile boolean mReadTail;

        @Override
        public void perform(final HarnessActivity activity) {
            mHost = activity.findViewById(R.id.consumer_actions_pattern);
            mHost.setAdapter(this);
        }

        @Override
        public int getItemCount() {
            return 100_000;
        }

        @Override
        public long getItemId(final int position) {
            if (position == 20) mHost.post(this);
            if (position == getItemCount() - 1) mReadTail = true;
            return super.getItemId(position);
        }

        @Override
        public void run() {
            mHost.setAdapter(new RecyclerRows());
        }
    }

    private static class RecyclerRows extends RecyclerView.Adapter<Holder> {
        RecyclerRows() {
            setHasStableIds(true);
        }

        @Override
        public long getItemId(final int position) {
            return id(position);
        }

        @Override
        public int getItemCount() {
            return 40;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {}
    }
}
