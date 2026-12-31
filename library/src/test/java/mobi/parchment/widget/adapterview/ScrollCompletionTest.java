// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class ScrollCompletionTest {
    private final Rows mRows = new Rows();
    private final List<String> mReceipts = new ArrayList<>();
    private SettleListView mList;
    private FrameLayout mRoot;

    @Before
    public void open() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        mList =
                (SettleListView)
                        activity.getLayoutInflater()
                                .inflate(R.layout.settle_list_start, mRoot, false);
        mList.setAdapter(mRows);
        mRoot.addView(mList, new FrameLayout.LayoutParams(300, 300));
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void reversingInterruptsTheActiveRequestAndAllowsANewSeekAfterReflow() {
        start(39, "initial");
        mList.setReverseLayout(true);
        finish();
        start(25, "reversed");
        finish();
        assertThat(mReceipts).containsExactly("initial INTERRUPTED", "reversed COMPLETED");
        assertThat(mList.getScrollItemState().getSettledPosition()).isEqualTo(25);
    }

    @Test
    public void anAlreadyAlignedRequestHasOneCompletionAndNoInventedMotion() {
        start(0, "initial");
        finish();
        assertThat(mReceipts).containsExactly("initial COMPLETED");
        assertThat(mList.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void twoAcceptedRequestsRetainSeparateReasonsWhenOnlyTheSecondArrives() {
        start(35, "first");
        start(9, "second");
        finish();
        assertThat(mReceipts).containsExactly("first REPLACED", "second COMPLETED");
        assertThat(mList.getScrollItemState().getSettledPosition()).isEqualTo(9);
    }

    @Test
    public void anExplicitStopBeforeTheFirstFrameEndsOnlyThatRequest() {
        start(40, "cancelled");
        mList.stopScroll();
        finish();
        assertThat(mReceipts).containsExactly("cancelled INTERRUPTED");
        assertThat(mList.getScrollItemState().getSettledPosition()).isZero();
    }

    @Test
    public void removalOfTheRequestedRowHasItsOwnTerminalReason() {
        start(39, "removed");
        mRows.mIds.remove(39);
        mRows.notifyItemRangeRemoved(39, 1);
        finish();
        assertThat(mReceipts).containsExactly("removed TARGET_REMOVED");
    }

    @Test
    public void replacingTheHostAdapterAndDetachingTheViewEachReleaseTheObserver() {
        start(29, "old adapter");
        mList.setAdapter(new Rows());
        finish();
        start(32, "removed host");
        mRoot.removeView(mList);
        finish();
        assertThat(mReceipts)
                .containsExactly("old adapter INTERRUPTED", "removed host INTERRUPTED");
    }

    @Test
    public void aReplacementObserverMayStartAThirdRequestWithoutLosingOrDuplicatingReceipts() {
        assertThat(mList.smoothScrollToPosition(38, new Restart(mList, mReceipts))).isTrue();
        start(24, "second");
        finish();
        assertThat(mReceipts)
                .containsExactly("first REPLACED", "second REPLACED", "third COMPLETED");
        assertThat(mList.getScrollItemState().getSettledPosition()).isEqualTo(17);
    }

    @Test
    public void aStableIdTracksTwoEditsAndReportsTheActualOneShotLanding() {
        final long id = mRows.getItemId(32);
        assertThat(
                        mList.smoothScrollToItemId(
                                id, new SnapAlignment(.25, 0), new Receipt(mReceipts, "identity")))
                .isTrue();
        mRows.mIds.add(0, Long.MIN_VALUE);
        mRows.notifyItemRangeInserted(0, 1);
        mRows.mIds.add(0, 12L);
        mRows.notifyItemRangeInserted(0, 1);
        finish();
        assertThat(mReceipts).containsExactly("identity COMPLETED");
        assertThat(
                        ((AbstractAdapterView<?, ?>) mList)
                                .sceneLayout()
                                .getViewForPosition(34)
                                .getTop())
                .isEqualTo(75);
    }

    @Test
    public void aMissingIdIsRejectedWhileLaterRemovalOfAnAcceptedIdReportsOnce() {
        final long id = mRows.getItemId(39);
        assertThat(mList.smoothScrollToItemId(id, null, new Receipt(mReceipts, "accepted")))
                .isTrue();
        assertThat(mList.smoothScrollToItemId(55, null, new Receipt(mReceipts, "missing")))
                .isFalse();
        mRows.mIds.remove(39);
        mRows.notifyDataSetChanged();
        finish();
        assertThat(mReceipts).containsExactly("accepted TARGET_REMOVED");
    }

    @Test
    public void anItemClickCanReplaceASeekBeforeTheDefaultTapSnap() {
        mList.setOnItemClickListener(new ClickSeek());
        touchRow(1, MotionEvent.ACTION_DOWN);
        touchRow(1, MotionEvent.ACTION_UP);
        checkClickLanding();
    }

    @Test
    public void anEnterClickCanReplaceASeekBeforeTheExplicitTapSnap() {
        mList.setTapToSnapEnabled(true);
        mList.setOnItemClickListener(new ClickSeek());
        final View row = mList.getLayoutManager().getViewForPosition(1);
        row.setFocusableInTouchMode(true);
        assertThat(row.requestFocus()).isTrue();
        final int enter = KeyEvent.KEYCODE_ENTER;
        assertThat(mList.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, enter))).isTrue();
        assertThat(mList.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, enter))).isTrue();
        checkClickLanding();
    }

    private void checkClickLanding() {
        finish();
        assertThat(mReceipts).containsExactly("first REPLACED", "second COMPLETED");
        assertThat(mList.getScrollItemState().getSettledPosition()).isEqualTo(17);
        assertThat(mList.getLayoutManager().getViewForPosition(17).getTop()).isZero();
    }

    @Test
    public void disablingTheTappedRowDuringReleasePreservesTheAdaptersNewSeek() {
        touchRow(1, MotionEvent.ACTION_DOWN);
        mRows.mRedirectOnCheck = true;
        touchRow(1, MotionEvent.ACTION_UP);
        assertThat(mRows.mRedirectOnCheck).isFalse();
        finish();
        assertThat(mReceipts).containsExactly("redirect COMPLETED");
        assertThat(mList.getLayoutManager().getViewForPosition(21).getTop()).isZero();
    }

    private final class ClickSeek implements AdapterView.OnItemClickListener {
        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            assertThat(position).isEqualTo(1);
            start(35, "first");
            start(17, "second");
        }
    }

    @Test
    public void realTouchCancelsAnAnimatedRequestAndLegacySeeksReplaceOne() {
        start(39, "touched");
        touchRow(0, MotionEvent.ACTION_DOWN);
        touchRow(0, MotionEvent.ACTION_UP);
        finish();
        start(26, "old seek");
        mList.smoothScrollToPosition(9);
        finish();
        assertThat(mReceipts).containsExactly("touched INTERRUPTED", "old seek REPLACED");
        assertThat(mList.getScrollItemState().getSettledPosition()).isEqualTo(9);
    }

    private void touchRow(final int position, final int action) {
        final View row = mList.getLayoutManager().getViewForPosition(position);
        final int x = row.getLeft() + row.getWidth() / 2;
        final int y = row.getTop() + row.getHeight() / 2;
        final int time = action == MotionEvent.ACTION_DOWN ? 0 : 8;
        final MotionEvent event = MotionEvent.obtain(0, time, action, x, y, 0);
        try {
            mList.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    @Test
    public void aPositionRequestFollowsGranularMovementOfItsTarget() {
        start(39, "position");
        mRows.mIds.add(0, 42L);
        mRows.notifyItemRangeInserted(0, 1);
        finish();
        assertThat(mReceipts).containsExactly("position COMPLETED");
        assertThat(mList.getScrollItemState().getSettledPosition()).isEqualTo(40);
    }

    private static final class Restart implements ScrollCompletion {
        private final SettleListView mHost;
        private final List<String> mReceipts;

        Restart(final SettleListView host, final List<String> receipts) {
            mHost = host;
            mReceipts = receipts;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mReceipts.add("first " + outcome.name());
            mHost.smoothScrollToPosition(17, new Receipt(mReceipts, "third"));
        }
    }

    private void start(final int position, final String name) {
        assertThat(mList.smoothScrollToPosition(position, new Receipt(mReceipts, name))).isTrue();
    }

    private void finish() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
    }

    static final class Receipt implements ScrollCompletion {
        private final List<String> mReceipts;
        private final String mName;

        Receipt(final List<String> receipts, final String name) {
            mReceipts = receipts;
            mName = name;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mReceipts.add(mName + " " + outcome.name());
        }
    }

    private final class Rows extends IncrementalAdapter {
        private final List<Long> mIds = new ArrayList<>();
        private boolean mRedirectOnCheck;

        @Override
        public boolean isEnabled(final int position) {
            if (!mRedirectOnCheck) return true;
            mRedirectOnCheck = false;
            start(21, "redirect");
            return false;
        }

        Rows() {
            for (int position = 0; position < 50; position++) mIds.add((long) position - 100);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Long getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup host) {
            if (convert != null) return convert;
            final View row = new View(host.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return row;
        }
    }
}
