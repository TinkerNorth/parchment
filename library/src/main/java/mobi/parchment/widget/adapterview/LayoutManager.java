// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.Adapter;
import android.widget.AdapterView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalInterface;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalSelector;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionInterface;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionSelector;

/**
 * Abstract cell-based layout engine powering native Parchment collection views.
 *
 * @param <Cell> layout cell type managed by subclasses
 */
public abstract class LayoutManager<Cell> extends AdapterViewDataSetObserver {
    /** Sentinel indicating no valid adapter or cell position. */
    public static final int INVALID_POSITION = -1;

    static final int REATTACH_NONE = 0;
    static final int REATTACH_PRESERVED = 1;
    static final int REATTACH_REBUILD = 2;

    /** Cumulative scroll-axis extent of the currently laid-out cells in pixels. */
    public float mLayoutSize;

    /** Number of currently laid-out cells tracked for scrollbar estimation. */
    public float mLayoutCellCount;

    /** Precomputed forward pager jump distance in pixels. */
    protected int mViewPageDistanceForward;

    /** Precomputed backward pager jump distance in pixels. */
    protected int mViewPageDistanceBack;

    /** Host collection view group receiving measured and laid-out children. */
    protected final ViewGroup mViewGroup;

    /** Coordinator tracking the selected adapter position and callback delivery. */
    protected final SelectedPositionManager mSelectedPositionManager;

    /** Ordered list of currently laid-out cells visible in the viewport. */
    protected final List<Cell> mCells = new ArrayList<Cell>();

    private final ScrollDirectionManager mScrollDirectionManager;
    private final LayoutManagerAttributes mLayoutManagerAttributes;
    private final PassiveSceneReconciler<Cell> mPassive;
    private final FocusRestoreCoordinator<Cell> mFocus;
    private final LayoutStateRestorer<Cell> mState;
    private final LayoutPrefetchCoordinator<Cell> mPrefetch;
    private final LayoutViewportMetrics<Cell> mMetrics;
    private final SnapAndReadingLineEngine<Cell> mSnap;
    private final LayoutRequestCoordinator<Cell> mRequests;
    private final LayoutUpdateCoordinator<Cell> mUpdates;
    private final WindowLayoutDriver<Cell> mWindow;
    private final LayoutObserver mObserver;
    private final Runnable mRequestLayoutRunnable;
    private final Runnable mUnsetPressedStateRunnable;

    private LayoutHostPort mHostPort;
    private AttachmentMeasurer mAttachmentMeasurer;
    private AnimationStoppedListener mAnimationStoppedListener;
    @Nullable private FoldHingeBounds mFoldHingeBounds;
    private AdapterViewHandler mCellHost;
    private View mPressedView;
    private int mWidthMeasureSpec;
    private int mHeightMeasureSpec;
    private boolean mDetached;
    boolean mWindowRetainedPendingHostSync;

    /**
     * Creates a cell layout manager wired to a host collection and view manager.
     *
     * @param viewGroup host collection view
     * @param onSelectedListener callback notified when the selected child view changes
     * @param adapterViewManager view binding and recycling coordinator
     * @param layoutManagerAttributes immutable layout configuration
     */
    public LayoutManager(
            final ViewGroup viewGroup,
            final OnSelectedListener onSelectedListener,
            final AdapterViewManager adapterViewManager,
            final LayoutManagerAttributes layoutManagerAttributes) {
        super(adapterViewManager);
        mViewGroup = viewGroup;
        mLayoutManagerAttributes = layoutManagerAttributes;
        mSelectedPositionManager = new SelectedPositionManager(onSelectedListener);
        mScrollDirectionManager = new ScrollDirectionManager(layoutManagerAttributes);
        mRequestLayoutRunnable = new ScheduledAction(this, false);
        mUnsetPressedStateRunnable = new ScheduledAction(this, true);
        mPassive = new PassiveSceneReconciler<>(this, viewGroup);
        mFocus = new FocusRestoreCoordinator<>(this, viewGroup);
        mState = new LayoutStateRestorer<>(this, viewGroup);
        mPrefetch = new LayoutPrefetchCoordinator<>(this, viewGroup);
        mMetrics = new LayoutViewportMetrics<>(this, viewGroup, layoutManagerAttributes);
        mWindow = new WindowLayoutDriver<>(this, viewGroup, layoutManagerAttributes);
        mSnap = new SnapAndReadingLineEngine<>(this, viewGroup, layoutManagerAttributes);
        mRequests = new LayoutRequestCoordinator<>(this, viewGroup, layoutManagerAttributes);
        mUpdates = new LayoutUpdateCoordinator<>(this, viewGroup);
        mObserver = new LayoutObserver(this);
        mAdapterViewManager.installSharedObserver(this, mObserver);
    }

    final void attachHostPort(final LayoutHostPort hostPort) {
        mHostPort = hostPort;
        if (hostPort != null) {
            final boolean interceptGetView = usesDeferredRtlMeasurement();
            final boolean trackTiles = mAdapterViewManager instanceof PatternTileBridge;
            if (interceptGetView || trackTiles) {
                mAttachmentMeasurer = new AttachmentMeasurer(hostPort, this, interceptGetView);
                mAdapterViewManager.setDeferredMeasurementHook(mAttachmentMeasurer);
            } else {
                mAttachmentMeasurer = null;
                mAdapterViewManager.setDeferredMeasurementHook(null);
            }
        } else {
            mAttachmentMeasurer = null;
            mAdapterViewManager.setDeferredMeasurementHook(null);
        }
    }

    final LayoutHostPort hostPort() {
        return mHostPort;
    }

    final AttachmentMeasurer attachmentMeasurer() {
        return mAttachmentMeasurer;
    }

    final LayoutObserver sharedObserver() {
        return mObserver;
    }

    final PassiveSceneReconciler<Cell> passiveReconciler() {
        return mPassive;
    }

    final FocusRestoreCoordinator<Cell> focusCoordinator() {
        return mFocus;
    }

    final LayoutStateRestorer<Cell> stateRestorer() {
        return mState;
    }

    final LayoutPrefetchCoordinator<Cell> prefetchCoordinator() {
        return mPrefetch;
    }

    final LayoutViewportMetrics<Cell> metrics() {
        return mMetrics;
    }

    final SnapAndReadingLineEngine<Cell> snapEngine() {
        return mSnap;
    }

    final LayoutRequestCoordinator<Cell> requestCoordinator() {
        return mRequests;
    }

    final LayoutUpdateCoordinator<Cell> updateCoordinator() {
        return mUpdates;
    }

    final WindowLayoutDriver<Cell> windowDriver() {
        return mWindow;
    }

    final AdapterViewHandler cellHost() {
        return mCellHost;
    }

    final void setCellHost(final AdapterViewHandler host) {
        mCellHost = host;
    }

    final int getOffset() {
        return mWindow.offset();
    }

    final void setOffset(final int offset) {
        mWindow.setOffset(offset);
    }

    final int getStartCellPosition() {
        return mWindow.startCellPosition();
    }

    final void setStartCellPosition(final int startCellPosition) {
        mWindow.setStartCellPosition(startCellPosition);
    }

    final int getNextCellOffset() {
        return mWindow.nextCellOffset();
    }

    final void setNextCellOffset(final int nextCellOffset) {
        mWindow.setNextCellOffset(nextCellOffset);
    }

    final float logicalSubpixelOffset() {
        if (mHostPort == null) return 0f;
        final float physical = mHostPort.subpixelOffset();
        return physical == 0f ? 0f : axisDelta(1) * physical;
    }

    final void notifyHostFlingStarted(final float launchVelocityPxPerSec) {
        if (mHostPort != null) mHostPort.onFlingStarted(launchVelocityPxPerSec);
    }

    final Adapter hostAdapter() {
        return resolveHostAdapter();
    }

    /**
     * Resolves the adapter currently attached to the host view group.
     *
     * @return active adapter, or {@code null}
     */
    protected final Adapter resolveHostAdapter() {
        if (mHostPort != null) return mHostPort.getHostAdapter();
        return mViewGroup instanceof AdapterView
                ? ((AdapterView<?>) mViewGroup).getAdapter()
                : null;
    }

    /**
     * Returns whether this layout manager uses 2D spatial placement rather than linear cells.
     *
     * @return {@code true} for spatial layout managers
     */
    protected boolean usesSpatialPlacement() {
        return this instanceof SpatialLayout;
    }

    /**
     * Returns whether this layout manager groups multiple child views into each cell row or band.
     *
     * @return {@code true} for multi-view grid cell layouts
     */
    protected boolean usesMultiViewCells() {
        return false;
    }

    /**
     * Returns whether this layout manager settles flings using decelerated pattern targeting.
     *
     * @return {@code true} for pattern fling settling
     */
    protected boolean usesDecelerateFlingSettle() {
        return false;
    }

    /**
     * Returns whether {@link CellDivider} may cache divider edge geometry across repeated cells.
     *
     * @return {@code true} when cached tile bounds are supplied
     */
    protected boolean usesCachedCellDividers() {
        return false;
    }

    /**
     * Returns an identity cache key for the tile layout of the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @return geometry identity key, or {@code null}
     */
    protected Object getCachedDividerCellKey(final int cellIndex) {
        return null;
    }

    /**
     * Returns the logical tile count of the drawn cell at {@code cellIndex} for cached dividers.
     *
     * @param cellIndex index into {@link #mCells}
     * @return logical tile count
     */
    protected int getCachedDividerTileCount(final int cellIndex) {
        return 0;
    }

    /**
     * Writes cell-local bounds of tile {@code tileIndex} inside drawn cell {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @param tileIndex logical tile index within the cell
     * @param outBounds destination rectangle
     */
    protected void getCachedDividerTileBounds(
            final int cellIndex, final int tileIndex, final Rect outBounds) {}

    /**
     * Returns whether this layout manager defers RTL direction measurement until row attachment.
     *
     * @return {@code true} for standard list and grid layouts using the base recycler
     */
    protected boolean usesDeferredRtlMeasurement() {
        return false;
    }

    /**
     * Returns whether this layout manager supports tab-key focus stepping between linear list
     * items.
     *
     * @return {@code true} for standard linear list layouts
     */
    protected boolean supportsTabFocusNavigation() {
        return false;
    }

    /**
     * Computes the trailing scroll-axis offset of a grid cell member during passive admission.
     *
     * @param maximum cell scroll-axis extent
     * @param size member scroll-axis extent
     * @return trailing member offset within the cell
     */
    protected int passiveMemberEnd(final int maximum, final int size) {
        return size;
    }

    /**
     * Returns a fixed item extent hint for tail-follow calculations, or {@code -1} when variable.
     *
     * @return fixed item extent in pixels, or {@code -1}
     */
    protected int tailFixedItemExtent() {
        return -1;
    }

    /**
     * Returns an estimated item extent hint at {@code position} for tail-follow calculations.
     *
     * @param position adapter item position
     * @return positive extent hint in pixels, or {@code -1}
     */
    protected int tailHintedItemExtent(final int position) {
        return -1;
    }

    /**
     * Returns whether the host view supports custom child drawing order callbacks.
     *
     * @return {@code true} when custom drawing order is supported
     */
    protected final boolean supportsHostCustomDrawingOrder() {
        return mHostPort != null && mHostPort.supportsCustomDrawingOrder();
    }

    /**
     * Returns whether the attached view recycler tracks inherited RTL direction across binds.
     *
     * @return {@code true} when direction tracking is active
     */
    protected final boolean hostTracksLayoutDirection() {
        return mAdapterViewManager.tracksLayoutDirection();
    }

    /**
     * Binds an overlapping pattern tile without retrying on adapter swap.
     *
     * @param position adapter position
     * @param widthSpec width measure specification
     * @param heightSpec height measure specification
     * @return bound child view, or {@code null} on adapter change
     */
    protected final View bindOverlappingPatternTile(
            final int position, final int widthSpec, final int heightSpec) {
        return AttachmentMeasurer.bindOverlappingTile(
                mAdapterViewManager, mViewGroup, position, widthSpec, heightSpec);
    }

    /**
     * Finishes deferred measurement of an attached overlapping pattern tile.
     *
     * @param view attached tile view
     * @param width tile width in pixels
     * @param height tile height in pixels
     */
    protected final void measureOverlappingPatternTile(
            final View view, final int width, final int height) {
        if (mAttachmentMeasurer != null) {
            mAttachmentMeasurer.measureOverlappingTile(mViewGroup, view, width, height);
        } else {
            mAdapterViewManager.measureAfterAttachment(
                    view,
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        }
    }

    /**
     * Attaches and measures a virtualized pattern tile during a viewport pass.
     *
     * @param position adapter position
     * @param index host child insertion index
     * @param widthSpec width measure specification
     * @param heightSpec height measure specification
     * @param generation binding generation at pass start
     * @param clearCount passive clear count at pass start
     * @return attached tile view, or {@code null} if the pass was invalidated
     */
    protected final View attachPatternTile(
            final int position,
            final int index,
            final int widthSpec,
            final int heightSpec,
            final int generation,
            final int clearCount) {
        return AttachmentMeasurer.attachPatternTile(
                this, position, index, widthSpec, heightSpec, generation, clearCount);
    }

    final boolean setCellSnapAlignment(final SnapAlignment alignment) {
        return mSnap.setCellSnapAlignment(alignment);
    }

    final void setMaxFlingItems(final int maxItems) {
        mSnap.setMaxFlingItems(maxItems);
    }

    final int getMaxFlingItems() {
        return mSnap.getMaxFlingItems();
    }

    final void setTapToSnapEnabled(final boolean enabled) {
        mSnap.setTapToSnapEnabled(enabled);
    }

    final boolean isTapToSnapEnabled() {
        return mSnap.isTapToSnapEnabled();
    }

    final boolean shouldSnapOnTap() {
        return mSnap.shouldSnapOnTap();
    }

    final boolean setFoldHingeBounds(@Nullable final FoldHingeBounds bounds) {
        if (Objects.equals(mFoldHingeBounds, bounds)) return false;
        mFoldHingeBounds = bounds;
        onFoldHingeBoundsChanged();
        return true;
    }

    /**
     * Returns the currently installed foldable hinge geometry, or {@code null} if none is set.
     *
     * @return foldable hinge bounds, or {@code null}
     */
    @Nullable
    protected final FoldHingeBounds getFoldHingeBounds() {
        return mFoldHingeBounds;
    }

    /**
     * Called when {@link #getFoldHingeBounds()} changes so subclasses can invalidate cached
     * metrics.
     */
    protected void onFoldHingeBoundsChanged() {}

    /**
     * Returns the currently selected adapter position, or {@link #INVALID_POSITION}.
     *
     * @return selected adapter position
     */
    public int getSelectedPosition() {
        return mSelectedPositionManager.getSelectedPosition();
    }

    /**
     * Returns the width measure specification from the latest {@link #measure} pass.
     *
     * @return width measure specification
     */
    public int getWidthMeasureSpec() {
        return mWidthMeasureSpec;
    }

    /**
     * Returns the height measure specification from the latest {@link #measure} pass.
     *
     * @return height measure specification
     */
    public int getHeightMeasureSpec() {
        return mHeightMeasureSpec;
    }

    /**
     * Returns the spacing between adjacent cells in pixels.
     *
     * @return cell spacing in pixels
     */
    public int getCellSpacing() {
        return mLayoutManagerAttributes.getCellSpacing();
    }

    /**
     * Returns the host collection view group.
     *
     * @return host view group
     */
    protected ViewGroup getViewGroup() {
        return mViewGroup;
    }

    /**
     * Returns a child view's leading coordinate along the scroll axis.
     *
     * @param view laid-out child view
     * @return leading coordinate in pixels
     */
    protected int getViewStart(final View view) {
        return mScrollDirectionManager.getViewStart(view);
    }

    /**
     * Returns a child view's trailing coordinate along the scroll axis.
     *
     * @param view laid-out child view
     * @return trailing coordinate in pixels
     */
    protected int getViewEnd(final View view) {
        return mScrollDirectionManager.getViewEnd(view);
    }

    /**
     * Returns a child view's measured extent along the scroll axis.
     *
     * @param view measured child view
     * @return measured extent in pixels
     */
    protected int getViewSize(final View view) {
        return mScrollDirectionManager.getViewSize(view);
    }

    /**
     * Returns a child view's measured extent perpendicular to the scroll axis.
     *
     * @param view measured child view
     * @return measured breadth in pixels
     */
    protected int getViewBreadth(final View view) {
        return mScrollDirectionManager.getViewBreadth(view);
    }

    @Override
    public void destroy() {
        clearPressedView();
        invalidatePixelIndex();
        mPrefetch.resetPassiveAndPlannedState();
        mWindow.clearAdmissionMargins();
        mDetached = true;
        if (hasPendingJump()) applyPendingJump(mCellHost, false);
        if (!isPassive() && (mAdapterViewManager.hasStableIds() || hasVariableCellMembership())) {
            mUpdates.rememberUpdateTargets(false);
        } else {
            mUpdates.clearUpdateTargets();
        }
        releaseDrawnCells();
        setHostChildrenDrawingOrderEnabled(false);
        mAdapterViewManager.finishUpdateLayout(false);
        finishDetachedViews();
        mAdapterViewManager.clearBoundCacheKinematics();
        mAdapterViewManager.detach();
        finishDetachedViews();
        clearCellContainerPool();
        mPassive.clearScratchOnDestroy();
        super.destroy();
        mWindow.clearHeldCellAndJumpStop();
        mViewGroup.removeCallbacks(mRequestLayoutRunnable);
    }

    final boolean isDetached() {
        return mDetached;
    }

    final void markDetached() {
        mDetached = true;
    }

    final boolean hasDrawnCells() {
        return !mCells.isEmpty();
    }

    final boolean hasPendingShelfRestore() {
        return mState.hasPendingRestore();
    }

    final boolean hasExactBreadth() {
        return mMetrics.hasExactBreadth();
    }

    final boolean hasPendingReveal() {
        return mRequests.hasPendingReveal();
    }

    final int passiveEdgeDistancePx(final int adapterDirection) {
        return mPassive.passiveEdgeDistancePx(adapterDirection);
    }

    @Override
    public void listenForDataSetChanges() {
        super.listenForDataSetChanges();
        mRequests.remapReveal(null);
        if (!mDetached) return;
        mDetached = false;
        mUpdates.resetTailFollow();
        if (hasVariableCellMembership()) invalidatePixelIndex();
        mRequests.remapSelection(null);
        mUpdates.remapUpdateTargets(null);
        mFocus.remapShelfFocus(null);
        if (mCells.isEmpty() && (!mAdapterViewManager.isEmpty() || mMetrics.isWrappingBreadth())) {
            requestRelayoutAfterReattach();
        }
    }

    final void requestRelayoutAfterReattach() {
        final View enclosing =
                mHostPort != null ? mHostPort.findEnclosingLayoutPassHostView() : null;
        if (enclosing != null) {
            mViewGroup.forceLayout();
            for (ViewParent parent = mViewGroup.getParent();
                    parent instanceof View && parent != enclosing;
                    parent = parent.getParent()) {
                ((View) parent).forceLayout();
            }
            return;
        }
        requestHostLayout();
    }

    /**
     * Replaces the active adapter and resets layout state for the new data set.
     *
     * @param adapter new adapter, or {@code null}
     */
    public void replaceAdapter(final Adapter adapter) {
        replaceAdapter(adapter, false);
    }

    final boolean replaceAdapter(final Adapter adapter, final boolean preserveRecycledViews) {
        clearPressedView();
        mRequests.clearDeferredSelection();
        mPrefetch.resetPassiveAndPlannedState();
        mWindow.clearAdmissionMargins();
        cancelReveal();
        final int pendingPosition = mRequests.pendingJumpPosition();
        clearPendingJump();
        invalidatePixelIndex();
        mUpdates.clearUpdateTargets();
        final int swapBefore = mAdapterViewManager.adapterSwapGeneration();
        releaseDrawnCells();
        if (!mAdapterViewManager.isAdapterSwapCurrent(swapBefore)) return false;
        if (!mAdapterViewManager.setAdapter(adapter, preserveRecycledViews)) return false;
        finishDetachedViews();
        mUpdates.resetTailFollow();
        final int selectedPosition = getSelectedPosition();
        final boolean hasSelectedId = hasStableIdAt(selectedPosition);
        mRequests.applySelection(
                selectedPosition,
                hasSelectedId,
                hasSelectedId ? stableIdValueAt(selectedPosition) : 0L);
        if (mAdapterViewManager.isEmpty()) {
            mSnap.clearAlignmentTarget();
            mWindow.resetWindowOrigin();
            if (selectedPosition != INVALID_POSITION) mSelectedPositionManager.setSelectNothing();
            return true;
        }
        final int lastPosition = getAdapterCount() - 1;
        if (selectedPosition > lastPosition) selectPosition(lastPosition);
        if (pendingPosition != INVALID_POSITION) {
            final int clamped = clampToAdapter(pendingPosition);
            mWindow.setStartCellPosition(getCellPosition(clamped));
            mWindow.setOffset(getStartSizePadding());
            if (mSnap.hasExplicitReadingLine()) mSnap.setAlignmentTarget(clamped);
            if (savesItemPositionAnchor()) {
                mUpdates.setUpdateAnchor(new UpdateTarget(clamped, stableIdAt(clamped)));
            }
            if (!mWindow.isStackFromEnd()
                    && !mSnap.hasExplicitReadingLine()
                    && mSnap.needsIncomingViewForRedrawOffset()) {
                mWindow.setFirstLayout(true);
            }
        }
        return true;
    }

    final void configureTailFollow(final int distancePx) {
        mUpdates.configureTailFollow(distancePx);
    }

    final SceneGeometry<Cell> sceneGeometry() {
        return mPassive.sceneGeometry();
    }

    final int sceneAnchor() {
        return mCells.isEmpty() ? INVALID_POSITION : mWindow.startCellPosition();
    }

    final long sceneAnchorStart() {
        return (long) mWindow.offset() - getStartSizePadding();
    }

    final SnapAlignment sceneSnapAlignment() {
        return mSnap.alignment();
    }

    final SnapPosition sceneAlignment() {
        final SnapPosition snap = getEffectiveSnapPosition();
        return isSnapToPosition() && snap != SnapPosition.onScreen ? snap : SnapPosition.center;
    }

    final boolean sceneBoundsToContent() {
        return mLayoutManagerAttributes.scrollWithinContent()
                || (mSnap.alignment() == null
                        && getEffectiveSnapPosition() == SnapPosition.onScreen);
    }

    /**
     * Returns a generation token for external scene-extent metadata provided by the adapter.
     *
     * @return metadata generation counter
     */
    protected long sceneHintGeneration() {
        return 0;
    }

    /**
     * Notifies subclasses at the start of a scene-geometry frame before cached extents are read.
     */
    protected void beginSceneGeometryFrame() {}

    /**
     * Returns whether this layout manager currently owns a scene-geometry tracker.
     *
     * @return {@code true} when a scene geometry instance has been created
     */
    protected final boolean hasSceneGeometry() {
        return mPassive.hasSceneGeometry();
    }

    /**
     * Returns whether the pixel index cached by scene geometry remains current for reuse across
     * frames without re-preparing it.
     *
     * @return {@code true} when the active pixel index is still valid
     */
    protected boolean isScenePixelIndexCurrent() {
        return measuredIndexIsValid();
    }

    /** Notifies any attached scene geometry that the layout's pixel index has been invalidated. */
    protected final void invalidateScenePixelIndex() {
        mPassive.invalidateScenePixelIndex();
    }

    /**
     * Reports to any attached scene geometry that a measured extent disagreed with the pixel index.
     */
    protected final void reportScenePixelIndexDisagreed() {
        mPassive.reportScenePixelIndexDisagreed();
    }

    /** Notifies any attached scene geometry that layout structure or configuration changed. */
    protected final void reconfigureSceneGeometry() {
        mPassive.reconfigureSceneGeometry();
    }

    /**
     * Returns the monotonic count of passive scene clears performed on this layout manager.
     *
     * @return passive scene clear counter
     */
    protected final int passiveClearCount() {
        return mPassive.passiveClearCount();
    }

    /**
     * Returns whether an active viewport synchronization pass still matches the original binding
     * generation, passive clear count, and attached host.
     *
     * @param expectedBindingGeneration binding generation captured when the pass started
     * @param expectedPassiveClearCount passive clear count captured when the pass started
     * @return {@code true} when the viewport pass remains valid
     */
    protected final boolean isViewportPassValid(
            final int expectedBindingGeneration, final int expectedPassiveClearCount) {
        return expectedBindingGeneration == bindingGeneration()
                && expectedPassiveClearCount == passiveClearCount()
                && mCellHost != null;
    }

    /**
     * Detaches, if still attached to the host, and recycles or discards a viewport child view after
     * the surrounding pass has been invalidated.
     *
     * @param view viewport child view left behind by an aborted pass
     */
    protected final void releaseSupersededViewportView(final View view) {
        clearPressedView(view);
        if (view.getParent() == mViewGroup) {
            if (mViewGroup instanceof AdapterViewHandler) {
                ((AdapterViewHandler) mViewGroup).removeViewInAdapterView(view);
            } else {
                mViewGroup.removeViewInLayout(view);
            }
        }
        mAdapterViewManager.clearInViewport(view);
        if (mDetached) mAdapterViewManager.discard(view);
        else mAdapterViewManager.recycle(view);
    }

    /**
     * Returns the current binding generation from the adapter view manager.
     *
     * @return binding generation counter
     */
    protected final int bindingGeneration() {
        return mAdapterViewManager.bindingGeneration();
    }

    final Cell drawnScene(final int ordinal) {
        return mPassive.drawnScene(ordinal);
    }

    final int measureScene(final int ordinal) {
        return mPassive.measureScene(ordinal, false);
    }

    /**
     * Returns whether this collection is currently driven passively as a parallax background.
     *
     * @return {@code true} when driven by a parallax host
     */
    protected final boolean isPassive() {
        return mPassive.isPassive();
    }

    final boolean isPassiveSceneIsolated() {
        return mPassive.isPassiveSceneIsolated();
    }

    final void setPassive(final boolean passive) {
        mPassive.setPassive(passive);
    }

    final void clearScene() {
        mPassive.clearScene();
    }

    final void placeScene(
            final AdapterViewHandler host,
            final long occurrence,
            final long start,
            final boolean single,
            final boolean wrap,
            final int line) {
        mPassive.placeScene(host, occurrence, start, single, wrap, line);
    }

    /**
     * Returns the scroll-axis clip start coordinate used for isolated parallax scenes.
     *
     * @return clip start coordinate in pixels
     */
    protected final int sceneClipStart() {
        return mPassive.sceneClipStart();
    }

    /**
     * Returns the scroll-axis clip start used to admit passive parallax children, including any
     * 1-pixel sub-pixel lead expansion.
     *
     * @return passive admission clip start in logical axis pixels
     */
    protected final int passiveSceneClipStart() {
        return mPassive.passiveSceneClipStart();
    }

    final void clipPassiveScene(final Canvas canvas) {
        mPassive.clipPassiveScene(canvas);
    }

    final boolean resolvePassiveSceneClip(final Rect out) {
        return mPassive.resolvePassiveSceneClip(out);
    }

    /**
     * Returns the placed leading coordinate of {@code cell} for parallax scene projection.
     *
     * @param cell laid-out cell
     * @return placed leading coordinate in pixels
     */
    protected int getPlacedSceneStart(final Cell cell) {
        return getCellStart(cell);
    }

    final void notifySceneHost() {
        if (mHostPort != null) mHostPort.sceneDataChanged();
    }

    /**
     * Returns the first adapter position represented by the leading drawn cell.
     *
     * @return first drawn adapter position
     */
    protected final int getFirstDrawnAdapterPosition() {
        return getFirstAdapterPositionInCell(mWindow.startCellPosition());
    }

    /**
     * Releases all drawn and recycled views and rebuilds layout starting at {@code
     * adapterPosition}.
     *
     * @param adapterPosition anchor adapter position for the rebuilt viewport
     */
    protected final void rebuildCellsAt(final int adapterPosition) {
        clearPendingJump();
        releaseDrawnCells();
        mAdapterViewManager.clearRecycledViews();
        mWindow.setStartCellPosition(getCellPosition(adapterPosition));
        mViewGroup.requestLayout();
    }

    /**
     * Returns whether saved instance state should store an item position instead of a cell ordinal.
     *
     * @return {@code true} to save item position anchors
     */
    protected boolean savesItemPositionAnchor() {
        return false;
    }

    /**
     * Whether adapter content changes can move an item to another cell.
     *
     * @return {@code true} if cell membership can change without structural item count changes
     */
    protected boolean hasVariableCellMembership() {
        return false;
    }

    /** Captures anchor and focus targets and releases drawn cells before a grid reflow. */
    protected final void beginGridReflow() {
        mUpdates.beginGridReflow();
    }

    void rememberReflowAnchor(final int position, final int offset) {}

    void discardReflowAnchor() {}

    /** Completes a grid reflow using the previously captured anchor. */
    protected final void endGridReflow() {
        mUpdates.endGridReflow(false);
    }

    /**
     * Completes a grid reflow and optionally recomputes anchor placement for a new layout policy.
     *
     * @param newPolicy {@code true} when a section layout policy changed during reflow
     */
    protected final void endGridReflow(final boolean newPolicy) {
        mUpdates.endGridReflow(newPolicy);
    }

    /**
     * Computes the leading coordinate for a cell revealed at {@code position}.
     *
     * @param position target adapter position
     * @return cell start coordinate in pixels
     */
    protected int revealCellStart(final int position) {
        return policyCellStart(position, 0);
    }

    /**
     * Computes the clamped cell start coordinate placing {@code position} at {@code
     * edgeFromPadding}.
     *
     * @param position target adapter position
     * @param edgeFromPadding signed offset from padded viewport start in pixels
     * @return cell start coordinate in pixels
     */
    protected int policyCellStart(final int position, final int edgeFromPadding) {
        return drawingCoordinate(cellStartForEdge(position, edgeFromPadding));
    }

    /**
     * Computes the unclamped cell start coordinate placing {@code position} at {@code
     * edgeFromPadding}.
     *
     * @param position target adapter position
     * @param edgeFromPadding signed offset from padded viewport start in pixels
     * @return unclamped cell start coordinate in pixels
     */
    protected long cellStartForEdge(final int position, final int edgeFromPadding) {
        return (long) getStartSizePadding() + edgeFromPadding;
    }

    /**
     * Logical trailing edge of the real target inside its cell, before the cell is placed.
     *
     * @param position adapter item position
     * @return trailing edge offset inside its cell in pixels
     */
    protected int itemEndInCell(final int position) {
        final int ordinal = getCellPosition(position);
        final int first = getFirstAdapterPositionInCell(ordinal);
        if (!mCells.isEmpty()) {
            final long index = mSnap.getCellIndexOf(ordinal);
            if (mSnap.isDrawn(index)) return memberEnd(mCells.get((int) index), position - first);
        }
        final int generation = bindingGeneration();
        final Cell probe = getLayoutCell(first);
        final int end = memberEnd(probe, position - first);
        for (int index = 0; index < getCellViewCount(probe); index++) {
            mAdapterViewManager.recycleMeasured(getCellView(probe, index), generation);
        }
        retireCell(probe);
        return end;
    }

    /**
     * Returns the cell-local trailing edge of the member at {@code index}.
     *
     * @param cell laid-out or probed cell
     * @param index member index within {@code cell}
     * @return trailing edge offset in pixels
     */
    protected int memberEnd(final Cell cell, final int index) {
        return getViewSize(getCellView(cell, index));
    }

    static int drawingCoordinate(final long value) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    /**
     * Returns whether a section heading retains its edge when anchoring on {@code body}.
     *
     * @param heading heading adapter position
     * @param edge previous heading edge offset in pixels
     * @param body body adapter position
     * @param bodyStart candidate body cell start coordinate in pixels
     * @return {@code true} if the heading stays anchored without shifting
     */
    protected boolean headingKeepsEdge(
            final int heading, final int edge, final int body, final int bodyStart) {
        return false;
    }

    /**
     * Returns whether {@code view} or any descendant currently holds accessibility focus.
     *
     * @param view root view to inspect
     * @return {@code true} if accessibility focus resides inside {@code view}
     */
    protected static boolean hasAccessibilityFocus(final View view) {
        return RuntimeLayoutAnchor.focusedDescendant(view) != null;
    }

    int preferredAnchorCellIndex() {
        return INVALID_POSITION;
    }

    final boolean visibleGridDescendant(final View row, final View descendant) {
        return mUpdates.visibleGridDescendant(row, descendant);
    }

    final boolean gridRectIntersectsViewport(
            final int left, final int top, final int right, final int bottom) {
        return mUpdates.gridRectIntersectsViewport(left, top, right, bottom);
    }

    /**
     * Records host measure specifications and re-measures drawn cells.
     *
     * @param viewGroup host collection view
     * @param widthMeasureSpec host width measure specification
     * @param heightMeasureSpec host height measure specification
     */
    public void measure(
            final ViewGroup viewGroup, final int widthMeasureSpec, final int heightMeasureSpec) {
        mWindow.resolveLogicalDirection();
        mPassive.onMeasured();
        if (!isPassive()) mState.restoreWhenDataArrives();
        final int previousWidthSpec = mWidthMeasureSpec;
        final int previousHeightSpec = mHeightMeasureSpec;
        mWidthMeasureSpec = widthMeasureSpec;
        mHeightMeasureSpec = heightMeasureSpec;
        final boolean specsUnchanged =
                widthMeasureSpec == previousWidthSpec && heightMeasureSpec == previousHeightSpec;
        if (specsUnchanged && pendingJumpReplacesCells()) return;
        final int generation = bindingGeneration();
        final int clearCount = passiveClearCount();
        for (int index = 0; index < mCells.size(); index++) {
            measure(mCells.get(index), viewGroup);
            if (generation != bindingGeneration() || clearCount != passiveClearCount()) return;
        }
    }

    final boolean pendingJumpReplacesCells() {
        return mRequests.pendingJumpReplacesCells();
    }

    /**
     * Resolves the host's breadth dimension for {@code WRAP_CONTENT} or exact measurement.
     *
     * @param viewGroup host collection view
     * @param breadthMeasureSpec breadth-axis measure specification
     * @return resolved breadth in pixels
     */
    public int measureBreadth(final ViewGroup viewGroup, final int breadthMeasureSpec) {
        return mMetrics.measureBreadth(viewGroup, breadthMeasureSpec);
    }

    /** Requests a fresh traversal after the current measure or layout has returned. */
    protected final void postRequestLayout() {
        mViewGroup.post(mRequestLayoutRunnable);
    }

    final int getStartCellPositionToDraw() {
        return mWindow.getStartCellPositionToDraw();
    }

    final void recycleViews(final Cell cell) {
        for (int viewIndex = getCellViewCount(cell) - 1; viewIndex >= 0; viewIndex--) {
            final View view = getCellView(cell, viewIndex);
            if (mAttachmentMeasurer != null && view.getParent() == mViewGroup) {
                releaseSupersededViewportView(view);
            } else {
                mAdapterViewManager.recycle(view);
            }
        }
        retireCell(cell);
    }

    final void retireCell(final Cell cell) {
        mWindow.clearHeldCellIfSame(cell);
        recycleCellContainer(cell);
    }

    /**
     * Recycles a retired or discarded cell container after its child views have been detached or
     * recycled.
     *
     * @param cell cell container to recycle
     */
    protected void recycleCellContainer(final Cell cell) {}

    /** Releases any pooled cell containers when the layout manager is detached from its window. */
    protected void clearCellContainerPool() {}

    /**
     * Returns the child view at the trailing edge of {@code cell}.
     *
     * @param cell layout cell
     * @return trailing child view, or {@code null}
     */
    public abstract View getLastView(final Cell cell);

    /**
     * Returns the representative child view of {@code cell}.
     *
     * @param cell layout cell
     * @return representative child view, or {@code null}
     */
    public abstract View getView(final Cell cell);

    /**
     * Returns the child view at the leading edge of {@code cell}.
     *
     * @param cell layout cell
     * @return leading child view, or {@code null}
     */
    public abstract View getFirstView(final Cell cell);

    /**
     * Returns the leading edge coordinate of {@code cell} along the scroll axis.
     *
     * @param cell laid-out cell
     * @return leading coordinate in pixels
     */
    public abstract int getCellStart(final Cell cell);

    /**
     * Returns the trailing edge coordinate of {@code cell} along the scroll axis.
     *
     * @param cell laid-out cell
     * @return trailing coordinate in pixels
     */
    public abstract int getCellEnd(final Cell cell);

    /**
     * Returns the measured extent of {@code cell} along the scroll axis.
     *
     * @param cell layout cell
     * @return cell size in pixels
     */
    public abstract int getCellSize(final Cell cell);

    /**
     * Returns the measured extent of {@code cell} perpendicular to the scroll axis.
     *
     * @param cell layout cell
     * @return cell breadth in pixels
     */
    public abstract int getCellBreadth(final Cell cell);

    /**
     * Returns all child views currently owned by {@code cell}.
     *
     * @param cell layout cell
     * @return list of child views
     */
    public abstract List<View> getViews(final Cell cell);

    /**
     * Returns the number of child views currently owned by {@code cell}.
     *
     * @param cell layout cell
     * @return child view count
     */
    public abstract int getCellViewCount(final Cell cell);

    /**
     * Returns the child view at {@code viewIndex} within {@code cell}.
     *
     * @param cell layout cell
     * @param viewIndex zero-based child index inside {@code cell}
     * @return child view
     */
    public abstract View getCellView(final Cell cell, final int viewIndex);

    /**
     * Builds and binds a cell starting at {@code adapterPosition}.
     *
     * @param adapterPosition first adapter position in the cell
     * @return newly created cell
     */
    protected abstract Cell getCell(final int adapterPosition);

    /**
     * Builds the logical cell used by fill, which may start without attached children.
     *
     * @param firstPosition first adapter position in the cell
     * @return logical layout cell
     */
    protected Cell getLayoutCell(final int firstPosition) {
        return getCell(firstPosition);
    }

    /**
     * Returns whether this layout materializes individual intersecting tiles on demand.
     *
     * @return {@code true} when viewport tile virtualization is active
     */
    protected boolean usesViewportTiles() {
        return false;
    }

    /**
     * Materializes any visible children that are represented by logical geometry.
     *
     * @param viewportEnd exclusive trailing viewport coordinate in pixels
     */
    protected void synchronizeViewportChildren(final int viewportEnd) {}

    /**
     * Attaches a materialized viewport child view and records its adapter position.
     *
     * @param view bound child view
     * @param position adapter item position
     * @param index child insertion index in the host, or {@code -1} to append
     */
    protected final void attachViewportView(final View view, final int position, final int index) {
        final boolean tracked = mAdapterViewManager.isAttached(view);
        final int generation = bindingGeneration();
        final int clearCount = passiveClearCount();
        final AdapterViewHandler host = mCellHost;
        host.addViewInAdapterView(view, index, view.getLayoutParams());
        final boolean parentValid =
                mHostPort == null || host != mViewGroup || view.getParent() == mViewGroup;
        if (parentValid
                && generation == bindingGeneration()
                && clearCount == passiveClearCount()
                && mCellHost == host
                && (!tracked || mAdapterViewManager.isAttached(view))) {
            mAdapterViewManager.markInViewport(view, position);
        }
    }

    /**
     * Detaches a viewport child view and returns it to the detached recycle pool.
     *
     * @param view attached child view
     */
    protected final void detachViewportView(final View view) {
        final AdapterViewHandler host = mCellHost;
        final int generation = bindingGeneration();
        final boolean keepTemporarily =
                isPassive()
                        ? mAdapterViewManager.canReuseInPass(view)
                        : mAdapterViewManager.canCacheDetached(view);
        detachOrRemoveOutgoingView(host, view, keepTemporarily, RemovalReason.SCROLL_OFF);
        if (generation == bindingGeneration()) {
            mAdapterViewManager.clearInViewport(view);
            mAdapterViewManager.recycleDetached(view);
        } else {
            recycleSupersededView(host, view, generation);
        }
    }

    /**
     * Detaches an outgoing viewport child view and releases it into outgoing recycling.
     *
     * @param view attached outgoing child view
     */
    protected final void releaseViewportView(final View view) {
        final AdapterViewHandler host = mCellHost;
        final int generation = bindingGeneration();
        detachOrRemoveOutgoingView(
                host, view, mAdapterViewManager.canCacheOutgoing(view), RemovalReason.DISCARD);
        if (generation == bindingGeneration()) {
            mAdapterViewManager.clearInViewport(view);
            mAdapterViewManager.recycleOutgoing(view);
        } else {
            recycleSupersededView(host, view, generation);
        }
    }

    /** Drops exact size metadata when the lifetime or contents of the adapter change. */
    protected void invalidatePixelIndex() {
        invalidateScenePixelIndex();
    }

    /**
     * Updates cached geometry after {@code insertedCount} items were prepended at index {@code 0}.
     *
     * @param insertedCount positive number of prepended items
     * @return {@code true} if drawn rows must be regrouped
     */
    protected boolean onItemsPrependedGeometry(final int insertedCount) {
        return invalidateItemGeometry(0, insertedCount, true);
    }

    /**
     * Invalidates geometry affected by an adapter update range.
     *
     * @param firstPosition first affected position
     * @param endPosition exclusive end affected position
     * @param structureChanged {@code true} when item count or ordering changed
     * @return {@code true} if drawn rows must be regrouped
     */
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        invalidatePixelIndex();
        return false;
    }

    /**
     * Prepares an O(1) or O(log N) pixel index for disjoint seeks and exact scroll offsets.
     *
     * @return {@code true} when a pixel index is ready
     */
    protected boolean preparePixelIndex() {
        return false;
    }

    /**
     * Returns whether the active pixel index can supply total content extent in O(1).
     *
     * @return {@code true} when total extent is directly available
     */
    protected boolean hasFastTotalExtent() {
        return preparePixelIndex();
    }

    /**
     * Prepares a finite disjoint seek in the requested direction.
     *
     * @param prepend {@code true} when seeking backward
     * @return {@code true} if indexed seeking is ready
     */
    protected boolean prepareFiniteSeek(final boolean prepend) {
        return preparePixelIndex();
    }

    /** Restores state after an aborted finite disjoint seek. */
    protected void abortFiniteSeek() {
        finishFiniteSeek();
    }

    /** Releases transient state after completing a finite disjoint seek. */
    protected void finishFiniteSeek() {}

    /**
     * Notifies subclasses that an indexed disjoint seek has begun.
     *
     * @param sourceCell starting cell ordinal
     * @param destinationCell target cell ordinal
     * @param clamped {@code true} if overshoot was clamped to an endpoint
     */
    protected void beginIndexedSeek(
            final int sourceCell, final int destinationCell, final boolean clamped) {}

    /**
     * Returns whether newly measured rows during an indexed seek require re-seeking.
     *
     * @return {@code true} to re-seek the disjoint window
     */
    protected boolean indexedSeekNeedsReseek() {
        return false;
    }

    /** Marks the active indexed seek as failed so layout falls back to linear walking. */
    protected void failIndexedSeek() {}

    /**
     * Returns the cumulative pixel start coordinate of {@code cellPosition}, or {@code -1}.
     *
     * @param cellPosition cell ordinal
     * @return pixel start offset, or {@code -1} when unavailable
     */
    protected long getIndexedCellStart(final int cellPosition) {
        return -1L;
    }

    /**
     * Returns the first adapter position represented by {@code cell}.
     *
     * @param cell drawn cell
     * @return first adapter position in {@code cell}
     */
    public int getFirstPositionInDrawnCell(final Cell cell) {
        final View view = getFirstAdapterPositionView(cell);
        return view == null ? INVALID_POSITION : getPosition(view);
    }

    /**
     * Returns the last adapter position represented by {@code cell}.
     *
     * @param cell drawn cell
     * @return last adapter position in {@code cell}
     */
    public int getLastPositionInDrawnCell(final Cell cell) {
        final View view = getLastAdapterPositionView(cell);
        return view == null ? INVALID_POSITION : getPosition(view);
    }

    /**
     * Returns the representative adapter position of {@code cell} for selection and snap queries.
     *
     * @param cell drawn cell
     * @return representative adapter position
     */
    protected int getRepresentativePosition(final Cell cell) {
        return getFirstPositionInDrawnCell(cell);
    }

    /**
     * Returns the stable ID of the anchor item inside {@code cell}, or {@code null}.
     *
     * @param cell drawn cell
     * @return stable ID, or {@code null}
     */
    protected Long getAnchorId(final Cell cell) {
        return mAdapterViewManager.getBoundId(getFirstAdapterPositionView(cell));
    }

    /**
     * Returns the adapter position whose focus should be restored after layout, or {@link
     * #INVALID_POSITION}.
     *
     * @return adapter position pending focus restore
     */
    protected final int getFocusPositionToRestore() {
        return mFocus.getFocusPositionToRestore();
    }

    /**
     * Returns whether the adapter has a stable ID for {@code position}.
     *
     * @param position adapter item position
     * @return {@code true} when a stable ID is available
     */
    protected final boolean hasStableIdAt(final int position) {
        return mAdapterViewManager.hasStableIdAt(position);
    }

    /**
     * Returns the primitive stable ID at {@code position}.
     *
     * @param position adapter item position
     * @return stable item ID
     */
    protected final long stableIdValueAt(final int position) {
        return mAdapterViewManager.stableIdValueAt(position);
    }

    /**
     * Returns the boxed stable ID at {@code position}, or {@code null}.
     *
     * @param position adapter item position
     * @return boxed stable ID, or {@code null}
     */
    protected final Long stableIdAt(final int position) {
        return mAdapterViewManager.stableIdAt(position);
    }

    /**
     * Positions child views owned by {@code cell} within {@code [cellStart, cellEnd]}.
     *
     * @param cell cell to lay out
     * @param cellStart leading coordinate in pixels
     * @param cellEnd trailing coordinate in pixels
     * @param firstAdapterPositionInCell first adapter position inside {@code cell}
     * @param breadth available breadth in pixels
     * @param cellSpacing spacing between cells in pixels
     */
    public abstract void layoutCell(
            final Cell cell,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing);

    /**
     * Measures child views owned by {@code cell}.
     *
     * @param cell cell to measure
     * @param viewGroup host collection view
     */
    public abstract void measure(final Cell cell, final ViewGroup viewGroup);

    /**
     * Returns the view for the highest adapter position inside {@code cell}.
     *
     * @param cell layout cell
     * @return last adapter-position view, or {@code null}
     */
    public abstract View getLastAdapterPositionView(final Cell cell);

    /**
     * Returns the view for the lowest adapter position inside {@code cell}.
     *
     * @param cell layout cell
     * @return first adapter-position view, or {@code null}
     */
    public abstract View getFirstAdapterPositionView(final Cell cell);

    /**
     * Returns the total number of cells for the current adapter.
     *
     * @return cell count
     */
    protected abstract int getCellCount();

    /**
     * Returns the maximum child height measure size for {@code position}.
     *
     * @param position adapter position
     * @return height size in pixels
     */
    protected abstract int getChildHeightMeasureSpecSize(final int position);

    /**
     * Returns the maximum child width measure size for {@code position}.
     *
     * @param position adapter position
     * @return width size in pixels
     */
    protected abstract int getChildWidthMeasureSpecSize(final int position);

    /**
     * Maps an adapter position to its owning cell ordinal.
     *
     * @param adapterPosition adapter item position
     * @return cell ordinal
     */
    protected abstract int getCellPosition(final int adapterPosition);

    /**
     * Returns the first adapter position belonging to {@code cellPosition}.
     *
     * @param cellPosition cell ordinal
     * @return first adapter position in the cell
     */
    protected abstract int getFirstAdapterPositionInCell(final int cellPosition);

    /**
     * Returns the child insertion index corresponding to {@code drawCellPosition}.
     *
     * @param cells drawn cells list
     * @param drawCellPosition index into {@code cells}
     * @return child view insertion index
     */
    protected abstract int getDrawPosition(final List<Cell> cells, final int drawCellPosition);

    /**
     * Returns the {@link android.view.View.MeasureSpec} mode for child widths.
     *
     * @return width measure spec mode
     */
    protected abstract int getChildWidthMeasureSpecMode();

    /**
     * Returns the {@link android.view.View.MeasureSpec} mode for child heights.
     *
     * @return height measure spec mode
     */
    protected abstract int getChildHeightMeasureSpecMode();

    /**
     * Performs a full layout pass positioning cells for {@code animation}.
     *
     * @param adapterViewHandler host attachment/removal handler
     * @param animation current frame animation descriptor
     * @param left host left bound in parent pixels
     * @param top host top bound in parent pixels
     * @param right host right bound in parent pixels
     * @param bottom host bottom bound in parent pixels
     */
    public void layout(
            final AdapterViewHandler adapterViewHandler,
            final Animation animation,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        mWindow.layoutFrame(adapterViewHandler, animation, left, top, right, bottom, false);
    }

    final void layout(
            final AdapterViewHandler adapterViewHandler,
            final Animation animation,
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        if (usesStandardCellLayout()) {
            mWindow.layoutFrame(
                    adapterViewHandler, animation, left, top, right, bottom, movementFrame);
        } else {
            layout(adapterViewHandler, animation, left, top, right, bottom);
        }
    }

    /**
     * Built-in layouts can translate retained cells and append children in adapter order.
     *
     * @return {@code true} when incremental translation layout is supported
     */
    protected boolean usesStandardCellLayout() {
        return false;
    }

    /**
     * Returns the host padding at the logical leading edge of the scroll axis.
     *
     * @return leading scroll-axis padding in pixels
     */
    public int getStartSizePadding() {
        return scrollPadding(!mScrollDirectionManager.reversed());
    }

    /**
     * Returns the host padding at the logical trailing edge of the scroll axis.
     *
     * @return trailing scroll-axis padding in pixels
     */
    public int getEndSizePadding() {
        return scrollPadding(mScrollDirectionManager.reversed());
    }

    private int scrollPadding(final boolean leading) {
        if (isVerticalScroll()) {
            return leading ? mViewGroup.getPaddingTop() : mViewGroup.getPaddingBottom();
        }
        return leading ? mViewGroup.getPaddingLeft() : mViewGroup.getPaddingRight();
    }

    /**
     * Returns the host padding at the start edge perpendicular to the scroll axis.
     *
     * @return leading breadth-axis padding in pixels
     */
    public int getStartBreadthPadding() {
        return isVerticalScroll() ? mViewGroup.getPaddingLeft() : mViewGroup.getPaddingTop();
    }

    /**
     * Returns the host padding at the end edge perpendicular to the scroll axis.
     *
     * @return trailing breadth-axis padding in pixels
     */
    public int getEndBreadthPadding() {
        return isVerticalScroll() ? mViewGroup.getPaddingRight() : mViewGroup.getPaddingBottom();
    }

    final boolean isAFingerDown() {
        return mAnimationStoppedListener != null && mAnimationStoppedListener.isAFingerDown();
    }

    /**
     * Initializes pager fling state for a new animation sequence before computing page distance.
     *
     * @param animation animation sequence initiating the page fling
     */
    protected final void preparePageFling(final Animation animation) {
        mWindow.preparePageFling(animation);
    }

    /**
     * Computes forward and backward page jump distances from the cell closest to the snap target.
     *
     * @param size padded viewport size in pixels
     */
    protected void setViewPageDistances(final int size) {
        mSnap.setViewPageDistances(size);
    }

    /**
     * Computes the unbounded snap translation for {@code cell}.
     *
     * @param size padded viewport size in pixels
     * @param cell target cell
     * @return signed translation in pixels
     */
    protected int getSnapDisplacement(final int size, final Cell cell) {
        return mSnap.getSnapDisplacement(size, cell);
    }

    /**
     * Returns the leading coordinate of the drawn cell at {@code cellIndex}, extrapolating when
     * {@code cellIndex} falls outside the currently drawn window.
     *
     * @param cellIndex cell index relative to {@link #mCells}
     * @return leading coordinate in pixels
     */
    public int getCellStartAtIndex(final long cellIndex) {
        return mSnap.getCellStartAtIndex(cellIndex);
    }

    /**
     * Extrapolates a cell start coordinate before the leading drawn cell.
     *
     * @param cellIndex negative cell index relative to {@link #mCells}
     * @return extrapolated leading coordinate in pixels
     */
    protected int getCellStartExtrapolatedBeforeFirst(final long cellIndex) {
        return mSnap.getCellStartExtrapolatedBeforeFirst(cellIndex);
    }

    /**
     * Extrapolates a cell start coordinate beyond the trailing drawn cell.
     *
     * @param cellIndex cell index past the end of {@link #mCells}
     * @return extrapolated leading coordinate in pixels
     */
    protected int getCellStartExtrapolatedAfterLast(final long cellIndex) {
        return mSnap.getCellStartExtrapolatedAfterLast(cellIndex);
    }

    final boolean canIndexPixelMovement() {
        return usesSpatialPlacement() || preparePixelIndex();
    }

    long exactScrollOffset() {
        return mMetrics.exactScrollOffset();
    }

    final int currentScrollItem() {
        return mMetrics.currentScrollItem();
    }

    final void initializeCellOrder(
            final boolean reverse, final boolean logical, final boolean stackFromEnd) {
        mWindow.initializeCellOrder(reverse, logical, stackFromEnd);
    }

    final void setUseLogicalDirection(final boolean enabled) {
        mWindow.setUseLogicalDirection(enabled);
    }

    boolean logicalRtl() {
        return mWindow.logicalRtl();
    }

    final void setReverseLayout(final boolean reversed) {
        mWindow.setReverseLayout(reversed);
    }

    final void setStackFromEnd(final boolean enabled) {
        mWindow.setStackFromEnd(enabled);
    }

    final int axisDelta(final int distance) {
        return mScrollDirectionManager.delta(distance);
    }

    final void alignCircularItems() {
        mSnap.alignCircularItems();
    }

    /**
     * Resolves the active {@link SnapPosition} after accounting for circularity and reversed order.
     *
     * @return effective snap position
     */
    protected final SnapPosition getEffectiveSnapPosition() {
        return mSnap.getEffectiveSnapPosition();
    }

    /**
     * Returns the combined scroll-axis extent of all currently drawn cells, including spacing.
     *
     * @return total drawn cell size in pixels
     */
    public int getCellSizeTotal() {
        int viewSizeTotal = 0;
        for (int i = 0; i < mCells.size(); i++) viewSizeTotal += getCellSize(mCells.get(i));
        return viewSizeTotal + Math.max(0, mCells.size() - 1) * getCellSpacing();
    }

    /**
     * Returns the orientation helper mapping logical scroll coordinates to physical view bounds.
     *
     * @return scroll direction manager
     */
    protected final ScrollDirectionManager getScrollDirectionManager() {
        return mScrollDirectionManager;
    }

    /**
     * Returns the signed pixel displacement applied during the most recent layout frame.
     *
     * @return frame displacement in pixels
     */
    protected final int getFrameDisplacement() {
        return mWindow.frameDisplacement();
    }

    boolean isCircular() {
        return mLayoutManagerAttributes.isCircularScroll();
    }

    int accessibilityForwardDirection() {
        return axisDelta(1);
    }

    boolean canScrollForInput(final int direction) {
        return mMetrics.canScrollForInput(direction);
    }

    final void setDragAdmissionMargins(final int leadingMargin, final int trailingMargin) {
        mWindow.setDragAdmissionMargins(leadingMargin, trailingMargin);
    }

    final boolean hasDragAdmissionMargins() {
        return mWindow.hasDragAdmissionMargins();
    }

    /**
     * Returns the leading logical drag-admission guard margin in pixels.
     *
     * @return non-negative leading guard margin in pixels
     */
    protected final int leadingAdmissionMargin() {
        return mWindow.leadingAdmissionMargin();
    }

    /**
     * Returns the trailing logical drag-admission guard margin in pixels.
     *
     * @return non-negative trailing guard margin in pixels
     */
    protected final int trailingAdmissionMargin() {
        return mWindow.trailingAdmissionMargin();
    }

    int getRemainingDragHeadroomPx(final int physicalDirection) {
        return mMetrics.getRemainingDragHeadroomPx(physicalDirection);
    }

    final int getRemainingDragHeadroomPxForStaging(
            final int physicalDirection, final int animationId) {
        return mMetrics.getRemainingDragHeadroomPxForStaging(physicalDirection, animationId);
    }

    /**
     * Returns the number of breadth units spanned by the cell at {@code cell}.
     *
     * @param cell cell ordinal
     * @return breadth unit count
     */
    protected int getCellBreadthUnits(final int cell) {
        return getCollectionBreadth();
    }

    /**
     * Draws section background or overlay decorations onto {@code canvas}.
     *
     * @param canvas target host canvas
     * @param overlay {@code true} for overlay pass, {@code false} for background pass
     */
    protected void drawSectionDecorations(final Canvas canvas, final boolean overlay) {}

    /**
     * Draws section background or overlay decorations onto {@code canvas} with optional sub-pixel
     * canvas translation aligned to moving cells.
     *
     * @param canvas target host canvas
     * @param overlay {@code true} for overlay pass, {@code false} for background pass
     * @param subpixelDx horizontal sub-pixel residual in pixels
     * @param subpixelDy vertical sub-pixel residual in pixels
     * @param stationaryPinnedHeading {@code true} when a pinned heading is held stationary at the
     *     padding edge
     */
    protected void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final boolean stationaryPinnedHeading) {
        drawSectionDecorations(canvas, overlay);
    }

    /**
     * Draws section background or overlay decorations onto {@code canvas} with optional canvas
     * translation aligned to moving cells and an explicit physical translation for any pinned
     * heading.
     *
     * @param canvas target host canvas
     * @param overlay {@code true} for overlay pass, {@code false} for background pass
     * @param subpixelDx horizontal canvas translation in pixels
     * @param subpixelDy vertical canvas translation in pixels
     * @param pinnedHeadingDelta signed physical translation in pixels applied to the pinned heading
     */
    protected void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final float pinnedHeadingDelta) {
        drawSectionDecorations(canvas, overlay, subpixelDx, subpixelDy, pinnedHeadingDelta == 0f);
    }

    /**
     * Returns the signed physical translation along the active scroll axis to apply to the pinned
     * heading when scrolling content is translated by {@code renderOffset}.
     *
     * @param renderOffset signed physical canvas translation in pixels applied to scrolling cells
     * @return signed physical canvas translation in pixels for the pinned heading
     */
    protected float getPinnedHeadingVisualDelta(final float renderOffset) {
        return isPinnedHeadingStationary() ? 0f : renderOffset;
    }

    /**
     * Returns whether the currently pinned section heading is held stationary at the viewport edge
     * rather than being pushed off-screen by an incoming section.
     *
     * @return {@code true} when a pinned heading is stationary at the start padding edge
     */
    protected boolean isPinnedHeadingStationary() {
        return false;
    }

    /**
     * Returns whether the host may apply sub-pixel canvas translation to children during motion.
     *
     * @return {@code true} by default; {@code false} for layouts with non-linear per-child masks
     */
    protected boolean supportsSubpixelCanvasTranslation() {
        return true;
    }

    /**
     * Consumes and reports whether section decorations require a parent redraw after the latest
     * layout frame.
     *
     * @return {@code true} if the host must invalidate to redraw or clear section decorations
     */
    protected boolean consumeSectionDecorationRedraw() {
        return false;
    }

    /**
     * Returns whether any section decorations are currently visible in the viewport.
     *
     * @return {@code true} when visible section decorations require repainting during scrolling
     */
    protected boolean hasVisibleSectionDecorations() {
        return false;
    }

    /**
     * Returns the currently pinned section heading view, if any.
     *
     * @return pinned heading view, or {@code null}
     */
    protected View getPinnedHeading() {
        return null;
    }

    /**
     * Returns the child index to draw at {@code drawingPosition} when custom child drawing order is
     * enabled on the host collection view.
     *
     * @param childCount total number of attached host children
     * @param drawingPosition zero-based paint position in {@code [0, childCount)}
     * @return index of the child view to draw at {@code drawingPosition}
     */
    protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        return drawingPosition;
    }

    /**
     * Enables or disables custom child drawing order on the host collection view when supported.
     *
     * @param enabled {@code true} to route paint and touch order through {@link
     *     #getChildDrawingOrder(int, int)}, {@code false} to restore default child order
     */
    protected final void setHostChildrenDrawingOrderEnabled(final boolean enabled) {
        if (mHostPort != null) mHostPort.setChildrenDrawingOrderEnabledForLayout(enabled);
    }

    /**
     * Returns whether {@code view} is currently attached to the view manager, does not request
     * layout, and has already been measured for the supplied host measure specifications.
     *
     * @param view child view to inspect
     * @param widthMeasureSpec host width measure specification
     * @param heightMeasureSpec host height measure specification
     * @return {@code true} when {@code view}'s cached measurement matches the supplied specs
     */
    protected final boolean isChildMeasuredFor(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        return mAdapterViewManager.isMeasuredFor(view, widthMeasureSpec, heightMeasureSpec);
    }

    /**
     * Returns whether the item at {@code position} represents a section heading for accessibility.
     *
     * @param position adapter item position
     * @return {@code true} when {@code position} is a heading
     */
    protected boolean isCollectionHeading(final int position) {
        return false;
    }

    /**
     * Returns the total column or row lane count reported in accessibility collection info.
     *
     * @return collection breadth in lanes
     */
    protected int getCollectionBreadth() {
        return 1;
    }

    /**
     * Supplies lane control for a pinch session. The controller requests it only during attachment.
     *
     * @return an adapter for this layout, or {@code null} for a layout with no adjustable lanes
     */
    @Nullable
    protected LaneCountAdjustable createLaneCountAdjuster() {
        return null;
    }

    /**
     * Returns the pending fixed lane count if changed before the next measure pass, or the resolved
     * lane count otherwise.
     *
     * @return positive lane count
     */
    protected int getRequestedOrResolvedLaneCount() {
        return getCollectionBreadth();
    }

    /**
     * Returns the accessibility line index (row or column) for {@code cell}.
     *
     * @param cell cell ordinal
     * @return line index along the scroll axis
     */
    protected long getCollectionLine(final int cell) {
        return cell;
    }

    /**
     * Writes the accessibility grid bounds of {@code position} within its cell into {@code bounds}.
     *
     * @param position adapter item position
     * @param bounds rectangle populated with cell-local lane and line span
     */
    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        final int cell = getCellPosition(position);
        final int lane = position - getFirstAdapterPositionInCell(cell);
        if (isVerticalScroll()) bounds.set(lane, 0, lane + 1, 1);
        else bounds.set(0, lane, 1, lane + 1);
    }

    final void bringCellIntoLayout(final int position) {
        if (hasPendingJump()) clearPendingJump();
        if (isPositionDrawn(position)) return;
        releaseDrawnCells();
        mWindow.setStartCellPosition(getCellPosition(position));
        mWindow.setOffset(getStartSizePadding());
    }

    int focusScrollDistance(final int target, final View child, final int direction) {
        return 0;
    }

    int adjacentFocusScrollDelta(final ViewGroup host, final int target) {
        return mMetrics.adjacentFocusScrollDelta(host, target);
    }

    final void commitFocusSelection() {
        mRequests.updateDrawnSelection();
        reportTheSelectionAtRest();
    }

    /**
     * Returns the number of cells currently laid out in {@link #mCells}.
     *
     * @return drawn cell count
     */
    protected final int getDrawnCellCount() {
        return mCells.size();
    }

    /**
     * Returns the first adapter position currently intersecting the padded viewport.
     *
     * @return first visible adapter position, or {@link #INVALID_POSITION}
     */
    protected final int getFirstVisibleAdapterPosition() {
        return mMetrics.getFirstVisibleAdapterPosition();
    }

    /**
     * Returns the last adapter position currently intersecting the padded viewport.
     *
     * @return last visible adapter position, or {@link #INVALID_POSITION}
     */
    protected final int getLastVisibleAdapterPosition() {
        return mMetrics.getLastVisibleAdapterPosition();
    }

    /**
     * Returns the number of child views inside the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @return child view count
     */
    protected final int getDrawnCellViewCount(final int cellIndex) {
        return getCellViewCount(mCells.get(cellIndex));
    }

    /**
     * Returns the child view at {@code viewIndex} inside the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @param viewIndex child index within the cell
     * @return child view
     */
    protected final View getDrawnCellView(final int cellIndex, final int viewIndex) {
        return getCellView(mCells.get(cellIndex), viewIndex);
    }

    /**
     * Returns the leading coordinate of the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @return leading coordinate in pixels
     */
    protected final int getDrawnCellStart(final int cellIndex) {
        return getCellStart(mCells.get(cellIndex));
    }

    /**
     * Returns the trailing coordinate of the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @return trailing coordinate in pixels
     */
    protected final int getDrawnCellEnd(final int cellIndex) {
        return getCellEnd(mCells.get(cellIndex));
    }

    /**
     * Returns the midpoint coordinate of {@code cell} along the scroll axis.
     *
     * @param cell laid-out cell
     * @return center coordinate in pixels
     */
    public int getCellCenter(final Cell cell) {
        return (getCellStart(cell) + getCellEnd(cell)) / 2;
    }

    /**
     * Computes the signed translation required to snap the cell containing {@code view}.
     *
     * @param size padded viewport size in pixels
     * @param view drawn child view
     * @return signed snap translation in pixels, or {@code 0} if {@code view} is not drawn
     */
    public int getSnapToPixelDistanceForView(final int size, final View view) {
        return mSnap.getSnapToPixelDistanceForView(size, view);
    }

    final int getTapSnapDistanceForView(final int size, final View view) {
        return mSnap.getTapSnapDistanceForView(size, view);
    }

    final Cell getCellContainingView(final View view) {
        for (int i = 0; i < mCells.size(); i++) {
            final Cell cell = mCells.get(i);
            final int count = getCellViewCount(cell);
            for (int member = 0; member < count; member++) {
                if (getCellView(cell, member) == view) return cell;
            }
        }
        return null;
    }

    /**
     * Returns the current item count of the installed adapter.
     *
     * @return adapter item count
     */
    public int getAdapterCount() {
        return mAdapterViewManager.getAdapterCount();
    }

    /**
     * Selects the anchor cell whose leading edge should remain fixed when earlier rows resize.
     *
     * @param viewportEnd exclusive trailing viewport coordinate in pixels
     * @return anchor cell, or {@code null} to keep the window start unchanged
     */
    protected Cell readingRow(final int viewportEnd) {
        return null;
    }

    /**
     * Translates all child views in {@code cell} by {@code displacement} pixels along the scroll
     * axis.
     *
     * @param cell cell to translate
     * @param displacement signed logical displacement in pixels
     */
    protected void offsetCell(final Cell cell, final int displacement) {
        final int count = getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            mScrollDirectionManager.offsetView(getCellView(cell, index), displacement);
        }
    }

    /**
     * Returns whether the pixel index remains valid after querying cell start coordinates.
     *
     * @return {@code true} when indexed measurements are still consistent
     */
    protected boolean measuredIndexIsValid() {
        return true;
    }

    /**
     * Binary-searches the prepared pixel index for the first cell whose end reaches {@code
     * minimumNextStart}.
     *
     * @param minimumNextStart target cumulative pixel coordinate
     * @param count total number of indexed cells
     * @return matching cell ordinal
     */
    protected int findIndexedCell(final long minimumNextStart, final int count) {
        int low = 0;
        int high = count - 1;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            final long midStart = getIndexedCellStart(mid + 1);
            if (midStart < 0L) break;
            if (midStart < minimumNextStart) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    final boolean hasActiveHost(final int generation) {
        return mCellHost != null && generation == bindingGeneration();
    }

    /**
     * Retains any focused descendants owned by {@code leaving} before the cell is removed.
     *
     * @param leaving cell exiting the visible window
     */
    protected void keepFocusedChildren(final Cell leaving) {}

    /**
     * Returns whether this layout currently holds pinned off-window child views.
     *
     * @return {@code true} when pinned children exist
     */
    protected boolean hasPinnedChildren() {
        return false;
    }

    /** Detaches and recycles any pinned off-window child views. */
    protected void releasePinnedChildren() {}

    /**
     * Re-evaluates pinned children during a row-regrouping update.
     *
     * @param retained currently focused or preserved view, or {@code null}
     */
    protected void regroupPinnedChildren(final View retained) {
        releasePinnedChildren();
    }

    /**
     * Transfers a retained row to the same update scrap as the viewport rows.
     *
     * @return pinned child view transferred to update scrap, or {@code null}
     */
    protected View takePinnedChildForUpdate() {
        return null;
    }

    final int windowCellLimit() {
        if (hasVariableCellMembership() && !isCircular()) return getAdapterCount();
        return getCellCount();
    }

    final boolean collectUpcomingMedia(
            final int direction, final Adapter adapter, final MediaForecastSubscription sink) {
        return mPrefetch.collectUpcomingMedia(direction, adapter, sink);
    }

    /**
     * Returns the default physical scroll direction used for initial media forecasting.
     *
     * @return signed direction ({@code 1} or {@code -1})
     */
    protected int initialMediaDirection() {
        return axisDelta(1);
    }

    /**
     * Selects the next upcoming adapter position for media forecasting.
     *
     * @param displacement signed scroll direction
     * @param end exclusive trailing viewport coordinate in pixels
     * @param previous previously forecast position, or {@link #INVALID_POSITION}
     * @return next forecast adapter position, or {@link #INVALID_POSITION}
     */
    protected int upcomingPosition(final int displacement, final int end, final int previous) {
        if (usesViewportTiles()) {
            return previous == INVALID_POSITION
                    ? findAdjacentPosition(displacement, end, INVALID_POSITION)
                    : findSecondAdjacentPosition(displacement, end, INVALID_POSITION, previous);
        }
        if (previous == INVALID_POSITION) return mPrefetch.adjacentCellPosition(displacement);
        final int cell = getCellPosition(previous);
        if (previous < getLastAdapterPositionInCell(cell)) return previous + 1;
        final int next =
                boundCacheScrollDirection(displacement) > 0
                        ? mWindow.incrementCellPosition(cell)
                        : mWindow.decrementCellPosition(cell);
        return next < 0 || next >= windowCellLimit()
                ? INVALID_POSITION
                : getFirstAdapterPositionInCell(next);
    }

    /**
     * Returns the known target width or height in pixels for a forecast media position.
     *
     * @param position adapter item position
     * @param width {@code true} for width, {@code false} for height
     * @return known pixel dimension, or {@link MediaTarget#UNKNOWN_SIZE}
     */
    protected int mediaDimension(final int position, final boolean width) {
        return MediaTarget.UNKNOWN_SIZE;
    }

    /**
     * Maps a signed scroll displacement to the adapter-position scroll direction for the bound view
     * cache.
     *
     * @param displacement signed frame displacement in pixels
     * @return {@code 1} when advancing toward higher adapter positions, {@code -1} toward lower
     *     positions, or {@code 0} when stationary
     */
    protected int boundCacheScrollDirection(final int displacement) {
        return displacement < 0 ? 1 : displacement > 0 ? -1 : 0;
    }

    /**
     * Synchronizes the bound view cache with an explicit visible adapter-position range for the
     * current frame.
     *
     * @param firstPosition first visible adapter position, or {@link #INVALID_POSITION} when empty
     * @param lastPosition last visible adapter position, or {@link #INVALID_POSITION} when empty
     * @param displacement signed frame displacement in pixels
     * @param viewportEnd exclusive trailing viewport extent in pixels
     */
    protected final void syncBoundCacheViewportRange(
            final int firstPosition,
            final int lastPosition,
            final int displacement,
            final int viewportEnd) {
        mPrefetch.syncBoundCacheViewportRange(
                firstPosition, lastPosition, displacement, viewportEnd);
    }

    final int adjacentPosition(final int displacement) {
        return mPrefetch.adjacentPosition(displacement);
    }

    /**
     * Selects the primary adjacent adapter position to prefetch along {@code displacement}.
     *
     * @param displacement signed scroll displacement
     * @param viewportEnd exclusive trailing viewport coordinate in pixels
     * @param eviction adapter position currently scheduled for cache eviction, or {@link
     *     #INVALID_POSITION}
     * @return candidate adapter position, or {@link #INVALID_POSITION}
     */
    protected int findAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction) {
        return mPrefetch.adjacentCellPosition(displacement);
    }

    /**
     * Selects a second adjacent adapter position to prefetch when prefetch count is two.
     *
     * @param displacement signed scroll displacement
     * @param viewportEnd exclusive trailing viewport coordinate in pixels
     * @param eviction adapter position currently scheduled for cache eviction, or {@link
     *     #INVALID_POSITION}
     * @param first first prefetch candidate position
     * @return second candidate adapter position, or {@link #INVALID_POSITION}
     */
    protected int findSecondAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction, final int first) {
        return INVALID_POSITION;
    }

    final void setDisplayListWarmupEnabled(final boolean enabled) {
        mPrefetch.setDisplayListWarmupEnabled(enabled);
    }

    final void setSettlingLandingZone(final int first, final int last) {
        mPrefetch.setSettlingLandingZone(first, last);
    }

    final void clearSettlingLandingZone() {
        mPrefetch.clearSettlingLandingZone();
    }

    final void setPlannedCandidates(final ScrollTrajectoryPredictor predictor) {
        mPrefetch.setPlannedCandidates(predictor);
    }

    final void clearPlannedCandidates() {
        mPrefetch.clearPlannedCandidates();
    }

    final void setPassivePrefetchScenes(
            final int[] scenes, final int count, final int imminentCount) {
        mPrefetch.setPassivePrefetchScenes(scenes, count, imminentCount);
    }

    final void clearPassivePrefetchScenes() {
        mPrefetch.clearPassivePrefetchScenes();
    }

    final int physicalToAdapterDirection(final double physicalDelta) {
        if (physicalDelta == 0.0 || Double.isNaN(physicalDelta)) return 0;
        return boundCacheScrollDirection(axisDelta(physicalDelta > 0.0 ? 1 : -1));
    }

    /**
     * Resolves the inclusive adapter position span currently intersecting the padded viewport.
     *
     * @param outFirstLast two-element scratch array populated with {@code [first, last]}
     * @return {@code true} when a valid visible position span was resolved
     */
    protected boolean resolveVisibleRange(final int[] outFirstLast) {
        return mPrefetch.resolveVisibleRange(outFirstLast);
    }

    final boolean isPositionMaterialized(final int position) {
        return usesViewportTiles()
                ? getViewForPosition(position) != null
                : isPositionDrawn(position);
    }

    /**
     * Estimates the average scroll-axis pixel extent per adapter item using currently drawn cells.
     *
     * @return positive estimated extent in pixels per adapter item, or {@code 0} when unavailable
     */
    protected int estimateAverageItemExtent() {
        return mPrefetch.estimateAverageItemExtent();
    }

    /**
     * Resolves the inclusive adapter position range intersecting a content-relative pixel interval
     * {@code [startDeltaPx, endDeltaPx]} measured from the current padded leading viewport edge.
     *
     * @param startDeltaPx inclusive start offset from the padded leading viewport edge in pixels
     * @param endDeltaPx exclusive end offset from the padded leading viewport edge in pixels
     * @param viewportSize padded viewport extent along the scroll axis in pixels
     * @param outFirstLast two-element scratch array populated with {@code [first, last]}
     * @return {@code true} when a valid non-empty position range was resolved
     */
    protected boolean resolvePixelRange(
            final long startDeltaPx,
            final long endDeltaPx,
            final int viewportSize,
            final int[] outFirstLast) {
        return mPrefetch.resolvePixelRange(startDeltaPx, endDeltaPx, outFirstLast);
    }

    /**
     * Maps a raw cell ordinal interval {@code [rawFirstCell, rawLastCell]} to inclusive adapter
     * positions in {@code outFirstLast}.
     *
     * @param rawFirstCell raw starting cell ordinal
     * @param rawLastCell raw ending cell ordinal
     * @param cellCount total cell count
     * @param adapterCount total adapter item count
     * @param outFirstLast two-element scratch array populated with {@code [first, last]}
     * @return {@code true} when a valid non-empty range was written
     */
    protected final boolean resolveCellIntervalToPositions(
            final long rawFirstCell,
            final long rawLastCell,
            final int cellCount,
            final int adapterCount,
            final int[] outFirstLast) {
        return mPrefetch.resolveCellIntervalToPositions(
                rawFirstCell, rawLastCell, cellCount, adapterCount, outFirstLast);
    }

    /**
     * Returns API-21 safe floor division of {@code dividend} by positive {@code divisor}.
     *
     * @param dividend signed dividend
     * @param divisor positive divisor
     * @return floor quotient
     */
    protected static long floorDiv(final long dividend, final long divisor) {
        long q = dividend / divisor;
        if ((dividend ^ divisor) < 0L && q * divisor != dividend) q--;
        return q;
    }

    /**
     * Returns API-21 safe non-negative modulo of {@code value} by positive {@code modulus}.
     *
     * @param value signed dividend
     * @param modulus positive divisor
     * @return remainder in {@code [0, modulus)}
     */
    protected static long floorMod(final long value, final long modulus) {
        final long rem = value % modulus;
        return rem < 0L ? rem + modulus : rem;
    }

    /**
     * Returns the remaining pixel distance from the viewport edge to the start of the first
     * offscreen item along {@code adapterScrollDirection}.
     *
     * @param adapterScrollDirection {@code 1} toward higher positions, {@code -1} toward lower
     * @return non-negative pixel distance until the first offscreen item enters the viewport
     */
    protected int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        return mPrefetch.leadingEdgeRemainingPx(adapterScrollDirection);
    }

    /**
     * Returns the width measure specification used when prefetching {@code position}.
     *
     * @param position adapter item position
     * @return width measure specification
     */
    protected int prefetchWidthMeasureSpec(final int position) {
        return getChildWidthMeasureSpec(position);
    }

    /**
     * Returns the height measure specification used when prefetching {@code position}.
     *
     * @param position adapter item position
     * @return height measure specification
     */
    protected int prefetchHeightMeasureSpec(final int position) {
        return getChildHeightMeasureSpec(position);
    }

    final boolean shouldSchedulePrefetch(final int displacement) {
        return mPrefetch.shouldSchedulePrefetch(displacement);
    }

    /**
     * Returns whether an offscreen viewport tile is approaching along the active scroll direction
     * for {@code displacement}.
     *
     * @param displacement signed scroll displacement in pixels
     * @return {@code true} when an adjacent viewport tile should be considered for prefetch
     */
    protected boolean approachingViewportTile(final int displacement) {
        return true;
    }

    final void prefetchAdjacent(final int displacement, final long deadline) {
        mPrefetch.prefetchAdjacent(displacement, deadline);
    }

    final boolean hasContiguousWindow() {
        return usesStandardCellLayout() && !usesViewportTiles() && !hasPinnedChildren();
    }

    final int prepareNestedCollectionViewForReattach(final View view) {
        return mHostPort != null
                ? mHostPort.prepareNestedCollectionsForReattach(view)
                : REATTACH_NONE;
    }

    final void recycleSupersededCell(
            final AdapterViewHandler host, final Cell cell, final int generation) {
        if (host != null) {
            for (int index = getCellViewCount(cell) - 1; index >= 0; index--) {
                recycleSupersededView(host, getCellView(cell, index), generation);
            }
        }
        retireCell(cell);
    }

    /**
     * Returns the last adapter position placed inside the cell at {@code cellPosition}.
     *
     * @param cellPosition cell ordinal
     * @return last adapter position in the cell
     */
    protected abstract int getLastAdapterPositionInCell(final int cellPosition);

    /**
     * Returns whether {@code position} is currently selected in an active collection.
     *
     * @param position adapter item position
     * @return {@code true} when selected
     */
    protected boolean isViewSelected(final int position) {
        return !isPassive() && position == mSelectedPositionManager.getSelectedPosition();
    }

    /**
     * Returns the adapter position bound to {@code view}, or {@link #INVALID_POSITION}.
     *
     * @param view attached child view
     * @return bound adapter position, or {@link #INVALID_POSITION}
     */
    public int getPosition(final View view) {
        return mAdapterViewManager.viewportPosition(view);
    }

    /**
     * Computes the signed pager jump distance for the requested fling direction.
     *
     * @param move pager fling direction
     * @return signed translation in pixels
     */
    public int getViewPagerScrollDistance(final Move move) {
        return mSnap.getViewPagerScrollDistance(move);
    }

    final boolean hasFlingSnapPosition() {
        return mSnap.hasFlingSnapPosition();
    }

    final boolean hasReadingLineFlingSnap() {
        return mSnap.hasReadingLineFlingSnap();
    }

    /**
     * Computes the signed snap correction added to a projected fling displacement.
     *
     * @param viewGroup host collection view
     * @param displacement proposed fling displacement in logical axis pixels
     * @return signed snap adjustment in pixels
     */
    public int getFlingSnapAdjustment(final ViewGroup viewGroup, final int displacement) {
        return mSnap.getFlingSnapAdjustment(viewGroup, displacement);
    }

    boolean hasFocalSnap() {
        return false;
    }

    int getFocalSnapDistance() {
        return 0;
    }

    int getFocalFlingSnapAdjustment(final int displacement, final float velocityPxPerSec) {
        return 0;
    }

    int projectedFocalScrollItem(final int displacement) {
        return INVALID_POSITION;
    }

    int getMagneticSnapAdjustment(
            final ViewGroup viewGroup, final int displacement, final float velocityPxPerSec) {
        return mSnap.getMagneticSnapAdjustment(viewGroup, displacement, velocityPxPerSec);
    }

    final int projectedScrollItem(final ViewGroup host, final int displacement) {
        return mSnap.projectedScrollItem(host, displacement);
    }

    /**
     * Returns whether the adapter is non-empty and at least one cell is currently drawn.
     *
     * @return {@code true} when scrolling can target a drawn item
     */
    public boolean hasAScrollTarget() {
        return getAdapterCount() > 0 && !mCells.isEmpty();
    }

    /**
     * Clamps {@code position} into {@code [0, getAdapterCount() - 1]}.
     *
     * @param position requested adapter position
     * @return clamped adapter position
     */
    public int clampToAdapter(final int position) {
        return Math.max(Math.min(position, getAdapterCount() - 1), 0);
    }

    /**
     * Returns whether the cell containing {@code position} is currently in {@link #mCells}.
     *
     * @param position adapter item position
     * @return {@code true} if drawn
     */
    public boolean isPositionDrawn(final int position) {
        return mSnap.isPositionDrawn(position);
    }

    /**
     * Computes the signed scroll distance to reach {@code position}.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed scroll distance in pixels
     */
    public int getScrollToPositionDistance(final ViewGroup viewGroup, final int position) {
        return mSnap.getScrollToPositionDistance(viewGroup, position);
    }

    /**
     * Computes the maximum single-frame step toward {@code position} during a multi-frame seek.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed step limit in pixels
     */
    public int getSeekStepLimit(final ViewGroup viewGroup, final int position) {
        return mSnap.getSeekStepLimit(viewGroup, position);
    }

    /**
     * Computes the initial seek distance including runway overshoot toward {@code position}.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed seek distance in pixels
     */
    public int getSeekDistance(final ViewGroup viewGroup, final int position) {
        return mSnap.getSeekDistance(viewGroup, position);
    }

    /**
     * Returns the viewport-sized seek runway used to sustain smooth multi-frame seeks.
     *
     * @param viewGroup host collection view
     * @return runway extent in pixels
     */
    public int getSeekRunway(final ViewGroup viewGroup) {
        return getSizeInsidePadding(viewGroup);
    }

    final void setSeekLine(final SnapAlignment alignment) {
        mSnap.setSeekLine(alignment);
    }

    final void selectStableSeekTarget(final int position) {
        mRequests.selectStableSeekTarget(position);
    }

    /**
     * Computes the signed translation to snap the closest cell to the configured reading line.
     *
     * @param viewGroup host collection view
     * @return signed snap translation in pixels
     */
    public int snapTo(final ViewGroup viewGroup) {
        return mSnap.snapTo(viewGroup);
    }

    /** Delivers any pending selection callback once motion settles at rest. */
    public void reportTheSelectionAtRest() {
        mSelectedPositionManager.onViewsDrawn(this);
    }

    final void setItemTransitions(final ItemTransitions transitions) {
        mUpdates.setItemTransitions(transitions);
    }

    final void setPrependAnchorPolicy(@NonNull final PrependAnchorPolicy policy) {
        mUpdates.setPrependAnchorPolicy(policy);
    }

    @NonNull
    final PrependAnchorPolicy getPrependAnchorPolicy() {
        return mUpdates.getPrependAnchorPolicy();
    }

    final void setOnPrependAnchorListener(@Nullable final OnPrependAnchorListener listener) {
        mUpdates.setOnPrependAnchorListener(listener);
    }

    @Override
    void onItemsUpdated(final AdapterUpdate update) {
        mUpdates.onItemsUpdated(update);
    }

    /**
     * Lists and regular grids repeat the same geometry at every cell position.
     *
     * @return {@code true} when surviving drawn cells can shift to new cell ordinals in place
     */
    protected boolean canShiftDrawnCells() {
        return false;
    }

    final boolean selectPosition(final int position) {
        return mRequests.selectPosition(position);
    }

    @Override
    protected void onDataSetChanged() {
        mUpdates.onDataSetChanged();
    }

    /**
     * Builds the width {@link android.view.View.MeasureSpec} for the child at {@code position}.
     *
     * @param position adapter item position
     * @return child width measure specification
     */
    public int getChildWidthMeasureSpec(final int position) {
        return View.MeasureSpec.makeMeasureSpec(
                getChildWidthMeasureSpecSize(position), getChildWidthMeasureSpecMode());
    }

    /**
     * Builds the height {@link android.view.View.MeasureSpec} for the child at {@code position}.
     *
     * @param position adapter item position
     * @return child height measure specification
     */
    public int getChildHeightMeasureSpec(final int position) {
        return View.MeasureSpec.makeMeasureSpec(
                getChildHeightMeasureSpecSize(position), getChildHeightMeasureSpecMode());
    }

    final boolean requestReveal(final int requested, final Integer edge) {
        return mRequests.requestReveal(requested, edge);
    }

    final long viewportRequest() {
        return mRequests.viewportRequest();
    }

    final void holdViewport() {
        mRequests.holdViewport();
    }

    final void syncPendingLandingZone() {
        mRequests.syncPendingLandingZone();
    }

    final void cancelReveal() {
        mRequests.cancelReveal();
    }

    int drawnRevealDisplacement(final View drawn, final int start, final int end) {
        final int itemStart = getViewStart(drawn);
        final int itemEnd = getViewEnd(drawn);
        final View heading = getPinnedHeading();
        final int visibleStart =
                heading == null || heading == drawn
                        ? start
                        : Math.max(start, Math.min(end - 1, getViewEnd(heading)));
        if (itemEnd <= visibleStart || itemStart >= end) return visibleStart - itemStart;
        return revealDisplacement(visibleStart, end, itemStart, itemEnd);
    }

    static int revealDisplacement(
            final int start, final int end, final int itemStart, final int itemEnd) {
        if (itemStart < start && itemEnd < end) return Math.min(start - itemStart, end - itemEnd);
        if (itemStart > start && itemEnd > end) return Math.max(start - itemStart, end - itemEnd);
        return 0;
    }

    final boolean hasPendingJump() {
        return mRequests.hasPendingJump();
    }

    final void clearPendingJump() {
        mRequests.clearPendingJump();
    }

    final void applyPendingJump(
            final AdapterViewHandler adapterViewHandler, final boolean insideLayout) {
        mRequests.applyPendingJump(adapterViewHandler, insideLayout);
    }

    final void detachOrRemoveOutgoingView(
            final AdapterViewHandler host,
            final View view,
            final boolean keepTemporarily,
            final int removalReason) {
        clearPressedView(view);
        if (keepTemporarily
                && mAdapterViewManager.isInLayoutPass()
                && !view.hasFocus()
                && !hasAccessibilityFocus(view)) {
            detachOrRemoveViewForLayout(host, view, removalReason);
            return;
        }
        host.removeViewInAdapterView(view);
    }

    final void detachOrRemoveViewForLayout(
            final AdapterViewHandler host, final View view, final int removalReason) {
        clearPressedView(view);
        if (mHostPort != null && host == mViewGroup) {
            mHostPort.detachViewForLayout(view, removalReason);
            return;
        }
        host.removeViewInAdapterView(view);
    }

    final void finishDetachedViews() {
        if (mHostPort != null) mHostPort.finishDetachedViews();
    }

    final long hostSelectionRequest() {
        return mRequests.selectionRequest();
    }

    final void dispatchHostSelection(
            final int position, final AdapterViewHandler host, final long viewport) {
        mRequests.selectFromHost(position, host, viewport);
    }

    final void clearReveal() {
        mRequests.clearReveal();
    }

    final SnapStrategyPort<Cell> resolveSnapStrategy(
            final SnapPosition snapPosition, final boolean bounded) {
        return new SnapPositionAdapter<Cell>(
                SnapPositionSelector.getSnapPositionInterface(snapPosition, bounded));
    }

    final SnapStrategyPort<Cell> resolveAlignmentStrategy(
            final SnapAlignment alignment, final boolean bounded) {
        return new SnapPositionAdapter<Cell>(alignment.<Cell>strategy(bounded));
    }

    final SnapStrategyPort.PageInterval<Cell> resolvePageInterval(final int interval) {
        return new PageIntervalAdapter<Cell>(
                PageIntervalSelector.<Cell>getPageIntervalInterface(interval));
    }

    /**
     * Selects {@code requestedPosition} and schedules a viewport jump when snap mode is active.
     *
     * @param requestedPosition requested adapter position
     * @param adapterViewHandler host callback for recycling outgoing views during a jump
     */
    public void setSelected(
            final int requestedPosition, final AdapterViewHandler adapterViewHandler) {
        mRequests.setSelected(requestedPosition, adapterViewHandler);
    }

    /**
     * Selects the adapter position currently bound to {@code view}.
     *
     * @param view drawn child view
     * @return {@code true} if the selected position changed
     */
    public boolean setSelected(final View view) {
        return mRequests.setSelected(view);
    }

    /**
     * Computes the leading coordinate for an incoming cell replacing {@code outgoingCell} during a
     * selection jump.
     *
     * @param position target adapter position
     * @param outgoingCell previously snapped cell
     * @return incoming cell leading coordinate in pixels
     */
    protected int getJumpCellOffset(final int position, final Cell outgoingCell) {
        return mRequests.getJumpCellOffset(position, outgoingCell);
    }

    final void releaseDrawnCells() {
        clearPressedView();
        if (mCellHost == null) return;
        mAdapterViewManager.finishJump();
        if (isPassive()) {
            releasePinnedChildren();
            final AdapterViewHandler host = mCellHost;
            final int expectedBindingGen = bindingGeneration();
            while (!mCells.isEmpty()) {
                mPassive.removePassiveCell(
                        host, mCells.remove(mCells.size() - 1), false, expectedBindingGen);
            }
        } else {
            recycleCells(mCellHost);
        }
        mCellHost = null;
    }

    final void recycleCells(final AdapterViewHandler adapterViewHandler) {
        releasePinnedChildren();
        final int generation = bindingGeneration();
        while (!mCells.isEmpty()) {
            if (generation != bindingGeneration()) return;
            final Cell cell = mCells.remove(mCells.size() - 1);
            for (int viewIndex = getCellViewCount(cell) - 1; viewIndex >= 0; viewIndex--) {
                final View view = getCellView(cell, viewIndex);
                if (generation == bindingGeneration()) {
                    detachOrRemoveOutgoingView(
                            adapterViewHandler,
                            view,
                            mAdapterViewManager.canCacheOutgoing(view),
                            RemovalReason.DISCARD);
                    if (generation == bindingGeneration())
                        mAdapterViewManager.recycleOutgoing(view);
                    else recycleSupersededView(adapterViewHandler, view, generation);
                } else {
                    recycleSupersededView(adapterViewHandler, view, generation);
                }
            }
            retireCell(cell);
        }
        if (generation == bindingGeneration()) mAdapterViewManager.clearAllInViewport();
    }

    final void recycleSupersededView(
            final AdapterViewHandler host, final View view, final int generation) {
        clearPressedView(view);
        if (getCellContainingView(view) != null || view == getPinnedHeading()) return;
        if (view.getParent() == mViewGroup) host.removeViewInAdapterView(view);
        if (generation == bindingGeneration()) {
            mAdapterViewManager.recycleOutgoing(view);
        } else if (mAdapterViewManager.isAttached(view)) {
            if (mDetached) mAdapterViewManager.discard(view);
            else mAdapterViewManager.recycle(view);
        } else {
            mAdapterViewManager.clearInViewport(view);
        }
    }

    /**
     * Converts a signed displacement into a {@link Move} direction.
     *
     * @param displacement signed logical displacement in pixels
     * @return {@link Move#forward}, {@link Move#back}, or {@link Move#none}
     */
    protected Move getMove(final int displacement) {
        if (displacement < 0) return Move.back;
        if (displacement > 0) return Move.forward;
        return Move.none;
    }

    /**
     * Registers the listener notified when layout halts an active scroll animation.
     *
     * @param animationStoppedListener stop callback, or {@code null}
     */
    public void setAnimationStoppedListener(
            final AnimationStoppedListener animationStoppedListener) {
        mAnimationStoppedListener = animationStoppedListener;
    }

    /** Notifies the registered listener that scroll animation has stopped. */
    protected void onAnimationStopped() {
        if (mAnimationStoppedListener != null) mAnimationStoppedListener.onAnimationStopped();
    }

    /**
     * Returns whether snapping or a custom reading line is active.
     *
     * @return {@code true} when cells snap to an alignment line
     */
    public boolean isSnapToPosition() {
        return mSnap.isSnapToPosition();
    }

    /**
     * Returns the measured extent of {@code viewGroup} along the scroll axis.
     *
     * @param viewGroup host collection view
     * @return measured size in pixels
     */
    public int getViewGroupSize(final ViewGroup viewGroup) {
        return mScrollDirectionManager.getViewGroupSize(viewGroup);
    }

    /**
     * Returns the measured extent of {@code viewGroup} along the scroll axis excluding padding.
     *
     * @param viewGroup host collection view
     * @return padded viewport size in pixels
     */
    public int getSizeInsidePadding(final ViewGroup viewGroup) {
        return mScrollDirectionManager.getViewGroupSize(viewGroup)
                - getStartSizePadding()
                - getEndSizePadding();
    }

    /**
     * Returns whether this layout manager scrolls vertically.
     *
     * @return {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public boolean isVerticalScroll() {
        return mScrollDirectionManager.isVerticalScroll();
    }

    /**
     * Saves the current viewport anchor, selection, and focus state into a {@link Parcelable}.
     *
     * @param parcelable superclass saved state
     * @return saved layout manager state
     */
    public Parcelable onSaveInstanceState(final Parcelable parcelable) {
        return mState.onSaveInstanceState(parcelable);
    }

    final boolean hasUndrawnSelection() {
        return mRequests.hasUndrawnSelection();
    }

    final StableLayoutManagerState captureShelfState() {
        return mState.captureShelfState();
    }

    final StableLayoutManagerState captureViewportState() {
        return mState.captureViewportState();
    }

    final void requestHostLayout() {
        if (mHostPort != null) mHostPort.requestLayoutForCollection();
        else mViewGroup.requestLayout();
    }

    final void restoreShelfState(final StableLayoutManagerState state, final boolean restoreFocus) {
        mState.restoreShelfState(state, restoreFocus);
    }

    final void retireShelfState() {
        mState.retireShelfState();
    }

    final void restoreShelfFocus() {
        mFocus.restoreShelfFocus();
    }

    final void rememberShelfFocus(final View row, final View focused) {
        mFocus.rememberShelfFocus(row, focused);
    }

    final boolean hasRememberedShelfFocus() {
        return mFocus.hasRememberedShelfFocus();
    }

    final boolean requestShelfFocus(
            final int direction, final Rect previous, final ListTabFocus tabs) {
        return mFocus.requestShelfFocus(direction, previous, tabs);
    }

    /**
     * Restores previously saved viewport anchor, selection, and focus state.
     *
     * @param parcelable saved state previously returned by {@link #onSaveInstanceState}
     */
    public void onRestoreInstanceState(final Parcelable parcelable) {
        mState.onRestoreInstanceState(parcelable);
    }

    final void clearPressedView() {
        mViewGroup.removeCallbacks(mUnsetPressedStateRunnable);
        final View pressed = mPressedView;
        if (pressed == null) return;
        mPressedView = null;
        pressed.setPressed(false);
    }

    final void clearPressedView(final View view) {
        if (view != null && view == mPressedView) clearPressedView();
    }

    /**
     * Handles a click on the bound row at the given adapter position and item ID. The default
     * implementation briefly presses the row before the host delivers its item-click listener.
     *
     * @param view clicked child view
     * @param position adapter position of {@code view}
     * @param id adapter item ID of {@code view}
     */
    public void onItemClick(final View view, final int position, final long id) {
        clearPressedView();
        if (view == null) return;
        mPressedView = view;
        view.setPressed(true);
        if (mPressedView == view) {
            mViewGroup.postDelayed(
                    mUnsetPressedStateRunnable, ViewConfiguration.getPressedStateDuration());
        }
    }

    /**
     * Computes the scrollbar thumb extent representing the currently visible portion.
     *
     * @return scrollbar extent in scroll units
     */
    public float getScrollBarExtent() {
        return mMetrics.getScrollBarExtent();
    }

    /**
     * Computes the total scrollbar range across all cells in the collection.
     *
     * @return scrollbar range in scroll units
     */
    public float getScrollBarRange() {
        return mMetrics.getScrollBarRange();
    }

    /**
     * Computes the current scrollbar thumb offset along the scroll range.
     *
     * @return scrollbar offset in scroll units
     */
    public float getScrollBarOffset() {
        return mMetrics.getScrollBarOffset();
    }

    /**
     * Returns the currently attached child view bound to {@code position}, if any.
     *
     * @param position adapter item position
     * @return bound child view, or {@code null} when not drawn
     */
    public View getViewForPosition(final int position) {
        return mAdapterViewManager.findViewportView(position);
    }

    final ArrayList<Cell> passiveScratchForTest() {
        return mPassive.passiveScratchForTest();
    }

    final ArrayList<Cell> passiveOutgoingForTest() {
        return mPassive.passiveOutgoingForTest();
    }

    final int settlingLandingFirstForTest() {
        return mPrefetch.settlingLandingFirst();
    }

    final ScrollTrajectoryPredictor plannedPredictorForTest() {
        return mPrefetch.plannedPredictorForTest();
    }

    final AdapterViewHandler pendingJumpHostForTest() {
        return mRequests.pendingJumpHostForTest();
    }

    final void setPendingJumpHostForTest(final AdapterViewHandler host) {
        mRequests.setPendingJumpHostForTest(host);
    }

    private static final class ScheduledAction implements Runnable {
        private final LayoutManager<?> mLayoutManager;
        private final boolean mUnsetPressed;

        ScheduledAction(final LayoutManager<?> layoutManager, final boolean unsetPressed) {
            mLayoutManager = layoutManager;
            mUnsetPressed = unsetPressed;
        }

        @Override
        public void run() {
            if (mUnsetPressed) mLayoutManager.clearPressedView();
            else mLayoutManager.mViewGroup.requestLayout();
        }
    }

    private static final class SnapPositionAdapter<Cell> implements SnapStrategyPort<Cell> {
        private final SnapPositionInterface<Cell> mDelegate;

        SnapPositionAdapter(final SnapPositionInterface<Cell> delegate) {
            mDelegate = delegate;
        }

        @Override
        public boolean needsIncomingViewForRedrawOffset() {
            return mDelegate.needsIncomingViewForRedrawOffset();
        }

        @Override
        public int getRedrawOffset(
                final ScrollDirectionManager scrollDirectionManager,
                final View incoming,
                final View outgoing) {
            return mDelegate.getRedrawOffset(scrollDirectionManager, incoming, outgoing);
        }

        @Override
        public int getAbsoluteSnapPosition(
                final LayoutManager<Cell> layout,
                final int size,
                final int cellSize,
                final Move move) {
            return mDelegate.getAbsoluteSnapPosition(layout, size, cellSize, move);
        }

        @Override
        public int getDrawLimitMoveBackwardOverDrawAdjust(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell) {
            return mDelegate.getDrawLimitMoveBackwardOverDrawAdjust(layout, cells, size, cell);
        }

        @Override
        public int getDrawLimitMoveForwardOverDrawAdjust(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell) {
            return mDelegate.getDrawLimitMoveForwardOverDrawAdjust(layout, cells, size, cell);
        }

        @Override
        public int getUnboundedSnapToPixelDistance(
                final LayoutManager<Cell> layout, final int size, final Cell cell) {
            return mDelegate.getUnboundedSnapToPixelDistance(layout, size, cell);
        }

        @Override
        public int getFittedContentSize(
                final LayoutManager<Cell> layout, final List<Cell> cells, final int size) {
            return mDelegate.getFittedContentSize(layout, cells, size);
        }

        @Override
        public int getCellSettleDistance(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell,
                final int fittedSize) {
            return mDelegate.getCellSettleDistance(layout, cells, size, cell, fittedSize);
        }

        @Override
        public int getCellDistanceFromSnapPosition(
                final LayoutManager<Cell> layout, final int size, final Cell cell) {
            return mDelegate.getCellDistanceFromSnapPosition(layout, size, cell);
        }

        @Override
        public int getSnapToPixelDistance(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell,
                final int fittedSize) {
            return mDelegate.getSnapToPixelDistance(layout, cells, size, cell, fittedSize);
        }

        @Override
        public int getSnapToPixelDistance(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell) {
            return mDelegate.getSnapToPixelDistance(layout, cells, size, cell);
        }
    }

    private static final class PageIntervalAdapter<Cell>
            implements SnapStrategyPort.PageInterval<Cell> {
        private final PageIntervalInterface<Cell> mDelegate;

        PageIntervalAdapter(final PageIntervalInterface<Cell> delegate) {
            mDelegate = delegate;
        }

        @Override
        public long getPageCellIndexForward(
                final LayoutManager<Cell> layout,
                final int maximumPageSize,
                final int anchorIndex,
                final int anchorStart) {
            return mDelegate.getPageCellIndexForward(
                    layout, maximumPageSize, anchorIndex, anchorStart);
        }

        @Override
        public long getPageCellIndexBack(
                final LayoutManager<Cell> layout,
                final int maximumPageSize,
                final int anchorIndex,
                final int anchorStart) {
            return mDelegate.getPageCellIndexBack(
                    layout, maximumPageSize, anchorIndex, anchorStart);
        }
    }
}
