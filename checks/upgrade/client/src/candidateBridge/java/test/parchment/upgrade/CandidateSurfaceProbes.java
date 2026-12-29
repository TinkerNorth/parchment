// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.app.Activity;
import android.graphics.PointF;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;

final class CandidateSurfaceProbes {
    private static final int VIEWPORT_WIDTH = 360;
    private static final int VIEWPORT_HEIGHT = 256;
    private static final int ROW_HEIGHT = 80;
    private static final int ITEM_COUNT = 30;
    private static final int GROUP_COUNT = 10;
    private static final float ASPECT_RATIO = 1f;
    private static final int NO_SPACING = 0;
    private static final int PARALLAX_SCROLL_TARGET = 12;

    private CandidateSurfaceProbes() {}

    static void verify(final Activity activity) {
        verifyHorizontalRtlPatternMirrored(activity);
        verifyRecyclerParallaxView(activity);
    }

    private static void verifyHorizontalRtlPatternMirrored(final Activity activity) {
        final List<GridPatternGroupDefinition> patterns =
                BridgeContractProbe.buildMosaicPatterns(false);
        final RecyclerView horizontal = new RecyclerView(activity);
        horizontal.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        final PatternLayoutManager manager =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, NO_SPACING, ASPECT_RATIO, patterns);
        manager.setUseLogicalDirection(true);
        final BridgeContractProbe.TileAdapter adapter =
                new BridgeContractProbe.TileAdapter(ITEM_COUNT);
        horizontal.setLayoutManager(manager);
        horizontal.setAdapter(adapter);
        activity.setContentView(horizontal);
        JavaContractProbe.measureAndLayout(horizontal, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final View hero = manager.findViewByPosition(0);
        final View nextTile = manager.findViewByPosition(1);
        final boolean hasInitialTiles = hero != null && nextTile != null;
        JavaContractProbe.check(
                hasInitialTiles, "Expected horizontal RTL PatternLayoutManager tiles 0 and 1");
        final int heroRight = hero.getRight();
        final int nextTileRight = nextTile.getRight();
        final int heroLeft = hero.getLeft();
        JavaContractProbe.check(
                heroRight == VIEWPORT_WIDTH,
                "Expected horizontal RTL PatternLayoutManager tile 0 right edge at "
                        + VIEWPORT_WIDTH
                        + ", got "
                        + heroRight);
        JavaContractProbe.check(
                nextTileRight <= heroLeft,
                "Expected horizontal RTL PatternLayoutManager tile 1 placed left of tile 0");
        final PointF scrollVector = manager.computeScrollVectorForPosition(PARALLAX_SCROLL_TARGET);
        JavaContractProbe.check(scrollVector != null, "Expected non-null RTL scroll vector");
        final float forwardVectorX = scrollVector.x;
        JavaContractProbe.check(
                forwardVectorX < 0f,
                "Expected RTL horizontal PatternLayoutManager forward scroll vector < 0");
        PredictiveProbe.verify(manager);
    }

    private static void verifyRecyclerParallaxView(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();
        final View stageRoot = inflater.inflate(R.layout.recycler_parallax, host, false);
        final RecyclerParallaxView stage = stageRoot.findViewById(R.id.recycler_parallax);
        final ListView<Rows> background = JavaContractProbe.inflateVerticalList(activity, stage);
        final int matchParent = ViewGroup.LayoutParams.MATCH_PARENT;
        final Rows backgroundRows = new Rows(matchParent, ROW_HEIGHT, true, GROUP_COUNT);
        background.setAdapter(backgroundRows);
        final List<GridPatternGroupDefinition> patterns =
                BridgeContractProbe.buildMosaicPatterns(true);
        final RecyclerView foreground = new RecyclerView(activity);
        final PatternLayoutManager manager =
                new PatternLayoutManager(RecyclerView.VERTICAL, NO_SPACING, ASPECT_RATIO, patterns);
        final BridgeContractProbe.TileAdapter foregroundAdapter =
                new BridgeContractProbe.TileAdapter(ITEM_COUNT);
        foreground.setLayoutManager(manager);
        foreground.setAdapter(foregroundAdapter);
        stage.setPlanes(background, foreground);
        host.addView(stage);
        JavaContractProbe.measureAndLayout(stage, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        final int backgroundChildren = background.getChildCount();
        final int foregroundChildren = foreground.getChildCount();
        final boolean laidOutBoth = backgroundChildren > 0 && foregroundChildren > 0;
        JavaContractProbe.check(
                laidOutBoth, "Expected XML RecyclerParallaxView to lay out both planes");
        final int backPositionBefore = background.getFirstVisiblePosition();
        final View backFirstBefore = background.getChildAt(0);
        final int backTopBefore = backFirstBefore.getTop();
        manager.scrollToPosition(PARALLAX_SCROLL_TARGET);
        JavaContractProbe.measureAndLayout(stage, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        final int backPositionAfter = background.getFirstVisiblePosition();
        final View backFirstAfter = background.getChildAt(0);
        final int backTopAfter = backFirstAfter.getTop();
        final boolean moved =
                backPositionAfter != backPositionBefore || backTopAfter != backTopBefore;
        JavaContractProbe.check(
                moved, "Expected RecyclerParallaxView background to project when foreground moves");
    }
}
