// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.testing.rules;

import static org.junit.Assert.assertNotNull;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.os.Build;
import android.os.ConditionVariable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.List;
import java.util.Objects;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

/**
 * Shared JUnit {@link TestRule} and deterministic polling utilities that eliminate accessibility
 * service race conditions across instrumented tests.
 *
 * <p>Ensures {@link AccessibilityManager#isEnabled()} (and optionally touch exploration) is active
 * before the test executes, clears the API 34+ {@link UiAutomation} node cache and refreshes active
 * roots during polling, and restores the original {@link AccessibilityServiceInfo#flags} in {@code
 * finally}.
 */
public final class AccessibilitySyncRule implements TestRule {
    /** Default synchronization timeout in milliseconds for accessibility state and tree polling. */
    public static final long DEFAULT_TIMEOUT_MS = 8_000L;

    /** API-21-safe callback executed with an active {@link UiAutomation} instance. */
    @FunctionalInterface
    public interface UiAutomationAction {
        void run(UiAutomation uiAutomation);
    }

    /** API-21-safe predicate matching an {@link AccessibilityNodeInfo} node. */
    @FunctionalInterface
    public interface NodePredicate {
        boolean test(AccessibilityNodeInfo node);
    }

    private static final long POLL_INTERVAL_MS = 16L;

    private final boolean mRequireTouchExploration;
    private final long mTimeoutMs;

    /** Creates a rule that awaits accessibility enabled and restores service flags on exit. */
    public AccessibilitySyncRule() {
        this(false, DEFAULT_TIMEOUT_MS);
    }

    /**
     * Creates a rule that awaits accessibility enabled and optionally enables touch exploration.
     *
     * @param requireTouchExploration {@code true} to enable touch exploration for the test body
     */
    public AccessibilitySyncRule(final boolean requireTouchExploration) {
        this(requireTouchExploration, DEFAULT_TIMEOUT_MS);
    }

    /**
     * Creates a rule with explicit touch-exploration requirement and synchronization timeout.
     *
     * @param requireTouchExploration {@code true} to enable touch exploration for the test body
     * @param timeoutMs positive synchronization timeout in milliseconds
     */
    public AccessibilitySyncRule(final boolean requireTouchExploration, final long timeoutMs) {
        if (timeoutMs <= 0L) {
            throw new IllegalArgumentException("timeoutMs must be positive: " + timeoutMs);
        }
        mRequireTouchExploration = requireTouchExploration;
        mTimeoutMs = timeoutMs;
    }

    @Override
    public Statement apply(final Statement base, final Description description) {
        return new SyncedStatement(base, mRequireTouchExploration, mTimeoutMs);
    }

    /**
     * Temporarily enables {@link AccessibilityServiceInfo#FLAG_REQUEST_TOUCH_EXPLORATION_MODE},
     * awaits accessibility and touch-exploration synchronization, executes {@code block}, and
     * restores the previous {@link UiAutomation} service flags in {@code finally}.
     *
     * @param context target application context
     * @param block action to execute while touch exploration is active
     */
    public void withTouchExploration(final Context context, final UiAutomationAction block) {
        Objects.requireNonNull(block, "block");
        final UiAutomation service = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        final int originalFlags = enableTouchExploration(service, context, mTimeoutMs);
        Throwable primaryFailure = null;
        try {
            block.run(service);
        } catch (final Throwable thrown) {
            primaryFailure = thrown;
            throw thrown;
        } finally {
            try {
                restoreServiceFlags(service, context, originalFlags, mTimeoutMs);
            } catch (final Throwable restoreFailure) {
                if (primaryFailure != null) {
                    primaryFailure.addSuppressed(restoreFailure);
                } else {
                    throw restoreFailure;
                }
            }
        }
    }

    /**
     * Waits until {@link AccessibilityManager#isEnabled()} becomes {@code true}.
     *
     * @param context target application context
     * @param timeoutMs maximum time to wait in milliseconds
     */
    public static void awaitAccessibilityEnabled(final Context context, final long timeoutMs) {
        awaitAccessibilityState(context, true, timeoutMs);
    }

    /**
     * Waits until {@link AccessibilityManager#isEnabled()} matches {@code expected}.
     *
     * @param context target application context
     * @param expected desired accessibility enabled state
     * @param timeoutMs maximum time to wait in milliseconds
     */
    public static void awaitAccessibilityState(
            final Context context, final boolean expected, final long timeoutMs) {
        final AccessibilityManager manager = accessibilityManager(context);
        if (manager.isEnabled() == expected) {
            return;
        }
        final StateListener listener = new StateListener(expected);
        manager.addAccessibilityStateChangeListener(listener);
        try {
            final long deadline = SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
            while (true) {
                if (manager.isEnabled() == expected) {
                    return;
                }
                final long remaining = deadline - SystemClock.uptimeMillis();
                if (remaining <= 0L) {
                    throw new AssertionError(
                            "Timed out after "
                                    + timeoutMs
                                    + "ms waiting for AccessibilityManager.isEnabled() == "
                                    + expected);
                }
                listener.mReady.block(Math.min(remaining, POLL_INTERVAL_MS));
            }
        } finally {
            manager.removeAccessibilityStateChangeListener(listener);
        }
    }

    /**
     * Waits until {@link AccessibilityManager#isTouchExplorationEnabled()} matches {@code
     * expected}.
     *
     * @param context target application context
     * @param expected desired touch-exploration state
     * @param timeoutMs maximum time to wait in milliseconds
     */
    public static void awaitTouchExploration(
            final Context context, final boolean expected, final long timeoutMs) {
        final AccessibilityManager manager = accessibilityManager(context);
        if (manager.isTouchExplorationEnabled() == expected) {
            return;
        }
        final TouchExplorationListener listener = new TouchExplorationListener(expected);
        manager.addTouchExplorationStateChangeListener(listener);
        try {
            final long deadline = SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
            while (true) {
                if (manager.isTouchExplorationEnabled() == expected) {
                    return;
                }
                final long remaining = deadline - SystemClock.uptimeMillis();
                if (remaining <= 0L) {
                    throw new AssertionError(
                            "Timed out after "
                                    + timeoutMs
                                    + "ms waiting for"
                                    + " AccessibilityManager.isTouchExplorationEnabled() == "
                                    + expected);
                }
                listener.mReady.block(Math.min(remaining, POLL_INTERVAL_MS));
            }
        } finally {
            manager.removeTouchExplorationStateChangeListener(listener);
        }
    }

    /**
     * Enables {@link AccessibilityServiceInfo#FLAG_REQUEST_TOUCH_EXPLORATION_MODE} on {@code
     * service}, waits for touch exploration to become active, and returns the previous flags so
     * callers can restore them in {@code finally}.
     *
     * @param service active {@link UiAutomation} instance
     * @param context target application context
     * @param timeoutMs maximum time to wait in milliseconds
     * @return original {@link AccessibilityServiceInfo#flags} prior to enabling touch exploration
     */
    public static int enableTouchExploration(
            final UiAutomation service, final Context context, final long timeoutMs) {
        Objects.requireNonNull(service, "service");
        awaitAccessibilityEnabled(context, timeoutMs);
        final AccessibilityServiceInfo info = service.getServiceInfo();
        assertNotNull("UiAutomation service info must be available", info);
        final int originalFlags = info.flags;
        if ((originalFlags & AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE) == 0) {
            info.flags =
                    originalFlags | AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
            service.setServiceInfo(info);
        }
        awaitTouchExploration(context, true, timeoutMs);
        return originalFlags;
    }

    /**
     * Restores {@link AccessibilityServiceInfo#flags} to {@code originalFlags} and awaits the
     * matching touch-exploration state without masking primary test exceptions.
     *
     * @param service active {@link UiAutomation} instance
     * @param context target application context
     * @param originalFlags flags captured prior to mutation
     * @param timeoutMs maximum time to wait in milliseconds
     */
    public static void restoreServiceFlags(
            final UiAutomation service,
            final Context context,
            final int originalFlags,
            final long timeoutMs) {
        if (service == null) {
            return;
        }
        final AccessibilityServiceInfo info = service.getServiceInfo();
        if (info == null) {
            return;
        }
        if (info.flags != originalFlags) {
            info.flags = originalFlags;
            service.setServiceInfo(info);
        }
        final boolean expectedTouchExploration =
                (originalFlags & AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE) != 0;
        awaitTouchExplorationQuietly(context, expectedTouchExploration, timeoutMs);
    }

    /**
     * Clears the {@link UiAutomation} accessibility node cache when running on Android 14 (API 34)
     * or newer.
     *
     * @param service active {@link UiAutomation} instance
     */
    public static void clearCacheIfSupported(final UiAutomation service) {
        if (service != null && Build.VERSION.SDK_INT >= 34) {
            Api34UiAutomation.clearCache(service);
        }
    }

    /**
     * Returns a refreshed {@link UiAutomation#getRootInActiveWindow()}, clearing the API 34+
     * accessibility node cache first, or {@code null} if no active root is ready yet.
     *
     * @param service active {@link UiAutomation} instance
     * @return refreshed active window root node or {@code null}
     */
    @Nullable
    public static AccessibilityNodeInfo freshRoot(final UiAutomation service) {
        Objects.requireNonNull(service, "service");
        return tryFreshRoot(service, null);
    }

    /**
     * Polls until {@link UiAutomation#getRootInActiveWindow()} returns a non-null node that
     * succeeds on {@link AccessibilityNodeInfo#refresh()}, clearing the API 34+ cache between
     * attempts.
     *
     * @param service active {@link UiAutomation} instance
     * @param timeoutMs maximum time to wait in milliseconds
     * @return non-null refreshed active window root node
     */
    public static AccessibilityNodeInfo awaitRootInActiveWindow(
            final UiAutomation service, final long timeoutMs) {
        return awaitRootInActiveWindow(service, null, timeoutMs);
    }

    /**
     * Polls until {@link UiAutomation#getRootInActiveWindow()} returns a non-null refreshed root
     * node matching {@code expectedPackageName} (when non-null).
     *
     * @param service active {@link UiAutomation} instance
     * @param expectedPackageName package name required on the root node, or {@code null} for any
     * @param timeoutMs maximum time to wait in milliseconds
     * @return non-null refreshed active window root node
     */
    public static AccessibilityNodeInfo awaitRootInActiveWindow(
            final UiAutomation service, final String expectedPackageName, final long timeoutMs) {
        Objects.requireNonNull(service, "service");
        final long deadline = SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
        while (true) {
            final AccessibilityNodeInfo root = tryFreshRoot(service, expectedPackageName);
            if (root != null) {
                return root;
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                throw new AssertionError(
                        "Timed out after "
                                + timeoutMs
                                + "ms waiting for active window accessibility root"
                                + (expectedPackageName != null
                                        ? " for package " + expectedPackageName
                                        : ""));
            }
            SystemClock.sleep(POLL_INTERVAL_MS);
        }
    }

    /**
     * Polls until a refreshed accessibility node matching {@code text} appears in the active
     * window. Prefers an exact match on node text or content description when multiple matches are
     * returned.
     *
     * @param service active {@link UiAutomation} instance
     * @param text text or content description to locate
     * @param timeoutMs maximum time to wait in milliseconds
     * @return non-null refreshed matching {@link AccessibilityNodeInfo}
     */
    public static AccessibilityNodeInfo awaitNodeByText(
            final UiAutomation service, final String text, final long timeoutMs) {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(text, "text");
        final long deadline = SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
        while (true) {
            final AccessibilityNodeInfo root = tryFreshRoot(service, null);
            if (root != null) {
                final List<AccessibilityNodeInfo> matches =
                        root.findAccessibilityNodeInfosByText(text);
                if (matches != null && !matches.isEmpty()) {
                    AccessibilityNodeInfo fallback = null;
                    for (int index = 0; index < matches.size(); index++) {
                        final AccessibilityNodeInfo candidate = matches.get(index);
                        if (candidate == null || !candidate.refresh()) {
                            continue;
                        }
                        if (TextUtils.equals(text, candidate.getText())
                                || TextUtils.equals(text, candidate.getContentDescription())) {
                            return candidate;
                        }
                        if (fallback == null) {
                            fallback = candidate;
                        }
                    }
                    if (fallback != null) {
                        return fallback;
                    }
                }
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                throw new AssertionError(
                        "Timed out after "
                                + timeoutMs
                                + "ms waiting for accessibility node with text '"
                                + text
                                + "'");
            }
            SystemClock.sleep(POLL_INTERVAL_MS);
        }
    }

    /**
     * Polls the active window accessibility hierarchy until a refreshed node satisfies {@code
     * predicate}.
     *
     * @param service active {@link UiAutomation} instance
     * @param predicate predicate tested depth-first across refreshed nodes in the active window
     * @param timeoutMs maximum time to wait in milliseconds
     * @return non-null refreshed matching {@link AccessibilityNodeInfo}
     */
    public static AccessibilityNodeInfo awaitMatchingNode(
            final UiAutomation service, final NodePredicate predicate, final long timeoutMs) {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(predicate, "predicate");
        final long deadline = SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
        while (true) {
            final AccessibilityNodeInfo root = tryFreshRoot(service, null);
            if (root != null) {
                final AccessibilityNodeInfo match = findMatching(root, predicate);
                if (match != null) {
                    return match;
                }
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                throw new AssertionError(
                        "Timed out after "
                                + timeoutMs
                                + "ms waiting for matching accessibility node");
            }
            SystemClock.sleep(POLL_INTERVAL_MS);
        }
    }

    /**
     * Polls until the active window has a valid refreshed root and no node in its hierarchy
     * satisfies {@code predicate}.
     *
     * @param service active {@link UiAutomation} instance
     * @param predicate predicate that must match zero nodes
     * @param timeoutMs maximum time to wait in milliseconds
     */
    public static void awaitNoMatchingNode(
            final UiAutomation service, final NodePredicate predicate, final long timeoutMs) {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(predicate, "predicate");
        final long deadline = SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
        while (true) {
            final AccessibilityNodeInfo root = tryFreshRoot(service, null);
            if (root != null && findMatching(root, predicate) == null) {
                return;
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                throw new AssertionError(
                        "Timed out after "
                                + timeoutMs
                                + "ms waiting for matching accessibility node to disappear");
            }
            SystemClock.sleep(POLL_INTERVAL_MS);
        }
    }

    private static AccessibilityNodeInfo tryFreshRoot(
            final UiAutomation service, final String expectedPackageName) {
        clearCacheIfSupported(service);
        final AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null || !root.refresh()) {
            return null;
        }
        if (expectedPackageName != null
                && !TextUtils.equals(expectedPackageName, root.getPackageName())) {
            return null;
        }
        return root;
    }

    private static AccessibilityNodeInfo findMatching(
            final AccessibilityNodeInfo node, final NodePredicate predicate) {
        if (node == null) {
            return null;
        }
        if (predicate.test(node)) {
            return node;
        }
        final int childCount = node.getChildCount();
        for (int index = 0; index < childCount; index++) {
            final AccessibilityNodeInfo child = node.getChild(index);
            if (child == null || !child.refresh()) {
                continue;
            }
            final AccessibilityNodeInfo match = findMatching(child, predicate);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    private static AccessibilityManager accessibilityManager(final Context context) {
        Objects.requireNonNull(context, "context");
        final AccessibilityManager manager =
                (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        assertNotNull("AccessibilityManager service must be available", manager);
        return manager;
    }

    private static void awaitTouchExplorationQuietly(
            final Context context, final boolean expected, final long timeoutMs) {
        if (context == null) {
            return;
        }
        final AccessibilityManager manager =
                (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager == null || manager.isTouchExplorationEnabled() == expected) {
            return;
        }
        final TouchExplorationListener listener = new TouchExplorationListener(expected);
        manager.addTouchExplorationStateChangeListener(listener);
        try {
            final long deadline = SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
            while (manager.isTouchExplorationEnabled() != expected) {
                final long remaining = deadline - SystemClock.uptimeMillis();
                if (remaining <= 0L) {
                    return;
                }
                listener.mReady.block(Math.min(remaining, POLL_INTERVAL_MS));
            }
        } finally {
            manager.removeTouchExplorationStateChangeListener(listener);
        }
    }

    private static final class SyncedStatement extends Statement {
        private final Statement mBase;
        private final boolean mRequireTouchExploration;
        private final long mTimeoutMs;

        SyncedStatement(
                final Statement base, final boolean requireTouchExploration, final long timeoutMs) {
            mBase = base;
            mRequireTouchExploration = requireTouchExploration;
            mTimeoutMs = timeoutMs;
        }

        @Override
        public void evaluate() throws Throwable {
            final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
            final Context context = instrumentation.getTargetContext();
            final UiAutomation service = instrumentation.getUiAutomation();
            final AccessibilityServiceInfo initialInfo = service.getServiceInfo();
            final int originalFlags = initialInfo != null ? initialInfo.flags : 0;
            final boolean hadInfo = initialInfo != null;
            Throwable primaryFailure = null;
            try {
                awaitAccessibilityEnabled(context, mTimeoutMs);
                if (mRequireTouchExploration) {
                    enableTouchExploration(service, context, mTimeoutMs);
                }
                mBase.evaluate();
            } catch (final Throwable thrown) {
                primaryFailure = thrown;
                throw thrown;
            } finally {
                if (hadInfo) {
                    try {
                        final UiAutomation restored = instrumentation.getUiAutomation();
                        restoreServiceFlags(restored, context, originalFlags, mTimeoutMs);
                    } catch (final Throwable restoreFailure) {
                        if (primaryFailure != null) {
                            primaryFailure.addSuppressed(restoreFailure);
                        } else {
                            throw restoreFailure;
                        }
                    }
                }
            }
        }
    }

    private static final class StateListener
            implements AccessibilityManager.AccessibilityStateChangeListener {
        private final boolean mExpected;
        private final ConditionVariable mReady = new ConditionVariable();

        StateListener(final boolean expected) {
            mExpected = expected;
        }

        @Override
        public void onAccessibilityStateChanged(final boolean enabled) {
            if (enabled == mExpected) {
                mReady.open();
            }
        }
    }

    private static final class TouchExplorationListener
            implements AccessibilityManager.TouchExplorationStateChangeListener {
        private final boolean mExpected;
        private final ConditionVariable mReady = new ConditionVariable();

        TouchExplorationListener(final boolean expected) {
            mExpected = expected;
        }

        @Override
        public void onTouchExplorationStateChanged(final boolean enabled) {
            if (enabled == mExpected) {
                mReady.open();
            }
        }
    }

    @RequiresApi(34)
    private static final class Api34UiAutomation {
        private Api34UiAutomation() {}

        static void clearCache(final UiAutomation service) {
            service.clearCache();
        }
    }
}
