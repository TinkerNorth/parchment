// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;

public class LinearLayout extends ViewGroup {
    public static final int HORIZONTAL = 0;
    public static final int VERTICAL = 1;

    public LinearLayout(Context c) {
        super(c);
    }

    public LinearLayout(Context c, AttributeSet a) {
        super(c, a);
    }

    public LinearLayout(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
    }

    public void setOrientation(int o) {}

    public void setGravity(int g) {}

    public void setWeightSum(float w) {}

    public void setBaselineAligned(boolean b) {}

    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public int gravity;
        public float weight;

        public LayoutParams(int w, int h) {
            super(w, h);
        }
    }
}
