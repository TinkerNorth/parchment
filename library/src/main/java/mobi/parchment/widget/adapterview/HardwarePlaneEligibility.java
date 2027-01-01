// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.ProgressBar;
import androidx.annotation.RequiresApi;
import java.util.Arrays;

/**
 * Evaluates structural, ancestor, descendant, and backdrop eligibility for {@link
 * HardwareParallaxPlane}, caching deep descendant walks across pure-DPU scroll frames.
 */
final class HardwarePlaneEligibility {
    private AbstractAdapterView<?, ?> mDescendantCacheBackground;
    private long mDescendantCacheContentGen;
    private int mDescendantCacheBindingGen;
    private int mDescendantCacheChildCount;
    private View[] mDescendantCacheChildren;
    private int[] mDescendantCacheSubtreeChildCounts;
    private boolean mDescendantCacheValid;
    private boolean mDescendantCacheEligible;
    private int mDescendantWalkCount;

    void invalidateDescendantCache() {
        mDescendantCacheValid = false;
        mDescendantCacheBackground = null;
        if (mDescendantCacheChildren != null && mDescendantCacheChildCount > 0) {
            Arrays.fill(mDescendantCacheChildren, 0, mDescendantCacheChildCount, null);
        }
        mDescendantCacheChildCount = 0;
    }

    int descendantWalkCount() {
        return mDescendantWalkCount;
    }

    boolean isEligible(
            final ParallaxStage stage,
            final AbstractAdapterView<?, ?> background,
            final View foreground,
            final long contentGen,
            final Rect outVisibleClip) {
        if (!stage.isAttachedToWindow()
                || stage.getWindowVisibility() != View.VISIBLE
                || !stage.isShown()) {
            return false;
        }
        if (background == null
                || foreground == null
                || background.getVisibility() != View.VISIBLE
                || foreground.getVisibility() != View.VISIBLE
                || !background.isShown()
                || !foreground.isShown()) {
            return false;
        }
        final int bgW = background.getWidth();
        final int bgH = background.getHeight();
        if (background.getChildCount() == 0 || bgW <= 0 || bgH <= 0) {
            return false;
        }
        if (!stage.isHardwareAccelerated() || !background.isHardwareAccelerated()) {
            return false;
        }
        if (!stage.isMotionEnabledForHardwarePlane()) {
            return false;
        }
        if (MotionSettings.isAnimatorGloballyDisabled()) {
            return false;
        }
        if (background.mFramePipeline.mTelemetry.currentThermalTier() == ThermalGovernor.Tier.SEVERE
                || stage.isForegroundThermallySevere()) {
            return false;
        }
        if (background.getScrollX() != 0
                || background.getScrollY() != 0
                || !background.getClipChildren()
                || background.isVerticalFadingEdgeEnabled()
                || background.isHorizontalFadingEdgeEnabled()
                || (!background.isScrollbarFadingEnabled()
                        && (background.isVerticalScrollBarEnabled()
                                || background.isHorizontalScrollBarEnabled()))
                || background.sceneLayout().getPinnedHeading() != null
                || background.sceneLayout().hasVisibleSectionDecorations()) {
            return false;
        }
        if (!HardwareSceneMatcher.resolveVisibleClipRect(background, bgW, bgH, outVisibleClip)) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && Api23ViewProperties.hasForegroundDrawable(background)) {
            return false;
        }
        if (background.getElevation() != 0f) {
            return false;
        }
        if (!hasIdentityVisualState(background, true) || !hasIdentityVisualState(stage, true)) {
            return false;
        }
        ViewParent parent = stage.getParent();
        while (parent instanceof View) {
            final View ancestor = (View) parent;
            final ViewParent nextParent = ancestor.getParent();
            // DecorView (the root View under ViewRootImpl) sets clipToOutline=true by default on
            // API 34+ for system window bounds; only non-root View ancestors clip sub-surfaces.
            final boolean isWindowRoot = !(nextParent instanceof View);
            if (!hasIdentityVisualState(ancestor, !isWindowRoot)) {
                return false;
            }
            parent = nextParent;
        }
        return areBackgroundDescendantsEligible(background, contentGen);
    }

    static boolean resolveOpaqueBackdropColor(final View background, final int[] outColor) {
        View current = background;
        while (current != null) {
            final Drawable drawable = current.getBackground();
            if (drawable != null) {
                if (!(drawable instanceof ColorDrawable)) {
                    return false;
                }
                final ColorDrawable colorDrawable = (ColorDrawable) drawable;
                final int color = colorDrawable.getColor();
                if (Color.alpha(color) != 255
                        || colorDrawable.getAlpha() != 255
                        || colorDrawable.getColorFilter() != null) {
                    return false;
                }
                outColor[0] = color;
                return true;
            }
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static boolean hasIdentityVisualState(
            final View view, final boolean checkClipToOutline) {
        if (view.getAlpha() != 1f
                || view.getTranslationX() != 0f
                || view.getTranslationY() != 0f
                || view.getTranslationZ() != 0f
                || view.getScaleX() != 1f
                || view.getScaleY() != 1f
                || view.getRotation() != 0f
                || view.getRotationX() != 0f
                || view.getRotationY() != 0f
                || (checkClipToOutline && view.getClipToOutline())
                || view.getClipBounds() != null
                || view.getAnimation() != null
                || BlurEffects.hasAppliedEffect(view)
                || view.getLayerType() != View.LAYER_TYPE_NONE) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && !Api29ViewProperties.hasIdentityVisualState(view)) {
            return false;
        }
        return true;
    }

    private boolean areBackgroundDescendantsEligible(
            final AbstractAdapterView<?, ?> background, final long contentGen) {
        final int count = background.getChildCount();
        final int bindingGen = background.sceneLayout().bindingGeneration();
        final View[] cached = mDescendantCacheChildren;
        final int[] cachedSubtreeCounts = mDescendantCacheSubtreeChildCounts;
        boolean cacheHit =
                mDescendantCacheValid
                        && mDescendantCacheEligible
                        && mDescendantCacheBackground == background
                        && mDescendantCacheContentGen == contentGen
                        && mDescendantCacheBindingGen == bindingGen
                        && mDescendantCacheChildCount == count
                        && cached != null
                        && cached.length >= count
                        && cachedSubtreeCounts != null
                        && cachedSubtreeCounts.length >= count;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child == null) {
                if (cacheHit && cached != null && cached[i] != null) {
                    cacheHit = false;
                }
                continue;
            }
            if (child.getVisibility() == View.VISIBLE) {
                if (child.getElevation() != 0f || !hasIdentityVisualState(child, true)) {
                    return false;
                }
            }
            if (!isDirectViewEligible(child)) {
                return false;
            }
            if (cacheHit && cached != null && cachedSubtreeCounts != null) {
                final int subCount =
                        child instanceof ViewGroup ? ((ViewGroup) child).getChildCount() : 0;
                if (cached[i] != child || cachedSubtreeCounts[i] != subCount) {
                    cacheHit = false;
                }
            }
        }
        if (cacheHit) {
            return true;
        }
        mDescendantWalkCount++;
        if (mDescendantCacheChildren == null || mDescendantCacheChildren.length < count) {
            mDescendantCacheChildren = new View[count];
            mDescendantCacheSubtreeChildCounts = new int[count];
        } else if (mDescendantCacheChildCount > count) {
            Arrays.fill(mDescendantCacheChildren, count, mDescendantCacheChildCount, null);
        }
        boolean eligible = true;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            mDescendantCacheChildren[i] = child;
            if (child instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) child;
                mDescendantCacheSubtreeChildCounts[i] = group.getChildCount();
                if (eligible && !areNestedDescendantsEligible(group)) {
                    eligible = false;
                }
            } else {
                mDescendantCacheSubtreeChildCounts[i] = 0;
            }
        }
        mDescendantCacheBackground = background;
        mDescendantCacheContentGen = contentGen;
        mDescendantCacheBindingGen = bindingGen;
        mDescendantCacheChildCount = count;
        mDescendantCacheEligible = eligible;
        mDescendantCacheValid = true;
        return eligible;
    }

    private static boolean isDirectViewEligible(final View view) {
        return !(view instanceof SurfaceView
                || view instanceof TextureView
                || view instanceof WebView
                || view instanceof CarouselWindow
                || view instanceof EditText
                || view instanceof ProgressBar
                || view.getLayerType() == View.LAYER_TYPE_SOFTWARE
                || view.getAnimation() != null
                || view.getElevation() != 0f
                || view.getTranslationZ() != 0f
                || BlurEffects.hasAppliedEffect(view)
                || view.hasTransientState());
    }

    private static boolean areNestedDescendantsEligible(final ViewGroup group) {
        final int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = group.getChildAt(i);
            if (child != null && !isDescendantSubtreeEligible(child)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isDescendantSubtreeEligible(final View view) {
        if (!isDirectViewEligible(view)) {
            return false;
        }
        if (view instanceof ViewGroup) {
            return areNestedDescendantsEligible((ViewGroup) view);
        }
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static final class Api23ViewProperties {
        static boolean hasForegroundDrawable(final View view) {
            return view.getForeground() != null;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29ViewProperties {
        static boolean hasIdentityVisualState(final View view) {
            return view.getTransitionAlpha() == 1f && view.getAnimationMatrix() == null;
        }
    }
}
