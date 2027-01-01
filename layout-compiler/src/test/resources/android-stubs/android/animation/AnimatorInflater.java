// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.animation;

import android.content.Context;

public final class AnimatorInflater {
    public static StateListAnimator loadStateListAnimator(Context c, int id) {
        return new StateListAnimator();
    }
}
