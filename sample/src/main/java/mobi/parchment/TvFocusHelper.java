// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.sample.R;

/**
 * GPU-only focus lift helper for Android TV cards.
 *
 * <p>Uses {@link ObjectAnimator} on {@code scaleX}, {@code scaleY}, and {@code translationZ} (never
 * {@link View#animate()}, which sets {@code hasTransientState(true)} and interferes with {@code
 * SharedRowPool} / {@code AdapterViewManager} recycling, and never calls {@code requestLayout()} or
 * {@code bringToFront()}).
 */
public final class TvFocusHelper {
    static final float FOCUSED_SCALE = 1.05f;
    static final float UNFOCUSED_SCALE = 1.0f;
    static final long ANIMATION_DURATION_MS = 110L;

    private static final DecelerateInterpolator INTERPOLATOR = new DecelerateInterpolator();

    interface FocusCallback {
        void onFocusChanged(@NonNull View view, boolean hasFocus);
    }

    private TvFocusHelper() {}

    /** Disables child and padding clipping so 1.05x focus lift and gold rings paint cleanly. */
    public static void disableClippingForFocus(@NonNull final ViewGroup container) {
        container.setClipChildren(false);
        container.setClipToPadding(false);
    }

    /** Installs a recycling-safe GPU focus lift listener on {@code view}. */
    public static void installFocusLift(
            @NonNull final View view, @Nullable final FocusCallback callback) {
        view.setOnFocusChangeListener(new FocusLiftListener(callback));
    }

    /** Animates (or snaps when animators are disabled) {@code view} to its focused/resting lift. */
    public static void applyFocusLift(@NonNull final View view, final boolean focused) {
        cancelAnimator(view);
        final float targetScale = focused ? FOCUSED_SCALE : UNFOCUSED_SCALE;
        final float targetTranslationZ =
                focused ? view.getResources().getDimension(R.dimen.tv_focus_elevation) : 0f;
        if (!animatorsEnabled()) {
            view.setScaleX(targetScale);
            view.setScaleY(targetScale);
            view.setTranslationZ(targetTranslationZ);
            return;
        }
        final ObjectAnimator animator =
                ObjectAnimator.ofPropertyValuesHolder(
                        view,
                        PropertyValuesHolder.ofFloat(View.SCALE_X, view.getScaleX(), targetScale),
                        PropertyValuesHolder.ofFloat(View.SCALE_Y, view.getScaleY(), targetScale),
                        PropertyValuesHolder.ofFloat(
                                View.TRANSLATION_Z, view.getTranslationZ(), targetTranslationZ));
        animator.setDuration(ANIMATION_DURATION_MS);
        animator.setInterpolator(INTERPOLATOR);
        view.setTag(R.id.tv_focus_animator_tag, animator);
        animator.start();
    }

    /** Cancels any running lift animation and snaps {@code view} to resting 1.0x / 0dp Z. */
    public static void resetForRecycle(@NonNull final View view) {
        cancelAnimator(view);
        view.setScaleX(UNFOCUSED_SCALE);
        view.setScaleY(UNFOCUSED_SCALE);
        view.setTranslationZ(0f);
    }

    private static void cancelAnimator(final View view) {
        final Object existing = view.getTag(R.id.tv_focus_animator_tag);
        if (existing instanceof ObjectAnimator) {
            ((ObjectAnimator) existing).cancel();
            view.setTag(R.id.tv_focus_animator_tag, null);
        }
    }

    private static boolean animatorsEnabled() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return ValueAnimator.areAnimatorsEnabled();
        }
        return true;
    }

    private static final class FocusLiftListener implements View.OnFocusChangeListener {
        @Nullable private final FocusCallback mCallback;

        private FocusLiftListener(@Nullable final FocusCallback callback) {
            mCallback = callback;
        }

        @Override
        public void onFocusChange(final View view, final boolean hasFocus) {
            applyFocusLift(view, hasFocus);
            if (mCallback != null) {
                mCallback.onFocusChanged(view, hasFocus);
            }
        }
    }
}
