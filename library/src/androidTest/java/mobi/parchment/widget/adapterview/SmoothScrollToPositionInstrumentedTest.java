// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.harness.AttachScrollListener;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.harness.RecordingScrollListener;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Proves on a real framework that smoothScrollToPosition seeks a cell that is not drawn and lands
 * it on its snap point, reading the rest position off the children the way
 * SnapSettleInstrumentedTest does.
 */
@RunWith(AndroidJUnit4.class)
public final class SmoothScrollToPositionInstrumentedTest {

    private static final int VIEWPORT_WIDTH = 900;
    private static final int VIEWPORT_HEIGHT = 600;
    private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int HALVES = 2;

    private static final int LIST_ITEM_COUNT = 10;
    private static final int LIST_CELL_HEIGHT = 200;
    private static final int AN_OFF_SCREEN_CELL = 7;

    private static final int PATTERN_ITEM_COUNT = 30;
    private static final int ITEMS_PER_GROUP = 3;
    private static final int LAST_ITEM_OFFSET = ITEMS_PER_GROUP - 1;
    private static final int A_LATER_GROUP = 5;
    private static final int FIRST_ITEM_OF_THE_LATER_GROUP = A_LATER_GROUP * ITEMS_PER_GROUP;

    private static final List<ScrollState> SETTLE_REST =
            Arrays.asList(ScrollState.settling, ScrollState.idle);

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivityRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void listCenterSnap_smoothScrollToAnOffScreenCell_restsWithItCentred() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                attachList(R.layout.instrumented_settle_list_center);
        final LaidOutChildren before = harness.children();
        assertTrue(
                "the target is already drawn: " + before, isNotDrawn(before, AN_OFF_SCREEN_CELL));

        harness.smoothScrollToPosition(AN_OFF_SCREEN_CELL);
        final LaidOutChildren after = harness.settle();

        final int targetIndex = after.indexOfAdapterPosition(AN_OFF_SCREEN_CELL);
        final int expectedTop = centredTop(after.viewHeight(), LIST_CELL_HEIGHT);
        assertEquals("the target is not centred: " + after, expectedTop, after.top(targetIndex));
    }

    @Test
    public void listCenterSnap_smoothScrollToAnOffScreenCell_reportsSettlingThenIdle() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                attachList(R.layout.instrumented_settle_list_center);
        final RecordingScrollListener listener = new RecordingScrollListener();
        harness.apply(new AttachScrollListener<ListView<BaseAdapter>>(listener));

        harness.smoothScrollToPosition(AN_OFF_SCREEN_CELL);
        harness.settle();

        assertEquals(listener.toString(), SETTLE_REST, listener.states());
    }

    @Test
    public void gridPatternCenterSnap_smoothScrollToALaterGroup_restsWithItCentred() {
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> harness = attachPattern();

        harness.smoothScrollToPosition(FIRST_ITEM_OF_THE_LATER_GROUP);
        final LaidOutChildren after = harness.settle();

        final int firstItemIndex = after.indexOfAdapterPosition(FIRST_ITEM_OF_THE_LATER_GROUP);
        final int groupTop = after.top(firstItemIndex);
        final int groupBottom = lastItemBottom(after, firstItemIndex);
        final int groupHeight = groupBottom - groupTop;
        final int expectedTop = centredTop(after.viewHeight(), groupHeight);
        assertEquals("the group is not centred: " + after, expectedTop, groupTop);
    }

    @Test
    public void onScreen_smoothScrollToACellPastTheEnd_restsWithItsEndAtTheViewEnd() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                attachList(R.layout.instrumented_snap_on_screen);

        harness.smoothScrollToPosition(AN_OFF_SCREEN_CELL);
        final LaidOutChildren after = harness.settle();

        final int targetIndex = after.indexOfAdapterPosition(AN_OFF_SCREEN_CELL);
        assertEquals(
                "the target does not end at the view's end: " + after,
                after.viewHeight(),
                after.bottom(targetIndex));
    }

    @Test
    public void stableIdSeekFollowsAnEditedAdapterAndRestoresTheConfiguredLineForTheNextSeek() {
        final Context context = ApplicationProvider.getApplicationContext();
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        R.layout.instrumented_settle_list_center,
                        400,
                        300);
        final IndexedCards cards = new IndexedCards(context);
        harness.setAdapter(cards);
        harness.apply(new SeekAndInsert(cards));
        assertEquals(80, harness.settle().topOfAdapterPosition(44));
        assertEquals(2, cards.mTargetLookups);
        harness.smoothScrollToPosition(15);
        assertEquals(100, harness.settle().topOfAdapterPosition(15));
    }

    @Test
    public void stoppingAnIdentitySeekDuringMotionDiscardsItsTargetBeforeAReorder() {
        final Context context = ApplicationProvider.getApplicationContext();
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        R.layout.instrumented_settle_list_center,
                        400,
                        300);
        final IndexedCards cards = new IndexedCards(context);
        harness.setAdapter(cards);
        final StopIdentitySeek stop = new StopIdentitySeek();
        harness.apply(stop);
        final LaidOutChildren stopped = harness.settle();
        assertTrue(stop.mMoved);
        assertEquals(1, cards.mTargetLookups);
        assertTrue(isNotDrawn(stopped, 33));
        harness.apply(new MoveTargetAfterStop(cards));
        final LaidOutChildren after = harness.settle();
        assertEquals(1, cards.mTargetLookups);
        assertTrue(isNotDrawn(after, 44));
        harness.smoothScrollToPosition(15);
        assertEquals(100, harness.settle().topOfAdapterPosition(15));
    }

    private static final class StopIdentitySeek
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>>, OnScrollListener {
        private boolean mMoved;

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.setOnScrollListener(this);
            assertTrue(view.smoothScrollToItemId(333, new SnapAlignment(.25, 0, 5)));
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int distance) {
            if (distance == 0) return;
            mMoved = true;
            view.setOnScrollListener(null);
            assertEquals(33, view.getScrollItemState().getTargetPosition());
            view.stopScroll();
            assertEquals(ScrollState.idle, view.getScrollItemState().getScrollState());
            final ScrollItemState stopped = view.getScrollItemState();
            assertEquals(stopped.getCurrentPosition(), stopped.getTargetPosition());
            assertEquals(stopped.getCurrentPosition(), stopped.getSettledPosition());
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private static final class MoveTargetAfterStop
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final IndexedCards mCards;

        MoveTargetAfterStop(final IndexedCards cards) {
            mCards = cards;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            mCards.mFirstId -= 11;
            mCards.notifyDataSetChanged();
        }
    }

    private static final class SeekAndInsert
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final IndexedCards mCards;

        SeekAndInsert(final IndexedCards cards) {
            mCards = cards;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            assertTrue(view.smoothScrollToItemId(333, new SnapAlignment(.25, 0, 5)));
            mCards.mFirstId -= 11;
            mCards.notifyDataSetChanged();
        }
    }

    private static final class IndexedCards extends BaseAdapter implements StableIdLookup {
        private final FixedSizeAdapter mRows;
        private int mFirstId = 300;
        private int mTargetLookups;

        IndexedCards(final Context context) {
            mRows = new FixedSizeAdapter(context, 100, MATCH_PARENT, 100);
        }

        @Override
        public int getCount() {
            return mRows.getCount();
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return (long) mFirstId + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int positionForStableId(final long id) {
            if (id == 333) mTargetLookups++;
            final long position = id - mFirstId;
            return position >= 0 && position < getCount() ? (int) position : -1;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return mRows.getView(position, recycled, parent);
        }
    }

    private static boolean isNotDrawn(final LaidOutChildren children, final int adapterPosition) {
        final int index = children.indexOfAdapterPosition(adapterPosition);
        return index < 0;
    }

    private static int centredTop(final int viewportHeight, final int cellHeight) {
        final int freeSpace = viewportHeight - cellHeight;
        return freeSpace / HALVES;
    }

    private static int lastItemBottom(final LaidOutChildren children, final int firstItemIndex) {
        final int adapterPosition = children.adapterPosition(firstItemIndex);
        final int lastItemIndex =
                children.indexOfAdapterPosition(adapterPosition + LAST_ITEM_OFFSET);
        return children.bottom(lastItemIndex);
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> attachList(final int layout) {
        final Context context = ApplicationProvider.getApplicationContext();
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(), layout, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final FixedSizeAdapter adapter =
                new FixedSizeAdapter(context, LIST_ITEM_COUNT, MATCH_PARENT, LIST_CELL_HEIGHT);
        harness.setAdapter(adapter);
        return harness;
    }

    private ParchmentViewHarness<GridPatternView<BaseAdapter>> attachPattern() {
        final Context context = ApplicationProvider.getApplicationContext();
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        R.layout.instrumented_settle_pattern_center,
                        VIEWPORT_WIDTH,
                        VIEWPORT_HEIGHT);
        harness.apply(new AddATwoRowGroup());
        final FixedSizeAdapter adapter =
                new FixedSizeAdapter(context, PATTERN_ITEM_COUNT, MATCH_PARENT, MATCH_PARENT);
        harness.setAdapter(adapter);
        return harness;
    }

    /** A group two rows tall: one item across the top row and two unit squares below it. */
    private static final class AddATwoRowGroup
            implements ParchmentViewHarness.ViewSetup<GridPatternView<BaseAdapter>> {

        private static final int TOP_ROW = 0;
        private static final int BOTTOM_ROW = 1;
        private static final int LEFT_COLUMN = 0;
        private static final int RIGHT_COLUMN = 1;
        private static final int ONE_UNIT = 1;
        private static final int TWO_UNITS = 2;

        @Override
        public void setUp(final GridPatternView<BaseAdapter> view) {
            final List<GridPatternItemDefinition> definitions = new ArrayList<>();
            definitions.add(
                    new GridPatternItemDefinition(TOP_ROW, LEFT_COLUMN, ONE_UNIT, TWO_UNITS));
            definitions.add(
                    new GridPatternItemDefinition(BOTTOM_ROW, LEFT_COLUMN, ONE_UNIT, ONE_UNIT));
            definitions.add(
                    new GridPatternItemDefinition(BOTTOM_ROW, RIGHT_COLUMN, ONE_UNIT, ONE_UNIT));
            view.addGridPatternGroupDefinition(definitions);
        }
    }
}
