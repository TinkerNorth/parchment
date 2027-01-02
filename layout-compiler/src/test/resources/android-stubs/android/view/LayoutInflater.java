// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.view;

import android.content.Context;

public final class LayoutInflater {
    public static LayoutInflater from(Context c) {
        return new LayoutInflater();
    }

    public View inflate(int res, ViewGroup root, boolean attach) {
        return new View(null);
    }
}
