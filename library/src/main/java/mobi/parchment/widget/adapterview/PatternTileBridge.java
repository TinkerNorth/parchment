// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RestrictTo;

/** Connects pattern geometry to the recycler's attached measurement path. */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public final class PatternTileBridge extends AdapterViewManager {
    private ViewGroup mMeasuringHost;
    private ViewGroup mPendingHost;

    /** Creates a direction-aware pattern recycler that respects child layout parameters. */
    public PatternTileBridge() {}

    @Override
    boolean tracksLayoutDirection() {
        return true;
    }

    /**
     * Coalesces layout requests from the tile whose inherited direction is being resolved.
     *
     * @return whether the active pass will check for pending child layout requests
     */
    public boolean coalesceTileLayoutRequest() {
        if (mMeasuringHost == null) return false;
        mPendingHost = mMeasuringHost;
        return true;
    }

    @Override
    void endLayoutPass() {
        super.endLayoutPass();
        if (isInLayoutPass() || mPendingHost == null) return;
        final ViewGroup host = mPendingHost;
        mPendingHost = null;
        if (host.isLayoutRequested()) return;
        for (int index = 0; index < host.getChildCount(); index++) {
            if (host.getChildAt(index).isLayoutRequested()) {
                host.requestLayout();
                return;
            }
        }
    }

    private void measureTile(
            final ViewGroup host, final View view, final int width, final int height) {
        final ViewGroup previous = mMeasuringHost;
        mMeasuringHost = isInLayoutPass() && !view.isLayoutDirectionResolved() ? host : null;
        try {
            measureAfterAttachment(view, width, height);
        } finally {
            mMeasuringHost = previous;
        }
    }

    /**
     * Attaches a tile before measuring content that inherits the host's reading direction.
     *
     * @param layout pattern layout
     * @param position adapter position
     * @param index insertion index in the host
     * @param widthSpec width measure specification of the tile
     * @param heightSpec height measure specification of the tile
     * @param generation binding generation at the start of this pass
     * @param clearCount passive clear count at the start of this pass
     * @return attached tile, or {@code null} if binding, attachment or measurement invalidated the
     *     pass
     */
    public static View attach(
            final LayoutManager<?> layout,
            final int position,
            final int index,
            final int widthSpec,
            final int heightSpec,
            final int generation,
            final int clearCount) {
        final AdapterViewManager views = layout.getAdapterViewManager();
        final ViewGroup host = layout.mViewGroup;
        final boolean pattern = views instanceof PatternTileBridge;
        final boolean defer = pattern && host.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        final View view =
                defer
                        ? views.getView(host, position, widthSpec, heightSpec, true)
                        : views.getView(host, position, widthSpec, heightSpec);
        if (layout.isViewportPassValid(generation, clearCount)) {
            layout.attachViewportView(view, position, index);
        }
        if (pattern && layout.isViewportPassValid(generation, clearCount)) {
            ((PatternTileBridge) views).measureTile(host, view, widthSpec, heightSpec);
        }
        if (layout.isViewportPassValid(generation, clearCount)) return view;
        layout.releaseSupersededViewportView(view);
        return null;
    }
}
