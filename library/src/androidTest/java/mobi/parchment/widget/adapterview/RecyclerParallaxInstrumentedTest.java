// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.testing.rules.AccessibilitySyncRule;
import mobi.parchment.testing.rules.AnimatorScaleRule;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class RecyclerParallaxInstrumentedTest {
    private final AnimatorScaleRule mAnimatorScale = new AnimatorScaleRule(1f);

    private final AccessibilitySyncRule mAccessibility = new AccessibilitySyncRule();

    private final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Rule
    public final TestRule mRules =
            RuleChain.outerRule(mAnimatorScale).around(mAccessibility).around(mActivity);

    private Fixture mFixture;

    @Test
    public void verticalLtrKeepsForegroundControlsAndAdvancesDecorativeRows() throws Exception {
        check(true, false);
    }

    @Test
    public void horizontalRtlUsesThePhysicalDirectionThroughTheSameRecycler() throws Exception {
        check(false, true);
    }

    private void check(final boolean vertical, final boolean rtl) throws Exception {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrumentation.getUiAutomation();
        AccessibilitySyncRule.awaitAccessibilityEnabled(
                instrumentation.getTargetContext(), AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        mFixture = new Fixture(vertical, rtl);
        step(Step.OPEN);
        step(Step.FOCUS);
        service.waitForIdle(100, 5000);
        final AccessibilityNodeInfo root =
                awaitRootWithText(
                        service, "Foreground card 1", AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        assertTrue(
                "global text action search hides decorative rows",
                root.findAccessibilityNodeInfosByText("Decorative scene").isEmpty());
        final AccessibilityNodeInfo treeButton = findForegroundButton(root);
        assertNotNull("navigable foreground button", treeButton);
        final List<AccessibilityNodeInfo> buttons =
                root.findAccessibilityNodeInfosByText("Foreground card 1");
        assertEquals(1, buttons.size());
        assertTrue(buttons.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK));
        step(Step.MOVE);
        step(Step.CHECK_MOVE);
        step(Step.REVERSE);
        step(Step.DRAG);
        step(Step.CHECK_DRAG);
        step(Step.JUMP);
        step(Step.CHECK_JUMP);
        step(Step.REMOVE);
        service.waitForIdle(100, 5000);
        final AccessibilityNodeInfo standalone =
                awaitRootWithText(
                        service, "Decorative scene", AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        assertFalse(
                "the released collection publishes its ordinary text again",
                standalone.findAccessibilityNodeInfosByText("Decorative scene").isEmpty());
    }

    private static AccessibilityNodeInfo awaitRootWithText(
            final UiAutomation service, final String text, final long timeoutMs) {
        final long deadline = SystemClock.uptimeMillis() + timeoutMs;
        while (true) {
            final long remaining = Math.max(1L, deadline - SystemClock.uptimeMillis());
            final AccessibilityNodeInfo root =
                    AccessibilitySyncRule.awaitRootInActiveWindow(service, remaining);
            if (!root.findAccessibilityNodeInfosByText(text).isEmpty()) {
                return root;
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                throw new AssertionError(
                        "Timed out after "
                                + timeoutMs
                                + "ms waiting for active window containing '"
                                + text
                                + "'");
            }
            SystemClock.sleep(16L);
        }
    }

    private static AccessibilityNodeInfo findForegroundButton(final AccessibilityNodeInfo node) {
        final CharSequence text = node.getText();
        if (text != null)
            assertFalse(
                    "decorative row in service traversal: " + text,
                    text.toString().startsWith("Decorative scene"));
        AccessibilityNodeInfo found =
                text != null && "Foreground card 1".equalsIgnoreCase(text.toString()) ? node : null;
        for (int i = 0; i < node.getChildCount(); i++) {
            final AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                final AccessibilityNodeInfo match = findForegroundButton(child);
                if (match != null) found = match;
            }
        }
        return found;
    }

    private void step(final Step step) throws InterruptedException {
        final Trial trial = new Trial(step, mFixture);
        mActivity.getScenario().onActivity(trial);
        assertTrue("two window frames after " + step, trial.mFinished.await(6, TimeUnit.SECONDS));
    }

    private enum Step {
        OPEN,
        FOCUS,
        MOVE,
        CHECK_MOVE,
        REVERSE,
        DRAG,
        CHECK_DRAG,
        JUMP,
        CHECK_JUMP,
        REMOVE
    }

    private static final class Trial implements ActivityAction<HarnessActivity>, Runnable {
        final Step mStep;
        final Fixture mFixture;
        final CountDownLatch mFinished = new CountDownLatch(1);
        View mWindow;
        int mFrames;

        Trial(final Step step, final Fixture fixture) {
            mStep = step;
            mFixture = fixture;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mWindow = activity.content();
            mFixture.run(activity, mStep);
            mWindow.postOnAnimation(this);
        }

        @Override
        public void run() {
            if (++mFrames >= 2) mFinished.countDown();
            else mWindow.postOnAnimation(this);
        }
    }

    private static final class Fixture {
        final boolean mVertical, mRtl;
        final Cards mCards = new Cards();
        final Scenes mScenes = new Scenes();
        RecyclerParallaxView mStage;
        ListView<Scenes> mBackground;
        RecyclerView mRecycler;
        PatternLayoutManager mLayout;
        View mButton;
        int mBeforeDrag, mFrontBinds, mBackBinds;

        Fixture(final boolean vertical, final boolean rtl) {
            mVertical = vertical;
            mRtl = rtl;
        }

        void run(final HarnessActivity activity, final Step step) {
            switch (step) {
                case OPEN:
                    mStage = new RecyclerParallaxView(activity);
                    final int resource =
                            mVertical
                                    ? R.layout.external_parallax_vertical
                                    : R.layout.external_parallax_horizontal;
                    mBackground =
                            activity.getLayoutInflater()
                                    .inflate(resource, activity.content(), false)
                                    .findViewById(R.id.external_scene_background);
                    mScenes.mVertical = mVertical;
                    mBackground.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    mBackground.setAdapter(mScenes);
                    mRecycler = new RecyclerView(activity);
                    mLayout =
                            new PatternLayoutManager(
                                    mVertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                                    8,
                                    1,
                                    Collections.singletonList(
                                            new GridPatternGroupDefinition(
                                                    mVertical,
                                                    Collections.singletonList(
                                                            new GridPatternItemDefinition(
                                                                    0, 0, 1, 1)))));
                    mRecycler.setLayoutManager(mLayout);
                    mRecycler.setAdapter(mCards);
                    mRecycler.setItemAnimator(null);
                    mStage.setLayoutDirection(
                            mRtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
                    mRecycler.setPadding(
                            mVertical ? 9 : 7,
                            mVertical ? 7 : 9,
                            mVertical ? 11 : 13,
                            mVertical ? 13 : 11);
                    mBackground.setPadding(
                            mRecycler.getPaddingLeft(),
                            mRecycler.getPaddingTop(),
                            mRecycler.getPaddingRight(),
                            mRecycler.getPaddingBottom());
                    mStage.setOptions(
                            new ParallaxOptions.Builder()
                                    .alignment(ParallaxOptions.Alignment.START)
                                    .edges(ParallaxOptions.Edges.GUTTERS)
                                    .build());
                    mStage.setPlanes(mBackground, mRecycler);
                    activity.content()
                            .addView(
                                    mStage,
                                    new FrameLayout.LayoutParams(
                                            mVertical ? 120 : 240, mVertical ? 240 : 120));
                    break;
                case FOCUS:
                    assertEquals(7, backStart(0));
                    assertEquals(
                            mRtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR,
                            mRecycler.getLayoutDirection());
                    mButton = mRecycler.findViewHolderForAdapterPosition(1).itemView;
                    assertTrue(mButton.requestFocus());
                    break;
                case MOVE:
                    assertEquals(1, mCards.mClicks);
                    scroll(40);
                    break;
                case CHECK_MOVE:
                    final boolean reduced =
                            Settings.Global.getFloat(
                                            activity.getContentResolver(),
                                            Settings.Global.ANIMATOR_DURATION_SCALE,
                                            1)
                                    == 0;
                    assertFalse("AnimatorScaleRule must keep system animations enabled", reduced);
                    assertTrue("background interpolates with real scrolling", backStart(0) < 7);
                    assertSame(mButton, mStage.findFocus());
                    break;
                case REVERSE:
                    scroll(-40);
                    break;
                case DRAG:
                    assertEquals(7, backStart(0));
                    mBeforeDrag = frontStart(1);
                    drag();
                    break;
                case CHECK_DRAG:
                    assertTrue("foreground RecyclerView owns drag", frontStart(1) < mBeforeDrag);
                    assertTrue(
                            "background still has a projected scene",
                            mBackground.getChildCount() > 0);
                    break;
                case JUMP:
                    mFrontBinds = mCards.mBinds;
                    mBackBinds = mScenes.mBinds;
                    mLayout.scrollToPosition(60000000);
                    break;
                case CHECK_JUMP:
                    assertEquals(7, backStart(60000000));
                    assertTrue(mCards.mBinds - mFrontBinds < 12);
                    assertTrue(mScenes.mBinds - mBackBinds < 12);
                    break;
                case REMOVE:
                    mStage.setPlanes(null, mRecycler);
                    assertEquals(
                            View.IMPORTANT_FOR_ACCESSIBILITY_YES,
                            mBackground.getImportantForAccessibility());
                    assertSame(mRecycler, mStage.getChildAt(0));
                    activity.content().removeView(mStage);
                    activity.content()
                            .addView(
                                    mBackground,
                                    new FrameLayout.LayoutParams(
                                            mVertical ? 120 : 240, mVertical ? 240 : 120));
                    break;
            }
        }

        void scroll(final int delta) {
            mRecycler.scrollBy(mVertical ? 0 : delta, mVertical ? delta : 0);
        }

        int frontStart(final int position) {
            final View view = mRecycler.findViewHolderForAdapterPosition(position).itemView;
            return mVertical ? view.getTop() : view.getLeft();
        }

        int backStart(final int pos) {
            for (int i = 0; i < mBackground.getChildCount(); i++) {
                final View view = mBackground.getChildAt(i);
                if (mBackground.getPositionForView(view) == pos)
                    return mVertical ? view.getTop() : view.getLeft();
            }
            throw new AssertionError(
                    "Missing background "
                            + pos
                            + " ("
                            + mBackground.getChildCount()
                            + " attached)");
        }

        void drag() {
            final long down = SystemClock.uptimeMillis();
            final int[] actions = {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_CANCEL
            };
            final int[] coordinates = {180, 149, 100, 100};
            for (int i = 0; i < actions.length; i++) {
                final int main = coordinates[i];
                final MotionEvent e =
                        MotionEvent.obtain(
                                down,
                                down + i * 24,
                                actions[i],
                                mVertical ? 55 : main,
                                mVertical ? main : 55,
                                0);
                try {
                    mStage.dispatchTouchEvent(e);
                } finally {
                    e.recycle();
                }
            }
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View v) {
            super(v);
        }
    }

    private static final class Cards extends RecyclerView.Adapter<Holder>
            implements View.OnClickListener {
        int mClicks, mBinds;

        @Override
        public int getItemCount() {
            return 100000000;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final Button b = new Button(parent.getContext());
            b.setFocusableInTouchMode(true);
            b.setOnClickListener(this);
            return new Holder(b);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mBinds++;
            ((Button) holder.itemView).setText("Foreground card " + position);
        }

        @Override
        public void onClick(final View view) {
            mClicks++;
        }
    }

    private static final class Scenes extends IncrementalAdapter
            implements FixedItemExtentProvider {
        int mBinds;
        boolean mVertical;

        @Override
        public int getCount() {
            return 100000000;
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
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return 80;
        }

        @Override
        public View getView(final int pos, final View recycled, final ViewGroup parent) {
            mBinds++;
            final TextView v =
                    recycled == null ? new TextView(parent.getContext()) : (TextView) recycled;
            v.setLayoutParams(new ViewGroup.LayoutParams(mVertical ? -1 : 80, mVertical ? 80 : -1));
            v.setText("Decorative scene " + pos);
            return v;
        }
    }
}
