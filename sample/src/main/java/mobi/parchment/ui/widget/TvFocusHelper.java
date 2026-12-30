// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;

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

    public interface FocusCallback {
        void onFocusChanged(boolean hasFocus);
    }

    private TvFocusHelper() {}

    /** Disables child and padding clipping so 1.05x focus lift and gold rings paint cleanly. */
    public static void disableClippingForFocus(@NonNull final ViewGroup container) {
        container.setClipChildren(false);
        container.setClipToPadding(false);
    }

    /**
     * Requests initial TV focus on Card 0 / primary item inside {@code host} once laid out.
     *
     * <p>Never steals focus if a child inside {@code host} already holds focus (e.g. after state
     * restoration or user navigation).
     */
    public static void requestInitialContentFocus(@NonNull final ViewGroup host) {
        if (!TvMode.isTelevision(host.getContext())) {
            return;
        }
        if (tryFocusPrimaryContent(host)) {
            return;
        }
        final InitialContentFocus pending = new InitialContentFocus(host);
        host.addOnLayoutChangeListener(pending);
        host.post(pending);
    }

    public static boolean tryFocusPrimaryContent(@NonNull final ViewGroup host) {
        if (host.hasFocus() && !host.isFocused()) {
            return true;
        }
        final View target = resolvePrimaryContentChild(host);
        if (target == null) {
            return false;
        }
        return target.requestFocus() || (host.hasFocus() && !host.isFocused());
    }

    @Nullable
    private static View resolvePrimaryContentChild(@NonNull final ViewGroup host) {
        if (host.getChildCount() == 0) {
            return null;
        }
        View first = null;
        if (host instanceof AbstractAdapterView) {
            final AbstractAdapterView<?, ?> collection = (AbstractAdapterView<?, ?>) host;
            final int count = collection.getChildCount();
            for (int index = 0; index < count; index++) {
                final View child = collection.getChildAt(index);
                if (collection.getPositionForView(child) == 0) {
                    first = child;
                    break;
                }
            }
        }
        if (first == null) {
            first = host.getChildAt(0);
        }
        if (first instanceof ViewGroup) {
            final AbstractAdapterView<?, ?> nested = findNestedCollection((ViewGroup) first);
            if (nested != null) {
                return resolvePrimaryContentChild(nested);
            }
        }
        return first;
    }

    @Nullable
    private static AbstractAdapterView<?, ?> findNestedCollection(@NonNull final ViewGroup group) {
        if (group instanceof AbstractAdapterView) {
            return (AbstractAdapterView<?, ?>) group;
        }
        final int count = group.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = group.getChildAt(index);
            if (child instanceof AbstractAdapterView) {
                return (AbstractAdapterView<?, ?>) child;
            }
        }
        return null;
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
                mCallback.onFocusChanged(hasFocus);
            }
        }
    }

    private static final class InitialContentFocus
            implements Runnable, View.OnLayoutChangeListener {
        private static final int MAX_RETRIES = 4;

        private final ViewGroup mHost;
        private final boolean mHadFocus;
        private int mAttempts;
        private boolean mFinished;

        private InitialContentFocus(final ViewGroup host) {
            mHost = host;
            mHadFocus = host.isAttachedToWindow() && host.hasFocus();
        }

        private boolean focusResolved() {
            return (mHadFocus && !mHost.hasFocus()) || tryFocusPrimaryContent(mHost);
        }

        @Override
        public void onLayoutChange(
                final View view,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            if (!mFinished && focusResolved()) {
                finish();
            }
        }

        @Override
        public void run() {
            if (mFinished) {
                return;
            }
            if (focusResolved() || ++mAttempts >= MAX_RETRIES) {
                finish();
                return;
            }
            mHost.post(this);
        }

        private void finish() {
            mFinished = true;
            mHost.removeOnLayoutChangeListener(this);
            mHost.removeCallbacks(this);
        }
    }
}
