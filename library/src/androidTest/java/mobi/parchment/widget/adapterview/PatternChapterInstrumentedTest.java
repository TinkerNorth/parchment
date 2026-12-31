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
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.TextView;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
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
        enableAccessibility(recycler);
        mActivity.getScenario().onActivity(new EditChapter(recycler, vertical));
    }

    private static void enableAccessibility(final boolean recycler) {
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
    }

    @Test
    public void nativeSectionsChooseLayoutsWhileTheGridGrowsAndEmpties() {
        verifySections(false, true);
    }

    @Test
    public void recyclerSectionsChooseLayoutsWhileTheGridGrowsAndEmpties() {
        verifySections(true, true);
    }

    @Test
    public void nativeSectionsFollowTheHorizontalScrollAxis() {
        verifySections(false, false);
    }

    @Test
    public void recyclerSectionsFollowTheHorizontalScrollAxis() {
        verifySections(true, false);
    }

    @Test
    public void replacingLookupOnFirstChildUsesOnlyTheReplacementForTheRemainingSections()
            throws InterruptedException {
        verifyReplacement(false);
    }

    @Test
    public void recyclerReplacingLookupOnFirstChildUsesOnlyTheReplacementForTheRemainingSections()
            throws InterruptedException {
        verifyReplacement(true);
    }

    @Test
    public void twoRefreshesDuringLookupSettleWithoutAnotherLayoutRequest()
            throws InterruptedException {
        verifySectionEdit(false);
    }

    @Test
    public void anEmptySectionGrowsWhileThePreviousChildResolves() throws InterruptedException {
        verifySectionEdit(true);
    }

    private void verifySectionEdit(final boolean initiallyEmpty) throws InterruptedException {
        final EditDuringLookup edit = new EditDuringLookup(initiallyEmpty);
        mActivity.getScenario().onActivity(edit::mount);
        assertTrue("Initial sections laid out", edit.mReady.await(5, TimeUnit.SECONDS));
        mActivity.getScenario().onActivity(edit::start);
        assertTrue("Edited grid laid out", edit.mPair.mLaidOut.await(5, TimeUnit.SECONDS));
        mActivity.getScenario().onActivity(edit::verify);
    }

    private static final class EditDuringLookup
            implements SectionLayoutLookup<Object>, ViewTreeObserver.OnGlobalLayoutListener {
        private final EditSections mFixture = new EditSections(false, true);
        private final CountDownLatch mReady = new CountDownLatch(1);
        private final PairAfterTraversal mPair = new PairAfterTraversal();
        private final boolean mInitiallyEmpty;

        EditDuringLookup(final boolean initiallyEmpty) {
            mInitiallyEmpty = initiallyEmpty;
        }

        void mount(final HarnessActivity activity) {
            if (mInitiallyEmpty) mFixture.mGridIds.clear();
            mFixture.mount(activity);
            mPair.mHost = mFixture.mHost;
            mPair.mHost.getLayoutParams().width = 128;
            mPair.mHost.getLayoutParams().height = 540;
            mPair.mHost.getViewTreeObserver().addOnGlobalLayoutListener(this);
        }

        @Override
        public void onGlobalLayout() {
            mPair.mHost.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            mReady.countDown();
        }

        void start(final HarnessActivity activity) {
            // A pending traversal from mounting could otherwise hide a missed retry.
            if (mInitiallyEmpty) mFixture.assertHero(1, 132, 84, 1);
            else mFixture.assertHero(4, 264, 84, 3);
            ((GridPatternView<?>) mFixture.mHost).setSectionLayoutLookup(this);
        }

        @Override
        public SectionLayout layoutFor(final Object child) {
            final List<Integer> ids = mFixture.mGridIds;
            if (child == mFixture.mOpening && ids.isEmpty()) {
                ids.add(20);
                mFixture.mNativeGrid.notifyItemRangeInserted(0, 1);
            }
            if (child != mFixture.mNativeGrid) return mFixture.mNativeLayouts.layoutFor(child);
            if (!mInitiallyEmpty && ids.size() < 5) {
                ids.add(20 + ids.size());
                mFixture.mNativeGrid.notifyDataSetChanged();
                return SectionLayout.rows();
            }
            return mPair.layoutFor(child);
        }

        void verify(final HarnessActivity activity) {
            mFixture.assertTile(0, 10, 0, 0, 128, 128);
            mFixture.assertTile(1, 20, 132, 0, 62, 62);
            if (mInitiallyEmpty) {
                mFixture.assertHero(2, 198, 84, 2);
            } else {
                mFixture.assertTile(4, 23, 198, 66, 62, 62);
                mFixture.assertTile(5, 24, 264, 0, 62, 62);
                mFixture.assertHero(6, 330, 84, 4);
            }
        }
    }

    private void verifyReplacement(final boolean recycler) throws InterruptedException {
        final ReplaceLookup replacement = new ReplaceLookup(recycler);
        mActivity.getScenario().onActivity(replacement);
        final boolean laidOut = replacement.mPair.mLaidOut.await(5, TimeUnit.SECONDS);
        mActivity.getScenario().onActivity(new CheckReplacement(replacement, laidOut));
    }

    private static final class ReplaceLookup
            implements ActivityAction<HarnessActivity>, SectionLayoutLookup<Object> {
        private final EditSections mFixture;
        private final List<Object> mOldCalls = new ArrayList<>();
        private final PairAfterTraversal mPair = new PairAfterTraversal();

        ReplaceLookup(final boolean recycler) {
            mFixture = new EditSections(recycler, true);
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mFixture.mount(activity);
            mFixture.mHost.getLayoutParams().width = 128;
            mPair.mHost = mFixture.mHost;
            install(this);
        }

        private void install(final SectionLayoutLookup<Object> lookup) {
            if (mFixture.mHost instanceof RecyclerView) {
                final RecyclerView host = (RecyclerView) mFixture.mHost;
                ((PatternLayoutManager) host.getLayoutManager()).setSectionLayoutLookup(lookup);
            } else {
                ((GridPatternView<?>) mFixture.mHost).setSectionLayoutLookup(lookup);
            }
        }

        @Override
        public SectionLayout layoutFor(final Object child) {
            mOldCalls.add(child);
            if (mOldCalls.size() == 1) install(mPair);
            return SectionLayout.rows();
        }
    }

    private static final class PairAfterTraversal
            implements SectionLayoutLookup<Object>, ViewTreeObserver.OnGlobalLayoutListener {
        private final CountDownLatch mLaidOut = new CountDownLatch(1);
        private final SectionLayout mLayout = SectionLayout.grid(2);
        private ViewGroup mHost;
        private boolean mRegistered;

        @Override
        public SectionLayout layoutFor(final Object child) {
            if (!mRegistered) {
                mRegistered = true;
                mHost.getViewTreeObserver().addOnGlobalLayoutListener(this);
            }
            return mLayout;
        }

        @Override
        public void onGlobalLayout() {
            mHost.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            mLaidOut.countDown();
        }
    }

    private static final class CheckReplacement implements ActivityAction<HarnessActivity> {
        private final ReplaceLookup mReplacement;
        private final boolean mLaidOut;

        CheckReplacement(final ReplaceLookup replacement, final boolean laidOut) {
            mReplacement = replacement;
            mLaidOut = laidOut;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertEquals(Arrays.asList(mReplacement.mFixture.mOpening), mReplacement.mOldCalls);
            assertTrue("Framework laid out the replacement", mLaidOut);
            mReplacement.mFixture.assertTile(0, 10, 0, 0, 62, 62);
            mReplacement.mFixture.assertTile(2, 21, 66, 66, 62, 62);
        }
    }

    private void verifySections(final boolean recycler, final boolean vertical) {
        enableAccessibility(recycler);
        mActivity.getScenario().onActivity(new EditSections(recycler, vertical));
    }

    private static final class EditSections implements ActivityAction<HarnessActivity> {
        private static final int GAP = 4;
        private final boolean mRecycler;
        private final boolean mVertical;
        private final List<Integer> mGridIds = new ArrayList<>(Arrays.asList(20, 21, 22));
        private final Prints mNativeGrid = new Prints(mGridIds);
        private final Photos mRecyclerGrid = new Photos(mGridIds);
        private Layouts<Object> mNativeLayouts;
        private ViewGroup mHost;
        private Object mOpening;

        EditSections(final boolean recycler, final boolean vertical) {
            mRecycler = recycler;
            mVertical = vertical;
        }

        private void mount(final HarnessActivity activity) {
            final List<Integer> intro = Arrays.asList(10);
            final List<Integer> mosaic = Arrays.asList(30, 31, 32);
            if (mRecycler) {
                final RecyclerView host = new RecyclerView(activity);
                final GridPatternGroupDefinition fallback =
                        new GridPatternGroupDefinition(
                                mVertical,
                                Arrays.asList(new GridPatternItemDefinition(0, 0, 1, 1)));
                final PatternLayoutManager layout =
                        new PatternLayoutManager(
                                mVertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                                GAP,
                                1f,
                                Arrays.asList(fallback));
                host.setLayoutManager(layout);
                host.setItemAnimator(null);
                final Photos opening = new Photos(intro);
                mOpening = opening;
                final Photos highlights = new Photos(mosaic);
                final ConcatAdapter.Config config =
                        new ConcatAdapter.Config.Builder()
                                .setStableIdMode(
                                        ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS)
                                .build();
                host.setAdapter(new ConcatAdapter(config, opening, mRecyclerGrid, highlights));
                layout.setSectionLayoutLookup(new Layouts<>(mRecyclerGrid, highlights, mVertical));
                mHost = host;
            } else {
                final int resource =
                        mVertical
                                ? R.layout.instrumented_chapter_pattern_vertical
                                : R.layout.instrumented_chapter_pattern_horizontal;
                final View layout =
                        activity.getLayoutInflater().inflate(resource, activity.content(), false);
                final GridPatternView<SectionAdapter> host =
                        layout.findViewById(R.id.parchment_view);
                final SectionAdapter sections = new SectionAdapter(3, true);
                final Prints opening = new Prints(intro);
                mOpening = opening;
                final Prints highlights = new Prints(mosaic);
                sections.insertSection(0, opening);
                sections.insertSection(1, mNativeGrid);
                sections.insertSection(2, highlights);
                host.setAdapter(sections);
                mNativeLayouts = new Layouts<>(mNativeGrid, highlights, mVertical);
                host.setSectionLayoutLookup(mNativeLayouts);
                mHost = host;
            }
            activity.content().addView(mHost);
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mount(activity);
            layout(128);
            assertTile(0, 10, 0, 0, 128, 128);
            assertTile(1, 20, 132, 0, 62, 62);
            assertTile(2, 21, 132, 66, 62, 62);
            assertTile(3, 22, 198, 0, 62, 62);
            assertHero(4, 264, 84, 3);

            mGridIds.add(23);
            if (mRecycler) mRecyclerGrid.notifyItemInserted(3);
            else mNativeGrid.notifyItemRangeInserted(3, 1);
            layout(128);
            assertTile(4, 23, 198, 66, 62, 62);
            assertHero(5, 264, 84, 3);
            mGridIds.clear();
            if (mRecycler) mRecyclerGrid.notifyItemRangeRemoved(0, 4);
            else mNativeGrid.notifyItemRangeRemoved(0, 4);
            layout(128);
            assertHero(1, 132, 84, 1);

            mGridIds.addAll(Arrays.asList(20, 21));
            if (mRecycler) mRecyclerGrid.notifyItemRangeInserted(0, 2);
            else mNativeGrid.notifyItemRangeInserted(0, 2);
            layout(188);
            assertTile(1, 20, 192, 0, 92, 92);
            assertHero(3, 288, 124, 2);
        }

        private void layout(final int breadth) {
            final int width = mVertical ? breadth : 720;
            final int height = mVertical ? 720 : breadth;
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, width, height);
        }

        private void assertHero(
                final int position, final int start, final int size, final int line) {
            final View tile = assertTile(position, 30, start, 0, size, size);
            final CollectionItemInfo item =
                    tile.createAccessibilityNodeInfo().getCollectionItemInfo();
            assertNotNull(item);
            assertEquals(mVertical ? line : 0, item.getRowIndex());
            assertEquals(mVertical ? 0 : line, item.getColumnIndex());
            assertEquals(2, item.getColumnSpan());
            assertEquals(2, item.getRowSpan());
        }

        private View assertTile(
                final int position,
                final int id,
                final int start,
                final int leading,
                final int length,
                final int breadth) {
            final Rect expected =
                    mVertical
                            ? new Rect(leading, start, leading + breadth, start + length)
                            : new Rect(start, leading, start + length, leading + breadth);
            for (int i = 0; i < mHost.getChildCount(); i++) {
                final TextView child = (TextView) mHost.getChildAt(i);
                final int global =
                        mRecycler
                                ? ((RecyclerView) mHost).getChildAdapterPosition(child)
                                : ((GridPatternView<?>) mHost).getPositionForView(child);
                if (global != position) continue;
                assertEquals(Integer.toString(id), child.getText().toString());
                final Rect actual = new Rect();
                child.getHitRect(actual);
                assertEquals("Bounds for section item " + id, expected, actual);
                return child;
            }
            throw new AssertionError("Missing section item " + id + " at " + position);
        }
    }

    private static final class Layouts<A> implements SectionLayoutLookup<A> {
        private final A mGrid;
        private final A mHighlights;
        private final SectionLayout mMosaic;
        private final SectionLayout mRows = SectionLayout.rows();
        private final SectionLayout mPair = SectionLayout.grid(2);

        Layouts(final A grid, final A highlights, final boolean vertical) {
            mGrid = grid;
            mHighlights = highlights;
            final GridPatternItemDefinition large = new GridPatternItemDefinition(0, 0, 2, 2);
            final GridPatternItemDefinition next =
                    vertical
                            ? new GridPatternItemDefinition(0, 2, 1, 1)
                            : new GridPatternItemDefinition(2, 0, 1, 1);
            final GridPatternItemDefinition last =
                    vertical
                            ? new GridPatternItemDefinition(1, 2, 1, 1)
                            : new GridPatternItemDefinition(2, 1, 1, 1);
            mMosaic =
                    SectionLayout.mosaic(
                            new GridPatternGroupDefinition(
                                    vertical, Arrays.asList(large, next, last)));
        }

        @Override
        public SectionLayout layoutFor(final A child) {
            if (child == mGrid) return mPair;
            if (child == mHighlights) return mMosaic;
            return mRows;
        }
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
