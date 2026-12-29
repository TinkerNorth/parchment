// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.RestrictTo;

/**
 * Compatibility recycler subclass instantiated by {@code GridPatternView} that enables layout
 * direction tracking on measured tiles.
 *
 * <p>Deferred RTL tile attachment measurement is now owned by Layer-3 {@link AttachmentMeasurer}
 * rather than this recycler subclass.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public final class PatternTileBridge extends AdapterViewManager {

    /** Creates a direction-aware pattern recycler that respects child layout parameters. */
    public PatternTileBridge() {}

    @Override
    boolean tracksLayoutDirection() {
        return true;
    }

    /**
     * Coalesces deferred RTL tile layout requests during an active viewport layout pass.
     *
     * @return {@code true} when a deferred layout request was coalesced
     */
    public boolean coalesceTileLayoutRequest() {
        return coalesceDeferredLayoutRequest();
    }
}
