// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Parcelable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class RuntimePatternLayoutTest {
    private static final int CONTROL = 0x7f01009;
    private final Policy mPolicy = new Policy();
    private final Photos mPhotos = new Photos();
    private GridPatternView<Adapter> mGrid;
    private View mOutside;
    private boolean mVertical;

    @Test
    public void switchingRowsToGridToMosaicAndBackKeepsNamedFocusAndIndependentSelection() {
        mount(true, false, false);
        positionAndFocus();
        mGrid.setSelection(10);
        change(SectionLayout.grid(2));
        layout(120, 180);
        focusedAt(11, 103);
        change(mosaic());
        layout(120, 180);
        focusedAt(11, 103);
        assertEquals(110, mGrid.getSelectedItemId());
        final AccessibilityNodeInfo.CollectionItemInfo item =
                tile(11).createAccessibilityNodeInfo().getCollectionItemInfo();
        assertEquals(11, item.getRowIndex());
        assertEquals(1, item.getColumnIndex());
        assertEquals(1, item.getRowSpan());
        assertEquals(1, item.getColumnSpan());
        change(SectionLayout.rows());
        layout(120, 180);
        focusedAt(11, 103);
        assertEquals(110, mGrid.getSelectedItemId());
        assertTrue(
                mGrid.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)));
        assertEquals(12, mGrid.getPositionForView(mGrid.findFocus()));
    }

    @Test
    public void resizeUsesTheNewMosaicInsetAndPreservesThePaddedEdgeInBothAxesAndDirections() {
        for (final boolean vertical : new boolean[] {false, true}) {
            for (final boolean rtl : new boolean[] {false, true}) {
                mount(vertical, rtl, false);
                padding(5, 3);
                layout(126, 188);
                host().scrollForInput(-1217);
                assertTrue(control(11).requestFocus());
                final int previousDistance = edge(11) - 5;
                change(mosaic());
                padding(19, 7);
                layout(164, 208);
                focusedAt(11, 19 + previousDistance);
            }
        }
    }

    @Test
    public void aVisibleSelectionHasPriorityWhenKeyboardFocusIsOutside() {
        mount(true, false, false);
        host().scrollForInput(-1217);
        assertTrue(mOutside.requestFocus());
        mGrid.setSelection(11);
        change(mosaic());
        layout(120, 180);
        assertEquals(103, edge(11));
        assertEquals(111, mGrid.getSelectedItemId());
        assertTrue(mOutside.isFocused());
    }

    @Test
    public void pureAccessibilityFocusKeepsItsOwnItemAndNeverTakesKeyboardFocus() {
        mount(true, false, false);
        host().scrollForInput(-1217);
        enableAccessibility();
        assertTrue(mOutside.requestFocus());
        mGrid.setSelection(10);
        accessibilityFocus(11);
        change(mosaic());
        layout(120, 180);
        assertEquals(103, edge(11));
        assertTrue(control(11).isAccessibilityFocused());
        assertTrue(mOutside.isFocused());
        assertEquals(110, mGrid.getSelectedItemId());
    }

    @Test
    public void distinctKeyboardAndAccessibilityFocusSurviveWhenBothTilesRemainVisible() {
        mount(true, false, false);
        positionAndFocus();
        enableAccessibility();
        accessibilityFocus(10);
        change(mosaic());
        layout(120, 180);
        focusedAt(11, 103);
        assertTrue(control(10).isAccessibilityFocused());
        assertEquals(43, edge(10));
    }

    @Test
    public void anEditAndPolicyChangeInEitherOrderRetainTheMovedStableTile() {
        for (final boolean editFirst : new boolean[] {false, true}) {
            mount(true, false, false);
            positionAndFocus();
            mGrid.setSelection(10);
            if (!editFirst) change(mosaic());
            mPhotos.mIds.add(15, mPhotos.mIds.remove(11));
            mPhotos.notifyItemRangeMoved(11, 15, 1);
            if (editFirst) change(mosaic());
            layout(120, 180);
            focusedAt(15, 103);
            assertEquals(111, mPhotos.getItemId(15));
            assertEquals(110, mGrid.getSelectedItemId());
            mPhotos.reset();
        }
    }

    @Test
    public void aRemovedAnchorUsesItsSurvivingOrdinalWithoutFocusingTheReplacement() {
        mount(true, false, false);
        positionAndFocus();
        change(mosaic());
        mPhotos.mIds.remove(11);
        mPhotos.notifyItemRangeRemoved(11, 1);
        layout(120, 180);
        assertEquals(112, mPhotos.getItemId(11));
        assertEquals(103, edge(11));
        assertFalse(control(11).isFocused());
    }

    @Test
    public void anIndexedOffsetAroundReflowUsesTheNewPatternGeometry() {
        for (final boolean placementFirst : new boolean[] {true, false}) {
            mount(true, false, false);
            positionAndFocus();
            if (placementFirst) mGrid.scrollToPositionWithOffset(65, -13);
            change(mosaic());
            if (!placementFirst) mGrid.scrollToPositionWithOffset(65, -13);
            layout(120, 180);
            assertEquals(-13, edge(65));
            layout(120, 180);
            assertEquals(-13, edge(65));
        }
    }

    @Test
    public void anExplicitRevealDuringReflowUsesTheNewTileInsetAndKeepsSelection() {
        for (final boolean revealFirst : new boolean[] {true, false}) {
            mount(true, false, false);
            positionAndFocus();
            mGrid.setSelection(10);
            if (revealFirst) mGrid.scrollToPosition(65);
            change(mosaic());
            if (!revealFirst) mGrid.scrollToPosition(65);
            layout(120, 180);
            assertEquals(0, edge(65));
            assertEquals(110, mGrid.getSelectedItemId());
            layout(120, 180);
            assertEquals(0, edge(65));
        }
    }

    @Test
    public void anExplicitSelectionJumpDuringAPolicySwitchWinsOverTheOldVisibleFocus() {
        mount(true, false, true);
        host().scrollForInput(-1217);
        assertTrue(control(11).requestFocus());
        change(mosaic());
        mGrid.setSelection(65);
        layout(120, 180);
        assertNotNull(tile(65));
        assertEquals(165, mGrid.getSelectedItemId());
    }

    @Test
    public void aRestoredSamePolicyRetainsThePostSwitchTileEdgeAndNamedFocus() {
        mount(true, false, false);
        positionAndFocus();
        change(mosaic());
        layout(120, 180);
        final Parcelable saved = host().onSaveInstanceState();
        mount(true, false, false);
        change(mosaic());
        host().onRestoreInstanceState(saved);
        layout(120, 180);
        focusedAt(11, 103);
    }

    @Test
    public void changingThePolicyClampsTheActiveTileAtBothContentEdges() {
        mount(true, false, false);
        assertTrue(control(1).requestFocus());
        assertEquals(120, edge(1));
        change(SectionLayout.grid(2));
        layout(120, 180);
        focusedAt(1, 0);
        change(SectionLayout.rows());
        layout(120, 180);
        host().scrollForInput(-12000);
        assertTrue(control(79).requestFocus());
        assertTrue(edge(79) < 120);
        change(SectionLayout.grid(2));
        layout(120, 180);
        focusedAt(79, 120);
    }

    @Test
    public void beforeTheFirstDrawnGroupStartOnlyActuallyVisibleTilesCanSetTheEdge() {
        mount(true, false, false);
        assertTrue(mOutside.requestFocus());
        change(mosaic());
        layout(120, 180);
        host().scrollForInput(-677);
        assertEquals(-17, edge(11));
        change(SectionLayout.rows());
        layout(120, 180);
        assertEquals(-17, edge(11));
        assertTrue(mOutside.isFocused());
    }

    @Test
    public void aPositionalAdapterKeepsTheOrdinalWhenAFullRefreshChangesItsContents() {
        mPhotos.mStable = false;
        mount(true, false, false);
        positionAndFocus();
        change(mosaic());
        mPhotos.mIds.add(0, 999L);
        mPhotos.notifyDataSetChanged();
        layout(120, 180);
        focusedAt(11, 103);
        assertEquals(110, mPhotos.getItemId(11));
    }

    @Test
    public void anOffscreenServiceTargetCannotScrollTheKeyboardTargetOutOfPlace() {
        mount(true, false, false);
        change(SectionLayout.grid(3));
        layout(120, 180);
        host().scrollForInput(-97);
        assertTrue(control(11).requestFocus());
        final int previous = edge(11);
        enableAccessibility();
        accessibilityFocus(9);
        change(SectionLayout.rows());
        layout(120, 180);
        focusedAt(11, previous);
        final View earlier = tile(9);
        assertTrue(earlier == null || earlier.getBottom() <= 0);
    }

    @Test
    public void replacingTheAdapterWithAnEmptyOneDuringResolutionRetiresTheOldAnchor() {
        mount(true, false, false);
        positionAndFocus();
        final Photos empty = new Photos();
        empty.mIds.clear();
        mGrid.setSectionLayoutLookup(new ReplaceOnce(mGrid, empty));
        layout(120, 180);
        assertSame(empty, mGrid.getAdapter());
        assertEquals(0, mGrid.getChildCount());
        empty.reset();
        empty.notifyDataSetChanged();
        layout(120, 180);
        assertEquals(0, edge(0));
    }

    @Test
    public void theServiceKeepsTheSameAttachedNodeWhenItsCardMovesDuringARefresh() {
        for (final boolean fullRefresh : new boolean[] {false, true}) {
            mount(true, false, false);
            host().scrollForInput(-1217);
            enableAccessibility();
            assertTrue(mOutside.requestFocus());
            accessibilityFocus(11);
            final View original = control(11);
            final Detaches detaches = new Detaches();
            original.addOnAttachStateChangeListener(detaches);
            mPhotos.mIds.add(15, mPhotos.mIds.remove(11));
            if (fullRefresh) mPhotos.notifyDataSetChanged();
            else mPhotos.notifyItemRangeMoved(11, 15, 1);
            change(mosaic());
            layout(120, 180);
            assertEquals(0, detaches.mCount);
            assertSame(original, control(15));
            assertTrue(original.isAccessibilityFocused());
            assertTrue(mOutside.isFocused());
            assertEquals(103, edge(15));
            mPhotos.reset();
        }
    }

    @Test
    public void aNewBodyPatternRetainsItsFocusedCardAndTheServiceFocusedPinnedHeading() {
        mount(true, false, false);
        change(SectionLayout.rows().withPinnedHeader(20).withFooter(30));
        layout(120, 180);
        host().scrollForInput(-1217);
        assertEquals(123, edge(12));
        assertTrue(control(12).requestFocus());
        enableAccessibility();
        accessibilityFocus(0);
        final View heading = control(0);
        change(mosaic().withPinnedHeader(20).withFooter(17));
        layout(120, 180);
        focusedAt(12, 123);
        assertSame(heading, control(0));
        assertTrue(heading.isAccessibilityFocused());
        assertEquals(0, edge(0));
    }

    @Test
    public void reapplyingAPinnedHeadingPolicyKeepsTheBodyWhenTheHeadingOwnsKeyboardFocus() {
        mount(true, false, false);
        final SectionLayout policy = SectionLayout.rows().withPinnedHeader(20).withFooter(30);
        change(policy);
        layout(120, 180);
        host().scrollForInput(-1217);
        assertEquals(123, edge(12));
        assertTrue(control(0).requestFocus());
        change(policy);
        layout(120, 180);
        focusedAt(0, 0);
        assertNotNull(tile(12));
        assertEquals(123, edge(12));
    }

    @Test
    public void reapplyingAPolicyWithServiceFocusOnThePinnedHeadingKeepsTheVisibleBody() {
        mount(true, false, false);
        final SectionLayout policy = SectionLayout.rows().withPinnedHeader(20).withFooter(30);
        change(policy);
        layout(120, 180);
        host().scrollForInput(-1217);
        assertEquals(123, edge(12));
        assertTrue(mOutside.requestFocus());
        enableAccessibility();
        accessibilityFocus(0);
        final View original = control(0);
        change(policy);
        layout(120, 180);
        assertTrue(mOutside.isFocused());
        assertSame(original, control(0));
        assertTrue(original.isAccessibilityFocused());
        assertEquals(0, edge(0));
        assertNotNull(tile(12));
        assertEquals(123, edge(12));
    }

    @Test
    public void aServiceFocusedHeadingBecomingAnOrdinaryItemKeepsItsPhysicalEdge() {
        mount(true, false, false);
        change(SectionLayout.rows().withPinnedHeader(20));
        layout(120, 180);
        host().scrollForInput(-1217);
        enableAccessibility();
        assertTrue(mOutside.requestFocus());
        accessibilityFocus(0);
        final View original = control(0);
        change(SectionLayout.grid(2));
        layout(120, 180);
        assertSame(original, control(0));
        assertTrue(original.isAccessibilityFocused());
        assertTrue(mOutside.isFocused());
        assertEquals(0, edge(0));
    }

    private static final class Detaches implements View.OnAttachStateChangeListener {
        int mCount;

        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            mCount++;
        }
    }

    private static final class ReplaceOnce implements SectionLayoutLookup<Adapter> {
        private final GridPatternView<Adapter> mHost;
        private final Adapter mNext;

        ReplaceOnce(final GridPatternView<Adapter> host, final Adapter next) {
            mHost = host;
            mNext = next;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            if (child != mNext) mHost.setAdapter(mNext);
            return SectionLayout.grid(2);
        }
    }

    private void mount(final boolean vertical, final boolean rtl, final boolean snap) {
        mVertical = vertical;
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mOutside = new View(activity);
        mOutside.setFocusableInTouchMode(true);
        root.addView(mOutside, new FrameLayout.LayoutParams(5, 5));
        final ViewGroup examples =
                (ViewGroup) View.inflate(activity, R.layout.runtime_patterns, null);
        final int id =
                snap
                        ? R.id.runtime_snap
                        : vertical ? R.id.runtime_vertical : R.id.runtime_horizontal;
        mGrid = examples.findViewById(id);
        examples.removeView(mGrid);
        mGrid.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.addView(mGrid);
        mGrid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mGrid.setAdapter(mPhotos);
        change(SectionLayout.rows());
        layout(120, 180);
    }

    private void positionAndFocus() {
        host().scrollForInput(-1217);
        assertEquals(103, edge(11));
        assertTrue(control(11).requestFocus());
    }

    private void focusedAt(final int position, final int coordinate) {
        assertSame(control(position), mGrid.findFocus());
        assertEquals(coordinate, edge(position));
    }

    private void padding(final int main, final int cross) {
        if (mVertical) mGrid.setPadding(cross, main, cross, 3);
        else mGrid.setPadding(main, cross, 3, cross);
    }

    private void enableAccessibility() {
        final AccessibilityManager manager =
                (AccessibilityManager)
                        mGrid.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
    }

    private void accessibilityFocus(final int position) {
        assertTrue(
                control(position)
                        .performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        assertTrue(control(position).isAccessibilityFocused());
    }

    private SectionLayout mosaic() {
        return SectionLayout.mosaic(
                new GridPatternGroupDefinition(
                        mVertical,
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 1, 1),
                                new GridPatternItemDefinition(1, 1, 1, 1))));
    }

    private void change(final SectionLayout policy) {
        mPolicy.mCurrent = policy;
        mGrid.setSectionLayoutLookup(mPolicy);
    }

    private void layout(final int breadth, final int main) {
        final int width = mVertical ? breadth : main;
        final int height = mVertical ? main : breadth;
        mGrid.forceLayout();
        mGrid.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mGrid.layout(0, 0, width, height);
    }

    private AbstractAdapterView<?, ?> host() {
        return mGrid;
    }

    private View tile(final int pos) {
        return host().sceneLayout().getViewForPosition(pos);
    }

    private View control(final int pos) {
        return tile(pos).findViewById(CONTROL);
    }

    private int edge(final int pos) {
        return mVertical ? tile(pos).getTop() : tile(pos).getLeft();
    }

    private static final class Policy implements SectionLayoutLookup<Adapter> {
        SectionLayout mCurrent;

        @Override
        public SectionLayout layoutFor(final Adapter adapter) {
            return mCurrent;
        }
    }

    private static final class Photos extends IncrementalAdapter {
        boolean mStable = true;
        final List<Long> mIds = new ArrayList<>();

        Photos() {
            reset();
        }

        void reset() {
            mIds.clear();
            for (int i = 0; i < 80; i++) mIds.add(100L + i);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Long getItem(final int p) {
            return mIds.get(p);
        }

        @Override
        public long getItemId(final int p) {
            return mIds.get(p);
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public View getView(final int p, final View old, final ViewGroup parent) {
            if (old != null) return old;
            final FrameLayout row = new FrameLayout(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
            row.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            final View button = new View(parent.getContext());
            button.setId(CONTROL);
            button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            button.setFocusableInTouchMode(true);
            row.addView(button, new FrameLayout.LayoutParams(-1, -1));
            return row;
        }
    }
}
