// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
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

    interface FocusCallback {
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
        host.addOnAttachStateChangeListener(pending);
        host.addOnLayoutChangeListener(pending);
        host.post(pending);
    }

    static boolean tryFocusPrimaryContent(@NonNull final ViewGroup host) {
        if (!host.isAttachedToWindow()) {
            return false;
        }
        if (host.hasFocus() && !host.isFocused()) {
            return true;
        }
        if (focusFirstCandidateIn(host)) {
            return true;
        }
        return host.hasFocus() && !host.isFocused();
    }

    private static boolean focusFirstCandidateIn(@NonNull final ViewGroup host) {
        final int count = host.getChildCount();
        if (count == 0) {
            return false;
        }
        final List<View> ordered = orderedChildren(host, count);
        for (int index = 0; index < ordered.size(); index++) {
            final View child = ordered.get(index);
            if (child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (child instanceof ViewGroup) {
                final AbstractAdapterView<?, ?> nested = findNestedCollection((ViewGroup) child);
                if (nested != null) {
                    if (tryFocusPrimaryContent(nested)) {
                        return true;
                    }
                    continue;
                }
                if (isFocusableCandidate(child) && child.requestFocus()) {
                    return true;
                }
                if (focusFirstFocusableDescendant((ViewGroup) child)) {
                    return true;
                }
            } else if (isFocusableCandidate(child) && child.requestFocus()) {
                return true;
            }
        }
        return false;
    }

    private static List<View> orderedChildren(@NonNull final ViewGroup host, final int count) {
        final List<View> children = new ArrayList<>(count);
        if (!(host instanceof AbstractAdapterView)) {
            for (int index = 0; index < count; index++) {
                children.add(host.getChildAt(index));
            }
            return children;
        }
        final AbstractAdapterView<?, ?> collection = (AbstractAdapterView<?, ?>) host;
        final int[] positions = new int[count];
        for (int index = 0; index < count; index++) {
            final View child = collection.getChildAt(index);
            final int pos = collection.getPositionForView(child);
            positions[index] = pos >= 0 ? pos : Integer.MAX_VALUE;
            children.add(child);
        }
        // Insertion sort in ascending adapter-position order (count is small: visible items only).
        for (int i = 1; i < count; i++) {
            final View child = children.get(i);
            final int pos = positions[i];
            int j = i - 1;
            while (j >= 0 && positions[j] > pos) {
                children.set(j + 1, children.get(j));
                positions[j + 1] = positions[j];
                j--;
            }
            children.set(j + 1, child);
            positions[j + 1] = pos;
        }
        return children;
    }

    private static boolean isFocusableCandidate(@NonNull final View view) {
        return view.getVisibility() == View.VISIBLE && view.isFocusable() && view.isEnabled();
    }

    private static boolean focusFirstFocusableDescendant(@NonNull final ViewGroup group) {
        if (group.getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
            return false;
        }
        final int count = group.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = group.getChildAt(index);
            if (child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (isFocusableCandidate(child) && child.requestFocus()) {
                return true;
            }
            if (child instanceof ViewGroup && focusFirstFocusableDescendant((ViewGroup) child)) {
                return true;
            }
        }
        return false;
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
            if (child instanceof ViewGroup) {
                final AbstractAdapterView<?, ?> nested = findNestedCollection((ViewGroup) child);
                if (nested != null) {
                    return nested;
                }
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
        if (!animatorsEnabled() || !view.isAttachedToWindow()) {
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
        final FocusLiftCleanup cleanup = new FocusLiftCleanup(view, animator);
        animator.addListener(cleanup);
        view.addOnAttachStateChangeListener(cleanup);
        view.setTag(R.id.tv_focus_animator_tag, cleanup);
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
        if (existing instanceof FocusLiftCleanup) {
            ((FocusLiftCleanup) existing).cancel();
        } else if (existing instanceof ObjectAnimator) {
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

    private static final class FocusLiftCleanup extends AnimatorListenerAdapter
            implements View.OnAttachStateChangeListener {
        private final View mView;
        private final ObjectAnimator mAnimator;

        private FocusLiftCleanup(final View view, final ObjectAnimator animator) {
            mView = view;
            mAnimator = animator;
        }

        void cancel() {
            mView.removeOnAttachStateChangeListener(this);
            if (mView.getTag(R.id.tv_focus_animator_tag) == this) {
                mView.setTag(R.id.tv_focus_animator_tag, null);
            }
            mAnimator.removeListener(this);
            mAnimator.cancel();
        }

        @Override
        public void onAnimationEnd(final Animator animation) {
            mView.removeOnAttachStateChangeListener(this);
            if (mView.getTag(R.id.tv_focus_animator_tag) == this) {
                mView.setTag(R.id.tv_focus_animator_tag, null);
            }
        }

        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            cancel();
        }
    }

    private static final class InitialContentFocus
            implements Runnable, View.OnLayoutChangeListener, View.OnAttachStateChangeListener {
        private static final int MAX_RETRIES = 4;

        private final ViewGroup mHost;
        private int mAttempts;
        private boolean mFinished;

        private InitialContentFocus(final ViewGroup host) {
            mHost = host;
        }

        @Override
        public void onViewAttachedToWindow(final View view) {
            if (!mFinished && tryFocusPrimaryContent(mHost)) {
                finish();
            }
        }

        @Override
        public void onViewDetachedFromWindow(final View view) {
            finish();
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
            if (!mFinished && mHost.isAttachedToWindow() && tryFocusPrimaryContent(mHost)) {
                finish();
            }
        }

        @Override
        public void run() {
            if (mFinished) {
                return;
            }
            if ((mHost.isAttachedToWindow() && tryFocusPrimaryContent(mHost))
                    || ++mAttempts >= MAX_RETRIES) {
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
