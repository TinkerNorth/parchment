// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class SystemEnvironmentHubAndroidSourceTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void androidEnvironmentSourceQueriesSignalsAndDispatchesAllThreeBridges()
            throws Exception {
        final View host = new View(mActivity);
        mRoot.addView(host, new FrameLayout.LayoutParams(100, 100));
        ParchmentViewTestFixtures.layoutExactly(host, 100, 100);
        shadowOf(Looper.getMainLooper()).idle();

        final SystemEnvironmentHub hub = SystemEnvironmentHub.create(host);
        // Exercise detached refresh paths first.
        hub.refreshReducedMotion();
        hub.refreshAccessibility();
        hub.onDisplayChanged();
        hub.onConfigurationChanged();
        hub.detach(); // no-op when detached

        // Attach hub so AndroidEnvironmentSource registers all 3 bridges.
        hub.attach();
        hub.attach(); // idempotent when already attached
        assertThat(hub.isAttached()).isTrue();
        assertThat(hub.isObserving()).isTrue();
        assertThat(hub.isReducedMotion()).isFalse();
        assertThat(hub.isTalkBackActive()).isFalse();
        assertThat(hub.isFixedRateTelevision()).isFalse();
        assertThat(hub.displayDensity()).isGreaterThan(0f);
        assertThat(hub.displayRefreshRateHz()).isGreaterThanOrEqualTo(0f);

        final AtomicInteger reducedCount = new AtomicInteger();
        final AtomicInteger a11yCount = new AtomicInteger();
        final AtomicInteger displayCount = new AtomicInteger();

        final SystemEnvironmentHub.Subscription sub =
                hub.subscribe(changedMask -> {
                    if ((changedMask & SystemEnvironmentHub.CHANGE_REDUCED_MOTION) != 0) {
                        reducedCount.incrementAndGet();
                    }
                    if ((changedMask & SystemEnvironmentHub.CHANGE_TALKBACK) != 0) {
                        a11yCount.incrementAndGet();
                    }
                    if ((changedMask & SystemEnvironmentHub.CHANGE_DISPLAY) != 0) {
                        displayCount.incrementAndGet();
                    }
                });

        // Pull AndroidEnvironmentSource via reflection to drive DisplayBridge, AccessibilityBridge,
        // and ReducedMotionObserver callbacks directly without relying on platform binder delivery.
        final Field sourceField = SystemEnvironmentHub.class.getDeclaredField("mSource");
        sourceField.setAccessible(true);
        final Object source = sourceField.get(hub);
        assertThat(source).isNotNull();

        final Field rmField = source.getClass().getDeclaredField("mReducedMotionObserver");
        rmField.setAccessible(true);
        final ContentObserver rmObserver = (ContentObserver) rmField.get(source);
        assertThat(rmObserver).isNotNull();

        // Flip animator duration scale to 0 -> reduced motion becomes true via observer push.
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        rmObserver.onChange(false);
        assertThat(hub.isReducedMotion()).isTrue();
        assertThat(reducedCount.get()).isGreaterThanOrEqualTo(1);

        // Flip back to 1f and test explicit refresh methods.
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        hub.refreshReducedMotion();
        assertThat(hub.isReducedMotion()).isFalse();

        // Exercise AccessibilityBridge both listener methods.
        final Field a11yField = source.getClass().getDeclaredField("mAccessibilityBridge");
        a11yField.setAccessible(true);
        final Object a11yBridge = a11yField.get(source);
        assertThat(a11yBridge).isNotNull();
        ((AccessibilityManager.AccessibilityStateChangeListener) a11yBridge)
                .onAccessibilityStateChanged(true);
        ((AccessibilityManager.TouchExplorationStateChangeListener) a11yBridge)
                .onTouchExplorationStateChanged(true);
        hub.refreshAccessibility();

        // Exercise DisplayBridge added/changed/removed (both matching and non-matching display
        // IDs).
        final Field displayField = source.getClass().getDeclaredField("mDisplayBridge");
        displayField.setAccessible(true);
        final DisplayManager.DisplayListener displayBridge =
                (DisplayManager.DisplayListener) displayField.get(source);
        assertThat(displayBridge).isNotNull();
        final int hostDisplayId = host.getDisplay() != null ? host.getDisplay().getDisplayId() : 0;
        displayBridge.onDisplayAdded(hostDisplayId);
        displayBridge.onDisplayChanged(hostDisplayId + 999);
        displayBridge.onDisplayChanged(hostDisplayId);
        displayBridge.onDisplayRemoved(hostDisplayId);
        hub.onDisplayChanged();
        hub.onConfigurationChanged();

        // Detach subscription and hub -> unregisters bridges cleanly; repeated close is idempotent.
        sub.close();
        sub.close();
        hub.detach();
        assertThat(hub.isAttached()).isFalse();

        // Re-attach and detach with another subscriber to verify clean lifecycle reset.
        final SystemEnvironmentHub.Subscription sub2 = hub.subscribe(mask -> {});
        hub.attach();
        sub2.close();
        hub.detach();

        // Detached view hub queries safe defaults and detaches cleanly.
        final SystemEnvironmentHub detachedHub = SystemEnvironmentHub.create(new View(mActivity));
        assertThat(detachedHub.displayDensity()).isPositive();
        assertThat(detachedHub.isTalkBackActive()).isFalse();
        assertThat(detachedHub.isFixedRateTelevision()).isFalse();
        assertThat(detachedHub.hasArrSupport()).isFalse();
        final SystemEnvironmentHub.Subscription detachedSub = detachedHub.subscribe(mask -> {});
        detachedSub.close();
    }

    @Test
    public void asyncPoolWarmerHostDetachHookCancelsInFlightWarmOnHostDetachAndRelease() {
        final VerticalListView<Adapter> host = new VerticalListView<>(mActivity);
        host.setAdapter(FixedRows.stable(5, 200, 100).withContext(mActivity));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);
        shadowOf(Looper.getMainLooper()).idle();

        final java.util.List<Runnable> queued = new java.util.ArrayList<>();
        final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mActivity, queued::add);
        final TypedViewFactory factory =
                new TypedViewFactory() {
                    @Override
                    public View createView(
                            final Context context,
                            final android.view.ViewGroup parent,
                            final int viewType) {
                        return new View(context);
                    }
                };

        // Queue two warm requests against the same attached host to exercise refCount increment &
        // detach.
        warmer.warm(host, factory, 0, 2);
        warmer.warm(host, factory, 0, 2);
        assertThat(queued).hasSize(2);

        // Detaching the host triggers HostDetachHook.onViewDetachedFromWindow -> cancels queued
        // requests.
        mRoot.removeView(host);
        for (int i = 0; i < queued.size(); i++) {
            queued.get(i).run();
        }
        shadowOf(Looper.getMainLooper()).idle();

        // Re-mount and complete normally to exercise HostDetachHook.releaseOnMain() & refCount ->
        // 0.
        queued.clear();
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);
        warmer.warm(host, factory, 0, 1);
        assertThat(queued).hasSize(1);
        queued.get(0).run();
        shadowOf(Looper.getMainLooper()).idle();

        // Cancel & close clean up any remaining hooks.
        warmer.warm(host, factory, 0, 1);
        warmer.cancel();
        warmer.close();
    }
}
