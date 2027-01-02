// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EdgeEffect;
import java.util.Objects;

final class CollectionEdges {
    private final AbstractAdapterView<?, ?> mHost;
    private final boolean mVertical;
    private final CollectionEdgeEffectFactory mFactory;
    private boolean mLastVertical;
    private EdgeEffect mLeading;
    private EdgeEffect mTrailing;
    private boolean mLeadingPulled;
    private boolean mTrailingPulled;

    CollectionEdges(
            final AbstractAdapterView<?, ?> host,
            final boolean vertical,
            final CollectionEdgeEffectFactory factory) {
        mHost = host;
        mVertical = vertical;
        mLastVertical = vertical;
        mFactory = factory;
    }

    private boolean isVertical() {
        final LayoutManager<?> layout = mHost != null ? mHost.sceneLayout() : null;
        final boolean vertical = layout != null ? layout.isVerticalScroll() : mVertical;
        if (vertical != mLastVertical) {
            mLastVertical = vertical;
            mLeadingPulled = false;
            mTrailingPulled = false;
            if (mLeading != null) {
                mLeading.finish();
                mLeading = null;
            }
            if (mTrailing != null) {
                mTrailing.finish();
                mTrailing = null;
            }
        }
        return vertical;
    }

    private boolean enabled() {
        final int mode = mHost.getOverScrollMode();
        return mode != View.OVER_SCROLL_NEVER
                && mHost.isEnabled()
                && mHost.getChildCount() > 0
                && !mHost.sceneLayout().isCircular()
                && (mode == View.OVER_SCROLL_ALWAYS
                        || mHost.mInputRouter.canScrollInDirection(1)
                        || mHost.mInputRouter.canScrollInDirection(-1));
    }

    void pull(final int remainder, final MotionEvent touch) {
        if (touch == null) {
            pull(remainder, 0f, false);
            return;
        }
        pull(remainder, isVertical() ? touch.getX() : touch.getY(), true);
    }

    void pull(final int remainder, final float crossAxisCoordPx, final boolean hasCrossAxisCoord) {
        if (remainder == 0 || !enabled()) return;
        final boolean vertical = isVertical();
        final boolean leading = remainder < 0;
        final int length = axisLength(vertical);
        if (length <= 0) return;
        final float distance = Math.abs((float) remainder) / length;
        final EdgeEffect edge = effect(leading, vertical);
        edge.onPull(distance, displacement(crossAxisCoordPx, hasCrossAxisCoord, leading, vertical));
        if (leading) mLeadingPulled = true;
        else mTrailingPulled = true;
        mHost.postInvalidateOnAnimation();
    }

    int releaseStretch(final int distance, final MotionEvent touch) {
        if (Build.VERSION.SDK_INT < 31 || distance == 0) return distance;
        final boolean vertical = isVertical();
        final boolean leading = distance > 0;
        final EdgeEffect edge = leading ? mLeading : mTrailing;
        if (edge == null) return distance;
        final float before = edge.getDistance();
        if (before == 0f) return distance;
        final int length = axisLength(vertical);
        if (length <= 0) return distance;
        final float released =
                -edge.onPullDistance(
                        -Math.abs((float) distance) / length,
                        displacement(touch, leading, vertical));
        final int consumed =
                Math.min(Math.abs(distance), Math.max(0, Math.round(released * length)));
        final float after = edge.getDistance();
        if (after == 0f) {
            if (leading) mLeadingPulled = false;
            else mTrailingPulled = false;
            edge.onRelease();
        }
        if (consumed > 0 || Float.compare(before, after) != 0) {
            mHost.postInvalidateOnAnimation();
        }
        return distance - (leading ? consumed : -consumed);
    }

    void absorb(final int remainder, final int velocity) {
        if (remainder == 0 || velocity <= 0 || !enabled()) return;
        effect(remainder < 0, isVertical()).onAbsorb(velocity);
        mHost.postInvalidateOnAnimation();
    }

    private int axisLength(final boolean vertical) {
        final int length = vertical ? mHost.getHeight() : mHost.getWidth();
        if (!mHost.getClipToPadding()) return length;
        return length
                - (vertical
                        ? mHost.getPaddingTop() + mHost.getPaddingBottom()
                        : mHost.getPaddingLeft() + mHost.getPaddingRight());
    }

    private float displacement(
            final MotionEvent touch, final boolean leading, final boolean vertical) {
        if (touch == null) return 0.5f;
        return displacement(vertical ? touch.getX() : touch.getY(), true, leading, vertical);
    }

    private float displacement(
            final float point,
            final boolean hasPoint,
            final boolean leading,
            final boolean vertical) {
        if (!hasPoint || !Float.isFinite(point)) return 0.5f;
        final boolean padded = mHost.getClipToPadding();
        final int start = padded ? (vertical ? mHost.getPaddingLeft() : mHost.getPaddingTop()) : 0;
        final int end =
                padded ? (vertical ? mHost.getPaddingRight() : mHost.getPaddingBottom()) : 0;
        final int size = (vertical ? mHost.getWidth() : mHost.getHeight()) - start - end;
        if (size <= 0) return 0.5f;
        final float fraction = Math.max(0f, Math.min(1f, (point - start) / size));
        return leading == vertical ? fraction : 1f - fraction;
    }

    private EdgeEffect effect(final boolean leading, final boolean vertical) {
        final EdgeEffect existing = leading ? mLeading : mTrailing;
        if (existing != null) return existing;
        final int gravity =
                vertical
                        ? (leading ? Gravity.TOP : Gravity.BOTTOM)
                        : (leading ? Gravity.LEFT : Gravity.RIGHT);
        final EdgeEffect edge =
                mFactory == null
                        ? new EdgeEffect(mHost.getContext())
                        : Objects.requireNonNull(mFactory.createEdgeEffect(mHost, gravity));
        if (leading) mLeading = edge;
        else mTrailing = edge;
        return edge;
    }

    private static boolean isEdgeActive(final EdgeEffect edge) {
        if (edge == null) return false;
        if (!edge.isFinished()) return true;
        return Build.VERSION.SDK_INT >= 31 && edge.getDistance() != 0f;
    }

    void release() {
        isVertical();
        boolean released = false;
        if (mLeading != null && (mLeadingPulled || isEdgeActive(mLeading))) {
            mLeadingPulled = false;
            mLeading.onRelease();
            released = true;
        }
        if (mTrailing != null && (mTrailingPulled || isEdgeActive(mTrailing))) {
            mTrailingPulled = false;
            mTrailing.onRelease();
            released = true;
        }
        if (released) {
            mHost.postInvalidateOnAnimation();
        }
    }

    void finish() {
        mLeadingPulled = false;
        mTrailingPulled = false;
        if (mLeading != null) mLeading.finish();
        if (mTrailing != null) mTrailing.finish();
    }

    boolean isActive() {
        isVertical();
        return (mLeading != null && !mLeading.isFinished())
                || (mTrailing != null && !mTrailing.isFinished());
    }

    void draw(final Canvas canvas) {
        final boolean vertical = isVertical();
        if (mLeading != null && !mLeading.isFinished()) draw(canvas, mLeading, true, vertical);
        if (mTrailing != null && !mTrailing.isFinished()) draw(canvas, mTrailing, false, vertical);
    }

    private void draw(
            final Canvas canvas,
            final EdgeEffect edge,
            final boolean leading,
            final boolean vertical) {
        final boolean padded = mHost.getClipToPadding();
        final int left = padded ? mHost.getPaddingLeft() : 0;
        final int top = padded ? mHost.getPaddingTop() : 0;
        final int right = mHost.getWidth() - (padded ? mHost.getPaddingRight() : 0);
        final int bottom = mHost.getHeight() - (padded ? mHost.getPaddingBottom() : 0);
        if (right <= left || bottom <= top) return;
        final int save = canvas.save();
        if (vertical) {
            canvas.translate(leading ? left : right, leading ? top : bottom);
            if (!leading) canvas.rotate(180);
            edge.setSize(right - left, bottom - top);
        } else {
            canvas.translate(leading ? left : right, leading ? bottom : top);
            canvas.rotate(leading ? -90 : 90);
            edge.setSize(bottom - top, right - left);
        }
        final boolean again = edge.draw(canvas);
        canvas.restoreToCount(save);
        if (again) mHost.postInvalidateOnAnimation();
    }
}
