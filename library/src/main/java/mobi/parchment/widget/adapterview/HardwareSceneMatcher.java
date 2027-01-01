// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.View;
import java.util.Arrays;
import java.util.IdentityHashMap;

/**
 * Captures background child geometry and evaluates pure-DPU translation hits and buffer-local crop
 * rectangles (including {@code clipToPadding} padded clip rects) for {@link HardwareParallaxPlane}.
 */
final class HardwareSceneMatcher {
    private int[] mHitMatchedEpoch;
    private int mHitEpoch;

    static boolean resolveVisibleClipRect(
            final AbstractAdapterView<?, ?> background,
            final int bgW,
            final int bgH,
            final Rect outClip) {
        if (bgW <= 0 || bgH <= 0) {
            return false;
        }
        if (!background.getClipToPadding()) {
            outClip.set(0, 0, bgW, bgH);
            return true;
        }
        final int padLeft = background.getPaddingLeft();
        final int padTop = background.getPaddingTop();
        final int padRight = background.getPaddingRight();
        final int padBottom = background.getPaddingBottom();
        if (padLeft < 0 || padTop < 0 || padRight < 0 || padBottom < 0) {
            return false;
        }
        final int clipLeft = padLeft;
        final int clipTop = padTop;
        final int clipRight = bgW - padRight;
        final int clipBottom = bgH - padBottom;
        if (clipLeft >= clipRight || clipTop >= clipBottom) {
            return false;
        }
        outClip.set(clipLeft, clipTop, clipRight, clipBottom);
        return true;
    }

    static boolean computeCaptureBounds(
            final AbstractAdapterView<?, ?> background, final Rect visibleClip, final Rect out) {
        int capLeft = visibleClip.left;
        int capTop = visibleClip.top;
        int capRight = visibleClip.right;
        int capBottom = visibleClip.bottom;
        boolean hasVisibleIntersecting = false;
        final int count = background.getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            final int left = child.getLeft();
            final int top = child.getTop();
            final int right = child.getRight();
            final int bottom = child.getBottom();
            if (left < capLeft) capLeft = left;
            if (top < capTop) capTop = top;
            if (right > capRight) capRight = right;
            if (bottom > capBottom) capBottom = bottom;
            if (right > visibleClip.left
                    && left < visibleClip.right
                    && bottom > visibleClip.top
                    && top < visibleClip.bottom) {
                hasVisibleIntersecting = true;
            }
        }
        out.set(capLeft, capTop, capRight, capBottom);
        return hasVisibleIntersecting;
    }

    static CapturedScene captureScene(
            final AbstractAdapterView<?, ?> background,
            final Rect captureBounds,
            final int backdropColor,
            final long contentGen,
            final boolean isolated,
            final Rect isoClip) {
        final int count = background.getChildCount();
        int visibleCount = 0;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child != null && child.getVisibility() == View.VISIBLE) {
                visibleCount++;
            }
        }
        final View[] children = new View[visibleCount];
        final int[] lefts = new int[visibleCount];
        final int[] tops = new int[visibleCount];
        final int[] widths = new int[visibleCount];
        final int[] heights = new int[visibleCount];
        final int[] adapterPositions = new int[visibleCount];
        final long[] bindGenerations = new long[visibleCount];
        int write = 0;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            children[write] = child;
            lefts[write] = child.getLeft();
            tops[write] = child.getTop();
            widths[write] = child.getWidth();
            heights[write] = child.getHeight();
            adapterPositions[write] =
                    background
                            .mAdapterViewInitializer
                            .getAdapterViewManager()
                            .viewportPosition(child);
            bindGenerations[write] =
                    background
                            .mAdapterViewInitializer
                            .getAdapterViewManager()
                            .bindGenerationForView(child);
            write++;
        }
        return new CapturedScene(
                captureBounds.left,
                captureBounds.top,
                captureBounds.width(),
                captureBounds.height(),
                backdropColor,
                contentGen,
                isolated,
                isolated ? isoClip.left : 0,
                isolated ? isoClip.top : 0,
                isolated ? isoClip.right : 0,
                isolated ? isoClip.bottom : 0,
                children,
                lefts,
                tops,
                widths,
                heights,
                adapterPositions,
                bindGenerations,
                write);
    }

    boolean evaluateSceneHit(
            final CapturedScene scene,
            final AbstractAdapterView<?, ?> background,
            final Rect visibleClip,
            final int backdropColor,
            final boolean isolated,
            final Rect currentIsoClip,
            final HitResult out) {
        if (scene == null || scene.mBackdropColor != backdropColor || scene.mIsolated != isolated) {
            return false;
        }
        final int clipLeft = visibleClip.left;
        final int clipTop = visibleClip.top;
        final int clipRight = visibleClip.right;
        final int clipBottom = visibleClip.bottom;
        if (clipRight <= clipLeft || clipBottom <= clipTop) {
            return false;
        }
        final LayoutManager<?> layout = background.sceneLayout();
        final boolean vertical = layout.isVerticalScroll();
        final float renderOffset = background.mFramePipeline.subpixelOffset();
        final float subpixelX = vertical ? 0f : renderOffset;
        final float subpixelY = vertical ? renderOffset : 0f;

        if (mHitMatchedEpoch == null || mHitMatchedEpoch.length < scene.mChildCount) {
            mHitMatchedEpoch = new int[scene.mChildCount];
        }
        int epoch = ++mHitEpoch;
        if (epoch == 0) {
            Arrays.fill(mHitMatchedEpoch, 0);
            epoch = ++mHitEpoch;
        }

        final int childCount = background.getChildCount();
        boolean hasVisibleIntersecting = false;
        int intDx = 0;
        int intDy = 0;
        int searchHint = 0;
        for (int i = 0; i < childCount; i++) {
            final View child = background.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            final int left = child.getLeft();
            final int top = child.getTop();
            final int right = child.getRight();
            final int bottom = child.getBottom();
            final boolean intersectsInteger =
                    right > clipLeft && left < clipRight && bottom > clipTop && top < clipBottom;
            final boolean intersectsSubpixel =
                    (float) right + subpixelX > (float) clipLeft
                            && (float) left + subpixelX < (float) clipRight
                            && (float) bottom + subpixelY > (float) clipTop
                            && (float) top + subpixelY < (float) clipBottom;
            if (!intersectsInteger && !intersectsSubpixel) {
                continue;
            }
            final int idx = scene.indexOfChild(child, searchHint);
            if (idx < 0) {
                return false;
            }
            searchHint = idx + 1;
            if (child.getWidth() != scene.mWidths[idx]
                    || child.getHeight() != scene.mHeights[idx]
                    || background
                                    .mAdapterViewInitializer
                                    .getAdapterViewManager()
                                    .viewportPosition(child)
                            != scene.mAdapterPositions[idx]
                    || background
                                    .mAdapterViewInitializer
                                    .getAdapterViewManager()
                                    .bindGenerationForView(child)
                            != scene.mBindGenerations[idx]) {
                return false;
            }
            final int childDx = left - scene.mLefts[idx];
            final int childDy = top - scene.mTops[idx];
            if (!hasVisibleIntersecting) {
                intDx = childDx;
                intDy = childDy;
                hasVisibleIntersecting = true;
            } else if (childDx != intDx || childDy != intDy) {
                return false;
            }
            mHitMatchedEpoch[idx] = epoch;
        }
        if (!hasVisibleIntersecting) {
            return false;
        }
        final float dx = (float) intDx + subpixelX;
        final float dy = (float) intDy + subpixelY;
        for (int k = 0; k < scene.mChildCount; k++) {
            if (mHitMatchedEpoch[k] == epoch) {
                continue;
            }
            final float shiftedLeft = (float) scene.mLefts[k] + dx;
            final float shiftedTop = (float) scene.mTops[k] + dy;
            final float shiftedRight = shiftedLeft + (float) scene.mWidths[k];
            final float shiftedBottom = shiftedTop + (float) scene.mHeights[k];
            final boolean wouldBeVisible =
                    shiftedRight > (float) clipLeft
                            && shiftedLeft < (float) clipRight
                            && shiftedBottom > (float) clipTop
                            && shiftedTop < (float) clipBottom;
            if (!wouldBeVisible) {
                continue;
            }
            final View capturedChild = scene.mChildren[k];
            if (capturedChild.getParent() != background
                    || capturedChild.getVisibility() != View.VISIBLE
                    || capturedChild.getWidth() != scene.mWidths[k]
                    || capturedChild.getHeight() != scene.mHeights[k]
                    || capturedChild.getLeft() - scene.mLefts[k] != intDx
                    || capturedChild.getTop() - scene.mTops[k] != intDy
                    || background
                                    .mAdapterViewInitializer
                                    .getAdapterViewManager()
                                    .viewportPosition(capturedChild)
                            != scene.mAdapterPositions[k]
                    || background
                                    .mAdapterViewInitializer
                                    .getAdapterViewManager()
                                    .bindGenerationForView(capturedChild)
                            != scene.mBindGenerations[k]) {
                return false;
            }
        }
        if (isolated) {
            if (currentIsoClip.left != scene.mIsoClipLeft + intDx
                    || currentIsoClip.top != scene.mIsoClipTop + intDy
                    || currentIsoClip.right != scene.mIsoClipRight + intDx
                    || currentIsoClip.bottom != scene.mIsoClipBottom + intDy) {
                return false;
            }
        }
        final float posX = (float) scene.mCapLeft + dx;
        final float posY = (float) scene.mCapTop + dy;
        if (posX > (float) clipLeft
                || posY > (float) clipTop
                || posX + (float) scene.mContentW < (float) clipRight
                || posY + (float) scene.mContentH < (float) clipBottom) {
            return false;
        }
        final int cropLeft =
                clampInt((int) Math.floor((float) clipLeft - posX), 0, scene.mContentW);
        final int cropTop = clampInt((int) Math.floor((float) clipTop - posY), 0, scene.mContentH);
        final int cropRight =
                clampInt((int) Math.ceil((float) clipRight - posX), cropLeft, scene.mContentW);
        final int cropBottom =
                clampInt((int) Math.ceil((float) clipBottom - posY), cropTop, scene.mContentH);
        if (cropRight <= cropLeft || cropBottom <= cropTop) {
            return false;
        }
        out.mPosX = posX == 0f ? 0f : posX;
        out.mPosY = posY == 0f ? 0f : posY;
        out.mCrop.set(cropLeft, cropTop, cropRight, cropBottom);
        return true;
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    static final class CapturedScene {
        private static final int INDEX_MAP_THRESHOLD = 8;

        final int mCapLeft;
        final int mCapTop;
        final int mContentW;
        final int mContentH;
        final int mBackdropColor;
        final long mContentGen;
        final boolean mIsolated;
        final int mIsoClipLeft;
        final int mIsoClipTop;
        final int mIsoClipRight;
        final int mIsoClipBottom;
        final View[] mChildren;
        final int[] mLefts;
        final int[] mTops;
        final int[] mWidths;
        final int[] mHeights;
        final int[] mAdapterPositions;
        final long[] mBindGenerations;
        final int mChildCount;
        final IdentityHashMap<View, Integer> mChildIndexMap;

        CapturedScene(
                final int capLeft,
                final int capTop,
                final int contentW,
                final int contentH,
                final int backdropColor,
                final long contentGen,
                final boolean isolated,
                final int isoClipLeft,
                final int isoClipTop,
                final int isoClipRight,
                final int isoClipBottom,
                final View[] children,
                final int[] lefts,
                final int[] tops,
                final int[] widths,
                final int[] heights,
                final int[] adapterPositions,
                final long[] bindGenerations,
                final int childCount) {
            mCapLeft = capLeft;
            mCapTop = capTop;
            mContentW = contentW;
            mContentH = contentH;
            mBackdropColor = backdropColor;
            mContentGen = contentGen;
            mIsolated = isolated;
            mIsoClipLeft = isoClipLeft;
            mIsoClipTop = isoClipTop;
            mIsoClipRight = isoClipRight;
            mIsoClipBottom = isoClipBottom;
            mChildren = children;
            mLefts = lefts;
            mTops = tops;
            mWidths = widths;
            mHeights = heights;
            mAdapterPositions = adapterPositions;
            mBindGenerations = bindGenerations;
            mChildCount = childCount;
            if (childCount > INDEX_MAP_THRESHOLD) {
                final IdentityHashMap<View, Integer> indexMap = new IdentityHashMap<>(childCount);
                for (int i = 0; i < childCount; i++) {
                    indexMap.put(children[i], i);
                }
                mChildIndexMap = indexMap;
            } else {
                mChildIndexMap = null;
            }
        }

        int indexOfChild(final View child, final int hint) {
            if (hint >= 0 && hint < mChildCount && mChildren[hint] == child) {
                return hint;
            }
            if (mChildIndexMap != null) {
                final Integer mapped = mChildIndexMap.get(child);
                return mapped == null ? -1 : mapped.intValue();
            }
            for (int i = 0; i < mChildCount; i++) {
                if (mChildren[i] == child) {
                    return i;
                }
            }
            return -1;
        }
    }

    static final class HitResult {
        float mPosX;
        float mPosY;
        final Rect mCrop = new Rect();
    }
}
