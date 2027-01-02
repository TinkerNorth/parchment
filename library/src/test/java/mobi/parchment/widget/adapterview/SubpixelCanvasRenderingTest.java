// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.CELL_SIZE;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.FRAME_120HZ_NANOS;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.VIEWPORT;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.host;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.triggerFling;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.ProbeGridPatternView;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.ProbeListView;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.RecordingCanvas;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedExtentRows;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class SubpixelCanvasRenderingTest {

    private final NanosecondPhysicsTestSupport mHost = new NanosecondPhysicsTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void hybridSubpixelRendering_translatesCanvasWithoutMutatingChildrenOrPinnedHeading() {
        // 1. ListView vertical sub-pixel canvas translation and zero child View translation.
        final ProbeListView list =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedExtentRows(30, VIEWPORT, CELL_SIZE));
        mHost.mount(list, VIEWPORT, VIEWPORT);

        // Slow fling produces many frames with fractional residuals and 0-int-px sub-pixel steps.
        triggerFling(list.mGestureListener, 0f, -300f);

        int fractionalFrames = 0;
        int zeroIntStepSubpixelInvalidates = 0;
        long now = list.mGestureListener.nowNanos();
        while (list.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            final int topBefore = list.getChildAt(0).getTop();
            final float subpixelBefore = host(list).mFramePipeline.subpixelOffset();
            list.mInvalidates = 0;
            now += FRAME_120HZ_NANOS;
            host(list).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);

            final float subpixel = host(list).mFramePipeline.subpixelOffset();
            assertThat(subpixel).isBetween(-0.5f, 0.5f);
            if (list.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
                if (Math.abs(subpixel) > 0.02f) {
                    fractionalFrames++;
                    final RecordingCanvas canvas = new RecordingCanvas();
                    list.draw(canvas);
                    assertThat(canvas.mTranslatedDy).contains(subpixel);
                    for (int i = 0; i < list.getChildCount(); i++) {
                        assertThat(list.getChildAt(i).getTranslationX()).isZero();
                        assertThat(list.getChildAt(i).getTranslationY()).isZero();
                    }
                }
                final int topAfter = list.getChildAt(0).getTop();
                if (topAfter == topBefore && Float.compare(subpixel, subpixelBefore) != 0) {
                    assertThat(list.mInvalidates).isPositive();
                    zeroIntStepSubpixelInvalidates++;
                }
            }
        }
        assertThat(fractionalFrames).isGreaterThan(5);
        assertThat(zeroIntStepSubpixelInvalidates).isPositive();
        assertThat(host(list).mFramePipeline.subpixelOffset()).isZero();

        final RecordingCanvas idleCanvas = new RecordingCanvas();
        list.draw(idleCanvas);
        for (final float dy : idleCanvas.mTranslatedDy) {
            assertThat(Math.abs(dy) >= 1f || dy == 0f).isTrue();
        }

        // 2. GridPatternView with pinned sticky heading: body children translate, pinned does NOT.
        mHost.mRoot.removeAllViews();
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mHost.mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        final FixedExtentRows section0 = new FixedExtentRows(16, VIEWPORT / 2, 80);
        final FixedExtentRows section1 = new FixedExtentRows(16, VIEWPORT / 2, 80);
        sections.insertSection(0, section0);
        sections.insertSection(1, section1);
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(60));
        mHost.mount(pattern, VIEWPORT, VIEWPORT);

        host(pattern).scrollForInput(-40);
        final View pinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();

        triggerFling(pattern.mGestureListener, 0f, -600f);
        now = pattern.mGestureListener.nowNanos();
        boolean verifiedPinnedIsolation = false;
        for (int frame = 0;
                frame < 60
                        && pattern.mGestureListener.getState() != AdapterAnimator.State.notMoving;
                frame++) {
            now += FRAME_120HZ_NANOS;
            host(pattern).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            final float subpixel = host(pattern).mFramePipeline.subpixelOffset();
            final View activePinned = pattern.sceneLayout().getPinnedHeading();
            if (activePinned != null && Math.abs(subpixel) > 0.05f) {
                pattern.mChildCanvasDy.clear();
                pattern.draw(new RecordingCanvas());
                assertThat(pattern.mChildCanvasDy).containsKey(activePinned);
                assertThat(pattern.mChildCanvasDy.get(activePinned)).isZero();
                int translatedBodyChildren = 0;
                for (int i = 0; i < pattern.getChildCount(); i++) {
                    final View child = pattern.getChildAt(i);
                    assertThat(child.getTranslationY()).isZero();
                    if (child != activePinned && pattern.mChildCanvasDy.containsKey(child)) {
                        assertThat(pattern.mChildCanvasDy.get(child))
                                .isCloseTo(subpixel, within(1e-4f));
                        translatedBodyChildren++;
                    }
                }
                assertThat(translatedBodyChildren).isPositive();
                verifiedPinnedIsolation = true;
                break;
            }
        }
        assertThat(verifiedPinnedIsolation).isTrue();
    }

    @Test
    public void
            sectionDecorations_locksOverlayToSubpixelAndTracksStationaryVsPushedStickyHeading() {
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mHost.mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, new FixedExtentRows(6, VIEWPORT / 2, 80));
        sections.insertSection(1, new FixedExtentRows(16, VIEWPORT / 2, 80));
        pattern.setAdapter(sections);

        final List<Float> bgTranslateY = new ArrayList<>();
        final List<Float> overlayTranslateY = new ArrayList<>();
        final SectionDecoration recordingDecoration =
                new SectionDecoration() {
                    @Override
                    public void drawBackground(
                            final Canvas canvas, final SectionDrawBounds bounds) {
                        if (canvas instanceof RecordingCanvas) {
                            bgTranslateY.add(((RecordingCanvas) canvas).currentSubpixelDy());
                        }
                    }

                    @Override
                    public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
                        if (canvas instanceof RecordingCanvas) {
                            overlayTranslateY.add(((RecordingCanvas) canvas).currentSubpixelDy());
                        }
                    }
                };
        pattern.setSectionLayoutLookup(child ->
                SectionLayout.grid(2).withPinnedHeader(60).withDecoration(recordingDecoration));
        mHost.mount(pattern, VIEWPORT, VIEWPORT);

        // 1. Stationary pinned heading: pinned at top edge, heading does NOT translate, overlay
        // DOES.
        host(pattern).scrollForInput(-40);
        final View stationaryPinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(stationaryPinned).isNotNull();
        assertThat(pattern.sceneLayout().isPinnedHeadingStationary()).isTrue();

        host(pattern).mFramePipeline.setSubpixelOffset(-0.3f);
        bgTranslateY.clear();
        overlayTranslateY.clear();
        pattern.mChildCanvasDy.clear();
        pattern.draw(new RecordingCanvas());
        assertThat(pattern.mChildCanvasDy.get(stationaryPinned)).isZero();
        assertThat(bgTranslateY).isNotEmpty().allMatch(dy -> Math.abs(dy + 0.3f) < 1e-4f);
        assertThat(overlayTranslateY).isNotEmpty().allMatch(dy -> Math.abs(dy + 0.3f) < 1e-4f);

        // 2. Pushed-offscreen sticky heading: header 0 pushed above padding edge -> translates 1:1.
        host(pattern).mFramePipeline.setSubpixelOffset(0f);
        // Scroll until section 1's header pushes section 0's pinned heading upward.
        boolean foundPushed = false;
        for (int step = 0; step < 80; step++) {
            host(pattern).scrollForInput(-10);
            final View heading = pattern.sceneLayout().getPinnedHeading();
            if (heading != null && !pattern.sceneLayout().isPinnedHeadingStationary()) {
                host(pattern).mFramePipeline.setSubpixelOffset(-0.25f);
                pattern.mChildCanvasDy.clear();
                overlayTranslateY.clear();
                pattern.draw(new RecordingCanvas());
                assertThat(pattern.mChildCanvasDy.get(heading)).isCloseTo(-0.25f, within(1e-4f));
                assertThat(overlayTranslateY)
                        .isNotEmpty()
                        .allMatch(dy -> Math.abs(dy + 0.25f) < 1e-4f);
                foundPushed = true;
                break;
            }
        }
        assertThat(foundPushed).isTrue();
    }

    @Test
    public void maskedCarouselView_optsOutOfSubpixelCanvasTranslation() {
        final MaskedCarouselView<Adapter> carousel = new MaskedCarouselView<>(mHost.mActivity);
        carousel.setAdapter(new FixedExtentRows(20, 180, VIEWPORT));
        mHost.mount(carousel, VIEWPORT, VIEWPORT);

        assertThat(carousel.sceneLayout().supportsSubpixelCanvasTranslation()).isFalse();
        carousel.smoothScrollToPosition(5);
        long now = ScrollAnimator.defaultNowNanos();
        for (int frame = 0;
                frame < 40 && carousel.currentScrollState() != ScrollState.idle;
                frame++) {
            now += FRAME_120HZ_NANOS;
            host(carousel).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            assertThat(host(carousel).mFramePipeline.subpixelOffset()).isZero();
        }
        assertThat(host(carousel).mFramePipeline.subpixelOffset()).isZero();
    }

    @Test
    public void paddedCellDivider_usesIdenticalClipAtRestAndDuringSubpixelMotion() {
        final RecordingDividerDrawable divider = new RecordingDividerDrawable();
        final ProbeListView list = ProbeListView.createWithDivider(mHost.mActivity, divider, 4, 10);
        list.setPadding(12, 24, 12, 24);
        list.setClipToPadding(true);
        list.setAdapter(new FixedExtentRows(10, VIEWPORT - 24, CELL_SIZE));
        mHost.mount(list, VIEWPORT, VIEWPORT);

        // Scroll -115 px so the gap between cell 0 ([-91, 9]) and cell 1 ([19, 119]) places its
        // divider at y=[12, 16], strictly inside the top padding region [0, 24).
        host(list).scrollForInput(-115);

        divider.reset();
        host(list).mFramePipeline.setSubpixelOffset(0f);
        list.draw(new RecordingCanvas());
        final List<Rect> restBounds = new ArrayList<>(divider.mDrawnBounds);
        final List<Rect> restClips = new ArrayList<>(divider.mClipBounds);
        assertThat(restBounds).isNotEmpty();
        assertThat(restBounds).anyMatch(r -> r.top < 24 && r.bottom <= 24);
        assertThat(restClips).allMatch(c -> c.top == 0 && c.bottom == VIEWPORT);

        divider.reset();
        host(list).mFramePipeline.setSubpixelOffset(-0.35f);
        list.draw(new RecordingCanvas());
        // Exact same divider segments (including inside padding) drawn with identical unclipped
        // padding contract, shifted purely by dy = -0.35f.
        assertThat(divider.mDrawnBounds).isEqualTo(restBounds);
        assertThat(divider.mDrawnDy).isNotEmpty().allMatch(dy -> Math.abs(dy + 0.35f) < 1e-4f);
        assertThat(divider.mClipBounds).allMatch(c -> c.top <= 1 && c.bottom >= VIEWPORT);
    }

    private static final class RecordingDividerDrawable extends ColorDrawable {
        private final List<Rect> mDrawnBounds = new ArrayList<>();
        private final List<Rect> mClipBounds = new ArrayList<>();
        private final List<Float> mDrawnDy = new ArrayList<>();

        void reset() {
            mDrawnBounds.clear();
            mClipBounds.clear();
            mDrawnDy.clear();
        }

        @Override
        public void draw(final Canvas canvas) {
            mDrawnBounds.add(new Rect(getBounds()));
            final Rect clip = new Rect();
            canvas.getClipBounds(clip);
            mClipBounds.add(clip);
            if (canvas instanceof RecordingCanvas) {
                mDrawnDy.add(((RecordingCanvas) canvas).currentSubpixelDy());
            }
        }
    }
}
