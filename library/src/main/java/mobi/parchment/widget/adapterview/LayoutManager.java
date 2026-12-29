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
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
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

    private static final int NO_BREADTH = 0;
    private static final int NOT_WRAPPING = -1;
    private static final int MAX_PATCH_RESEEKS = 4;
    private static final int MAX_PASSIVE_PREFETCH_SCENES = 8;
    static final int REATTACH_NONE = 0;
    static final int REATTACH_PRESERVED = 1;
    static final int REATTACH_REBUILD = 2;

    private final Rect mDescendantBounds = new Rect();
    private boolean mAllowDisplayListWarmup;
    private ScrollTrajectoryPredictor mPlannedPredictor;
    private int mSettlingLandingFirst = INVALID_POSITION;
    private int mSettlingLandingLast = INVALID_POSITION;
    private int[] mPassivePrefetchScenes;
    private int mPassivePrefetchCount;
    private int mPassiveImminentCount;

    private SceneGeometry<Cell> mSceneGeometry;
    private PassiveWindow<Cell> mPassiveWindow;
    private ArrayList<Cell> mPassiveScratch;
    private ArrayList<Cell> mPassiveOutgoing;
    private int mPassiveClearCount;
    private boolean mSceneNeedsLayout;
    private boolean mSceneOrderChanged;
    private boolean mSceneIsolated;
    private int mSceneClipStart;
    private int mSceneClipEnd;
    private int mSceneBaseClipStart;
    private int mSceneBaseClipEnd;
    private ItemTransitions mItemTransitions;
    private TailFollow<Cell> mTailFollow;
    private boolean mIsFirstLayout = true;
    private boolean mStackFromEnd, mReverseLayout, mUseLogicalDirection, mResolvingDirection;
    private UpdateTarget mResolvingReveal;
    private boolean mRetryReveal;
    private UpdateTarget mPendingReveal;
    private UpdateTarget mBindingReveal;
    private UpdateTarget mDeferredReveal;
    private long mResolvingSelectionRequest = -1L;
    private boolean mDeferredSelection;
    private boolean mRevealPrepared;
    private Integer mRevealEdge;
    private long mRevealRequest;
    private long mSelectionRequest;
    private long mHostSelectionViewport = -1L;
    private boolean mHoldingReveal;
    private int mPendingJumpPosition = INVALID_POSITION;
    private long mPendingJumpId;
    private boolean mPendingJumpHasId;
    private boolean mPendingJumpBindingsCurrent;
    private AdapterViewHandler mPendingJumpHost;
    private boolean mDetached;
    boolean mWindowRetainedPendingHostSync;
    private LayoutObserver mObserver;

    static final class ObserverAccess {
        private ObserverAccess() {}

        // The superclass registers this layout before the subclass constructor runs.
        static LayoutObserver get(final LayoutManager<?> layout) {
            if (layout.mObserver == null) layout.mObserver = new LayoutObserver(layout);
            return layout.mObserver;
        }
    }

    /** Cumulative scroll-axis extent of the currently laid-out cells in pixels. */
    public float mLayoutSize;

    /** Number of currently laid-out cells tracked for scrollbar estimation. */
    public float mLayoutCellCount;

    private final int MAX = Integer.MAX_VALUE / 2;
    private int mAnimationId = -1;
    private boolean mAnimationIsAGesture;
    private boolean mAStopIsOwedToAJump;
    private int mOffset = 0;
    private int mStartCellPosition;
    private int mNextCellOffset;
    private int mDrawnSelection = INVALID_POSITION;

    /** Precomputed forward pager jump distance in pixels. */
    protected int mViewPageDistanceForward;

    /** Precomputed backward pager jump distance in pixels. */
    protected int mViewPageDistanceBack;

    private int mAnimationDisplacement;
    private int mFrameDisplacement;
    private Cell mHeldCell;
    private AdapterViewHandler mCellHost;

    /** Host collection view group receiving measured and laid-out children. */
    protected final ViewGroup mViewGroup;

    private final ScrollDirectionManager mScrollDirectionManager;

    /** Coordinator tracking the selected adapter position and callback delivery. */
    protected final SelectedPositionManager mSelectedPositionManager;

    private AnimationStoppedListener mAnimationStoppedListener;
    private final LayoutManagerAttributes mLayoutManagerAttributes;

    /** Ordered list of currently laid-out cells visible in the viewport. */
    protected final List<Cell> mCells = new ArrayList<Cell>();

    private SnapPositionInterface<Cell> mSnapPositionInterface;
    private SnapAlignment mAlignment;
    private SnapPositionInterface<Cell> mSeekLine;
    private int mMaxFlingItems;
    private boolean mTapToSnapExplicit;
    private boolean mTapToSnapEnabled;
    @Nullable private FoldHingeBounds mFoldHingeBounds;
    private boolean mAlignCircularItems;
    private int mAlignmentTarget = INVALID_POSITION;
    private boolean mBindingSelection;
    private int mAlignmentSize = -1;
    private int mAlignmentStartPadding;
    private int mAlignmentBreadth;
    private final PageIntervalInterface<Cell> mPageIntervalInterface;
    private View mPressedView;
    private long mSelectedId;
    private boolean mHasSelectedId;
    private UpdateTarget mUpdateAnchor;
    private RuntimeLayoutAnchor mRuntimeAnchor;
    private PrependAnchorPolicy mPrependAnchorPolicy = PrependAnchorPolicy.DEFAULT;
    private OnPrependAnchorListener mOnPrependAnchorListener;
    private int mLastLayoutStartPadding;
    private StableLayoutManagerState mPendingRestore;
    private UpdateTarget mFocusTarget;
    private int mFocusFallbackPosition = INVALID_POSITION;
    private boolean mFocusedInsideNestedShelf;
    private UpdateTarget mShelfFocus;
    private int mShelfDescendantId = View.NO_ID;
    private boolean mRestoreShelfFocus;
    private int mFocusedDescendantId;

    private int mWidthMeasureSpec;
    private int mHeightMeasureSpec;
    private int mMeasuredContentBreadth = NOT_WRAPPING;
    private int mLeadingAdmissionMargin;
    private int mTrailingAdmissionMargin;
    private boolean mAdmissionMarginsChanged;
    private final Runnable mRequestLayoutRunnable;
    private final Runnable mUnsetPressedStateRunnable;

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
        mRequestLayoutRunnable = new ScheduledAction(this, false);
        mUnsetPressedStateRunnable = new ScheduledAction(this, true);
        mStartCellPosition = 0;
        mSelectedPositionManager = new SelectedPositionManager(onSelectedListener);
        mScrollDirectionManager = new ScrollDirectionManager(layoutManagerAttributes);
        mLayoutManagerAttributes = layoutManagerAttributes;

        final SnapPosition snapPosition = getEffectiveSnapPosition();
        final boolean scrollWithinContent = mLayoutManagerAttributes.scrollWithinContent();
        mSnapPositionInterface =
                SnapPositionSelector.getSnapPositionInterface(snapPosition, scrollWithinContent);

        final int viewPagerInterval = mLayoutManagerAttributes.getViewPagerInterval();
        mPageIntervalInterface = PageIntervalSelector.getPageIntervalInterface(viewPagerInterval);
    }

    final boolean setCellSnapAlignment(final SnapAlignment alignment) {
        if ((isCircular() && !mAlignCircularItems) || alignment == mAlignment) return false;
        final int size = getSizeInsidePadding(mViewGroup);
        rememberAlignmentTarget(size);
        mAlignment = alignment;
        if (mSceneGeometry != null) mSceneGeometry.reconfigured();
        updateSnapStrategy();
        return true;
    }

    final void setMaxFlingItems(final int maxItems) {
        if (maxItems < 0) {
            throw new IllegalArgumentException("maxFlingItems must be >= 0");
        }
        mMaxFlingItems = maxItems;
    }

    final int getMaxFlingItems() {
        return mMaxFlingItems;
    }

    final void setTapToSnapEnabled(final boolean enabled) {
        mTapToSnapExplicit = true;
        mTapToSnapEnabled = enabled;
    }

    final boolean isTapToSnapEnabled() {
        return mTapToSnapEnabled;
    }

    final boolean shouldSnapOnTap() {
        return mTapToSnapExplicit ? mTapToSnapEnabled : isSnapToPosition();
    }

    final boolean setFoldHingeBounds(@Nullable final FoldHingeBounds bounds) {
        if (Objects.equals(mFoldHingeBounds, bounds)) {
            return false;
        }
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

    private void updateSnapStrategy() {
        final boolean bounded = !isCircular() && mLayoutManagerAttributes.scrollWithinContent();
        mSnapPositionInterface =
                mAlignment == null
                        ? SnapPositionSelector.getSnapPositionInterface(
                                getEffectiveSnapPosition(), bounded)
                        : mAlignment.strategy(bounded);
    }

    private void rememberAlignmentTarget(final int size) {
        if (mAlignmentTarget != INVALID_POSITION || mCells.isEmpty()) return;
        final int selected = getSelectedPosition();
        if (selected >= 0 && isPositionDrawn(selected)) mAlignmentTarget = selected;
        else
            mAlignmentTarget =
                    getRepresentativePosition(getNearestCellToSnapPosition(Math.max(0, size)));
    }

    private boolean alignmentViewportChanged(final int size, final int paddedBreadth) {
        return mAlignmentSize >= 0
                && (mAlignmentSize != size
                        || mAlignmentBreadth != paddedBreadth
                        || mAlignmentStartPadding != getStartSizePadding());
    }

    private boolean hasConfiguredReadingLine() {
        return mAlignment != null || !mLayoutManagerAttributes.isSnapPositionOnScreen();
    }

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
        final int cellSpacing = mLayoutManagerAttributes.getCellSpacing();
        return cellSpacing;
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
        mPlannedPredictor = null;
        mPassivePrefetchCount = 0;
        mPassiveImminentCount = 0;
        mSettlingLandingFirst = INVALID_POSITION;
        mSettlingLandingLast = INVALID_POSITION;
        mLeadingAdmissionMargin = 0;
        mTrailingAdmissionMargin = 0;
        mAdmissionMarginsChanged = false;
        mDetached = true;
        if (hasPendingJump()) {
            applyPendingJump(mCellHost, false);
        }
        if (!isPassive() && (mAdapterViewManager.hasStableIds() || hasVariableCellMembership()))
            rememberUpdateTargets(false);
        else clearUpdateTargets();
        releaseDrawnCells();
        setHostChildrenDrawingOrderEnabled(false);
        mAdapterViewManager.finishUpdateLayout(false);
        finishDetachedViews();
        mAdapterViewManager.clearBoundCacheKinematics();
        mAdapterViewManager.detach();
        finishDetachedViews();
        clearCellContainerPool();
        mPassiveScratch = null;
        mPassiveOutgoing = null;
        super.destroy();
        mAStopIsOwedToAJump = false;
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
        return mPendingRestore != null;
    }

    final boolean hasExactBreadth() {
        return mMeasuredContentBreadth == NOT_WRAPPING;
    }

    final boolean hasPendingReveal() {
        return mPendingReveal != null;
    }

    final int passiveEdgeDistancePx(final int adapterDirection) {
        if (mCells.isEmpty() || adapterDirection == 0) {
            return 0;
        }
        if (adapterDirection > 0) {
            return Math.max(0, mNextCellOffset - sceneClipEnd());
        }
        return Math.max(0, sceneClipStart() - (mOffset - getCellSpacing()));
    }

    @Override
    public void listenForDataSetChanges() {
        super.listenForDataSetChanges();
        remapReveal(null);
        if (!mDetached) return;
        mDetached = false;
        if (mTailFollow != null) mTailFollow.reset();
        if (hasVariableCellMembership()) invalidatePixelIndex();
        remapSelection(null);
        remapUpdateTargets(null);
        remapShelfFocus(null);
        if (mCells.isEmpty()
                && (!mAdapterViewManager.isEmpty() || mMeasuredContentBreadth != NOT_WRAPPING)) {
            requestRelayoutAfterReattach();
        }
    }

    final void requestRelayoutAfterReattach() {
        final AbstractAdapterView<?, ?> enclosing = findEnclosingLayoutPassHost();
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

    private AbstractAdapterView<?, ?> findEnclosingLayoutPassHost() {
        for (ViewParent parent = mViewGroup.getParent();
                parent != null;
                parent = parent.getParent()) {
            if (parent instanceof AbstractAdapterView) {
                final AbstractAdapterView<?, ?> host = (AbstractAdapterView<?, ?>) parent;
                if (host.isInCollectionLayoutPass()) {
                    return host;
                }
            }
        }
        return null;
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
        mResolvingSelectionRequest = -1L;
        mDeferredSelection = false;
        mPlannedPredictor = null;
        mPassivePrefetchCount = 0;
        mPassiveImminentCount = 0;
        mSettlingLandingFirst = INVALID_POSITION;
        mSettlingLandingLast = INVALID_POSITION;
        mLeadingAdmissionMargin = 0;
        mTrailingAdmissionMargin = 0;
        mAdmissionMarginsChanged = false;
        cancelReveal();
        final int pendingPosition = mPendingJumpPosition;
        clearPendingJump();
        invalidatePixelIndex();
        clearUpdateTargets();
        final int swapBefore = mAdapterViewManager.adapterSwapGeneration();
        releaseDrawnCells();
        if (!mAdapterViewManager.isAdapterSwapCurrent(swapBefore)) {
            return false;
        }
        if (!mAdapterViewManager.setAdapter(adapter, preserveRecycledViews)) {
            return false;
        }
        finishDetachedViews();
        if (mTailFollow != null) mTailFollow.reset();
        final int selectedPosition = getSelectedPosition();
        final boolean hasSelectedId = hasStableIdAt(selectedPosition);
        mHasSelectedId = hasSelectedId;
        mSelectedId = hasSelectedId ? stableIdValueAt(selectedPosition) : 0L;
        if (mAdapterViewManager.isEmpty()) {
            mAlignmentTarget = INVALID_POSITION;
            mStartCellPosition = 0;
            mOffset = 0;
            mIsFirstLayout = true;
            if (selectedPosition != INVALID_POSITION) {
                mSelectedPositionManager.setSelectNothing();
            }
            return true;
        }
        final int lastPosition = getAdapterCount() - 1;
        if (selectedPosition > lastPosition) {
            selectPosition(lastPosition);
        }
        if (pendingPosition != INVALID_POSITION) {
            final int clamped = clampToAdapter(pendingPosition);
            mStartCellPosition = getCellPosition(clamped);
            mOffset = getStartSizePadding();
            if (hasExplicitReadingLine()) {
                mAlignmentTarget = clamped;
            }
            if (savesItemPositionAnchor()) {
                mUpdateAnchor = new UpdateTarget(clamped, stableIdAt(clamped));
            }
            if (!mStackFromEnd
                    && !hasExplicitReadingLine()
                    && mSnapPositionInterface.needsIncomingViewForRedrawOffset()) {
                mIsFirstLayout = true;
            }
        }
        return true;
    }

    final void configureTailFollow(final int distancePx) {
        mTailFollow = distancePx < 0 ? null : new TailFollow<>(this, distancePx);
    }

    final SceneGeometry<Cell> sceneGeometry() {
        if (mSceneGeometry == null) mSceneGeometry = new SceneGeometry<>(this);
        mSceneGeometry.beginFrame();
        return mSceneGeometry;
    }

    final int sceneAnchor() {
        return mCells.isEmpty() ? INVALID_POSITION : mStartCellPosition;
    }

    final long sceneAnchorStart() {
        return (long) mOffset - getStartSizePadding();
    }

    final SnapAlignment sceneSnapAlignment() {
        return mAlignment;
    }

    final SnapPosition sceneAlignment() {
        final SnapPosition snap = getEffectiveSnapPosition();
        return isSnapToPosition() && snap != SnapPosition.onScreen ? snap : SnapPosition.center;
    }

    final boolean sceneBoundsToContent() {
        return mLayoutManagerAttributes.scrollWithinContent()
                || (mAlignment == null && getEffectiveSnapPosition() == SnapPosition.onScreen);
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
        return mSceneGeometry != null;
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
        if (mSceneGeometry != null) {
            mSceneGeometry.invalidateIndex();
        }
    }

    /**
     * Reports to any attached scene geometry that a measured extent disagreed with the pixel index.
     */
    protected final void reportScenePixelIndexDisagreed() {
        if (mSceneGeometry != null) {
            mSceneGeometry.disagreed();
        }
    }

    /** Notifies any attached scene geometry that layout structure or configuration changed. */
    protected final void reconfigureSceneGeometry() {
        if (mSceneGeometry != null) {
            mSceneGeometry.reconfigured();
        }
    }

    /**
     * Returns the monotonic count of passive scene clears performed on this layout manager.
     *
     * @return passive scene clear counter
     */
    protected final int passiveClearCount() {
        return mPassiveClearCount;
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
                && expectedPassiveClearCount == mPassiveClearCount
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
        if (mDetached) {
            mAdapterViewManager.discard(view);
        } else {
            mAdapterViewManager.recycle(view);
        }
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
        if (mCells.isEmpty() || getCellCount() <= 0) return null;
        final long index =
                Math.floorMod((long) ordinal - mStartCellPosition, (long) getCellCount());
        return index < mCells.size() ? mCells.get((int) index) : null;
    }

    final int measureScene(final int ordinal) {
        return measureScene(ordinal, false);
    }

    private int measureScene(final int ordinal, final boolean jumpingGrid) {
        final int generation = mAdapterViewManager.bindingGeneration();
        final int clears = mPassiveClearCount;
        final int first = getFirstAdapterPositionInCell(ordinal);
        final Cell probe = getLayoutCell(first);
        final int extent = getCellSize(probe);
        final int count = getCellViewCount(probe);
        final boolean retainBound =
                isPassive()
                        && clears == mPassiveClearCount
                        && mAdapterViewManager.getPrefetchCount() > 0
                        && generation == mAdapterViewManager.bindingGeneration();
        for (int index = 0; index < count; index++) {
            final View view = getCellView(probe, index);
            if (jumpingGrid && generation == bindingGeneration()) {
                mAdapterViewManager.scrapForUpdate(view, null);
            } else if (retainBound) {
                mAdapterViewManager.recycleDetached(view);
            } else {
                mAdapterViewManager.recycleMeasured(view, generation);
            }
        }
        retireCell(probe);
        return extent;
    }

    /**
     * Returns whether this collection is currently driven passively as a parallax background.
     *
     * @return {@code true} when driven by a parallax host
     */
    protected final boolean isPassive() {
        return mPassiveWindow != null;
    }

    final boolean isPassiveSceneIsolated() {
        return mSceneIsolated;
    }

    final void setPassive(final boolean passive) {
        mPlannedPredictor = null;
        mPassivePrefetchCount = 0;
        mPassiveImminentCount = 0;
        mSettlingLandingFirst = INVALID_POSITION;
        mSettlingLandingLast = INVALID_POSITION;
        mLeadingAdmissionMargin = 0;
        mTrailingAdmissionMargin = 0;
        mAdmissionMarginsChanged = false;
        cancelReveal();
        clearPendingJump();
        if (mSceneGeometry != null) mSceneGeometry.reconfigured();
        releaseDrawnCells();
        if (passive) {
            releasePinnedChildren();
            setHostChildrenDrawingOrderEnabled(false);
            mAdapterViewManager.clearBoundCacheKinematics();
        }
        mAdapterViewManager.finishUpdateLayout(false);
        finishDetachedViews();
        mIsFirstLayout = true;
        mStartCellPosition = 0;
        mOffset = 0;
        mPassiveWindow = passive ? new PassiveWindow<>(this, sceneGeometry()) : null;
        if (!passive) {
            mPassiveScratch = null;
            mPassiveOutgoing = null;
        }
    }

    final void clearScene() {
        clearPressedView();
        mPassiveClearCount++;
        final boolean hadCells = !mCells.isEmpty();
        releaseDrawnCells();
        finishDetachedViews();
        mLayoutCellCount = 0;
        mLayoutSize = 0;
        invalidatePassiveView(hadCells, false);
    }

    private boolean isPassivePassValid(
            final long generation, final int clearCount, final AdapterViewHandler host) {
        return generation == mSceneGeometry.generation()
                && clearCount == mPassiveClearCount
                && mCellHost == host;
    }

    private void invalidatePassiveView(final boolean force, final boolean moved) {
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup).invalidatePassiveScene(force, moved);
        } else if (force || moved) {
            mViewGroup.invalidate();
        }
    }

    final void placeScene(
            final AdapterViewHandler host,
            final long occurrence,
            final long start,
            final boolean single,
            final boolean wrap,
            final int line) {
        mScrollDirectionManager.setViewport(
                mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup));
        final long generation = mSceneGeometry.generation();
        final int clearCount = mPassiveClearCount;
        final int padding = getStartSizePadding();
        final int clipStart = sceneClipStart();
        final int clipEnd = sceneClipEnd();
        final boolean clipModeChanged = mSceneIsolated != single;
        mSceneIsolated = single;
        final PassiveWindow<Cell> window = mPassiveWindow;
        window.locate(
                occurrence, start + padding, single, wrap, clipStart, clipEnd, line + padding);
        if (window != mPassiveWindow || clearCount != mPassiveClearCount) return;
        if (mPassiveWindow.size() == 0 || generation != mSceneGeometry.generation()) {
            clearScene();
            return;
        }
        final int admitClipStart = mPassiveWindow.admitClipStart();
        final int admitClipEnd = mPassiveWindow.admitClipEnd();
        final boolean sameClip = admitClipStart == mSceneClipStart && admitClipEnd == mSceneClipEnd;
        final boolean baseClipChanged =
                clipStart != mSceneBaseClipStart || clipEnd != mSceneBaseClipEnd;
        if (!mSceneNeedsLayout
                && sameClip
                && !baseClipChanged
                && mCells.size() == mPassiveWindow.size()
                && mStartCellPosition == mPassiveWindow.first()
                && mOffset == mPassiveWindow.start()) {
            if (clipModeChanged) invalidatePassiveView(true, false);
            return;
        }
        mSceneClipStart = admitClipStart;
        mSceneClipEnd = admitClipEnd;
        mSceneBaseClipStart = clipStart;
        mSceneBaseClipEnd = clipEnd;
        mCellHost = host;
        mSceneOrderChanged = false;
        final boolean neededLayout = mSceneNeedsLayout;
        boolean moved = false;
        boolean completed = false;
        mAdapterViewManager.beginPassiveLayoutPass();
        mAdapterViewManager.beginSceneBindings();
        try {
            int corrections = 0;
            do {
                final PassiveChange change =
                        reconcilePassiveWindow(
                                generation, clearCount, admitClipStart, admitClipEnd);
                moved |= change != PassiveChange.NONE;
                if (change != PassiveChange.RESIZED
                        || single
                        || !isPassivePassValid(generation, clearCount, host)) break;
                if (++corrections > getCellCount()) {
                    postRequestLayout();
                    break;
                }
                window.locate(
                        occurrence,
                        start + padding,
                        false,
                        wrap,
                        clipStart,
                        clipEnd,
                        line + padding);
                if (window.size() == 0) {
                    completed = true;
                    clearScene();
                    return;
                }
                if (mCells.size() == window.size()
                        && mStartCellPosition == window.first()
                        && mOffset == window.start()) break;
            } while (isPassivePassValid(generation, clearCount, host));
            if (isPassivePassValid(generation, clearCount, host)) {
                synchronizeViewportChildren(admitClipEnd);
            }
            completed = true;
        } catch (final IllegalStateException | IndexOutOfBoundsException changed) {
            if (isPassivePassValid(generation, clearCount, host)) throw changed;
            completed = true;
        } finally {
            mAdapterViewManager.endSceneBindings();
            mAdapterViewManager.endPassiveLayoutPass();
            finishDetachedViews();
            if (!completed && window == mPassiveWindow) {
                clearScene();
            }
        }
        final boolean passValid = isPassivePassValid(generation, clearCount, host);
        if (passValid) {
            if (mSceneOrderChanged) restoreSceneOrder();
            mAdapterViewManager.finishUpdateLayout();
            finishDetachedViews();
            mSceneNeedsLayout = false;
        }
        if (window == mPassiveWindow && !passValid) {
            clearScene();
            return;
        }
        if (window != mPassiveWindow) return;
        final boolean forceRedraw =
                clipModeChanged || baseClipChanged || neededLayout || mSceneOrderChanged;
        invalidatePassiveView(forceRedraw, moved);
    }

    /**
     * Returns the scroll-axis clip start coordinate used for isolated parallax scenes.
     *
     * @return clip start coordinate in pixels
     */
    protected final int sceneClipStart() {
        return mViewGroup.getClipToPadding() ? getStartSizePadding() : 0;
    }

    /**
     * Returns the scroll-axis clip start used to admit passive parallax children, including any
     * 1-pixel sub-pixel lead expansion.
     *
     * @return passive admission clip start in logical axis pixels
     */
    protected final int passiveSceneClipStart() {
        return mPassiveWindow != null ? mPassiveWindow.admitClipStart() : sceneClipStart();
    }

    final void clipPassiveScene(final Canvas canvas) {
        if (mViewGroup.getClipToPadding()) {
            canvas.clipRect(
                    mViewGroup.getPaddingLeft(),
                    mViewGroup.getPaddingTop(),
                    mViewGroup.getWidth() - mViewGroup.getPaddingRight(),
                    mViewGroup.getHeight() - mViewGroup.getPaddingBottom());
        }
        if (!mSceneIsolated || mCells.isEmpty()) return;
        final int end = mOffset + getCellSize(mCells.get(0));
        final int from = mScrollDirectionManager.start(mOffset, end);
        final int to = mScrollDirectionManager.end(mOffset, end);
        if (isVerticalScroll()) canvas.clipRect(0, from, mViewGroup.getWidth(), to);
        else canvas.clipRect(from, 0, to, mViewGroup.getHeight());
    }

    final boolean resolvePassiveSceneClip(final Rect out) {
        if (!mSceneIsolated || mCells.isEmpty()) {
            return false;
        }
        final int end = mOffset + getCellSize(mCells.get(0));
        final int from = mScrollDirectionManager.start(mOffset, end);
        final int to = mScrollDirectionManager.end(mOffset, end);
        if (isVerticalScroll()) {
            out.set(0, from, mViewGroup.getWidth(), to);
        } else {
            out.set(from, 0, to, mViewGroup.getHeight());
        }
        return true;
    }

    private int sceneClipEnd() {
        final int end = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        return mViewGroup.getClipToPadding() ? end - getEndSizePadding() : end;
    }

    private ArrayList<Cell> acquirePassiveScratch(final int minSize) {
        ArrayList<Cell> scratch = mPassiveScratch;
        if (scratch != null) {
            mPassiveScratch = null;
        } else {
            scratch = new ArrayList<>(minSize);
        }
        while (scratch.size() < minSize) {
            scratch.add(null);
        }
        return scratch;
    }

    private void releasePassiveScratch(final ArrayList<Cell> scratch, final int usedSize) {
        final int clearLimit = Math.min(usedSize, scratch.size());
        for (int index = 0; index < clearLimit; index++) {
            scratch.set(index, null);
        }
        if (mPassiveScratch == null && isPassive() && !mDetached) {
            mPassiveScratch = scratch;
        }
    }

    private ArrayList<Cell> acquirePassiveOutgoing() {
        final ArrayList<Cell> outgoing = mPassiveOutgoing;
        if (outgoing != null) {
            mPassiveOutgoing = null;
            return outgoing;
        }
        return new ArrayList<>();
    }

    private void releasePassiveOutgoing(final ArrayList<Cell> outgoing) {
        outgoing.clear();
        if (mPassiveOutgoing == null && isPassive() && !mDetached) {
            mPassiveOutgoing = outgoing;
        }
    }

    private enum PassiveChange {
        NONE,
        MOVED,
        RESIZED
    }

    private PassiveChange reconcilePassiveWindow(
            final long generation, final int clearCount, final int clipStart, final int clipEnd) {
        final int count = getCellCount();
        final int first = mPassiveWindow.first();
        final int size = mPassiveWindow.size();
        final AdapterViewHandler host = mCellHost;
        final int expectedBindingGen = bindingGeneration();
        final ArrayList<Cell> scratch = acquirePassiveScratch(size);
        final ArrayList<Cell> outgoing = acquirePassiveOutgoing();
        boolean moved = false;
        boolean resized = false;
        try {
            final int oldCount = mCells.size();
            int retainedCount = 0;
            int lastTarget = -1;
            for (int index = 0; index < oldCount; index++) {
                final Cell cell = mCells.get(index);
                final long distance =
                        Math.floorMod((long) mStartCellPosition + index - first, (long) count);
                if (distance < size) {
                    final int target = (int) distance;
                    if (scratch.get(target) == null) {
                        if (target < lastTarget) {
                            mSceneOrderChanged = true;
                        }
                        lastTarget = target;
                        scratch.set(target, cell);
                        retainedCount++;
                    } else {
                        outgoing.add(cell);
                    }
                } else {
                    outgoing.add(cell);
                }
            }
            if (!outgoing.isEmpty() || mSceneOrderChanged) {
                mCells.clear();
                for (int target = 0; target < size; target++) {
                    final Cell cell = scratch.get(target);
                    if (cell != null) {
                        mCells.add(cell);
                    }
                }
            }
            final boolean mayReuse = retainedCount < size || usesViewportTiles();
            int incomingFirst = INVALID_POSITION;
            int incomingLast = INVALID_POSITION;
            boolean incomingWraps = false;
            if (size > 0 && count > 0 && mAdapterViewManager.getPrefetchCount() > 0) {
                final int adapterCount = getAdapterCount();
                if (adapterCount > 0) {
                    final int lastOrdinal = (int) floorMod((long) first + size - 1L, count);
                    incomingFirst =
                            Math.max(
                                    0,
                                    Math.min(
                                            adapterCount - 1,
                                            getFirstAdapterPositionInCell(first)));
                    incomingLast =
                            Math.max(
                                    0,
                                    Math.min(
                                            adapterCount - 1,
                                            getLastAdapterPositionInCell(lastOrdinal)));
                    incomingWraps = incomingFirst > incomingLast;
                }
            }
            while (!outgoing.isEmpty()) {
                final Cell cell = outgoing.remove(outgoing.size() - 1);
                removePassiveCell(
                        host,
                        cell,
                        mayReuse,
                        expectedBindingGen,
                        incomingFirst,
                        incomingLast,
                        incomingWraps);
                if (!isPassivePassValid(generation, clearCount, host)) return PassiveChange.NONE;
            }
            // All retained cells are still in sequence except when a wrapping window starts on the
            // opposite side of the seam. Move those existing children into physical paint order.
            mStartCellPosition = first;
            mOffset = mPassiveWindow.start();
            int start = mOffset;
            int childIndex = 0;
            int ordinal = first;
            final int breadth = mScrollDirectionManager.getViewBreadth(mViewGroup);
            final int spacing = getCellSpacing();
            final boolean virtualTiles = usesViewportTiles();
            for (int index = 0; index < size; index++) {
                final int position = getFirstAdapterPositionInCell(ordinal);
                final Cell retained = scratch.get(index);
                final Cell cell;
                if (retained != null) {
                    cell = retained;
                } else {
                    cell = getLayoutCell(position);
                    if (!isPassivePassValid(generation, clearCount, host)) {
                        for (int member = getCellViewCount(cell) - 1; member >= 0; member--) {
                            releaseSupersededViewportView(getCellView(cell, member));
                        }
                        retireCell(cell);
                        return PassiveChange.NONE;
                    }
                    mCells.add(index, cell);
                }
                final RowMeasurement rows = AdapterViewManager.rows(mAdapterViewManager);
                final boolean translate = retained != null && !mSceneNeedsLayout;
                final int displacement = translate ? start - getPlacedSceneStart(cell) : 0;
                final PassiveChange entry =
                        rows == null
                                ? PassiveChange.NONE
                                : attachPassiveRows(
                                        rows,
                                        cell,
                                        position,
                                        childIndex,
                                        start,
                                        retained != null,
                                        displacement);
                if (!isPassivePassValid(generation, clearCount, host)) return PassiveChange.NONE;
                resized |= entry == PassiveChange.RESIZED;
                final int extent = mSceneGeometry.observe(ordinal, getCellSize(cell));
                if (!isPassivePassValid(generation, clearCount, host)) return PassiveChange.NONE;
                final int end = start + extent;
                if (translate && entry == PassiveChange.NONE) {
                    if (displacement != 0) {
                        offsetCell(cell, displacement);
                        moved = true;
                    }
                } else {
                    layoutCell(cell, start, end, position, breadth, spacing);
                    moved = true;
                }
                if (!isPassivePassValid(generation, clearCount, host)) return PassiveChange.NONE;
                if (!virtualTiles) {
                    childIndex =
                            admitPassiveMembers(
                                    host,
                                    cell,
                                    position,
                                    childIndex,
                                    clipStart,
                                    clipEnd,
                                    generation,
                                    clearCount);
                    if (!isPassivePassValid(generation, clearCount, host))
                        return PassiveChange.NONE;
                }
                start = end + spacing;
                ordinal++;
                if (ordinal == count) ordinal = 0;
            }
            mNextCellOffset = start;
            mLayoutCellCount = size;
            return resized
                    ? PassiveChange.RESIZED
                    : moved ? PassiveChange.MOVED : PassiveChange.NONE;
        } finally {
            while (!outgoing.isEmpty()) {
                final Cell cell = outgoing.remove(outgoing.size() - 1);
                removePassiveCell(host, cell, false, expectedBindingGen);
            }
            releasePassiveOutgoing(outgoing);
            releasePassiveScratch(scratch, size);
        }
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

    private void restoreSceneOrder() {
        int drawIndex = 0;
        boolean reordered = false;
        for (int index = 0; index < mCells.size(); index++) {
            final Cell cell = mCells.get(index);
            for (int member = 0; member < getCellViewCount(cell); member++) {
                final View child = getCellView(cell, member);
                if (child.getParent() != mViewGroup) continue;
                if (mViewGroup.getChildAt(drawIndex++) != child) reordered = true;
                if (reordered) mViewGroup.bringChildToFront(child);
            }
        }
    }

    private PassiveChange attachPassiveRows(
            final RowMeasurement rows,
            final Cell cell,
            final int first,
            final int childIndex,
            final int start,
            final boolean retained,
            final int displacement) {
        final long generation = mSceneGeometry.generation();
        final int clears = mPassiveClearCount;
        final AdapterViewHandler host = mCellHost;
        if (!rows.isGrid()) {
            final View row = getCellView(cell, 0);
            if (start >= mSceneClipEnd || row.getParent() != null || !rows.needsDirection(row))
                return PassiveChange.NONE;
            final int extent = getCellSize(cell);
            if (extent <= 0 || (long) start + extent <= mSceneClipStart) return PassiveChange.NONE;
            prepareNestedCollectionViewForReattach(row);
            if (!isPassivePassValid(generation, clears, host)) return PassiveChange.NONE;
            attachViewportView(row, first, childIndex);
            if (!isPassivePassValid(generation, clears, host)) return PassiveChange.NONE;
            rows.measureAttachedProbe(
                    row, getChildWidthMeasureSpec(0), getChildHeightMeasureSpec(0), retained);
            return PassiveChange.MOVED;
        }
        final int count = getCellViewCount(cell);
        int insertion = childIndex;
        boolean entered = false;
        boolean translate = retained && !mSceneNeedsLayout;
        int maximum = -1;
        int original = -1;
        for (int member = 0; member < count; member++) {
            final View view = getCellView(cell, member);
            if (view.getParent() == mViewGroup) {
                insertion++;
                continue;
            }
            final int size = getViewSize(view);
            if (size <= 0) continue;
            if (maximum < 0) {
                maximum = getCellSize(cell);
                original = maximum;
            }
            final long end =
                    translate
                            ? (long) displacement + getViewEnd(view)
                            : (long) start + gridMemberEnd(maximum, size);
            if (end <= mSceneClipStart || end - size >= mSceneClipEnd) continue;
            rows.attachGridMember(view, first + member, insertion++, true, retained);
            if (!isPassivePassValid(generation, clears, host)) return PassiveChange.NONE;
            entered = true;
            final int measured = getViewSize(view);
            if (measured > maximum || (size == maximum && measured < maximum)) {
                final int updated = getCellSize(cell);
                if (updated != maximum) {
                    maximum = updated;
                    translate = false;
                    insertion = childIndex;
                    member = -1;
                }
            }
        }
        if (maximum != original) return PassiveChange.RESIZED;
        return entered ? PassiveChange.MOVED : PassiveChange.NONE;
    }

    private int gridMemberEnd(final int maximum, final int size) {
        final GridLayoutManagerAttributes gravity =
                (GridLayoutManagerAttributes) mLayoutManagerAttributes;
        if (isVerticalScroll() ? gravity.isBottom() : gravity.isRight())
            return maximum - getCellSpacing();
        if (isVerticalScroll() ? gravity.isTop() : gravity.isLeft()) return size;
        return size + (maximum - size) / 2;
    }

    private int admitPassiveMembers(
            final AdapterViewHandler host,
            final Cell cell,
            final int first,
            int childIndex,
            final int clipStart,
            final int clipEnd,
            final long generation,
            final int clearCount) {
        final int count = getCellViewCount(cell);
        for (int member = 0; member < count; member++) {
            final View view = getCellView(cell, member);
            final int start = getViewStart(view);
            final int end = getViewEnd(view);
            final boolean visible = start < clipEnd && end > clipStart && end > start;
            if (visible) {
                if (!mAdapterViewManager.isInViewport(view)) {
                    attachViewportView(view, first + member, childIndex);
                    if (!isPassivePassValid(generation, clearCount, host)) return childIndex;
                }
                childIndex++;
            } else if (mAdapterViewManager.clearInViewport(view)) {
                clearPressedView(view);
                host.removeViewInAdapterView(view);
                if (!isPassivePassValid(generation, clearCount, host)) return childIndex;
            }
        }
        return childIndex;
    }

    private void removePassiveCell(
            final AdapterViewHandler host,
            final Cell cell,
            final boolean mayReuse,
            final int expectedBindingGen) {
        removePassiveCell(
                host,
                cell,
                mayReuse,
                expectedBindingGen,
                INVALID_POSITION,
                INVALID_POSITION,
                false);
    }

    private void removePassiveCell(
            final AdapterViewHandler host,
            final Cell cell,
            final boolean mayReuse,
            final int expectedBindingGen,
            final int incomingFirst,
            final int incomingLast,
            final boolean incomingWraps) {
        for (int member = getCellViewCount(cell) - 1; member >= 0; member--) {
            final View view = getCellView(cell, member);
            final boolean inViewport = mAdapterViewManager.isInViewport(view);
            if (inViewport || view.getParent() == mViewGroup) {
                final boolean keepTemporarily =
                        inViewport && mayReuse && mAdapterViewManager.canReuseInPass(view);
                detachOrRemoveOutgoingView(host, view, keepTemporarily);
            }
            mAdapterViewManager.clearInViewport(view);
            if (bindingGeneration() != expectedBindingGen) {
                if (mDetached) {
                    mAdapterViewManager.discard(view);
                } else {
                    mAdapterViewManager.recycle(view);
                }
            } else if (incomingFirst >= 0) {
                final int evictionPos =
                        mPassivePrefetchCount > 0 && mPassivePrefetchScenes != null
                                ? mAdapterViewManager.getPrefetchEvictionPosition()
                                : INVALID_POSITION;
                final boolean protectVictim =
                        evictionPos != INVALID_POSITION && isInPassivePrefetchScenes(evictionPos);
                mAdapterViewManager.recyclePassiveOutgoing(
                        view, incomingFirst, incomingLast, incomingWraps, protectVictim);
            } else {
                mAdapterViewManager.recycleDetached(view);
            }
        }
        retireCell(cell);
    }

    private void notifySceneHost() {
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup).sceneDataChanged();
        }
    }

    /**
     * Returns the first adapter position represented by the leading drawn cell.
     *
     * @return first drawn adapter position
     */
    protected final int getFirstDrawnAdapterPosition() {
        return getFirstAdapterPositionInCell(mStartCellPosition);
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
        mStartCellPosition = getCellPosition(adapterPosition);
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
        if (hasPendingJump()) {
            applyPendingJump(mCellHost, false);
        }
        if (mCells.isEmpty()) {
            if (mCellHost == null || isPassive()) return;
            if (!mAStopIsOwedToAJump) {
                retainGridAnchor();
                return;
            }
            if (mUpdateAnchor == null) {
                final int selected = getSelectedPosition();
                final int position =
                        selected != INVALID_POSITION
                                        && getCellPosition(selected) == mStartCellPosition
                                ? selected
                                : getFirstDrawnAdapterPosition();
                mUpdateAnchor = new UpdateTarget(position, stableIdAt(position));
            }
            cancelGridMotion();
            return;
        }
        if (isPassive()) {
            releaseDrawnCells();
            return;
        }
        final View focused = mViewGroup.findFocus();
        final View focusedRow = mViewGroup.getFocusedChild();
        rememberGridTargets();
        retainGridAnchor();
        cancelGridMotion();
        if (!regroupDrawnRows(null, true, false, true, INVALID_POSITION)) releaseDrawnCells();
        if (focused != null && focusedRow != null && focusedRow.getParent() == null) {
            focused.requestLayout();
        }
    }

    private void retainGridAnchor() {
        if (mFocusTarget != null) discardReflowAnchor();
        else if (mUpdateAnchor != null) rememberReflowAnchor(mUpdateAnchor.getPosition(), mOffset);
    }

    void rememberReflowAnchor(final int position, final int offset) {}

    void discardReflowAnchor() {}

    private void rememberGridTargets() {
        final UpdateTarget visibleFocus = visibleGridFocus();
        captureFocusRestoreState(focusToRestore(visibleFocus));
        final Cell anchor = gridAnchorCell(visibleFocus);
        mUpdateAnchor = gridAnchorOf(anchor, visibleFocus);
        mOffset = getPlacedSceneStart(anchor);
        if (usesViewportTiles()) {
            mRuntimeAnchor =
                    RuntimeLayoutAnchor.capture(
                            this, visibleFocus, mUpdateAnchor, mLastLayoutStartPadding);
        }
    }

    private UpdateTarget focusToRestore(final UpdateTarget visibleFocus) {
        if (visibleFocus != null || (!hasPinnedChildren() && getPinnedHeading() == null))
            return visibleFocus;
        return UpdateTarget.forDrawnView(mViewGroup.getFocusedChild(), this);
    }

    private void cancelGridMotion() {
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup).cancelForGridReflow();
        }
        mAStopIsOwedToAJump = true;
        mHeldCell = null;
    }

    /** Completes a grid reflow using the previously captured anchor. */
    protected final void endGridReflow() {
        endGridReflow(false);
    }

    /**
     * Completes a grid reflow and optionally recomputes anchor placement for a new layout policy.
     *
     * @param newPolicy {@code true} when a section layout policy changed during reflow
     */
    protected final void endGridReflow(final boolean newPolicy) {
        final RuntimeLayoutAnchor anchor = mRuntimeAnchor;
        if (newPolicy && anchor != null && anchor.mItem.getPosition() >= 0) {
            final UpdateTarget body = anchor.mItem;
            final int position = body.getPosition();
            final int bodyStart = policyCellStart(position, anchor.mEdge);
            final UpdateTarget heading = anchor.mHeading;
            final boolean useHeading =
                    heading != null
                            && heading.getPosition() >= 0
                            && !headingKeepsEdge(
                                    heading.getPosition(),
                                    anchor.mHeadingEdge,
                                    position,
                                    bodyStart);
            final UpdateTarget chosen = useHeading ? heading : body;
            final int start =
                    useHeading
                            ? policyCellStart(heading.getPosition(), anchor.mHeadingEdge)
                            : bodyStart;
            if (mRuntimeAnchor == anchor && body.getPosition() == position) {
                mUpdateAnchor = UpdateTarget.copy(chosen);
                mOffset = start;
            }
        }
        if (mUpdateAnchor != null) {
            mStartCellPosition = getCellPosition(mUpdateAnchor.getPosition());
        }
        if (mSceneGeometry != null) mSceneGeometry.reconfigured();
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
            final long index = getCellIndexOf(ordinal);
            if (isDrawn(index)) return memberEnd(mCells.get((int) index), position - first);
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

    private static int drawingCoordinate(final long value) {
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

    private Cell gridAnchorCell(final UpdateTarget focus) {
        if (focus != null) {
            final Cell focused = getCellContainingView(mViewGroup.getFocusedChild());
            if (focused != null) return focused;
        }
        final int preferred = preferredAnchorCellIndex();
        if (preferred >= 0 && preferred < mCells.size()) {
            return mCells.get(preferred);
        }
        for (final Cell cell : mCells) {
            if (firstVisibleGridMember(cell) != null) return cell;
        }
        return mCells.get(0);
    }

    int preferredAnchorCellIndex() {
        return INVALID_POSITION;
    }

    private UpdateTarget gridAnchorOf(final Cell cell, final UpdateTarget focus) {
        if (focus != null) return UpdateTarget.copy(focus);
        final View first = firstVisibleGridMember(cell);
        return first == null ? anchorOf(cell) : UpdateTarget.forDrawnView(first, this);
    }

    private View firstVisibleGridMember(final Cell cell) {
        final int count = getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            final View row = getCellView(cell, index);
            if (row != getPinnedHeading()
                    && row.getVisibility() == View.VISIBLE
                    && gridRectIntersectsViewport(
                            row.getLeft(), row.getTop(), row.getRight(), row.getBottom()))
                return row;
        }
        return null;
    }

    private UpdateTarget visibleGridFocus() {
        final View row = mViewGroup.getFocusedChild();
        if (row == null || row == getPinnedHeading()) return null;
        final View focused = row.findFocus();
        return visibleGridDescendant(row, focused) ? UpdateTarget.forDrawnView(row, this) : null;
    }

    final boolean visibleGridDescendant(final View row, final View descendant) {
        if (descendant == null || descendant.getVisibility() != View.VISIBLE) return false;
        final Rect bounds = mDescendantBounds;
        descendant.getDrawingRect(bounds);
        mViewGroup.offsetDescendantRectToMyCoords(descendant, bounds);
        return bounds.intersect(row.getLeft(), row.getTop(), row.getRight(), row.getBottom())
                && gridRectIntersectsViewport(bounds.left, bounds.top, bounds.right, bounds.bottom);
    }

    final boolean gridRectIntersectsViewport(
            final int left, final int top, final int right, final int bottom) {
        final boolean padded = mViewGroup.getClipToPadding();
        return right > left
                && bottom > top
                && right > (padded ? mViewGroup.getPaddingLeft() : 0)
                && bottom > (padded ? mViewGroup.getPaddingTop() : 0)
                && left < mViewGroup.getWidth() - (padded ? mViewGroup.getPaddingRight() : 0)
                && top < mViewGroup.getHeight() - (padded ? mViewGroup.getPaddingBottom() : 0);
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
        resolveLogicalDirection();
        if (mSceneGeometry != null) {
            mSceneNeedsLayout = true;
            mSceneGeometry.measured();
        }
        if (!isPassive()) restoreWhenDataArrives();
        final int previousWidthSpec = mWidthMeasureSpec;
        final int previousHeightSpec = mHeightMeasureSpec;
        mWidthMeasureSpec = widthMeasureSpec;
        mHeightMeasureSpec = heightMeasureSpec;
        final boolean specsUnchanged =
                widthMeasureSpec == previousWidthSpec && heightMeasureSpec == previousHeightSpec;
        if (specsUnchanged && pendingJumpReplacesCells()) {
            return;
        }
        final int generation = bindingGeneration();
        final int clearCount = passiveClearCount();
        for (int index = 0; index < mCells.size(); index++) {
            measure(mCells.get(index), viewGroup);
            if (generation != bindingGeneration() || clearCount != passiveClearCount()) return;
        }
    }

    private boolean pendingJumpReplacesCells() {
        if (!hasPendingJump()) {
            return false;
        }
        if (hasExplicitReadingLine() || this instanceof SpatialLayout) {
            return !isPositionDrawn(mPendingJumpPosition);
        }
        return true;
    }

    /**
     * Resolves the host's breadth dimension for {@code WRAP_CONTENT} or exact measurement.
     *
     * @param viewGroup host collection view
     * @param breadthMeasureSpec breadth-axis measure specification
     * @return resolved breadth in pixels
     */
    public int measureBreadth(final ViewGroup viewGroup, final int breadthMeasureSpec) {
        final int mode = View.MeasureSpec.getMode(breadthMeasureSpec);
        final int specBreadth = View.MeasureSpec.getSize(breadthMeasureSpec);
        switch (mode) {
            case View.MeasureSpec.AT_MOST:
                return getWrappedBreadthWithin(viewGroup, specBreadth);
            case View.MeasureSpec.UNSPECIFIED:
                return getWrappedBreadth(viewGroup);
            case View.MeasureSpec.EXACTLY:
            default:
                return useTheSpecBreadth(specBreadth);
        }
    }

    private int useTheSpecBreadth(final int specBreadth) {
        mMeasuredContentBreadth = NOT_WRAPPING;
        return specBreadth;
    }

    private int getWrappedBreadthWithin(final ViewGroup viewGroup, final int specBreadth) {
        final int wrappedBreadth = getWrappedBreadth(viewGroup);
        return Math.min(wrappedBreadth, specBreadth);
    }

    private int getWrappedBreadth(final ViewGroup viewGroup) {
        final int contentBreadth = getContentBreadth(viewGroup);
        final int breadthPadding = mScrollDirectionManager.getViewGroupBreadthPadding(viewGroup);
        mMeasuredContentBreadth = contentBreadth;
        return contentBreadth + breadthPadding;
    }

    /** Requests a fresh traversal after the current measure or layout has returned. */
    protected final void postRequestLayout() {
        mViewGroup.post(mRequestLayoutRunnable);
    }

    private void requestLayoutWhenADrawnCellOutgrowsTheMeasure() {
        final boolean isWrapping = mMeasuredContentBreadth != NOT_WRAPPING;
        if (!isWrapping) return;

        final int largestDrawnCellBreadth = getLargestDrawnCellBreadth();
        final boolean aDrawnCellOutgrewTheMeasure =
                largestDrawnCellBreadth > mMeasuredContentBreadth;
        if (!aDrawnCellOutgrewTheMeasure) return;

        mMeasuredContentBreadth = largestDrawnCellBreadth;
        postRequestLayout();
    }

    private int getContentBreadth(final ViewGroup viewGroup) {
        if (pendingJumpReplacesCells()) {
            final int adapterCount = getAdapterCount();
            if (adapterCount == 0) {
                return NO_BREADTH;
            }
            final int targetPosition = getSelectionPosition(mPendingJumpPosition, adapterCount);
            final int startCellPosition = getCellPosition(targetPosition);
            return getLargestViewportCellBreadth(viewGroup, startCellPosition);
        }
        final boolean cellsAreDrawn = !mCells.isEmpty();
        if (cellsAreDrawn) return getLargestDrawnCellBreadth();
        return getLargestViewportCellBreadth(viewGroup, getStartCellPositionToDraw());
    }

    private int getLargestDrawnCellBreadth() {
        int largestBreadth = NO_BREADTH;
        for (int cellIndex = 0; cellIndex < mCells.size(); cellIndex++) {
            final Cell cell = mCells.get(cellIndex);
            final int cellBreadth = getCellBreadth(cell);
            largestBreadth = Math.max(largestBreadth, cellBreadth);
        }
        return largestBreadth;
    }

    private int getLargestViewportCellBreadth(
            final ViewGroup viewGroup, final int initialStartCellPosition) {
        final boolean adapterIsEmpty = mAdapterViewManager.isEmpty();
        if (adapterIsEmpty) return NO_BREADTH;

        final int viewGroupSize = mScrollDirectionManager.getViewGroupSize(viewGroup);
        final int cellSpacing = getCellSpacing();
        final int cellCount = windowCellLimit();
        final int adapterCount = getAdapterCount();
        final int generation = mAdapterViewManager.bindingGeneration();
        int largestBreadth = NO_BREADTH;
        int nextCellStart = getStartSizePadding();
        int cellPosition = initialStartCellPosition;
        final int firstAdapterPosition = getFirstAdapterPositionInCell(cellPosition);
        if (firstAdapterPosition >= adapterCount) {
            final int lastAdapterPosition = Math.max(adapterCount - 1, 0);
            cellPosition = getCellPosition(lastAdapterPosition);
        }
        for (int cellsMeasured = 0; cellsMeasured < cellCount; cellsMeasured++) {
            final boolean viewportIsFilled = nextCellStart > viewGroupSize;
            if (viewportIsFilled) break;

            final int adapterPosition = getFirstAdapterPositionInCell(cellPosition);
            final boolean aboveCount = adapterPosition >= adapterCount;
            if (aboveCount) break;

            final Cell cell = getCell(adapterPosition);
            final int cellBreadth = getCellBreadth(cell);
            final int cellSize = getCellSize(cell);
            final int viewCount = getCellViewCount(cell);
            for (int index = 0; index < viewCount; index++) {
                mAdapterViewManager.recycleMeasured(getCellView(cell, index), generation);
            }
            retireCell(cell);
            if (generation != mAdapterViewManager.bindingGeneration()) break;
            final int cellStep = cellSize + cellSpacing;
            largestBreadth = Math.max(largestBreadth, cellBreadth);
            nextCellStart += cellStep;
            cellPosition = incrementCellPosition(cellPosition);
        }
        return largestBreadth;
    }

    private int getStartCellPositionToDraw() {
        final int startCell = mStartCellPosition < 0 ? 0 : mStartCellPosition;
        final int adapterCount = getAdapterCount();
        final int firstAdapterPosition = getFirstAdapterPositionInCell(startCell);
        final boolean startIsPastTheAdapter = firstAdapterPosition >= adapterCount;
        if (!startIsPastTheAdapter) return startCell;

        final int lastAdapterPosition = Math.max(adapterCount - 1, 0);
        return getCellPosition(lastAdapterPosition);
    }

    private void recycleViews(final Cell cell) {
        for (int viewIndex = getCellViewCount(cell) - 1; viewIndex >= 0; viewIndex--) {
            final View view = getCellView(cell, viewIndex);
            if (AdapterViewManager.rows(mAdapterViewManager) != null
                    && view.getParent() == mViewGroup) {
                releaseSupersededViewportView(view);
            } else {
                mAdapterViewManager.recycle(view);
            }
        }
        retireCell(cell);
    }

    private void retireCell(final Cell cell) {
        if (cell == mHeldCell) {
            mHeldCell = null;
        }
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
                !(host instanceof AbstractAdapterView) || view.getParent() == host;
        if (parentValid
                && isAttachHostValid(host, generation, clearCount)
                && (!tracked || mAdapterViewManager.isAttached(view))) {
            mAdapterViewManager.markInViewport(view, position);
        }
    }

    private boolean isAttachHostValid(
            final AdapterViewHandler host, final int generation, final int clearCount) {
        return generation == bindingGeneration()
                && clearCount == mPassiveClearCount
                && mCellHost == host;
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
        detachOrRemoveOutgoingView(host, view, keepTemporarily);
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
        detachOrRemoveOutgoingView(host, view, mAdapterViewManager.canCacheOutgoing(view));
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
     * Updates or discards geometry when {@code insertedCount} items are prepended at position
     * {@code 0}. Subclasses with incremental extent indices may override this to shift or splice
     * existing measurements instead of discarding them.
     *
     * @param insertedCount positive number of items inserted at adapter position {@code 0}
     * @return {@code true} if existing drawn cells must be regrouped
     */
    protected boolean onItemsPrependedGeometry(final int insertedCount) {
        return invalidateItemGeometry(0, insertedCount, true);
    }

    /**
     * Discards affected geometry and reports whether drawn cells need to be regrouped.
     *
     * @param firstPosition first affected adapter position
     * @param endPosition exclusive end of the affected adapter range
     * @param structureChanged {@code true} if item positions shifted structurally
     * @return {@code true} if existing drawn cells must be regrouped
     */
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        invalidatePixelIndex();
        return false;
    }

    /**
     * Prepares an exact pixel index when all cell sizes are known for this frame.
     *
     * @return {@code true} when an exact pixel index is ready
     */
    protected boolean preparePixelIndex() {
        return false;
    }

    /**
     * Returns whether querying the total indexed content extent is cheap without scanning
     * unmaterialized items.
     *
     * @return {@code true} when {@link #getIndexedCellStart(int)} at {@link #getCellCount()} is
     *     available without an upfront linear scan
     */
    protected boolean hasFastTotalExtent() {
        return true;
    }

    /**
     * Prepares a disjoint seek, optionally using a verified local measured span without promising a
     * complete content index.
     *
     * @param prepend {@code true} when the seek moves toward earlier cells, {@code false} otherwise
     * @return {@code true} when a full index or verified local span is ready for the seek
     */
    protected boolean prepareFiniteSeek(final boolean prepend) {
        return preparePixelIndex();
    }

    /** Clears temporary seek state when a disjoint seek falls back to measured layout. */
    protected void abortFiniteSeek() {
        finishFiniteSeek();
    }

    /** Releases any temporary local span prepared for a disjoint seek. */
    protected void finishFiniteSeek() {}

    /**
     * Records the active disjoint seek range so measured extent patches can detect whether the
     * computed destination offset changed.
     *
     * @param sourceCell starting cell ordinal before the jump
     * @param destinationCell landing cell ordinal selected by the index
     * @param clamped {@code true} when endpoint overshoot clamped the landing offset
     */
    protected void beginIndexedSeek(
            final int sourceCell, final int destinationCell, final boolean clamped) {}

    /**
     * Returns whether an extent patch observed during the active disjoint seek requires re-seeking
     * from the original source cell.
     *
     * @return {@code true} to re-run the disjoint seek with the patched index
     */
    protected boolean indexedSeekNeedsReseek() {
        return false;
    }

    /** Retires the active pixel index after bounded re-seek attempts are exhausted. */
    protected void failIndexedSeek() {}

    /**
     * Exact content coordinate of a cell, including the exclusive end of the final cell step.
     *
     * @param cellPosition cell ordinal in {@code [0, getCellCount()]}
     * @return exact start pixel coordinate, or {@code -1} when unavailable
     */
    protected long getIndexedCellStart(final int cellPosition) {
        return -1;
    }

    /**
     * Returns the lowest adapter position bound inside a drawn {@code cell}.
     *
     * @param cell drawn cell
     * @return first adapter position in {@code cell}
     */
    public int getFirstPositionInDrawnCell(final Cell cell) {
        return getPosition(getFirstAdapterPositionView(cell));
    }

    /**
     * Returns the highest adapter position bound inside a drawn {@code cell}.
     *
     * @param cell drawn cell
     * @return last adapter position in {@code cell}
     */
    public int getLastPositionInDrawnCell(final Cell cell) {
        return getPosition(getLastAdapterPositionView(cell));
    }

    /**
     * Returns the representative adapter position for selection and state queries in {@code cell}.
     *
     * @param cell drawn cell
     * @return representative adapter position
     */
    protected int getRepresentativePosition(final Cell cell) {
        return getPosition(getView(cell));
    }

    /**
     * Returns the stable ID used to anchor {@code cell} across data updates, if available.
     *
     * @param cell drawn cell
     * @return stable anchor ID, or {@code null}
     */
    protected Long getAnchorId(final Cell cell) {
        return mAdapterViewManager.getBoundId(getFirstAdapterPositionView(cell));
    }

    /**
     * Returns the adapter position awaiting focus restoration after a data update or reflow.
     *
     * @return target adapter position, or {@link #INVALID_POSITION}
     */
    protected final int getFocusPositionToRestore() {
        return mFocusTarget == null ? INVALID_POSITION : mFocusTarget.getPosition();
    }

    /**
     * Returns whether the current adapter exposes a stable ID for {@code position}.
     *
     * @param position adapter item position
     * @return {@code true} when the adapter has stable IDs and {@code position} is in bounds
     */
    protected final boolean hasStableIdAt(final int position) {
        return mAdapterViewManager.hasStableIdAt(position);
    }

    /**
     * Returns the primitive stable adapter ID at {@code position}. Callers must verify {@link
     * #hasStableIdAt(int)} first.
     *
     * @param position adapter item position
     * @return stable item ID at {@code position}
     */
    protected final long stableIdValueAt(final int position) {
        return mAdapterViewManager.stableIdValueAt(position);
    }

    /**
     * Returns the stable adapter ID at {@code position}, or {@code null} without stable IDs.
     *
     * @param position adapter item position
     * @return stable item ID, or {@code null}
     */
    protected final Long stableIdAt(final int position) {
        return mAdapterViewManager.stableIdAt(position);
    }

    /**
     * Positions all child views of {@code cell} within the given scroll-axis interval.
     *
     * @param cell cell to lay out
     * @param cellStart leading coordinate along the scroll axis in pixels
     * @param cellEnd trailing coordinate along the scroll axis in pixels
     * @param firstAdapterPositionInCell first adapter position represented by {@code cell}
     * @param breadth available breadth perpendicular to the scroll axis in pixels
     * @param cellSpacing inter-item spacing in pixels
     */
    public abstract void layoutCell(
            final Cell cell,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing);

    /**
     * Measures all child views inside {@code cell}.
     *
     * @param cell cell to measure
     * @param viewGroup host collection view
     */
    public abstract void measure(final Cell cell, final ViewGroup viewGroup);

    /**
     * Returns the child view with the highest adapter position in {@code cell}.
     *
     * @param cell layout cell
     * @return last-position child view
     */
    public abstract View getLastAdapterPositionView(final Cell cell);

    /**
     * Returns the child view with the lowest adapter position in {@code cell}.
     *
     * @param cell layout cell
     * @return first-position child view
     */
    public abstract View getFirstAdapterPositionView(final Cell cell);

    /**
     * Returns the total number of logical cells covering the current adapter.
     *
     * @return total cell count
     */
    protected abstract int getCellCount();

    /**
     * Returns the height measure spec size for the child at {@code position}.
     *
     * @param position adapter item position
     * @return height size in pixels
     */
    protected abstract int getChildHeightMeasureSpecSize(final int position);

    /**
     * Returns the width measure spec size for the child at {@code position}.
     *
     * @param position adapter item position
     * @return width size in pixels
     */
    protected abstract int getChildWidthMeasureSpecSize(final int position);

    /**
     * Maps an adapter item position to the ordinal of its containing cell.
     *
     * @param adapterPosition adapter item position
     * @return containing cell ordinal
     */
    protected abstract int getCellPosition(final int adapterPosition);

    /**
     * Returns the first adapter position placed inside the cell at {@code cellPosition}.
     *
     * @param cellPosition cell ordinal
     * @return first adapter position in the cell
     */
    protected abstract int getFirstAdapterPositionInCell(final int cellPosition);

    /**
     * Returns the child insertion index for a cell added at {@code drawCellPosition}.
     *
     * @param cells currently laid-out cells
     * @param drawCellPosition target index in {@code cells}
     * @return host view insertion index
     */
    protected abstract int getDrawPosition(final List<Cell> cells, final int drawCellPosition);

    /**
     * Returns the {@link android.view.View.MeasureSpec} mode for child width measurement.
     *
     * @return width measure spec mode
     */
    protected abstract int getChildWidthMeasureSpecMode();

    /**
     * Returns the {@link android.view.View.MeasureSpec} mode for child height measurement.
     *
     * @return height measure spec mode
     */
    protected abstract int getChildHeightMeasureSpecMode();

    /**
     * Performs a full layout pass of visible cells for the given host bounds and animation frame.
     *
     * @param adapterViewHandler host callback for attaching and detaching child views
     * @param animation animation frame descriptor carrying scroll displacement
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
        layoutFrame(adapterViewHandler, animation, left, top, right, bottom, false);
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
            layoutFrame(adapterViewHandler, animation, left, top, right, bottom, movementFrame);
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

    private void layoutFrame(
            final AdapterViewHandler adapterViewHandler,
            final Animation animation,
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        if (layoutPass(adapterViewHandler, animation, left, top, right, bottom, movementFrame))
            return;
        if (!layoutPass(adapterViewHandler, animation, left, top, right, bottom, false)) {
            postRequestLayout();
        }
    }

    private boolean layoutPass(
            final AdapterViewHandler adapterViewHandler,
            final Animation animation,
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        resolveLogicalDirection();
        restoreWhenDataArrives();
        if (mDeferredSelection) remapSelection(null);
        if (mDeferredSelection
                || shouldRetryRestore()
                || (mDeferredReveal != null && !resolveDeferredReveal())) {
            mFrameDisplacement = 0;
            postRequestLayout();
            return true;
        }
        if (mRetryReveal) {
            remapReveal(null);
            if (mRetryReveal) {
                mFrameDisplacement = 0;
                postRequestLayout();
                return true;
            }
        }
        final int size = mScrollDirectionManager.getDrawSize(left, top, right, bottom);
        mScrollDirectionManager.setViewport(size);
        final UpdateTarget reveal = mPendingReveal;
        final boolean revealing = reveal != null;
        final int revealGeneration = revealing ? bindingGeneration() : 0;
        final int committedStart = mStartCellPosition;
        final int committedOffset = mOffset;
        final boolean firstLayout = mIsFirstLayout;
        mCellHost = adapterViewHandler;
        mAdapterViewManager.beginLayoutPass();
        try {
            final int revealDisplacement = revealing ? prepareReveal(size) : 0;
            if (revealing && mPendingReveal == reveal) mBindingReveal = reveal;
            mCellHost = adapterViewHandler;
            if (!revealing && hasPendingJump()) {
                applyPendingJump(adapterViewHandler, true);
                mCellHost = adapterViewHandler;
            }
            mBindingSelection = !revealing && hasUndrawnSelection();
            mStartCellPosition = getStartCellPositionToDraw();

            if (mTailFollow != null
                    && mTailFollow.consume()
                    && !revealing
                    && !isAFingerDown()
                    && animation.getDisplacement() == 0
                    && animation.getSeekTarget() == Animation.NO_SEEK_TARGET) {
                placeAppendedTail(adapterViewHandler, size);
            }
            final int displacement =
                    revealing ? revealDisplacement : getDisplacementToApply(animation);
            if (!revealing && displacement != 0 && animation.isAGesture()) mHoldingReveal = false;
            if (this instanceof SpatialLayout) {
                return layoutSpatialWindow(
                        adapterViewHandler, (SpatialLayout) this, size, displacement);
            }

            final int breadth = mScrollDirectionManager.getDrawBreadth(left, top, right, bottom);
            final int newSize = size - getStartSizePadding() - getEndSizePadding();
            if (hasExplicitReadingLine()) {
                final int paddedBreadth =
                        breadth - getStartBreadthPadding() - getEndBreadthPadding();
                if (!revealing && alignmentViewportChanged(newSize, paddedBreadth))
                    rememberAlignmentTarget(mAlignmentSize);
                mAlignmentSize = newSize;
                mAlignmentBreadth = paddedBreadth;
                mAlignmentStartPadding = getStartSizePadding();
            }
            if (mIsFirstLayout) {
                initializeFirstLayoutAnchor(size, newSize);
            }

            final int animationId = animation.getId();
            final boolean continuedAnimation = animationId == mAnimationId;

            mLastLayoutStartPadding = getStartSizePadding();
            if (!continuedAnimation && !mCells.isEmpty()) {
                startAnimation(animation, newSize, displacement);
            } else if (continuedAnimation) {
                mAnimationDisplacement += displacement;
            }

            if (!movementFrame && !mAStopIsOwedToAJump) mOffset = remeasuredWindowStart(size);
            final int previousOffset = mOffset;
            final int adjust = setOffset(displacement, newSize);

            mAnimationDisplacement += adjust;

            mFrameDisplacement = displacement + adjust;

            final int viewportEnd = size;
            final long movedStart = (long) previousOffset + mFrameDisplacement;
            final int sourceCell = mStartCellPosition;
            final int seekGeneration = bindingGeneration();
            final boolean seekReversed = mScrollDirectionManager.reversed();
            final boolean seekStackFromEnd = mStackFromEnd;
            if (!mCells.isEmpty()) {
                syncBoundCacheViewport(mFrameDisplacement, viewportEnd);
            }
            try {
                final boolean indexed =
                        seekDisjointWindow(
                                movedStart,
                                viewportEnd,
                                seekGeneration,
                                seekReversed,
                                seekStackFromEnd);
                if (mCellHost == null) {
                    mCellHost = adapterViewHandler;
                    if (mIsFirstLayout) {
                        initializeFirstLayoutAnchor(size, newSize);
                        mAnimationDisplacement = 0;
                        mFrameDisplacement = 0;
                    }
                }
                if (movementFrame && !mCells.isEmpty()) {
                    moveCells(mFrameDisplacement, viewportEnd, breadth);
                } else {
                    layoutCells(viewportEnd, breadth);
                }

                final boolean prepend = movedStart > viewportEnd;
                int reseekAttempts = 0;
                while (indexed
                        && seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                        && measuredIndexIsValid()
                        && indexedSeekNeedsReseek()) {
                    reseekAttempts++;
                    if (reseekAttempts > MAX_PATCH_RESEEKS) {
                        failIndexedSeek();
                        break;
                    }
                    while (!mCells.isEmpty()) {
                        removeEdgeCell(mCells.size() - 1);
                    }
                    if (!reseekDisjointWindow(
                            sourceCell,
                            movedStart,
                            viewportEnd,
                            prepend,
                            seekGeneration,
                            seekReversed,
                            seekStackFromEnd)) {
                        if (seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
                            failIndexedSeek();
                        }
                        break;
                    }
                    layoutCells(viewportEnd, breadth);
                }

                final boolean replayRequired =
                        indexed
                                && seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                                && !measuredIndexIsValid();
                finishFiniteSeek();
                if (replayRequired) {
                    // A newly bound destination can disprove the metadata used to reach it. Replay
                    // the same displacement from the original cell using the ordinary measured
                    // walk.
                    while (!mCells.isEmpty()) {
                        removeEdgeCell(mCells.size() - 1);
                    }
                    mStartCellPosition = sourceCell;
                    mOffset = (int) movedStart;
                    layoutCells(viewportEnd, breadth);
                }
            } finally {
                finishFiniteSeek();
            }

            if (selectionNeedsRetry()) return false;
            if (mBindingReveal != null && revealGeneration != bindingGeneration()) {
                if (mCells.isEmpty()
                        && mUpdateAnchor == null
                        && !mIsFirstLayout
                        && !hasPendingJump()) {
                    mStartCellPosition = committedStart;
                    mOffset = committedOffset;
                    mIsFirstLayout = firstLayout;
                }
                if (reveal == mPendingReveal) return false;
            }
            if (mCellHost == null) {
                mCellHost = adapterViewHandler;
                if (mIsFirstLayout) {
                    initializeFirstLayoutAnchor(size, newSize);
                }
                mAnimationDisplacement = 0;
                mFrameDisplacement = 0;
                if (getAdapterCount() > 0 && mCells.isEmpty()) {
                    final int count = getCellCount();
                    if (count > 0) {
                        mStartCellPosition = Math.max(0, Math.min(mStartCellPosition, count - 1));
                    }
                    layoutCells(viewportEnd, breadth);
                }
            } else if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                    && mCells.isEmpty()
                    && getCellCount() > 0) {
                mStartCellPosition = Math.max(0, Math.min(mStartCellPosition, getCellCount() - 1));
            }

            // An offset placement can pass either finite end without a motion frame.
            final int endpointDirection =
                    revealing && mRevealEdge != null && !isCircular()
                            ? Integer.signum(mOffset)
                            : displacement;
            if (resetWhenNoCellsAreDrawn(newSize, endpointDirection)) {
                onAnimationStopped();
                mAnimationDisplacement = 0;
                mFrameDisplacement = 0;
                layoutCells(viewportEnd, breadth);
            }

            if (mAlignmentTarget != INVALID_POSITION && !mCells.isEmpty()) {
                final int position = clampToAdapter(mAlignmentTarget);
                final Cell cell = drawnScene(getCellPosition(position));
                if (cell != null)
                    applyOverScrollCorrection(
                            newSize, breadth, getSnapToPixelDistance(newSize, cell));
                if (selectionNeedsRetry()) return false;
                mAlignmentTarget = INVALID_POSITION;
            }
            correctOverScroll(newSize, breadth);
            holdTheSeekTarget(animation, displacement, newSize, breadth);
            requestLayoutWhenADrawnCellOutgrowsTheMeasure();
            stopWhenAJumpIsOwed();
            stopAndSelectWhenHeld(newSize);

            if (!mHoldingReveal && !hasPendingReveal() && !hasPendingJump()) {
                checkSelectWhileScrollingAttribute(newSize);
            }
            syncBoundCacheViewport(mFrameDisplacement, viewportEnd);
            synchronizeViewportChildren(viewportEnd);
            if (revealing && reveal == mPendingReveal && newSize > 0) {
                if (revealGeneration != bindingGeneration()) {
                    postRequestLayout();
                    return true;
                }
                commitReveal();
            }
            syncBoundCacheViewport(mFrameDisplacement, viewportEnd);
            finishWindowLayout(true);
            return true;
        } finally {
            mBindingReveal = null;
            mBindingSelection = false;
            mAdapterViewManager.endLayoutPass();
            finishDetachedViews();
            if (mDeferredReveal != null && mDeferredReveal == reveal) resolveDeferredReveal();
        }
    }

    private boolean resolveDeferredReveal() {
        final UpdateTarget reveal = mDeferredReveal;
        if (mHasSelectedId && !resolveSelection(null)) return false;
        final UpdateTarget focus = mFocusTarget;
        if (focus != null && focus.getId() != null) {
            final int generation = bindingGeneration();
            if (!focus.apply(null, mAdapterViewManager, false)) return false;
            if (generation != bindingGeneration() && mHasSelectedId) return false;
        }
        mDeferredReveal = null;
        if (mPendingReveal == reveal) remapReveal(null);
        return true;
    }

    private boolean selectionNeedsRetry() {
        return mDeferredSelection || (mBindingSelection && hasPendingJump() && mCells.isEmpty());
    }

    private void initializeFirstLayoutAnchor(final int size, final int newSize) {
        final boolean hasViews = getAdapterCount() != 0;
        if (!hasViews) {
            return;
        }
        mIsFirstLayout = false;
        final Move move = Move.none;
        if (mStackFromEnd) {
            mStartCellPosition = getCellPosition(getAdapterCount() - 1);
        }
        if (!mStackFromEnd && !mSnapPositionInterface.needsIncomingViewForRedrawOffset()) {
            mOffset =
                    mSnapPositionInterface.getAbsoluteSnapPosition(
                            this, hasExplicitReadingLine() ? newSize : size, 0, move);
            return;
        }
        final int firstPosition = getFirstAdapterPositionInCell(mStartCellPosition);
        final Cell cell = getLayoutCell(firstPosition);
        final int cellSize = getCellSize(cell);
        mOffset =
                mStackFromEnd
                        ? size - getEndSizePadding() - cellSize
                        : mSnapPositionInterface.getAbsoluteSnapPosition(
                                this, hasExplicitReadingLine() ? newSize : size, cellSize, move);
        recycleViews(cell);
    }

    private void placeAppendedTail(final AdapterViewHandler host, final int size) {
        final int last = getAdapterCount() - 1;
        if (last < 0) return;
        final int extent = mTailFollow.measure(last);
        if (extent < 0) return;
        rememberUpdateTargets(false);
        recycleCells(host);
        mStartCellPosition = last;
        mOffset = size - getEndSizePadding() - extent;
        mIsFirstLayout = false;
    }

    private boolean layoutSpatialWindow(
            final AdapterViewHandler host,
            final SpatialLayout layout,
            final int size,
            final int displacement) {
        if (!mCells.isEmpty()) {
            syncBoundCacheViewport(displacement, size);
        }
        if (!placeSpatialWindow(layout, size, displacement)) {
            if (mBindingReveal != null && mPendingReveal == mBindingReveal) return false;
            mCellHost = host;
            mStartCellPosition = getStartCellPositionToDraw();
            if (!placeSpatialWindow(layout, size, 0)) {
                mFrameDisplacement = 0;
                mAdapterViewManager.finishJump();
                postRequestLayout();
                return true;
            }
        }
        if (mBindingReveal != null
                && mPendingReveal == mBindingReveal
                && size - getStartSizePadding() - getEndSizePadding() > 0) commitReveal();
        if (mFrameDisplacement != 0) discardReflowAnchor();
        if (!mCells.isEmpty()) {
            final Cell first = mCells.get(0);
            mStartCellPosition = getFirstPositionInDrawnCell(first);
            mOffset = getPlacedSceneStart(first);
            mIsFirstLayout = false;
        } else if (layout.gapAnchorPosition() != INVALID_POSITION) {
            mStartCellPosition = layout.gapAnchorPosition();
            mOffset = layout.gapAnchorOffset();
            mIsFirstLayout = false;
            if (mUpdateAnchor == null || mUpdateAnchor.getPosition() != mStartCellPosition) {
                mUpdateAnchor =
                        new UpdateTarget(mStartCellPosition, stableIdAt(mStartCellPosition));
            }
        }
        stopWhenAJumpIsOwed();
        if (mFrameDisplacement != displacement && !isAFingerDown()) onAnimationStopped();
        syncBoundCacheViewport(mFrameDisplacement, size);
        finishWindowLayout(!mCells.isEmpty());
        return true;
    }

    private boolean placeSpatialWindow(
            final SpatialLayout layout, final int size, final int displacement) {
        final int generation = bindingGeneration();
        final int offset = mIsFirstLayout ? getStartSizePadding() : mOffset;
        mAdapterViewManager.beginSceneBindings();
        try {
            mFrameDisplacement = layout.placeWindow(mStartCellPosition, offset, displacement, size);
            return generation == bindingGeneration();
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return false;
        } finally {
            mAdapterViewManager.endSceneBindings();
        }
    }

    private void finishWindowLayout(final boolean restoreFocus) {
        mAdapterViewManager.finishUpdateLayout();
        mAdapterViewManager.finishJump();
        finishDetachedViews();
        if (restoreFocus) {
            restoreFocusAfterUpdate();
            commitShelfFocus();
        }
        updateDrawnSelection();
        mSelectedPositionManager.onViewsDrawn(this);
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
        if (isVerticalScroll())
            return leading ? mViewGroup.getPaddingTop() : mViewGroup.getPaddingBottom();
        return leading ? mViewGroup.getPaddingLeft() : mViewGroup.getPaddingRight();
    }

    /**
     * Returns the host padding at the start edge perpendicular to the scroll axis.
     *
     * @return leading breadth-axis padding in pixels
     */
    public int getStartBreadthPadding() {
        if (isVerticalScroll()) {
            return mViewGroup.getPaddingLeft();
        }
        return mViewGroup.getPaddingTop();
    }

    /**
     * Returns the host padding at the end edge perpendicular to the scroll axis.
     *
     * @return trailing breadth-axis padding in pixels
     */
    public int getEndBreadthPadding() {
        if (isVerticalScroll()) {
            return mViewGroup.getPaddingRight();
        }
        return mViewGroup.getPaddingBottom();
    }

    private boolean resetWhenNoCellsAreDrawn(final int size, final int scrollDisplacement) {
        final int adapterCount = mAdapterViewManager.getAdapterCount();
        final boolean haveCellsToDraw = adapterCount > 0;
        final boolean noCellsBeingDrawn = mCells.isEmpty();
        if (!haveCellsToDraw || !noCellsBeingDrawn) {
            return false;
        }

        final Move direction = getMove(scrollDisplacement);
        if (scrollDisplacement > 0) {
            final Cell cell = getLayoutCell(0);
            final int cellSize = getCellSize(cell);
            mOffset =
                    mSnapPositionInterface.getAbsoluteSnapPosition(this, size, cellSize, direction);
            recycleViews(cell);
            mStartCellPosition = 0;
        } else if (scrollDisplacement < 0) {
            final int lastCellPosition = getCellCount() - 1;
            final int firstAdapterPosition = getFirstAdapterPositionInCell(lastCellPosition);
            final Cell cell = getLayoutCell(firstAdapterPosition);
            final int cellSize = getCellSize(cell);
            mOffset =
                    mSnapPositionInterface.getAbsoluteSnapPosition(this, size, cellSize, direction);
            recycleViews(cell);
            mStartCellPosition = lastCellPosition;
        }
        return true;
    }

    private void correctOverScroll(final int size, final int breadth) {
        final boolean isCircularScroll = mLayoutManagerAttributes.isCircularScroll();
        if (mCells.isEmpty() || isCircularScroll) {
            return;
        }

        if (shortContentAtEnd(size)) {
            final Cell last = mCells.get(mCells.size() - 1);
            applyOverScrollCorrection(
                    size, breadth, getStartSizePadding() + size - getCellEnd(last));
            return;
        }
        final int forwardCorrection = getMoveForwardOverDrawAdjust(size, 0);
        applyOverScrollCorrection(size, breadth, forwardCorrection);

        final int backwardCorrection = getMoveBackwardOverDrawAdjust(size, 0);
        applyOverScrollCorrection(size, breadth, backwardCorrection);
    }

    private boolean shortContentAtEnd(final int size) {
        if (!mStackFromEnd || mStartCellPosition != 0) return false;
        final Cell last = mCells.get(mCells.size() - 1);
        return getLastPositionInDrawnCell(last) == getAdapterCount() - 1
                && (long) getCellEnd(last) - getCellStart(mCells.get(0)) <= size;
    }

    private void applyOverScrollCorrection(
            final int size, final int breadth, final int correction) {
        if (correction == 0) {
            return;
        }
        mAnimationDisplacement = 0;
        mFrameDisplacement += correction;
        mOffset += correction;
        final int viewportEnd = size + getStartSizePadding() + getEndSizePadding();
        if (usesStandardCellLayout()) moveCells(correction, viewportEnd, breadth);
        else layoutCells(viewportEnd, breadth);
    }

    private void holdTheSeekTarget(
            final Animation animation, final int displacement, final int size, final int breadth) {
        final int seekTarget = animation.getSeekTarget();
        final boolean isSeeking = seekTarget != Animation.NO_SEEK_TARGET;
        if (!isSeeking) return;

        final boolean isDrawn = isPositionDrawn(seekTarget);
        if (!isDrawn) return;

        final int overshoot = getSeekOvershoot(seekTarget, displacement, size);
        applyOverScrollCorrection(size, breadth, overshoot);
    }

    private int getSeekOvershoot(final int seekTarget, final int displacement, final int size) {
        final int cellPosition = getCellPosition(seekTarget);
        final long cellIndex = getCellIndexOf(cellPosition);
        final int distanceLeft = getScrollDistanceToADrawnCell(size, cellIndex);
        final int seekDirection = Integer.signum(displacement);
        final int directionLeft = Integer.signum(distanceLeft);
        final boolean theFramePassedTheTarget = directionLeft == -seekDirection;
        if (theFramePassedTheTarget) return distanceLeft;
        return 0;
    }

    private int getDisplacementToApply(final Animation animation) {
        final boolean hasNoItems = mAdapterViewManager.isEmpty();
        if (hasNoItems) return 0;
        final boolean theJumpSupersedesTheFrame = isAJumpStoppingAnAnimation();
        if (theJumpSupersedesTheFrame) return 0;
        return axisDelta(animation.getDisplacement());
    }

    private void stopWhenAJumpIsOwed() {
        final boolean stops = isAJumpStoppingAnAnimation();
        mAStopIsOwedToAJump = false;
        if (!stops) return;

        mHeldCell = null;
        onAnimationStopped();
    }

    private boolean isAJumpStoppingAnAnimation() {
        if (!mAStopIsOwedToAJump) return false;

        final boolean aFingerIsDown = isAFingerDown();
        return !aFingerIsDown;
    }

    private boolean isAFingerDown() {
        if (mAnimationStoppedListener == null) return false;
        return mAnimationStoppedListener.isAFingerDown();
    }

    private void stopAndSelectWhenHeld(final int size) {
        final Cell heldCell = mHeldCell;
        mHeldCell = null;
        if (heldCell == null) return;

        onAnimationStopped();
        selectTheCellAtTheSnapPosition(size, heldCell);
    }

    private void selectTheCellAtTheSnapPosition(final int size, final Cell heldCell) {
        final boolean selectOnSnap = mLayoutManagerAttributes.selectOnSnap();
        final boolean snapToPosition = isSnapToPosition();
        final boolean selectsWhenHeld = selectOnSnap && snapToPosition;
        if (!selectsWhenHeld) return;

        final Cell cellAtTheSnapPosition = getCellAtTheSnapPositionWhenHeld(size, heldCell);
        selectFromCell(cellAtTheSnapPosition);
    }

    private Cell getCellAtTheSnapPositionWhenHeld(final int size, final Cell heldCell) {
        final Cell cellToSnapTo = getCellToSnapTo(size);
        if (cellToSnapTo == null) return heldCell;
        return cellToSnapTo;
    }

    private void checkSelectWhileScrollingAttribute(final int newWidth) {
        final boolean shouldSelectWhileScrolling =
                mLayoutManagerAttributes.selectWhileScrolling()
                        && (mAlignment != null
                                || getEffectiveSnapPosition() != SnapPosition.onScreen);
        if (shouldSelectWhileScrolling) {
            final Cell cell = getNearestCellToSnapPosition(newWidth);
            if (cell != null) selectFromCell(cell);
        }
    }

    private void startAnimation(final Animation animation, final int size, final int displacement) {
        mAnimationId = animation.getId();
        mAnimationIsAGesture = animation.isAGesture();
        setViewPageDistances(size);
        mAnimationDisplacement = displacement;
    }

    /**
     * Initializes pager fling state for a new animation sequence before computing page distance.
     *
     * @param animation animation sequence initiating the page fling
     */
    protected final void preparePageFling(final Animation animation) {
        if (mCells.isEmpty()) return;
        final boolean alreadyLaidOut = animation.getId() == mAnimationId;
        if (alreadyLaidOut) return;
        final int size = getSizeInsidePadding(mViewGroup);
        startAnimation(animation, size, 0);
    }

    /**
     * Computes forward and backward page jump distances from the cell closest to the snap target.
     *
     * @param size padded viewport size in pixels
     */
    protected void setViewPageDistances(final int size) {
        final boolean isViewPager = mLayoutManagerAttributes.isViewPager();
        if (!isViewPager) return;

        final int anchorIndex = getNearestCellIndexToSnapPosition(size);
        final Cell anchorCell = mCells.get(anchorIndex);
        final int anchorStart = getCellStart(anchorCell);
        final int anchorSnapDisplacement = getSnapDisplacement(size, anchorCell);
        final int anchorSnappedStart = anchorStart + anchorSnapDisplacement;
        final int viewportEnd = getStartSizePadding() + size;
        final int maximumPageSize = viewportEnd - anchorSnappedStart;

        final long forwardCellIndex =
                mPageIntervalInterface.getPageCellIndexForward(
                        this, maximumPageSize, anchorIndex, anchorStart);
        final int forwardCellStart = getCellStartAtIndex(forwardCellIndex);
        mViewPageDistanceForward = forwardCellStart - anchorSnappedStart;

        final long backCellIndex =
                mPageIntervalInterface.getPageCellIndexBack(
                        this, maximumPageSize, anchorIndex, anchorStart);
        final int backCellStart = getCellStartAtIndex(backCellIndex);
        mViewPageDistanceBack = anchorSnappedStart - backCellStart;
    }

    /**
     * Computes the unbounded snap translation for {@code cell}.
     *
     * @param size padded viewport size in pixels
     * @param cell target cell
     * @return signed translation in pixels
     */
    protected int getSnapDisplacement(final int size, final Cell cell) {
        return mSnapPositionInterface.getUnboundedSnapToPixelDistance(this, size, cell);
    }

    /**
     * Returns the leading coordinate of the drawn cell at {@code cellIndex}, extrapolating when
     * {@code cellIndex} falls outside the currently drawn window.
     *
     * @param cellIndex cell index relative to {@link #mCells}
     * @return leading coordinate in pixels
     */
    public int getCellStartAtIndex(final long cellIndex) {
        final int lastCellIndex = mCells.size() - 1;

        final boolean isBeforeTheFirstCell = cellIndex < 0;
        if (isBeforeTheFirstCell) return getCellStartExtrapolatedBeforeFirst(cellIndex);

        final boolean isAfterTheLastCell = cellIndex > lastCellIndex;
        if (isAfterTheLastCell) return getCellStartExtrapolatedAfterLast(cellIndex);

        return getCellStart(mCells.get((int) cellIndex));
    }

    /**
     * Extrapolates a cell start coordinate before the leading drawn cell.
     *
     * @param cellIndex negative cell index relative to {@link #mCells}
     * @return extrapolated leading coordinate in pixels
     */
    protected int getCellStartExtrapolatedBeforeFirst(final long cellIndex) {
        final int cellSpacing = getCellSpacing();
        final Cell firstCell = mCells.get(0);
        final long step = getCellSize(firstCell) + cellSpacing;
        final long steps = Math.min(-cellIndex, getCellsBeforeFirst());
        final long cellStart = getCellStart(firstCell) - steps * step;
        return getDrawableCellStart(cellStart);
    }

    /**
     * Extrapolates a cell start coordinate beyond the trailing drawn cell.
     *
     * @param cellIndex cell index past the end of {@link #mCells}
     * @return extrapolated leading coordinate in pixels
     */
    protected int getCellStartExtrapolatedAfterLast(final long cellIndex) {
        final int cellSpacing = getCellSpacing();
        final int lastCellIndex = mCells.size() - 1;
        final Cell lastCell = mCells.get(lastCellIndex);
        final long step = getCellSize(lastCell) + cellSpacing;
        final long steps = Math.min(cellIndex - lastCellIndex, getCellsAfterLast());
        final long cellStart = getCellStart(lastCell) + steps * step;
        return getDrawableCellStart(cellStart);
    }

    private int getDrawableCellStart(final long cellStart) {
        if (cellStart > MAX) return MAX;
        if (cellStart < -MAX) return -MAX;
        return (int) cellStart;
    }

    final boolean canIndexPixelMovement() {
        return this instanceof SpatialLayout || preparePixelIndex();
    }

    long exactScrollOffset() {
        if (isCircular() || mCells.isEmpty()) return AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        final int cell = mStartCellPosition;
        final int edge = getCellStart(mCells.get(0));
        final int generation = bindingGeneration();
        final boolean reversedBefore = mScrollDirectionManager.reversed();
        if (cell != 0 && (!preparePixelIndex() || generation != bindingGeneration())) {
            return AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        }
        final long start = cell == 0 ? 0L : getIndexedCellStart(cell);
        if (mCells.isEmpty()
                || generation != bindingGeneration()
                || reversedBefore != mScrollDirectionManager.reversed()
                || start < 0L
                || (cell != 0 && !measuredIndexIsValid())) {
            return AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        }
        final long logical = start + getStartSizePadding() - edge;
        return reversedBefore ? -logical : logical;
    }

    final int currentScrollItem() {
        if (mCells.isEmpty()) return INVALID_POSITION;
        if (hasFlingSnapPosition()) {
            final Cell nearest = getNearestCellToSnapPosition(getSizeInsidePadding(mViewGroup));
            return getRepresentativePosition(nearest);
        }
        for (int index = 0; index < mCells.size(); index++) {
            final View visible = firstVisibleGridMember(mCells.get(index));
            if (visible != null) return getPosition(visible);
        }
        return INVALID_POSITION;
    }

    private int getNearestCellIndexToSnapPosition(final int size) {
        final int fittedSize = mSnapPositionInterface.getFittedContentSize(this, mCells, size);
        return getNearestCellIndexToSnapPosition(size, fittedSize);
    }

    private int getNearestCellIndexToSnapPosition(final int size, final int fittedSize) {
        int nearestCellIndex = 0;
        int nearestCellDistance = getCellSettleDistance(size, nearestCellIndex, fittedSize);

        for (int cellIndex = 1; cellIndex < mCells.size(); cellIndex++) {
            final int currentCellDistance = getCellSettleDistance(size, cellIndex, fittedSize);
            final boolean currentCellIsCloser =
                    isCloserToTheSnapPosition(
                            size,
                            cellIndex,
                            currentCellDistance,
                            nearestCellIndex,
                            nearestCellDistance);

            if (currentCellIsCloser) {
                nearestCellDistance = currentCellDistance;
                nearestCellIndex = cellIndex;
            }
        }

        return nearestCellIndex;
    }

    private int getCellSettleDistance(final int size, final int cellIndex, final int fittedSize) {
        final Cell cell = mCells.get(cellIndex);
        return mSnapPositionInterface.getCellSettleDistance(this, mCells, size, cell, fittedSize);
    }

    private boolean isCloserToTheSnapPosition(
            final int size,
            final int cellIndex,
            final int cellDistance,
            final int nearestCellIndex,
            final int nearestCellDistance) {
        final boolean settlesNearer = cellDistance < nearestCellDistance;
        if (settlesNearer) return true;

        final boolean settlesAsNear = cellDistance == nearestCellDistance;
        if (!settlesAsNear) return false;

        final int distanceFromTheSnapPosition = getCellDistanceFromSnapPosition(size, cellIndex);
        final int nearestDistanceFromTheSnapPosition =
                getCellDistanceFromSnapPosition(size, nearestCellIndex);
        return distanceFromTheSnapPosition < nearestDistanceFromTheSnapPosition;
    }

    private int getCellDistanceFromSnapPosition(final int size, final int cellIndex) {
        final Cell cell = mCells.get(cellIndex);
        return mSnapPositionInterface.getCellDistanceFromSnapPosition(this, size, cell);
    }

    private Cell getNearestCellToSnapPosition(final int size) {
        if (mCells.isEmpty()) {
            return null;
        }

        final int nearestCellIndex = getNearestCellIndexToSnapPosition(size);
        return mCells.get(nearestCellIndex);
    }

    private int setOffset(final int displacement, final int size) {
        final boolean isCircularScroll = mLayoutManagerAttributes.isCircularScroll();
        final int overDrawAdjust = getOverDrawAdjust(isCircularScroll, size, displacement);
        mOffset += displacement + overDrawAdjust;
        return overDrawAdjust;
    }

    final void initializeCellOrder(
            final boolean reverse, final boolean logical, final boolean stackFromEnd) {
        if (this instanceof SpatialLayout) return;
        mReverseLayout = reverse;
        mUseLogicalDirection = logical && !isVerticalScroll();
        mScrollDirectionManager.setOrder(reverse, logicalRtl());
        mStackFromEnd = stackFromEnd;
        if (mUseLogicalDirection && reverse) updateSnapStrategy();
    }

    final void setUseLogicalDirection(final boolean enabled) {
        if (this instanceof SpatialLayout || isVerticalScroll() || enabled == mUseLogicalDirection)
            return;
        if (hasExplicitReadingLine()) rememberAlignmentTarget(getSizeInsidePadding(mViewGroup));
        mUseLogicalDirection = enabled;
        updateSnapStrategy();
        mViewGroup.requestLayout();
    }

    boolean logicalRtl() {
        return mUseLogicalDirection && mViewGroup.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    private void resolveLogicalDirection() {
        final boolean rtl = logicalRtl();
        if (mResolvingDirection || mScrollDirectionManager.reversed() == (mReverseLayout != rtl))
            return;
        final int padding = getStartSizePadding();
        mResolvingDirection = true;
        try {
            // Mirroring preserves cell membership. Keep attached rows and their keyboard focus.
            if (mCells.isEmpty() || isPassive()) beginGridReflow();
            else cancelGridMotion();
            mScrollDirectionManager.setOrder(mReverseLayout, logicalRtl());
            if (!mIsFirstLayout) mOffset += getStartSizePadding() - padding;
            endGridReflow();
        } finally {
            mResolvingDirection = false;
        }
    }

    final void setReverseLayout(final boolean reversed) {
        if (this instanceof SpatialLayout || reversed == mReverseLayout) return;
        mReverseLayout = reversed;
        resetForCellOrder();
        mScrollDirectionManager.setOrder(mReverseLayout, logicalRtl());
        if (mUseLogicalDirection) updateSnapStrategy();
    }

    final void setStackFromEnd(final boolean enabled) {
        if (this instanceof SpatialLayout || enabled == mStackFromEnd) return;
        resetForCellOrder();
        mStackFromEnd = enabled;
    }

    private void resetForCellOrder() {
        cancelReveal();
        clearPendingJump();
        if (mViewGroup instanceof AbstractAdapterView)
            ((AbstractAdapterView<?, ?>) mViewGroup).cancelForGridReflow();
        releaseDrawnCells();
        clearUpdateTargets();
        mAlignmentTarget = INVALID_POSITION;
        mStartCellPosition = 0;
        mIsFirstLayout = true;
        if (mSceneGeometry != null) mSceneGeometry.reconfigured();
        mViewGroup.requestLayout();
    }

    final int axisDelta(final int distance) {
        return mScrollDirectionManager.delta(distance);
    }

    final void alignCircularItems() {
        if (!isCircular()) return;
        mAlignCircularItems = true;
        mSnapPositionInterface =
                SnapPositionSelector.getSnapPositionInterface(getEffectiveSnapPosition(), false);
    }

    private boolean hasExplicitReadingLine() {
        return mAlignment != null
                || (mAlignCircularItems
                        && isSnapToPosition()
                        && !mLayoutManagerAttributes.isSnapPositionOnScreen());
    }

    /**
     * Resolves the active {@link SnapPosition} after accounting for circularity and reversed order.
     *
     * @return effective snap position
     */
    protected final SnapPosition getEffectiveSnapPosition() {
        if (isCircular() && !(mAlignCircularItems && isSnapToPosition()))
            return SnapPosition.onScreen;
        final SnapPosition requested = mLayoutManagerAttributes.getSnapPosition();
        if (mUseLogicalDirection && mReverseLayout) {
            if (requested == SnapPosition.start) return SnapPosition.end;
            if (requested == SnapPosition.end) return SnapPosition.start;
        }
        return requested;
    }

    /**
     * Returns the combined scroll-axis extent of all currently drawn cells, including spacing.
     *
     * @return total drawn cell size in pixels
     */
    public int getCellSizeTotal() {
        int viewSizeTotal = 0;
        for (final Cell cell : mCells) viewSizeTotal += getCellSize(cell);
        final int cellSpacingCount = Math.max(0, mCells.size() - 1);
        final int cellSpacing = getCellSpacing();
        return viewSizeTotal + cellSpacingCount * cellSpacing;
    }

    private int getOverDrawAdjust(
            final boolean isCircularScroll, final int size, final int displacement) {
        final boolean viewsBeingDrawn = !mCells.isEmpty();
        if (!viewsBeingDrawn || isCircularScroll) return 0;

        final boolean isViewPager = mLayoutManagerAttributes.isViewPager();
        final boolean isHeldToAPage = isViewPager && mAnimationIsAGesture;
        if (isHeldToAPage) {
            final int viewPageDistance = getViewPageDistanceForAnimation();
            final int animationDistance = Math.abs(mAnimationDisplacement);
            final boolean isPastTheViewPage = animationDistance > viewPageDistance;
            if (isPastTheViewPage) return -displacement;
        }

        final Move move = getMove(displacement);
        switch (move) {
            case none:
            case back:
                return getMoveBackwardOverDrawAdjust(size, displacement);
            case forward:
                return getMoveForwardOverDrawAdjust(size, displacement);
        }

        return 0;
    }

    private int getMoveBackwardOverDrawAdjust(final int size, final int displacement) {
        final int index = mCells.size() - 1;

        final Cell cell = mCells.get(index);
        final int position = getLastPositionInDrawnCell(cell);
        final boolean isLastPosition = position == mAdapterViewManager.getAdapterCount() - 1;
        if (!isLastPosition) {
            return 0;
        }

        final int drawLimit =
                mSnapPositionInterface.getDrawLimitMoveBackwardOverDrawAdjust(
                        this, mCells, size, cell);

        final int startMostPixel = getCellStart(cell) + displacement;
        final boolean isOverDrawn = startMostPixel < drawLimit;
        if (!isOverDrawn) {
            return 0;
        }

        mHeldCell = cell;

        final int overDrawAdjust = drawLimit - startMostPixel;
        return overDrawAdjust;
    }

    private int getMoveForwardOverDrawAdjust(final int size, final int displacement) {

        final int firstIndex = 0;
        final Cell firstCell = mCells.get(firstIndex);

        final int position = getFirstPositionInDrawnCell(firstCell);
        final boolean isFirstPosition = position == 0;
        if (!isFirstPosition) {
            return 0;
        }

        final int drawLimit =
                mSnapPositionInterface.getDrawLimitMoveForwardOverDrawAdjust(
                        this, mCells, size, firstCell);

        final int endMostPixel = getCellEnd(firstCell) + displacement;
        final boolean isOverDrawn = endMostPixel > drawLimit;
        if (!isOverDrawn) {
            return 0;
        }

        mHeldCell = firstCell;

        final int overDrawAdjust = drawLimit - endMostPixel;
        return overDrawAdjust;
    }

    private Cell getCellToSnapTo(final int size) {
        if (mCells.size() == 0) return null;

        if (!hasConfiguredReadingLine()) return null;

        final Cell nearestCell = getNearestCellToSnapPosition(size);
        return nearestCell;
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
        return mFrameDisplacement;
    }

    boolean isCircular() {
        return mLayoutManagerAttributes.isCircularScroll();
    }

    int accessibilityForwardDirection() {
        return axisDelta(1);
    }

    boolean canScrollForInput(final int direction) {
        if (direction == 0 || !hasAScrollTarget()) return false;
        final int size = getSizeInsidePadding(mViewGroup);
        if (size <= 0) return false;
        if (isCircular()) return getCellCount() > 1 || getCellSizeTotal() > size;
        if (shortContentAtEnd(size)) return false;
        if (direction > 0) {
            final Cell last = mCells.get(mCells.size() - 1);
            final int lastPosition = getLastPositionInDrawnCell(last);
            if (lastPosition < getAdapterCount() - 1) return true;
            final int limit =
                    mSnapPositionInterface.getDrawLimitMoveBackwardOverDrawAdjust(
                            this, mCells, size, last);
            return getCellStart(last) > limit;
        }
        final Cell first = mCells.get(0);
        if (getFirstPositionInDrawnCell(first) > 0) return true;
        final int limit =
                mSnapPositionInterface.getDrawLimitMoveForwardOverDrawAdjust(
                        this, mCells, size, first);
        return getCellEnd(first) < limit;
    }

    final void setDragAdmissionMargins(final int leadingMargin, final int trailingMargin) {
        final int safeLeading = Math.max(0, leadingMargin);
        final int safeTrailing = Math.max(0, trailingMargin);
        if (safeLeading != mLeadingAdmissionMargin || safeTrailing != mTrailingAdmissionMargin) {
            mLeadingAdmissionMargin = safeLeading;
            mTrailingAdmissionMargin = safeTrailing;
            mAdmissionMarginsChanged = true;
        }
    }

    final boolean hasDragAdmissionMargins() {
        return mLeadingAdmissionMargin > 0 || mTrailingAdmissionMargin > 0;
    }

    /**
     * Returns the leading logical drag-admission guard margin in pixels.
     *
     * @return non-negative leading guard margin in pixels
     */
    protected final int leadingAdmissionMargin() {
        return mLeadingAdmissionMargin;
    }

    /**
     * Returns the trailing logical drag-admission guard margin in pixels.
     *
     * @return non-negative trailing guard margin in pixels
     */
    protected final int trailingAdmissionMargin() {
        return mTrailingAdmissionMargin;
    }

    int getRemainingDragHeadroomPx(final int physicalDirection) {
        return getRemainingDragHeadroomPxInternal(physicalDirection, true);
    }

    final int getRemainingDragHeadroomPxForStaging(
            final int physicalDirection, final int animationId) {
        if (mLayoutManagerAttributes.isViewPager() && animationId != mAnimationId) {
            return getRemainingDragHeadroomPxInternal(physicalDirection, false);
        }
        return getRemainingDragHeadroomPx(physicalDirection);
    }

    private int getRemainingDragHeadroomPxInternal(
            final int physicalDirection, final boolean applyCurrentPageLimit) {
        if (!supportsSubpixelCanvasTranslation()
                || mCells.isEmpty()
                || physicalDirection == 0
                || !hasAScrollTarget()) {
            return 0;
        }
        final int size = getSizeInsidePadding(mViewGroup);
        if (size <= 0) {
            return 0;
        }
        if (isCircular()) {
            return (getCellCount() > 1 || getCellSizeTotal() > size) ? Integer.MAX_VALUE : 0;
        }
        if (shortContentAtEnd(size)) {
            return 0;
        }
        final int logicalDirection = axisDelta(Integer.signum(physicalDirection));
        int headroom = Integer.MAX_VALUE;
        if (applyCurrentPageLimit
                && mLayoutManagerAttributes.isViewPager()
                && mAnimationIsAGesture) {
            final long remainingPage =
                    logicalDirection < 0
                            ? (long) mViewPageDistanceForward + (long) mAnimationDisplacement
                            : (long) mViewPageDistanceBack - (long) mAnimationDisplacement;
            if (remainingPage <= 0L) {
                return 0;
            }
            headroom = (int) Math.min(Integer.MAX_VALUE, remainingPage);
        }
        if (logicalDirection < 0) {
            final Cell last = mCells.get(mCells.size() - 1);
            final int lastPosition = getLastPositionInDrawnCell(last);
            if (lastPosition >= getAdapterCount() - 1) {
                final int limit =
                        mSnapPositionInterface.getDrawLimitMoveBackwardOverDrawAdjust(
                                this, mCells, size, last);
                final int slack = getCellStart(last) - limit;
                return slack <= 0 ? 0 : Math.min(headroom, slack);
            }
            return headroom;
        }
        final Cell first = mCells.get(0);
        if (getFirstPositionInDrawnCell(first) <= 0) {
            final int limit =
                    mSnapPositionInterface.getDrawLimitMoveForwardOverDrawAdjust(
                            this, mCells, size, first);
            final int slack = limit - getCellEnd(first);
            return slack <= 0 ? 0 : Math.min(headroom, slack);
        }
        return headroom;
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
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup)
                    .setChildrenDrawingOrderEnabledForLayout(enabled);
        }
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
        mStartCellPosition = getCellPosition(position);
        mOffset = getStartSizePadding();
    }

    int focusScrollDistance(final int target, final View child, final int direction) {
        return 0;
    }

    int adjacentFocusScrollDelta(final ViewGroup host, final int target) {
        if (mCells.isEmpty() || isPositionDrawn(target)) return 0;
        final int cellPosition = getCellPosition(target);
        final long cellIndex = getCellIndexOf(cellPosition);
        final int drawnCount = mCells.size();
        final long deltaCells;
        if (cellIndex >= drawnCount) {
            if (isCircular()) {
                final long cellCount = getCellCount();
                final long ahead = cellIndex - (drawnCount - 1L);
                final long behind = cellIndex - cellCount;
                deltaCells = Math.abs(behind) < ahead ? behind : ahead;
            } else {
                deltaCells = cellIndex - (drawnCount - 1L);
            }
        } else if (cellIndex < 0) {
            deltaCells = cellIndex;
        } else {
            return 0;
        }
        if (deltaCells == 0L || Math.abs(deltaCells) > 2L) return 0;
        int start = getStartSizePadding();
        final int end = start + getSizeInsidePadding(host);
        final View pinned = getPinnedHeading();
        if (pinned != null && pinned.getParent() == host) {
            final int headingEnd = mScrollDirectionManager.getViewEnd(pinned);
            if (headingEnd > start && headingEnd < end) {
                start = headingEnd;
            }
        }
        final Cell edgeCell = deltaCells > 0 ? mCells.get(drawnCount - 1) : mCells.get(0);
        final int edgeSize = getCellSize(edgeCell);
        final int spacing = Math.max(0, getCellSpacing());
        final int cellStep =
                edgeSize > 0
                        ? edgeSize + spacing
                        : Math.max(1, (end - start) / Math.max(1, drawnCount));
        final int steps = (int) Math.abs(deltaCells);
        if (deltaCells > 0) {
            final int tailSlack = Math.max(0, getCellEnd(edgeCell) - end);
            final int pixels = tailSlack + steps * cellStep;
            return axisDelta(-Math.max(1, pixels));
        }
        final int headSlack = Math.max(0, start - getCellStart(edgeCell));
        final int pixels = headSlack + steps * cellStep;
        return axisDelta(Math.max(1, pixels));
    }

    final void commitFocusSelection() {
        updateDrawnSelection();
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
        final View heading = getPinnedHeading();
        if (heading != null && heading.getParent() == mViewGroup) return getPosition(heading);
        final int drawnCellCount = mCells.size();
        for (int cellIndex = 0; cellIndex < drawnCellCount; cellIndex++) {
            final Cell cell = mCells.get(cellIndex);
            final boolean isOnScreen = isCellOnScreen(cell);
            if (isOnScreen) {
                if (usesViewportTiles()) return getFirstPositionInDrawnCell(cell);
                return getPosition(getCellView(cell, 0));
            }
        }
        return INVALID_POSITION;
    }

    /**
     * Returns the last adapter position currently intersecting the padded viewport.
     *
     * @return last visible adapter position, or {@link #INVALID_POSITION}
     */
    protected final int getLastVisibleAdapterPosition() {
        final int lastCellIndex = mCells.size() - 1;
        for (int cellIndex = lastCellIndex; cellIndex >= 0; cellIndex--) {
            final Cell cell = mCells.get(cellIndex);
            final boolean isOnScreen = isCellOnScreen(cell);
            if (isOnScreen) {
                if (usesViewportTiles()) return getLastPositionInDrawnCell(cell);
                return getPosition(getCellView(cell, getCellViewCount(cell) - 1));
            }
        }
        return INVALID_POSITION;
    }

    private boolean isCellOnScreen(final Cell cell) {
        final int visibleStart = getStartSizePadding();
        final int laidOutSize = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        final int visibleEnd = laidOutSize - getEndSizePadding();
        final int cellStart = getCellStart(cell);
        final int cellEnd = getCellEnd(cell);
        final boolean endsAfterTheStartEdge = cellEnd > visibleStart;
        final boolean startsBeforeTheEndEdge = cellStart < visibleEnd;
        return endsAfterTheStartEdge && startsBeforeTheEndEdge;
    }

    /**
     * Returns the number of child views inside the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @return child view count
     */
    protected final int getDrawnCellViewCount(final int cellIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellViewCount(cell);
    }

    /**
     * Returns a child view inside the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @param viewIndex child index within the cell
     * @return child view
     */
    protected final View getDrawnCellView(final int cellIndex, final int viewIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellView(cell, viewIndex);
    }

    /**
     * Returns the leading coordinate of the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @return leading coordinate in pixels
     */
    protected final int getDrawnCellStart(final int cellIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellStart(cell);
    }

    /**
     * Returns the trailing coordinate of the drawn cell at {@code cellIndex}.
     *
     * @param cellIndex index into {@link #mCells}
     * @return trailing coordinate in pixels
     */
    protected final int getDrawnCellEnd(final int cellIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellEnd(cell);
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

    private int getSnapToPixelDistance(final int size, final Cell cell, final int fittedSize) {
        return mSnapPositionInterface.getSnapToPixelDistance(this, mCells, size, cell, fittedSize);
    }

    private int getSnapToPixelDistance(final int size, final Cell cell) {
        return mSnapPositionInterface.getSnapToPixelDistance(this, mCells, size, cell);
    }

    /**
     * Computes the signed translation required to snap the cell containing {@code view}.
     *
     * @param size padded viewport size in pixels
     * @param view drawn child view
     * @return signed snap translation in pixels, or {@code 0} if {@code view} is not drawn
     */
    public int getSnapToPixelDistanceForView(final int size, final View view) {
        final Cell cell = getCellContainingView(view);
        if (cell == null) return 0;

        return getSnapToPixelDistance(size, cell);
    }

    final int getTapSnapDistanceForView(final int size, final View view) {
        final Cell cell = getCellContainingView(view);
        if (cell == null) return 0;
        if (hasConfiguredReadingLine()) {
            return getSnapToPixelDistance(size, cell);
        }
        final boolean bounded = !isCircular() && mLayoutManagerAttributes.scrollWithinContent();
        final SnapPositionInterface<Cell> fallback =
                SnapPositionSelector.getSnapPositionInterface(SnapPosition.center, bounded);
        return fallback.getSnapToPixelDistance(this, mCells, size, cell);
    }

    private Cell getCellContainingView(final View view) {
        for (final Cell cell : mCells) {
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

    private Cell finiteReadingRow(final int viewportEnd) {
        if (mSceneGeometry != null
                || isCircular()
                || isSnapToPosition()
                || getCellSpacing() < 0
                || mCells.isEmpty()) return null;
        return readingRow(viewportEnd);
    }

    private int remeasuredWindowStart(final int viewportEnd) {
        final Cell anchor = finiteReadingRow(viewportEnd);
        if (anchor == null || anchor == mCells.get(0)) return mOffset;
        long corrected = mOffset;
        for (final Cell cell : mCells) {
            if (cell == anchor) break;
            final int placedExtent = getCellEnd(cell) - getCellStart(cell);
            corrected += (long) placedExtent - getCellSize(cell);
        }
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, corrected));
    }

    private void layoutCells(final int viewportEnd, final int breadth) {
        mAdmissionMarginsChanged = false;
        mNextCellOffset = mOffset;
        mLayoutSize = 0;
        final int spacing = getCellSpacing();
        int cellPosition = mStartCellPosition;
        for (int index = 0; index < mCells.size(); index++) {
            final Cell cell = mCells.get(index);
            final int firstPosition = getFirstAdapterPositionInCell(cellPosition);
            final int cellSize = getCellSize(cell);
            final int end = mNextCellOffset + cellSize;
            layoutCell(cell, mNextCellOffset, end, firstPosition, breadth, spacing);
            mLayoutSize += cellSize;
            mNextCellOffset = end + spacing;
            cellPosition = incrementCellPosition(cellPosition);
        }
        fillViewport(viewportEnd, breadth);
    }

    private void moveCells(final int displacement, final int viewportEnd, final int breadth) {
        if (displacement == 0 && !mAdmissionMarginsChanged) return;
        mAdmissionMarginsChanged = false;
        if (displacement != 0) {
            mNextCellOffset += displacement;
            for (int index = 0; index < mCells.size(); index++) {
                offsetCell(mCells.get(index), displacement);
            }
        }
        fillViewport(viewportEnd, breadth);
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
            final View view = getCellView(cell, index);
            mScrollDirectionManager.offsetView(view, displacement);
        }
    }

    private boolean seekSceneIntact(
            final int seekGeneration, final boolean seekReversed, final boolean seekStackFromEnd) {
        return mCellHost != null
                && bindingGeneration() == seekGeneration
                && mScrollDirectionManager.reversed() == seekReversed
                && mStackFromEnd == seekStackFromEnd;
    }

    private boolean seekDisjointWindow(
            final long movedStart,
            final int viewportEnd,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        if (mCells.isEmpty()) {
            return false;
        }
        final int spacing = getCellSpacing();
        final long span = (long) mNextCellOffset - getCellStart(mCells.get(0)) - spacing;
        final boolean overlapsViewport = movedStart <= viewportEnd && movedStart + span >= 0L;
        if (overlapsViewport) {
            return false;
        }
        final boolean prepend = movedStart > viewportEnd;
        final boolean prepared = isCircular() ? preparePixelIndex() : prepareFiniteSeek(prepend);
        if (!prepared) {
            return false;
        }
        if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd) || mCells.isEmpty()) {
            abortFiniteSeek();
            return false;
        }
        return seekIndexedWindow(
                mStartCellPosition,
                movedStart,
                viewportEnd,
                prepend,
                true,
                seekGeneration,
                seekReversed,
                seekStackFromEnd);
    }

    private boolean reseekDisjointWindow(
            final int sourceCell,
            final long movedStart,
            final int viewportEnd,
            final boolean prepend,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        return seekIndexedWindow(
                sourceCell,
                movedStart,
                viewportEnd,
                prepend,
                false,
                seekGeneration,
                seekReversed,
                seekStackFromEnd);
    }

    private boolean seekIndexedWindow(
            final int sourceCell,
            final long movedStart,
            final int viewportEnd,
            final boolean prepend,
            final boolean requireCells,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
            abortFiniteSeek();
            return false;
        }
        final int spacing = getCellSpacing();
        final long origin = getIndexedCellStart(sourceCell);
        if (origin < 0L || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
            abortFiniteSeek();
            return false;
        }
        final int count = getCellCount();
        // Prepending walks from the trailing edge. A short circular adapter can occupy only one
        // of two intersecting copies of the same cell, so the fill direction is significant.
        final int edge = prepend ? viewportEnd : 0;
        long pixel = origin - movedStart + edge;
        if (isCircular()) {
            final long cycle = getIndexedCellStart(count);
            if (cycle <= 0L
                    || !measuredIndexIsValid()
                    || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
                abortFiniteSeek();
                return false;
            }
            pixel = Math.floorMod(pixel, cycle);
            final boolean wrapsAtZero = !prepend && pixel == 0L && spacing == 0;
            if (wrapsAtZero) {
                pixel = cycle;
            }
        }
        final long nextStart = pixel + (prepend ? 1L : spacing);
        final int destination = findIndexedCell(nextStart, count);
        final long destinationStart =
                destination < 0 || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                        ? -1L
                        : getIndexedCellStart(destination);
        final boolean invalidTarget =
                !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                        || (requireCells && mCells.isEmpty())
                        || destination < 0
                        || destinationStart < 0L
                        || !measuredIndexIsValid();
        if (invalidTarget) {
            abortFiniteSeek();
            return false;
        }
        final long offset = destinationStart - pixel + edge;
        final boolean offsetFits = offset >= -MAX && offset <= MAX;
        final boolean safeEndpointClamp =
                !offsetFits
                        && !isCircular()
                        && canClampEndpointOvershoot(
                                offset,
                                destination,
                                destinationStart,
                                pixel,
                                edge,
                                count,
                                viewportEnd,
                                spacing,
                                requireCells,
                                seekGeneration,
                                seekReversed,
                                seekStackFromEnd);
        if ((!offsetFits && !safeEndpointClamp)
                || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
            abortFiniteSeek();
            return false;
        }
        final boolean ascending = boundCacheScrollDirection(mFrameDisplacement) >= 0;
        while (!mCells.isEmpty()) {
            removeEdgeCell(ascending ? 0 : mCells.size() - 1);
        }
        beginIndexedSeek(sourceCell, destination, safeEndpointClamp);
        mStartCellPosition = destination;
        // Finite overshoot still goes through the ordinary endpoint snap and stop path.
        mOffset = (int) Math.max(-MAX, Math.min(MAX, offset));
        mNextCellOffset = mOffset;
        mLayoutSize = 0;
        return true;
    }

    private boolean canClampEndpointOvershoot(
            final long offset,
            final int destination,
            final long destinationStart,
            final long pixel,
            final int edge,
            final int count,
            final int viewportEnd,
            final int spacing,
            final boolean requireCells,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        if (offset > MAX) {
            final boolean isStartEndpoint = destination == 0;
            final boolean staysPastViewport = MAX > viewportEnd;
            return isStartEndpoint && staysPastViewport;
        }
        final int lastCell = count - 1;
        if (destination != lastCell) {
            return false;
        }
        final long contentEnd = getIndexedCellStart(count);
        if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                || (requireCells && mCells.isEmpty())
                || contentEnd < 0L
                || !measuredIndexIsValid()) {
            return false;
        }
        final long lastCellStep = contentEnd - destinationStart;
        final long lastCellEnd = contentEnd - spacing;
        final long lastCellSize = lastCellEnd - destinationStart;
        final long placedEnd = lastCellEnd - pixel + edge;
        final boolean endsBeforeViewport = placedEnd < 0L;
        final boolean clampedEndStaysOffscreen = lastCellSize < MAX;
        final boolean clampedStepStaysNonPositive = lastCellStep <= MAX;
        return endsBeforeViewport && clampedEndStaysOffscreen && clampedStepStaysNonPositive;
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

    private boolean hasActiveHost(final int generation) {
        return mCellHost != null && generation == bindingGeneration();
    }

    private void fillViewport(final int viewportEnd, final int breadth) {
        final int spacing = getCellSpacing();
        final int generation = bindingGeneration();
        final int enteringBoundHits = countEnteringBoundHits(viewportEnd, spacing);
        mAdapterViewManager.setFillBoundHeadroom(enteringBoundHits);
        try {
            removeCellsBeforeStart(spacing);
            if (!hasActiveHost(generation)) {
                mLayoutCellCount = mCells.size();
                return;
            }
            removeCellsAfterEnd(viewportEnd, spacing);
            if (!hasActiveHost(generation)) {
                mLayoutCellCount = mCells.size();
                return;
            }
            appendCells(viewportEnd, breadth, spacing);
            if (hasActiveHost(generation)) {
                prependCells(viewportEnd, breadth, spacing);
            }
            mLayoutCellCount = mCells.size();
        } finally {
            mAdapterViewManager.clearFillBoundHeadroom();
        }
    }

    private int countEnteringBoundHits(final int viewportEnd, final int spacing) {
        final int boundCount = mAdapterViewManager.boundCount();
        if (boundCount <= 0 || mCells.isEmpty() || !usesStandardCellLayout()) {
            return 0;
        }
        final int adapterCount = getAdapterCount();
        if (adapterCount <= 0) {
            return 0;
        }
        final int cellCount = windowCellLimit();
        int hits = 0;
        final long trailingLimit =
                viewportEnd > Integer.MAX_VALUE - mTrailingAdmissionMargin
                        ? Integer.MAX_VALUE
                        : (long) viewportEnd + mTrailingAdmissionMargin;
        if (mNextCellOffset <= trailingLimit) {
            int cellPosition = getNextCellPosition();
            long cursor = mNextCellOffset;
            while (cursor <= trailingLimit
                    && cellPosition >= 0
                    && cellPosition < cellCount
                    && hits < boundCount) {
                final int firstPos = getFirstAdapterPositionInCell(cellPosition);
                if (firstPos < 0 || firstPos >= adapterCount) break;
                final int lastPos =
                        Math.min(adapterCount - 1, getLastAdapterPositionInCell(cellPosition));
                final int extent = boundCellExtentIfAllCached(firstPos, lastPos);
                if (extent <= 0) break;
                hits += (lastPos - firstPos + 1);
                cursor += (long) extent + spacing;
                cellPosition = incrementCellPosition(cellPosition);
            }
        }
        final long prependThreshold =
                mLeadingAdmissionMargin > 0
                        ? Math.min(0L, (long) spacing - mLeadingAdmissionMargin - 1L)
                        : 0L;
        if (mOffset > prependThreshold) {
            int cellPosition = decrementCellPosition(mStartCellPosition);
            long cursor = mOffset;
            while (cursor > prependThreshold && cellPosition >= 0 && hits < boundCount) {
                final int firstPos = getFirstAdapterPositionInCell(cellPosition);
                if (firstPos < 0 || firstPos >= adapterCount) break;
                final int lastPos =
                        Math.min(adapterCount - 1, getLastAdapterPositionInCell(cellPosition));
                final int extent = boundCellExtentIfAllCached(firstPos, lastPos);
                if (extent <= 0) break;
                hits += (lastPos - firstPos + 1);
                cursor -= (long) extent + spacing;
                cellPosition = decrementCellPosition(cellPosition);
            }
        }
        return Math.min(hits, boundCount);
    }

    private int boundCellExtentIfAllCached(final int firstPos, final int lastPos) {
        int maxExtent = 0;
        for (int pos = firstPos; pos <= lastPos; pos++) {
            final View cached = mAdapterViewManager.peekBoundView(pos);
            if (cached == null) {
                return 0;
            }
            final int size = mScrollDirectionManager.getViewSize(cached);
            if (size > maxExtent) {
                maxExtent = size;
            }
        }
        return maxExtent;
    }

    private void removeCellsBeforeStart(final int spacing) {
        final int leadingFloor = -mLeadingAdmissionMargin;
        final int generation = bindingGeneration();
        while (!mCells.isEmpty() && hasActiveHost(generation)) {
            final Cell first = mCells.get(0);
            final int size = getCellSize(first);
            final int end = mOffset + size;
            if (end >= leadingFloor) return;
            removeEdgeCell(0);
            if (!hasActiveHost(generation)) return;
            mLayoutSize -= size;
            mOffset = end + spacing;
            mStartCellPosition = incrementCellPosition(mStartCellPosition);
        }
    }

    private void removeCellsAfterEnd(final int viewportEnd, final int spacing) {
        final int trailingLimit =
                viewportEnd > Integer.MAX_VALUE - mTrailingAdmissionMargin
                        ? Integer.MAX_VALUE
                        : viewportEnd + mTrailingAdmissionMargin;
        final int generation = bindingGeneration();
        while (!mCells.isEmpty() && hasActiveHost(generation)) {
            final int lastIndex = mCells.size() - 1;
            final Cell last = mCells.get(lastIndex);
            final int size = getCellSize(last);
            final int start = mNextCellOffset - spacing - size;
            if (start <= trailingLimit) return;
            removeEdgeCell(lastIndex);
            if (!hasActiveHost(generation)) return;
            mLayoutSize -= size;
            mNextCellOffset = start;
        }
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

    private void removeEdgeCell(final int index) {
        final AdapterViewHandler host = mCellHost;
        final int generation = bindingGeneration();
        final Cell cell = mCells.remove(index);
        final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        if (!mCells.isEmpty()) {
            syncBoundCacheViewport(mFrameDisplacement, viewportEnd);
        } else {
            final int count = getAdapterCount();
            final int direction = boundCacheScrollDirection(mFrameDisplacement);
            final int cellViewCount = getCellViewCount(cell);
            int firstInCell =
                    cellViewCount > 0
                            ? getPosition(getCellView(cell, 0))
                            : getFirstPositionInDrawnCell(cell);
            int lastInCell =
                    cellViewCount > 0
                            ? getPosition(getCellView(cell, cellViewCount - 1))
                            : getLastPositionInDrawnCell(cell);
            if (firstInCell < 0) firstInCell = getFirstPositionInDrawnCell(cell);
            if (lastInCell < 0) lastInCell = getLastPositionInDrawnCell(cell);
            final int nextPos;
            if (count <= 0) {
                nextPos = INVALID_POSITION;
            } else if (direction >= 0) {
                if (lastInCell < 0) {
                    nextPos = INVALID_POSITION;
                } else if (lastInCell < count - 1) {
                    nextPos = lastInCell + 1;
                } else {
                    nextPos = isCircular() ? 0 : INVALID_POSITION;
                }
            } else {
                if (firstInCell < 0) {
                    nextPos = INVALID_POSITION;
                } else if (firstInCell > 0) {
                    nextPos = firstInCell - 1;
                } else {
                    nextPos = isCircular() ? count - 1 : INVALID_POSITION;
                }
            }
            syncBoundCacheViewportRange(nextPos, nextPos, mFrameDisplacement, viewportEnd);
        }
        keepFocusedChildren(cell);
        final int count = getCellViewCount(cell);
        final boolean ascending = boundCacheScrollDirection(mFrameDisplacement) >= 0;
        for (int step = 0; step < count; step++) {
            final int viewIndex = ascending ? step : count - 1 - step;
            final View view = getCellView(cell, viewIndex);
            if (hasActiveHost(generation)) {
                detachViewportView(view);
            } else if (host != null) {
                recycleSupersededView(host, view, generation);
            }
        }
        retireCell(cell);
    }

    // A finite span grid can stop at the adapter end without first indexing every band.
    final int windowCellLimit() {
        if (hasVariableCellMembership() && !isCircular()) return getAdapterCount();
        return getCellCount();
    }

    private Cell enteringCell(final int first, final boolean append, final long minimumSize) {
        final RowMeasurement rows = AdapterViewManager.rows(mAdapterViewManager);
        if (rows == null) return getLayoutCell(first);
        final int index = append ? nextChildIndex() : 0;
        final int generation = bindingGeneration();
        final AdapterViewHandler host = mCellHost;
        Cell cell = null;
        try {
            rows.admit(index, minimumSize);
            try {
                cell = getLayoutCell(first);
            } finally {
                rows.endAdmission();
            }
            if (rows.isGrid()
                    && (minimumSize <= 0 || getCellSize(cell) >= minimumSize)
                    && needsGridDirection(cell, rows)) {
                attachGridRow(cell, first, index, generation, rows, minimumSize > 0);
            }
            return cell;
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            if (cell != null) recycleSupersededCell(host, cell, generation);
            return null;
        }
    }

    private boolean needsGridDirection(final Cell cell, final RowMeasurement rows) {
        final int count = getCellViewCount(cell);
        for (int member = 0; member < count; member++) {
            if (rows.needsDirection(getCellView(cell, member))) return true;
        }
        return false;
    }

    private void attachGridRow(
            final Cell cell,
            final int first,
            final int index,
            final int generation,
            final RowMeasurement rows,
            final boolean probe) {
        if (!hasActiveHost(generation)) throw new AdapterViewManager.StaleSceneBinding();
        final int count = getCellViewCount(cell);
        for (int member = 0; member < count; member++) {
            rows.attachGridMember(
                    getCellView(cell, member), first + member, index + member, probe, false);
        }
    }

    private void appendCells(final int viewportEnd, final int breadth, final int spacing) {
        final int trailingLimit =
                viewportEnd > Integer.MAX_VALUE - mTrailingAdmissionMargin
                        ? Integer.MAX_VALUE
                        : viewportEnd + mTrailingAdmissionMargin;
        final int leadingFloor = -mLeadingAdmissionMargin;
        if (mNextCellOffset > trailingLimit) return;
        final int cellCount = windowCellLimit();
        int cellPosition = getNextCellPosition();
        int skipped = 0;
        long maxReachedOffset = mNextCellOffset;
        while (mNextCellOffset <= trailingLimit
                && cellPosition < cellCount
                && mCells.size() < cellCount) {
            final int firstPosition = getFirstAdapterPositionInCell(cellPosition);
            if (firstPosition >= getAdapterCount()) break;
            final int generation = bindingGeneration();
            final Cell cell =
                    enteringCell(firstPosition, true, (long) leadingFloor - mNextCellOffset);
            if (cell == null) return;
            if (mCellHost == null || generation != bindingGeneration()) {
                recycleViews(cell);
                return;
            }
            final int size = getCellSize(cell);
            final int start = mNextCellOffset;
            final long endLong = (long) start + (long) size;
            final int end = drawingCoordinate(endLong);
            if (endLong < leadingFloor) {
                final long nextOffsetLong = endLong + (long) spacing;
                recycleViews(cell);
                mNextCellOffset = drawingCoordinate(nextOffsetLong);
                cellPosition = incrementCellPosition(cellPosition);
                if (mCells.isEmpty()) {
                    mOffset = mNextCellOffset;
                    mStartCellPosition = cellPosition;
                }
                if (nextOffsetLong > maxReachedOffset) {
                    maxReachedOffset = nextOffsetLong;
                    skipped = 0;
                } else if (++skipped >= cellCount) {
                    break;
                }
            } else {
                final int committedSize =
                        placeEnteringCell(
                                cell,
                                start,
                                end,
                                firstPosition,
                                breadth,
                                spacing,
                                true,
                                generation);
                if (committedSize < 0 || !hasActiveHost(generation)) {
                    return;
                }
                mCells.add(cell);
                mLayoutSize += committedSize;
                final long nextOffsetLong = (long) start + (long) committedSize + (long) spacing;
                mNextCellOffset = drawingCoordinate(nextOffsetLong);
                if (nextOffsetLong > maxReachedOffset) {
                    maxReachedOffset = nextOffsetLong;
                }
                skipped = 0;
                cellPosition = incrementCellPosition(cellPosition);
            }
        }
    }

    final boolean collectUpcomingMedia(
            final int direction, final Adapter adapter, final MediaForecastSubscription sink) {
        final int generation = bindingGeneration();
        final long command = viewportRequest();
        if (mCells.isEmpty() || !adapter.hasStableIds() || generation != bindingGeneration())
            return false;
        final int count = adapter.getCount();
        final int extent = getSizeInsidePadding(mViewGroup);
        if (extent <= 0 || generation != bindingGeneration()) return false;
        final int physical = direction == 0 ? initialMediaDirection() : direction;
        final int displacement = axisDelta(physical) > 0 ? -extent : extent;
        final int end = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        int previous = INVALID_POSITION;
        for (int i = 0; i < 2; i++) {
            final int position = upcomingPosition(displacement, end, previous);
            if (generation != bindingGeneration() || command != viewportRequest()) return false;
            if (position < 0
                    || position >= count
                    || position == previous
                    || getViewForPosition(position) != null) break;
            final long id = adapter.getItemId(position);
            if (generation != bindingGeneration() || command != viewportRequest()) return false;
            final int width = mediaDimension(position, true);
            if (generation != bindingGeneration() || command != viewportRequest()) return false;
            final int height = mediaDimension(position, false);
            if (generation != bindingGeneration() || command != viewportRequest()) return false;
            sink.offer(position, id, width, height);
            previous = position;
        }
        return !mViewGroup.isLayoutRequested();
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
        if (previous == INVALID_POSITION) return adjacentCellPosition(displacement);
        final int cell = getCellPosition(previous);
        final int last = getLastAdapterPositionInCell(cell);
        if (previous < last) return previous + 1;
        final int next =
                boundCacheScrollDirection(displacement) > 0
                        ? incrementCellPosition(cell)
                        : decrementCellPosition(cell);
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
        if (isPassive()) {
            mAdapterViewManager.clearBoundCacheKinematics();
            return;
        }
        final int direction = boundCacheScrollDirection(displacement);
        final boolean fastScroll =
                displacement != 0
                        && Math.abs((long) displacement) * 3L >= Math.max(1L, viewportEnd);
        final int circularCount = isCircular() ? getAdapterCount() : 0;
        mAdapterViewManager.updateBoundCacheViewport(
                firstPosition, lastPosition, direction, fastScroll, circularCount);
    }

    private void syncBoundCacheViewport(final int displacement, final int viewportEnd) {
        if (isPassive()) {
            mAdapterViewManager.clearBoundCacheKinematics();
            return;
        }
        if (mCells.isEmpty()) {
            syncBoundCacheViewportRange(INVALID_POSITION, INVALID_POSITION, 0, viewportEnd);
            return;
        }
        int firstPosition = INVALID_POSITION;
        for (int index = 0; index < mCells.size(); index++) {
            final Cell cell = mCells.get(index);
            if (getCellViewCount(cell) > 0) {
                firstPosition = getPosition(getCellView(cell, 0));
                break;
            }
        }
        int lastPosition = INVALID_POSITION;
        for (int index = mCells.size() - 1; index >= 0; index--) {
            final Cell cell = mCells.get(index);
            final int count = getCellViewCount(cell);
            if (count > 0) {
                lastPosition = getPosition(getCellView(cell, count - 1));
                break;
            }
        }
        if (firstPosition < 0 || lastPosition < 0) {
            firstPosition = getFirstPositionInDrawnCell(mCells.get(0));
            lastPosition = getLastPositionInDrawnCell(mCells.get(mCells.size() - 1));
        }
        if (firstPosition < 0 || lastPosition < 0) {
            syncBoundCacheViewportRange(INVALID_POSITION, INVALID_POSITION, 0, viewportEnd);
            return;
        }
        syncBoundCacheViewportRange(firstPosition, lastPosition, displacement, viewportEnd);
    }

    final int adjacentPosition(final int displacement) {
        if (displacement == 0 || mCells.isEmpty()) return INVALID_POSITION;
        final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        syncBoundCacheViewport(displacement, viewportEnd);
        if (!usesViewportTiles()) return adjacentCellPosition(displacement);
        final int eviction = mAdapterViewManager.getPrefetchEvictionPosition();
        return findAdjacentPosition(displacement, viewportEnd, eviction);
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
        return adjacentCellPosition(displacement);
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

    private int adjacentCellPosition(final int displacement) {
        final int count = windowCellLimit();
        if (mCells.size() >= count) return INVALID_POSITION;
        final int cell =
                boundCacheScrollDirection(displacement) > 0
                        ? getNextCellPosition()
                        : decrementCellPosition(mStartCellPosition);
        if (cell < 0 || cell >= count) return INVALID_POSITION;
        final int position = getFirstAdapterPositionInCell(cell);
        return position < getAdapterCount() ? position : INVALID_POSITION;
    }

    final void setDisplayListWarmupEnabled(final boolean enabled) {
        mAllowDisplayListWarmup = enabled;
        if (!enabled) {
            mAdapterViewManager.clearDisplayListWarmupJobs();
        }
    }

    final void setSettlingLandingZone(final int first, final int last) {
        if (first >= 0 && last >= first) {
            mSettlingLandingFirst = first;
            mSettlingLandingLast = last;
        } else {
            mSettlingLandingFirst = INVALID_POSITION;
            mSettlingLandingLast = INVALID_POSITION;
        }
        syncPendingLandingZone();
    }

    final void clearSettlingLandingZone() {
        if (mSettlingLandingFirst == INVALID_POSITION && mSettlingLandingLast == INVALID_POSITION) {
            return;
        }
        mSettlingLandingFirst = INVALID_POSITION;
        mSettlingLandingLast = INVALID_POSITION;
        syncPendingLandingZone();
    }

    final void setPlannedCandidates(final ScrollTrajectoryPredictor predictor) {
        mPlannedPredictor = predictor;
    }

    final void clearPlannedCandidates() {
        mPlannedPredictor = null;
    }

    final void setPassivePrefetchScenes(
            final int[] scenes, final int count, final int imminentCount) {
        if (scenes == null || count <= 0) {
            mPassivePrefetchCount = 0;
            mPassiveImminentCount = 0;
            return;
        }
        final int limit = Math.min(count, MAX_PASSIVE_PREFETCH_SCENES);
        if (mPassivePrefetchScenes == null) {
            mPassivePrefetchScenes = new int[MAX_PASSIVE_PREFETCH_SCENES];
        }
        System.arraycopy(scenes, 0, mPassivePrefetchScenes, 0, limit);
        mPassivePrefetchCount = limit;
        mPassiveImminentCount = Math.max(0, Math.min(imminentCount, limit));
    }

    final void clearPassivePrefetchScenes() {
        mPassivePrefetchCount = 0;
        mPassiveImminentCount = 0;
    }

    final int physicalToAdapterDirection(final double physicalDelta) {
        if (physicalDelta == 0.0 || Double.isNaN(physicalDelta)) {
            return 0;
        }
        final int physicalSign = physicalDelta > 0.0 ? 1 : -1;
        return boundCacheScrollDirection(axisDelta(physicalSign));
    }

    /**
     * Resolves the inclusive adapter position span currently intersecting the padded viewport.
     *
     * <p>For circular collections whose visible cells straddle the wrap seam, {@code
     * outFirstLast[0]} may exceed {@code outFirstLast[1]} to preserve both seam edges.
     *
     * @param outFirstLast two-element scratch array populated with {@code [first, last]}
     * @return {@code true} when a valid visible position span was resolved
     */
    protected boolean resolveVisibleRange(final int[] outFirstLast) {
        final int count = getAdapterCount();
        if (count <= 0 || mCells.isEmpty()) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        int first = getFirstVisibleAdapterPosition();
        int last = getLastVisibleAdapterPosition();
        if (first < 0 || last < 0) {
            first = getFirstPositionInDrawnCell(mCells.get(0));
            last = getLastPositionInDrawnCell(mCells.get(mCells.size() - 1));
        }
        if (first < 0 || last < 0) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        first = Math.max(0, Math.min(count - 1, first));
        last = Math.max(0, Math.min(count - 1, last));
        if (!isCircular() && first > last) {
            last = count - 1;
        }
        outFirstLast[0] = first;
        outFirstLast[1] = last;
        return true;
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
        final int drawnCells = mCells.size();
        if (drawnCells == 0) {
            return 0;
        }
        final int spacing = Math.max(0, getCellSpacing());
        long totalExtent = 0L;
        long totalItems = 0L;
        for (int index = 0; index < drawnCells; index++) {
            final Cell cell = mCells.get(index);
            totalExtent += Math.max(0, getCellSize(cell)) + (long) spacing;
            final int first = getFirstPositionInDrawnCell(cell);
            final int last = getLastPositionInDrawnCell(cell);
            final int logicalCount =
                    first >= 0 && last >= first
                            ? (last - first + 1)
                            : Math.max(1, getCellViewCount(cell));
            totalItems += logicalCount;
        }
        if (totalExtent <= 0L || totalItems <= 0L) {
            return 0;
        }
        final long perItem = Math.round((double) totalExtent / (double) totalItems);
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, perItem));
    }

    /**
     * Resolves the inclusive adapter position range intersecting a content-relative pixel interval
     * {@code [startDeltaPx, endDeltaPx]} measured from the current padded leading viewport edge,
     * where positive values advance toward higher adapter positions.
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
        final int count = getAdapterCount();
        final int cellCount = getCellCount();
        if (count <= 0 || cellCount <= 0 || mCells.isEmpty() || endDeltaPx < startDeltaPx) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        final int drawnCells = mCells.size();
        final int spacing = Math.max(0, getCellSpacing());
        long totalStep = 0L;
        for (int index = 0; index < drawnCells; index++) {
            totalStep += Math.max(0, getCellSize(mCells.get(index))) + (long) spacing;
        }
        final long avgCellStep = Math.max(1L, totalStep / drawnCells);
        final long firstCellStartRel = (long) getCellStart(mCells.get(0)) - getStartSizePadding();
        final long effectiveEnd = Math.max(startDeltaPx, endDeltaPx - 1L);
        final long firstCellDelta = floorDiv(startDeltaPx - firstCellStartRel, avgCellStep);
        final long lastCellDelta = floorDiv(effectiveEnd - firstCellStartRel, avgCellStep);
        final long rawFirstCell = (long) mStartCellPosition + firstCellDelta;
        final long rawLastCell = (long) mStartCellPosition + lastCellDelta;
        return resolveCellIntervalToPositions(
                rawFirstCell, rawLastCell, cellCount, count, outFirstLast);
    }

    /**
     * Maps a raw cell ordinal interval {@code [rawFirstCell, rawLastCell]} to inclusive adapter
     * positions in {@code outFirstLast}, clamping finite overshoot to the collection endpoints and
     * wrapping circular collections safely.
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
        if (cellCount <= 0 || adapterCount <= 0) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        final long span = Math.max(0L, rawLastCell - rawFirstCell);
        final int firstCell;
        final int lastCell;
        if (isCircular()) {
            firstCell = (int) floorMod(rawFirstCell, cellCount);
            final long wrappedLast = firstCell + Math.min((long) cellCount - 1L, span);
            lastCell = (int) Math.min((long) cellCount - 1L, wrappedLast);
        } else if (rawLastCell < 0L) {
            firstCell = 0;
            lastCell = (int) Math.min((long) cellCount - 1L, span);
        } else if (rawFirstCell >= cellCount) {
            lastCell = cellCount - 1;
            firstCell = (int) Math.max(0L, lastCell - Math.min((long) lastCell, span));
        } else {
            firstCell = (int) Math.max(0L, Math.min((long) cellCount - 1L, rawFirstCell));
            lastCell = (int) Math.max(firstCell, Math.min((long) cellCount - 1L, rawLastCell));
        }
        final int firstPos =
                Math.max(0, Math.min(adapterCount - 1, getFirstAdapterPositionInCell(firstCell)));
        final int lastPos =
                Math.max(
                        firstPos,
                        Math.min(adapterCount - 1, getLastAdapterPositionInCell(lastCell)));
        outFirstLast[0] = firstPos;
        outFirstLast[1] = lastPos;
        return true;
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
        if ((dividend ^ divisor) < 0L && q * divisor != dividend) {
            q--;
        }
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
     * @param adapterScrollDirection {@code 1} when advancing toward higher positions, {@code -1}
     *     toward lower positions
     * @return non-negative pixel distance until the first offscreen item enters the viewport
     */
    protected int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        if (mCells.isEmpty()) {
            return 0;
        }
        if (adapterScrollDirection >= 0) {
            final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
            return Math.max(0, mNextCellOffset - viewportEnd);
        }
        return Math.max(0, getCellSpacing() - mOffset);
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
        if (isPassive()) {
            if (mAdapterViewManager.getPrefetchCount() <= 0 || getAdapterCount() <= 0) {
                return false;
            }
            if (mAdapterViewManager.hasPendingPreparedJob(mAllowDisplayListWarmup)) {
                return true;
            }
            if (mPassivePrefetchCount <= 0) {
                return false;
            }
            if (mPassiveImminentCount > 0) {
                return true;
            }
            return mAdapterViewManager.boundCapacity() > 2
                    && !mAdapterViewManager.wouldEvictNonPrefetchedOnPrefetch();
        }
        if (displacement == 0) {
            return false;
        }
        if (mPlannedPredictor != null && mPlannedPredictor.candidateCount() > 0) {
            return true;
        }
        if (mAdapterViewManager.hasPendingPreparedJob(mAllowDisplayListWarmup)) {
            return true;
        }
        if (mCells.isEmpty()) {
            final boolean isAttached = mViewGroup.isAttachedToWindow();
            if (!isAttached) {
                return false;
            }
            final boolean isLayoutRequested = mViewGroup.isLayoutRequested();
            if (!isLayoutRequested) {
                return false;
            }
            final int adapterCount = getAdapterCount();
            return adapterCount > 0;
        }
        if (hasContiguousWindow()) {
            return approachingAdjacentCell(displacement)
                    && adjacentCellPosition(displacement) != INVALID_POSITION;
        }
        return approachingViewportTile(displacement);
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
        if (mAdapterViewManager.nanoTime() >= deadline) return;
        if (isPassive()) {
            prefetchPassiveScenes(deadline);
            return;
        }
        final ScrollTrajectoryPredictor planned = mPlannedPredictor;
        if (planned != null && planned.candidateCount() > 0) {
            prefetchPlanned(planned, deadline);
            return;
        }
        try {
            final boolean hasPendingJob =
                    mAdapterViewManager.hasPendingPreparedJob(mAllowDisplayListWarmup);
            if (hasContiguousWindow() && !approachingAdjacentCell(displacement) && !hasPendingJob) {
                return;
            }
            final int position = adjacentPosition(displacement);
            if (position == INVALID_POSITION) {
                if (hasPendingJob) {
                    mAdapterViewManager.prefetchStep(
                            mViewGroup, INVALID_POSITION, 0, 0, deadline, mAllowDisplayListWarmup);
                }
                return;
            }
            if (!prefetchPosition(position, deadline)) return;
            if (mAdapterViewManager.getPrefetchCount() < 2 || !usesViewportTiles()) return;
            if (mAdapterViewManager.nanoTime() >= deadline || mCells.isEmpty()) return;
            final int eviction = mAdapterViewManager.getPrefetchEvictionPosition();
            if (eviction == position) return;
            final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
            final int second =
                    findSecondAdjacentPosition(displacement, viewportEnd, eviction, position);
            if (second != INVALID_POSITION) prefetchPosition(second, deadline);
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            // Adapter mutated mid-prefetch; abort cleanly until next layout pass.
        }
    }

    private void prefetchPlanned(final ScrollTrajectoryPredictor predictor, final long deadline) {
        final int candidateCount = predictor.candidateCount();
        final int adapterCount = getAdapterCount();
        if (candidateCount <= 0 || adapterCount <= 0) {
            return;
        }
        final int uiCap = Math.max(1, mAdapterViewManager.getPrefetchCount());
        int uiPrepared = 0;
        boolean uiBudgetExhausted = false;
        try {
            for (int index = 0; index < candidateCount; index++) {
                if (mAdapterViewManager.nanoTime() >= deadline) {
                    return;
                }
                final int position = predictor.candidatePosition(index);
                if (position < 0 || position >= adapterCount || isPositionMaterialized(position)) {
                    continue;
                }
                if (predictor.isCandidateWorkerOnly(index)) {
                    mAdapterViewManager.prepareWorkerOnly(
                            position,
                            prefetchWidthMeasureSpec(position),
                            prefetchHeightMeasureSpec(position));
                    continue;
                }
                if (uiBudgetExhausted) {
                    continue;
                }
                final boolean alreadyCached = mAdapterViewManager.hasBoundCached(position);
                if (!alreadyCached
                        && uiPrepared >= uiCap
                        && mAdapterViewManager.boundCount() + 1
                                >= mAdapterViewManager.boundCapacity()) {
                    uiBudgetExhausted = true;
                    continue;
                }
                final int eviction = mAdapterViewManager.getPrefetchEvictionPosition();
                if (eviction != INVALID_POSITION
                        && eviction != position
                        && isProtectedPlannedCandidate(
                                predictor, index, predictor.candidateTier(index), eviction)) {
                    uiBudgetExhausted = true;
                    continue;
                }
                if (!prefetchPosition(position, deadline)) {
                    uiBudgetExhausted = true;
                    continue;
                }
                if (!alreadyCached) {
                    uiPrepared++;
                }
                if (mAdapterViewManager.hasIncompleteUiJob(position, mAllowDisplayListWarmup)) {
                    uiBudgetExhausted = true;
                }
            }
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            // Adapter mutated mid-prefetch; abort cleanly until next layout pass.
        }
    }

    private boolean isProtectedPlannedCandidate(
            final ScrollTrajectoryPredictor predictor,
            final int currentIndex,
            final int currentTier,
            final int evictionPosition) {
        for (int prior = 0; prior < currentIndex; prior++) {
            if (!predictor.isCandidateWorkerOnly(prior)
                    && predictor.candidatePosition(prior) == evictionPosition) {
                return true;
            }
        }
        return currentTier >= ScrollTrajectoryPredictor.TIER_LANDING
                && mSettlingLandingFirst >= 0
                && evictionPosition >= mSettlingLandingFirst
                && evictionPosition <= mSettlingLandingLast;
    }

    private void prefetchPassiveScenes(final long deadline) {
        final int sceneCount = mPassivePrefetchCount;
        final int[] scenes = mPassivePrefetchScenes;
        final int cellCount = getCellCount();
        final int adapterCount = getAdapterCount();
        if (cellCount <= 0 || adapterCount <= 0) {
            return;
        }
        final int sceneCap = Math.max(1, mAdapterViewManager.getPrefetchCount());
        int preparedScenes = 0;
        try {
            if (mAdapterViewManager.nanoTime() >= deadline) {
                return;
            }
            purgeDisallowedPassiveMeasureJobs();
            if (sceneCount <= 0 || scenes == null) {
                drainPendingPassivePreparedJob(deadline);
                return;
            }
            for (int sceneIndex = 0; sceneIndex < sceneCount; sceneIndex++) {
                if (mAdapterViewManager.nanoTime() >= deadline) {
                    return;
                }
                final boolean imminent = sceneIndex < mPassiveImminentCount;
                final int boundCapacity = mAdapterViewManager.boundCapacity();
                final int freeSlots = boundCapacity - mAdapterViewManager.boundCount();
                if (!imminent) {
                    if (boundCapacity <= 2
                            || mAdapterViewManager.wouldEvictNonPrefetchedOnPrefetch()) {
                        drainPendingPassivePreparedJob(deadline);
                        return;
                    }
                    if (preparedScenes >= sceneCap && freeSlots <= 2) {
                        drainPendingPassivePreparedJob(deadline);
                        return;
                    }
                } else if (preparedScenes >= sceneCap && (boundCapacity <= 2 || freeSlots <= 2)) {
                    drainPendingPassivePreparedJob(deadline);
                    return;
                }
                final int scene = scenes[sceneIndex];
                if (scene < 0 || scene >= cellCount || drawnScene(scene) != null) {
                    continue;
                }
                final int firstPos = Math.max(0, getFirstAdapterPositionInCell(scene));
                final int lastPos = Math.min(adapterCount - 1, getLastAdapterPositionInCell(scene));
                boolean preparedAnyInScene = false;
                for (int pos = firstPos; pos <= lastPos; pos++) {
                    if (mAdapterViewManager.nanoTime() >= deadline) {
                        return;
                    }
                    if (getViewForPosition(pos) != null) {
                        continue;
                    }
                    final boolean alreadyCached = mAdapterViewManager.hasBoundCached(pos);
                    if (!alreadyCached
                            && !imminent
                            && (boundCapacity <= 2
                                    || mAdapterViewManager.wouldEvictNonPrefetchedOnPrefetch())) {
                        drainPendingPassivePreparedJob(deadline);
                        return;
                    }
                    if (!alreadyCached) {
                        final int eviction = mAdapterViewManager.getPrefetchEvictionPosition();
                        if (eviction != INVALID_POSITION
                                && eviction != pos
                                && isUpcomingPassivePosition(scenes, sceneIndex, pos, eviction)) {
                            drainPendingPassivePreparedJob(deadline);
                            return;
                        }
                    }
                    if (!prefetchPosition(pos, deadline)) {
                        return;
                    }
                    if (!alreadyCached) {
                        preparedAnyInScene = true;
                    }
                    if (mAdapterViewManager.hasIncompleteUiJob(pos, mAllowDisplayListWarmup)) {
                        return;
                    }
                }
                if (preparedAnyInScene) {
                    preparedScenes++;
                }
            }
            drainPendingPassivePreparedJob(deadline);
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            // Adapter mutated mid-prefetch; abort cleanly until next layout pass.
        }
    }

    private boolean canPromotePassivePreparedPosition(
            final int pendingPos, final boolean allowEvictNonPrefetched) {
        final int adapterCount = getAdapterCount();
        if (pendingPos < 0
                || pendingPos >= adapterCount
                || mAdapterViewManager.hasBoundCached(pendingPos)
                || isPositionMaterialized(pendingPos)) {
            return false;
        }
        if (!allowEvictNonPrefetched && mAdapterViewManager.wouldEvictNonPrefetchedOnPrefetch()) {
            return false;
        }
        final int eviction = mAdapterViewManager.getPrefetchEvictionPosition();
        return !wouldEvictHigherPriorityPassiveScene(pendingPos, eviction);
    }

    private boolean wouldEvictHigherPriorityPassiveScene(final int pendingPos, final int eviction) {
        if (eviction == INVALID_POSITION || eviction == pendingPos) {
            return false;
        }
        final int count = mPassivePrefetchCount;
        final int[] scenes = mPassivePrefetchScenes;
        final int cellCount = getCellCount();
        final int adapterCount = getAdapterCount();
        if (count <= 0 || scenes == null || cellCount <= 0 || adapterCount <= 0) {
            return false;
        }
        for (int index = 0; index < count; index++) {
            final int scene = scenes[index];
            if (scene < 0 || scene >= cellCount) {
                continue;
            }
            final int first = Math.max(0, getFirstAdapterPositionInCell(scene));
            final int last = Math.min(adapterCount - 1, getLastAdapterPositionInCell(scene));
            if (pendingPos >= first && pendingPos <= last) {
                return eviction >= first && eviction < pendingPos;
            }
            if (eviction >= first && eviction <= last) {
                return true;
            }
        }
        return false;
    }

    private void purgeDisallowedPassiveMeasureJobs() {
        for (int attempt = 0; attempt < 8; attempt++) {
            final int measurePos = mAdapterViewManager.nextPendingMeasurePosition();
            if (measurePos == INVALID_POSITION) {
                return;
            }
            final boolean allowEvictNonPrefetched =
                    isInPassivePrefetchScenes(measurePos, mPassiveImminentCount);
            if (canPromotePassivePreparedPosition(measurePos, allowEvictNonPrefetched)) {
                return;
            }
            if (!mAdapterViewManager.cancelPreparedJob(measurePos)) {
                return;
            }
        }
    }

    private void drainPendingPassivePreparedJob(final long deadline) {
        for (int attempt = 0; attempt < 8; attempt++) {
            if (mAdapterViewManager.nanoTime() >= deadline) {
                return;
            }
            final int pendingPos =
                    mAdapterViewManager.nextPendingPreparedPosition(mAllowDisplayListWarmup);
            if (pendingPos == INVALID_POSITION) {
                return;
            }
            if (mAdapterViewManager.hasBoundCached(pendingPos)) {
                if (mAdapterViewManager.cancelNonWarmupPreparedJob(pendingPos)) {
                    continue;
                }
                prefetchPosition(pendingPos, deadline);
                return;
            }
            if (canPromotePassivePreparedPosition(pendingPos, false)) {
                prefetchPosition(pendingPos, deadline);
                return;
            }
            if (!mAdapterViewManager.cancelPreparedJob(pendingPos)) {
                return;
            }
        }
    }

    private boolean isInPassivePrefetchScenes(final int position) {
        return isInPassivePrefetchScenes(position, mPassivePrefetchCount);
    }

    private boolean isInPassivePrefetchScenes(final int position, final int maxCount) {
        final int count = Math.min(mPassivePrefetchCount, maxCount);
        final int[] scenes = mPassivePrefetchScenes;
        if (position < 0 || count <= 0 || scenes == null) {
            return false;
        }
        final int cellCount = getCellCount();
        final int adapterCount = getAdapterCount();
        if (cellCount <= 0 || adapterCount <= 0) {
            return false;
        }
        for (int index = 0; index < count; index++) {
            final int scene = scenes[index];
            if (scene < 0 || scene >= cellCount) {
                continue;
            }
            final int first = Math.max(0, getFirstAdapterPositionInCell(scene));
            final int last = Math.min(adapterCount - 1, getLastAdapterPositionInCell(scene));
            if (position >= first && position <= last) {
                return true;
            }
        }
        return false;
    }

    private boolean isUpcomingPassivePosition(
            final int[] scenes,
            final int currentSceneIndex,
            final int currentPosition,
            final int evictionPosition) {
        final int adapterCount = getAdapterCount();
        for (int index = 0; index <= currentSceneIndex; index++) {
            final int scene = scenes[index];
            final int first = Math.max(0, getFirstAdapterPositionInCell(scene));
            final int last = Math.min(adapterCount - 1, getLastAdapterPositionInCell(scene));
            final int limit = index == currentSceneIndex ? currentPosition - 1 : last;
            if (evictionPosition >= first && evictionPosition <= limit) {
                return true;
            }
        }
        return false;
    }

    private boolean hasContiguousWindow() {
        return usesStandardCellLayout() && !usesViewportTiles() && !hasPinnedChildren();
    }

    private boolean approachingAdjacentCell(final int displacement) {
        if (displacement > 0) return (long) mOffset + displacement > 0;
        final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        return (long) mNextCellOffset + displacement <= viewportEnd;
    }

    private boolean prefetchPosition(final int position, final long deadline) {
        try {
            final int widthSpec = prefetchWidthMeasureSpec(position);
            final int heightSpec = prefetchHeightMeasureSpec(position);
            if (mAllowDisplayListWarmup) {
                return mAdapterViewManager.prefetchStep(
                        mViewGroup, position, widthSpec, heightSpec, deadline, true);
            }
            return mAdapterViewManager.prefetch(
                    mViewGroup, position, widthSpec, heightSpec, deadline);
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            return false;
        }
    }

    private int getNextCellPosition() {
        if (mCells.isEmpty()) return mStartCellPosition;
        final Cell last = mCells.get(mCells.size() - 1);
        final int lastPosition = getFirstPositionInDrawnCell(last);
        return incrementCellPosition(getCellPosition(lastPosition));
    }

    private void prependCells(final int viewportEnd, final int breadth, final int spacing) {
        final int prependThreshold =
                mLeadingAdmissionMargin > 0
                        ? Math.min(0, spacing - mLeadingAdmissionMargin - 1)
                        : 0;
        final int trailingLimit =
                viewportEnd > Integer.MAX_VALUE - mTrailingAdmissionMargin
                        ? Integer.MAX_VALUE
                        : viewportEnd + mTrailingAdmissionMargin;
        if (mOffset <= prependThreshold) return;
        final int cellCount = windowCellLimit();
        int cellPosition = decrementCellPosition(mStartCellPosition);
        int skipped = 0;
        long minReachedOffset = mOffset;
        while (mOffset > prependThreshold && cellPosition >= 0 && mCells.size() < cellCount) {
            final int firstPosition = getFirstAdapterPositionInCell(cellPosition);
            if (firstPosition < 0 || firstPosition >= getAdapterCount()) {
                break;
            }
            final int generation = bindingGeneration();
            final Cell cell =
                    enteringCell(firstPosition, false, (long) mOffset - spacing - trailingLimit);
            if (cell == null) return;
            if (mCellHost == null || generation != bindingGeneration()) {
                recycleViews(cell);
                return;
            }
            final int size = getCellSize(cell);
            final long endLong = (long) mOffset - (long) spacing;
            final long startLong = endLong - (long) size;
            final int end = drawingCoordinate(endLong);
            final int start = drawingCoordinate(startLong);
            if (startLong <= trailingLimit) {
                final boolean wasEmpty = mCells.isEmpty();
                final int committedSize =
                        placeEnteringCell(
                                cell,
                                start,
                                end,
                                firstPosition,
                                breadth,
                                spacing,
                                false,
                                generation);
                if (committedSize < 0 || !hasActiveHost(generation)) {
                    return;
                }
                if (wasEmpty) mNextCellOffset = mOffset;
                mCells.add(0, cell);
                mStartCellPosition = cellPosition;
                mLayoutSize += committedSize;
                final long nextOffsetLong = endLong - (long) committedSize;
                mOffset = drawingCoordinate(nextOffsetLong);
                if (nextOffsetLong < minReachedOffset) {
                    minReachedOffset = nextOffsetLong;
                }
                skipped = 0;
            } else {
                recycleViews(cell);
                mOffset = start;
                if (startLong < minReachedOffset) {
                    minReachedOffset = startLong;
                    skipped = 0;
                } else if (++skipped >= cellCount) {
                    break;
                }
            }
            cellPosition = decrementCellPosition(cellPosition);
        }
    }

    private int placeEnteringCell(
            final Cell cell,
            final int start,
            final int end,
            final int first,
            final int breadth,
            final int spacing,
            final boolean fromStart,
            final int generation) {
        final AdapterViewHandler host = mCellHost;
        final int focused = getFocusPositionToRestore();
        final boolean restoringFocus =
                focused >= first && (long) focused - first < getCellViewCount(cell);
        if (AdapterViewManager.rows(mAdapterViewManager) != null
                && getCellView(cell, 0).getParent() == mViewGroup) {
            layoutCell(cell, start, end, first, breadth, spacing);
            if (hasActiveHost(generation)) return end - start;
            recycleSupersededCell(host, cell, generation);
            return -1;
        }
        final int nestedReattach = prepareNestedCollectionsForReattach(cell);
        final boolean overlappingTiles =
                spacing < 0
                        && mAdapterViewManager instanceof PatternTileBridge
                        && usesStandardCellLayout();
        final boolean attachBeforeLayout =
                restoringFocus || nestedReattach != REATTACH_NONE || overlappingTiles;
        final int childIndex = fromStart ? nextChildIndex() : 0;
        if (!attachBeforeLayout) {
            layoutCell(cell, start, end, first, breadth, spacing);
            if (!hasActiveHost(generation)) {
                recycleSupersededCell(host, cell, generation);
                return -1;
            }
            if (!attachCell(cell, first, childIndex, generation)) {
                recycleSupersededCell(host, cell, generation);
                return -1;
            }
            return end - start;
        }
        if (!attachCell(cell, first, childIndex, generation)) {
            recycleSupersededCell(host, cell, generation);
            return -1;
        }
        int committedSize = end - start;
        if (nestedReattach != REATTACH_NONE) {
            remeasureDirtyCellViews(cell);
            if (!hasActiveHost(generation)) {
                recycleSupersededCell(host, cell, generation);
                return -1;
            }
            committedSize = getCellSize(cell);
        }
        final int layoutStart = fromStart ? start : end - committedSize;
        final int layoutEnd = fromStart ? start + committedSize : end;
        layoutCell(cell, layoutStart, layoutEnd, first, breadth, spacing);
        if (!hasActiveHost(generation)) {
            recycleSupersededCell(host, cell, generation);
            return -1;
        }
        return committedSize;
    }

    private int prepareNestedCollectionsForReattach(final Cell cell) {
        int mode = REATTACH_NONE;
        final int count = getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            final int viewMode = prepareNestedCollectionViewForReattach(getCellView(cell, index));
            if (viewMode > mode) {
                mode = viewMode;
            }
        }
        return mode;
    }

    static int prepareNestedCollectionViewForReattach(final View view) {
        if (view instanceof AbstractAdapterView) {
            return ((AbstractAdapterView<?, ?>) view).prepareForParentReattach();
        }
        if (view instanceof ViewGroup) {
            int mode = REATTACH_NONE;
            final ViewGroup group = (ViewGroup) view;
            final int childCount = group.getChildCount();
            for (int index = 0; index < childCount; index++) {
                final int childMode =
                        prepareNestedCollectionViewForReattach(group.getChildAt(index));
                if (childMode > mode) {
                    mode = childMode;
                }
            }
            return mode;
        }
        return REATTACH_NONE;
    }

    private void remeasureDirtyCellViews(final Cell cell) {
        final int count = getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            if (getCellView(cell, index).isLayoutRequested()) {
                measure(cell, mViewGroup);
                return;
            }
        }
    }

    private int nextChildIndex() {
        if (usesStandardCellLayout()) return mAdapterViewManager.viewportCount();
        return getDrawPosition(mCells, mCells.size());
    }

    private boolean attachCell(
            final Cell cell,
            final int firstPosition,
            final int drawPosition,
            final int generation) {
        final int count = getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            if (!hasActiveHost(generation)) return false;
            final View view = getCellView(cell, index);
            attachViewportView(view, firstPosition + index, drawPosition + index);
        }
        return hasActiveHost(generation);
    }

    private void recycleSupersededCell(
            final AdapterViewHandler host, final Cell cell, final int generation) {
        if (host != null) {
            final int count = getCellViewCount(cell);
            for (int index = count - 1; index >= 0; index--) {
                recycleSupersededView(host, getCellView(cell, index), generation);
            }
        }
        retireCell(cell);
    }

    private void updateDrawnSelection() {
        final int selection = getSelectedPosition();
        if (mDrawnSelection == selection) return;
        final View previous = getViewForPosition(mDrawnSelection);
        if (previous != null) previous.setSelected(false);
        final View selected = getViewForPosition(selection);
        if (selected != null) selected.setSelected(true);
        mDrawnSelection = selection;
    }

    /**
     * Returns the last adapter position placed inside the cell at {@code cellPosition}.
     *
     * @param cellPosition cell ordinal
     * @return last adapter position in the cell
     */
    protected abstract int getLastAdapterPositionInCell(final int cellPosition);

    private int incrementCellPosition(int endCellPosition) {
        if (mAdapterViewManager.isEmpty()) {
            return endCellPosition;
        }

        endCellPosition++;

        final boolean isCircularScroll = mLayoutManagerAttributes.isCircularScroll();

        final int cellCount = windowCellLimit();
        if (endCellPosition >= cellCount && isCircularScroll) {
            return 0;
        }

        if (!isCircularScroll) {
            endCellPosition = Math.min(cellCount, endCellPosition);
        }

        return endCellPosition;
    }

    private int decrementCellPosition(int position) {
        if (mAdapterViewManager.isEmpty()) {
            return position;
        }

        position--;

        final int cellCount = windowCellLimit();
        final boolean isCircularScroll = mLayoutManagerAttributes.isCircularScroll();
        if (position < 0 && isCircularScroll) {
            position = cellCount - 1;
        }

        if (!isCircularScroll) {
            position = Math.max(-1, position);
        }
        return position;
    }

    /**
     * Returns whether {@code position} is currently selected in an active collection.
     *
     * @param position adapter item position
     * @return {@code true} when selected
     */
    protected boolean isViewSelected(final int position) {
        final boolean isSelected =
                !isPassive() && position == mSelectedPositionManager.getSelectedPosition();
        return isSelected;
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
        if (mCells.isEmpty()) return 0;
        switch (move) {
            case forward:
                return -mViewPageDistanceForward - mAnimationDisplacement;
            case back:
            case none:
            default:
                return mViewPageDistanceBack - mAnimationDisplacement;
        }
    }

    private int getViewPageDistanceForAnimation() {
        final boolean isMovingToLaterCells = mAnimationDisplacement < 0;
        if (isMovingToLaterCells) return mViewPageDistanceForward;
        return mViewPageDistanceBack;
    }

    final boolean hasFlingSnapPosition() {
        return isSnapToPosition() && hasConfiguredReadingLine() && !mCells.isEmpty();
    }

    final boolean hasReadingLineFlingSnap() {
        return isSnapToPosition()
                && (getEffectiveSnapPosition() != SnapPosition.onScreen || mAlignment != null)
                && !mCells.isEmpty();
    }

    /**
     * Computes the signed snap correction added to a projected fling displacement.
     *
     * @param viewGroup host collection view
     * @param displacement proposed fling displacement in logical axis pixels
     * @return signed snap adjustment in pixels
     */
    public int getFlingSnapAdjustment(final ViewGroup viewGroup, final int displacement) {
        if (!hasFlingSnapPosition()) return 0;
        return projectedSnap(viewGroup, displacement, false);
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
        if (mCells.isEmpty()
                || mPendingReveal != null
                || (displacement == 0 && mHoldingReveal)
                || hasPendingJump()) {
            return 0;
        }
        final SnapPositionInterface<Cell> snapInterface =
                hasConfiguredReadingLine()
                        ? mSnapPositionInterface
                        : SnapPositionSelector.getSnapPositionInterface(
                                SnapPosition.start,
                                !isCircular() && mLayoutManagerAttributes.scrollWithinContent());
        final int size = getSizeInsidePadding(viewGroup);
        final int cellSpacing = getCellSpacing();
        final int fittedSize = snapInterface.getFittedContentSize(this, mCells, size);
        final Cell firstCell = mCells.get(0);
        final Cell lastCell = mCells.get(mCells.size() - 1);
        final int firstDistance =
                snapInterface.getSnapToPixelDistance(this, mCells, size, firstCell, fittedSize);
        final int lastDistance =
                snapInterface.getSnapToPixelDistance(this, mCells, size, lastCell, fittedSize);

        if (displacement > firstDistance) {
            final long step = (long) getCellSize(firstCell) + (long) cellSpacing;
            if (step <= 0L) {
                return drawingCoordinate((long) firstDistance - (long) displacement);
            }
            final long limit = Math.max(0, getCellsBeforeFirst());
            final long distance = (long) displacement - (long) firstDistance;
            final long lowSteps = Math.min(distance / step, limit);
            final long highSteps = Math.min(lowSteps + 1L, limit);
            final long lowTarget = (long) firstDistance + lowSteps * step;
            final long highTarget = (long) firstDistance + highSteps * step;
            final long chosen =
                    preferSnapCandidate(displacement, lowTarget, highTarget, velocityPxPerSec);
            if (mMaxFlingItems > 0) {
                final long chosenSteps = chosen == highTarget ? highSteps : lowSteps;
                return clampSnapAdjustmentToMaxFlingItems(
                        snapInterface, size, fittedSize, displacement, -chosenSteps);
            }
            return drawingCoordinate(chosen - (long) displacement);
        }

        if (displacement < lastDistance) {
            final long step = (long) getCellSize(lastCell) + (long) cellSpacing;
            if (step <= 0L) {
                return drawingCoordinate((long) lastDistance - (long) displacement);
            }
            final long limit = Math.max(0, getCellsAfterLast());
            final long distance = (long) lastDistance - (long) displacement;
            final long lowSteps = Math.min(distance / step, limit);
            final long highSteps = Math.min(lowSteps + 1L, limit);
            final long lowTarget = (long) lastDistance - lowSteps * step;
            final long highTarget = (long) lastDistance - highSteps * step;
            final long chosen =
                    preferSnapCandidate(displacement, lowTarget, highTarget, velocityPxPerSec);
            if (mMaxFlingItems > 0) {
                final long chosenSteps = chosen == highTarget ? highSteps : lowSteps;
                return clampSnapAdjustmentToMaxFlingItems(
                        snapInterface,
                        size,
                        fittedSize,
                        displacement,
                        (long) (mCells.size() - 1) + chosenSteps);
            }
            return drawingCoordinate(chosen - (long) displacement);
        }

        int nearestDistance = firstDistance;
        int nearestIndex = 0;
        for (int index = 0; index < mCells.size(); index++) {
            final Cell cell = mCells.get(index);
            final int distance =
                    snapInterface.getSnapToPixelDistance(this, mCells, size, cell, fittedSize);
            final int preferred =
                    MagneticSnapPolicy.preferCandidate(
                            displacement, nearestDistance, distance, velocityPxPerSec);
            if (preferred != nearestDistance) {
                nearestDistance = preferred;
                nearestIndex = index;
            }
        }
        if (mMaxFlingItems > 0) {
            return clampSnapAdjustmentToMaxFlingItems(
                    snapInterface, size, fittedSize, displacement, nearestIndex);
        }
        return drawingCoordinate((long) nearestDistance - (long) displacement);
    }

    private int clampSnapAdjustmentToMaxFlingItems(
            final SnapPositionInterface<Cell> snapInterface,
            final int size,
            final int fittedSize,
            final int displacement,
            final long rawCellIndex) {
        final int anchorIndex = findNearestCellIndex(snapInterface, size, fittedSize);
        final long minCell =
                Math.max(-((long) getCellsBeforeFirst()), (long) anchorIndex - mMaxFlingItems);
        final long maxCell =
                Math.min(
                        (long) (mCells.size() - 1) + (long) getCellsAfterLast(),
                        (long) anchorIndex + mMaxFlingItems);
        final long clampedCell = Math.max(minCell, Math.min(maxCell, rawCellIndex));
        return drawingCoordinate(
                targetDistanceForCellIndex(snapInterface, size, fittedSize, clampedCell)
                        - (long) displacement);
    }

    private int findNearestCellIndex(
            final SnapPositionInterface<Cell> snapInterface, final int size, final int fittedSize) {
        if (snapInterface == mSnapPositionInterface) {
            return getNearestCellIndexToSnapPosition(size, fittedSize);
        }
        int nearestIndex = 0;
        int nearestDistance =
                snapInterface.getCellSettleDistance(this, mCells, size, mCells.get(0), fittedSize);
        for (int index = 1; index < mCells.size(); index++) {
            final int candidateDistance =
                    snapInterface.getCellSettleDistance(
                            this, mCells, size, mCells.get(index), fittedSize);
            if (candidateDistance < nearestDistance) {
                nearestDistance = candidateDistance;
                nearestIndex = index;
            }
        }
        return nearestIndex;
    }

    private long targetDistanceForCellIndex(
            final SnapPositionInterface<Cell> snapInterface,
            final int size,
            final int fittedSize,
            final long cellIndex) {
        final int drawnCount = mCells.size();
        if (cellIndex >= 0L && cellIndex < drawnCount) {
            return snapInterface.getSnapToPixelDistance(
                    this, mCells, size, mCells.get((int) cellIndex), fittedSize);
        }
        final int cellSpacing = getCellSpacing();
        if (cellIndex < 0L) {
            final Cell firstCell = mCells.get(0);
            final int firstDistance =
                    snapInterface.getSnapToPixelDistance(this, mCells, size, firstCell, fittedSize);
            final long step = Math.max(0L, (long) getCellSize(firstCell) + (long) cellSpacing);
            return (long) firstDistance + (-cellIndex) * step;
        }
        final Cell lastCell = mCells.get(drawnCount - 1);
        final int lastDistance =
                snapInterface.getSnapToPixelDistance(this, mCells, size, lastCell, fittedSize);
        final long step = Math.max(0L, (long) getCellSize(lastCell) + (long) cellSpacing);
        final long extra = cellIndex - (drawnCount - 1L);
        return (long) lastDistance - extra * step;
    }

    private static long preferSnapCandidate(
            final long projectedOffset,
            final long firstCandidate,
            final long secondCandidate,
            final float velocityPxPerSec) {
        if (firstCandidate >= Integer.MIN_VALUE
                && firstCandidate <= Integer.MAX_VALUE
                && secondCandidate >= Integer.MIN_VALUE
                && secondCandidate <= Integer.MAX_VALUE
                && projectedOffset >= Integer.MIN_VALUE
                && projectedOffset <= Integer.MAX_VALUE) {
            return MagneticSnapPolicy.preferCandidate(
                    (int) projectedOffset,
                    (int) firstCandidate,
                    (int) secondCandidate,
                    velocityPxPerSec);
        }
        if (Float.isFinite(velocityPxPerSec) && velocityPxPerSec != 0f) {
            final boolean firstCompatible =
                    firstCandidate == 0L
                            || (double) firstCandidate * (double) velocityPxPerSec >= 0.0;
            final boolean secondCompatible =
                    secondCandidate == 0L
                            || (double) secondCandidate * (double) velocityPxPerSec >= 0.0;
            if (firstCompatible && !secondCompatible) {
                return firstCandidate;
            }
            if (secondCompatible && !firstCompatible) {
                return secondCandidate;
            }
        }
        final long firstDistance = Math.abs(firstCandidate - projectedOffset);
        final long secondDistance = Math.abs(secondCandidate - projectedOffset);
        if (firstDistance < secondDistance) {
            return firstCandidate;
        }
        if (secondDistance < firstDistance) {
            return secondCandidate;
        }
        if (Float.isFinite(velocityPxPerSec) && velocityPxPerSec != 0f) {
            return velocityPxPerSec > 0f
                    ? Math.max(firstCandidate, secondCandidate)
                    : Math.min(firstCandidate, secondCandidate);
        }
        final long firstFromOrigin = Math.abs(firstCandidate);
        final long secondFromOrigin = Math.abs(secondCandidate);
        if (firstFromOrigin < secondFromOrigin) {
            return firstCandidate;
        }
        if (secondFromOrigin < firstFromOrigin) {
            return secondCandidate;
        }
        return Math.min(firstCandidate, secondCandidate);
    }

    final int projectedScrollItem(final ViewGroup host, final int displacement) {
        if (mCells.isEmpty()) return INVALID_POSITION;
        if (displacement == 0) return currentScrollItem();
        return projectedSnap(host, displacement, true);
    }

    private int projectedSnap(
            final ViewGroup viewGroup, final int displacement, final boolean item) {
        final int size = getSizeInsidePadding(viewGroup);
        final int cellSpacing = getCellSpacing();
        final int fittedSize = mSnapPositionInterface.getFittedContentSize(this, mCells, size);
        final Cell firstCell = mCells.get(0);
        final Cell lastCell = mCells.get(mCells.size() - 1);
        final int firstDistance = getSnapToPixelDistance(size, firstCell, fittedSize);
        final int lastDistance = getSnapToPixelDistance(size, lastCell, fittedSize);

        if (mMaxFlingItems > 0) {
            final long rawCellIndex;
            if (displacement > firstDistance) {
                final long step = (long) getCellSize(firstCell) + (long) cellSpacing;
                final long steps =
                        step <= 0L
                                ? 0L
                                : getExtrapolationSteps(
                                        (long) displacement - (long) firstDistance,
                                        step,
                                        getCellsBeforeFirst());
                rawCellIndex = -steps;
            } else if (displacement < lastDistance) {
                final long step = (long) getCellSize(lastCell) + (long) cellSpacing;
                final long steps =
                        step <= 0L
                                ? 0L
                                : getExtrapolationSteps(
                                        (long) lastDistance - (long) displacement,
                                        step,
                                        getCellsAfterLast());
                rawCellIndex = (long) (mCells.size() - 1) + steps;
            } else {
                int nearestDistance = firstDistance;
                int nearestIndex = 0;
                for (int index = 0; index < mCells.size(); index++) {
                    final int distance =
                            getSnapToPixelDistance(size, mCells.get(index), fittedSize);
                    final boolean isNearer =
                            Math.abs((long) distance - (long) displacement)
                                    < Math.abs((long) nearestDistance - (long) displacement);
                    if (isNearer) {
                        nearestIndex = index;
                        nearestDistance = distance;
                    }
                }
                rawCellIndex = nearestIndex;
            }
            final int anchorIndex = getNearestCellIndexToSnapPosition(size, fittedSize);
            final long minCell =
                    Math.max(-((long) getCellsBeforeFirst()), (long) anchorIndex - mMaxFlingItems);
            final long maxCell =
                    Math.min(
                            (long) (mCells.size() - 1) + (long) getCellsAfterLast(),
                            (long) anchorIndex + mMaxFlingItems);
            final long clampedCell = Math.max(minCell, Math.min(maxCell, rawCellIndex));
            if (item) {
                if (clampedCell >= 0L && clampedCell < mCells.size()) {
                    return getRepresentativePosition(mCells.get((int) clampedCell));
                }
                return projectedPosition((long) mStartCellPosition + clampedCell);
            }
            final long targetDistance =
                    targetDistanceForCellIndex(
                            mSnapPositionInterface, size, fittedSize, clampedCell);
            return drawingCoordinate(targetDistance - (long) displacement);
        }

        if (displacement > firstDistance) {
            final long step = (long) getCellSize(firstCell) + (long) cellSpacing;
            if (step <= 0L) {
                return item
                        ? projectedPosition((long) mStartCellPosition)
                        : drawingCoordinate((long) firstDistance - (long) displacement);
            }
            final long distance = (long) displacement - (long) firstDistance;
            final long steps = getExtrapolationSteps(distance, step, getCellsBeforeFirst());
            if (item) return projectedPosition((long) mStartCellPosition - steps);
            final long target = (long) firstDistance + steps * step;
            return drawingCoordinate(target - (long) displacement);
        }

        if (displacement < lastDistance) {
            final long step = (long) getCellSize(lastCell) + (long) cellSpacing;
            if (step <= 0L) {
                return item
                        ? projectedPosition((long) mStartCellPosition + mCells.size() - 1L)
                        : drawingCoordinate((long) lastDistance - (long) displacement);
            }
            final long distance = (long) lastDistance - (long) displacement;
            final long steps = getExtrapolationSteps(distance, step, getCellsAfterLast());
            if (item)
                return projectedPosition((long) mStartCellPosition + mCells.size() - 1L + steps);
            final long target = (long) lastDistance - steps * step;
            return drawingCoordinate(target - (long) displacement);
        }

        int nearestDistance = firstDistance;
        Cell nearest = firstCell;
        for (final Cell cell : mCells) {
            final int distance = getSnapToPixelDistance(size, cell, fittedSize);
            final boolean isNearer =
                    Math.abs((long) distance - (long) displacement)
                            < Math.abs((long) nearestDistance - (long) displacement);
            if (isNearer) {
                nearest = cell;
                nearestDistance = distance;
            }
        }
        return item
                ? getRepresentativePosition(nearest)
                : drawingCoordinate((long) nearestDistance - (long) displacement);
    }

    private int projectedPosition(final long cell) {
        final int count = getCellCount();
        if (count == 0) return INVALID_POSITION;
        final int ordinal =
                isCircular()
                        ? (int) Math.floorMod(cell, (long) count)
                        : (int) Math.max(0L, Math.min(count - 1L, cell));
        return getFirstAdapterPositionInCell(ordinal);
    }

    private static long getExtrapolationSteps(
            final long distance, final long step, final int cellLimit) {
        if (step <= 0L || distance <= 0L || cellLimit <= 0) {
            return 0L;
        }
        final long quotient = distance / step;
        final long remainder = distance % step;
        final long rounded = remainder >= (step - remainder) ? quotient + 1L : quotient;
        return Math.min(rounded, (long) cellLimit);
    }

    private int getCellsBeforeFirst() {
        if (mLayoutManagerAttributes.isCircularScroll()) return Integer.MAX_VALUE;
        return mStartCellPosition;
    }

    private int getCellsAfterLast() {
        if (mLayoutManagerAttributes.isCircularScroll()) return Integer.MAX_VALUE;
        final int lastCellPosition = mStartCellPosition + mCells.size() - 1;
        return getCellCount() - 1 - lastCellPosition;
    }

    /**
     * Returns whether the adapter is non-empty and at least one cell is currently drawn.
     *
     * @return {@code true} when scrolling can target a drawn item
     */
    public boolean hasAScrollTarget() {
        final boolean adapterHasCells = getAdapterCount() > 0;
        final boolean cellsAreDrawn = !mCells.isEmpty();
        return adapterHasCells && cellsAreDrawn;
    }

    /**
     * Clamps {@code position} into {@code [0, getAdapterCount() - 1]}.
     *
     * @param position requested adapter position
     * @return clamped adapter position
     */
    public int clampToAdapter(final int position) {
        final int lastPosition = getAdapterCount() - 1;
        final int atMostTheLast = Math.min(position, lastPosition);
        return Math.max(atMostTheLast, 0);
    }

    /**
     * Returns whether the cell containing {@code position} is currently in {@link #mCells}.
     *
     * @param position adapter item position
     * @return {@code true} if drawn
     */
    public boolean isPositionDrawn(final int position) {
        if (mCells.isEmpty()) return false;
        final int cellPosition = getCellPosition(position);
        final long cellIndex = getCellIndexOf(cellPosition);
        return isDrawn(cellIndex);
    }

    private boolean isDrawn(final long cellIndex) {
        final boolean isBeforeTheFirstCell = cellIndex < 0;
        final boolean isAfterTheLastCell = cellIndex >= mCells.size();
        return !isBeforeTheFirstCell && !isAfterTheLastCell;
    }

    /**
     * Computes the signed scroll distance to reach {@code position}.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed scroll distance in pixels
     */
    public int getScrollToPositionDistance(final ViewGroup viewGroup, final int position) {
        final int size = getSizeInsidePadding(viewGroup);
        final int cellPosition = getCellPosition(position);
        final long cellIndex = getCellIndexOf(cellPosition);

        final boolean isDrawn = isDrawn(cellIndex);
        if (isDrawn) return getScrollDistanceToADrawnCell(size, cellIndex);

        final long way = getWayToAnUndrawnCell(size, cellIndex);
        return getScrollDistanceToAnUndrawnCell(size, way);
    }

    /**
     * Computes the maximum single-frame step toward {@code position} during a multi-frame seek.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed step limit in pixels
     */
    public int getSeekStepLimit(final ViewGroup viewGroup, final int position) {
        final int size = getSizeInsidePadding(viewGroup);
        final int cellPosition = getCellPosition(position);
        final long cellIndex = getCellIndexOf(cellPosition);

        final boolean isDrawn = isDrawn(cellIndex);
        if (isDrawn) return getScrollDistanceToADrawnCell(size, cellIndex);

        final long way = getWayToAnUndrawnCell(size, cellIndex);
        return getSeekStepLimitToAnUndrawnCell(viewGroup, size, way);
    }

    /**
     * Computes the initial seek distance including runway overshoot toward {@code position}.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed seek distance in pixels
     */
    public int getSeekDistance(final ViewGroup viewGroup, final int position) {
        final int distance = getScrollToPositionDistance(viewGroup, position);
        final int direction = Integer.signum(distance);
        final int runway = getSeekRunway(viewGroup);
        final int overshoot = direction * runway;
        return distance + overshoot;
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
        final boolean bounded = !isCircular() && mLayoutManagerAttributes.scrollWithinContent();
        mSeekLine = alignment == null ? null : alignment.strategy(bounded);
    }

    final void selectStableSeekTarget(final int position) {
        if (isSnapToPosition()
                && mLayoutManagerAttributes.selectOnSnap()
                && isPositionDrawn(position)) {
            selectPosition(position);
            reportTheSelectionAtRest();
        }
    }

    private int seekDistanceToCell(final int size, final Cell cell) {
        return mSeekLine == null
                ? getSnapToPixelDistance(size, cell)
                : mSeekLine.getSnapToPixelDistance(this, mCells, size, cell);
    }

    private int getScrollDistanceToADrawnCell(final int size, final long cellIndex) {
        final Cell cell = mCells.get((int) cellIndex);
        return seekDistanceToCell(size, cell);
    }

    private long getWayToAnUndrawnCell(final int size, final long cellIndex) {
        final boolean isCircularScroll = mLayoutManagerAttributes.isCircularScroll();
        if (isCircularScroll) return getShorterWayRound(size, cellIndex);
        return cellIndex;
    }

    private long getShorterWayRound(final int size, final long cellsForward) {
        final int cellCount = getCellCount();
        final long cellsBack = cellsForward - cellCount;
        final int forward = getScrollDistanceExtrapolatedAfterLast(size, cellsForward);
        final int back = getScrollDistanceExtrapolatedBeforeFirst(size, cellsBack);
        final boolean backIsShorter = Math.abs(back) < Math.abs(forward);
        if (backIsShorter) return cellsBack;
        return cellsForward;
    }

    private int getScrollDistanceToAnUndrawnCell(final int size, final long way) {
        final boolean isBeforeTheFirstCell = way < 0;
        if (isBeforeTheFirstCell) return getScrollDistanceExtrapolatedBeforeFirst(size, way);
        return getScrollDistanceExtrapolatedAfterLast(size, way);
    }

    private int getSeekStepLimitToAnUndrawnCell(
            final ViewGroup viewGroup, final int size, final long way) {
        final int distance = getScrollDistanceToAnUndrawnCell(size, way);
        final int keepsTheEdgeCellDrawn = getDistanceThatKeepsTheEdgeCellDrawn(viewGroup, way);
        return nearer(distance, keepsTheEdgeCellDrawn);
    }

    private int getDistanceThatKeepsTheEdgeCellDrawn(final ViewGroup viewGroup, final long way) {
        final boolean isBeforeTheFirstCell = way < 0;
        if (isBeforeTheFirstCell) return getDistanceThatKeepsTheFirstCellDrawn(viewGroup);
        return getDistanceThatKeepsTheLastCellDrawn();
    }

    private int getDistanceThatKeepsTheFirstCellDrawn(final ViewGroup viewGroup) {
        final Cell firstCell = mCells.get(0);
        final int firstStart = getCellStart(firstCell);
        final int viewSize = getViewGroupSize(viewGroup);
        return viewSize - firstStart;
    }

    private int getDistanceThatKeepsTheLastCellDrawn() {
        final int lastCellIndex = mCells.size() - 1;
        final Cell lastCell = mCells.get(lastCellIndex);
        final int lastEnd = getCellEnd(lastCell);
        return -lastEnd;
    }

    private static int nearer(final int distance, final int otherDistance) {
        final boolean theOtherIsNearer = Math.abs(otherDistance) < Math.abs(distance);
        if (theOtherIsNearer) return otherDistance;
        return distance;
    }

    private int getScrollDistanceExtrapolatedBeforeFirst(final int size, final long cellIndex) {
        final Cell firstCell = mCells.get(0);
        final int firstDistance = seekDistanceToCell(size, firstCell);
        final int firstStart = getCellStart(firstCell);
        final int targetStart = getCellStartAtIndex(cellIndex);
        final int stepsBack = firstStart - targetStart;
        return firstDistance + stepsBack;
    }

    private int getScrollDistanceExtrapolatedAfterLast(final int size, final long cellIndex) {
        final int lastCellIndex = mCells.size() - 1;
        final Cell lastCell = mCells.get(lastCellIndex);
        final int lastDistance = seekDistanceToCell(size, lastCell);
        final int lastStart = getCellStart(lastCell);
        final int targetStart = getCellStartAtIndex(cellIndex);
        final int stepsOn = lastStart - targetStart;
        return lastDistance + stepsOn;
    }

    private long getCellIndexOf(final int cellPosition) {
        final boolean isCircularScroll = mLayoutManagerAttributes.isCircularScroll();
        if (isCircularScroll) return getCircularCellIndexOf(cellPosition);
        return getLinearCellIndexOf(cellPosition);
    }

    private long getLinearCellIndexOf(final int cellPosition) {
        return (long) cellPosition - mStartCellPosition;
    }

    private long getCircularCellIndexOf(final int cellPosition) {
        final long cellCount = getCellCount();
        final long cellsAhead = (long) cellPosition - mStartCellPosition;
        return Math.floorMod(cellsAhead, cellCount);
    }

    /**
     * Computes the signed translation to snap the closest cell to the configured reading line.
     *
     * @param viewGroup host collection view
     * @return signed snap translation in pixels
     */
    public int snapTo(final ViewGroup viewGroup) {
        if (mPendingReveal != null || mHoldingReveal || hasPendingJump()) return 0;
        final boolean isSnapToPosition = isSnapToPosition();
        if (!isSnapToPosition) return 0;

        final int size = getSizeInsidePadding(viewGroup);

        if (hasExplicitReadingLine()) {
            final int breadth = isVerticalScroll() ? viewGroup.getWidth() : viewGroup.getHeight();
            final int paddedBreadth = breadth - getStartBreadthPadding() - getEndBreadthPadding();
            if (alignmentViewportChanged(size, paddedBreadth))
                rememberAlignmentTarget(mAlignmentSize);
        }
        if (mAlignmentTarget != INVALID_POSITION) return 0;
        if (mCells.isEmpty() || !hasConfiguredReadingLine()) return 0;
        final int fittedSize = mSnapPositionInterface.getFittedContentSize(this, mCells, size);
        final int nearestIndex = getNearestCellIndexToSnapPosition(size, fittedSize);
        final Cell nearestCell = mCells.get(nearestIndex);
        selectTheCellTheSnapLandsOn(size, nearestCell, fittedSize);
        return getSnapToPixelDistance(size, nearestCell, fittedSize);
    }

    private void selectTheCellTheSnapLandsOn(
            final int size, final Cell nearestCell, final int fittedSize) {
        final boolean selectOnSnap = mLayoutManagerAttributes.selectOnSnap();
        if (!selectOnSnap) return;

        final boolean isShared = isTheSnapPositionShared(size, fittedSize);
        if (isShared) return;

        selectFromCell(nearestCell);
    }

    private void selectFromCell(final Cell cell) {
        final int selectedPosition = getSelectedPosition();
        final int firstPosition = getFirstPositionInDrawnCell(cell);
        final int lastPosition = getLastPositionInDrawnCell(cell);
        final boolean selectionIsInCell =
                firstPosition <= selectedPosition && selectedPosition <= lastPosition;
        if (selectionIsInCell) return;
        if (usesViewportTiles()) selectPosition(getRepresentativePosition(cell));
        else setSelected(getView(cell));
    }

    private boolean isTheSnapPositionShared(final int size, final int fittedSize) {
        int cellsAtTheSnapPosition = 0;
        for (int cellIndex = 0; cellIndex < mCells.size(); cellIndex++) {
            final boolean isAtTheSnapPosition = isAtTheSnapPosition(size, cellIndex, fittedSize);
            if (isAtTheSnapPosition) cellsAtTheSnapPosition++;
        }
        return cellsAtTheSnapPosition > 1;
    }

    private boolean isAtTheSnapPosition(final int size, final int cellIndex, final int fittedSize) {
        final int settleDistance = getCellSettleDistance(size, cellIndex, fittedSize);
        final boolean settlesThere = settleDistance == 0;
        if (!settlesThere) return false;
        if (mAlignment != null) return true;

        final int distanceFromTheSnapPosition = getCellDistanceFromSnapPosition(size, cellIndex);
        return distanceFromTheSnapPosition == 0;
    }

    /** Delivers any pending selection callback once motion settles at rest. */
    public void reportTheSelectionAtRest() {
        mSelectedPositionManager.onViewsDrawn(this);
    }

    final void setItemTransitions(final ItemTransitions transitions) {
        mItemTransitions = transitions;
    }

    final void setPrependAnchorPolicy(@NonNull final PrependAnchorPolicy policy) {
        mPrependAnchorPolicy = Objects.requireNonNull(policy, "policy");
    }

    @NonNull
    final PrependAnchorPolicy getPrependAnchorPolicy() {
        return mPrependAnchorPolicy;
    }

    final void setOnPrependAnchorListener(@Nullable final OnPrependAnchorListener listener) {
        mOnPrependAnchorListener = listener;
    }

    @Override
    void onItemsUpdated(final AdapterUpdate update) {
        mWindowRetainedPendingHostSync = false;
        remapReveal(update);
        if (mTailFollow != null && update.changesStructure()) {
            mTailFollow.onChanged(update, isAFingerDown());
        }
        final int prependedCount = update.prependedCount();
        final boolean regroup =
                prependedCount > 0
                        ? onItemsPrependedGeometry(prependedCount)
                        : invalidateItemGeometry(
                                update.changedStart(),
                                update.changedEnd(),
                                update.changesStructure());
        if (isPassive()) {
            clearScene();
            mAdapterViewManager.updateBoundViews(update);
            notifySceneHost();
            return;
        }
        if (regroup) cancelGridMotion();
        if (update.changesStructure()) remapShelfFocus(update);
        if (mItemTransitions != null) mItemTransitions.beforeUpdate(update);
        final int generation = mAdapterViewManager.updateBoundViews(update);
        if (generation != mAdapterViewManager.bindingGeneration()) return;
        if (hasPendingJump()) {
            final long request = viewportRequest();
            final long selection = mSelectionRequest;
            if (selection == mResolvingSelectionRequest) return;
            remapPendingJump(update);
            if (generation != bindingGeneration()) return;
            if (hasPendingJump()) {
                if (isCurrentJump(request, selection)) remapSelection(update);
                applyPendingJump(mCellHost, false);
                mViewGroup.requestLayout();
                notifySceneHost();
                return;
            }
            // A reveal can cancel the jump after a callback selected in the updated data.
            if (!isSelectionRequestCurrent(selection)) mDeferredSelection = true;
        }
        if (regroup) {
            rebuildAfterUpdate(update, true);
        } else if (update.changesStructure()) {
            updateStructure(update);
        } else {
            bindChangedViews(update);
        }
        if (mItemTransitions != null && !mViewGroup.isLayoutRequested()) {
            mItemTransitions.finishWhenLaidOut();
        }
        notifySceneHost();
    }

    private void updateStructure(final AdapterUpdate update) {
        if (mPrependAnchorPolicy == PrependAnchorPolicy.PIN_TOP_IF_AT_TOP
                && isTopPrependUpdate(update)
                && isAnchorAtVeryTop()) {
            rebuildAfterUpdate(update, hasContiguousWindow() && !isCircular());
            return;
        }
        final int generation = mAdapterViewManager.bindingGeneration();
        final int startCell = retainedStartCell(update);
        if (generation != mAdapterViewManager.bindingGeneration()) return;
        if (startCell == INVALID_POSITION) {
            rebuildAfterUpdate(update, hasContiguousWindow() && !isCircular());
        } else {
            final int oldFirst =
                    mCells.isEmpty()
                            ? INVALID_POSITION
                            : getFirstPositionInDrawnCell(mCells.get(0));
            final int nextFirst =
                    oldFirst == INVALID_POSITION ? INVALID_POSITION : update.mapPosition(oldFirst);
            retainDrawnWindow(update, startCell);
            if (mPrependAnchorPolicy != PrependAnchorPolicy.DEFAULT
                    && isTopPrependUpdate(update)
                    && oldFirst != INVALID_POSITION
                    && nextFirst > oldFirst) {
                notifyItemsPrepended(nextFirst - oldFirst, 0);
            }
        }
    }

    private int retainedStartCell(final AdapterUpdate update) {
        if (mCells.isEmpty()
                || hasPinnedChildren()
                || isCircular()
                || this instanceof SpatialLayout) return INVALID_POSITION;
        final Cell first = mCells.get(0);
        if (getCellStart(first) > getStartSizePadding()) return INVALID_POSITION;
        final Cell last = mCells.get(mCells.size() - 1);
        final int viewportEnd =
                mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup) - getEndSizePadding();
        if (getCellEnd(last) < viewportEnd) return INVALID_POSITION;

        final int oldFirst = getFirstPositionInDrawnCell(first);
        final int nextFirst = update.mapPosition(oldFirst);
        if (nextFirst == INVALID_POSITION) return INVALID_POSITION;
        final int start = getCellPosition(nextFirst);
        if (start != mStartCellPosition && !canShiftDrawnCells()) return INVALID_POSITION;
        for (int index = 0; index < mCells.size(); index++) {
            if (!cellRetainsItsRows(mCells.get(index), start + index, update))
                return INVALID_POSITION;
        }
        return start;
    }

    /**
     * Lists and regular grids repeat the same geometry at every cell position.
     *
     * @return {@code true} when surviving drawn cells can shift to new cell ordinals in place
     */
    protected boolean canShiftDrawnCells() {
        return false;
    }

    private boolean cellRetainsItsRows(
            final Cell cell, final int cellPosition, final AdapterUpdate update) {
        final int start = getFirstAdapterPositionInCell(cellPosition);
        final int end = Math.min(getLastAdapterPositionInCell(cellPosition), getAdapterCount() - 1);
        final int count = getCellViewCount(cell);
        if (end - start + 1 != count) return false;
        for (int index = 0; index < count; index++) {
            final View view = getCellView(cell, index);
            final int position = start + index;
            if (update.mapPosition(getPosition(view)) != position) return false;
            if (update.payloadAt(position) != AdapterUpdate.UNCHANGED) return false;
            if (!mAdapterViewManager.hasCompatibleType(view, position)) return false;
        }
        return true;
    }

    private void retainDrawnWindow(final AdapterUpdate update, final int startCell) {
        mStartCellPosition = startCell;
        mAdapterViewManager.remapViewportPositions(update);
        if (mDrawnSelection != INVALID_POSITION)
            mDrawnSelection = update.mapPosition(mDrawnSelection);
        remapSelection(update);
        mSelectedPositionManager.onViewsDrawn(this);
        final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        syncBoundCacheViewport(0, viewportEnd);
        mWindowRetainedPendingHostSync = true;
    }

    private void bindChangedViews(final AdapterUpdate update) {
        if (hasContiguousWindow()) {
            bindChangedWindow(update);
            return;
        }
        final int count = mAdapterViewManager.viewportCount();
        for (int index = 0; index < count; index++) {
            if (!rebindChangedView(
                    update,
                    mAdapterViewManager.viewportViewAt(index),
                    mAdapterViewManager.viewportPositionAt(index))) return;
        }
    }

    private void bindChangedWindow(final AdapterUpdate update) {
        if (mCells.isEmpty()) return;
        final int first = getFirstPositionInDrawnCell(mCells.get(0));
        final int last = getLastPositionInDrawnCell(mCells.get(mCells.size() - 1));
        if (first <= last) {
            bindChangedRange(update, first, last + 1);
            return;
        }
        final int count = getAdapterCount();
        if (bindChangedRange(update, first, count)) {
            bindChangedRange(update, 0, last + 1);
        }
    }

    private boolean bindChangedRange(final AdapterUpdate update, final int first, final int end) {
        final int start = Math.max(first, update.changedStart());
        final int limit = Math.min(end, update.changedEnd());
        for (int position = start; position < limit; position++) {
            final int cellPosition = getCellPosition(position);
            final Cell cell = mCells.get((int) getCellIndexOf(cellPosition));
            final int tile = position - getFirstAdapterPositionInCell(cellPosition);
            final View view = getCellView(cell, tile);
            if (!rebindChangedView(update, view, position)) return false;
        }
        return true;
    }

    private boolean rebindChangedView(
            final AdapterUpdate update, final View view, final int position) {
        final Object payload = update.payloadAt(position);
        if (payload == AdapterUpdate.UNCHANGED) return true;
        final int generation = mAdapterViewManager.bindingGeneration();
        final boolean rebound = mAdapterViewManager.rebind(mViewGroup, view, position, payload);
        if (generation != mAdapterViewManager.bindingGeneration()) return false;
        if (!rebound) {
            rebuildAfterUpdate(update, false);
            return false;
        }
        view.invalidate();
        return true;
    }

    private void clearUpdateTargets() {
        mRuntimeAnchor = null;
        mUpdateAnchor = null;
        mFocusTarget = null;
        mFocusFallbackPosition = INVALID_POSITION;
        mFocusedInsideNestedShelf = false;
    }

    private void rememberUpdateTargets(final boolean fullRefresh) {
        if (mBindingReveal != null && mBindingReveal == mPendingReveal) return;
        if (mCells.isEmpty()) return;
        if (hasVariableCellMembership()) {
            rememberGridTargets();
            return;
        }
        final Cell first = mCells.get(0);
        final Cell anchor = fullRefresh ? stableRefreshAnchor(first) : first;
        mUpdateAnchor = anchorOf(anchor);
        mOffset = getCellStart(anchor);
        captureFocusRestoreState(UpdateTarget.forDrawnView(mViewGroup.getFocusedChild(), this));
    }

    private void captureFocusRestoreState(final UpdateTarget target) {
        mFocusTarget = target;
        final int pos = target != null ? target.getPosition() : INVALID_POSITION;
        mFocusFallbackPosition = pos;
        mFocusedDescendantId = focusedDescendantId();
        mFocusedInsideNestedShelf =
                pos != INVALID_POSITION
                        && findBoundNestedShelf(
                                        mViewGroup.getFocusedChild(), mViewGroup.findFocus())
                                != null;
    }

    private Cell stableRefreshAnchor(final Cell first) {
        final int size = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        final Cell reader = finiteReadingRow(size);
        if (reader == null || reader == first) return first;
        final Long id = getAnchorId(reader);
        if (id == null) return first;
        final int previous = getFirstPositionInDrawnCell(first);
        final int current = mAdapterViewManager.findStableId(getAnchorId(first), previous);
        if (current == INVALID_POSITION) return first;
        final int distance = getFirstPositionInDrawnCell(reader) - previous;
        return id.equals(stableIdAt(current + distance)) ? reader : first;
    }

    private UpdateTarget anchorOf(final Cell first) {
        return new UpdateTarget(getFirstPositionInDrawnCell(first), getAnchorId(first));
    }

    private int focusedDescendantId() {
        final View focused = mViewGroup.findFocus();
        return focused == null ? View.NO_ID : focused.getId();
    }

    private void rebuildAfterUpdate(final AdapterUpdate update, final boolean transferBindings) {
        final boolean trackPrepend =
                mPrependAnchorPolicy != PrependAnchorPolicy.DEFAULT
                        && (update == null || isTopPrependUpdate(update));
        final boolean wasAtVeryTop = trackPrepend && isAnchorAtVeryTop();
        final int previousLeadingEdge = trackPrepend ? currentLeadingAnchorEdge() : 0;
        rememberUpdateTargets(update == null);
        final int previousAnchorPos =
                trackPrepend && mUpdateAnchor != null
                        ? mUpdateAnchor.getPosition()
                        : INVALID_POSITION;
        final Long previousAnchorId =
                trackPrepend && mUpdateAnchor != null ? mUpdateAnchor.getId() : null;
        if (transferBindings || (mRuntimeAnchor != null && mRuntimeAnchor.mAccessibleRow != null)) {
            if (!regroupDrawnRows(update, transferBindings, false, false, INVALID_POSITION)) return;
        } else {
            releaseDrawnCells();
        }
        remapSelection(update);

        remapUpdateTargets(update);
        mAStopIsOwedToAJump = true;
        mViewGroup.requestLayout();

        if (trackPrepend && previousAnchorPos != INVALID_POSITION && mUpdateAnchor != null) {
            final int nextAnchorPos = mUpdateAnchor.getPosition();
            final boolean identitySurvived =
                    update != null
                            ? (update.mapPosition(previousAnchorPos) == nextAnchorPos)
                            : (previousAnchorId != null
                                    && previousAnchorId.equals(mUpdateAnchor.getId()));
            if (identitySurvived && nextAnchorPos > previousAnchorPos) {
                final int delta = nextAnchorPos - previousAnchorPos;
                if (mPrependAnchorPolicy == PrependAnchorPolicy.PIN_TOP_IF_AT_TOP && wasAtVeryTop) {
                    pinViewportToTopAfterPrepend(previousLeadingEdge);
                } else {
                    notifyItemsPrepended(delta, 0);
                }
            }
        }
    }

    private static boolean isTopPrependUpdate(final AdapterUpdate update) {
        return update.prependedCount() > 0;
    }

    private boolean isAnchorAtVeryTop() {
        final int startPadding = getStartSizePadding();
        if (!mCells.isEmpty()) {
            final Cell first = mCells.get(0);
            final int firstPos = getFirstPositionInDrawnCell(first);
            final int firstEdge =
                    this instanceof SpatialLayout
                            ? getPlacedSceneStart(first)
                            : getCellStart(first);
            return firstPos == 0 && firstEdge >= startPadding;
        }
        return mUpdateAnchor != null && mUpdateAnchor.getPosition() == 0 && mOffset >= startPadding;
    }

    private int currentLeadingAnchorEdge() {
        if (!mCells.isEmpty()) {
            final Cell first = mCells.get(0);
            return this instanceof SpatialLayout ? getPlacedSceneStart(first) : getCellStart(first);
        }
        return mOffset;
    }

    private void pinViewportToTopAfterPrepend(final int previousLeadingEdge) {
        final int startPadding = getStartSizePadding();
        mStartCellPosition = 0;
        mOffset =
                this instanceof SpatialLayout
                        ? startPadding
                        : Math.max(startPadding, previousLeadingEdge);
        mUpdateAnchor = new UpdateTarget(0, stableIdAt(0));
        mRuntimeAnchor = null;
        discardReflowAnchor();
    }

    private void notifyItemsPrepended(final int prependedCount, final int firstNewItemPosition) {
        final OnPrependAnchorListener listener = mOnPrependAnchorListener;
        if (listener != null && prependedCount > 0) {
            listener.onItemsPrepended(prependedCount, firstNewItemPosition);
        }
    }

    private boolean regroupDrawnRows(
            final AdapterUpdate update,
            final boolean transferBindings,
            final boolean retainJumpCache,
            final boolean temporaryDetach,
            final long discardBeforeCellIndex) {
        return regroupDrawnRows(
                update,
                transferBindings,
                retainJumpCache,
                temporaryDetach,
                discardBeforeCellIndex,
                INVALID_POSITION);
    }

    private boolean regroupDrawnRows(
            final AdapterUpdate update,
            final boolean transferBindings,
            final boolean retainJumpCache,
            final boolean temporaryDetach,
            final long discardBeforeCellIndex,
            final int adjacentJumpTarget) {
        if (mCellHost == null) return true;
        final AdapterViewHandler host = mCellHost;
        final int generation = mAdapterViewManager.bindingGeneration();
        if (retainJumpCache) {
            mAdapterViewManager.beginJump(
                    mAdapterViewManager.viewportCount(), true, adjacentJumpTarget);
        } else {
            mAdapterViewManager.finishJump();
        }
        if (!hasActiveHost(generation)) return false;
        final View serviceRow = mRuntimeAnchor == null ? null : mRuntimeAnchor.mAccessibleRow;
        final int retainedPosition =
                mAdapterViewManager.reflowPosition(
                        mViewGroup, serviceRow, update, !transferBindings);
        if (!hasActiveHost(generation)) return false;
        final View retained = retainedPosition == INVALID_POSITION ? null : serviceRow;
        if (retained != null || hasPinnedChildren() || getPinnedHeading() != null) {
            View pinned;
            while ((pinned = takePinnedChildForUpdate()) != null) {
                if (pinned != retained
                        && (!scrapRowForUpdate(
                                        host, pinned, update, generation, transferBindings, false)
                                || !hasActiveHost(generation))) {
                    recycleSupersededView(host, pinned, generation);
                    return false;
                }
            }
        }
        regroupPinnedChildren(retained);
        if (!hasActiveHost(generation)) return false;
        for (int cellIndex = mCells.size() - 1; cellIndex >= 0; cellIndex--) {
            if (cellIndex >= mCells.size()) {
                return false;
            }
            final Cell cell = mCells.remove(cellIndex);
            final boolean discardLeadingCell =
                    discardBeforeCellIndex > 0 && cellIndex < discardBeforeCellIndex;
            final boolean transferCellBindings = transferBindings && !discardLeadingCell;
            final boolean detachCellTemporarily = temporaryDetach && !discardLeadingCell;
            boolean superseded = false;
            for (int index = getCellViewCount(cell) - 1; index >= 0; index--) {
                final View view = getCellView(cell, index);
                if (view == retained) {
                    continue;
                }
                if (superseded) {
                    recycleSupersededView(host, view, generation);
                    continue;
                }
                if (!scrapRowForUpdate(
                                host,
                                view,
                                update,
                                generation,
                                transferCellBindings,
                                detachCellTemporarily)
                        || !hasActiveHost(generation)) {
                    recycleSupersededView(host, view, generation);
                    superseded = true;
                }
            }
            retireCell(cell);
            if (superseded) {
                return false;
            }
        }
        if (!hasActiveHost(generation)) {
            return false;
        }
        mCells.clear();
        mAdapterViewManager.clearAllInViewport();
        if (retained == null) mCellHost = null;
        else mAdapterViewManager.markInViewport(retained, retainedPosition);
        return true;
    }

    private boolean scrapRowForUpdate(
            final AdapterViewHandler host,
            final View view,
            final AdapterUpdate update,
            final int generation,
            final boolean transferBindings,
            final boolean temporaryDetach) {
        clearPressedView(view);
        final boolean rebound = transferBindings && rebindBeforeRegrouping(view, update);
        if (generation != mAdapterViewManager.bindingGeneration()) return false;
        final boolean canDetachTemporarily =
                temporaryDetach && transferBindings && mAdapterViewManager.canKeepBinding(view);
        if (canDetachTemporarily) {
            detachOrRemoveViewForLayout(host, view);
        } else {
            host.removeViewInAdapterView(view);
        }
        if (generation != mAdapterViewManager.bindingGeneration()) return false;
        if (transferBindings) mAdapterViewManager.scrapForUpdate(view, rebound ? null : update);
        else mAdapterViewManager.recycleOutgoing(view);
        return generation == mAdapterViewManager.bindingGeneration();
    }

    private boolean rebindBeforeRegrouping(final View view, final AdapterUpdate update) {
        if (update == null || update.changesStructure()) return false;
        final int position = getPosition(view);
        final Object payload = update.payloadAt(position);
        return payload != AdapterUpdate.UNCHANGED
                && mAdapterViewManager.rebind(mViewGroup, view, position, payload);
    }

    private Long selectedIdBoxed() {
        return mHasSelectedId ? mSelectedId : null;
    }

    private void remapSelection(final AdapterUpdate update) {
        if (mResolvingSelectionRequest == mSelectionRequest
                || (mDeferredReveal != null && mHasSelectedId)) return;
        if (!resolveSelection(mDeferredSelection ? null : update)) mDeferredSelection = true;
    }

    private boolean resolveSelection(final AdapterUpdate update) {
        final int swap = mAdapterViewManager.adapterSwapGeneration();
        final int previous = getSelectedPosition();
        final boolean hadId = mHasSelectedId;
        final long previousId = mSelectedId;
        final UpdateTarget selected = new UpdateTarget(previous, selectedIdBoxed());
        final boolean resolvingJump = update == null && hadId && hasPendingJump();
        final int generation = bindingGeneration();
        final boolean resolved;
        mResolvingSelectionRequest = update == null && mHasSelectedId ? mSelectionRequest : -1L;
        try {
            resolved = selected.apply(update, mAdapterViewManager, true);
        } finally {
            mResolvingSelectionRequest = -1L;
        }
        if (!mAdapterViewManager.isAdapterSwapCurrent(swap)
                || previous != getSelectedPosition()
                || selectionIdChanged(hadId, previousId)) return true;
        if (!resolved) return false;
        final Long id = selected.getId();
        if (resolvingJump && generation != bindingGeneration() && (id == null || id != previousId))
            return false;
        final int nextSelection = selected.getPosition();
        if (hasUndrawnSelection()) {
            mAlignmentTarget = nextSelection;
            if (nextSelection != INVALID_POSITION)
                mStartCellPosition = getCellPosition(nextSelection);
        }
        if (nextSelection == INVALID_POSITION && getSelectedPosition() != INVALID_POSITION) {
            clearMissingSelection();
        } else {
            final boolean hasId = id != null;
            final long nextId = hasId ? id : 0L;
            applySelection(nextSelection, hasId, nextId);
        }
        return true;
    }

    private void clearMissingSelection() {
        mDeferredSelection = false;
        mHasSelectedId = false;
        mSelectedId = 0L;
        mSelectedPositionManager.setSelectNothing();
    }

    private void remapUpdateTargets(final AdapterUpdate update) {
        if (mRuntimeAnchor != null) {
            mRuntimeAnchor.mItem.apply(update, mAdapterViewManager, true);
            if (mRuntimeAnchor.mHeading != null)
                mRuntimeAnchor.mHeading.apply(update, mAdapterViewManager, false);
        }
        if (mAdapterViewManager.isEmpty()) {
            clearUpdateTargets();
            mStartCellPosition = 0;
            mOffset = 0;
            mIsFirstLayout = true;
            return;
        }
        final UpdateTarget anchor = mUpdateAnchor;
        if (anchor != null) {
            anchor.apply(update, mAdapterViewManager, true);
            if (mUpdateAnchor != anchor) return;
            mStartCellPosition = getCellPosition(anchor.getPosition());
        }
        if (mFocusTarget != null && (mDeferredReveal == null || mFocusTarget.getId() == null)) {
            final int preUpdatePos = mFocusTarget.getPosition();
            mFocusTarget.apply(update, mAdapterViewManager, false);
            if (preUpdatePos != INVALID_POSITION
                    && mFocusTarget.getPosition() == INVALID_POSITION) {
                mFocusFallbackPosition = resolveRemovedFocusFallback(update, preUpdatePos);
            } else if (mFocusTarget.getPosition() != INVALID_POSITION) {
                mFocusFallbackPosition = mFocusTarget.getPosition();
            }
        }
    }

    private int resolveRemovedFocusFallback(final AdapterUpdate update, final int preUpdatePos) {
        final int count = getAdapterCount();
        if (count <= 0) return INVALID_POSITION;
        if (update != null) {
            final int start = update.changedStart();
            if (start > 0 && start - 1 < count && preUpdatePos >= start) {
                final Adapter adapter =
                        mViewGroup instanceof AbstractAdapterView
                                ? ((AbstractAdapterView<?, ?>) mViewGroup).getAdapter()
                                : null;
                if ((adapter instanceof SectionAdapter
                                && ((SectionAdapter) adapter).isCollapsedHeaderAt(start - 1))
                        || isCollectionHeading(start - 1)) {
                    return start - 1;
                }
            }
        }
        return Math.max(0, Math.min(preUpdatePos, count - 1));
    }

    private void restoreFocusAfterUpdate() {
        mRuntimeAnchor = null;
        if (mUpdateAnchor == null) return;
        mUpdateAnchor = null;
        final UpdateTarget focusTarget = mFocusTarget;
        final int fallbackPos = mFocusFallbackPosition;
        final boolean insideNestedShelf = mFocusedInsideNestedShelf;
        mFocusTarget = null;
        mFocusFallbackPosition = INVALID_POSITION;
        mFocusedInsideNestedShelf = false;
        if (focusTarget == null && fallbackPos == INVALID_POSITION) return;
        if (isBoundShelf() && !((AbstractAdapterView<?, ?>) mViewGroup).canRestoreShelfFocus())
            return;
        final int position = focusTarget != null ? focusTarget.getPosition() : INVALID_POSITION;
        View row = position != INVALID_POSITION ? getDrawnView(position) : null;
        boolean usedFallback = false;
        if (row == null) {
            if (fallbackPos == INVALID_POSITION) return;
            final View root = mViewGroup.getRootView();
            final View rootFocus = root != null ? root.findFocus() : null;
            if (rootFocus != null && !mViewGroup.hasFocus()) return;
            row = findNearestDrawnEnabledRow(fallbackPos);
            if (row == null) return;
            usedFallback = true;
        }
        if (usedFallback) {
            final AbstractAdapterView<?, ?> nested = findBoundNestedShelf(row, null);
            if (nested != null && nested.requestFocus()) return;
            row.requestFocus();
            return;
        }
        final View target =
                mFocusedDescendantId == View.NO_ID ? null : row.findViewById(mFocusedDescendantId);
        AbstractAdapterView<?, ?> nestedShelf = findBoundNestedShelf(row, target);
        if (nestedShelf == null && insideNestedShelf) {
            nestedShelf = findFirstBoundNestedShelf(row);
        }
        if (nestedShelf != null && nestedShelf.requestFocus()) {
            return;
        }
        if (target != null && target.requestFocus()) {
            return;
        }
        row.requestFocus();
    }

    private AbstractAdapterView<?, ?> findBoundNestedShelf(final View row, final View descendant) {
        if (row == null) return null;
        if (descendant != null) {
            View current = descendant;
            while (current != null) {
                if (current != mViewGroup
                        && current instanceof AbstractAdapterView
                        && ((AbstractAdapterView<?, ?>) current).shelfBinding() != null) {
                    return (AbstractAdapterView<?, ?>) current;
                }
                if (current == row) break;
                final ViewParent parent = current.getParent();
                current = parent instanceof View ? (View) parent : null;
            }
        }
        if (row != mViewGroup
                && row instanceof AbstractAdapterView
                && ((AbstractAdapterView<?, ?>) row).shelfBinding() != null) {
            return (AbstractAdapterView<?, ?>) row;
        }
        return null;
    }

    private AbstractAdapterView<?, ?> findFirstBoundNestedShelf(final View view) {
        if (view == null) return null;
        if (view != mViewGroup
                && view instanceof AbstractAdapterView
                && ((AbstractAdapterView<?, ?>) view).shelfBinding() != null) {
            return (AbstractAdapterView<?, ?>) view;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                final AbstractAdapterView<?, ?> found =
                        findFirstBoundNestedShelf(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private View findNearestDrawnEnabledRow(final int preferredPosition) {
        if (mCells.isEmpty()) return null;
        final AbstractAdapterView<?, ?> host =
                mViewGroup instanceof AbstractAdapterView
                        ? (AbstractAdapterView<?, ?>) mViewGroup
                        : null;
        final int start = getStartSizePadding();
        final int end = start + getSizeInsidePadding(mViewGroup);
        View bestVisible = null;
        int bestVisibleDist = Integer.MAX_VALUE;
        int bestVisiblePos = Integer.MAX_VALUE;
        View bestAny = null;
        int bestAnyDist = Integer.MAX_VALUE;
        int bestAnyPos = Integer.MAX_VALUE;
        final int count = mViewGroup.getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = mViewGroup.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            final int pos = getPosition(child);
            if (pos == INVALID_POSITION) continue;
            if (host != null && !host.isItemEnabled(child, pos)) continue;
            final int dist = Math.abs(pos - preferredPosition);
            final int childStart = mScrollDirectionManager.getViewStart(child);
            final int childEnd = mScrollDirectionManager.getViewEnd(child);
            final boolean visible = childEnd > start && childStart < end;
            if (visible) {
                if (dist < bestVisibleDist || (dist == bestVisibleDist && pos < bestVisiblePos)) {
                    bestVisible = child;
                    bestVisibleDist = dist;
                    bestVisiblePos = pos;
                }
            } else if (dist < bestAnyDist || (dist == bestAnyDist && pos < bestAnyPos)) {
                bestAny = child;
                bestAnyDist = dist;
                bestAnyPos = pos;
            }
        }
        return bestVisible != null ? bestVisible : bestAny;
    }

    final boolean selectPosition(final int position) {
        final long request = ++mSelectionRequest;
        return selectPosition(position, request);
    }

    private boolean selectAndCheckRequest(final int position, final long viewport) {
        final long request = ++mSelectionRequest;
        selectPosition(position, request);
        return isSelectionRequestCurrent(request) && viewport == viewportRequest();
    }

    private boolean selectPosition(final int position, final long request) {
        final int swap = mAdapterViewManager.adapterSwapGeneration();
        final boolean hasNextId = hasStableIdAt(position);
        final long nextId = hasNextId ? stableIdValueAt(position) : 0L;
        return isSelectionRequestCurrent(request)
                && mAdapterViewManager.isAdapterSwapCurrent(swap)
                && applySelection(position, hasNextId, nextId);
    }

    private boolean isSelectionRequestCurrent(final long request) {
        return request == mSelectionRequest;
    }

    private boolean selectionIdChanged(final boolean hasId, final long id) {
        return hasId != mHasSelectedId || (hasId && id != mSelectedId);
    }

    private boolean applySelection(final int position, final boolean hasNextId, final long nextId) {
        final boolean identityChanged = selectionIdChanged(hasNextId, nextId);
        mDeferredSelection = false;
        mHasSelectedId = hasNextId;
        mSelectedId = nextId;
        return mSelectedPositionManager.setSelectedPosition(position, identityChanged);
    }

    @Override
    protected void onDataSetChanged() {
        clearPressedView();
        remapReveal(null);
        if (mTailFollow != null) mTailFollow.onChanged(null, isAFingerDown());
        remapShelfFocus(null);
        invalidatePixelIndex();
        if (isPassive()) clearScene();
        mAdapterViewManager.invalidateBoundViews();
        notifySceneHost();
        if (isPassive()) return;
        syncPendingLandingZone();
        if (mBindingSelection && mAlignmentTarget != INVALID_POSITION) {
            // A stable ID lookup may replace the adapter. Wait for observer delivery to finish.
            if (hasPendingJump()) {
                mAlignmentTarget = mPendingJumpPosition;
                clearPendingJump();
            }
            mDeferredSelection = true;
            releaseDrawnCells();
            return;
        }
        if (hasPendingJump()) {
            if (mResolvingSelectionRequest == mSelectionRequest) return;
            final boolean followsSelection =
                    mPendingJumpHasId
                            && !selectionIdChanged(true, mPendingJumpId)
                            && !mAdapterViewManager.isEmpty();
            if (followsSelection) {
                if (!remapSelectedJump()) return;
            } else {
                remapPendingJump(null);
            }
            if (hasPendingJump()) {
                if (hasVariableCellMembership()) {
                    cancelGridMotion();
                }
                if (!followsSelection) remapSelection(null);
                applyPendingJump(mCellHost, false);
                mViewGroup.requestLayout();
                return;
            }
        }
        if (hasVariableCellMembership()) cancelGridMotion();
        if (mAdapterViewManager.hasStableIds() || hasVariableCellMembership()) {
            rebuildAfterUpdate(null, false);
            return;
        }
        onPositionsChanged();
    }

    private void onPositionsChanged() {
        if (mAdapterViewManager.isEmpty()) {
            mStartCellPosition = 0;
            mOffset = 0;
            mSelectedPositionManager.setSelectNothing();

            releaseDrawnCells();

            mAStopIsOwedToAJump = true;
            return;
        }

        final int adapterCount = mAdapterViewManager.getAdapterCount();
        final int lastItemIndex = adapterCount - 1;
        if (getSelectedPosition() > lastItemIndex) selectPosition(lastItemIndex);

        final int size = getSizeInsidePadding(mViewGroup);
        final Cell nearestCell = getNearestCellToSnapPosition(size);
        final int positionOfNearestView =
                nearestCell == null ? INVALID_POSITION : getRepresentativePosition(nearestCell);

        if (positionOfNearestView == INVALID_POSITION) return;

        int incomingPosition = positionOfNearestView;
        if (positionOfNearestView > lastItemIndex) incomingPosition = lastItemIndex;

        if (incomingPosition != INVALID_POSITION) {
            jumpToPosition(mCellHost, incomingPosition, false, false);
            mAStopIsOwedToAJump = true;
        }
    }

    private int getRedrawOffset(final int position, final View outgoingView) {
        if (!mSnapPositionInterface.needsIncomingViewForRedrawOffset()) {
            return mSnapPositionInterface.getRedrawOffset(
                    mScrollDirectionManager, null, outgoingView);
        }
        final View drawn = getViewForPosition(position);
        if (drawn != null) {
            return mSnapPositionInterface.getRedrawOffset(
                    mScrollDirectionManager, drawn, outgoingView);
        }

        final int widthMeasureSpec = getChildWidthMeasureSpec(position);
        final int heightMeasureSpec = getChildHeightMeasureSpec(position);
        final View probe =
                mAdapterViewManager.getView(
                        mViewGroup, position, widthMeasureSpec, heightMeasureSpec);
        final int offset =
                mSnapPositionInterface.getRedrawOffset(
                        mScrollDirectionManager, probe, outgoingView);
        mAdapterViewManager.keepJumpTarget(probe);
        return offset;
    }

    /**
     * Builds the width {@link android.view.View.MeasureSpec} for the child at {@code position}.
     *
     * @param position adapter item position
     * @return child width measure specification
     */
    public int getChildWidthMeasureSpec(final int position) {
        final int size = getChildWidthMeasureSpecSize(position);
        final int mode = getChildWidthMeasureSpecMode();
        return View.MeasureSpec.makeMeasureSpec(size, mode);
    }

    /**
     * Builds the height {@link android.view.View.MeasureSpec} for the child at {@code position}.
     *
     * @param position adapter item position
     * @return child height measure specification
     */
    public int getChildHeightMeasureSpec(final int position) {
        final int size = getChildHeightMeasureSpecSize(position);
        final int mode = getChildHeightMeasureSpecMode();
        return View.MeasureSpec.makeMeasureSpec(size, mode);
    }

    private View getDrawnView(final int position) {
        return getViewForPosition(position);
    }

    final boolean requestReveal(final int requested, final Integer edge) {
        clearPendingJump();
        final long request = ++mRevealRequest;
        final long selection = mSelectionRequest;
        final int generation = bindingGeneration();
        final int count = getAdapterCount();
        if (count == 0) return false;
        final int position = getSelectionPosition(requested, count);
        final Long id = stableIdAt(position);
        if (request != viewportRequest()
                || !isSelectionRequestCurrent(selection)
                || generation != bindingGeneration()) return false;
        mRetryReveal = false;
        mPendingReveal = new UpdateTarget(position, id);
        mRevealPrepared = false;
        mRevealEdge = edge;
        syncPendingLandingZone();
        return true;
    }

    final long viewportRequest() {
        return mRevealRequest;
    }

    final void holdViewport() {
        clearReveal(this);
        clearPendingJump();
        if (mTailFollow != null) mTailFollow.consume();
        mHoldingReveal = true;
        mHeldCell = null;
        mAStopIsOwedToAJump = false;
        mAlignmentTarget = INVALID_POSITION;
    }

    private void syncPendingLandingZone() {
        if (hasPendingJump()) {
            mAdapterViewManager.setBoundCacheLandingZone(
                    mPendingJumpPosition, mPendingJumpPosition);
        } else if (mPendingReveal != null && !mRetryReveal) {
            final int revealPosition = mPendingReveal.getPosition();
            mAdapterViewManager.setBoundCacheLandingZone(revealPosition, revealPosition);
        } else if (mSettlingLandingFirst >= 0 && mSettlingLandingLast >= mSettlingLandingFirst) {
            mAdapterViewManager.setBoundCacheLandingZone(
                    mSettlingLandingFirst, mSettlingLandingLast);
        } else {
            mAdapterViewManager.clearBoundCacheLandingZone();
        }
    }

    final void cancelReveal() {
        discardReflowAnchor();
        clearReveal(this);
    }

    static void clearReveal(final LayoutManager<?> layout) {
        layout.mRevealRequest++;
        layout.mRetryReveal = false;
        layout.mPendingReveal = null;
        layout.mHoldingReveal = false;
        layout.syncPendingLandingZone();
    }

    private void remapReveal(final AdapterUpdate update) {
        final UpdateTarget target = mPendingReveal;
        if (target == null) return;
        if (mAdapterViewManager.isEmpty()) {
            clearReveal(this);
            return;
        }
        if (target == mResolvingReveal) return;
        if (update == null && target == mDeferredReveal) return;
        if (target == mBindingReveal && update == null && target.getId() != null) {
            mDeferredReveal = target;
            return;
        }
        final boolean needsLookup = mRetryReveal || target == mDeferredReveal;
        final AdapterUpdate change = needsLookup ? null : update;
        if (change == null && target.getId() != null) mResolvingReveal = target;
        final boolean resolved;
        try {
            resolved = target.apply(change, mAdapterViewManager, false);
        } finally {
            if (mResolvingReveal == target) mResolvingReveal = null;
        }
        if (mPendingReveal != target) return;
        mRetryReveal = !resolved;
        if (resolved && target.getPosition() == INVALID_POSITION) mPendingReveal = null;
        syncPendingLandingZone();
    }

    private void commitReveal() {
        mUpdateAnchor = mPendingReveal;
        mPendingReveal = null;
        syncPendingLandingZone();
    }

    private int prepareReveal(final int size) {
        final int start = getStartSizePadding();
        final int end = size - getEndSizePadding();
        if (start >= end) return 0;
        discardReflowAnchor();
        final UpdateTarget target = mPendingReveal;
        final int position = target.getPosition();
        final View drawn = getViewForPosition(position);
        mHeldCell = null;
        mAStopIsOwedToAJump = false;
        mAlignmentTarget = INVALID_POSITION;
        mHoldingReveal = true;
        final Integer edge = mRevealEdge;
        if (drawn != null && edge == null) {
            mPendingReveal = null;
            syncPendingLandingZone();
            return drawnRevealDisplacement(drawn, start, end);
        }
        final int generation = bindingGeneration();
        final View focused = mRevealPrepared ? null : mViewGroup.getFocusedChild();
        final UpdateTarget focus =
                focused == null ? null : UpdateTarget.forDrawnView(focused, this);
        final int descendant = focused == null ? View.NO_ID : focusedDescendantId();
        int cell = getCellPosition(position);
        long offset;
        if (edge == null) offset = revealCellStart(position);
        else if (mScrollDirectionManager.reversed() && !(this instanceof SpatialLayout)) {
            offset = (long) end - edge - itemEndInCell(position);
        } else offset = cellStartForEdge(position, edge);
        if (edge != null
                && !(this instanceof SpatialLayout)
                && (offset < 0 || offset >= size)
                && preparePixelIndex()
                && hasFastTotalExtent()
                && generation == bindingGeneration()) {
            final int count = getCellCount();
            final long length = getIndexedCellStart(count);
            final long cellStart =
                    length > 0L && measuredIndexIsValid() && generation == bindingGeneration()
                            ? getIndexedCellStart(cell)
                            : -1L;
            if (length > 0L
                    && cellStart >= 0L
                    && measuredIndexIsValid()
                    && generation == bindingGeneration()) {
                final long destination = cellStart + start - offset;
                final long origin =
                        isCircular()
                                ? Math.floorMod(destination, length)
                                : Math.max(1L - (end - start), Math.min(length - 1, destination));
                final int found = findIndexedCell(origin + 1, count);
                final long foundStart =
                        found >= 0 && measuredIndexIsValid() && generation == bindingGeneration()
                                ? getIndexedCellStart(found)
                                : -1L;
                if (found >= 0
                        && foundStart >= 0L
                        && measuredIndexIsValid()
                        && generation == bindingGeneration()) {
                    cell = found;
                    offset = foundStart + start - origin;
                }
            }
        }
        final boolean overlapReveal = getViewForPosition(position) != null;
        final int nextOffset = drawingCoordinate(offset);
        final long targetCellIndex = overlapReveal ? getCellIndexOf(cell) : INVALID_POSITION;
        final boolean canDiscardLeading =
                overlapReveal
                        && nextOffset <= 0
                        && targetCellIndex > 0
                        && !hasPinnedChildren()
                        && getPinnedHeading() == null
                        && (!isCircular() || getCellCount() > mCells.size());
        final long discardBeforeCellIndex = canDiscardLeading ? targetCellIndex : INVALID_POSITION;
        final int adjacentJumpTarget =
                overlapReveal ? INVALID_POSITION : adjacentJumpTargetPosition(position);
        if (generation != bindingGeneration()
                || mPendingReveal != target
                || !regroupDrawnRows(
                        null,
                        overlapReveal,
                        true,
                        overlapReveal,
                        discardBeforeCellIndex,
                        adjacentJumpTarget)
                || mPendingReveal != target) {
            postRequestLayout();
            return 0;
        }
        mRuntimeAnchor = null;
        mUpdateAnchor = null;
        if (!mRevealPrepared) {
            mRevealPrepared = true;
            mFocusTarget = focus;
            mFocusedDescendantId = descendant;
        }
        mStartCellPosition = cell;
        mOffset = nextOffset;
        mIsFirstLayout = false;
        return 0;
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
        return mPendingJumpPosition != INVALID_POSITION;
    }

    final void clearPendingJump() {
        mPendingJumpPosition = INVALID_POSITION;
        mPendingJumpId = 0L;
        mPendingJumpHasId = false;
        mPendingJumpBindingsCurrent = false;
        mPendingJumpHost = null;
        syncPendingLandingZone();
    }

    private boolean isCurrentJump(final long request, final long selection) {
        return request == viewportRequest()
                && isSelectionRequestCurrent(selection)
                && hasPendingJump();
    }

    private void schedulePendingJump(
            final int position,
            final boolean bindingsAreCurrent,
            final AdapterViewHandler adapterViewHandler) {
        final long request = viewportRequest();
        final long selection = mSelectionRequest;
        mPendingJumpPosition = position;
        final boolean hasId = hasStableIdAt(position);
        if (!isCurrentJump(request, selection)) return;
        mPendingJumpHasId = hasId;
        final long id = hasId ? stableIdValueAt(position) : 0L;
        if (!isCurrentJump(request, selection)) return;
        mPendingJumpId = id;
        mPendingJumpBindingsCurrent = bindingsAreCurrent;
        mPendingJumpHost = adapterViewHandler;
        syncPendingLandingZone();
    }

    private boolean remapSelectedJump() {
        final long request = viewportRequest();
        final long selection = mSelectionRequest;
        remapSelection(null);
        if (isSelectionRequestCurrent(selection) && mDeferredSelection) remapSelection(null);
        if (!isSelectionRequestCurrent(selection)) return false;
        if (mDeferredSelection) {
            deferSelectedJump(request, selection);
            return false;
        }
        if (!isCurrentJump(request, selection)) return false;
        mPendingJumpPosition = getSelectedPosition();
        mPendingJumpBindingsCurrent = false;
        if (!hasPendingJump()) clearPendingJump();
        return true;
    }

    private void deferSelectedJump(final long request, final long selection) {
        final int generation = bindingGeneration();
        final int last = getAdapterCount() - 1;
        if (generation != bindingGeneration() || !isSelectionRequestCurrent(selection)) return;
        final int position = Math.min(getSelectedPosition(), last);
        if (position == INVALID_POSITION) clearMissingSelection();
        else mSelectedPositionManager.setSelectedPosition(position);
        if (!isCurrentJump(request, selection)) return;
        mAlignmentTarget = position;
        clearPendingJump();
        releaseDrawnCells();
        mViewGroup.requestLayout();
    }

    private void remapPendingJump(final AdapterUpdate update) {
        if (!hasPendingJump()) {
            return;
        }
        if (mAdapterViewManager.isEmpty()) {
            clearPendingJump();
            return;
        }
        final long request = viewportRequest();
        final long selection = mSelectionRequest;
        final int previous = mPendingJumpPosition;
        final int mapped;
        if (update != null) {
            mapped = update.mapPosition(previous);
        } else if (mPendingJumpHasId && mAdapterViewManager.hasStableIds()) {
            mapped = mAdapterViewManager.findStableIdPrimitive(mPendingJumpId, previous);
        } else {
            mapped = previous < getAdapterCount() ? previous : INVALID_POSITION;
        }
        if (!isCurrentJump(request, selection)) return;
        final int nextPosition = mapped == INVALID_POSITION ? clampToAdapter(previous) : mapped;
        schedulePendingJump(nextPosition, false, mPendingJumpHost);
    }

    private void applyPendingJump(
            final AdapterViewHandler adapterViewHandler, final boolean insideLayout) {
        final int requestedPosition = mPendingJumpPosition;
        final boolean bindingsAreCurrent = mPendingJumpBindingsCurrent;
        final AdapterViewHandler jumpHost =
                adapterViewHandler != null ? adapterViewHandler : mPendingJumpHost;
        clearPendingJump();
        final int adapterCount = getAdapterCount();
        if (adapterCount == 0) {
            return;
        }
        final int position = getSelectionPosition(requestedPosition, adapterCount);
        mAdapterViewManager.setBoundCacheLandingZone(position, position);
        try {
            if (this instanceof SpatialLayout) {
                if (!isPositionDrawn(position)) {
                    discardReflowAnchor();
                    bringCellIntoLayout(position);
                    mUpdateAnchor = new UpdateTarget(position, stableIdAt(position));
                    mFocusTarget = null;
                    mIsFirstLayout = false;
                    mAStopIsOwedToAJump = true;
                }
                return;
            }
            if (!insideLayout && AdapterViewManager.rows(mAdapterViewManager) != null) {
                mAdapterViewManager.beginSceneBindings();
                try {
                    jumpToPosition(jumpHost, position, bindingsAreCurrent, false);
                } catch (final AdapterViewManager.StaleSceneBinding changed) {
                    return;
                } finally {
                    mAdapterViewManager.endSceneBindings();
                }
            } else {
                jumpToPosition(jumpHost, position, bindingsAreCurrent, insideLayout);
            }
            mAStopIsOwedToAJump = true;
        } finally {
            syncPendingLandingZone();
        }
    }

    private void detachOrRemoveOutgoingView(
            final AdapterViewHandler host, final View view, final boolean keepTemporarily) {
        clearPressedView(view);
        if (keepTemporarily
                && mAdapterViewManager.isInLayoutPass()
                && !view.hasFocus()
                && !hasAccessibilityFocus(view)) {
            detachOrRemoveViewForLayout(host, view);
            return;
        }
        host.removeViewInAdapterView(view);
    }

    private void detachOrRemoveViewForLayout(final AdapterViewHandler host, final View view) {
        clearPressedView(view);
        if (host instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) host).detachViewForLayout(view);
            return;
        }
        host.removeViewInAdapterView(view);
    }

    private void finishDetachedViews() {
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup).finishDetachedViews();
        }
    }

    static final class HostSelection {
        private HostSelection() {}

        static long request(final LayoutManager<?> layout) {
            return layout.mSelectionRequest;
        }

        static void select(
                final LayoutManager<?> layout,
                final int position,
                final AdapterViewHandler host,
                final long viewport) {
            final long previous = layout.mHostSelectionViewport;
            layout.mHostSelectionViewport = viewport;
            try {
                layout.setSelected(position, host);
            } finally {
                layout.mHostSelectionViewport = previous;
            }
        }
    }

    private long viewportForSelection() {
        if (mHostSelectionViewport != -1L) {
            final long viewport = mHostSelectionViewport;
            mHostSelectionViewport = -1L;
            return viewport;
        }
        if (this instanceof SpatialLayout && (hasPendingReveal() || mHoldingReveal)) {
            cancelReveal();
        }
        return viewportRequest();
    }

    /**
     * Selects {@code requestedPosition} and schedules a viewport jump when snap mode is active.
     *
     * @param requestedPosition requested adapter position
     * @param adapterViewHandler host callback for recycling outgoing views during a jump
     */
    public void setSelected(
            final int requestedPosition, final AdapterViewHandler adapterViewHandler) {
        final long request = viewportForSelection();
        final long selection = mSelectionRequest;
        final int adapterCount = getAdapterCount();
        if (adapterCount == 0) return;
        final int position = getSelectionPosition(requestedPosition, adapterCount);
        if (!isSelectionRequestCurrent(selection)) return;
        if (this instanceof SpatialLayout) {
            if (!selectAndCheckRequest(position, request)) return;
            if (!isPositionDrawn(position)) {
                schedulePendingJump(position, true, adapterViewHandler);
            } else {
                clearPendingJump();
            }
            return;
        }
        final boolean isViewOnScreen =
                usesViewportTiles()
                        ? isPositionDrawn(position)
                        : getViewForPosition(position) != null;
        final boolean isSnapToPosition = isSnapToPosition();
        if (!isSnapToPosition) {
            clearPendingJump();
            if (!isViewOnScreen) return;
            if (request == viewportRequest() && adapterViewHandler == mViewGroup) cancelReveal();
            selectPosition(position);
            return;
        }

        if (!selectAndCheckRequest(position, request)) return;
        cancelReveal();
        mPendingRestore = null;
        schedulePendingJump(position, true, adapterViewHandler);
    }

    private int getSelectionPosition(final int requestedPosition, final int adapterCount) {
        if (mLayoutManagerAttributes.isCircularScroll()) {
            final int remainder = requestedPosition % adapterCount;
            if (remainder < 0) return remainder + adapterCount;
            return remainder;
        }
        return clampToAdapter(requestedPosition);
    }

    /**
     * Selects the adapter position currently bound to {@code view}.
     *
     * @param view drawn child view
     * @return {@code true} if the selected position changed
     */
    public boolean setSelected(final View view) {
        cancelReveal();
        clearPendingJump();
        final int position = getPosition(view);
        return selectPosition(position);
    }

    private void jumpToPosition(
            final AdapterViewHandler adapterViewHandler,
            final int position,
            final boolean bindingsAreCurrent,
            final boolean insideLayout) {
        final int size = getSizeInsidePadding(mViewGroup);

        if (hasExplicitReadingLine() || mCells.isEmpty()) {
            mAlignmentTarget = position;
            if (!isPositionDrawn(position)) {
                bringCellIntoLayout(position);
                mIsFirstLayout = false;
                if (savesItemPositionAnchor())
                    mUpdateAnchor = new UpdateTarget(position, stableIdAt(position));
            }
            return;
        }
        final Cell outgoingCell = getNearestCellToSnapPosition(size);
        if (outgoingCell != null && getRepresentativePosition(outgoingCell) != INVALID_POSITION) {
            mRuntimeAnchor = null;
            final boolean targetHasDrawnView = getViewForPosition(position) != null;
            final boolean sameWindow =
                    insideLayout
                            && bindingsAreCurrent
                            && targetHasDrawnView
                            && !hasPinnedChildren()
                            && getPinnedHeading() == null;
            final int adjacentJumpTarget =
                    !sameWindow && bindingsAreCurrent
                            ? adjacentJumpTargetPosition(position)
                            : INVALID_POSITION;
            mAdapterViewManager.beginJump(
                    mAdapterViewManager.viewportCount(), bindingsAreCurrent, adjacentJumpTarget);
            final int incomingCellOffset = getJumpCellOffset(position, outgoingCell);
            final int outgoingSnapDistance =
                    mSnapPositionInterface.getUnboundedSnapToPixelDistance(
                            this, size, outgoingCell);
            final int outgoingReachableSnapDistance = getSnapToPixelDistance(size, outgoingCell);
            final int heldShortOfTheSnapPoint =
                    outgoingSnapDistance - outgoingReachableSnapDistance;
            final int nextOffset = incomingCellOffset + heldShortOfTheSnapPoint;
            final int nextStartCell = getCellPosition(position);
            final long targetCellIndex =
                    sameWindow ? getCellIndexOf(nextStartCell) : INVALID_POSITION;

            mOffset = nextOffset;
            mStartCellPosition = nextStartCell;

            if (savesItemPositionAnchor()) {
                mUpdateAnchor = new UpdateTarget(position, stableIdAt(position));
                mFocusTarget = null;
            } else {
                mUpdateAnchor = null;
                mFocusTarget = null;
            }

            if (sameWindow) {
                recycleCellsForSameWindowJump(adapterViewHandler, targetCellIndex, nextOffset);
            } else {
                recycleCells(adapterViewHandler);
            }
        }
    }

    private int adjacentJumpTargetPosition(final int position) {
        if (mCells.isEmpty() || position < 0) {
            return INVALID_POSITION;
        }
        final int firstDrawn = getFirstPositionInDrawnCell(mCells.get(0));
        final int lastDrawn = getLastPositionInDrawnCell(mCells.get(mCells.size() - 1));
        if (firstDrawn == INVALID_POSITION || lastDrawn == INVALID_POSITION) {
            return INVALID_POSITION;
        }
        if (position == lastDrawn + 1
                || (position < firstDrawn
                        && firstDrawn - position <= mAdapterViewManager.boundCapacity())) {
            return position;
        }
        return INVALID_POSITION;
    }

    private void recycleCellsForSameWindowJump(
            final AdapterViewHandler adapterViewHandler,
            final long targetCellIndex,
            final int nextOffset) {
        releasePinnedChildren();
        final int generation = bindingGeneration();
        final boolean canDiscardLeading =
                nextOffset <= 0
                        && targetCellIndex >= 0
                        && (!isCircular() || getCellCount() > mCells.size());
        for (int cellIndex = mCells.size() - 1; cellIndex >= 0; cellIndex--) {
            if (generation != bindingGeneration() || cellIndex >= mCells.size()) {
                return;
            }
            final Cell cell = mCells.remove(cellIndex);
            final boolean cellKeptForSamePass = !canDiscardLeading || cellIndex >= targetCellIndex;
            for (int viewIndex = getCellViewCount(cell) - 1; viewIndex >= 0; viewIndex--) {
                final View view = getCellView(cell, viewIndex);
                final boolean sameGeneration = generation == bindingGeneration();
                final boolean keepForSamePass =
                        sameGeneration
                                && cellKeptForSamePass
                                && mAdapterViewManager.canKeepBinding(view);
                if (keepForSamePass) {
                    detachOrRemoveViewForLayout(adapterViewHandler, view);
                    if (generation == bindingGeneration()) {
                        mAdapterViewManager.scrapForUpdate(view, null);
                    } else {
                        recycleSupersededView(adapterViewHandler, view, generation);
                    }
                } else if (sameGeneration) {
                    detachOrRemoveOutgoingView(
                            adapterViewHandler, view, mAdapterViewManager.canCacheOutgoing(view));
                    if (generation == bindingGeneration()) {
                        mAdapterViewManager.recycleOutgoing(view);
                    } else {
                        recycleSupersededView(adapterViewHandler, view, generation);
                    }
                } else {
                    recycleSupersededView(adapterViewHandler, view, generation);
                }
            }
            retireCell(cell);
        }
        if (generation == bindingGeneration()) {
            mCells.clear();
            mAdapterViewManager.clearAllInViewport();
        }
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
        final RowMeasurement rows = AdapterViewManager.rows(mAdapterViewManager);
        final boolean grid = rows != null && rows.isGrid();
        if (grid || hasVariableCellMembership())
            return getRegroupedJumpOffset(position, outgoingCell, grid);
        final View outgoing = getView(outgoingCell);
        if (outgoing == null) {
            return getCellStart(outgoingCell);
        }
        final int inset = getViewStart(outgoing) - getCellStart(outgoingCell);
        return getRedrawOffset(position, outgoing) - inset;
    }

    private int getRegroupedJumpOffset(
            final int position, final Cell outgoing, final boolean grid) {
        final int start = getPlacedSceneStart(outgoing);
        final SnapPosition snap = getEffectiveSnapPosition();
        if (snap == SnapPosition.start || snap == SnapPosition.onScreen) return start;
        final int cellPosition = getCellPosition(position);
        final long index = getCellIndexOf(cellPosition);
        final int generation = bindingGeneration();
        final int outgoingSize = getCellSize(outgoing);
        final int incomingSize;
        if (isDrawn(index)) {
            final Cell incoming = mCells.get((int) index);
            if (grid) measure(incoming, mViewGroup);
            incomingSize = getCellSize(incoming);
        } else {
            incomingSize = measureScene(cellPosition, grid);
        }
        if (grid && generation != bindingGeneration())
            throw new AdapterViewManager.StaleSceneBinding();
        final int difference = outgoingSize - incomingSize;
        return start + (snap == SnapPosition.center ? difference / 2 : difference);
    }

    private void releaseDrawnCells() {
        clearPressedView();
        if (mCellHost == null) return;
        mAdapterViewManager.finishJump();
        if (isPassive()) {
            releasePinnedChildren();
            final AdapterViewHandler host = mCellHost;
            final int expectedBindingGen = bindingGeneration();
            while (!mCells.isEmpty()) {
                removePassiveCell(
                        host, mCells.remove(mCells.size() - 1), false, expectedBindingGen);
            }
        } else {
            recycleCells(mCellHost);
        }
        mCellHost = null;
    }

    private void recycleCells(final AdapterViewHandler adapterViewHandler) {
        releasePinnedChildren();
        final int generation = bindingGeneration();
        while (!mCells.isEmpty()) {
            if (generation != bindingGeneration()) {
                return;
            }
            final Cell cell = mCells.remove(mCells.size() - 1);
            for (int viewIndex = getCellViewCount(cell) - 1; viewIndex >= 0; viewIndex--) {
                final View view = getCellView(cell, viewIndex);
                if (generation == bindingGeneration()) {
                    detachOrRemoveOutgoingView(
                            adapterViewHandler, view, mAdapterViewManager.canCacheOutgoing(view));
                    if (generation == bindingGeneration()) {
                        mAdapterViewManager.recycleOutgoing(view);
                    } else {
                        recycleSupersededView(adapterViewHandler, view, generation);
                    }
                } else {
                    recycleSupersededView(adapterViewHandler, view, generation);
                }
            }
            retireCell(cell);
        }
        if (generation == bindingGeneration()) {
            mAdapterViewManager.clearAllInViewport();
        }
    }

    private void recycleSupersededView(
            final AdapterViewHandler host, final View view, final int generation) {
        clearPressedView(view);
        if (getCellContainingView(view) != null || view == getPinnedHeading()) {
            return;
        }
        if (view.getParent() == mViewGroup) {
            host.removeViewInAdapterView(view);
        }
        if (generation == bindingGeneration()) {
            mAdapterViewManager.recycleOutgoing(view);
        } else if (mAdapterViewManager.isAttached(view)) {
            if (mDetached) {
                mAdapterViewManager.discard(view);
            } else {
                mAdapterViewManager.recycle(view);
            }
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
        if (displacement < 0) {
            return Move.back;
        }

        if (displacement > 0) {
            return Move.forward;
        }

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
        return mAlignment != null || mLayoutManagerAttributes.isSnapToPosition();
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
        final int size = mScrollDirectionManager.getViewGroupSize(viewGroup);
        return size - getStartSizePadding() - getEndSizePadding();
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
        if (isPassive()) return new LayoutManagerState<>(parcelable, 0, 0);
        if (mPendingRestore != null) return mPendingRestore.withSuperState(parcelable);
        if (hasPendingJump()) {
            applyPendingJump(mCellHost, false);
        }
        if (!mAdapterViewManager.hasStableIds()
                && !savesItemPositionAnchor()
                && !hasUndrawnSelection()) {
            return new LayoutManagerState<>(parcelable, mOffset, savedStartCell());
        }
        return savedItemState(parcelable, false);
    }

    private boolean hasUndrawnSelection() {
        return mAlignmentTarget != INVALID_POSITION
                && mAlignmentTarget == getSelectedPosition()
                && mCells.isEmpty();
    }

    private int savedStartCell() {
        return mIsFirstLayout && mStackFromEnd ? INVALID_POSITION : mStartCellPosition;
    }

    final StableLayoutManagerState captureShelfState() {
        final Parcelable empty = View.BaseSavedState.EMPTY_STATE;
        if (mPendingRestore != null) return mPendingRestore.withSuperState(empty);
        if (hasPendingJump()) {
            applyPendingJump(mCellHost, false);
        }
        return savedItemState(empty, true);
    }

    final StableLayoutManagerState captureViewportState() {
        final Parcelable empty = View.BaseSavedState.EMPTY_STATE;
        if (mPendingRestore != null) return mPendingRestore.withSuperState(empty);
        if (hasPendingJump()) {
            applyPendingJump(mCellHost, false);
        }
        return savedItemState(empty, isBoundShelf());
    }

    private StableLayoutManagerState savedItemState(
            final Parcelable parcelable, final boolean shelf) {
        final boolean drawn = !mCells.isEmpty();
        final Cell first = drawn ? mCells.get(0) : null;
        final boolean adaptiveAnchor = drawn && savesItemPositionAnchor();
        final UpdateTarget visibleFocus = adaptiveAnchor ? visibleGridFocus() : null;
        final UpdateTarget focus;
        if (shelf) focus = mShelfFocus;
        else if (adaptiveAnchor) focus = focusToRestore(visibleFocus);
        else
            focus =
                    drawn
                            ? UpdateTarget.forDrawnView(mViewGroup.getFocusedChild(), this)
                            : mFocusTarget;
        final Cell anchorCell = adaptiveAnchor ? gridAnchorCell(visibleFocus) : first;
        final UpdateTarget anchor;
        if (adaptiveAnchor) anchor = gridAnchorOf(anchorCell, visibleFocus);
        else anchor = drawn ? anchorOf(anchorCell) : mUpdateAnchor;
        final int offset =
                adaptiveAnchor
                        ? getPlacedSceneStart(anchorCell)
                        : drawn ? getCellStart(anchorCell) : mOffset;
        final UpdateTarget selection = new UpdateTarget(getSelectedPosition(), selectedIdBoxed());
        final int descendantId =
                shelf ? mShelfDescendantId : drawn ? focusedDescendantId() : mFocusedDescendantId;
        if (hasUndrawnSelection()) {
            return StableLayoutManagerState.beforeLayout(
                    parcelable,
                    savedSnapOffset(),
                    mStartCellPosition,
                    selection,
                    focus,
                    descendantId);
        }
        return new StableLayoutManagerState(
                parcelable, offset, savedStartCell(), anchor, selection, focus, descendantId);
    }

    private void requestHostLayout() {
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup).requestLayoutForCollection();
        } else {
            mViewGroup.requestLayout();
        }
    }

    final void restoreShelfState(final StableLayoutManagerState state, final boolean restoreFocus) {
        discardReflowAnchor();
        clearPendingJump();
        clearShelfFocus();
        mRestoreShelfFocus = restoreFocus;
        mHeldCell = null;
        mAStopIsOwedToAJump = false;
        mAnimationDisplacement = 0;
        mFrameDisplacement = 0;
        mDrawnSelection = INVALID_POSITION;
        selectPosition(INVALID_POSITION);
        if (state == null) {
            releaseDrawnCells();
            clearUpdateTargets();
            mPendingRestore = null;
            mStartCellPosition = 0;
            mOffset = 0;
            mIsFirstLayout = true;
        } else {
            onRestoreInstanceState(state);
        }
        requestHostLayout();
    }

    final void retireShelfState() {
        mPendingRestore = null;
        mFocusTarget = null;
        clearShelfFocus();
    }

    final void restoreShelfFocus() {
        mRestoreShelfFocus = true;
        commitShelfFocus();
    }

    private void commitShelfFocus() {
        if (!mRestoreShelfFocus || mPendingRestore != null || mCells.isEmpty()) return;
        mRestoreShelfFocus = false;
        if (((AbstractAdapterView<?, ?>) mViewGroup).canRestoreShelfFocus()) {
            requestShelfFocus(View.FOCUS_FORWARD, null, null);
        }
    }

    private void clearShelfFocus() {
        mShelfFocus = null;
        mShelfDescendantId = View.NO_ID;
        mRestoreShelfFocus = false;
    }

    final void rememberShelfFocus(final View row, final View focused) {
        mShelfFocus = UpdateTarget.forDrawnView(row, this);
        mShelfDescendantId = focused.getId();
    }

    final boolean hasRememberedShelfFocus() {
        return mShelfFocus != null || mPendingRestore != null;
    }

    final boolean requestShelfFocus(
            final int direction, final Rect previous, final ListTabFocus tabs) {
        if (mPendingRestore != null) {
            mRestoreShelfFocus = true;
            if (mViewGroup instanceof AbstractAdapterView) {
                final ShelfStateStore.Binding binding =
                        ((AbstractAdapterView<?, ?>) mViewGroup).shelfBinding();
                if (binding != null) {
                    binding.store().focused((AbstractAdapterView<?, ?>) mViewGroup);
                }
            }
            return false;
        }
        if (mShelfFocus == null) return false;
        final int pos = mShelfFocus.getPosition();
        View row = getDrawnView(pos);
        boolean clamped = false;
        if (row == null && pos >= 0 && pos < getAdapterCount() && !mCells.isEmpty()) {
            if (tabs == null && mViewGroup instanceof AbstractAdapterView) {
                final AbstractAdapterView<?, ?> host = (AbstractAdapterView<?, ?>) mViewGroup;
                if (!host.isInLayout() && !host.isInCollectionLayoutPass()) {
                    final int step = adjacentFocusScrollDelta(host, pos);
                    if (step != 0) {
                        host.scrollForInput(step);
                    } else {
                        bringCellIntoLayout(pos);
                        host.scrollForInput(0);
                    }
                    row = getDrawnView(pos);
                }
            }
            if (row == null) {
                row = findNearestDrawnEnabledRow(pos);
                clamped = row != null;
            }
        }
        if (row == null) return false;
        final View target =
                clamped || mShelfDescendantId == View.NO_ID
                        ? null
                        : row.findViewById(mShelfDescendantId);
        if (tabs != null) return tabs.request(row, target, direction, previous);
        if (target != null && target.requestFocus(direction, previous)) return true;
        return row.requestFocus(direction, previous);
    }

    private boolean isBoundShelf() {
        return mViewGroup instanceof AbstractAdapterView
                && ((AbstractAdapterView<?, ?>) mViewGroup).shelfBinding() != null;
    }

    private void remapShelfFocus(final AdapterUpdate update) {
        if (mPendingRestore != null) return;
        if (isBoundShelf() && !mCells.isEmpty() && mAdapterViewManager.isEmpty()) {
            mPendingRestore = captureShelfState();
            mRestoreShelfFocus = ((AbstractAdapterView<?, ?>) mViewGroup).canRestoreShelfFocus();
            return;
        }
        resolveShelfFocus(update);
    }

    private void resolveShelfFocus(final AdapterUpdate update) {
        if (mShelfFocus == null) return;
        final boolean positional =
                update == null
                        && (mShelfFocus.getId() == null || !mAdapterViewManager.hasStableIds());
        mShelfFocus.apply(update, mAdapterViewManager, positional);
    }

    /**
     * Restores previously saved viewport anchor, selection, and focus state.
     *
     * @param parcelable saved state previously returned by {@link #onSaveInstanceState}
     */
    public void onRestoreInstanceState(final Parcelable parcelable) {
        if (isPassive() || !(parcelable instanceof LayoutManagerState)) return;
        discardReflowAnchor();
        clearPendingJump();
        mAlignmentTarget = INVALID_POSITION;
        mDeferredSelection = false;
        final LayoutManagerState<?> state = (LayoutManagerState<?>) parcelable;
        final boolean replacingDrawnRows = !mCells.isEmpty();
        releaseDrawnCells();
        clearUpdateTargets();
        restoreViewportStart(state);
        mPendingRestore =
                state instanceof StableLayoutManagerState ? (StableLayoutManagerState) state : null;
        if (replacingDrawnRows) requestHostLayout();
    }

    private int savedSnapOffset() {
        final int size = getSizeInsidePadding(mViewGroup);
        final int start = getStartSizePadding();
        if (size <= 0 || mLayoutCellCount <= 0) return start;
        final int extent = Math.round(mLayoutSize / mLayoutCellCount);
        if (extent <= 0 || extent > size) return start;
        final int snap =
                mSnapPositionInterface.getAbsoluteSnapPosition(this, size, extent, Move.none);
        return snap < start || snap >= size + start ? start : snap;
    }

    private void restoreViewportStart(final LayoutManagerState<?> state) {
        mOffset = state.getOffset();
        final int start = state.getStartCellPosition();
        mIsFirstLayout = start == INVALID_POSITION;
        mStartCellPosition = mIsFirstLayout || start < 0 ? 0 : start;
    }

    private void restoreSelection(final StableLayoutManagerState state) {
        final UpdateTarget selected = state.pendingSelection();
        final UpdateTarget focus = state.pendingFocus();
        final int swap = mAdapterViewManager.adapterSwapGeneration();
        final boolean focused = focus == null || focus.apply(null, mAdapterViewManager, false);
        final int generation = bindingGeneration();
        final boolean resolved =
                focused
                        && state == mPendingRestore
                        && mAdapterViewManager.isAdapterSwapCurrent(swap)
                        && selected.apply(null, mAdapterViewManager, true);
        if (!canFinishRestore(state, swap, generation, resolved)) return;
        final int cell = getCellPosition(selected.getPosition());
        if (!keepRestoreForCurrentAdapter(state, swap) || generation != bindingGeneration()) return;
        mPendingRestore = null;
        mAlignmentTarget = selected.getPosition();
        mStartCellPosition = cell;
        mIsFirstLayout = false;
        mOffset = getStartSizePadding();
        mUpdateAnchor = selected;
        if (isBoundShelf()) {
            mShelfFocus = focus;
            mShelfDescendantId = focus == null ? View.NO_ID : state.descendantId();
        } else {
            mFocusTarget = focus;
            mFocusedDescendantId = focus == null ? View.NO_ID : state.descendantId();
        }
        final Long id = selected.getId();
        applySelection(mAlignmentTarget, id != null, id == null ? 0L : id);
    }

    private void restoreWhenDataArrives() {
        final StableLayoutManagerState state = mPendingRestore;
        if (state == null) return;
        final int swap = mAdapterViewManager.adapterSwapGeneration();
        final boolean empty = mAdapterViewManager.isEmpty();
        if (!keepRestoreForCurrentAdapter(state, swap) || empty) return;
        if (state.alignsSelection()) {
            restoreSelection(state);
            return;
        }
        restoreDrawnState(state);
    }

    private void restoreDrawnState(final StableLayoutManagerState state) {
        final int swap = mAdapterViewManager.adapterSwapGeneration();
        final int generation = bindingGeneration();
        restoreViewportStart(state);
        mUpdateAnchor = state.anchor();
        mFocusTarget = state.focus();
        mFocusedDescendantId = state.descendantId();
        if (isBoundShelf()) {
            mShelfFocus = state.focus();
            mShelfDescendantId = state.descendantId();
            resolveShelfFocus(null);
            mFocusTarget = null;
        }
        final boolean positional = mUpdateAnchor != null && mUpdateAnchor.getId() == null;
        if (positional) {
            final int position = mUpdateAnchor.getPosition();
            final int count = getAdapterCount();
            if (!keepRestoreForCurrentAdapter(state, swap) || generation != bindingGeneration())
                return;
            final int last = count - 1;
            final int cell = getCellPosition(Math.min(position, last));
            if (!keepRestoreForCurrentAdapter(state, swap) || generation != bindingGeneration())
                return;
            mStartCellPosition = cell;
        } else {
            remapUpdateTargets(null);
        }
        final UpdateTarget selected = state.selection();
        final boolean resolved =
                selected == null
                        || (state == mPendingRestore
                                && mAdapterViewManager.isAdapterSwapCurrent(swap)
                                && selected.apply(null, mAdapterViewManager, true));
        if (!canFinishRestore(state, swap, generation, resolved)) return;
        mPendingRestore = null;
        if (selected == null) {
            selectPosition(INVALID_POSITION);
            return;
        }
        final Long id = selected.getId();
        applySelection(selected.getPosition(), id != null, id == null ? 0L : id);
    }

    private boolean canFinishRestore(
            final StableLayoutManagerState state,
            final int swap,
            final int generation,
            final boolean resolved) {
        if (!keepRestoreForCurrentAdapter(state, swap) || !resolved) return false;
        final boolean empty = mAdapterViewManager.isEmpty();
        return keepRestoreForCurrentAdapter(state, swap)
                && !empty
                && generation == bindingGeneration();
    }

    private boolean shouldRetryRestore() {
        final StableLayoutManagerState state = mPendingRestore;
        if (state == null) return false;
        final int swap = mAdapterViewManager.adapterSwapGeneration();
        final boolean empty = mAdapterViewManager.isEmpty();
        return keepRestoreForCurrentAdapter(state, swap) ? !empty : mPendingRestore != null;
    }

    private boolean keepRestoreForCurrentAdapter(
            final StableLayoutManagerState state, final int swap) {
        if (mPendingRestore != state) return false;
        if (mAdapterViewManager.isAdapterSwapCurrent(swap)) return true;
        mPendingRestore = null;
        return false;
    }

    final void clearPressedView() {
        mViewGroup.removeCallbacks(mUnsetPressedStateRunnable);
        final View pressed = mPressedView;
        if (pressed == null) {
            return;
        }
        mPressedView = null;
        pressed.setPressed(false);
    }

    final void clearPressedView(final View view) {
        if (view != null && view == mPressedView) {
            clearPressedView();
        }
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
        if (view == null) {
            return;
        }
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
        if (mAdapterViewManager.getAdapterCount() == 0
                || mCells.isEmpty()
                || mLayoutCellCount <= 0f) {
            return 0;
        }

        final float averageVisibleCellSize = mLayoutSize / mLayoutCellCount;
        final float totalCellCount = getCellCount();
        final float maxAverageCellSize = MAX / totalCellCount;
        if (averageVisibleCellSize < maxAverageCellSize) {
            return getViewGroupSize(mViewGroup);
        }

        final float ratio = mLayoutCellCount / totalCellCount;
        return MAX * ratio;
    }

    /**
     * Computes the total scrollbar range across all cells in the collection.
     *
     * @return scrollbar range in scroll units
     */
    public float getScrollBarRange() {
        if (mAdapterViewManager.getAdapterCount() == 0
                || mCells.isEmpty()
                || mLayoutCellCount <= 0f) {
            return 0;
        }

        final float averageVisibleCellSize = mLayoutSize / mLayoutCellCount;
        final float totalCellCount = getCellCount();
        final float maxAverageCellSize = MAX / totalCellCount;

        return Math.min(averageVisibleCellSize, maxAverageCellSize) * totalCellCount;
    }

    /**
     * Computes the current scrollbar thumb offset along the scroll range.
     *
     * @return scrollbar offset in scroll units
     */
    public float getScrollBarOffset() {
        if (mAdapterViewManager.getAdapterCount() == 0
                || mCells.isEmpty()
                || mLayoutCellCount <= 0f) {
            return 0;
        }

        final Cell cell = mCells.get(0);
        final float totalCellCount = getCellCount();
        final float averageVisibleCellSize = mLayoutSize / mLayoutCellCount;
        final float maxAverageCellSize = MAX / totalCellCount;
        final float startPosition = mStartCellPosition;
        final float offset = mOffset - getStartSizePadding();

        final float rawLogical;
        if (averageVisibleCellSize < maxAverageCellSize) {
            rawLogical = averageVisibleCellSize * startPosition - offset;
        } else {
            final float viewSize = Math.max(getCellSize(cell), 1);
            final float ratio = maxAverageCellSize / viewSize;
            rawLogical = maxAverageCellSize * startPosition - offset * ratio;
        }
        final float logical = Math.max(0f, rawLogical);
        return mScrollDirectionManager.reversed()
                ? Math.max(0f, getScrollBarRange() - getScrollBarExtent() - logical)
                : logical;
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

    private static final class ScheduledAction implements Runnable {
        private final LayoutManager<?> mLayoutManager;
        private final boolean mUnsetPressed;

        ScheduledAction(final LayoutManager<?> layoutManager, final boolean unsetPressed) {
            mLayoutManager = layoutManager;
            mUnsetPressed = unsetPressed;
        }

        @Override
        public void run() {
            if (mUnsetPressed) {
                mLayoutManager.clearPressedView();
            } else {
                mLayoutManager.mViewGroup.requestLayout();
            }
        }
    }
}
