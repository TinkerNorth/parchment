// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.Objects;

/** Shared projection, measurement and input isolation for paired collection hosts. */
abstract class ParallaxStage extends FrameLayout {
    private ParallaxProjection mProjection = new ParallaxProjection();
    private final PlaneEvents mEvents = new PlaneEvents(this);
    private final PassiveParallaxPrefetcher mPrefetcher = new PassiveParallaxPrefetcher();
    private final HardwareSurfaceHostSlot mSurfaceHostSlot = new HardwareSurfaceHostSlot(this);
    private final ParallaxMotionPreference mMotion;
    private ParallaxOptions mOptions = ParallaxOptions.DEFAULT;
    private AbstractAdapterView<?, ?> mBackground;
    private View mForeground;
    private AbstractAdapterView<?, ?> mNativeForeground;
    private Decoration mDecoration;
    private OnHierarchyChangeListener mHierarchyListener;
    private long mConfigurationGeneration;
    private boolean mLayingOut;
    private boolean mProjecting;
    private boolean mMotionEnabled = true;
    private boolean mHardwareBackgroundPlaneEnabled;
    private HardwareParallaxPlane mHardwarePlane;
    private HardwareParallaxPlane.Backend mHardwareBackendForTest;
    private boolean mRetryPosted;

    ParallaxStage(final Context context) {
        this(context, null);
    }

    ParallaxStage(final Context context, final AttributeSet attrs) {
        this(context, attrs, 0);
    }

    ParallaxStage(final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
        mMotion = new ParallaxMotionPreference(this);
        super.setOnHierarchyChangeListener(mEvents);
    }

    /**
     * Replaces the presentation and scene mapping together, including when the collection is idle.
     *
     * @param options immutable parallax options
     */
    public void setOptions(final ParallaxOptions options) {
        final ParallaxOptions next = Objects.requireNonNull(options, "options");
        final boolean unchanged = mOptions.equals(next);
        mOptions = next;
        if (unchanged) {
            return;
        }
        if (mHardwarePlane != null) {
            mHardwarePlane.markContentDirty();
        }
        resetProjection();
        dataChanged();
    }

    /**
     * Returns the current immutable configuration.
     *
     * @return active parallax options
     */
    public ParallaxOptions getOptions() {
        return mOptions;
    }

    /**
     * Disabling motion holds each scene still and cuts at handoff. System motion settings also
     * apply.
     *
     * @param enabled {@code true} to enable continuous parallax motion, {@code false} to hold still
     */
    public void setMotionEnabled(final boolean enabled) {
        if (mMotionEnabled == enabled) return;
        mMotionEnabled = enabled;
        mConfigurationGeneration++;
        if (mHardwarePlane != null) {
            if (!enabled) {
                mHardwarePlane.fallbackToCanvas();
            } else {
                mHardwarePlane.markContentDirty();
            }
        }
        dataChanged();
    }

    /**
     * Enables or disables the opt-in API 34+ hardware composer (DPU) background parallax plane.
     *
     * <p>Disabled ({@code false}) by default. On Android versions below API 34, or whenever the
     * host or background plane does not meet hardware composition eligibility requirements, the
     * stage transparently falls back to normal Canvas rendering.
     *
     * @param enabled {@code true} to opt in to hardware background plane composition, {@code false}
     *     to render the background exclusively through the standard View Canvas pipeline
     */
    public void setHardwareBackgroundPlaneEnabled(final boolean enabled) {
        if (mHardwareBackgroundPlaneEnabled == enabled) {
            return;
        }
        mHardwareBackgroundPlaneEnabled = enabled;
        if (enabled) {
            final HardwareParallaxPlane plane = ensureHardwarePlane();
            if (plane != null && isAttachedToWindow()) {
                plane.onStageAttached();
            }
        } else {
            final HardwareParallaxPlane plane = mHardwarePlane;
            mHardwarePlane = null;
            if (plane != null) {
                plane.onDisabled();
            }
            invalidate();
        }
    }

    /**
     * Returns whether the opt-in hardware composer background parallax plane is enabled.
     *
     * @return {@code true} if hardware background plane composition has been requested via {@link
     *     #setHardwareBackgroundPlaneEnabled(boolean)}, {@code false} otherwise
     */
    public boolean isHardwareBackgroundPlaneEnabled() {
        return mHardwareBackgroundPlaneEnabled;
    }

    /**
     * Returns whether the hardware composer background parallax plane is currently active and
     * presenting a latched hardware buffer on screen.
     *
     * @return {@code true} when a hardware background buffer is actively composited behind the
     *     foreground plane, {@code false} when disabled, unsupported, cold-starting, or fallen back
     *     to Canvas
     */
    public boolean isHardwareBackgroundPlaneActive() {
        return mHardwarePlane != null && mHardwarePlane.isActive();
    }

    final void installHardwareParallaxBackendForTest(final HardwareParallaxPlane.Backend backend) {
        mHardwareBackendForTest = backend;
        if (mHardwarePlane != null) {
            mHardwarePlane.onDisabled();
            mHardwarePlane = null;
        }
        if (mHardwareBackgroundPlaneEnabled) {
            final HardwareParallaxPlane plane = ensureHardwarePlane();
            if (plane != null && isAttachedToWindow()) {
                plane.onStageAttached();
            }
        }
    }

    final HardwareParallaxPlane hardwareParallaxPlaneForTest() {
        return mHardwarePlane;
    }

    final HardwareParallaxPlane.ParallaxSurfaceHost surfaceHostForTest() {
        return mSurfaceHostSlot.surfaceHost();
    }

    final boolean isChildrenDrawingOrderEnabledForTest() {
        return isChildrenDrawingOrderEnabled();
    }

    final boolean isInternalHardwareHost(final View view) {
        return mSurfaceHostSlot.isInternalHardwareHost(view);
    }

    final AbstractAdapterView<?, ?> backgroundPlaneView() {
        return mBackground;
    }

    final View foregroundPlaneView() {
        return mForeground;
    }

    final boolean isMotionEnabledForHardwarePlane() {
        return isContinuousMotionEnabled();
    }

    final boolean isForegroundThermallySevere() {
        return mNativeForeground != null
                && mNativeForeground.mFramePipeline.mTelemetry.currentThermalTier()
                        == ThermalGovernor.Tier.SEVERE;
    }

    private boolean isContinuousMotionEnabled() {
        if (!mMotionEnabled) {
            return false;
        }
        if (mMotion.isEnabled()) {
            return true;
        }
        if (!MotionSettings.isAnimatorGloballyDisabled()) {
            mMotion.onChange(false);
            return mMotion.isEnabled();
        }
        return false;
    }

    void syncForegroundBeforePreDraw() {}

    final void setInHardwarePreDraw(final boolean inPreDraw) {
        mSurfaceHostSlot.setInHardwarePreDraw(inPreDraw);
    }

    final void attachInternalSurfaceHost(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        mSurfaceHostSlot.attach(host);
    }

    final void detachInternalSurfaceHost(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        mSurfaceHostSlot.detach(host);
    }

    final void cancelDeferredSurfaceHostDetach() {
        mSurfaceHostSlot.cancelDeferredDetach();
    }

    final void layoutInternalSurfaceHost() {
        mSurfaceHostSlot.layoutToMatch(mBackground);
    }

    final void addInternalSurfaceHostView(final View host) {
        super.addView(host, getChildCount(), new LayoutParams(0, 0));
    }

    final void removeInternalSurfaceHostView(final View host) {
        removeView(host);
    }

    final void updateChildrenDrawingOrderEnabled(final boolean enabled) {
        setChildrenDrawingOrderEnabled(enabled);
    }

    final void onExternalSurfaceHostRemoved() {
        if (mHardwarePlane != null) {
            mHardwarePlane.onSurfaceHostRemovedExternally();
        }
    }

    final HardwareParallaxPlane.ParallaxSurfaceHost desiredSurfaceHostForDeferredSync() {
        return mHardwareBackgroundPlaneEnabled && isAttachedToWindow() && mHardwarePlane != null
                ? mHardwarePlane.surfaceHost()
                : null;
    }

    private HardwareParallaxPlane ensureHardwarePlane() {
        if (mHardwarePlane != null) {
            return mHardwarePlane;
        }
        final HardwareParallaxPlane.Backend backend =
                mHardwareBackendForTest != null
                        ? mHardwareBackendForTest
                        : HardwareParallaxPlane.defaultBackend(getContext());
        if (backend == null) {
            return null;
        }
        mHardwarePlane = new HardwareParallaxPlane(this, backend);
        return mHardwarePlane;
    }

    @Override
    public void addView(final View child, final int index, final ViewGroup.LayoutParams params) {
        final AbstractAdapterView<?, ?> nativeChild =
                AbstractAdapterView.asAdapterViewFromView(child);
        if (nativeChild != null) {
            validateBackground(nativeChild);
        } else if (!acceptsLoneForeground(child)) {
            throw new IllegalArgumentException(
                    "Each parallax plane must be a Parchment collection");
        }
        final int count = mSurfaceHostSlot.planeChildCount();
        if (count == 2) {
            throw new IllegalStateException("A pair accepts a background and a foreground");
        }
        if (index > count) {
            throw new IndexOutOfBoundsException("index=" + index + " count=" + count);
        }
        final int insertIndex = index < 0 ? count : index;
        final boolean first = insertIndex == 0 || count == 0;
        final View existingFirst = mSurfaceHostSlot.planeChildAt(0);
        final AbstractAdapterView<?, ?> background =
                first ? nativeChild : AbstractAdapterView.asAdapterViewFromView(existingFirst);
        final View foreground = count == 0 ? null : first ? existingFirst : child;
        if (background == null) {
            if (count != 0) {
                throw new IllegalArgumentException(
                        "The background must be a sequential Parchment collection");
            }
        } else if (foreground != null) {
            validateForeground(background, foreground);
        }
        super.addView(child, insertIndex, params);
    }

    final void validateBackground(final AbstractAdapterView<?, ?> background) {
        if (background.sceneLayout() instanceof SpatialLayout) {
            throw new IllegalArgumentException(
                    background.getClass().getSimpleName()
                            + " does not form sequential parallax scenes");
        }
    }

    boolean acceptsLoneForeground(final View view) {
        return false;
    }

    void validateForeground(final AbstractAdapterView<?, ?> background, final View foreground) {
        final AbstractAdapterView<?, ?> nativeView =
                AbstractAdapterView.asAdapterViewFromView(foreground);
        if (nativeView == null) {
            throw new IllegalArgumentException(
                    "Each parallax plane must be a Parchment collection");
        }
        validateBackground(nativeView);
        if (background.sceneLayout().isVerticalScroll()
                != nativeView.sceneLayout().isVerticalScroll()) {
            throw new IllegalArgumentException(
                    "Both parallax planes must use the same scroll axis");
        }
    }

    @Override
    public void addChildrenForAccessibility(final ArrayList<View> children) {
        super.addChildrenForAccessibility(children);
        // Inspector services can request normally unimportant nodes, including the passive plane.
        if (mBackground != null) {
            children.remove(mBackground);
        }
        mSurfaceHostSlot.removeFromAccessibility(children);
    }

    @Override
    protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        final int remapped = mSurfaceHostSlot.resolveChildDrawingOrder(childCount, drawingPosition);
        if (remapped >= 0) {
            return remapped;
        }
        return super.getChildDrawingOrder(childCount, drawingPosition);
    }

    @Override
    protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
        if (mSurfaceHostSlot.isInternalHardwareHost(child)) {
            if (!canvas.isHardwareAccelerated()) {
                return false;
            }
            return super.drawChild(canvas, child, drawingTime);
        }
        if (child == mBackground
                && canvas.isHardwareAccelerated()
                && mHardwarePlane != null
                && mHardwarePlane.shouldSkipCanvasBackgroundDraw()) {
            mHardwarePlane.drawPaddingBackdropIfNeeded(canvas, mBackground);
            return false;
        }
        return super.drawChild(canvas, child, drawingTime);
    }

    @Override
    public void onDescendantInvalidated(@NonNull final View child, @NonNull final View target) {
        if (child == mBackground
                && mHardwarePlane != null
                && !mBackground.isOffsettingDescendant(target)) {
            mHardwarePlane.markContentDirty();
            invalidate();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            super.onDescendantInvalidated(child, target);
        }
    }

    @Override
    public void setOnHierarchyChangeListener(final OnHierarchyChangeListener listener) {
        mHierarchyListener = listener;
    }

    private void updatePlanes() {
        final View first = mSurfaceHostSlot.planeChildAt(0);
        final AbstractAdapterView<?, ?> background =
                AbstractAdapterView.asAdapterViewFromView(first);
        final View foreground = background == null ? first : mSurfaceHostSlot.planeChildAt(1);
        if (background == mBackground && foreground == mForeground) {
            return;
        }
        resetProjection();
        if (mForeground != null) {
            disconnectForeground(mForeground);
        }
        if (mBackground != null && mBackground != background) {
            mBackground.setSceneHost(null, false);
            mDecoration.restore(mBackground);
            mDecoration = null;
        }
        mForeground = foreground;
        mNativeForeground = AbstractAdapterView.asAdapterViewFromView(foreground);
        mBackground = background;
        if (background != null && mDecoration == null) {
            mDecoration = new Decoration(background);
            background.setSceneHost(mEvents, true);
        }
        if (foreground != null) {
            connectForeground(foreground);
        }
        if (mHardwarePlane != null) {
            mHardwarePlane.onPlanesChanged();
        }
        requestLayout();
    }

    final boolean matchesBackground(final boolean vertical) {
        return mBackground == null || mBackground.sceneLayout().isVerticalScroll() == vertical;
    }

    void disconnectForeground(final View view) {
        Objects.requireNonNull(AbstractAdapterView.asAdapterViewFromView(view))
                .setSceneHost(null, false);
    }

    void connectForeground(final View view) {
        Objects.requireNonNull(AbstractAdapterView.asAdapterViewFromView(view))
                .setSceneHost(mEvents, false);
    }

    Source scenes(final View foreground) {
        return Objects.requireNonNull(AbstractAdapterView.asAdapterViewFromView(foreground))
                .sceneLayout()
                .mPassive
                .sceneGeometry();
    }

    interface Source extends ParallaxProjection.ViewPlane {
        int anchor();

        long anchorStart();

        SnapPosition alignment();

        default boolean isAt(final int group, final long start) {
            return group == anchor() && start == anchorStart();
        }
    }

    @Override
    protected void onMeasure(final int widthSpec, final int heightSpec) {
        updatePlanes();
        int width = getPaddingLeft() + getPaddingRight();
        int height = getPaddingTop() + getPaddingBottom();
        int state = 0;
        final View foreground = mForeground;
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
        mSurfaceHostSlot.measureToMatch(mBackground);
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
            mSurfaceHostSlot.layoutToMatch(mBackground);
        } finally {
            mLayingOut = false;
        }
        project();
    }

    final void project() {
        if (mLayingOut || mProjecting || mBackground == null) {
            return;
        }
        final long configuration = mConfigurationGeneration;
        mProjecting = true;
        try {
            if (mForeground == null
                    || mForeground.getVisibility() != VISIBLE
                    || mBackground.getVisibility() != VISIBLE) {
                mProjection.clear();
                mPrefetcher.clearBackgroundMotion(
                        mBackground, mBackground.mFramePipeline.mTelemetry.currentThermalTier());
                mBackground.mPrefetchCoordinator.cancelPassiveScenePrefetch();
                if (mBackground.mPrefetchCoordinator.hasSubscribers()) {
                    mBackground.mPrefetchCoordinator.clearTracker();
                }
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
        mPrefetcher.resetMotionState();
        if (mProjecting) {
            mProjection = new ParallaxProjection();
        } else {
            mProjection.clear();
        }
    }

    private void placeBackground(
            final View foreground,
            final AbstractAdapterView<?, ?> background,
            final long configuration) {
        final Source front = scenes(foreground);
        final AbstractAdapterView<?, ?> nativeForeground = mNativeForeground;
        final ThermalGovernor.Tier thermalTier =
                nativeForeground != null
                        ? nativeForeground.mFramePipeline.mTelemetry.currentThermalTier()
                        : background.mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch();
        if (front == null) {
            mProjection.clear();
            mPrefetcher.clearBackgroundMotion(background, thermalTier);
            background.mPrefetchCoordinator.cancelPassiveScenePrefetch();
            if (background.mPrefetchCoordinator.hasSubscribers()) {
                background.mPrefetchCoordinator.clearTracker();
            }
            background.clearScene();
            return;
        }
        final int anchor = front.anchor();
        final long start = front.anchorStart();
        final ParallaxProjection.ViewPlane back = background.sceneLayout().mPassive.sceneGeometry();
        final long frontGeneration = front.generation();
        final long backGeneration = back.generation();
        final boolean reducedMotion =
                !isContinuousMotionEnabled()
                        || ThermalGovernor.forceReducedParallaxMotion(thermalTier);
        final boolean foregroundIdle =
                nativeForeground == null
                        || nativeForeground.currentScrollState() == ScrollState.idle;
        final double foregroundSubpixel =
                (reducedMotion || foregroundIdle)
                        ? 0.0
                        : nativeForeground.sceneLayout().axisDelta(1)
                                * (double) nativeForeground.mFramePipeline.subpixelOffset();
        final ParallaxProjection projection = mProjection;
        try {
            final boolean resolved =
                    projection.resolve(
                            front,
                            anchor,
                            start,
                            foregroundSubpixel,
                            front.alignment(),
                            back,
                            mOptions,
                            reducedMotion);
            if (isCurrent(
                    configuration, front, frontGeneration, anchor, start, back, backGeneration)) {
                if (!resolved) {
                    mPrefetcher.clearBackgroundMotion(background, thermalTier);
                    background.mPrefetchCoordinator.cancelPassiveScenePrefetch();
                    if (background.mPrefetchCoordinator.hasSubscribers()) {
                        background.mPrefetchCoordinator.clearTracker();
                    }
                    background.clearScene();
                    return;
                }
                final float backgroundSubpixel =
                        (reducedMotion || foregroundIdle)
                                ? 0f
                                : (float)
                                        (background.sceneLayout().axisDelta(1)
                                                * projection.mSubpixel);
                background.placeScene(
                        projection.mScene,
                        projection.mStart,
                        projection.mIsolated,
                        projection.mWrap,
                        projection.mReadingLine,
                        backgroundSubpixel);
                if (reducedMotion || foregroundIdle) {
                    mPrefetcher.clearBackgroundMotion(background, thermalTier);
                } else {
                    mPrefetcher.reportBackgroundMotion(
                            background,
                            back,
                            projection.mScene,
                            projection.mWrap,
                            (double) projection.mStart + projection.mSubpixel,
                            nativeForeground.mFramePipeline.currentFrameTimeNanos(),
                            thermalTier);
                }
                mPrefetcher.drivePassiveBackgroundPrefetch(
                        nativeForeground,
                        anchor,
                        background,
                        back,
                        projection,
                        reducedMotion,
                        thermalTier);
            }
        } catch (final IllegalStateException
                | IllegalArgumentException
                | IndexOutOfBoundsException changed) {
            if (isCurrent(
                    configuration, front, frontGeneration, anchor, start, back, backGeneration)) {
                throw changed;
            }
        }
        if (isCurrent(configuration, front, frontGeneration, anchor, start, back, backGeneration)) {
            return;
        }
        if (mBackground != null) {
            mPrefetcher.clearBackgroundMotion(mBackground, thermalTier);
            mBackground.clearScene();
        }
        dataChanged();
    }

    private boolean isCurrent(
            final long configuration,
            final Source front,
            final long frontGeneration,
            final int anchor,
            final long start,
            final ParallaxProjection.ViewPlane back,
            final long backGeneration) {
        return configuration == mConfigurationGeneration
                && mForeground != null
                && mForeground.getVisibility() == VISIBLE
                && mBackground != null
                && mBackground.getVisibility() == VISIBLE
                && frontGeneration == front.generation()
                && front.isAt(anchor, start)
                && backGeneration == back.generation();
    }

    final void dataChanged() {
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
        if (mHardwareBackgroundPlaneEnabled) {
            final HardwareParallaxPlane plane = ensureHardwarePlane();
            if (plane != null) {
                plane.onStageAttached();
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mHardwarePlane != null) {
            mHardwarePlane.onStageDetached();
        }
        mSurfaceHostSlot.detachNow(mSurfaceHostSlot.surfaceHost());
        mMotion.stop();
        mPrefetcher.clearBackgroundMotion(mBackground, ThermalGovernor.Tier.NOMINAL);
        if (mBackground != null) {
            mBackground.mPrefetchCoordinator.cancelPassiveScenePrefetch();
        }
        removeCallbacks(mEvents);
        mRetryPosted = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(final int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (mHardwarePlane != null) {
            if (visibility != VISIBLE) {
                mHardwarePlane.onStageHidden();
            } else {
                invalidate();
            }
        }
    }

    @Override
    protected void onVisibilityChanged(final View changedView, final int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (mHardwarePlane != null) {
            if (!isShown()) {
                mHardwarePlane.onStageHidden();
            } else {
                invalidate();
            }
        }
    }

    private static final class PlaneEvents
            implements SceneHost, OnHierarchyChangeListener, Runnable {
        private final ParallaxStage mHost;

        PlaneEvents(final ParallaxStage host) {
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
            if (mHost.mSurfaceHostSlot.onInternalHierarchyChange(child, true)) {
                return;
            }
            mHost.updatePlanes();
            if (mHost.mHierarchyListener != null) {
                mHost.mHierarchyListener.onChildViewAdded(parent, child);
            }
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            if (mHost.mSurfaceHostSlot.onInternalHierarchyChange(child, false)) {
                return;
            }
            mHost.updatePlanes();
            if (mHost.mHierarchyListener != null) {
                mHost.mHierarchyListener.onChildViewRemoved(parent, child);
            }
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
            if (plane.hasFocus()) {
                plane.clearFocus();
            }
        }

        void restore(final ViewGroup plane) {
            plane.setImportantForAccessibility(mAccessibility);
            plane.setDescendantFocusability(mDescendants);
            plane.setFocusableInTouchMode(mTouchFocus);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                plane.setFocusable(mFocusMode);
            } else {
                plane.setFocusable(mFocusable);
            }
        }
    }
}
