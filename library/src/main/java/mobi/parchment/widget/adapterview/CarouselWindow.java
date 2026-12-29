// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import java.util.ArrayList;

/** A real input and drawing window over an adapter row that retains its full measured size. */
final class CarouselWindow extends ViewGroup implements RowLifecycle {
    static final int MASK_MODE_NONE = 0;
    static final int MASK_MODE_AGSL = 1;
    static final int MASK_MODE_OUTLINE = 2;

    interface ShaderMask {
        boolean apply(View target, int width, int height, float radiusPx);

        void clearEffect(View target);

        boolean isEffectApplied();

        int applyCount();

        Object shaderInstance();

        Object appliedEffectInstance();
    }

    interface ShaderMaskFactory {
        ShaderMask create();
    }

    static ShaderMaskFactory sShaderMaskFactoryForTest;

    private final Rect mVisible = new Rect();
    @Nullable private ArrayList<View> mFocusableScratch;
    private View mContent;
    private boolean mHasMeasuredContent;
    private boolean mMeasuredContentRtl;

    private float mCornerRadiusPx;
    private boolean mHardwareShaderAllowed = true;
    private boolean mHostHardwareAccelerated;
    private Runnable mOnAgslUnavailable;

    private int mActiveMaskMode = MASK_MODE_NONE;
    private int mAppliedWidth = -1;
    private int mAppliedHeight = -1;
    private float mAppliedRadiusPx = Float.NaN;

    private ShaderMask mAgslMask;
    private RoundedOutlineProvider mOutlineProvider;

    private Path mClipPath;
    private RectF mClipRect;
    private int mPathWidth = -1;
    private int mPathHeight = -1;
    private float mPathRadiusPx = Float.NaN;
    private int mPathRebuildCount;
    private int mAgslOutlineInvalidationCount;

    private boolean mVertical;
    private boolean mHorizontalRtl;
    private float mMaskParallaxFactor = 0.5f;
    private boolean mInterceptTapForFocus;
    long mVirtualSlot = Long.MIN_VALUE;

    private int mLastNotifiedExposed = -1;
    private int mLastNotifiedFull = -1;
    private float mLastNotifiedFocal = Float.NaN;
    private int mLastNotifiedPosition = LayoutManager.INVALID_POSITION;
    private MaskedCarouselView.OnCarouselItemMaskListener mLastNotifiedListener;

    CarouselWindow(final Context context) {
        super(context);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    static View contentOf(final View row) {
        return row instanceof CarouselWindow ? ((CarouselWindow) row).mContent : row;
    }

    static float effectiveRadius(final int width, final int height, final float radiusPx) {
        if (width <= 0 || height <= 0 || radiusPx <= 0f) {
            return 0f;
        }
        return Math.min(radiusPx, 0.5f * Math.min(width, height));
    }

    static boolean isAgslRuntimeSupported() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false;
        }
        if (sShaderMaskFactoryForTest != null) {
            return true;
        }
        return Api33AgslMask.isSupported();
    }

    void updateMaskConfig(
            final float cornerRadiusPx,
            final boolean hardwareShaderAllowed,
            final boolean hostHardwareAccelerated,
            final Runnable onAgslUnavailable) {
        mCornerRadiusPx = cornerRadiusPx;
        mHardwareShaderAllowed = hardwareShaderAllowed;
        mHostHardwareAccelerated = hostHardwareAccelerated;
        mOnAgslUnavailable = onAgslUnavailable;
    }

    void configureMask(
            final float cornerRadiusPx,
            final boolean hardwareShaderAllowed,
            final boolean hostHardwareAccelerated,
            final Runnable onAgslUnavailable) {
        updateMaskConfig(
                cornerRadiusPx, hardwareShaderAllowed, hostHardwareAccelerated, onAgslUnavailable);
        applyMask(getWidth(), getHeight());
    }

    void syncMaskToBounds() {
        applyMask(getWidth(), getHeight());
    }

    void configureCarouselState(
            final boolean vertical,
            final boolean horizontalRtl,
            final float maskParallaxFactor,
            final boolean interceptTapForFocus) {
        mVertical = vertical;
        mHorizontalRtl = horizontalRtl;
        mMaskParallaxFactor = maskParallaxFactor;
        mInterceptTapForFocus = interceptTapForFocus;
    }

    void setMaskParallaxFactor(final float maskParallaxFactor, final boolean horizontalRtl) {
        mMaskParallaxFactor = maskParallaxFactor;
        mHorizontalRtl = horizontalRtl;
        if (mContent != null && (getWidth() > 0 || getHeight() > 0)) {
            repositionContent(getWidth(), getHeight());
            invalidate();
        }
    }

    void setInterceptTapForFocus(final boolean interceptTapForFocus) {
        mInterceptTapForFocus = interceptTapForFocus;
    }

    void invalidateMaskNotificationCache() {
        mLastNotifiedExposed = -1;
        mLastNotifiedFull = -1;
        mLastNotifiedFocal = Float.NaN;
        mLastNotifiedPosition = LayoutManager.INVALID_POSITION;
        mLastNotifiedListener = null;
    }

    void dispatchMaskChangedIfNeeded(
            final MaskedCarouselView<?> host,
            final int position,
            final float maskFraction,
            final float focalFraction,
            final int exposedExtentPx,
            final int fullExtentPx,
            @Nullable final MaskedCarouselView.OnCarouselItemMaskListener listener) {
        final View content = mContent;
        if (content == null) {
            return;
        }
        if (exposedExtentPx == mLastNotifiedExposed
                && fullExtentPx == mLastNotifiedFull
                && Float.compare(focalFraction, mLastNotifiedFocal) == 0
                && position == mLastNotifiedPosition
                && listener == mLastNotifiedListener) {
            return;
        }
        mLastNotifiedExposed = exposedExtentPx;
        mLastNotifiedFull = fullExtentPx;
        mLastNotifiedFocal = focalFraction;
        mLastNotifiedPosition = position;
        mLastNotifiedListener = listener;
        if (content instanceof CarouselMaskAware) {
            ((CarouselMaskAware) content)
                    .onCarouselMaskChanged(
                            maskFraction, focalFraction, exposedExtentPx, fullExtentPx);
        }
        if (listener != null) {
            listener.onCarouselItemMaskChanged(
                    host,
                    content,
                    position,
                    maskFraction,
                    focalFraction,
                    exposedExtentPx,
                    fullExtentPx);
        }
    }

    @Override
    protected void onMeasure(final int width, final int height) {
        final int w = MeasureSpec.getSize(width), h = MeasureSpec.getSize(height);
        final View content = mContent;
        if (content != null) {
            final boolean requested = content.isLayoutRequested();
            final boolean rtl = content.getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            final boolean changed = !mHasMeasuredContent || mMeasuredContentRtl != rtl;
            if (changed && !requested) content.forceLayout();
            if (requested
                    || changed
                    || content.getMeasuredWidth() != w
                    || content.getMeasuredHeight() != h) {
                content.measure(width, height);
                if (content == mContent) {
                    mHasMeasuredContent = true;
                    mMeasuredContentRtl = content.getLayoutDirection() == LAYOUT_DIRECTION_RTL;
                }
            }
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(
            final boolean changed,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        if (mContent == null) return;
        repositionContent(right - left, bottom - top);
    }

    private void repositionContent(final int windowWidth, final int windowHeight) {
        final View content = mContent;
        if (content == null) return;
        final int fullWidth = content.getMeasuredWidth();
        final int fullHeight = content.getMeasuredHeight();
        final int shiftX;
        final int shiftY;
        if (mVertical) {
            shiftX = 0;
            shiftY = computeParallaxShift(fullHeight - windowHeight, mMaskParallaxFactor, false);
        } else {
            shiftY = 0;
            shiftX =
                    computeParallaxShift(
                            fullWidth - windowWidth, mMaskParallaxFactor, mHorizontalRtl);
        }
        if (content.isLayoutRequested()
                || content.getWidth() != fullWidth
                || content.getHeight() != fullHeight) {
            content.layout(shiftX, shiftY, shiftX + fullWidth, shiftY + fullHeight);
        } else {
            final int dx = shiftX - content.getLeft();
            final int dy = shiftY - content.getTop();
            if (dx != 0) {
                content.offsetLeftAndRight(dx);
            }
            if (dy != 0) {
                content.offsetTopAndBottom(dy);
            }
        }
    }

    private static int computeParallaxShift(
            final int excess, final float parallaxFactor, final boolean rtl) {
        if (excess <= 0) {
            return 0;
        }
        if (parallaxFactor == 0.5f) {
            return -(excess / 2);
        }
        final float effective = rtl ? (1f - parallaxFactor) : parallaxFactor;
        return -Math.round(excess * effective);
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent ev) {
        if (mInterceptTapForFocus && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            return true;
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    protected void onSizeChanged(final int w, final int h, final int oldw, final int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (mCornerRadiusPx > 0f) {
            applyMask(w, h);
        }
    }

    @Override
    public void setLayerType(final int layerType, @Nullable final Paint paint) {
        super.setLayerType(layerType, paint);
        if (mCornerRadiusPx > 0f) {
            applyMask(getWidth(), getHeight());
        }
    }

    @Override
    protected void dispatchDraw(final Canvas canvas) {
        final int w = getWidth();
        final int h = getHeight();
        if (mCornerRadiusPx > 0f && !canvas.isHardwareAccelerated() && w > 0 && h > 0) {
            final float effective = effectiveRadius(w, h, mCornerRadiusPx);
            if (effective > 0f) {
                ensureClipPath(w, h, effective);
                final int save = canvas.save();
                try {
                    canvas.clipPath(mClipPath);
                    super.dispatchDraw(canvas);
                } finally {
                    canvas.restoreToCount(save);
                }
                return;
            }
        }
        super.dispatchDraw(canvas);
    }

    @Override
    public void addFocusables(final ArrayList<View> views, final int direction, final int mode) {
        final int start = views.size();
        super.addFocusables(views, direction, mode);
        if (isCropped()) {
            for (int i = views.size() - 1; i >= start; i--) {
                if (!views.get(i).getLocalVisibleRect(mVisible)) views.remove(i);
            }
        }
    }

    @Override
    protected boolean onRequestFocusInDescendants(final int direction, final Rect previous) {
        if (!isCropped()) return super.onRequestFocusInDescendants(direction, previous);
        if (mFocusableScratch == null) {
            mFocusableScratch = new ArrayList<>(4);
        }
        final ArrayList<View> visible = mFocusableScratch;
        visible.clear();
        try {
            addFocusables(visible, direction);
            final boolean forward = (direction & FOCUS_FORWARD) != 0;
            for (int i = 0; i < visible.size(); i++) {
                final View child = visible.get(forward ? i : visible.size() - 1 - i);
                if (child != this && child.requestFocus(direction, previous)) return true;
            }
            return false;
        } finally {
            visible.clear();
        }
    }

    boolean isCropped() {
        if (mContent == null) return false;
        return mVertical ? getHeight() < mContent.getHeight() : getWidth() < mContent.getWidth();
    }

    private void applyMask(final int width, final int height) {
        if (mCornerRadiusPx <= 0f) {
            clearAllMaskState();
            return;
        }
        final float effective = effectiveRadius(width, height, mCornerRadiusPx);
        if (effective <= 0f) {
            if (mActiveMaskMode != MASK_MODE_NONE) {
                if (mAgslMask != null) {
                    mAgslMask.clearEffect(this);
                }
                if (getClipToOutline()) {
                    setClipToOutline(false);
                }
                mActiveMaskMode = MASK_MODE_NONE;
                mAppliedWidth = -1;
                mAppliedHeight = -1;
                mAppliedRadiusPx = Float.NaN;
            }
            return;
        }

        final boolean useAgsl =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        && mHardwareShaderAllowed
                        && mHostHardwareAccelerated
                        && getLayerType() != LAYER_TYPE_SOFTWARE;
        if (useAgsl) {
            if (mActiveMaskMode == MASK_MODE_AGSL
                    && mAppliedWidth == width
                    && mAppliedHeight == height
                    && Float.compare(mAppliedRadiusPx, effective) == 0) {
                return;
            }
            applyAgslMask(width, height, effective);
            return;
        }

        applyOutlineFallback(width, height, effective);
    }

    private void applyAgslMask(final int width, final int height, final float effective) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            applyOutlineFallback(width, height, effective);
            return;
        }
        if (mAgslMask == null) {
            final ShaderMaskFactory factory = sShaderMaskFactoryForTest;
            mAgslMask = factory != null ? factory.create() : Api33AgslMask.create();
        }
        if (mAgslMask != null && mAgslMask.apply(this, width, height, effective)) {
            final boolean geometryChanged =
                    mAppliedWidth != width
                            || mAppliedHeight != height
                            || Float.compare(mAppliedRadiusPx, effective) != 0;
            final boolean installed = ensureOutlineProvider(effective);
            if (getClipToOutline()) {
                setClipToOutline(false);
            }
            if ((installed || geometryChanged)
                    && (getElevation() != 0f || getTranslationZ() != 0f)) {
                mAgslOutlineInvalidationCount++;
                invalidateOutline();
            }
            mActiveMaskMode = MASK_MODE_AGSL;
            mAppliedWidth = width;
            mAppliedHeight = height;
            mAppliedRadiusPx = effective;
            return;
        }

        if (mAgslMask != null) {
            mAgslMask.clearEffect(this);
            mAgslMask = null;
        }
        mHardwareShaderAllowed = false;
        applyOutlineFallback(width, height, effective);
        if (mOnAgslUnavailable != null) {
            mOnAgslUnavailable.run();
        }
    }

    private void applyOutlineFallback(final int width, final int height, final float effective) {
        if (mActiveMaskMode == MASK_MODE_OUTLINE
                && mAppliedWidth == width
                && mAppliedHeight == height
                && Float.compare(mAppliedRadiusPx, effective) == 0) {
            return;
        }
        if (mAgslMask != null) {
            mAgslMask.clearEffect(this);
        }
        ensureOutlineProvider(effective);
        if (!getClipToOutline()) {
            setClipToOutline(true);
        }
        invalidateOutline();
        mActiveMaskMode = MASK_MODE_OUTLINE;
        mAppliedWidth = width;
        mAppliedHeight = height;
        mAppliedRadiusPx = effective;
    }

    private boolean ensureOutlineProvider(final float effective) {
        boolean installed = false;
        if (mOutlineProvider == null) {
            mOutlineProvider = new RoundedOutlineProvider();
        }
        mOutlineProvider.setRadius(effective);
        if (getOutlineProvider() != mOutlineProvider) {
            setOutlineProvider(mOutlineProvider);
            installed = true;
        }
        return installed;
    }

    private void clearAllMaskState() {
        if (mActiveMaskMode == MASK_MODE_NONE && mOutlineProvider == null && mClipPath == null) {
            return;
        }
        if (mAgslMask != null) {
            mAgslMask.clearEffect(this);
        }
        if (mOutlineProvider != null || getOutlineProvider() != ViewOutlineProvider.BACKGROUND) {
            setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            mOutlineProvider = null;
            invalidateOutline();
        }
        if (getClipToOutline()) {
            setClipToOutline(false);
        }
        clearSoftwarePath();
        mActiveMaskMode = MASK_MODE_NONE;
        mAppliedWidth = -1;
        mAppliedHeight = -1;
        mAppliedRadiusPx = Float.NaN;
    }

    private void clearActiveRenderEffect() {
        if (mAgslMask != null) {
            mAgslMask.clearEffect(this);
        }
        if (mActiveMaskMode == MASK_MODE_AGSL) {
            mActiveMaskMode = MASK_MODE_NONE;
            mAppliedWidth = -1;
            mAppliedHeight = -1;
            mAppliedRadiusPx = Float.NaN;
        }
    }

    private void releaseMask() {
        if (mAgslMask != null) {
            mAgslMask.clearEffect(this);
            mAgslMask = null;
        }
        if (mOutlineProvider != null || getOutlineProvider() != ViewOutlineProvider.BACKGROUND) {
            setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            mOutlineProvider = null;
            invalidateOutline();
        }
        if (getClipToOutline()) {
            setClipToOutline(false);
        }
        clearSoftwarePath();
        mCornerRadiusPx = 0f;
        mHardwareShaderAllowed = true;
        mHostHardwareAccelerated = false;
        mOnAgslUnavailable = null;
        mActiveMaskMode = MASK_MODE_NONE;
        mAppliedWidth = -1;
        mAppliedHeight = -1;
        mAppliedRadiusPx = Float.NaN;
    }

    private void ensureClipPath(final int w, final int h, final float effective) {
        if (mClipPath == null) {
            mClipPath = new Path();
            mClipRect = new RectF();
        }
        if (mPathWidth != w || mPathHeight != h || Float.compare(mPathRadiusPx, effective) != 0) {
            mClipPath.rewind();
            mClipRect.set(0f, 0f, (float) w, (float) h);
            mClipPath.addRoundRect(mClipRect, effective, effective, Path.Direction.CW);
            mPathWidth = w;
            mPathHeight = h;
            mPathRadiusPx = effective;
            mPathRebuildCount++;
        }
    }

    private void clearSoftwarePath() {
        mClipPath = null;
        mClipRect = null;
        mPathWidth = -1;
        mPathHeight = -1;
        mPathRadiusPx = Float.NaN;
    }

    private void releaseContent() {
        if (mContent == null || mContent.getParent() != this) return;
        removeView(mContent);
        if (mContent.getLeft() != 0) {
            mContent.offsetLeftAndRight(-mContent.getLeft());
        }
        if (mContent.getTop() != 0) {
            mContent.offsetTopAndBottom(-mContent.getTop());
        }
    }

    @Override
    public boolean hasTransientState() {
        if (super.hasTransientState()) return true;
        return getParent() == null
                && mContent != null
                && mContent.getParent() == null
                && mContent.hasTransientState();
    }

    @Override
    public void onRowUnbound() {
        clearActiveRenderEffect();
        mCornerRadiusPx = 0f;
        mOnAgslUnavailable = null;
        mInterceptTapForFocus = false;
        mVirtualSlot = Long.MIN_VALUE;
        invalidateMaskNotificationCache();
        releaseContent();
        if (mContent instanceof RowLifecycle) ((RowLifecycle) mContent).onRowUnbound();
    }

    @Override
    public void onRowReleased() {
        releaseMask();
        mInterceptTapForFocus = false;
        mVirtualSlot = Long.MIN_VALUE;
        invalidateMaskNotificationCache();
        releaseContent();
        final View content = mContent;
        mContent = null;
        if (content instanceof RowLifecycle) ((RowLifecycle) content).onRowReleased();
    }

    int activeMaskModeForTest() {
        return mActiveMaskMode;
    }

    float cornerRadiusForTest() {
        return mCornerRadiusPx;
    }

    boolean hasUnavailableCallbackForTest() {
        return mOnAgslUnavailable != null;
    }

    boolean hasAgslMaskForTest() {
        return mAgslMask != null;
    }

    boolean hasAppliedRenderEffectForTest() {
        return mAgslMask != null && mAgslMask.isEffectApplied();
    }

    Object appliedRenderEffectForTest() {
        return mAgslMask == null ? null : mAgslMask.appliedEffectInstance();
    }

    Object agslShaderForTest() {
        return mAgslMask == null ? null : mAgslMask.shaderInstance();
    }

    int agslApplyCountForTest() {
        return mAgslMask == null ? 0 : mAgslMask.applyCount();
    }

    Path softwareClipPathForTest() {
        return mClipPath;
    }

    int softwarePathRebuildCountForTest() {
        return mPathRebuildCount;
    }

    int agslOutlineInvalidationCountForTest() {
        return mAgslOutlineInvalidationCount;
    }

    static ShaderMask createAgslMaskForSourceForTest(final String source) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return null;
        }
        return Api33AgslMask.create(source);
    }

    private static final class RoundedOutlineProvider extends ViewOutlineProvider {
        private float mRadiusPx;

        RoundedOutlineProvider() {}

        void setRadius(final float radiusPx) {
            mRadiusPx = radiusPx;
        }

        @Override
        public void getOutline(final View view, final Outline outline) {
            final int w = view.getWidth();
            final int h = view.getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            outline.setRoundRect(0, 0, w, h, effectiveRadius(w, h, mRadiusPx));
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Api33AgslMask implements ShaderMask {
        private static final int SUPPORT_UNKNOWN = 0;
        private static final int SUPPORT_AVAILABLE = 1;
        private static final int SUPPORT_UNAVAILABLE = -1;
        private static volatile int sSupportState = SUPPORT_UNKNOWN;
        private static RuntimeShader sSharedShader;

        private static final String SHADER_SOURCE =
                "uniform shader content;\n"
                        + "uniform float2 uSize;\n"
                        + "uniform float uRadius;\n"
                        + "\n"
                        + "half4 main(float2 fragCoord) {\n"
                        + "    float2 halfSize = uSize * 0.5;\n"
                        + "    float r = min(uRadius, min(halfSize.x, halfSize.y));\n"
                        + "    float2 p = abs(fragCoord - halfSize) - (halfSize - float2(r));\n"
                        + "    float d = length(max(p, 0.0)) + min(max(p.x, p.y), 0.0) - r;\n"
                        + "    if (d >= 0.5) {\n"
                        + "        return half4(0.0);\n"
                        + "    }\n"
                        + "    half alpha = half(1.0 - smoothstep(-0.5, 0.5, d));\n"
                        + "    return content.eval(fragCoord) * alpha;\n"
                        + "}\n";

        private final RuntimeShader mShader;
        private RenderEffect mAppliedEffect;
        private int mLastW = -1;
        private int mLastH = -1;
        private float mLastR = Float.NaN;
        private boolean mEffectApplied;
        private int mApplyCount;

        private Api33AgslMask(final RuntimeShader shader) {
            mShader = shader;
        }

        static boolean isSupported() {
            int state = sSupportState;
            if (state == SUPPORT_UNKNOWN) {
                state = probeSupport() ? SUPPORT_AVAILABLE : SUPPORT_UNAVAILABLE;
                sSupportState = state;
            }
            return state == SUPPORT_AVAILABLE;
        }

        private static RuntimeShader obtainDefaultShader() {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                if (sSharedShader == null) {
                    sSharedShader = new RuntimeShader(SHADER_SOURCE);
                }
                return sSharedShader;
            }
            return new RuntimeShader(SHADER_SOURCE);
        }

        private static boolean probeSupport() {
            try {
                final RuntimeShader shader = obtainDefaultShader();
                shader.setFloatUniform("uSize", 1f, 1f);
                shader.setFloatUniform("uRadius", 0.5f);
                return RenderEffect.createRuntimeShaderEffect(shader, "content") != null;
            } catch (final RuntimeException unavailable) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    sSharedShader = null;
                }
                return false;
            }
        }

        static ShaderMask create() {
            if (!isSupported()) {
                return null;
            }
            try {
                return new Api33AgslMask(obtainDefaultShader());
            } catch (final RuntimeException unavailable) {
                return null;
            }
        }

        static ShaderMask create(final String shaderSource) {
            try {
                return new Api33AgslMask(new RuntimeShader(shaderSource));
            } catch (final RuntimeException unavailable) {
                return null;
            }
        }

        @Override
        public boolean apply(
                final View target, final int width, final int height, final float radiusPx) {
            if (mEffectApplied
                    && mLastW == width
                    && mLastH == height
                    && Float.compare(mLastR, radiusPx) == 0) {
                return true;
            }
            try {
                mShader.setFloatUniform("uSize", (float) width, (float) height);
                mShader.setFloatUniform("uRadius", radiusPx);
                final RenderEffect effect =
                        RenderEffect.createRuntimeShaderEffect(mShader, "content");
                if (effect == null) {
                    clearEffect(target);
                    return false;
                }
                target.setRenderEffect(effect);
                mAppliedEffect = effect;
                mLastW = width;
                mLastH = height;
                mLastR = radiusPx;
                mEffectApplied = true;
                mApplyCount++;
                return true;
            } catch (final RuntimeException unavailable) {
                clearEffect(target);
                return false;
            }
        }

        @Override
        public void clearEffect(final View target) {
            if (mEffectApplied) {
                try {
                    target.setRenderEffect(null);
                } catch (final RuntimeException ignored) {
                    // Best-effort cleanup if the platform cannot clear a RenderEffect.
                }
            }
            mAppliedEffect = null;
            mEffectApplied = false;
            mLastW = -1;
            mLastH = -1;
            mLastR = Float.NaN;
        }

        @Override
        public boolean isEffectApplied() {
            return mEffectApplied;
        }

        @Override
        public int applyCount() {
            return mApplyCount;
        }

        @Override
        public Object shaderInstance() {
            return mShader;
        }

        @Override
        public Object appliedEffectInstance() {
            return mAppliedEffect;
        }
    }

    static final class Recycler extends AdapterViewManager {
        Recycler() {
            super(true);
        }

        @Override
        View adapterContent(final View view) {
            return contentOf(view);
        }

        @Override
        View takePoolContent(final View row) {
            if (!(row instanceof CarouselWindow)) return row;
            final CarouselWindow window = (CarouselWindow) row;
            window.releaseMask();
            window.releaseContent();
            final View content = window.mContent;
            window.mContent = null;
            return content;
        }

        @Override
        View bindView(
                final int position,
                final View convert,
                final ViewGroup host,
                final int width,
                final int height,
                final BindingGeneration generation,
                final BindingMode mode,
                final Object prepared) {
            final CarouselWindow old =
                    convert instanceof CarouselWindow ? (CarouselWindow) convert : null;
            final View raw = old == null ? convert : old.mContent;
            if (old != null) old.releaseContent();
            final View bound;
            try {
                bound =
                        super.bindView(
                                position, raw, host, width, height, generation, mode, prepared);
            } catch (final RuntimeException | Error failure) {
                if (old != null) {
                    old.releaseMask();
                    old.releaseContent();
                }
                throw failure;
            }
            if (bound == null) {
                if (old != null) {
                    old.releaseMask();
                    old.releaseContent();
                }
                return null;
            }
            final CarouselWindow window;
            if (old != null && bound == raw) {
                window = old;
            } else {
                if (old != null) {
                    old.releaseMask();
                    old.releaseContent();
                }
                window = new CarouselWindow(host.getContext());
            }
            window.mContent = bound;
            window.mVirtualSlot = Long.MIN_VALUE;
            window.invalidateMaskNotificationCache();
            window.setSelected(bound.isSelected());
            window.addView(bound);
            return window;
        }
    }
}
