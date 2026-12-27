// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

final class GenericScrollInput {
    private final AbstractAdapterView<?, ?> mView;
    private final boolean mVertical;
    private final TypedValue mLegacySize = new TypedValue();
    private int mDevice;
    private int mSource;
    private int mAxis;
    private double mFraction;

    GenericScrollInput(final AbstractAdapterView<?, ?> view, final boolean vertical) {
        mView = view;
        mVertical = vertical;
    }

    private boolean isVertical() {
        final LayoutManager<?> layout = mView != null ? mView.sceneLayout() : null;
        return layout != null ? layout.isVerticalScroll() : mVertical;
    }

    boolean scroll(final MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_SCROLL || !mView.isEnabled())
            return false;
        final boolean vertical = isVertical();
        final int axis = axis(event, vertical);
        if (axis < 0) return false;
        final double units = event.getAxisValue(axis);
        if (units == 0 || Double.isNaN(units) || Double.isInfinite(units)) return false;
        final boolean forwardPositive = !vertical && axis != MotionEvent.AXIS_VSCROLL;
        final double signed = forwardPositive ? -units : units;
        if (!mView.canScrollInDirection(signed > 0 ? -1 : 1)) {
            reset();
            return false;
        }
        final float scale = factor(vertical);
        if (scale <= 0) return false;
        if (event.getDeviceId() != mDevice || event.getSource() != mSource || axis != mAxis) {
            reset();
            mDevice = event.getDeviceId();
            mSource = event.getSource();
            mAxis = axis;
        }
        final double distance = signed * scale + mFraction;
        final int pixels =
                (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, distance));
        mFraction = Math.abs(distance) > Integer.MAX_VALUE ? 0 : distance - pixels;
        if (pixels == 0) return true;
        final int applied = mView.scrollForInput(pixels);
        if (applied != pixels) reset();
        return applied != 0;
    }

    void reset() {
        mFraction = 0;
    }

    private int axis(final MotionEvent event, final boolean vertical) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER))
            return MotionEvent.AXIS_SCROLL;
        if (!event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
                && !event.isFromSource(InputDevice.SOURCE_TOUCHPAD)) return -1;
        if (vertical) return MotionEvent.AXIS_VSCROLL;
        if ((event.getMetaState() & KeyEvent.META_SHIFT_ON) != 0) return MotionEvent.AXIS_VSCROLL;
        return MotionEvent.AXIS_HSCROLL;
    }

    private float factor(final boolean vertical) {
        final Context context = mView.getContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            final ViewConfiguration config = ViewConfiguration.get(context);
            return vertical
                    ? config.getScaledVerticalScrollFactor()
                    : config.getScaledHorizontalScrollFactor();
        }
        if (!context.getTheme()
                .resolveAttribute(android.R.attr.listPreferredItemHeight, mLegacySize, true))
            return 0;
        return mLegacySize.getDimension(context.getResources().getDisplayMetrics());
    }
}
