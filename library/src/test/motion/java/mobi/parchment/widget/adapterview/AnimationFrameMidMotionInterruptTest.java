// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AnimationFrameMidMotionInterruptTest extends AnimationFrameSchedulingTestSupport {

    @Test
    public void setSelectionMidFling_restsAtTheJumpAndReportsIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(firstChild().getLeft()).isNotEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling);

        mListView.setSelection(SEVENTH_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);

        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void setSelectionMidFling_withSelectOnSnap_selectsTheCellThatRestsOnce() {
        final CountingListView listView = selectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);
        fling(listView);
        runFrames(FRAMES_INTO_THE_FLING);

        listView.setSelection(SEVENTH_CELL);
        layOut(listView);
        idleMainLooper();

        assertThat(listView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(selections.mPositions).containsExactly(FIRST_CELL, SEVENTH_CELL);

        layOut(listView);
        idleMainLooper();

        assertThat(listView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(selections.mPositions).containsExactly(FIRST_CELL, SEVENTH_CELL);
    }

    @Test
    public void aDataSetChangeMidFling_restsAtTheJumpAndReportsIdle() {
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(childLefts()).doesNotContain(CENTRED_CELL_START);

        adapter.setCount(SHRUNK_ADAPTER_SIZE);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(childLefts()).contains(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);

        measureAndLayout();
        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void setSelectionMidSmoothScroll_restsAtTheJumpAndReportsIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(LAST_CELL);
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(firstChild().getLeft()).isNotEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling);

        mListView.setSelection(SEVENTH_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void setSelection_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.setSelection(SEVENTH_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void setSelectionToTheCellInPlace_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.setSelection(FIRST_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aDataSetChangeKeepingTheCount_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        mListView.setOnScrollListener(listener);
        mListView.reset();

        adapter.setCount(ADAPTER_SIZE);
        measureAndLayout();
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aDataSetChangeEmptyingTheAdapter_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        mListView.setOnScrollListener(listener);
        mListView.reset();

        adapter.setCount(EMPTY_ADAPTER);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.getChildCount()).isEqualTo(EMPTY_ADAPTER);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void setSelectionDuringADrag_leavesTheDragToTheFinger() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        mListView.setSelection(FOURTH_CELL);
        measureAndLayout();
        mListView.mGestureListener.onScroll(down(), moveTo(135f), 20f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
        assertThat(listener.mDisplacements).isEqualTo(A_DRAG_JUMP_DRAG_AND_RELEASE);
        assertThat(mListView.mLayoutManager.getViewForPosition(FOURTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aDataSetChangeDuringADrag_leavesTheDragToTheFinger() {
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        adapter.setCount(SHRUNK_ADAPTER_SIZE);
        measureAndLayout();
        mListView.mGestureListener.onScroll(down(), moveTo(135f), 20f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
        assertThat(listener.mDisplacements).isEqualTo(A_DRAG_JUMP_DRAG_AND_RELEASE);
    }

    @Test
    public void aJumpDuringADragOnAPager_pagesFromWhereItRests() {
        final CountingListView listView = viewPagerListView();
        listView.mGestureListener.onDown(down());
        listView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        listView.setSelection(FOURTH_CELL);
        layOut(listView);
        listView.mGestureListener.onUp();
        idleMainLooper();
        assertThat(listView.mLayoutManager.getViewForPosition(FOURTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);

        layOut(listView);
        fling(listView);
        idleMainLooper();

        assertThat(listView.mLayoutManager.getViewForPosition(FIFTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aDataSetChangeShrinkingBelowTheView_scrollWithinContent_atRest_runsNoFrame() {
        final CountingListView listView = withinContentListView();
        final ResizableAdapter adapter = new ResizableAdapter(listView.getContext());
        listView.setAdapter(adapter);
        layOut(listView);
        final RecordingScrollListener listener = new RecordingScrollListener();
        listView.setOnScrollListener(listener);
        listView.reset();

        adapter.setCount(TWO_CELLS);
        layOut(listView);
        idleMainLooper();

        assertThat(listView.getChildCount()).isEqualTo(TWO_CELLS);
        assertThat(listView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mScrollStates).isEmpty();
    }

    @Test
    public void setSelectionThenDetach_theFirstLayoutAfterReattachAppliesTheFrameNormally() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.setSelection(SEVENTH_CELL);
        mContent.removeView(mListView);
        idleMainLooper();
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        mListView.reset();

        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    private List<Integer> childLefts() {
        final List<Integer> lefts = new ArrayList<Integer>();
        for (int index = 0; index < mListView.getChildCount(); index++) {
            lefts.add(mListView.getChildAt(index).getLeft());
        }
        return lefts;
    }

    private CountingListView viewPagerListView() {
        return countingListView(R.layout.counting_view_pager_list_view);
    }
}
