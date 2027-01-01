// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;

/**
 * Owns passive parallax scene projection, {@link PassiveWindow} reconciliation, scene clipping, and
 * scratch buffer reuse on behalf of {@link LayoutManager}.
 */
final class PassiveSceneReconciler<Cell> {
    private enum PassiveChange {
        NONE,
        MOVED,
        RESIZED
    }

    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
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

    PassiveSceneReconciler(final LayoutManager<Cell> layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    SceneGeometry<Cell> sceneGeometry() {
        if (mSceneGeometry == null) mSceneGeometry = new SceneGeometry<>(mLayout);
        mSceneGeometry.beginFrame();
        return mSceneGeometry;
    }

    boolean hasSceneGeometry() {
        return mSceneGeometry != null;
    }

    void invalidateScenePixelIndex() {
        if (mSceneGeometry != null) mSceneGeometry.invalidateIndex();
    }

    void reportScenePixelIndexDisagreed() {
        if (mSceneGeometry != null) mSceneGeometry.disagreed();
    }

    void reconfigureSceneGeometry() {
        if (mSceneGeometry != null) mSceneGeometry.reconfigured();
    }

    void onMeasured() {
        if (mSceneGeometry != null) {
            mSceneNeedsLayout = true;
            mSceneGeometry.measured();
        }
    }

    int passiveClearCount() {
        return mPassiveClearCount;
    }

    boolean isPassive() {
        return mPassiveWindow != null;
    }

    boolean isPassiveSceneIsolated() {
        return mSceneIsolated;
    }

    int sceneClipStart() {
        return mViewGroup.getClipToPadding() ? mLayout.getStartSizePadding() : 0;
    }

    int passiveSceneClipStart() {
        return mPassiveWindow != null ? mPassiveWindow.admitClipStart() : sceneClipStart();
    }

    private int sceneClipEnd() {
        final int end = mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        return mViewGroup.getClipToPadding() ? end - mLayout.getEndSizePadding() : end;
    }

    int passiveEdgeDistancePx(final int adapterDirection) {
        if (mLayout.mCells.isEmpty() || adapterDirection == 0) return 0;
        if (adapterDirection > 0)
            return Math.max(0, mLayout.mWindow.nextCellOffset() - sceneClipEnd());
        return Math.max(
                0, sceneClipStart() - (mLayout.mWindow.offset() - mLayout.getCellSpacing()));
    }

    Cell drawnScene(final int ordinal) {
        final int count = mLayout.getCellCount();
        if (mLayout.mCells.isEmpty() || count <= 0) return null;
        final long index =
                Math.floorMod((long) ordinal - mLayout.mWindow.startCellPosition(), (long) count);
        return index < mLayout.mCells.size() ? mLayout.mCells.get((int) index) : null;
    }

    int measureScene(final int ordinal, final boolean jumpingGrid) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int generation = views.bindingGeneration();
        final int clears = mPassiveClearCount;
        final int first = mLayout.getFirstAdapterPositionInCell(ordinal);
        final Cell probe = mLayout.getLayoutCell(first);
        final int extent = mLayout.getCellSize(probe);
        final int count = mLayout.getCellViewCount(probe);
        final boolean retainBound =
                isPassive()
                        && clears == mPassiveClearCount
                        && views.getPrefetchCount() > 0
                        && generation == views.bindingGeneration();
        for (int index = 0; index < count; index++) {
            final View view = mLayout.getCellView(probe, index);
            if (jumpingGrid && generation == mLayout.bindingGeneration()) {
                views.scrapForUpdate(view, null);
            } else if (retainBound) {
                views.recycleDetached(view);
            } else {
                views.recycleMeasured(view, generation);
            }
        }
        mLayout.retireCell(probe);
        return extent;
    }

    void clearScratchOnDestroy() {
        mPassiveScratch = null;
        mPassiveOutgoing = null;
    }

    void setPassive(final boolean passive) {
        mLayout.mPrefetch.resetPassiveAndPlannedState();
        mLayout.mWindow.clearAdmissionMargins();
        mLayout.mRequests.cancelReveal();
        mLayout.mRequests.clearPendingJump();
        if (mSceneGeometry != null) mSceneGeometry.reconfigured();
        mLayout.releaseDrawnCells();
        if (passive) {
            mLayout.releasePinnedChildren();
            mLayout.setHostChildrenDrawingOrderEnabled(false);
            mLayout.mAdapterViewManager.clearBoundCacheKinematics();
        }
        mLayout.mAdapterViewManager.finishUpdateLayout(false);
        mLayout.finishDetachedViews();
        mLayout.mWindow.resetWindowOrigin();
        mPassiveWindow = passive ? new PassiveWindow<>(mLayout, sceneGeometry()) : null;
        if (!passive) {
            mPassiveScratch = null;
            mPassiveOutgoing = null;
        }
    }

    void clearScene() {
        mLayout.clearPressedView();
        mPassiveClearCount++;
        final boolean hadCells = !mLayout.mCells.isEmpty();
        mLayout.releaseDrawnCells();
        mLayout.finishDetachedViews();
        mLayout.mLayoutCellCount = 0;
        mLayout.mLayoutSize = 0;
        invalidatePassiveView(hadCells, false);
    }

    private boolean isPassivePassValid(
            final long generation, final int clearCount, final AdapterViewHandler host) {
        return generation == mSceneGeometry.generation()
                && clearCount == mPassiveClearCount
                && mLayout.mCellHost == host;
    }

    private void invalidatePassiveView(final boolean force, final boolean moved) {
        final LayoutHostPort host = mLayout.mHostPort;
        if (host != null) {
            host.invalidatePassiveScene(force, moved);
        } else if (force || moved) {
            mViewGroup.invalidate();
        }
    }

    void placeScene(
            final AdapterViewHandler host,
            final long occurrence,
            final long start,
            final boolean single,
            final boolean wrap,
            final int line) {
        mLayout.getScrollDirectionManager()
                .setViewport(
                        mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup));
        final long generation = mSceneGeometry.generation();
        final int clearCount = mPassiveClearCount;
        final int padding = mLayout.getStartSizePadding();
        final int clipStart = sceneClipStart();
        final int clipEnd = sceneClipEnd();
        final boolean clipModeChanged = mSceneIsolated != single;
        mSceneIsolated = single;
        final PassiveWindow<Cell> window = mPassiveWindow;
        final float logicalSubpixel = mLayout.logicalSubpixelOffset();
        window.locate(
                occurrence,
                start + padding,
                single,
                wrap,
                clipStart,
                clipEnd,
                line + padding,
                logicalSubpixel);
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
                && mLayout.mCells.size() == mPassiveWindow.size()
                && mLayout.mWindow.startCellPosition() == mPassiveWindow.first()
                && mLayout.mWindow.offset() == mPassiveWindow.start()) {
            if (clipModeChanged) invalidatePassiveView(true, false);
            return;
        }
        mSceneClipStart = admitClipStart;
        mSceneClipEnd = admitClipEnd;
        mSceneBaseClipStart = clipStart;
        mSceneBaseClipEnd = clipEnd;
        mLayout.mCellHost = host;
        mSceneOrderChanged = false;
        final boolean neededLayout = mSceneNeedsLayout;
        boolean moved = false;
        boolean completed = false;
        mLayout.mAdapterViewManager.beginPassiveLayoutPass();
        mLayout.mAdapterViewManager.beginSceneBindings();
        try {
            int corrections = 0;
            do {
                final PassiveChange change =
                        reconcilePassiveWindow(
                                generation, clearCount, admitClipStart, admitClipEnd);
                moved |= change != PassiveChange.NONE;
                if (change != PassiveChange.RESIZED
                        || single
                        || !isPassivePassValid(generation, clearCount, host)) {
                    break;
                }
                if (++corrections > mLayout.getCellCount()) {
                    mLayout.postRequestLayout();
                    break;
                }
                window.locate(
                        occurrence,
                        start + padding,
                        false,
                        wrap,
                        clipStart,
                        clipEnd,
                        line + padding,
                        mLayout.logicalSubpixelOffset());
                if (window.size() == 0) {
                    completed = true;
                    clearScene();
                    return;
                }
                if (mLayout.mCells.size() == window.size()
                        && mLayout.mWindow.startCellPosition() == window.first()
                        && mLayout.mWindow.offset() == window.start()) {
                    break;
                }
            } while (isPassivePassValid(generation, clearCount, host));
            if (isPassivePassValid(generation, clearCount, host)) {
                mLayout.synchronizeViewportChildren(admitClipEnd);
            }
            completed = true;
        } catch (final IllegalStateException | IndexOutOfBoundsException changed) {
            if (isPassivePassValid(generation, clearCount, host)) throw changed;
            completed = true;
        } finally {
            mLayout.mAdapterViewManager.endSceneBindings();
            mLayout.mAdapterViewManager.endPassiveLayoutPass();
            mLayout.finishDetachedViews();
            if (!completed && window == mPassiveWindow) clearScene();
        }
        final boolean passValid = isPassivePassValid(generation, clearCount, host);
        if (passValid) {
            if (mSceneOrderChanged) restoreSceneOrder();
            mLayout.mAdapterViewManager.finishUpdateLayout();
            mLayout.finishDetachedViews();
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

    void clipPassiveScene(final Canvas canvas) {
        if (mViewGroup.getClipToPadding()) {
            canvas.clipRect(
                    mViewGroup.getPaddingLeft(),
                    mViewGroup.getPaddingTop(),
                    mViewGroup.getWidth() - mViewGroup.getPaddingRight(),
                    mViewGroup.getHeight() - mViewGroup.getPaddingBottom());
        }
        if (!mSceneIsolated || mLayout.mCells.isEmpty()) return;
        final int offset = mLayout.mWindow.offset();
        final int end = offset + mLayout.getCellSize(mLayout.mCells.get(0));
        final int from = mLayout.getScrollDirectionManager().start(offset, end);
        final int to = mLayout.getScrollDirectionManager().end(offset, end);
        if (mLayout.isVerticalScroll()) canvas.clipRect(0, from, mViewGroup.getWidth(), to);
        else canvas.clipRect(from, 0, to, mViewGroup.getHeight());
    }

    boolean resolvePassiveSceneClip(final Rect out) {
        if (!mSceneIsolated || mLayout.mCells.isEmpty()) return false;
        final int offset = mLayout.mWindow.offset();
        final int end = offset + mLayout.getCellSize(mLayout.mCells.get(0));
        final int from = mLayout.getScrollDirectionManager().start(offset, end);
        final int to = mLayout.getScrollDirectionManager().end(offset, end);
        if (mLayout.isVerticalScroll()) out.set(0, from, mViewGroup.getWidth(), to);
        else out.set(from, 0, to, mViewGroup.getHeight());
        return true;
    }

    private ArrayList<Cell> acquirePassiveScratch(final int minSize) {
        ArrayList<Cell> scratch = mPassiveScratch;
        if (scratch != null) mPassiveScratch = null;
        else scratch = new ArrayList<>(minSize);
        while (scratch.size() < minSize) scratch.add(null);
        return scratch;
    }

    private void releasePassiveScratch(final ArrayList<Cell> scratch, final int usedSize) {
        final int clearLimit = Math.min(usedSize, scratch.size());
        for (int index = 0; index < clearLimit; index++) scratch.set(index, null);
        if (mPassiveScratch == null && isPassive() && !mLayout.mDetached) {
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
        if (mPassiveOutgoing == null && isPassive() && !mLayout.mDetached) {
            mPassiveOutgoing = outgoing;
        }
    }

    private PassiveChange reconcilePassiveWindow(
            final long generation, final int clearCount, final int clipStart, final int clipEnd) {
        final int count = mLayout.getCellCount();
        final int first = mPassiveWindow.first();
        final int size = mPassiveWindow.size();
        final AdapterViewHandler host = mLayout.mCellHost;
        final int expectedBindingGen = mLayout.bindingGeneration();
        final ArrayList<Cell> scratch = acquirePassiveScratch(size);
        final ArrayList<Cell> outgoing = acquirePassiveOutgoing();
        boolean moved = false;
        boolean resized = false;
        try {
            final int oldCount = mLayout.mCells.size();
            final int oldStart = mLayout.mWindow.startCellPosition();
            int retainedCount = 0;
            int lastTarget = -1;
            for (int index = 0; index < oldCount; index++) {
                final Cell cell = mLayout.mCells.get(index);
                final long distance = Math.floorMod((long) oldStart + index - first, (long) count);
                if (distance < size) {
                    final int target = (int) distance;
                    if (scratch.get(target) == null) {
                        if (target < lastTarget) mSceneOrderChanged = true;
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
                mLayout.mCells.clear();
                for (int target = 0; target < size; target++) {
                    final Cell cell = scratch.get(target);
                    if (cell != null) mLayout.mCells.add(cell);
                }
            }
            final boolean mayReuse = retainedCount < size || mLayout.usesViewportTiles();
            int incomingFirst = LayoutManager.INVALID_POSITION;
            int incomingLast = LayoutManager.INVALID_POSITION;
            boolean incomingWraps = false;
            if (size > 0 && count > 0 && mLayout.mAdapterViewManager.getPrefetchCount() > 0) {
                final int adapterCount = mLayout.getAdapterCount();
                if (adapterCount > 0) {
                    final int lastOrdinal =
                            (int) LayoutManager.floorMod((long) first + size - 1L, count);
                    incomingFirst =
                            Math.max(
                                    0,
                                    Math.min(
                                            adapterCount - 1,
                                            mLayout.getFirstAdapterPositionInCell(first)));
                    incomingLast =
                            Math.max(
                                    0,
                                    Math.min(
                                            adapterCount - 1,
                                            mLayout.getLastAdapterPositionInCell(lastOrdinal)));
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
            mLayout.mWindow.setStartCellPosition(first);
            final int windowStart = mPassiveWindow.start();
            mLayout.mWindow.setOffset(windowStart);
            int start = windowStart;
            int childIndex = 0;
            int ordinal = first;
            final int breadth = mLayout.getScrollDirectionManager().getViewBreadth(mViewGroup);
            final int spacing = mLayout.getCellSpacing();
            final boolean virtualTiles = mLayout.usesViewportTiles();
            for (int index = 0; index < size; index++) {
                final int position = mLayout.getFirstAdapterPositionInCell(ordinal);
                final Cell retained = scratch.get(index);
                final Cell cell;
                if (retained != null) {
                    cell = retained;
                } else {
                    cell = mLayout.getLayoutCell(position);
                    if (!isPassivePassValid(generation, clearCount, host)) {
                        for (int member = mLayout.getCellViewCount(cell) - 1;
                                member >= 0;
                                member--) {
                            mLayout.releaseSupersededViewportView(
                                    mLayout.getCellView(cell, member));
                        }
                        mLayout.retireCell(cell);
                        return PassiveChange.NONE;
                    }
                    mLayout.mCells.add(index, cell);
                }
                final AttachmentMeasurer rows = mLayout.mAttachmentMeasurer;
                final boolean translate = retained != null && !mSceneNeedsLayout;
                final int displacement = translate ? start - mLayout.getPlacedSceneStart(cell) : 0;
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
                final int extent = mSceneGeometry.observe(ordinal, mLayout.getCellSize(cell));
                if (!isPassivePassValid(generation, clearCount, host)) return PassiveChange.NONE;
                final int end = start + extent;
                if (translate && entry == PassiveChange.NONE) {
                    if (displacement != 0) {
                        mLayout.offsetCell(cell, displacement);
                        moved = true;
                    }
                } else {
                    mLayout.layoutCell(cell, start, end, position, breadth, spacing);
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
                    if (!isPassivePassValid(generation, clearCount, host)) {
                        return PassiveChange.NONE;
                    }
                }
                start = end + spacing;
                ordinal++;
                if (ordinal == count) ordinal = 0;
            }
            mLayout.mWindow.setNextCellOffset(start);
            mLayout.mLayoutCellCount = size;
            return resized
                    ? PassiveChange.RESIZED
                    : moved ? PassiveChange.MOVED : PassiveChange.NONE;
        } finally {
            finishReconciliation(host, expectedBindingGen, outgoing, scratch, size);
        }
    }

    private void finishReconciliation(
            final AdapterViewHandler host,
            final int expectedBindingGen,
            final ArrayList<Cell> outgoing,
            final ArrayList<Cell> scratch,
            final int size) {
        while (!outgoing.isEmpty()) {
            final Cell cell = outgoing.remove(outgoing.size() - 1);
            removePassiveCell(host, cell, false, expectedBindingGen);
        }
        releasePassiveOutgoing(outgoing);
        releasePassiveScratch(scratch, size);
    }

    private void restoreSceneOrder() {
        int drawIndex = 0;
        boolean reordered = false;
        for (int index = 0; index < mLayout.mCells.size(); index++) {
            final Cell cell = mLayout.mCells.get(index);
            for (int member = 0; member < mLayout.getCellViewCount(cell); member++) {
                final View child = mLayout.getCellView(cell, member);
                if (child.getParent() != mViewGroup) continue;
                if (mViewGroup.getChildAt(drawIndex++) != child) reordered = true;
                if (reordered) mViewGroup.bringChildToFront(child);
            }
        }
    }

    private PassiveChange attachPassiveRows(
            final AttachmentMeasurer rows,
            final Cell cell,
            final int first,
            final int childIndex,
            final int start,
            final boolean retained,
            final int displacement) {
        final long generation = mSceneGeometry.generation();
        final int clears = mPassiveClearCount;
        final AdapterViewHandler host = mLayout.mCellHost;
        if (!rows.isMultiViewCellLayout()) {
            if (mLayout.getCellViewCount(cell) == 0) return PassiveChange.NONE;
            final View row = mLayout.getCellView(cell, 0);
            if (start >= mSceneClipEnd || row.getParent() != null || !rows.needsDirection(row)) {
                return PassiveChange.NONE;
            }
            final int extent = mLayout.getCellSize(cell);
            if (extent <= 0 || (long) start + extent <= mSceneClipStart) return PassiveChange.NONE;
            mLayout.prepareNestedCollectionViewForReattach(row);
            if (!isPassivePassValid(generation, clears, host)) return PassiveChange.NONE;
            mLayout.attachViewportView(row, first, childIndex);
            if (!isPassivePassValid(generation, clears, host)) return PassiveChange.NONE;
            rows.measureAttachedProbe(
                    row,
                    mLayout.getChildWidthMeasureSpec(0),
                    mLayout.getChildHeightMeasureSpec(0),
                    retained);
            return PassiveChange.MOVED;
        }
        final int count = mLayout.getCellViewCount(cell);
        int insertion = childIndex;
        boolean entered = false;
        boolean translate = retained && !mSceneNeedsLayout;
        int maximum = -1;
        int original = -1;
        for (int member = 0; member < count; member++) {
            final View view = mLayout.getCellView(cell, member);
            if (view.getParent() == mViewGroup) {
                insertion++;
                continue;
            }
            final int size = mLayout.getViewSize(view);
            if (size <= 0) continue;
            if (maximum < 0) {
                maximum = mLayout.getCellSize(cell);
                original = maximum;
            }
            final long end =
                    translate
                            ? (long) displacement + mLayout.getViewEnd(view)
                            : (long) start + mLayout.passiveMemberEnd(maximum, size);
            if (end <= mSceneClipStart || end - size >= mSceneClipEnd) continue;
            rows.attachGridMember(view, first + member, insertion++, true, retained);
            if (!isPassivePassValid(generation, clears, host)) return PassiveChange.NONE;
            entered = true;
            final int measured = mLayout.getViewSize(view);
            if (measured > maximum || (size == maximum && measured < maximum)) {
                final int updated = mLayout.getCellSize(cell);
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

    private int admitPassiveMembers(
            final AdapterViewHandler host,
            final Cell cell,
            final int first,
            int childIndex,
            final int clipStart,
            final int clipEnd,
            final long generation,
            final int clearCount) {
        final int count = mLayout.getCellViewCount(cell);
        for (int member = 0; member < count; member++) {
            final View view = mLayout.getCellView(cell, member);
            final int start = mLayout.getViewStart(view);
            final int end = mLayout.getViewEnd(view);
            final boolean visible = start < clipEnd && end > clipStart && end > start;
            if (visible) {
                if (!mLayout.mAdapterViewManager.isInViewport(view)) {
                    mLayout.attachViewportView(view, first + member, childIndex);
                    if (!isPassivePassValid(generation, clearCount, host)) return childIndex;
                }
                childIndex++;
            } else if (mLayout.mAdapterViewManager.clearInViewport(view)) {
                mLayout.clearPressedView(view);
                host.removeViewInAdapterView(view);
                if (!isPassivePassValid(generation, clearCount, host)) return childIndex;
            }
        }
        return childIndex;
    }

    void removePassiveCell(
            final AdapterViewHandler host,
            final Cell cell,
            final boolean mayReuse,
            final int expectedBindingGen) {
        removePassiveCell(
                host,
                cell,
                mayReuse,
                expectedBindingGen,
                LayoutManager.INVALID_POSITION,
                LayoutManager.INVALID_POSITION,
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
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        for (int member = mLayout.getCellViewCount(cell) - 1; member >= 0; member--) {
            final View view = mLayout.getCellView(cell, member);
            final boolean inViewport = views.isInViewport(view);
            if (inViewport || view.getParent() == mViewGroup) {
                final boolean keepTemporarily =
                        inViewport && mayReuse && views.canReuseInPass(view);
                mLayout.detachOrRemoveOutgoingView(
                        host, view, keepTemporarily, RemovalReason.SCROLL_OFF);
            }
            views.clearInViewport(view);
            if (mLayout.bindingGeneration() != expectedBindingGen) {
                if (mLayout.mDetached) views.discard(view);
                else views.recycle(view);
            } else if (incomingFirst >= 0) {
                final int evictionPos =
                        mLayout.mPrefetch.hasPassivePrefetchScenes()
                                ? views.getPrefetchEvictionPosition()
                                : LayoutManager.INVALID_POSITION;
                final boolean protectVictim =
                        evictionPos != LayoutManager.INVALID_POSITION
                                && mLayout.mPrefetch.isInPassivePrefetchScenes(evictionPos);
                views.recyclePassiveOutgoing(
                        view, incomingFirst, incomingLast, incomingWraps, protectVictim);
            } else {
                views.recycleDetached(view);
            }
        }
        mLayout.retireCell(cell);
    }

    ArrayList<Cell> passiveScratchForTest() {
        return mPassiveScratch;
    }

    ArrayList<Cell> passiveOutgoingForTest() {
        return mPassiveOutgoing;
    }
}
