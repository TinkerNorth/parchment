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
    private static final ResetLiftOnDetach RESET_ON_DETACH = new ResetLiftOnDetach();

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
     * Requests initial TV focus on the first focusable item inside {@code host} once laid out.
     *
     * <p>Never steals focus if a child inside {@code host} already holds focus (e.g. after state
     * restoration or user navigation).
     */
    public static void requestInitialContentFocus(@NonNull final ViewGroup host) {
        if (!TvMode.isTelevision(host.getContext())) {
            return;
        }
        if (host.isLaidOut() && tryFocusPrimaryContent(host)) {
            return;
        }
        final InitialContentFocus pending = new InitialContentFocus(host);
        host.addOnAttachStateChangeListener(pending);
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
        View first = null;
        int firstPosition = Integer.MAX_VALUE;
        final int count = host.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = host.getChildAt(index);
            final int position =
                    host instanceof AbstractAdapterView
                            ? ((AbstractAdapterView<?, ?>) host).getPositionForView(child)
                            : index;
            if (position >= 0 && position < firstPosition && child.hasFocusable()) {
                first = child;
                firstPosition = position;
                if (position == 0) {
                    break;
                }
            }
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
        cancelLift(view);
        // A card can leave the window before the adapter unbinds it, even with motion disabled.
        view.addOnAttachStateChangeListener(RESET_ON_DETACH);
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
        cancelLift(view);
        view.setScaleX(UNFOCUSED_SCALE);
        view.setScaleY(UNFOCUSED_SCALE);
        view.setTranslationZ(0f);
    }

    private static void cancelLift(final View view) {
        view.removeOnAttachStateChangeListener(RESET_ON_DETACH);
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

    private static final class ResetLiftOnDetach implements View.OnAttachStateChangeListener {
        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            resetForRecycle(view);
        }
    }

    private static final class FocusLiftListener implements View.OnFocusChangeListener {
        @Nullable private final FocusCallback mCallback;

        private FocusLiftListener(@Nullable final FocusCallback callback) {
            mCallback = callback;
        }

        @Override
        public void onFocusChange(final View view, final boolean hasFocus) {
            if (!view.isAttachedToWindow()) {
                return;
            }
            applyFocusLift(view, hasFocus);
            if (mCallback != null) {
                mCallback.onFocusChanged(hasFocus);
            }
        }
    }

    private static final class InitialContentFocus
            implements Runnable, View.OnLayoutChangeListener, View.OnAttachStateChangeListener {
        private static final int MAX_RETRIES = 4;

        private final ViewGroup mHost;
        private final boolean mHadFocus;
        private int mAttempts;
        private boolean mFinished;

        private InitialContentFocus(final ViewGroup host) {
            mHost = host;
            mHadFocus = host.isAttachedToWindow() && host.hasFocus();
        }

        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            finish();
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
            mHost.removeOnAttachStateChangeListener(this);
            mHost.removeOnLayoutChangeListener(this);
            mHost.removeCallbacks(this);
        }
    }
}
