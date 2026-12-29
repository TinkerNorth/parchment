// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;
import mobi.parchment.R;

/**
 * Lightweight, allocation-free page indicator view supporting Material 3 carousels and generic
 * {@link AbstractAdapterView} hosts across four visual styles: {@link Style#WORM}, {@link
 * Style#EXPANDING_PILL}, {@link Style#SCROLLING_DOTS}, and {@link Style#SEGMENTED_BAR}.
 *
 * <p>All {@link Paint} and {@link RectF} instances are pre-allocated and reused across frames so
 * {@link #onDraw(Canvas)} performs zero heap allocations. {@link Style#SCROLLING_DOTS} renders a
 * bounded sliding window of {@code 5..9} dots in strict {@code O(1)} draw calls regardless of
 * adapter size, scaling smoothly to 100,000+ items and circular wrapping.
 */
public class CarouselIndicatorView extends View {

    /** Minimum allowed value for {@link #setMaxVisibleDots(int)}. */
    public static final int MIN_VISIBLE_DOTS = 5;

    /** Maximum allowed value for {@link #setMaxVisibleDots(int)}. */
    public static final int MAX_VISIBLE_DOTS = 9;

    /** Default maximum visible dots for {@link Style#SCROLLING_DOTS}. */
    public static final int DEFAULT_MAX_VISIBLE_DOTS = 7;

    private static final int DEFAULT_ACTIVE_COLOR = 0xFF1C1B1F;
    private static final int DEFAULT_INACTIVE_COLOR = 0x4D1C1B1F;
    private static final float DEFAULT_DOT_DIAMETER_DP = 8f;
    private static final float DEFAULT_DOT_SPACING_DP = 8f;
    private static final float DEFAULT_PILL_WIDTH_MULTIPLIER = 2.5f;
    private static final float SEGMENT_DEFAULT_WIDTH_MULTIPLIER = 3f;
    private static final int MAX_WRAP_SEGMENTS = 12;

    /** Visual rendering styles supported by {@link CarouselIndicatorView}. */
    public enum Style {
        /** Active capsule stretches smoothly toward the next dot and retracts its tail. */
        WORM,
        /** Active indicator expands into an elongated pill while neighboring dots stay compact. */
        EXPANDING_PILL,
        /**
         * Bounded sliding window of {@code 5..9} dots with progressive edge scale-down, supporting
         * 100,000+ items and circular wraparound in {@code O(1)} draw calls.
         */
        SCROLLING_DOTS,
        /**
         * Equal-width segmented progress tracks whose active segment fills according to {@link
         * #setSegmentProgress(float)}.
         */
        SEGMENTED_BAR
    }

    private final Paint mActivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mInactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mScratchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mDrawRect = new RectF();
    private final int[] mPageStateScratch = new int[2];
    private final float[] mOffsetScratch = new float[1];
    private final HostCallbacks mHostCallbacks = new HostCallbacks(this);

    private Style mStyle = Style.WORM;
    @ColorInt private int mActiveColor = DEFAULT_ACTIVE_COLOR;
    @ColorInt private int mInactiveColor = DEFAULT_INACTIVE_COLOR;
    private float mDotDiameterPx;
    private float mPillWidthMultiplier = DEFAULT_PILL_WIDTH_MULTIPLIER;
    private float mDotSpacingPx;
    private int mMaxVisibleDots = DEFAULT_MAX_VISIBLE_DOTS;
    private float mSegmentProgress;
    private boolean mCircular;

    private int mPageCount;
    private int mCurrentPage;
    private float mPageOffsetFraction;
    private int mLastA11yPage = -1;
    private int mLastA11yCount = -1;

    @Nullable private AbstractAdapterView<?, ?> mAttachedHost;
    boolean mHostListenersRegistered;

    private int mLastDrawnDotCount;
    private float mLastDrawnMinDotScale = 1f;
    private float mLastDrawnMaxDotScale = 1f;

    /**
     * Creates a carousel indicator view.
     *
     * @param context view context
     */
    public CarouselIndicatorView(@NonNull final Context context) {
        super(context);
        init(context, null, 0);
    }

    /**
     * Creates a carousel indicator view from XML attributes.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     */
    public CarouselIndicatorView(
            @NonNull final Context context, @Nullable final AttributeSet attrs) {
        super(context, attrs);
        init(context, attrs, 0);
    }

    /**
     * Creates a carousel indicator view with a default style attribute.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     * @param defStyleAttr default style attribute resource ID
     */
    public CarouselIndicatorView(
            @NonNull final Context context,
            @Nullable final AttributeSet attrs,
            final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs, defStyleAttr);
    }

    private void init(
            final Context context, @Nullable final AttributeSet attrs, final int defStyleAttr) {
        final float density = context.getResources().getDisplayMetrics().density;
        mDotDiameterPx = Math.max(1f, Math.round(DEFAULT_DOT_DIAMETER_DP * density));
        mDotSpacingPx = Math.max(0f, Math.round(DEFAULT_DOT_SPACING_DP * density));
        if (attrs != null) {
            final TypedArray values =
                    context.obtainStyledAttributes(
                            attrs, R.styleable.CarouselIndicatorView, defStyleAttr, 0);
            try {
                switch (values.getInt(
                        R.styleable.CarouselIndicatorView_parchment_indicatorStyle, 0)) {
                    case 1:
                        mStyle = Style.EXPANDING_PILL;
                        break;
                    case 2:
                        mStyle = Style.SCROLLING_DOTS;
                        break;
                    case 3:
                        mStyle = Style.SEGMENTED_BAR;
                        break;
                    default:
                        mStyle = Style.WORM;
                        break;
                }
                mActiveColor =
                        values.getColor(
                                R.styleable.CarouselIndicatorView_parchment_indicatorActiveColor,
                                DEFAULT_ACTIVE_COLOR);
                mInactiveColor =
                        values.getColor(
                                R.styleable.CarouselIndicatorView_parchment_indicatorInactiveColor,
                                DEFAULT_INACTIVE_COLOR);
                final float dotSize =
                        values.getDimension(
                                R.styleable.CarouselIndicatorView_parchment_indicatorDotSize,
                                mDotDiameterPx);
                if (Float.isFinite(dotSize) && dotSize > 0f) {
                    mDotDiameterPx = dotSize;
                }
                final float dotSpacing =
                        values.getDimension(
                                R.styleable.CarouselIndicatorView_parchment_indicatorDotSpacing,
                                mDotSpacingPx);
                if (Float.isFinite(dotSpacing) && dotSpacing >= 0f) {
                    mDotSpacingPx = dotSpacing;
                }
                final float pillMultiplier =
                        values.getFloat(
                                R.styleable
                                        .CarouselIndicatorView_parchment_indicatorPillWidthMultiplier,
                                DEFAULT_PILL_WIDTH_MULTIPLIER);
                if (Float.isFinite(pillMultiplier) && pillMultiplier >= 1f) {
                    mPillWidthMultiplier = pillMultiplier;
                }
                final int maxVisibleDots =
                        values.getInt(
                                R.styleable.CarouselIndicatorView_parchment_indicatorMaxVisibleDots,
                                DEFAULT_MAX_VISIBLE_DOTS);
                mMaxVisibleDots =
                        Math.max(MIN_VISIBLE_DOTS, Math.min(MAX_VISIBLE_DOTS, maxVisibleDots));
                mCircular =
                        values.getBoolean(
                                R.styleable.CarouselIndicatorView_parchment_indicatorCircular,
                                false);
            } finally {
                values.recycle();
            }
        }
        mActivePaint.setStyle(Paint.Style.FILL);
        mActivePaint.setColor(mActiveColor);
        mInactivePaint.setStyle(Paint.Style.FILL);
        mInactivePaint.setColor(mInactiveColor);
        mScratchPaint.setStyle(Paint.Style.FILL);
        if (getImportantForAccessibility() == IMPORTANT_FOR_ACCESSIBILITY_AUTO) {
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
    }

    /**
     * Returns the active visual style. The default is {@link Style#WORM}.
     *
     * @return current indicator style
     */
    @NonNull
    public Style getStyle() {
        return mStyle;
    }

    /**
     * Sets the visual indicator style and requests re-measurement and redraw.
     *
     * @param style non-null indicator style
     */
    public void setStyle(@NonNull final Style style) {
        final Style nonNull = Objects.requireNonNull(style, "style");
        if (mStyle == nonNull) {
            return;
        }
        mStyle = nonNull;
        requestLayout();
        invalidate();
    }

    /**
     * Returns the active indicator ARGB color.
     *
     * @return active color
     */
    @ColorInt
    public int getActiveColor() {
        return mActiveColor;
    }

    /**
     * Sets the active indicator ARGB color.
     *
     * @param color active ARGB color
     */
    public void setActiveColor(@ColorInt final int color) {
        if (mActiveColor == color) {
            return;
        }
        mActiveColor = color;
        mActivePaint.setColor(color);
        invalidate();
    }

    /**
     * Returns the inactive indicator ARGB color.
     *
     * @return inactive color
     */
    @ColorInt
    public int getInactiveColor() {
        return mInactiveColor;
    }

    /**
     * Sets the inactive indicator ARGB color.
     *
     * @param color inactive ARGB color
     */
    public void setInactiveColor(@ColorInt final int color) {
        if (mInactiveColor == color) {
            return;
        }
        mInactiveColor = color;
        mInactivePaint.setColor(color);
        invalidate();
    }

    /**
     * Returns the base dot diameter in pixels.
     *
     * @return positive dot diameter in pixels
     */
    public float getDotDiameterPx() {
        return mDotDiameterPx;
    }

    /**
     * Sets the base dot diameter in pixels.
     *
     * @param diameterPx finite positive dot diameter in pixels
     * @throws IllegalArgumentException if {@code diameterPx <= 0} or non-finite
     */
    public void setDotDiameterPx(final float diameterPx) {
        if (!Float.isFinite(diameterPx) || diameterPx <= 0f) {
            throw new IllegalArgumentException(
                    "Dot diameter must be finite and positive: " + diameterPx);
        }
        if (Float.compare(mDotDiameterPx, diameterPx) == 0) {
            return;
        }
        mDotDiameterPx = diameterPx;
        requestLayout();
        invalidate();
    }

    /**
     * Returns the width multiplier applied to the active pill in {@link Style#EXPANDING_PILL}.
     *
     * @return multiplier {@code >= 1f}
     */
    public float getPillWidthMultiplier() {
        return mPillWidthMultiplier;
    }

    /**
     * Sets the width multiplier applied to the active pill in {@link Style#EXPANDING_PILL}.
     *
     * @param multiplier finite multiplier {@code >= 1f}
     * @throws IllegalArgumentException if {@code multiplier < 1f} or non-finite
     */
    public void setPillWidthMultiplier(final float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier < 1f) {
            throw new IllegalArgumentException(
                    "Pill width multiplier must be finite and >= 1: " + multiplier);
        }
        if (Float.compare(mPillWidthMultiplier, multiplier) == 0) {
            return;
        }
        mPillWidthMultiplier = multiplier;
        requestLayout();
        invalidate();
    }

    /**
     * Returns the spacing between adjacent dots or segments in pixels.
     *
     * @return nonnegative spacing in pixels
     */
    public float getDotSpacingPx() {
        return mDotSpacingPx;
    }

    /**
     * Sets the spacing between adjacent dots or segments in pixels.
     *
     * @param spacingPx finite nonnegative spacing in pixels
     * @throws IllegalArgumentException if {@code spacingPx < 0} or non-finite
     */
    public void setDotSpacingPx(final float spacingPx) {
        if (!Float.isFinite(spacingPx) || spacingPx < 0f) {
            throw new IllegalArgumentException(
                    "Dot spacing must be finite and nonnegative: " + spacingPx);
        }
        if (Float.compare(mDotSpacingPx, spacingPx) == 0) {
            return;
        }
        mDotSpacingPx = spacingPx;
        requestLayout();
        invalidate();
    }

    /**
     * Returns the maximum visible dot window size used by {@link Style#SCROLLING_DOTS}.
     *
     * @return integer in {@code [5, 9]}
     */
    public int getMaxVisibleDots() {
        return mMaxVisibleDots;
    }

    /**
     * Sets the maximum visible dot window size used by {@link Style#SCROLLING_DOTS}.
     *
     * @param maxVisibleDots integer in {@code [5, 9]}
     * @throws IllegalArgumentException if {@code maxVisibleDots} is outside {@code [5, 9]}
     */
    public void setMaxVisibleDots(final int maxVisibleDots) {
        if (maxVisibleDots < MIN_VISIBLE_DOTS || maxVisibleDots > MAX_VISIBLE_DOTS) {
            throw new IllegalArgumentException(
                    "maxVisibleDots must be in ["
                            + MIN_VISIBLE_DOTS
                            + ", "
                            + MAX_VISIBLE_DOTS
                            + "]: "
                            + maxVisibleDots);
        }
        if (mMaxVisibleDots == maxVisibleDots) {
            return;
        }
        mMaxVisibleDots = maxVisibleDots;
        requestLayout();
        invalidate();
    }

    /**
     * Returns the current active segment fill progress in {@code [0, 1]} used by {@link
     * Style#SEGMENTED_BAR}.
     *
     * @return fill progress fraction in {@code [0, 1]}
     */
    public float getSegmentProgress() {
        return mSegmentProgress;
    }

    /**
     * Sets the active segment fill progress in {@code [0, 1]} for {@link Style#SEGMENTED_BAR},
     * typically wired to {@link CarouselAutoPlayController.OnAutoPlayProgressListener}.
     *
     * @param progress fill fraction clamped to {@code [0, 1]}
     */
    public void setSegmentProgress(final float progress) {
        final float clamped = clamp01(progress);
        if (Float.compare(mSegmentProgress, clamped) == 0) {
            return;
        }
        mSegmentProgress = clamped;
        invalidate();
    }

    /**
     * Returns whether circular wraparound rendering is enabled.
     *
     * @return {@code true} when circular mode is active
     */
    public boolean isCircular() {
        return mCircular;
    }

    /**
     * Enables or disables circular wraparound rendering across the final-to-first page boundary.
     *
     * @param circular {@code true} for circular wraparound rendering
     */
    public void setCircular(final boolean circular) {
        if (mCircular == circular) {
            return;
        }
        mCircular = circular;
        if (mPageCount > 0) {
            final int normalizedPage =
                    mCircular
                            ? CarouselGeometry.floorModInt(mCurrentPage, mPageCount)
                            : Math.max(0, Math.min(mPageCount - 1, mCurrentPage));
            final float normalizedOffset =
                    !mCircular && normalizedPage >= mPageCount - 1 ? 0f : mPageOffsetFraction;
            mCurrentPage = normalizedPage;
            mPageOffsetFraction = normalizedOffset;
            updateAccessibilityDescription();
        }
        invalidate();
    }

    /**
     * Returns the total number of pages represented by this indicator.
     *
     * @return nonnegative page count
     */
    public int getPageCount() {
        return mPageCount;
    }

    /**
     * Returns the zero-based active page index.
     *
     * @return current page index
     */
    public int getCurrentPage() {
        return mCurrentPage;
    }

    /**
     * Returns the fractional scroll offset toward the next page in {@code [0, 1]}.
     *
     * @return fractional offset in {@code [0, 1]}
     */
    public float getPageOffsetFraction() {
        return mPageOffsetFraction;
    }

    /**
     * Updates the indicator page count, active page index, and fractional scroll offset toward the
     * next page.
     *
     * @param pageCount total number of pages (clamped to {@code >= 0})
     * @param currentPage zero-based active page index
     * @param pageOffsetFraction fractional transition progress in {@code [0, 1]}
     */
    public void setPageState(
            final int pageCount, final int currentPage, final float pageOffsetFraction) {
        final int safeCount = Math.max(0, pageCount);
        final int normalizedPage;
        final float normalizedOffset;
        if (safeCount == 0) {
            normalizedPage = 0;
            normalizedOffset = 0f;
        } else {
            normalizedPage =
                    mCircular
                            ? CarouselGeometry.floorModInt(currentPage, safeCount)
                            : Math.max(0, Math.min(safeCount - 1, currentPage));
            final float clampedOffset = clamp01(pageOffsetFraction);
            normalizedOffset = !mCircular && normalizedPage >= safeCount - 1 ? 0f : clampedOffset;
        }
        final boolean countChanged = safeCount != mPageCount;
        final boolean stateChanged =
                countChanged
                        || normalizedPage != mCurrentPage
                        || Float.compare(normalizedOffset, mPageOffsetFraction) != 0;
        if (!stateChanged) {
            return;
        }
        mPageCount = safeCount;
        mCurrentPage = normalizedPage;
        mPageOffsetFraction = normalizedOffset;
        updateAccessibilityDescription();
        if (countChanged) {
            requestLayout();
        }
        invalidate();
    }

    /**
     * Attaches this indicator to {@code host}, automatically observing scroll and layout changes to
     * update fractional page progress. Detaches any previously attached host.
     *
     * @param host non-null collection host to observe
     */
    public void attachTo(@NonNull final AbstractAdapterView<?, ?> host) {
        Objects.requireNonNull(host, "host");
        if (mAttachedHost == host) {
            setHostListenersRegistered(true);
            syncFromHost();
            return;
        }
        detach();
        mAttachedHost = host;
        setHostListenersRegistered(true);
        syncFromHost();
    }

    /** Detaches from the currently observed host collection and removes all listeners. */
    public void detach() {
        setHostListenersRegistered(false);
        mAttachedHost = null;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mAttachedHost != null) {
            setHostListenersRegistered(true);
            syncFromHost();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        setHostListenersRegistered(false);
        super.onDetachedFromWindow();
    }

    private void setHostListenersRegistered(final boolean register) {
        final AbstractAdapterView<?, ?> host = mAttachedHost;
        if (host == null || mHostListenersRegistered == register) {
            return;
        }
        if (register) {
            host.addOnScrollListener(mHostCallbacks);
            host.addOnLayoutChangeListener(mHostCallbacks);
        } else {
            host.removeOnScrollListener(mHostCallbacks);
            host.removeOnLayoutChangeListener(mHostCallbacks);
        }
        mHostListenersRegistered = register;
    }

    void syncFromHost() {
        final AbstractAdapterView<?, ?> host = mAttachedHost;
        if (host == null) {
            return;
        }
        final LayoutManager<?> layout = host.sceneLayout();
        if (host instanceof MaskedCarouselView) {
            final MaskedCarouselView<?> carousel = (MaskedCarouselView<?>) host;
            setCircular(carousel.isCircularScroll());
            if (carousel.readIndicatorPageState(mPageStateScratch, mOffsetScratch)) {
                setPageState(mPageStateScratch[0], mPageStateScratch[1], mOffsetScratch[0]);
                return;
            }
        } else if (layout != null) {
            setCircular(layout.isCircular());
        }
        final int count = host.getCount();
        if (count <= 0) {
            setPageState(0, 0, 0f);
            return;
        }
        if (host.getChildCount() > 0) {
            final ScrollDirectionManager direction =
                    layout != null ? layout.getScrollDirectionManager() : null;
            final boolean vertical = direction != null && direction.isVerticalScroll();
            final int spacing = layout != null ? Math.max(0, layout.getCellSpacing()) : 0;
            final boolean centeredHost =
                    layout != null
                            && direction != null
                            && (layout.getEffectiveSnapPosition() == SnapPosition.center
                                    || SnapAlignment.CENTER.equals(layout.sceneSnapAlignment())
                                    || host.getItemMotionPolicy() instanceof SpatialMotionPolicy);
            if (centeredHost) {
                final int paddingStart = layout.getStartSizePadding();
                final int viewportExtent = layout.getSizeInsidePadding(host);
                final float viewportCenter = paddingStart + viewportExtent * 0.5f;
                final View pinnedHeading = layout.getPinnedHeading();
                View floorChild = null;
                int floorPos = LayoutManager.INVALID_POSITION;
                float floorDist = Float.POSITIVE_INFINITY;
                View leadingChild = null;
                int leadingPos = LayoutManager.INVALID_POSITION;
                float leadingCenter = Float.POSITIVE_INFINITY;
                final int childCount = host.getChildCount();
                for (int i = 0; i < childCount; i++) {
                    final View child = host.getChildAt(i);
                    if (child == null || child == pinnedHeading) {
                        continue;
                    }
                    final int pos = host.getPositionForView(child);
                    if (pos < 0) {
                        continue;
                    }
                    final float childCenter =
                            (direction.getViewStart(child) + direction.getViewEnd(child)) * 0.5f;
                    final float signedDist = viewportCenter - childCenter;
                    if (signedDist >= -0.5f) {
                        final float clampedDist = Math.max(0f, signedDist);
                        if (clampedDist < floorDist) {
                            floorDist = clampedDist;
                            floorChild = child;
                            floorPos = pos;
                        }
                    }
                    if (childCenter < leadingCenter) {
                        leadingCenter = childCenter;
                        leadingChild = child;
                        leadingPos = pos;
                    }
                }
                if (floorChild != null) {
                    final int itemExtent =
                            vertical ? floorChild.getHeight() : floorChild.getWidth();
                    final int step = itemExtent + spacing;
                    final float frac = step > 0 ? clamp01(floorDist / (float) step) : 0f;
                    setPageState(count, floorPos, frac);
                    return;
                }
                if (leadingChild != null) {
                    setPageState(count, leadingPos, 0f);
                    return;
                }
            }
            final int visibleFirstPos = host.getFirstVisiblePosition();
            final View boundFirst =
                    layout != null && visibleFirstPos >= 0
                            ? layout.getViewForPosition(visibleFirstPos)
                            : null;
            final View first = boundFirst != null ? boundFirst : host.getChildAt(0);
            final int firstPos =
                    visibleFirstPos >= 0
                            ? visibleFirstPos
                            : Math.max(0, host.getPositionForView(first));
            final int itemExtent = vertical ? first.getHeight() : first.getWidth();
            final int step = itemExtent + spacing;
            final int paddingStart =
                    layout != null
                            ? layout.getStartSizePadding()
                            : (vertical ? host.getPaddingTop() : host.getPaddingLeft());
            final int childStart =
                    direction != null
                            ? direction.getViewStart(first)
                            : (vertical ? first.getTop() : first.getLeft());
            final float frac =
                    step > 0 ? clamp01((float) (paddingStart - childStart) / (float) step) : 0f;
            setPageState(count, firstPos, frac);
            return;
        }
        setPageState(count, 0, 0f);
    }

    private void updateAccessibilityDescription() {
        if (mPageCount == mLastA11yCount && mCurrentPage == mLastA11yPage) {
            return;
        }
        mLastA11yCount = mPageCount;
        mLastA11yPage = mCurrentPage;
        if (mPageCount <= 0) {
            setContentDescription(null);
            return;
        }
        setContentDescription(
                getResources()
                        .getString(
                                R.string.parchment_page_indicator_description,
                                mCurrentPage + 1,
                                mPageCount));
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        final int padH = getPaddingLeft() + getPaddingRight();
        final int padV = getPaddingTop() + getPaddingBottom();
        final float desiredContentWidth = computeDesiredContentWidth();
        final float desiredContentHeight =
                mStyle == Style.SEGMENTED_BAR
                        ? Math.max(2f, mDotDiameterPx * 0.5f)
                        : mDotDiameterPx;
        final int desiredW =
                Math.max(getSuggestedMinimumWidth(), (int) Math.ceil(desiredContentWidth) + padH);
        final int desiredH =
                Math.max(getSuggestedMinimumHeight(), (int) Math.ceil(desiredContentHeight) + padV);
        setMeasuredDimension(
                resolveSize(desiredW, widthMeasureSpec), resolveSize(desiredH, heightMeasureSpec));
    }

    private float computeDesiredContentWidth() {
        if (mPageCount <= 0) {
            return 0f;
        }
        switch (mStyle) {
            case WORM:
                return mPageCount * mDotDiameterPx + (mPageCount - 1) * mDotSpacingPx;
            case EXPANDING_PILL:
                return (mPageCount - 1) * mDotDiameterPx
                        + (mDotDiameterPx * mPillWidthMultiplier)
                        + (mPageCount - 1) * mDotSpacingPx;
            case SCROLLING_DOTS:
                final int visible = Math.min(mPageCount, mMaxVisibleDots);
                return visible * mDotDiameterPx + Math.max(0, visible - 1) * mDotSpacingPx;
            case SEGMENTED_BAR:
                final int wrapCount = Math.min(mPageCount, MAX_WRAP_SEGMENTS);
                return wrapCount * (mDotDiameterPx * SEGMENT_DEFAULT_WIDTH_MULTIPLIER)
                        + Math.max(0, wrapCount - 1) * mDotSpacingPx;
            default:
                return 0f;
        }
    }

    @Override
    protected void onDraw(@NonNull final Canvas canvas) {
        super.onDraw(canvas);
        mLastDrawnDotCount = 0;
        mLastDrawnMinDotScale = 1f;
        mLastDrawnMaxDotScale = 1f;
        if (mPageCount <= 0) {
            return;
        }
        final float contentLeft = getPaddingLeft();
        final float contentTop = getPaddingTop();
        final float contentWidth = Math.max(0f, getWidth() - getPaddingLeft() - getPaddingRight());
        final float contentHeight =
                Math.max(0f, getHeight() - getPaddingTop() - getPaddingBottom());
        if (contentWidth <= 0f || contentHeight <= 0f) {
            return;
        }
        final float centerY = contentTop + contentHeight * 0.5f;
        final boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;

        switch (mStyle) {
            case WORM:
                drawWorm(canvas, contentLeft, contentWidth, centerY, rtl);
                break;
            case EXPANDING_PILL:
                drawExpandingPill(canvas, contentLeft, contentWidth, centerY, rtl);
                break;
            case SCROLLING_DOTS:
                drawScrollingDots(canvas, contentLeft, contentWidth, centerY, rtl);
                break;
            case SEGMENTED_BAR:
                drawSegmentedBar(canvas, contentLeft, contentWidth, contentHeight, centerY, rtl);
                break;
        }
    }

    private void drawWorm(
            final Canvas canvas,
            final float contentLeft,
            final float contentWidth,
            final float centerY,
            final boolean rtl) {
        final int count = mPageCount;
        final float step = mDotDiameterPx + mDotSpacingPx;
        final float totalWidth = count * mDotDiameterPx + Math.max(0, count - 1) * mDotSpacingPx;
        final float startX = contentLeft + (contentWidth - totalWidth) * 0.5f;
        final float radius = mDotDiameterPx * 0.5f;

        for (int i = 0; i < count; i++) {
            final float cx =
                    rtl ? (startX + totalWidth - radius - i * step) : (startX + radius + i * step);
            canvas.drawCircle(cx, centerY, radius, mInactivePaint);
            mLastDrawnDotCount++;
        }

        final float t = mPageOffsetFraction;
        if (mCircular && count > 1 && mCurrentPage == count - 1 && t > 0f) {
            final float lastCx =
                    rtl
                            ? (startX + totalWidth - radius - (count - 1) * step)
                            : (startX + radius + (count - 1) * step);
            final float firstCx = rtl ? (startX + totalWidth - radius) : (startX + radius);
            final float rLast = radius * (1f - t);
            final float rFirst = radius * t;
            if (rLast > 0f) {
                canvas.drawCircle(lastCx, centerY, rLast, mActivePaint);
            }
            if (rFirst > 0f) {
                canvas.drawCircle(firstCx, centerY, rFirst, mActivePaint);
            }
            return;
        }

        final float effectiveT = count > 1 && mCurrentPage < count - 1 ? t : 0f;
        final float headT = Math.min(1f, effectiveT * 2f);
        final float tailT = Math.max(0f, (effectiveT - 0.5f) * 2f);
        final float wormStart = mCurrentPage * step + tailT * step;
        final float wormEnd = mCurrentPage * step + mDotDiameterPx + headT * step;
        final float left = rtl ? (startX + totalWidth - wormEnd) : (startX + wormStart);
        final float right = rtl ? (startX + totalWidth - wormStart) : (startX + wormEnd);
        mDrawRect.set(left, centerY - radius, right, centerY + radius);
        canvas.drawRoundRect(mDrawRect, radius, radius, mActivePaint);
    }

    private void drawExpandingPill(
            final Canvas canvas,
            final float contentLeft,
            final float contentWidth,
            final float centerY,
            final boolean rtl) {
        final int count = mPageCount;
        final float pillWidth = mDotDiameterPx * mPillWidthMultiplier;
        final float extraWidth = pillWidth - mDotDiameterPx;
        final float totalWidth =
                (count - 1) * mDotDiameterPx + pillWidth + Math.max(0, count - 1) * mDotSpacingPx;
        final float startX = contentLeft + (contentWidth - totalWidth) * 0.5f;
        final float radius = mDotDiameterPx * 0.5f;
        final int nextPage =
                mCircular ? ((mCurrentPage + 1) % count) : Math.min(count - 1, mCurrentPage + 1);
        final float t =
                (count > 1 && (mCircular || mCurrentPage < count - 1)) ? mPageOffsetFraction : 0f;

        float cursor = 0f;
        for (int i = 0; i < count; i++) {
            final float weight;
            if (count == 1) {
                weight = 1f;
            } else if (i == mCurrentPage) {
                weight = 1f - t;
            } else if (i == nextPage && t > 0f) {
                weight = t;
            } else {
                weight = 0f;
            }
            final float w = mDotDiameterPx + extraWidth * weight;
            final float left = rtl ? (startX + totalWidth - cursor - w) : (startX + cursor);
            final float right = left + w;
            mScratchPaint.setColor(blendArgb(mInactiveColor, mActiveColor, weight));
            mDrawRect.set(left, centerY - radius, right, centerY + radius);
            canvas.drawRoundRect(mDrawRect, radius, radius, mScratchPaint);
            cursor += w + mDotSpacingPx;
            mLastDrawnDotCount++;
        }
    }

    private void drawScrollingDots(
            final Canvas canvas,
            final float contentLeft,
            final float contentWidth,
            final float centerY,
            final boolean rtl) {
        final int count = mPageCount;
        final int vis = Math.min(count, mMaxVisibleDots);
        final float step = mDotDiameterPx + mDotSpacingPx;
        final float baseRadius = mDotDiameterPx * 0.5f;
        final float centerX = contentLeft + contentWidth * 0.5f;
        final double continuousPos = (double) mCurrentPage + (double) mPageOffsetFraction;

        if (count <= 1 || count <= vis) {
            final double half = (count - 1) * 0.5;
            for (int i = 0; i < count; i++) {
                final float delta = (float) (i - half);
                final float cx = rtl ? (centerX - delta * step) : (centerX + delta * step);
                final float activeWeight;
                if (count == 1) {
                    activeWeight = 1f;
                } else if (mCircular) {
                    final double rawDiff = Math.abs((double) i - continuousPos);
                    final double wrappedDiff = Math.min(rawDiff, (double) count - rawDiff);
                    activeWeight = (float) Math.max(0.0, 1.0 - wrappedDiff);
                } else {
                    activeWeight =
                            (float) Math.max(0.0, 1.0 - Math.abs((double) i - continuousPos));
                }
                mScratchPaint.setColor(blendArgb(mInactiveColor, mActiveColor, activeWeight));
                canvas.drawCircle(cx, centerY, baseRadius, mScratchPaint);
                mLastDrawnDotCount++;
            }
            return;
        }

        final double half = (vis - 1) * 0.5;
        final double windowCenter;
        final boolean hasMoreLeading;
        final boolean hasMoreTrailing;
        if (mCircular) {
            windowCenter = continuousPos;
            hasMoreLeading = true;
            hasMoreTrailing = true;
        } else {
            final double minCenter = half;
            final double maxCenter = (count - 1) - half;
            windowCenter = Math.max(minCenter, Math.min(maxCenter, continuousPos));
            hasMoreLeading = windowCenter > minCenter + 0.001;
            hasMoreTrailing = windowCenter < maxCenter - 0.001;
        }

        long minV = (long) Math.ceil(windowCenter - half - 0.5);
        long maxV = (long) Math.floor(windowCenter + half + 0.5);
        if (!mCircular) {
            minV = Math.max(0L, minV);
            maxV = Math.min(count - 1L, maxV);
        }

        float minScale = Float.MAX_VALUE;
        float maxScale = 0f;
        for (long v = minV; v <= maxV; v++) {
            final double delta = (double) v - windowCenter;
            float scale = 1f;
            if (delta < 0.0 && hasMoreLeading) {
                scale = edgeScale((float) (half + delta));
            } else if (delta > 0.0 && hasMoreTrailing) {
                scale = edgeScale((float) (half - delta));
            }
            if (scale <= 0f) {
                continue;
            }
            final float cx =
                    rtl ? (centerX - (float) delta * step) : (centerX + (float) delta * step);
            final float activeWeight =
                    (float) Math.max(0.0, 1.0 - Math.abs((double) v - continuousPos));
            mScratchPaint.setColor(blendArgb(mInactiveColor, mActiveColor, activeWeight));
            canvas.drawCircle(cx, centerY, baseRadius * scale, mScratchPaint);
            mLastDrawnDotCount++;
            if (scale < minScale) {
                minScale = scale;
            }
            if (scale > maxScale) {
                maxScale = scale;
            }
        }
        if (mLastDrawnDotCount > 0) {
            mLastDrawnMinDotScale = minScale;
            mLastDrawnMaxDotScale = maxScale;
        }
    }

    private static float edgeScale(final float edgeDist) {
        if (edgeDist <= -0.5f) {
            return 0f;
        }
        if (edgeDist < 0f) {
            return ((edgeDist + 0.5f) / 0.5f) * 0.45f;
        }
        if (edgeDist < 1f) {
            return 0.45f + edgeDist * 0.30f;
        }
        if (edgeDist < 1.5f) {
            return 0.75f + ((edgeDist - 1f) / 0.5f) * 0.25f;
        }
        return 1f;
    }

    private void drawSegmentedBar(
            final Canvas canvas,
            final float contentLeft,
            final float contentWidth,
            final float contentHeight,
            final float centerY,
            final boolean rtl) {
        final int count = mPageCount;
        final float barHeight = Math.min(contentHeight, Math.max(2f, mDotDiameterPx * 0.5f));
        final float radius = barHeight * 0.5f;
        final float top = centerY - radius;
        final float bottom = centerY + radius;
        final float totalGaps = Math.max(0, count - 1) * mDotSpacingPx;
        final float effectiveGap = totalGaps < contentWidth ? mDotSpacingPx : 0f;
        final float segmentWidth =
                (contentWidth - Math.max(0, count - 1) * effectiveGap) / (float) count;
        if (segmentWidth <= 0f) {
            return;
        }

        for (int i = 0; i < count; i++) {
            final float segLeft =
                    rtl
                            ? (contentLeft
                                    + contentWidth
                                    - (i + 1) * segmentWidth
                                    - i * effectiveGap)
                            : (contentLeft + i * (segmentWidth + effectiveGap));
            final float segRight = segLeft + segmentWidth;
            mDrawRect.set(segLeft, top, segRight, bottom);
            canvas.drawRoundRect(mDrawRect, radius, radius, mInactivePaint);

            final float fill;
            if (i < mCurrentPage) {
                fill = 1f;
            } else if (i == mCurrentPage) {
                fill = mSegmentProgress;
            } else {
                fill = 0f;
            }
            if (fill > 0f) {
                final float fillWidth = segmentWidth * fill;
                if (rtl) {
                    mDrawRect.set(segRight - fillWidth, top, segRight, bottom);
                } else {
                    mDrawRect.set(segLeft, top, segLeft + fillWidth, bottom);
                }
                canvas.drawRoundRect(mDrawRect, radius, radius, mActivePaint);
            }
            mLastDrawnDotCount++;
        }
    }

    int getLastDrawnDotCountForTest() {
        return mLastDrawnDotCount;
    }

    float getLastDrawnMinDotScaleForTest() {
        return mLastDrawnMinDotScale;
    }

    float getLastDrawnMaxDotScaleForTest() {
        return mLastDrawnMaxDotScale;
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            return 0f;
        }
        return Math.min(1f, value);
    }

    private static int blendArgb(final int from, final int to, final float fraction) {
        if (fraction <= 0f) {
            return from;
        }
        if (fraction >= 1f) {
            return to;
        }
        final int fromA = (from >>> 24) & 0xFF;
        final int fromR = (from >>> 16) & 0xFF;
        final int fromG = (from >>> 8) & 0xFF;
        final int fromB = from & 0xFF;
        final int toA = (to >>> 24) & 0xFF;
        final int toR = (to >>> 16) & 0xFF;
        final int toG = (to >>> 8) & 0xFF;
        final int toB = to & 0xFF;
        final int a = Math.round(fromA + (toA - fromA) * fraction);
        final int r = Math.round(fromR + (toR - fromR) * fraction);
        final int g = Math.round(fromG + (toG - fromG) * fraction);
        final int b = Math.round(fromB + (toB - fromB) * fraction);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static final class HostCallbacks
            implements OnScrollListener, View.OnLayoutChangeListener {
        private final CarouselIndicatorView mIndicator;

        HostCallbacks(final CarouselIndicatorView indicator) {
            mIndicator = indicator;
        }

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mIndicator.syncFromHost();
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mIndicator.syncFromHost();
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mIndicator.syncFromHost();
        }

        @Override
        public void onLayoutChange(
                final View v,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            mIndicator.syncFromHost();
        }
    }
}
