// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/**
 * Deferred RTL direction measurement hook installed by Layer 3 layouts so {@link
 * AdapterViewManager} never imports concrete layout managers or {@link AbstractAdapterView}.
 */
interface DeferredMeasurementHook {
    boolean interceptsGetView();

    boolean handlesHost(ViewGroup viewGroup);

    boolean needsDirection(View row);

    boolean needsPassiveProbe(View row);

    View obtainDeferred(int position, int widthMeasureSpec, int heightMeasureSpec);

    void measurePassiveProbe(
            AdapterViewManager.Entry entry, int widthMeasureSpec, int heightMeasureSpec);

    void finishLayoutPass();

    boolean coalesceLayoutRequest();
}
