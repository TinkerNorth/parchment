// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternChapterInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void standaloneWinterKeepsItsLeadAfterAutumnGrows() {
        verify(false, true);
    }

    @Test
    public void recyclerWinterKeepsItsLeadAfterAutumnGrows() {
        verify(true, true);
    }

    @Test
    public void standaloneHorizontalChaptersRestartAtTheNextOccupiedColumn() {
        verify(false, false);
    }

    @Test
    public void recyclerHorizontalChaptersRestartAtTheNextOccupiedColumn() {
        verify(true, false);
    }

    private void verify(final boolean recycler, final boolean vertical) {
        if (recycler) {
            final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
            instrumentation.getUiAutomation();
            final AccessibilityManager accessibility =
                    (AccessibilityManager)
                            instrumentation
                                    .getTargetContext()
                                    .getSystemService(Context.ACCESSIBILITY_SERVICE);
            final long deadline = SystemClock.uptimeMillis() + 5000;
            while (!accessibility.isEnabled() && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(10);
            }
            assertTrue("Enable accessibility before RecyclerView binds", accessibility.isEnabled());
        }
        mActivity.getScenario().onActivity(new EditChapter(recycler, vertical));
    }

    private static final class EditChapter implements ActivityAction<HarnessActivity> {
        private static final int GAP = 4;
        private static final int STEP = 84;
        private final boolean mRecycler;
        private final boolean mVertical;
        private final List<Integer> mIds = new ArrayList<>(Arrays.asList(10, 11, 12, 20, 21, 22));
        private final Prints mPrints = new Prints(mIds);
        private final Photos mPhotos = new Photos(mIds);
        private ViewGroup mHost;
        private GridPatternView<Prints> mGrid;
        private PatternLayoutManager mLayout;

        EditChapter(final boolean recycler, final boolean vertical) {
            mRecycler = recycler;
            mVertical = vertical;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final List<GridPatternItemDefinition> opening =
                    Arrays.asList(shape(0, 0, 1, 2), shape(0, 2, 1, 1), shape(2, 1, 1, 1));
            final List<GridPatternItemDefinition> banners =
                    Arrays.asList(shape(0, 0, 1, 3), shape(2, 0, 1, 1));
            if (mRecycler) {
                final RecyclerView host = new RecyclerView(activity);
                mLayout =
                        new PatternLayoutManager(
                                mVertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                                GAP,
                                1f,
                                Arrays.asList(
                                        new GridPatternGroupDefinition(mVertical, opening),
                                        new GridPatternGroupDefinition(mVertical, banners)));
                host.setLayoutManager(mLayout);
                host.setItemAnimator(null);
                host.setAdapter(mPhotos);
                mHost = host;
            } else {
                final int resource =
                        mVertical
                                ? R.layout.instrumented_chapter_pattern_vertical
                                : R.layout.instrumented_chapter_pattern_horizontal;
                final View layout =
                        activity.getLayoutInflater().inflate(resource, activity.content(), false);
                mGrid = layout.findViewById(R.id.parchment_view);
                mGrid.addGridPatternGroupDefinition(opening);
                mGrid.addGridPatternGroupDefinition(banners);
                mGrid.setAdapter(mPrints);
                mHost = mGrid;
            }
            final int breadth = 3 * STEP - GAP;
            final int length = 7 * STEP - GAP;
            final int width = mVertical ? breadth : length;
            final int height = mVertical ? length : breadth;
            activity.content().addView(mHost, width, height);
            layout(width, height);
            assertPrint(3, 20, 3, 0, 1, 3);
            setStarts(3);
            layout(width, height);
            assertPrint(3, 20, 3, 0, 1, 2);
            assertPrint(5, 22, 5, 1, 1, 1);

            mIds.add(3, 13);
            setStarts(4);
            if (mRecycler) mPhotos.notifyItemInserted(3);
            else mPrints.notifyItemRangeInserted(3, 1);
            layout(width, height);
            assertEquals(7, mHost.getChildCount());
            assertPrint(3, 13, 3, 0, 1, 3);
            assertPrint(4, 20, 4, 0, 1, 2);
            assertPrint(5, 21, 4, 2, 1, 1);
            assertPrint(6, 22, 6, 1, 1, 1);
            final android.view.accessibility.AccessibilityNodeInfo.CollectionInfo collection =
                    mHost.createAccessibilityNodeInfo().getCollectionInfo();
            assertNotNull(collection);
            assertEquals(mVertical ? 7 : 3, collection.getRowCount());
            assertEquals(mVertical ? 3 : 7, collection.getColumnCount());

            mIds.remove(3);
            setStarts(3);
            if (mRecycler) mPhotos.notifyItemRemoved(3);
            else mPrints.notifyItemRangeRemoved(3, 1);
            layout(width, height);
            assertPrint(3, 20, 3, 0, 1, 2);
            setStarts();
            layout(width, height);
            assertPrint(3, 20, 3, 0, 1, 3);
        }

        private void setStarts(final int... starts) {
            if (mRecycler) mLayout.setPatternChapterStarts(starts);
            else mGrid.setPatternChapterStarts(starts);
        }

        private void layout(final int width, final int height) {
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, width, height);
        }

        private GridPatternItemDefinition shape(
                final int line, final int lane, final int length, final int breadth) {
            return mVertical
                    ? new GridPatternItemDefinition(line, lane, length, breadth)
                    : new GridPatternItemDefinition(lane, line, breadth, length);
        }

        private TextView standalonePrint(final int position) {
            for (int i = 0; i < mGrid.getChildCount(); i++) {
                final View child = mGrid.getChildAt(i);
                if (mGrid.getPositionForView(child) == position) return (TextView) child;
            }
            throw new AssertionError("Missing position " + position);
        }

        private void assertPrint(
                final int position,
                final int id,
                final int line,
                final int lane,
                final int length,
                final int breadth) {
            final TextView print;
            if (mRecycler) {
                final RecyclerView.ViewHolder holder =
                        ((RecyclerView) mHost).findViewHolderForAdapterPosition(position);
                assertNotNull("Missing position " + position, holder);
                assertEquals(id, holder.getItemId());
                print = (TextView) holder.itemView;
            } else {
                print = standalonePrint(position);
                assertEquals(id, mGrid.getItemIdAtPosition(position));
            }
            assertEquals(Integer.toString(id), print.getText().toString());
            final int row = mVertical ? line : lane;
            final int column = mVertical ? lane : line;
            final int rows = mVertical ? length : breadth;
            final int columns = mVertical ? breadth : length;
            final Rect expected =
                    new Rect(
                            column * STEP,
                            row * STEP,
                            (column + columns) * STEP - GAP,
                            (row + rows) * STEP - GAP);
            final Rect actual = new Rect();
            print.getHitRect(actual);
            assertEquals("Bounds for print " + id, expected, actual);
            final CollectionItemInfo node =
                    print.createAccessibilityNodeInfo().getCollectionItemInfo();
            assertNotNull(node);
            assertEquals(row, node.getRowIndex());
            assertEquals(column, node.getColumnIndex());
            assertEquals(rows, node.getRowSpan());
            assertEquals(columns, node.getColumnSpan());
        }
    }

    private static final class Prints extends IncrementalAdapter {
        private final List<Integer> mIds;

        Prints(final List<Integer> ids) {
            mIds = ids;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final TextView label =
                    recycled == null ? new TextView(parent.getContext()) : (TextView) recycled;
            label.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
            label.setText(getItem(position).toString());
            return label;
        }
    }

    private static final class Photo extends RecyclerView.ViewHolder {
        Photo(final TextView label) {
            super(label);
        }
    }

    private static final class Photos extends RecyclerView.Adapter<Photo> {
        private final List<Integer> mIds;

        Photos(final List<Integer> ids) {
            mIds = ids;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mIds.size();
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public Photo onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Photo(new TextView(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Photo photo, final int position) {
            ((TextView) photo.itemView).setText(mIds.get(position).toString());
        }
    }
}
