// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.widget.EdgeEffect;

/** Creates an independent Android edge effect for one physical edge of a native collection. */
public interface CollectionEdgeEffectFactory {
    /**
     * The edge is Gravity.TOP, BOTTOM, LEFT or RIGHT, independent of adapter order.
     *
     * @param host native collection receiving the edge effect
     * @param edge physical edge constant ({@code Gravity.TOP}, {@code BOTTOM}, {@code LEFT}, or
     *     {@code RIGHT})
     * @return new edge effect instance for {@code edge}
     */
    EdgeEffect createEdgeEffect(AbstractAdapterView<?, ?> host, int edge);
}
