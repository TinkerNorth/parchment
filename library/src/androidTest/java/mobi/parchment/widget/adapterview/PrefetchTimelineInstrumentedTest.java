// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.Choreographer;
import android.view.View;
import androidx.annotation.RequiresApi;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 33)
@RequiresApi(33)
public final class PrefetchTimelineInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void postTraversalWorkCarriesThePreferredDeadlineCappedAtTheNextCallback()
            throws Exception {
        final Comparison comparison = new Comparison();
        mRule.getScenario().onActivity(comparison);
        assertTrue(comparison.mPosted.await(5, TimeUnit.SECONDS));
        final Field field = AdjacentPrefetch.class.getDeclaredField("mDeadline");
        field.setAccessible(true);
        assertEquals(comparison.mExpected, field.getLong(comparison.mView.mPrefetch));
    }

    private static final class Comparison
            implements ActivityAction<HarnessActivity>, Choreographer.VsyncCallback {
        private final CountDownLatch mPosted = new CountDownLatch(1);
        private ProbeView mView;
        private long mExpected;

        @Override
        public void perform(final HarnessActivity activity) {
            mView = new ProbeView(activity, mPosted);
            activity.setContentView(mView);
            Choreographer.getInstance().postVsyncCallback(this);
            mView.mPrefetch.schedule(8);
        }

        @Override
        public void onVsync(final Choreographer.FrameData frame) {
            mExpected =
                    AdjacentPrefetch.deadline(
                            frame.getFrameTimeNanos(),
                            mView.getDisplay().getRefreshRate(),
                            frame.getPreferredFrameTimeline().getDeadlineNanos());
        }
    }

    private static final class ProbeView extends View {
        private final CountDownLatch mPosted;
        private final AdjacentPrefetch mPrefetch;

        private ProbeView(final Context context, final CountDownLatch posted) {
            super(context);
            mPosted = posted;
            mPrefetch = AdjacentPrefetch.create(this, null);
        }

        @Override
        public boolean post(final Runnable action) {
            if (action != mPrefetch) return super.post(action);
            mPosted.countDown();
            return true;
        }
    }
}
