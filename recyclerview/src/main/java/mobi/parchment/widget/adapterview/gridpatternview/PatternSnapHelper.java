// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SnapHelper;
import java.lang.ref.WeakReference;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;

/** Aligns pattern group starts with the padded viewport start and stops at finite content edges. */
public final class PatternSnapHelper extends SnapHelper implements PatternSnapMarker {
    private RecyclerView mHost;
    private WeakReference<RecyclerView.Adapter<?>> mSettledAdapter = new WeakReference<>(null);
    private long mSettledVersion;
    private int mSettled = RecyclerView.NO_POSITION;
    private int mCorrection = RecyclerView.NO_POSITION;
    private final Changes mChanges = new Changes(this);

    /** Creates a snap helper that aligns pattern group starts to the padded viewport start. */
    public PatternSnapHelper() {}

    @Override
    public void attachToRecyclerView(final RecyclerView host) {
        if (mHost == host) return;
        if (host != null && host.getOnFlingListener() != null)
            throw new IllegalStateException("The RecyclerView already has an OnFlingListener");
        final RecyclerView previous = mHost;
        if (host != null) host.addOnScrollListener(mChanges);
        try {
            super.attachToRecyclerView(host);
        } catch (final RuntimeException failure) {
            if (host != null) host.removeOnScrollListener(mChanges);
            throw failure;
        }
        if (previous != null) previous.removeOnScrollListener(mChanges);
        mHost = host;
        mSettledAdapter.clear();
        mSettled = RecyclerView.NO_POSITION;
        mCorrection = RecyclerView.NO_POSITION;
        rememberRest();
    }

    /**
     * Reads the installed pattern's viewport and any accepted scrolling destination.
     *
     * @return immutable snapshot of the current, target, and last settled item positions
     */
    public ScrollItemState getScrollItemState() {
        final PatternLayoutManager layout = activeLayout();
        if (layout == null) return ScrollItemState.EMPTY;
        final int current = currentPosition(layout);
        if (current == RecyclerView.NO_POSITION) return ScrollItemState.EMPTY;
        final int state = mHost.getScrollState();
        if (state == RecyclerView.SCROLL_STATE_IDLE && !layout.isSmoothScrolling()) {
            recordRest(layout, current);
            return new ScrollItemState(current, current, current, ScrollState.idle);
        }
        final int settled =
                mSettledAdapter.get() == mHost.getAdapter()
                                && mSettledVersion == layout.itemVersion()
                        ? mSettled
                        : RecyclerView.NO_POSITION;
        if (state == RecyclerView.SCROLL_STATE_DRAGGING)
            return new ScrollItemState(current, current, settled, ScrollState.dragging);
        int target = layout.smoothItemTarget();
        if (target == RecyclerView.NO_POSITION) target = mCorrection;
        final RecyclerView.Adapter<?> adapter = mHost.getAdapter();
        if (adapter == null || target >= adapter.getItemCount()) target = RecyclerView.NO_POSITION;
        return new ScrollItemState(current, target, settled, ScrollState.settling);
    }

    private PatternLayoutManager activeLayout() {
        if (mHost == null
                || mHost.getOnFlingListener() != this
                || !mHost.isAttachedToWindow()
                || !(mHost.getLayoutManager() instanceof PatternLayoutManager)
                || mHost.hasPendingAdapterUpdates()) return null;
        return (PatternLayoutManager) mHost.getLayoutManager();
    }

    private int currentPosition(final PatternLayoutManager layout) {
        final View item = findSnapView(layout);
        return item == null ? RecyclerView.NO_POSITION : layout.getPosition(item);
    }

    private void recordRest(final PatternLayoutManager layout, final int current) {
        mSettled = current;
        if (mSettledAdapter.get() != mHost.getAdapter())
            mSettledAdapter = new WeakReference<>(mHost.getAdapter());
        mSettledVersion = layout.itemVersion();
    }

    private void rememberRest() {
        if (mHost == null || mHost.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) return;
        final PatternLayoutManager layout = activeLayout();
        if (layout == null || layout.isSmoothScrolling()) return;
        final int current = currentPosition(layout);
        if (current != RecyclerView.NO_POSITION) recordRest(layout, current);
    }

    private static final class Changes extends RecyclerView.OnScrollListener {
        private final PatternSnapHelper mOwner;

        Changes(final PatternSnapHelper owner) {
            mOwner = owner;
        }

        @Override
        public void onScrolled(final RecyclerView host, final int dx, final int dy) {
            mOwner.rememberRest();
        }

        @Override
        public void onScrollStateChanged(final RecyclerView host, final int event) {
            if (event == RecyclerView.SCROLL_STATE_IDLE
                    && host.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING) {
                // AndroidX's idle callback has already started the corrective snap.
                final RecyclerView.LayoutManager layout = host.getLayoutManager();
                final View item = mOwner.findSnapView(layout);
                mOwner.mCorrection =
                        item == null ? RecyclerView.NO_POSITION : layout.getPosition(item);
            } else if (event != RecyclerView.SCROLL_STATE_SETTLING) {
                mOwner.mCorrection = RecyclerView.NO_POSITION;
                mOwner.rememberRest();
            }
        }
    }

    @Override
    public int[] calculateDistanceToFinalSnap(
            final RecyclerView.LayoutManager layout, final View target) {
        final int[] distance = new int[2];
        if (layout instanceof PatternLayoutManager) {
            final int position = layout.getPosition(target);
            if (position >= 0) {
                final long delta = ((PatternLayoutManager) layout).snapDistance(position);
                distance[layout.canScrollVertically() ? 1 : 0] =
                        (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, delta));
            }
        }
        return distance;
    }

    @Override
    public View findSnapView(final RecyclerView.LayoutManager layout) {
        if (!(layout instanceof PatternLayoutManager)) return null;
        final PatternLayoutManager pattern = (PatternLayoutManager) layout;
        View nearest = null;
        View pinnedFallback = null;
        long distance = Long.MAX_VALUE;
        for (int index = 0; index < layout.getChildCount(); index++) {
            final View child = layout.getChildAt(index);
            final int position = layout.getPosition(child);
            if (!pattern.isPositionVisible(position)) continue;
            if (pattern.isPinnedHeaderOriginOffScreen(position)) {
                pinnedFallback = child;
                continue;
            }
            final long delta = Math.abs(pattern.snapDistance(position));
            if (delta < distance) {
                nearest = child;
                distance = delta;
            }
        }
        return nearest != null ? nearest : pinnedFallback;
    }

    @Override
    public int findTargetSnapPosition(
            final RecyclerView.LayoutManager layout, final int vx, final int vy) {
        if (!(layout instanceof PatternLayoutManager)) return RecyclerView.NO_POSITION;
        final int velocity = layout.canScrollVertically() ? vy : vx;
        return ((PatternLayoutManager) layout).flingTarget(Integer.signum(velocity));
    }
}
