// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Opts compatible adapter row types into a common screen-owned pool. */
public interface SharedRowPoolProvider {
    /** Returns the same pool for interchangeable row layouts, or null for private recycling. */
    SharedRowPool getSharedRowPool(int viewType);
}
