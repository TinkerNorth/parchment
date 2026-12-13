// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.widget.CheckedTextView;
import android.widget.TextView;
import java.time.Duration;
import java.util.Locale;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.StableIdLookup;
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

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w320dp-h640dp-mdpi")
public final class SurveyIndexTest {
    private ActivityController<SurveyIndexActivity> mScreen;
    private ListView<SectionAdapter> mList;

    @Before
    public void open() {
        mScreen = Robolectric.buildActivity(SurveyIndexActivity.class).setup();
        settle();
        assertThat(mList.getCount()).isEqualTo(100_000);
    }

    @After
    public void close() {
        mScreen.close();
    }

    @Test
    public void theTwoStationsShareRowTypesButOwnDistinctStableIdsAndExactExtents() {
        final SectionAdapter readings = mList.getAdapter();
        assertThat(readings.getSectionCount()).isEqualTo(2);
        assertThat(readings.getViewTypeCount()).isOne();
        assertThat(readings.hasStableIds()).isTrue();
        assertThat(readings.getItemId(0)).isNotEqualTo(readings.getItemId(50_000));
        assertThat(readings.getSectionAdapter(0).getItemId(0))
                .isEqualTo(readings.getSectionAdapter(1).getItemId(0));
        final StableIdLookup first = (StableIdLookup) readings.getSectionAdapter(0);
        assertThat(first.positionForStableId(-1)).isEqualTo(-1);
        assertThat(first.positionForStableId(50_000)).isEqualTo(-1);
        assertThat(first.positionForStableId(49_999)).isEqualTo(49_999);
        assertThat(readings.getFixedItemExtent(mList, false)).isZero();
        assertThat(readings.getFixedItemExtent(mList, true)).isEqualTo(top().getHeight());
        assertThat(readings.getItemExtentPrefix(90_000, mList, true))
                .isEqualTo(top().getHeight() * 90_000L);
    }

    @Test
    public void aLongPixelJumpAndItsReturnLandAtTheExactRequestedRows() {
        final long pitch = mList.getChildAt(1).getTop() - top().getTop();
        assertThat(mList.scrollByPixels(17)).isEqualTo(17);
        mScreen.get().findViewById(R.id.survey_jump).performClick();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(90_000);
        settle();
        assertFirst(90_000, "Red Wharf", 40_001, pitch * 90_000L);
        mScreen.get().findViewById(R.id.survey_start).performClick();
        assertThat(mList.getFirstVisiblePosition()).isZero();
        settle();
        assertFirst(0, "Fog Arch", 1, 0L);
        mList.requestLayout();
        tap(R.id.survey_jump);
        assertFirst(90_000, "Red Wharf", 40_001, pitch * 90_000L);
    }

    @Test
    public void tappingARowChangesOnlyItsMarkAndKeepsItWithItsStation() {
        final CheckedTextView row = top();
        final CharSequence label = row.getText();
        assertThat(row.isChecked()).isFalse();
        markTop();
        assertThat(top()).isSameAs(row);
        assertThat(top().getText()).isSameAs(label);
        assertThat(top().isChecked()).isTrue();
        final long id = mList.getItemIdAtPosition(0);
        tap(R.id.survey_swap);
        assertThat(mList.getItemIdAtPosition(50_000)).isEqualTo(id);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(50_000);
        assertThat(top().isChecked()).isTrue();
        tap(R.id.survey_start);
        assertFirst(0, "Red Wharf", 1, 0L);
        assertThat(top().isChecked()).isFalse();
        tap(R.id.survey_swap);
        tap(R.id.survey_start);
        assertThat(top().isChecked()).isTrue();
        markTop();
        assertThat(top().isChecked()).isFalse();
    }

    @Test
    public void movingTheEarlierStationPreservesTheReadingLineEvenAfterRecreation() {
        tap(R.id.survey_jump);
        markTop();
        assertThat(mList.scrollByPixels(13)).isEqualTo(13);
        final int edge = top().getTop();
        final long id = mList.getItemIdAtPosition(90_000);
        final long pitch = mList.getChildAt(1).getTop() - edge;
        tap(R.id.survey_swap);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(40_000);
        assertThat(top().getTop()).isEqualTo(edge);
        assertThat(top().isChecked()).isTrue();
        assertStatus(40_000, pitch * 40_000L + 13);
        mScreen.recreate();
        settle();
        assertThat(mList.getItemIdAtPosition(40_000)).isEqualTo(id);
        assertThat(top().isChecked()).isTrue();
        assertThat(top().getTop()).isEqualTo(edge);
        assertStatus(40_000, pitch * 40_000L + 13);
        tap(R.id.survey_jump);
        assertFirst(90_000, "Fog Arch", 40_001, pitch * 90_000L);
        assertThat(top().isChecked()).isFalse();
    }

    @Test
    @Config(qualifiers = "en-rUS-w560dp-h320dp-land-mdpi")
    public void compactLandscapeStillShowsACompleteReadingAndTheDistantJump() {
        tap(R.id.survey_jump);
        assertThat(top().getBottom()).isLessThanOrEqualTo(mList.getHeight());
        assertThat(top().getText().toString()).startsWith("Red Wharf · 40,001");
        assertThat(mScreen.get().findViewById(R.id.survey_jump).getHeight())
                .isGreaterThanOrEqualTo(48);
    }

    @Test
    public void onlyUpClosesTheIndex() {
        final SurveyIndexActivity screen = mScreen.get();
        assertThat(screen.onOptionsItemSelected(new RoboMenuItem(android.R.id.copy))).isFalse();
        assertThat(screen.isFinishing()).isFalse();
        assertThat(screen.onOptionsItemSelected(new RoboMenuItem(android.R.id.home))).isTrue();
        assertThat(screen.isFinishing()).isTrue();
    }

    private void markTop() {
        final int position = mList.getFirstVisiblePosition();
        final long id = mList.getItemIdAtPosition(position);
        assertThat(mList.performItemClick(top(), position, id)).isTrue();
        settle();
    }

    private void assertFirst(
            final int position, final String station, final int local, final long pixels) {
        assertThat(top().getTop()).isZero();
        assertThat(top().getText().toString())
                .startsWith(station + " · " + String.format(Locale.US, "%,d", local));
        assertStatus(position, pixels);
    }

    private void assertStatus(final int position, final long pixels) {
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(position);
        assertThat(mList.getScrollOffsetPixels()).isEqualTo(pixels);
        final TextView status = mScreen.get().findViewById(R.id.survey_status);
        assertThat(status.getText().toString())
                .isEqualTo(
                        mScreen.get()
                                .getString(R.string.survey_status, position + 1, 100_000, pixels));
    }

    private CheckedTextView top() {
        return (CheckedTextView) mList.getChildAt(0);
    }

    private void tap(final int control) {
        mScreen.get().findViewById(control).performClick();
        settle();
    }

    private void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        mList = mScreen.get().findViewById(R.id.parchment_view);
    }
}
