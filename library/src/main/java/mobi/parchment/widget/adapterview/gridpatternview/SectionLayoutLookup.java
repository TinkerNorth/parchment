// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

/**
 * Chooses the layout for an immediate child adapter of a sectioned collection.
 *
 * @param <A> child adapter type supplied to the lookup
 */
public interface SectionLayoutLookup<A> {
    /**
     * Returns this child's policy, or null to restart the host's configured mosaic for the child.
     *
     * @param child immediate child adapter
     * @return layout policy for {@code child}, or {@code null} to use the host's default pattern
     */
    SectionLayout layoutFor(A child);
}
