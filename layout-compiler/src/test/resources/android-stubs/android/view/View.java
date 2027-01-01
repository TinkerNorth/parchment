// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.view;

import android.animation.StateListAnimator;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

public class View {
    public static final int VISIBLE = 0;
    public static final int INVISIBLE = 4;
    public static final int GONE = 8;
    public static final int LAYOUT_DIRECTION_LTR = 0;
    public static final int LAYOUT_DIRECTION_RTL = 1;
    public static final int LAYOUT_DIRECTION_INHERIT = 2;
    public static final int LAYOUT_DIRECTION_LOCALE = 3;
    public static final int TEXT_ALIGNMENT_INHERIT = 0;
    public static final int TEXT_ALIGNMENT_GRAVITY = 1;
    public static final int TEXT_ALIGNMENT_TEXT_START = 2;
    public static final int TEXT_ALIGNMENT_TEXT_END = 3;
    public static final int TEXT_ALIGNMENT_CENTER = 4;
    public static final int TEXT_ALIGNMENT_VIEW_START = 5;
    public static final int TEXT_ALIGNMENT_VIEW_END = 6;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_YES = 1;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO = 2;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS = 4;
    private final Context mContext;
    private int mPaddingLeft;
    private int mPaddingTop;
    private int mPaddingRight;
    private int mPaddingBottom;
    private int mPaddingStart;
    private int mPaddingEnd;
    private boolean mPaddingRelative;
    private CharSequence mContentDescription;
    private Object mTag;

    public View(Context c) {
        mContext = c;
    }

    public View(Context c, AttributeSet a) {
        mContext = c;
    }

    public View(Context c, AttributeSet a, int d, int s) {
        mContext = c;
        if (s == 1) {
            mPaddingLeft = 10;
            mPaddingTop = 20;
            mPaddingRight = 30;
            mPaddingBottom = 40;
            mPaddingStart = 10;
            mPaddingEnd = 30;
        } else if (s == 2) {
            mPaddingRelative = true;
            mPaddingStart = 12;
            mPaddingTop = 20;
            mPaddingEnd = 24;
            mPaddingBottom = 40;
            mPaddingLeft = 12;
            mPaddingRight = 24;
        }
    }

    public final Context getContext() {
        return mContext;
    }

    public void setId(int id) {}

    public void setLayoutParams(ViewGroup.LayoutParams lp) {}

    public void setBackground(Drawable d) {}

    public void setBackgroundResource(int resId) {
        if (resId == 1) {
            mPaddingRelative = false;
            mPaddingLeft = 10;
            mPaddingTop = 20;
            mPaddingRight = 30;
            mPaddingBottom = 40;
            mPaddingStart = 10;
            mPaddingEnd = 30;
        }
    }

    public void setBackgroundColor(int color) {}

    public void setForeground(Drawable d) {}

    public void setForegroundGravity(int g) {}

    public void setPadding(int l, int t, int r, int b) {
        mPaddingRelative = false;
        mPaddingLeft = l;
        mPaddingTop = t;
        mPaddingRight = r;
        mPaddingBottom = b;
        mPaddingStart = l;
        mPaddingEnd = r;
    }

    public void setPaddingRelative(int s, int t, int e, int b) {
        mPaddingRelative = true;
        mPaddingStart = s;
        mPaddingTop = t;
        mPaddingEnd = e;
        mPaddingBottom = b;
        mPaddingLeft = s;
        mPaddingRight = e;
    }

    public boolean isPaddingRelative() {
        return mPaddingRelative;
    }

    public int getPaddingLeft() {
        return mPaddingLeft;
    }

    public int getPaddingTop() {
        return mPaddingTop;
    }

    public int getPaddingRight() {
        return mPaddingRight;
    }

    public int getPaddingBottom() {
        return mPaddingBottom;
    }

    public int getPaddingStart() {
        return mPaddingStart;
    }

    public int getPaddingEnd() {
        return mPaddingEnd;
    }

    public void setVisibility(int v) {}

    public void setContentDescription(CharSequence c) {
        mContentDescription = c;
    }

    public CharSequence getContentDescription() {
        return mContentDescription;
    }

    public void setImportantForAccessibility(int mode) {}

    public void setAlpha(float alpha) {}

    public void setElevation(float elevation) {}

    public void setMinimumWidth(int w) {}

    public void setMinimumHeight(int h) {}

    public void setClickable(boolean c) {}

    public void setLongClickable(boolean lc) {}

    public void setEnabled(boolean e) {}

    public void setFocusable(boolean f) {}

    public void setFocusableInTouchMode(boolean f) {}

    public void setNextFocusLeftId(int id) {}

    public void setNextFocusRightId(int id) {}

    public void setNextFocusUpId(int id) {}

    public void setNextFocusDownId(int id) {}

    public void setNextFocusForwardId(int id) {}

    public void setScaleX(float scaleX) {}

    public void setScaleY(float scaleY) {}

    public void setPivotX(float pivotX) {}

    public void setPivotY(float pivotY) {}

    public void setStateListAnimator(StateListAnimator a) {}

    public void setHorizontalScrollBarEnabled(boolean e) {}

    public void setVerticalScrollBarEnabled(boolean e) {}

    public void setDuplicateParentStateEnabled(boolean enabled) {}

    public void setTag(Object tag) {
        mTag = tag;
    }

    public Object getTag() {
        return mTag;
    }

    public void setLayoutDirection(int dir) {}

    public void setTextAlignment(int align) {}

    public void setLabelFor(int id) {}
}
