// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.CARD;
import static mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.SIZE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.Rows;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ListTailFollowAndAnchorPreservationTest {

    private final ListLayoutManagerUpdatesTestSupport mHost =
            new ListLayoutManagerUpdatesTestSupport();

    @Before
    public void attach() {
        mHost.attach();
    }

    @Test
    public void anAppendAtTheTailFollowsTheNewContentWithoutChangingSelection() {
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        mHost.mList.setSelection(6);
        mHost.layout();
        final long selected = mHost.mList.getSelectedItemId();
        assertThat(mHost.mList.<View>findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        mHost.append(18, 19);
        assertThat(mHost.mList.getLastVisiblePosition()).isEqualTo(9);
        assertThat(mHost.mList.<View>findViewWithTag(19).getBottom()).isEqualTo(SIZE);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(selected);
    }

    @Test
    public void anExplicitRevealBeforeTheAppendLayoutTakesTheReaderAwayFromTheTail() {
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        final int count = mHost.mRows.getCount();
        mHost.mRows.mIds.add(18);
        mHost.mRows.notifyItemRangeInserted(count, 1);
        mHost.mList.scrollToPosition(0);
        mHost.layout();
        assertThat(mHost.mList.getFirstVisiblePosition()).isZero();
        assertThat(mHost.mList.findViewWithTag(10).getTop()).isEqualTo(mHost.mList.getPaddingTop());
        mHost.append(19);
        assertThat(mHost.mList.getFirstVisiblePosition()).isZero();
    }

    @Test
    public void anAcceptedStableSeekWinsOverThePendingAppendedTail() {
        seekAfterAppend(false);
    }

    @Test
    public void aStableSeekAfterAFullRefreshWaitsForTheTailToBeLaidOut() {
        seekAfterAppend(true);
    }

    private void seekAfterAppend(final boolean fullRefresh) {
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        assertThat(mHost.mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        final int count = mHost.mRows.getCount();
        for (int id = 18; id < 60; id++) mHost.mRows.mIds.add(id);
        final SnapAlignment line = new SnapAlignment(0, 0, 30);
        if (fullRefresh) {
            mHost.mRows.notifyDataSetChanged();
            // A full refresh releases all drawn rows until the next layout.
            assertThat(mHost.mList.smoothScrollToItemId(11, line)).isFalse();
            mHost.layout();
            assertThat(mHost.mList.findViewWithTag(59).getBottom()).isEqualTo(SIZE);
        } else {
            mHost.mRows.notifyItemRangeInserted(count, mHost.mRows.getCount() - count);
            assertThat(mHost.mList.isLayoutRequested()).isTrue();
        }
        assertThat(mHost.mList.smoothScrollToItemId(11, line)).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        assertThat(mHost.mList.findViewWithTag(11).getTop()).isEqualTo(30);
        final ScrollItemState state = mHost.mList.getScrollItemState();
        assertThat(state.getScrollState()).isEqualTo(ScrollState.idle);
        assertThat(state.getTargetPosition()).isEqualTo(mHost.mList.getFirstVisiblePosition());
        assertThat(state.getSettledPosition()).isEqualTo(state.getTargetPosition());
    }

    @Test
    public void stoppingBetweenAnAppendAndLayoutKeepsTheCommittedReadingPosition() {
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        final int count = mHost.mRows.getCount();
        mHost.mRows.mIds.add(18);
        mHost.mRows.notifyItemRangeInserted(count, 1);
        mHost.mList.stopScroll();
        mHost.layout();
        assertThat(mHost.mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        assertThat(mHost.mList.getLastVisiblePosition()).isEqualTo(count - 1);
        mHost.append(19);
        assertThat(mHost.mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        mHost.mList.scrollByPixels(1000);
        mHost.append(20);
        assertThat(mHost.mList.findViewWithTag(20).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void anExplicitPixelMoveBeforeTheAppendLayoutUsesTheCommittedViewport() {
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        final int count = mHost.mRows.getCount();
        mHost.mRows.mIds.add(18);
        mHost.mRows.notifyItemRangeInserted(count, 1);
        assertThat(mHost.mList.scrollByPixels(-24)).isEqualTo(-24);
        mHost.layout();
        assertThat(mHost.mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE + 24);
        mHost.append(19);
        assertThat(mHost.mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE + 24);
    }

    @Test
    public void onePixelOutsideTheThresholdSuspendsFollowUntilTheReaderReturns() {
        mHost.mList.setFollowTailThreshold(24);
        mHost.browse(-1000);
        mHost.browse(25);
        final View reader = mHost.mList.getChildAt(1);
        final int edge = reader.getTop();
        mHost.append(18);
        assertThat(reader.getTop()).isEqualTo(edge);
        assertThat(mHost.mList.getLastVisiblePosition()).isLessThan(8);
        mHost.browse(-1000);
        mHost.browse(24);
        mHost.append(19);
        assertThat(mHost.mList.<View>findViewWithTag(19).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void aTailOutsideTheAttachedWindowCanStillBeWithinThePixelThreshold() {
        mHost.mList.setFollowTailThreshold(120);
        mHost.browse(-1000);
        mHost.browse(110);
        assertThat(mHost.mList.<View>findViewWithTag(17)).isNull();
        mHost.append(18);
        assertThat(mHost.mList.<View>findViewWithTag(18)).isNotNull();
        assertThat(mHost.mList.<View>findViewWithTag(18).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void defaultAndClearedTailFollowingLeaveTheReaderInPlace() {
        mHost.browse(-1000);
        final View before = mHost.mList.findViewWithTag(17);
        mHost.append(18);
        assertThat(before.getBottom()).isEqualTo(SIZE);
        mHost.mList.setFollowTailThreshold(50);
        mHost.mList.clearFollowTailThreshold();
        mHost.browse(-1000);
        final View back = mHost.mList.findViewWithTag(18);
        mHost.append(19);
        assertThat(back.getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void aStableFullAppendFollowsButPrependingAtTheSameCountBoundaryDoesNot() {
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        mHost.mRows.mIds.add(18);
        mHost.mRows.notifyDataSetChanged();
        mHost.layout();
        assertThat(mHost.mList.<View>findViewWithTag(18)).isNotNull();
        assertThat(mHost.mList.<View>findViewWithTag(18).getBottom()).isEqualTo(SIZE);
        mHost.browse(40);
        final int edge = mHost.mList.findViewWithTag(17).getTop();
        mHost.mRows.mIds.add(0, 99);
        mHost.mRows.notifyDataSetChanged();
        mHost.layout();
        assertThat(mHost.mList.<View>findViewWithTag(17).getTop()).isEqualTo(edge);
    }

    @Test
    public void shortMessagesKeepTheirUsualCenterUntilTheContentCanReachTheEnd() {
        mHost.mRows.mIds.subList(3, mHost.mRows.getCount()).clear();
        mHost.mRows.notifyDataSetChanged();
        mHost.layout();
        mHost.mList.setFollowTailThreshold(0);
        mHost.append(18);
        assertThat(mHost.mList.findViewWithTag(10).getTop()).isEqualTo((SIZE - 4 * CARD) / 2);
        mHost.append(19);
        assertThat(mHost.mList.findViewWithTag(19).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void successiveAppendsCoalesceAndKeepAnExistingVisibleFieldFocused() {
        mHost.mRows.mStable = false;
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        final View field = mHost.mList.findViewWithTag(17).findViewById(Rows.CHILD);
        assertThat(field.requestFocusFromTouch()).isTrue();
        mHost.mRows.mIds.add(18);
        mHost.mRows.notifyItemRangeInserted(8, 1);
        mHost.append(19);
        assertThat(mHost.mList.findViewWithTag(19).getBottom()).isEqualTo(SIZE);
        assertThat(mHost.mList.findFocus())
                .isSameAs(mHost.mList.findViewWithTag(17).findViewById(Rows.CHILD));
    }

    @Test
    public void navigationAfterAnAppendSupersedesThePendingFollow() {
        mHost.mList.setFollowTailThreshold(40);
        mHost.browse(-1000);
        mHost.mRows.mIds.add(18);
        mHost.mRows.notifyItemRangeInserted(8, 1);
        mHost.browse(48);
        mHost.layout();
        assertThat(mHost.mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE + 48);
    }

    @Test
    public void disablingTheRuleDropsAnAlreadyQueuedAppend() {
        mHost.mList.setFollowTailThreshold(0);
        mHost.browse(-1000);
        mHost.mRows.mIds.add(18);
        mHost.mRows.notifyItemRangeInserted(8, 1);
        mHost.mList.clearFollowTailThreshold();
        mHost.layout();
        assertThat(mHost.mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        assertThatIllegalArgumentException().isThrownBy(this::setNegativeThreshold);
    }

    private void setNegativeThreshold() {
        mHost.mList.setFollowTailThreshold(-1);
    }

    @Test
    public void aLateImageInTheClippedLeadingRowKeepsTheNextReadingRowAtItsEdge() {
        mHost.showPartiallyScrolledWindow();
        final View image = mHost.mList.getChildAt(0);
        final View reading = mHost.mList.getChildAt(1);
        final View editor = reading.findViewById(Rows.CHILD);
        assertThat(editor.requestFocusFromTouch()).isTrue();
        mHost.mList.setSelection(2);
        mHost.layout();
        final int edge = reading.getTop();
        assertThat(edge).isEqualTo(48);

        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
        mHost.layout();

        assertThat(reading.getTop()).isEqualTo(edge);
        assertThat(image.getBottom()).isEqualTo(edge);
        assertThat(mHost.mList.getItemIdAtPosition(mHost.mList.getPositionForView(reading)))
                .isEqualTo(12);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(editor.hasFocus()).isTrue();

        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
        mHost.layout();
        assertThat(reading.getTop()).isEqualTo(edge);
    }

    @Test
    public void aLateImageAtTheTrueStartExpandsIntoTheFollowingRows() {
        final View image = mHost.mList.getChildAt(0);
        final View next = mHost.mList.getChildAt(1);
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
        mHost.layout();
        assertThat(image.getTop()).isZero();
        assertThat(next.getTop()).isEqualTo(CARD * 2);
    }

    @Test
    public void aLateImageInAFullStableSnapshotKeepsTheExistingReadingRow() {
        mHost.showPartiallyScrolledWindow();
        final int edge = mHost.mList.getChildAt(1).getTop();
        mHost.mRows.mExpandedId = 11;
        mHost.mRows.mIds.add(0, 99);
        mHost.mRows.notifyDataSetChanged();
        mHost.layout();
        final View reading = mHost.mList.findViewWithTag(12);
        assertThat(reading.getTop()).isEqualTo(edge);
    }

    @Test
    public void anOversizedReadingRowKeepsItsOwnOffsetAsItGrows() {
        final View image = mHost.mList.getChildAt(0);
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, SIZE * 2));
        mHost.layout();
        ((AbstractAdapterView<?, ?>) mHost.mList).scrollForInput(-20);
        assertThat(image.getTop()).isEqualTo(-20);
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, SIZE * 3));
        mHost.layout();
        assertThat(image.getTop()).isEqualTo(-20);
    }

    @Test
    public void aFullyVisibleImageGrowingBeforeTheFocusedFieldKeepsThatFieldInPlace() {
        mHost.showPartiallyScrolledWindow();
        final View image = mHost.mList.getChildAt(1);
        final View reading = mHost.mList.getChildAt(2);
        final View field = reading.findViewById(Rows.CHILD);
        assertThat(field.requestFocusFromTouch()).isTrue();
        final int edge = reading.getTop();
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
        mHost.layout();
        assertThat(reading.getTop()).isEqualTo(edge);
        assertThat(mHost.mList.findFocus()).isSameAs(field);
    }

    @Test
    public void aPrependAndLatePayloadPreserveTheSurvivingReadingRow() {
        mHost.showPartiallyScrolledWindow();
        final View reading = mHost.mList.getChildAt(1);
        final int edge = reading.getTop();
        mHost.mRows.mIds.add(0, 99);
        mHost.mRows.notifyItemRangeInserted(0, 1);
        mHost.mRows.notifyItemRangeChanged(2, 1, "grow");
        mHost.layout();
        assertThat(mHost.mList.getItemIdAtPosition(mHost.mList.getPositionForView(reading)))
                .isEqualTo(12);
        assertThat(reading.getTop()).isEqualTo(edge);
    }

    @Test
    public void prependAndRemoveBeforeDrawnWindow_retainEveryCardWithoutBindOrLayout() {
        mHost.showPartiallyScrolledWindow();
        mHost.mList.setSelection(2);
        mHost.layout();
        final View first = mHost.mList.getChildAt(0);
        final View last = mHost.mList.getChildAt(4);
        final int top = first.getTop();
        mHost.mRows.mBinds.clear();
        mHost.mRows.mLayoutCalls = 0;
        mHost.mRows.mIds.add(0, 98);
        mHost.mRows.notifyItemRangeInserted(0, 1);
        mHost.layout();
        assertThat(Arrays.asList(mHost.mRows.mBinds.size(), mHost.mRows.mLayoutCalls))
                .containsExactly(0, 0);
        assertThat(mHost.mList.getChildAt(0)).isSameAs(first);
        assertThat(mHost.mList.getChildAt(4)).isSameAs(last);
        assertThat(first.getTop()).isEqualTo(top);
        assertThat(mHost.mList.getPositionForView(first)).isEqualTo(2);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mHost.mList.isLayoutRequested()).isFalse();
        mHost.mRows.mIds.remove(0);
        mHost.mRows.notifyItemRangeRemoved(0, 1);
        assertThat(mHost.mList.getPositionForView(first)).isEqualTo(1);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(2);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mHost.mList.isLayoutRequested()).isFalse();
        assertThat(mHost.mRows.mBinds).isEmpty();
    }

    @Test
    public void keyboardSelectionAfterAPrependUpdatesBothDrawnSelectionStates() {
        mHost.mList.setSelection(2);
        mHost.layout();
        final View selected = mHost.mList.getSelectedView();
        assertThat(selected.isSelected()).isTrue();
        mHost.mRows.mIds.add(0, 99);
        mHost.mRows.notifyItemRangeInserted(0, 1);
        assertThat(mHost.mList.getSelectedView()).isSameAs(selected);
        mHost.mList.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        mHost.mList.setFocusableInTouchMode(true);
        assertThat(mHost.mList.requestFocus()).isTrue();
        assertThat(
                        mHost.mList.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
                .isTrue();
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(2);
        assertThat(mHost.mList.getSelectedView().isSelected()).isTrue();
        assertThat(selected.isSelected()).isFalse();
    }

    @Test
    public void reattachingAfterAMissedShrinkKeepsTheSelectedIdQueryable() {
        mHost.mList.setSelection(2);
        mHost.layout();
        mHost.mContent.removeView(mHost.mList);
        mHost.mRows.mIds.subList(1, mHost.mRows.getCount()).clear();
        mHost.mRows.notifyDataSetChanged();
        assertThat(mHost.mList.getSelectedItemId())
                .isEqualTo(android.widget.AdapterView.INVALID_ROW_ID);
        mHost.mContent.addView(mHost.mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        mHost.layout();
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(10);
        assertThat(mHost.mList.getSelectedItemPosition()).isZero();
    }

    @Test
    public void reattachingAfterAMissedReorderRecoversTheAnchorAndSelectedId() {
        mHost.showPartiallyScrolledWindow();
        mHost.mList.setSelection(2);
        mHost.layout();
        mHost.mContent.removeView(mHost.mList);
        Collections.rotate(mHost.mRows.mIds, 1);
        mHost.mRows.notifyDataSetChanged();
        mHost.mContent.addView(mHost.mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        mHost.layout();
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(mHost.mList.getChildAt(0).getTop()).isEqualTo(-16);
    }

    @Test
    public void appendPastTheWindow_reusesEveryCardWithoutBindsOrLayout() {
        final View last = mHost.mList.getChildAt(4);
        mHost.mRows.mLayoutCalls = 0;
        mHost.mRows.mIds.add(99);
        mHost.mRows.notifyItemRangeInserted(8, 1);
        mHost.layout();
        assertThat(Arrays.asList(mHost.mRows.mBinds.size(), mHost.mRows.mLayoutCalls))
                .containsExactly(0, 0);
        assertThat(mHost.mList.getChildAt(4)).isSameAs(last);
        assertThat(mHost.mRows.mBinds).isEmpty();
        assertThat(mHost.mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void shiftedRowType_rebindsThroughTheCompatibleTypePool() {
        mHost.mRows.mAlternateAt = 1;
        mHost.mRows.notifyItemRangeChanged(1, 1, null);
        mHost.layout();
        mHost.mRows.mIds.add(0, 51);
        mHost.mRows.notifyItemRangeInserted(0, 1);
        assertThat(mHost.mList.isLayoutRequested()).isTrue();
        mHost.layout();
        assertThat(mHost.mList.getChildAt(0).getId()).isEqualTo(Rows.ALTERNATE);
    }

    @Test
    public void appendToAWindowWithRoom_admitsTheNewItem() {
        mHost.mRows.mIds.subList(2, 8).clear();
        mHost.mRows.notifyItemRangeRemoved(2, 6);
        mHost.layout();
        mHost.mRows.mIds.add(20);
        mHost.mRows.notifyItemRangeInserted(2, 1);
        mHost.layout();
        assertThat(mHost.mList.getChildCount()).isEqualTo(3);
    }

    @Test
    public void moveInsideTheWindow_changesOrderAndKeepsSelectedIdentity() {
        mHost.mList.setSelection(2);
        mHost.layout();
        final View moved = mHost.mList.getChildAt(2);
        mHost.mRows.mBinds.clear();
        Collections.swap(mHost.mRows.mIds, 2, 3);
        mHost.mRows.notifyItemRangeMoved(2, 3, 1);
        mHost.layout();
        assertThat(mHost.mList.getChildAt(2).getTag()).isEqualTo(13);
        assertThat(mHost.mList.getChildAt(3).getTag()).isEqualTo(12);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mHost.mList.getChildAt(3)).isSameAs(moved);
        assertThat(mHost.mRows.mBinds).isEmpty();
    }

    @Test
    public void insertAndRemoveBeforeTraversalBindOnlyTheNewVisibleRow() {
        final View survivor = mHost.mList.getChildAt(2);
        mHost.mRows.mIds.add(1, 88);
        mHost.mRows.notifyItemRangeInserted(1, 1);
        mHost.mRows.mIds.remove(2);
        mHost.mRows.notifyItemRangeRemoved(2, 1);
        mHost.layout();
        assertThat(mHost.mList.getChildAt(2)).isSameAs(survivor);
        assertThat(mHost.mList.getChildAt(1).getTag()).isEqualTo(88);
        assertThat(mHost.mRows.mBinds).containsExactly(1);
    }
}
