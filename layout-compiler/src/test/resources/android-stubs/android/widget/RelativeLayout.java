// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;

public class RelativeLayout extends ViewGroup {
    public static final int ABOVE = 2;
    public static final int BELOW = 3;
    public static final int START_OF = 16;
    public static final int END_OF = 17;
    public static final int LEFT_OF = 0;
    public static final int RIGHT_OF = 1;
    public static final int ALIGN_START = 18;
    public static final int ALIGN_END = 19;
    public static final int ALIGN_LEFT = 5;
    public static final int ALIGN_TOP = 6;
    public static final int ALIGN_RIGHT = 7;
    public static final int ALIGN_BOTTOM = 8;
    public static final int ALIGN_BASELINE = 4;
    public static final int ALIGN_PARENT_START = 20;
    public static final int ALIGN_PARENT_END = 21;
    public static final int ALIGN_PARENT_LEFT = 9;
    public static final int ALIGN_PARENT_TOP = 10;
    public static final int ALIGN_PARENT_RIGHT = 11;
    public static final int ALIGN_PARENT_BOTTOM = 12;
    public static final int CENTER_IN_PARENT = 13;
    public static final int CENTER_HORIZONTAL = 14;
    public static final int CENTER_VERTICAL = 15;

    public RelativeLayout(Context c) {
        super(c);
    }

    public RelativeLayout(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
    }

    public void setGravity(int g) {}

    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public boolean alignWithParent;

        public LayoutParams(int w, int h) {
            super(w, h);
        }

        public void addRule(int verb) {}

        public void addRule(int verb, int subject) {}
    }
}
