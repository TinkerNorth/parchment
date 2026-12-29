// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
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
public final class PinnedHeadingZAndDecorationsFastPathTest {
    private static final int HOST_SIZE = 200;
    private static final int HEADING_HEIGHT = 40;

    @Test
    public void pinnedHeadingZSkipsAllHitRectWorkWhenNoVisibleSiblingExceedsHeadingZ() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createAttachedHost(activity);

        final HitRectCountingView heading = new HitRectCountingView(activity);
        final HitRectCountingView overlapping = new HitRectCountingView(activity);
        final HitRectCountingView lower = new HitRectCountingView(activity);
        final HitRectCountingView invisibleElevated = new HitRectCountingView(activity);
        invisibleElevated.setVisibility(View.INVISIBLE);
        invisibleElevated.setElevation(12f);
        final HitRectCountingView goneElevated = new HitRectCountingView(activity);
        goneElevated.setVisibility(View.GONE);
        goneElevated.setElevation(15f);

        addLaidOut(host, overlapping, 0, 10, HOST_SIZE, 80);
        addLaidOut(host, lower, 0, 20, HOST_SIZE, 100);
        addLaidOut(host, invisibleElevated, 0, 0, HOST_SIZE, 40);
        addLaidOut(host, goneElevated, 0, 0, HOST_SIZE, 40);
        addLaidOut(host, heading, 0, 0, HOST_SIZE, 40);
        resetHitRectCounts(heading, overlapping, lower, invisibleElevated, goneElevated);

        final PinnedHeadingZ headingZ = new PinnedHeadingZ();
        headingZ.place(host, heading);
        host.getViewTreeObserver().dispatchOnPreDraw();
        host.getViewTreeObserver().dispatchOnPreDraw();

        assertEquals(0f, heading.getElevation(), 0f);
        assertEquals(0, heading.mHitRectCalls);
        assertEquals(0, overlapping.mHitRectCalls);
        assertEquals(0, lower.mHitRectCalls);
        assertEquals(0, invisibleElevated.mHitRectCalls);
        assertEquals(0, goneElevated.mHitRectCalls);

        heading.setElevation(8f);
        overlapping.setElevation(8f);
        lower.setElevation(4f);
        headingZ.place(host, heading);
        host.getViewTreeObserver().dispatchOnPreDraw();

        assertEquals(8f, heading.getElevation(), 0f);
        assertEquals(0, heading.mHitRectCalls);
        assertEquals(0, overlapping.mHitRectCalls);
        assertEquals(0, lower.mHitRectCalls);
        headingZ.clear();
    }

    @Test
    public void pinnedHeadingZLiftsSynchronouslyOnPlaceDynamicallyOnPreDrawAndRestoresElevation() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createAttachedHost(activity);

        final HitRectCountingView heading = new HitRectCountingView(activity);
        heading.setElevation(2f);
        heading.setTranslationZ(1f);
        final HitRectCountingView highSibling = new HitRectCountingView(activity);
        highSibling.setElevation(8f);
        final HitRectCountingView lowerSibling = new HitRectCountingView(activity);
        lowerSibling.setElevation(6f);

        addLaidOut(host, highSibling, 0, 10, HOST_SIZE, 80);
        addLaidOut(host, lowerSibling, 0, 10, HOST_SIZE, 80);
        addLaidOut(host, heading, 0, 0, HOST_SIZE, 40);
        resetHitRectCounts(heading, highSibling, lowerSibling);

        final PinnedHeadingZ headingZ = new PinnedHeadingZ();
        headingZ.place(host, heading);

        assertTrue(heading.getZ() > highSibling.getZ());
        assertEquals(1f, heading.getTranslationZ(), 0f);
        assertEquals(1, heading.mHitRectCalls);
        assertEquals(1, highSibling.mHitRectCalls);
        assertEquals(0, lowerSibling.mHitRectCalls);

        highSibling.setTranslationZ(15f);
        heading.setElevation(5f);
        heading.setTranslationZ(3f);
        host.getViewTreeObserver().dispatchOnPreDraw();

        assertTrue(heading.getZ() > highSibling.getZ());
        assertEquals(3f, heading.getTranslationZ(), 0f);

        highSibling.layout(0, 100, HOST_SIZE, 140);
        lowerSibling.layout(0, 100, HOST_SIZE, 140);
        host.getViewTreeObserver().dispatchOnPreDraw();

        assertEquals(5f, heading.getElevation(), 0f);
        assertEquals(3f, heading.getTranslationZ(), 0f);

        highSibling.layout(0, 10, HOST_SIZE, 80);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(heading.getZ() > highSibling.getZ());

        headingZ.clear();
        assertEquals(5f, heading.getElevation(), 0f);
        assertEquals(3f, heading.getTranslationZ(), 0f);

        resetHitRectCounts(heading, highSibling, lowerSibling);
        highSibling.setTranslationZ(30f);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(5f, heading.getElevation(), 0f);
        assertEquals(0, heading.mHitRectCalls);
        assertEquals(0, highSibling.mHitRectCalls);
    }

    @Test
    public void pinnedHeadingZShortCircuitsWhenClippedOutsidePaddingAndHandlesDetachOrHostMove() {
        final Activity activityA = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout hostA = createAttachedHost(activityA);
        hostA.setClipToPadding(true);
        hostA.setPadding(0, 40, 0, 0);

        final HitRectCountingView heading = new HitRectCountingView(activityA);
        final HitRectCountingView elevatedA = new HitRectCountingView(activityA);
        elevatedA.setElevation(10f);
        addLaidOut(hostA, elevatedA, 0, 0, HOST_SIZE, 80);
        addLaidOut(hostA, heading, 0, 0, HOST_SIZE, 30);
        resetHitRectCounts(heading, elevatedA);

        final PinnedHeadingZ headingZ = new PinnedHeadingZ();
        headingZ.place(hostA, heading);
        assertEquals(0f, heading.getElevation(), 0f);
        assertEquals(1, heading.mHitRectCalls);
        assertEquals(0, elevatedA.mHitRectCalls);

        heading.layout(0, 40, HOST_SIZE, 80);
        heading.setElevation(2f);
        headingZ.place(hostA, heading);
        assertTrue(heading.getZ() > elevatedA.getZ());

        hostA.removeView(heading);
        resetHitRectCounts(heading, elevatedA);
        elevatedA.setElevation(20f);
        hostA.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(0, heading.mHitRectCalls);
        assertEquals(0, elevatedA.mHitRectCalls);

        final Activity activityB = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout hostB = createAttachedHost(activityB);
        final HitRectCountingView siblingB = new HitRectCountingView(activityB);
        addLaidOut(hostB, siblingB, 0, 40, HOST_SIZE, 100);
        addLaidOut(hostB, heading, 0, 40, HOST_SIZE, 80);
        resetHitRectCounts(heading, siblingB);

        headingZ.place(hostB, heading);
        assertEquals(2f, heading.getElevation(), 0f);
        assertEquals(0, heading.mHitRectCalls);
        assertEquals(0, siblingB.mHitRectCalls);

        elevatedA.setElevation(30f);
        hostA.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(2f, heading.getElevation(), 0f);

        siblingB.setElevation(12f);
        hostB.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(heading.getZ() > siblingB.getZ());

        headingZ.clear();
        assertEquals(2f, heading.getElevation(), 0f);
    }

    @Test
    public void pinnedHeadingZGuardsSoleChildNullHostAndDetachedHeading() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createAttachedHost(activity);

        final HitRectCountingView soleHeading = new HitRectCountingView(activity);
        addLaidOut(host, soleHeading, 0, 0, HOST_SIZE, 40);
        resetHitRectCounts(soleHeading);

        final PinnedHeadingZ headingZ = new PinnedHeadingZ();
        headingZ.place(host, soleHeading);
        host.getViewTreeObserver().dispatchOnPreDraw();

        assertEquals(0f, soleHeading.getElevation(), 0f);
        assertEquals(0, soleHeading.mHitRectCalls);

        soleHeading.setElevation(3f);
        final HitRectCountingView elevated = new HitRectCountingView(activity);
        elevated.setElevation(10f);
        addLaidOut(host, elevated, 0, 10, HOST_SIZE, 80);
        headingZ.place(host, soleHeading);
        assertTrue(soleHeading.getZ() > 10f);

        // Passing a null host restores original elevation and detaches the observer without NPE.
        headingZ.place(null, soleHeading);
        assertEquals(3f, soleHeading.getElevation(), 0f);

        resetHitRectCounts(soleHeading, elevated);
        elevated.setElevation(25f);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(3f, soleHeading.getElevation(), 0f);
        assertEquals(0, soleHeading.mHitRectCalls);
        assertEquals(0, elevated.mHitRectCalls);

        // Passing a detached heading whose parent != host does no hit-rect or elevation work.
        final HitRectCountingView detachedHeading = new HitRectCountingView(activity);
        detachedHeading.layout(0, 0, HOST_SIZE, 40);
        detachedHeading.setElevation(2f);
        resetHitRectCounts(detachedHeading, elevated);

        headingZ.place(host, detachedHeading);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(2f, detachedHeading.getElevation(), 0f);
        assertEquals(0, detachedHeading.mHitRectCalls);
        assertEquals(0, elevated.mHitRectCalls);
        headingZ.clear();
    }

    @Test
    public void pinnedHeadingZReusesLazyBoundsAcrossAscendingSiblingsAndTransformedHeading() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createAttachedHost(activity);

        final HitRectCountingView midSibling = new HitRectCountingView(activity);
        midSibling.setElevation(6f);
        final HitRectCountingView topSibling = new HitRectCountingView(activity);
        topSibling.setElevation(10f);
        final HitRectCountingView heading = new HitRectCountingView(activity);
        heading.setElevation(1f);

        addLaidOut(host, midSibling, 0, 10, HOST_SIZE, 80);
        addLaidOut(host, topSibling, 0, 20, HOST_SIZE, 90);
        addLaidOut(host, heading, 0, 0, HOST_SIZE, 40);
        resetHitRectCounts(heading, midSibling, topSibling);

        final PinnedHeadingZ headingZ = new PinnedHeadingZ();
        headingZ.place(host, heading);

        assertEquals(1, heading.mHitRectCalls);
        assertEquals(1, midSibling.mHitRectCalls);
        assertEquals(1, topSibling.mHitRectCalls);
        assertTrue(heading.getZ() > 10f);

        headingZ.clear();
        assertEquals(1f, heading.getElevation(), 0f);

        // Verify transformed heading (translation, scale, rotation) lifts when moved over sibling.
        host.removeAllViews();
        final HitRectCountingView elevated = new HitRectCountingView(activity);
        elevated.setElevation(12f);
        final HitRectCountingView transformed = new HitRectCountingView(activity);
        transformed.setElevation(1f);
        addLaidOut(host, elevated, 40, 50, 120, 90);
        addLaidOut(host, transformed, 0, 0, 80, 40);

        headingZ.place(host, transformed);
        assertEquals(1f, transformed.getElevation(), 0f);

        transformed.setTranslationX(20f);
        transformed.setTranslationY(30f);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(transformed.getZ() > 12f);

        transformed.setTranslationX(0f);
        transformed.setTranslationY(0f);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(1f, transformed.getElevation(), 0f);

        transformed.setPivotX(0f);
        transformed.setPivotY(0f);
        transformed.setScaleX(2f);
        transformed.setScaleY(2f);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(transformed.getZ() > 12f);

        transformed.setScaleX(1f);
        transformed.setScaleY(1f);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(1f, transformed.getElevation(), 0f);

        transformed.setRotation(45f);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(transformed.getZ() > 12f);

        headingZ.clear();
        assertEquals(1f, transformed.getElevation(), 0f);
    }

    @Test
    public void commitWithoutDrawAllocatesNoSectionDrawBoundsAndGrowsBackingArrays() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final RecordingDecoration[] callbacks = new RecordingDecoration[6];
        for (int i = 0; i < callbacks.length; i++) callbacks[i] = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = sixBandPixels(callbacks);
        final SectionDecorations decorations = new SectionDecorations();

        for (long leading = 0L; leading <= 20L; leading += 10L) {
            decorations.commit(
                    host, pixels, true, leading, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
            assertTrue(decorations.hasVisibleDecorations());
            assertEquals(6, decorations.visibleCount());
            for (int i = 0; i < 6; i++) {
                assertNull(decorations.cachedBounds(i));
            }
        }

        // At leading=20: slot 0 is [0, 10), slot 1 is [10, 40), slot 2 is [40, 70), etc.
        // Clipping to [10, 40) must materialize only slot 1 and leave clipped-out slots null.
        final Bitmap bitmap = createSurface();
        final Canvas canvas = new Canvas(bitmap);
        canvas.save();
        canvas.clipRect(0, 10, HOST_SIZE, 40);
        decorations.draw(canvas, null, false);
        canvas.restore();

        assertNull(decorations.cachedBounds(0));
        assertNotNull(decorations.cachedBounds(1));
        assertNull(decorations.cachedBounds(2));
        assertNull(decorations.cachedBounds(3));
        assertNull(decorations.cachedBounds(4));
        assertNull(decorations.cachedBounds(5));
        assertEquals(0, callbacks[0].mBackgrounds);
        assertEquals(1, callbacks[1].mBackgrounds);
        assertEquals(0, callbacks[2].mBackgrounds);
    }

    @Test
    public void boundsCacheReusesImmutableInstanceAcrossPassesAndPreservesOldSnapshotOnScroll() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = singlePinnedSectionPixels(callback);
        final SectionDecorations decorations = new SectionDecorations();

        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
        assertTrue(decorations.consumeRedrawNeeded());
        assertNull(decorations.cachedBounds(0));

        final Canvas canvas = new Canvas(createSurface());
        decorations.draw(canvas, null, false);
        final SectionDrawBounds initialBackground = callback.mLastBackground;
        assertNotNull(initialBackground);
        assertSame(initialBackground, decorations.cachedBounds(0));
        assertEquals(0L, initialBackground.getViewportStart());
        final int initialTop = initialBackground.getTop();
        final int initialBottom = initialBackground.getBottom();

        decorations.draw(canvas, null, true);
        assertSame(initialBackground, callback.mLastOverlay);

        // Identical commit preserves cached bounds without scheduling a redraw.
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
        assertFalse(decorations.consumeRedrawNeeded());
        assertSame(initialBackground, decorations.cachedBounds(0));

        // Repeated redraws deliver the exact same immutable SectionDrawBounds instance.
        decorations.draw(canvas, null, false);
        decorations.draw(canvas, null, true);
        assertSame(initialBackground, callback.mLastBackground);
        assertSame(initialBackground, callback.mLastOverlay);

        // Scrolling commits fresh geometry lazily without mutating the earlier snapshot.
        decorations.commit(
                host, pixels, true, 25L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
        assertTrue(decorations.consumeRedrawNeeded());
        assertNull(decorations.cachedBounds(0));
        assertEquals(0L, initialBackground.getViewportStart());
        assertEquals(initialTop, initialBackground.getTop());
        assertEquals(initialBottom, initialBackground.getBottom());

        decorations.draw(canvas, null, false);
        final SectionDrawBounds scrolledBackground = callback.mLastBackground;
        assertNotNull(scrolledBackground);
        assertNotSame(initialBackground, scrolledBackground);
        assertEquals(25L, scrolledBackground.getViewportStart());
        assertEquals(0L, initialBackground.getViewportStart());

        decorations.draw(canvas, null, true);
        assertSame(scrolledBackground, callback.mLastOverlay);
    }

    @Test
    public void api26AxisAlignedTranslatedAndScaledHeadingsUseClipOutRectWithoutPinClipPath() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity);
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = singlePinnedSectionPixels(callback);
        final SectionDecorations decorations = new SectionDecorations();
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        // 1. Axis-aligned untransformed heading: clipOutRect(int, int, int, int).
        final Bitmap axisBitmap = createSurface();
        decorations.draw(new Canvas(axisBitmap), heading, true);
        assertNull(decorations.pinClip());
        assertEquals(Color.TRANSPARENT, axisBitmap.getPixel(100, 20));
        assertEquals(Color.BLUE, axisBitmap.getPixel(100, 60));

        final RecordingCanvas axisRecord = new RecordingCanvas(createSurface());
        decorations.draw(axisRecord, heading, true);
        assertEquals(1, axisRecord.mClipOutRectIntCalls);
        assertEquals(0, axisRecord.mClipOutRectFCalls);
        assertEquals(0, axisRecord.mClipOutPathCalls);
        assertEquals(0, axisRecord.mClipPathCalls);
        assertEquals(new Rect(0, 0, HOST_SIZE, HEADING_HEIGHT), axisRecord.mLastClipOutIntRect);
        assertNull(decorations.pinClip());

        // 2. Translated heading: clipOutRect(RectF) for [0, 200) x [30, 70).
        heading.setTranslationY(30f);
        final Bitmap translatedBitmap = createSurface();
        decorations.draw(new Canvas(translatedBitmap), heading, true);
        assertNull(decorations.pinClip());
        assertEquals(Color.BLUE, translatedBitmap.getPixel(100, 10));
        assertEquals(Color.TRANSPARENT, translatedBitmap.getPixel(100, 50));
        assertEquals(Color.BLUE, translatedBitmap.getPixel(100, 90));

        final RecordingCanvas translatedRecord = new RecordingCanvas(createSurface());
        decorations.draw(translatedRecord, heading, true);
        assertEquals(0, translatedRecord.mClipOutRectIntCalls);
        assertEquals(1, translatedRecord.mClipOutRectFCalls);
        assertEquals(0, translatedRecord.mClipOutPathCalls);
        assertEquals(0, translatedRecord.mClipPathCalls);
        assertEquals(new RectF(0f, 30f, HOST_SIZE, 70f), translatedRecord.mLastClipOutRectF);
        assertNull(decorations.pinClip());

        // 3. Scaled heading around origin: clipOutRect(RectF) for [0, 100) x [0, 20).
        heading.setTranslationY(0f);
        heading.setPivotX(0f);
        heading.setPivotY(0f);
        heading.setScaleX(0.5f);
        heading.setScaleY(0.5f);
        final Bitmap scaledBitmap = createSurface();
        decorations.draw(new Canvas(scaledBitmap), heading, true);
        assertNull(decorations.pinClip());
        assertEquals(Color.TRANSPARENT, scaledBitmap.getPixel(50, 10));
        assertEquals(Color.BLUE, scaledBitmap.getPixel(150, 10));
        assertEquals(Color.BLUE, scaledBitmap.getPixel(50, 30));

        final RecordingCanvas scaledRecord = new RecordingCanvas(createSurface());
        decorations.draw(scaledRecord, heading, true);
        assertEquals(0, scaledRecord.mClipOutRectIntCalls);
        assertEquals(1, scaledRecord.mClipOutRectFCalls);
        assertEquals(0, scaledRecord.mClipOutPathCalls);
        assertEquals(0, scaledRecord.mClipPathCalls);
        assertEquals(new RectF(0f, 0f, 100f, 20f), scaledRecord.mLastClipOutRectF);
        assertNull(decorations.pinClip());
    }

    @Test
    public void api26RotatedHeadingUsesClipOutPathReusingPinClipWithExactPixelExclusion() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity);
        heading.setPivotX(0f);
        heading.setPivotY(0f);
        heading.setRotation(30f);

        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = singlePinnedSectionPixels(callback);
        final SectionDecorations decorations = new SectionDecorations();
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final Bitmap bitmap = createSurface();
        decorations.draw(new Canvas(bitmap), heading, true);
        final Path firstPath = decorations.pinClip();
        assertNotNull(firstPath);
        assertEquals(Path.FillType.WINDING, firstPath.getFillType());
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(77, 67));
        assertEquals(Color.BLUE, bitmap.getPixel(150, 10));
        assertEquals(Color.BLUE, bitmap.getPixel(20, 150));

        final RecordingCanvas record = new RecordingCanvas(createSurface());
        decorations.draw(record, heading, true);
        assertSame(firstPath, decorations.pinClip());
        assertEquals(0, record.mClipOutRectIntCalls);
        assertEquals(0, record.mClipOutRectFCalls);
        assertEquals(1, record.mClipOutPathCalls);
        assertEquals(0, record.mClipPathCalls);
        assertSame(firstPath, record.mLastClipPath);
        assertEquals(Path.FillType.WINDING, record.mLastClipFillType);
    }

    @Test
    @Config(sdk = 24)
    public void preApi26UsesEvenOddClipPathAndReusesPinClip() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity);
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = singlePinnedSectionPixels(callback);
        final SectionDecorations decorations = new SectionDecorations();
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        // Axis-aligned and translated headings on API 21-25 take the hardware rect DIFFERENCE
        // fast path without allocating mPinClip.
        final RecordingCanvas firstRecord = new RecordingCanvas(createSurface());
        decorations.draw(firstRecord, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(1, firstRecord.mClipRectDifferenceCalls);
        assertEquals(0, firstRecord.mClipPathCalls);
        assertEquals(0, firstRecord.mClipOutRectIntCalls);
        assertEquals(0, firstRecord.mClipOutRectFCalls);
        assertEquals(0, firstRecord.mClipOutPathCalls);
        assertEquals(1, callback.mOverlays);

        heading.setTranslationY(20f);
        final RecordingCanvas secondRecord = new RecordingCanvas(createSurface());
        decorations.draw(secondRecord, heading, true);
        assertNull(decorations.pinClip());
        assertEquals(1, secondRecord.mClipRectDifferenceCalls);
        assertEquals(0, secondRecord.mClipPathCalls);
        assertEquals(2, callback.mOverlays);

        // Rotated headings (!rectStaysRect) fall back to EVEN_ODD clipPath and reuse mPinClip.
        heading.setTranslationY(0f);
        heading.setPivotX(HOST_SIZE / 2f);
        heading.setPivotY(HEADING_HEIGHT / 2f);
        heading.setRotation(30f);
        final RecordingCanvas rotatedFirst = new RecordingCanvas(createSurface());
        decorations.draw(rotatedFirst, heading, true);
        final Path firstPath = decorations.pinClip();
        assertNotNull(firstPath);
        assertEquals(1, rotatedFirst.mClipPathCalls);
        assertSame(firstPath, rotatedFirst.mLastClipPath);
        assertEquals(Path.FillType.EVEN_ODD, rotatedFirst.mLastClipFillType);
        assertEquals(3, callback.mOverlays);

        heading.setRotation(45f);
        final RecordingCanvas rotatedSecond = new RecordingCanvas(createSurface());
        decorations.draw(rotatedSecond, heading, true);
        assertSame(firstPath, decorations.pinClip());
        assertEquals(1, rotatedSecond.mClipPathCalls);
        assertEquals(Path.FillType.EVEN_ODD, rotatedSecond.mLastClipFillType);
        assertEquals(4, callback.mOverlays);
    }

    @Test
    public void preApi26EvenOddClipPathExcludesAxisAlignedAndRotatedHeadingPixelsAccurately() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = createHeading(activity);
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = singlePinnedSectionPixels(callback);
        final SectionDecorations decorations = new SectionDecorations();
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final Paint blue = new Paint();
        blue.setColor(Color.BLUE);

        final Bitmap axisBitmap = createSurface();
        final Canvas axisCanvas = new Canvas(axisBitmap);
        decorations.excludeHeading(axisCanvas, heading, Build.VERSION_CODES.N);
        axisCanvas.drawRect(0f, 0f, HOST_SIZE, HOST_SIZE, blue);

        final Path firstPath = decorations.pinClip();
        assertNotNull(firstPath);
        assertEquals(Path.FillType.EVEN_ODD, firstPath.getFillType());
        assertEquals(Color.TRANSPARENT, axisBitmap.getPixel(100, 20));
        assertEquals(Color.BLUE, axisBitmap.getPixel(100, 60));

        heading.setPivotX(0f);
        heading.setPivotY(0f);
        heading.setRotation(30f);
        final Bitmap rotatedBitmap = createSurface();
        final Canvas rotatedCanvas = new Canvas(rotatedBitmap);
        decorations.excludeHeading(rotatedCanvas, heading, Build.VERSION_CODES.N);
        rotatedCanvas.drawRect(0f, 0f, HOST_SIZE, HOST_SIZE, blue);

        assertSame(firstPath, decorations.pinClip());
        assertEquals(Path.FillType.EVEN_ODD, firstPath.getFillType());
        assertEquals(Color.TRANSPARENT, rotatedBitmap.getPixel(77, 67));
        assertEquals(Color.BLUE, rotatedBitmap.getPixel(150, 10));
        assertEquals(Color.BLUE, rotatedBitmap.getPixel(20, 150));
    }

    @Test
    public void zeroDimensionHeadingSkipsClippingWithoutAllocatingPinClip() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = singlePinnedSectionPixels(callback);
        final SectionDecorations decorations = new SectionDecorations();
        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        final View zeroWidth = new View(activity);
        zeroWidth.layout(0, 0, 0, HEADING_HEIGHT);
        final View zeroHeight = new View(activity);
        zeroHeight.layout(0, 0, HOST_SIZE, 0);

        final Bitmap widthBitmap = createSurface();
        decorations.draw(new Canvas(widthBitmap), zeroWidth, true);
        assertNull(decorations.pinClip());
        assertEquals(Color.BLUE, widthBitmap.getPixel(10, 20));

        final Bitmap heightBitmap = createSurface();
        decorations.draw(new Canvas(heightBitmap), zeroHeight, true);
        assertNull(decorations.pinClip());
        assertEquals(Color.BLUE, heightBitmap.getPixel(100, 20));

        final RecordingCanvas record = new RecordingCanvas(createSurface());
        decorations.draw(record, zeroWidth, true);
        decorations.draw(record, zeroHeight, true);
        decorations.excludeHeading(record, zeroWidth, Build.VERSION_CODES.N);
        decorations.excludeHeading(record, zeroHeight, Build.VERSION_CODES.N);
        assertNull(decorations.pinClip());
        assertEquals(0, record.mClipOutRectIntCalls);
        assertEquals(0, record.mClipOutRectFCalls);
        assertEquals(0, record.mClipOutPathCalls);
        assertEquals(0, record.mClipPathCalls);
    }

    @Test
    public void reentrantClearInsideDrawBackgroundAbortsOverlayRemainingSectionsAndNullsSlots() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final SectionDecorations decorations = new SectionDecorations();
        final ClearingDecoration first = new ClearingDecoration(decorations);
        final RecordingDecoration second = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = twoBandPixels(first, second);

        decorations.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
        assertEquals(2, decorations.visibleCount());
        assertTrue(decorations.retainedReferenceCount() > 0);

        final Canvas canvas = new Canvas(createSurface());
        decorations.draw(canvas, null, false);
        decorations.draw(canvas, null, true);

        assertEquals(1, first.mBackgrounds);
        assertEquals(0, first.mOverlays);
        assertEquals(0, second.mBackgrounds);
        assertEquals(0, second.mOverlays);
        assertFalse(decorations.hasVisibleDecorations());
        assertEquals(0, decorations.visibleCount());
        assertEquals(0, decorations.retainedReferenceCount());
    }

    @Test
    public void api26NegativeScaleNonZeroOriginAndSubPixelTranslationMatchPreApi26PixelsExactly() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final View heading = new View(activity);
        heading.layout(20, 10, 140, 50);

        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = singlePinnedSectionPixels(callback);
        final SectionDecorations api26 = new SectionDecorations();
        final SectionDecorations preApi26 = new SectionDecorations();
        api26.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);
        preApi26.commit(host, pixels, true, 0L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, false);

        // 1. Negative mirror scale (scaleX = -1f around local center pivotX = 60f).
        heading.setPivotX(60f);
        heading.setPivotY(20f);
        heading.setScaleX(-1f);
        assertApi26ClipOutRectMatchesPreApi26(
                api26, preApi26, heading, new RectF(20f, 10f, 140f, 50f));

        // 2. Negative fractional scale (scaleX = -0.5f around pivotX = 60f -> [50, 110]x[10, 50]).
        heading.setScaleX(-0.5f);
        assertApi26ClipOutRectMatchesPreApi26(
                api26, preApi26, heading, new RectF(50f, 10f, 110f, 50f));

        // 3. Non-zero (left, top) + scale + integer translation matches pre-API 26 bit-for-bit.
        heading.setPivotX(0f);
        heading.setPivotY(0f);
        heading.setScaleX(0.5f);
        heading.setScaleY(0.75f);
        heading.setTranslationY(10f);
        assertApi26ClipOutRectMatchesPreApi26(
                api26, preApi26, heading, new RectF(20f, 20f, 80f, 50f));

        // 4. Sub-pixel translation (translationY = 10.5f) + non-zero (left, top) + scale preserves
        // exact fractional RectF coordinates [20, 80] x [20.5, 50.5]. On Android/Skia, clipOutRect
        // uses aliased pixel rounding (doAA=false -> [21, 51)) while clipPath anti-aliases the two
        // fractional .5f boundary rows (y=20, y=50); every other pixel matches identically.
        heading.setTranslationY(10.5f);
        final RectF subPixelRect = new RectF(20f, 20.5f, 80f, 50.5f);
        final RecordingCanvas record = new RecordingCanvas(createSurface());
        api26.draw(record, heading, true);
        assertNull(api26.pinClip());
        assertEquals(0, record.mClipOutRectIntCalls);
        assertEquals(1, record.mClipOutRectFCalls);
        assertEquals(0, record.mClipOutPathCalls);
        assertEquals(0, record.mClipPathCalls);
        assertEquals(subPixelRect, record.mLastClipOutRectF);

        final Bitmap api26Bitmap = createSurface();
        api26.draw(new Canvas(api26Bitmap), heading, true);
        assertNull(api26.pinClip());

        final Bitmap preApi26Bitmap = renderPreApi26Exclusion(preApi26, heading);
        for (int y = 0; y < HOST_SIZE; y++) {
            for (int x = 0; x < HOST_SIZE; x++) {
                final boolean onSubPixelEdge = (y == 20 || y == 50) && x >= 20 && x < 80;
                if (onSubPixelEdge) {
                    assertEquals(
                            y == 20 ? Color.BLUE : Color.TRANSPARENT, api26Bitmap.getPixel(x, y));
                    assertEquals(Color.argb(128, 0, 0, 255), preApi26Bitmap.getPixel(x, y));
                } else {
                    assertEquals(preApi26Bitmap.getPixel(x, y), api26Bitmap.getPixel(x, y));
                }
            }
        }
        assertEquals(Color.TRANSPARENT, api26Bitmap.getPixel(50, 35));
        assertEquals(Color.BLUE, api26Bitmap.getPixel(50, 15));
        assertEquals(Color.BLUE, api26Bitmap.getPixel(50, 55));
        assertEquals(Color.BLUE, api26Bitmap.getPixel(100, 35));
    }

    @Test
    public void horizontalReversedCommitMaterializesReversedBoundsLazilyAndCachesAcrossPasses() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = new FrameLayout(activity);
        host.setPadding(10, 8, 20, 12);
        host.layout(0, 0, HOST_SIZE, 100);

        final RecordingDecoration first = new RecordingDecoration();
        final RecordingDecoration second = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = horizontalTwoBandPixels(first, second, 80);
        final SectionDecorations decorations = new SectionDecorations();

        decorations.commit(
                host, pixels, false, 15L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, true);
        assertTrue(decorations.hasVisibleDecorations());
        assertTrue(decorations.consumeRedrawNeeded());
        assertEquals(2, decorations.visibleCount());
        assertNull(decorations.cachedBounds(0));
        assertNull(decorations.cachedBounds(1));

        final Canvas canvas =
                new Canvas(Bitmap.createBitmap(HOST_SIZE, 100, Bitmap.Config.ARGB_8888));
        decorations.draw(canvas, null, false);

        final SectionDrawBounds bounds0 = first.mLastBackground;
        final SectionDrawBounds bounds1 = second.mLastBackground;
        assertNotNull(bounds0);
        assertNotNull(bounds1);
        assertSame(bounds0, decorations.cachedBounds(0));
        assertSame(bounds1, decorations.cachedBounds(1));

        // extent=200, physicalEnd=180 -> edge=20. At leading=15:
        // section 0 [0,60): logical [20,65) -> reversed left=200-65=135, right=200-20=180.
        // section 1 [60,110): logical [65,115) -> reversed left=200-115=85, right=200-65=135.
        assertFalse(bounds0.isVertical());
        assertEquals(15L, bounds0.getViewportStart());
        assertEquals(0L, bounds0.getSectionStart());
        assertEquals(60L, bounds0.getSectionEnd());
        assertEquals(135, bounds0.getLeft());
        assertEquals(8, bounds0.getTop());
        assertEquals(180, bounds0.getRight());
        assertEquals(88, bounds0.getBottom());

        assertFalse(bounds1.isVertical());
        assertEquals(15L, bounds1.getViewportStart());
        assertEquals(60L, bounds1.getSectionStart());
        assertEquals(110L, bounds1.getSectionEnd());
        assertEquals(85, bounds1.getLeft());
        assertEquals(8, bounds1.getTop());
        assertEquals(135, bounds1.getRight());
        assertEquals(88, bounds1.getBottom());

        decorations.draw(canvas, null, true);
        assertSame(bounds0, first.mLastOverlay);
        assertSame(bounds1, second.mLastOverlay);

        // Identical commit and redraw reuse the exact immutable instances.
        decorations.commit(
                host, pixels, false, 15L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, true);
        assertFalse(decorations.consumeRedrawNeeded());
        decorations.draw(canvas, null, false);
        decorations.draw(canvas, null, true);
        assertSame(bounds0, first.mLastBackground);
        assertSame(bounds0, first.mLastOverlay);
        assertSame(bounds1, second.mLastBackground);
        assertSame(bounds1, second.mLastOverlay);

        // Scroll to leading=35 invalidates cache lazily without mutating previous snapshots.
        decorations.commit(
                host, pixels, false, 35L, 0L, Integer.MIN_VALUE, Integer.MAX_VALUE, true);
        assertTrue(decorations.consumeRedrawNeeded());
        assertNull(decorations.cachedBounds(0));
        assertNull(decorations.cachedBounds(1));
        assertEquals(135, bounds0.getLeft());
        assertEquals(180, bounds0.getRight());
        assertEquals(85, bounds1.getLeft());
        assertEquals(135, bounds1.getRight());

        decorations.draw(canvas, null, false);
        final SectionDrawBounds scrolled0 = first.mLastBackground;
        final SectionDrawBounds scrolled1 = second.mLastBackground;
        assertNotSame(bounds0, scrolled0);
        assertNotSame(bounds1, scrolled1);
        assertEquals(155, scrolled0.getLeft());
        assertEquals(180, scrolled0.getRight());
        assertEquals(105, scrolled1.getLeft());
        assertEquals(155, scrolled1.getRight());
        assertEquals(135, bounds0.getLeft());
        assertEquals(85, bounds1.getLeft());
    }

    private static void assertApi26ClipOutRectMatchesPreApi26(
            final SectionDecorations api26,
            final SectionDecorations preApi26,
            final View heading,
            final RectF expectedRect) {
        final RecordingCanvas record = new RecordingCanvas(createSurface());
        api26.draw(record, heading, true);
        assertNull(api26.pinClip());
        assertEquals(0, record.mClipOutRectIntCalls);
        assertEquals(1, record.mClipOutRectFCalls);
        assertEquals(0, record.mClipOutPathCalls);
        assertEquals(0, record.mClipPathCalls);
        assertEquals(expectedRect, record.mLastClipOutRectF);

        final Bitmap api26Bitmap = createSurface();
        api26.draw(new Canvas(api26Bitmap), heading, true);
        assertNull(api26.pinClip());

        final Bitmap preApi26Bitmap = renderPreApi26Exclusion(preApi26, heading);
        assertTrue(api26Bitmap.sameAs(preApi26Bitmap));
    }

    private static Bitmap renderPreApi26Exclusion(
            final SectionDecorations preApi26, final View heading) {
        final Paint blue = new Paint();
        blue.setColor(Color.BLUE);
        final Bitmap preApi26Bitmap = createSurface();
        final Canvas preApi26Canvas = new Canvas(preApi26Bitmap);
        preApi26Canvas.save();
        preApi26.excludeHeading(preApi26Canvas, heading, Build.VERSION_CODES.N);
        preApi26Canvas.clipRect(0, 0, HOST_SIZE, HOST_SIZE);
        preApi26Canvas.drawRect(0f, 0f, HOST_SIZE, HOST_SIZE, blue);
        preApi26Canvas.restore();
        assertNotNull(preApi26.pinClip());
        return preApi26Bitmap;
    }

    private static FrameLayout createHost(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        host.layout(0, 0, HOST_SIZE, HOST_SIZE);
        return host;
    }

    private static FrameLayout createAttachedHost(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        host.measure(
                View.MeasureSpec.makeMeasureSpec(HOST_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HOST_SIZE, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, HOST_SIZE, HOST_SIZE);
        return host;
    }

    private static View createHeading(final Activity activity) {
        final View heading = new View(activity);
        heading.layout(0, 0, HOST_SIZE, HEADING_HEIGHT);
        return heading;
    }

    private static void addLaidOut(
            final FrameLayout host,
            final View child,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        host.addView(child);
        child.layout(left, top, right, bottom);
    }

    private static void resetHitRectCounts(final HitRectCountingView... views) {
        for (final HitRectCountingView view : views) view.mHitRectCalls = 0;
    }

    private static Bitmap createSurface() {
        return Bitmap.createBitmap(HOST_SIZE, HOST_SIZE, Bitmap.Config.ARGB_8888);
    }

    private static PatternChapterIndex.Pixels singlePinnedSectionPixels(
            final SectionDecoration callback) {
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

    private static PatternChapterIndex.Pixels sixBandPixels(final SectionDecoration[] callbacks) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(true, Collections.singletonList(tile));
        final PatternChapterIndex.Template fallback =
                new PatternChapterIndex.Template(true, Collections.singletonList(group));
        final int[] counts = new int[callbacks.length];
        final SectionLayout[] layouts = new SectionLayout[callbacks.length];
        for (int i = 0; i < callbacks.length; i++) {
            counts[i] = 1;
            layouts[i] = SectionLayout.rows().withHeader(30).withDecoration(callbacks[i]);
        }
        final PatternChapterIndex index = PatternChapterIndex.sections(fallback, counts, layouts);
        return index.measure(HOST_SIZE, 0, 1f);
    }

    private static PatternChapterIndex.Pixels twoBandPixels(
            final SectionDecoration first, final SectionDecoration second) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(true, Collections.singletonList(tile));
        final PatternChapterIndex.Template fallback =
                new PatternChapterIndex.Template(true, Collections.singletonList(group));
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback,
                        new int[] {1, 1},
                        new SectionLayout[] {
                            SectionLayout.rows().withHeader(60).withDecoration(first),
                            SectionLayout.rows().withHeader(60).withDecoration(second)
                        });
        return index.measure(HOST_SIZE, 0, 1f);
    }

    private static PatternChapterIndex.Pixels horizontalTwoBandPixels(
            final SectionDecoration first, final SectionDecoration second, final int breadth) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(false, Collections.singletonList(tile));
        final PatternChapterIndex.Template fallback =
                new PatternChapterIndex.Template(false, Collections.singletonList(group));
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback,
                        new int[] {1, 1},
                        new SectionLayout[] {
                            SectionLayout.rows().withHeader(60).withDecoration(first),
                            SectionLayout.rows().withHeader(50).withDecoration(second)
                        });
        return index.measure(breadth, 0, 1f);
    }

    private static final class HitRectCountingView extends View {
        int mHitRectCalls;

        HitRectCountingView(final Context context) {
            super(context);
        }

        @Override
        public void getHitRect(final Rect outRect) {
            mHitRectCalls++;
            super.getHitRect(outRect);
        }
    }

    private static final class RecordingDecoration implements SectionDecoration {
        private final Paint mOverlayPaint = new Paint();
        int mBackgrounds;
        int mOverlays;
        SectionDrawBounds mLastBackground;
        SectionDrawBounds mLastOverlay;

        RecordingDecoration() {
            mOverlayPaint.setColor(Color.BLUE);
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackgrounds++;
            mLastBackground = bounds;
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mOverlays++;
            mLastOverlay = bounds;
            canvas.drawRect(
                    bounds.getLeft(),
                    bounds.getTop(),
                    bounds.getRight(),
                    bounds.getBottom(),
                    mOverlayPaint);
        }
    }

    private static final class ClearingDecoration implements SectionDecoration {
        private final SectionDecorations mDecorations;
        int mBackgrounds;
        int mOverlays;

        ClearingDecoration(final SectionDecorations decorations) {
            mDecorations = decorations;
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackgrounds++;
            mDecorations.clear();
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mOverlays++;
        }
    }

    private static final class RecordingCanvas extends Canvas {
        int mClipOutRectIntCalls;
        int mClipOutRectFCalls;
        int mClipOutPathCalls;
        int mClipRectDifferenceCalls;
        int mClipPathCalls;
        Path mLastClipPath;
        Path.FillType mLastClipFillType;
        final Rect mLastClipOutIntRect = new Rect();
        final RectF mLastClipOutRectF = new RectF();

        RecordingCanvas(final Bitmap bitmap) {
            super(bitmap);
        }

        @Override
        public boolean clipRect(final int left, final int top, final int right, final int bottom) {
            return true;
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean clipRect(final RectF rect, final Region.Op op) {
            if (op == Region.Op.valueOf("DIFFERENCE")) {
                mClipRectDifferenceCalls++;
                mLastClipOutRectF.set(rect);
            }
            return true;
        }

        @Override
        public boolean clipPath(final Path path) {
            mClipPathCalls++;
            mLastClipPath = path;
            mLastClipFillType = path.getFillType();
            return true;
        }

        @Override
        public boolean clipOutRect(
                final int left, final int top, final int right, final int bottom) {
            mClipOutRectIntCalls++;
            mLastClipOutIntRect.set(left, top, right, bottom);
            return true;
        }

        @Override
        public boolean clipOutRect(final RectF rect) {
            mClipOutRectFCalls++;
            mLastClipOutRectF.set(rect);
            return true;
        }

        @Override
        public boolean clipOutPath(final Path path) {
            mClipOutPathCalls++;
            mLastClipPath = path;
            mLastClipFillType = path.getFillType();
            return true;
        }
    }
}
