// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

/** Reads candidate-only diagnostics without adding a public API to the shipped AAR. */
public final class BenchmarkInspection {
    private BenchmarkInspection() {}

    public static int ensureFullIndex(final AbstractAdapterView<?, ?> host) {
        final SpatialLayoutManager<?> layout = (SpatialLayoutManager<?>) host.sceneLayout();
        final SpatialIndex index = layout.index();
        index.ensurePosition(host.getCount() - 1, host.getCount());
        return index.packedCount();
    }

    public static int anchorTop(final AbstractAdapterView<?, ?> host, final int position) {
        final View tile = item(host, position);
        if (tile != null) return tile.getTop();
        // A shrinking tile can become fully clipped even though its original top is preserved.
        final SpatialLayoutManager<?> layout = (SpatialLayoutManager<?>) host.sceneLayout();
        final SpatialIndex index = layout.index();
        index.ensurePosition(position, host.getCount());
        final long offset = host.getScrollOffsetPixels();
        if (index.bottom(position) > offset) {
            throw new IllegalStateException("Visible anchor missing from grid");
        }
        return Math.toIntExact(index.top(position) - offset);
    }

    public static Object shader(final View window) {
        return ((CarouselWindow) window).agslShaderForTest();
    }

    public static boolean cropped(final View window) {
        return ((CarouselWindow) window).isCropped();
    }

    public static View item(final AbstractAdapterView<?, ?> host, final int position) {
        return host.sceneLayout().getViewForPosition(position);
    }

    public static View front(final AbstractAdapterView<?, ?> host) {
        final int count = host.getChildCount();
        return host.getChildAt(host.getChildDrawingOrder(count, count - 1));
    }
}
