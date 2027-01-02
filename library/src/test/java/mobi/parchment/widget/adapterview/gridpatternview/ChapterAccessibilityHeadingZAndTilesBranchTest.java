// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.AlphaAnimation;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Arrays;
import mobi.parchment.R;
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
public class ChapterAccessibilityHeadingZAndTilesBranchTest {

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

    @Test
    public void chapterAccessibilityAndGridPatternViewA11yActionsCovered() {
        // ChapterAccessibility.handles: next, previous, unrelated!
        assertTrue(ChapterAccessibility.handles(R.id.parchment_next_chapter));
        assertTrue(ChapterAccessibility.handles(R.id.parchment_previous_chapter));
        assertFalse(ChapterAccessibility.handles(AccessibilityNodeInfo.ACTION_CLICK));

        final GridPatternView<BaseAdapter> grid =
                new GridPatternView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        grid.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1)));

        // Empty / detached performAccessibilityAction & onInitializeAccessibilityNodeInfo guards!
        final AccessibilityNodeInfo emptyInfo = new AccessibilityNodeInfo();
        grid.onInitializeAccessibilityNodeInfo(emptyInfo);
        assertFalse(grid.performAccessibilityAction(R.id.parchment_next_chapter, null));

        // Mount sectioned GridPatternView with chapter headings!
        final SectionAdapter sections = new SectionAdapter(4, true);
        sections.insertSection(0, SharedTestAdapters.FixedRows.stable(10, 100, 100), 1);
        sections.insertSection(
                1, SharedTestAdapters.FixedRows.stable(10, 100, 100).withFirstId(200L), 2);
        sections.insertSection(
                2, SharedTestAdapters.FixedRows.stable(10, 100, 100).withFirstId(400L), 3);
        grid.setAdapter(sections);
        grid.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(44));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, grid, 240, 320);

        // Disabled host skips chapter actions in describe() and returns false in
        // performAccessibilityAction!
        grid.setEnabled(false);
        grid.onInitializeAccessibilityNodeInfo(new AccessibilityNodeInfo());
        assertFalse(grid.performAccessibilityAction(R.id.parchment_next_chapter, null));
        grid.setEnabled(true);

        // Enabled host populates next/prev chapter actions and performs next & previous chapter
        // jumps!
        final AccessibilityNodeInfo enabledInfo = new AccessibilityNodeInfo();
        grid.onInitializeAccessibilityNodeInfo(enabledInfo);
        assertTrue(grid.performAccessibilityAction(R.id.parchment_next_chapter, null));
        ParchmentViewTestFixtures.layoutExactly(grid, 240, 320);
        grid.onInitializeAccessibilityNodeInfo(new AccessibilityNodeInfo());
        assertTrue(grid.performAccessibilityAction(R.id.parchment_previous_chapter, null));
        ParchmentViewTestFixtures.layoutExactly(grid, 240, 320);

        // Direct ChapterAccessibility null-index, null-heading, hidden-heading arrived & clear
        // guards!
        final ChapterAccessibility a11y = new ChapterAccessibility();
        assertEquals(-1, a11y.request(null, 0, R.id.parchment_next_chapter));
        a11y.arrived(0, null);
        final View hidden = new View(mActivity);
        hidden.setVisibility(View.GONE);
        a11y.arrived(0, hidden);
        a11y.clear();
    }

    @Test
    public void pinnedHeadingZAndTransformedTilesLifecycleAndGuardBranchesCovered() {
        // 1. PinnedHeadingZ: null host/heading, detach/attach, other-view callbacks, external
        // elevation drift, clear!
        final PinnedHeadingZ z = new PinnedHeadingZ();
        z.attachToWindow(); // mHost == null -> no-op
        z.detachFromWindow();
        assertTrue(z.onPreDraw()); // mHeading == null -> true

        final FrameLayout host = new FrameLayout(mActivity);
        final View heading = new View(mActivity);
        final View sibling = new View(mActivity);
        sibling.setElevation(4f);
        host.addView(sibling);
        host.addView(heading);
        mRoot.addView(host, new FrameLayout.LayoutParams(200, 200));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 200);

        z.place(host, heading);
        assertTrue(z.onPreDraw());
        // Other view attach/detach callbacks ignored (v != mHost)!
        z.onViewAttachedToWindow(sibling);
        z.onViewDetachedFromWindow(sibling);
        // Host detach pauses preDraw, then reattach resumes!
        z.detachFromWindow();
        assertTrue(z.onPreDraw());
        z.attachToWindow();
        z.onViewDetachedFromWindow(host);
        z.onViewAttachedToWindow(host);

        // External elevation drift before clear -> restore leaves external elevation untouched!
        heading.setElevation(99f);
        z.clear();
        assertEquals(99f, heading.getElevation(), 0.01f);

        // Place again, detach host from mRoot while still placed, then clear!
        heading.setElevation(0f);
        z.place(host, heading);
        mRoot.removeView(host);
        assertTrue(z.onPreDraw());
        z.clear();

        // 2. TransformedTiles: fillAfter animation, out-of-bounds views, non-host attach/detach,
        // detached onPreDraw!
        mRoot.addView(host, new FrameLayout.LayoutParams(200, 200));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 200);
        final TransformedTiles tiles = new TransformedTiles(host);
        final View offRight = new View(mActivity);
        host.addView(offRight);
        offRight.layout(250, 0, 300, 50);
        offRight.setTranslationX(5f);
        final View offBottom = new View(mActivity);
        host.addView(offBottom);
        offBottom.layout(0, 250, 50, 300);
        offBottom.setTranslationY(5f);
        final View endedFillAfter = new View(mActivity);
        host.addView(endedFillAfter);
        endedFillAfter.layout(0, 0, 50, 50);
        final AlphaAnimation anim = new AlphaAnimation(1f, 0.5f);
        anim.setDuration(100);
        anim.setFillAfter(true);
        endedFillAfter.setAnimation(anim);

        tiles.beginLayout();
        assertFalse(tiles.keep(offRight, false));
        assertFalse(tiles.keep(offBottom, false));
        assertTrue(tiles.keep(endedFillAfter, true));
        tiles.endLayout();

        // Non-host callbacks ignored; detach while watching pauses; clear resets!
        tiles.onViewAttachedToWindow(sibling);
        tiles.onViewDetachedFromWindow(sibling);
        mRoot.removeView(host);
        assertTrue(tiles.onPreDraw());
        mRoot.addView(host);
        tiles.attachToWindow();
        tiles.clear();
    }
}
