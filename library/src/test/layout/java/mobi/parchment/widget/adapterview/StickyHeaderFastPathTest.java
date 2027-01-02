// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.HEADER_EXTENT;
import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.START_PADDING;
import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.assertValidDrawingOrderBijection;
import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.countVisibleSets;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.pm.ApplicationInfo;
import android.view.View;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.Cards;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.CountingHeaderView;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.CountingVisibleSet;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class StickyHeaderFastPathTest {
    private final StickyHeaderFastPathTestSupport mHost = new StickyHeaderFastPathTestSupport();

    @Test
    public void verticalBodyGroupsRetainVisibleTilesWhileHeaderIsPinnedOnScreenAndInPinnedList()
            throws ReflectiveOperationException {
        verifyRetainsVisibleTiles(true);
    }

    @Test
    public void horizontalBodyGroupsRetainVisibleTilesWhileHeaderIsPinnedOnScreenAndInPinnedList()
            throws ReflectiveOperationException {
        verifyRetainsVisibleTiles(false);
    }

    private void verifyRetainsVisibleTiles(final boolean vertical)
            throws ReflectiveOperationException {
        final Cards pinnedSection = new Cards(13, 0, true);
        final Cards tailSection = new Cards(20, 100, false);
        mHost.open(
                vertical,
                new Cards[] {pinnedSection, tailSection},
                child ->
                        child == pinnedSection
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingVisibleSet visible = countVisibleSets(mHost.mView.layoutManager());
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);

        // Phase A: header is pinned while its home group is still in mCells.
        mHost.scroll(10);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isFalse();
        visible.mQueries = 0;
        header.resetCounters();
        mHost.mView.resetCounters();
        for (int frame = 0; frame < 20; frame++) {
            mHost.scroll(1);
        }
        assertThat(visible.mQueries).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);

        // Phase B: header's home group scrolls off-screen into mPinned.
        mHost.scroll(60);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(mHost.at(0)).isSameAs(header);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        visible.mQueries = 0;
        header.resetCounters();
        mHost.mView.resetCounters();
        for (int frame = 0; frame < 25; frame++) {
            mHost.scroll(1);
        }
        assertThat(visible.mQueries).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
    }

    @Test
    public void verticalPinnedHeadingPositionsViaOffsetThroughPushOffAndReclaimWithoutLayout() {
        verifyOffsetPositioningAndReclaim(true);
    }

    @Test
    public void horizontalPinnedHeadingPositionsViaOffsetThroughPushOffAndReclaimWithoutLayout() {
        verifyOffsetPositioningAndReclaim(false);
    }

    private void verifyOffsetPositioningAndReclaim(final boolean vertical) {
        final Cards first = new Cards(5, 0, true);
        final Cards second = new Cards(13, 100, true);
        final Cards tail = new Cards(20, 200, false);
        mHost.open(
                vertical,
                new Cards[] {first, second, tail},
                child ->
                        child == tail
                                ? SectionLayout.rows()
                                : SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT));
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        assertThat(header.mLayoutCalls).isOne();
        header.resetCounters();
        mHost.mView.resetCounters();

        if (vertical) {
            header.setTranslationY(15f);
        } else {
            header.setTranslationX(15f);
        }

        // Stationary pinned frames (on-screen home group -> mPinned).
        mHost.scroll(16);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        mHost.scroll(84);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        mHost.scroll(76);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);

        // Push-off frames against section 1 (occupiedEnd = 232, push-off starts at S = 184).
        mHost.scroll(12); // S = 188 -> 7 + 184 - 188 = 3
        assertThat(mHost.start(header)).isEqualTo(3);
        mHost.scroll(4); // S = 192 -> -1
        assertThat(mHost.start(header)).isEqualTo(-1);
        mHost.scroll(4); // S = 196 -> -5
        assertThat(mHost.start(header)).isEqualTo(-5);
        mHost.scroll(4); // S = 200 -> -9
        assertThat(mHost.start(header)).isEqualTo(-9);
        assertThat(vertical ? header.getTranslationY() : header.getTranslationX()).isEqualTo(15f);
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();

        // Scroll back into home group: takePinned reclaims header without measure or layout.
        mHost.scroll(-100); // S = 100, still in mPinned
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        mHost.scroll(-60); // S = 40, group 0 re-enters mCells and reclaims header via takePinned
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isFalse();
        assertThat(mHost.at(0)).isSameAs(header);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        mHost.scroll(-40); // S = 0
        assertThat(mHost.at(0)).isSameAs(header);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        assertThat(vertical ? header.getTranslationY() : header.getTranslationX()).isEqualTo(15f);
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();
    }

    @Test
    public void verticalPinEntryUnpinPushOffHandoffAndReleaseTriggerZeroBringToFrontOrRelayout() {
        verifyFullLifecycleTransitions(true);
    }

    @Test
    public void horizontalPinEntryUnpinPushOffHandoffAndReleaseTriggerZeroBringToFrontOrRelayout() {
        verifyFullLifecycleTransitions(false);
    }

    private void verifyFullLifecycleTransitions(final boolean vertical) {
        final Cards leadHeaderless = new Cards(4, 0, false);
        final Cards pinnedOne = new Cards(5, 100, true);
        final Cards pinnedTwo = new Cards(13, 200, true);
        final Cards tailHeaderless = new Cards(20, 300, false);
        mHost.open(
                vertical,
                new Cards[] {leadHeaderless, pinnedOne, pinnedTwo, tailHeaderless},
                child -> {
                    if (child == pinnedOne || child == pinnedTwo) {
                        return SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT);
                    }
                    return child == leadHeaderless ? SectionLayout.grid(2) : SectionLayout.rows();
                });

        // Headerless section 0 at start: custom drawing order disabled.
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mHost.mView, null);
        mHost.mView.resetCounters();

        // Pin entry into section 1 (starts at 184): at S = 200 header 1 (pos 4) is pinned.
        mHost.scroll(200);
        final CountingHeaderView headerOne = (CountingHeaderView) mHost.at(4);
        assertThat(mHost.start(headerOne)).isEqualTo(START_PADDING);
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        assertValidDrawingOrderBijection(mHost.mView, headerOne);
        headerOne.resetCounters();

        // Unpin back into headerless section 0 (S = 160): previousSticky restores via offset.
        mHost.scroll(-40);
        assertThat(mHost.at(4)).isSameAs(headerOne);
        assertThat(mHost.start(headerOne)).isEqualTo(START_PADDING + 184 - 160);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertThat(headerOne.mMeasureCalls).isZero();
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mHost.mView, null);

        // Re-pin section 1 -> steady pinned in mPinned -> push-off -> handoff to section 2.
        mHost.scroll(40); // S = 200
        assertThat(mHost.start(headerOne)).isEqualTo(START_PADDING);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mHost.mView, headerOne);

        mHost.scroll(80); // S = 280, headerOne in mPinned
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(mHost.start(headerOne)).isEqualTo(START_PADDING);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mHost.mView, headerOne);

        mHost.scroll(100); // S = 380, push-off (section 1 occupiedEnd = 416 -> 7 + 368 - 380 = -5)
        assertThat(mHost.start(headerOne)).isEqualTo(-5);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mHost.mView, headerOne);

        mHost.scroll(40); // S = 420, inside 8px gap [416, 424)
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mHost.mView, null);

        mHost.scroll(20); // S = 440, handoff to section 2 header (pos 9)
        final CountingHeaderView headerTwo = (CountingHeaderView) mHost.at(9);
        assertThat(mHost.start(headerTwo)).isEqualTo(START_PADDING);
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        assertValidDrawingOrderBijection(mHost.mView, headerTwo);
        headerTwo.resetCounters();

        mHost.scroll(80); // S = 520, section 2 header in mPinned
        assertThat(mHost.start(headerTwo)).isEqualTo(START_PADDING);
        assertThat(headerTwo.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mHost.mView, headerTwo);

        // Release into headerless section 3 (starts at 1032).
        mHost.scroll(540); // S = 1060
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mHost.mView, null);

        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();
    }

    @Test
    public void wrapContentPinnedHeadingStaysOnOffsetFastPath() {
        final Cards pinned = new Cards(13, 0, true);
        pinned.mWrapContentHeader = true;
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        mHost.scroll(100);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(header.getMeasuredWidth()).isLessThan(header.getWidth());

        header.resetCounters();
        for (int step = 0; step < 10; step++) {
            mHost.scroll(4);
        }
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
    }

    @Test
    public void reverseLayoutVerticalPinnedHeadingUsesOffsetFastPathAndMatchesDirectionBounds() {
        verifyMirroredOffsetFastPath(true);
    }

    @Test
    public void horizontalRtlPinnedHeadingUsesOffsetFastPathAndMatchesDirectionBounds() {
        verifyMirroredOffsetFastPath(false);
    }

    private void verifyMirroredOffsetFastPath(final boolean verticalReverse) {
        final Cards first = new Cards(5, 0, true);
        final Cards second = new Cards(13, 100, true);
        final Cards tail = new Cards(20, 200, false);
        mHost.open(
                verticalReverse,
                verticalReverse
                        ? R.layout.sticky_pattern_vertical
                        : R.layout.sticky_pattern_horizontal,
                new Cards[] {first, second, tail},
                child ->
                        child == tail
                                ? SectionLayout.rows()
                                : SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT),
                view -> {
                    if (verticalReverse) {
                        view.setReverseLayout(true);
                    } else {
                        view.getContext().getApplicationInfo().flags |=
                                ApplicationInfo.FLAG_SUPPORTS_RTL;
                        view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                        view.setUseLogicalDirection(true);
                    }
                });
        final ScrollDirectionManager direction =
                mHost.mView.sceneLayout().getScrollDirectionManager();
        assertThat(direction.reversed()).isTrue();
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        final int startPad = mHost.mView.sceneLayout().getStartSizePadding();
        assertThat(startPad).isEqualTo(13);
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        assertValidDrawingOrderBijection(mHost.mView, header);

        header.resetCounters();
        mHost.mView.resetCounters();

        // Advance along the reversed axis: stationary pin in mCells -> mPinned -> push-off.
        final AbstractAdapterView<?, ?> host = mHost.mView;
        host.scrollForInput(16);
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        host.scrollForInput(84); // S = 100, header in mPinned
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        host.scrollForInput(88); // S = 188, push-off = 184 - 188 = -4
        assertMirroredHeaderBounds(header, direction, startPad - 4, verticalReverse);
        host.scrollForInput(12); // S = 200, push-off = 184 - 200 = -16
        assertMirroredHeaderBounds(header, direction, startPad - 16, verticalReverse);
        assertValidDrawingOrderBijection(mHost.mView, header);

        // Scroll back to reclaim via takePinned and return to start without measure or layout.
        host.scrollForInput(-160); // S = 40
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isFalse();
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        host.scrollForInput(-40); // S = 0
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        assertValidDrawingOrderBijection(mHost.mView, header);
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();
    }

    private static void assertMirroredHeaderBounds(
            final View header,
            final ScrollDirectionManager direction,
            final int logicalStart,
            final boolean vertical) {
        final int expectedStart = direction.start(logicalStart, logicalStart + HEADER_EXTENT);
        final int expectedEnd = direction.end(logicalStart, logicalStart + HEADER_EXTENT);
        if (vertical) {
            assertThat(header.getTop()).isEqualTo(expectedStart);
            assertThat(header.getBottom()).isEqualTo(expectedEnd);
        } else {
            assertThat(header.getLeft()).isEqualTo(expectedStart);
            assertThat(header.getRight()).isEqualTo(expectedEnd);
        }
    }

    @Test
    public void circularScrollAcrossSeamKeepsZeroBringToFrontRelayoutOrHeaderLayout() {
        final Cards pinned = new Cards(5, 0, true);
        final Cards tail = new Cards(6, 100, false);
        mHost.open(
                true,
                R.layout.sticky_pattern_circular,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.grid(2),
                null);
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        header.resetCounters();
        mHost.mView.resetCounters();

        // Cross backward over the circular seam (unpins heading cleanly via offset).
        mHost.scroll(-16);
        assertThat(mHost.at(0)).isSameAs(header);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING + 16);
        assertThat(header.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mHost.mView, null);

        // Cross forward over the seam back into section 0 and through mPinned steady frames.
        mHost.scroll(32); // S = 16
        assertThat(mHost.at(0)).isSameAs(header);
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        assertValidDrawingOrderBijection(mHost.mView, header);

        mHost.scroll(84); // S = 100, header in mPinned
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        for (int step = 0; step < 15; step++) {
            mHost.scroll(4);
            assertValidDrawingOrderBijection(mHost.mView, header);
        }
        assertThat(mHost.start(header)).isEqualTo(START_PADDING);
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();

        // Continue forward across the full circular seam back into section 0.
        for (int step = 0; step < 30; step++) {
            mHost.scroll(16);
            assertValidDrawingOrderBijection(
                    mHost.mView, mHost.mView.sceneLayout().getPinnedHeading());
        }
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();
    }
}
