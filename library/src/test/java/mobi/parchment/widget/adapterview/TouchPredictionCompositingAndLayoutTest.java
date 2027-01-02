// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class TouchPredictionCompositingAndLayoutTest extends TouchPredictionTestSupport {

    @Test
    public void canvasCompositing_neverMutatesChildrenAndKeepsStationaryPinnedHeadingFixed() {
        // 1. ListView: canvas translates by exact visual drag prediction; child translation stays
        // 0f.
        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        list.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        final float predicted = list.getVisualDragPredictionOffsetPx();
        assertThat(predicted).isLessThan(-5f);

        final RecordingCanvas canvas = new RecordingCanvas();
        list.draw(canvas);
        assertThat(canvas.mTranslatedDy).contains(predicted);
        for (int i = 0; i < list.getChildCount(); i++) {
            assertThat(list.getChildAt(i).getTranslationX()).isZero();
            assertThat(list.getChildAt(i).getTranslationY()).isZero();
        }

        // 2. GridPatternView with stationary pinned section heading: body tiles translate by
        // predicted offset while pinned heading stays strictly at 0f.
        mRoot.removeAllViews();
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, new FixedRows(16, VIEWPORT / 2, 80));
        sections.insertSection(1, new FixedRows(16, VIEWPORT / 2, 80));
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(60));
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);

        host(pattern).scrollForInput(-40);
        final View pinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();
        assertThat(pattern.sceneLayout().isPinnedHeadingStationary()).isTrue();

        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        final float patternPredicted = pattern.getVisualDragPredictionOffsetPx();
        assertThat(patternPredicted).isLessThan(-3f);
        final View activePinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(activePinned).isNotNull();
        assertThat(pattern.sceneLayout().isPinnedHeadingStationary()).isTrue();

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
                        .isCloseTo(patternPredicted, within(1e-4f));
                translatedBodyChildren++;
            }
        }
        assertThat(translatedBodyChildren).isPositive();
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void
            enteringEdgeMaterialization_eliminatesBlankGapsAcrossAllFiveLayoutsAndDetachesGuardOnUp() {
        // 1. ListView: position scroll so after a -42 px drag, row 3 ends right at y=300 and row 4
        // starts at y=302 (spacing=2). Under negative drag prediction (~-15 px), row 4 MUST be
        // materialized and painted into the bottom edge with ZERO blank gap, visible range must
        // stay [1, 3], and ACTION_UP must detach guard row 4 cleanly into mBound cache!
        final ProbeListView list = ProbeListView.create(mActivity, true, false, 2, false, null, 0);
        final ColoredRowsAdapter listAdapter = new ColoredRowsAdapter(20, VIEWPORT, 98, Color.BLUE);
        list.setItemViewCacheSize(4);
        list.setAdapter(listAdapter);
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);
        // Pitch = 98 + 2 = 100 px. Scroll -56 px -> after -42 px drag, total = 98 px:
        // row 1=[2, 100], row 2=[102, 200], row 3=[202, 300], row 4=[302, 400] (strictly > 300!).
        host(list).scrollForInput(-56);
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        final float listPred = list.getVisualDragPredictionOffsetPx();
        assertThat(listPred).isLessThan(-10f);
        assertThat(list.sceneLayout().getViewForPosition(4)).isNotNull();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(list.getLastVisiblePosition()).isEqualTo(3);
        final int[] visRange = new int[2];
        assertThat(list.sceneLayout().resolveVisibleRange(visRange)).isTrue();
        assertThat(visRange).containsExactly(1, 3);
        final Bitmap listBmp = renderToBitmap(list, VIEWPORT, VIEWPORT);
        // Bottom row shifted up by listPred reveals guard row 4 across y=296..299!
        assertThat(listBmp.getPixel(VIEWPORT / 2, VIEWPORT - 2)).isEqualTo(Color.BLUE);
        // Stationary hold + ACTION_UP detaches guard row 4 cleanly into mBound (reused with 0
        // binds!).
        endDragWithStationaryUp(list, true);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(list.sceneLayout().getViewForPosition(4)).isNull();
        final int bindsBeforeReenter = listAdapter.mBindCount;
        host(list).scrollForInput(-20);
        assertThat(list.sceneLayout().getViewForPosition(4)).isNotNull();
        assertThat(listAdapter.mBindCount).isEqualTo(bindsBeforeReenter);

        // 2. GridView (2 columns): guard row (items 8 & 9) at y=302 (> 300) materialized, visible
        // range exact, zero blank gap on Bitmap, detached into mBound on ACTION_UP.
        mRoot.removeAllViews();
        final ProbeGridView grid = ProbeGridView.create(mActivity, 2, 2);
        final ColoredRowsAdapter gridAdapter =
                new ColoredRowsAdapter(30, VIEWPORT / 2, 98, Color.BLUE);
        grid.setItemViewCacheSize(6);
        grid.setAdapter(gridAdapter);
        grid.setTouchPredictionEnabled(true);
        mount(grid, VIEWPORT, VIEWPORT);
        host(grid).scrollForInput(-56);
        driveFastDragAndDispatchVsync(grid, true, -1, 10_000_000L);
        assertThat(grid.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(grid.sceneLayout().getViewForPosition(8)).isNotNull();
        assertThat(grid.getLastVisiblePosition()).isEqualTo(7);
        assertThat(renderToBitmap(grid, VIEWPORT, VIEWPORT).getPixel(VIEWPORT / 4, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(grid, true);
        assertThat(grid.sceneLayout().getViewForPosition(8)).isNull();
        final int gridBindsBefore = gridAdapter.mBindCount;
        host(grid).scrollForInput(-20);
        assertThat(grid.sceneLayout().getViewForPosition(8)).isNotNull();
        assertThat(gridAdapter.mBindCount).isEqualTo(gridBindsBefore);

        // 3. GridPatternView (tall 6-row pattern group so entering tiles lie INSIDE the group!):
        mRoot.removeAllViews();
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final List<GridPatternItemDefinition> tallGroup = new ArrayList<>();
        // 2 columns x 6 rows (12 tiles per group; GridPatternItemDefinition(top, left, h, w)).
        for (int row = 0; row < 6; row++) {
            tallGroup.add(new GridPatternItemDefinition(row, 0, 1, 1));
            tallGroup.add(new GridPatternItemDefinition(row, 1, 1, 1));
        }
        pattern.addGridPatternGroupDefinition(tallGroup);
        final ColoredRowsAdapter patternAdapter =
                new ColoredRowsAdapter(24, VIEWPORT / 2, 150, Color.BLUE);
        pattern.setItemViewCacheSize(6);
        pattern.setAdapter(patternAdapter);
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);
        // Compute exact top of tile 6 (row 3) so after -42 px drag it sits at y = 302 (> 300)!
        final View tile0 = pattern.sceneLayout().getViewForPosition(0);
        assertThat(tile0).isNotNull();
        final int tilePitch = tile0.getHeight() + pattern.sceneLayout().getCellSpacing();
        final int row3Start = 3 * tilePitch;
        final int targetScroll = row3Start - VIEWPORT - 2; // leaves tile 6 at y = 302 (> 300)
        host(pattern).scrollForInput(-(targetScroll - 42));
        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        assertThat(pattern.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(pattern.sceneLayout().getViewForPosition(6)).isNotNull();
        assertThat(renderToBitmap(pattern, VIEWPORT, VIEWPORT).getPixel(VIEWPORT / 4, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(pattern, true);
        assertThat(pattern.sceneLayout().getViewForPosition(6)).isNull();

        // 4. MasonryGridView (SpatialLayoutManager, 2 columns, aspect 1.0 -> 150x150 tiles):
        mRoot.removeAllViews();
        final MasonryGridView<Adapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setItemViewCacheSize(6);
        final ColoredAspectAdapter masonryAdapter = new ColoredAspectAdapter(24, 1.0f, Color.BLUE);
        masonry.setAdapter(masonryAdapter);
        masonry.setTouchPredictionEnabled(true);
        mount(masonry, VIEWPORT, VIEWPORT);
        // Scroll -106 -> after -42 drag, scrollY = 148: tiles 6..7 start at 450 - 148 = 302 (>
        // 300)!
        host(masonry).scrollForInput(-106);
        driveFastDragAndDispatchVsync(masonry, true, -1, 10_000_000L);
        assertThat(masonry.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNotNull();
        assertThat(masonry.getLastVisiblePosition()).isEqualTo(5);
        assertThat(renderToBitmap(masonry, VIEWPORT, VIEWPORT).getPixel(VIEWPORT / 4, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(masonry, true);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNull();
        final int masonryBindsBefore = masonryAdapter.mBindCount;
        host(masonry).scrollForInput(-20);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNotNull();
        assertThat(masonryAdapter.mBindCount).isEqualTo(masonryBindsBefore);

        // 5. JustifiedGridView (SpatialLayoutManager, aspect 2.0 -> 1 item per row = 150 px tall):
        mRoot.removeAllViews();
        final JustifiedGridView<Adapter> justified = new JustifiedGridView<>(mActivity);
        justified.setTargetRowHeight(150);
        justified.setItemViewCacheSize(6);
        final ColoredAspectAdapter justifiedAdapter =
                new ColoredAspectAdapter(24, 2.0f, Color.BLUE);
        justified.setAdapter(justifiedAdapter);
        justified.setTouchPredictionEnabled(true);
        mount(justified, VIEWPORT, VIEWPORT);
        host(justified).scrollForInput(-106);
        driveFastDragAndDispatchVsync(justified, true, -1, 10_000_000L);
        assertThat(justified.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(justified.sceneLayout().getViewForPosition(3)).isNotNull();
        assertThat(justified.getLastVisiblePosition()).isEqualTo(2);
        assertThat(
                        renderToBitmap(justified, VIEWPORT, VIEWPORT)
                                .getPixel(VIEWPORT / 2, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(justified, true);
        assertThat(justified.sceneLayout().getViewForPosition(3)).isNull();
        final int justifiedBindsBefore = justifiedAdapter.mBindCount;
        host(justified).scrollForInput(-20);
        assertThat(justified.sceneLayout().getViewForPosition(3)).isNotNull();
        assertThat(justifiedAdapter.mBindCount).isEqualTo(justifiedBindsBefore);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void
            pinnedStickyHeadingVisualDelta_exactLockstepAcrossPushNaturalStartAndPushedReturn() {
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        // Section 0: header (height 60) + 4 rows of 1 item (each row 100 px) -> occupiedEnd = 460.
        // Push starts when leading = 460 - 60 = 400. Section 1 starts at 460.
        final List<GridPatternItemDefinition> singleRow = new ArrayList<>();
        singleRow.add(new GridPatternItemDefinition(0, 0, 1, 1));
        sections.insertSection(0, new ColoredRowsAdapter(5, VIEWPORT, 100, Color.DKGRAY));
        sections.insertSection(1, new ColoredRowsAdapter(8, VIEWPORT, 100, Color.LTGRAY));
        final OverlayColorDecoration overlay = new OverlayColorDecoration(Color.GREEN);
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(
                child -> SectionLayout.rows().withPinnedHeader(60).withDecoration(overlay));
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);

        // Find exact section 1 header start coordinate by inspecting layout.
        // Section 0: header (60) + 4 body rows (each 100? With rows(), each row is square unless
        // stretchRatio changes -> width=300, height=300!). Let's verify actual section 0 end:
        final View sec0HeaderInitial = pattern.sceneLayout().getViewForPosition(0);
        assertThat(sec0HeaderInitial).isNotNull();
        final int headerHeight = sec0HeaderInitial.getHeight();
        assertThat(headerHeight).isEqualTo(60);
        final View firstBody = pattern.sceneLayout().getViewForPosition(1);
        assertThat(firstBody).isNotNull();
        final int bodyRowHeight = firstBody.getHeight();
        final int spacing = pattern.sceneLayout().getCellSpacing();
        // Section 0 has 1 header + 4 body rows separated by 4 gaps of `spacing` (8 px in XML).
        final int sec0OccupiedEnd = headerHeight + 4 * bodyRowHeight + 4 * spacing;
        final int sec1NaturalStart = sec0OccupiedEnd + spacing;
        final int pushLeading = sec0OccupiedEnd - headerHeight;

        // Scenario 1 (Push-through): pinned at 0, 5 px before push (leading = pushLeading - 5).
        // Under renderOffset = -15f, predictedLeading = pushLeading + 10 -> heading delta = -10f
        // (sits at [-10, 50] right above incoming section 1 header at [50, 110], 0 px collision!).
        host(pattern).scrollForInput(-(pushLeading - 5));
        final View pinned1 = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned1).isNotNull();
        assertThat(pinned1.getTop()).isZero();
        assertThat(pattern.sceneLayout().getPinnedHeadingVisualDelta(-15f)).isEqualTo(-10f);
        // Verify drawChild AND SectionDecorations overlay cutout lock to exact partial push!
        final Bitmap pushBmp = Bitmap.createBitmap(VIEWPORT, VIEWPORT, Bitmap.Config.ARGB_8888);
        host(pattern).scrollForInput(+42);
        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        final float livePushOffset = pattern.getVisualDragPredictionOffsetPx();
        assertThat(livePushOffset).isLessThan(-10f);
        final float expectedPushDelta =
                pattern.sceneLayout().getPinnedHeadingVisualDelta(livePushOffset);
        assertThat(expectedPushDelta).isCloseTo(livePushOffset + 5f, within(0.1f));
        final View livePinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(livePinned).isNotNull();
        pattern.mChildCanvasDy.clear();
        pattern.draw(new RecordingCanvas());
        assertThat(pattern.mChildCanvasDy.get(livePinned))
                .isCloseTo(expectedPushDelta, within(0.05f));
        // Overlay decoration cutout must leave shifted heading [0, shiftedHeadingBottom) free of
        // green overlay, leave the inter-section gap [shiftedHeadingBottom, +spacing) clear, and
        // paint green right inside section 1 below the gap!
        pattern.draw(new Canvas(pushBmp));
        final int shiftedHeadingBottom = (int) Math.floor(headerHeight + expectedPushDelta);
        assertThat(pushBmp.getPixel(VIEWPORT / 2, shiftedHeadingBottom - 2))
                .isNotEqualTo(Color.GREEN);
        assertThat(pushBmp.getPixel(VIEWPORT / 2, shiftedHeadingBottom + 2))
                .isNotEqualTo(Color.GREEN);
        assertThat(pushBmp.getPixel(VIEWPORT / 2, shiftedHeadingBottom + spacing + 2))
                .isEqualTo(Color.GREEN);
        endDragCancel(pattern);

        // Scenario 2 (Natural-start unpin): section 1 header pinned 5 px past its natural start
        // (leading = sec1NaturalStart + 5). Under renderOffset = +15f -> heading delta = +10f
        // (unpins to [10, 70] right above its body at 70, 0 px gap!).
        final int currentOffset = (int) pattern.getScrollOffsetPixels();
        host(pattern).scrollForInput(-(sec1NaturalStart + 5 - currentOffset));
        final View pinnedSec1 = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinnedSec1).isNotNull();
        assertThat(pinnedSec1.getTop()).isZero();
        assertThat(pattern.sceneLayout().getPinnedHeadingVisualDelta(+15f)).isEqualTo(+10f);

        // Scenario 3 (Pushed-return): section 0 header pushed 5 px off top (leading = pushLeading +
        // 5, mStickyStart = -5). Under renderOffset = +15f -> heading delta = +5f (returns cleanly
        // to [0, 60], 0 px detachment!).
        final int offsetBefore3 = (int) pattern.getScrollOffsetPixels();
        host(pattern).scrollForInput(offsetBefore3 - (pushLeading + 5));
        final View pushedSec0 = pattern.sceneLayout().getPinnedHeading();
        assertThat(pushedSec0).isNotNull();
        assertThat(pushedSec0.getTop()).isEqualTo(-5);
        assertThat(pattern.sceneLayout().getPinnedHeadingVisualDelta(+15f)).isEqualTo(+5f);
    }

    @Test
    public void viewPagerDirectionalHeadroomAndSingleShortCircular_clampExactly() {
        // 1. Single short item in circular ListView: cannot scroll, headroom = 0, prediction = 0f.
        final ProbeListView shortCircular = ProbeListView.create(mActivity, true, true);
        shortCircular.setAdapter(new FixedRows(1, VIEWPORT, CELL_SIZE));
        shortCircular.setTouchPredictionEnabled(true);
        mount(shortCircular, VIEWPORT, VIEWPORT);
        assertThat(shortCircular.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        assertThat(shortCircular.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        driveFastDragAndDispatchVsync(shortCircular, true, -1, 10_000_000L);
        assertThat(shortCircular.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(shortCircular);

        // 2. ViewPager ListView with asymmetric forward/back page distances:
        // Item 0 is 100 px, item 1 is 300 px, item 2 is 200 px; start at item 1 so back distance =
        // 100 px and forward distance = 300 px (asymmetric!).
        mRoot.removeAllViews();
        final ProbeListView pager = ProbeListView.create(mActivity, true, false, 0, true, null, 0);
        pager.setAdapter(new VariableHeightAdapter(new int[] {100, 300, 200, 200, 200}, VIEWPORT));
        pager.setTouchPredictionEnabled(true);
        mount(pager, VIEWPORT, VIEWPORT);
        host(pager).scrollForInput(-100); // anchor on item 1 (300 px tall): back=100, forward=300
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis() + 10L;
        long tMs = downTime;
        float y = 290f;
        dispatchPointer(pager, downTime, tMs, MotionEvent.ACTION_DOWN, 150f, y);
        // Cross slop and drag forward by 295 px (leaving strictly 5 px of forward page distance!).
        tMs += PACKET_240HZ_MS;
        y -= (slop + 26f);
        dispatchPointer(pager, downTime, tMs, MotionEvent.ACTION_MOVE, 150f, y);
        for (int i = 0; i < 9; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 30f;
            dispatchPointer(pager, downTime, tMs, MotionEvent.ACTION_MOVE, 150f, y);
        }
        final long frameNanos = tMs * 1_000_000L;
        host(pager)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        frameNanos + 10_000_000L, frameNanos, frameNanos + 6_000_000L);
        // Forward remaining page slack = 300 - 295 = 5 px -> prediction clamps strictly to -5f!
        assertThat(pager.sceneLayout().getRemainingDragHeadroomPx(-1)).isEqualTo(5);
        assertThat(pager.getVisualDragPredictionOffsetPx()).isEqualTo(-5f);
        // Reversing backward from -295 px has 100 - (-295) = 395 px headroom (NOT clamped to 0!).
        assertThat(pager.sceneLayout().getRemainingDragHeadroomPx(+1)).isEqualTo(395);
        endDragCancel(pager);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void
            cellDividerScrollAxisPaddingClip_preventsGutterBleedWhilePreservingBreadthOverhang() {
        final int padLeft = 20;
        final int padTop = 24;
        final int padRight = 20;
        final int padBottom = 24;
        final FullBreadthDivider divider = new FullBreadthDivider(Color.GREEN, VIEWPORT);
        final ProbeListView list =
                ProbeListView.create(mActivity, true, false, 6, false, divider, 6);
        list.setPadding(padLeft, padTop, padRight, padBottom);
        list.setClipToPadding(true);
        // Item height 94 + spacing 6 = 100 px pitch; after scroll -58 and -42 drag (total 100 px),
        // item 1 is at [24, 118], divider between item 0 and 1 sits at [18, 24], and divider
        // between item 1 and 2 sits at [118, 124].
        // Scroll -50 -> after -42 drag (total 92 px): item 0 ends at 24 + 94 - 92 = 26, so the
        // divider between item 0 and item 1 sits at y=[26, 32]! Under renderOffset < -10f, that
        // divider shifts up into [12, 20] inside top padding [0, 24) — MUST be clipped out!
        // Meanwhile divider between item 1 and item 2 sits at [126, 132], shifted to ~[112, 118],
        // and MUST still paint green across breadth padding x=5 (overhang preserved!).
        list.setAdapter(new ColoredRowsAdapter(20, VIEWPORT - padLeft - padRight, 94, Color.BLUE));
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        host(list).scrollForInput(-50);
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        final float pred = list.getVisualDragPredictionOffsetPx();
        assertThat(pred).isLessThan(-10f);

        final Bitmap bmp = renderToBitmap(list, VIEWPORT, VIEWPORT);
        // Zero green divider bleed anywhere in top or bottom scroll-axis padding gutters!
        for (int y = 0; y < padTop; y++) {
            assertThat(bmp.getPixel(VIEWPORT / 2, y))
                    .as("scroll-axis top padding bleed at y=" + y)
                    .isNotEqualTo(Color.GREEN);
        }
        for (int y = VIEWPORT - padBottom; y < VIEWPORT; y++) {
            assertThat(bmp.getPixel(VIEWPORT / 2, y))
                    .as("scroll-axis bottom padding bleed at y=" + y)
                    .isNotEqualTo(Color.GREEN);
        }
        // Visible divider (between items 1 and 2, shifted by pred) STILL overhangs into left &
        // right breadth padding (x=5 and x=VIEWPORT-5)!
        final int shiftedVisibleDividerY = Math.round(129f + pred);
        assertThat(bmp.getPixel(VIEWPORT / 2, shiftedVisibleDividerY)).isEqualTo(Color.GREEN);
        assertThat(bmp.getPixel(5, shiftedVisibleDividerY)).isEqualTo(Color.GREEN);
        assertThat(bmp.getPixel(VIEWPORT - 5, shiftedVisibleDividerY)).isEqualTo(Color.GREEN);
        endDragCancel(list);
    }

    private static Bitmap renderToBitmap(final View view, final int width, final int height) {
        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static final class OverlayColorDecoration implements SectionDecoration {
        private final Paint mPaint = new Paint();

        OverlayColorDecoration(final int color) {
            mPaint.setColor(color);
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {}

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            canvas.drawRect(
                    bounds.getLeft(),
                    bounds.getTop(),
                    bounds.getRight(),
                    bounds.getBottom(),
                    mPaint);
        }
    }

    private static final class FullBreadthDivider extends ColorDrawable {
        private final Paint mPaint = new Paint();
        private final int mHostWidth;

        FullBreadthDivider(final int color, final int hostWidth) {
            super(color);
            mPaint.setColor(color);
            mHostWidth = hostWidth;
        }

        @Override
        public void draw(final Canvas canvas) {
            final Rect b = getBounds();
            canvas.drawRect(0, b.top, mHostWidth, b.bottom, mPaint);
        }
    }

    private static final class VariableHeightAdapter extends BaseAdapter {
        private final int[] mHeights;
        private final int mWidth;

        VariableHeightAdapter(final int[] heights, final int width) {
            mHeights = heights;
            mWidth = width;
        }

        @Override
        public int getCount() {
            return mHeights.length;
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
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeights[position]));
            return view;
        }
    }
}
