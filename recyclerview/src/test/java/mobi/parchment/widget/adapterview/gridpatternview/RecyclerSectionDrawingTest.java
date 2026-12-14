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
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class RecyclerSectionDrawingTest {
    private static final int HOST_SIZE = 200;

    @Test
    public void sectionDecorationsRemainUnallocatedUntilCommittedAndClearStopsDrawing() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = createHost(activity);
        final RecyclerSectionDrawing drawing = new RecyclerSectionDrawing();
        drawing.attach(host);
        assertNull(drawing.sections());

        final Canvas canvas = createCanvas();
        final RecyclerView.State state = new RecyclerView.State();
        drawing.onDraw(canvas, host, state);
        drawing.onDrawOver(canvas, host, state);
        drawing.clear();
        assertNull(drawing.sections());

        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        drawing.commit(pixels, true, 0L, null, false);
        assertNotNull(drawing.sections());

        drawing.onDraw(canvas, host, state);
        drawing.onDrawOver(canvas, host, state);
        assertEquals(1, callback.mBackgrounds);
        assertEquals(1, callback.mOverlays);

        drawing.clear();
        drawing.onDraw(canvas, host, state);
        drawing.onDrawOver(canvas, host, state);
        assertEquals(1, callback.mBackgrounds);
        assertEquals(1, callback.mOverlays);
    }

    @Test
    public void commitBeforeAttachLeavesSectionsUnallocated() {
        final RecyclerSectionDrawing drawing = new RecyclerSectionDrawing();
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);

        drawing.commit(pixels, true, 0L, null, false);
        assertNull(drawing.sections());
    }

    @Test
    public void nullPixelsCommitSkipsAllocationBeforeCommitAndClearsAfterCommit() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = createHost(activity);
        final RecyclerSectionDrawing drawing = new RecyclerSectionDrawing();
        drawing.attach(host);

        drawing.commit(null, true, 0L, null, false);
        assertNull(drawing.sections());

        final Canvas canvas = createCanvas();
        final RecyclerView.State state = new RecyclerView.State();
        drawing.onDraw(canvas, host, state);
        drawing.onDrawOver(canvas, host, state);

        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        drawing.commit(pixels, true, 0L, null, false);
        drawing.onDraw(canvas, host, state);
        drawing.onDrawOver(canvas, host, state);
        assertEquals(1, callback.mBackgrounds);
        assertEquals(1, callback.mOverlays);

        drawing.commit(null, true, 0L, null, false);
        drawing.onDraw(canvas, host, state);
        drawing.onDrawOver(canvas, host, state);
        assertEquals(1, callback.mBackgrounds);
        assertEquals(1, callback.mOverlays);
    }

    @Test
    public void consecutiveCommitsReuseSectionsAndDuplicateAttachIsIdempotent() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = createHost(activity);
        final RecyclerSectionDrawing drawing = new RecyclerSectionDrawing();

        drawing.attach(host);
        drawing.attach(host);
        assertEquals(1, host.getItemDecorationCount());

        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        drawing.commit(pixels, true, 0L, null, false);
        final SectionDecorations first = drawing.sections();
        assertNotNull(first);

        drawing.commit(pixels, true, 16L, null, false);
        final SectionDecorations second = drawing.sections();
        assertSame(first, second);
    }

    @Test
    public void nonMatchingParentDrawsNothingEvenAfterCommit() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = createHost(activity);
        final RecyclerView other = createHost(activity);
        final RecyclerSectionDrawing drawing = new RecyclerSectionDrawing();
        drawing.attach(host);

        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        drawing.commit(pixels, true, 0L, null, false);
        assertNotNull(drawing.sections());

        final Canvas canvas = createCanvas();
        final RecyclerView.State state = new RecyclerView.State();
        drawing.onDraw(canvas, other, state);
        drawing.onDrawOver(canvas, other, state);
        assertEquals(0, callback.mBackgrounds);
        assertEquals(0, callback.mOverlays);

        drawing.onDraw(canvas, host, state);
        drawing.onDrawOver(canvas, host, state);
        assertEquals(1, callback.mBackgrounds);
        assertEquals(1, callback.mOverlays);
    }

    @Test
    public void detachBeforeAndAfterCommitStopsDrawingImmediatelyAndRemovesDecoration() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = createHost(activity);
        final RecyclerSectionDrawing beforeCommit = new RecyclerSectionDrawing();
        beforeCommit.attach(host);
        assertEquals(1, host.getItemDecorationCount());

        beforeCommit.detach(host);
        assertNull(beforeCommit.sections());
        ShadowLooper.idleMainLooper();
        assertEquals(0, host.getItemDecorationCount());

        final RecyclerSectionDrawing afterCommit = new RecyclerSectionDrawing();
        afterCommit.attach(host);
        final RecordingDecoration callback = new RecordingDecoration();
        final PatternChapterIndex.Pixels pixels = decoratedPixels(callback);
        afterCommit.commit(pixels, true, 0L, null, false);
        assertEquals(1, host.getItemDecorationCount());

        afterCommit.detach(host);
        final Canvas canvas = createCanvas();
        final RecyclerView.State state = new RecyclerView.State();
        afterCommit.onDraw(canvas, host, state);
        afterCommit.onDrawOver(canvas, host, state);
        assertEquals(0, callback.mBackgrounds);
        assertEquals(0, callback.mOverlays);

        ShadowLooper.idleMainLooper();
        assertEquals(0, host.getItemDecorationCount());
    }

    private static RecyclerView createHost(final Activity activity) {
        final RecyclerView host = new RecyclerView(activity);
        host.layout(0, 0, HOST_SIZE, HOST_SIZE);
        return host;
    }

    private static Canvas createCanvas() {
        final Bitmap surface = Bitmap.createBitmap(HOST_SIZE, HOST_SIZE, Bitmap.Config.ARGB_8888);
        return new Canvas(surface);
    }

    private static PatternChapterIndex.Pixels decoratedPixels(final SectionDecoration callback) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(true, Collections.singletonList(tile));
        final SectionLayout layout = SectionLayout.rows().withDecoration(callback);
        final PatternChapterIndex.Template fallback =
                new PatternChapterIndex.Template(true, Collections.singletonList(group));
        final PatternChapterIndex index =
                PatternChapterIndex.sections(fallback, new int[] {4}, new SectionLayout[] {layout});
        return index.measure(HOST_SIZE, 0, 1f);
    }

    private static final class RecordingDecoration implements SectionDecoration {
        private int mBackgrounds;
        private int mOverlays;

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackgrounds++;
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mOverlays++;
        }
    }
}
