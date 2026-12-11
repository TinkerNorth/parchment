// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

/** Receives a committed viewport after layout or motion on the main looper. */
public interface OnViewportChangedListener {
    void onViewportChanged(View host, ViewportState state);
}
