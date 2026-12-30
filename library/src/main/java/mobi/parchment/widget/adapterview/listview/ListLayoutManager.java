// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.LinearExtentBridge;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

/** Layout manager for linear vertical or horizontal {@link ListView} collections. */
public class ListLayoutManager extends LayoutManager<View> {

    private static final int ONE_VIEW = 1;
    private final boolean mCircular;
    private long mItemStep;
    private ItemExtentIndex mExtents;
    private MeasuredRows mReplay;
    private int mSourceNeighbor = INVALID_POSITION;
    private Adapter mLastHintAdapter;
    private int mLastFixedHint;
    private long mLastVariableHint;
    private long mSceneHintToken;

    /**
     * Creates a linear list layout manager.
     *
     * @param viewGroup host collection view
     * @param onSelectedListener callback notified when the selected position changes
     * @param adapterViewManager view binding and recycling coordinator
     * @param attributes layout configuration attributes
     */
    public ListLayoutManager(
            final ViewGroup viewGroup,
            final OnSelectedListener onSelectedListener,
            final AdapterViewManager adapterViewManager,
            final LayoutManagerAttributes attributes) {
        super(viewGroup, onSelectedListener, adapterViewManager, attributes);
        mCircular = attributes.isCircularScroll();
    }

    boolean isCircularScroll() {
        return mCircular;
    }

    /**
     * Returns whether this list layout manager uses the standard linear extent index and list
     * geometry. Subclasses with custom 2D or carousel placement override this to {@code false}.
     *
     * @return {@code true} for standard linear list layout managers
     */
    protected boolean usesStandardLinearExtentIndex() {
        return getClass() == ListLayoutManager.class;
    }

    @Override
    protected boolean usesDeferredRtlMeasurement() {
        return getClass() == ListLayoutManager.class
                && getAdapterViewManager().getClass() == AdapterViewManager.class;
    }

    @Override
    protected boolean supportsTabFocusNavigation() {
        return usesStandardLinearExtentIndex();
    }

    @Override
    protected int tailFixedItemExtent() {
        final Adapter adapter = resolveHostAdapter();
        if (adapter instanceof FixedItemExtentProvider) {
            return ((FixedItemExtentProvider) adapter)
                    .getFixedItemExtent(mViewGroup, isVerticalScroll());
        }
        return -1;
    }

    @Override
    protected int tailHintedItemExtent(final int position) {
        final Adapter adapter = resolveHostAdapter();
        if (adapter instanceof ItemExtentProvider) {
            return ((ItemExtentProvider) adapter)
                    .getItemExtent(position, mViewGroup, isVerticalScroll());
        }
        return -1;
    }

    @Override
    protected int mediaDimension(final int position, final boolean width) {
        if (width == isVerticalScroll()) return MediaTarget.UNKNOWN_SIZE;
        final Adapter adapter = resolveHostAdapter();
        final int extent;
        if (adapter instanceof FixedItemExtentProvider)
            extent =
                    ((FixedItemExtentProvider) adapter)
                            .getFixedItemExtent(mViewGroup, isVerticalScroll());
        else if (adapter instanceof ItemExtentProvider)
            extent =
                    ((ItemExtentProvider) adapter)
                            .getItemExtent(position, mViewGroup, isVerticalScroll());
        else return MediaTarget.UNKNOWN_SIZE;
        return extent > 0 ? extent : MediaTarget.UNKNOWN_SIZE;
    }

    @Override
    protected boolean usesStandardCellLayout() {
        return usesStandardLinearExtentIndex();
    }

    @Override
    public void destroy() {
        mLastHintAdapter = null;
        super.destroy();
    }

    @Override
    protected void beginSceneGeometryFrame() {
        if (mExtents != null) {
            mExtents.resetFramePatchBudget();
        }
    }

    @Override
    protected long sceneHintGeneration() {
        final Adapter adapter = resolveHostAdapter();
        if (adapter == null) return 0L;
        final int fixedHint =
                adapter instanceof FixedItemExtentProvider
                        ? ((FixedItemExtentProvider) adapter)
                                .getFixedItemExtent(mViewGroup, isVerticalScroll())
                        : 0;
        final long variableHint =
                adapter instanceof ItemExtentProvider
                        ? ((ItemExtentProvider) adapter)
                                .getItemExtentGeneration(mViewGroup, isVerticalScroll())
                        : 0L;
        final Adapter current = resolveHostAdapter();
        if (current != adapter) {
            mLastHintAdapter = null;
            mSceneHintToken++;
            return mSceneHintToken;
        }
        if (adapter != mLastHintAdapter
                || fixedHint != mLastFixedHint
                || variableHint != mLastVariableHint) {
            mLastHintAdapter = adapter;
            mLastFixedHint = fixedHint;
            mLastVariableHint = variableHint;
            mSceneHintToken++;
        }
        return mSceneHintToken;
    }

    @Override
    protected boolean preparePixelIndex() {
        mReplay = null;
        mItemStep = 0L;
        if (!usesStandardLinearExtentIndex() || getCellSpacing() < 0) {
            return false;
        }
        final Adapter adapter = resolveHostAdapter();
        if (adapter == null) {
            return false;
        }
        if (adapter instanceof FixedItemExtentProvider && prepareFixedIndex(adapter)) {
            return true;
        }
        if (!(adapter instanceof ItemExtentProvider)) {
            invalidatePixelIndex();
            return false;
        }
        return prepareVariableIndex((ItemExtentProvider) adapter);
    }

    private boolean prepareFixedIndex(final Adapter adapter) {
        final int extent =
                ((FixedItemExtentProvider) adapter)
                        .getFixedItemExtent(mViewGroup, isVerticalScroll());
        if (extent <= 0) {
            return false;
        }
        for (int index = 0; index < mCells.size(); index++) {
            final int measuredExtent = getCellSize(mCells.get(index));
            if (measuredExtent != extent) {
                return false;
            }
        }
        mItemStep = (long) extent + getCellSpacing();
        final boolean validStep = mItemStep > 0L;
        if (validStep && mExtents != null) {
            mExtents.retire();
            mExtents = null;
        }
        return validStep;
    }

    private boolean prepareVariableIndex(final ItemExtentProvider provider) {
        mItemStep = 0L;
        final int count = getCellCount();
        for (int index = 0; index < mCells.size(); index++) {
            if (mCells.get(index).isLayoutRequested()) {
                invalidatePixelIndex();
                return false;
            }
        }
        final ItemExtentIndex previous = mExtents;
        if (previous == null || !previous.matches(provider, count, this)) {
            if (previous != mExtents) {
                return false;
            }
            invalidatePixelIndex();
            final ItemExtentIndex fresh = new ItemExtentIndex(provider, count, this, mViewGroup);
            mExtents = fresh;
            fresh.build();
        }
        final ItemExtentIndex current = mExtents;
        if (current == null || !current.isKnown()) {
            return false;
        }
        current.prepareFrame();
        if (!current.isReadyForSeek()) {
            return false;
        }
        final ItemExtentIndex.Mutation mutation = current.mutation();
        for (int index = 0; index < mCells.size() && current.isReadyForSeek(); index++) {
            final View row = mCells.get(index);
            final int position = getPosition(row);
            final int extent = getCellSize(row);
            current.observeDrawn(position, extent);
            if (!mutation.isCurrent()) {
                return false;
            }
        }
        return current.isReadyForSeek() && mutation.isCurrent();
    }

    @Override
    protected boolean prepareFiniteSeek(final boolean prepend) {
        if (preparePixelIndex()) {
            // Binding here could replace the adapter before the old window is detached.
            // Wait until the destination is laid out before measuring either gap edge.
            mSourceNeighbor = gapNeighbor(prepend);
            return true;
        }
        final boolean cannotSeek =
                mCircular || mExtents == null || mCells.isEmpty() || getCellSpacing() < 0;
        if (cannotSeek) {
            return false;
        }
        final MeasuredRows measured = mExtents.measured();
        if (measured == null) {
            return false;
        }
        final int spacing = getCellSpacing();
        observeDrawnCells(measured, spacing);
        if (mCells.isEmpty()) {
            return false;
        }
        final int first = getPosition(mCells.get(0));
        final int lastIndex = mCells.size() - 1;
        final int last = getPosition(mCells.get(lastIndex));
        if (!measured.prepare(first, last, prepend)) {
            return false;
        }
        mReplay = measured;
        return true;
    }

    @Override
    protected void abortFiniteSeek() {
        mSourceNeighbor = INVALID_POSITION;
        mReplay = null;
        if (mExtents != null) {
            mExtents.finishSeek();
        }
        final boolean canRecordDrawn =
                !mCircular && mExtents != null && !mCells.isEmpty() && getCellSpacing() >= 0;
        if (!canRecordDrawn) {
            return;
        }
        final MeasuredRows measured = mExtents.measured();
        if (measured != null) {
            observeDrawnCells(measured, getCellSpacing());
        }
    }

    @Override
    protected void finishFiniteSeek() {
        mSourceNeighbor = INVALID_POSITION;
        mReplay = null;
        if (mExtents != null) {
            mExtents.finishSeek();
        }
    }

    @Override
    protected void beginIndexedSeek(
            final int sourceCell, final int destinationCell, final boolean clamped) {
        if (mReplay == null && mItemStep == 0L && mExtents != null && mExtents.isKnown()) {
            mExtents.beginSeek(sourceCell, destinationCell, clamped);
        }
    }

    @Override
    protected boolean indexedSeekNeedsReseek() {
        if (mReplay != null || mItemStep != 0L || mExtents == null) {
            return false;
        }
        if (!mCircular && mExtents.hasPrefixCorrections()) {
            final boolean forward = mExtents.seekForward();
            final int source = mSourceNeighbor;
            mSourceNeighbor = INVALID_POSITION;
            if (!verifyGapEdge(source, !forward)) {
                return false;
            }
            final int destination = gapNeighbor(forward);
            if (!verifyGapEdge(destination, forward)) {
                return false;
            }
        }
        return mExtents.seekNeedsReseek();
    }

    private int gapNeighbor(final boolean before) {
        final ItemExtentIndex current = mExtents;
        if (current == null || !current.hasPrefixCorrections() || mCells.isEmpty()) {
            return INVALID_POSITION;
        }
        final int drawn = mCells.size();
        final int edge = before ? 0 : drawn - 1;
        final int position = getPosition(mCells.get(edge));
        // With exactly two drawn rows, neither step has a measured neighbor on both sides.
        final boolean checkInner = drawn == 2;
        return current.uncheckedNeighbor(position, before, checkInner);
    }

    private boolean verifyGapEdge(final int skipped, final boolean before) {
        if (skipped < 0) {
            return true;
        }
        final ItemExtentIndex current = mExtents;
        // Obtain and recycle a measured neighbor through the ordinary observation path.
        final ItemExtentIndex.Mutation mutation = current.mutation();
        itemEndInCell(skipped);
        if (mutation.isCurrent()) {
            final int next = current.uncheckedNeighbor(skipped, before, true);
            if (next >= 0) {
                itemEndInCell(next);
            }
        }
        return mutation.isCurrent();
    }

    @Override
    protected void failIndexedSeek() {
        if (mReplay == null && mItemStep == 0L && mExtents != null) {
            mExtents.failSeek();
        }
        invalidateScenePixelIndex();
    }

    private void observeDrawnCells(final MeasuredRows measured, final int spacing) {
        for (int index = 0; index < mCells.size(); index++) {
            final View row = mCells.get(index);
            final int position = getPosition(row);
            final int extent = getCellSize(row);
            measured.observe(position, extent, spacing);
        }
    }

    @Override
    protected boolean hasFastTotalExtent() {
        if (mReplay != null) {
            return false;
        }
        if (mItemStep != 0L) {
            return true;
        }
        return mExtents != null && mExtents.hasFastTotalExtent();
    }

    @Override
    protected boolean measuredIndexIsValid() {
        if (mReplay != null) {
            return mReplay.isValid();
        }
        final boolean hasFixedStep = mItemStep != 0L;
        final boolean hasKnownExtents = mExtents != null && mExtents.isKnown();
        return hasFixedStep || hasKnownExtents;
    }

    @Override
    protected boolean isScenePixelIndexCurrent() {
        if (mReplay != null) {
            return false;
        }
        if (mItemStep != 0L) {
            return getCellSpacing() >= 0 && mItemStep > 0L;
        }
        return mExtents != null
                && mExtents.isKnown()
                && mExtents.isReadyForSeek()
                && mExtents.matchesEnvironment();
    }

    @Override
    protected boolean onItemsPrependedGeometry(final int insertedCount) {
        if (!usesStandardLinearExtentIndex()) {
            return super.onItemsPrependedGeometry(insertedCount);
        }
        if (insertedCount <= 0) {
            return false;
        }
        if (mItemStep != 0L) {
            mReplay = null;
            invalidateScenePixelIndex();
            return false;
        }
        if (mExtents != null && mExtents.isKnown()) {
            mReplay = null;
            if (getClass() == ListLayoutManager.class
                    && LinearExtentBridge.deferPrepend(this, insertedCount)) {
                invalidateScenePixelIndex();
                return false;
            }
            final ItemExtentIndex current = mExtents;
            final int count = getCellCount();
            if (current != mExtents || current.coversCount(count)) return false;
            if (current.coversCount(count - insertedCount)
                    && current.onItemsPrepended(insertedCount)) {
                invalidateScenePixelIndex();
                return false;
            }
        }
        invalidatePixelIndex();
        return false;
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        if (structureChanged || mExtents == null || !mExtents.isKnown()) {
            invalidatePixelIndex();
            return false;
        }
        mReplay = null;
        mItemStep = 0L;
        mExtents.onRangeChanged(firstPosition, endPosition);
        invalidateScenePixelIndex();
        return false;
    }

    @Override
    protected void invalidatePixelIndex() {
        mReplay = null;
        mItemStep = 0L;
        if (mExtents != null) {
            mExtents.retire();
        }
        mExtents = null;
        invalidateScenePixelIndex();
    }

    @Override
    protected long getIndexedCellStart(final int cell) {
        if (mReplay != null) {
            return mReplay.start(cell);
        }
        if (mItemStep != 0L) {
            return cell * mItemStep;
        }
        return mExtents == null ? -1L : mExtents.start(cell);
    }

    @Override
    protected int findIndexedCell(final long minimumNextStart, final int count) {
        if (mReplay != null) {
            return mReplay.find(minimumNextStart);
        }
        if (mItemStep != 0L) {
            final long index = Math.floorDiv(minimumNextStart - 1L, mItemStep);
            final long maxCell = count - 1L;
            return (int) Math.max(0L, Math.min(maxCell, index));
        }
        if (mExtents != null) {
            return mExtents.find(minimumNextStart);
        }
        return super.findIndexedCell(minimumNextStart, count);
    }

    @Override
    protected int estimateAverageItemExtent() {
        if (usesStandardLinearExtentIndex()) {
            if (mItemStep > 0L) {
                return (int) Math.min(Integer.MAX_VALUE, mItemStep);
            }
            if (mExtents != null && mExtents.isKnown() && mExtents.hasFastTotalExtent()) {
                final int count = getAdapterCount();
                if (count > 0) {
                    final long total = mExtents.start(count);
                    if (total > 0L) {
                        return (int)
                                Math.max(
                                        1L,
                                        Math.min(
                                                Integer.MAX_VALUE,
                                                Math.round((double) total / (double) count)));
                    }
                }
            }
        }
        return super.estimateAverageItemExtent();
    }

    @Override
    protected boolean resolvePixelRange(
            final long startDeltaPx,
            final long endDeltaPx,
            final int viewportSize,
            final int[] outFirstLast) {
        if (usesStandardLinearExtentIndex()
                && !isCircularScroll()
                && !mCells.isEmpty()
                && endDeltaPx >= startDeltaPx) {
            final int count = getAdapterCount();
            final boolean indexed =
                    mItemStep > 0L
                            || (mExtents != null
                                    && mExtents.isKnown()
                                    && mExtents.isReadyForSeek());
            if (count > 0 && indexed) {
                final View firstDrawn = mCells.get(0);
                final int firstPos = getPosition(firstDrawn);
                final long origin = firstPos >= 0 ? getIndexedCellStart(firstPos) : -1L;
                if (origin >= 0L) {
                    final long currentStart =
                            origin + getStartSizePadding() - getCellStart(firstDrawn);
                    final long span = Math.max(0L, endDeltaPx - startDeltaPx);
                    long absStart = currentStart + startDeltaPx;
                    long absEnd = currentStart + endDeltaPx;
                    if (absEnd <= 0L) {
                        absStart = 0L;
                        absEnd = Math.max(1L, span);
                    } else if (absStart < 0L) {
                        absStart = 0L;
                    }
                    if (hasFastTotalExtent()) {
                        final long total = getIndexedCellStart(count);
                        if (total > 0L && absStart >= total) {
                            absEnd = total;
                            absStart = Math.max(0L, total - Math.max(1L, span));
                        }
                    }
                    final int first = findIndexedCell(Math.max(1L, absStart + 1L), count);
                    final int last = findIndexedCell(Math.max(1L, absEnd), count);
                    if (first >= 0 && last >= 0) {
                        outFirstLast[0] = Math.max(0, Math.min(count - 1, first));
                        outFirstLast[1] = Math.max(outFirstLast[0], Math.min(count - 1, last));
                        return true;
                    }
                }
            }
        }
        return super.resolvePixelRange(startDeltaPx, endDeltaPx, viewportSize, outFirstLast);
    }

    @Override
    protected View readingRow(final int viewportEnd) {
        final View first = mCells.get(0);
        final int leading = getStartSizePadding();
        final int trailing = viewportEnd - getEndSizePadding();
        if (getPosition(first) == 0 && getCellStart(first) >= leading) return first;
        final View focus = mViewGroup.getFocusedChild();
        if (focus != null && getCellEnd(focus) > leading && getCellStart(focus) < trailing) {
            return focus;
        }
        View firstVisible = null;
        for (final View row : mCells) {
            final int start = getCellStart(row);
            final int end = getCellEnd(row);
            if (end <= leading || end <= start) continue;
            if (start >= trailing) break;
            if (firstVisible == null) firstVisible = row;
            if (start >= leading && end <= trailing) return row;
        }
        return firstVisible;
    }

    @Override
    public void measure(final View view, final ViewGroup viewGroup) {
        if (mExtents != null && view.isLayoutRequested()) invalidatePixelIndex();
        final int heightMeasureSpec = getChildHeightMeasureSpec(0);
        final int widthMeasureSpec = getChildWidthMeasureSpec(0);

        mAdapterViewManager.measureView(view, widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    public View getLastAdapterPositionView(View view) {
        return view;
    }

    @Override
    public View getFirstAdapterPositionView(View view) {
        return view;
    }

    @Override
    protected int getFirstAdapterPositionInCell(int cellPosition) {
        return cellPosition;
    }

    @Override
    protected int getDrawPosition(List<View> views, int drawCellPosition) {
        return drawCellPosition;
    }

    @Override
    protected int getChildWidthMeasureSpecMode() {
        if (isVerticalScroll()) {
            final int widthMeasureSpec = getWidthMeasureSpec();
            return View.MeasureSpec.getMode(widthMeasureSpec);
        }
        return View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
    }

    @Override
    protected int getChildHeightMeasureSpecMode() {
        if (isVerticalScroll()) {
            return View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        }
        final int heightMeasureSpec = getHeightMeasureSpec();
        return View.MeasureSpec.getMode(heightMeasureSpec);
    }

    @Override
    protected int getLastAdapterPositionInCell(final int cellPosition) {
        return cellPosition;
    }

    @Override
    protected int getCellCount() {
        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int adapterCount = adapterViewManager.getAdapterCount();
        return adapterCount;
    }

    @Override
    protected int getChildHeightMeasureSpecSize(int position) {
        return getMaxMeasureHeight();
    }

    private int getMaxMeasureHeight() {
        final ViewGroup viewGroup = getViewGroup();
        final int viewGroupMeasuredHeight =
                ViewGroupUtilities.getViewGroupMeasuredHeightPadding(viewGroup);
        final int maxHeight = viewGroupMeasuredHeight;
        return maxHeight;
    }

    @Override
    protected int getChildWidthMeasureSpecSize(int position) {
        return getMaxMeasureWidth();
    }

    private int getMaxMeasureWidth() {
        final ViewGroup viewGroup = getViewGroup();
        final int viewGroupMeasuredWidth =
                ViewGroupUtilities.getViewGroupMeasuredWidthPadding(viewGroup);
        final int maxWidth = viewGroupMeasuredWidth;
        return maxWidth;
    }

    @Override
    protected boolean canShiftDrawnCells() {
        return true;
    }

    @Override
    protected int getCellPosition(int adapterPosition) {
        return adapterPosition;
    }

    @Override
    public int getCellStart(final View view) {
        return getViewStart(view);
    }

    @Override
    public int getCellEnd(final View view) {
        return getViewEnd(view);
    }

    @Override
    public View getView(final View view) {
        return view;
    }

    @Override
    public int getCellSize(final View view) {
        return getViewSize(view);
    }

    @Override
    public int getCellBreadth(final View view) {
        return getViewBreadth(view);
    }

    @Override
    public View getLastView(final View view) {
        return view;
    }

    @Override
    public View getFirstView(final View view) {
        return view;
    }

    @Override
    public int getCellViewCount(final View view) {
        return ONE_VIEW;
    }

    @Override
    public View getCellView(final View view, final int viewIndex) {
        return view;
    }

    @Override
    public List<View> getViews(final View view) {
        final List<View> views = new ArrayList<View>(1);
        views.add(view);
        return views;
    }

    @Override
    protected View getCell(int adapterPosition) {
        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int widthMeasureSpec = getChildWidthMeasureSpec(0);
        final int heightMeasureSpec = getChildHeightMeasureSpec(0);

        final View view =
                adapterViewManager.getView(
                        mViewGroup, adapterPosition, widthMeasureSpec, heightMeasureSpec);
        final int extent = getCellSize(view);
        if (mItemStep != 0L && (long) extent + getCellSpacing() != mItemStep) {
            mItemStep = 0L;
            reportScenePixelIndexDisagreed();
        } else if (mExtents != null) {
            final ItemExtentIndex extents = mExtents;
            final boolean wasKnown = extents.isKnown();
            if (hasSceneGeometry()) {
                extents.observeDrawn(adapterPosition, extent);
            } else {
                extents.observe(adapterPosition, extent);
            }
            if (wasKnown && (mExtents != extents || !extents.isKnown())) {
                reportScenePixelIndexDisagreed();
            }
        }
        return view;
    }

    @Override
    public void layoutCell(
            final View view,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing) {
        final boolean isSelected = isViewSelected(firstAdapterPositionInCell);
        final int generation = bindingGeneration();
        view.setSelected(isSelected);
        if (generation != bindingGeneration()) return;

        final int viewBreadth = getViewBreadth(view);
        final int viewBreadthStart = (breadth - viewBreadth) / 2;
        final int viewBreadthEnd = viewBreadthStart + viewBreadth;
        getScrollDirectionManager()
                .layout(view, cellStart, cellEnd, viewBreadthStart, viewBreadthEnd);
    }
}
