// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.view;

import android.content.Context;
import android.util.AttributeSet;
import java.util.ArrayList;
import java.util.List;

public class ViewGroup extends View {
    public static final int FOCUS_BEFORE_DESCENDANTS = 0x20000;
    public static final int FOCUS_AFTER_DESCENDANTS = 0x40000;
    public static final int FOCUS_BLOCK_DESCENDANTS = 0x60000;
    private final List<View> mChildren = new ArrayList<>();

    public ViewGroup(Context c) {
        super(c);
    }

    public ViewGroup(Context c, AttributeSet a) {
        super(c, a);
    }

    public ViewGroup(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
    }

    public void addView(View child, LayoutParams params) {
        mChildren.add(child);
    }

    public int getChildCount() {
        return mChildren.size();
    }

    public View getChildAt(int index) {
        return mChildren.get(index);
    }

    public void setClipToPadding(boolean clip) {}

    public void setClipChildren(boolean clip) {}

    public void setDescendantFocusability(int focusability) {}

    public void setAddStatesFromChildren(boolean addsStates) {}

    public static class LayoutParams {
        public static final int MATCH_PARENT = -1;
        public static final int WRAP_CONTENT = -2;

        public LayoutParams(int w, int h) {}
    }

    public static class MarginLayoutParams extends LayoutParams {
        public int leftMargin;
        public int topMargin;
        public int rightMargin;
        public int bottomMargin;

        public MarginLayoutParams(int w, int h) {
            super(w, h);
        }

        public void setMargins(int l, int t, int r, int b) {}

        public void setMarginStart(int s) {}

        public void setMarginEnd(int e) {}
    }
}
