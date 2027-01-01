// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.os.Build;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.AdapterView;
import java.util.ArrayList;

/**
 * Coordinates focusability, focus keylines, tab reveal, shelf focus restoration, IME / EditText
 * bring-into-view ({@link ViewGroup#requestChildRectangleOnScreen}), and detached-focus anchoring
 * for {@link AbstractAdapterView}.
 */
final class CollectionFocusCoordinator {
    private static final int LEGACY_NOT_FOCUSABLE = 0;

    private final AbstractAdapterView<?, ?> mHost;
    private final Rect mFocusRectScratch = new Rect();
    private ListTabFocus mTabFocus;
    private TabReveal mTabReveal;
    private FocusKeylineController mFocusKeyline;
    private boolean mAnchoringHostFocus;
    private boolean mKeyboardFocusable;
    private boolean mAutomaticFocus;
    private boolean mTouchFocusable;

    CollectionFocusCoordinator(final AbstractAdapterView<?, ?> host) {
        mHost = host;
    }

    void initializeFocusability(
            final boolean keyboardFocusable,
            final boolean automaticFocus,
            final boolean touchFocusable) {
        mKeyboardFocusable = keyboardFocusable;
        mAutomaticFocus = automaticFocus;
        mTouchFocusable = touchFocusable;
    }

    void setLegacyFocusable(final boolean focusable) {
        mKeyboardFocusable = focusable;
        mAutomaticFocus = false;
        if (!focusable) mTouchFocusable = false;
        mHost.superSetFocusable(focusable);
    }

    void setFocusableInt(final int focusable) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            final boolean notFocusable = focusable == View.NOT_FOCUSABLE;
            mKeyboardFocusable = !notFocusable;
            mAutomaticFocus = focusable == View.FOCUSABLE_AUTO;
            if (notFocusable) mTouchFocusable = false;
            mHost.superSetFocusable(focusable);
            return;
        }
        setLegacyFocusable(focusable != LEGACY_NOT_FOCUSABLE);
    }

    void setFocusableInTouchMode(final boolean focusable) {
        mTouchFocusable = focusable;
        if (focusable) {
            mKeyboardFocusable = true;
            mAutomaticFocus = false;
        }
        mHost.superSetFocusableInTouchMode(focusable);
    }

    void refreshAdapterFocus() {
        mHost.superSetFocusableInTouchMode(mTouchFocusable);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mAutomaticFocus) {
            mHost.superSetFocusable(View.FOCUSABLE_AUTO);
        } else {
            mHost.superSetFocusable(mKeyboardFocusable);
        }
    }

    void setFocusAlignment(final SnapAlignment alignment) {
        if (mTabReveal != null) mTabReveal.cancel();
        if (mFocusKeyline != null) mFocusKeyline.cancel();
        mFocusKeyline = alignment == null ? null : new NativeFocusKeyline(mHost, alignment);
        if (mFocusKeyline != null) mFocusKeyline.request(mHost);
    }

    void afterLayout() {
        if (mFocusKeyline != null) mFocusKeyline.afterLayout(mHost);
    }

    void cancelOnDetach() {
        if (mTabReveal != null) mTabReveal.cancel();
        if (mFocusKeyline != null) mFocusKeyline.cancel();
    }

    void cancelTabReveal() {
        if (mTabReveal != null) mTabReveal.cancel();
    }

    boolean hasFocusKeyline() {
        return mFocusKeyline != null;
    }

    boolean dispatchTabKey(final KeyEvent event) {
        if (mTabReveal == null) mTabReveal = new TabReveal(mHost);
        mTabReveal.begin(event.isShiftPressed() ? View.FOCUS_BACKWARD : View.FOCUS_FORWARD);
        final boolean consumed = mHost.superDispatchKeyEvent(event);
        mTabReveal.finish(consumed);
        return consumed;
    }

    void onFocusSearch(final View focused, final int direction) {
        if (mTabReveal != null) mTabReveal.searching(focused, direction);
    }

    boolean canRevealTab() {
        final LayoutManager<?> layout = mHost.sceneLayout();
        return mHost.isEnabled()
                && mFocusKeyline == null
                && !mHost.mPassive
                && !mHost.mFramePipeline.isInLayoutFrame()
                && !mHost.isInLayout()
                && !mHost.isInCollectionLayoutPass()
                && !mHost.isInTouchMode()
                && !mHost.mTouchCoordinator.isPointerDown()
                && mHost.isAttachedToWindow()
                && mHost.hasWindowFocus()
                && mHost.currentScrollState() == ScrollState.idle
                && !mHost.mAdapterViewInitializer.getChildTouchListener().isAFingerDown()
                && !layout.mRequests.hasPendingJump()
                && !layout.mRequests.hasPendingReveal()
                && !layout.mState.hasPendingRestore();
    }

    void requestChildFocus(final View child, final View focused) {
        mHost.mInputRouter.onChildFocusChanged(child);
        if (mTabReveal != null) mTabReveal.focused(focused);
        mHost.superRequestChildFocus(child, focused);
        if (mHost.mDetachedHost.isFinishingDetachedViews()) {
            return;
        }
        if (mFocusKeyline != null && focused != null && focused.isFocused()) {
            mFocusKeyline.request(mHost);
        }
        if (mHost.mMotionHost.mSpatialHost.hasSpatialMotionPolicy()
                && !mHost.mFramePipeline.isInLayoutFrame()
                && mHost.mAdapterViewInitializer != null) {
            mHost.mMotionHost.mSpatialHost.applyItemMotionPolicyIfNeeded();
            mHost.invalidate();
        }
        if (!mHost.mFramePipeline.isInLayoutFrame()
                && !mHost.isInTouchMode()
                && focused != null
                && focused.isFocused()
                && mHost.mAdapterViewInitializer != null) {
            final LayoutManager<?> carouselLayout = mHost.sceneLayout();
            if (carouselLayout instanceof MaskedCarouselLayout) {
                final MaskedCarouselLayout carousel = (MaskedCarouselLayout) carouselLayout;
                final int pos = carousel.getPosition(child);
                if (pos != LayoutManager.INVALID_POSITION
                        && carousel.isNonFocalPreview(child, pos)) {
                    carouselLayout.mRequests.selectPosition(pos);
                    if (!mHost.smoothScrollToPosition(pos, null)) {
                        final int delta =
                                carousel.focusScrollDistance(pos, child, View.FOCUS_FORWARD);
                        if (delta != 0) {
                            mHost.mFramePipeline.mScrollDriver.scrollForInput(delta, false, false);
                        }
                    }
                }
            }
        }
        final ShelfStateStore.Binding binding = mHost.mShelfBinding;
        if (binding == null || focused == null || !focused.isFocused()) return;
        final LayoutManager<?> layout = mHost.sceneLayout();
        if (layout.getPosition(child) == LayoutManager.INVALID_POSITION) return;
        binding.store().focused(mHost);
        if (binding.store().ownsFocus(mHost)) {
            layout.mFocus.rememberShelfFocus(child, focused);
        }
    }

    void clearChildFocus(final View child) {
        mHost.mInputRouter.clearConfirmTargetIfMatches(child);
        mHost.mGenericScroll.cancelRepeatOnFocusLoss();
        mHost.superClearChildFocus(child);
        if (mHost.mDetachedHost.isFinishingDetachedViews()) {
            return;
        }
        if (mHost.mMotionHost.mSpatialHost.hasSpatialMotionPolicy()
                && !mHost.mFramePipeline.isInLayoutFrame()
                && mHost.mAdapterViewInitializer != null) {
            mHost.mMotionHost.mSpatialHost.applyItemMotionPolicyIfNeeded();
            mHost.invalidate();
        }
    }

    void addFocusables(final ArrayList<View> views, final int direction, final int focusableMode) {
        final int start = views.size();
        if (mTabReveal != null) mTabReveal.collecting(direction);
        mHost.superAddFocusables(views, direction, focusableMode);
        mHost.mMotionHost.mHitTestRouter.removeMotionCulledViews(views, start);
        final ListTabFocus tabs = tabFocus(direction);
        if (tabs != null) tabs.filter(views, start, focusableMode);
        final ShelfStateStore.Binding binding = mHost.mShelfBinding;
        if (direction == View.FOCUS_BACKWARD
                && binding != null
                && mHost.getFocusedChild() != null
                && views.size() > start + 1
                && views.get(start) == mHost) {
            views.remove(start);
        }
        if ((direction == View.FOCUS_FORWARD || direction == View.FOCUS_BACKWARD)
                && binding != null
                && !mHost.hasFocus()
                && mHost.getDescendantFocusability() == ViewGroup.FOCUS_AFTER_DESCENDANTS
                && mHost.isFocusable()
                && mHost.isEnabled()
                && mHost.getVisibility() == View.VISIBLE
                && ((focusableMode & View.FOCUSABLES_TOUCH_MODE) == 0
                        || mHost.isFocusableInTouchMode())
                && views.size() > start
                && mHost.sceneLayout().mFocus.hasRememberedShelfFocus()) {
            if (direction == View.FOCUS_FORWARD) {
                views.add(start, mHost);
            } else {
                views.add(mHost);
            }
        }
    }

    ListTabFocus tabFocus(final int direction) {
        if ((direction != View.FOCUS_BACKWARD && direction != View.FOCUS_FORWARD)
                || !mHost.sceneLayout().supportsTabFocusNavigation()
                || (!mHost.isLaidOut() && mHost.sceneLayout().mCells.isEmpty())) {
            return null;
        }
        if (mTabFocus == null) mTabFocus = new ListTabFocus(mHost);
        return mTabFocus;
    }

    boolean onRequestFocusInDescendants(final int direction, final Rect previous) {
        if (mAnchoringHostFocus) return false;
        final ListTabFocus tabs = tabFocus(direction);
        if (tabs != null) {
            return tabs.request(mHost, null, direction, previous);
        }
        if (!mHost.mMotionHost.mSpatialHost.mHasMotionCulling) {
            return mHost.superOnRequestFocusInDescendants(direction, previous);
        }
        final int count = mHost.getChildCount();
        final int index;
        final int increment;
        final int end;
        if ((direction & View.FOCUS_FORWARD) != 0) {
            index = 0;
            increment = 1;
            end = count;
        } else {
            index = count - 1;
            increment = -1;
            end = -1;
        }
        for (int i = index; i != end; i += increment) {
            final View child = mHost.getChildAt(i);
            if (child != null
                    && child.getVisibility() == View.VISIBLE
                    && !mHost.mMotionHost.mHitTestRouter.isMotionCulledChild(child)
                    && child.requestFocus(direction, previous)) {
                return true;
            }
        }
        return false;
    }

    boolean requestFocus(final int direction, final Rect previous) {
        if (mHost.mShelfBinding != null) {
            if (mHost.mPassive || !mHost.isEnabled() || mHost.getVisibility() != View.VISIBLE) {
                return false;
            }
            if (mHost.getDescendantFocusability() != ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    && mHost.sceneLayout()
                            .mFocus
                            .requestShelfFocus(direction, previous, tabFocus(direction))) {
                return true;
            }
        }
        return mHost.superRequestFocus(direction, previous);
    }

    boolean restoreDefaultFocus() {
        if (!mHost.isInTouchMode()
                && mHost.getDescendantFocusability() != ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
            final View current = mHost.findFocus();
            if (current != null
                    && current != mHost
                    && current.isShown()
                    && !mHost.mMotionHost.mHitTestRouter.isMotionCulledChild(
                            mHost.getFocusedChild())
                    && (mHost.mCardDeckController != null
                            || (mHost.isInLayout() && inFocusedKeylineShelf(current)))
                    && current.requestFocus()) {
                return true;
            }
        }
        if (!mHost.superRestoreDefaultFocus()) return false;
        // A platform default or a remembered shelf control can bypass the filtered child search.
        return !mHost.mMotionHost.mHitTestRouter.isMotionCulledChild(mHost.getFocusedChild())
                || mHost.superRequestFocus(View.FOCUS_DOWN, null);
    }

    boolean requestChildRectangleOnScreen(final View child, final Rect rectangle) {
        if (mHost.mPassive
                || child == null
                || rectangle == null
                || !mHost.isAttachedToWindow()
                || (!mHost.isLaidOut() && mHost.sceneLayout().mCells.isEmpty())
                || mHost.isInLayout()
                || mHost.mFramePipeline.isInLayoutFrame()
                || mHost.mAdapterViewInitializer == null) {
            return false;
        }
        final LayoutManager<?> layout = mHost.sceneLayout();
        final View focused = mHost.findFocus();
        final boolean textEditor =
                (focused != null && focused.onCheckIsTextEditor()) || child.onCheckIsTextEditor();
        if (!mHost.isInTouchMode()
                && !textEditor
                && (mFocusKeyline != null
                        || layout instanceof MaskedCarouselLayout
                        || (mTabReveal != null && mTabReveal.isActive()))) {
            return false;
        }
        mFocusRectScratch.set(rectangle);
        try {
            mHost.offsetDescendantRectToMyCoords(child, mFocusRectScratch);
        } catch (final IllegalArgumentException notDescendant) {
            return false;
        }
        final boolean vertical = layout.isVerticalScroll();
        int visibleStart = vertical ? mHost.getPaddingTop() : mHost.getPaddingLeft();
        int visibleEnd =
                vertical
                        ? mHost.getHeight() - mHost.getPaddingBottom()
                        : mHost.getWidth() - mHost.getPaddingRight();
        if (visibleEnd <= visibleStart) {
            return false;
        }
        final View pinned = layout.getPinnedHeading();
        if (pinned != null
                && pinned.getParent() == mHost
                && pinned != child
                && !isSameOrDescendant(child, pinned)) {
            final boolean reversed = layout.getScrollDirectionManager().reversed();
            if (reversed) {
                final int pinnedStart = vertical ? pinned.getTop() : pinned.getLeft();
                if (pinnedStart > visibleStart && pinnedStart < visibleEnd) {
                    visibleEnd = pinnedStart;
                }
            } else {
                final int pinnedEnd = vertical ? pinned.getBottom() : pinned.getRight();
                if (pinnedEnd > visibleStart && pinnedEnd < visibleEnd) {
                    visibleStart = pinnedEnd;
                }
            }
        }
        final int rectStart = vertical ? mFocusRectScratch.top : mFocusRectScratch.left;
        final int rectEnd = vertical ? mFocusRectScratch.bottom : mFocusRectScratch.right;
        final int offScreenBefore = rectStart - visibleStart;
        final int offScreenAfter = rectEnd - visibleEnd;
        final int distance;
        if (offScreenBefore < 0 && offScreenAfter > 0) {
            distance = 0;
        } else if (offScreenBefore < 0) {
            distance = offScreenBefore;
        } else if (offScreenAfter > 0) {
            distance = Math.min(offScreenBefore, offScreenAfter);
        } else {
            distance = 0;
        }
        if (distance == 0) {
            return false;
        }
        return mHost.moveViewportByPixels(distance) != 0;
    }

    void focusItem(
            final int target,
            final int direction,
            final boolean repeating,
            final boolean allowHardJump) {
        final LayoutManager<?> layout = mHost.mAdapterViewInitializer.getLayoutManager();
        layout.mRequests.cancelReveal();
        final View outgoingFocus = mHost.findFocus();
        boolean hasOutgoingRect =
                outgoingFocus != null
                        && outgoingFocus != mHost
                        && FocusKeylineController.computeUntransformedBounds(
                                mHost, outgoingFocus, mFocusRectScratch);
        // A scroll callback may start another focus move using the same scratch rectangle.
        final int left = mFocusRectScratch.left;
        final int top = mFocusRectScratch.top;
        final int right = mFocusRectScratch.right;
        final int bottom = mFocusRectScratch.bottom;
        layout.mRequests.selectPosition(target);
        int appliedTotal = 0;
        boolean scrolled = false;
        if (!layout.isPositionDrawn(target)) {
            boolean admitted = false;
            if (!allowHardJump) {
                for (int attempt = 0; attempt < 3 && !layout.isPositionDrawn(target); attempt++) {
                    final int step = layout.adjacentFocusScrollDelta(mHost, target);
                    if (step == 0) break;
                    final int applied =
                            mHost.mFramePipeline.mScrollDriver.scrollForInput(
                                    step, false, repeating);
                    appliedTotal += applied;
                    scrolled = true;
                    if (applied == 0) break;
                }
                admitted = layout.isPositionDrawn(target);
            }
            if (!admitted) {
                hasOutgoingRect = false;
                layout.bringCellIntoLayout(target);
                appliedTotal +=
                        mHost.mFramePipeline.mScrollDriver.scrollForInput(0, false, repeating);
                scrolled = true;
            }
        }
        View child = layout.getViewForPosition(target);
        if (child == null) {
            if (!scrolled) {
                appliedTotal +=
                        mHost.mFramePipeline.mScrollDriver.scrollForInput(0, false, repeating);
                scrolled = true;
                child = layout.getViewForPosition(target);
            }
            if (child == null) return;
        }
        int revealDelta = layout.focusScrollDistance(target, child, direction);
        if (revealDelta == 0) {
            revealDelta = computeFocusRevealDelta(layout, child);
        }
        if (revealDelta != 0) {
            appliedTotal +=
                    mHost.mFramePipeline.mScrollDriver.scrollForInput(
                            revealDelta, false, repeating);
            scrolled = true;
        } else if (!scrolled) {
            if (mHost.currentScrollState() != ScrollState.idle) {
                mHost.mFramePipeline.mScrollDriver.scrollForInput(0, false, repeating);
            } else {
                layout.mRequests.updateDrawnSelection();
                layout.reportTheSelectionAtRest();
            }
        }
        final View liveChild = layout.getViewForPosition(target);
        final View targetChild = liveChild != null ? liveChild : child;
        boolean focused = false;
        if (hasOutgoingRect) {
            final int dx = (layout.isVerticalScroll() ? 0 : appliedTotal) - targetChild.getLeft();
            final int dy = (layout.isVerticalScroll() ? appliedTotal : 0) - targetChild.getTop();
            mFocusRectScratch.set(left + dx, top + dy, right + dx, bottom + dy);
            if (targetChild instanceof ViewGroup) {
                final ViewGroup row = (ViewGroup) targetChild;
                final View destination = focusDestination(row, direction);
                if (destination != null && destination != row) {
                    row.offsetRectIntoDescendantCoords(destination, mFocusRectScratch);
                    focused = destination.requestFocus(direction, mFocusRectScratch);
                    mFocusRectScratch.set(left + dx, top + dy, right + dx, bottom + dy);
                }
            }
            if (!focused) focused = targetChild.requestFocus(direction, mFocusRectScratch);
        } else {
            focused = targetChild.requestFocus(direction);
        }
        if (!focused && mHost.isInTouchMode()) {
            focused = targetChild.requestFocusFromTouch();
        }
        if (!focused && !mHost.requestFocus() && mHost.isInTouchMode()) {
            mHost.requestFocusFromTouch();
        }
    }

    private View focusDestination(final ViewGroup row, final int direction) {
        final AbstractAdapterView<?, ?> direct = AbstractAdapterView.asAdapterViewFromView(row);
        if (direct != null && direct.mShelfBinding != null) return row;
        final View candidate =
                FocusFinder.getInstance().findNextFocusFromRect(row, mFocusRectScratch, direction);
        if (candidate == null) return null;
        // Route entry through the shelf that owns the spatial candidate, preserving its card
        // memory.
        for (ViewParent parent = candidate.getParent();
                parent != null && parent != row;
                parent = parent.getParent()) {
            final AbstractAdapterView<?, ?> shelf =
                    AbstractAdapterView.asAdapterViewFromParent(parent);
            if (shelf != null && shelf.mShelfBinding != null) return shelf;
        }
        return candidate;
    }

    void anchorFocusAfterChildDetach(final View detached) {
        if (mHost.isInTouchMode()
                || mHost.mPassive
                || !mHost.isAttachedToWindow()
                || !mHost.isEnabled()
                || mHost.getVisibility() != View.VISIBLE
                || mHost.getCount() <= 0
                || mHost.findFocus() != null) {
            return;
        }
        if (mHost.getDescendantFocusability() != ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
            // Removal invalidates the per-child culling indices before the frame completes.
            if (mHost.mMotionHost.mSpatialHost.hasSpatialMotionPolicy()) {
                mHost.mMotionHost.mSpatialHost.applyItemMotionPolicyIfNeeded();
            }
            final LayoutManager<?> layout = mHost.sceneLayout();
            final ScrollDirectionManager axis = layout.getScrollDirectionManager();
            final int start = layout.getStartSizePadding();
            final int end = start + layout.getSizeInsidePadding(mHost);
            final int detachedEdge = axis.getViewStart(detached);
            final boolean departedStart = detachedEdge < start;
            View best = null;
            int bestEdge = departedStart ? Integer.MAX_VALUE : Integer.MIN_VALUE;
            final int childCount = mHost.getChildCount();
            for (int i = 0; i < childCount; i++) {
                final View child = mHost.getChildAt(i);
                if (child == null
                        || child == detached
                        || child.getVisibility() != View.VISIBLE
                        || mHost.mMotionHost.mHitTestRouter.isMotionCulledChild(child)) {
                    continue;
                }
                final int pos = mHost.getPositionForView(child);
                if (pos == AdapterView.INVALID_POSITION || !mHost.isItemEnabled(child, pos)) {
                    continue;
                }
                final int childStart = axis.getViewStart(child);
                final int childEnd = axis.getViewEnd(child);
                if (childEnd <= start || childStart >= end) continue;
                if (departedStart ? childStart < bestEdge : childEnd > bestEdge) {
                    best = child;
                    bestEdge = departedStart ? childStart : childEnd;
                }
            }
            if (best != null && !containsBoundShelf(best) && best.requestFocus()) {
                return;
            }
        }
        if (mHost.isFocusable()) {
            mAnchoringHostFocus = true;
            try {
                mHost.superRequestFocus(View.FOCUS_DOWN, null);
            } finally {
                mAnchoringHostFocus = false;
            }
        }
    }

    private int computeFocusRevealDelta(final LayoutManager<?> layout, final View child) {
        final ScrollDirectionManager axis = layout.getScrollDirectionManager();
        int start = layout.getStartSizePadding();
        final int end = start + layout.getSizeInsidePadding(mHost);
        final View pinned = layout.getPinnedHeading();
        if (pinned != null && pinned != child && pinned.getParent() == mHost) {
            final int headingEnd = axis.getViewEnd(pinned);
            if (headingEnd > start && headingEnd < end) {
                start = headingEnd;
            }
        }
        if (mHost.mMotionHost.mSpatialHost.hasSpatialMotionPolicy() && !mHost.isInTouchMode()) {
            final int viewportCenter = start + (end - start) / 2;
            final int childCenter = (axis.getViewStart(child) + axis.getViewEnd(child)) / 2;
            return layout.axisDelta(viewportCenter - childCenter);
        }
        final int before = start - axis.getViewStart(child);
        final int after = end - axis.getViewEnd(child);
        if (before > 0 && after < 0) return 0;
        if (before > 0) return layout.axisDelta(before);
        if (after < 0) return layout.axisDelta(after);
        return 0;
    }

    private boolean containsBoundShelf(final View view) {
        final AbstractAdapterView<?, ?> candidate = AbstractAdapterView.asAdapterViewFromView(view);
        if (candidate != null && candidate != mHost && candidate.mShelfBinding != null) {
            return true;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                final View child = group.getChildAt(i);
                if (child != null && containsBoundShelf(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean inFocusedKeylineShelf(final View focused) {
        for (ViewParent parent = focused.getParent();
                parent != mHost && parent != null;
                parent = parent.getParent()) {
            final AbstractAdapterView<?, ?> shelf =
                    AbstractAdapterView.asAdapterViewFromParent(parent);
            if (shelf != null
                    && shelf.mFocusCoordinator.hasFocusKeyline()
                    && shelf.mShelfBinding != null
                    && shelf.mShelfBinding.store().ownsFocus(shelf)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSameOrDescendant(final View view, final View ancestor) {
        View current = view;
        while (current != null) {
            if (current == ancestor) return true;
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static final class NativeFocusKeyline extends FocusKeylineController {
        private final AbstractAdapterView<?, ?> mHost;

        NativeFocusKeyline(final AbstractAdapterView<?, ?> host, final SnapAlignment alignment) {
            super(alignment);
            mHost = host;
        }

        @Override
        protected int distance(final ViewGroup host, final View focused) {
            if (mHost.mPassive
                    || mHost.getScrollItemState().getScrollState() != ScrollState.idle
                    || mHost.mAdapterViewInitializer.getChildTouchListener().isAFingerDown()) {
                return 0;
            }
            final LayoutManager<?> layout = mHost.sceneLayout();
            final boolean reversed = layout.getScrollDirectionManager().reversed();
            return distance(
                    host,
                    focused,
                    layout.isVerticalScroll(),
                    reversed,
                    layout.getPinnedHeading(),
                    reversed);
        }

        @Override
        protected void scroll(final ViewGroup host, final int distance) {
            // A shelf arranged before its parent attaches already has committed child bounds.
            // Android resets isLaidOut on attachment, even when those bounds are still in use.
            mHost.moveViewportByPixels(distance);
        }
    }

    private static final class TabReveal implements Runnable {
        private final AbstractAdapterView<?, ?> mHost;
        private View mFrom;
        private View mTarget;
        private int mDirection;
        private int mGeneration;
        private long mRequest;
        private boolean mSearching;
        private boolean mRetried;

        TabReveal(final AbstractAdapterView<?, ?> host) {
            mHost = host;
        }

        boolean isActive() {
            return mFrom != null;
        }

        void begin(final int direction) {
            cancel();
            mDirection = direction;
            mFrom = mHost.findFocus();
            mGeneration = mHost.sceneLayout().bindingGeneration();
            mRequest = mHost.sceneLayout().mRequests.viewportRequest();
            mSearching = false;
            mRetried = false;
        }

        void finish(final boolean consumed) {
            if (consumed || mTarget != null || !current()) cancel();
            else mHost.postOnAnimation(this);
        }

        void collecting(final int direction) {
            if (mFrom != null && direction == mDirection) mSearching = true;
        }

        void searching(final View from, final int direction) {
            if (mFrom != null) mSearching = from == mFrom && direction == mDirection;
        }

        void focused(final View focus) {
            if (mFrom == null) return;
            if (!mSearching
                    || !mHost.hasFocus()
                    || (mHost.isFocused() && (mFrom != mHost || mTarget != null))
                    || focus == mFrom
                    || (mTarget != null && focus != mTarget)) {
                cancel();
            } else {
                mTarget = focus;
            }
        }

        void cancel() {
            if (mFrom == null) return;
            mHost.removeCallbacks(this);
            mFrom = null;
            mTarget = null;
        }

        private boolean current() {
            return mFrom != null
                    && mHost.mFocusCoordinator.canRevealTab()
                    && mGeneration == mHost.sceneLayout().bindingGeneration()
                    && mRequest == mHost.sceneLayout().mRequests.viewportRequest();
        }

        @Override
        public void run() {
            final View focus = mTarget;
            if (current()
                    && focus != null
                    && focus == mHost.findFocus()
                    && (Build.VERSION.SDK_INT < 25 || focus.getRevealOnFocusHint())) {
                if (mHost.isLayoutRequested() && !mRetried) {
                    mRetried = true;
                    mHost.postOnAnimation(this);
                    return;
                }
                if (!mHost.isLayoutRequested()) reveal(focus);
            }
            mFrom = null;
            mTarget = null;
        }

        private void reveal(final View focus) {
            final ListTabFocus tabs = mHost.mFocusCoordinator.tabFocus(mDirection);
            if (tabs == null) return;
            final int distance = tabs.revealDistance(focus, mHost.sceneLayout().isVerticalScroll());
            if (distance != 0 && current() && focus == mHost.findFocus()) {
                mHost.moveViewportByPixels(distance);
            }
        }
    }
}
