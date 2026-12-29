// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class PreDrawTelemetryThrottleTest {
    @Test
    public void mergesForcedRedrawsAndClearsPendingBeforeRendering() {
        final QueueView target = new QueueView();
        final Status status = new Status();
        status.schedule(target, false);
        status.schedule(target, true);
        status.schedule(target, false);
        assertThat(target.mPosts).isEqualTo(1);
        assertThat(status.isPending()).isTrue();
        assertThat(status.mRenders).isEmpty();
        target.dispatch();
        assertThat(status.mRenders).containsExactly(true);
        status.schedule(target, false);
        target.dispatch();
        assertThat(status.mRenders).containsExactly(true, false);
    }

    @Test
    public void cancellationRemovesCallbackAndRejectedPostsDoNotRetainForceOrBlockRetry() {
        final QueueView target = new QueueView();
        final Status status = new Status();
        status.schedule(target, true);
        final Runnable stale = target.mCallback;
        status.cancel();
        assertThat(target.mCallback).isNull();
        assertThat(status.isPending()).isFalse();
        stale.run();
        assertThat(status.mRenders).isEmpty();
        target.mAccept = false;
        status.schedule(target, true);
        assertThat(status.isPending()).isFalse();
        target.mAccept = true;
        status.schedule(target, false);
        target.dispatch();
        assertThat(status.mRenders).containsExactly(false);
    }

    private static final class Status extends PreDrawTelemetryThrottle {
        private final List<Boolean> mRenders = new ArrayList<>();

        @Override
        protected void render(final boolean force) {
            assertThat(isPending()).isFalse();
            mRenders.add(force);
        }
    }

    private static final class QueueView extends View {
        private Runnable mCallback;
        private boolean mAccept = true;
        private int mPosts;

        private QueueView() {
            super(RuntimeEnvironment.getApplication());
        }

        @Override
        public boolean post(final Runnable callback) {
            mPosts++;
            if (mAccept) {
                mCallback = callback;
            }
            return mAccept;
        }

        @Override
        public boolean removeCallbacks(final Runnable callback) {
            assertThat(callback).isSameAs(mCallback);
            mCallback = null;
            return true;
        }

        private void dispatch() {
            final Runnable callback = mCallback;
            mCallback = null;
            callback.run();
        }
    }
}
