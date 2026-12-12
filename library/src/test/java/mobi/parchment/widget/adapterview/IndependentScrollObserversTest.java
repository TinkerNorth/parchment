// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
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
import org.robolectric.shadows.ShadowChoreographer;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class IndependentScrollObserversTest {
    private SettleListView mList;

    @Before
    public void open() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList =
                (SettleListView)
                        activity.getLayoutInflater()
                                .inflate(R.layout.settle_list_start, root, false);
        mList.setAdapter(new Rows());
        root.addView(mList, new FrameLayout.LayoutParams(300, 300));
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void clearingThePrimaryAndRemovingOneObserverLeaveTheOtherObserverRunning() {
        final Counter primary = new Counter();
        final Counter toolbar = new Counter();
        final Counter media = new Counter();
        mList.setOnScrollListener(primary);
        add(mList, toolbar);
        add(mList, media);
        add(mList, media);
        assertThat(mList.scrollByPixels(26)).isEqualTo(26);
        assertThat(primary.mTotal).isEqualTo(-26);
        assertThat(toolbar.mTotal).isEqualTo(-26);
        assertThat(media.mTotal).isEqualTo(-26);
        remove(mList, toolbar);
        mList.setOnScrollListener(null);
        assertThat(mList.scrollByPixels(13)).isEqualTo(13);
        assertThat(primary.mTotal).isEqualTo(-26);
        assertThat(toolbar.mTotal).isEqualTo(-26);
        assertThat(media.mTotal).isEqualTo(-39);
    }

    @Test
    public void listenersMayRemoveAndAddDuringMovementWithoutSkippingAnExistingObserver() {
        final Counter following = new Counter();
        final Counter later = new Counter();
        final Replacing first = new Replacing(later);
        add(mList, first);
        add(mList, following);
        mList.scrollByPixels(14);
        assertThat(first.mTotal).isEqualTo(-14);
        assertThat(following.mTotal).isEqualTo(-14);
        assertThat(later.mTotal).isZero();
        mList.scrollByPixels(18);
        assertThat(first.mTotal).isEqualTo(-14);
        assertThat(following.mTotal).isEqualTo(-32);
        assertThat(later.mTotal).isEqualTo(-18);
    }

    @Test
    public void widthOnlyResizeAndPixelNudgesDeliverIndependentImmutableSnapshots() {
        final Viewports toolbar = new Viewports();
        final Viewports media = new Viewports();
        mList.addOnViewportChangedListener(toolbar);
        mList.addOnViewportChangedListener(media);
        mList.addOnViewportChangedListener(media);
        shadowOf(Looper.getMainLooper()).idle();
        final ViewportState original = toolbar.latest();
        assertThat(original.getWidthPixels()).isEqualTo(300);
        assertThat(original.getFirstVisiblePosition()).isZero();
        assertThat(original.getScrollOffsetPixels()).isZero();
        assertThat(media.latest()).isSameAs(original);
        mList.setLayoutParams(new FrameLayout.LayoutParams(241, 300));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(toolbar.latest().getWidthPixels()).isEqualTo(241);
        assertThat(media.latest()).isSameAs(toolbar.latest());
        assertThat(original.getWidthPixels()).isEqualTo(300);
        final int calls = toolbar.mValues.size();
        mList.removeOnViewportChangedListener(toolbar);
        mList.scrollByPixels(27);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(toolbar.mValues).hasSize(calls);
        assertThat(media.latest().getScrollOffsetPixels()).isEqualTo(27);
        assertThat(media.latest().getFirstVisibleEdgePixels()).isEqualTo(-27);
        assertThat(media.mValues).hasSize(calls + 1);
    }

    @Test
    public void observersSeeTheAcceptedSeekBeforeItsFirstMovingFrame() {
        final Viewports reader = new Viewports();
        mList.addOnViewportChangedListener(reader);
        shadowOf(Looper.getMainLooper()).idle();
        final ViewportState initial = reader.latest();
        assertThat(initial.getScrollState()).isEqualTo(ScrollState.idle);
        final boolean paused = ShadowChoreographer.isPaused();
        try {
            ShadowChoreographer.setPaused(true);
            assertThat(mList.smoothScrollToItemId(40, new SnapAlignment(0, 0))).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            final ViewportState accepted = reader.latest();
            assertThat(accepted.getScrollState()).isEqualTo(ScrollState.settling);
            assertThat(accepted.getScrollOffsetPixels()).isEqualTo(initial.getScrollOffsetPixels());
            mList.stopScroll();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(reader.latest().getScrollState()).isEqualTo(ScrollState.idle);

            final List<String> outcomes = new ArrayList<>();
            final ScrollCompletion receipt = new ScrollCompletionTest.Receipt(outcomes, "position");
            assertThat(mList.smoothScrollToPosition(40, receipt)).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(reader.latest().getScrollState()).isEqualTo(ScrollState.settling);
            assertThat(reader.latest().getScrollOffsetPixels())
                    .isEqualTo(initial.getScrollOffsetPixels());
            assertThat(outcomes).isEmpty();
            mList.stopScroll();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(reader.latest().getScrollState()).isEqualTo(ScrollState.idle);
            assertThat(outcomes).containsExactly("position INTERRUPTED");
        } finally {
            ShadowChoreographer.setPaused(paused);
        }
    }

    @Test
    public void rereadingACommittedViewportReusesItsValueAndDetachmentPublishesEmpty() {
        final Viewports sink = new Viewports();
        mList.addOnViewportChangedListener(sink);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mList.getViewportState()).isSameAs(sink.latest());
        mList.scrollByPixels(0);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(sink.mValues).hasSize(1);
        ((ViewGroup) mList.getParent()).removeView(mList);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(sink.latest()).isEqualTo(ViewportState.EMPTY);
    }

    @Test
    public void aReentrantNudgeReachesTheSecondListenerInTheOrderTheViewportMoved() {
        final Nudge first = new Nudge();
        final Recorder second = new Recorder();
        mList.addOnScrollListener(first);
        mList.addOnScrollListener(second);
        mList.scrollByPixels(5);
        assertThat(second.mDeltas).containsExactly(-5, -9);
        assertThat(mList.getScrollOffsetPixels()).isEqualTo(14);
    }

    @Test
    public void settingAndAddingOneInstanceDeliversOnceUntilBothRegistrationsEnd() {
        final Recorder reader = new Recorder();
        mList.addOnScrollListener(reader);
        mList.setOnScrollListener(reader);
        mList.scrollByPixels(10);
        mList.removeOnScrollListener(reader);
        mList.scrollByPixels(11);
        mList.addOnScrollListener(reader);
        mList.setOnScrollListener(null);
        mList.scrollByPixels(12);
        mList.removeOnScrollListener(reader);
        mList.scrollByPixels(13);
        assertThat(reader.mDeltas).containsExactly(-10, -11, -12);
    }

    private static final class Recorder extends Counter {
        private final List<Integer> mDeltas = new ArrayList<>();

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {
            mDeltas.add(delta);
        }
    }

    private static final class Nudge extends Counter {
        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {
            view.removeOnScrollListener(this);
            view.scrollByPixels(9);
        }
    }

    private static final class Viewports implements OnViewportChangedListener {
        private final List<ViewportState> mValues = new ArrayList<>();

        @Override
        public void onViewportChanged(final View host, final ViewportState value) {
            mValues.add(value);
        }

        ViewportState latest() {
            return mValues.get(mValues.size() - 1);
        }
    }

    private static void add(final AbstractAdapterView<?, ?> view, final OnScrollListener listener) {
        view.addOnScrollListener(listener);
    }

    private static void remove(
            final AbstractAdapterView<?, ?> view, final OnScrollListener listener) {
        view.removeOnScrollListener(listener);
    }

    private static class Counter implements OnScrollListener {
        int mTotal;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {
            mTotal += delta;
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private static final class Replacing extends Counter {
        private final Counter mLater;

        Replacing(final Counter later) {
            mLater = later;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {
            super.onScrolled(view, delta);
            remove(view, this);
            add(view, mLater);
        }
    }

    private static final class Rows extends BaseAdapter {
        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return 60;
        }

        @Override
        public Integer getItem(final int p) {
            return p;
        }

        @Override
        public long getItemId(final int p) {
            return p;
        }

        @Override
        public View getView(final int p, final View convert, final ViewGroup host) {
            if (convert != null) return convert;
            final View row = new View(host.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return row;
        }
    }
}
