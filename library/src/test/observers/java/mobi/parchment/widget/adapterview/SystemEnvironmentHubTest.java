// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class SystemEnvironmentHubTest {

    @Test
    public void outlinePreferenceSeparatesDeviceMemoryFromDisplayChanges() {
        final FakeEnvironmentSource source = new FakeEnvironmentSource();
        source.mHasArrSupport = true;
        source.mIsTelevision = true;
        final SystemEnvironmentHub hub = new SystemEnvironmentHub(source);
        hub.attach();
        assertThat(hub.prefersOutlineMasks()).isTrue();
        assertThat(source.mLowRamQueries).isZero();
        source.mIsTelevision = false;
        source.mCallback.onDisplaySignalChanged();
        assertThat(hub.prefersOutlineMasks()).isFalse();
        hub.onConfigurationChanged();
        assertThat(hub.prefersOutlineMasks()).isFalse();
        assertThat(source.mLowRamQueries).isEqualTo(1);
        hub.detach();

        final FakeEnvironmentSource handheld = new FakeEnvironmentSource();
        handheld.mLowRam = true;
        final SystemEnvironmentHub lowRam = new SystemEnvironmentHub(handheld);
        assertThat(lowRam.prefersOutlineMasks()).isTrue();
        assertThat(lowRam.prefersOutlineMasks()).isTrue();
        assertThat(handheld.mLowRamQueries).isEqualTo(1);
    }

    @Test
    public void hotPathReadsPerformZeroAdditionalQueriesAfterAttachAndInvalidateOnPush() {
        final FakeEnvironmentSource source = new FakeEnvironmentSource();
        source.mProcessLocalAnimator = false;
        source.mReducedMotion = false;
        source.mTalkBack = false;
        source.mIsTelevision = true;
        source.mHasArrSupport = false;
        source.mRefreshRateHz = 60f;
        source.mDensity = 2f;

        final SystemEnvironmentHub hub = new SystemEnvironmentHub(source);
        final List<Integer> changes = new ArrayList<>();
        final SystemEnvironmentHub.Subscription sub = hub.subscribe(changes::add);

        hub.attach();
        hub.attach(); // Idempotent.
        assertThat(source.mAttachCount).isEqualTo(1);
        final int reducedAfterAttach = source.mReducedMotionQueries;
        final int talkBackAfterAttach = source.mTalkBackQueries;
        final int displayAfterAttach = source.mRefreshRateQueries;

        // 1,000 hot-path reads must perform ZERO IPC queries!
        for (int i = 0; i < 1_000; i++) {
            assertThat(hub.isReducedMotion()).isFalse();
            assertThat(hub.isTalkBackActive()).isFalse();
            assertThat(hub.isFixedRateTelevision()).isTrue();
            assertThat(hub.hasArrSupport()).isFalse();
            assertThat(hub.displayRefreshRateHz()).isEqualTo(60f);
            assertThat(hub.displayDensity()).isEqualTo(2f);
        }
        assertThat(source.mReducedMotionQueries).isEqualTo(reducedAfterAttach);
        assertThat(source.mTalkBackQueries).isEqualTo(talkBackAfterAttach);
        assertThat(source.mRefreshRateQueries).isEqualTo(displayAfterAttach);

        // No-op push does not emit spurious change notifications.
        source.mCallback.onAccessibilitySignalChanged();
        assertThat(changes).isEmpty();

        // Real TalkBack change updates cache and notifies listeners once.
        source.mTalkBack = true;
        source.mCallback.onAccessibilitySignalChanged();
        assertThat(hub.isTalkBackActive()).isTrue();
        assertThat(changes).containsExactly(SystemEnvironmentHub.CHANGE_TALKBACK);

        // Real reduced-motion change updates cache and notifies listeners.
        source.mReducedMotion = true;
        source.mCallback.onReducedMotionSignalChanged();
        assertThat(hub.isReducedMotion()).isTrue();
        assertThat(changes)
                .containsExactly(
                        SystemEnvironmentHub.CHANGE_TALKBACK,
                        SystemEnvironmentHub.CHANGE_REDUCED_MOTION);

        // Display refresh switch to 50 Hz PAL notifies CHANGE_DISPLAY.
        source.mRefreshRateHz = 50f;
        source.mCallback.onDisplaySignalChanged();
        assertThat(hub.displayRefreshRateHz()).isEqualTo(50f);
        assertThat(changes)
                .containsExactly(
                        SystemEnvironmentHub.CHANGE_TALKBACK,
                        SystemEnvironmentHub.CHANGE_REDUCED_MOTION,
                        SystemEnvironmentHub.CHANGE_DISPLAY);

        // Enabling ARR flips isFixedRateTelevision() to false.
        source.mHasArrSupport = true;
        hub.onDisplayChanged();
        assertThat(hub.hasArrSupport()).isTrue();
        assertThat(hub.isFixedRateTelevision()).isFalse();

        // Detach unregisters cleanly and ignores late callbacks.
        hub.detach();
        hub.detach(); // Idempotent.
        assertThat(source.mDetachCount).isEqualTo(1);
        final int beforeLate = changes.size();
        source.mTalkBack = false;
        if (source.mCallback != null) {
            source.mCallback.onAccessibilitySignalChanged();
        }
        assertThat(changes).hasSize(beforeLate);

        sub.close();
        assertThat(hub.subscriberCount()).isZero();
    }

    @Test
    public void processLocalAnimatorCheckOnApi26PlusReadsLiveWithoutObserverChurn() {
        final FakeEnvironmentSource source = new FakeEnvironmentSource();
        source.mProcessLocalAnimator = true;
        source.mReducedMotion = false;
        final SystemEnvironmentHub hub = new SystemEnvironmentHub(source);
        hub.attach();

        assertThat(hub.isReducedMotion()).isFalse();
        source.mReducedMotion = true;
        assertThat(hub.isReducedMotion()).isTrue();
        hub.detach();
    }

    @Test
    public void midDispatchUnsubscribeSkipsClosedListenerImmediately() {
        final FakeEnvironmentSource source = new FakeEnvironmentSource();
        final SystemEnvironmentHub hub = new SystemEnvironmentHub(source);
        final SystemEnvironmentHub.Subscription[] secondHolder =
                new SystemEnvironmentHub.Subscription[1];
        final int[] secondCalls = new int[1];

        hub.subscribe(mask -> {
            if (secondHolder[0] != null) {
                secondHolder[0].close();
            }
        });
        secondHolder[0] = hub.subscribe(mask -> secondCalls[0]++);

        hub.attach();
        source.mTalkBack = true;
        source.mCallback.onAccessibilitySignalChanged();
        assertThat(secondCalls[0]).isZero();
        assertThat(hub.subscriberCount()).isEqualTo(1);
    }

    private static final class FakeEnvironmentSource
            implements SystemEnvironmentHub.EnvironmentSource {
        boolean mProcessLocalAnimator;
        boolean mReducedMotion;
        boolean mTalkBack;
        boolean mHasArrSupport;
        boolean mIsTelevision;
        boolean mLowRam;
        int mLowRamQueries;
        float mRefreshRateHz = 60f;
        float mDensity = 1f;

        int mReducedMotionQueries;
        int mTalkBackQueries;
        int mRefreshRateQueries;
        int mAttachCount;
        int mDetachCount;
        SystemEnvironmentHub.SignalCallback mCallback;

        @Override
        public boolean usesProcessLocalAnimatorCheck() {
            return mProcessLocalAnimator;
        }

        @Override
        public boolean queryReducedMotion() {
            mReducedMotionQueries++;
            return mReducedMotion;
        }

        @Override
        public boolean queryTalkBackActive() {
            mTalkBackQueries++;
            return mTalkBack;
        }

        @Override
        public boolean queryHasArrSupport() {
            return mHasArrSupport;
        }

        @Override
        public boolean queryLowRamDevice() {
            mLowRamQueries++;
            return mLowRam;
        }

        @Override
        public boolean queryIsTelevision() {
            return mIsTelevision;
        }

        @Override
        public float queryDisplayRefreshRateHz() {
            mRefreshRateQueries++;
            return mRefreshRateHz;
        }

        @Override
        public float queryDisplayDensity() {
            return mDensity;
        }

        @Override
        public boolean attach(final SystemEnvironmentHub.SignalCallback callback) {
            mAttachCount++;
            mCallback = callback;
            return true;
        }

        @Override
        public void detach() {
            mDetachCount++;
            mCallback = null;
        }
    }
}
