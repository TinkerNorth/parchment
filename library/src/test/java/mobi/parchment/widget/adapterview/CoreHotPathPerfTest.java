// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.os.Build;
import android.os.Looper;
import android.os.Parcelable;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class CoreHotPathPerfTest {
    private static final int VIEWPORT = 200;

    private Activity mActivity;
    private FrameLayout mRoot;
    private final List<ParallaxStage> mStages = new ArrayList<>();

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mActivity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        mRoot = new FrameLayout(mActivity);
        mRoot.setBackgroundColor(Color.DKGRAY);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        setAnimatorScale(1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        for (final ParallaxStage stage : mStages) {
            stage.setHardwareBackgroundPlaneEnabled(false);
            if (stage.getParent() instanceof ViewGroup) {
                ((ViewGroup) stage.getParent()).removeView(stage);
            }
        }
        mStages.clear();
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        setAnimatorScale(1f);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
    }

    @Test
    public void cardTransformPresets_internalMotionPolicyMatchesPoseAndGuardsCameraDistance() {
        final List<ItemMotionPolicy> presets =
                Arrays.asList(
                        CardTransformPresets.arcTable(600f, 22f),
                        CardTransformPresets.coverFlow(32f, 0.78f, 0.45f, 2.5f),
                        CardTransformPresets.stackedCards(4, 0.08f, 16f));
        final float[] progresses = {-1f, -0.65f, 0f, 0.42f, 1f};
        for (final ItemMotionPolicy policy : presets) {
            assertThat(policy).isInstanceOf(InternalItemMotionPolicy.class);
            final InternalItemMotionPolicy internal = (InternalItemMotionPolicy) policy;
            for (final boolean vertical : new boolean[] {false, true}) {
                for (final boolean reduced : new boolean[] {false, true}) {
                    for (final float progress : progresses) {
                        final float centerDist = progress * 200f;
                        final View poseView = new View(mActivity);
                        final View rawView = new View(mActivity);
                        poseView.layout(0, 0, 120, 120);
                        rawView.layout(0, 0, 120, 120);

                        final ItemMotionPose pose =
                                new ItemMotionPose(
                                        3, centerDist, progress, 1f, 400f, 0f, vertical, reduced);
                        policy.apply(poseView, pose);
                        internal.applyRaw(
                                rawView, 3, progress, centerDist, 400f, 120f, vertical, reduced);

                        assertThat(rawView.getTranslationX()).isEqualTo(poseView.getTranslationX());
                        assertThat(rawView.getTranslationY()).isEqualTo(poseView.getTranslationY());
                        assertThat(rawView.getTranslationZ()).isEqualTo(poseView.getTranslationZ());
                        assertThat(rawView.getScaleX()).isEqualTo(poseView.getScaleX());
                        assertThat(rawView.getScaleY()).isEqualTo(poseView.getScaleY());
                        assertThat(rawView.getRotation()).isEqualTo(poseView.getRotation());
                        assertThat(rawView.getRotationX()).isEqualTo(poseView.getRotationX());
                        assertThat(rawView.getRotationY()).isEqualTo(poseView.getRotationY());
                        assertThat(rawView.getAlpha()).isEqualTo(poseView.getAlpha());
                        assertThat(rawView.getCameraDistance())
                                .isEqualTo(poseView.getCameraDistance());
                    }
                }
            }
        }

        // CoverFlow guards redundant setCameraDistance calls on applyRaw.
        final CameraCountingView spy = new CameraCountingView(mActivity);
        final InternalItemMotionPolicy coverFlow =
                (InternalItemMotionPolicy) CardTransformPresets.coverFlow(30f, 0.8f, 0.5f, 2f);
        coverFlow.applyRaw(spy, 0, -0.5f, -100f, 400f, 120f, false, false);
        assertThat(spy.mCameraSetCount).isEqualTo(1);
        coverFlow.applyRaw(spy, 1, 0.25f, 50f, 400f, 120f, false, false);
        assertThat(spy.mCameraSetCount).isEqualTo(1);

        // ItemMotionPose.isAnimatorGloballyDisabled reflects ValueAnimator without IPC.
        assertThat(ItemMotionPose.isAnimatorGloballyDisabled()).isFalse();
        setAnimatorScale(0f);
        try {
            assertThat(ItemMotionPose.isAnimatorGloballyDisabled()).isTrue();
            final ListView<SimpleStableAdapter> list = new ListView<>(mActivity);
            list.setAdapter(new SimpleStableAdapter(10, 100));
            mRoot.addView(list, new FrameLayout.LayoutParams(400, 120));
            layoutExactly(list, 400, 120);
            list.setItemMotionPolicy(coverFlow);
            for (int i = 0; i < list.getChildCount(); i++) {
                assertThat(list.getChildAt(i).getRotationY()).isZero();
                assertThat(list.getChildAt(i).getScaleX()).isEqualTo(1f);
            }
        } finally {
            setAnimatorScale(1f);
        }
        assertThat(ItemMotionPose.isAnimatorGloballyDisabled()).isFalse();
    }

    @Test
    public void workingRangeTracker_lazySnapshotAllocationAndTrajectoryPredictorOptimization() {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        assertThat(tracker.isEmpty()).isTrue();
        assertThat(tracker.peekCachedSnapshotForTest()).isSameAs(WorkingRangeSnapshot.EMPTY);

        // Updating with zero subscribers updates primitives WITHOUT allocating a snapshot.
        assertThat(
                        tracker.update(
                                null, ThermalGovernor.Tier.NOMINAL, 5, 8, 100, 400, 100, 1, 20, 24))
                .isTrue();
        assertThat(tracker.isEmpty()).isFalse();
        assertThat(tracker.visibleFirst()).isEqualTo(5);
        assertThat(tracker.visibleLast()).isEqualTo(8);
        assertThat(tracker.landingFirst()).isEqualTo(20);
        assertThat(tracker.landingLast()).isEqualTo(24);
        assertThat(tracker.displayFirst()).isGreaterThan(8);
        assertThat(tracker.preloadFirst()).isGreaterThan(8);
        assertThat(tracker.peekCachedSnapshotForTest()).isSameAs(WorkingRangeSnapshot.EMPTY);

        // Calling getCurrentSnapshot() materializes and caches the exact snapshot once.
        final WorkingRangeSnapshot materialized = tracker.getCurrentSnapshot();
        assertThat(materialized).isNotSameAs(WorkingRangeSnapshot.EMPTY);
        assertThat(materialized.getVisibleFirst()).isEqualTo(5);
        assertThat(materialized.getVisibleLast()).isEqualTo(8);
        assertThat(materialized.getLandingFirst()).isEqualTo(20);
        assertThat(materialized.getLandingLast()).isEqualTo(24);
        assertThat(tracker.getCurrentSnapshot()).isSameAs(materialized);

        // Subscribing delivers the materialized snapshot and subsequent updates allocate cleanly.
        final List<WorkingRangeSnapshot> delivered = new ArrayList<>();
        final WorkingRangeSubscription sub =
                tracker.subscribe(
                        new OnWorkingRangeListener() {
                            @Override
                            public void onWorkingRangeChanged(
                                    @NonNull final View view,
                                    @NonNull final WorkingRangeSnapshot snapshot) {
                                delivered.add(snapshot);
                            }
                        });
        try {
            tracker.update(
                    new View(mActivity),
                    ThermalGovernor.Tier.NOMINAL,
                    6,
                    9,
                    100,
                    400,
                    100,
                    1,
                    21,
                    25);
            assertThat(delivered).hasSize(1);
            assertThat(delivered.get(0).getVisibleFirst()).isEqualTo(6);
            assertThat(tracker.peekCachedSnapshotForTest()).isSameAs(delivered.get(0));
        } finally {
            sub.close();
        }

        // ScrollTrajectoryPredictor hoisted-endpoint overloads match 5/7-arg overloads identically
        // and fill MAX_CANDIDATES cleanly with landing + display + preload cutoff.
        final MutableClock clock = new MutableClock();
        final ScrollAnimator animator = new ScrollAnimator(mActivity, true, clock);
        animator.flingBy(0f, -6000f);
        clock.mNowNanos += 16_000_000L;
        assertThat(animator.computeScrollOffset(clock.mNowNanos)).isTrue();

        final long nowNanos = clock.mNowNanos;
        final double remainingPx = animator.predictRemainingTotalOffset();
        final long remainingDurationNanos = animator.remainingDurationNanos(nowNanos);
        final double baseOffset = animator.predictOffsetAtNanos(nowNanos);
        final double signedSpan =
                animator.predictOffsetAtNanos(
                                ScrollTrajectoryPredictor.safeAddNanos(
                                        nowNanos, remainingDurationNanos))
                        - baseOffset;
        final double lead = Math.abs(remainingPx) * 0.25;

        assertThat(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                lead,
                                nowNanos,
                                remainingPx,
                                remainingDurationNanos,
                                animator,
                                baseOffset,
                                signedSpan))
                .isEqualTo(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                lead, nowNanos, remainingPx, remainingDurationNanos, animator));
        assertThat(
                        ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                lead,
                                100,
                                400,
                                nowNanos,
                                remainingPx,
                                remainingDurationNanos,
                                animator,
                                baseOffset,
                                signedSpan))
                .isEqualTo(
                        ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                lead,
                                100,
                                400,
                                nowNanos,
                                remainingPx,
                                remainingDurationNanos,
                                animator));

        // Large landing (20) + display (25) + preload (60) caps cleanly at MAX_CANDIDATES = 32
        // without scanning redundant preload-only items.
        final WorkingRangeSnapshot largeSnap =
                new WorkingRangeSnapshot(0, 3, 4, 28, 4, 63, -1, -1, 40, 59, 1);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        final int count =
                predictor.planSettlingCandidates(
                        largeSnap,
                        20,
                        100,
                        400,
                        nowNanos,
                        remainingPx,
                        remainingDurationNanos,
                        Math.abs(animator.predictVelocityAtNanos(nowNanos)),
                        animator,
                        2_000_000L,
                        1_000_000L,
                        16_666_667L);
        assertThat(count).isEqualTo(ScrollTrajectoryPredictor.MAX_CANDIDATES);
        for (int i = 0; i < count; i++) {
            assertThat(predictor.candidateTier(i))
                    .isLessThanOrEqualTo(ScrollTrajectoryPredictor.TIER_DISPLAY);
        }
    }

    @Test
    public void gridPatternLayoutManager_primitiveGroupEndsAndLargeChildCustomDrawingOrder() {
        final FrameLayout host = new FrameLayout(mActivity);
        final AdapterViewManager recycler = new AdapterViewManager();
        final GridPatternLayoutManagerAttributes attrs =
                new GridPatternLayoutManagerAttributes(
                        false,
                        true,
                        false,
                        0,
                        SnapPosition.onScreen,
                        false,
                        0,
                        true,
                        true,
                        true,
                        1f);
        final GridPatternLayoutManager layout =
                new GridPatternLayoutManager(host, null, recycler, attrs);

        // Groups with sizes [1, 3, 2, 4] -> cumulative primitive mGroupEnds = [1, 4, 6, 10].
        final int[] groupSizes = {1, 3, 2, 4};
        for (final int size : groupSizes) {
            final List<GridPatternItemDefinition> items = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                items.add(new GridPatternItemDefinition(0, i, 1, 1));
            }
            layout.addGridPatternGroupDefinition(new GridPatternGroupDefinition(true, items));
        }

        final int[] expectedCellsInCycle = {0, 1, 1, 1, 2, 2, 3, 3, 3, 3};
        for (int rep = 0; rep < 5; rep++) {
            for (int offset = 0; offset < 10; offset++) {
                final int pos = rep * 10 + offset;
                assertThat(layout.getCellPosition(pos))
                        .isEqualTo(rep * 4 + expectedCellsInCycle[offset]);
            }
        }

        layout.clearGridPatternGroupDefinition();
        assertThat(layout.getCellPosition(7)).isEqualTo(7);

        // Exercise O(C) applyCustomDrawingOrder() with > 8 children and a sticky section header.
        final View inflated =
                LayoutInflater.from(mActivity)
                        .inflate(R.layout.sticky_pattern_vertical, mRoot, false);
        final GridPatternView<Adapter> patternView = inflated.findViewById(R.id.sticky_pattern);
        mRoot.addView(patternView, new FrameLayout.LayoutParams(300, 600));

        final SectionAdapter sections = new SectionAdapter(8, true);
        final SimpleStableAdapter section = new SimpleStableAdapter(30, 60);
        sections.insertSection(0, section);
        patternView.setAdapter(sections);
        patternView.setSectionLayoutLookup(child -> SectionLayout.grid(3).withPinnedHeader(40));
        layoutExactly(patternView, 300, 600);
        ((AbstractAdapterView<?, ?>) patternView).scrollForInput(-120);

        final int childCount = patternView.getChildCount();
        assertThat(childCount).isGreaterThan(8);
        final View pinned = patternView.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();
        final int pinnedIndex = patternView.indexOfChild(pinned);
        assertThat(pinnedIndex).isGreaterThanOrEqualTo(0);

        final Set<Integer> seenOrder = new HashSet<>();
        int lastDrawnIndex = -1;
        for (int drawPos = 0; drawPos < childCount; drawPos++) {
            final int mapped =
                    ReflectionHelpers.callInstanceMethod(
                            patternView,
                            "getChildDrawingOrder",
                            ReflectionHelpers.ClassParameter.from(int.class, childCount),
                            ReflectionHelpers.ClassParameter.from(int.class, drawPos));
            assertThat(seenOrder.add(mapped)).isTrue();
            lastDrawnIndex = mapped;
        }
        assertThat(seenOrder).hasSize(childCount);
        assertThat(lastDrawnIndex).isEqualTo(pinnedIndex);
    }

    @Test
    public void blurEffects_shortCircuitsSameRadiusAndQuantizesDownsampledBlurToQuarterPx() {
        assertThat(BlurEffects.isBlurSupported()).isTrue();
        final CountingRenderEffectView target = new CountingRenderEffectView(mActivity);
        target.layout(0, 0, 120, 80);

        assertThat(BlurEffects.apply(target, 16f)).isTrue();
        assertThat(target.mSetEffectCount).isEqualTo(1);

        // Identical radius short-circuits without creating or re-setting RenderEffect.
        assertThat(BlurEffects.apply(target, 16f)).isTrue();
        assertThat(target.mSetEffectCount).isEqualTo(1);

        // Changed radius updates once, then short-circuits again.
        assertThat(BlurEffects.apply(target, 20f)).isTrue();
        assertThat(target.mSetEffectCount).isEqualTo(2);
        assertThat(BlurEffects.apply(target, 20f)).isTrue();
        assertThat(target.mSetEffectCount).isEqualTo(2);

        // Clearing and re-applying the same radius re-installs cleanly.
        BlurEffects.clear(target);
        assertThat(target.mSetEffectCount).isEqualTo(3);
        assertThat(target.mLastEffect).isNull();
        assertThat(BlurEffects.apply(target, 20f)).isTrue();
        assertThat(target.mSetEffectCount).isEqualTo(4);
        assertThat(target.mLastEffect).isNotNull();

        // DownsampledBlur quantizes scaled radii to 0.25f increments during animated blur ramps.
        final View source = new View(mActivity);
        source.measure(
                View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        source.layout(0, 0, 160, 120);

        final BlurEffects.DownsampledBlur blur = new BlurEffects.DownsampledBlur(0.25f);
        final RenderNode hostNode = new RenderNode("quantize-blur-host");
        hostNode.setPosition(0, 0, 160, 120);
        try {
            // Full radii 16.0..16.4 at 0.25x scale -> 4.00..4.10 -> all quantize to 4.00f!
            for (final float fullRadius : new float[] {16.0f, 16.1f, 16.2f, 16.4f}) {
                final RecordingCanvas rc = hostNode.beginRecording(160, 120);
                try {
                    assertThat(blur.draw(rc, source, fullRadius)).isTrue();
                } finally {
                    hostNode.endRecording();
                }
            }
            assertThat(blur.effectUpdateCountForTest()).isEqualTo(1);
            assertThat(blur.cachedRadiusXForTest()).isEqualTo(4.0f);
            assertThat(blur.cachedRadiusYForTest()).isEqualTo(4.0f);

            // Full radius 17.2 at 0.25x scale -> 4.30 -> quantizes to 4.25f (1 update).
            final RecordingCanvas rcNext = hostNode.beginRecording(160, 120);
            try {
                assertThat(blur.draw(rcNext, source, 17.2f)).isTrue();
            } finally {
                hostNode.endRecording();
            }
            assertThat(blur.effectUpdateCountForTest()).isEqualTo(2);
            assertThat(blur.cachedRadiusXForTest()).isEqualTo(4.25f);
            assertThat(blur.cachedRadiusYForTest()).isEqualTo(4.25f);
        } finally {
            blur.close();
            hostNode.discardDisplayList();
        }
    }

    @Test
    public void tileExposureSubscription_usesPrimitiveStableIdsWithoutPerTileBoxing() {
        final FrameLayout host = new FrameLayout(mActivity);
        final View row0 = new View(mActivity);
        final View row1 = new View(mActivity);
        host.addView(row0, new FrameLayout.LayoutParams(100, 50));
        host.addView(row1, new FrameLayout.LayoutParams(100, 50));
        mRoot.addView(host, new FrameLayout.LayoutParams(100, 100));
        layoutExactly(host, 100, 100);
        row0.layout(0, 0, 100, 50);
        row1.layout(0, 50, 100, 100);
        setWindowVisibility(host, View.VISIBLE);

        final PrimitiveOnlyExposureSource source =
                new PrimitiveOnlyExposureSource(row0, 0, 10_001L, row1, 1, 10_002L);
        final List<TileExposure> entered = new ArrayList<>();
        final List<TileExposure> exited = new ArrayList<>();
        final TileExposureSubscription sub =
                TileExposureSubscription.observe(
                        host,
                        source,
                        0.5,
                        0L,
                        new OnTileExposureListener() {
                            @Override
                            public void onTileEntered(final TileExposure tile) {
                                entered.add(tile);
                            }

                            @Override
                            public void onTileExited(final TileExposure tile) {
                                exited.add(tile);
                            }
                        });
        try {
            host.getViewTreeObserver().dispatchOnPreDraw();
            host.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(source.mPrimitiveIdCalls).isGreaterThanOrEqualTo(4);
            assertThat(entered).hasSize(2);
            assertThat(entered)
                    .extracting(TileExposure::getStableId)
                    .containsExactlyInAnyOrder(10_001L, 10_002L);

            // Hide row1 -> emits exit with exact boxed stable ID.
            row1.layout(0, 200, 100, 250);
            host.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(exited).hasSize(1);
            assertThat(exited.get(0).getStableId()).isEqualTo(10_002L);
        } finally {
            sub.close();
        }
    }

    @Test
    public void spatialLayoutManager_offsetFastPathSkipsRelayoutAndPreservesExactFrames() {
        final MasonryGridView<MasonryCountingAdapter> grid = new MasonryGridView<>(mActivity);
        final MasonryCountingAdapter adapter = new MasonryCountingAdapter(40);
        grid.setAdapter(adapter);
        mRoot.addView(grid, new FrameLayout.LayoutParams(120, 120));
        layoutExactly(grid, 120, 120);

        final LayoutCountingView card0 =
                (LayoutCountingView) grid.sceneLayout().getViewForPosition(0);
        assertThat(card0).isNotNull();
        final int initialLeft = card0.getLeft();
        final int initialTop = card0.getTop();
        final int initialWidth = card0.getWidth();
        final int initialHeight = card0.getHeight();
        final int layoutsBeforeScroll = card0.mLayoutCalls;
        assertThat(layoutsBeforeScroll).isGreaterThanOrEqualTo(1);

        // Scroll by -40 px while card 0 stays visible with unchanged size -> offset fast path!
        assertThat(((AbstractAdapterView<?, ?>) grid).scrollForInput(-40)).isEqualTo(-40);
        assertThat(grid.sceneLayout().getViewForPosition(0)).isSameAs(card0);
        assertThat(card0.getLeft()).isEqualTo(initialLeft);
        assertThat(card0.getTop()).isEqualTo(initialTop - 40);
        assertThat(card0.getWidth()).isEqualTo(initialWidth);
        assertThat(card0.getHeight()).isEqualTo(initialHeight);
        assertThat(card0.mLayoutCalls).isEqualTo(layoutsBeforeScroll);

        // Explicit requestLayout() on child falls back to full child.layout() cleanly.
        card0.requestLayout();
        assertThat(((AbstractAdapterView<?, ?>) grid).scrollForInput(-20)).isEqualTo(-20);
        assertThat(card0.getTop()).isEqualTo(initialTop - 60);
        assertThat(card0.mLayoutCalls).isEqualTo(layoutsBeforeScroll + 1);
    }

    @Test
    public void sectionAdapter_reusesPreWarmedDonorsFromAsyncPoolWarmerAndRejectsForeignViews() {
        verifySectionAdapterPreWarmReuse(SectionAdapter.ViewTypeMode.ISOLATED);
        verifySectionAdapterPreWarmReuse(SectionAdapter.ViewTypeMode.SHARED);
    }

    private void verifySectionAdapterPreWarmReuse(final SectionAdapter.ViewTypeMode mode) {
        final SectionAdapter sections =
                new SectionAdapter(4, SectionAdapter.StableIdMode.NONE, mode);
        final TrackingSectionRows sectionA = new TrackingSectionRows("A", 10);
        final TrackingSectionRows sectionB = new TrackingSectionRows("B", 10);
        sections.insertSection(0, sectionA);
        sections.insertSection(1, sectionB);

        final ListView<SectionAdapter> list = new ListView<>(mActivity);
        list.setAdapter(sections);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 120));
        shadowOf(Looper.getMainLooper()).idle();

        final int typeForSectionB = sections.getItemViewType(10);
        final List<View> warmed = new ArrayList<>();
        final ManualExecutor executor = new ManualExecutor();
        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mActivity, executor)) {
            warmer.warm(
                    list,
                    (context, parent, viewType) -> {
                        final TextView view = new TextView(context);
                        view.setLayoutParams(new ViewGroup.LayoutParams(200, 60));
                        warmed.add(view);
                        return view;
                    },
                    typeForSectionB,
                    2);
            executor.runAllOnBackgroundThread();
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertThat(warmed).hasSize(2);

        final AdapterViewManager recycler = list.sceneLayout().getAdapterViewManager();
        final int spec = View.MeasureSpec.makeMeasureSpec(60, View.MeasureSpec.EXACTLY);
        final int createsBefore = sectionB.mFreshCreates.get();
        final View bound0 = recycler.getView(list, 10, spec, spec);
        final View bound1 = recycler.getView(list, 11, spec, spec);

        // Pre-warmed donors MUST be reused by SectionAdapter with 0 fresh creations!
        assertThat(sectionB.mFreshCreates.get()).isEqualTo(createsBefore);
        assertThat(Arrays.asList(bound0, bound1)).containsExactlyInAnyOrderElementsOf(warmed);

        // Arbitrary unregistered foreign View passed directly to SectionAdapter is still rejected.
        final View foreign = new TextView(mActivity);
        assertThat(sections.getView(10, foreign, list)).isNotSameAs(foreign);

        // In ISOLATED mode, replacing sectionB invalidates previously warmed donors for that slot.
        if (mode == SectionAdapter.ViewTypeMode.ISOLATED) {
            final View staleWarmed = new TextView(mActivity);
            sections.registerWarmedDonor(staleWarmed, typeForSectionB);
            sections.removeSection(1);
            final TrackingSectionRows replacement = new TrackingSectionRows("B2", 5);
            sections.insertSection(1, replacement);
            assertThat(sections.getView(10, staleWarmed, list)).isNotSameAs(staleWarmed);
        }
        mRoot.removeView(list);
    }

    @Test
    public void checkedItems_largeSelectionFastSyncPreservesOrderAtomicityAndSnapshots() {
        final ListView<MutableStableRows> list = new ListView<>(mActivity);
        final MutableStableRows rows = new MutableStableRows();
        final int total = 5_000;
        for (int i = 0; i < total; i++) {
            rows.mIds.add(100_000L + i);
        }
        list.setAdapter(rows);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 200));
        layoutExactly(list, 200, 200);
        list.setMultiSelectEnabled(true);

        // Ctrl+A selects all 5,000 rows in exact order via primitive LongIntTable.
        final KeyEvent selectAll =
                new KeyEvent(
                        1L, 2L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, 0, KeyEvent.META_CTRL_ON);
        assertThat(list.dispatchKeyEvent(selectAll)).isTrue();
        final long[] initialIds = list.getCheckedItemIds();
        assertThat(initialIds).hasSize(total);
        assertThat(initialIds[0]).isEqualTo(100_000L);
        assertThat(initialIds[total - 1]).isEqualTo(100_000L + total - 1);
        assertThat(list.getChildAt(0).isActivated()).isTrue();

        // Incremental prepend, move, and removal update positions accurately without losing order.
        rows.mIds.add(0, 999_999L);
        rows.notifyItemRangeInserted(0, 1);
        assertThat(list.isItemChecked(0)).isFalse();
        assertThat(list.isItemChecked(1)).isTrue();
        assertThat(list.isItemChecked(total)).isTrue();

        rows.mIds.remove(1);
        rows.notifyItemRangeRemoved(1, 1);
        assertThat(list.getCheckedItemIds()).hasSize(total - 1);
        assertThat(list.getCheckedItemIds()[0]).isEqualTo(100_001L);

        // Save and restore state preserves all 4,999 IDs cleanly.
        final Parcelable saved = list.onSaveInstanceState();
        final ListView<MutableStableRows> restored = new ListView<>(mActivity);
        restored.setAdapter(rows);
        mRoot.addView(restored, new FrameLayout.LayoutParams(200, 200));
        restored.onRestoreInstanceState(saved);
        layoutExactly(restored, 200, 200);
        assertThat(restored.getCheckedItemIds()).isEqualTo(list.getCheckedItemIds());
        assertThat(restored.isItemChecked(0)).isFalse();
        assertThat(restored.isItemChecked(1)).isTrue();

        // Duplicate checked ID on full refresh relocating a checked row throws atomically without
        // corrupting selection.
        final long[] beforeDuplicate = restored.getCheckedItemIds();
        final Long idAt1 = rows.mIds.get(1);
        final Long idAt2 = rows.mIds.get(2);
        rows.mIds.set(1, idAt2);
        rows.mIds.set(2, idAt1);
        rows.mIds.set(0, idAt1);
        assertThatThrownBy(rows::notifyDataSetChanged)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Multi-selection requires unique stable adapter IDs.");
        assertThat(restored.getCheckedItemIds()).isEqualTo(beforeDuplicate);
    }

    @Test
    public void hardwareParallaxPlane_suppressesNoOpMovesAndCachesDescendantEligibility() {
        final CountingPlaneBackend backend = new CountingPlaneBackend();
        final ParallaxView stage = new ParallaxView(mActivity);
        mStages.add(stage);
        stage.setHardwareParallaxBackendForTest(backend);

        // 10 rows of 28 px inside 240 px viewport -> 9 visible rows (> 8) covering [0..252],
        // giving 12 px of captured headroom for pure DPU pan without adding a new child.
        final int stageSize = 240;
        final ListView<NestedRowAdapter> background = new ListView<>(mActivity);
        final ListView<SimpleStableAdapter> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new NestedRowAdapter(10, 28));
        foreground.setAdapter(new SimpleStableAdapter(10, 100));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(stageSize, stageSize));
        forceHardwareAccelerated(stage);
        layoutExactly(stage, stageSize, stageSize);
        assertThat(background.getChildCount()).isGreaterThan(8);

        stage.setHardwareBackgroundPlaneEnabled(true);
        final HardwareParallaxPlane.ParallaxSurfaceHost host = stage.surfaceHostForTest();
        assertThat(host).isNotNull();
        host.surfaceCreated(host.getHolder());

        final HardwareParallaxPlane plane = stage.hardwareParallaxPlaneForTest();
        assertThat(plane).isNotNull();

        // Frame 0 starts render; Frame 1 latches buffer.
        stage.getViewTreeObserver().dispatchOnPreDraw();
        backend.completeNextRender(true);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(stage.isHardwareBackgroundPlaneActive()).isTrue();
        final int walksAfterLatch = plane.descendantWalkCountForTest();

        // First idle PreDraw establishes cached move state; subsequent idle PreDraws must perform
        // ZERO additional applyTransactionOnDraw IPCs and ZERO additional deep descendant walks!
        stage.getViewTreeObserver().dispatchOnPreDraw();
        final int drawsAfterSteady = backend.mApplyDrawCalls;
        for (int i = 0; i < 6; i++) {
            stage.getViewTreeObserver().dispatchOnPreDraw();
        }
        assertThat(backend.mApplyDrawCalls).isEqualTo(drawsAfterSteady);
        assertThat(plane.descendantWalkCountForTest()).isEqualTo(walksAfterLatch);

        // Actual pan shifts background by -6 px inside captured [0..252] headroom -> commits
        // exactly 1 move transaction, and subsequent steady redraws suppress again.
        final int topBeforePan = background.getChildAt(0).getTop();
        ((AbstractAdapterView<?, ?>) background).placeScene(0, -6, false, false, 100, 0f);
        assertThat(background.getChildAt(0).getTop()).isNotEqualTo(topBeforePan);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(backend.mApplyDrawCalls).isEqualTo(drawsAfterSteady + 1);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        stage.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(backend.mApplyDrawCalls).isEqualTo(drawsAfterSteady + 1);

        // Content invalidation clears descendant cache and triggers a fresh walk on next PreDraw.
        stage.onDescendantInvalidated(background, new View(mActivity));
        stage.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(plane.descendantWalkCountForTest()).isGreaterThan(walksAfterLatch);
    }

    @Test
    public void carouselWindow_sharesMainThreadRuntimeShaderAndSkipsRedundantOutlineInvalidation() {
        final View inflated =
                LayoutInflater.from(mActivity)
                        .inflate(R.layout.masked_carousel_rounded, mRoot, false);
        final MaskedCarouselView<SimpleStableAdapter> carousel =
                inflated.findViewById(R.id.masked_carousel);
        mRoot.addView(carousel, new FrameLayout.LayoutParams(320, 88));
        forceHardwareAccelerated(carousel);
        carousel.setAdapter(new SimpleStableAdapter(10, 242));
        shadowOf(Looper.getMainLooper()).idle();
        carousel.forceLayout();
        layoutExactly(carousel, 320, 88);

        if (carousel.isHardwareShaderMaskingActive()) {
            final CarouselWindow w0 = (CarouselWindow) carousel.sceneLayout().getViewForPosition(0);
            final CarouselWindow w1 = (CarouselWindow) carousel.sceneLayout().getViewForPosition(1);
            assertThat(w0).isNotNull();
            assertThat(w1).isNotNull();
            assertThat(w0.agslShaderForTest()).isNotNull();
            assertThat(w0.agslShaderForTest()).isSameAs(w1.agslShaderForTest());
        }

        // Verify outline invalidation is skipped on AGSL resize when elevation/translationZ == 0
        // and clipToOutline == false, but still invoked when elevation > 0.
        final CarouselWindow window = new CarouselWindow(mActivity);
        window.layout(0, 0, 200, 80);
        window.configureMask(16f, true, true, null);
        if (window.activeMaskModeForTest() == CarouselWindow.MASK_MODE_AGSL) {
            assertThat(window.agslOutlineInvalidationCountForTest()).isZero();
            window.layout(0, 0, 140, 80);
            window.syncMaskToBounds();
            assertThat(window.agslOutlineInvalidationCountForTest()).isZero();

            window.setElevation(4f);
            window.layout(0, 0, 120, 80);
            window.syncMaskToBounds();
            assertThat(window.agslOutlineInvalidationCountForTest()).isEqualTo(1);
        }
        window.onRowReleased();
    }

    @Test
    public void collectionEdges_skipsRedundantInvalidationWhenAlreadyFinished() {
        final InvalidationCountingListView list = new InvalidationCountingListView(mActivity);
        list.setAdapter(new SimpleStableAdapter(20, 80));
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 200));
        layoutExactly(list, 200, 200);
        list.setOverScrollMode(View.OVER_SCROLL_ALWAYS);

        final CollectionEdges edges =
                new CollectionEdges(
                        list, true, (host, gravity) -> new EdgeEffect(host.getContext()));
        edges.pull(-40, 100f, true);
        final int afterPull = list.mPostInvalidateCount;
        assertThat(afterPull).isPositive();

        // Active edge release invalidates once.
        edges.release();
        assertThat(list.mPostInvalidateCount).isEqualTo(afterPull + 1);

        // Once finished, subsequent releases skip postInvalidateOnAnimation().
        edges.finish();
        final int afterFinish = list.mPostInvalidateCount;
        edges.release();
        edges.release();
        assertThat(list.mPostInvalidateCount).isEqualTo(afterFinish);
    }

    @Test
    public void frameRateController_cachesDisplayRefreshRateAndInvalidatesCleanly() {
        final View view = new View(mActivity);
        mRoot.addView(view, new FrameLayout.LayoutParams(100, 100));
        final FrameRateController controller = FrameRateController.create(view);

        final float firstHz = controller.displayRefreshRate();
        final float secondHz = controller.displayRefreshRate();
        assertThat(secondHz).isEqualTo(firstHz);

        controller.onDisplayChanged();
        assertThat(controller.displayRefreshRate()).isEqualTo(firstHz);
        controller.onDetached();
        assertThat(controller.displayRefreshRate()).isEqualTo(firstHz);
    }

    private static void layoutExactly(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void forceHardwareAccelerated(final View view) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mHardwareAccelerated", true);
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static void setWindowVisibility(final View view, final int visibility) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", visibility);
        }
    }

    private static void setAnimatorScale(final float scale) {
        ReflectionHelpers.callStaticMethod(
                ValueAnimator.class,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, scale));
    }

    private static final class CameraCountingView extends View {
        int mCameraSetCount;

        CameraCountingView(final Context context) {
            super(context);
        }

        @Override
        public void setCameraDistance(final float distance) {
            mCameraSetCount++;
            super.setCameraDistance(distance);
        }
    }

    private static final class CountingRenderEffectView extends View {
        int mSetEffectCount;
        RenderEffect mLastEffect;

        CountingRenderEffectView(final Context context) {
            super(context);
        }

        @Override
        public void setRenderEffect(final RenderEffect renderEffect) {
            mSetEffectCount++;
            mLastEffect = renderEffect;
            super.setRenderEffect(renderEffect);
        }
    }

    private static final class InvalidationCountingListView extends ListView<SimpleStableAdapter> {
        int mPostInvalidateCount;

        InvalidationCountingListView(final Context context) {
            super(context);
        }

        @Override
        public void postInvalidateOnAnimation() {
            mPostInvalidateCount++;
            super.postInvalidateOnAnimation();
        }
    }

    private static final class MutableClock implements ScrollAnimator.FrameClock {
        long mNowNanos = 1_000_000_000L;

        @Override
        public long nowNanos() {
            return mNowNanos;
        }
    }

    private static final class SimpleStableAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mSize;

        SimpleStableAdapter(final int count, final int size) {
            mCount = count;
            mSize = size;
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
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mSize;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mSize, mSize));
            return view;
        }
    }

    private static final class NestedRowAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mHeight;

        NestedRowAdapter(final int count, final int height) {
            mCount = count;
            mHeight = height;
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
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mHeight;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                return convertView;
            }
            final FrameLayout container = new FrameLayout(parent.getContext());
            final FrameLayout inner = new FrameLayout(parent.getContext());
            final PaintView leaf = new PaintView(parent.getContext(), Color.BLUE);
            inner.addView(leaf, new FrameLayout.LayoutParams(VIEWPORT, mHeight));
            container.addView(inner, new FrameLayout.LayoutParams(VIEWPORT, mHeight));
            container.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return container;
        }
    }

    private static final class PaintView extends View {
        private final Paint mPaint = new Paint();

        PaintView(final Context context, final int color) {
            super(context);
            mPaint.setColor(color);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            canvas.drawRect(0f, 0f, getWidth(), getHeight(), mPaint);
        }
    }

    private static final class PrimitiveOnlyExposureSource
            implements TileExposureSubscription.Source {
        private final Object mAdapter = new Object();
        private final View mFirst;
        private final int mFirstPos;
        private final long mFirstId;
        private final View mSecond;
        private final int mSecondPos;
        private final long mSecondId;
        int mPrimitiveIdCalls;

        PrimitiveOnlyExposureSource(
                final View first,
                final int firstPos,
                final long firstId,
                final View second,
                final int secondPos,
                final long secondId) {
            mFirst = first;
            mFirstPos = firstPos;
            mFirstId = firstId;
            mSecond = second;
            mSecondPos = secondPos;
            mSecondId = secondId;
        }

        @Override
        public Object adapter() {
            return mAdapter;
        }

        @Override
        public long revision() {
            return 1L;
        }

        @Override
        public boolean ready() {
            return true;
        }

        @Override
        public View pinned() {
            return null;
        }

        @Override
        public int position(final View child) {
            if (child == mFirst) return mFirstPos;
            if (child == mSecond) return mSecondPos;
            return -1;
        }

        @Override
        public Long stableId(final View child) {
            throw new AssertionError("Boxed stableId(View) must not be called on primitive path");
        }

        @Override
        public boolean supportsPrimitiveStableIds() {
            return true;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long stableIdValue(final View child) {
            mPrimitiveIdCalls++;
            if (child == mFirst) return mFirstId;
            if (child == mSecond) return mSecondId;
            return 0L;
        }

        @Override
        public View content(final View child) {
            return child;
        }

        @Override
        public void release() {}
    }

    private static final class LayoutCountingView extends View {
        int mLayoutCalls;

        LayoutCountingView(final Context context) {
            super(context);
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayoutCalls++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    private static final class MasonryCountingAdapter extends BaseAdapter
            implements MasonryItemAspectRatios {
        private final int mCount;

        MasonryCountingAdapter(final int count) {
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
        public float getItemAspectRatio(final int position) {
            return position == 0 ? 0.25f : 1f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView instanceof LayoutCountingView
                    ? convertView
                    : new LayoutCountingView(parent.getContext());
        }
    }

    private static final class TrackingSectionRows extends IncrementalAdapter {
        private final String mPrefix;
        private final int mCount;
        final AtomicInteger mFreshCreates = new AtomicInteger();

        TrackingSectionRows(final String prefix, final int count) {
            mPrefix = prefix;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return mPrefix + position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView view;
            if (convertView instanceof TextView) {
                view = (TextView) convertView;
            } else {
                mFreshCreates.incrementAndGet();
                view = new TextView(parent.getContext());
                view.setLayoutParams(new ViewGroup.LayoutParams(200, 60));
            }
            view.setText(mPrefix + position);
            return view;
        }
    }

    private static final class MutableStableRows extends IncrementalAdapter {
        final List<Long> mIds = new ArrayList<>();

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
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(200, 50));
            return view;
        }
    }

    private static final class ManualExecutor implements Executor {
        private final ArrayDeque<Runnable> mTasks = new ArrayDeque<>();

        @Override
        public void execute(final Runnable command) {
            mTasks.addLast(command);
        }

        void runAllOnBackgroundThread() {
            final List<Runnable> batch = new ArrayList<>(mTasks);
            mTasks.clear();
            final Thread worker =
                    new Thread(() -> {
                        for (final Runnable task : batch) {
                            task.run();
                        }
                    });
            worker.start();
            try {
                worker.join(3_000L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
    }

    private static final class CountingPlaneBackend implements HardwareParallaxPlane.Backend {
        int mApplyDrawCalls;
        final List<HardwareParallaxPlane.RenderCallback> mPendingRenders = new ArrayList<>();

        void completeNextRender(final boolean success) {
            final HardwareParallaxPlane.RenderCallback cb = mPendingRenders.remove(0);
            cb.onRendered(
                    success,
                    new HardwareParallaxPlane.FenceHandle() {
                        @Override
                        public boolean awaitZero() {
                            return true;
                        }

                        @Override
                        public void close() {}
                    });
        }

        @Override
        public boolean isBufferSupported(final int width, final int height) {
            return true;
        }

        @Override
        public boolean isHostReady(
                final ParallaxStage stage, final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            return host != null && host.isSurfaceAvailable();
        }

        @Override
        public HardwareParallaxPlane.PlaneSurface createPlaneSurface(
                final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            return new HardwareParallaxPlane.PlaneSurface() {
                private boolean mValid = true;

                @Override
                public boolean isValid() {
                    return mValid;
                }

                @Override
                public void release() {
                    mValid = false;
                }
            };
        }

        @Override
        public HardwareParallaxPlane.FrameTransaction createTransaction() {
            return new HardwareParallaxPlane.FrameTransaction() {
                @Override
                public void setBuffer(
                        final HardwareParallaxPlane.PlaneSurface surface,
                        final HardwareParallaxPlane.BufferSlotBackend slot,
                        final HardwareParallaxPlane.FenceHandle acquireFence,
                        final HardwareParallaxPlane.ReleaseCallback releaseCallback) {}

                @Override
                public void clearBuffer(final HardwareParallaxPlane.PlaneSurface surface) {}

                @Override
                public void setPosition(
                        final HardwareParallaxPlane.PlaneSurface surface,
                        final float x,
                        final float y) {}

                @Override
                public void setCrop(
                        final HardwareParallaxPlane.PlaneSurface surface, final Rect crop) {}

                @Override
                public void setVisibility(
                        final HardwareParallaxPlane.PlaneSurface surface, final boolean visible) {}

                @Override
                public void setOpaque(
                        final HardwareParallaxPlane.PlaneSurface surface, final boolean opaque) {}

                @Override
                public void setDataSpaceSrgb(final HardwareParallaxPlane.PlaneSurface surface) {}

                @Override
                public void reparentNull(final HardwareParallaxPlane.PlaneSurface surface) {}

                @Override
                public void apply() {}

                @Override
                public void close() {}
            };
        }

        @Override
        public boolean applyTransactionOnDraw(
                final ParallaxStage stage,
                final HardwareParallaxPlane.FrameTransaction transaction) {
            mApplyDrawCalls++;
            return true;
        }

        @Override
        public HardwareParallaxPlane.BufferSlotBackend createBufferSlot(
                final int width, final int height) {
            return new HardwareParallaxPlane.BufferSlotBackend() {
                @Override
                public boolean recordAndDraw(
                        final int contentW,
                        final int contentH,
                        final int backdropColor,
                        final HardwareParallaxPlane.CanvasDrawer drawer,
                        final HardwareParallaxPlane.RenderCallback callback) {
                    final Bitmap scratch =
                            Bitmap.createBitmap(
                                    Math.max(1, contentW),
                                    Math.max(1, contentH),
                                    Bitmap.Config.ARGB_8888);
                    try {
                        final Canvas canvas = new Canvas(scratch);
                        canvas.drawColor(backdropColor);
                        drawer.draw(canvas);
                    } finally {
                        scratch.recycle();
                    }
                    mPendingRenders.add(callback);
                    return true;
                }

                @Override
                public void close() {}
            };
        }

        @Override
        public void executeOnMainThread(final Runnable action) {
            action.run();
        }
    }
}
