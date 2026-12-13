// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.GestureDetector;

/**
 * Bundles the collaborators wired into an {@link AbstractAdapterView} during construction.
 *
 * @param <Cell> layout cell type managed by the host
 */
public class AdapterViewInitializer<Cell> {

    private final ChildTouchGestureListener mChildTouchListener;
    private final GestureDetector mGestureDetector;
    private final LayoutManager<Cell> mLayoutManager;
    private final AdapterViewManager mAdapterViewManager;
    private final CellDivider mCellDivider;

    /**
     * Creates an initializer holding a collection's gesture, layout, recycling, and divider
     * helpers.
     *
     * @param childTouchListener gesture and animation controller
     * @param gestureDetector platform gesture detector wrapping {@code childTouchListener}
     * @param layoutManager layout engine for the host
     * @param adapterViewManager view binding and recycling coordinator
     * @param cellDivider divider renderer
     */
    public AdapterViewInitializer(
            final ChildTouchGestureListener childTouchListener,
            final GestureDetector gestureDetector,
            final LayoutManager<Cell> layoutManager,
            final AdapterViewManager adapterViewManager,
            final CellDivider cellDivider) {
        mChildTouchListener = childTouchListener;
        mGestureDetector = gestureDetector;
        mLayoutManager = layoutManager;
        mAdapterViewManager = adapterViewManager;
        mCellDivider = cellDivider;
    }

    /**
     * Returns the touch gesture and scroll animation listener.
     *
     * @return child touch gesture listener
     */
    public ChildTouchGestureListener getChildTouchListener() {
        return mChildTouchListener;
    }

    /**
     * Returns the gesture detector installed on the host.
     *
     * @return gesture detector
     */
    public GestureDetector getGestureDetector() {
        return mGestureDetector;
    }

    /**
     * Returns the host's layout manager.
     *
     * @return layout manager
     */
    public LayoutManager<Cell> getLayoutManager() {
        return mLayoutManager;
    }

    /**
     * Returns the view binding and recycling coordinator.
     *
     * @return adapter view manager
     */
    public AdapterViewManager getAdapterViewManager() {
        return mAdapterViewManager;
    }

    /**
     * Returns the divider renderer for the host.
     *
     * @return cell divider
     */
    protected final CellDivider getCellDivider() {
        return mCellDivider;
    }
}
