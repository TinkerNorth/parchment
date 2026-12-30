// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.junit.Assert.fail;

import android.app.Instrumentation;
import androidx.paging.CombinedLoadStates;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.recyclerview.PagingBridgeFixture.Stage;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PagingBridgeInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private final Instrumentation mDevice = InstrumentationRegistry.getInstrumentation();
    private PagingBridgeFixture mFeed;

    @Test
    public void retryEnablesTheVisiblePlaceholderAndRefreshStartsANewGeneration()
            throws InterruptedException {
        mRule.getScenario().onActivity(this::open);
        try {
            await(Stage.REFRESH_ERROR);
            mDevice.runOnMainSync(mFeed::retryInitialLoad);
            await(Stage.APPEND_ERROR);
            mDevice.runOnMainSync(mFeed::checkPlaceholdersAndRetryAppend);
            await(Stage.ALL_PRESENTED);
            mDevice.runOnMainSync(mFeed::openLoadedCardAndRefresh);
            await(Stage.REFRESH_ERROR);
            mDevice.runOnMainSync(mFeed::checkRetainedSnapshotAfterRefreshError);
        } finally {
            mDevice.runOnMainSync(mFeed::stopCollecting);
        }
    }

    private void open(final HarnessActivity screen) {
        mFeed = new PagingBridgeFixture(screen);
        mFeed.startCollecting(null);
    }

    private void await(final Stage stage) throws InterruptedException {
        final Presentation probe = new Presentation(mFeed, stage);
        mDevice.runOnMainSync(probe);
        try {
            if (!probe.mReady.await(12, TimeUnit.SECONDS)) {
                fail("Timed out waiting for " + stage + " with " + probe.mLastState);
            }
        } finally {
            mDevice.runOnMainSync(probe::stop);
        }
    }

    private static final class Presentation implements Runnable {
        private final PagingBridgeFixture mFeed;
        private final Stage mStage;
        private final CountDownLatch mReady = new CountDownLatch(1);
        private volatile CombinedLoadStates mLastState;

        Presentation(final PagingBridgeFixture feed, final Stage stage) {
            mFeed = feed;
            mStage = stage;
        }

        @Override
        public void run() {
            mLastState = mFeed.states();
            if (mFeed.hasPresented(mStage)) {
                mReady.countDown();
            } else {
                mFeed.mView.postOnAnimation(this);
            }
        }

        void stop() {
            mFeed.mView.removeCallbacks(this);
        }
    }
}
