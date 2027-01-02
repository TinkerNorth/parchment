// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class ScrollView extends FrameLayout {
    public ScrollView(Context c) {
        super(c);
    }

    public ScrollView(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
    }

    public void setFillViewport(boolean fill) {}
}
