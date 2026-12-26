// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.util.AttributeSet;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.Objects;

/** Shared projection, measurement and input isolation for paired collection hosts. */
abstract class ParallaxStage extends FrameLayout {
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final long PASSIVE_HORIZON_NANOS = 400_000_000L;
    private static final double PASSIVE_DRAG_HORIZON_SECONDS = 0.35;
    private static final int MAX_UPCOMING_BACKGROUND_SCENES = 8;
    private static final int MAX_FOREGROUND_CELL_PROBES = 64;

    private ParallaxProjection mProjection = new ParallaxProjection();
    private final PlaneEvents mEvents = new PlaneEvents(this);
    private final ParallaxMotionPreference mMotion;
    private ParallaxOptions mOptions = ParallaxOptions.DEFAULT;
    private AbstractAdapterView<?, ?> mBackground;
    private View mForeground;
    private Decoration mDecoration;
    private OnHierarchyChangeListener mHierarchyListener;
    private long mConfigurationGeneration;
    private boolean mLayingOut;
    private boolean mProjecting;
    private boolean mMotionEnabled = true;
    private boolean mHardwareBackgroundPlaneEnabled;
    private HardwareParallaxPlane mHardwarePlane;
    private HardwareParallaxPlane.Backend mHardwareBackendForTest;
    private HardwareParallaxPlane.ParallaxSurfaceHost mSurfaceHost;
    private boolean mMutatingSurfaceHost;
    private boolean mInHardwarePreDraw;
    private boolean mDeferredSurfaceHostSyncPosted;
    private final Runnable mDeferredSurfaceHostSyncRunnable = this::syncDeferredSurfaceHost;
    private boolean mRetryPosted;
    private boolean mHasLastBackgroundPose;
    private int mLastBackgroundScene;
    private double mLastBackgroundPose;
    private long mLastBackgroundTimeNanos;
    private double mLastBackgroundDeltaPx;
    private final int[] mUpcomingBackgroundScenes = new int[MAX_UPCOMING_BACKGROUND_SCENES];
    private final int[] mWorkingRangeBackgroundScenes = new int[MAX_UPCOMING_BACKGROUND_SCENES];
    private final int[] mForegroundVisibleScratch = new int[2];
    private final int[] mForegroundHorizonScratch = new int[2];
    private final int[] mForegroundLandingScratch = new int[2];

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

    final void setHardwareParallaxBackendForTest(final HardwareParallaxPlane.Backend backend) {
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
        return mSurfaceHost;
    }

    final boolean isChildrenDrawingOrderEnabledForTest() {
        return isChildrenDrawingOrderEnabled();
    }

    final boolean isInternalHardwareHost(final View view) {
        return mSurfaceHost != null && view == mSurfaceHost;
    }

    final AbstractAdapterView<?, ?> backgroundPlaneView() {
        return mBackground;
    }

    final View foregroundPlaneView() {
        return mForeground;
    }

    final boolean isMotionEnabledForHardwarePlane() {
        return mMotionEnabled && mMotion.isEnabled();
    }

    void syncForegroundBeforePreDraw() {}

    final void setInHardwarePreDraw(final boolean inPreDraw) {
        mInHardwarePreDraw = inPreDraw;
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

    final void attachInternalSurfaceHost(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        cancelDeferredSurfaceHostDetach();
        if (mSurfaceHost == host && host.getParent() == this) {
            layoutInternalSurfaceHost();
            return;
        }
        if (mInHardwarePreDraw) {
            scheduleDeferredSurfaceHostSync();
            return;
        }
        if (mSurfaceHost != null && mSurfaceHost != host) {
            detachSurfaceHostNow(mSurfaceHost);
        }
        mSurfaceHost = host;
        mMutatingSurfaceHost = true;
        try {
            super.addView(host, getChildCount(), new LayoutParams(0, 0));
        } finally {
            mMutatingSurfaceHost = false;
        }
        setChildrenDrawingOrderEnabled(true);
        layoutInternalSurfaceHost();
        invalidate();
    }

    final void detachInternalSurfaceHost(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        if (host == null) {
            return;
        }
        if (mInHardwarePreDraw) {
            scheduleDeferredSurfaceHostSync();
            return;
        }
        detachSurfaceHostNow(host);
    }

    final void cancelDeferredSurfaceHostDetach() {
        if (mDeferredSurfaceHostSyncPosted) {
            removeCallbacks(mDeferredSurfaceHostSyncRunnable);
            mDeferredSurfaceHostSyncPosted = false;
        }
    }

    private void scheduleDeferredSurfaceHostSync() {
        if (mDeferredSurfaceHostSyncPosted) {
            return;
        }
        mDeferredSurfaceHostSyncPosted = true;
        post(mDeferredSurfaceHostSyncRunnable);
    }

    private void syncDeferredSurfaceHost() {
        mDeferredSurfaceHostSyncPosted = false;
        final HardwareParallaxPlane.ParallaxSurfaceHost desired =
                mHardwareBackgroundPlaneEnabled && isAttachedToWindow() && mHardwarePlane != null
                        ? mHardwarePlane.surfaceHost()
                        : null;
        if (mSurfaceHost != null && mSurfaceHost != desired) {
            detachSurfaceHostNow(mSurfaceHost);
        }
        if (desired != null && desired.getParent() != this) {
            attachInternalSurfaceHost(desired);
        }
    }

    private void detachSurfaceHostNow(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        cancelDeferredSurfaceHostDetach();
        if (host == null) {
            return;
        }
        if (mSurfaceHost == host) {
            mSurfaceHost = null;
        }
        setChildrenDrawingOrderEnabled(mSurfaceHost != null);
        if (host.getParent() == this) {
            mMutatingSurfaceHost = true;
            try {
                removeView(host);
            } finally {
                mMutatingSurfaceHost = false;
            }
        }
    }

    final void layoutInternalSurfaceHost() {
        final HardwareParallaxPlane.ParallaxSurfaceHost host = mSurfaceHost;
        if (host == null || host.getParent() != this) {
            return;
        }
        if (mBackground != null && mBackground.getVisibility() != GONE) {
            final int width = Math.max(0, mBackground.getRight() - mBackground.getLeft());
            final int height = Math.max(0, mBackground.getBottom() - mBackground.getTop());
            if (host.getMeasuredWidth() != width || host.getMeasuredHeight() != height) {
                host.measure(
                        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            }
            host.layout(
                    mBackground.getLeft(),
                    mBackground.getTop(),
                    mBackground.getRight(),
                    mBackground.getBottom());
        } else {
            if (host.getMeasuredWidth() != 0 || host.getMeasuredHeight() != 0) {
                host.measure(
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY));
            }
            host.layout(0, 0, 0, 0);
        }
    }

    private int planeChildCount() {
        final int total = getChildCount();
        if (mSurfaceHost != null && mSurfaceHost.getParent() == this) {
            return Math.max(0, total - 1);
        }
        return total;
    }

    private View planeChildAt(final int logicalIndex) {
        int seen = 0;
        final int total = getChildCount();
        for (int i = 0; i < total; i++) {
            final View child = getChildAt(i);
            if (child == mSurfaceHost) {
                continue;
            }
            if (seen == logicalIndex) {
                return child;
            }
            seen++;
        }
        return null;
    }

    private boolean onInternalHierarchyChange(final View child, final boolean added) {
        if (mMutatingSurfaceHost) {
            return true;
        }
        if (child == mSurfaceHost) {
            if (!added) {
                mSurfaceHost = null;
                setChildrenDrawingOrderEnabled(false);
                if (mHardwarePlane != null) {
                    mHardwarePlane.onSurfaceHostRemovedExternally();
                }
            }
            return true;
        }
        return false;
    }

    @Override
    public void addView(final View child, final int index, final ViewGroup.LayoutParams params) {
        if (child instanceof AbstractAdapterView)
            validateBackground((AbstractAdapterView<?, ?>) child);
        else if (!acceptsLoneForeground(child))
            throw new IllegalArgumentException(
                    "Each parallax plane must be a Parchment collection");
        final int count = planeChildCount();
        if (count == 2)
            throw new IllegalStateException("A pair accepts a background and a foreground");
        if (index > count) {
            throw new IndexOutOfBoundsException("index=" + index + " count=" + count);
        }
        final int insertIndex = index < 0 ? count : index;
        final boolean first = insertIndex == 0 || count == 0;
        final View existingFirst = planeChildAt(0);
        final View background = first ? child : existingFirst;
        final View foreground = count == 0 ? null : first ? existingFirst : child;
        if (!(background instanceof AbstractAdapterView)) {
            if (count != 0 || !acceptsLoneForeground(background))
                throw new IllegalArgumentException(
                        "The background must be a sequential Parchment collection");
        }
        if (foreground != null)
            validateForeground((AbstractAdapterView<?, ?>) background, foreground);
        super.addView(child, insertIndex, params);
    }

    final void validateBackground(final AbstractAdapterView<?, ?> background) {
        if (background.sceneLayout() instanceof SpatialLayout)
            throw new IllegalArgumentException(
                    background.getClass().getSimpleName()
                            + " does not form sequential parallax scenes");
    }

    boolean acceptsLoneForeground(final View view) {
        return false;
    }

    void validateForeground(final AbstractAdapterView<?, ?> background, final View foreground) {
        if (!(foreground instanceof AbstractAdapterView))
            throw new IllegalArgumentException(
                    "Each parallax plane must be a Parchment collection");
        final AbstractAdapterView<?, ?> nativeView = (AbstractAdapterView<?, ?>) foreground;
        validateBackground(nativeView);
        if (background.sceneLayout().isVerticalScroll()
                != nativeView.sceneLayout().isVerticalScroll())
            throw new IllegalArgumentException(
                    "Both parallax planes must use the same scroll axis");
    }

    @Override
    public void addChildrenForAccessibility(final ArrayList<View> children) {
        super.addChildrenForAccessibility(children);
        // Inspector services can request normally unimportant nodes, including the passive plane.
        if (mBackground != null) children.remove(mBackground);
        if (mSurfaceHost != null) children.remove(mSurfaceHost);
    }

    @Override
    protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        if (mSurfaceHost != null && childCount > 1 && getChildAt(childCount - 1) == mSurfaceHost) {
            if (drawingPosition == 0) {
                return childCount - 1;
            }
            return drawingPosition - 1;
        }
        return super.getChildDrawingOrder(childCount, drawingPosition);
    }

    @Override
    protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
        if (child == mSurfaceHost) {
            if (!canvas.isHardwareAccelerated()) {
                return false;
            }
            return super.drawChild(canvas, child, drawingTime);
        }
        if (child == mBackground
                && canvas.isHardwareAccelerated()
                && mHardwarePlane != null
                && mHardwarePlane.shouldSkipCanvasBackgroundDraw()) {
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
        final View first = planeChildAt(0);
        final AbstractAdapterView<?, ?> background =
                first instanceof AbstractAdapterView ? (AbstractAdapterView<?, ?>) first : null;
        final View foreground = background == null ? first : planeChildAt(1);
        if (background == mBackground && foreground == mForeground) return;
        resetProjection();
        if (mForeground != null) disconnectForeground(mForeground);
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
        if (foreground != null) connectForeground(foreground);
        if (mHardwarePlane != null) {
            mHardwarePlane.onPlanesChanged();
        }
        requestLayout();
    }

    final boolean matchesBackground(final boolean vertical) {
        return mBackground == null || mBackground.sceneLayout().isVerticalScroll() == vertical;
    }

    void disconnectForeground(final View view) {
        ((AbstractAdapterView<?, ?>) view).setSceneHost(null, false);
    }

    void connectForeground(final View view) {
        ((AbstractAdapterView<?, ?>) view).setSceneHost(mEvents, false);
    }

    Source scenes(final View foreground) {
        return ((AbstractAdapterView<?, ?>) foreground).sceneLayout().sceneGeometry();
    }

    interface Source extends ParallaxProjection.Plane {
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
        if (mSurfaceHost != null && mSurfaceHost.getParent() == this) {
            final int hostWidth =
                    mBackground != null && mBackground.getVisibility() != GONE
                            ? mBackground.getMeasuredWidth()
                            : 0;
            final int hostHeight =
                    mBackground != null && mBackground.getVisibility() != GONE
                            ? mBackground.getMeasuredHeight()
                            : 0;
            mSurfaceHost.measure(
                    MeasureSpec.makeMeasureSpec(hostWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(hostHeight, MeasureSpec.EXACTLY));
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
            layoutInternalSurfaceHost();
        } finally {
            mLayingOut = false;
        }
        project();
    }

    final void project() {
        if (mLayingOut || mProjecting || mBackground == null) return;
        final long configuration = mConfigurationGeneration;
        mProjecting = true;
        try {
            if (mForeground == null
                    || mForeground.getVisibility() != VISIBLE
                    || mBackground.getVisibility() != VISIBLE) {
                mProjection.clear();
                clearBackgroundMotion(mBackground, mBackground.currentThermalTier());
                mBackground.cancelPassiveScenePrefetch();
                if (mBackground.hasWorkingRangeSubscribers()) {
                    mBackground.clearPassiveWorkingRange();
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
        mHasLastBackgroundPose = false;
        mLastBackgroundDeltaPx = 0.0;
        if (mProjecting) mProjection = new ParallaxProjection();
        else mProjection.clear();
    }

    private void clearBackgroundMotion(
            final AbstractAdapterView<?, ?> background, final ThermalGovernor.Tier tier) {
        mHasLastBackgroundPose = false;
        mLastBackgroundDeltaPx = 0.0;
        if (background != null) {
            background.reportPassiveVelocity(0f, tier);
        }
    }

    private void placeBackground(
            final View foreground,
            final AbstractAdapterView<?, ?> background,
            final long configuration) {
        final Source front = scenes(foreground);
        final AbstractAdapterView<?, ?> nativeForeground =
                foreground instanceof AbstractAdapterView
                        ? (AbstractAdapterView<?, ?>) foreground
                        : null;
        final ThermalGovernor.Tier thermalTier =
                nativeForeground != null
                        ? nativeForeground.currentThermalTier()
                        : background.updateThermalTier();
        if (front == null) {
            mProjection.clear();
            clearBackgroundMotion(background, thermalTier);
            background.cancelPassiveScenePrefetch();
            if (background.hasWorkingRangeSubscribers()) {
                background.clearPassiveWorkingRange();
            }
            background.clearScene();
            return;
        }
        final int anchor = front.anchor();
        final long start = front.anchorStart();
        final ParallaxProjection.Plane back = background.sceneLayout().sceneGeometry();
        final long frontGeneration = front.generation();
        final long backGeneration = back.generation();
        final boolean reducedMotion =
                !mMotionEnabled
                        || !mMotion.isEnabled()
                        || ThermalGovernor.forceReducedParallaxMotion(thermalTier);
        final boolean foregroundIdle =
                nativeForeground == null
                        || nativeForeground.currentScrollState() == ScrollState.idle;
        final double foregroundSubpixel =
                (reducedMotion || foregroundIdle)
                        ? 0.0
                        : nativeForeground.sceneLayout().axisDelta(1)
                                * (double) nativeForeground.subpixelOffset();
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
                    clearBackgroundMotion(background, thermalTier);
                    background.cancelPassiveScenePrefetch();
                    if (background.hasWorkingRangeSubscribers()) {
                        background.clearPassiveWorkingRange();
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
                    clearBackgroundMotion(background, thermalTier);
                } else {
                    reportBackgroundMotion(
                            background,
                            back,
                            projection.mScene,
                            projection.mWrap,
                            (double) projection.mStart + projection.mSubpixel,
                            nativeForeground.currentFrameTimeNanos(),
                            thermalTier);
                }
                drivePassiveBackgroundPrefetch(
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
                    configuration, front, frontGeneration, anchor, start, back, backGeneration))
                throw changed;
        }
        if (isCurrent(configuration, front, frontGeneration, anchor, start, back, backGeneration))
            return;
        if (mBackground != null) {
            clearBackgroundMotion(mBackground, thermalTier);
            mBackground.clearScene();
        }
        dataChanged();
    }

    private void drivePassiveBackgroundPrefetch(
            final AbstractAdapterView<?, ?> nativeForeground,
            final int anchor,
            final AbstractAdapterView<?, ?> background,
            final ParallaxProjection.Plane back,
            final ParallaxProjection projection,
            final boolean reducedMotion,
            final ThermalGovernor.Tier thermalTier) {
        final boolean prefetchConfigured = background.configuredPrefetchCount() > 0;
        final boolean hasSubscribers = background.hasWorkingRangeSubscribers();
        if (!prefetchConfigured && !hasSubscribers) {
            return;
        }
        final ThermalGovernor.Tier effectiveTier = background.syncPassiveThermalTier(thermalTier);
        final boolean prefetchOptedIn =
                prefetchConfigured
                        && background.effectivePrefetchCount() > 0
                        && effectiveTier != ThermalGovernor.Tier.SEVERE;
        if (nativeForeground == null
                || reducedMotion
                || effectiveTier == ThermalGovernor.Tier.SEVERE) {
            background.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.dispatchPassiveWorkingRange(
                        reducedMotion ? ThermalGovernor.Tier.SEVERE : effectiveTier,
                        0,
                        null,
                        0,
                        WorkingRangeSnapshot.EMPTY_POSITION);
            }
            return;
        }
        final LayoutManager<?> fgLayout = nativeForeground.sceneLayout();
        final LayoutManager<?> bgLayout = background.sceneLayout();
        final int fgCellCount = fgLayout.getCellCount();
        final int backCount = back.count();
        if (fgCellCount <= 0
                || backCount <= 0
                || !fgLayout.resolveVisibleRange(mForegroundVisibleScratch)) {
            background.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.clearPassiveWorkingRange();
            }
            return;
        }
        final ScrollState fgState = nativeForeground.currentScrollState();
        if (fgState == ScrollState.idle) {
            background.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.dispatchPassiveWorkingRange(
                        effectiveTier, 0, null, 0, WorkingRangeSnapshot.EMPTY_POSITION);
            }
            return;
        }
        final int fgViewport = Math.max(1, fgLayout.getSizeInsidePadding(nativeForeground));
        int dir = 0;
        long horizonContentPx = 0L;
        long landingContentPx = 0L;
        boolean hasLanding = false;
        boolean prioritizeLanding = false;
        if (fgState == ScrollState.settling) {
            final double remainingPhysicalPx = nativeForeground.predictRemainingTotalOffset();
            final long nowNanos = nativeForeground.currentPhysicsTimeNanos();
            final long remainingNanos = nativeForeground.remainingDurationNanos(nowNanos);
            final ScrollAnimator oracle = nativeForeground.scrollAnimatorOracle();
            dir =
                    remainingPhysicalPx != 0.0
                            ? fgLayout.physicalToAdapterDirection(remainingPhysicalPx)
                            : fgLayout.physicalToAdapterDirection(
                                    nativeForeground.lastPhysicalFrameDisplacement());
            if (dir != 0 && remainingNanos > 0L && remainingPhysicalPx != 0.0 && oracle != null) {
                final long tHorizon = Math.min(remainingNanos, PASSIVE_HORIZON_NANOS);
                final double baseOffset = oracle.predictOffsetAtNanos(nowNanos);
                final double horizonOffset =
                        oracle.predictOffsetAtNanos(safeAddNanos(nowNanos, tHorizon));
                horizonContentPx = Math.round((double) dir * Math.abs(horizonOffset - baseOffset));
                landingContentPx = Math.round((double) dir * Math.abs(remainingPhysicalPx));
                hasLanding = true;
                final double speed = Math.abs(nativeForeground.predictVelocityAtNanos(nowNanos));
                prioritizeLanding =
                        remainingNanos
                                        <= ScrollTrajectoryPredictor
                                                .LANDING_PRIORITY_MAX_REMAINING_NANOS
                                || speed
                                        > ScrollTrajectoryPredictor
                                                        .LANDING_PRIORITY_SPEED_VIEWPORTS_PER_SEC
                                                * (double) fgViewport;
            }
        } else {
            final double dragPredicted =
                    nativeForeground
                            .trajectoryPredictor()
                            .predictDragDisplacement(PASSIVE_DRAG_HORIZON_SECONDS);
            if (dragPredicted != 0.0) {
                dir = fgLayout.physicalToAdapterDirection(dragPredicted);
                horizonContentPx = Math.round((double) dir * Math.abs(dragPredicted));
            } else {
                final int lastDisp = nativeForeground.lastPhysicalFrameDisplacement();
                dir = fgLayout.physicalToAdapterDirection(lastDisp);
                if (dir != 0) {
                    final int avgExtent = Math.max(1, fgLayout.estimateAverageItemExtent());
                    horizonContentPx = (long) dir * avgExtent;
                }
            }
        }
        if (dir == 0) {
            background.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.dispatchPassiveWorkingRange(
                        effectiveTier, 0, null, 0, WorkingRangeSnapshot.EMPTY_POSITION);
            }
            return;
        }

        int landingScene = WorkingRangeSnapshot.EMPTY_POSITION;
        if (hasLanding
                && fgLayout.resolvePixelRange(
                        landingContentPx,
                        landingContentPx + fgViewport,
                        fgViewport,
                        mForegroundLandingScratch)) {
            final int landingFgPos =
                    dir > 0 ? mForegroundLandingScratch[0] : mForegroundLandingScratch[1];
            if (landingFgPos >= 0) {
                landingScene =
                        projection.peekTargetScene(
                                fgLayout.getCellPosition(landingFgPos), backCount);
            }
        }

        int upcomingCount = 0;
        int workingRangeCount = 0;
        boolean workingRangeStopped = false;
        if (prioritizeLanding && landingScene >= 0 && bgLayout.drawnScene(landingScene) == null) {
            upcomingCount = appendUpcomingScene(upcomingCount, landingScene);
        }

        final boolean fgCircular = fgLayout.isCircular();
        final int fgVisFirstCell = fgLayout.getCellPosition(mForegroundVisibleScratch[0]);
        final int fgVisLastCell = fgLayout.getCellPosition(mForegroundVisibleScratch[1]);
        final int visCellSpan =
                (fgCircular && fgVisFirstCell > fgVisLastCell)
                        ? (fgCellCount - fgVisFirstCell) + (fgVisLastCell + 1)
                        : Math.max(0, fgVisLastCell - fgVisFirstCell + 1);
        final int projectedFgCell =
                dir > 0 ? projection.mForegroundLastCell : projection.mForegroundFirstCell;
        final int activeFgCell =
                (projectedFgCell >= 0 && projectedFgCell < fgCellCount) ? projectedFgCell : anchor;
        int visScanStart = -1;
        int visScanSteps = 0;
        if (fgVisFirstCell >= 0
                && fgVisLastCell >= 0
                && visCellSpan > 0
                && activeFgCell >= 0
                && activeFgCell < fgCellCount) {
            final int activeOffsetFromFirst =
                    fgCircular
                            ? (int)
                                    LayoutManager.floorMod(
                                            (long) activeFgCell - fgVisFirstCell, fgCellCount)
                            : activeFgCell - fgVisFirstCell;
            if (activeOffsetFromFirst >= 0 && activeOffsetFromFirst < visCellSpan) {
                if (dir > 0) {
                    visScanSteps = (visCellSpan - 1) - activeOffsetFromFirst;
                    visScanStart =
                            fgCircular
                                    ? (int)
                                            LayoutManager.floorMod(
                                                    (long) activeFgCell + 1L, fgCellCount)
                                    : activeFgCell + 1;
                } else {
                    visScanSteps = activeOffsetFromFirst;
                    visScanStart =
                            fgCircular
                                    ? (int)
                                            LayoutManager.floorMod(
                                                    (long) activeFgCell - 1L, fgCellCount)
                                    : activeFgCell - 1;
                }
            }
        }
        for (int offset = 0;
                offset < visScanSteps
                        && (upcomingCount < MAX_UPCOMING_BACKGROUND_SCENES
                                || (!workingRangeStopped
                                        && workingRangeCount < MAX_UPCOMING_BACKGROUND_SCENES));
                offset++) {
            final int fgCell =
                    fgCircular
                            ? (int)
                                    LayoutManager.floorMod(
                                            (long) visScanStart + (long) dir * offset, fgCellCount)
                            : visScanStart + dir * offset;
            if (fgCell < 0 || fgCell >= fgCellCount) {
                continue;
            }
            final int targetScene = projection.peekTargetScene(fgCell, backCount);
            if (targetScene >= 0 && bgLayout.drawnScene(targetScene) == null) {
                if (!isBeyondSettlingLanding(
                        fgState == ScrollState.settling,
                        targetScene,
                        landingScene,
                        dir,
                        projection.mWrap)) {
                    upcomingCount = appendUpcomingScene(upcomingCount, targetScene);
                }
                if (!workingRangeStopped) {
                    final int nextRangeCount =
                            appendContiguousWorkingRangeScene(workingRangeCount, targetScene);
                    if (nextRangeCount < 0) {
                        workingRangeStopped = true;
                    } else {
                        workingRangeCount = nextRangeCount;
                    }
                }
            }
        }
        final int adjacentFgCell =
                dir > 0
                        ? (fgCircular
                                ? (int)
                                        LayoutManager.floorMod(
                                                (long) fgVisLastCell + 1L, fgCellCount)
                                : fgVisLastCell + 1)
                        : (fgCircular
                                ? (int)
                                        LayoutManager.floorMod(
                                                (long) fgVisFirstCell - 1L, fgCellCount)
                                : fgVisFirstCell - 1);
        if (adjacentFgCell >= 0 && adjacentFgCell < fgCellCount) {
            final int adjacentScene = projection.peekTargetScene(adjacentFgCell, backCount);
            if (adjacentScene >= 0 && bgLayout.drawnScene(adjacentScene) == null) {
                if (!isBeyondSettlingLanding(
                        fgState == ScrollState.settling,
                        adjacentScene,
                        landingScene,
                        dir,
                        projection.mWrap)) {
                    upcomingCount = appendUpcomingScene(upcomingCount, adjacentScene);
                }
                if (!workingRangeStopped) {
                    final int nextRangeCount =
                            appendContiguousWorkingRangeScene(workingRangeCount, adjacentScene);
                    if (nextRangeCount < 0) {
                        workingRangeStopped = true;
                    } else {
                        workingRangeCount = nextRangeCount;
                    }
                }
            }
        }

        final long horStart = dir > 0 ? fgViewport : Math.min(-1L, horizonContentPx);
        final long horEnd = dir > 0 ? Math.max(fgViewport + 1L, fgViewport + horizonContentPx) : 0L;
        if (fgLayout.resolvePixelRange(horStart, horEnd, fgViewport, mForegroundHorizonScratch)) {
            final int horFirstCell = fgLayout.getCellPosition(mForegroundHorizonScratch[0]);
            final int horLastCell = fgLayout.getCellPosition(mForegroundHorizonScratch[1]);
            final int totalCells =
                    (fgCircular && horFirstCell > horLastCell)
                            ? (fgCellCount - horFirstCell) + (horLastCell + 1)
                            : Math.max(0, horLastCell - horFirstCell + 1);
            final int cellStride =
                    totalCells > MAX_FOREGROUND_CELL_PROBES
                            ? (totalCells + MAX_FOREGROUND_CELL_PROBES - 1)
                                    / MAX_FOREGROUND_CELL_PROBES
                            : 1;
            final int scanStart = dir > 0 ? horFirstCell : horLastCell;
            for (int offset = 0;
                    offset < totalCells
                            && (upcomingCount < MAX_UPCOMING_BACKGROUND_SCENES
                                    || (!workingRangeStopped
                                            && workingRangeCount < MAX_UPCOMING_BACKGROUND_SCENES));
                    offset += cellStride) {
                final int fgCell =
                        fgCircular
                                ? (int)
                                        LayoutManager.floorMod(
                                                (long) scanStart + (long) dir * offset, fgCellCount)
                                : scanStart + dir * offset;
                if (fgCell < 0 || fgCell >= fgCellCount) {
                    continue;
                }
                if (fgVisFirstCell >= 0 && visCellSpan > 0) {
                    final int offsetFromFirst =
                            fgCircular
                                    ? (int)
                                            LayoutManager.floorMod(
                                                    (long) fgCell - fgVisFirstCell, fgCellCount)
                                    : fgCell - fgVisFirstCell;
                    if (offsetFromFirst >= 0 && offsetFromFirst < visCellSpan) {
                        continue;
                    }
                }
                final int targetScene = projection.peekTargetScene(fgCell, backCount);
                if (targetScene >= 0 && bgLayout.drawnScene(targetScene) == null) {
                    if (!isBeyondSettlingLanding(
                            fgState == ScrollState.settling,
                            targetScene,
                            landingScene,
                            dir,
                            projection.mWrap)) {
                        upcomingCount = appendUpcomingScene(upcomingCount, targetScene);
                    }
                    if (!workingRangeStopped) {
                        final int nextRangeCount =
                                appendContiguousWorkingRangeScene(workingRangeCount, targetScene);
                        if (nextRangeCount < 0) {
                            workingRangeStopped = true;
                        } else {
                            workingRangeCount = nextRangeCount;
                        }
                    }
                }
            }
        }

        if (!prioritizeLanding && landingScene >= 0 && bgLayout.drawnScene(landingScene) == null) {
            upcomingCount = appendUpcomingScene(upcomingCount, landingScene);
        }

        int imminentCount = 0;
        if (upcomingCount > 0) {
            if (fgState == ScrollState.settling) {
                imminentCount = upcomingCount;
            } else {
                final Display display = nativeForeground.getDisplay();
                final float refreshRate =
                        display != null && display.getRefreshRate() > 0f
                                ? display.getRefreshRate()
                                : 60f;
                final double frameSeconds = 1.0 / (double) refreshRate;
                final double predFgStep =
                        Math.abs(
                                nativeForeground
                                        .trajectoryPredictor()
                                        .predictDragDisplacement(frameSeconds));
                final double fgStepPx =
                        Math.max(
                                Math.abs((double) nativeForeground.lastPhysicalFrameDisplacement()),
                                predFgStep);
                if (projection.mIsolated) {
                    final int handoffScene = projection.handoffScene(dir);
                    final double handoffDistancePx = projection.handoffDistancePx(dir);
                    if ((handoffScene < 0 || mUpcomingBackgroundScenes[0] == handoffScene)
                            && handoffDistancePx <= Math.max(1.0, fgStepPx)) {
                        imminentCount = 1;
                    }
                } else {
                    double bgStepPx = mLastBackgroundDeltaPx;
                    if (bgStepPx <= 0.0 && fgStepPx > 0.0) {
                        final long bgExtent =
                                projection.mScene >= 0
                                        ? Math.max(1L, back.extent(projection.mScene))
                                        : 1L;
                        final int fgExtent = Math.max(1, fgLayout.estimateAverageItemExtent());
                        bgStepPx = fgStepPx * (double) bgExtent / (double) fgExtent;
                    }
                    final int remainingBgEdgePx = bgLayout.passiveEdgeDistancePx(dir);
                    if ((double) remainingBgEdgePx <= Math.max(1.0, bgStepPx)) {
                        imminentCount = 1;
                    }
                }
            }
        }

        if (hasSubscribers) {
            background.dispatchPassiveWorkingRange(
                    effectiveTier,
                    dir,
                    mWorkingRangeBackgroundScenes,
                    workingRangeCount,
                    landingScene);
        }
        if (prefetchOptedIn && upcomingCount > 0) {
            background.schedulePassiveScenePrefetch(
                    mUpcomingBackgroundScenes,
                    upcomingCount,
                    imminentCount,
                    dir,
                    nativeForeground.activeVsyncFrameTimeNanos(),
                    nativeForeground.activeVsyncDeadlineNanos(),
                    effectiveTier);
        } else {
            background.cancelPassiveScenePrefetch();
        }
    }

    private static boolean isBeyondSettlingLanding(
            final boolean settling,
            final int scene,
            final int landingScene,
            final int dir,
            final boolean wrap) {
        if (!settling || landingScene < 0 || wrap) {
            return false;
        }
        return dir > 0 ? scene > landingScene : scene < landingScene;
    }

    private int appendContiguousWorkingRangeScene(final int count, final int scene) {
        if (count == 0) {
            mWorkingRangeBackgroundScenes[0] = scene;
            return 1;
        }
        final int previous = mWorkingRangeBackgroundScenes[count - 1];
        if (scene == previous) {
            return count;
        }
        for (int index = 0; index < count; index++) {
            if (mWorkingRangeBackgroundScenes[index] == scene) {
                return -1;
            }
        }
        if (count == 1) {
            final int step = scene - previous;
            if (step != 1 && step != -1) {
                return -1;
            }
        } else {
            final int expectedStep =
                    mWorkingRangeBackgroundScenes[1] - mWorkingRangeBackgroundScenes[0];
            if (scene - previous != expectedStep) {
                return -1;
            }
        }
        if (count >= MAX_UPCOMING_BACKGROUND_SCENES) {
            return count;
        }
        mWorkingRangeBackgroundScenes[count] = scene;
        return count + 1;
    }

    private static long safeAddNanos(final long base, final long delta) {
        if (delta >= 0L && base > Long.MAX_VALUE - delta) {
            return Long.MAX_VALUE;
        }
        if (delta < 0L && base < Long.MIN_VALUE - delta) {
            return Long.MIN_VALUE;
        }
        return base + delta;
    }

    private int appendUpcomingScene(final int count, final int scene) {
        if (count >= MAX_UPCOMING_BACKGROUND_SCENES) {
            return count;
        }
        for (int index = 0; index < count; index++) {
            if (mUpcomingBackgroundScenes[index] == scene) {
                return count;
            }
        }
        mUpcomingBackgroundScenes[count] = scene;
        return count + 1;
    }

    private void reportBackgroundMotion(
            final AbstractAdapterView<?, ?> background,
            final ParallaxProjection.Plane back,
            final int scene,
            final boolean wrap,
            final double pose,
            final long nowNanos,
            final ThermalGovernor.Tier thermalTier) {
        if (mHasLastBackgroundPose) {
            final double deltaPx =
                    backgroundTravelPx(
                            back, mLastBackgroundScene, mLastBackgroundPose, scene, pose, wrap);
            mLastBackgroundDeltaPx = deltaPx;
            if (nowNanos > mLastBackgroundTimeNanos) {
                final float velocityPxPerSec =
                        (float)
                                ((deltaPx * NANOS_PER_SECOND)
                                        / (double) (nowNanos - mLastBackgroundTimeNanos));
                background.reportPassiveVelocity(velocityPxPerSec, thermalTier);
            }
        }
        mHasLastBackgroundPose = true;
        mLastBackgroundScene = scene;
        mLastBackgroundPose = pose;
        mLastBackgroundTimeNanos = nowNanos;
    }

    private static double backgroundTravelPx(
            final ParallaxProjection.Plane back,
            final int previousScene,
            final double previousPose,
            final int currentScene,
            final double currentPose,
            final boolean wrap) {
        final double rawDelta = previousPose - currentPose;
        if (currentScene == previousScene) {
            if (wrap) {
                final int count = back.count();
                final long cycle =
                        count > 0 ? back.distance(0, count, false) : ParallaxProjection.UNKNOWN;
                if (cycle > 0L) {
                    return Math.abs(wrapSignedShift(rawDelta, (double) cycle));
                }
            }
            return Math.abs(rawDelta);
        }
        final int lo = Math.min(previousScene, currentScene);
        final int hi = Math.max(previousScene, currentScene);
        final long travel = back.distance(lo, hi, false);
        if (travel != ParallaxProjection.UNKNOWN) {
            final double signedShift =
                    currentScene > previousScene
                            ? (previousPose + travel) - currentPose
                            : (previousPose - travel) - currentPose;
            if (wrap) {
                final int count = back.count();
                final long cycle =
                        count > 0 ? back.distance(0, count, false) : ParallaxProjection.UNKNOWN;
                if (cycle > 0L) {
                    return Math.abs(wrapSignedShift(signedShift, (double) cycle));
                }
            }
            return Math.abs(signedShift);
        }
        if (wrap) {
            final int count = back.count();
            final long tailFromPrevious = back.distance(previousScene, count, false);
            final long headToCurrent = back.distance(0, currentScene, false);
            if (tailFromPrevious != ParallaxProjection.UNKNOWN
                    && headToCurrent != ParallaxProjection.UNKNOWN) {
                return Math.abs((previousPose + tailFromPrevious + headToCurrent) - currentPose);
            }
            final long tailFromCurrent = back.distance(currentScene, count, false);
            final long headToPrevious = back.distance(0, previousScene, false);
            if (tailFromCurrent != ParallaxProjection.UNKNOWN
                    && headToPrevious != ParallaxProjection.UNKNOWN) {
                return Math.abs((previousPose - tailFromCurrent - headToPrevious) - currentPose);
            }
        }
        return Math.abs(rawDelta);
    }

    private static double wrapSignedShift(final double shift, final double cycle) {
        double wrapped = shift % cycle;
        if (wrapped > 0.5 * cycle) {
            wrapped -= cycle;
        } else if (wrapped < -0.5 * cycle) {
            wrapped += cycle;
        }
        return wrapped;
    }

    private boolean isCurrent(
            final long configuration,
            final Source front,
            final long frontGeneration,
            final int anchor,
            final long start,
            final ParallaxProjection.Plane back,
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
        detachSurfaceHostNow(mSurfaceHost);
        mMotion.stop();
        clearBackgroundMotion(mBackground, ThermalGovernor.Tier.NOMINAL);
        if (mBackground != null) {
            mBackground.cancelPassiveScenePrefetch();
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
            if (mHost.onInternalHierarchyChange(child, true)) return;
            mHost.updatePlanes();
            if (mHost.mHierarchyListener != null)
                mHost.mHierarchyListener.onChildViewAdded(parent, child);
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            if (mHost.onInternalHierarchyChange(child, false)) return;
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
