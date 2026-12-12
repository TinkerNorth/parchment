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

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class MediaForecastTest {
    private SettleListView mList;
    private final Rows mRows = new Rows();
    private final Events mEvents = new Events();

    @Before
    public void mount() {
        mount(R.layout.settle_list_start);
    }

    private void mount(final int resource) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList = (SettleListView) activity.getLayoutInflater().inflate(resource, root, false);
        mRows.mList = mList;
        mList.setAdapter(mRows);
        root.addView(mList, new FrameLayout.LayoutParams(120, 120));
        idle();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void stableIdsAndKnownDimensionsAreReportedWithoutBindingAndCloseCancelsEachRequest() {
        final int binds = mRows.mBinds;
        final MediaForecastSubscription watch = mList.observeUpcomingMedia(mEvents);
        idle();
        assertThat(mRows.mBinds).isEqualTo(binds);
        assertThat(mEvents.mLive).hasSize(2);
        final MediaTarget first = mEvents.mLive.get(0);
        assertThat(first.getItemId()).isEqualTo(Long.MIN_VALUE + first.getPosition());
        assertThat(first.getWidthPixels()).isEqualTo(MediaTarget.UNKNOWN_SIZE);
        assertThat(first.getHeightPixels()).isEqualTo(100);
        mList.scrollByPixels(240);
        idle();
        assertThat(mEvents.mCancelled).contains(first);
        final MediaTarget forward = mEvents.mLive.get(0);
        mList.scrollByPixels(-1);
        idle();
        assertThat(mEvents.mCancelled).contains(forward);
        assertThat(mEvents.mLive.get(0).getPosition()).isLessThan(mList.getFirstVisiblePosition());
        watch.close();
        assertThat(mEvents.mLive).isEmpty();
    }

    @Test
    public void aReversedListForecastsTheRowsEnteringFromEachPhysicalEdge() {
        mList.setReverseLayout(true);
        verifyForecastDirections(-1);
    }

    @Test
    public void aLogicalRtlListForecastsTheRowsEnteringFromEachPhysicalEdge() {
        mount(R.layout.settle_list_start_within_content_horizontal);
        mList.getContext().getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        mList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mList.setUseLogicalDirection(true);
        verifyForecastDirections(-1);
        mList.setReverseLayout(true);
        verifyForecastDirections(1);
    }

    private void verifyForecastDirections(final int forward) {
        mList.scrollToPositionWithOffset(14, 0);
        idle();
        final Events events = new Events();
        final MediaForecastSubscription observation = mList.observeUpcomingMedia(events);
        try {
            idle();
            assertForecastBeyondRows(events, true);
            assertThat(mList.scrollByPixels(100 * forward)).isEqualTo(100 * forward);
            idle();
            assertForecastBeyondRows(events, true);
            assertThat(mList.scrollByPixels(-forward)).isEqualTo(-forward);
            idle();
            assertForecastBeyondRows(events, false);
        } finally {
            observation.close();
        }
    }

    private void assertForecastBeyondRows(final Events events, final boolean forward) {
        assertThat(events.mLive).hasSize(2);
        for (final MediaTarget target : events.mLive) {
            assertThat(target.getItemId()).isEqualTo(mRows.getItemId(target.getPosition()));
            for (int i = 0; i < mList.getChildCount(); i++) {
                final int row = mList.getPositionForView(mList.getChildAt(i));
                if (forward) assertThat(target.getPosition()).isGreaterThan(row);
                else assertThat(target.getPosition()).isLessThan(row);
            }
        }
    }

    @Test
    public void anIntrinsicDimensionStaysUnknownAndAnUnstableReplacementCancelsExistingIds() {
        mRows.mExtent = 0;
        mList.observeUpcomingMedia(mEvents);
        idle();
        assertThat(mEvents.mLive.get(0).getHeightPixels()).isEqualTo(MediaTarget.UNKNOWN_SIZE);
        final Rows replacement = new Rows();
        replacement.mStable = false;
        mList.setAdapter(replacement);
        idle();
        assertThat(mEvents.mLive).isEmpty();
        assertThat(mEvents.mCancelled).hasSize(2);
    }

    @Test
    public void replacingAnAdapterDuringItsIdReadPublishesNoStaleRequests() {
        mRows.mReplace = true;
        mList.observeUpcomingMedia(mEvents);
        idle();
        assertThat(mList.getAdapter()).isNull();
        assertThat(mEvents.mLive).isEmpty();
        assertThat(mEvents.mCancelled).isEmpty();
    }

    @Test
    public void replacingAllStableIdsAtTheSameCountCancelsTheOldPredictionsAtRest() {
        mList.observeUpcomingMedia(mEvents);
        idle();
        final MediaTarget old = mEvents.mLive.get(0);
        mRows.mBase = 1000;
        mRows.notifyDataSetChanged();
        idle();
        assertThat(mEvents.mCancelled).contains(old);
        assertThat(mEvents.mLive).hasSize(2);
        assertThat(mEvents.mLive.get(0).getItemId())
                .isEqualTo(1000 + mEvents.mLive.get(0).getPosition());
    }

    @Test
    public void closingFromTheFirstRequestCancelsThatExactTargetAndStopsDelivery() {
        final CloseFirst listener = new CloseFirst();
        listener.mWatch = mList.observeUpcomingMedia(listener);
        idle();
        assertThat(listener.mCancelled).isSameAs(listener.mFirst);
        assertThat(listener.mRequests).isEqualTo(1);
    }

    @Test
    public void replacingTheAdapterFromARequestDoesNotIssueTheOldSecondTarget() {
        final ReplaceAdapter listener = new ReplaceAdapter(mList, true);
        mList.observeUpcomingMedia(listener);
        idle();
        assertThat(listener.mRequests).hasSize(1);
        assertThat(listener.mEvents.mLive).isEmpty();
        assertThat(listener.mEvents.mCancelled).containsExactlyElementsOf(listener.mRequests);
    }

    @Test
    public void replacingTheAdapterFromACancellationDoesNotIssueTheOldNextTargets() {
        final ReplaceAdapter listener = new ReplaceAdapter(mList, false);
        mList.observeUpcomingMedia(listener);
        idle();
        assertThat(listener.mRequests).hasSize(2);
        mList.scrollByPixels(240);
        idle();
        assertThat(listener.mRequests).hasSize(2);
        assertThat(listener.mEvents.mLive).isEmpty();
        assertThat(listener.mEvents.mCancelled)
                .containsExactlyInAnyOrderElementsOf(listener.mRequests);
    }

    @Test
    public void aScrollImmediatelyAfterRegistrationSelectsTheIncomingRows() {
        mList.scrollToPositionWithOffset(14, 0);
        idle();
        mList.observeUpcomingMedia(mEvents);
        assertThat(mList.scrollByPixels(-1)).isEqualTo(-1);
        idle();
        assertForecastBeyondRows(mEvents, false);
    }

    @Test
    public void observingFromADetachCancellationWaitsForTheNextAttachment() {
        final SubscribeOnCancel listener = new SubscribeOnCancel(mList);
        final MediaForecastSubscription first = mList.observeUpcomingMedia(listener);
        idle();
        final FrameLayout root = (FrameLayout) mList.getParent();
        root.removeView(mList);
        idle();
        assertThat(listener.mNext).isNotNull();
        assertThat(listener.mEvents.mLive).isEmpty();
        assertThat(listener.mEvents.mCancelled).isEmpty();
        root.addView(mList);
        idle();
        assertThat(listener.mEvents.mLive).hasSize(2);
        final List<MediaTarget> targets = new ArrayList<>(listener.mEvents.mLive);
        root.removeView(mList);
        idle();
        assertThat(listener.mEvents.mLive).isEmpty();
        assertThat(listener.mEvents.mCancelled).containsExactlyInAnyOrderElementsOf(targets);
        listener.mNext.close();
        first.close();
    }

    private static final class SubscribeOnCancel implements OnUpcomingMediaListener {
        private final SettleListView mList;
        private final Events mEvents = new Events();
        private MediaForecastSubscription mNext;

        SubscribeOnCancel(final SettleListView list) {
            mList = list;
        }

        @Override
        public void onMediaRequested(final MediaTarget target) {}

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            if (mNext == null) mNext = mList.observeUpcomingMedia(mEvents);
        }
    }

    private static final class ReplaceAdapter implements OnUpcomingMediaListener {
        private final SettleListView mList;
        private final boolean mOnRequest;
        private final Events mEvents = new Events();
        private final List<MediaTarget> mRequests = new ArrayList<>();

        ReplaceAdapter(final SettleListView list, final boolean onRequest) {
            mList = list;
            mOnRequest = onRequest;
        }

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mEvents.onMediaRequested(target);
            mRequests.add(target);
            if (mOnRequest && mRequests.size() == 1) mList.setAdapter(null);
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            mEvents.onMediaCancelled(target);
            if (!mOnRequest && mEvents.mCancelled.size() == 1) mList.setAdapter(null);
        }
    }

    private static final class CloseFirst implements OnUpcomingMediaListener {
        private MediaForecastSubscription mWatch;
        private MediaTarget mFirst;
        private MediaTarget mCancelled;
        private int mRequests;

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mRequests++;
            mFirst = target;
            mWatch.close();
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            mCancelled = target;
        }
    }

    private static final class Events implements OnUpcomingMediaListener {
        private final List<MediaTarget> mLive = new ArrayList<>();
        private final List<MediaTarget> mCancelled = new ArrayList<>();

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mLive.add(target);
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            assertThat(mLive.remove(target)).isTrue();
            mCancelled.add(target);
        }
    }

    private static final class Rows extends BaseAdapter
            implements mobi.parchment.widget.adapterview.listview.ItemExtentProvider {
        private SettleListView mList;
        private boolean mReplace;
        private boolean mStable = true;
        private int mBinds;
        private int mExtent = 100;
        private long mBase = Long.MIN_VALUE;

        @Override
        public int getCount() {
            return 40;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            if (mReplace) {
                mReplace = false;
                mList.setAdapter(null);
            }
            return mBase + position;
        }

        @Override
        public int getItemExtent(final int position, final ViewGroup host, final boolean vertical) {
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mBinds++;
            if (convert != null) return convert;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return row;
        }
    }
}
