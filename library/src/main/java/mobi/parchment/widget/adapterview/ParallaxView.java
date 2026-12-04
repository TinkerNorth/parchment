// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.Objects;

/**
 * Pairs two Parchment collections along one scroll axis. Add the background first and the
 * foreground second. Set adapters and configure snap, paging and input on the foreground normally.
 * A logical scene is a list item, a regular grid band, or a patterned group on its own plane.
 */
public final class ParallaxView extends FrameLayout {
    private ParallaxProjection mProjection = new ParallaxProjection();
    private final PlaneEvents mEvents = new PlaneEvents(this);
    private final ParallaxMotionPreference mMotion;
    private ParallaxOptions mOptions = ParallaxOptions.DEFAULT;
    private AbstractAdapterView<?, ?> mBackground;
    private AbstractAdapterView<?, ?> mForeground;
    private Decoration mDecoration;
    private OnHierarchyChangeListener mHierarchyListener;
    private long mConfigurationGeneration;
    private boolean mLayingOut;
    private boolean mProjecting;
    private boolean mMotionEnabled = true;
    private boolean mRetryPosted;

    public ParallaxView(final Context context) {
        this(context, null);
    }

    public ParallaxView(final Context context, final AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ParallaxView(final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
        mMotion = new ParallaxMotionPreference(this);
        super.setOnHierarchyChangeListener(mEvents);
    }

    /**
     * Replaces the presentation and scene mapping together, including when the collection is idle.
     */
    public void setOptions(final ParallaxOptions options) {
        if (mOptions == Objects.requireNonNull(options, "options")) return;
        mOptions = options;
        resetProjection();
        dataChanged();
    }

    /** Returns the current immutable configuration. */
    public ParallaxOptions getOptions() {
        return mOptions;
    }

    /**
     * Disabling motion holds each scene still and cuts at handoff. System motion settings also
     * apply.
     */
    public void setMotionEnabled(final boolean enabled) {
        if (mMotionEnabled == enabled) return;
        mMotionEnabled = enabled;
        mConfigurationGeneration++;
        dataChanged();
    }

    @Override
    public void addView(final View child, final int index, final ViewGroup.LayoutParams params) {
        if (!(child instanceof AbstractAdapterView)) {
            throw new IllegalArgumentException(
                    "Each parallax plane must be a Parchment collection");
        }
        if (((AbstractAdapterView<?, ?>) child).sceneLayout() instanceof SpatialLayout) {
            throw new IllegalArgumentException(
                    child.getClass().getSimpleName() + " does not form sequential parallax scenes");
        }
        if (getChildCount() == 2) {
            throw new IllegalStateException("ParallaxView accepts a background and a foreground");
        }
        if (getChildCount() == 1) {
            final LayoutManager<?> existing = planeAt(0).sceneLayout();
            final LayoutManager<?> incoming = ((AbstractAdapterView<?, ?>) child).sceneLayout();
            if (existing.isVerticalScroll() != incoming.isVerticalScroll()) {
                throw new IllegalArgumentException(
                        "Both parallax planes must use the same scroll axis");
            }
        }
        super.addView(child, index, params);
    }

    @Override
    public void setOnHierarchyChangeListener(final OnHierarchyChangeListener listener) {
        mHierarchyListener = listener;
    }

    private AbstractAdapterView<?, ?> planeAt(final int index) {
        return (AbstractAdapterView<?, ?>) getChildAt(index);
    }

    private void updatePlanes() {
        final AbstractAdapterView<?, ?> background = planeAt(0);
        final AbstractAdapterView<?, ?> foreground = planeAt(1);
        if (background == mBackground && foreground == mForeground) return;
        resetProjection();
        if (mForeground != null) mForeground.setSceneHost(null, false);
        if (mBackground != null && mBackground != background) {
            mBackground.setSceneHost(null, false);
            mDecoration.restore(mBackground);
            mDecoration = null;
        }
        mForeground = foreground;
        mBackground = background;
        if (background != null && mDecoration == null) {
            mDecoration = new Decoration(background);
            background.setSceneHost(mEvents, true);
        }
        if (foreground != null) foreground.setSceneHost(mEvents, false);
        requestLayout();
    }

    @Override
    protected void onMeasure(final int widthSpec, final int heightSpec) {
        updatePlanes();
        int width = getPaddingLeft() + getPaddingRight();
        int height = getPaddingTop() + getPaddingBottom();
        int state = 0;
        final AbstractAdapterView<?, ?> foreground = mForeground;
        if (foreground != null && foreground.getVisibility() != GONE) {
            measureChildWithMargins(foreground, widthSpec, 0, heightSpec, 0);
            final LayoutParams params = (LayoutParams) foreground.getLayoutParams();
            width += foreground.getMeasuredWidth() + params.leftMargin + params.rightMargin;
            height += foreground.getMeasuredHeight() + params.topMargin + params.bottomMargin;
            state = foreground.getMeasuredState();
        }
        final int measuredWidth =
                resolveSizeAndState(Math.max(width, getSuggestedMinimumWidth()), widthSpec, state);
        final int measuredHeight =
                resolveSizeAndState(
                        Math.max(height, getSuggestedMinimumHeight()),
                        heightSpec,
                        state << MEASURED_HEIGHT_STATE_SHIFT);
        setMeasuredDimension(measuredWidth, measuredHeight);
        if (mForeground != null && mForeground.getVisibility() != GONE) {
            fitForegroundToHost(mForeground);
        }
        if (mBackground != null && mBackground.getVisibility() != GONE) {
            final int boundedWidth =
                    MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY);
            final int boundedHeight =
                    MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY);
            measureChildWithMargins(mBackground, boundedWidth, 0, boundedHeight, 0);
        }
    }

    private void fitForegroundToHost(final View foreground) {
        final LayoutParams params = (LayoutParams) foreground.getLayoutParams();
        final int width =
                params.width == LayoutParams.MATCH_PARENT
                        ? Math.max(
                                0,
                                getMeasuredWidth()
                                        - getPaddingLeft()
                                        - getPaddingRight()
                                        - params.leftMargin
                                        - params.rightMargin)
                        : foreground.getMeasuredWidth();
        final int height =
                params.height == LayoutParams.MATCH_PARENT
                        ? Math.max(
                                0,
                                getMeasuredHeight()
                                        - getPaddingTop()
                                        - getPaddingBottom()
                                        - params.topMargin
                                        - params.bottomMargin)
                        : foreground.getMeasuredHeight();
        if (width != foreground.getMeasuredWidth() || height != foreground.getMeasuredHeight()) {
            foreground.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(
            final boolean changed,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        mLayingOut = true;
        try {
            super.onLayout(changed, left, top, right, bottom);
        } finally {
            mLayingOut = false;
        }
        project();
    }

    private void project() {
        if (mLayingOut || mProjecting || mBackground == null) return;
        final long configuration = mConfigurationGeneration;
        mProjecting = true;
        try {
            if (mForeground == null
                    || mForeground.getVisibility() != VISIBLE
                    || mBackground.getVisibility() != VISIBLE) {
                mBackground.clearScene();
            } else {
                placeBackground(mForeground, mBackground, configuration);
            }
        } finally {
            mProjecting = false;
        }
    }

    private void resetProjection() {
        mConfigurationGeneration++;
        if (mProjecting) mProjection = new ParallaxProjection();
        else mProjection.clear();
    }

    private void placeBackground(
            final AbstractAdapterView<?, ?> foreground,
            final AbstractAdapterView<?, ?> background,
            final long configuration) {
        final LayoutManager<?> source = foreground.sceneLayout();
        final ParallaxProjection.Plane front = source.sceneGeometry();
        final ParallaxProjection.Plane back = background.sceneLayout().sceneGeometry();
        final long frontGeneration = front.generation();
        final long backGeneration = back.generation();
        final boolean reducedMotion = !mMotionEnabled || !mMotion.isEnabled();
        final ParallaxProjection projection = mProjection;
        try {
            final boolean resolved =
                    projection.resolve(
                            front,
                            source.sceneAnchor(),
                            source.sceneAnchorStart(),
                            source.sceneAlignment(),
                            back,
                            mOptions,
                            reducedMotion);
            if (isCurrent(configuration, front, frontGeneration, back, backGeneration)) {
                if (!resolved) {
                    background.clearScene();
                    return;
                }
                background.placeScene(
                        projection.mScene,
                        projection.mStart,
                        projection.mIsolated,
                        projection.mWrap,
                        projection.mReadingLine);
            }
        } catch (final IllegalStateException
                | IllegalArgumentException
                | IndexOutOfBoundsException changed) {
            if (isCurrent(configuration, front, frontGeneration, back, backGeneration))
                throw changed;
        }
        if (isCurrent(configuration, front, frontGeneration, back, backGeneration)) return;
        if (mBackground != null) mBackground.clearScene();
        dataChanged();
    }

    private boolean isCurrent(
            final long configuration,
            final ParallaxProjection.Plane front,
            final long frontGeneration,
            final ParallaxProjection.Plane back,
            final long backGeneration) {
        return configuration == mConfigurationGeneration
                && frontGeneration == front.generation()
                && backGeneration == back.generation();
    }

    private void dataChanged() {
        if (!mProjecting && !mLayingOut && !isInLayout()) {
            requestLayout();
        } else if (!mRetryPosted) {
            mRetryPosted = true;
            post(mEvents);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mMotion.observe();
    }

    @Override
    protected void onDetachedFromWindow() {
        mMotion.stop();
        removeCallbacks(mEvents);
        mRetryPosted = false;
        super.onDetachedFromWindow();
    }

    private static final class PlaneEvents
            implements SceneHost, OnHierarchyChangeListener, Runnable {
        private final ParallaxView mHost;

        PlaneEvents(final ParallaxView host) {
            mHost = host;
        }

        @Override
        public void onForegroundCommitted() {
            mHost.project();
        }

        @Override
        public void onSceneDataChanged() {
            mHost.dataChanged();
        }

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            mHost.updatePlanes();
            if (mHost.mHierarchyListener != null)
                mHost.mHierarchyListener.onChildViewAdded(parent, child);
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            mHost.updatePlanes();
            if (mHost.mHierarchyListener != null)
                mHost.mHierarchyListener.onChildViewRemoved(parent, child);
        }

        @Override
        public void run() {
            mHost.mRetryPosted = false;
            mHost.requestLayout();
        }
    }

    private static final class Decoration {
        private final int mAccessibility;
        private final int mDescendants;
        private final boolean mFocusable;
        private final int mFocusMode;
        private final boolean mTouchFocus;

        Decoration(final ViewGroup plane) {
            mAccessibility = plane.getImportantForAccessibility();
            mDescendants = plane.getDescendantFocusability();
            mTouchFocus = plane.isFocusableInTouchMode();
            mFocusable = plane.isFocusable();
            mFocusMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? plane.getFocusable() : 0;
            plane.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            plane.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            plane.setFocusable(false);
            if (plane.hasFocus()) plane.clearFocus();
        }

        void restore(final ViewGroup plane) {
            plane.setImportantForAccessibility(mAccessibility);
            plane.setDescendantFocusability(mDescendants);
            plane.setFocusableInTouchMode(mTouchFocus);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) plane.setFocusable(mFocusMode);
            else plane.setFocusable(mFocusable);
        }
    }
}
