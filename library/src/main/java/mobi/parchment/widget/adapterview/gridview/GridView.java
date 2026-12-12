// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.widget.Adapter;
import androidx.annotation.Nullable;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewHandler;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;

public class GridView<ADAPTER extends Adapter> extends AbstractAdapterView<ADAPTER, Group>
        implements OnLongClickListener, OnClickListener, OnSelectedListener, AdapterViewHandler {

    public GridView(Context context) {
        super(context);
    }

    public GridView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
    }

    public GridView(Context context, AttributeSet attributeSet, int defStyle) {
        super(context, attributeSet, defStyle);
    }

    /**
     * Installs a cell reading line. Circular collections use it when {@code
     * parchment_alignCircularItems} is enabled. Pass null to restore the configured snap rule.
     */
    public final void setSnapAlignment(final SnapAlignment alignment) {
        setCellSnapAlignment(alignment);
    }

    /** Uses the host's layout direction for horizontal content and reading lines. */
    public final void setUseLogicalDirection(final boolean enabled) {
        setLogicalCellDirection(enabled);
    }

    /** Reverses the physical scroll axis while keeping adapter positions and identities. */
    public final void setReverseLayout(final boolean reverse) {
        setCellOrderReversed(reverse);
    }

    /** Starts a fresh viewport at the final adapter cell when enabled. */
    public final void setStackFromEnd(final boolean enabled) {
        setCellStackFromEnd(enabled);
    }

    /**
     * Animates to an existing stable item ID using the supplied reading line for this request. Pass
     * null to use the configured snap rule. Returns true when the request is accepted.
     */
    public final boolean smoothScrollToItemId(final long itemId, final SnapAlignment alignment) {
        return seekStableItem(itemId, alignment);
    }

    /** Reports one outcome for the accepted stable-ID seek. */
    public final boolean smoothScrollToItemId(
            final long itemId, final SnapAlignment alignment, final ScrollCompletion completion) {
        return seekStableItem(itemId, alignment, completion);
    }

    @Override
    protected AdapterViewInitializer<Group> getAdapterViewInitializer(
            Context context, AttributeSet attributeSet) {
        final GridAttributes gridAttributes = new GridAttributes(context, attributeSet);

        final int numberOfViewsPerCell = gridAttributes.getNumberOfViewsPerCell();
        final boolean isViewPager = gridAttributes.isViewPager();
        final boolean isVertical = gridAttributes.isVertical();
        final int cellSpacing = (int) gridAttributes.getCellSpacing();
        final boolean isCircularScroll = gridAttributes.isCircularScroll();
        final boolean snapToPosition = gridAttributes.isSnapToPosition();
        final int viewPagerInterval = gridAttributes.getViewPagerInterval();
        final SnapPosition snapPosition = gridAttributes.getSnapPosition();
        final boolean scrollWithinContent = gridAttributes.scrollWithinContent();
        final boolean selectOnSnap = gridAttributes.selectOnSnap();
        final boolean selectWhileScrolling = gridAttributes.selectWhileScrolling();
        final Drawable divider = gridAttributes.getDivider();
        final int dividerSize = gridAttributes.getDividerSize();
        final boolean isTop = gridAttributes.isTop();
        final boolean isBottom = gridAttributes.isBottom();
        final boolean isLeft = gridAttributes.isLeft();
        final boolean isRight = gridAttributes.isRight();
        final GridLayoutManagerAttributes gridLayoutManagerAttributes =
                new GridLayoutManagerAttributes(
                        numberOfViewsPerCell,
                        isCircularScroll,
                        snapToPosition,
                        isViewPager,
                        viewPagerInterval,
                        snapPosition,
                        scrollWithinContent,
                        cellSpacing,
                        selectOnSnap,
                        selectWhileScrolling,
                        isVertical,
                        isTop,
                        isBottom,
                        isLeft,
                        isRight);

        final AdapterViewManager adapterViewManager = new AdapterViewManager();
        final GridLayoutManager gridLayoutManager =
                new GridLayoutManager(
                        this,
                        this,
                        adapterViewManager,
                        gridLayoutManagerAttributes,
                        gridAttributes.getLaneSizing());

        final AdapterViewInitializer<Group> adapterViewAdapterViewInitializer =
                createAdapterViewInitializer(
                        context,
                        isViewPager,
                        adapterViewManager,
                        gridLayoutManager,
                        isVertical,
                        divider,
                        dividerSize);
        return adapterViewAdapterViewInitializer;
    }

    /** Chooses the number of columns or rows from the available breadth at the next measure. */
    public void setMinLaneSize(final int minimumSizePx) {
        gridLayout().setMinLaneSize(minimumSizePx);
    }

    /** Uses a fixed number of columns or rows at the next measure. */
    public void setFixedLaneCount(final int count) {
        gridLayout().setFixedLaneCount(count);
    }

    /**
     * Packs items in adapter order using the supplied span policy at the next measure. Pass {@code
     * null} to restore the default one-item-per-lane layout.
     */
    public void setSpanSizeLookup(@Nullable final GridSpanSizeLookup lookup) {
        gridLayout().setSpanSizeLookup(lookup);
    }

    /** Returns the last measured lane count, initially one in adaptive mode. */
    public int getResolvedLaneCount() {
        return gridLayout().getNumberOfViewsPerCell();
    }

    private GridLayoutManager gridLayout() {
        return (GridLayoutManager) sceneLayout();
    }
}
