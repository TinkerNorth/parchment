// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.snapposition.CenterSnapPosition;
import mobi.parchment.widget.adapterview.snapposition.EndSnapPosition;
import mobi.parchment.widget.adapterview.snapposition.OnScreenSnapPosition;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionInterface;
import mobi.parchment.widget.adapterview.snapposition.StartSnapPosition;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class CoreMotionSnapTouchHardeningTest {

    private Context mContext;
    private float mInitialDurationScale;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mInitialDurationScale = ValueAnimator.getDurationScale();
        setAnimatorScale(1f);
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @After
    public void tearDown() {
        setAnimatorScale(mInitialDurationScale);
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @Test
    public void depthBackdropLayer_computePhasePx_alwaysStrictlyBelowSpanAndNoNegativeZero() {
        // Negative scroll producing wrapped double = 200.0 - 1e-8, which rounds to 200.0f in
        // float32 and must clamp back to 0f so the result stays strictly in [0, span).
        final DepthBackdropLayer roundingLayer =
                new DepthBackdropLayer(1e-8f, 200f, 0xFF112233, 0xFF445566);
        final float clampedPhase = roundingLayer.computePhasePx(-1L, false);
        assertEquals(0f, clampedPhase, 0f);
        assertTrue(clampedPhase >= 0f && clampedPhase < roundingLayer.getPatternSpanPx());

        // Exact negative multiple must return +0.0f (never -0.0f).
        final DepthBackdropLayer exactLayer =
                new DepthBackdropLayer(0.5f, 200f, 0xFF112233, 0xFF445566);
        final float exactZero = exactLayer.computePhasePx(-400L, false);
        assertEquals(Float.floatToRawIntBits(0f), Float.floatToRawIntBits(exactZero));

        // Subnormal positive span still respects [0, span).
        final DepthBackdropLayer subnormalLayer =
                new DepthBackdropLayer(1f, Float.MIN_VALUE, 0xFF112233, 0xFF445566);
        final float subnormalPhase = subnormalLayer.computePhasePx(-1L, false);
        assertEquals(0f, subnormalPhase, 0f);
        assertTrue(subnormalPhase >= 0f && subnormalPhase < Float.MIN_VALUE);
    }

    @Test
    public void depthBackdropRenderer_drawWithTinySpan_terminatesBoundedWithoutInfiniteLoop() {
        final DepthBackdropLayer tinyFloat32Stall =
                new DepthBackdropLayer(0.5f, 1e-7f, 0xFF102030, 0xFF203040);
        final DepthBackdropLayer subnormalSpan =
                new DepthBackdropLayer(0.25f, Float.MIN_VALUE, 0xFF304050, 0xFF405060);
        final DepthBackdropRenderer renderer =
                new DepthBackdropRenderer(Arrays.asList(tinyFloat32Stall, subnormalSpan));

        final CountingCanvas canvas = new CountingCanvas();
        renderer.draw(canvas, 400, 800, 1234L, true, false);
        assertTrue(canvas.mRectCount > 0);
        assertTrue(canvas.mRectCount <= 4096 * 2 * 2);
        assertTrue(canvas.mMaxBottom >= 800f);

        // Huge viewport with 1px span is also bounded by the per-layer tile cap.
        final DepthBackdropRenderer hugeViewportRenderer =
                new DepthBackdropRenderer(
                        Collections.singletonList(
                                new DepthBackdropLayer(1f, 1f, 0xFF111111, 0xFF222222)));
        final CountingCanvas hugeCanvas = new CountingCanvas();
        hugeViewportRenderer.draw(hugeCanvas, 100, 200_000, 50L, true, false);
        assertTrue(hugeCanvas.mRectCount > 0);
        assertTrue(hugeCanvas.mRectCount <= 4096 * 2);
    }

    @Test
    public void depthBackdropRenderer_computeProjectedOffsetPx_noDoubleSpeedConsistentFallback() {
        final DepthBackdropLayer sky = new DepthBackdropLayer(0f, 200f, 0xFF102030, 0xFF152535);
        final DepthBackdropLayer shore = new DepthBackdropLayer(0.5f, 200f, 0xFF306090, 0xFF386898);
        final DepthBackdropRenderer renderer = new DepthBackdropRenderer(Arrays.asList(sky, shore));

        // Foreground travel [0, 1000] maps linearly onto background travel [0, 600] without
        // double-multiplying by layer speed (0.5f).
        assertEquals(
                0f, renderer.computeProjectedOffsetPx(1, 0L, 1400L, 1000L, 400, false), 0.001f);
        assertEquals(
                300f, renderer.computeProjectedOffsetPx(1, 500L, 1400L, 1000L, 400, false), 0.001f);
        assertEquals(
                600f,
                renderer.computeProjectedOffsetPx(1, 1000L, 1400L, 1000L, 400, false),
                0.001f);
        assertEquals(
                600f,
                renderer.computeProjectedOffsetPx(1, 2000L, 1400L, 1000L, 400, false),
                0.001f);

        // Fallback path (Long.MIN_VALUE and extreme negative overflow) uses the same unwrapped
        // background pixel units as the projection path (clamped to 0f, never wrapped phase).
        assertEquals(
                0f,
                renderer.computeProjectedOffsetPx(1, Long.MIN_VALUE, 1400L, 1000L, 400, false),
                0.001f);
        assertEquals(
                0f,
                renderer.computeProjectedOffsetPx(1, -Long.MAX_VALUE, 1400L, 1000L, 400, false),
                0.001f);

        // Underfill background (extent < viewport) matches between resolved and fallback paths.
        final float resolvedUnderfill =
                renderer.computeProjectedOffsetPx(1, 0L, 1400L, 200L, 400, false);
        final float fallbackUnderfill =
                renderer.computeProjectedOffsetPx(1, Long.MIN_VALUE, 1400L, 200L, 400, false);
        assertEquals(-100f, resolvedUnderfill, 0.001f);
        assertEquals(resolvedUnderfill, fallbackUnderfill, 0.001f);

        // Speed-0 fixed layer and reducedMotion still freeze at 0f.
        assertEquals(
                0f, renderer.computeProjectedOffsetPx(0, 500L, 1400L, 1000L, 400, false), 0.001f);
        assertEquals(
                0f, renderer.computeProjectedOffsetPx(1, 500L, 1400L, 1000L, 400, true), 0.001f);
    }

    @Test
    public void itemMotionPolicy_resetTransformProperties_preservesElevationRestoresCameraPivot() {
        final View view = new View(mContext);
        view.layout(0, 0, 120, 80);
        final float expectedDefaultCamera = ItemMotionPose.defaultCameraDistance(view);

        view.setElevation(8f);
        view.setTranslationX(12f);
        view.setTranslationY(-16f);
        view.setTranslationZ(6f);
        view.setScaleX(0.8f);
        view.setScaleY(0.9f);
        view.setRotation(15f);
        view.setRotationX(10f);
        view.setRotationY(-20f);
        view.setAlpha(0.5f);
        view.setCameraDistance(expectedDefaultCamera * 4f);
        view.setPivotX(0f);
        view.setPivotY(0f);

        ItemMotionPolicy.resetTransformProperties(view);

        assertEquals(8f, view.getElevation(), 0.001f);
        assertEquals(0f, view.getTranslationX(), 0.001f);
        assertEquals(0f, view.getTranslationY(), 0.001f);
        assertEquals(0f, view.getTranslationZ(), 0.001f);
        assertEquals(1f, view.getScaleX(), 0.001f);
        assertEquals(1f, view.getScaleY(), 0.001f);
        assertEquals(0f, view.getRotation(), 0.001f);
        assertEquals(0f, view.getRotationX(), 0.001f);
        assertEquals(0f, view.getRotationY(), 0.001f);
        assertEquals(1f, view.getAlpha(), 0.001f);
        assertEquals(expectedDefaultCamera, view.getCameraDistance(), 0.01f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertFalse(view.isPivotSet());
        } else {
            assertEquals(60f, view.getPivotX(), 0.01f);
            assertEquals(40f, view.getPivotY(), 0.01f);
        }
    }

    @Test
    public void cardTransformPresets_preserveBaselineElevationAndCoverFlowGuardsCameraDistance() {
        final ItemMotionPose activePose =
                new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false);
        final ItemMotionPose reducedPose =
                new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, true);

        final List<ItemMotionPolicy> presets =
                Arrays.asList(
                        CardTransformPresets.arcTable(600f, 20f),
                        CardTransformPresets.coverFlow(30f, 0.8f, 0.5f, 2f),
                        CardTransformPresets.stackedCards(3, 0.08f, 18f));
        for (final ItemMotionPolicy preset : presets) {
            final View card = new View(mContext);
            card.setElevation(12f);
            preset.apply(card, activePose);
            assertEquals(12f, card.getElevation(), 0.001f);
            preset.reset(card);
            assertEquals(12f, card.getElevation(), 0.001f);
        }

        // CoverFlow guards redundant setCameraDistance calls and restores default on reduced
        // motion and reset().
        final CameraDistanceCountingView view = new CameraDistanceCountingView(mContext);
        final float defaultCamera = ItemMotionPose.defaultCameraDistance(view);
        final ItemMotionPolicy coverFlow = CardTransformPresets.coverFlow(30f, 0.8f, 0.5f, 2f);

        coverFlow.apply(view, activePose);
        assertEquals(1, view.mSetCameraDistanceCount);
        assertTrue(view.getCameraDistance() > defaultCamera);

        coverFlow.apply(view, new ItemMotionPose(2, -80f, -0.4f, 1f, 400f, 0f, false, false));
        assertEquals(1, view.mSetCameraDistanceCount);

        coverFlow.apply(view, reducedPose);
        assertEquals(2, view.mSetCameraDistanceCount);
        assertEquals(defaultCamera, view.getCameraDistance(), 0.01f);

        coverFlow.apply(view, activePose);
        assertEquals(3, view.mSetCameraDistanceCount);

        coverFlow.reset(view);
        assertEquals(4, view.mSetCameraDistanceCount);
        assertEquals(defaultCamera, view.getCameraDistance(), 0.01f);
    }

    @Test
    public void arcTablePolicy_largeFiniteRadiusDoesNotOverflowToNaNOrInfinity() {
        final View view = new View(mContext);
        final ItemMotionPolicy hugeArc = CardTransformPresets.arcTable(1e20f, 18f);
        hugeArc.apply(view, new ItemMotionPose(0, 200f, 0.5f, 1f, 400f, 0f, false, false));
        assertTrue(Float.isFinite(view.getTranslationY()));
        assertTrue(view.getTranslationY() >= 0f);
        assertTrue(Float.isFinite(view.getRotation()));

        final ItemMotionPolicy maxArc = CardTransformPresets.arcTable(Float.MAX_VALUE, 18f);
        maxArc.apply(view, new ItemMotionPose(1, 1e38f, 1f, 1f, 400f, 0f, true, false));
        assertTrue(Float.isFinite(view.getTranslationX()));
        assertTrue(view.getTranslationX() >= 0f);
        assertTrue(Float.isFinite(view.getRotation()));
    }

    @Test
    public void stackedCardsPolicy_smoothTrailingAlphaAndMonotonicLeadingZOrder() {
        final ItemMotionPolicy stacked = CardTransformPresets.stackedCards(3, 0.08f, 18f);
        final View view = new View(mContext);

        // Trailing alpha fades continuously to 0f at progress=1f with no pop-out cliff.
        final float[] trailingProgress = {0f, 0.5f, 0.95f, 0.99f, 1f};
        final float[] trailingAlphas = new float[trailingProgress.length];
        for (int i = 0; i < trailingProgress.length; i++) {
            final float p = trailingProgress[i];
            stacked.apply(view, new ItemMotionPose(i, p * 200f, p, 1f, 400f, 0f, true, false));
            trailingAlphas[i] = view.getAlpha();
        }
        assertEquals(1f, trailingAlphas[0], 0.001f);
        assertTrue(trailingAlphas[0] > trailingAlphas[1]);
        assertTrue(trailingAlphas[1] > trailingAlphas[2]);
        assertTrue(trailingAlphas[2] > trailingAlphas[3]);
        assertTrue(trailingAlphas[3] > trailingAlphas[4]);
        assertEquals(0f, trailingAlphas[4], 0.001f);
        assertTrue(trailingAlphas[3] - trailingAlphas[4] < 0.05f);

        // Leading-half cards (progress < 0f) decrease strictly monotonically in Z relative to
        // focal center (progress == 0f) so they never z-fight.
        final float[] leadingProgress = {0f, -0.25f, -0.5f, -0.75f, -1f};
        final float[] leadingZ = new float[leadingProgress.length];
        for (int i = 0; i < leadingProgress.length; i++) {
            final float p = leadingProgress[i];
            stacked.apply(view, new ItemMotionPose(i, p * 200f, p, 1f, 400f, 0f, true, false));
            leadingZ[i] = view.getTranslationZ();
        }
        assertTrue(leadingZ[0] > leadingZ[1]);
        assertTrue(leadingZ[1] > leadingZ[2]);
        assertTrue(leadingZ[2] > leadingZ[3]);
        assertTrue(leadingZ[3] > leadingZ[4]);
        assertTrue(leadingZ[4] >= 0f);
    }

    @Test
    public void magneticSnapPolicy_selectCandidateTarget_capturesCompatibleSecondCandidate() {
        final MagneticSnapPolicy policy = new MagneticSnapPolicy(40, 1500f);

        // Positive fling: closer candidate (-10) opposes +600f velocity, while farther candidate
        // (+30) is velocity-compatible and inside 40px capture radius -> must capture +30.
        assertEquals(30, policy.selectCandidateTarget(5, -10, 30, 600f));
        assertEquals(30, policy.selectCandidateTarget(5, 30, -10, 600f));

        // Negative fling: closer candidate (+10) opposes -600f velocity, while farther candidate
        // (-30) is velocity-compatible and inside capture radius -> must capture -30.
        assertEquals(-30, policy.selectCandidateTarget(-5, 10, -30, -600f));
        assertEquals(-30, policy.selectCandidateTarget(-5, -30, 10, -600f));

        // Origin (0) is velocity-compatible when closer candidate opposes velocity.
        assertEquals(0, policy.selectCandidateTarget(-5, -10, 0, 600f));

        // Compatible second candidate outside capture radius still falls back to projectedOffset.
        assertEquals(5, policy.selectCandidateTarget(5, -10, 60, 600f));

        // Both candidates velocity-incompatible -> falls back to projectedOffset.
        assertEquals(5, policy.selectCandidateTarget(5, -10, -20, 600f));

        // At rest (0f velocity) -> picks closer candidate (-10) regardless of sign.
        assertEquals(-10, policy.selectCandidateTarget(5, -10, 30, 0f));
    }

    @Test
    public void signedSnapDisplacementsAndCandidateDistancesAgreeAtBothPaddedEdges() {
        for (final int padding : new int[] {0, 10}) {
            final PaddedHarness host = new PaddedHarness(mContext, 100, padding, padding, 25, 8);
            host.layout(0);
            final int start = padding;
            final int end = 100 - padding;
            final StartSnapPosition<View> leading = new StartSnapPosition<>();
            assertSnap(host, leading, 75, 100, start - 75);
            assertSnap(host, leading, start, start + 25, 0);
            assertSnap(host, leading, start - 10, start + 15, 10);
            final EndSnapPosition<View> trailing = new EndSnapPosition<>();
            assertSnap(host, trailing, end - 15, end + 10, -10);
            assertSnap(host, trailing, end - 25, end, 0);
            assertSnap(host, trailing, end - 35, end - 10, 10);
            final CenterSnapPosition<View> center = new CenterSnapPosition<>();
            assertSnap(host, center, 50, 100, -25);
            assertSnap(host, center, 25, 75, 0);
            assertSnap(host, center, 0, 50, 25);
            final OnScreenSnapPosition<View> reveal = new OnScreenSnapPosition<>();
            assertSnap(host, reveal, 90, end + 10, -10);
            assertSnap(host, reveal, end - 25, end, 0);
            assertSnap(host, reveal, start, start + 10, 0);
            assertSnap(host, reveal, -10, 10, start + 10);
        }
    }

    private static void assertSnap(
            final PaddedHarness host,
            final SnapPositionInterface<View> snap,
            final int left,
            final int right,
            final int expected) {
        final ListLayoutManager manager = host.mLayoutManager;
        final int size = manager.getSizeInsidePadding(host.mViewGroup);
        final View cell = new View(host.mViewGroup.getContext());
        cell.measure(
                View.MeasureSpec.makeMeasureSpec(right - left, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(20, View.MeasureSpec.EXACTLY));
        cell.layout(left, 0, right, 20);
        final List<View> cells = Collections.singletonList(cell);
        assertEquals(expected, snap.getUnboundedSnapToPixelDistance(manager, size, cell));
        assertEquals(expected, snap.getSnapToPixelDistance(manager, cells, size, cell));
        assertEquals(Math.abs(expected), snap.getCellDistanceFromSnapPosition(manager, size, cell));
        assertEquals(Math.abs(expected), snap.getCellSettleDistance(manager, cells, size, cell));
    }

    @Test
    public void onScreenSnapPosition_doesNotDoubleSubtractPaddingAndMatchesOversizedDisplacement() {
        final OnScreenSnapPosition<View> onScreen = new OnScreenSnapPosition<>();

        // 1. Padded viewport [60, 260] (width=320, padStart=60, padEnd=60 -> size=200).
        // Cell width=100 fits easily inside size=200, whereas broken actualSize = 200-60-60 = 80
        // wrongly treated it as oversized and snapped it away!
        final PaddedHarness padded = new PaddedHarness(mContext, 320, 60, 60, 100, 6);
        padded.layout(0);
        final int size = padded.mLayoutManager.getSizeInsidePadding(padded.mViewGroup);
        assertEquals(200, size);
        final View secondCell = padded.mLayoutManager.getViewForPosition(1);
        assertEquals(160, secondCell.getLeft());
        assertEquals(260, secondCell.getRight());
        assertEquals(
                0,
                onScreen.getUnboundedSnapToPixelDistance(padded.mLayoutManager, size, secondCell));
        assertEquals(
                0,
                onScreen.getCellDistanceFromSnapPosition(padded.mLayoutManager, size, secondCell));

        // 2. Oversized cell (400px > padded size 250px) agrees between snap distance and
        // displacement distance across aligned, straddling, and offset positions.
        final PaddedHarness oversized = new PaddedHarness(mContext, 300, 20, 30, 400, 3);
        oversized.layout(0);
        final int oversizedViewport =
                oversized.mLayoutManager.getSizeInsidePadding(oversized.mViewGroup);
        assertEquals(250, oversizedViewport);
        final View cell0 = oversized.mLayoutManager.getViewForPosition(0);
        assertEquals(20, cell0.getLeft());
        assertEquals(
                0,
                onScreen.getUnboundedSnapToPixelDistance(
                        oversized.mLayoutManager, oversizedViewport, cell0));
        assertEquals(
                0,
                onScreen.getCellDistanceFromSnapPosition(
                        oversized.mLayoutManager, oversizedViewport, cell0));

        // Scroll -50px so oversized cell straddles both viewport edges [-30, 370].
        oversized.layout(-50);
        assertEquals(-30, cell0.getLeft());
        final int straddleSnap =
                onScreen.getUnboundedSnapToPixelDistance(
                        oversized.mLayoutManager, oversizedViewport, cell0);
        final int straddleDist =
                onScreen.getCellDistanceFromSnapPosition(
                        oversized.mLayoutManager, oversizedViewport, cell0);
        assertEquals(50, straddleSnap);
        assertEquals(Math.abs(straddleSnap), straddleDist);

        // Scroll further (-150px) so cell0 is [-180, 220] and oversized cell1 enters at [220, 620].
        oversized.layout(-150);
        final View cell1 = oversized.mLayoutManager.getViewForPosition(1);
        assertThat(cell1).isNotNull();
        assertEquals(220, cell1.getLeft());
        final int shiftedSnap =
                onScreen.getUnboundedSnapToPixelDistance(
                        oversized.mLayoutManager, oversizedViewport, cell1);
        final int shiftedDist =
                onScreen.getCellDistanceFromSnapPosition(
                        oversized.mLayoutManager, oversizedViewport, cell1);
        assertEquals(-200, shiftedSnap);
        assertEquals(Math.abs(shiftedSnap), shiftedDist);
    }

    @Test
    public void onScreenSnapPosition_shortContentPreservesHostCenteringContract() {
        // View width=300, padLeft=10, padRight=70 -> sizeTotal=300.
        // Two 50px items (total=100 <= 300) stay centered across the host [100, 200],
        // preserving the contracted behavior verified by MenuNavigationTest and
        // CellDividerInstrumentedTest.
        final PaddedHarness shortAsym = new PaddedHarness(mContext, 300, 10, 70, 50, 2);
        shortAsym.layout(0);
        final View first = shortAsym.mLayoutManager.getViewForPosition(0);
        final View last = shortAsym.mLayoutManager.getViewForPosition(1);
        assertEquals(100, first.getLeft());
        assertEquals(200, last.getRight());
    }

    @Test
    public void reversingAScrollKeepsShortRowsCenteredOnAnOddWidthHost() {
        // Two 120 px rows fit the host but exceed the 221 px between the padding.
        for (final int itemWidth : new int[] {50, 120}) {
            final PaddedHarness host = new PaddedHarness(mContext, 301, 10, 70, itemWidth, 2);
            host.layout(0);
            final int start = host.mLayoutManager.getViewForPosition(0).getLeft();
            final int end = host.mLayoutManager.getViewForPosition(1).getRight();
            assertEquals(2 * itemWidth, end - start);
            assertEquals(1, Math.abs(start - (301 - end)));
            for (final int displacement : new int[] {20, -20, 0}) {
                host.layout(displacement);
                assertEquals(start, host.mLayoutManager.getViewForPosition(0).getLeft());
                assertEquals(end, host.mLayoutManager.getViewForPosition(1).getRight());
            }
        }
    }

    @Test
    public void childTouchGestureListener_onScrollWithNullE1_exceedsSlopAndTransitionsCleanly() {
        final ProbeVerticalListView listView = new ProbeVerticalListView(mContext);
        listView.setAdapter(new SimpleBoxAdapter(mContext, 20, 100));
        listView.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        listView.layout(0, 0, 300, 400);

        final ChildTouchGestureListener listener = listView.mGestureListener;
        final int slop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        final long now = SystemClock.uptimeMillis();

        // 1. Direct onScroll with e1 == null and no prior onDown: accumulates slop then scrolls.
        final MotionEvent move1 =
                MotionEvent.obtain(now, now + 4L, MotionEvent.ACTION_MOVE, 150f, 200f - 4f, 0);
        final MotionEvent move2 =
                MotionEvent.obtain(
                        now, now + 8L, MotionEvent.ACTION_MOVE, 150f, 200f - (slop + 12f), 0);
        final MotionEvent move3 =
                MotionEvent.obtain(
                        now, now + 12L, MotionEvent.ACTION_MOVE, 150f, 200f - (slop + 24f), 0);
        try {
            assertFalse(listener.onScroll(null, move1, 0f, 4f));
            assertEquals(AdapterAnimator.State.notMoving, listener.getState());

            assertTrue(listener.onScroll(null, move2, 0f, slop + 8f));
            assertEquals(AdapterAnimator.State.scrolling, listener.getState());
            assertTrue(listener.hasPendingScrollDisplacement());

            assertTrue(listener.onScroll(null, move3, 0f, 12f));
            assertEquals(AdapterAnimator.State.scrolling, listener.getState());
        } finally {
            move1.recycle();
            move2.recycle();
            move3.recycle();
        }
        listener.onUp();
        assertEquals(AdapterAnimator.State.notMoving, listener.getState());

        // 2. Cross-axis e1 == null drag is rejected and cleanly reset on onCancel().
        final MotionEvent horizMove =
                MotionEvent.obtain(
                        now + 20L,
                        now + 24L,
                        MotionEvent.ACTION_MOVE,
                        150f - (slop + 20f),
                        200f,
                        0);
        final MotionEvent nextVertMove =
                MotionEvent.obtain(
                        now + 40L,
                        now + 44L,
                        MotionEvent.ACTION_MOVE,
                        150f,
                        200f - (slop + 16f),
                        0);
        try {
            assertFalse(listener.onScroll(null, horizMove, slop + 20f, 0f));
            listener.onCancel();

            assertTrue(listener.onScroll(null, nextVertMove, 0f, slop + 16f));
            assertEquals(AdapterAnimator.State.scrolling, listener.getState());
        } finally {
            horizMove.recycle();
            nextVertMove.recycle();
        }
        listener.onUp();

        // 3. onDown followed by onScroll with e1 == null uses the recorded down origin.
        final MotionEvent down =
                MotionEvent.obtain(now + 60L, now + 60L, MotionEvent.ACTION_DOWN, 150f, 220f, 0);
        final MotionEvent afterDownMove =
                MotionEvent.obtain(
                        now + 60L,
                        now + 68L,
                        MotionEvent.ACTION_MOVE,
                        150f,
                        220f - (slop + 10f),
                        0);
        try {
            listener.onDown(down);
            assertTrue(listener.onScroll(null, afterDownMove, 0f, slop + 10f));
            assertEquals(AdapterAnimator.State.scrolling, listener.getState());
        } finally {
            down.recycle();
            afterDownMove.recycle();
        }
        listener.onUp();
    }

    @Test
    public void touchPredictionController_forwardsTerminalAndPointerTransitionsBeforeReset() {
        final TouchPredictionController controller = new TouchPredictionController(mContext);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        final OrderRecordingStylusBridge bridge = new OrderRecordingStylusBridge(controller);
        controller.setStylusPredictorForTest(bridge);

        long tMs = 1_000L;
        // 1. ACTION_UP forwarded BEFORE reset().
        recordStylusEvent(controller, predictor, tMs, tMs, MotionEvent.ACTION_DOWN, 100f, 300f);
        recordStylusEvent(
                controller, predictor, tMs, tMs + 4L, MotionEvent.ACTION_MOVE, 100f, 290f);
        recordStylusEvent(controller, predictor, tMs, tMs + 8L, MotionEvent.ACTION_UP, 100f, 285f);

        assertThat(bridge.mRecordedActions)
                .containsExactly(
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP);
        assertThat(bridge.mHadSampleDuringRecord).containsExactly(false, true, true);
        assertFalse(controller.hasSample());
        assertEquals(0, controller.sampleCount());

        // 2. ACTION_CANCEL forwarded BEFORE reset().
        bridge.clear();
        tMs = 2_000L;
        recordStylusEvent(controller, predictor, tMs, tMs, MotionEvent.ACTION_DOWN, 100f, 300f);
        recordStylusEvent(
                controller, predictor, tMs, tMs + 4L, MotionEvent.ACTION_MOVE, 100f, 290f);
        recordStylusEvent(
                controller, predictor, tMs, tMs + 8L, MotionEvent.ACTION_CANCEL, 100f, 290f);

        assertThat(bridge.mRecordedActions)
                .containsExactly(
                        MotionEvent.ACTION_DOWN,
                        MotionEvent.ACTION_MOVE,
                        MotionEvent.ACTION_CANCEL);
        assertThat(bridge.mHadSampleDuringRecord).containsExactly(false, true, true);
        assertFalse(controller.hasSample());

        // 3. ACTION_POINTER_DOWN and ACTION_POINTER_UP forwarded BEFORE reset().
        bridge.clear();
        tMs = 3_000L;
        recordStylusEvent(controller, predictor, tMs, tMs, MotionEvent.ACTION_DOWN, 100f, 300f);
        recordStylusEvent(
                controller, predictor, tMs, tMs + 4L, MotionEvent.ACTION_MOVE, 100f, 290f);
        final int pointerDownAction =
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        final MotionEvent pointerDown =
                obtainTwoPointerEvent(
                        tMs,
                        tMs + 8L,
                        pointerDownAction,
                        MotionEvent.TOOL_TYPE_STYLUS,
                        MotionEvent.TOOL_TYPE_FINGER);
        try {
            controller.recordMotionEvent(pointerDown, true, predictor);
        } finally {
            pointerDown.recycle();
        }
        assertThat(bridge.mRecordedActions)
                .containsExactly(
                        MotionEvent.ACTION_DOWN,
                        MotionEvent.ACTION_MOVE,
                        MotionEvent.ACTION_POINTER_DOWN);
        assertThat(bridge.mHadSampleDuringRecord).containsExactly(false, true, true);
        assertFalse(controller.hasSample());

        bridge.clear();
        tMs = 3_500L;
        recordStylusEvent(controller, predictor, tMs, tMs, MotionEvent.ACTION_DOWN, 100f, 300f);
        recordStylusEvent(
                controller, predictor, tMs, tMs + 4L, MotionEvent.ACTION_MOVE, 100f, 290f);
        final int pointerUpAction =
                MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        final MotionEvent pointerUp =
                obtainTwoPointerEvent(
                        tMs,
                        tMs + 8L,
                        pointerUpAction,
                        MotionEvent.TOOL_TYPE_STYLUS,
                        MotionEvent.TOOL_TYPE_FINGER);
        try {
            controller.recordMotionEvent(pointerUp, true, predictor);
        } finally {
            pointerUp.recycle();
        }
        assertThat(bridge.mRecordedActions)
                .containsExactly(
                        MotionEvent.ACTION_DOWN,
                        MotionEvent.ACTION_MOVE,
                        MotionEvent.ACTION_POINTER_UP);
        assertThat(bridge.mHadSampleDuringRecord).containsExactly(false, true, true);
        assertFalse(controller.hasSample());

        // 4. Finger-only terminal and pointer events never instantiate MotionPredictor.
        final TouchPredictionController fingerController = new TouchPredictionController(mContext);
        final MotionEvent fingerDown =
                obtainTypedPointer(
                        4_000L,
                        4_000L,
                        MotionEvent.ACTION_DOWN,
                        50f,
                        200f,
                        MotionEvent.TOOL_TYPE_FINGER);
        final MotionEvent fingerUp =
                obtainTypedPointer(
                        4_000L,
                        4_008L,
                        MotionEvent.ACTION_UP,
                        50f,
                        190f,
                        MotionEvent.TOOL_TYPE_FINGER);
        try {
            fingerController.recordMotionEvent(fingerDown, true, predictor);
            fingerController.recordMotionEvent(fingerUp, true, predictor);
        } finally {
            fingerDown.recycle();
            fingerUp.recycle();
        }
        assertFalse(fingerController.isStylusPredictorInstantiated());
    }

    @Test
    public void parallaxMotionPreferenceAndItemMotionPose_guardNullResolverAndCheckAnimators() {
        final Context nullResolverContext = new NullContentResolverContext(mContext);
        final View orphanView = new View(nullResolverContext);
        final ParallaxMotionPreference orphanPref = new ParallaxMotionPreference(orphanView);

        // Must not throw NullPointerException when ContentResolver is null.
        orphanPref.observe();
        assertTrue(orphanPref.isEnabled());
        assertFalse(orphanPref.isReducedMotion());
        assertFalse(MotionSettings.isSystemReducedMotion(nullResolverContext));
        orphanPref.stop();

        // Toggling ValueAnimator duration scale to 0f disables motion even when Settings.Global
        // still reports 1f and even when ContentResolver is null.
        final View normalView = new View(mContext);
        final ParallaxMotionPreference normalPref = new ParallaxMotionPreference(normalView);
        normalPref.observe();
        try {
            assertTrue(normalPref.isEnabled());
            assertFalse(normalPref.isReducedMotion());

            setAnimatorScale(0f);
            assertFalse(ValueAnimator.areAnimatorsEnabled());
            assertFalse(normalPref.isEnabled());
            assertTrue(normalPref.isReducedMotion());
            assertFalse(orphanPref.isEnabled());
            assertTrue(orphanPref.isReducedMotion());
            assertTrue(MotionSettings.isSystemReducedMotion(mContext));
            assertTrue(MotionSettings.isSystemReducedMotion(nullResolverContext));
        } finally {
            normalPref.stop();
            setAnimatorScale(1f);
        }
    }

    private static void setAnimatorScale(final float scale) {
        ReflectionHelpers.callStaticMethod(
                ValueAnimator.class,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, scale));
    }

    private static void recordStylusEvent(
            final TouchPredictionController controller,
            final ScrollTrajectoryPredictor predictor,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event =
                obtainTypedPointer(downTime, eventTime, action, x, y, MotionEvent.TOOL_TYPE_STYLUS);
        try {
            controller.recordMotionEvent(event, true, predictor);
        } finally {
            event.recycle();
        }
    }

    private static MotionEvent obtainTypedPointer(
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y,
            final int toolType) {
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[1];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        props[0].toolType = toolType;

        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1f;
        coords[0].size = 1f;

        final int source =
                toolType == MotionEvent.TOOL_TYPE_STYLUS
                        ? InputDevice.SOURCE_STYLUS
                        : InputDevice.SOURCE_TOUCHSCREEN;
        return MotionEvent.obtain(
                downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, 7, 0, source, 0);
    }

    private static MotionEvent obtainTwoPointerEvent(
            final long downTime,
            final long eventTime,
            final int action,
            final int toolType0,
            final int toolType1) {
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[2];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        props[0].toolType = toolType0;
        props[1] = new MotionEvent.PointerProperties();
        props[1].id = 1;
        props[1].toolType = toolType1;

        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[2];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = 100f;
        coords[0].y = 285f;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        coords[1] = new MotionEvent.PointerCoords();
        coords[1].x = 160f;
        coords[1].y = 250f;
        coords[1].pressure = 1f;
        coords[1].size = 1f;

        return MotionEvent.obtain(
                downTime,
                eventTime,
                action,
                2,
                props,
                coords,
                0,
                0,
                1f,
                1f,
                7,
                0,
                InputDevice.SOURCE_STYLUS,
                0);
    }

    private static final class CountingCanvas extends Canvas {
        int mRectCount;
        float mMaxBottom;

        @Override
        public void drawRect(@NonNull final RectF rect, @NonNull final Paint paint) {
            mRectCount++;
            if (rect.bottom > mMaxBottom) {
                mMaxBottom = rect.bottom;
            }
        }
    }

    private static final class CameraDistanceCountingView extends View {
        int mSetCameraDistanceCount;

        CameraDistanceCountingView(final Context context) {
            super(context);
        }

        @Override
        public void setCameraDistance(final float distance) {
            mSetCameraDistanceCount++;
            super.setCameraDistance(distance);
        }
    }

    private static final class NullContentResolverContext extends ContextWrapper {
        NullContentResolverContext(final Context base) {
            super(base);
        }

        @Override
        public ContentResolver getContentResolver() {
            return null;
        }
    }

    private static final class OrderRecordingStylusBridge
            implements TouchPredictionController.StylusPredictorBridge {
        private final TouchPredictionController mController;
        final List<Integer> mRecordedActions = new ArrayList<>();
        final List<Boolean> mHadSampleDuringRecord = new ArrayList<>();

        OrderRecordingStylusBridge(final TouchPredictionController controller) {
            mController = controller;
        }

        void clear() {
            mRecordedActions.clear();
            mHadSampleDuringRecord.clear();
        }

        @Override
        public boolean isPredictionAvailable(final int deviceId, final int source) {
            return true;
        }

        @Override
        public void record(final MotionEvent event) {
            mRecordedActions.add(event.getActionMasked());
            mHadSampleDuringRecord.add(mController.hasSample());
        }

        @Override
        public MotionEvent predict(final long predictionTimeNanos) {
            return null;
        }
    }

    private static final class PaddedHarness {
        final RecordingViewGroup mViewGroup;
        final ListLayoutManager mLayoutManager;
        final Animation mAnimation = new Animation();
        private final int mWidth;

        PaddedHarness(
                final Context context,
                final int width,
                final int padLeft,
                final int padRight,
                final int itemWidth,
                final int itemCount) {
            mWidth = width;
            mViewGroup = new RecordingViewGroup(context);
            mViewGroup.setPadding(padLeft, 0, padRight, 0);
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes attrs =
                    new LayoutManagerAttributes(
                            false,
                            true,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            0,
                            false,
                            false,
                            false);
            mLayoutManager = new ListLayoutManager(mViewGroup, null, recycler, attrs);
            final HorizontalBoxAdapter adapter =
                    new HorizontalBoxAdapter(context, itemCount, itemWidth);
            recycler.setAdapter(adapter);

            final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
            final int heightSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
            mViewGroup.measure(widthSpec, heightSpec);
            mViewGroup.layout(0, 0, width, 200);
            mAnimation.newAnimation();
        }

        void layout(final int displacement) {
            mAnimation.setDisplacement(displacement);
            mLayoutManager.layout(mViewGroup, mAnimation, 0, 0, mWidth, 200);
        }
    }

    private static final class RecordingViewGroup extends LinearLayout
            implements AdapterViewHandler {
        final List<View> mViews = new ArrayList<>();

        RecordingViewGroup(final Context context) {
            super(context);
        }

        @Override
        public boolean addViewInAdapterView(
                final View view, final int index, final ViewGroup.LayoutParams layoutParams) {
            mViews.add(index, view);
            return true;
        }

        @Override
        public void removeViewInAdapterView(final View view) {
            mViews.remove(view);
        }
    }

    private static final class HorizontalBoxAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mItemWidth;

        HorizontalBoxAdapter(final Context context, final int count, final int itemWidth) {
            mContext = context;
            mCount = count;
            mItemWidth = itemWidth;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout view = new FrameLayout(mContext);
            view.setTag(position);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(mItemWidth, ViewGroup.LayoutParams.MATCH_PARENT));
            return view;
        }
    }

    private static final class ProbeVerticalListView extends ListView<SimpleBoxAdapter> {
        ChildTouchGestureListener mGestureListener;

        ProbeVerticalListView(final Context context) {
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
                            true,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            final AdapterViewInitializer<View> init =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            mGestureListener = init.getChildTouchListener();
            return init;
        }
    }

    private static final class SimpleBoxAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mItemHeight;

        SimpleBoxAdapter(final Context context, final int count, final int itemHeight) {
            mContext = context;
            mCount = count;
            mItemHeight = itemHeight;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(mContext);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mItemHeight));
            return row;
        }
    }
}
