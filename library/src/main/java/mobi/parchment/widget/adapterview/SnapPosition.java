// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Built-in alignment modes for snapping resting cells inside the viewport. */
public enum SnapPosition {
    /** Centers the snapped cell in the viewport. */
    center,
    /** Aligns the snapped cell to the leading viewport edge. */
    start,
    /** Aligns the snapped cell to the trailing viewport edge. */
    end,
    /** Keeps cells within the viewport without forcing alignment to a single edge. */
    onScreen
}
