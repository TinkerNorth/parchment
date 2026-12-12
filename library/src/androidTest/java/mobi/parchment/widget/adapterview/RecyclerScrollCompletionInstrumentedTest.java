// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class RecyclerScrollCompletionInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void bothAxesFinishTheActualFinalScrollAndRetainTheirIndependentRequestReasons()
            throws InterruptedException {
        checkAxis(true);
        checkAxis(false);
    }

    @Test
    public void aLateFrameStillLandsOnTheRequestedTileInBothAxes() throws InterruptedException {
        checkLateFrame(true, false);
        checkLateFrame(false, false);
    }

    @Test
    public void aLateFrameLandsAtThePhysicalLeadingEdgeInBothReversedAxes()
            throws InterruptedException {
        checkLateFrame(true, true);
        checkLateFrame(false, true);
    }

    private void checkLateFrame(final boolean vertical, final boolean reverse)
            throws InterruptedException {
        final Setup gallery = new Setup(vertical, reverse);
        mActivity.getScenario().onActivity(gallery);
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        final LateFrame request = new LateFrame(gallery);
        mActivity.getScenario().onActivity(request);
        assertTrue(request.mFinished.await(8, TimeUnit.SECONDS));
        assertTrue(request.mDelayed);
        assertEquals(ScrollCompletion.Outcome.COMPLETED, request.mOutcome);
        mActivity.getScenario().onActivity(new VerifyLateFrame(gallery));
    }

    private static final class LateFrame extends RecyclerView.OnScrollListener
            implements ActivityScenario.ActivityAction<HarnessActivity>, ScrollCompletion {
        private static final int POSITION = 19;
        private final Setup mGallery;
        private final CountDownLatch mFinished = new CountDownLatch(1);
        private boolean mDelayed;
        private ScrollCompletion.Outcome mOutcome;
        private long mTileStart;

        LateFrame(final Setup gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final View first = mGallery.mLayout.findViewByPosition(0);
            final int extent = mGallery.mVertical ? first.getHeight() : first.getWidth();
            mTileStart = (long) POSITION * (extent + 2);
            mGallery.mHost.addOnScrollListener(this);
            assertTrue(mGallery.mLayout.smoothScrollToPosition(POSITION, this));
        }

        @Override
        public void onScrolled(final RecyclerView host, final int dx, final int dy) {
            final long progress =
                    mGallery.mReverse
                            ? -mGallery.mLayout.getScrollOffsetPixels()
                            : mGallery.mLayout.getScrollOffsetPixels();
            if (progress < mTileStart - 900) return;
            host.removeOnScrollListener(this);
            mDelayed = true;
            // Delay this rendering frame long enough for an unchecked interim seek to cross the
            // tile.
            SystemClock.sleep(320);
        }

        @Override
        public void onFinished(final ScrollCompletion.Outcome outcome) {
            mOutcome = outcome;
            mFinished.countDown();
        }
    }

    private static final class VerifyLateFrame
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Setup mGallery;

        VerifyLateFrame(final Setup gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertEquals(RecyclerView.SCROLL_STATE_IDLE, mGallery.mHost.getScrollState());
            final View target = mGallery.mLayout.findViewByPosition(LateFrame.POSITION);
            assertNotNull(target);
            if (mGallery.mReverse) {
                final int expected =
                        mGallery.mVertical
                                ? mGallery.mHost.getPaddingTop()
                                : mGallery.mHost.getPaddingLeft();
                assertEquals(expected, mGallery.mVertical ? target.getTop() : target.getLeft());
            } else if (mGallery.mVertical) {
                assertEquals(
                        mGallery.mHost.getHeight() - mGallery.mHost.getPaddingBottom(),
                        target.getBottom());
            } else {
                assertEquals(
                        mGallery.mHost.getWidth() - mGallery.mHost.getPaddingRight(),
                        target.getRight());
            }
        }
    }

    private void checkAxis(final boolean vertical) throws InterruptedException {
        final Setup setup = new Setup(vertical);
        mActivity.getScenario().onActivity(setup);
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mActivity.getScenario().onActivity(new Request(setup));
        assertTrue("two completion callbacks", setup.mDone.await(8, TimeUnit.SECONDS));
        mActivity.getScenario().onActivity(new Verify(setup));
    }

    private static final class Setup implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final boolean mVertical;
        private final boolean mReverse;
        private final Rows mRows = new Rows();
        private final CountDownLatch mDone = new CountDownLatch(2);
        private final List<String> mEvents = new ArrayList<>();
        private PatternLayoutManager mLayout;
        private RecyclerView mHost;

        Setup(final boolean vertical) {
            this(vertical, false);
        }

        Setup(final boolean vertical, final boolean reverse) {
            mVertical = vertical;
            mReverse = reverse;
        }

        @Override
        public void perform(final HarnessActivity a) {
            final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
            final GridPatternGroupDefinition group =
                    new GridPatternGroupDefinition(mVertical, Collections.singletonList(tile));
            mLayout =
                    new PatternLayoutManager(
                            mVertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                            2,
                            1f,
                            Collections.singletonList(group));
            mHost = new RecyclerView(a);
            mHost.setPadding(5, 3, 7, 9);
            mHost.setItemAnimator(null);
            mLayout.setReverseLayout(mReverse);
            mHost.setLayoutManager(mLayout);
            mHost.setAdapter(mRows);
            final FrameLayout screen = new FrameLayout(a);
            screen.addView(mHost, new FrameLayout.LayoutParams(320, 300));
            a.setContentView(screen);
        }
    }

    private static final class Request implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Setup mSetup;

        Request(final Setup setup) {
            mSetup = setup;
        }

        @Override
        public void perform(final HarnessActivity a) {
            assertTrue(mSetup.mLayout.smoothScrollToPosition(30, new Receipt(mSetup, "old")));
            assertTrue(mSetup.mLayout.smoothScrollToPosition(4, new Receipt(mSetup, "moved")));
            mSetup.mRows.mCount++;
            mSetup.mRows.notifyItemInserted(0);
        }
    }

    private static final class Verify implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Setup mSetup;

        Verify(final Setup setup) {
            mSetup = setup;
        }

        @Override
        public void perform(final HarnessActivity a) {
            assertEquals(Arrays.asList("old REPLACED", "moved COMPLETED"), mSetup.mEvents);
            assertEquals(RecyclerView.SCROLL_STATE_IDLE, mSetup.mHost.getScrollState());
            final View tile = mSetup.mLayout.findViewByPosition(5);
            assertNotNull(tile);
            final int end = mSetup.mVertical ? tile.getBottom() : tile.getRight();
            final int viewportEnd =
                    mSetup.mVertical ? mSetup.mHost.getHeight() - 9 : mSetup.mHost.getWidth() - 7;
            assertEquals(viewportEnd, end);
        }
    }

    private static final class Receipt implements ScrollCompletion {
        private final Setup mSetup;
        private final String mName;

        Receipt(final Setup setup, final String name) {
            mSetup = setup;
            mName = name;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mSetup.mEvents.add(mName + " " + outcome.name());
            mSetup.mDone.countDown();
        }
    }

    private static final class Rows extends RecyclerView.Adapter<Holder> {
        private int mCount = 50;

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {}
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View item) {
            super(item);
        }
    }
}
