// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SharedTestAdapters;
import mobi.parchment.widget.adapterview.SnapPosition;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PatternHeadingTilesAndDecorationsTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void pinnedHeadingZCoversElevationLiftOverlapPaddingDetachAttachAndPreDraw() {
        final FrameLayout host = new FrameLayout(mActivity);
        host.setPadding(4, 4, 4, 4);
        host.setClipToPadding(true);
        final View heading = new View(mActivity);
        heading.setElevation(2f);
        final View sibling = new View(mActivity);
        sibling.setElevation(8f);
        final View nonOverlapping = new View(mActivity);
        nonOverlapping.setElevation(20f);
        final View hidden = new View(mActivity);
        hidden.setElevation(30f);
        hidden.setVisibility(View.GONE);
        host.addView(heading);
        host.addView(sibling);
        host.addView(nonOverlapping);
        host.addView(hidden);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);
        heading.layout(0, 0, 200, 50);
        sibling.layout(0, 20, 200, 80);
        nonOverlapping.layout(0, 100, 200, 160);
        hidden.layout(0, 0, 200, 50);

        final PinnedHeadingZ z = new PinnedHeadingZ();
        // Place heading -> overlapping sibling at Z=8 lifts heading above 8!
        z.place(host, heading);
        assertTrue(heading.getElevation() > 8f);
        // Re-place same host & heading is idempotent and keeps lifted elevation.
        z.place(host, heading);
        assertTrue(z.onPreDraw());

        // Detach/attach lifecycle callbacks & explicit detachFromWindow / attachToWindow.
        z.detachFromWindow();
        assertTrue(z.onPreDraw()); // paused path unregisters preDraw
        z.attachToWindow();
        z.onViewDetachedFromWindow(host);
        z.onViewAttachedToWindow(host);

        // ClipToPadding=false and moving heading outside sibling drops elevation back to
        // mAppElevation=2f.
        host.setClipToPadding(false);
        sibling.layout(0, 120, 200, 180);
        assertTrue(z.onPreDraw());
        assertEquals(2f, heading.getElevation(), 0.001f);

        // Move sibling back to overlap, lift again, then clear() restores mAppElevation.
        sibling.layout(0, 10, 200, 80);
        assertTrue(z.onPreDraw());
        assertTrue(heading.getElevation() > 8f);
        z.clear();
        assertEquals(2f, heading.getElevation(), 0.001f);
        // Calling onPreDraw and attachToWindow when cleared are safe no-ops.
        assertTrue(z.onPreDraw());
        z.attachToWindow();
    }

    @Test
    public void transformedTilesCoversLegacyAnimationMatrixVisibilityPreDrawAndDetach() {
        final FrameLayout host = new FrameLayout(mActivity);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);

        final View animated = new View(mActivity);
        animated.layout(0, 0, 100, 60);
        final AlphaAnimation anim = new AlphaAnimation(1f, 0.5f);
        anim.setDuration(500L);
        animated.setAnimation(anim);

        final View translated = new View(mActivity);
        translated.layout(0, 280, 100, 340);
        translated.setTranslationY(-40f);

        final View outside = new View(mActivity);
        outside.layout(0, 500, 100, 560);
        outside.setTranslationY(10f);

        final View invisible = new View(mActivity);
        invisible.setVisibility(View.INVISIBLE);
        invisible.setTranslationX(10f);

        final TransformedTiles tiles = new TransformedTiles(host);
        tiles.beginLayout();
        assertTrue(tiles.keep(animated, true));
        assertTrue(tiles.keep(translated, false));
        assertFalse(tiles.keep(outside, false));
        assertFalse(tiles.keep(invisible, false));
        tiles.endLayout();

        // While transformed/animated, onPreDraw keeps watching without requesting layout.
        assertTrue(tiles.onPreDraw());
        // Detach/reattach pause & resume.
        tiles.detachFromWindow();
        assertTrue(tiles.onPreDraw());
        tiles.attachToWindow();
        tiles.onViewDetachedFromWindow(host);
        tiles.onViewAttachedToWindow(host);

        // Once translation resets to identity, onPreDraw requests layout!
        translated.setTranslationY(0f);
        assertTrue(tiles.onPreDraw());
        assertTrue(host.isLayoutRequested());

        // Clear unregisters listeners cleanly.
        tiles.clear();
        assertTrue(tiles.onPreDraw());
    }

    @Test
    public void gridPatternViewportQueriesAndSectionDecorationsCoverMultiSectionAndCustomOrder() {
        final GridPatternView<BaseAdapter> grid =
                new GridPatternView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        final List<GridPatternItemDefinition> mosaic =
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1),
                        new GridPatternItemDefinition(1, 1, 1, 1));
        grid.add(mosaic);

        final SectionAdapter sections = new SectionAdapter(4, true);
        final SharedTestAdapters.FixedRows s0 = SharedTestAdapters.FixedRows.stable(12, 100, 100);
        final SharedTestAdapters.FixedRows s1 =
                SharedTestAdapters.FixedRows.stable(12, 100, 100).withFirstId(100L);
        sections.insertSection(0, s0, 1);
        sections.insertSection(1, s1, 2);
        grid.setAdapter(sections);

        final AtomicInteger bgDraws = new AtomicInteger();
        final AtomicInteger overlayDraws = new AtomicInteger();
        final SectionDecoration deco =
                new SectionDecoration() {
                    @Override
                    public void drawBackground(
                            final Canvas canvas, final SectionDrawBounds bounds) {
                        bgDraws.incrementAndGet();
                    }

                    @Override
                    public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
                        overlayDraws.incrementAndGet();
                    }
                };
        grid.setSectionLayoutLookup(child ->
                child == s0
                        ? SectionLayout.grid(2)
                                .withPinnedHeader(48)
                                .withFooter(32)
                                .withDecoration(deco)
                        : SectionLayout.rows().withHeader(40).withDecoration(deco));

        ParchmentViewTestFixtures.mountAndLayout(mRoot, grid, 240, 320);

        // Exercise drawing with decorations, pinned heading, scrolling, and pixel/visible queries
        // via view!
        final Canvas canvas =
                new Canvas(Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)) {
                    @Override
                    public boolean clipRect(
                            final int left, final int top, final int right, final int bottom) {
                        return left < right && top < bottom;
                    }

                    @Override
                    public boolean clipRect(final android.graphics.Rect rect) {
                        return rect != null && rect.left < rect.right && rect.top < rect.bottom;
                    }
                };
        grid.draw(canvas);
        assertTrue(bgDraws.get() >= 1);
        assertTrue(overlayDraws.get() >= 1);

        // Scroll across section boundary and redraw with reverseLayout & padding!
        grid.scrollToPositionWithOffset(10, -20);
        ParchmentViewTestFixtures.layoutExactly(grid, 240, 320);
        grid.draw(canvas);

        grid.setReverseLayout(true);
        grid.setPadding(8, 12, 8, 12);
        ParchmentViewTestFixtures.layoutExactly(grid, 240, 320);
        grid.draw(canvas);
        grid.setReverseLayout(false);

        // Exercise SectionDecorations directly with circular cycle, admission margins, subpixel
        // dx/dy, NaN, and clear!
        final SectionDecorations direct = new SectionDecorations();
        direct.commit(grid, null, true, 0L, 0L, 0, 320, false, 16, 16);
        assertFalse(direct.hasVisibleDecorations());
        direct.draw(canvas, null, false, Float.NaN, Float.POSITIVE_INFINITY, true);
        direct.draw(canvas, null, true, 0.5f, -0.5f, false);
        direct.consumeRedrawNeeded();
        direct.clear();
    }
}
