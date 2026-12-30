// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

/** A view with asynchronous content that can report when it is ready for capture. */
public interface ArtworkReadiness {
    boolean isArtworkLoaded();
}
