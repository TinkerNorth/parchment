// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.widget;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

public abstract class CompoundButton extends Button {
    public CompoundButton(Context c) {
        super(c);
    }

    public CompoundButton(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
    }

    public void setButtonDrawable(int resId) {}

    public void setButtonDrawable(Drawable d) {}

    public void setChecked(boolean checked) {}
}
