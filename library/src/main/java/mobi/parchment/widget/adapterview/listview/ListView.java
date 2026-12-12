// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.widget.Adapter;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewHandler;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.Attributes;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;

public class ListView<ADAPTER extends Adapter> extends AbstractAdapterView<ADAPTER, View>
        implements OnLongClickListener, OnClickListener, OnSelectedListener, AdapterViewHandler {

    public ListView(final Context context) {
        super(context);
    }

    public ListView(final Context context, final AttributeSet attributeSet) {
        super(context, attributeSet);
    }

    public ListView(final Context context, final AttributeSet attributeSet, final int defStyle) {
        super(context, attributeSet, defStyle);
    }

    /** Follows an appended tail when the previous end was within the given pixel distance. */
    public void setFollowTailThreshold(final int distancePx) {
        if (distancePx < 0)
            throw new IllegalArgumentException("The follow distance must be nonnegative.");
        configureTailFollow(distancePx);
    }

    /** Stops following new items. */
    public void clearFollowTailThreshold() {
        configureTailFollow(-1);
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
    protected AdapterViewInitializer<View> getAdapterViewInitializer(
            final Context context, final AttributeSet attributeSet) {
        final Attributes attributes = new Attributes(context, attributeSet);

        final boolean isViewPager = attributes.isViewPager();
        final boolean isVerticalScroll = attributes.isVertical();
        final int cellSpacing = (int) attributes.getCellSpacing();
        final boolean isCircularScroll = attributes.isCircularScroll();
        final boolean snapToPosition = attributes.isSnapToPosition();
        final int viewPagerInterval = attributes.getViewPagerInterval();
        final SnapPosition snapPosition = attributes.getSnapPosition();
        final boolean scrollWithinContent = attributes.scrollWithinContent();
        final boolean selectOnSnap = attributes.selectOnSnap();
        final boolean selectWhileScrolling = attributes.selectWhileScrolling();
        final Drawable divider = attributes.getDivider();
        final int dividerSize = attributes.getDividerSize();
        final LayoutManagerAttributes layoutManagerAttributes =
                new LayoutManagerAttributes(
                        isCircularScroll,
                        snapToPosition,
                        isViewPager,
                        viewPagerInterval,
                        snapPosition,
                        scrollWithinContent,
                        cellSpacing,
                        selectOnSnap,
                        selectWhileScrolling,
                        isVerticalScroll);

        final AdapterViewManager adapterViewManager = new AdapterViewManager();
        final ListLayoutManager listLayoutManager =
                new ListLayoutManager(this, this, adapterViewManager, layoutManagerAttributes);

        final AdapterViewInitializer<View> adapterViewAdapterViewInitializer =
                createAdapterViewInitializer(
                        context,
                        isViewPager,
                        adapterViewManager,
                        listLayoutManager,
                        isVerticalScroll,
                        divider,
                        dividerSize);
        return adapterViewAdapterViewInitializer;
    }
}
