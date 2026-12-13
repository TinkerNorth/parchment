// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AsyncListAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenuItem;
import org.robolectric.shadows.ShadowPausedLooper;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w320dp-h640dp-mdpi")
public final class DispatchesTest {
    private ActivityController<DispatchesActivity> mScreen;
    private ListView<?> mList;

    @Before
    public void openFeed() {
        mScreen = Robolectric.buildActivity(DispatchesActivity.class).setup();
        awaitReports(21, 40);
    }

    @After
    public void closeFeed() {
        mScreen.close();
    }

    @Test
    public void newReportsFollowTheReaderAtTheEndAndJustInsideTheThreshold() {
        assertThat(mList.getAdapter()).isInstanceOf(AsyncListAdapter.class);
        assertAtEnd("040 · Needle Sound");
        receive();
        awaitReports(21, 41);
        assertAtEnd("041 · Signal Point");
        assertThat(mList.scrollByPixels(-24)).isEqualTo(-24);
        receive();
        awaitReports(21, 42);
        assertAtEnd("042 · Fog Arch");
    }

    @Test
    public void outsideTheThresholdTheReaderStaysPutUntilTheyChooseLatest() {
        assertThat(mList.scrollByPixels(-25)).isEqualTo(-25);
        final String before = firstVisibleTitle();
        final int edge = firstVisibleEdge();
        receive();
        awaitReports(21, 41);
        assertThat(firstVisibleTitle()).isEqualTo(before);
        assertThat(firstVisibleEdge()).isEqualTo(edge);
        assertThat(mList.getLastVisiblePosition()).isLessThan(20);
        mScreen.get().findViewById(R.id.dispatches_latest).performClick();
        settle();
        assertAtEnd("041 · Signal Point");
        receive();
        awaitReports(21, 42);
        assertAtEnd("042 · Fog Arch");
    }

    @Test
    public void insertingEarlierReportsPreservesTheReadingLineIncludingAcrossRotation() {
        mList.scrollToPosition(0);
        settle();
        assertThat(mList.scrollByPixels(21)).isEqualTo(21);
        final String before = firstVisibleTitle();
        final int edge = firstVisibleEdge();
        assertThat(before).isEqualTo("021 · Signal Point");
        older().performClick();
        awaitReports(11, 40);
        assertThat(firstVisibleTitle()).isEqualTo(before);
        assertThat(firstVisibleEdge()).isEqualTo(edge);
        assertThat(older().isEnabled()).isTrue();
        older().performClick();
        awaitReports(1, 40);
        assertThat(older().isEnabled()).isFalse();
        receive();
        awaitReports(1, 41);
        mScreen.recreate();
        awaitReports(1, 41);
        assertThat(older().isEnabled()).isFalse();
        assertThat(firstVisibleTitle()).isEqualTo(before);
        assertThat(firstVisibleEdge()).isEqualTo(edge);
        mList.scrollToPosition(0);
        settle();
        assertThat(firstVisibleTitle()).isEqualTo("001 · Signal Point");
    }

    @Test
    public void repeatedTapsAndRotationDuringComparisonRetainEveryRequestedReport() {
        receive();
        older().performClick();
        receive();
        assertThat(mScreen.get().findViewById(R.id.dispatches_latest).isEnabled()).isFalse();
        mScreen.recreate();
        awaitReports(11, 42);
        mScreen.get().findViewById(R.id.dispatches_latest).performClick();
        settle();
        assertAtEnd("042 · Fog Arch");
    }

    @Test
    public void aQueuedOlderClickAtTheFirstReportLeavesLatestAvailable() {
        older().performClick();
        older().performClick();
        awaitReports(1, 40);
        assertThat(older().isEnabled()).isFalse();
        older().performClick();
        assertThat(mScreen.get().findViewById(R.id.dispatches_latest).isEnabled()).isTrue();
    }

    @Test
    @Config(qualifiers = "w560dp-h320dp-land-mdpi")
    public void aCompactLandscapeViewportStillFitsAReportAndAllActions() {
        assertAtEnd("040 · Needle Sound");
        final View row = mList.getChildAt(mList.getChildCount() - 1);
        assertThat(row.getTop()).isNotNegative();
        assertThat(older().getHeight()).isGreaterThanOrEqualTo(48);
        assertThat(mScreen.get().findViewById(R.id.dispatches_receive).getHeight())
                .isGreaterThanOrEqualTo(48);
        assertThat(mScreen.get().findViewById(R.id.dispatches_latest).getHeight())
                .isGreaterThanOrEqualTo(48);
    }

    @Test
    public void onlyUpReturnsToTheCatalog() {
        final DispatchesActivity screen = mScreen.get();
        assertThat(screen.onOptionsItemSelected(new RoboMenuItem(android.R.id.copy))).isFalse();
        assertThat(screen.isFinishing()).isFalse();
        assertThat(screen.onOptionsItemSelected(new RoboMenuItem(android.R.id.home))).isTrue();
        assertThat(screen.isFinishing()).isTrue();
    }

    private void receive() {
        mScreen.get().findViewById(R.id.dispatches_receive).performClick();
    }

    private View older() {
        return mScreen.get().findViewById(R.id.dispatches_older);
    }

    private void awaitReports(final int first, final int last) {
        mList = mScreen.get().findViewById(R.id.parchment_view);
        final int count = last - first + 1;
        final ShadowPausedLooper main = (ShadowPausedLooper) shadowOf(Looper.getMainLooper());
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        main.idle();
        while (mList.getCount() != count && System.nanoTime() < deadline) {
            main.poll(20);
            main.idle();
        }
        settle();
        assertThat(mList.getCount()).isEqualTo(count);
        assertThat(mList.getItemIdAtPosition(0)).isEqualTo(first);
        assertThat(mList.getItemIdAtPosition(count - 1)).isEqualTo(last);
        final TextView status = mScreen.get().findViewById(R.id.dispatches_status);
        assertThat(status.getText().toString()).isEqualTo("Reports " + first + "–" + last);
        assertThat(mScreen.get().findViewById(R.id.dispatches_latest).isEnabled()).isTrue();
    }

    private static void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    }

    private void assertAtEnd(final String expected) {
        final View last = mList.getChildAt(mList.getChildCount() - 1);
        assertThat(title(last)).isEqualTo(expected);
        assertThat(last.getBottom()).isEqualTo(mList.getHeight());
    }

    private int firstVisibleEdge() {
        return mList.getViewportState().getFirstVisibleEdgePixels();
    }

    private String firstVisibleTitle() {
        return title(mList.getChildAt(0));
    }

    private static String title(final View row) {
        return row.<TextView>findViewById(R.id.dispatches_station).getText().toString();
    }
}
