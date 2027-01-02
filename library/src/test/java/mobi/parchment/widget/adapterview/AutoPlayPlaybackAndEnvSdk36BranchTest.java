// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * SDK 36 branch coverage for {@link SystemEnvironmentHub}, {@link CarouselAutoPlayController}
 * callbacks, and {@link ActivePlaybackFocusController} watch paths.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class AutoPlayPlaybackAndEnvSdk36BranchTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @Test
    public void androidEnvironmentSourceSdk36ArrNullResourcesAndServiceFallbacks() {
        final View attachedHost = new View(mActivity);
        mRoot.addView(attachedHost);
        final SystemEnvironmentHub attachedHub = SystemEnvironmentHub.create(attachedHost);
        final AtomicInteger hubSignals = new AtomicInteger();
        final SystemEnvironmentHub.Subscription sub = attachedHub.subscribe(hubSignals::addAndGet);
        attachedHub.attach();
        attachedHub.attach(); // Already attached guard.

        // SDK 36 hits Api36Display.hasArrSupport(display) with non-null display!
        attachedHub.hasArrSupport();
        attachedHub.isFixedRateTelevision();
        attachedHub.prefersOutlineMasks();
        assertTrue(attachedHub.displayDensity() > 0f);
        attachedHub.displayRefreshRateHz();

        // Trigger registered ContentObserver for ANIMATOR_DURATION_SCALE -> ReducedMotionObserver!
        final Uri scaleUri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
        if (scaleUri != null) {
            Settings.Global.putFloat(
                    mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
            final Collection<ContentObserver> observers =
                    shadowOf(mActivity.getContentResolver()).getContentObservers(scaleUri);
            for (final ContentObserver observer : observers) {
                observer.onChange(false);
            }
            Settings.Global.putFloat(
                    mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        }

        // AccessibilityManager spoken-service and touch-exploration branches.
        final AccessibilityManager am =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (am != null) {
            shadowOf(am).setEnabled(true);
            shadowOf(am).setEnabledAccessibilityServiceList(Collections.emptyList());
            attachedHub.refreshAccessibility();
            assertFalse(attachedHub.isTalkBackActive());

            final AccessibilityServiceInfo spoken = new AccessibilityServiceInfo();
            spoken.feedbackType = AccessibilityServiceInfo.FEEDBACK_SPOKEN;
            shadowOf(am).setEnabledAccessibilityServiceList(Collections.singletonList(spoken));
            attachedHub.refreshAccessibility();
            assertTrue(attachedHub.isTalkBackActive());

            shadowOf(am).setTouchExplorationEnabled(true);
            attachedHub.refreshAccessibility();
            assertTrue(attachedHub.isTalkBackActive());

            shadowOf(am).setTouchExplorationEnabled(false);
            shadowOf(am).setEnabled(false);
        }

        attachedHub.onDisplayChanged();
        attachedHub.onConfigurationChanged();
        attachedHub.detach();
        attachedHub.detach(); // Already detached guard.
        sub.close();
        sub.close(); // Idempotent close guard.

        // Detached host with null resources falls back to app context resources.
        final View nullResourcesHost =
                new View(mActivity) {
                    @Override
                    public Resources getResources() {
                        return null;
                    }
                };
        final SystemEnvironmentHub fallbackHub = SystemEnvironmentHub.create(nullResourcesHost);
        assertFalse(fallbackHub.hasArrSupport());
        assertTrue(fallbackHub.displayDensity() > 0f);
        assertEquals(0f, fallbackHub.displayRefreshRateHz(), 0f);

        // Context returning null appContext hits null-manager & null-context guards.
        final Context nullAppCtx =
                new ContextWrapper(mActivity) {
                    @Override
                    public Context getApplicationContext() {
                        return null;
                    }
                };
        final View isolatedView =
                new View(nullAppCtx) {
                    @Override
                    public Resources getResources() {
                        return null;
                    }
                };
        final SystemEnvironmentHub isolatedHub = SystemEnvironmentHub.create(isolatedView);
        assertFalse(isolatedHub.isTalkBackActive());
        assertFalse(isolatedHub.prefersOutlineMasks());
        assertEquals(1f, isolatedHub.displayDensity(), 0f);
        isolatedHub.attach();
        isolatedHub.detach();

        // Context whose getSystemService returns wrong type or throws hits catch & instanceof.
        final Context throwingAppCtx =
                new ContextWrapper(mActivity) {
                    @Override
                    public Context getApplicationContext() {
                        return this;
                    }

                    @Override
                    public Object getSystemService(final String name) {
                        if (Context.ACCESSIBILITY_SERVICE.equals(name)) {
                            throw new SecurityException("denied");
                        }
                        if (Context.DISPLAY_SERVICE.equals(name)) {
                            return "not-a-display-manager";
                        }
                        if (Context.ACTIVITY_SERVICE.equals(name)) {
                            throw new SecurityException("denied");
                        }
                        return super.getSystemService(name);
                    }
                };
        final SystemEnvironmentHub throwingHub =
                SystemEnvironmentHub.create(new View(throwingAppCtx));
        assertFalse(throwingHub.isTalkBackActive());
        assertFalse(throwingHub.prefersOutlineMasks());

        // TV uiMode branch on a custom Resources configuration.
        final Configuration tvConfig =
                new Configuration(mActivity.getResources().getConfiguration());
        tvConfig.uiMode = Configuration.UI_MODE_TYPE_TELEVISION;
        final Context tvContext = mActivity.createConfigurationContext(tvConfig);
        final SystemEnvironmentHub tvHub = SystemEnvironmentHub.create(new View(tvContext));
        assertTrue(tvHub.prefersOutlineMasks());
        assertTrue(tvHub.isFixedRateTelevision());
    }

    @Test
    public void systemEnvironmentHubDetachedSignalsAndInvalidMetricsBranches() {
        final MutableEnvSource source = new MutableEnvSource();
        final SystemEnvironmentHub hub = new SystemEnvironmentHub(source);

        final AtomicInteger changes = new AtomicInteger();
        final SystemEnvironmentHub.Subscription sub = hub.subscribe(changes::addAndGet);

        // Detached state: queries fall through directly; invalid metrics normalized.
        source.mRefreshHz = Float.NaN;
        source.mDensity = 0f;
        assertEquals(0f, hub.displayRefreshRateHz(), 0f);
        assertEquals(1f, hub.displayDensity(), 0f);
        assertFalse(hub.isReducedMotion());
        assertFalse(hub.isTalkBackActive());
        hub.refreshReducedMotion();
        hub.refreshAccessibility();
        hub.onDisplayChanged();
        hub.onConfigurationChanged();

        // Attach -> triggers initial snapshot & observing.
        hub.attach();
        assertNotNull(source.mCallback);
        final int before = changes.get();
        // Unchanged signals do not dispatch.
        source.mCallback.onReducedMotionSignalChanged();
        source.mCallback.onAccessibilitySignalChanged();
        source.mCallback.onDisplaySignalChanged();
        assertEquals(before, changes.get());

        // Changed signals dispatch masks.
        source.mReducedMotion = true;
        source.mCallback.onReducedMotionSignalChanged();
        source.mTalkBack = true;
        source.mCallback.onAccessibilitySignalChanged();
        source.mRefreshHz = 120f;
        source.mDensity = 2.5f;
        source.mCallback.onDisplaySignalChanged();
        assertTrue(changes.get() > before);

        // Configuration change updates cached values & normalizes negative/infinite metrics.
        source.mReducedMotion = false;
        source.mTalkBack = false;
        source.mRefreshHz = -1f;
        source.mDensity = Float.POSITIVE_INFINITY;
        hub.onConfigurationChanged();
        assertEquals(0f, hub.displayRefreshRateHz(), 0f);
        assertEquals(1f, hub.displayDensity(), 0f);

        // Detach -> callbacks while detached early-return.
        hub.detach();
        final int afterDetach = changes.get();
        source.mReducedMotion = true;
        source.mCallback.onReducedMotionSignalChanged();
        source.mCallback.onAccessibilitySignalChanged();
        source.mCallback.onDisplaySignalChanged();
        assertEquals(afterDetach, changes.get());

        sub.close();
    }

    @Test
    public void carouselAutoPlayHostCallbacksLiveAndPostDetachBranches() {
        final CapturingHorizontalListView host = new CapturingHorizontalListView(mActivity);
        final SharedTestViews.HorizontalListView otherHost =
                new SharedTestViews.HorizontalListView(mActivity);
        host.setAdapter(new SharedTestAdapters.FixedExtentRows(6, 120, 80));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 240, 120);
        shadowOf(Looper.getMainLooper()).idle();
        ParchmentViewTestFixtures.makeWindowVisible(host);
        ParchmentViewTestFixtures.layoutExactly(host, 240, 120);

        final long[] now = {1_000L};
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(() -> now[0]);
        final AtomicInteger progressCalls = new AtomicInteger();
        final CarouselAutoPlayController.OnAutoPlayProgressListener progressListener =
                (pos, frac) -> progressCalls.incrementAndGet();
        controller.setOnAutoPlayProgressListener(progressListener);
        controller.setOnAutoPlayProgressListener(progressListener); // Same-listener short-circuit.
        controller.setIntervalMillis(500L);
        controller.attach(host);

        assertFalse(host.mCapturedScrollListeners.isEmpty());
        final Object rawCallbacks =
                host.mCapturedScrollListeners.get(host.mCapturedScrollListeners.size() - 1);

        final Runnable runnable = (Runnable) rawCallbacks;
        final View.OnAttachStateChangeListener attachCb =
                (View.OnAttachStateChangeListener) rawCallbacks;
        final OnScrollListener scrollCb = (OnScrollListener) rawCallbacks;
        final View.OnLayoutChangeListener layoutCb = (View.OnLayoutChangeListener) rawCallbacks;
        final ViewTreeObserver.OnWindowFocusChangeListener winFocusCb =
                (ViewTreeObserver.OnWindowFocusChangeListener) rawCallbacks;
        final ViewTreeObserver.OnGlobalFocusChangeListener globalFocusCb =
                (ViewTreeObserver.OnGlobalFocusChangeListener) rawCallbacks;
        final ViewTreeObserver.OnPreDrawListener preDrawCb =
                (ViewTreeObserver.OnPreDrawListener) rawCallbacks;
        final SystemEnvironmentHub.Listener envCb = (SystemEnvironmentHub.Listener) rawCallbacks;
        final ScrollCompletion completionCb = (ScrollCompletion) rawCallbacks;

        // Live branches: wrong host ignored, non-matching env mask ignored, preDraw hidden/visible.
        scrollCb.onScrollItemsChanged(otherHost, ScrollItemState.EMPTY);
        scrollCb.onScrolled(otherHost, 12);
        scrollCb.onScrollStateChanged(otherHost, ScrollState.dragging);
        envCb.onEnvironmentChanged(SystemEnvironmentHub.CHANGE_DISPLAY);
        envCb.onEnvironmentChanged(SystemEnvironmentHub.CHANGE_REDUCED_MOTION);
        winFocusCb.onWindowFocusChanged(false);
        assertTrue(preDrawCb.onPreDraw());
        winFocusCb.onWindowFocusChanged(true);
        host.setVisibility(View.INVISIBLE);
        assertTrue(preDrawCb.onPreDraw());
        host.setVisibility(View.VISIBLE);
        assertTrue(preDrawCb.onPreDraw());

        // Focus, scroll state, and programmatic advance completion branches while attached.
        final View child0 = host.getChildAt(0);
        globalFocusCb.onGlobalFocusChanged(null, child0);
        globalFocusCb.onGlobalFocusChanged(child0, null);
        scrollCb.onScrollStateChanged(host, ScrollState.dragging);
        scrollCb.onScrolled(host, 20);
        scrollCb.onScrollStateChanged(host, ScrollState.idle);
        scrollCb.onScrollItemsChanged(host, host.getScrollItemState());
        layoutCb.onLayoutChange(host, 0, 0, 240, 120, 0, 0, 240, 120);
        now[0] += 600L;
        runnable.run();
        completionCb.onFinished(ScrollCompletion.Outcome.COMPLETED);
        completionCb.onFinished(ScrollCompletion.Outcome.INTERRUPTED);
        attachCb.onViewDetachedFromWindow(host);
        attachCb.onViewAttachedToWindow(host);

        // Detach nulls mController on HostCallbacks -> every callback hits mController == null!
        controller.detach();
        runnable.run();
        attachCb.onViewAttachedToWindow(host);
        attachCb.onViewDetachedFromWindow(host);
        scrollCb.onScrollItemsChanged(host, ScrollItemState.EMPTY);
        scrollCb.onScrolled(host, 10);
        scrollCb.onScrollStateChanged(host, ScrollState.idle);
        layoutCb.onLayoutChange(host, 0, 0, 10, 10, 0, 0, 0, 0);
        winFocusCb.onWindowFocusChanged(true);
        globalFocusCb.onGlobalFocusChanged(null, null);
        assertTrue(preDrawCb.onPreDraw());
        envCb.onEnvironmentChanged(SystemEnvironmentHub.CHANGE_TALKBACK);
        completionCb.onFinished(ScrollCompletion.Outcome.COMPLETED);
        assertTrue(progressCalls.get() >= 0);
    }

    @Test
    public void activePlaybackFocusWatchAndVelocityBranches() {
        final CapturingVerticalListView host = new CapturingVerticalListView(mActivity);
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> otherHost =
                new SharedTestViews.VerticalListView<>(mActivity);
        host.setAdapter(new SharedTestAdapters.FixedExtentRows(8, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);
        shadowOf(Looper.getMainLooper()).idle();
        ParchmentViewTestFixtures.makeWindowVisible(host);
        ParchmentViewTestFixtures.layoutExactly(host, 200, 300);

        final AtomicInteger emissions = new AtomicInteger();
        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.2f)
                        .dwellMillis(0L)
                        .preferFocusedItem(true)
                        .maxScrollVelocityPxPerSec(500f)
                        .build();
        final ActivePlaybackFocusController controller =
                ActivePlaybackFocusController.observe(
                        host,
                        config,
                        (pos, id) -> pos != 1,
                        (activePos, activeId, nextPos, nextId, tooFast) ->
                                emissions.incrementAndGet());

        assertFalse(host.mCapturedScrollListeners.isEmpty());
        final Object rawWatch =
                host.mCapturedScrollListeners.get(host.mCapturedScrollListeners.size() - 1);
        final View.OnAttachStateChangeListener attachWatch =
                (View.OnAttachStateChangeListener) rawWatch;
        final OnScrollListener scrollWatch = (OnScrollListener) rawWatch;
        final ViewTreeObserver.OnPreDrawListener preDrawWatch =
                (ViewTreeObserver.OnPreDrawListener) rawWatch;
        final ViewTreeObserver.OnGlobalLayoutListener layoutWatch =
                (ViewTreeObserver.OnGlobalLayoutListener) rawWatch;
        final ViewTreeObserver.OnGlobalFocusChangeListener focusWatch =
                (ViewTreeObserver.OnGlobalFocusChangeListener) rawWatch;

        // Wrong host guards in Watch.
        attachWatch.onViewAttachedToWindow(otherHost);
        attachWatch.onViewDetachedFromWindow(otherHost);
        scrollWatch.onScrolled(otherHost, 10);
        scrollWatch.onScrollStateChanged(otherHost, ScrollState.idle);

        // Evaluate, preDraw cache hit, focus watch, velocity accumulation & overflow & timeout.
        controller.evaluateNow();
        assertTrue(preDrawWatch.onPreDraw());
        layoutWatch.onGlobalLayout();
        focusWatch.onGlobalFocusChanged(null, host.getChildAt(0));

        // Same-ms accumulation, Integer.MIN_VALUE displacement, zero displacement, idle reset.
        scrollWatch.onScrolled(host, 0);
        scrollWatch.onScrolled(host, 40);
        scrollWatch.onScrolled(host, 40);
        scrollWatch.onScrolled(host, Integer.MIN_VALUE);
        assertTrue(controller.isScrollingTooFast());
        scrollWatch.onScrollStateChanged(host, ScrollState.dragging);
        scrollWatch.onScrollStateChanged(host, ScrollState.idle);
        assertFalse(controller.isScrollingTooFast());

        // Advance time beyond VELOCITY_IDLE_TIMEOUT_MS (300ms) -> hits dt >= timeout branch.
        scrollWatch.onScrolled(host, 10);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        scrollWatch.onScrolled(host, 10);
        scrollWatch.onScrollStateChanged(host, ScrollState.idle);

        // Hide first child and evaluate, then detach/reattach via Watch, then close with state.
        final View firstChild = host.getChildAt(0);
        if (firstChild != null) {
            firstChild.setVisibility(View.INVISIBLE);
            controller.evaluateNow();
            firstChild.setVisibility(View.VISIBLE);
        }
        controller.evaluateNow();
        assertTrue(controller.getActivePosition() != AdapterView.INVALID_POSITION);
        attachWatch.onViewDetachedFromWindow(host);
        attachWatch.onViewAttachedToWindow(host);
        controller.evaluateNow();

        final int beforeClose = emissions.get();
        controller.close();
        assertTrue(emissions.get() > beforeClose);
        // Post-close calls hit mClosed guards.
        controller.close();
        controller.onScrolledInternal(10);
        controller.onScrollStateChangedInternal(ScrollState.idle);
        controller.onPreDraw();
        controller.attach();
        assertEquals(AdapterView.INVALID_POSITION, controller.getActivePosition());
        assertEquals(AdapterView.INVALID_ROW_ID, controller.getActiveStableId());
        assertEquals(AdapterView.INVALID_POSITION, controller.getNextCandidatePosition());
        assertEquals(AdapterView.INVALID_ROW_ID, controller.getNextCandidateStableId());
    }

    private static final class MutableEnvSource implements SystemEnvironmentHub.EnvironmentSource {
        boolean mReducedMotion;
        boolean mTalkBack;
        boolean mArr;
        boolean mLowRam;
        boolean mTv;
        float mRefreshHz = 60f;
        float mDensity = 1f;
        SystemEnvironmentHub.SignalCallback mCallback;

        @Override
        public boolean usesProcessLocalAnimatorCheck() {
            return false;
        }

        @Override
        public boolean queryReducedMotion() {
            return mReducedMotion;
        }

        @Override
        public boolean queryTalkBackActive() {
            return mTalkBack;
        }

        @Override
        public boolean queryHasArrSupport() {
            return mArr;
        }

        @Override
        public boolean queryLowRamDevice() {
            return mLowRam;
        }

        @Override
        public boolean queryIsTelevision() {
            return mTv;
        }

        @Override
        public float queryDisplayRefreshRateHz() {
            return mRefreshHz;
        }

        @Override
        public float queryDisplayDensity() {
            return mDensity;
        }

        @Override
        public boolean attach(final SystemEnvironmentHub.SignalCallback callback) {
            mCallback = callback;
            return true;
        }

        @Override
        public void detach() {}
    }

    private static final class CapturingHorizontalListView
            extends SharedTestViews.HorizontalListView {
        final List<OnScrollListener> mCapturedScrollListeners = new ArrayList<>();

        CapturingHorizontalListView(final Context context) {
            super(context);
        }

        @Override
        public void addOnScrollListener(final OnScrollListener listener) {
            mCapturedScrollListeners.add(listener);
            super.addOnScrollListener(listener);
        }
    }

    private static final class CapturingVerticalListView
            extends SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> {
        final List<OnScrollListener> mCapturedScrollListeners = new ArrayList<>();

        CapturingVerticalListView(final Context context) {
            super(context);
        }

        @Override
        public void addOnScrollListener(final OnScrollListener listener) {
            mCapturedScrollListeners.add(listener);
            super.addOnScrollListener(listener);
        }
    }
}
