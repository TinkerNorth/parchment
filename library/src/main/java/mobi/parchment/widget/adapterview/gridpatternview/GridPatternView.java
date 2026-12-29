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
import androidx.annotation.NonNull;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewHandler;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.PatternTileBridge;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;

/**
 * Patterned mosaic collection supporting repeating tile templates, chapter restarts, and
 * per-section layouts.
 *
 * @param <ADAPTER> adapter type bound to this view
 */
public class GridPatternView<ADAPTER extends Adapter>
        extends AbstractAdapterView<ADAPTER, GridPatternGroup>
        implements OnLongClickListener, OnClickListener, OnSelectedListener, AdapterViewHandler {

    private GridPatternLayoutManager mGridPatternLayoutManager;
    private PatternTileBridge mTileRecycler;
    private boolean mIsVerticalScroll;

    private final ChapterAccessibility mChapterAccessibility = new ChapterAccessibility();
    private long mChapterViewportRequest;

    @Override
    public boolean isLayoutRequested() {
        return super.isLayoutRequested()
                || (mTileRecycler != null && mTileRecycler.coalesceTileLayoutRequest());
    }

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

    private static final class ProgrammaticConfig {
        final WeakReference<Context> mContext;
        final Orientation mOrientation;
        final SnapPosition mSnapPosition;

        ProgrammaticConfig(
                final Context context,
                final Orientation orientation,
                final SnapPosition snapPosition) {
            mContext = new WeakReference<>(context);
            mOrientation = orientation;
            mSnapPosition = snapPosition;
        }
    }

    private static final ThreadLocal<ProgrammaticConfig> PENDING_CONFIG = new ThreadLocal<>();

    private static Context pushProgrammaticConfig(
            final Context context, final Orientation orientation, final SnapPosition snapPosition) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(orientation, "orientation");
        Objects.requireNonNull(snapPosition, "snapPosition");
        PENDING_CONFIG.set(new ProgrammaticConfig(context, orientation, snapPosition));
        return context;
    }

    /**
     * Creates a grid pattern view.
     *
     * @param context view context
     */
    public GridPatternView(Context context) {
        super(context);
    }

    /**
     * Creates a grid pattern view programmatically with the supplied scroll orientation and snap
     * rule without XML inflation.
     *
     * @param context view context
     * @param orientation scroll axis orientation
     * @param snapPosition default cell snap rule
     */
    public GridPatternView(
            @NonNull final Context context,
            @NonNull final Orientation orientation,
            @NonNull final SnapPosition snapPosition) {
        super(pushProgrammaticConfig(context, orientation, snapPosition));
        PENDING_CONFIG.remove();
    }

    /**
     * Creates a grid pattern view from XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public GridPatternView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
    }

    /**
     * Creates a grid pattern view with a default style attribute.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     * @param defStyle default style attribute resource ID
     */
    public GridPatternView(Context context, AttributeSet attributeSet, int defStyle) {
        super(context, attributeSet, defStyle);
    }

    /**
     * Installs a cell reading line. Circular collections use it when {@code
     * parchment_alignCircularItems} is enabled. Pass null to restore the configured snap rule.
     *
     * @param alignment reading-line alignment, or {@code null} to restore the default snap rule
     */
    public final void setSnapAlignment(final SnapAlignment alignment) {
        setCellSnapAlignment(alignment);
    }

    /**
     * Uses the host's layout direction for horizontal content and reading lines.
     *
     * @param enabled {@code true} to mirror horizontal progression in RTL layouts
     */
    public final void setUseLogicalDirection(final boolean enabled) {
        setLogicalCellDirection(enabled);
    }

    /**
     * Reverses the physical scroll axis while keeping adapter positions and identities.
     *
     * @param reverse {@code true} to lay out items in reverse physical order
     */
    public final void setReverseLayout(final boolean reverse) {
        setCellOrderReversed(reverse);
    }

    /**
     * Starts a fresh viewport at the final adapter cell when enabled.
     *
     * @param enabled {@code true} to anchor content at the end of the viewport
     */
    public final void setStackFromEnd(final boolean enabled) {
        setCellStackFromEnd(enabled);
    }

    /**
     * Animates to an existing stable item ID using the supplied reading line for this request. Pass
     * null to use the configured snap rule. Returns true when the request is accepted.
     *
     * @param itemId stable adapter item ID
     * @param alignment reading-line alignment for this scroll, or {@code null}
     * @return {@code true} if the scroll request was accepted
     */
    public final boolean smoothScrollToItemId(final long itemId, final SnapAlignment alignment) {
        return seekStableItem(itemId, alignment);
    }

    /**
     * Reports one outcome for the accepted stable-ID seek.
     *
     * @param itemId stable adapter item ID
     * @param alignment reading-line alignment for this scroll, or {@code null}
     * @param completion optional callback invoked with the terminal scroll outcome
     * @return {@code true} if the scroll request was accepted
     */
    public final boolean smoothScrollToItemId(
            final long itemId, final SnapAlignment alignment, final ScrollCompletion completion) {
        return seekStableItem(itemId, alignment, completion);
    }

    @Override
    protected AdapterViewInitializer<GridPatternGroup> getAdapterViewInitializer(
            Context context, AttributeSet attributeSet) {
        final ProgrammaticConfig pending = PENDING_CONFIG.get();
        final ProgrammaticConfig config;
        if (pending != null) {
            PENDING_CONFIG.remove();
            config = attributeSet == null && pending.mContext.get() == context ? pending : null;
        } else {
            config = null;
        }
        final GridPatternAttributes gridPatternAttributes =
                new GridPatternAttributes(context, attributeSet);

        final boolean isViewPager = gridPatternAttributes.isViewPager();
        final int cellSpacing = (int) gridPatternAttributes.getCellSpacing();
        final boolean isCircularScroll = gridPatternAttributes.isCircularScroll();
        final boolean snapToPosition = gridPatternAttributes.isSnapToPosition();
        final int viewPagerInterval = gridPatternAttributes.getViewPagerInterval();
        final SnapPosition snapPosition =
                config != null ? config.mSnapPosition : gridPatternAttributes.getSnapPosition();
        final boolean scrollWithinContent = gridPatternAttributes.scrollWithinContent();
        final boolean selectOnSnap = gridPatternAttributes.selectOnSnap();
        final boolean selectWhileScrolling = gridPatternAttributes.selectWhileScrolling();
        final Drawable divider = gridPatternAttributes.getDivider();
        final int dividerSize = gridPatternAttributes.getDividerSize();
        final float ratio = gridPatternAttributes.getRatio();
        mIsVerticalScroll =
                config != null
                        ? config.mOrientation == Orientation.vertical
                        : gridPatternAttributes.isVertical();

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
        mTileRecycler = new PatternTileBridge();
        mGridPatternLayoutManager =
                new GridPatternLayoutManager(
                        this, this, mTileRecycler, gridLayoutManagerAttributes);

        final AdapterViewInitializer<GridPatternGroup> adapterViewAdapterInitializer =
                createAdapterViewInitializer(
                        context,
                        isViewPager,
                        mTileRecycler,
                        mGridPatternLayoutManager,
                        mIsVerticalScroll,
                        divider,
                        dividerSize);
        return adapterViewAdapterInitializer;
    }

    /**
     * Appends a repeating pattern group defined by the supplied tile placements.
     *
     * @param gridPatternItemDefinitions tile placements forming one pattern group
     */
    public void addGridPatternGroupDefinition(
            final List<GridPatternItemDefinition> gridPatternItemDefinitions) {
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                new GridPatternGroupDefinition(mIsVerticalScroll, gridPatternItemDefinitions);
        mGridPatternLayoutManager.addGridPatternGroupDefinition(gridPatternGroupDefinition);
    }

    /**
     * Alias for {@link #addGridPatternGroupDefinition(List)}.
     *
     * @param gridPatternItemDefinitions tile placements forming one pattern group
     */
    public void add(final List<GridPatternItemDefinition> gridPatternItemDefinitions) {
        addGridPatternGroupDefinition(gridPatternItemDefinitions);
    }

    /**
     * Restarts the configured pattern sequence at each supplied adapter position. Position zero is
     * implicit. Positions must be nonnegative and strictly increasing. Replace these positions with
     * your adapter data when edits move a chapter. Passing no positions restores the global
     * sequence.
     *
     * @param starts increasing nonnegative adapter positions where chapters restart
     */
    public void setPatternChapterStarts(final int... starts) {
        mGridPatternLayoutManager.setPatternChapterStarts(starts);
    }

    /**
     * Selects a layout for each nonempty immediate child of a SectionAdapter or for a single
     * ordinary adapter. A null result uses this view's configured pattern. Section boundaries
     * follow child counts while a lookup is installed. Set the lookup again to refresh its
     * selections, or pass null to resume the configured pattern and manual chapter starts.
     *
     * @param lookup section layout provider, or {@code null} to restore default pattern sequencing
     */
    public void setSectionLayoutLookup(final SectionLayoutLookup<? super Adapter> lookup) {
        mGridPatternLayoutManager.setSectionLayoutLookup(lookup);
    }

    /** Clears all configured pattern group definitions. */
    public void clear() {
        mGridPatternLayoutManager.clearGridPatternGroupDefinition();
    }
}
