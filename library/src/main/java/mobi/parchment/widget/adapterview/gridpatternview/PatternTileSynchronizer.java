// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;

/**
 * Reconciles virtualized pattern tiles, retained focused/transformed pinned views, sticky headings,
 * and drawing order for {@link GridPatternLayoutManager}.
 */
final class PatternTileSynchronizer {
    enum Placement {
        CELL,
        ENTERING,
        RETAINED
    }

    private final GridPatternLayoutManager mLayout;
    private final ViewGroup mViewGroup;
    private final PatternStickyHeadingController mSticky;
    private final PatternDrawOrderHelper mDrawOrder;
    private final TransformedTiles mTransformedTiles;
    private final List<View> mPinned = new ArrayList<>();

    PatternTileSynchronizer(
            final GridPatternLayoutManager layout,
            final ViewGroup viewGroup,
            final PatternStickyHeadingController sticky,
            final PatternDrawOrderHelper drawOrder) {
        mLayout = layout;
        mViewGroup = viewGroup;
        mSticky = sticky;
        mDrawOrder = drawOrder;
        mTransformedTiles = new TransformedTiles(viewGroup);
    }

    boolean isPinned(final int position) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (mLayout.getPosition(mPinned.get(index)) == position) return true;
        }
        return false;
    }

    private boolean isPinnedView(final View view) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (mPinned.get(index) == view) return true;
        }
        return false;
    }

    private boolean hasPinnedInRange(final GridPatternGroup group) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (group.containsPosition(mLayout.getPosition(mPinned.get(index)))) return true;
        }
        return false;
    }

    boolean hasPinnedChildren() {
        return !mPinned.isEmpty();
    }

    void keepFocusedChildren(
            final GridPatternGroup leaving,
            final boolean hasSectionLookup,
            final PatternChapterIndex chapters) {
        if (leaving.firstPosition() < 0) return;
        final boolean heading =
                hasSectionLookup
                        && chapters != null
                        && chapters.hasPinnedHeaders()
                        && chapters.isPinnedHeader(
                                chapters.groupForPosition(leaving.firstPosition()));
        final View stickyView = mSticky.stickyView();
        for (int child = leaving.getNumberOfItems() - 1; child >= 0; child--) {
            final View view = leaving.getView(child);
            if (view != stickyView
                    && !heading
                    && !view.hasFocus()
                    && !mLayout.patternHasAccessibilityFocus(view)
                    && view.getMatrix().isIdentity()) {
                continue;
            }
            leaving.remove(child);
            mPinned.add(view);
        }
    }

    void releasePinnedChildren() {
        mSticky.resetAll();
        mDrawOrder.clearCustomDrawingOrder(false);
        for (int index = 0; index < mPinned.size(); index++) {
            mLayout.patternReleaseViewportView(mPinned.get(index));
        }
        mPinned.clear();
        mTransformedTiles.clear();
    }

    void regroupPinnedChildren(final View retained) {
        if (retained != null) mPinned.remove(retained);
        releasePinnedChildren();
        if (retained != null) mPinned.add(retained);
    }

    View takePinnedChildForUpdate() {
        mSticky.clearHeadingZ();
        return mPinned.isEmpty() ? null : mPinned.remove(mPinned.size() - 1);
    }

    private View takePinned(final int position) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (mLayout.getPosition(mPinned.get(index)) == position) return mPinned.remove(index);
        }
        return null;
    }

    void synchronizeViewportChildren(
            final List<GridPatternGroup> cells,
            final int viewportEnd,
            final boolean hasSectionLookup,
            final boolean circular) {
        final int generation = mLayout.patternBindingGeneration();
        final int clearCount = mLayout.patternPassiveClearCount();
        synchronizeTiles(cells, viewportEnd, generation, clearCount, hasSectionLookup, circular);
        if (cells.isEmpty() || mLayout.patternIsViewportPassValid(generation, clearCount)) return;
        for (int index = 0; index < cells.size(); index++) {
            cells.get(index).invalidateViewport();
        }
        mLayout.patternPostRequestLayout();
    }

    private void synchronizeTiles(
            final List<GridPatternGroup> cells,
            final int viewportEnd,
            final int generation,
            final int clearCount,
            final boolean hasSectionLookup,
            final boolean circular) {
        final boolean passive = mLayout.patternIsPassive();
        final int leadMargin = passive ? 0 : mLayout.patternLeadingAdmissionMargin();
        final int trailMargin = passive ? 0 : mLayout.patternTrailingAdmissionMargin();
        final int clipStart = passive ? mLayout.patternPassiveSceneClipStart() : -leadMargin;
        final int clipLength =
                passive ? (viewportEnd - clipStart) : (viewportEnd + leadMargin + trailMargin);
        if (!passive) mTransformedTiles.beginLayout();
        int childStart = 0;
        if (!mPinned.isEmpty() && !cells.isEmpty()) {
            final int firstCellPosition = cells.get(0).firstPosition();
            while (childStart < mViewGroup.getChildCount()) {
                final View leading = mViewGroup.getChildAt(childStart);
                if (!isPinnedView(leading) || mLayout.getPosition(leading) >= firstCellPosition) {
                    break;
                }
                childStart++;
            }
        }
        final boolean hadPins = !mPinned.isEmpty();
        final int sticky =
                passive
                        ? LayoutManager.INVALID_POSITION
                        : mSticky.resolvePinnedHeader(cells, hasSectionLookup, circular);
        final View previousSticky = mSticky.stickyView();
        mSticky.clearHeadingZIfStickyChanged(sticky);

        for (int cell = 0; cell < cells.size(); cell++) {
            final GridPatternGroup group = cells.get(cell);
            final int first = group.firstPosition();
            final int count = group.getLogicalItemCount();
            final int start = mLayout.getCellStart(group);
            final PatternGeometry geometry = group.geometry();
            final int selected =
                    passive ? LayoutManager.INVALID_POSITION : mLayout.patternSelectedPosition();
            final int restore =
                    passive
                            ? LayoutManager.INVALID_POSITION
                            : mLayout.patternFocusPositionToRestore();
            final int localStart = start - clipStart;
            final boolean groupHasPinned = hasPinnedInRange(group);
            final boolean groupHasRestore = group.containsPosition(restore);
            final boolean groupHasSticky = group.containsPosition(sticky);
            final boolean groupHasPreviousSticky =
                    previousSticky != null && group.viewForTile(0) == previousSticky;
            if (groupHasPreviousSticky && first != sticky) {
                placeTile(
                        previousSticky,
                        geometry.tile(0),
                        start,
                        first,
                        Placement.RETAINED,
                        generation,
                        clearCount);
                if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
            }
            if (groupHasSticky
                    && count == 1
                    && !groupHasPinned
                    && !groupHasRestore
                    && group.retainsSingleTile(0)) {
                childStart += 1;
                continue;
            }
            final boolean ordinaryWindow =
                    !groupHasPinned
                            && !groupHasRestore
                            && !groupHasSticky
                            && !groupHasPreviousSticky;
            if (ordinaryWindow
                    && group.retainsVisibleTiles(geometry, localStart, clipLength, selected)) {
                childStart += group.getNumberOfItems();
                continue;
            }
            final BitSet visibleTiles = mLayout.visibleTiles();
            geometry.visibleTiles(group, localStart, clipLength, selected, visibleTiles);
            if (!ordinaryWindow) group.invalidateViewport();
            includeRequiredPosition(selected, first, count);
            includeRequiredPosition(restore, first, count);
            includeRequiredPosition(sticky, first, count);
            if (groupHasPinned) {
                for (int pin = 0; pin < mPinned.size(); pin++) {
                    includeRequiredPosition(mLayout.getPosition(mPinned.get(pin)), first, count);
                }
            }
            if (!passive) syncGroupDetachmentViewport(cells, cell, first, viewportEnd);
            if (!detachHiddenTilesInGroup(group, passive, generation, clearCount)) return;

            int child = 0;
            for (int index = visibleTiles.nextSetBit(0);
                    index >= 0;
                    index = visibleTiles.nextSetBit(index + 1)) {
                if (child == group.getNumberOfItems() || group.tileIndex(child) != index) {
                    final PatternGeometry.Tile tile = geometry.tile(index);
                    final int position = first + index;
                    final int targetStart = position == sticky ? mSticky.stickyStart() : start;
                    View view = takePinned(position);
                    final Placement placement;
                    if (view == null) {
                        final int width =
                                View.MeasureSpec.makeMeasureSpec(
                                        tile.mWidth, View.MeasureSpec.EXACTLY);
                        final int height =
                                View.MeasureSpec.makeMeasureSpec(
                                        tile.mHeight, View.MeasureSpec.EXACTLY);
                        view =
                                mLayout.patternAttachTile(
                                        position,
                                        childStart + child,
                                        width,
                                        height,
                                        generation,
                                        clearCount);
                        if (view == null) return;
                        placement = Placement.ENTERING;
                    } else {
                        placement = Placement.RETAINED;
                    }
                    group.insert(child, index, view);
                    placeTile(view, tile, targetStart, position, placement, generation, clearCount);
                    if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
                }
                child++;
            }
            childStart += child;
        }
        if (passive) {
            mDrawOrder.clearCustomDrawingOrder(true);
            mLayout.commitPatternSectionDecorations();
            return;
        }
        positionPinnedChildren(cells, childStart, sticky, generation, clearCount, circular);
        if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
        mSticky.updateStickyView(
                sticky == LayoutManager.INVALID_POSITION
                        ? null
                        : mLayout.patternViewForPosition(sticky));
        if (cells.isEmpty()) {
            mDrawOrder.clearCustomDrawingOrder(true);
        } else if (hadPins
                || !mPinned.isEmpty()
                || previousSticky != null
                || mSticky.stickyView() != null
                || mDrawOrder.hasCustomDrawingOrder()) {
            mDrawOrder.restoreDrawingOrder(cells, mPinned, mSticky.stickyView());
        }
        mSticky.placeHeadingZ();
        mTransformedTiles.endLayout();
        mLayout.commitPatternSectionDecorations();
    }

    private boolean detachHiddenTilesInGroup(
            final GridPatternGroup group,
            final boolean passive,
            final int generation,
            final int clearCount) {
        final BitSet visibleTiles = mLayout.visibleTiles();
        final int direction =
                mLayout.patternBoundCacheScrollDirection(mLayout.patternFrameDisplacement());
        if (direction >= 0) {
            int removeChild = 0;
            while (removeChild < group.getNumberOfItems()) {
                final int index = group.tileIndex(removeChild);
                if (visibleTiles.get(index)) {
                    removeChild++;
                    continue;
                }
                final View view = group.getView(removeChild);
                if (!passive
                        && (view.hasFocus()
                                || mLayout.patternHasAccessibilityFocus(view)
                                || mTransformedTiles.keep(view, true))) {
                    visibleTiles.set(index);
                    group.invalidateViewport();
                    removeChild++;
                } else {
                    group.remove(removeChild);
                    mLayout.patternDetachViewportView(view);
                    if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return false;
                }
            }
        } else {
            for (int removeChild = group.getNumberOfItems() - 1; removeChild >= 0; removeChild--) {
                final int index = group.tileIndex(removeChild);
                if (visibleTiles.get(index)) continue;
                final View view = group.getView(removeChild);
                if (!passive
                        && (view.hasFocus()
                                || mLayout.patternHasAccessibilityFocus(view)
                                || mTransformedTiles.keep(view, true))) {
                    visibleTiles.set(index);
                    group.invalidateViewport();
                } else {
                    group.remove(removeChild);
                    mLayout.patternDetachViewportView(view);
                    if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return false;
                }
            }
        }
        return true;
    }

    private void syncGroupDetachmentViewport(
            final List<GridPatternGroup> cells,
            final int cell,
            final int first,
            final int viewportEnd) {
        int firstVisible = LayoutManager.INVALID_POSITION;
        for (int index = 0; index < cell; index++) {
            final GridPatternGroup earlier = cells.get(index);
            if (earlier.getNumberOfItems() > 0) {
                firstVisible = mLayout.getPosition(earlier.getView(0));
                break;
            }
        }
        if (firstVisible < 0) {
            final int firstBit = mLayout.visibleTiles().nextSetBit(0);
            if (firstBit >= 0) {
                firstVisible = first + firstBit;
            } else {
                for (int index = cell + 1; index < cells.size(); index++) {
                    final GridPatternGroup later = cells.get(index);
                    if (later.getNumberOfItems() > 0) {
                        firstVisible = mLayout.getPosition(later.getView(0));
                        break;
                    }
                    if (later.firstPosition() >= 0) {
                        firstVisible = later.firstPosition();
                        break;
                    }
                }
            }
        }

        int lastVisible = LayoutManager.INVALID_POSITION;
        for (int index = cells.size() - 1; index > cell; index--) {
            final GridPatternGroup later = cells.get(index);
            final int items = later.getNumberOfItems();
            if (items > 0) {
                lastVisible = mLayout.getPosition(later.getView(items - 1));
                break;
            }
            if (later.firstPosition() >= 0) {
                lastVisible = later.firstPosition();
                break;
            }
        }
        if (lastVisible < 0) {
            final int lastLength = mLayout.visibleTiles().length();
            if (lastLength > 0) {
                lastVisible = first + lastLength - 1;
            } else {
                for (int index = cell - 1; index >= 0; index--) {
                    final GridPatternGroup earlier = cells.get(index);
                    final int items = earlier.getNumberOfItems();
                    if (items > 0) {
                        lastVisible = mLayout.getPosition(earlier.getView(items - 1));
                        break;
                    }
                }
            }
        }

        mLayout.patternSyncBoundCacheViewportRange(
                firstVisible, lastVisible, mLayout.patternFrameDisplacement(), viewportEnd);
    }

    private void ensurePinned(
            final int position, final int childCount, final int generation, final int clearCount) {
        if (position < 0 || mLayout.patternViewForPosition(position) != null) return;
        final View view =
                mLayout.patternAttachTile(
                        position,
                        childCount + mPinned.size(),
                        mLayout.patternChildWidthMeasureSpec(position),
                        mLayout.patternChildHeightMeasureSpec(position),
                        generation,
                        clearCount);
        if (view != null) mPinned.add(view);
    }

    private void positionPinnedChildren(
            final List<GridPatternGroup> cells,
            final int childCount,
            final int sticky,
            final int generation,
            final int clearCount,
            final boolean circular) {
        if (cells.isEmpty()) return;
        final int restore = mLayout.patternFocusPositionToRestore();
        final int retained = mPinned.size();
        ensurePinned(restore, childCount, generation, clearCount);
        if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
        ensurePinned(sticky, childCount, generation, clearCount);
        if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
        if (mPinned.isEmpty()) return;
        final GridPatternGroup first = cells.get(0);
        final long origin =
                mLayout.patternIndexedCellStart(mLayout.getCellPosition(first.firstPosition()));
        for (int index = mPinned.size() - 1; index >= 0; index--) {
            final View view = mPinned.get(index);
            final int position = mLayout.getPosition(view);
            final int cell = mLayout.getCellPosition(position);
            final int cellStart;
            if (position == sticky) {
                cellStart = mSticky.stickyStart();
            } else {
                long relative = mLayout.patternIndexedCellStart(cell) - origin;
                if (circular) {
                    final long cycle = mLayout.patternIndexedCellStart(mLayout.patternCellCount());
                    if (relative > cycle / 2) relative -= cycle;
                    else if (relative < -cycle / 2) relative += cycle;
                }
                final long offset = mLayout.getCellStart(first) + relative;
                cellStart =
                        (int)
                                Math.max(
                                        -Integer.MAX_VALUE / 2,
                                        Math.min(Integer.MAX_VALUE / 2, offset));
            }
            final GridPatternGroupDefinition definition = mLayout.definitionForCellPosition(cell);
            final PatternGeometry geometry = mLayout.geometryFor(definition);
            final PatternGeometry.Tile tile =
                    geometry.tile(position - mLayout.patternFirstAdapterPositionInCell(cell));
            final Placement placement = index < retained ? Placement.RETAINED : Placement.ENTERING;
            placeTile(view, tile, cellStart, position, placement, generation, clearCount);
            if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
            if (position != sticky
                    && position != restore
                    && !view.hasFocus()
                    && !mLayout.patternHasAccessibilityFocus(view)
                    && !mTransformedTiles.keep(view, false)) {
                mPinned.remove(index);
                mLayout.patternDetachViewportView(view);
                if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
            }
        }
    }

    private void includeRequiredPosition(final int position, final int first, final int count) {
        final int index = position - first;
        if (index >= 0 && index < count) mLayout.visibleTiles().set(index);
    }

    void placeTile(
            final View view,
            final PatternGeometry.Tile tile,
            final int cellStart,
            final int position,
            final Placement placement,
            final int generation,
            final int clearCount) {
        final boolean vertical = mLayout.isVerticalScroll();
        final int breadthStart = mLayout.patternStartBreadthPadding();
        final int logicalLeft = (vertical ? breadthStart : cellStart) + tile.mLeft;
        final int logicalTop = (vertical ? cellStart : breadthStart) + tile.mTop;
        final ScrollDirectionManager direction = mLayout.patternDirection();
        final int left;
        final int top;
        final int right;
        final int bottom;
        if (vertical) {
            left = logicalLeft;
            right = logicalLeft + tile.mWidth;
            top = direction.start(logicalTop, logicalTop + tile.mHeight);
            bottom = direction.end(logicalTop, logicalTop + tile.mHeight);
        } else {
            left = direction.start(logicalLeft, logicalLeft + tile.mWidth);
            right = direction.end(logicalLeft, logicalLeft + tile.mWidth);
            top = logicalTop;
            bottom = logicalTop + tile.mHeight;
        }
        final boolean selected = mLayout.patternIsViewSelected(position);
        if (view.isSelected() != selected) {
            view.setSelected(selected);
            if (placement != Placement.CELL
                    && !mLayout.patternIsViewportPassValid(generation, clearCount)) {
                return;
            }
        }
        final int width = right - left;
        final int height = bottom - top;
        if (placement == Placement.RETAINED) {
            final int widthSpec =
                    View.MeasureSpec.makeMeasureSpec(width, mLayout.getChildWidthMeasureSpecMode());
            final int heightSpec =
                    View.MeasureSpec.makeMeasureSpec(
                            height, mLayout.getChildHeightMeasureSpecMode());
            final boolean measured = mLayout.patternIsChildMeasuredFor(view, widthSpec, heightSpec);
            if (measured
                    && view.isLaidOut()
                    && view.getWidth() == width
                    && view.getHeight() == height) {
                direction.offsetView(view, left - view.getLeft(), top - view.getTop());
                return;
            }
            if (!measured) {
                mLayout.patternViewManager().measureView(view, widthSpec, heightSpec);
                if (!mLayout.patternIsViewportPassValid(generation, clearCount)) return;
            }
        }
        view.layout(left, top, right, bottom);
    }
}
