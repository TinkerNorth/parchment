// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class ViewMotionAndDeckHardeningTest {

    private Context mContext;
    private int mOriginalAppFlags;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mOriginalAppFlags = mContext.getApplicationInfo().flags;
        mContext.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @After
    public void tearDown() {
        mContext.getApplicationInfo().flags = mOriginalAppFlags;
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @Test
    public void culledCardNeverStealsButtonClicksOrHoverEvenWithHigherZOrder() {
        final ButtonCardAdapter adapter = new ButtonCardAdapter(mContext, 4, 120);
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);

        // Cull card 0 with higher Z-order (10f) while translating visible card 1 (zOrder=1f)
        // directly onto card 0's screen bounds [0, 120].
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
                            out.setTranslationX(-120f);
                            out.setVisible(true);
                            out.setZOrder(1f);
                        }
                    }
                });

        final View culledCard = listView.getChildAt(0);
        assertNotNull(culledCard);
        assertEquals(View.VISIBLE, culledCard.getVisibility());
        assertTrue(
                ((AbstractAdapterView<?, ?>) listView)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(culledCard));

        // Tap dead-center of the overlapping Button region -> MUST hit card 1's Button, NEVER 0.
        dispatchTap(listView, 60f, 100f);
        assertEquals(0, adapter.clickCount(0));
        assertEquals(1, adapter.clickCount(1));
        assertEquals(View.VISIBLE, culledCard.getVisibility());

        // Hover over the same overlapping region -> MUST hover card 1, NEVER culled card 0.
        final long now = SystemClock.uptimeMillis();
        final MotionEvent hover =
                MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, 60f, 100f, 0);
        try {
            listView.dispatchHoverEvent(hover);
        } finally {
            hover.recycle();
        }
        assertEquals(0, adapter.hoverCount(0));
        assertTrue(adapter.hoverCount(1) > 0);
        assertEquals(View.VISIBLE, culledCard.getVisibility());
    }

    @Test
    public void culledCardExcludedFromAccessibilityTextSearchAndFocusables() {
        final ButtonCardAdapter adapter = new ButtonCardAdapter(mContext, 4, 120);
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);

        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        out.setVisible(pose.getPosition() != 0);
                    }
                });

        final View culledCard = listView.getChildAt(0);
        final View visibleCard = listView.getChildAt(1);
        assertNotNull(culledCard);
        assertNotNull(visibleCard);

        final ArrayList<View> a11yChildren = new ArrayList<>();
        listView.addChildrenForAccessibility(a11yChildren);
        for (int i = 0; i < a11yChildren.size(); i++) {
            assertFalse(
                    "Culled card or its descendant must not appear in addChildrenForAccessibility",
                    isSelfOrDescendant(culledCard, a11yChildren.get(i)));
        }
        assertTrue(containsSelfOrDescendant(a11yChildren, visibleCard));

        final ArrayList<View> textResults = new ArrayList<>();
        listView.findViewsWithText(textResults, "Action 0", View.FIND_VIEWS_WITH_TEXT);
        assertTrue(textResults.isEmpty());

        final ArrayList<View> visibleTextResults = new ArrayList<>();
        listView.findViewsWithText(visibleTextResults, "Action 1", View.FIND_VIEWS_WITH_TEXT);
        assertFalse(visibleTextResults.isEmpty());

        final ArrayList<View> focusables = new ArrayList<>();
        listView.addFocusables(focusables, View.FOCUS_FORWARD, View.FOCUSABLES_ALL);
        for (int i = 0; i < focusables.size(); i++) {
            assertFalse(
                    "Culled card or its focusable button must not appear in addFocusables",
                    isSelfOrDescendant(culledCard, focusables.get(i)));
        }
        assertTrue(containsSelfOrDescendant(focusables, visibleCard));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void drawMotionOverlayClipsToRoundedOutlineAndLeavesTransparentCornersClean() {
        // 1. Custom rounded ViewOutlineProvider uses drawRoundRect with exact corner radius.
        final BaseAdapter outlineAdapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 2;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final View card = new View(mContext);
                        card.setBackgroundColor(Color.WHITE);
                        card.setOutlineProvider(
                                new ViewOutlineProvider() {
                                    @Override
                                    public void getOutline(final View view, final Outline outline) {
                                        outline.setRoundRect(
                                                0, 0, view.getWidth(), view.getHeight(), 24f);
                                    }
                                });
                        card.setClipToOutline(true);
                        card.setLayoutParams(new ViewGroup.LayoutParams(120, 120));
                        return card;
                    }
                };
        final ListView<BaseAdapter> outlineList =
                createHorizontalListView(outlineAdapter, 240, 120);
        outlineList.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        out.setDimAlpha(0.5f);
                        out.setSpecularIntensity(0.25f);
                    }
                });

        final Bitmap outlineBitmap = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888);
        final RecordingRoundRectCanvas spyCanvas = new RecordingRoundRectCanvas(outlineBitmap);
        outlineList.draw(spyCanvas);
        outlineBitmap.recycle();
        assertTrue(
                "Expected drawRoundRect for rounded outline overlay",
                spyCanvas.mRoundRectCount > 0);
        assertEquals(24f, spyCanvas.mLastRadiusX, 0.01f);
        assertEquals(24f, spyCanvas.mLastRadiusY, 0.01f);

        // 2. Rounded GradientDrawable card: pixels outside rounded corners stay 100% transparent
        // (zero dark square or white specular corner ear), while interior dims cleanly.
        final BaseAdapter roundedDrawableAdapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 1;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final View card = new View(mContext);
                        final GradientDrawable bg = new GradientDrawable();
                        bg.setColor(Color.WHITE);
                        bg.setCornerRadius(32f);
                        card.setBackground(bg);
                        card.setLayoutParams(new ViewGroup.LayoutParams(120, 120));
                        return card;
                    }
                };
        final ListView<BaseAdapter> roundedList =
                createHorizontalListView(roundedDrawableAdapter, 120, 120);
        roundedList.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        out.setDimAlpha(0.5f);
                        out.setSpecularIntensity(0.2f);
                    }
                });
        final Bitmap roundedBitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
        roundedList.draw(new Canvas(roundedBitmap));
        assertEquals(
                "Corner outside rounded Drawable must remain fully transparent",
                Color.TRANSPARENT,
                roundedBitmap.getPixel(2, 2));
        assertEquals(
                "Opposite corner outside rounded Drawable must remain fully transparent",
                Color.TRANSPARENT,
                roundedBitmap.getPixel(117, 117));
        final int centerPixel = roundedBitmap.getPixel(60, 60);
        assertEquals(255, Color.alpha(centerPixel));
        assertTrue("Center of white card must be dimmed", Color.red(centerPixel) < 220);
        roundedBitmap.recycle();

        // 3. Card with null background & transparent outer padding around an inner white square:
        // outer transparent margin MUST remain 100% transparent (zero dark square box!).
        final BaseAdapter nullBgAdapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 1;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final FrameLayout container = new FrameLayout(mContext);
                        container.setBackground(null);
                        container.setPadding(24, 24, 24, 24);
                        final View inner = new View(mContext);
                        inner.setBackgroundColor(Color.WHITE);
                        container.addView(
                                inner,
                                new FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT));
                        container.setLayoutParams(new ViewGroup.LayoutParams(120, 120));
                        return container;
                    }
                };
        final ListView<BaseAdapter> nullBgList = createHorizontalListView(nullBgAdapter, 120, 120);
        nullBgList.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        out.setDimAlpha(0.5f);
                        out.setSpecularIntensity(0.25f);
                    }
                });
        final Bitmap nullBgBitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
        nullBgList.draw(new Canvas(nullBgBitmap));
        assertEquals(
                "Transparent margin of null-background card must have zero dark square",
                Color.TRANSPARENT,
                nullBgBitmap.getPixel(4, 4));
        assertEquals(
                "Bottom-right transparent margin must have zero dark square",
                Color.TRANSPARENT,
                nullBgBitmap.getPixel(115, 115));
        final int innerPixel = nullBgBitmap.getPixel(60, 60);
        assertEquals(255, Color.alpha(innerPixel));
        assertTrue("Inner card content must still be dimmed", Color.red(innerPixel) < 220);
        nullBgBitmap.recycle();
    }

    @Test
    public void onAttachedToWindowReappliesItemMotionPolicyAfterDetachAndReattach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final ListView<BaseAdapter> listView = new HorizontalListView(activity);
        listView.setAdapter(new ButtonCardAdapter(activity, 5, 100));
        root.addView(listView, new FrameLayout.LayoutParams(500, 240));
        layoutView(listView, 500, 240);
        shadowOf(Looper.getMainLooper()).idle();

        listView.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        final View edgeCard = listView.getChildAt(0);
        assertNotNull(edgeCard);
        assertTrue(Math.abs(edgeCard.getRotationY()) > 10f);

        // Simulate reset to flat 2D (as happens on detach) while children remain attached,
        // then invoke onAttachedToWindow() -> MUST immediately re-apply 3D transforms!
        ItemMotionPolicy.resetTransformProperties(edgeCard);
        assertEquals(0f, edgeCard.getRotationY(), 0.001f);
        listView.onAttachedToWindow();
        assertTrue(
                "onAttachedToWindow must re-apply ItemMotionPolicy to existing children",
                Math.abs(edgeCard.getRotationY()) > 10f);

        // Full remove/re-add lifecycle also restores 3D transforms cleanly.
        root.removeView(listView);
        root.addView(listView, new FrameLayout.LayoutParams(500, 240));
        layoutView(listView, 500, 240);
        shadowOf(Looper.getMainLooper()).idle();
        final View reattachedEdge = listView.getChildAt(0);
        assertNotNull(reattachedEdge);
        assertTrue(Math.abs(reattachedEdge.getRotationY()) > 10f);
    }

    @Test
    public void evaluateRawWithContextReceivesRtlAndDisplayDensity() {
        final ListView<BaseAdapter> listView =
                createHorizontalListView(new ButtonCardAdapter(mContext, 3, 120), 360, 200);
        final AtomicBoolean recordedReversed = new AtomicBoolean(false);
        final AtomicReference<Float> recordedDensity = new AtomicReference<>(0f);

        final ContextAwareSpatialPolicy policy =
                new ContextAwareSpatialPolicy(recordedReversed, recordedDensity);
        listView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layoutView(listView, 360, 200);
        listView.setItemMotionPolicy(policy);
        assertFalse(recordedReversed.get());
        assertEquals(ItemMotionPose.displayDensity(listView), recordedDensity.get(), 0.001f);

        // RTL with useLogicalDirection=false keeps physical LTR layout -> axisReversed == false.
        listView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layoutView(listView, 360, 200);
        assertEquals(View.LAYOUT_DIRECTION_RTL, listView.getLayoutDirection());
        listView.refreshItemMotion();
        assertFalse(recordedReversed.get());
        assertEquals(ItemMotionPose.displayDensity(listView), recordedDensity.get(), 0.001f);

        // RTL with useLogicalDirection=true mirrors layout -> axisReversed == true.
        listView.setUseLogicalDirection(true);
        layoutView(listView, 360, 200);
        listView.refreshItemMotion();
        assertTrue(recordedReversed.get());
        assertEquals(ItemMotionPose.displayDensity(listView), recordedDensity.get(), 0.001f);

        // Adding reverseLayout=true under logical RTL cancels mirroring -> axisReversed == false.
        listView.setReverseLayout(true);
        layoutView(listView, 360, 200);
        listView.refreshItemMotion();
        assertFalse(recordedReversed.get());

        // Switching to LTR while reverseLayout=true keeps axisReversed == true.
        listView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layoutView(listView, 360, 200);
        listView.refreshItemMotion();
        assertTrue(recordedReversed.get());
    }

    @Test
    public void removeViewInAdapterViewRemovesChildBeforeCardDeckCallbackAndResyncsMotionCount() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(4);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final View frontCard = listView.getChildAt(0);
        assertNotNull(frontCard);
        final AtomicBoolean parentWasNullInCallback = new AtomicBoolean(false);
        final AtomicInteger childCountInCallback = new AtomicInteger(-1);
        controller.setOnCardDismissedListener((position, itemId, direction) -> {
            parentWasNullInCallback.set(frontCard.getParent() == null);
            childCountInCallback.set(listView.getChildCount());
        });

        final int countBefore = listView.getChildCount();
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        assertTrue(controller.isAnimating());

        // Removing the dismissing child mid-flight must detach it BEFORE onHostChildRemoved runs.
        listView.removeViewInAdapterView(frontCard);
        assertTrue(parentWasNullInCallback.get());
        assertEquals(countBefore - 1, childCountInCallback.get());
        assertEquals(countBefore - 1, listView.getChildCount());
        controller.detach();
    }

    @Test
    public void motionPolicyOptsOutOfLinearSubpixelAndDragPredictionOffsets() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final ListView<BaseAdapter> listView = new HorizontalListView(activity);
        listView.setTouchPredictionEnabled(true);
        listView.setAdapter(new ButtonCardAdapter(activity, 20, 120));
        root.addView(listView, new FrameLayout.LayoutParams(480, 240));
        layoutView(listView, 480, 240);
        shadowOf(Looper.getMainLooper()).idle();

        listView.setItemMotionPolicy(CardTransformPresets.bookFlip());
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 300f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 8L, 260f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 16L, 210f, 120f);
        layoutView(listView, 480, 240);

        final AbstractAdapterView<?, ?> host = listView;
        assertEquals(0f, host.mFramePipeline.subpixelOffset(), 0.0001f);
        assertEquals(0f, host.mFramePipeline.dragPredictionOffset(), 0.0001f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 24L, 210f, 120f);
    }

    @Test
    public void cardDeckReentrantDismissFromDetachCannotRetainLeases() {
        final AbstractAdapterView<?, ?> host = createStackedDeckHost(4);
        final CardDeckTouchController deck = new CardDeckTouchController();
        deck.attach(host);
        assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        final AtomicBoolean accepted = new AtomicBoolean();
        deck.setOnSwipeProgressListener((position, x, y, dir) ->
                accepted.set(deck.dismiss(CardDeckTouchController.SwipeDirection.LEFT)));
        deck.close();
        assertFalse(accepted.get());
        assertFalse(deck.isAnimating());
        for (int i = 0; i < host.getChildCount(); i++) {
            assertEquals(
                    ChildTransformArbiter.OWNER_NONE,
                    host.mTransformArbiter.activeLeaseOwner(host.getChildAt(i)));
        }
    }

    @Test
    public void cardDeckReentrantReplacementLeavesOnlyOneHostRegistration() {
        final AbstractAdapterView<?, ?> host = createStackedDeckHost(4);
        final CardDeckTouchController first = new CardDeckTouchController();
        final CardDeckTouchController superseded = new CardDeckTouchController();
        final CardDeckTouchController last = new CardDeckTouchController();
        first.attach(host);
        assertTrue(first.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        first.setOnSwipeProgressListener((position, x, y, dir) -> last.attach(host));
        superseded.attach(host);
        assertFalse(first.isAttached());
        assertFalse(superseded.isAttached());
        assertTrue(last.isAttached());
        assertEquals(last, host.mCardDeckController);
        last.close();
        assertFalse(host.extensions().hasCapability(CollectionHostExtension.CAP_HOST_A11Y));
    }

    @Test
    public void cardDeckReentrantAttachPreservesTheNewestHost() {
        final AbstractAdapterView<?, ?> original = createStackedDeckHost(4);
        final AbstractAdapterView<?, ?> superseded = createStackedDeckHost(4);
        final AbstractAdapterView<?, ?> last = createStackedDeckHost(4);
        try (final CardDeckTouchController deck = new CardDeckTouchController()) {
            deck.attach(original);
            assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
            deck.setOnSwipeProgressListener((position, x, y, dir) -> deck.attach(last));
            deck.attach(superseded);
            assertEquals(deck, last.mCardDeckController);
            assertFalse(original.extensions().hasCapability(CollectionHostExtension.CAP_HOST_A11Y));
            assertFalse(
                    superseded.extensions().hasCapability(CollectionHostExtension.CAP_HOST_A11Y));
        }
        assertFalse(last.extensions().hasCapability(CollectionHostExtension.CAP_HOST_A11Y));
    }

    @Test
    public void cardDeckReentrantUndoDoesNotScrollTheNewHost() {
        final AbstractAdapterView<?, ?> original = createStackedDeckHost(4);
        final AbstractAdapterView<?, ?> next = createStackedDeckHost(4);
        try (final CardDeckTouchController deck = new CardDeckTouchController()) {
            deck.attach(original);
            assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
            advanceControllerAnimations(deck);
            deck.setOnCardUndoListener((position, id, dir) -> deck.attach(next));
            assertNotNull(deck.undoLastDismiss());
            assertEquals(deck, next.mCardDeckController);
            assertFalse(next.sceneLayout().mRequests.hasPendingReveal());
        }
    }

    @Test
    public void cardDeckReentrantDismissDoesNotForwardFocusToTheNewHost() {
        final AbstractAdapterView<?, ?> original = createStackedDeckHost(4);
        final AbstractAdapterView<?, ?> next = createStackedDeckHost(4);
        try (final CardDeckTouchController deck = new CardDeckTouchController()) {
            deck.attach(original);
            assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
            deck.setOnCardDismissedListener((position, id, dir) -> deck.attach(next));
            assertFalse(deck.bringToFront(2));
            assertEquals(deck, next.mCardDeckController);
            assertFalse(next.sceneLayout().mRequests.hasPendingReveal());
        }
    }

    @Test
    public void cardDeckPassesChildButtonTapsAndRespectsRequestDisallowIntercept() {
        final ButtonCardAdapter adapter = new ButtonCardAdapter(mContext, 4, 200);
        final ListView<BaseAdapter> listView = createStackedDeckHostWithAdapter(adapter);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        // 1. Tap on a Button inside the frontmost card passes through cleanly.
        dispatchTap(listView, 100f, 100f);
        assertEquals(1, adapter.clickCount(0));
        assertFalse(controller.isDragging());
        assertEquals(0f, listView.getChildAt(0).getTranslationX(), 0.01f);

        // 2. Child calling requestDisallowInterceptTouchEvent(true) prevents ripping the card.
        final DisallowingSliderAdapter sliderAdapter = new DisallowingSliderAdapter(mContext, 4);
        final ListView<BaseAdapter> sliderDeck = createStackedDeckHostWithAdapter(sliderAdapter);
        final CardDeckTouchController sliderController = new CardDeckTouchController();
        sliderController.attach(sliderDeck);

        final View frontCard = sliderDeck.getChildAt(0);
        assertNotNull(frontCard);
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(sliderDeck, MotionEvent.ACTION_DOWN, t0, t0, 100f, 100f);
        dispatchTouch(sliderDeck, MotionEvent.ACTION_MOVE, t0, t0 + 16L, 180f, 100f);
        dispatchTouch(sliderDeck, MotionEvent.ACTION_MOVE, t0, t0 + 32L, 230f, 100f);
        assertFalse(sliderController.isDragging());
        assertEquals(0f, frontCard.getTranslationX(), 0.01f);
        assertTrue(sliderAdapter.mMoveCount > 0);
        dispatchTouch(sliderDeck, MotionEvent.ACTION_UP, t0, t0 + 48L, 230f, 100f);
        assertFalse(sliderController.isAnimating());

        controller.detach();
        sliderController.detach();
    }

    @Test
    public void cardDeckAllowsPassthroughInDisallowedDragDirections() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(4);
        final CardDeckTouchController controller = new CardDeckTouchController();
        // Horizontal-only deck: vertical swipes MUST pass through!
        controller.setAllowedDirections(true, true, false, false);
        controller.attach(listView);

        final View frontCard = listView.getChildAt(0);
        assertNotNull(frontCard);
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 20L, 102f, 200f);
        assertFalse(
                "Vertical drag must pass through in horizontal-only deck", controller.isDragging());
        assertEquals(0f, frontCard.getTranslationY(), 0.01f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 40L, 102f, 200f);

        // Right-only deck: left swipe MUST also pass through!
        controller.setAllowedDirections(false, true, false, false);
        final long t1 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t1, t1, 120f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 20L, 40f, 120f);
        assertFalse("Left drag must pass through in right-only deck", controller.isDragging());
        assertEquals(0f, frontCard.getTranslationX(), 0.01f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t1, t1 + 40L, 40f, 120f);

        controller.detach();
    }

    @Test
    public void cardDeckMultiTouchPointerUpHandoffPreservesDragWithZeroJump() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(4);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final View frontCard = listView.getChildAt(0);
        assertNotNull(frontCard);
        final long t0 = SystemClock.uptimeMillis();
        // Pointer 0 down at (100, 120) and drags +50x, +10y -> (150, 130).
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 16L, 150f, 130f);
        assertTrue(controller.isDragging());
        assertEquals(50f, frontCard.getTranslationX(), 0.01f);
        assertEquals(10f, frontCard.getTranslationY(), 0.01f);

        // Pointer 1 touches down at (220, 180).
        dispatchMultiTouch(
                listView,
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                t0,
                t0 + 24L,
                new int[] {0, 1},
                new float[] {150f, 220f},
                new float[] {130f, 180f});
        assertTrue(controller.isDragging());

        // Pointer 0 lifts while Pointer 1 remains down -> handoff to Pointer 1 with ZERO jump!
        dispatchMultiTouch(
                listView,
                MotionEvent.ACTION_POINTER_UP | (0 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                t0,
                t0 + 32L,
                new int[] {0, 1},
                new float[] {150f, 220f},
                new float[] {130f, 180f});
        assertTrue("Drag must remain active on remaining pointer", controller.isDragging());
        assertEquals(50f, frontCard.getTranslationX(), 0.01f);
        assertEquals(10f, frontCard.getTranslationY(), 0.01f);

        // Pointer 1 moves +20px right to (240, 180) -> card smoothly moves to translationX = 70f!
        dispatchMultiTouch(
                listView,
                MotionEvent.ACTION_MOVE,
                t0,
                t0 + 48L,
                new int[] {1},
                new float[] {240f},
                new float[] {180f});
        assertTrue(controller.isDragging());
        assertEquals(70f, frontCard.getTranslationX(), 0.01f);
        assertEquals(10f, frontCard.getTranslationY(), 0.01f);

        // Pointer 1 lifts -> settles cleanly without orphan moves.
        dispatchMultiTouch(
                listView,
                MotionEvent.ACTION_UP,
                t0,
                t0 + 200L,
                new int[] {1},
                new float[] {240f},
                new float[] {180f});
        assertFalse(controller.isDragging());
        controller.detach();
    }

    @Test
    public void cardDeckUndoFromEmptyDeckInvokesListenerBeforeScrollAndCentersCard() {
        final MutableCardAdapter adapter = new MutableCardAdapter(mContext, 1, 200);
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);
        listView.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final List<String> events = new ArrayList<>();
        controller.setOnCardDismissedListener((position, itemId, direction) -> {
            events.add("dismiss:" + position);
            adapter.removeAt(position);
        });
        controller.setOnCardUndoListener((position, itemId, previousDirection) -> {
            events.add("undo_before_count=" + listView.getCount());
            adapter.insertAt(position, (int) itemId);
        });

        // Dismiss the single remaining card -> adapter count drops to 0.
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceControllerAnimations(controller);
        layoutView(listView, 480, 240);
        assertEquals(0, listView.getCount());
        assertEquals(0, listView.getChildCount());
        assertTrue(controller.canUndo());

        // Undo from count == 0: listener MUST re-insert BEFORE scrollToPositionWithOffset runs!
        assertNotNull(controller.undoLastDismiss());
        assertEquals(1, listView.getCount());
        assertEquals("undo_before_count=0", events.get(1));
        layoutView(listView, 480, 240);
        assertEquals(1, listView.getChildCount());
        controller.detach();

        // Multi-card deck: bringToFront(2) and undoLastDismiss() center item 2 at [140, 340]
        // (centerDistancePx == 0, alpha == 1f, NOT in p < 0 peel branch!).
        final MutableCardAdapter multiAdapter = new MutableCardAdapter(mContext, 5, 200);
        final ListView<BaseAdapter> deckView = createHorizontalListView(multiAdapter, 480, 240);
        deckView.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        final CardDeckTouchController deckController = new CardDeckTouchController();
        deckController.attach(deckView);

        assertTrue(deckController.bringToFront(2));
        layoutView(deckView, 480, 240);
        final View centeredCard = deckView.sceneLayout().getViewForPosition(2);
        assertNotNull(centeredCard);
        assertEquals(140, centeredCard.getLeft());
        assertEquals(340, centeredCard.getRight());
        assertEquals(1f, centeredCard.getAlpha(), 0.01f);
        assertEquals(0f, centeredCard.getRotation(), 0.01f);
        deckController.detach();
    }

    @Test
    public void cardDeckCommitDismissDoesNotFlashCardBackBeforeAdapterLayout() {
        // Case 1: Deferred adapter update (e.g. async state/diff): dismissed card remains attached
        // until the adapter updates, and MUST stay parked off-screen at alpha == 0 and culled even
        // if refreshItemMotion() runs before the adapter removes the row.
        final MutableCardAdapter deferredAdapter = new MutableCardAdapter(mContext, 4, 200);
        final ListView<BaseAdapter> deferredList =
                createStackedDeckHostWithAdapter(deferredAdapter);
        final CardDeckTouchController deferredController = new CardDeckTouchController();
        deferredController.attach(deferredList);

        final View parkedCard = deferredList.getChildAt(0);
        assertNotNull(parkedCard);
        final AtomicInteger pendingRemovePosition = new AtomicInteger(-1);
        deferredController.setOnCardDismissedListener(
                (position, itemId, direction) -> pendingRemovePosition.set(position));

        assertTrue(deferredController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceControllerAnimations(deferredController);

        assertEquals(0, pendingRemovePosition.get());
        assertEquals(deferredList, parkedCard.getParent());
        assertEquals(0f, parkedCard.getAlpha(), 0.001f);
        assertTrue(parkedCard.getTranslationX() >= 200f);
        assertTrue(
                ((AbstractAdapterView<?, ?>) deferredList)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(parkedCard));

        // Explicit refreshItemMotion() before adapter update must keep the dismissed card parked.
        deferredList.refreshItemMotion();
        assertEquals(0f, parkedCard.getAlpha(), 0.001f);
        assertTrue(parkedCard.getTranslationX() >= 200f);
        assertTrue(
                ((AbstractAdapterView<?, ?>) deferredList)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(parkedCard));

        deferredAdapter.removeAt(pendingRemovePosition.get());
        layoutView(deferredList, 480, 240);
        assertEquals(3, deferredList.getCount());
        final View deferredNewFront = deferredList.getChildAt(0);
        assertNotNull(deferredNewFront);
        assertEquals(1f, deferredNewFront.getAlpha(), 0.001f);
        assertEquals(0f, deferredNewFront.getTranslationX(), 0.001f);
        deferredController.detach();

        // Case 2: Synchronous adapter mutation inside onCardDismissed: card is already invisible
        // when the callback fires, immediately detached from host on notifyDataSetChanged, and
        // never flashes back before the next layout pass.
        final MutableCardAdapter adapter = new MutableCardAdapter(mContext, 4, 200);
        final ListView<BaseAdapter> listView = createStackedDeckHostWithAdapter(adapter);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final View dismissedView = listView.getChildAt(0);
        assertNotNull(dismissedView);
        final AtomicReference<Float> alphaAtCallback = new AtomicReference<>(-1f);
        final AtomicReference<Float> txAtCallback = new AtomicReference<>(0f);
        final AtomicBoolean postRemoveHiddenOrDetached = new AtomicBoolean(false);
        controller.setOnCardDismissedListener((position, itemId, direction) -> {
            alphaAtCallback.set(dismissedView.getAlpha());
            txAtCallback.set(dismissedView.getTranslationX());
            adapter.removeAt(position);
            postRemoveHiddenOrDetached.set(
                    dismissedView.getParent() == null || dismissedView.getAlpha() == 0f);
        });

        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceControllerAnimations(controller);

        assertEquals(0f, alphaAtCallback.get(), 0.001f);
        assertTrue(txAtCallback.get() >= 200f);
        assertTrue(
                "Dismissed view must be detached or parked at alpha == 0 right after removeAt",
                postRemoveHiddenOrDetached.get());

        // After the adapter-driven layout runs, the new front card is crisp at (0, 0), alpha == 1.
        layoutView(listView, 480, 240);
        assertEquals(3, listView.getCount());
        final View newFront = listView.getChildAt(0);
        assertNotNull(newFront);
        assertEquals("Deck 1", ((TextView) ((ViewGroup) newFront).getChildAt(0)).getText());
        assertEquals(1f, newFront.getAlpha(), 0.001f);
        assertEquals(0f, newFront.getTranslationX(), 0.001f);
        controller.detach();
    }

    @Test
    public void cardDeckUnderlyingCardInterpolatesSmoothlyFromSavedBaseScale() {
        final ListView<BaseAdapter> listView =
                createHorizontalListView(new ButtonCardAdapter(mContext, 4, 200), 480, 240);
        // Set pos == 1 base scale to 0.84f (distinct from 1f - 0.06f = 0.94f!).
        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        final int pos = pose.getPosition();
                        out.setZOrder(10f - pos);
                        if (pos == 1) {
                            out.setTranslationX(-200f);
                            out.setScaleX(0.84f);
                            out.setScaleY(0.84f);
                        }
                    }
                });

        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.setDismissThresholdFraction(0.5f); // 100px threshold on 200px card
        controller.setUnderlyingScaleStep(0.06f);
        controller.attach(listView);

        final View underlying = listView.getChildAt(1);
        assertNotNull(underlying);
        assertEquals(0.84f, underlying.getScaleX(), 0.001f);

        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        // Drag 25px -> progress = 0.25 -> expected scale = 0.84 + 0.06 * 0.25 = 0.855 (zero pop!).
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 16L, 125f, 120f);
        assertEquals(0.855f, underlying.getScaleX(), 0.002f);
        assertEquals(0.855f, underlying.getScaleY(), 0.002f);

        // Drag 100px -> progress = 1.0 -> expected scale = min(1f, 0.84 + 0.06) = 0.90f.
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 32L, 200f, 120f);
        assertEquals(0.90f, underlying.getScaleX(), 0.002f);
        assertEquals(0.90f, underlying.getScaleY(), 0.002f);

        dispatchTouch(listView, MotionEvent.ACTION_CANCEL, t0, t0 + 48L, 200f, 120f);
        controller.detach();
    }

    @Test
    public void cardDeckReverseFlickCancelsDismissAndStationaryUpPreservesFlingVelocity() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(5);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.setDismissThresholdFraction(0.38f); // 76px on 200px card
        controller.attach(listView);

        final List<CardDeckTouchController.SwipeDirection> dismissed = new ArrayList<>();
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissed.add(dir));

        // 1. Reverse flick: drag right past threshold (+120px) then flick strongly backward LEFT
        // to +90px (still > 76px threshold, but vx = -3000 px/s!) -> MUST snap back, NOT dismiss!
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 30L, 220f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 40L, 190f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 48L, 190f, 120f);
        advanceControllerAnimations(controller);
        assertTrue("Strong backward flick must cancel accidental dismiss", dismissed.isEmpty());

        // 2. Stationary ACTION_UP 8ms after fast LEFT throw (< 76px displacement):
        // MUST preserve fling velocity and commit LEFT!
        final long t1 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t1, t1, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 10L, 80f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 20L, 60f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t1, t1 + 28L, 60f, 120f);
        advanceControllerAnimations(controller);
        assertEquals(1, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, dismissed.get(0));

        controller.detach();
    }

    @Test
    public void releaseAfterHoldingAShortFlickDiscardsTheStaleTrackerVelocity() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(4);
        try (final CardDeckTouchController controller = new CardDeckTouchController()) {
            controller.attach(listView);
            controller.setDismissVelocityThresholdPxPerSecond(800f);
            final long down = SystemClock.uptimeMillis();
            dispatchTouch(listView, MotionEvent.ACTION_DOWN, down, down, 100f, 120f);
            dispatchTouch(listView, MotionEvent.ACTION_MOVE, down, down + 10L, 80f, 120f);
            dispatchTouch(listView, MotionEvent.ACTION_MOVE, down, down + 20L, 60f, 120f);
            assertTrue(controller.isDragging());
            dispatchTouch(listView, MotionEvent.ACTION_UP, down, down + 320L, 60f, 120f);
            advanceControllerAnimations(controller);
            assertEquals(0, controller.getDismissedCount());
            assertEquals(0f, listView.getChildAt(0).getTranslationX(), 0.01f);
        }
    }

    @Test
    public void cardDeckCatchesMidAirCardDuringSnapBackAndSurvivesConcurrentRequestLayout() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(4);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final View frontCard = listView.getChildAt(0);
        final View underlyingCard = listView.getChildAt(1);
        assertNotNull(frontCard);
        assertNotNull(underlyingCard);

        // 1. Concurrent requestLayout() + refreshItemMotion() during active drag preserves drag!
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 50L, 160f, 110f);
        assertTrue(controller.isDragging());
        assertEquals(60f, frontCard.getTranslationX(), 0.01f);
        final float dragRotation = frontCard.getRotation();
        final float dragUnderlyingScale = underlyingCard.getScaleX();
        assertTrue(dragRotation > 1f);
        assertTrue(dragUnderlyingScale > 0.92f);

        listView.requestLayout();
        layoutView(listView, 480, 240);
        listView.refreshItemMotion();
        assertTrue(controller.isDragging());
        assertEquals(60f, frontCard.getTranslationX(), 0.01f);
        assertEquals(-10f, frontCard.getTranslationY(), 0.01f);
        assertEquals(dragRotation, frontCard.getRotation(), 0.01f);
        assertEquals(dragUnderlyingScale, underlyingCard.getScaleX(), 0.002f);

        // 2. Release stationary -> enters SNAPPING_BACK. Catch mid-air at its current visual pos!
        final boolean wasPaused = ShadowChoreographer.isPaused();
        final Duration previousFrameDelay = ShadowChoreographer.getFrameDelay();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        try {
            dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 250L, 160f, 110f);
            dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 300L, 160f, 110f);
            assertTrue(controller.isAnimating());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            final float midAirTx = frontCard.getTranslationX();
            assertTrue("Card should still be mid-air during snap-back", midAirTx > 10f);

            // Touch down directly on the mid-air card's visual right side (beyond original [0,
            // 200]!).
            final long t1 = SystemClock.uptimeMillis();
            final float catchX = midAirTx + 185f;
            dispatchTouch(listView, MotionEvent.ACTION_DOWN, t1, t1, catchX, 110f);
            assertTrue("Mid-air tap must catch card into DRAGGING", controller.isDragging());
            assertEquals(
                    "Catching mid-air card must not teleport it back to 0",
                    midAirTx,
                    frontCard.getTranslationX(),
                    0.01f);

            // Dragging +15px further right continues smoothly from midAirTx.
            dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 16L, catchX + 15f, 110f);
            assertEquals(midAirTx + 15f, frontCard.getTranslationX(), 0.05f);

            dispatchTouch(listView, MotionEvent.ACTION_CANCEL, t1, t1 + 32L, catchX + 15f, 110f);
        } finally {
            ShadowChoreographer.setFrameDelay(previousFrameDelay);
            ShadowChoreographer.setPaused(wasPaused);
        }
        controller.detach();
    }

    private ListView<BaseAdapter> createHorizontalListView(
            final BaseAdapter adapter, final int widthPx, final int heightPx) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final ListView<BaseAdapter> listView = new HorizontalListView(activity);
        listView.setAdapter(adapter);
        root.addView(listView, new FrameLayout.LayoutParams(widthPx, heightPx));
        layoutView(listView, widthPx, heightPx);
        return listView;
    }

    private ListView<BaseAdapter> createStackedDeckHost(final int count) {
        return createStackedDeckHostWithAdapter(new ButtonCardAdapter(mContext, count, 200));
    }

    private ListView<BaseAdapter> createStackedDeckHostWithAdapter(final BaseAdapter adapter) {
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);
        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        final int pos = pose.getPosition();
                        out.setZOrder(10f - pos);
                        if (pos == 1) {
                            out.setTranslationX(-200f);
                            out.setScaleX(0.92f);
                            out.setScaleY(0.92f);
                        } else if (pos == 2) {
                            out.setTranslationX(-180f);
                            out.setScaleX(0.86f);
                            out.setScaleY(0.86f);
                        }
                    }
                });
        return listView;
    }

    private static void layoutView(final View view, final int widthPx, final int heightPx) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, widthPx, heightPx);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void advanceControllerAnimations(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        assertFalse(controller.isAnimating());
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(target, MotionEvent.ACTION_DOWN, downTime, downTime, x, y);
        dispatchTouch(target, MotionEvent.ACTION_UP, downTime, downTime + 40L, x, y);
        shadowOf(Looper.getMainLooper()).idle();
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

    private static void dispatchMultiTouch(
            final View target,
            final int action,
            final long downTime,
            final long eventTime,
            final int[] pointerIds,
            final float[] xs,
            final float[] ys) {
        final int count = pointerIds.length;
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = pointerIds[i];
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xs[i];
            coords[i].y = ys[i];
            coords[i].pressure = 1f;
            coords[i].size = 1f;
        }
        final MotionEvent event =
                MotionEvent.obtain(
                        downTime, eventTime, action, count, props, coords, 0, 0, 1f, 1f, 0, 0, 0,
                        0);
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

    private static boolean containsSelfOrDescendant(final List<View> views, final View ancestor) {
        for (int i = 0; i < views.size(); i++) {
            if (isSelfOrDescendant(ancestor, views.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static final class RecordingRoundRectCanvas extends Canvas {
        int mRoundRectCount;
        float mLastRadiusX;
        float mLastRadiusY;

        RecordingRoundRectCanvas(final Bitmap bitmap) {
            super(bitmap);
        }

        @Override
        public void drawRoundRect(
                final float left,
                final float top,
                final float right,
                final float bottom,
                final float rx,
                final float ry,
                @NonNull final Paint paint) {
            mRoundRectCount++;
            mLastRadiusX = rx;
            mLastRadiusY = ry;
            super.drawRoundRect(left, top, right, bottom, rx, ry, paint);
        }
    }

    private static final class ContextAwareSpatialPolicy
            implements SpatialMotionPolicy, MotionTransform3D.InternalSpatialEvaluator {
        private final AtomicBoolean mRecordedRtl;
        private final AtomicReference<Float> mRecordedDensity;

        ContextAwareSpatialPolicy(
                final AtomicBoolean recordedRtl, final AtomicReference<Float> recordedDensity) {
            mRecordedRtl = recordedRtl;
            mRecordedDensity = recordedDensity;
        }

        @Override
        public void evaluate(
                @NonNull final ItemMotionPose pose, @NonNull final MotionTransform3D out) {
            out.reset();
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
            out.reset();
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
            mRecordedRtl.set(rtl);
            mRecordedDensity.set(density);
            out.reset();
        }
    }

    private static final class HorizontalListView extends ListView<BaseAdapter> {
        HorizontalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, false, null, 0);
        }
    }

    private static final class ButtonCardAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mItemWidthPx;
        private final int[] mClicks;
        private final int[] mHovers;

        ButtonCardAdapter(final Context context, final int count, final int itemWidthPx) {
            mContext = context;
            mCount = count;
            mItemWidthPx = itemWidthPx;
            mClicks = new int[count];
            mHovers = new int[count];
        }

        int clickCount(final int position) {
            return mClicks[position];
        }

        int hoverCount(final int position) {
            return mHovers[position];
        }

        @Override
        public int getCount() {
            return mCount;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout container = new FrameLayout(mContext);
            container.setLayoutParams(new ViewGroup.LayoutParams(mItemWidthPx, 200));
            final Button button = new Button(mContext);
            button.setText("Action " + position);
            button.setFocusable(true);
            button.setOnClickListener(v -> mClicks[position]++);
            button.setOnHoverListener((v, event) -> {
                mHovers[position]++;
                return true;
            });
            container.addView(
                    button,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            return container;
        }
    }

    private static final class DisallowingSliderAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        int mMoveCount;

        DisallowingSliderAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout container = new FrameLayout(mContext);
            container.setLayoutParams(new ViewGroup.LayoutParams(200, 200));
            final View slider =
                    new View(mContext) {
                        @Override
                        public boolean onTouchEvent(final MotionEvent event) {
                            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                                if (getParent() != null) {
                                    getParent().requestDisallowInterceptTouchEvent(true);
                                }
                                return true;
                            }
                            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                                mMoveCount++;
                                return true;
                            }
                            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                                performClick();
                            }
                            return true;
                        }

                        @Override
                        public boolean performClick() {
                            return super.performClick();
                        }
                    };
            container.addView(
                    slider,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            return container;
        }
    }

    private static final class MutableCardAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mItemWidthPx;
        private final List<Integer> mIds = new ArrayList<>();

        MutableCardAdapter(final Context context, final int count, final int itemWidthPx) {
            mContext = context;
            mItemWidthPx = itemWidthPx;
            for (int i = 0; i < count; i++) {
                mIds.add(i);
            }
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
            final FrameLayout container =
                    convertView instanceof FrameLayout
                            ? (FrameLayout) convertView
                            : new FrameLayout(mContext);
            if (container.getChildCount() == 0) {
                container.addView(new TextView(mContext));
            }
            ((TextView) container.getChildAt(0)).setText("Deck " + mIds.get(position));
            container.setLayoutParams(new ViewGroup.LayoutParams(mItemWidthPx, 200));
            return container;
        }
    }
}
