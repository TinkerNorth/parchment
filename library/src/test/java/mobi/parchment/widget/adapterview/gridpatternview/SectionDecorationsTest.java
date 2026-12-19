// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class SectionDecorationsTest {
    private static final int HOST_SIZE = 200;
    private static final int HEADING_HEIGHT = 40;
    private static final int SAMPLE_X = HOST_SIZE / 2;
    private static final int INSIDE_HEADING_Y = HEADING_HEIGHT / 2;
    private static final int BELOW_HEADING_Y = HEADING_HEIGHT + 20;

    @Test
    public void pinClipRemainsUnallocatedForEmptyBackgroundAndHiddenHeadings() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity, View.VISIBLE);
        final Bitmap surface = createSurface();
        final Canvas canvas = new Canvas(surface);

        final SectionDecorations decorations = new SectionDecorations();
        assertNull(decorations.pinClip());

        decorations.draw(canvas, heading, true);
        assertNull(decorations.pinClip());

        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        decorations.draw(canvas, null, false);
        decorations.draw(canvas, heading, false);
        decorations.draw(canvas, null, true);
        assertNull(decorations.pinClip());
        assertEquals(2, callback.mBackgrounds);
        assertEquals(1, callback.mOverlays);

        heading.setVisibility(View.INVISIBLE);
        decorations.draw(canvas, heading, true);
        assertNull(decorations.pinClip());

        heading.setVisibility(View.GONE);
        decorations.draw(canvas, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(3, callback.mOverlays);

        decorations.clear();
        heading.setVisibility(View.VISIBLE);
        decorations.draw(canvas, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(3, callback.mOverlays);
    }

    @Test
    public void visibleAxisAlignedAndTranslatedPinnedOverlayClipsWithoutAllocatingPinClip() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity, View.VISIBLE);

        final SectionDecorations decorations = new SectionDecorations();
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final Bitmap firstFrame = createSurface();
        final Canvas firstCanvas = new Canvas(firstFrame);
        decorations.draw(firstCanvas, heading, true);

        assertNull(decorations.pinClip());
        assertEquals(1, callback.mOverlays);
        assertEquals(Color.TRANSPARENT, firstFrame.getPixel(SAMPLE_X, INSIDE_HEADING_Y));
        assertEquals(Color.BLUE, firstFrame.getPixel(SAMPLE_X, BELOW_HEADING_Y));

        heading.setTranslationY(30f);
        final Bitmap secondFrame = createSurface();
        final Canvas secondCanvas = new Canvas(secondFrame);
        decorations.draw(secondCanvas, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(2, callback.mOverlays);
        assertEquals(Color.BLUE, secondFrame.getPixel(SAMPLE_X, 10));
        assertEquals(Color.TRANSPARENT, secondFrame.getPixel(SAMPLE_X, 50));
        assertEquals(Color.BLUE, secondFrame.getPixel(SAMPLE_X, 90));

        decorations.clear();
        decorations.draw(secondCanvas, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(2, callback.mOverlays);

        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
        final Bitmap thirdFrame = createSurface();
        final Canvas thirdCanvas = new Canvas(thirdFrame);
        decorations.draw(thirdCanvas, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(3, callback.mOverlays);
        assertEquals(Color.BLUE, thirdFrame.getPixel(SAMPLE_X, 10));
        assertEquals(Color.TRANSPARENT, thirdFrame.getPixel(SAMPLE_X, 50));
        assertEquals(Color.BLUE, thirdFrame.getPixel(SAMPLE_X, 90));
    }

    @Test
    public void rotatedPinnedOverlayClipsHeadingAndReusesPinClipAcrossClearAndRecommit() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity, View.VISIBLE);
        heading.setPivotX(0f);
        heading.setPivotY(0f);
        heading.setRotation(30f);

        final SectionDecorations decorations = new SectionDecorations();
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final Bitmap firstFrame = createSurface();
        final Canvas firstCanvas = new Canvas(firstFrame);
        decorations.draw(firstCanvas, heading, true);

        final Path firstPath = decorations.pinClip();
        assertNotNull(firstPath);
        assertEquals(1, callback.mOverlays);
        assertEquals(Color.TRANSPARENT, firstFrame.getPixel(77, 67));
        assertEquals(Color.BLUE, firstFrame.getPixel(150, 10));
        assertEquals(Color.BLUE, firstFrame.getPixel(20, 150));

        final Bitmap secondFrame = createSurface();
        final Canvas secondCanvas = new Canvas(secondFrame);
        decorations.draw(secondCanvas, heading, true);
        assertSame(firstPath, decorations.pinClip());
        assertEquals(2, callback.mOverlays);
        assertEquals(Color.TRANSPARENT, secondFrame.getPixel(77, 67));
        assertEquals(Color.BLUE, secondFrame.getPixel(150, 10));
        assertEquals(Color.BLUE, secondFrame.getPixel(20, 150));

        decorations.clear();
        decorations.draw(secondCanvas, heading, true);
        assertSame(firstPath, decorations.pinClip());
        assertEquals(2, callback.mOverlays);

        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
        final Bitmap thirdFrame = createSurface();
        final Canvas thirdCanvas = new Canvas(thirdFrame);
        decorations.draw(thirdCanvas, heading, true);
        assertSame(firstPath, decorations.pinClip());
        assertEquals(3, callback.mOverlays);
        assertEquals(Color.TRANSPARENT, thirdFrame.getPixel(77, 67));
        assertEquals(Color.BLUE, thirdFrame.getPixel(150, 10));
        assertEquals(Color.BLUE, thirdFrame.getPixel(20, 150));
    }

    @Test
    public void subpixelContinuingSection_expandsRevealedEdgeBoundsAndClosesHairlineAcrossAxes() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        host.setPadding(10, 12, 14, 16);
        final int vpLeft = 10;
        final int vpTop = 12;
        final int vpRight = HOST_SIZE - 14;
        final int vpBottom = HOST_SIZE - 16;

        // 1. Vertical normal: long section continues past BOTH top and bottom edges.
        final BoundsRecordingDecoration verticalNormal = new BoundsRecordingDecoration();
        final PatternChapterIndex.Pixels vPixels = multiItemPixels(true, 6, 0, verticalNormal);
        final SectionDecorations vDec = new SectionDecorations();
        vDec.commit(host, vPixels, true, 120L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final Bitmap downBitmap = createSurface();
        vDec.draw(new Canvas(downBitmap), null, false, 0f, +0.4f, false);
        final SectionDrawBounds topExpanded = verticalNormal.mLastBounds;
        assertNotNull(topExpanded);
        assertEquals(vpTop - 1, topExpanded.getTop());
        assertEquals(vpBottom, topExpanded.getBottom());
        assertEquals(Color.BLUE, downBitmap.getPixel(SAMPLE_X, vpTop));
        assertEquals(Color.TRANSPARENT, downBitmap.getPixel(SAMPLE_X, vpTop - 1));

        // Repeated same-sign draws (and overlay) reuse the cached expanded SectionDrawBounds.
        vDec.draw(new Canvas(createSurface()), null, true, 0f, +0.2f, false);
        assertSame(topExpanded, verticalNormal.mLastBounds);

        final Bitmap upBitmap = createSurface();
        vDec.draw(new Canvas(upBitmap), null, false, 0f, -0.4f, false);
        final SectionDrawBounds bottomExpanded = verticalNormal.mLastBounds;
        assertNotNull(bottomExpanded);
        assertEquals(vpTop, bottomExpanded.getTop());
        assertEquals(vpBottom + 1, bottomExpanded.getBottom());
        assertEquals(Color.BLUE, upBitmap.getPixel(SAMPLE_X, vpBottom - 1));
        assertEquals(Color.TRANSPARENT, upBitmap.getPixel(SAMPLE_X, vpBottom));

        // Rest draw (0f) returns the unexpanded cachedBounds slot; clear() drops all references.
        vDec.draw(new Canvas(createSurface()), null, false, 0f, 0f, false);
        assertSame(vDec.cachedBounds(0), verticalNormal.mLastBounds);
        assertEquals(vpTop, verticalNormal.mLastBounds.getTop());
        assertEquals(vpBottom, verticalNormal.mLastBounds.getBottom());
        vDec.clear();
        assertEquals(0, vDec.retainedReferenceCount());

        // 2. Vertical reversed: section starts at leading=0 (physical bottom), continues past top.
        final BoundsRecordingDecoration verticalReversed = new BoundsRecordingDecoration();
        final PatternChapterIndex.Pixels vRevPixels = multiItemPixels(true, 6, 0, verticalReversed);
        final SectionDecorations vRevDec = new SectionDecorations();
        vRevDec.commit(host, vRevPixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, true);

        vRevDec.draw(new Canvas(createSurface()), null, false, 0f, +0.4f, false);
        assertEquals(vpTop - 1, verticalReversed.mLastBounds.getTop());
        assertEquals(vpBottom, verticalReversed.mLastBounds.getBottom());

        // Physical bottom corresponds to logical start=0 (does NOT continue past 0 -> no expand).
        vRevDec.draw(new Canvas(createSurface()), null, false, 0f, -0.4f, false);
        assertEquals(vpTop, verticalReversed.mLastBounds.getTop());
        assertEquals(vpBottom, verticalReversed.mLastBounds.getBottom());

        // 3. Horizontal normal: section continues past BOTH left and right edges.
        final BoundsRecordingDecoration horizontalNormal = new BoundsRecordingDecoration();
        final PatternChapterIndex.Pixels hPixels = multiItemPixels(false, 6, 0, horizontalNormal);
        final SectionDecorations hDec = new SectionDecorations();
        hDec.commit(host, hPixels, false, 120L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final Bitmap rightShiftBitmap = createSurface();
        hDec.draw(new Canvas(rightShiftBitmap), null, false, +0.4f, 0f, false);
        assertEquals(vpLeft - 1, horizontalNormal.mLastBounds.getLeft());
        assertEquals(vpRight, horizontalNormal.mLastBounds.getRight());
        assertEquals(Color.BLUE, rightShiftBitmap.getPixel(vpLeft, HOST_SIZE / 2));
        assertEquals(Color.TRANSPARENT, rightShiftBitmap.getPixel(vpLeft - 1, HOST_SIZE / 2));

        final Bitmap leftShiftBitmap = createSurface();
        hDec.draw(new Canvas(leftShiftBitmap), null, false, -0.4f, 0f, false);
        assertEquals(vpLeft, horizontalNormal.mLastBounds.getLeft());
        assertEquals(vpRight + 1, horizontalNormal.mLastBounds.getRight());
        assertEquals(Color.BLUE, leftShiftBitmap.getPixel(vpRight - 1, HOST_SIZE / 2));
        assertEquals(Color.TRANSPARENT, leftShiftBitmap.getPixel(vpRight, HOST_SIZE / 2));

        // 4. Horizontal reversed: starts at leading=0 (physical right), continues past left.
        final BoundsRecordingDecoration horizontalReversed = new BoundsRecordingDecoration();
        final PatternChapterIndex.Pixels hRevPixels =
                multiItemPixels(false, 6, 0, horizontalReversed);
        final SectionDecorations hRevDec = new SectionDecorations();
        hRevDec.commit(host, hRevPixels, false, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, true);

        hRevDec.draw(new Canvas(createSurface()), null, false, +0.4f, 0f, false);
        assertEquals(vpLeft - 1, horizontalReversed.mLastBounds.getLeft());
        assertEquals(vpRight, horizontalReversed.mLastBounds.getRight());

        hRevDec.draw(new Canvas(createSurface()), null, false, -0.4f, 0f, false);
        assertEquals(vpLeft, horizontalReversed.mLastBounds.getLeft());
        assertEquals(vpRight, horizontalReversed.mLastBounds.getRight());
    }

    @Test
    public void subpixelExactEdgeSectionAfterInterSectionGap_doesNotExpandOrBleedIntoGap() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final int gap = 20;

        // Vertical normal: section 1 starts right after section 0 + 20 px gap.
        final DrawColorDecoration section1Dec = new DrawColorDecoration();
        final PatternChapterIndex.Pixels vPixels = twoSectionWithGapPixels(true, gap, section1Dec);
        final PatternChapterIndex.SectionRange section0 = vPixels.section(0);
        final PatternChapterIndex.SectionRange section1 = vPixels.section(1);
        assertTrue(section1.mStart - section0.mOccupiedEnd == gap);

        final SectionDecorations vDec = new SectionDecorations();
        vDec.commit(
                host,
                vPixels,
                true,
                section1.mStart,
                0L,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                false);

        final Bitmap shiftedDown = createSurface();
        vDec.draw(new Canvas(shiftedDown), null, false, 0f, +0.4f, false);
        assertNotNull(section1Dec.mLastBounds);
        // Section 1 starts exactly at mViewport.top (0) after an inter-section gap -> no -1 expand.
        assertEquals(0, section1Dec.mLastBounds.getTop());
        assertEquals(0, section1Dec.mLastClip.top);

        // With dy = +0.6f, pixel center y=0.5 lies strictly inside the gap [0, 0.6) -> transparent.
        final Bitmap gapCheck = createSurface();
        vDec.draw(new Canvas(gapCheck), null, false, 0f, +0.6f, false);
        assertEquals(Color.TRANSPARENT, gapCheck.getPixel(SAMPLE_X, 0));
        assertEquals(Color.RED, gapCheck.getPixel(SAMPLE_X, 1));

        // Vertical reversed: section 1 starts at physical bottom (HOST_SIZE) after the gap.
        final DrawColorDecoration revDec = new DrawColorDecoration();
        final PatternChapterIndex.Pixels vRevPixels = twoSectionWithGapPixels(true, gap, revDec);
        final SectionDecorations vRev = new SectionDecorations();
        vRev.commit(
                host,
                vRevPixels,
                true,
                vRevPixels.section(1).mStart,
                0L,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                true);
        vRev.draw(new Canvas(createSurface()), null, false, 0f, -0.4f, false);
        assertEquals(HOST_SIZE, revDec.mLastBounds.getBottom());
        assertEquals(HOST_SIZE, revDec.mLastClip.bottom);

        // Horizontal normal: section 1 starts at physical left (0) after the gap.
        final DrawColorDecoration horizDec = new DrawColorDecoration();
        final PatternChapterIndex.Pixels hPixels = twoSectionWithGapPixels(false, gap, horizDec);
        final SectionDecorations hDec = new SectionDecorations();
        hDec.commit(
                host,
                hPixels,
                false,
                hPixels.section(1).mStart,
                0L,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                false);
        hDec.draw(new Canvas(createSurface()), null, false, +0.4f, 0f, false);
        assertEquals(0, horizDec.mLastBounds.getLeft());
        assertEquals(0, horizDec.mLastClip.left);
    }

    private static FrameLayout createHost(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        host.layout(0, 0, HOST_SIZE, HOST_SIZE);
        return host;
    }

    private static View createHeading(final Activity activity, final int visibility) {
        final View heading = new View(activity);
        heading.layout(0, 0, HOST_SIZE, HEADING_HEIGHT);
        heading.setVisibility(visibility);
        return heading;
    }

    private static Bitmap createSurface() {
        return Bitmap.createBitmap(HOST_SIZE, HOST_SIZE, Bitmap.Config.ARGB_8888);
    }

    private static PatternChapterIndex.Pixels decoratedPixels(final SectionDecoration callback) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(true, Collections.singletonList(tile));
        final SectionLayout layout =
                SectionLayout.rows().withPinnedHeader(HEADING_HEIGHT).withDecoration(callback);
        final PatternChapterIndex.Template fallback =
                new PatternChapterIndex.Template(true, Collections.singletonList(group));
        final PatternChapterIndex index =
                PatternChapterIndex.sections(fallback, new int[] {4}, new SectionLayout[] {layout});
        return index.measure(HOST_SIZE, 0, 1f);
    }

    private static PatternChapterIndex.Pixels multiItemPixels(
            final boolean vertical,
            final int count,
            final int cellSpacing,
            final SectionDecoration callback) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(tile));
        final SectionLayout layout = SectionLayout.rows().withDecoration(callback);
        final PatternChapterIndex.Template fallback =
                new PatternChapterIndex.Template(vertical, Collections.singletonList(group));
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback, new int[] {count}, new SectionLayout[] {layout});
        return index.measure(HOST_SIZE, cellSpacing, 1f);
    }

    private static PatternChapterIndex.Pixels twoSectionWithGapPixels(
            final boolean vertical, final int gap, final SectionDecoration secondSectionCallback) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(tile));
        final SectionLayout firstLayout = SectionLayout.rows();
        final SectionLayout secondLayout =
                SectionLayout.rows().withDecoration(secondSectionCallback);
        final PatternChapterIndex.Template fallback =
                new PatternChapterIndex.Template(vertical, Collections.singletonList(group));
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback,
                        new int[] {2, 4},
                        new SectionLayout[] {firstLayout, secondLayout});
        return index.measure(HOST_SIZE, gap, 1f);
    }

    private static final class BoundsRecordingDecoration implements SectionDecoration {
        private final Paint mPaint = new Paint();
        private SectionDrawBounds mLastBounds;

        BoundsRecordingDecoration() {
            mPaint.setColor(Color.BLUE);
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mLastBounds = bounds;
            canvas.drawRect(
                    bounds.getLeft(),
                    bounds.getTop(),
                    bounds.getRight(),
                    bounds.getBottom(),
                    mPaint);
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mLastBounds = bounds;
            canvas.drawRect(
                    bounds.getLeft(),
                    bounds.getTop(),
                    bounds.getRight(),
                    bounds.getBottom(),
                    mPaint);
        }
    }

    private static final class DrawColorDecoration implements SectionDecoration {
        private SectionDrawBounds mLastBounds;
        private final Rect mLastClip = new Rect();

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mLastBounds = bounds;
            canvas.getClipBounds(mLastClip);
            canvas.drawColor(Color.RED);
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {}
    }

    private static final class RecordingDecoration implements SectionDecoration {
        private final Paint mOverlayPaint = new Paint();
        private int mBackgrounds;
        private int mOverlays;

        RecordingDecoration() {
            mOverlayPaint.setColor(Color.BLUE);
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackgrounds++;
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mOverlays++;
            canvas.drawRect(
                    bounds.getLeft(),
                    bounds.getTop(),
                    bounds.getRight(),
                    bounds.getBottom(),
                    mOverlayPaint);
        }
    }
}
