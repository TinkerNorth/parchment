// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.view.KeyEvent;
import android.view.View;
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
        if (context instanceof Activity) {
            final Intent intent = ((Activity) context).getIntent();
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
        final int left = Math.max(view.getPaddingLeft(), horizontal);
        final int top = Math.max(view.getPaddingTop(), vertical);
        final int right = Math.max(view.getPaddingRight(), horizontal);
        final int bottom = Math.max(view.getPaddingBottom(), vertical);
        view.setPadding(left, top, right, bottom);
    }

    /** Applies only horizontal 5% overscan-safe padding (e.g. when a hint bar owns the bottom). */
    public static void applyHorizontalOverscanPadding(@NonNull final View view) {
        final Context context = view.getContext();
        if (!isTelevision(context)) {
            return;
        }
        final int horizontal = overscanHorizontalPx(context);
        final int left = Math.max(view.getPaddingLeft(), horizontal);
        final int right = Math.max(view.getPaddingRight(), horizontal);
        view.setPadding(left, view.getPaddingTop(), right, view.getPaddingBottom());
    }

    /** Applies 5% horizontal and top overscan-safe padding (e.g. for top headers above content). */
    public static void applyTopAndHorizontalOverscanPadding(@NonNull final View view) {
        final Context context = view.getContext();
        if (!isTelevision(context)) {
            return;
        }
        final int horizontal = overscanHorizontalPx(context);
        final int vertical = overscanVerticalPx(context);
        final int left = Math.max(view.getPaddingLeft(), horizontal);
        final int top = Math.max(view.getPaddingTop(), vertical);
        final int right = Math.max(view.getPaddingRight(), horizontal);
        view.setPadding(left, top, right, view.getPaddingBottom());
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
}
