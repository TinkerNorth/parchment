// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalInterface;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalSelector;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionInterface;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionSelector;

public abstract class LayoutManager<Cell> extends AdapterViewDataSetObserver {
    public static final int INVALID_POSITION = -1;
    private static final int NO_BREADTH = 0;
    private static final int NOT_WRAPPING = -1;

    private final Map<View, Integer> mPositions = new HashMap<View, Integer>();

    private SceneGeometry<Cell> mSceneGeometry;
    private PassiveWindow<Cell> mPassiveWindow;
    private boolean mSceneNeedsLayout;
    private boolean mSceneOrderChanged;
    private boolean mSceneIsolated;
    private int mSceneClipStart;
    private int mSceneClipEnd;
    private ItemTransitions mItemTransitions;
    private TailFollow<Cell> mTailFollow;
    private boolean mIsFirstLayout = true;
    private boolean mStackFromEnd, mReverseLayout, mUseLogicalDirection, mResolvingDirection;
    private UpdateTarget mPendingReveal;
    private Integer mRevealEdge;
    private long mRevealRequest;
    private boolean mHoldingReveal;
    private boolean mDetached;
    public float mLayoutSize;
    public float mLayoutCellCount;
    private final int MAX = Integer.MAX_VALUE / 2;
    private int mAnimationId = -1;
    private boolean mAnimationIsAGesture;
    private boolean mAStopIsOwedToAJump;
    private int mOffset = 0;
    private int mStartCellPosition;
    private int mNextCellOffset;
    private int mDrawnSelection = INVALID_POSITION;
    protected int mViewPageDistanceForward;
    protected int mViewPageDistanceBack;
    private int mAnimationDisplacement;
    private int mFrameDisplacement;
    private Cell mHeldCell;
    private AdapterViewHandler mCellHost;
    protected final ViewGroup mViewGroup;
    private final ScrollDirectionManager mScrollDirectionManager;

    protected final SelectedPositionManager mSelectedPositionManager;
    private AnimationStoppedListener mAnimationStoppedListener;
    private final LayoutManagerAttributes mLayoutManagerAttributes;

    protected final List<Cell> mCells = new ArrayList<Cell>();
    private SnapPositionInterface<Cell> mSnapPositionInterface;
    private SnapAlignment mAlignment;
    private SnapPositionInterface<Cell> mSeekLine;
    private boolean mAlignCircularItems;
    private int mAlignmentTarget = INVALID_POSITION;
    private int mAlignmentSize = -1;
    private int mAlignmentStartPadding;
    private int mAlignmentBreadth;
    private final PageIntervalInterface<Cell> mPageIntervalInterface;
    private View mPressedView;
    private Long mSelectedId;
    private UpdateTarget mUpdateAnchor;
    private RuntimeLayoutAnchor mRuntimeAnchor;
    private int mLastLayoutStartPadding;
    private StableLayoutManagerState mPendingRestore;
    private UpdateTarget mFocusTarget;
    private UpdateTarget mShelfFocus;
    private int mShelfDescendantId = View.NO_ID;
    private boolean mRestoreShelfFocus;
    private int mFocusedDescendantId;

    private int mWidthMeasureSpec;
    private int mHeightMeasureSpec;
    private int mMeasuredContentBreadth = NOT_WRAPPING;
    private final RequestLayoutRunnable mRequestLayoutRunnable;

    public LayoutManager(
            final ViewGroup viewGroup,
            final OnSelectedListener onSelectedListener,
            final AdapterViewManager adapterViewManager,
            final LayoutManagerAttributes layoutManagerAttributes) {
        super(adapterViewManager);
        mViewGroup = viewGroup;
        mRequestLayoutRunnable = new RequestLayoutRunnable(viewGroup);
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

    public int getSelectedPosition() {
        return mSelectedPositionManager.getSelectedPosition();
    }

    public int getWidthMeasureSpec() {
        return mWidthMeasureSpec;
    }

    public int getHeightMeasureSpec() {
        return mHeightMeasureSpec;
    }

    public int getCellSpacing() {
        final int cellSpacing = mLayoutManagerAttributes.getCellSpacing();
        return cellSpacing;
    }

    protected ViewGroup getViewGroup() {
        return mViewGroup;
    }

    protected int getViewStart(final View view) {
        return mScrollDirectionManager.getViewStart(view);
    }

    protected int getViewEnd(final View view) {
        return mScrollDirectionManager.getViewEnd(view);
    }

    protected int getViewSize(final View view) {
        return mScrollDirectionManager.getViewSize(view);
    }

    protected int getViewBreadth(final View view) {
        return mScrollDirectionManager.getViewBreadth(view);
    }

    @Override
    public void destroy() {
        invalidatePixelIndex();
        mDetached = true;
        if (!isPassive() && (mAdapterViewManager.hasStableIds() || hasVariableCellMembership()))
            rememberUpdateTargets(false);
        else clearUpdateTargets();
        releaseDrawnCells();
        mAdapterViewManager.detach();
        super.destroy();
        mAStopIsOwedToAJump = false;
        mViewGroup.removeCallbacks(mRequestLayoutRunnable);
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
    }

    public void replaceAdapter(final Adapter adapter) {
        cancelReveal();
        invalidatePixelIndex();
        clearUpdateTargets();
        releaseDrawnCells();
        mAdapterViewManager.setAdapter(adapter);
        if (mTailFollow != null) mTailFollow.reset();
        final int selectedPosition = getSelectedPosition();
        mSelectedId = mAdapterViewManager.stableIdAt(selectedPosition);
        if (mAdapterViewManager.isEmpty()) {
            mStartCellPosition = 0;
            mOffset = 0;
            mIsFirstLayout = true;
            if (selectedPosition != INVALID_POSITION) {
                mSelectedPositionManager.setSelectNothing();
            }
            return;
        }
        final int lastPosition = getAdapterCount() - 1;
        if (selectedPosition > lastPosition) {
            selectPosition(lastPosition);
        }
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

    protected long sceneHintGeneration() {
        return 0;
    }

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
        final int generation = mAdapterViewManager.bindingGeneration();
        final int first = getFirstAdapterPositionInCell(ordinal);
        final Cell probe = getLayoutCell(first);
        final int extent = getCellSize(probe);
        final int count = getCellViewCount(probe);
        for (int index = 0; index < count; index++) {
            mAdapterViewManager.recycleMeasured(getCellView(probe, index), generation);
        }
        return extent;
    }

    protected final boolean isPassive() {
        return mPassiveWindow != null;
    }

    final void setPassive(final boolean passive) {
        cancelReveal();
        if (mSceneGeometry != null) mSceneGeometry.reconfigured();
        releaseDrawnCells();
        mIsFirstLayout = true;
        mStartCellPosition = 0;
        mOffset = 0;
        mPassiveWindow = passive ? new PassiveWindow<>(this, sceneGeometry()) : null;
    }

    final void clearScene() {
        final boolean hadCells = !mCells.isEmpty();
        releaseDrawnCells();
        mLayoutCellCount = 0;
        mLayoutSize = 0;
        if (hadCells) mViewGroup.invalidate();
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
        final int padding = getStartSizePadding();
        final int clipStart = sceneClipStart();
        final int clipEnd = sceneClipEnd();
        final boolean clipModeChanged = mSceneIsolated != single;
        mSceneIsolated = single;
        final PassiveWindow<Cell> window = mPassiveWindow;
        window.locate(
                occurrence, start + padding, single, wrap, clipStart, clipEnd, line + padding);
        if (window != mPassiveWindow) return;
        if (mPassiveWindow.size() == 0 || generation != mSceneGeometry.generation()) {
            clearScene();
            return;
        }
        final boolean sameClip = clipStart == mSceneClipStart && clipEnd == mSceneClipEnd;
        if (!mSceneNeedsLayout
                && sameClip
                && mCells.size() == mPassiveWindow.size()
                && mStartCellPosition == mPassiveWindow.first()
                && mOffset == mPassiveWindow.start()) {
            if (clipModeChanged) mViewGroup.invalidate();
            return;
        }
        mSceneClipStart = clipStart;
        mSceneClipEnd = clipEnd;
        mCellHost = host;
        mSceneOrderChanged = false;
        mAdapterViewManager.beginSceneBindings();
        try {
            reconcilePassiveWindow(generation);
            if (generation == mSceneGeometry.generation()) synchronizeViewportChildren(clipEnd);
        } catch (final IllegalStateException | IndexOutOfBoundsException changed) {
            if (generation == mSceneGeometry.generation()) throw changed;
        } finally {
            mAdapterViewManager.endSceneBindings();
        }
        if (generation == mSceneGeometry.generation()) {
            if (mSceneOrderChanged) restoreSceneOrder();
            mAdapterViewManager.finishUpdateLayout();
            mSceneNeedsLayout = false;
        }
        if (window == mPassiveWindow && generation != mSceneGeometry.generation()) clearScene();
        mViewGroup.invalidate();
    }

    protected final int sceneClipStart() {
        return mViewGroup.getClipToPadding() ? getStartSizePadding() : 0;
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

    private int sceneClipEnd() {
        final int end = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        return mViewGroup.getClipToPadding() ? end - getEndSizePadding() : end;
    }

    private void reconcilePassiveWindow(final long generation) {
        final int count = getCellCount();
        final int first = mPassiveWindow.first();
        final int size = mPassiveWindow.size();
        for (int index = mCells.size() - 1; index >= 0; index--) {
            final long distance =
                    Math.floorMod((long) mStartCellPosition + index - first, (long) count);
            if (distance >= size) removePassiveCell(index);
            if (generation != mSceneGeometry.generation()) return;
        }
        // All retained cells are still in sequence except when a wrapping window starts on the
        // opposite side of the seam. Move those existing children into physical paint order.
        mStartCellPosition = first;
        mOffset = mPassiveWindow.start();
        int start = mOffset;
        int childIndex = 0;
        int ordinal = first;
        final int breadth = mScrollDirectionManager.getViewBreadth(mViewGroup);
        for (int index = 0; index < size; index++) {
            final int position = getFirstAdapterPositionInCell(ordinal);
            final int retained = findPassiveCell(index, position);
            final Cell cell = passiveCellAt(index, retained, position, generation);
            if (cell == null || generation != mSceneGeometry.generation()) return;
            final int extent = mSceneGeometry.observe(ordinal, getCellSize(cell));
            final int end = start + extent;
            if (retained >= 0 && !mSceneNeedsLayout) {
                final int displacement = start - getPlacedSceneStart(cell);
                if (displacement != 0) offsetCell(cell, displacement);
            } else {
                layoutCell(cell, start, end, position, breadth, getCellSpacing());
            }
            if (!usesViewportTiles()) {
                childIndex = admitPassiveMembers(cell, position, childIndex);
            }
            if (generation != mSceneGeometry.generation()) return;
            start = end + getCellSpacing();
            ordinal++;
            if (ordinal == count) ordinal = 0;
        }
        mNextCellOffset = start;
        mLayoutCellCount = size;
    }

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

    private int findPassiveCell(final int index, final int position) {
        for (int retained = index; retained < mCells.size(); retained++) {
            if (firstPassivePosition(mCells.get(retained)) == position) return retained;
        }
        return INVALID_POSITION;
    }

    private Cell passiveCellAt(
            final int index, final int retained, final int position, final long generation) {
        if (retained >= 0) {
            final Cell cell = mCells.get(retained);
            if (retained != index) {
                mCells.remove(retained);
                mCells.add(index, cell);
                mSceneOrderChanged = true;
            }
            return cell;
        }
        final Cell cell = getLayoutCell(position);
        if (generation != mSceneGeometry.generation()) {
            recycleViews(cell);
            return null;
        }
        mCells.add(index, cell);
        return cell;
    }

    private int firstPassivePosition(final Cell cell) {
        if (usesViewportTiles()) return getFirstPositionInDrawnCell(cell);
        return mAdapterViewManager.boundPosition(getCellView(cell, 0));
    }

    private int admitPassiveMembers(final Cell cell, final int first, int childIndex) {
        final int count = getCellViewCount(cell);
        final int clipStart = sceneClipStart();
        final int clipEnd = sceneClipEnd();
        for (int member = 0; member < count; member++) {
            final View view = getCellView(cell, member);
            final int start = getViewStart(view);
            final int end = getViewEnd(view);
            final boolean visible = start < clipEnd && end > clipStart && end > start;
            if (visible) {
                if (!mPositions.containsKey(view))
                    attachViewportView(view, first + member, childIndex);
                childIndex++;
            } else if (mPositions.remove(view) != null) {
                mCellHost.removeViewInAdapterView(view);
            }
        }
        return childIndex;
    }

    private void removePassiveCell(final int index) {
        final AdapterViewHandler host = mCellHost;
        final Cell cell = mCells.remove(index);
        for (int member = 0; member < getCellViewCount(cell); member++) {
            final View view = getCellView(cell, member);
            if (mPositions.remove(view) != null) host.removeViewInAdapterView(view);
            mAdapterViewManager.recycleDetached(view);
        }
    }

    private void notifySceneHost() {
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup).sceneDataChanged();
        }
    }

    protected final int getFirstDrawnAdapterPosition() {
        return getFirstAdapterPositionInCell(mStartCellPosition);
    }

    protected final void rebuildCellsAt(final int adapterPosition) {
        releaseDrawnCells();
        mAdapterViewManager.clearRecycledViews();
        mStartCellPosition = getCellPosition(adapterPosition);
        mViewGroup.requestLayout();
    }

    protected boolean savesItemPositionAnchor() {
        return false;
    }

    /** Whether adapter content changes can move an item to another cell. */
    protected boolean hasVariableCellMembership() {
        return false;
    }

    protected final void beginGridReflow() {
        if (mCells.isEmpty()) {
            if (mCellHost == null || !mAStopIsOwedToAJump || isPassive()) return;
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
        cancelGridMotion();
        if (!regroupDrawnRows(null, true)) releaseDrawnCells();
        if (focused != null && focusedRow != null && focusedRow.getParent() == null) {
            focused.requestLayout();
        }
    }

    private void rememberGridTargets() {
        final UpdateTarget visibleFocus = visibleGridFocus();
        mFocusTarget = focusToRestore(visibleFocus);
        mFocusedDescendantId = focusedDescendantId();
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

    protected final void endGridReflow() {
        endGridReflow(false);
    }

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

    protected int revealCellStart(final int position) {
        return policyCellStart(position, 0);
    }

    protected int policyCellStart(final int position, final int edgeFromPadding) {
        return drawingCoordinate(cellStartForEdge(position, edgeFromPadding));
    }

    protected long cellStartForEdge(final int position, final int edgeFromPadding) {
        return (long) getStartSizePadding() + edgeFromPadding;
    }

    /** Logical trailing edge of the real target inside its cell, before the cell is placed. */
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
        return end;
    }

    protected int memberEnd(final Cell cell, final int index) {
        return getViewSize(getCellView(cell, index));
    }

    private static int drawingCoordinate(final long value) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    protected boolean headingKeepsEdge(
            final int heading, final int edge, final int body, final int bodyStart) {
        return false;
    }

    protected static boolean hasAccessibilityFocus(final View view) {
        return RuntimeLayoutAnchor.focusedDescendant(view) != null;
    }

    private Cell gridAnchorCell(final UpdateTarget focus) {
        if (focus != null) {
            final Cell focused = getCellContainingView(mViewGroup.getFocusedChild());
            if (focused != null) return focused;
        }
        for (final Cell cell : mCells) {
            if (firstVisibleGridMember(cell) != null) return cell;
        }
        return mCells.get(0);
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
        final Rect bounds = new Rect();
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

    public void measure(
            final ViewGroup viewGroup, final int widthMeasureSpec, final int heightMeasureSpec) {
        resolveLogicalDirection();
        if (mSceneGeometry != null) {
            mSceneNeedsLayout = true;
            mSceneGeometry.measured();
        }
        if (!isPassive()) restoreWhenDataArrives();
        mWidthMeasureSpec = widthMeasureSpec;
        mHeightMeasureSpec = heightMeasureSpec;
        for (final Cell cell : mCells) {
            measure(cell, viewGroup);
        }
    }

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
        final boolean cellsAreDrawn = !mCells.isEmpty();
        if (cellsAreDrawn) return getLargestDrawnCellBreadth();
        return getLargestViewportCellBreadth(viewGroup);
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

    private int getLargestViewportCellBreadth(final ViewGroup viewGroup) {
        final boolean adapterIsEmpty = mAdapterViewManager.isEmpty();
        if (adapterIsEmpty) return NO_BREADTH;

        final int viewGroupSize = mScrollDirectionManager.getViewGroupSize(viewGroup);
        final int cellSpacing = getCellSpacing();
        final int cellCount = windowCellLimit();
        final int adapterCount = getAdapterCount();
        final int generation = mAdapterViewManager.bindingGeneration();
        int largestBreadth = NO_BREADTH;
        int nextCellStart = getStartSizePadding();
        int cellPosition = getStartCellPositionToDraw();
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
            if (generation != mAdapterViewManager.bindingGeneration()) break;
            final int cellStep = cellSize + cellSpacing;
            largestBreadth = Math.max(largestBreadth, cellBreadth);
            nextCellStart += cellStep;
            cellPosition = incrementCellPosition(cellPosition);
        }
        return largestBreadth;
    }

    private int getStartCellPositionToDraw() {
        final int adapterCount = getAdapterCount();
        final int firstAdapterPosition = getFirstAdapterPositionInCell(mStartCellPosition);
        final boolean startIsPastTheAdapter = firstAdapterPosition >= adapterCount;
        if (!startIsPastTheAdapter) return mStartCellPosition;

        final int lastAdapterPosition = Math.max(adapterCount - 1, 0);
        return getCellPosition(lastAdapterPosition);
    }

    private void recycleViews(final Cell cell) {
        final List<View> views = getViews(cell);
        for (final View view : views) {
            mAdapterViewManager.recycle(view);
        }
    }

    public abstract View getLastView(final Cell cell);

    public abstract View getView(final Cell cell);

    public abstract View getFirstView(final Cell cell);

    public abstract int getCellStart(final Cell cell);

    public abstract int getCellEnd(final Cell cell);

    public abstract int getCellSize(final Cell cell);

    public abstract int getCellBreadth(final Cell cell);

    public abstract List<View> getViews(final Cell cell);

    public abstract int getCellViewCount(final Cell cell);

    public abstract View getCellView(final Cell cell, final int viewIndex);

    protected abstract Cell getCell(final int adapterPosition);

    /** Builds the logical cell used by fill, which may start without attached children. */
    protected Cell getLayoutCell(final int firstPosition) {
        return getCell(firstPosition);
    }

    protected boolean usesViewportTiles() {
        return false;
    }

    /** Materializes any visible children that are represented by logical geometry. */
    protected void synchronizeViewportChildren(final int viewportEnd) {}

    protected final void attachViewportView(final View view, final int position, final int index) {
        mCellHost.addViewInAdapterView(view, index, view.getLayoutParams());
        mPositions.put(view, position);
    }

    protected final void detachViewportView(final View view) {
        mCellHost.removeViewInAdapterView(view);
        mPositions.remove(view);
        mAdapterViewManager.recycleDetached(view);
    }

    protected final void releaseViewportView(final View view) {
        mCellHost.removeViewInAdapterView(view);
        mPositions.remove(view);
        mAdapterViewManager.recycleOutgoing(view);
    }

    /** Drops exact size metadata when the lifetime or contents of the adapter change. */
    protected void invalidatePixelIndex() {}

    /** Discards affected geometry and reports whether drawn cells need to be regrouped. */
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        invalidatePixelIndex();
        return false;
    }

    /** Prepares an exact pixel index when all cell sizes are known for this frame. */
    protected boolean preparePixelIndex() {
        return false;
    }

    /** Exact content coordinate of a cell, including the exclusive end of the final cell step. */
    protected long getIndexedCellStart(final int cellPosition) {
        return -1;
    }

    public int getFirstPositionInDrawnCell(final Cell cell) {
        return getPosition(getFirstAdapterPositionView(cell));
    }

    public int getLastPositionInDrawnCell(final Cell cell) {
        return getPosition(getLastAdapterPositionView(cell));
    }

    protected int getRepresentativePosition(final Cell cell) {
        return getPosition(getView(cell));
    }

    protected Long getAnchorId(final Cell cell) {
        return mAdapterViewManager.getBoundId(getFirstAdapterPositionView(cell));
    }

    protected final int getFocusPositionToRestore() {
        return mFocusTarget == null ? INVALID_POSITION : mFocusTarget.getPosition();
    }

    protected final Long stableIdAt(final int position) {
        return mAdapterViewManager.stableIdAt(position);
    }

    public abstract void layoutCell(
            final Cell cell,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing);

    public abstract void measure(final Cell cell, final ViewGroup viewGroup);

    public abstract View getLastAdapterPositionView(final Cell cell);

    public abstract View getFirstAdapterPositionView(final Cell cell);

    protected abstract int getCellCount();

    protected abstract int getChildHeightMeasureSpecSize(final int position);

    protected abstract int getChildWidthMeasureSpecSize(final int position);

    protected abstract int getCellPosition(final int adapterPosition);

    protected abstract int getFirstAdapterPositionInCell(final int cellPosition);

    protected abstract int getDrawPosition(final List<Cell> cells, final int drawCellPosition);

    protected abstract int getChildWidthMeasureSpecMode();

    protected abstract int getChildHeightMeasureSpecMode();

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

    /** Built-in layouts can translate retained cells and append children in adapter order. */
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
        resolveLogicalDirection();
        restoreWhenDataArrives();
        final int size = mScrollDirectionManager.getDrawSize(left, top, right, bottom);
        mScrollDirectionManager.setViewport(size);
        final boolean revealing = mPendingReveal != null;
        final int revealDisplacement = revealing ? prepareReveal(size) : 0;
        mCellHost = adapterViewHandler;
        mStartCellPosition = getStartCellPositionToDraw();

        if (mTailFollow != null
                && mTailFollow.consume()
                && !revealing
                && !isAFingerDown()
                && animation.getDisplacement() == 0
                && animation.getSeekTarget() == Animation.NO_SEEK_TARGET) {
            placeAppendedTail(adapterViewHandler, size);
        }
        final int displacement = revealing ? revealDisplacement : getDisplacementToApply(animation);
        if (!revealing && displacement != 0 && animation.isAGesture()) mHoldingReveal = false;
        if (this instanceof SpatialLayout) {
            layoutSpatialWindow(adapterViewHandler, (SpatialLayout) this, size, displacement);
            return;
        }

        final int breadth = mScrollDirectionManager.getDrawBreadth(left, top, right, bottom);
        final int newSize = size - getStartSizePadding() - getEndSizePadding();
        if (hasExplicitReadingLine()) {
            final int paddedBreadth = breadth - getStartBreadthPadding() - getEndBreadthPadding();
            if (!revealing && alignmentViewportChanged(newSize, paddedBreadth))
                rememberAlignmentTarget(mAlignmentSize);
            mAlignmentSize = newSize;
            mAlignmentBreadth = paddedBreadth;
            mAlignmentStartPadding = getStartSizePadding();
        }
        if (mIsFirstLayout) {
            final boolean hasViews = getAdapterCount() != 0;
            if (hasViews) {
                mIsFirstLayout = false;
                final Move move = Move.none;

                if (mStackFromEnd) mStartCellPosition = getCellPosition(getAdapterCount() - 1);
                final Cell cell = getLayoutCell(getFirstAdapterPositionInCell(mStartCellPosition));
                final int cellSize = getCellSize(cell);
                mOffset =
                        mStackFromEnd
                                ? size - getEndSizePadding() - cellSize
                                : mSnapPositionInterface.getAbsoluteSnapPosition(
                                        this,
                                        hasExplicitReadingLine() ? newSize : size,
                                        cellSize,
                                        move);
                recycleViews(cell);
            }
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
        final boolean indexed = seekDisjointWindow(movedStart, viewportEnd);
        if (movementFrame && !mCells.isEmpty()) {
            moveCells(mFrameDisplacement, viewportEnd, breadth);
        } else {
            layoutCells(viewportEnd, breadth);
        }

        if (indexed && !measuredIndexIsValid()) {
            // A newly bound destination can disprove the metadata used to reach it. Replay the
            // same displacement from the original cell using the ordinary measured walk.
            while (!mCells.isEmpty()) removeEdgeCell(mCells.size() - 1);
            mStartCellPosition = sourceCell;
            mOffset = (int) movedStart;
            layoutCells(viewportEnd, breadth);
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
            mAlignmentTarget = INVALID_POSITION;
            final Cell cell = drawnScene(getCellPosition(position));
            if (cell != null)
                applyOverScrollCorrection(newSize, breadth, getSnapToPixelDistance(newSize, cell));
        }
        correctOverScroll(newSize, breadth);
        holdTheSeekTarget(animation, displacement, newSize, breadth);
        requestLayoutWhenADrawnCellOutgrowsTheMeasure();
        stopWhenAJumpIsOwed();
        stopAndSelectWhenHeld(newSize);

        if (!mHoldingReveal) checkSelectWhileScrollingAttribute(newSize);
        synchronizeViewportChildren(viewportEnd);
        finishWindowLayout(true);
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

    private void layoutSpatialWindow(
            final AdapterViewHandler host,
            final SpatialLayout layout,
            final int size,
            final int displacement) {
        if (!placeSpatialWindow(layout, size, displacement)) {
            mCellHost = host;
            mStartCellPosition = getStartCellPositionToDraw();
            if (!placeSpatialWindow(layout, size, 0)) {
                mFrameDisplacement = 0;
                postRequestLayout();
                return;
            }
        }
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
        finishWindowLayout(!mCells.isEmpty());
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
        mAdapterViewManager.finishJump();
        mAdapterViewManager.finishUpdateLayout();
        if (restoreFocus) {
            restoreFocusAfterUpdate();
            commitShelfFocus();
        }
        updateDrawnSelection();
        mSelectedPositionManager.onViewsDrawn(mPositions);
    }

    public int getStartSizePadding() {
        return scrollPadding(!mScrollDirectionManager.reversed());
    }

    public int getEndSizePadding() {
        return scrollPadding(mScrollDirectionManager.reversed());
    }

    private int scrollPadding(final boolean leading) {
        if (isVerticalScroll())
            return leading ? mViewGroup.getPaddingTop() : mViewGroup.getPaddingBottom();
        return leading ? mViewGroup.getPaddingLeft() : mViewGroup.getPaddingRight();
    }

    public int getStartBreadthPadding() {
        if (isVerticalScroll()) {
            return mViewGroup.getPaddingLeft();
        }
        return mViewGroup.getPaddingTop();
    }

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

    protected final void preparePageFling(final Animation animation) {
        if (mCells.isEmpty()) return;
        final boolean alreadyLaidOut = animation.getId() == mAnimationId;
        if (alreadyLaidOut) return;
        final int size = getSizeInsidePadding(mViewGroup);
        startAnimation(animation, size, 0);
    }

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

    protected int getSnapDisplacement(final int size, final Cell cell) {
        return mSnapPositionInterface.getUnboundedSnapToPixelDistance(this, size, cell);
    }

    public int getCellStartAtIndex(final long cellIndex) {
        final int lastCellIndex = mCells.size() - 1;

        final boolean isBeforeTheFirstCell = cellIndex < 0;
        if (isBeforeTheFirstCell) return getCellStartExtrapolatedBeforeFirst(cellIndex);

        final boolean isAfterTheLastCell = cellIndex > lastCellIndex;
        if (isAfterTheLastCell) return getCellStartExtrapolatedAfterLast(cellIndex);

        return getCellStart(mCells.get((int) cellIndex));
    }

    protected int getCellStartExtrapolatedBeforeFirst(final long cellIndex) {
        final int cellSpacing = getCellSpacing();
        final Cell firstCell = mCells.get(0);
        final long step = getCellSize(firstCell) + cellSpacing;
        final long steps = Math.min(-cellIndex, getCellsBeforeFirst());
        final long cellStart = getCellStart(firstCell) - steps * step;
        return getDrawableCellStart(cellStart);
    }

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
        if (cell != 0 && (!preparePixelIndex() || generation != bindingGeneration()))
            return AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        final long start = cell == 0 ? 0L : getIndexedCellStart(cell);
        final long logical = start + getStartSizePadding() - edge;
        return mScrollDirectionManager.reversed() ? -logical : logical;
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

    private boolean logicalRtl() {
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

    protected final ScrollDirectionManager getScrollDirectionManager() {
        return mScrollDirectionManager;
    }

    protected final int getFrameDisplacement() {
        return mFrameDisplacement;
    }

    final boolean isCircular() {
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

    protected int getCellBreadthUnits(final int cell) {
        return getCollectionBreadth();
    }

    protected void drawSectionDecorations(final Canvas canvas, final boolean overlay) {}

    protected View getPinnedHeading() {
        return null;
    }

    protected boolean isCollectionHeading(final int position) {
        return false;
    }

    protected int getCollectionBreadth() {
        return 1;
    }

    protected long getCollectionLine(final int cell) {
        return cell;
    }

    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        final int cell = getCellPosition(position);
        final int lane = position - getFirstAdapterPositionInCell(cell);
        if (isVerticalScroll()) bounds.set(lane, 0, lane + 1, 1);
        else bounds.set(0, lane, 1, lane + 1);
    }

    final void bringCellIntoLayout(final int position) {
        if (isPositionDrawn(position)) return;
        releaseDrawnCells();
        mStartCellPosition = getCellPosition(position);
        mOffset = getStartSizePadding();
    }

    protected final int getDrawnCellCount() {
        return mCells.size();
    }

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

    protected final int getDrawnCellViewCount(final int cellIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellViewCount(cell);
    }

    protected final View getDrawnCellView(final int cellIndex, final int viewIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellView(cell, viewIndex);
    }

    protected final int getDrawnCellStart(final int cellIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellStart(cell);
    }

    protected final int getDrawnCellEnd(final int cellIndex) {
        final Cell cell = mCells.get(cellIndex);
        return getCellEnd(cell);
    }

    public int getCellCenter(final Cell cell) {
        return (getCellStart(cell) + getCellEnd(cell)) / 2;
    }

    private int getSnapToPixelDistance(final int size, final Cell cell, final int fittedSize) {
        return mSnapPositionInterface.getSnapToPixelDistance(this, mCells, size, cell, fittedSize);
    }

    private int getSnapToPixelDistance(final int size, final Cell cell) {
        return mSnapPositionInterface.getSnapToPixelDistance(this, mCells, size, cell);
    }

    public int getSnapToPixelDistanceForView(final int size, final View view) {
        final Cell cell = getCellContainingView(view);
        if (cell == null) return 0;

        return getSnapToPixelDistance(size, cell);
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

    public int getAdapterCount() {
        return mAdapterViewManager.getAdapterCount();
    }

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
        if (displacement == 0) return;
        mNextCellOffset += displacement;
        for (int index = 0; index < mCells.size(); index++) {
            offsetCell(mCells.get(index), displacement);
        }
        fillViewport(viewportEnd, breadth);
    }

    protected void offsetCell(final Cell cell, final int displacement) {
        final int count = getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            final View view = getCellView(cell, index);
            mScrollDirectionManager.offsetView(view, displacement);
        }
    }

    private boolean seekDisjointWindow(final long movedStart, final int viewportEnd) {
        if (mCells.isEmpty()) return false;
        final long span = (long) mNextCellOffset - getCellStart(mCells.get(0)) - getCellSpacing();
        if (movedStart <= viewportEnd && movedStart + span >= 0) return false;
        if (!preparePixelIndex()) return false;
        final long origin = getIndexedCellStart(mStartCellPosition);
        final int count = getCellCount();
        // Prepending walks from the trailing edge. A short circular adapter can occupy only one
        // of two intersecting copies of the same cell, so the fill direction is significant.
        final boolean prepend = movedStart > viewportEnd;
        final int edge = prepend ? viewportEnd : 0;
        long pixel = origin - movedStart + edge;
        if (isCircular()) {
            final long cycle = getIndexedCellStart(count);
            if (cycle <= 0) return false;
            pixel = Math.floorMod(pixel, cycle);
            if (!prepend && pixel == 0 && getCellSpacing() == 0) pixel = cycle;
        }
        final long nextStart = pixel + (prepend ? 1 : getCellSpacing());
        final int destination = findIndexedCell(nextStart, count);
        final long destinationStart = getIndexedCellStart(destination);
        if (origin < 0 || destinationStart < 0 || !measuredIndexIsValid()) return false;
        while (!mCells.isEmpty()) removeEdgeCell(mCells.size() - 1);
        mStartCellPosition = destination;
        // Finite overshoot still goes through the ordinary endpoint snap and stop path.
        final long offset = destinationStart - pixel + edge;
        mOffset = (int) Math.max(-Integer.MAX_VALUE / 2, Math.min(Integer.MAX_VALUE / 2, offset));
        mNextCellOffset = mOffset;
        mLayoutSize = 0;
        return true;
    }

    protected boolean measuredIndexIsValid() {
        return true;
    }

    protected int findIndexedCell(final long minimumNextStart, final int count) {
        int low = 0;
        int high = count - 1;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (getIndexedCellStart(mid + 1) < minimumNextStart) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private void fillViewport(final int viewportEnd, final int breadth) {
        final int spacing = getCellSpacing();
        removeCellsBeforeStart(spacing);
        removeCellsAfterEnd(viewportEnd, spacing);
        appendCells(viewportEnd, breadth, spacing);
        prependCells(viewportEnd, breadth, spacing);
        mLayoutCellCount = mCells.size();
    }

    private void removeCellsBeforeStart(final int spacing) {
        while (!mCells.isEmpty()) {
            final Cell first = mCells.get(0);
            final int size = getCellSize(first);
            final int end = mOffset + size;
            if (end >= 0) return;
            removeEdgeCell(0);
            mLayoutSize -= size;
            mOffset = end + spacing;
            mStartCellPosition = incrementCellPosition(mStartCellPosition);
        }
    }

    private void removeCellsAfterEnd(final int viewportEnd, final int spacing) {
        while (!mCells.isEmpty()) {
            final int lastIndex = mCells.size() - 1;
            final Cell last = mCells.get(lastIndex);
            final int size = getCellSize(last);
            final int start = mNextCellOffset - spacing - size;
            if (start <= viewportEnd) return;
            removeEdgeCell(lastIndex);
            mLayoutSize -= size;
            mNextCellOffset = start;
        }
    }

    protected void keepFocusedChildren(final Cell leaving) {}

    protected boolean hasPinnedChildren() {
        return false;
    }

    protected void releasePinnedChildren() {}

    protected void regroupPinnedChildren(final View retained) {
        releasePinnedChildren();
    }

    /** Transfers a retained row to the same update scrap as the viewport rows. */
    protected View takePinnedChildForUpdate() {
        return null;
    }

    private void removeEdgeCell(final int index) {
        final Cell cell = mCells.remove(index);
        keepFocusedChildren(cell);
        final int count = getCellViewCount(cell);
        for (int viewIndex = 0; viewIndex < count; viewIndex++) {
            final View view = getCellView(cell, viewIndex);
            detachViewportView(view);
        }
    }

    // A finite span grid can stop at the adapter end without first indexing every band.
    final int windowCellLimit() {
        if (hasVariableCellMembership() && !isCircular()) return getAdapterCount();
        return getCellCount();
    }

    private void appendCells(final int viewportEnd, final int breadth, final int spacing) {
        if (mNextCellOffset > viewportEnd) return;
        final int cellCount = windowCellLimit();
        int cellPosition = getNextCellPosition();
        while (mNextCellOffset <= viewportEnd
                && cellPosition < cellCount
                && mCells.size() < cellCount) {
            final int firstPosition = getFirstAdapterPositionInCell(cellPosition);
            if (firstPosition >= getAdapterCount()) break;
            final Cell cell = getLayoutCell(firstPosition);
            final int size = getCellSize(cell);
            final int start = mNextCellOffset;
            final int end = start + size;
            mNextCellOffset = end + spacing;
            cellPosition = incrementCellPosition(cellPosition);
            if (end < 0) {
                recycleViews(cell);
                mOffset = mNextCellOffset;
                mStartCellPosition = cellPosition;
            } else {
                placeEnteringCell(cell, start, end, firstPosition, breadth, spacing, false);
                mCells.add(cell);
                mLayoutSize += size;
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

    protected int initialMediaDirection() {
        return axisDelta(1);
    }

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
                displacement < 0 ? incrementCellPosition(cell) : decrementCellPosition(cell);
        return next < 0 || next >= windowCellLimit()
                ? INVALID_POSITION
                : getFirstAdapterPositionInCell(next);
    }

    protected int mediaDimension(final int position, final boolean width) {
        return MediaTarget.UNKNOWN_SIZE;
    }

    final int adjacentPosition(final int displacement) {
        if (displacement == 0 || mCells.isEmpty()) return INVALID_POSITION;
        if (!usesViewportTiles()) return adjacentCellPosition(displacement);
        final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        final int eviction = mAdapterViewManager.getPrefetchEvictionPosition();
        return findAdjacentPosition(displacement, viewportEnd, eviction);
    }

    protected int findAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction) {
        return adjacentCellPosition(displacement);
    }

    protected int findSecondAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction, final int first) {
        return INVALID_POSITION;
    }

    private int adjacentCellPosition(final int displacement) {
        final int count = windowCellLimit();
        if (mCells.size() >= count) return INVALID_POSITION;
        final int cell =
                displacement < 0
                        ? getNextCellPosition()
                        : decrementCellPosition(mStartCellPosition);
        if (cell < 0 || cell >= count) return INVALID_POSITION;
        final int position = getFirstAdapterPositionInCell(cell);
        return position < getAdapterCount() ? position : INVALID_POSITION;
    }

    final void prefetchAdjacent(final int displacement, final long deadline) {
        if (mAdapterViewManager.nanoTime() >= deadline) return;
        if (hasContiguousWindow() && !approachingAdjacentCell(displacement)) return;
        final int position = adjacentPosition(displacement);
        if (position == INVALID_POSITION) return;
        if (!prefetchPosition(position, deadline)) return;
        if (mAdapterViewManager.getPrefetchCount() < 2 || !usesViewportTiles()) return;
        if (mAdapterViewManager.nanoTime() >= deadline || mCells.isEmpty()) return;
        final int eviction = mAdapterViewManager.getPrefetchEvictionPosition();
        if (eviction == position) return;
        final int viewportEnd = mScrollDirectionManager.getViewGroupLaidOutSize(mViewGroup);
        final int second =
                findSecondAdjacentPosition(displacement, viewportEnd, eviction, position);
        if (second != INVALID_POSITION) prefetchPosition(second, deadline);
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
        return mAdapterViewManager.prefetch(
                mViewGroup,
                position,
                getChildWidthMeasureSpec(position),
                getChildHeightMeasureSpec(position),
                deadline);
    }

    private int getNextCellPosition() {
        if (mCells.isEmpty()) return mStartCellPosition;
        final Cell last = mCells.get(mCells.size() - 1);
        final int lastPosition = getFirstPositionInDrawnCell(last);
        return incrementCellPosition(getCellPosition(lastPosition));
    }

    private void prependCells(final int viewportEnd, final int breadth, final int spacing) {
        if (mOffset <= 0) return;
        final int cellCount = windowCellLimit();
        int cellPosition = decrementCellPosition(mStartCellPosition);
        while (mOffset > 0 && cellPosition >= 0 && mCells.size() < cellCount) {
            final int firstPosition = getFirstAdapterPositionInCell(cellPosition);
            final Cell cell = getLayoutCell(firstPosition);
            final int size = getCellSize(cell);
            final int end = mOffset - spacing;
            final int start = end - size;
            if (start <= viewportEnd) {
                if (mCells.isEmpty()) mNextCellOffset = mOffset;
                placeEnteringCell(cell, start, end, firstPosition, breadth, spacing, true);
                mCells.add(0, cell);
                mStartCellPosition = cellPosition;
                mLayoutSize += size;
            } else {
                recycleViews(cell);
            }
            mOffset = start;
            cellPosition = decrementCellPosition(cellPosition);
        }
    }

    private void placeEnteringCell(
            final Cell cell,
            final int start,
            final int end,
            final int first,
            final int breadth,
            final int spacing,
            final boolean prepend) {
        final int focused = getFocusPositionToRestore();
        final boolean restoringFocus =
                focused >= first && (long) focused - first < getCellViewCount(cell);
        if (!restoringFocus) layoutCell(cell, start, end, first, breadth, spacing);
        final int childIndex = prepend ? 0 : nextChildIndex();
        attachCell(cell, first, childIndex);
        if (restoringFocus) layoutCell(cell, start, end, first, breadth, spacing);
    }

    private int nextChildIndex() {
        if (usesStandardCellLayout()) return mPositions.size();
        return getDrawPosition(mCells, mCells.size());
    }

    private void attachCell(final Cell cell, final int firstPosition, final int drawPosition) {
        final int count = getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            final View view = getCellView(cell, index);
            attachViewportView(view, firstPosition + index, drawPosition + index);
        }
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

    protected boolean isViewSelected(final int position) {
        final boolean isSelected =
                !isPassive() && position == mSelectedPositionManager.getSelectedPosition();
        return isSelected;
    }

    public int getPosition(final View view) {
        if (mPositions.containsKey(view)) return mPositions.get(view);
        return INVALID_POSITION;
    }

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

    public int getFlingSnapAdjustment(final ViewGroup viewGroup, final int displacement) {
        if (!hasFlingSnapPosition()) return 0;
        return projectedSnap(viewGroup, displacement, false);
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

        if (displacement > firstDistance) {
            final int step = getCellSize(firstCell) + cellSpacing;
            final int steps =
                    getExtrapolationSteps(
                            displacement - firstDistance, step, getCellsBeforeFirst());
            if (item) return projectedPosition((long) mStartCellPosition - steps);
            return firstDistance + steps * step - displacement;
        }

        if (displacement < lastDistance) {
            final int step = getCellSize(lastCell) + cellSpacing;
            final int steps =
                    getExtrapolationSteps(lastDistance - displacement, step, getCellsAfterLast());
            if (item)
                return projectedPosition((long) mStartCellPosition + mCells.size() - 1 + steps);
            return lastDistance - steps * step - displacement;
        }

        int nearestDistance = firstDistance;
        Cell nearest = firstCell;
        for (final Cell cell : mCells) {
            final int distance = getSnapToPixelDistance(size, cell, fittedSize);
            final boolean isNearer =
                    Math.abs(distance - displacement) < Math.abs(nearestDistance - displacement);
            if (isNearer) {
                nearest = cell;
                nearestDistance = distance;
            }
        }
        return item ? getRepresentativePosition(nearest) : nearestDistance - displacement;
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

    private int getExtrapolationSteps(final int distance, final int step, final int cellLimit) {
        final int steps = Math.round(distance / (float) step);
        return Math.min(steps, cellLimit);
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

    public boolean hasAScrollTarget() {
        final boolean adapterHasCells = getAdapterCount() > 0;
        final boolean cellsAreDrawn = !mCells.isEmpty();
        return adapterHasCells && cellsAreDrawn;
    }

    public int clampToAdapter(final int position) {
        final int lastPosition = getAdapterCount() - 1;
        final int atMostTheLast = Math.min(position, lastPosition);
        return Math.max(atMostTheLast, 0);
    }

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

    public int getScrollToPositionDistance(final ViewGroup viewGroup, final int position) {
        final int size = getSizeInsidePadding(viewGroup);
        final int cellPosition = getCellPosition(position);
        final long cellIndex = getCellIndexOf(cellPosition);

        final boolean isDrawn = isDrawn(cellIndex);
        if (isDrawn) return getScrollDistanceToADrawnCell(size, cellIndex);

        final long way = getWayToAnUndrawnCell(size, cellIndex);
        return getScrollDistanceToAnUndrawnCell(size, way);
    }

    public int getSeekStepLimit(final ViewGroup viewGroup, final int position) {
        final int size = getSizeInsidePadding(viewGroup);
        final int cellPosition = getCellPosition(position);
        final long cellIndex = getCellIndexOf(cellPosition);

        final boolean isDrawn = isDrawn(cellIndex);
        if (isDrawn) return getScrollDistanceToADrawnCell(size, cellIndex);

        final long way = getWayToAnUndrawnCell(size, cellIndex);
        return getSeekStepLimitToAnUndrawnCell(viewGroup, size, way);
    }

    public int getSeekDistance(final ViewGroup viewGroup, final int position) {
        final int distance = getScrollToPositionDistance(viewGroup, position);
        final int direction = Integer.signum(distance);
        final int runway = getSeekRunway(viewGroup);
        final int overshoot = direction * runway;
        return distance + overshoot;
    }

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

    public int snapTo(final ViewGroup viewGroup) {
        if (mPendingReveal != null || mHoldingReveal) return 0;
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

    public void reportTheSelectionAtRest() {
        mSelectedPositionManager.onViewsDrawn(mPositions);
    }

    final void setItemTransitions(final ItemTransitions transitions) {
        mItemTransitions = transitions;
    }

    @Override
    void onItemsUpdated(final AdapterUpdate update) {
        remapReveal(update);
        if (mTailFollow != null && update.changesStructure()) {
            mTailFollow.onChanged(update, isAFingerDown());
        }
        final boolean regroup =
                invalidateItemGeometry(
                        update.changedStart(), update.changedEnd(), update.changesStructure());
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
        final int generation = mAdapterViewManager.bindingGeneration();
        final int startCell = retainedStartCell(update);
        if (generation != mAdapterViewManager.bindingGeneration()) return;
        if (startCell == INVALID_POSITION) {
            rebuildAfterUpdate(update, hasContiguousWindow() && !isCircular());
        } else {
            retainDrawnWindow(update, startCell);
        }
    }

    private int retainedStartCell(final AdapterUpdate update) {
        if (mCells.isEmpty() || hasPinnedChildren() || mLayoutManagerAttributes.isCircularScroll())
            return INVALID_POSITION;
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

    /** Lists and regular grids repeat the same geometry at every cell position. */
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
        for (final Map.Entry<View, Integer> entry : mPositions.entrySet()) {
            final int position = update.mapPosition(entry.getValue());
            mAdapterViewManager.remapBoundPosition(entry.getKey(), position);
            entry.setValue(position);
        }
        if (mDrawnSelection != INVALID_POSITION)
            mDrawnSelection = update.mapPosition(mDrawnSelection);
        remapSelection(update);
        mSelectedPositionManager.onViewsDrawn(mPositions);
    }

    private void bindChangedViews(final AdapterUpdate update) {
        if (hasContiguousWindow()) {
            bindChangedWindow(update);
            return;
        }
        for (final Map.Entry<View, Integer> entry : mPositions.entrySet()) {
            if (!rebindChangedView(update, entry.getKey(), entry.getValue())) return;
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
    }

    private void rememberUpdateTargets(final boolean fullRefresh) {
        if (mCells.isEmpty()) return;
        if (hasVariableCellMembership()) {
            rememberGridTargets();
            return;
        }
        final Cell first = mCells.get(0);
        final Cell anchor = fullRefresh ? stableRefreshAnchor(first) : first;
        mUpdateAnchor = anchorOf(anchor);
        mOffset = getCellStart(anchor);
        mFocusTarget = UpdateTarget.forDrawnView(mViewGroup.getFocusedChild(), this);
        mFocusedDescendantId = focusedDescendantId();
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
        rememberUpdateTargets(update == null);
        if (transferBindings || (mRuntimeAnchor != null && mRuntimeAnchor.mAccessibleRow != null)) {
            if (!regroupDrawnRows(update, transferBindings)) return;
        } else {
            releaseDrawnCells();
        }
        remapSelection(update);

        remapUpdateTargets(update);
        mAStopIsOwedToAJump = true;
        mViewGroup.requestLayout();
    }

    private boolean regroupDrawnRows(final AdapterUpdate update, final boolean transferBindings) {
        if (mCellHost == null) return true;
        final int generation = mAdapterViewManager.bindingGeneration();
        mAdapterViewManager.finishJump();
        if (generation != mAdapterViewManager.bindingGeneration()) return false;
        final View serviceRow = mRuntimeAnchor == null ? null : mRuntimeAnchor.mAccessibleRow;
        final int retainedPosition =
                mAdapterViewManager.reflowPosition(
                        mViewGroup, serviceRow, update, !transferBindings);
        if (generation != mAdapterViewManager.bindingGeneration()) return false;
        final View retained = retainedPosition == INVALID_POSITION ? null : serviceRow;
        if (retained != null || hasPinnedChildren() || getPinnedHeading() != null) {
            View pinned;
            while ((pinned = takePinnedChildForUpdate()) != null) {
                if (pinned != retained
                        && !scrapRowForUpdate(pinned, update, generation, transferBindings))
                    return false;
            }
            regroupPinnedChildren(retained);
            if (generation != mAdapterViewManager.bindingGeneration()) return false;
        }
        for (final Cell cell : mCells) {
            final int count = getCellViewCount(cell);
            for (int index = 0; index < count; index++) {
                final View view = getCellView(cell, index);
                if (view != retained
                        && !scrapRowForUpdate(view, update, generation, transferBindings))
                    return false;
            }
        }
        mCells.clear();
        mPositions.clear();
        if (retained == null) mCellHost = null;
        else mPositions.put(retained, retainedPosition);
        return true;
    }

    private boolean scrapRowForUpdate(
            final View view,
            final AdapterUpdate update,
            final int generation,
            final boolean transferBindings) {
        final boolean rebound = transferBindings && rebindBeforeRegrouping(view, update);
        if (generation != mAdapterViewManager.bindingGeneration()) return false;
        mCellHost.removeViewInAdapterView(view);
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

    private void remapSelection(final AdapterUpdate update) {
        final UpdateTarget selected = new UpdateTarget(getSelectedPosition(), mSelectedId);
        selected.apply(update, mAdapterViewManager, true);
        final int nextSelection = selected.getPosition();
        if (nextSelection == INVALID_POSITION && getSelectedPosition() != INVALID_POSITION) {
            mSelectedId = null;
            mSelectedPositionManager.setSelectNothing();
        } else {
            selectPosition(nextSelection);
        }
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
        if (mUpdateAnchor != null) {
            mUpdateAnchor.apply(update, mAdapterViewManager, true);
            mStartCellPosition = getCellPosition(mUpdateAnchor.getPosition());
        }
        if (mFocusTarget != null) mFocusTarget.apply(update, mAdapterViewManager, false);
    }

    private void restoreFocusAfterUpdate() {
        mRuntimeAnchor = null;
        if (mUpdateAnchor == null) return;
        mUpdateAnchor = null;
        if (mFocusTarget == null) return;
        final int position = mFocusTarget.getPosition();
        mFocusTarget = null;
        if (isBoundShelf() && !((AbstractAdapterView<?, ?>) mViewGroup).canRestoreShelfFocus())
            return;
        final View row = getDrawnView(position);
        if (row == null) return;
        final View target = row.findViewById(mFocusedDescendantId);
        if (target != null) {
            target.requestFocus();
        } else {
            row.requestFocus();
        }
    }

    final boolean selectPosition(final int position) {
        final Long nextId = mAdapterViewManager.stableIdAt(position);
        final boolean identityChanged = !Objects.equals(nextId, mSelectedId);
        mSelectedId = nextId;
        return mSelectedPositionManager.setSelectedPosition(position, identityChanged);
    }

    @Override
    protected void onDataSetChanged() {
        remapReveal(null);
        if (mTailFollow != null) mTailFollow.onChanged(null, isAFingerDown());
        remapShelfFocus(null);
        invalidatePixelIndex();
        if (isPassive()) clearScene();
        mAdapterViewManager.invalidateBoundViews();
        notifySceneHost();
        if (isPassive()) return;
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
            jumpToPosition(mCellHost, incomingPosition, false);
            mAStopIsOwedToAJump = true;
        }
    }

    private int getRedrawOffset(final int position, final View outgoingView) {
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

    public int getChildWidthMeasureSpec(final int position) {
        final int size = getChildWidthMeasureSpecSize(position);
        final int mode = getChildWidthMeasureSpecMode();
        return View.MeasureSpec.makeMeasureSpec(size, mode);
    }

    public int getChildHeightMeasureSpec(final int position) {
        final int size = getChildHeightMeasureSpecSize(position);
        final int mode = getChildHeightMeasureSpecMode();
        return View.MeasureSpec.makeMeasureSpec(size, mode);
    }

    private View getDrawnView(final int position) {
        for (final View view : mPositions.keySet()) {
            final int drawnPosition = mPositions.get(view);
            if (drawnPosition == position) return view;
        }
        return null;
    }

    final boolean requestReveal(final int requested, final Integer edge) {
        final long request = ++mRevealRequest;
        final int generation = bindingGeneration();
        final int count = getAdapterCount();
        if (count == 0) return false;
        final int position = getSelectionPosition(requested, count);
        final Long id = stableIdAt(position);
        if (request != mRevealRequest || generation != bindingGeneration()) return false;
        mPendingReveal = new UpdateTarget(position, id);
        mRevealEdge = edge;
        return true;
    }

    final long viewportRequest() {
        return mRevealRequest;
    }

    final void holdViewport() {
        cancelReveal();
        if (mTailFollow != null) mTailFollow.consume();
        mHoldingReveal = true;
        mHeldCell = null;
        mAStopIsOwedToAJump = false;
        mAlignmentTarget = INVALID_POSITION;
    }

    final void cancelReveal() {
        mRevealRequest++;
        mPendingReveal = null;
        mHoldingReveal = false;
    }

    private void remapReveal(final AdapterUpdate update) {
        final UpdateTarget target = mPendingReveal;
        if (target == null) return;
        target.apply(update, mAdapterViewManager, false);
        if (mPendingReveal == target && target.getPosition() == INVALID_POSITION) {
            mPendingReveal = null;
        }
    }

    private int prepareReveal(final int size) {
        final int start = getStartSizePadding();
        final int end = size - getEndSizePadding();
        if (start >= end) return 0;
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
        final int generation = bindingGeneration();
        final View focused = mViewGroup.getFocusedChild();
        final UpdateTarget focus =
                focused == null ? null : UpdateTarget.forDrawnView(focused, this);
        final int descendant = focusedDescendantId();
        int cell = getCellPosition(position);
        long offset;
        if (edge == null) offset = revealCellStart(position);
        else if (mScrollDirectionManager.reversed()) {
            offset = (long) end - edge - itemEndInCell(position);
        } else offset = cellStartForEdge(position, edge);
        if (edge != null
                && !(this instanceof SpatialLayout)
                && (offset < 0 || offset >= size)
                && preparePixelIndex()
                && generation == bindingGeneration()) {
            final int count = getCellCount();
            final long length = getIndexedCellStart(count);
            if (length > 0) {
                final long destination = getIndexedCellStart(cell) + start - offset;
                final long origin =
                        isCircular()
                                ? Math.floorMod(destination, length)
                                : Math.max(1L - (end - start), Math.min(length - 1, destination));
                cell = findIndexedCell(origin + 1, count);
                offset = getIndexedCellStart(cell) + start - origin;
            }
        }
        if (generation != bindingGeneration()
                || mPendingReveal != target
                || !regroupDrawnRows(null, false)
                || mPendingReveal != target) {
            postRequestLayout();
            return 0;
        }
        mPendingReveal = null;
        clearUpdateTargets();
        if (focus != null) {
            mUpdateAnchor = target;
            mFocusTarget = focus;
            mFocusedDescendantId = descendant;
        }
        mStartCellPosition = cell;
        mOffset = drawingCoordinate(offset);
        mIsFirstLayout = false;
        return 0;
    }

    private static int revealDisplacement(
            final int start, final int end, final int itemStart, final int itemEnd) {
        if (itemStart < start && itemEnd < end) return Math.min(start - itemStart, end - itemEnd);
        if (itemStart > start && itemEnd > end) return Math.max(start - itemStart, end - itemEnd);
        return 0;
    }

    public void setSelected(
            final int requestedPosition, final AdapterViewHandler adapterViewHandler) {
        final int adapterCount = getAdapterCount();
        if (adapterCount == 0) return;
        final int position = getSelectionPosition(requestedPosition, adapterCount);
        if (this instanceof SpatialLayout) {
            selectPosition(position);
            if (!isPositionDrawn(position)) {
                bringCellIntoLayout(position);
                mUpdateAnchor = new UpdateTarget(position, stableIdAt(position));
                mFocusTarget = null;
                mIsFirstLayout = false;
                mAStopIsOwedToAJump = true;
            }
            return;
        }
        final boolean isViewOnScreen =
                usesViewportTiles()
                        ? isPositionDrawn(position)
                        : mPositions.containsValue(position);
        final boolean isSnapToPosition = isSnapToPosition();
        if (!isSnapToPosition && !isViewOnScreen) {
            return;
        }

        selectPosition(position);

        final boolean snapToPosition = isSnapToPosition();
        if (!snapToPosition) return;

        jumpToPosition(adapterViewHandler, position, true);
        mAStopIsOwedToAJump = true;
    }

    private int getSelectionPosition(final int requestedPosition, final int adapterCount) {
        if (mLayoutManagerAttributes.isCircularScroll()) {
            final int remainder = requestedPosition % adapterCount;
            if (remainder < 0) return remainder + adapterCount;
            return remainder;
        }
        return clampToAdapter(requestedPosition);
    }

    public boolean setSelected(final View view) {
        cancelReveal();
        final int position = getPosition(view);
        return selectPosition(position);
    }

    private void jumpToPosition(
            final AdapterViewHandler adapterViewHandler,
            final int position,
            final boolean bindingsAreCurrent) {
        final int size = getSizeInsidePadding(mViewGroup);

        if (hasExplicitReadingLine()) {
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
            mAdapterViewManager.beginJump(mPositions.size(), bindingsAreCurrent);
            final int incomingCellOffset = getJumpCellOffset(position, outgoingCell);
            final int outgoingSnapDistance =
                    mSnapPositionInterface.getUnboundedSnapToPixelDistance(
                            this, size, outgoingCell);
            final int outgoingReachableSnapDistance = getSnapToPixelDistance(size, outgoingCell);
            final int heldShortOfTheSnapPoint =
                    outgoingSnapDistance - outgoingReachableSnapDistance;
            mOffset = incomingCellOffset + heldShortOfTheSnapPoint;

            mStartCellPosition = getCellPosition(position);

            if (savesItemPositionAnchor()) {
                mUpdateAnchor = new UpdateTarget(position, stableIdAt(position));
                mFocusTarget = null;
            }

            recycleCells(adapterViewHandler);
        }
    }

    protected int getJumpCellOffset(final int position, final Cell outgoingCell) {
        if (hasVariableCellMembership()) return getRegroupedJumpOffset(position, outgoingCell);
        final View outgoing = getView(outgoingCell);
        final int inset = getViewStart(outgoing) - getCellStart(outgoingCell);
        return getRedrawOffset(position, outgoing) - inset;
    }

    private int getRegroupedJumpOffset(final int position, final Cell outgoing) {
        final int start = getPlacedSceneStart(outgoing);
        final SnapPosition snap = getEffectiveSnapPosition();
        if (snap == SnapPosition.start || snap == SnapPosition.onScreen) return start;
        final int cellPosition = getCellPosition(position);
        final long index = getCellIndexOf(cellPosition);
        final int incomingSize =
                isDrawn(index) ? getCellSize(mCells.get((int) index)) : measureScene(cellPosition);
        final int difference = getCellSize(outgoing) - incomingSize;
        return start + (snap == SnapPosition.center ? difference / 2 : difference);
    }

    private void releaseDrawnCells() {
        if (mCellHost == null) return;
        mAdapterViewManager.finishJump();
        if (isPassive()) {
            while (!mCells.isEmpty()) removePassiveCell(mCells.size() - 1);
        } else {
            recycleCells(mCellHost);
        }
        mCellHost = null;
    }

    private void recycleCells(final AdapterViewHandler adapterViewHandler) {
        releasePinnedChildren();
        for (final Cell cell : mCells) {
            final List<View> views = getViews(cell);
            for (final View view : views) {
                adapterViewHandler.removeViewInAdapterView(view);
                mAdapterViewManager.recycleOutgoing(view);
            }
        }
        mCells.clear();
        mPositions.clear();
    }

    protected Move getMove(final int displacement) {
        if (displacement < 0) {
            return Move.back;
        }

        if (displacement > 0) {
            return Move.forward;
        }

        return Move.none;
    }

    public void setAnimationStoppedListener(
            final AnimationStoppedListener animationStoppedListener) {
        mAnimationStoppedListener = animationStoppedListener;
    }

    protected void onAnimationStopped() {
        if (mAnimationStoppedListener != null) mAnimationStoppedListener.onAnimationStopped();
    }

    public boolean isSnapToPosition() {
        return mAlignment != null || mLayoutManagerAttributes.isSnapToPosition();
    }

    public int getViewGroupSize(final ViewGroup viewGroup) {
        return mScrollDirectionManager.getViewGroupSize(viewGroup);
    }

    public int getSizeInsidePadding(final ViewGroup viewGroup) {
        final int size = mScrollDirectionManager.getViewGroupSize(viewGroup);
        return size - getStartSizePadding() - getEndSizePadding();
    }

    public boolean isVerticalScroll() {
        return mScrollDirectionManager.isVerticalScroll();
    }

    public Parcelable onSaveInstanceState(final Parcelable parcelable) {
        if (isPassive()) return new LayoutManagerState<>(parcelable, 0, 0);
        if (mPendingRestore != null) return mPendingRestore.withSuperState(parcelable);
        if (!mAdapterViewManager.hasStableIds() && !savesItemPositionAnchor()) {
            return new LayoutManagerState<>(parcelable, mOffset, savedStartCell());
        }
        return savedItemState(parcelable, false);
    }

    private int savedStartCell() {
        return mIsFirstLayout && mStackFromEnd ? INVALID_POSITION : mStartCellPosition;
    }

    final StableLayoutManagerState captureShelfState() {
        final Parcelable empty = View.BaseSavedState.EMPTY_STATE;
        if (mPendingRestore != null) return mPendingRestore.withSuperState(empty);
        return savedItemState(empty, true);
    }

    final StableLayoutManagerState captureViewportState() {
        final Parcelable empty = View.BaseSavedState.EMPTY_STATE;
        if (mPendingRestore != null) return mPendingRestore.withSuperState(empty);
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
        final UpdateTarget selection = new UpdateTarget(getSelectedPosition(), mSelectedId);
        final int descendantId =
                shelf ? mShelfDescendantId : drawn ? focusedDescendantId() : mFocusedDescendantId;
        return new StableLayoutManagerState(
                parcelable, offset, savedStartCell(), anchor, selection, focus, descendantId);
    }

    final void restoreShelfState(final StableLayoutManagerState state, final boolean restoreFocus) {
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
        mViewGroup.requestLayout();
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
            requestShelfFocus(View.FOCUS_FORWARD, null);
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

    final boolean requestShelfFocus(final int direction, final Rect previous) {
        if (mShelfFocus == null || mPendingRestore != null) return false;
        final View row = getDrawnView(mShelfFocus.getPosition());
        if (row == null) return false;
        final View target = row.findViewById(mShelfDescendantId);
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
        if (mShelfFocus == null) return;
        final boolean positional =
                update == null
                        && (mShelfFocus.getId() == null || !mAdapterViewManager.hasStableIds());
        mShelfFocus.apply(update, mAdapterViewManager, positional);
    }

    public void onRestoreInstanceState(final Parcelable parcelable) {
        if (isPassive() || !(parcelable instanceof LayoutManagerState)) return;
        final LayoutManagerState<?> state = (LayoutManagerState<?>) parcelable;
        final boolean replacingDrawnRows = !mCells.isEmpty();
        releaseDrawnCells();
        clearUpdateTargets();
        restoreViewportStart(state);
        mPendingRestore =
                state instanceof StableLayoutManagerState ? (StableLayoutManagerState) state : null;
        if (replacingDrawnRows) mViewGroup.requestLayout();
    }

    private void restoreViewportStart(final LayoutManagerState<?> state) {
        mOffset = state.getOffset();
        final int start = state.getStartCellPosition();
        mIsFirstLayout = start == INVALID_POSITION;
        mStartCellPosition = mIsFirstLayout ? 0 : start;
    }

    private void restoreWhenDataArrives() {
        if (mPendingRestore == null || mAdapterViewManager.isEmpty()) return;
        final StableLayoutManagerState state = mPendingRestore;
        mPendingRestore = null;
        restoreViewportStart(state);
        mUpdateAnchor = state.anchor();
        mFocusTarget = state.focus();
        mFocusedDescendantId = state.descendantId();
        if (isBoundShelf()) {
            mShelfFocus = state.focus();
            mShelfDescendantId = state.descendantId();
            remapShelfFocus(null);
            mFocusTarget = null;
        }
        final boolean positional = mUpdateAnchor != null && mUpdateAnchor.getId() == null;
        if (positional) {
            final int last = getAdapterCount() - 1;
            mStartCellPosition = getCellPosition(Math.min(mUpdateAnchor.getPosition(), last));
        } else {
            remapUpdateTargets(null);
        }
        final UpdateTarget selected = state.selection();
        if (selected == null) {
            selectPosition(INVALID_POSITION);
            return;
        }
        selected.apply(null, mAdapterViewManager, true);
        selectPosition(selected.getPosition());
    }

    /**
     * Handles a click on the bound row at the given adapter position and item ID. The default
     * implementation briefly presses the row before the host delivers its item-click listener.
     */
    public void onItemClick(final View view, final int position, final long id) {
        if (mPressedView != null) {
            mPressedView.setPressed(false);
        }
        mPressedView = view;
        mPressedView.setPressed(true);

        mViewGroup.postDelayed(
                new Runnable() {
                    @Override
                    public void run() {
                        view.setPressed(false);
                        mPressedView = null;
                    }
                },
                ViewConfiguration.getPressedStateDuration());
    }

    public float getScrollBarExtent() {
        if (mAdapterViewManager.getAdapterCount() == 0 || mCells.isEmpty()) {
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

    public float getScrollBarRange() {
        if (mAdapterViewManager.getAdapterCount() == 0 || mCells.isEmpty()) {
            return 0;
        }

        final float averageVisibleCellSize = mLayoutSize / mLayoutCellCount;
        final float totalCellCount = getCellCount();
        final float maxAverageCellSize = MAX / totalCellCount;

        return Math.min(averageVisibleCellSize, maxAverageCellSize) * totalCellCount;
    }

    public float getScrollBarOffset() {
        if (mAdapterViewManager.getAdapterCount() == 0 || mCells.isEmpty()) {
            return 0;
        }

        final Cell cell = mCells.get(0);
        final float totalCellCount = getCellCount();
        final float averageVisibleCellSize = mLayoutSize / mLayoutCellCount;
        final float maxAverageCellSize = MAX / totalCellCount;
        final float startPosition = mStartCellPosition;
        final float offset = mOffset;

        final float logical;
        if (averageVisibleCellSize < maxAverageCellSize) {
            logical = averageVisibleCellSize * startPosition - offset;
        } else {
            final float viewSize = Math.max(getCellSize(cell), 1);
            final float ratio = maxAverageCellSize / viewSize;
            logical = maxAverageCellSize * startPosition - offset * ratio;
        }
        return mScrollDirectionManager.reversed()
                ? Math.max(0, getScrollBarRange() - getScrollBarExtent() - logical)
                : logical;
    }

    public View getViewForPosition(final int position) {
        if (!mPositions.containsValue(position)) {
            return null;
        }
        for (final View view : mPositions.keySet()) {
            final Integer viewPosition = mPositions.get(view);
            if (viewPosition == position) {
                return view;
            }
        }

        return null;
    }

    private static final class RequestLayoutRunnable implements Runnable {
        private final ViewGroup mViewGroup;

        private RequestLayoutRunnable(final ViewGroup viewGroup) {
            mViewGroup = viewGroup;
        }

        @Override
        public void run() {
            mViewGroup.requestLayout();
        }
    }
}
