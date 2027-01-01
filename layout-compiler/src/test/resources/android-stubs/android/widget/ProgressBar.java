// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

public class ProgressBar extends View {
    public ProgressBar(Context c) {
        super(c);
    }

    public ProgressBar(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
    }

    public void setIndeterminate(boolean ind) {}

    public void setMax(int max) {}

    public void setProgress(int p) {}
}
