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
import android.graphics.RectF;
import android.graphics.Region;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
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

    @Test
    public void multiPixelDragPrediction_expandsContinuingAndIncomingSectionsAndPadsApi25PinClip() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        host.setPadding(10, 12, 14, 16);
        final int vpTop = 12;
        final int vpBottom = HOST_SIZE - 16;

        // 1. Continuing section under multi-pixel ±15f renderOffset: zero unpainted band on real
        // Bitmap, outer mViewport clip respected, and dynamic bounds cache updates cleanly.
        final BoundsRecordingDecoration continuingDec = new BoundsRecordingDecoration();
        final PatternChapterIndex.Pixels contPixels = multiItemPixels(true, 6, 0, continuingDec);
        final SectionDecorations cont = new SectionDecorations();
        cont.commit(host, contPixels, true, 120L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final Bitmap shiftUp = createSurface();
        cont.draw(new Canvas(shiftUp), null, false, 0f, -15f, 0f);
        final SectionDrawBounds expanded15 = continuingDec.mLastBounds;
        assertNotNull(expanded15);
        assertEquals(vpTop, expanded15.getTop());
        assertEquals(vpBottom + 15, expanded15.getBottom());
        for (int y = vpBottom - 15; y < vpBottom; y++) {
            assertEquals("unpainted pixel at y=" + y, Color.BLUE, shiftUp.getPixel(SAMPLE_X, y));
        }
        assertEquals(Color.TRANSPARENT, shiftUp.getPixel(SAMPLE_X, vpBottom));

        // Same -15f magnitude on overlay pass reuses cached expanded SectionDrawBounds.
        cont.draw(new Canvas(createSurface()), null, true, 0f, -15f, 0f);
        assertSame(expanded15, continuingDec.mLastBounds);

        // Changing magnitude to -8f produces fresh bounds with exact +8 expansion.
        cont.draw(new Canvas(createSurface()), null, false, 0f, -8f, 0f);
        assertEquals(vpBottom + 8, continuingDec.mLastBounds.getBottom());

        final Bitmap shiftDown = createSurface();
        cont.draw(new Canvas(shiftDown), null, false, 0f, +15f, 0f);
        assertEquals(vpTop - 15, continuingDec.mLastBounds.getTop());
        for (int y = vpTop; y < vpTop + 15; y++) {
            assertEquals("unpainted pixel at y=" + y, Color.BLUE, shiftDown.getPixel(SAMPLE_X, y));
        }
        assertEquals(Color.TRANSPARENT, shiftDown.getPixel(SAMPLE_X, vpTop - 1));

        // 2. Continuing section with only 5 px before a 20 px inter-section gap expands by strictly
        // 5 px under dy = -15f (zero bleed into the gap!).
        final FrameLayout unpadded = createHost(activity);
        final DrawColorDecoration firstWithGap = new DrawColorDecoration();
        final BoundsRecordingDecoration incomingSecond = new BoundsRecordingDecoration();
        final PatternChapterIndex.Pixels twoSections =
                twoDecoratedSectionsWithGapPixels(true, 20, firstWithGap, incomingSecond);
        final PatternChapterIndex.SectionRange sec0 = twoSections.section(0);
        final PatternChapterIndex.SectionRange sec1 = twoSections.section(1);
        assertEquals(20L, sec1.mStart - sec0.mOccupiedEnd);
        // Position leading so sec0 ends 5 px past HOST_SIZE (205); gap is [205, 225); sec1 starts
        // at 225. First check 5 px continuation without incoming section:
        final SectionDecorations gapCheck = new SectionDecorations();
        gapCheck.commit(
                unpadded,
                twoSections,
                true,
                sec0.mOccupiedEnd - HOST_SIZE - 5L,
                0L,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                false,
                0,
                15);
        final Bitmap partialContBitmap = createSurface();
        gapCheck.draw(new Canvas(partialContBitmap), null, false, 0f, -15f, 0f);
        assertEquals(HOST_SIZE + 5, firstWithGap.mLastBounds.getBottom());
        // Host [0, 190) painted by sec0, [190, 200) is the 10 px of real inter-section gap.
        assertEquals(Color.RED, partialContBitmap.getPixel(SAMPLE_X, 189));
        for (int y = 190; y < HOST_SIZE; y++) {
            assertEquals(Color.TRANSPARENT, partialContBitmap.getPixel(SAMPLE_X, y));
        }

        // 3. Incoming off-viewport section starting 5 px below HOST_SIZE (gap [185, 205), sec1 at
        // 205) IS admitted when trailingAdmissionMargin = 15, hidden at dy = 0f, and painted across
        // [190, 200) under dy = -15f!
        final SectionDecorations incomingDec = new SectionDecorations();
        incomingDec.commit(
                unpadded,
                twoSections,
                true,
                sec1.mStart - HOST_SIZE - 5L,
                0L,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                false,
                0,
                15);
        final Bitmap restBitmap = createSurface();
        incomingDec.draw(new Canvas(restBitmap), null, false, 0f, 0f, 0f);
        assertEquals(Color.RED, restBitmap.getPixel(SAMPLE_X, 180));
        assertEquals(Color.TRANSPARENT, restBitmap.getPixel(SAMPLE_X, 195));

        final Bitmap incomingBitmap = createSurface();
        incomingDec.draw(new Canvas(incomingBitmap), null, false, 0f, -15f, 0f);
        assertEquals(Color.RED, incomingBitmap.getPixel(SAMPLE_X, 165));
        assertEquals(Color.TRANSPARENT, incomingBitmap.getPixel(SAMPLE_X, 180));
        for (int y = 190; y < HOST_SIZE; y++) {
            assertEquals(
                    "missing incoming section pixel at y=" + y,
                    Color.BLUE,
                    incomingBitmap.getPixel(SAMPLE_X, y));
        }

        // 4. Partial pinnedHeadingDelta (-10f while body shifts -15f) excludes shifted heading
        // [0, 30) in exact lockstep on API 26+ without allocating mPinClip, AND dynamic pad = 15 on
        // API 25 builds an EVEN_ODD Path padded by ±15 px around mViewport!
        final View heading = createHeading(activity, View.VISIBLE); // [0, 0, 200, 40]
        final RecordingDecoration overlayDec = new RecordingDecoration();
        final SectionDecorations pinDec = new SectionDecorations();
        pinDec.commit(
                unpadded,
                decoratedPixels(overlayDec),
                true,
                0L,
                0L,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                false);
        final Bitmap api26Bitmap = createSurface();
        pinDec.draw(new Canvas(api26Bitmap), heading, true, 0f, -15f, -10f);
        assertNull(pinDec.pinClip());
        assertEquals(Color.TRANSPARENT, api26Bitmap.getPixel(SAMPLE_X, 15));
        assertEquals(Color.TRANSPARENT, api26Bitmap.getPixel(SAMPLE_X, 29));
        assertEquals(Color.BLUE, api26Bitmap.getPixel(SAMPLE_X, 31));

        final Bitmap api25Bitmap = createSurface();
        final Canvas api25Canvas = new Canvas(api25Bitmap);
        pinDec.excludeHeading(api25Canvas, heading, Build.VERSION_CODES.N_MR1, 0f, -10f, 15);
        final Path pinPath = pinDec.pinClip();
        assertNotNull(pinPath);
        final RectF pathBounds = new RectF();
        pinPath.computeBounds(pathBounds, true);
        assertEquals(-15f, pathBounds.left, 0.01f);
        assertEquals(-15f, pathBounds.top, 0.01f);
        assertEquals(HOST_SIZE + 15f, pathBounds.right, 0.01f);
        assertEquals(HOST_SIZE + 15f, pathBounds.bottom, 0.01f);
        api25Canvas.drawColor(Color.BLUE);
        assertEquals(Color.TRANSPARENT, api25Bitmap.getPixel(SAMPLE_X, 15));
        assertEquals(Color.TRANSPARENT, api25Bitmap.getPixel(SAMPLE_X, 29));
        assertEquals(Color.BLUE, api25Bitmap.getPixel(SAMPLE_X, 31));
    }

    private static final class RecordingClipCanvas extends Canvas {
        final RectF mLastDiffRect = new RectF();
        Region.Op mLastDiffOp;
        int mDiffClipCalls;
        int mPathClipCalls;

        RecordingClipCanvas(final Bitmap bitmap) {
            super(bitmap);
        }

        @Override
        public boolean clipRect(final Rect rect) {
            return true;
        }

        @Override
        public boolean clipRect(final int left, final int top, final int right, final int bottom) {
            return true;
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean clipRect(final RectF rect, final Region.Op op) {
            mDiffClipCalls++;
            mLastDiffRect.set(rect);
            mLastDiffOp = op;
            return true;
        }

        @Override
        public boolean clipPath(final Path path) {
            mPathClipCalls++;
            return true;
        }
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N)
    public void api24AxisAlignedHeadingUsesHardwareRectDifferenceWithoutAllocatingPath() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity, View.VISIBLE);
        final RecordingDecoration overlayDec = new RecordingDecoration();
        final SectionDecorations decorations = new SectionDecorations();
        decorations.commit(
                host,
                decoratedPixels(overlayDec),
                true,
                0L,
                0L,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                false);

        final RecordingClipCanvas identityCanvas = new RecordingClipCanvas(createSurface());
        decorations.draw(identityCanvas, heading, true, 0f, -15f, -10f);
        assertNull(
                "API 21-25 axis-aligned heading must clip via rect DIFFERENCE without allocating"
                        + " Path",
                decorations.pinClip());
        assertEquals(1, identityCanvas.mDiffClipCalls);
        assertEquals(0, identityCanvas.mPathClipCalls);
        assertEquals(Region.Op.valueOf("DIFFERENCE"), identityCanvas.mLastDiffOp);
        assertEquals(0f, identityCanvas.mLastDiffRect.left, 0.01f);
        assertEquals(-10f, identityCanvas.mLastDiffRect.top, 0.01f);
        assertEquals(HOST_SIZE, identityCanvas.mLastDiffRect.right, 0.01f);
        assertEquals(HEADING_HEIGHT - 10f, identityCanvas.mLastDiffRect.bottom, 0.01f);

        // Translated heading (rectStaysRect() == true) also uses hardware rect DIFFERENCE.
        heading.setTranslationY(25f);
        final RecordingClipCanvas translatedCanvas = new RecordingClipCanvas(createSurface());
        decorations.draw(translatedCanvas, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(1, translatedCanvas.mDiffClipCalls);
        assertEquals(0, translatedCanvas.mPathClipCalls);
        assertEquals(25f, translatedCanvas.mLastDiffRect.top, 0.01f);
        assertEquals(HEADING_HEIGHT + 25f, translatedCanvas.mLastDiffRect.bottom, 0.01f);

        // Rotated heading (!rectStaysRect) falls back cleanly to the EVEN_ODD Path.
        heading.setTranslationY(0f);
        heading.setPivotX(HOST_SIZE / 2f);
        heading.setPivotY(HEADING_HEIGHT / 2f);
        heading.setRotation(30f);
        final RecordingClipCanvas rotatedCanvas = new RecordingClipCanvas(createSurface());
        decorations.draw(rotatedCanvas, heading, true);
        assertNotNull(decorations.pinClip());
        assertEquals(0, rotatedCanvas.mDiffClipCalls);
        assertEquals(1, rotatedCanvas.mPathClipCalls);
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

    private static PatternChapterIndex.Pixels twoDecoratedSectionsWithGapPixels(
            final boolean vertical,
            final int gap,
            final SectionDecoration firstCallback,
            final SectionDecoration secondCallback) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(tile));
        final SectionLayout firstLayout = SectionLayout.rows().withDecoration(firstCallback);
        final SectionLayout secondLayout = SectionLayout.rows().withDecoration(secondCallback);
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
