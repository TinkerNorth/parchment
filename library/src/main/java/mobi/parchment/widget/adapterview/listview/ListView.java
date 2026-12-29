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
import androidx.annotation.NonNull;
import java.lang.ref.WeakReference;
import java.util.Objects;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewHandler;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.Attributes;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;

/**
 * Linear scrolling collection supporting snapping, paging, circular scrolling, and tail-following.
 *
 * @param <ADAPTER> adapter type bound to this view
 */
public class ListView<ADAPTER extends Adapter> extends AbstractAdapterView<ADAPTER, View>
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
     * Creates a list view.
     *
     * @param context view context
     */
    public ListView(final Context context) {
        super(context);
    }

    /**
     * Creates a list view programmatically with the supplied scroll orientation and snap rule
     * without XML inflation.
     *
     * @param context view context
     * @param orientation scroll axis orientation
     * @param snapPosition default cell snap rule
     */
    public ListView(
            @NonNull final Context context,
            @NonNull final Orientation orientation,
            @NonNull final SnapPosition snapPosition) {
        super(pushProgrammaticConfig(context, orientation, snapPosition));
        PENDING_CONFIG.remove();
    }

    /**
     * Creates a list view from XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public ListView(final Context context, final AttributeSet attributeSet) {
        super(context, attributeSet);
    }

    /**
     * Creates a list view with a default style attribute.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     * @param defStyle default style attribute resource ID
     */
    public ListView(final Context context, final AttributeSet attributeSet, final int defStyle) {
        super(context, attributeSet, defStyle);
    }

    /**
     * Follows an appended tail when the previous end was within the given pixel distance.
     *
     * @param distancePx nonnegative pixel threshold from the previous end
     */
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
    protected AdapterViewInitializer<View> getAdapterViewInitializer(
            final Context context, final AttributeSet attributeSet) {
        final ProgrammaticConfig pending = PENDING_CONFIG.get();
        final ProgrammaticConfig config;
        if (pending != null) {
            PENDING_CONFIG.remove();
            config = attributeSet == null && pending.mContext.get() == context ? pending : null;
        } else {
            config = null;
        }
        final Attributes attributes = new Attributes(context, attributeSet);

        final boolean isViewPager = attributes.isViewPager();
        final boolean isVerticalScroll =
                config != null
                        ? config.mOrientation == Orientation.vertical
                        : attributes.isVertical();
        final int cellSpacing = (int) attributes.getCellSpacing();
        final boolean isCircularScroll = attributes.isCircularScroll();
        final boolean snapToPosition = attributes.isSnapToPosition();
        final int viewPagerInterval = attributes.getViewPagerInterval();
        final SnapPosition snapPosition =
                config != null ? config.mSnapPosition : attributes.getSnapPosition();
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
