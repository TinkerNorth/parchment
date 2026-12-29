// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.widget.Adapter;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.Objects;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewHandler;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;

/**
 * Scrolling grid collection supporting fixed or adaptive lane counts and per-item spans.
 *
 * @param <ADAPTER> adapter type bound to this view
 */
public class GridView<ADAPTER extends Adapter> extends AbstractAdapterView<ADAPTER, Group>
        implements OnLongClickListener, OnClickListener, OnSelectedListener, AdapterViewHandler {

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
     * Creates a grid view.
     *
     * @param context view context
     */
    public GridView(Context context) {
        super(context);
    }

    /**
     * Creates a grid view programmatically with the supplied scroll orientation and snap rule
     * without XML inflation.
     *
     * @param context view context
     * @param orientation scroll axis orientation
     * @param snapPosition default cell snap rule
     */
    public GridView(
            @NonNull final Context context,
            @NonNull final Orientation orientation,
            @NonNull final SnapPosition snapPosition) {
        super(pushProgrammaticConfig(context, orientation, snapPosition));
        PENDING_CONFIG.remove();
    }

    /**
     * Creates a grid view from XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public GridView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
    }

    /**
     * Creates a grid view with a default style attribute.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     * @param defStyle default style attribute resource ID
     */
    public GridView(Context context, AttributeSet attributeSet, int defStyle) {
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
    protected AdapterViewInitializer<Group> getAdapterViewInitializer(
            Context context, AttributeSet attributeSet) {
        final ProgrammaticConfig pending = PENDING_CONFIG.get();
        final ProgrammaticConfig config;
        if (pending != null) {
            PENDING_CONFIG.remove();
            config = attributeSet == null && pending.mContext.get() == context ? pending : null;
        } else {
            config = null;
        }
        final GridAttributes gridAttributes = new GridAttributes(context, attributeSet);

        final int numberOfViewsPerCell = gridAttributes.getNumberOfViewsPerCell();
        final boolean isViewPager = gridAttributes.isViewPager();
        final boolean isVertical =
                config != null
                        ? config.mOrientation == Orientation.vertical
                        : gridAttributes.isVertical();
        final int cellSpacing = (int) gridAttributes.getCellSpacing();
        final boolean isCircularScroll = gridAttributes.isCircularScroll();
        final boolean snapToPosition = gridAttributes.isSnapToPosition();
        final int viewPagerInterval = gridAttributes.getViewPagerInterval();
        final SnapPosition snapPosition =
                config != null ? config.mSnapPosition : gridAttributes.getSnapPosition();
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

    /**
     * Chooses the number of columns or rows from the available breadth at the next measure.
     *
     * @param minimumSizePx minimum breadth per lane in pixels
     */
    public void setMinLaneSize(final int minimumSizePx) {
        gridLayout().setMinLaneSize(minimumSizePx);
    }

    /**
     * Uses a fixed number of columns or rows at the next measure.
     *
     * @param count positive fixed lane count
     */
    public void setFixedLaneCount(final int count) {
        gridLayout().setFixedLaneCount(count);
    }

    /**
     * Packs items in adapter order using the supplied span policy at the next measure. Pass {@code
     * null} to restore the default one-item-per-lane layout.
     *
     * @param lookup span-size lookup, or {@code null} for uniform single-lane items
     */
    public void setSpanSizeLookup(@Nullable final GridSpanSizeLookup lookup) {
        gridLayout().setSpanSizeLookup(lookup);
    }

    /**
     * Returns the last measured lane count, initially one in adaptive mode.
     *
     * @return resolved lane count
     */
    public int getResolvedLaneCount() {
        return gridLayout().getNumberOfViewsPerCell();
    }

    private GridLayoutManager gridLayout() {
        return (GridLayoutManager) sceneLayout();
    }
}
