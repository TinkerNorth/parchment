// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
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
public class PatternViewportAndDecorationsBranchTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true);
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class InspectablePatternView extends GridPatternView<BaseAdapter> {
        GridPatternLayoutManager mLm;

        InspectablePatternView(
                final Context context,
                final Orientation orientation,
                final SnapPosition snapPosition) {
            super(context, orientation, snapPosition);
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final AdapterViewInitializer<GridPatternGroup> init =
                    super.getAdapterViewInitializer(context, attributeSet);
            mLm = (GridPatternLayoutManager) init.getLayoutManager();
            return init;
        }
    }

    private static Canvas nonEmptyClipCanvas(final int width, final int height) {
        return new Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)) {
            @Override
            public boolean clipRect(
                    final int left, final int top, final int right, final int bottom) {
                return left < right && top < bottom;
            }

            @Override
            public boolean clipRect(final Rect rect) {
                return rect != null && rect.left < rect.right && rect.top < rect.bottom;
            }
        };
    }

    @Test
    public void
            patternViewportQueriesCoverLargeChildIndexMapDrawingOrderChapterStartsAndStickyDelta() {
        // 1. Dense 4x4 mosaic with 48 items so childCount > CHILD_INDEX_MAP_THRESHOLD hits
        // IdentityHashMap path!
        final InspectablePatternView dense =
                new InspectablePatternView(mActivity, Orientation.vertical, SnapPosition.onScreen);
        final List<GridPatternItemDefinition> fourByFour = new ArrayList<>();
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                fourByFour.add(new GridPatternItemDefinition(col, row, 1, 1));
            }
        }
        dense.add(fourByFour);
        // Manual chapter starts (mLayouts == null) exercises PatternChapterIndex$Pixels.createRange
        // null-layout branch!
        dense.setPatternChapterStarts(8, 20);
        dense.setAdapter(SharedTestAdapters.FixedRows.stable(48, 60, 60));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, dense, 240, 640);
        dense.scrollToPositionWithOffset(12, -10);
        ParchmentViewTestFixtures.layoutExactly(dense, 240, 640);
        dense.scrollToPositionWithOffset(0, 0);
        ParchmentViewTestFixtures.layoutExactly(dense, 240, 640);

        final GridPatternLayoutManager denseLm = dense.mLm;
        assertTrue(dense.getChildCount() >= 24);

        // Exercise resolveVisibleRange, resolvePixelRange, leadingEdgeRemainingPx,
        // approachingViewportTile!
        final int[] range = new int[2];
        assertTrue(denseLm.resolveVisibleRange(range));
        assertTrue(denseLm.resolvePixelRange(0L, 500L, 640, range));
        assertTrue(denseLm.resolvePixelRange(100L, 400L, 640, range));
        assertFalse(denseLm.resolvePixelRange(500L, 100L, 640, range));
        denseLm.leadingEdgeRemainingPx(1);
        denseLm.leadingEdgeRemainingPx(-1);
        denseLm.approachingViewportTile(1);
        denseLm.approachingViewportTile(-1);

        // Swap in SectionLayout with pinned heading + decoration across dense grid (IdentityHashMap
        // + stickyIndex!).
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
        final SectionAdapter sections = new SectionAdapter(4, true);
        final SharedTestAdapters.FixedRows s0 = SharedTestAdapters.FixedRows.stable(36, 40, 40);
        final SharedTestAdapters.FixedRows s1 =
                SharedTestAdapters.FixedRows.stable(36, 40, 40).withFirstId(500L);
        sections.insertSection(0, s0, 1);
        sections.insertSection(1, s1, 2);
        dense.setAdapter(sections);
        dense.setSectionLayoutLookup(child ->
                SectionLayout.grid(4).withPinnedHeader(36).withFooter(24).withDecoration(deco));
        ParchmentViewTestFixtures.layoutExactly(dense, 240, 640);

        // Scroll slightly so pinned heading activates and stickyIndex is non-trivial!
        dense.scrollToPositionWithOffset(1, -20);
        ParchmentViewTestFixtures.layoutExactly(dense, 240, 640);

        // Cover getChildDrawingOrder (valid, out-of-range, stickyIndex) & drawSectionDecorations
        // boolean overload!
        final int count = dense.getChildCount();
        assertTrue(count > 16);
        assertEquals(-1, denseLm.getChildDrawingOrder(count, -1));
        assertEquals(count, denseLm.getChildDrawingOrder(count, count));
        for (int i = 0; i < Math.min(count, 4); i++) {
            assertTrue(denseLm.getChildDrawingOrder(count, i) >= 0);
        }
        assertTrue(denseLm.getChildDrawingOrder(count, count - 1) >= 0);

        final Canvas canvas = nonEmptyClipCanvas(240, 640);
        // Exercise boolean-overload drawSectionDecorations (0/4 previously!) with subpixel
        // translation!
        denseLm.drawSectionDecorations(canvas, false, 0f, 2.5f, true);
        denseLm.drawSectionDecorations(canvas, true, 0f, -2.5f, false);
        assertTrue(bgDraws.get() >= 1);
        assertTrue(overlayDraws.get() >= 1);

        // Cover getPinnedHeadingVisualDelta: 0f, NaN, positive, negative, stationary & reversed!
        assertEquals(0f, denseLm.getPinnedHeadingVisualDelta(0f), 0f);
        assertEquals(0f, denseLm.getPinnedHeadingVisualDelta(Float.NaN), 0f);
        denseLm.getPinnedHeadingVisualDelta(12f);
        denseLm.getPinnedHeadingVisualDelta(-12f);
        denseLm.isPinnedHeadingStationary();

        // Scroll near bottom of section 0 so pinned heading starts pushing off-screen, then test
        // reversed!
        dense.scrollToPositionWithOffset(34, -10);
        ParchmentViewTestFixtures.layoutExactly(dense, 240, 640);
        denseLm.getPinnedHeadingVisualDelta(10f);
        denseLm.getPinnedHeadingVisualDelta(-10f);

        dense.setReverseLayout(true);
        ParchmentViewTestFixtures.layoutExactly(dense, 240, 640);
        denseLm.getPinnedHeadingVisualDelta(8f);
        denseLm.drawSectionDecorations(canvas, false, 0f, 1.5f, true);
        denseLm.drawSectionDecorations(canvas, true, 0f, -1.5f, false);
        dense.setReverseLayout(false);
    }

    @Test
    public void horizontalGridPatternWithDecorationsCoversHorizontalOverflowAndSubpixelClip() {
        final InspectablePatternView horiz =
                new InspectablePatternView(mActivity, Orientation.horizontal, SnapPosition.start);
        horiz.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1)));
        final AtomicInteger draws = new AtomicInteger();
        final SectionDecoration deco =
                new SectionDecoration() {
                    @Override
                    public void drawBackground(
                            final Canvas canvas, final SectionDrawBounds bounds) {
                        draws.incrementAndGet();
                    }

                    @Override
                    public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
                        draws.incrementAndGet();
                    }
                };
        final SectionAdapter sections = new SectionAdapter(4, true);
        sections.insertSection(0, SharedTestAdapters.FixedRows.stable(16, 80, 80), 1);
        sections.insertSection(
                1, SharedTestAdapters.FixedRows.stable(16, 80, 80).withFirstId(200L), 2);
        horiz.setAdapter(sections);
        horiz.setSectionLayoutLookup(child ->
                SectionLayout.grid(2).withPinnedHeader(40).withFooter(24).withDecoration(deco));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, horiz, 320, 200);
        horiz.scrollToPositionWithOffset(6, -16);
        ParchmentViewTestFixtures.layoutExactly(horiz, 320, 200);

        final Canvas canvas = nonEmptyClipCanvas(320, 200);
        final GridPatternLayoutManager lm = horiz.mLm;
        lm.drawSectionDecorations(canvas, false, 3.5f, 0f, true);
        lm.drawSectionDecorations(canvas, true, -3.5f, 0f, false);
        assertTrue(draws.get() >= 2);
        final int[] range = new int[2];
        assertTrue(lm.resolveVisibleRange(range));
        assertTrue(lm.resolvePixelRange(0L, 400L, 320, range));
    }
}
