// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class ThermalSignalHubTest {

    private static final long TEN_SECONDS_NANOS = 10_000_000_000L;

    @Test
    public void nestedAndSiblingViewsShareSingleSystemListenersAndEliminateRedundantIpcs() {
        final Object pmKey = new Object();
        final CountingHubSource source = new CountingHubSource();
        source.mThresholds = thresholdsMap(0.72f, 0.88f);
        source.mHeadroom = 0.45f;
        source.mStatus = ThermalGovernor.STATUS_NONE;

        final ThermalGovernor outer = ThermalGovernor.createShared(pmKey, 0, source);
        outer.attach();
        assertThat(source.mStatusRegistrations).isEqualTo(1);
        assertThat(source.mHeadroomRegistrations).isEqualTo(1);
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0).mRefCount).isEqualTo(1);

        final ThermalGovernor[] children = new ThermalGovernor[9];
        for (int i = 0; i < children.length; i++) {
            children[i] = ThermalGovernor.createShared(pmKey, 0, source);
            children[i].attach();
        }
        assertThat(source.mStatusRegistrations).isEqualTo(1);
        assertThat(source.mHeadroomRegistrations).isEqualTo(1);
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0).mRefCount).isEqualTo(10);

        final long t0 = 5_000_000_000L;
        assertThat(outer.update(t0)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        for (int i = 0; i < children.length; i++) {
            assertThat(children[i].update(t0 + (i + 1) * 1_000_000L))
                    .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        }
        assertThat(source.mThresholdCalls).isEqualTo(1);
        assertThat(source.mHeadroomCalls).isEqualTo(1);
        assertThat(source.mStatusCalls).isEqualTo(1);

        // Detaching all nested children keeps the shared listeners alive for outer.
        for (int i = 0; i < children.length; i++) {
            children[i].detach();
        }
        assertThat(source.mStatusUnregistrations).isZero();
        assertThat(source.mHeadroomUnregistrations).isZero();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0).mRefCount).isEqualTo(1);

        // Live push updates outer while detached children remain unaffected.
        source.mStatusObserver.onThermalStatusChanged(ThermalGovernor.STATUS_SEVERE);
        assertThat(outer.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(children[0].tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);

        // Detaching outer drops refCount to 0 and unregisters both system listeners.
        outer.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0)).isNull();
        assertThat(source.mStatusUnregistrations).isEqualTo(1);
        assertThat(source.mHeadroomUnregistrations).isEqualTo(1);
    }

    @Test
    public void joiningChildSynchronouslyInheritsSevereTierWithoutPolling() {
        final Object pmKey = new Object();
        final CountingHubSource source = new CountingHubSource();
        source.mThresholds = thresholdsMap(0.74f, 0.90f);
        source.mHeadroom = 0.92f;
        source.mStatus = ThermalGovernor.STATUS_NONE;

        final ThermalGovernor parent = ThermalGovernor.createShared(pmKey, 0, source);
        parent.attach();
        final long t0 = 1_000_000_000L;
        assertThat(parent.update(t0)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(source.mHeadroomCalls).isEqualTo(1);
        assertThat(source.mStatusCalls).isEqualTo(1);
        assertThat(source.mThresholdCalls).isEqualTo(1);

        // Idle child joins without ever calling update(): inherits SEVERE and thresholds
        // synchronously and notifies its TierListener immediately with zero extra IPCs.
        final int[] tierNotifications = new int[1];
        final ThermalGovernor child = ThermalGovernor.createShared(pmKey, 0, source);
        child.attach(() -> tierNotifications[0]++);
        assertThat(child.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(child.moderateThreshold()).isEqualTo(0.74f);
        assertThat(child.severeThreshold()).isEqualTo(0.90f);
        assertThat(tierNotifications[0]).isEqualTo(1);
        assertThat(source.mHeadroomCalls).isEqualTo(1);
        assertThat(source.mStatusCalls).isEqualTo(1);
        assertThat(source.mThresholdCalls).isEqualTo(1);

        // Subsequent update() inside the rate-limit window performs 0 extra IPCs.
        assertThat(child.update(t0 + 2_000_000L)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(source.mHeadroomCalls).isEqualTo(1);
        assertThat(source.mStatusCalls).isEqualTo(1);

        child.detach();
        parent.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0)).isNull();
    }

    @Test
    public void droppingRefCountToZeroClearsCacheIgnoresLateCallbacksAndRepollsOnReattach() {
        final Object pmKey = new Object();
        final CountingHubSource source = new CountingHubSource();
        source.mHeadroom = 0.91f;

        final ThermalGovernor governor = ThermalGovernor.createShared(pmKey, 0, source);
        governor.attach();
        final ThermalGovernor.HeadroomObserver oldHeadroomObserver = source.mHeadroomObserver;
        final ThermalGovernor.StatusObserver oldStatusObserver = source.mStatusObserver;
        assertThat(governor.update(0L)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(source.mHeadroomCalls).isEqualTo(1);

        governor.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0)).isNull();
        assertThat(source.mHeadroomUnregistrations).isEqualTo(1);
        assertThat(source.mStatusUnregistrations).isEqualTo(1);

        // Late system callbacks delivered after refCount -> 0 are safely ignored.
        oldHeadroomObserver.onHeadroomChanged(0.98f, null);
        oldStatusObserver.onThermalStatusChanged(ThermalGovernor.STATUS_SEVERE);
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0)).isNull();

        // Device cools during detached gap; cold re-attach re-registers and re-polls fresh.
        source.mHeadroom = 0.35f;
        source.mStatus = ThermalGovernor.STATUS_NONE;
        governor.attach();
        assertThat(source.mHeadroomRegistrations).isEqualTo(2);
        assertThat(source.mStatusRegistrations).isEqualTo(2);
        assertThat(governor.update(5_000_000L)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(source.mHeadroomCalls).isEqualTo(2);

        // Old callback from the previous hub instance still cannot pollute the new session.
        oldStatusObserver.onThermalStatusChanged(ThermalGovernor.STATUS_SEVERE);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);

        governor.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmKey, 0)).isNull();
    }

    @Test
    public void synchronousRegisterCallbackReentrantDetachAndExceptionsAreHandledSafely() {
        // 1. Synchronous headroom push during register updates tier and suppresses headroom poll.
        final Object syncKey = new Object();
        final CountingHubSource syncSource = new CountingHubSource();
        syncSource.mSyncHeadroomOnRegister = 0.90f;
        final ThermalGovernor syncGov = ThermalGovernor.createShared(syncKey, 0, syncSource);
        syncGov.attach();
        assertThat(syncGov.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(syncGov.update(0L)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(syncGov.update(TEN_SECONDS_NANOS)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(syncSource.mHeadroomCalls).isZero();
        syncGov.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(syncKey, 0)).isNull();

        // 2. Re-entrant detach inside synchronous register callback rolls back the listener.
        final Object reentrantKey = new Object();
        final CountingHubSource reentrantSource = new CountingHubSource();
        reentrantSource.mSyncHeadroomOnRegister = 0.92f;
        final ThermalGovernor reentrantGov =
                ThermalGovernor.createShared(reentrantKey, 0, reentrantSource);
        reentrantGov.attach(reentrantGov::detach);
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(reentrantKey, 0)).isNull();
        assertThat(reentrantSource.mHeadroomUnregistrations).isEqualTo(1);
        assertThat(reentrantSource.mStatusRegistrations).isZero();

        // 3. SecurityException / RuntimeException across all source hooks degrades cleanly.
        final Object errKey = new Object();
        final CountingHubSource errSource = new CountingHubSource();
        errSource.mThrowOnRegister = new SecurityException("denied");
        errSource.mThrowOnPoll = new RuntimeException("binder dead");
        final ThermalGovernor errGov = ThermalGovernor.createShared(errKey, 0, errSource);
        errGov.attach();
        assertThat(errGov.update(0L)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        errGov.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(errKey, 0)).isNull();
    }

    @Test
    public void distinctPowerManagerAndDeviceIdKeysAreStrictlyIsolated() {
        final Object pmA = new Object();
        final Object pmB = new Object();
        final CountingHubSource sourceA0 = new CountingHubSource();
        final CountingHubSource sourceA2 = new CountingHubSource();
        final CountingHubSource sourceB0 = new CountingHubSource();

        final ThermalGovernor govA0 = ThermalGovernor.createShared(pmA, 0, sourceA0);
        final ThermalGovernor govA2 = ThermalGovernor.createShared(pmA, 2, sourceA2);
        final ThermalGovernor govB0 = ThermalGovernor.createShared(pmB, 0, sourceB0);
        govA0.attach();
        govA2.attach();
        govB0.attach();

        sourceA0.mStatusObserver.onThermalStatusChanged(ThermalGovernor.STATUS_SEVERE);
        assertThat(govA0.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(govA2.tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(govB0.tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);

        govA0.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmA, 0)).isNull();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmA, 2).mRefCount).isEqualTo(1);
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmB, 0).mRefCount).isEqualTo(1);
        assertThat(sourceA0.mStatusUnregistrations).isEqualTo(1);
        assertThat(sourceA2.mStatusUnregistrations).isZero();
        assertThat(sourceB0.mStatusUnregistrations).isZero();

        govA2.detach();
        govB0.detach();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmA, 2)).isNull();
        assertThat(ThermalGovernor.ThermalSignalHub.findActive(pmB, 0)).isNull();
    }

    @Test
    @Config(sdk = 35)
    public void displayCapabilityCacheSharesSingleDisplayListenerAndUnregistersAtZero() {
        final ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
        try {
            final Activity activity = controller.setup().get();
            final FrameLayout root = new FrameLayout(activity);
            activity.setContentView(root);
            final View v1 = new View(activity);
            final View v2 = new View(activity);
            final View v3 = new View(activity);
            root.addView(v1);
            root.addView(v2);
            root.addView(v3);

            final Display display = v1.getDisplay();
            assertThat(display).isNotNull();
            final int displayId = display.getDisplayId();
            final DisplayManager dm =
                    (DisplayManager)
                            activity.getApplicationContext()
                                    .getSystemService(Context.DISPLAY_SERVICE);
            assertThat(dm).isNotNull();
            final int baselineListeners = registeredDisplayListenerCount();

            final FrameRateController.ViewArrTarget t1 = new FrameRateController.ViewArrTarget(v1);
            final FrameRateController.ViewArrTarget t2 = new FrameRateController.ViewArrTarget(v2);
            final FrameRateController.ViewArrTarget t3 = new FrameRateController.ViewArrTarget(v3);

            assertThat(t1.displayRefreshRate()).isPositive();
            assertThat(t2.displayRefreshRate()).isPositive();
            assertThat(t3.displayRefreshRate()).isPositive();

            final FrameRateController.DisplayCapabilityCache shared =
                    FrameRateController.DisplayCapabilityCache.findActive(dm, displayId);
            assertThat(shared).isNotNull();
            assertThat(shared.mRefCount).isEqualTo(3);
            assertThat(registeredDisplayListenerCount()).isEqualTo(baselineListeners + 1);

            final int genBefore = shared.mGeneration;
            shared.onDisplayChanged(displayId);
            assertThat(shared.mGeneration).isEqualTo(genBefore + 1);
            assertThat(shared.mCachedMask).isZero();
            assertThat(t1.displayRefreshRate()).isPositive();

            t1.onDetached();
            t2.onDetached();
            assertThat(shared.mRefCount).isEqualTo(1);
            assertThat(registeredDisplayListenerCount()).isEqualTo(baselineListeners + 1);

            // Duplicate detach on t2 is idempotent; final detach on t3 unregisters and clears.
            t2.onDetached();
            assertThat(shared.mRefCount).isEqualTo(1);
            t3.onDetached();
            assertThat(FrameRateController.DisplayCapabilityCache.findActive(dm, displayId))
                    .isNull();
            assertThat(registeredDisplayListenerCount()).isEqualTo(baselineListeners);
        } finally {
            ParchmentViewTestFixtures.closeActivity(controller);
        }
    }

    @Test
    public void zeroDistanceSnapGuardAndLazyColdAllocationsBehaveCleanly() {
        // 1. AdapterAnimator skips projectedScrollItem when snapTo returns 0.
        final ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
        try {
            final Activity activity = controller.setup().get();
            final FrameLayout root = new FrameLayout(activity);
            activity.setContentView(root);

            final SharedTestViews.MyViewGroup group = new SharedTestViews.MyViewGroup(activity);
            final CountingSnapBridge bridge = new CountingSnapBridge();
            final AdapterAnimator animator =
                    new AdapterAnimator(
                            group,
                            () -> {},
                            false,
                            false,
                            bridge,
                            ViewConfiguration.get(activity),
                            new ScrollListenerDispatcher());
            animator.setState(AdapterAnimator.State.scrolling);
            bridge.mSnapDistance = 0;
            animator.onUp();
            assertThat(bridge.mProjectedCalls).isZero();
            assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.notMoving);

            animator.setState(AdapterAnimator.State.scrolling);
            bridge.mSnapDistance = 48;
            animator.onUp();
            assertThat(bridge.mProjectedCalls).isEqualTo(1);
            assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);

            // 2. Idle ListView keeps cold TouchPredictionController and motion scratch unallocated.
            final AbstractAdapterView<BaseAdapter, ?> list = new ListView<>(activity);
            list.setAdapter(new ParchmentViewTestFixtures.FixedRowsAdapter(6, 200, 100, false));
            ParchmentViewTestFixtures.mountAndLayout(root, list, 200, 300);

            assertThat(list.mTouchCoordinator.touchPredictionControllerForTest()).isNull();
            final CollectionMotionHitTestRouter router = list.mMotionHost.mHitTestRouter;
            assertThat(router.mMotionInverseMatrixScratch).isNull();
            assertThat(router.mMotionSpecularMatrix).isNull();
            assertThat(router.mMotionOutlineRect).isNull();
            assertThat(router.mMotionClipRectScratch).isNull();
            assertThat(router.mMotionCanvasClipScratch).isNull();
            assertThat(router.mMotionLayerBoundsScratch).isNull();

            // Enabling touch prediction initializes TouchPredictionController on demand.
            list.setTouchPredictionEnabled(true);
            assertThat(list.mTouchCoordinator.touchPredictionControllerForTest()).isNotNull();

            // Hit-testing allocates inverse matrix lazily while overlay scratch remains null.
            final View firstChild = list.getChildAt(0);
            assertThat(firstChild).isNotNull();
            final float hitX = firstChild.getLeft() + firstChild.getWidth() * 0.5f;
            final float hitY = firstChild.getTop() + firstChild.getHeight() * 0.5f;
            assertThat(router.findDragTarget(hitX, hitY)).isSameAs(firstChild);
            assertThat(router.mMotionInverseMatrixScratch).isNotNull();
            assertThat(router.mMotionSpecularMatrix).isNull();
            assertThat(router.mMotionLayerBoundsScratch).isNull();

            // Drawing a motion overlay initializes overlay scratch and specular matrix on demand.
            router.ensureOverlayPaint();
            final Bitmap bitmap = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(bitmap);
            router.drawChildWithMotionOverlay(canvas, firstChild, 0L, 0.25f, 0.5f);
            assertThat(router.mMotionSpecularMatrix).isNotNull();
            assertThat(router.mMotionClipRectScratch).isNotNull();
            bitmap.recycle();
        } finally {
            ParchmentViewTestFixtures.closeActivity(controller);
        }
    }

    private static int registeredDisplayListenerCount() {
        try {
            final Class<?> globalClass =
                    Class.forName("android.hardware.display.DisplayManagerGlobal");
            final Object global = ReflectionHelpers.callStaticMethod(globalClass, "getInstance");
            final List<?> listeners = ReflectionHelpers.getField(global, "mDisplayListeners");
            return listeners != null ? listeners.size() : 0;
        } catch (final ClassNotFoundException error) {
            throw new AssertionError(error);
        }
    }

    private static Map<Integer, Float> thresholdsMap(final float moderate, final float severe) {
        final Map<Integer, Float> map = new HashMap<>();
        map.put(ThermalGovernor.STATUS_MODERATE, moderate);
        map.put(ThermalGovernor.STATUS_SEVERE, severe);
        return Collections.unmodifiableMap(map);
    }

    private static final class CountingSnapBridge extends LayoutManagerBridge {
        int mSnapDistance;
        int mProjectedCalls;

        CountingSnapBridge() {
            super(null);
        }

        @Override
        public void setAnimationStoppedListener(final AnimationStoppedListener listener) {}

        @Override
        public int snapTo(final ViewGroup viewGroup) {
            return mSnapDistance;
        }

        @Override
        int projectedScrollItem(final ViewGroup viewGroup, final int displacement) {
            mProjectedCalls++;
            return 1;
        }
    }

    private static final class CountingHubSource implements ThermalGovernor.ThermalSignalSource {
        float mHeadroom = Float.NaN;
        int mStatus = ThermalGovernor.STATUS_NONE;
        Map<Integer, Float> mThresholds;
        float mSyncHeadroomOnRegister = Float.NaN;
        RuntimeException mThrowOnRegister;
        RuntimeException mThrowOnPoll;

        int mHeadroomCalls;
        int mStatusCalls;
        int mThresholdCalls;
        int mHeadroomRegistrations;
        int mHeadroomUnregistrations;
        int mStatusRegistrations;
        int mStatusUnregistrations;
        ThermalGovernor.HeadroomObserver mHeadroomObserver;
        ThermalGovernor.StatusObserver mStatusObserver;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            mHeadroomCalls++;
            if (mThrowOnPoll != null) {
                throw mThrowOnPoll;
            }
            return mHeadroom;
        }

        @Override
        public int getCurrentThermalStatus() {
            mStatusCalls++;
            if (mThrowOnPoll != null) {
                throw mThrowOnPoll;
            }
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            mThresholdCalls++;
            if (mThrowOnPoll != null) {
                throw mThrowOnPoll;
            }
            return mThresholds;
        }

        @Override
        public boolean registerHeadroomListener(final ThermalGovernor.HeadroomObserver observer) {
            mHeadroomRegistrations++;
            if (mThrowOnRegister != null) {
                throw mThrowOnRegister;
            }
            mHeadroomObserver = observer;
            if (!Float.isNaN(mSyncHeadroomOnRegister)) {
                observer.onHeadroomChanged(mSyncHeadroomOnRegister, mThresholds);
            }
            return true;
        }

        @Override
        public void unregisterHeadroomListener() {
            mHeadroomUnregistrations++;
            mHeadroomObserver = null;
        }

        @Override
        public boolean registerStatusListener(final ThermalGovernor.StatusObserver observer) {
            mStatusRegistrations++;
            if (mThrowOnRegister != null) {
                throw mThrowOnRegister;
            }
            mStatusObserver = observer;
            return true;
        }

        @Override
        public void unregisterStatusListener() {
            mStatusUnregistrations++;
            mStatusObserver = null;
        }
    }
}
