// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver.OnDrawListener;
import android.widget.Adapter;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.SolidColourAdapter;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 33)
public final class PrefetchTimelineInstrumentedTest {
    private static final int VIEWPORT = 128;
    private static final int ROW_HEIGHT = 64;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void postTraversalWorkCarriesThePreferredDeadlineCappedAtTheNextCallback()
            throws Exception {
        final Comparison comparison = new Comparison();
        mRule.getScenario().onActivity(comparison);
        final RecordingRecycler recycler = comparison.mView.mRecycler;
        assertTrue(
                "the adjacent row must reach the recycler",
                recycler.mReceived.await(5, TimeUnit.SECONDS));
        assertTrue(
                "the host must draw before the adjacent row is offered",
                recycler.mReceivedAfterDraw);
        assertEquals("the first detached row", recycler.mAttachedRows, recycler.mPosition);
        assertEquals(comparison.mExpected, recycler.mDeadline);
    }

    private static final class Comparison
            implements ActivityAction<HarnessActivity>, Choreographer.VsyncCallback {
        private ProbeView mView;
        private long mExpected;

        @Override
        public void perform(final HarnessActivity activity) {
            mView = new ProbeView(activity);
            mView.setAdapter(new SolidColourAdapter(activity, 20, VIEWPORT, ROW_HEIGHT, 0));
            activity.content().addView(mView, VIEWPORT, VIEWPORT);
            mView.getViewTreeObserver().addOnDrawListener(mView.mRecycler);
            Choreographer.getInstance().postVsyncCallback(this);
            mView.mPrefetch.schedule(-VIEWPORT);
        }

        @Override
        public void onVsync(final Choreographer.FrameData frame) {
            final long interval = (long) (1_000_000_000d / mView.getDisplay().getRefreshRate());
            mExpected =
                    Math.min(
                            frame.getFrameTimeNanos() + interval - 1_000_000L,
                            frame.getPreferredFrameTimeline().getDeadlineNanos());
        }
    }

    private static final class ProbeView extends ListView<Adapter> {
        private RecordingRecycler mRecycler;
        private AdjacentPrefetch mPrefetch;

        private ProbeView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new RecordingRecycler();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, mRecycler, layoutAttributes);
            mPrefetch = AdjacentPrefetch.create(this, layout);
            return createAdapterViewInitializer(context, false, mRecycler, layout, true, null, 0);
        }
    }

    private static final class RecordingRecycler extends AdapterViewManager
            implements OnDrawListener {
        private final CountDownLatch mReceived = new CountDownLatch(1);
        private boolean mDrawn;
        private boolean mReceivedAfterDraw;
        private int mAttachedRows;
        private int mPosition;
        private long mDeadline;

        @Override
        public void onDraw() {
            mDrawn = true;
        }

        @Override
        long nanoTime() {
            // Admit the observation even if the instrumentation process misses its frame budget.
            return 0;
        }

        @Override
        boolean prefetch(
                final ViewGroup parent,
                final int position,
                final int width,
                final int height,
                final long deadline) {
            mReceivedAfterDraw = mDrawn;
            mAttachedRows = parent.getChildCount();
            mPosition = position;
            mDeadline = deadline;
            mReceived.countDown();
            return true;
        }
    }
}
