// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.pressKey;
import static androidx.test.espresso.matcher.RootMatchers.withDecorView;
import static androidx.test.espresso.matcher.ViewMatchers.isRoot;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.espresso.ViewInteraction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.harness.FixedSizeAdapter;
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
public final class AuthoredMosaicInstrumentedTest {
    private static final int UNIT = 80;
    private static final int WIDTH = 3 * UNIT;
    private static final int HEIGHT = 2 * UNIT;
    private static final int COUNT = 30;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void standaloneMosaicPreservesTileBoundsAccessibilityAndDirectionalFocus() {
        verifyMosaic(false);
    }

    @Test
    public void recyclerMosaicPreservesTileBoundsAccessibilityAndDirectionalFocus() {
        verifyMosaic(true);
    }

    @Test
    public void standaloneSparseMosaicRetainsHolesAndClampsAtTheOccupiedTail() {
        verifySparseTail(false);
    }

    @Test
    public void recyclerSparseMosaicRetainsHolesAndClampsAtTheOccupiedTail() {
        verifySparseTail(true);
    }

    private void verifySparseTail(final boolean recycler) {
        enableAccessibility();
        mActivity.getScenario().onActivity(new ScrollSparseTail(recycler));
    }

    private static final class ScrollSparseTail implements ActivityAction<HarnessActivity> {
        private final boolean mRecycler;

        ScrollSparseTail(final boolean recycler) {
            mRecycler = recycler;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final List<GridPatternItemDefinition> tiles =
                    Arrays.asList(
                            new GridPatternItemDefinition(1, 0, 1, 1),
                            new GridPatternItemDefinition(1, 2, 1, 1),
                            new GridPatternItemDefinition(3, 1, 1, 1));
            final ViewGroup host = mount(activity, tiles, 5, mRecycler);
            assertSparsePair(host, 0, 1);
            scroll(host, HEIGHT);
            assertSparseCenter(host);
            scroll(host, 10 * HEIGHT);
            assertSparsePair(host, 3, 5);
            scroll(host, HEIGHT);
            assertSparsePair(host, 3, 5);
            scroll(host, -HEIGHT);
            assertSparseCenter(host);
            scroll(host, -10 * HEIGHT);
            assertSparsePair(host, 0, 1);
        }

        private static void assertSparsePair(final ViewGroup host, final int first, final int row) {
            assertEquals(2, visibleTiles(host));
            assertTile(host, first, new Rect(0, UNIT, UNIT, HEIGHT), row, 0, 1, 1);
            assertTile(host, first + 1, new Rect(2 * UNIT, UNIT, WIDTH, HEIGHT), row, 2, 1, 1);
        }

        private static void assertSparseCenter(final ViewGroup host) {
            assertEquals(1, visibleTiles(host));
            assertTile(host, 2, new Rect(UNIT, UNIT, 2 * UNIT, HEIGHT), 3, 1, 1, 1);
        }
    }

    private void verifyMosaic(final boolean recycler) {
        enableAccessibility();
        final ScrollMosaic scroll = new ScrollMosaic(recycler);
        mActivity.getScenario().onActivity(scroll);
        final ViewInteraction window = onView(isRoot()).inRoot(withDecorView(is(scroll.mDecor)));
        window.perform(pressKey(KeyEvent.KEYCODE_DPAD_DOWN));
        mActivity.getScenario().onActivity(new CheckFocus(2));
        window.perform(pressKey(KeyEvent.KEYCODE_DPAD_LEFT));
        mActivity.getScenario().onActivity(new CheckFocus(0));
    }

    private static void enableAccessibility() {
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
        instrumentation.waitForIdleSync();
    }

    private static final class ScrollMosaic implements ActivityAction<HarnessActivity> {
        private final boolean mRecycler;
        private View mDecor;

        ScrollMosaic(final boolean recycler) {
            mRecycler = recycler;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mDecor = activity.getWindow().getDecorView();
            final List<GridPatternItemDefinition> tiles =
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 2, 2),
                            new GridPatternItemDefinition(0, 2, 1, 1),
                            new GridPatternItemDefinition(1, 2, 1, 1));
            final ViewGroup host = mount(activity, tiles, COUNT, mRecycler);
            final CollectionInfo collection =
                    host.createAccessibilityNodeInfo().getCollectionInfo();
            assertNotNull(collection);
            assertEquals(20, collection.getRowCount());
            assertEquals(3, collection.getColumnCount());
            assertGroup(host, 0);
            scroll(host, 4 * HEIGHT);
            assertGroup(host, 4);
            scroll(host, -4 * HEIGHT);
            assertGroup(host, 0);
            for (int position = 0; position < 3; position++) {
                tile(host, position).setFocusableInTouchMode(true);
            }
            assertTrue(tile(host, 1).requestFocus());
        }
    }

    private static ViewGroup mount(
            final HarnessActivity activity,
            final List<GridPatternItemDefinition> tiles,
            final int count,
            final boolean useRecycler) {
        final ViewGroup host =
                useRecycler ? recycler(activity, tiles, count) : standalone(activity, tiles, count);
        host.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        activity.content().addView(host, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        host.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, WIDTH, HEIGHT);
        return host;
    }

    private static GridPatternView<BaseAdapter> standalone(
            final HarnessActivity activity,
            final List<GridPatternItemDefinition> tiles,
            final int count) {
        final View root =
                activity.getLayoutInflater()
                        .inflate(
                                R.layout.instrumented_finite_square_pattern,
                                activity.content(),
                                false);
        final GridPatternView<BaseAdapter> grid = root.findViewById(R.id.parchment_view);
        grid.addGridPatternGroupDefinition(tiles);
        final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
        grid.setAdapter(new FixedSizeAdapter(activity, count, fill, fill));
        return grid;
    }

    private static RecyclerView recycler(
            final HarnessActivity activity,
            final List<GridPatternItemDefinition> tiles,
            final int count) {
        final RecyclerView view = new RecyclerView(activity);
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(true, tiles);
        view.setLayoutManager(
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(group)));
        view.setAdapter(new Photos(count));
        return view;
    }

    private static void scroll(final ViewGroup host, final int pixels) {
        if (host instanceof RecyclerView) host.scrollBy(0, pixels);
        else ((AbstractAdapterView<?, ?>) host).scrollForInput(-pixels);
    }

    private static void assertGroup(final ViewGroup host, final int group) {
        final int first = group * 3;
        final int row = group * 2;
        assertEquals("Visible tile count in group " + group, 3, visibleTiles(host));
        assertTile(host, first, new Rect(0, 0, 2 * UNIT, HEIGHT), row, 0, 2, 2);
        assertTile(host, first + 1, new Rect(2 * UNIT, 0, WIDTH, UNIT), row, 2, 1, 1);
        assertTile(host, first + 2, new Rect(2 * UNIT, UNIT, WIDTH, HEIGHT), row + 1, 2, 1, 1);
    }

    private static int visibleTiles(final ViewGroup host) {
        int visible = 0;
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (child.getBottom() > 0 && child.getTop() < HEIGHT) visible++;
        }
        return visible;
    }

    private static void assertTile(
            final ViewGroup host,
            final int position,
            final Rect expected,
            final int row,
            final int column,
            final int rowSpan,
            final int columnSpan) {
        final TextView child = tile(host, position);
        assertEquals(Integer.toString(position), child.getText().toString());
        final Rect bounds = new Rect();
        child.getHitRect(bounds);
        assertEquals("Bounds at position " + position, expected, bounds);
        final CollectionItemInfo info = child.createAccessibilityNodeInfo().getCollectionItemInfo();
        assertNotNull("Accessibility item at position " + position, info);
        assertEquals(row, info.getRowIndex());
        assertEquals(column, info.getColumnIndex());
        assertEquals(rowSpan, info.getRowSpan());
        assertEquals(columnSpan, info.getColumnSpan());
    }

    private static TextView tile(final ViewGroup host, final int position) {
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (adapterPosition(host, child) == position) return (TextView) child;
        }
        throw new AssertionError("Missing adapter position " + position);
    }

    private static int adapterPosition(final ViewGroup host, final View child) {
        if (host instanceof RecyclerView)
            return ((RecyclerView) host).getChildAdapterPosition(child);
        return ((AdapterView<?>) host).getPositionForView(child);
    }

    private static final class CheckFocus implements ActivityAction<HarnessActivity> {
        private final int mExpected;

        CheckFocus(final int expected) {
            mExpected = expected;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final ViewGroup host = (ViewGroup) activity.content().getChildAt(0);
            assertEquals(tile(host, mExpected), host.findFocus());
        }
    }

    private static final class Photo extends RecyclerView.ViewHolder {
        Photo(final TextView view) {
            super(view);
        }
    }

    private static final class Photos extends RecyclerView.Adapter<Photo> {
        private final int mCount;

        Photos(final int count) {
            mCount = count;
        }

        @Override
        public Photo onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Photo(new TextView(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Photo photo, final int position) {
            ((TextView) photo.itemView).setText(Integer.toString(position));
        }

        @Override
        public int getItemCount() {
            return mCount;
        }
    }
}
