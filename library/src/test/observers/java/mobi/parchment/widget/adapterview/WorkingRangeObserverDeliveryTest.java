// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class WorkingRangeObserverDeliveryTest extends WorkingRangePrefetchTestSupport {

    @Test
    public void observerBeforeFirstAdapterWaitsForLayoutInsteadOfReceivingAnEmptyReset() {
        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription subscription = list.observeWorkingRange(listener);

        list.setAdapter(FixedRows.stable(40, VIEWPORT, ROW_EXTENT));
        assertThat(listener.mSnapshots).isEmpty();
        assertThat(listener.mEntered).isEmpty();
        assertThat(listener.mExited).isEmpty();

        mountAndLayout(list, VIEWPORT, VIEWPORT);
        assertThat(listener.mSnapshots).hasSize(1);
        assertThat(listener.mLastSnapshot.getVisibleFirst()).isZero();
        assertThat(listener.mEntered).contains("PRELOAD:3", "DISPLAY:3");
        assertThat(listener.mExited).isEmpty();
        subscription.close();
        mRoot.removeView(list);
    }

    @Test
    public void observerAddedFromFirstLayoutSnapshotReceivesItsRangesInTheSamePass() {
        final ObserverChain chain = startObserverChain(2);
        final RecordingRangeListener first = chain.mListeners.get(0);
        final RecordingRangeListener late = chain.mListeners.get(1);

        assertThat(first.mSnapshots).hasSize(1);
        assertThat(late.mSnapshots).containsExactlyElementsOf(first.mSnapshots);
        assertThat(late.mEntered)
                .containsExactly("PRELOAD:3", "PRELOAD:4", "DISPLAY:3", "DISPLAY:4");
        assertThat(late.mExited).isEmpty();
        closeObserverChain(chain);
    }

    @Test
    public void observerChainFinishesOnLaterFramesWithoutAnotherLayoutOrScroll() {
        final ObserverChain chain = startObserverChain(CHAIN_LENGTH);
        assertThat(chain.mListeners).hasSizeLessThan(CHAIN_LENGTH);

        shadowOf(Looper.getMainLooper()).idleFor(OBSERVER_FRAMES);

        assertThat(chain.mListeners).hasSize(CHAIN_LENGTH);
        assertThat(chain.mMaxDepth).isLessThanOrEqualTo(2);
        final WorkingRangeSnapshot initial = chain.mListeners.get(0).mLastSnapshot;
        for (final RecordingRangeListener listener : chain.mListeners) {
            assertThat(listener.mSnapshots).containsExactly(initial);
            assertThat(listener.mEntered)
                    .containsExactly("PRELOAD:3", "PRELOAD:4", "DISPLAY:3", "DISPLAY:4");
            assertThat(listener.mExited).isEmpty();
        }
        closeObserverChain(chain);
    }

    @Test
    public void observerChainResetBeforeNextFrameWaitsForReplacementLayout() {
        final ObserverChain chain = startObserverChain(CHAIN_LENGTH);
        final RecordingRangeListener first = chain.mListeners.get(0);
        final int pendingIndex = chain.mListeners.size() - 1;
        final RecordingRangeListener pending = chain.mListeners.get(pendingIndex);
        assertThat(pending.mSnapshots).isEmpty();

        chain.mList.setAdapter(FixedRows.stable(4, VIEWPORT, ROW_EXTENT));
        shadowOf(Looper.getMainLooper()).idleFor(OBSERVER_FRAMES);

        assertThat(first.mLastSnapshot).isSameAs(WorkingRangeSnapshot.EMPTY);
        assertThat(pending.mSnapshots).isEmpty();
        assertThat(pending.mEntered).isEmpty();
        assertThat(pending.mExited).isEmpty();

        ProfileViews.layoutExact(chain.mList, VIEWPORT, VIEWPORT);
        shadowOf(Looper.getMainLooper()).idleFor(OBSERVER_FRAMES);
        assertThat(chain.mListeners).hasSize(CHAIN_LENGTH);
        for (int i = pendingIndex; i < CHAIN_LENGTH; i++) {
            final RecordingRangeListener listener = chain.mListeners.get(i);
            assertThat(listener.mSnapshots).containsExactly(first.mLastSnapshot);
            assertThat(listener.mEntered).containsExactly("PRELOAD:3", "DISPLAY:3");
            assertThat(listener.mExited).isEmpty();
        }
        closeObserverChain(chain);
    }

    @Test
    public void adapterReplacementClearsExistingObserversAndKeepsNewObserversPending() {
        final VerticalListView<Adapter> list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        assertThat(existing.mEntered).isNotEmpty();
        list.requestLayout();
        final RecordingRangeListener late = new RecordingRangeListener();
        final WorkingRangeSubscription second = list.observeWorkingRange(late);

        list.setAdapter(FixedRows.stable(5, VIEWPORT, ROW_EXTENT));
        assertThat(existing.mLastSnapshot).isSameAs(WorkingRangeSnapshot.EMPTY);
        assertThat(existing.mExited).containsExactlyElementsOf(existing.mEntered);
        assertThat(late.mSnapshots).isEmpty();
        assertThat(late.mEntered).isEmpty();
        assertThat(late.mExited).isEmpty();

        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(late.mSnapshots).containsExactly(existing.mLastSnapshot);
        assertThat(late.mEntered)
                .containsExactly("PRELOAD:3", "PRELOAD:4", "DISPLAY:3", "DISPLAY:4");
        assertThat(late.mExited).isEmpty();
        second.close();
        first.close();
        mRoot.removeView(list);
    }

    @Test
    public void lateObserverDuringPendingLayoutReceivesInitialEntersEvenIfBoundsStayTheSame() {
        final VerticalListView<Adapter> list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        assertThat(existing.mEntered).isNotEmpty();

        list.requestLayout();
        final RecordingRangeListener late = new RecordingRangeListener();
        final WorkingRangeSubscription second = list.observeWorkingRange(late);
        assertThat(late.mSnapshots).isEmpty();
        assertThat(late.mEntered).isEmpty();
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);

        assertThat(existing.mSnapshots).hasSize(1);
        assertThat(late.mSnapshots).containsExactly(existing.mLastSnapshot);
        assertThat(late.mEntered).containsExactlyElementsOf(existing.mEntered);
        assertThat(late.mExited).isEmpty();
        mRoot.removeView(list);
        assertThat(late.mExited).containsExactlyElementsOf(late.mEntered);
        second.close();
        first.close();
    }

    @Test
    public void lateObserverDuringPendingLayoutStartsWithSettledTiersAndNoInheritedExits() {
        final VerticalListView<Adapter> list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        list.requestLayout();
        final RecordingRangeListener late = new RecordingRangeListener();
        final WorkingRangeSubscription second = list.observeWorkingRange(late);
        list.setWorkingRangeSpec(
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(1.0f)
                        .displayLeadingScreens(0.0f)
                        .build());
        assertThat(late.mSnapshots).isEmpty();
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);

        assertThat(existing.mExited).contains("DISPLAY:3");
        assertThat(late.mSnapshots).containsExactly(existing.mLastSnapshot);
        assertThat(late.mExited).isEmpty();
        assertThat(late.mEntered).containsExactly("PRELOAD:3", "PRELOAD:4", "PRELOAD:5");
        second.close();
        first.close();
        mRoot.removeView(list);
    }

    @Test
    public void throwingDuringInitialDeliveryReleasesOnlyTheUnreturnedSubscription() {
        final VerticalListView<Adapter> list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        final IllegalStateException failure = new IllegalStateException("initial enter failed");
        final OnWorkingRangeListener failing =
                new OnWorkingRangeListener() {
                    @Override
                    public void onWorkingRangeChanged(
                            final View view, final WorkingRangeSnapshot snapshot) {}

                    @Override
                    public void onItemEnteredRange(
                            final int position, final WorkingRangeTier tier) {
                        throw failure;
                    }
                };
        assertThatThrownBy(() -> list.observeWorkingRange(failing)).isSameAs(failure);

        assertThat(list.scrollByPixels(ROW_EXTENT)).isPositive();
        assertThat(existing.mExited).isNotEmpty();
        first.close();
        assertThat(host(list).mPrefetchCoordinator.hasSubscribers()).isFalse();
        mRoot.removeView(list);
    }

    @Test
    public void
            reentrantSetWorkingRangeSpec_insideOnWorkingRangeChangedDuringLayout_emitsUpdatedWiderRangeImmediately() {
        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        final WorkingRangeSpec narrow =
                new WorkingRangeSpec.Builder()
                        .displayLeadingScreens(0.5f)
                        .preloadLeadingScreens(1.0f)
                        .trailingScreens(0.0f)
                        .build();
        final WorkingRangeSpec wide =
                new WorkingRangeSpec.Builder()
                        .displayLeadingScreens(2.0f)
                        .preloadLeadingScreens(4.0f)
                        .trailingScreens(0.0f)
                        .build();
        list.setWorkingRangeSpec(narrow);
        list.setAdapter(FixedRows.stable(40, VIEWPORT, ROW_EXTENT));

        final List<WorkingRangeSnapshot> snapshots = new ArrayList<>();
        final boolean[] widened = {false};
        final WorkingRangeSubscription sub =
                list.observeWorkingRange((view, snapshot) -> {
                    snapshots.add(snapshot);
                    if (!widened[0] && !snapshot.isEmpty()) {
                        widened[0] = true;
                        list.setWorkingRangeSpec(wide);
                    }
                });

        // Single idle layout pass (no scroll): re-entrant spec update during onLayout() must be
        // drained immediately after layoutFrameInternal completes.
        mountAndLayout(list, VIEWPORT, VIEWPORT);

        assertThat(widened[0]).isTrue();
        assertThat(snapshots).hasSizeGreaterThanOrEqualTo(2);
        final WorkingRangeSnapshot latest = snapshots.get(snapshots.size() - 1);
        assertThat(latest.getVisibleFirst()).isEqualTo(0);
        assertThat(latest.getVisibleLast()).isEqualTo(2);
        // 3 items/screen * 2.0 display screens = 6 items ([3..8]); 4.0 preload screens = 12 items
        // ([3..14]).
        assertThat(latest.getDisplayFirst()).isEqualTo(3);
        assertThat(latest.getDisplayLast()).isEqualTo(8);
        assertThat(latest.getPreloadFirst()).isEqualTo(3);
        assertThat(latest.getPreloadLast()).isEqualTo(14);

        sub.close();
        mRoot.removeView(list);
    }

    private ObserverChain startObserverChain(final int length) {
        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        list.setAdapter(FixedRows.stable(5, VIEWPORT, ROW_EXTENT));
        final ObserverChain chain = new ObserverChain(list, length);
        chain.subscribeNext();
        // Keep the list attached for frame callbacks without incidental parent layouts.
        mRoot.suppressLayout(true);
        mRoot.addView(list, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);
        return chain;
    }

    private void closeObserverChain(final ObserverChain chain) {
        for (final ChainedRangeListener listener : chain.mListeners) {
            listener.mSubscription.close();
        }
        assertThat(host(chain.mList).mPrefetchCoordinator.hasSubscribers()).isFalse();
        mRoot.removeView(chain.mList);
        mRoot.suppressLayout(false);
    }

    private VerticalListView<Adapter> mountedWorkingRangeList() {
        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        list.setAdapter(FixedRows.stable(40, VIEWPORT, ROW_EXTENT));
        mountAndLayout(list, VIEWPORT, VIEWPORT);
        return list;
    }

    private static final class ObserverChain {
        final VerticalListView<Adapter> mList;
        final int mLength;
        final List<ChainedRangeListener> mListeners = new ArrayList<>();
        int mDepth;
        int mMaxDepth;

        ObserverChain(final VerticalListView<Adapter> list, final int length) {
            mList = list;
            mLength = length;
        }

        void subscribeNext() {
            if (mListeners.size() == mLength) return;
            final ChainedRangeListener listener = new ChainedRangeListener(this);
            mListeners.add(listener);
            listener.mSubscription = mList.observeWorkingRange(listener);
        }
    }

    private static final class ChainedRangeListener extends RecordingRangeListener {
        private final ObserverChain mChain;
        WorkingRangeSubscription mSubscription;

        ChainedRangeListener(final ObserverChain chain) {
            mChain = chain;
        }

        @Override
        public void onWorkingRangeChanged(final View view, final WorkingRangeSnapshot snapshot) {
            super.onWorkingRangeChanged(view, snapshot);
            if (mSnapshots.size() != 1) return;
            mChain.mDepth++;
            mChain.mMaxDepth = Math.max(mChain.mMaxDepth, mChain.mDepth);
            mChain.subscribeNext();
            mChain.mDepth--;
        }
    }
}
