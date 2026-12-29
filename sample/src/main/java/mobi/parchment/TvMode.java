// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.sample.R;

/**
 * Shared Android TV / Google TV detection, overscan, and confirm-key helpers for {@code :sample}.
 */
public final class TvMode {
    public static final String EXTRA_TV_MODE = "tv_mode";

    private static final int OVERSCAN_HORIZONTAL_DP = 48;
    private static final int OVERSCAN_VERTICAL_DP = 27;

    @Nullable private static volatile Boolean sOverrideForTest;

    private TvMode() {}

    /**
     * Forces TV mode on or off for deterministic tests, or clears the override when {@code null}.
     */
    static void setOverrideForTest(@Nullable final Boolean override) {
        sOverrideForTest = override;
    }

    /**
     * Returns {@code true} when running on Android TV / Google TV or when {@link #EXTRA_TV_MODE}
     * explicitly requests TV mode on an {@link Activity} intent.
     */
    public static boolean isTelevision(@Nullable final Context context) {
        final Boolean override = sOverrideForTest;
        if (override != null) {
            return override.booleanValue();
        }
        if (context == null) {
            return false;
        }
        final Activity activity = findActivity(context);
        if (activity != null) {
            final Intent intent = activity.getIntent();
            if (intent != null && intent.hasExtra(EXTRA_TV_MODE)) {
                return intent.getBooleanExtra(EXTRA_TV_MODE, false);
            }
        }
        final Configuration config = context.getResources().getConfiguration();
        if ((config.uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION) {
            return true;
        }
        final Object service = context.getSystemService(Context.UI_MODE_SERVICE);
        if (service instanceof UiModeManager
                && ((UiModeManager) service).getCurrentModeType()
                        == Configuration.UI_MODE_TYPE_TELEVISION) {
            return true;
        }
        final PackageManager pm = context.getPackageManager();
        return pm != null && pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK);
    }

    /** Returns {@code activity}'s currently focused view, falling back to decor tree lookup. */
    @Nullable
    static View findCurrentFocus(@NonNull final Activity activity) {
        final View focused = activity.getCurrentFocus();
        if (focused != null) {
            return focused;
        }
        final Window window = activity.getWindow();
        if (window == null) {
            return null;
        }
        final View decor = window.getDecorView();
        return decor != null ? decor.findFocus() : null;
    }

    /** Returns {@code true} when {@code activity}'s focused view is a text editor. */
    static boolean isEditingText(@NonNull final Activity activity) {
        final View focused = findCurrentFocus(activity);
        return focused != null && focused.onCheckIsTextEditor();
    }

    /** Returns {@code true} for standard Android TV remote and gamepad confirm keys. */
    public static boolean isConfirmKey(final int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    /** Returns the 5% overscan-safe horizontal inset in pixels (48dp in TV mode, 0 otherwise). */
    public static int overscanHorizontalPx(@NonNull final Context context) {
        if (!isTelevision(context)) {
            return 0;
        }
        final int fromRes =
                context.getResources().getDimensionPixelSize(R.dimen.tv_overscan_horizontal);
        if (fromRes > 0) {
            return fromRes;
        }
        return dpPx(context, OVERSCAN_HORIZONTAL_DP);
    }

    /** Returns the 5% overscan-safe vertical inset in pixels (27dp in TV mode, 0 otherwise). */
    public static int overscanVerticalPx(@NonNull final Context context) {
        if (!isTelevision(context)) {
            return 0;
        }
        final int fromRes =
                context.getResources().getDimensionPixelSize(R.dimen.tv_overscan_vertical);
        if (fromRes > 0) {
            return fromRes;
        }
        return dpPx(context, OVERSCAN_VERTICAL_DP);
    }

    /** Applies 5% overscan-safe padding to {@code view} when running in TV mode. */
    public static void applyOverscanPadding(@NonNull final View view) {
        final Context context = view.getContext();
        if (!isTelevision(context)) {
            return;
        }
        final int horizontal = overscanHorizontalPx(context);
        final int vertical = overscanVerticalPx(context);
        applyOverscanInternal(view, horizontal, vertical, horizontal, vertical);
    }

    /** Applies only horizontal 5% overscan-safe padding (e.g. when a hint bar owns the bottom). */
    public static void applyHorizontalOverscanPadding(@NonNull final View view) {
        final Context context = view.getContext();
        if (!isTelevision(context)) {
            return;
        }
        final int horizontal = overscanHorizontalPx(context);
        applyOverscanInternal(view, horizontal, 0, horizontal, 0);
    }

    /** Applies 5% horizontal and top overscan-safe padding (e.g. for top headers above content). */
    public static void applyTopAndHorizontalOverscanPadding(@NonNull final View view) {
        final Context context = view.getContext();
        if (!isTelevision(context)) {
            return;
        }
        final int horizontal = overscanHorizontalPx(context);
        final int vertical = overscanVerticalPx(context);
        applyOverscanInternal(view, horizontal, vertical, horizontal, 0);
    }

    private static void applyOverscanInternal(
            @NonNull final View view,
            final int overscanLeft,
            final int overscanTop,
            final int overscanRight,
            final int overscanBottom) {
        final int baseLeft = view.getPaddingLeft();
        final int baseTop = view.getPaddingTop();
        final int baseRight = view.getPaddingRight();
        final int baseBottom = view.getPaddingBottom();
        view.setPadding(
                Math.max(baseLeft, overscanLeft),
                Math.max(baseTop, overscanTop),
                Math.max(baseRight, overscanRight),
                Math.max(baseBottom, overscanBottom));
        if (view.getFitsSystemWindows()) {
            view.setOnApplyWindowInsetsListener(
                    new OverscanInsetsListener(
                            baseLeft,
                            baseTop,
                            baseRight,
                            baseBottom,
                            overscanLeft,
                            overscanTop,
                            overscanRight,
                            overscanBottom));
            view.requestApplyInsets();
        }
    }

    /** Applies 5% overscan-safe padding to the first content child of {@code activity} on TV. */
    public static void applyOverscanToActivityRoot(@NonNull final Activity activity) {
        if (!isTelevision(activity)) {
            return;
        }
        final View content = activity.findViewById(android.R.id.content);
        if (content instanceof android.view.ViewGroup) {
            final android.view.ViewGroup group = (android.view.ViewGroup) content;
            if (group.getChildCount() > 0) {
                applyOverscanPadding(group.getChildAt(0));
            }
        }
    }

    static int dpPx(@NonNull final Context context, final int dp) {
        return Math.max(1, Math.round(dp * context.getResources().getDisplayMetrics().density));
    }

    @Nullable
    private static Activity findActivity(@Nullable final Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            final Context next = ((ContextWrapper) current).getBaseContext();
            if (next == current) {
                return null;
            }
            current = next;
        }
        return null;
    }

    private static final class OverscanInsetsListener implements View.OnApplyWindowInsetsListener {
        private final int mBaseLeft;
        private final int mBaseTop;
        private final int mBaseRight;
        private final int mBaseBottom;
        private final int mOverscanLeft;
        private final int mOverscanTop;
        private final int mOverscanRight;
        private final int mOverscanBottom;

        private OverscanInsetsListener(
                final int baseLeft,
                final int baseTop,
                final int baseRight,
                final int baseBottom,
                final int overscanLeft,
                final int overscanTop,
                final int overscanRight,
                final int overscanBottom) {
            mBaseLeft = baseLeft;
            mBaseTop = baseTop;
            mBaseRight = baseRight;
            mBaseBottom = baseBottom;
            mOverscanLeft = overscanLeft;
            mOverscanTop = overscanTop;
            mOverscanRight = overscanRight;
            mOverscanBottom = overscanBottom;
        }

        @Override
        public WindowInsets onApplyWindowInsets(final View view, final WindowInsets insets) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                final Insets system =
                        insets.getInsets(
                                WindowInsets.Type.systemBars()
                                        | WindowInsets.Type.displayCutout()
                                        | WindowInsets.Type.ime());
                view.setPadding(
                        Math.max(mBaseLeft + system.left, mOverscanLeft),
                        Math.max(mBaseTop + system.top, mOverscanTop),
                        Math.max(mBaseRight + system.right, mOverscanRight),
                        Math.max(mBaseBottom + system.bottom, mOverscanBottom));
                return WindowInsets.CONSUMED;
            }
            return applyLegacyInsets(view, insets);
        }

        @SuppressWarnings("deprecation") // API 21–29 expose only system window inset getters.
        private WindowInsets applyLegacyInsets(final View view, final WindowInsets insets) {
            view.setPadding(
                    Math.max(mBaseLeft + insets.getSystemWindowInsetLeft(), mOverscanLeft),
                    Math.max(mBaseTop + insets.getSystemWindowInsetTop(), mOverscanTop),
                    Math.max(mBaseRight + insets.getSystemWindowInsetRight(), mOverscanRight),
                    Math.max(mBaseBottom + insets.getSystemWindowInsetBottom(), mOverscanBottom));
            return insets.consumeSystemWindowInsets();
        }
    }
}
