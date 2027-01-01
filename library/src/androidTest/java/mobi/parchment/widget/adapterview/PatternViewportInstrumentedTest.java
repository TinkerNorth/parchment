// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.ConditionVariable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternViewportInstrumentedTest {
    private static final int BREADTH = 360;
    private static final int SIZE = 360;
    private static final int RESIZED = 340;
    private static final int TIMEOUT_MS = 5000;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private ParchmentViewHarness<GridPatternView<BaseAdapter>> attach() {
        return ParchmentViewHarness.attach(
                mActivity.getScenario(),
                R.layout.instrumented_settle_pattern_center,
                BREADTH,
                SIZE);
    }

    @Test
    public void aRetainedTileRemeasuresAndDrawsDuringTheReleaseSnapAfterViewportResize() {
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> harness = attach();
        final ResizeProbe probe = new ResizeProbe(harness.view());
        InstrumentationRegistry.getInstrumentation().runOnMainSync(probe);
        assertTrue("Initial tile never drew", probe.mInitial.block(TIMEOUT_MS));
        harness.dragAndRelease(100, 300, 100, 160, 8);
        assertTrue("The changed tile never drew while settling", probe.mResized.block(TIMEOUT_MS));
        assertTrue("The drag never displaced tile zero", probe.mTopAtRelease < 0);
        assertTrue("The snap never moved tile zero", probe.mTopAtRedraw > probe.mTopAtRelease);
        assertEquals((SIZE - RESIZED) / 2, harness.settle().topOfAdapterPosition(0));
        assertTrue(
                "The resized tile was already centered on its first new draw",
                probe.mTopAtRedraw != (SIZE - RESIZED) / 2);
    }

    private static final class ResizeProbe extends BaseAdapter
            implements OnScrollListener, View.OnTouchListener, Runnable {
        private final GridPatternView<BaseAdapter> mGrid;
        private final ConditionVariable mInitial = new ConditionVariable();
        private final ConditionVariable mResized = new ConditionVariable();
        private boolean mSettling;
        private boolean mRequested;
        private Tile mOriginal;
        private int mTopAtRelease;
        private int mTopAtRedraw;
        private boolean mDrewResize;

        ResizeProbe(final GridPatternView<BaseAdapter> grid) {
            mGrid = grid;
        }

        @Override
        public void run() {
            if (mGrid.getAdapter() == null) {
                mGrid.addGridPatternGroupDefinition(
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 2, 1)));
                mGrid.setAdapter(this);
                mGrid.setOnScrollListener(this);
                mGrid.setOnTouchListener(this);
                return;
            }
            resizeDuringRelease();
        }

        @Override
        public boolean onTouch(final View view, final MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                // Let the grid handle the release, then step its snap before any queued VSYNC.
                view.getHandler().postAtFrontOfQueue(this);
            }
            return false;
        }

        private void resizeDuringRelease() {
            final AbstractAdapterView<?, ?> view = mGrid;
            final VsyncFrameScheduler frames = view.mVsyncScheduler;
            if (!frames.isScheduled() || view.currentScrollState() != ScrollState.settling) return;
            final ScrollAnimator snap =
                    view.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
            // From time zero the remaining duration includes the lead up to the snap's start.
            // Reading the wall clock here could already put the first frame past the end.
            final long end = snap.remainingDurationNanos(0L);
            final long duration = TimeUnit.MILLISECONDS.toNanos(snap.getDuration());
            final long start = end - duration;
            final long quarter = start + duration / 4;
            final long halfway = start + duration / 2;
            mTopAtRelease = mOriginal.getTop();
            frames.dispatchFrameForTest(quarter, quarter, 0L);
            if (!mSettling || !frames.isScheduled()) return;
            mRequested = true;
            mGrid.getLayoutParams().width = RESIZED;
            mGrid.requestLayout();
            mOriginal.invalidate();
            // With layout pending, the grid saves this timestamp for the real traversal.
            frames.dispatchFrameForTest(halfway, halfway, 0L);
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {
            mSettling = state == ScrollState.settling;
        }

        @Override
        public int getCount() {
            return 1000;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            return new Tile(parent.getContext(), this);
        }

        void drawn(final Tile tile) {
            if (mGrid.getPositionForView(tile) != 0) return;
            if (mOriginal == null && tile.getWidth() == BREADTH) {
                mOriginal = tile;
                mInitial.open();
            }
            if (tile != mOriginal
                    || !mSettling
                    || !mRequested
                    || tile.getMeasuredWidth() != RESIZED
                    || tile.getWidth() != RESIZED
                    || tile.getHeight() != RESIZED
                    || !tile.isShown()) return;
            if (!mDrewResize) {
                mDrewResize = true;
                mTopAtRedraw = tile.getTop();
                mResized.open();
            }
        }
    }

    private static final class Tile extends View {
        private final ResizeProbe mProbe;

        Tile(final Context context, final ResizeProbe probe) {
            super(context);
            mProbe = probe;
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            canvas.drawColor(mProbe.mRequested ? Color.BLUE : Color.RED);
            mProbe.drawn(this);
        }
    }

    @Test
    public void aNativeAccessibilityFocusedDescendantSurvivesLeavingAndReenteringTheWindow() {
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> harness = attach();
        final UiAutomation automation =
                InstrumentationRegistry.getInstrumentation().getUiAutomation();
        final AccessibilityServiceInfo info = automation.getServiceInfo();
        final int flags = info.flags;
        info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
        automation.setServiceInfo(info);
        try {
            final AccessibilityManager manager =
                    (AccessibilityManager)
                            harness.view()
                                    .getContext()
                                    .getSystemService(Context.ACCESSIBILITY_SERVICE);
            final long deadline = SystemClock.uptimeMillis() + TIMEOUT_MS;
            while (!manager.isTouchExplorationEnabled() && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(10);
            }
            assertTrue(
                    "UiAutomation must enable touch exploration",
                    manager.isTouchExplorationEnabled());
            harness.setAdapter(new FocusTiles());
            InstrumentationRegistry.getInstrumentation()
                    .runOnMainSync(new CheckFocus(harness.view()));
        } finally {
            info.flags = flags;
            automation.setServiceInfo(info);
        }
    }

    private static final class FocusTiles extends BaseAdapter {
        @Override
        public int getCount() {
            return 1000;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final FrameLayout row;
            if (reusable == null) {
                row = new FrameLayout(parent.getContext());
                row.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
                final View descendant = new View(parent.getContext());
                descendant.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                row.addView(descendant, new FrameLayout.LayoutParams(-1, -1));
            } else {
                row = (FrameLayout) reusable;
            }
            row.getChildAt(0).setContentDescription("Tile " + position);
            return row;
        }
    }

    private static final class CheckFocus implements Runnable {
        private final AbstractAdapterView<?, ?> mGrid;

        CheckFocus(final AbstractAdapterView<?, ?> grid) {
            mGrid = grid;
        }

        @Override
        public void run() {
            final FrameLayout row = (FrameLayout) mGrid.getChildAt(0);
            final View focused = row.getChildAt(0);
            final int position = mGrid.getPositionForView(focused);
            assertTrue(
                    focused.performAccessibilityAction(
                            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
            assertTrue(focused.isAccessibilityFocused());
            mGrid.scrollForInput(-64000);
            assertTrue(focused.isAccessibilityFocused());
            assertEquals(position, mGrid.getPositionForView(focused));
            assertTrue(row.getBottom() <= 0);
            mGrid.scrollForInput(64000);
            assertSame(row, mGrid.getChildAt(0));
            assertTrue(focused.isAccessibilityFocused());
            assertNotEquals(0, row.getWidth());
        }
    }
}
