// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

public class ImageView extends View {
    public enum ScaleType {
        MATRIX,
        FIT_XY,
        FIT_START,
        FIT_CENTER,
        FIT_END,
        CENTER,
        CENTER_CROP,
        CENTER_INSIDE
    }

    public ImageView(Context c) {
        super(c);
    }

    public ImageView(Context c, AttributeSet a) {
        super(c, a);
    }

    public ImageView(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
    }

    public void setScaleType(ScaleType st) {}

    public void setImageResource(int resId) {}

    public void setImageDrawable(Drawable d) {}

    public void setImageTintList(ColorStateList tint) {}

    public PorterDuff.Mode getImageTintMode() {
        return null;
    }

    public void setImageTintMode(PorterDuff.Mode tintMode) {}

    public void setAdjustViewBounds(boolean a) {}

    public void setMaxWidth(int maxWidth) {}

    public void setMaxHeight(int maxHeight) {}
}
