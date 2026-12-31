// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;

/**
 * Lean Layer-3 host capability port implemented by {@link AbstractAdapterView} so layout managers,
 * scene reconcilers, and gesture controllers never downcast {@link ViewGroup} to {@link
 * AbstractAdapterView}.
 */
interface LayoutHostPort {
    /** Sentinel returned when an exact scroll offset cannot be determined. */
    long UNKNOWN_SCROLL_OFFSET = Long.MIN_VALUE;

    boolean isInCollectionLayoutPass();

    void invalidatePassiveScene(boolean force, boolean moved);

    void sceneDataChanged();

    void cancelForGridReflow();

    void setChildrenDrawingOrderEnabledForLayout(boolean enabled);

    boolean supportsCustomDrawingOrder();

    int prepareForParentReattach();

    Adapter getHostAdapter();

    boolean canRestoreShelfFocus();

    boolean isBoundShelf();

    void notifyShelfFocused();

    boolean isItemEnabled(View child);

    boolean isItemEnabled(View child, int position);

    void detachViewForLayout(View child, int removalReason);

    void anchorFocusAfterChildDetach(View child);

    void finishDetachedViews();

    void finishDetachedView(View child);

    void requestLayoutForCollection();

    void scrollForInput(int delta);

    float subpixelOffset();

    boolean hasSceneHost();

    void clearScene();

    void onFlingStarted(float launchVelocityPxPerSec);

    int[] acquireHitTestOrder(int childCount);

    View childAtOrderedIndex(int effectiveCount, int orderedIndex);

    void releaseHitTestOrder(int[] order);

    boolean isUserActivelyScrolling();

    boolean canHostScrollInDirection(int direction);

    boolean hasHostNestedScrollingParent();

    boolean requestHostFocus();

    View findEnclosingLayoutPassHostView();

    int prepareNestedCollectionsForReattach(View root);

    LayoutHostPort findBoundNestedShelf(View row, View descendant);

    LayoutHostPort findFirstBoundNestedShelf(View root);

    ViewGroup asViewGroup();
}
