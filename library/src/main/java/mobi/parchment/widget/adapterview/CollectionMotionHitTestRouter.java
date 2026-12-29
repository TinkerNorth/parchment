// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Matrix;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;

/**
 * Handles Z-sorted hit-test ordering, motion-culled child filtering, transformed touch dispatch,
 * hover dispatch, and generic pointer/focused dispatch on behalf of {@link
 * CollectionMotionAndDrawHost}.
 */
final class CollectionMotionHitTestRouter {
    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final float[] EMPTY_FLOAT_ARRAY = new float[0];

    private final AbstractAdapterView<?, ?> mHost;
    private final CollectionMotionAndDrawHost mMotionHost;
    private final Matrix mMotionInverseMatrixScratch = new Matrix();
    private final float[] mMotionPointScratch = new float[2];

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
        if (mMotionHost.isMotionCulledChildIndex(childCount, childIndex)) {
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
        if (!mMotionHost.hasMotionCulling() || child == null) {
            return false;
        }
        final int count = mHost.getChildCount();
        final int index = mHost.indexOfChild(child);
        return index >= 0 && mMotionHost.isMotionCulledChildIndex(count, index);
    }

    void removeMotionCulledViews(final ArrayList<View> views, final int start) {
        if (!mMotionHost.hasMotionCulling() || views == null) {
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

    boolean dispatchTouchWithCulling(final MotionEvent event, final int action) {
        final boolean hasMotionCulling = mMotionHost.hasMotionCulling();
        if (action == MotionEvent.ACTION_DOWN) {
            if (hasMotionCulling) {
                if (mSuperTouchActive) {
                    mSuperTouchActive = false;
                    final MotionEvent cancelSuper = MotionEvent.obtain(event);
                    try {
                        cancelSuper.setAction(MotionEvent.ACTION_CANCEL);
                        mHost.superDispatchTouchEvent(cancelSuper);
                    } finally {
                        cancelSuper.recycle();
                    }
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
        if (!mMotionHost.hasMotionCulling() && mMotionHoverTarget == null) {
            mSuperHoverActive =
                    action == MotionEvent.ACTION_HOVER_ENTER
                            || action == MotionEvent.ACTION_HOVER_MOVE;
            return mHost.superDispatchHoverEvent(event);
        }
        if (mSuperHoverActive) {
            mSuperHoverActive = false;
            final MotionEvent exitEvent = MotionEvent.obtain(event);
            try {
                exitEvent.setAction(MotionEvent.ACTION_HOVER_EXIT);
                mHost.superDispatchHoverEvent(exitEvent);
            } finally {
                exitEvent.recycle();
            }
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
                        final View child = childAtOrderedIndex(effectiveCount, order[i]);
                        if (child == null
                                || (child.getVisibility() != View.VISIBLE
                                        && child.getAnimation() == null)
                                || !isPointInTransformedChild(child, x, y)) {
                            continue;
                        }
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
        if (!mMotionHost.hasMotionCulling()) {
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
                    final View child = childAtOrderedIndex(effectiveCount, order[i]);
                    if (child == null
                            || (child.getVisibility() != View.VISIBLE
                                    && child.getAnimation() == null)
                            || !isPointInTransformedChild(child, x, y)) {
                        continue;
                    }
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
        if (mMotionHost.hasMotionCulling()) {
            final View focusedChild = mHost.getFocusedChild();
            if (focusedChild != null && isMotionCulledChild(focusedChild)) {
                return false;
            }
        }
        return mHost.superDispatchGenericFocusedEvent(event);
    }

    private boolean isPointInTransformedChild(
            @NonNull final View child, final float x, final float y) {
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        final float localX = x + mHost.getScrollX() - child.getLeft();
        final float localY = y + mHost.getScrollY() - child.getTop();
        final Matrix matrix = child.getMatrix();
        final float mappedX;
        final float mappedY;
        if (matrix == null) {
            mappedX = localX - child.getTranslationX();
            mappedY = localY - child.getTranslationY();
        } else if (matrix.isIdentity()) {
            mappedX = localX;
            mappedY = localY;
        } else {
            if (!matrix.invert(mMotionInverseMatrixScratch)) {
                return false;
            }
            mMotionPointScratch[0] = localX;
            mMotionPointScratch[1] = localY;
            mMotionInverseMatrixScratch.mapPoints(mMotionPointScratch);
            mappedX = mMotionPointScratch[0];
            mappedY = mMotionPointScratch[1];
        }
        return mappedX >= 0f && mappedX < width && mappedY >= 0f && mappedY < height;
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
                if (!matrix.invert(mMotionInverseMatrixScratch)) {
                    return false;
                }
                transformed.transform(mMotionInverseMatrixScratch);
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
            if (!mHost.isDisallowInterceptActive()) {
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
                        final View child = childAtOrderedIndex(effectiveCount, order[i]);
                        if (child == null
                                || (child.getVisibility() != View.VISIBLE
                                        && child.getAnimation() == null)
                                || !isPointInTransformedChild(child, x, y)) {
                            continue;
                        }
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
}
