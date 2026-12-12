// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.SectionScrubber.Section;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SectionScrubberInstrumentedTest
        implements ActivityAction<HarnessActivity>, SectionScrubber.OnSectionScrubListener {
    private static final int MIDDLE = 19_000_000;
    private static final int LAST = 41_000_000;
    private static final int COUNT = 50_000_000;
    private static final int WIDTH = 400;
    private static final int PADDING = 14;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;
    private LinearLayout mRoot;
    private SectionScrubber mBar;
    private ListView<BaseAdapter> mNative;
    private PatternLayoutManager mPattern;
    private int mJumps, mBinds;
    private int mWinter = MIDDLE, mAutumn, mSpring = LAST;
    private final NativeRows mNativeRows = new NativeRows(this);
    private final RecyclerRows mRecyclerRows = new RecyclerRows(this);

    @Before
    public void attach() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
        mRoot = new LinearLayout(activity);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        activity.content().addView(mRoot, WIDTH, 400);
        mBar = new SectionScrubber(activity);
        mBar.setPadding(0, 0, 0, 0);
        mBar.setContentDescription("Gallery chapter");
        mRoot.addView(mBar, WIDTH, 60);
        mBar.setOnSectionScrubListener(this);
        mBar.setSections(
                Arrays.asList(
                        new Section(20, "Autumn", 0),
                        new Section(-7, "Winter", MIDDLE),
                        new Section(1003, "Spring", LAST)));
    }

    @Test
    @UiThreadTest
    public void aReplacementGestureFromTheStopCallbackKeepsItsOwnRelease() {
        mNative = new ListView<>(mActivity);
        mNative.setPadding(0, PADDING, 0, 19);
        mRoot.addView(mNative, WIDTH, 340);
        mNative.setAdapter(mNativeRows);
        layout();
        final ReplaceOnStop replacement = new ReplaceOnStop();
        mBar.setOnSeekBarChangeListener(replacement);
        final long down = SystemClock.uptimeMillis();
        touch(mBar, down, MotionEvent.ACTION_DOWN, WIDTH / 2);
        touch(mBar, down, MotionEvent.ACTION_UP, WIDTH / 2);
        assertEquals("Winter jump count", 1, mJumps);
        assertLanding(MIDDLE, "Winter");
        touch(mBar, replacement.mDown, MotionEvent.ACTION_MOVE, WIDTH - 10);
        touch(mBar, replacement.mDown, MotionEvent.ACTION_UP, WIDTH - 10);
        assertEquals("Spring jump count", 2, mJumps);
        assertLanding(LAST, "Spring");
    }

    private final class ReplaceOnStop implements SeekBar.OnSeekBarChangeListener {
        private long mDown;

        @Override
        public void onProgressChanged(
                final SeekBar bar, final int progress, final boolean fromUser) {}

        @Override
        public void onStartTrackingTouch(final SeekBar bar) {}

        @Override
        public void onStopTrackingTouch(final SeekBar bar) {
            bar.setOnSeekBarChangeListener(null);
            bar.setEnabled(false);
            bar.setEnabled(true);
            mDown = SystemClock.uptimeMillis();
            touch(mBar, mDown, MotionEvent.ACTION_DOWN, WIDTH / 2);
        }
    }

    @Test
    @UiThreadTest
    public void disablingDuringADragReleasesTheThumbAndStopsFollowingEdits() {
        mNative = new ListView<>(mActivity);
        mRoot.addView(mNative, WIDTH, 340);
        mNative.setAdapter(mNativeRows);
        layout();
        final long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, WIDTH / 2);
        assertEquals(1, mJumps);
        assertTrue(mBar.isPressed());
        mBar.setEnabled(false);
        assertFalse(mBar.isPressed());
        mBar.setSections(Arrays.asList(new Section(-7, "Winter", 0), new Section(20, "Autumn", 7)));
        mBar.setEnabled(true);
        mBar.showPosition(9);
        assertEquals(20L, mBar.getCurrentSection().getKey());
        assertEquals(1, mJumps);
        final long next = SystemClock.uptimeMillis();
        touch(next, MotionEvent.ACTION_DOWN, 12);
        touch(next, MotionEvent.ACTION_UP, 12);
        assertEquals(-7L, mBar.getCurrentSection().getKey());
        assertEquals(2, mJumps);
    }

    @Test
    @UiThreadTest
    public void realNativeRowsFollowTheStableDraggedKeyAfterEditsAndRangeInput() {
        mNative = new ListView<>(mActivity);
        mNative.setPadding(0, PADDING, 0, 19);
        mRoot.addView(mNative, WIDTH, 340);
        mNative.setAdapter(mNativeRows);
        exercise();
        assertEquals(-1, mNative.getSelectedItemPosition());
    }

    @Test
    @UiThreadTest
    public void realRecyclerRowsFollowTheStableDraggedKeyAfterEditsAndRangeInput() {
        final RecyclerView view = new RecyclerView(mActivity);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mPattern =
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 1, Collections.singletonList(group));
        view.setLayoutManager(mPattern);
        view.setPadding(0, PADDING, 0, 19);
        view.setAdapter(mRecyclerRows);
        mRoot.addView(view, WIDTH, 340);
        exercise();
    }

    private void exercise() {
        layout();
        final long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, WIDTH / 2);
        assertLanding(MIDDLE, "Winter");
        mWinter = 7;
        mAutumn = LAST + 2;
        publishRows(0, 7, MIDDLE, LAST + 2);
        mBar.setSections(
                Arrays.asList(
                        new Section(-7, "Winter", 7),
                        new Section(1003, "Spring", LAST),
                        new Section(20, "Autumn", LAST + 2)));
        touch(down, MotionEvent.ACTION_UP, WIDTH / 2);
        assertLanding(7, "Winter");
        assertEquals(-7L, mBar.getCurrentSection().getKey());
        assertEquals(0, mBar.getProgress());
        assertTrue(mBar.requestFocusFromTouch());
        assertTrue(
                mBar.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        mBar.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertLanding(LAST, "Spring");
        if (Build.VERSION.SDK_INT >= 24) {
            final Bundle progress = new Bundle();
            progress.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 2);
            assertTrue(
                    mBar.performAccessibilityAction(
                            android.R.id.accessibilityActionSetProgress, progress));
        } else {
            assertTrue(
                    mBar.performAccessibilityAction(
                            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        }
        assertLanding(LAST + 2, "Autumn");
        final AccessibilityNodeInfo node = mBar.createAccessibilityNodeInfo();
        assertEquals(2f, node.getRangeInfo().getCurrent(), 0f);
        final CharSequence label =
                Build.VERSION.SDK_INT >= 30 ? node.getStateDescription() : node.getText();
        assertEquals("Autumn", label.toString());
        assertTrue(
                mBar.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        assertLanding(LAST, "Spring");
        final int jumps = mJumps;
        final long second = SystemClock.uptimeMillis();
        touch(second, MotionEvent.ACTION_DOWN, WIDTH / 2);
        mSpring = -1;
        mAutumn = -1;
        publishRows(LAST, LAST + 2);
        mBar.setSections(
                Arrays.asList(new Section(-7, "Winter", 7), new Section(1003, "Spring", -1)));
        touch(second, MotionEvent.ACTION_UP, WIDTH / 2);
        assertFalse(mBar.scrubToKey(20));
        assertFalse(mBar.scrubToKey(1003));
        assertEquals(jumps, mJumps);
        mBar.setSections(Collections.emptyList());
        assertFalse(mBar.isEnabled());
        assertTrue("Only visible rows are bound across deep jumps", mBinds < 80);
    }

    private void publishRows(final int... changed) {
        if (mNative != null) mNativeRows.notifyDataSetChanged();
        else for (final int position : changed) mRecyclerRows.notifyItemChanged(position);
    }

    private String openingLabel(final int position) {
        if (position == mAutumn) return "Autumn";
        if (position == mWinter) return "Winter";
        if (position == mSpring) return "Spring";
        return null;
    }

    private void touch(final long down, final int action, final int x) {
        touch(mRoot, down, action, x);
    }

    private static void touch(final View target, final long down, final int action, final int x) {
        final MotionEvent event =
                MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, 30, 0);
        try {
            assertTrue(target.dispatchTouchEvent(event));
        } finally {
            event.recycle();
        }
    }

    private void layout() {
        final int spec = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        mRoot.measure(spec, spec);
        mRoot.layout(0, 0, WIDTH, WIDTH);
    }

    private void assertLanding(final int position, final String opening) {
        layout();
        final View row =
                mPattern == null
                        ? ((AbstractAdapterView<?, ?>) mNative)
                                .sceneLayout()
                                .getViewForPosition(position)
                        : mPattern.findViewByPosition(position);
        assertNotNull("Requested row " + position, row);
        assertEquals(PADDING, row.getTop());
        assertEquals(opening, row.getContentDescription());
    }

    @Override
    public void onScrubTo(final Section target) {
        mJumps++;
        if (mPattern == null) mNative.scrollToPositionWithOffset(target.getFirstPosition(), 0);
        else mPattern.scrollToPositionWithOffset(target.getFirstPosition(), 0);
    }

    private static final class NativeRows extends BaseAdapter implements FixedItemExtentProvider {
        private final SectionScrubberInstrumentedTest mTest;

        NativeRows(final SectionScrubberInstrumentedTest test) {
            mTest = test;
        }

        @Override
        public int getCount() {
            return COUNT;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return 100;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mTest.mBinds++;
            final View view = convert == null ? new View(parent.getContext()) : convert;
            if (convert == null) view.setLayoutParams(new ViewGroup.LayoutParams(-1, 100));
            view.setContentDescription(mTest.openingLabel(position));
            return view;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View item) {
            super(item);
        }
    }

    private static final class RecyclerRows extends RecyclerView.Adapter<Holder> {
        private final SectionScrubberInstrumentedTest mTest;

        RecyclerRows(final SectionScrubberInstrumentedTest test) {
            mTest = test;
        }

        @Override
        public int getItemCount() {
            return COUNT;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mTest.mBinds++;
            holder.itemView.setContentDescription(mTest.openingLabel(position));
        }
    }
}
