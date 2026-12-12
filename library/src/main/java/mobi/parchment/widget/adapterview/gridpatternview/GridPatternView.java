// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import java.util.List;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewHandler;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;

public class GridPatternView<ADAPTER extends Adapter>
        extends AbstractAdapterView<ADAPTER, GridPatternGroup>
        implements OnLongClickListener, OnClickListener, OnSelectedListener, AdapterViewHandler {

    private GridPatternLayoutManager mGridPatternLayoutManager;
    private boolean mIsVerticalScroll;

    private final ChapterAccessibility mChapterAccessibility = new ChapterAccessibility();
    private long mChapterViewportRequest;

    @Override
    public void onInitializeAccessibilityNodeInfo(final AccessibilityNodeInfo node) {
        super.onInitializeAccessibilityNodeInfo(node);
        if (mGridPatternLayoutManager == null || getChildCount() == 0) return;
        final PatternChapterIndex index = mGridPatternLayoutManager.accessibilityChapters();
        if (index != null && index.hasChapterHeadings())
            currentChapterNavigation().describe(this, node, index, getFirstVisiblePosition());
    }

    @Override
    public boolean performAccessibilityAction(final int action, final Bundle arguments) {
        if (!ChapterAccessibility.handles(action))
            return super.performAccessibilityAction(action, arguments);
        if (!isEnabled() || !isAttachedToWindow() || getChildCount() == 0) return false;
        final int position =
                currentChapterNavigation()
                        .request(
                                mGridPatternLayoutManager.accessibilityChapters(),
                                getFirstVisiblePosition(),
                                action);
        if (position < 0) return false;
        // Record the request before placement can invoke application code.
        mChapterViewportRequest = viewportRequestGeneration() + 1;
        scrollToPositionWithOffset(position, 0);
        return true;
    }

    @Override
    protected void onLayout(
            final boolean changed,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        final int position =
                currentChapterNavigation()
                        .pending(mGridPatternLayoutManager.accessibilityChapters());
        if (position >= 0)
            mChapterAccessibility.arrived(
                    getFirstVisiblePosition(),
                    mGridPatternLayoutManager.getViewForPosition(position));
    }

    private ChapterAccessibility currentChapterNavigation() {
        if (mChapterViewportRequest != viewportRequestGeneration()) mChapterAccessibility.clear();
        return mChapterAccessibility;
    }

    @Override
    protected void onDetachedFromWindow() {
        mChapterAccessibility.clear();
        super.onDetachedFromWindow();
    }

    public GridPatternView(Context context) {
        super(context);
    }

    public GridPatternView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
    }

    public GridPatternView(Context context, AttributeSet attributeSet, int defStyle) {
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
    protected AdapterViewInitializer<GridPatternGroup> getAdapterViewInitializer(
            Context context, AttributeSet attributeSet) {
        final GridPatternAttributes gridPatternAttributes =
                new GridPatternAttributes(context, attributeSet);

        final boolean isViewPager = gridPatternAttributes.isViewPager();
        final int cellSpacing = (int) gridPatternAttributes.getCellSpacing();
        final boolean isCircularScroll = gridPatternAttributes.isCircularScroll();
        final boolean snapToPosition = gridPatternAttributes.isSnapToPosition();
        final int viewPagerInterval = gridPatternAttributes.getViewPagerInterval();
        final SnapPosition snapPosition = gridPatternAttributes.getSnapPosition();
        final boolean scrollWithinContent = gridPatternAttributes.scrollWithinContent();
        final boolean selectOnSnap = gridPatternAttributes.selectOnSnap();
        final boolean selectWhileScrolling = gridPatternAttributes.selectWhileScrolling();
        final Drawable divider = gridPatternAttributes.getDivider();
        final int dividerSize = gridPatternAttributes.getDividerSize();
        final float ratio = gridPatternAttributes.getRatio();
        mIsVerticalScroll = gridPatternAttributes.isVertical();

        final GridPatternLayoutManagerAttributes gridLayoutManagerAttributes =
                new GridPatternLayoutManagerAttributes(
                        isCircularScroll,
                        snapToPosition,
                        isViewPager,
                        viewPagerInterval,
                        snapPosition,
                        scrollWithinContent,
                        cellSpacing,
                        selectOnSnap,
                        selectWhileScrolling,
                        mIsVerticalScroll,
                        ratio);
        final AdapterViewManager adapterViewManager = new AdapterViewManager();
        mGridPatternLayoutManager =
                new GridPatternLayoutManager(
                        this, this, adapterViewManager, gridLayoutManagerAttributes);

        final AdapterViewInitializer<GridPatternGroup> adapterViewAdapterInitializer =
                createAdapterViewInitializer(
                        context,
                        isViewPager,
                        adapterViewManager,
                        mGridPatternLayoutManager,
                        mIsVerticalScroll,
                        divider,
                        dividerSize);
        return adapterViewAdapterInitializer;
    }

    public void addGridPatternGroupDefinition(
            final List<GridPatternItemDefinition> gridPatternItemDefinitions) {
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                new GridPatternGroupDefinition(mIsVerticalScroll, gridPatternItemDefinitions);
        mGridPatternLayoutManager.addGridPatternGroupDefinition(gridPatternGroupDefinition);
    }

    // ===================
    // Added By Tom Yu
    // ===================
    public void add(final List<GridPatternItemDefinition> gridPatternItemDefinitions) {
        addGridPatternGroupDefinition(gridPatternItemDefinitions);
    }

    /**
     * Restarts the configured pattern sequence at each supplied adapter position. Position zero is
     * implicit. Positions must be nonnegative and strictly increasing. Replace these positions with
     * your adapter data when edits move a chapter. Passing no positions restores the global
     * sequence.
     */
    public void setPatternChapterStarts(final int... starts) {
        mGridPatternLayoutManager.setPatternChapterStarts(starts);
    }

    /**
     * Selects a layout for each nonempty immediate child of a SectionAdapter or for a single
     * ordinary adapter. A null result uses this view's configured pattern. Section boundaries
     * follow child counts while a lookup is installed. Set the lookup again to refresh its
     * selections, or pass null to resume the configured pattern and manual chapter starts.
     */
    public void setSectionLayoutLookup(final SectionLayoutLookup<? super Adapter> lookup) {
        mGridPatternLayoutManager.setSectionLayoutLookup(lookup);
    }

    public void clear() {
        mGridPatternLayoutManager.clearGridPatternGroupDefinition();
    }
}
