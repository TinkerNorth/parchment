// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import java.util.ArrayList;

/**
 * Handles Z-sorted hit-test ordering, motion-culled child filtering, transformed touch/hover/motion
 * dispatch, and outline-aware motion dim/specular overlay rendering on behalf of {@link
 * CollectionMotionAndDrawHost}.
 */
final class CollectionMotionHitTestRouter {
    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final float[] EMPTY_FLOAT_ARRAY = new float[0];

    private final AbstractAdapterView<?, ?> mHost;
    private final CollectionMotionAndDrawHost mMotionHost;
    Matrix mMotionInverseMatrixScratch;
    private final float[] mMotionPointScratch = new float[4];
    Matrix mMotionSpecularMatrix;
    Rect mMotionOutlineRect;
    Rect mMotionClipRectScratch;
    Rect mMotionCanvasClipScratch;
    RectF mMotionLayerBoundsScratch;

    private Paint mMotionOverlayPaint;
    private PorterDuffXfermode mMotionSrcAtopMode;
    private LinearGradient mMotionSpecularShader;
    private Outline mMotionOutlineScratch;

    private int[] mHitTestOrderBuffer = EMPTY_INT_ARRAY;
    private float[] mHitTestZBuffer = EMPTY_FLOAT_ARRAY;
    private int mHitTestOrderDepth;
    private View mMotionTouchTarget;
    private boolean mMotionTouchActive;
    private boolean mSuperTouchActive;
    private View mMotionHoverTarget;
    private boolean mSuperHoverActive;

    CollectionMotionHitTestRouter(
            final AbstractAdapterView<?, ?> host, final CollectionMotionAndDrawHost motionHost) {
        mHost = host;
        mMotionHost = motionHost;
    }

    void onDetachedFromWindow() {
        mMotionTouchTarget = null;
        mMotionTouchActive = false;
        mSuperTouchActive = false;
        mMotionHoverTarget = null;
        mSuperHoverActive = false;
    }

    void onChildRemoved(final View view) {
        if (mMotionTouchTarget == view) mMotionTouchTarget = null;
        if (mMotionHoverTarget == view) mMotionHoverTarget = null;
    }

    int[] acquireHitTestOrder(final int childCount) {
        final int actualCount = Math.min(childCount, mHost.getChildCount());
        if (actualCount <= 0) {
            return EMPTY_INT_ARRAY;
        }
        final int[] order;
        final float[] zValues;
        if (mHitTestOrderDepth == 0) {
            if (mHitTestOrderBuffer.length < actualCount) {
                final int capacity = Math.max(actualCount, 8);
                mHitTestOrderBuffer = new int[capacity];
                mHitTestZBuffer = new float[capacity];
            }
            order = mHitTestOrderBuffer;
            zValues = mHitTestZBuffer;
        } else {
            order = new int[actualCount];
            zValues = new float[actualCount];
        }
        mHitTestOrderDepth++;
        final boolean customOrder = mHost.isChildrenDrawingOrderEnabledInternal();
        boolean hasNonZeroZ = false;
        for (int i = 0; i < actualCount; i++) {
            int index = customOrder ? mHost.getChildDrawingOrder(actualCount, i) : i;
            if (index < 0 || index >= actualCount) {
                index = i;
            }
            order[i] = index;
            final View child = mHost.getChildAt(index);
            final float z = child != null ? child.getZ() : 0f;
            final float safeZ = Float.isFinite(z) ? z : 0f;
            zValues[i] = safeZ;
            if (safeZ != 0f) {
                hasNonZeroZ = true;
            }
        }
        if (hasNonZeroZ && actualCount > 1) {
            for (int i = 1; i < actualCount; i++) {
                final int keyIndex = order[i];
                final float keyZ = zValues[i];
                int j = i - 1;
                while (j >= 0 && zValues[j] > keyZ) {
                    order[j + 1] = order[j];
                    zValues[j + 1] = zValues[j];
                    j--;
                }
                order[j + 1] = keyIndex;
                zValues[j + 1] = keyZ;
            }
        }
        return order;
    }

    void releaseHitTestOrder(@NonNull final int[] order) {
        if (order != EMPTY_INT_ARRAY && mHitTestOrderDepth > 0) {
            mHitTestOrderDepth--;
        }
    }

    @Nullable
    View childAtOrderedIndex(final int childCount, final int childIndex) {
        if (childIndex < 0 || childIndex >= childCount) {
            return null;
        }
        if (mMotionHost.mSpatialHost.isMotionCulledChildIndex(childCount, childIndex)) {
            return null;
        }
        return mHost.getChildAt(childIndex);
    }

    View childInDrawingOrder(final int childCount, final int drawingPosition) {
        final int actualCount = Math.min(childCount, mHost.getChildCount());
        if (drawingPosition < 0 || drawingPosition >= actualCount) {
            return mHost.getChildAt(drawingPosition);
        }
        final int[] order = acquireHitTestOrder(actualCount);
        try {
            return childAtOrderedIndex(actualCount, order[drawingPosition]);
        } finally {
            releaseHitTestOrder(order);
        }
    }

    boolean isMotionCulledChild(@Nullable final View child) {
        if (!mMotionHost.mSpatialHost.mHasMotionCulling || child == null) {
            return false;
        }
        final int count = mHost.getChildCount();
        final int index = mHost.indexOfChild(child);
        return index >= 0 && mMotionHost.mSpatialHost.isMotionCulledChildIndex(count, index);
    }

    void removeMotionCulledViews(final ArrayList<View> views, final int start) {
        if (!mMotionHost.mSpatialHost.mHasMotionCulling || views == null) {
            return;
        }
        for (int index = views.size() - 1; index >= start; index--) {
            View current = views.get(index);
            boolean culled = false;
            if (current != null && current != mHost) {
                while (current != null) {
                    final ViewParent parent = current.getParent();
                    if (parent == mHost) {
                        culled = isMotionCulledChild(current);
                        break;
                    }
                    current = parent instanceof View ? (View) parent : null;
                }
            }
            if (culled) {
                views.remove(index);
            }
        }
    }

    private Matrix inverseMatrixScratch() {
        if (mMotionInverseMatrixScratch == null) {
            mMotionInverseMatrixScratch = new Matrix();
        }
        return mMotionInverseMatrixScratch;
    }

    private Rect clipRectScratch() {
        if (mMotionClipRectScratch == null) {
            mMotionClipRectScratch = new Rect();
        }
        return mMotionClipRectScratch;
    }

    @Nullable
    private View hitCandidateAt(
            final int effectiveCount, final int childIndex, final float x, final float y) {
        final View child = childAtOrderedIndex(effectiveCount, childIndex);
        if (child == null
                || (child.getVisibility() != View.VISIBLE && child.getAnimation() == null)
                || !ViewHitTest.isPointInTransformedChild(
                        mHost, child, x, y, inverseMatrixScratch(), mMotionPointScratch)) {
            return null;
        }
        return child;
    }

    @Nullable
    View findDragTarget(final float x, final float y) {
        final View row =
                ViewHitTest.findTopTransformedChild(
                        mHost, x, y, null, false, inverseMatrixScratch(), mMotionPointScratch);
        return row == null ? null : dragTarget(row, mMotionPointScratch[0], mMotionPointScratch[1]);
    }

    private View dragTarget(final View view, final float x, final float y) {
        if (!(view instanceof ViewGroup)) return view;
        final ViewGroup group = (ViewGroup) view;
        final Matrix inverse = inverseMatrixScratch();
        View hit = null;
        for (int index = group.getChildCount() - 1; index >= 0; index--) {
            final View child = group.getChildAt(index);
            if (child == null
                    || child.getVisibility() != View.VISIBLE
                    || !ViewHitTest.isPointInTransformedChild(
                            group, child, x, y, inverse, mMotionPointScratch)) {
                continue;
            }
            if (hit != null && canReceiveDown(hit, group)) return hit;
            hit = dragTarget(child, mMotionPointScratch[0], mMotionPointScratch[1]);
        }
        return hit == null ? view : hit;
    }

    private static boolean canReceiveDown(final View hit, final ViewGroup group) {
        for (View view = hit; view != group; ) {
            if (view.isClickable()
                    || view.isLongClickable()
                    || view.canScrollVertically(1)
                    || view.canScrollVertically(-1)
                    || view.canScrollHorizontally(1)
                    || view.canScrollHorizontally(-1)) {
                return true;
            }
            final ViewParent parent = view.getParent();
            if (!(parent instanceof View)) return false;
            view = (View) parent;
        }
        return false;
    }

    boolean canScrollAlongDrag(
            final View target, final float downX, final float downY, final float x, final float y) {
        mMotionPointScratch[0] = downX;
        mMotionPointScratch[1] = downY;
        mMotionPointScratch[2] = x;
        mMotionPointScratch[3] = y;
        return dragPath(target) == DragPath.SCROLLABLE;
    }

    private enum DragPath {
        INVALID,
        AT_EDGE,
        SCROLLABLE
    }

    private DragPath dragPath(final View view) {
        if (view == mHost) return DragPath.AT_EDGE;
        final ViewParent parent = view.getParent();
        if (!(parent instanceof View) || view.getVisibility() != View.VISIBLE) {
            return DragPath.INVALID;
        }
        final DragPath ancestor = dragPath((View) parent);
        if (ancestor != DragPath.AT_EDGE) return ancestor;
        // Android keeps the DOWN recipient when an animation moves its bounds before slop.
        if (!ViewHitTest.mapPointsToChild(
                (View) parent, view, inverseMatrixScratch(), mMotionPointScratch, 2)) {
            return DragPath.INVALID;
        }
        if (!view.isEnabled()) return DragPath.AT_EDGE;
        // Text that overflows a short Button reports a scroll range but cannot consume a drag.
        if (view instanceof TextView && ((TextView) view).getMovementMethod() == null) {
            return DragPath.AT_EDGE;
        }
        final float dx = mMotionPointScratch[2] - mMotionPointScratch[0];
        final float dy = mMotionPointScratch[3] - mMotionPointScratch[1];
        final boolean vertical = Math.abs(dy) > Math.abs(dx);
        final float delta = vertical ? dy : dx;
        if (delta == 0f || !Float.isFinite(delta)) return DragPath.INVALID;
        final int direction = delta > 0f ? -1 : 1;
        final boolean scrollable =
                vertical
                        ? view.canScrollVertically(direction)
                        : view.canScrollHorizontally(direction);
        return scrollable ? DragPath.SCROLLABLE : DragPath.AT_EDGE;
    }

    private void cancelSuperMotion(final MotionEvent event, final boolean hover) {
        final MotionEvent copy = MotionEvent.obtain(event);
        try {
            copy.setAction(hover ? MotionEvent.ACTION_HOVER_EXIT : MotionEvent.ACTION_CANCEL);
            if (hover) mHost.superDispatchHoverEvent(copy);
            else mHost.superDispatchTouchEvent(copy);
        } finally {
            copy.recycle();
        }
    }

    boolean dispatchTouchWithCulling(final MotionEvent event, final int action) {
        final boolean hasMotionCulling = mMotionHost.mSpatialHost.mHasMotionCulling;
        if (action == MotionEvent.ACTION_DOWN) {
            if (hasMotionCulling) {
                if (mSuperTouchActive) {
                    mSuperTouchActive = false;
                    cancelSuperMotion(event, false);
                }
                mMotionTouchActive = true;
                return dispatchMotionCulledTouchEvent(event);
            }
            if (mMotionTouchTarget != null) {
                final View previous = mMotionTouchTarget;
                mMotionTouchTarget = null;
                dispatchTransformedMotionToChild(
                        event, previous, true, false, MotionEvent.ACTION_CANCEL);
            }
            mMotionTouchActive = false;
            mSuperTouchActive = true;
            return mHost.superDispatchTouchEvent(event);
        }
        if (mMotionTouchActive) {
            return dispatchMotionCulledTouchEvent(event);
        }
        if (mSuperTouchActive) {
            final boolean handled = mHost.superDispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mSuperTouchActive = false;
            }
            return handled;
        }
        if (hasMotionCulling) {
            return dispatchMotionCulledTouchEvent(event);
        }
        return mHost.superDispatchTouchEvent(event);
    }

    boolean dispatchHoverEvent(final MotionEvent event) {
        if (mHost.mPassive) {
            return false;
        }
        final int action = event.getAction();
        if (!mMotionHost.mSpatialHost.mHasMotionCulling && mMotionHoverTarget == null) {
            mSuperHoverActive =
                    action == MotionEvent.ACTION_HOVER_ENTER
                            || action == MotionEvent.ACTION_HOVER_MOVE;
            return mHost.superDispatchHoverEvent(event);
        }
        if (mSuperHoverActive) {
            mSuperHoverActive = false;
            cancelSuperMotion(event, true);
        }
        final View previousTarget = mMotionHoverTarget;
        View nextTarget = null;
        boolean handled = false;
        if (action != MotionEvent.ACTION_HOVER_EXIT) {
            final int childCount = mHost.getChildCount();
            if (childCount > 0) {
                final float x = event.getX();
                final float y = event.getY();
                final int[] order = acquireHitTestOrder(childCount);
                try {
                    final int effectiveCount = Math.min(childCount, order.length);
                    for (int i = effectiveCount - 1; i >= 0; i--) {
                        final View child = hitCandidateAt(effectiveCount, order[i], x, y);
                        if (child == null) continue;
                        if (child == previousTarget) {
                            nextTarget = child;
                            handled =
                                    action == MotionEvent.ACTION_HOVER_MOVE
                                            && dispatchTransformedMotionToChild(
                                                    event,
                                                    child,
                                                    false,
                                                    true,
                                                    MotionEvent.ACTION_HOVER_MOVE);
                            break;
                        }
                        boolean entered =
                                dispatchTransformedMotionToChild(
                                        event, child, false, true, MotionEvent.ACTION_HOVER_ENTER);
                        if (action == MotionEvent.ACTION_HOVER_MOVE
                                && child.getParent() == mHost
                                && !isMotionCulledChild(child)) {
                            entered |=
                                    dispatchTransformedMotionToChild(
                                            event,
                                            child,
                                            false,
                                            true,
                                            MotionEvent.ACTION_HOVER_MOVE);
                        }
                        if (entered) {
                            nextTarget = child;
                            handled = true;
                            break;
                        }
                    }
                } finally {
                    releaseHitTestOrder(order);
                }
            }
        }
        if (previousTarget != null && previousTarget != nextTarget) {
            if (previousTarget.getParent() == mHost && !isMotionCulledChild(previousTarget)) {
                dispatchTransformedMotionToChild(
                        event, previousTarget, false, true, MotionEvent.ACTION_HOVER_EXIT);
            }
        }
        mMotionHoverTarget = nextTarget;
        return handled || mHost.onHoverEvent(event);
    }

    boolean dispatchGenericPointerEvent(final MotionEvent event) {
        if (mHost.mPassive) {
            return false;
        }
        if (!mMotionHost.mSpatialHost.mHasMotionCulling) {
            return mHost.superDispatchGenericPointerEvent(event);
        }
        final int childCount = mHost.getChildCount();
        if (childCount > 0) {
            final float x = event.getX();
            final float y = event.getY();
            final int[] order = acquireHitTestOrder(childCount);
            try {
                final int effectiveCount = Math.min(childCount, order.length);
                for (int i = effectiveCount - 1; i >= 0; i--) {
                    final View child = hitCandidateAt(effectiveCount, order[i], x, y);
                    if (child == null) continue;
                    if (dispatchTransformedMotionToChild(
                            event, child, false, false, event.getAction())) {
                        return true;
                    }
                }
            } finally {
                releaseHitTestOrder(order);
            }
        }
        return false;
    }

    boolean dispatchGenericFocusedEvent(final MotionEvent event) {
        if (mHost.mPassive) {
            return false;
        }
        if (mMotionHost.mSpatialHost.mHasMotionCulling) {
            final View focusedChild = mHost.getFocusedChild();
            if (focusedChild != null && isMotionCulledChild(focusedChild)) {
                return false;
            }
        }
        return mHost.superDispatchGenericFocusedEvent(event);
    }

    private boolean dispatchTransformedMotionToChild(
            @NonNull final MotionEvent event,
            @NonNull final View child,
            final boolean isTouch,
            final boolean isHover,
            final int overrideAction) {
        final int originalAction = event.getAction();
        final boolean changeAction = overrideAction != originalAction;
        if (isTouch && overrideAction == MotionEvent.ACTION_CANCEL) {
            final MotionEvent cancelEvent = MotionEvent.obtain(event);
            try {
                cancelEvent.setAction(MotionEvent.ACTION_CANCEL);
                return child.dispatchTouchEvent(cancelEvent);
            } finally {
                cancelEvent.recycle();
            }
        }
        final float offsetX = mHost.getScrollX() - child.getLeft();
        final float offsetY = mHost.getScrollY() - child.getTop();
        final Matrix matrix = child.getMatrix();
        final boolean hasMatrix = matrix != null && !matrix.isIdentity();
        final boolean needsPointerSource =
                isHover && (event.getSource() & InputDevice.SOURCE_CLASS_POINTER) == 0;
        if (!hasMatrix && !changeAction && !needsPointerSource) {
            event.offsetLocation(offsetX, offsetY);
            try {
                return isTouch
                        ? child.dispatchTouchEvent(event)
                        : child.dispatchGenericMotionEvent(event);
            } finally {
                event.offsetLocation(-offsetX, -offsetY);
            }
        }
        final MotionEvent transformed = MotionEvent.obtain(event);
        try {
            if (changeAction) {
                transformed.setAction(overrideAction);
            }
            if (needsPointerSource) {
                transformed.setSource(transformed.getSource() | InputDevice.SOURCE_CLASS_POINTER);
            }
            transformed.offsetLocation(offsetX, offsetY);
            if (hasMatrix) {
                final Matrix inverse = inverseMatrixScratch();
                if (!matrix.invert(inverse)) {
                    return false;
                }
                transformed.transform(inverse);
            }
            return isTouch
                    ? child.dispatchTouchEvent(transformed)
                    : child.dispatchGenericMotionEvent(transformed);
        } finally {
            transformed.recycle();
        }
    }

    private boolean dispatchMotionCulledTouchEvent(@NonNull final MotionEvent ev) {
        final int action = ev.getAction();
        final int actionMasked = action & MotionEvent.ACTION_MASK;
        if (actionMasked == MotionEvent.ACTION_DOWN && mMotionTouchTarget != null) {
            final View previous = mMotionTouchTarget;
            mMotionTouchTarget = null;
            dispatchTransformedMotionToChild(ev, previous, true, false, MotionEvent.ACTION_CANCEL);
        }
        final boolean intercepted;
        if (actionMasked == MotionEvent.ACTION_DOWN || mMotionTouchTarget != null) {
            if (!mHost.mTouchCoordinator.isDisallowInterceptActive()) {
                intercepted = mHost.onInterceptTouchEvent(ev);
                ev.setAction(action);
            } else {
                intercepted = false;
            }
        } else {
            intercepted = true;
        }
        final boolean canceled = actionMasked == MotionEvent.ACTION_CANCEL;
        boolean alreadyDispatched = false;
        if (!canceled
                && !intercepted
                && mMotionTouchTarget == null
                && (actionMasked == MotionEvent.ACTION_DOWN
                        || actionMasked == MotionEvent.ACTION_HOVER_MOVE)) {
            final int childCount = mHost.getChildCount();
            if (childCount > 0) {
                final float x = ev.getX(0);
                final float y = ev.getY(0);
                final int[] order = acquireHitTestOrder(childCount);
                try {
                    final int effectiveCount = Math.min(childCount, order.length);
                    for (int i = effectiveCount - 1; i >= 0; i--) {
                        final View child = hitCandidateAt(effectiveCount, order[i], x, y);
                        if (child == null) continue;
                        if (dispatchTransformedMotionToChild(ev, child, true, false, action)) {
                            mMotionTouchTarget = child;
                            alreadyDispatched = true;
                            break;
                        }
                    }
                } finally {
                    releaseHitTestOrder(order);
                }
            }
        }
        final boolean handled;
        if (mMotionTouchTarget == null) {
            final int savedAction = ev.getAction();
            if (canceled && savedAction != MotionEvent.ACTION_CANCEL) {
                ev.setAction(MotionEvent.ACTION_CANCEL);
            }
            try {
                handled = mHost.onTouchEvent(ev);
            } finally {
                if (canceled && savedAction != MotionEvent.ACTION_CANCEL) {
                    ev.setAction(savedAction);
                }
            }
        } else if (alreadyDispatched) {
            handled = true;
        } else {
            final boolean cancelChild = canceled || intercepted;
            final View target = mMotionTouchTarget;
            if (cancelChild) {
                mMotionTouchTarget = null;
            }
            handled =
                    dispatchTransformedMotionToChild(
                            ev,
                            target,
                            true,
                            false,
                            cancelChild ? MotionEvent.ACTION_CANCEL : action);
        }
        if (canceled
                || actionMasked == MotionEvent.ACTION_UP
                || actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            mMotionTouchTarget = null;
            mMotionTouchActive = false;
        }
        return handled;
    }

    void ensureOverlayPaint() {
        if (mMotionOverlayPaint == null) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.FILL);
            mMotionOverlayPaint = paint;
        }
    }

    boolean drawChildWithMotionOverlay(
            final Canvas canvas,
            final View child,
            final long drawingTime,
            final float dimAlpha,
            final float specularIntensity) {
        if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f) {
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        float drawLeft = 0f;
        float drawTop = 0f;
        float drawRight = width;
        float drawBottom = height;
        float cornerRadius = 0f;
        boolean directSrcOverEligible = false;
        if (child instanceof CarouselWindow) {
            final float cwRadius = ((CarouselWindow) child).mCornerRadiusPx;
            if (cwRadius > 0f) {
                cornerRadius = CarouselWindow.effectiveRadius(width, height, cwRadius);
            }
            directSrcOverEligible = true;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            final ViewOutlineProvider provider = child.getOutlineProvider();
            if (provider != null) {
                if (mMotionOutlineScratch == null) {
                    mMotionOutlineScratch = new Outline();
                }
                if (mMotionOutlineRect == null) {
                    mMotionOutlineRect = new Rect();
                }
                final Rect outlineRect = mMotionOutlineRect;
                mMotionOutlineScratch.setEmpty();
                provider.getOutline(child, mMotionOutlineScratch);
                final float outlineRadius = Api24Outline.getRadius(mMotionOutlineScratch);
                final boolean hasRect = Api24Outline.getRect(mMotionOutlineScratch, outlineRect);
                if (hasRect && !outlineRect.isEmpty()) {
                    final boolean matchesFullBounds =
                            outlineRect.left == 0
                                    && outlineRect.top == 0
                                    && outlineRect.right == width
                                    && outlineRect.bottom == height;
                    if (child.getClipToOutline()) {
                        drawLeft = outlineRect.left;
                        drawTop = outlineRect.top;
                        drawRight = outlineRect.right;
                        drawBottom = outlineRect.bottom;
                        cornerRadius = Math.max(0f, outlineRadius);
                        directSrcOverEligible = true;
                    } else if (outlineRadius > 0f && matchesFullBounds) {
                        drawLeft = outlineRect.left;
                        drawTop = outlineRect.top;
                        drawRight = outlineRect.right;
                        drawBottom = outlineRect.bottom;
                        cornerRadius = Math.max(0f, outlineRadius);
                    }
                }
            }
        }
        if (directSrcOverEligible) {
            final boolean more = mHost.superDrawChild(canvas, child, drawingTime);
            drawMotionOverlay(
                    canvas,
                    child,
                    dimAlpha,
                    specularIntensity,
                    drawLeft,
                    drawTop,
                    drawRight,
                    drawBottom,
                    cornerRadius,
                    false);
            return more;
        }
        if (mMotionLayerBoundsScratch == null) {
            mMotionLayerBoundsScratch = new RectF();
        }
        final RectF layerBounds = mMotionLayerBoundsScratch;
        if (!computeMotionLayerBounds(canvas, child, layerBounds)) {
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        final int layerSave = canvas.saveLayer(layerBounds, null);
        try {
            final boolean more = mHost.superDrawChild(canvas, child, drawingTime);
            drawMotionOverlay(
                    canvas,
                    child,
                    dimAlpha,
                    specularIntensity,
                    drawLeft,
                    drawTop,
                    drawRight,
                    drawBottom,
                    cornerRadius,
                    true);
            return more;
        } finally {
            canvas.restoreToCount(layerSave);
        }
    }

    private boolean computeMotionLayerBounds(
            @NonNull final Canvas canvas, @NonNull final View child, @NonNull final RectF out) {
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        final Rect clipRect = clipRectScratch();
        if (resolveChildClipBounds(child, clipRect)) {
            out.set(clipRect);
        } else {
            out.set(0f, 0f, width, height);
        }
        if (out.isEmpty()) {
            return false;
        }
        final Matrix matrix = child.getMatrix();
        if (matrix != null && !matrix.isIdentity()) {
            matrix.mapRect(out);
        }
        out.offset(child.getLeft(), child.getTop());
        if (!Float.isFinite(out.left)
                || !Float.isFinite(out.top)
                || !Float.isFinite(out.right)
                || !Float.isFinite(out.bottom)
                || out.isEmpty()) {
            return false;
        }
        out.inset(-2f, -2f);
        if (mMotionCanvasClipScratch == null) {
            mMotionCanvasClipScratch = new Rect();
        }
        final Rect canvasClip = mMotionCanvasClipScratch;
        if (canvas.getClipBounds(canvasClip)) {
            if (!out.intersect(
                    canvasClip.left, canvasClip.top, canvasClip.right, canvasClip.bottom)) {
                return false;
            }
        }
        return !out.isEmpty();
    }

    private void drawMotionOverlay(
            final Canvas canvas,
            final View child,
            final float dimAlpha,
            final float specularIntensity,
            final float drawLeft,
            final float drawTop,
            final float drawRight,
            final float drawBottom,
            final float cornerRadius,
            final boolean useSrcAtop) {
        if (dimAlpha <= 0f && specularIntensity <= 0f) {
            return;
        }
        final Paint paint = mMotionOverlayPaint;
        if (paint == null || child.getVisibility() != View.VISIBLE) {
            return;
        }
        final float childAlpha = child.getAlpha();
        if (childAlpha <= 0f) {
            return;
        }
        if (useSrcAtop && mMotionSrcAtopMode == null) {
            mMotionSrcAtopMode = new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP);
        }
        final float alphaScale = useSrcAtop ? 1f : childAlpha;

        final int save = canvas.save();
        try {
            canvas.translate(child.getLeft(), child.getTop());
            final Matrix matrix = child.getMatrix();
            if (matrix != null && !matrix.isIdentity()) {
                canvas.concat(matrix);
            }
            final Rect clipRect = clipRectScratch();
            if (resolveChildClipBounds(child, clipRect)) {
                canvas.clipRect(clipRect);
            }
            paint.setXfermode(useSrcAtop ? mMotionSrcAtopMode : null);
            if (dimAlpha > 0f) {
                final int alphaInt = Math.min(255, Math.round(255f * dimAlpha * alphaScale));
                if (alphaInt > 0) {
                    paint.setShader(null);
                    paint.setColor(alphaInt << 24);
                    drawOverlayShape(
                            canvas, drawLeft, drawTop, drawRight, drawBottom, cornerRadius, paint);
                }
            }
            if (specularIntensity > 0f) {
                final int alphaInt =
                        Math.min(255, Math.round(255f * specularIntensity * alphaScale));
                if (alphaInt > 0) {
                    if (mMotionSpecularShader == null) {
                        mMotionSpecularShader =
                                new LinearGradient(
                                        0f,
                                        0f,
                                        1f,
                                        1f,
                                        new int[] {0xFFFFFFFF, 0x73FFFFFF, 0x00FFFFFF},
                                        new float[] {0f, 0.45f, 1f},
                                        Shader.TileMode.CLAMP);
                    }
                    if (mMotionSpecularMatrix == null) {
                        mMotionSpecularMatrix = new Matrix();
                    }
                    mMotionSpecularMatrix.setScale(
                            Math.max(1f, drawRight - drawLeft), Math.max(1f, drawBottom - drawTop));
                    mMotionSpecularMatrix.postTranslate(drawLeft, drawTop);
                    mMotionSpecularShader.setLocalMatrix(mMotionSpecularMatrix);
                    paint.setShader(mMotionSpecularShader);
                    paint.setColor(0xFFFFFFFF);
                    paint.setAlpha(alphaInt);
                    drawOverlayShape(
                            canvas, drawLeft, drawTop, drawRight, drawBottom, cornerRadius, paint);
                }
            }
        } finally {
            paint.setShader(null);
            paint.setXfermode(null);
            canvas.restoreToCount(save);
        }
    }

    private static void drawOverlayShape(
            final Canvas canvas,
            final float left,
            final float top,
            final float right,
            final float bottom,
            final float cornerRadius,
            final Paint paint) {
        if (cornerRadius > 0f) {
            canvas.drawRoundRect(left, top, right, bottom, cornerRadius, cornerRadius, paint);
        } else {
            canvas.drawRect(left, top, right, bottom, paint);
        }
    }

    private static boolean resolveChildClipBounds(
            @NonNull final View child, @NonNull final Rect outRect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Api23ClipBounds.getClipBounds(child, outRect);
        }
        final Rect clipBounds = child.getClipBounds();
        if (clipBounds == null) {
            return false;
        }
        outRect.set(clipBounds);
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static final class Api23ClipBounds {
        private Api23ClipBounds() {}

        static boolean getClipBounds(@NonNull final View child, @NonNull final Rect outRect) {
            return child.getClipBounds(outRect);
        }
    }

    @RequiresApi(Build.VERSION_CODES.N)
    private static final class Api24Outline {
        private Api24Outline() {}

        static float getRadius(@NonNull final Outline outline) {
            return outline.getRadius();
        }

        static boolean getRect(@NonNull final Outline outline, @NonNull final Rect outRect) {
            return outline.getRect(outRect);
        }
    }
}
