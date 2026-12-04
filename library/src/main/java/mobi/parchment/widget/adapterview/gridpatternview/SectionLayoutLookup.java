// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

/** Chooses the layout for an immediate child adapter of a sectioned collection. */
public interface SectionLayoutLookup<A> {
    /**
     * Returns this child's policy, or null to restart the host's configured mosaic for the child.
     */
    SectionLayout layoutFor(A child);
}
