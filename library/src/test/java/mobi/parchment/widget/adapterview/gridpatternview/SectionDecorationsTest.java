// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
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
