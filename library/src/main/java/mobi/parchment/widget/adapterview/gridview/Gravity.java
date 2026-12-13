// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

/** Bit flags specifying item alignment inside {@link GridView} cells. */
public class Gravity {
    /** Creates a gravity constants holder. */
    public Gravity() {}

    /** Aligns grid items to the left edge. */
    public static final int LEFT = 0x02;

    /** Aligns grid items to the right edge. */
    public static final int RIGHT = 0x04;

    /** Aligns grid items to the top edge. */
    public static final int TOP = 0x08;

    /** Aligns grid items to the bottom edge. */
    public static final int BOTTOM = 0x10;
}
