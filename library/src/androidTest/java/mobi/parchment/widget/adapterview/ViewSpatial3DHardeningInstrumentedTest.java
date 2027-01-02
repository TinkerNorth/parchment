// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ViewSpatial3DHardeningInstrumentedTest {

    private static final int HOST_WIDTH_PX = 400;
    private static final int HOST_HEIGHT_PX = 220;
    private static final int CARD_WIDTH_PX = 100;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivityRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void buttonInside3DRotatedCoverFlowAndCylinderCardReceivesClicksCleanly() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final AtomicReference<ListView<BaseAdapter>> listRef = new AtomicReference<>();
        final AtomicReference<ButtonDeckAdapter> adapterRef = new AtomicReference<>();

        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ButtonDeckAdapter adapter =
                            new ButtonDeckAdapter(activity, 5, CARD_WIDTH_PX);
                    final ListView<BaseAdapter> listView = attachHorizontalList(activity, adapter);
                    listView.setItemMotionPolicy(fullMotion(CardTransformPresets.coverFlow3D()));
                    listRef.set(listView);
                    adapterRef.set(adapter);
                });
        instrumentation.waitForIdleSync();

        // 1. Tap Button inside a visibly 3D-rotated non-center coverFlow3D card.
        final AtomicInteger tappedPosition = new AtomicInteger(-1);
        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ListView<BaseAdapter> listView = listRef.get();
                    final View angledCard = findRotatedVisibleCard(listView);
                    assertNotNull("Expected a 3D-rotated card in coverFlow3D", angledCard);
                    final int pos = listView.getPositionForView(angledCard);
                    tappedPosition.set(pos);
                    final float[] point = mappedCenterInHost(angledCard);
                    dispatchTap(listView, point[0], point[1]);
                });
        instrumentation.waitForIdleSync();
        assertTrue(tappedPosition.get() >= 0);
        assertEquals(1, adapterRef.get().clickCount(tappedPosition.get()));

        // 2. Switch to cylindricalWheel and verify Button tap on an angled front-facing card.
        final AtomicInteger wheelTappedPos = new AtomicInteger(-1);
        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ListView<BaseAdapter> listView = listRef.get();
                    listView.setItemMotionPolicy(
                            fullMotion(CardTransformPresets.cylindricalWheel()));
                    listView.refreshItemMotion();
                    final View angledCard = findRotatedVisibleCard(listView);
                    assertNotNull(
                            "Expected a 3D-rotated front card in cylindricalWheel", angledCard);
                    final int pos = listView.getPositionForView(angledCard);
                    wheelTappedPos.set(pos);
                    final float[] point = mappedCenterInHost(angledCard);
                    dispatchTap(listView, point[0], point[1]);
                });
        instrumentation.waitForIdleSync();
        assertTrue(wheelTappedPos.get() >= 0);
        assertTrue(adapterRef.get().clickCount(wheelTappedPos.get()) >= 1);
    }

    @Test
    public void culledCardButtonNeverStealsTapAndRoundedOverlayHasNoDarkSquareCorners() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final AtomicReference<ButtonDeckAdapter> adapterRef = new AtomicReference<>();
        final AtomicBoolean culledExcludedFromA11yAndFocus = new AtomicBoolean(false);
        final AtomicInteger cornerPixel = new AtomicInteger(-1);

        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ButtonDeckAdapter adapter =
                            new ButtonDeckAdapter(activity, 4, CARD_WIDTH_PX);
                    final ListView<BaseAdapter> listView = attachHorizontalList(activity, adapter);
                    listView.setItemMotionPolicy(
                            new SpatialMotionPolicy() {
                                @Override
                                public void evaluate(
                                        @NonNull final ItemMotionPose pose,
                                        @NonNull final MotionTransform3D out) {
                                    if (pose.getPosition() == 0) {
                                        out.setVisible(false);
                                        out.setZOrder(10f);
                                    } else if (pose.getPosition() == 1) {
                                        out.setTranslationX(-CARD_WIDTH_PX);
                                        out.setVisible(true);
                                        out.setZOrder(1f);
                                        out.setDimAlpha(0.5f);
                                    }
                                }
                            });
                    adapterRef.set(adapter);
                });
        instrumentation.waitForIdleSync();

        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ListView<BaseAdapter> listView =
                            activity.content().findViewById(R.id.parchment_view);
                    final View culledCard = listView.getChildAt(0);
                    assertNotNull(culledCard);
                    assertEquals(View.VISIBLE, culledCard.getVisibility());

                    // Tap overlapping region [0, 100]: MUST hit visible card 1, NOT 0!
                    dispatchTap(listView, CARD_WIDTH_PX * 0.5f, HOST_HEIGHT_PX * 0.5f);

                    final ArrayList<View> a11y = new ArrayList<>();
                    listView.addChildrenForAccessibility(a11y);
                    final ArrayList<View> focusables = new ArrayList<>();
                    listView.addFocusables(focusables, View.FOCUS_FORWARD, View.FOCUSABLES_ALL);
                    boolean leaked = false;
                    for (int i = 0; i < a11y.size(); i++) {
                        if (isSelfOrDescendant(culledCard, a11y.get(i))) {
                            leaked = true;
                        }
                    }
                    for (int i = 0; i < focusables.size(); i++) {
                        if (isSelfOrDescendant(culledCard, focusables.get(i))) {
                            leaked = true;
                        }
                    }
                    culledExcludedFromA11yAndFocus.set(!leaked);

                    // Verify dimmed rounded card 1 has zero dark square in its corner.
                    final Bitmap bitmap =
                            Bitmap.createBitmap(
                                    HOST_WIDTH_PX, HOST_HEIGHT_PX, Bitmap.Config.ARGB_8888);
                    listView.draw(new Canvas(bitmap));
                    cornerPixel.set(bitmap.getPixel(2, 2));
                    bitmap.recycle();
                });
        instrumentation.waitForIdleSync();

        assertEquals(0, adapterRef.get().clickCount(0));
        assertEquals(1, adapterRef.get().clickCount(1));
        assertTrue(culledExcludedFromA11yAndFocus.get());
        assertEquals(Color.TRANSPARENT, cornerPixel.get());
    }

    @Test
    public void restoringDeckFocusRoutesConfirmToTheNextVisibleButton() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final CardDeckTouchController deck = new CardDeckTouchController();
        final AtomicReference<ButtonDeckAdapter> adapterRef = new AtomicReference<>();
        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ButtonDeckAdapter adapter =
                            new ButtonDeckAdapter(activity, 4, CARD_WIDTH_PX);
                    deck.attach(attachHorizontalList(activity, adapter));
                    adapterRef.set(adapter);
                });
        try {
            instrumentation.waitForIdleSync();
            mActivityRule
                    .getScenario()
                    .onActivity(activity -> {
                        final ListView<BaseAdapter> list =
                                activity.content().findViewById(R.id.parchment_view);
                        final View button = ((ViewGroup) list.getChildAt(0)).getChildAt(0);
                        assertTrue(button.requestFocusFromTouch());
                        assertFalse(list.isInTouchMode());
                        final SpatialMotionPolicy policy =
                                (pose, out) -> out.setVisible(pose.getPosition() != 0);
                        list.setItemMotionPolicy(policy);
                        assertTrue(button.isShown());
                        assertTrue(button.isFocused());
                        final KeyEvent down =
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
                        assertTrue(activity.dispatchKeyEvent(down));
                        assertTrue(
                                activity.dispatchKeyEvent(
                                        KeyEvent.changeAction(down, KeyEvent.ACTION_UP)));
                        assertFalse(button.isPressed());
                        assertEquals(0, adapterRef.get().clickCount(0));
                        assertTrue(list.restoreDefaultFocus());
                        assertEquals(1, list.getPositionForView(activity.getCurrentFocus()));
                    });
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            instrumentation.waitForIdleSync();
            assertEquals(0, adapterRef.get().clickCount(0));
            assertEquals(1, adapterRef.get().clickCount(1));
        } finally {
            mActivityRule.getScenario().onActivity(activity -> deck.detach());
        }
    }

    @Test
    public void cardDeckTouchControllerSwipeDismissAndUndoWorkEndToEndOnDevice() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final AtomicReference<ListView<BaseAdapter>> listRef = new AtomicReference<>();
        final AtomicReference<ButtonDeckAdapter> adapterRef = new AtomicReference<>();
        final AtomicReference<CardDeckTouchController> controllerRef = new AtomicReference<>();

        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ButtonDeckAdapter adapter = new ButtonDeckAdapter(activity, 4, 240, 140);
                    final ListView<BaseAdapter> listView =
                            attachCenteredVerticalDeckList(activity, adapter);
                    listView.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
                    final CardDeckTouchController controller = new CardDeckTouchController();
                    controller.setOnCardDismissedListener(
                            (position, itemId, direction) -> adapter.removeAt(position));
                    controller.setOnCardUndoListener((position, itemId, previousDirection) ->
                            adapter.insertAt(position, (int) itemId));
                    controller.attach(listView);
                    listRef.set(listView);
                    adapterRef.set(adapter);
                    controllerRef.set(controller);
                });
        instrumentation.waitForIdleSync();

        // 1. Tap front card's Button -> fires click cleanly without dismissing.
        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ListView<BaseAdapter> listView = listRef.get();
                    final View front = listView.sceneLayout().getViewForPosition(0);
                    assertNotNull(front);
                    final float[] center = mappedCenterInHost(front);
                    dispatchTap(listView, center[0], center[1]);
                });
        instrumentation.waitForIdleSync();
        assertEquals(1, adapterRef.get().clickCount(0));
        assertEquals(4, adapterRef.get().getCount());

        // 2. Swipe front card right past dismiss threshold.
        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final ListView<BaseAdapter> listView = listRef.get();
                    final View front = listView.sceneLayout().getViewForPosition(0);
                    assertNotNull(front);
                    final float[] start = mappedCenterInHost(front);
                    final long t0 = SystemClock.uptimeMillis();
                    dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, start[0], start[1]);
                    dispatchTouch(
                            listView,
                            MotionEvent.ACTION_MOVE,
                            t0,
                            t0 + 16L,
                            start[0] + 60f,
                            start[1]);
                    dispatchTouch(
                            listView,
                            MotionEvent.ACTION_MOVE,
                            t0,
                            t0 + 32L,
                            start[0] + 140f,
                            start[1]);
                    dispatchTouch(
                            listView,
                            MotionEvent.ACTION_UP,
                            t0,
                            t0 + 48L,
                            start[0] + 140f,
                            start[1]);
                });
        awaitIdleController(instrumentation, controllerRef.get());

        assertEquals(3, adapterRef.get().getCount());
        assertTrue(controllerRef.get().canUndo());

        // 3. Undo restores dismissed card 0 cleanly with alpha == 1f.
        mActivityRule
                .getScenario()
                .onActivity(activity -> assertNotNull(controllerRef.get().undoLastDismiss()));
        instrumentation.waitForIdleSync();

        assertEquals(4, adapterRef.get().getCount());
        assertFalse(controllerRef.get().canUndo());
        mActivityRule
                .getScenario()
                .onActivity(activity -> {
                    final View restored = listRef.get().sceneLayout().getViewForPosition(0);
                    assertNotNull(restored);
                    assertEquals(1f, restored.getAlpha(), 0.05f);
                    controllerRef.get().detach();
                });
    }

    private static ListView<BaseAdapter> attachHorizontalList(
            final HarnessActivity activity, final BaseAdapter adapter) {
        final View inflated =
                activity.getLayoutInflater()
                        .inflate(
                                R.layout.instrumented_orientation_horizontal,
                                activity.content(),
                                false);
        final ListView<BaseAdapter> listView = inflated.findViewById(R.id.parchment_view);
        listView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        listView.setAdapter(adapter);
        activity.content()
                .addView(
                        listView,
                        new FrameLayout.LayoutParams(
                                HOST_WIDTH_PX, HOST_HEIGHT_PX, Gravity.CENTER));
        return listView;
    }

    private static ListView<BaseAdapter> attachCenteredVerticalDeckList(
            final HarnessActivity activity, final BaseAdapter adapter) {
        final View inflated =
                activity.getLayoutInflater()
                        .inflate(
                                R.layout.instrumented_settle_list_center,
                                activity.content(),
                                false);
        final ListView<BaseAdapter> listView = inflated.findViewById(R.id.parchment_view);
        listView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        listView.setAdapter(adapter);
        activity.content()
                .addView(listView, new FrameLayout.LayoutParams(320, 280, Gravity.CENTER));
        return listView;
    }

    private static SpatialMotionPolicy fullMotion(@NonNull final SpatialMotionPolicy delegate) {
        return new FullMotionSpatialPolicy(delegate);
    }

    private static final class FullMotionSpatialPolicy
            implements SpatialMotionPolicy, MotionTransform3D.InternalSpatialEvaluator {
        private final SpatialMotionPolicy mDelegate;

        FullMotionSpatialPolicy(@NonNull final SpatialMotionPolicy delegate) {
            mDelegate = delegate;
        }

        @Override
        public void evaluate(
                @NonNull final ItemMotionPose pose, @NonNull final MotionTransform3D out) {
            final ItemMotionPose fullPose =
                    new ItemMotionPose(
                            pose.getPosition(),
                            pose.getCenterDistancePx(),
                            pose.getNormalizedProgress(),
                            pose.getVisibilityFraction(),
                            pose.getViewportExtentPx(),
                            pose.getScrollVelocityPxPerSecond(),
                            pose.isVertical(),
                            false);
            mDelegate.evaluate(fullPose, out);
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            if (mDelegate instanceof MotionTransform3D.InternalSpatialEvaluator) {
                ((MotionTransform3D.InternalSpatialEvaluator) mDelegate)
                        .evaluateRaw(
                                itemPosition,
                                normalizedProgress,
                                centerDistancePx,
                                viewportExtentPx,
                                itemExtentPx,
                                vertical,
                                false,
                                out);
            } else {
                evaluate(
                        new ItemMotionPose(
                                itemPosition,
                                centerDistancePx,
                                normalizedProgress,
                                1f,
                                viewportExtentPx,
                                0f,
                                vertical,
                                false),
                        out);
            }
        }

        @Override
        public void evaluateRawWithContext(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean rtl,
                final float density,
                @NonNull final MotionTransform3D out) {
            if (mDelegate instanceof MotionTransform3D.InternalSpatialEvaluator) {
                ((MotionTransform3D.InternalSpatialEvaluator) mDelegate)
                        .evaluateRawWithContext(
                                itemPosition,
                                normalizedProgress,
                                centerDistancePx,
                                viewportExtentPx,
                                itemExtentPx,
                                vertical,
                                false,
                                rtl,
                                density,
                                out);
            } else {
                evaluateRaw(
                        itemPosition,
                        normalizedProgress,
                        centerDistancePx,
                        viewportExtentPx,
                        itemExtentPx,
                        vertical,
                        false,
                        out);
            }
        }
    }

    private static View findRotatedVisibleCard(final ListView<BaseAdapter> listView) {
        final AbstractAdapterView<?, ?> host = listView;
        final int count = listView.getChildCount();
        final int width = listView.getWidth();
        final int height = listView.getHeight();
        for (int i = count - 1; i >= 0; i--) {
            final View child = host.mMotionHost.mHitTestRouter.childInDrawingOrder(count, i);
            if (child == null
                    || host.mMotionHost.mHitTestRouter.isMotionCulledChild(child)
                    || child.getAlpha() <= 0.2f
                    || Math.abs(child.getRotationY()) <= 5f) {
                continue;
            }
            final float[] center = mappedCenterInHost(child);
            if (center[0] >= 10f
                    && center[0] <= width - 10f
                    && center[1] >= 10f
                    && center[1] <= height - 10f) {
                return child;
            }
        }
        return null;
    }

    private static float[] mappedCenterInHost(final View card) {
        final float[] pt = new float[] {card.getWidth() * 0.5f, card.getHeight() * 0.5f};
        final Matrix matrix = card.getMatrix();
        if (matrix != null && !matrix.isIdentity()) {
            matrix.mapPoints(pt);
        }
        pt[0] += card.getLeft();
        pt[1] += card.getTop();
        return pt;
    }

    private void awaitIdleController(
            final Instrumentation instrumentation, final CardDeckTouchController controller) {
        final long deadline = SystemClock.uptimeMillis() + 3000L;
        final AtomicBoolean animating = new AtomicBoolean(true);
        while (SystemClock.uptimeMillis() < deadline) {
            mActivityRule
                    .getScenario()
                    .onActivity(activity -> animating.set(controller.isAnimating()));
            if (!animating.get()) {
                instrumentation.waitForIdleSync();
                return;
            }
            SystemClock.sleep(16L);
        }
        assertFalse("CardDeckTouchController did not settle in time", animating.get());
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(target, MotionEvent.ACTION_DOWN, downTime, downTime, x, y);
        dispatchTouch(target, MotionEvent.ACTION_UP, downTime, downTime + 40L, x, y);
    }

    private static void dispatchTouch(
            final View target,
            final int action,
            final long downTime,
            final long eventTime,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static boolean isSelfOrDescendant(final View ancestor, final View candidate) {
        View current = candidate;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            current = current.getParent() instanceof View ? (View) current.getParent() : null;
        }
        return false;
    }

    private static final class ButtonDeckAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCardWidthPx;
        private final int mCardHeightPx;
        private final List<Integer> mIds = new ArrayList<>();
        private final int[] mClicks;

        ButtonDeckAdapter(final Context context, final int count, final int cardWidthPx) {
            this(context, count, cardWidthPx, HOST_HEIGHT_PX);
        }

        ButtonDeckAdapter(
                final Context context,
                final int count,
                final int cardWidthPx,
                final int cardHeightPx) {
            mContext = context;
            mCardWidthPx = cardWidthPx;
            mCardHeightPx = cardHeightPx;
            mClicks = new int[count + 4];
            for (int i = 0; i < count; i++) {
                mIds.add(i);
            }
        }

        int clickCount(final int id) {
            return mClicks[id];
        }

        void removeAt(final int position) {
            if (position >= 0 && position < mIds.size()) {
                mIds.remove(position);
                notifyDataSetChanged();
            }
        }

        void insertAt(final int position, final int id) {
            final int clamped = Math.max(0, Math.min(position, mIds.size()));
            mIds.add(clamped, id);
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final int itemId = mIds.get(position);
            final FrameLayout container = new FrameLayout(mContext);
            final GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            bg.setCornerRadius(24f);
            container.setBackground(bg);
            container.setPadding(12, 12, 12, 12);
            container.setLayoutParams(new ViewGroup.LayoutParams(mCardWidthPx, mCardHeightPx));

            final Button button = new Button(mContext);
            button.setText("Card " + itemId);
            button.setOnClickListener(v -> mClicks[itemId]++);
            container.addView(
                    button,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            return container;
        }
    }
}
