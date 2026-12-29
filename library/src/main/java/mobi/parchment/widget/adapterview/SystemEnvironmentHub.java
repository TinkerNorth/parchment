// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import androidx.annotation.RequiresApi;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Single per-host cached observer for reduced-motion preference, TalkBack spoken accessibility, and
 * display refresh-rate / fixed-rate television status.
 *
 * <p>Eliminates per-frame {@code Settings.Global}, {@code AccessibilityManager}, and {@code
 * Display.getMode()} IPC calls on 60–144 Hz hot paths.
 */
final class SystemEnvironmentHub {
    static final int CHANGE_REDUCED_MOTION = 1;
    static final int CHANGE_TALKBACK = 1 << 1;
    static final int CHANGE_DISPLAY = 1 << 2;

    /** Listener notified when any cached environment signal changes. */
    interface Listener {
        void onEnvironmentChanged(int changedMask);
    }

    /** Push callback interface delivered by an {@link EnvironmentSource}. */
    interface SignalCallback {
        void onReducedMotionSignalChanged();

        void onAccessibilitySignalChanged();

        void onDisplaySignalChanged();
    }

    /** Platform environment source abstraction enabling pure-JVM testing with zero Robolectric. */
    interface EnvironmentSource {
        boolean usesProcessLocalAnimatorCheck();

        boolean queryReducedMotion();

        boolean queryTalkBackActive();

        boolean queryHasArrSupport();

        boolean queryIsTelevision();

        boolean queryLowRamDevice();

        float queryDisplayRefreshRateHz();

        float queryDisplayDensity();

        boolean attach(SignalCallback callback);

        void detach();
    }

    /** Owned, idempotent subscription handle with mid-dispatch active guard. */
    static final class Subscription implements AutoCloseable {
        private SystemEnvironmentHub mHub;
        private Listener mListener;
        boolean mActive = true;

        Subscription(final SystemEnvironmentHub hub, final Listener listener) {
            mHub = hub;
            mListener = listener;
        }

        boolean isActive() {
            return mActive;
        }

        Listener activeListener() {
            return mActive ? mListener : null;
        }

        @Override
        public void close() {
            if (!mActive) {
                return;
            }
            mActive = false;
            final SystemEnvironmentHub hub = mHub;
            mHub = null;
            mListener = null;
            if (hub != null) {
                hub.remove(this);
            }
        }
    }

    private static final Subscription[] EMPTY_SUBSCRIPTIONS = new Subscription[0];

    private final EnvironmentSource mSource;
    private final CallbackBridge mCallbackBridge = new CallbackBridge(this);

    private Subscription[] mSubscriptions = EMPTY_SUBSCRIPTIONS;
    private boolean mAttached;
    private boolean mObserving;

    private boolean mReducedMotionCached;
    private boolean mReducedMotion;

    private boolean mTalkBackCached;
    private boolean mTalkBackActive;

    private boolean mDisplayCached;
    private boolean mHasArrSupport;
    private boolean mIsTelevision;
    private boolean mLowRamCached;
    private boolean mLowRam;
    private float mDisplayRefreshRateHz;
    private float mDisplayDensity = 1f;

    static SystemEnvironmentHub create(final View host) {
        return new SystemEnvironmentHub(
                new AndroidEnvironmentSource(Objects.requireNonNull(host, "host")));
    }

    SystemEnvironmentHub(final EnvironmentSource source) {
        mSource = Objects.requireNonNull(source, "source");
    }

    void attach() {
        if (mAttached) {
            return;
        }
        mAttached = true;
        mObserving = mSource.attach(mCallbackBridge);
        refreshAll(false);
    }

    void detach() {
        if (!mAttached) {
            return;
        }
        mAttached = false;
        mObserving = false;
        mSource.detach();
        invalidateCaches();
    }

    boolean isAttached() {
        return mAttached;
    }

    boolean isObserving() {
        return mObserving;
    }

    void refreshReducedMotion() {
        if (mAttached) {
            handleReducedMotionPush();
        } else {
            mReducedMotion = mSource.queryReducedMotion();
            mReducedMotionCached = false;
        }
    }

    void refreshAccessibility() {
        if (mAttached) {
            handleAccessibilityPush();
        } else {
            mTalkBackActive = mSource.queryTalkBackActive();
            mTalkBackCached = false;
        }
    }

    void onConfigurationChanged() {
        if (mAttached) {
            refreshAll(true);
        } else {
            invalidateCaches();
        }
    }

    void onDisplayChanged() {
        if (mAttached) {
            final int mask = refreshDisplay();
            if (mask != 0) {
                notifyListeners(mask);
            }
        } else {
            mDisplayCached = false;
        }
    }

    boolean isReducedMotion() {
        if (mSource.usesProcessLocalAnimatorCheck()) {
            return mSource.queryReducedMotion();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && mSource instanceof AndroidEnvironmentSource
                && !Api26Animators.areAnimatorsEnabled()) {
            return true;
        }
        if (!mReducedMotionCached || !mObserving) {
            mReducedMotion = mSource.queryReducedMotion();
            mReducedMotionCached = mObserving;
        }
        return mReducedMotion;
    }

    boolean isTalkBackActive() {
        if (!mTalkBackCached || !mObserving) {
            mTalkBackActive = mSource.queryTalkBackActive();
            mTalkBackCached = mObserving;
        }
        return mTalkBackActive;
    }

    boolean hasArrSupport() {
        ensureDisplayCached();
        return mHasArrSupport;
    }

    boolean prefersOutlineMasks() {
        // A detached host has no display listener. Read only the current resource qualifier.
        if (mAttached) ensureDisplayCached();
        if (mAttached ? mIsTelevision : mSource.queryIsTelevision()) return true;
        if (!mLowRamCached) {
            mLowRam = mSource.queryLowRamDevice();
            mLowRamCached = true;
        }
        return mLowRam;
    }

    boolean isFixedRateTelevision() {
        ensureDisplayCached();
        return mIsTelevision && !mHasArrSupport;
    }

    float displayRefreshRateHz() {
        ensureDisplayCached();
        return mDisplayRefreshRateHz;
    }

    float displayDensity() {
        ensureDisplayCached();
        return mDisplayDensity;
    }

    Subscription subscribe(final Listener listener) {
        Objects.requireNonNull(listener, "listener");
        final Subscription subscription = new Subscription(this, listener);
        final Subscription[] current = mSubscriptions;
        final Subscription[] next = Arrays.copyOf(current, current.length + 1);
        next[current.length] = subscription;
        mSubscriptions = next;
        return subscription;
    }

    int subscriberCount() {
        return mSubscriptions.length;
    }

    private void remove(final Subscription subscription) {
        final Subscription[] current = mSubscriptions;
        final int length = current.length;
        for (int i = 0; i < length; i++) {
            if (current[i] != subscription) {
                continue;
            }
            if (length == 1) {
                mSubscriptions = EMPTY_SUBSCRIPTIONS;
            } else {
                final Subscription[] next = new Subscription[length - 1];
                System.arraycopy(current, 0, next, 0, i);
                System.arraycopy(current, i + 1, next, i, length - 1 - i);
                mSubscriptions = next;
            }
            return;
        }
    }

    void handleReducedMotionPush() {
        if (!mAttached) {
            return;
        }
        final boolean next = mSource.queryReducedMotion();
        final boolean changed = !mReducedMotionCached || next != mReducedMotion;
        mReducedMotion = next;
        mReducedMotionCached = true;
        if (changed) {
            notifyListeners(CHANGE_REDUCED_MOTION);
        }
    }

    void handleAccessibilityPush() {
        if (!mAttached) {
            return;
        }
        final boolean next = mSource.queryTalkBackActive();
        final boolean changed = !mTalkBackCached || next != mTalkBackActive;
        mTalkBackActive = next;
        mTalkBackCached = true;
        if (changed) {
            notifyListeners(CHANGE_TALKBACK);
        }
    }

    void handleDisplayPush() {
        if (!mAttached) {
            return;
        }
        final int mask = refreshDisplay();
        if (mask != 0) {
            notifyListeners(mask);
        }
    }

    private void ensureDisplayCached() {
        if (!mDisplayCached) {
            refreshDisplay();
        }
    }

    private void refreshAll(final boolean notify) {
        int changedMask = 0;
        final boolean nextReduced = mSource.queryReducedMotion();
        if (!mReducedMotionCached || nextReduced != mReducedMotion) {
            changedMask |= CHANGE_REDUCED_MOTION;
        }
        mReducedMotion = nextReduced;
        mReducedMotionCached = mObserving;

        final boolean nextTalkBack = mSource.queryTalkBackActive();
        if (!mTalkBackCached || nextTalkBack != mTalkBackActive) {
            changedMask |= CHANGE_TALKBACK;
        }
        mTalkBackActive = nextTalkBack;
        mTalkBackCached = mObserving;

        changedMask |= refreshDisplay();
        if (notify && changedMask != 0) {
            notifyListeners(changedMask);
        }
    }

    private int refreshDisplay() {
        final boolean nextArr = mSource.queryHasArrSupport();
        final boolean nextTv = mSource.queryIsTelevision();
        final float rawRefresh = mSource.queryDisplayRefreshRateHz();
        final float nextRefresh = Float.isFinite(rawRefresh) && rawRefresh > 0f ? rawRefresh : 0f;
        final float rawDensity = mSource.queryDisplayDensity();
        final float nextDensity = Float.isFinite(rawDensity) && rawDensity > 0f ? rawDensity : 1f;

        final boolean changed =
                !mDisplayCached
                        || nextArr != mHasArrSupport
                        || nextTv != mIsTelevision
                        || Float.compare(nextRefresh, mDisplayRefreshRateHz) != 0
                        || Float.compare(nextDensity, mDisplayDensity) != 0;
        mHasArrSupport = nextArr;
        mIsTelevision = nextTv;
        mDisplayRefreshRateHz = nextRefresh;
        mDisplayDensity = nextDensity;
        mDisplayCached = mAttached;
        return changed ? CHANGE_DISPLAY : 0;
    }

    private void invalidateCaches() {
        mReducedMotionCached = false;
        mTalkBackCached = false;
        mDisplayCached = false;
    }

    private void notifyListeners(final int changedMask) {
        final Subscription[] snapshot = mSubscriptions;
        for (int i = 0; i < snapshot.length; i++) {
            final Listener listener = snapshot[i].activeListener();
            if (listener != null) {
                listener.onEnvironmentChanged(changedMask);
            }
        }
    }

    private static final class CallbackBridge implements SignalCallback {
        private final SystemEnvironmentHub mHub;

        CallbackBridge(final SystemEnvironmentHub hub) {
            mHub = hub;
        }

        @Override
        public void onReducedMotionSignalChanged() {
            mHub.handleReducedMotionPush();
        }

        @Override
        public void onAccessibilitySignalChanged() {
            mHub.handleAccessibilityPush();
        }

        @Override
        public void onDisplaySignalChanged() {
            mHub.handleDisplayPush();
        }
    }

    private static final class AndroidEnvironmentSource implements EnvironmentSource {
        private final WeakReference<View> mHostRef;
        private final Context mAppContext;
        private final ContentResolver mAppResolver;
        private final AccessibilityManager mAccessibilityManager;
        private final DisplayManager mDisplayManager;

        private SignalCallback mCallback;
        private boolean mReducedMotionRegistered;
        private ReducedMotionObserver mReducedMotionObserver;
        private boolean mAccessibilityRegistered;
        private AccessibilityBridge mAccessibilityBridge;
        private boolean mDisplayRegistered;
        private DisplayBridge mDisplayBridge;

        AndroidEnvironmentSource(final View host) {
            mHostRef = new WeakReference<>(host);
            final Context context = host.getContext();
            final Context appContext =
                    context != null && context.getApplicationContext() != null
                            ? context.getApplicationContext()
                            : context;
            mAppContext = appContext;
            ContentResolver resolver = null;
            AccessibilityManager accessibilityManager = null;
            DisplayManager displayManager = null;
            if (appContext != null) {
                try {
                    resolver = appContext.getContentResolver();
                } catch (final RuntimeException ignored) {
                    resolver = null;
                }
                try {
                    final Object service =
                            appContext.getSystemService(Context.ACCESSIBILITY_SERVICE);
                    if (service instanceof AccessibilityManager) {
                        accessibilityManager = (AccessibilityManager) service;
                    }
                } catch (final RuntimeException ignored) {
                    accessibilityManager = null;
                }
                try {
                    final Object service = appContext.getSystemService(Context.DISPLAY_SERVICE);
                    if (service instanceof DisplayManager) {
                        displayManager = (DisplayManager) service;
                    }
                } catch (final RuntimeException ignored) {
                    displayManager = null;
                }
            }
            mAppResolver = resolver;
            mAccessibilityManager = accessibilityManager;
            mDisplayManager = displayManager;
        }

        @Override
        public boolean usesProcessLocalAnimatorCheck() {
            return false;
        }

        @Override
        public boolean queryReducedMotion() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !Api26Animators.areAnimatorsEnabled()) {
                return true;
            }
            if (mAppResolver != null) {
                try {
                    final float scale =
                            Settings.Global.getFloat(
                                    mAppResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
                    return !Float.isFinite(scale) || scale <= 0f;
                } catch (final RuntimeException ignored) {
                    return false;
                }
            }
            return false;
        }

        @Override
        public boolean queryTalkBackActive() {
            final AccessibilityManager manager = mAccessibilityManager;
            if (manager == null) {
                return false;
            }
            if (manager.isTouchExplorationEnabled()) {
                return true;
            }
            if (!manager.isEnabled()) {
                return false;
            }
            try {
                final List<AccessibilityServiceInfo> services =
                        manager.getEnabledAccessibilityServiceList(
                                AccessibilityServiceInfo.FEEDBACK_SPOKEN);
                return services != null && !services.isEmpty();
            } catch (final RuntimeException ignored) {
                return false;
            }
        }

        @Override
        public boolean queryHasArrSupport() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
                return false;
            }
            final View host = mHostRef.get();
            final Display display = host != null ? host.getDisplay() : null;
            return display != null && Api36Display.hasArrSupport(display);
        }

        @Override
        public boolean queryLowRamDevice() {
            if (mAppContext == null) return false;
            try {
                final Object service = mAppContext.getSystemService(Context.ACTIVITY_SERVICE);
                return service instanceof ActivityManager
                        && ((ActivityManager) service).isLowRamDevice();
            } catch (final RuntimeException ignored) {
                return false;
            }
        }

        @Override
        public boolean queryIsTelevision() {
            final Resources resources = resolveResources();
            if (resources == null) {
                return false;
            }
            final Configuration config = resources.getConfiguration();
            return config != null
                    && (config.uiMode & Configuration.UI_MODE_TYPE_MASK)
                            == Configuration.UI_MODE_TYPE_TELEVISION;
        }

        @Override
        public float queryDisplayRefreshRateHz() {
            final View host = mHostRef.get();
            final Display display = host != null ? host.getDisplay() : null;
            if (display == null) {
                return 0f;
            }
            try {
                return display.getRefreshRate();
            } catch (final RuntimeException ignored) {
                return 0f;
            }
        }

        @Override
        public float queryDisplayDensity() {
            final Resources resources = resolveResources();
            if (resources == null) {
                return 1f;
            }
            final DisplayMetrics metrics = resources.getDisplayMetrics();
            final float density = metrics != null ? metrics.density : 1f;
            return Float.isFinite(density) && density > 0f ? density : 1f;
        }

        @Override
        public boolean attach(final SignalCallback callback) {
            mCallback = callback;
            if (!mReducedMotionRegistered && mAppResolver != null) {
                try {
                    final Uri uri =
                            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
                    if (uri != null) {
                        if (mReducedMotionObserver == null) {
                            mReducedMotionObserver =
                                    new ReducedMotionObserver(
                                            new Handler(Looper.getMainLooper()), this);
                        }
                        mAppResolver.registerContentObserver(uri, false, mReducedMotionObserver);
                        mReducedMotionRegistered = true;
                    }
                } catch (final RuntimeException ignored) {
                    mReducedMotionRegistered = false;
                }
            }
            if (!mAccessibilityRegistered && mAccessibilityManager != null) {
                if (mAccessibilityBridge == null) {
                    mAccessibilityBridge = new AccessibilityBridge(this);
                }
                try {
                    mAccessibilityManager.addAccessibilityStateChangeListener(mAccessibilityBridge);
                    mAccessibilityManager.addTouchExplorationStateChangeListener(
                            mAccessibilityBridge);
                    mAccessibilityRegistered = true;
                } catch (final RuntimeException ignored) {
                    mAccessibilityRegistered = false;
                }
            }
            if (!mDisplayRegistered && mDisplayManager != null) {
                if (mDisplayBridge == null) {
                    mDisplayBridge = new DisplayBridge(this);
                }
                try {
                    mDisplayManager.registerDisplayListener(
                            mDisplayBridge, new Handler(Looper.getMainLooper()));
                    mDisplayRegistered = true;
                } catch (final RuntimeException ignored) {
                    mDisplayRegistered = false;
                }
            }
            return true;
        }

        @Override
        public void detach() {
            mCallback = null;
            if (mReducedMotionRegistered
                    && mAppResolver != null
                    && mReducedMotionObserver != null) {
                mReducedMotionRegistered = false;
                try {
                    mAppResolver.unregisterContentObserver(mReducedMotionObserver);
                } catch (final RuntimeException ignored) {
                    // Best-effort cleanup on detach.
                }
            }
            if (mAccessibilityRegistered
                    && mAccessibilityManager != null
                    && mAccessibilityBridge != null) {
                mAccessibilityRegistered = false;
                try {
                    mAccessibilityManager.removeAccessibilityStateChangeListener(
                            mAccessibilityBridge);
                    mAccessibilityManager.removeTouchExplorationStateChangeListener(
                            mAccessibilityBridge);
                } catch (final RuntimeException ignored) {
                    // Best-effort cleanup on detach.
                }
            }
            if (mDisplayRegistered && mDisplayManager != null && mDisplayBridge != null) {
                mDisplayRegistered = false;
                try {
                    mDisplayManager.unregisterDisplayListener(mDisplayBridge);
                } catch (final RuntimeException ignored) {
                    // Best-effort cleanup on detach.
                }
            }
        }

        private Resources resolveResources() {
            final View host = mHostRef.get();
            if (host != null && host.getResources() != null) {
                return host.getResources();
            }
            return mAppContext != null ? mAppContext.getResources() : null;
        }

        void onReducedMotionSettingChanged() {
            final SignalCallback callback = mCallback;
            if (callback != null) {
                callback.onReducedMotionSignalChanged();
            }
        }

        void onAccessibilityStateUpdated() {
            final SignalCallback callback = mCallback;
            if (callback != null) {
                callback.onAccessibilitySignalChanged();
            }
        }

        void onDisplayUpdated(final int displayId) {
            final View host = mHostRef.get();
            final Display display = host != null ? host.getDisplay() : null;
            if (display != null && display.getDisplayId() != displayId) {
                return;
            }
            final SignalCallback callback = mCallback;
            if (callback != null) {
                callback.onDisplaySignalChanged();
            }
        }

        private static final class ReducedMotionObserver extends ContentObserver {
            private final WeakReference<AndroidEnvironmentSource> mSourceRef;

            ReducedMotionObserver(final Handler handler, final AndroidEnvironmentSource source) {
                super(handler);
                mSourceRef = new WeakReference<>(source);
            }

            @Override
            public void onChange(final boolean selfChange) {
                final AndroidEnvironmentSource source = mSourceRef.get();
                if (source != null) {
                    source.onReducedMotionSettingChanged();
                }
            }
        }

        private static final class AccessibilityBridge
                implements AccessibilityManager.AccessibilityStateChangeListener,
                        AccessibilityManager.TouchExplorationStateChangeListener {
            private final WeakReference<AndroidEnvironmentSource> mSourceRef;

            AccessibilityBridge(final AndroidEnvironmentSource source) {
                mSourceRef = new WeakReference<>(source);
            }

            @Override
            public void onAccessibilityStateChanged(final boolean enabled) {
                final AndroidEnvironmentSource source = mSourceRef.get();
                if (source != null) {
                    source.onAccessibilityStateUpdated();
                }
            }

            @Override
            public void onTouchExplorationStateChanged(final boolean enabled) {
                final AndroidEnvironmentSource source = mSourceRef.get();
                if (source != null) {
                    source.onAccessibilityStateUpdated();
                }
            }
        }

        private static final class DisplayBridge implements DisplayManager.DisplayListener {
            private final WeakReference<AndroidEnvironmentSource> mSourceRef;

            DisplayBridge(final AndroidEnvironmentSource source) {
                mSourceRef = new WeakReference<>(source);
            }

            @Override
            public void onDisplayAdded(final int displayId) {}

            @Override
            public void onDisplayRemoved(final int displayId) {
                final AndroidEnvironmentSource source = mSourceRef.get();
                if (source != null) {
                    source.onDisplayUpdated(displayId);
                }
            }

            @Override
            public void onDisplayChanged(final int displayId) {
                final AndroidEnvironmentSource source = mSourceRef.get();
                if (source != null) {
                    source.onDisplayUpdated(displayId);
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class Api26Animators {
        private Api26Animators() {}

        static boolean areAnimatorsEnabled() {
            return ValueAnimator.areAnimatorsEnabled();
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private static final class Api36Display {
        private Api36Display() {}

        static boolean hasArrSupport(final Display display) {
            try {
                return display.hasArrSupport();
            } catch (final RuntimeException ignored) {
                return false;
            }
        }
    }
}
