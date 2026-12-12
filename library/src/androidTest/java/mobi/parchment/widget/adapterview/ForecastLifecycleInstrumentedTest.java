// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.ConditionVariable;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ForecastLifecycleInstrumentedTest {
    private static final int TWO_REQUESTS = 2;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void closingAnotherForecastDuringDetachCancelsEachTargetOnceAndOnlyTheSurvivorResumes() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(), R.layout.instrumented_surface_list, 240, 100);
        harness.setAdapter(new Prints(ApplicationProvider.getApplicationContext()));
        final Observers observers = new Observers();
        harness.apply(observers);
        observers.mFirst.awaitPair();
        observers.mSecond.awaitPair();

        mActivity.getScenario().onActivity(new Mount(harness.view(), false));
        observers.mFirst.assertAllCancelled();
        observers.mSecond.assertAllCancelled();

        mActivity.getScenario().onActivity(new Mount(harness.view(), true));
        observers.mFirst.awaitPair();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertEquals(2 * TWO_REQUESTS, observers.mFirst.mRequested.size());
        assertEquals(TWO_REQUESTS, observers.mSecond.mRequested.size());

        mActivity.getScenario().onActivity(new Mount(harness.view(), false));
        observers.mFirst.assertAllCancelled();
        observers.mSecond.assertAllCancelled();
    }

    private static final class Prints extends ArrayAdapter<Integer> {
        Prints(final Context context) {
            super(
                    context,
                    android.R.layout.simple_list_item_1,
                    Arrays.asList(0, 1, 2, 3, 4, 5, 6, 7));
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }
    }

    private static final class Mount implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final ListView<BaseAdapter> mView;
        private final boolean mAttach;

        Mount(final ListView<BaseAdapter> view, final boolean attach) {
            mView = view;
            mAttach = attach;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            if (mAttach) activity.content().addView(mView);
            else activity.content().removeView(mView);
        }
    }

    private static final class Observers
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Requests mFirst = new Requests();
        private final Requests mSecond = new Requests();

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.observeUpcomingMedia(mFirst);
            mFirst.mCloseOnCancellation = view.observeUpcomingMedia(mSecond);
        }
    }

    private static final class Requests implements OnUpcomingMediaListener {
        private final ConditionVariable mPair = new ConditionVariable();
        private final List<MediaTarget> mRequested = new ArrayList<>();
        private final List<MediaTarget> mCancelled = new ArrayList<>();
        private MediaForecastSubscription mCloseOnCancellation;

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mRequested.add(target);
            if (mRequested.size() - mCancelled.size() == TWO_REQUESTS) mPair.open();
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            mPair.close();
            mCancelled.add(target);
            final MediaForecastSubscription other = mCloseOnCancellation;
            if (other != null) {
                mCloseOnCancellation = null;
                other.close();
            }
        }

        void awaitPair() {
            assertTrue("Two offscreen prints must be forecast", mPair.block(5000));
        }

        void assertAllCancelled() {
            assertEquals(mRequested.size(), mCancelled.size());
            assertTrue(mCancelled.containsAll(mRequested));
        }
    }
}
