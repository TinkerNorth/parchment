// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

/** Observes child view offset operations so the host can suppress redundant invalidations. */
interface ChildOffsetObserver {
    View beginChildOffset(View child);

    void endChildOffset(View previousOffsetChild);
}
