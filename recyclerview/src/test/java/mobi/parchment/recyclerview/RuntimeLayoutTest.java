// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class RuntimeLayoutTest {
    private static final int CONTROL = android.R.id.button2;
    private final Policy mPolicy = new Policy();
    private RecyclerView mHost;
    private PatternLayoutManager mLayout;
    private Photos mPhotos;
    private View mOutside;
    private boolean mVertical;

    @Test
    public void anIndexedOffsetAroundReflowUsesTheNewPatternGeometry() {
        for (final boolean placementFirst : new boolean[] {true, false}) {
            mount(true, false, true);
            positionAndFocus();
            if (placementFirst) mLayout.scrollToPositionWithOffset(65, -13);
            change(mosaic());
            if (!placementFirst) mLayout.scrollToPositionWithOffset(65, -13);
            final Parcelable pending = mLayout.onSaveInstanceState();
            size(120, 180);
            assertThat(edge(65)).isEqualTo(-13);

            mount(true, false, true);
            change(mosaic());
            mLayout.onRestoreInstanceState(pending);
            size(120, 180);
            assertThat(edge(65)).isEqualTo(-13);
        }
    }

    @Test
    public void rowsGridAndMosaicRetainTheFocusedControlAtItsActualTileEdge() {
        mount(true, false, true);
        positionAndFocus();
        change(SectionLayout.grid(2));
        size(120, 180);
        focusedAt(11, 103);
        change(mosaic());
        size(120, 180);
        focusedAt(11, 103);
        final AccessibilityNodeInfo.CollectionItemInfo item =
                tile(11).createAccessibilityNodeInfo().getCollectionItemInfo();
        assertThat(item.getRowIndex()).isEqualTo(11);
        assertThat(item.getColumnIndex()).isOne();
        change(SectionLayout.rows());
        size(120, 180);
        focusedAt(11, 103);
        assertThat(mHost.getAdapter()).isSameAs(mPhotos);
    }

    @Test
    public void aSecondLayoutRequestedDuringAttachmentKeepsTheOriginalFocusedEdge() {
        final Policy replacement = new Policy();
        replacement.mLayout = diagonal(true);
        verifySwitchOnAttach(replacement, 1);
    }

    @Test
    public void clearingTheLookupDuringAttachmentCommitsTheConstructorPatternAtTheFocusedEdge() {
        verifySwitchOnAttach(null, 0);
    }

    private void verifySwitchOnAttach(final Policy replacement, final int column) {
        mount(true, false, true);
        mHost.setLayoutParams(new FrameLayout.LayoutParams(120, 180));
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS);
        scroll(1283);
        assertThat(edge(11)).isEqualTo(37);
        assertThat(control(11).requestFocus()).isTrue();
        change(SectionLayout.grid(2));
        mHost.addOnChildAttachStateChangeListener(new SwitchOnAttach(mHost, mLayout, replacement));
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS);
        focusedAt(11, 37);
        final AccessibilityNodeInfo.CollectionItemInfo item =
                tile(11).createAccessibilityNodeInfo().getCollectionItemInfo();
        assertThat(item.getRowIndex()).isEqualTo(11);
        assertThat(item.getColumnIndex()).isEqualTo(column);
    }

    private static final class SwitchOnAttach
            implements RecyclerView.OnChildAttachStateChangeListener {
        private final RecyclerView mHost;
        private final PatternLayoutManager mManager;
        private final Policy mNext;

        SwitchOnAttach(
                final RecyclerView host, final PatternLayoutManager manager, final Policy next) {
            mHost = host;
            mManager = manager;
            mNext = next;
        }

        @Override
        public void onChildViewAttachedToWindow(final View view) {
            mHost.removeOnChildAttachStateChangeListener(this);
            mManager.setSectionLayoutLookup(mNext);
        }

        @Override
        public void onChildViewDetachedFromWindow(final View view) {}
    }

    @Test
    public void simultaneousBreadthAndPaddingChangesRetainTheOldPhysicalEdgeOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false})
            for (final boolean rtl : new boolean[] {false, true}) {
                mount(vertical, rtl, true);
                padding(5, 3);
                size(126, 188);
                scroll(1217);
                assertThat(control(11).requestFocus()).isTrue();
                final int old = edge(11) - 5;
                change(mosaic());
                padding(19, 7);
                size(164, 208);
                focusedAt(11, 19 + old);
            }
    }

    @Test
    public void aStableItemMovesBeforeOrAfterItsSwitchAndRetainsItsOwnControl() {
        for (final boolean editFirst : new boolean[] {true, false}) {
            mount(true, false, true);
            positionAndFocus();
            if (!editFirst) change(mosaic());
            final long id = mPhotos.mIds.remove(11);
            mPhotos.mIds.add(17, id);
            mPhotos.notifyDataSetChanged();
            if (editFirst) change(mosaic());
            size(120, 180);
            assertThat(mHost.getChildViewHolder(tile(17)).getItemId()).isEqualTo(111);
            focusedAt(17, 103);
        }
    }

    @Test
    public void explicitJumpAfterThePolicyChangeWinsOverSavedKeyboardFocus() {
        mount(true, false, true);
        positionAndFocus();
        change(mosaic());
        mHost.scrollToPosition(31);
        size(120, 180);
        assertThat(edge(31)).isZero();
        assertThat(mLayout.findViewByPosition(11)).isNull();
    }

    @Test
    public void theFirstVisibleTileHoldsItsEdgeWithoutStealingOutsideFocus() {
        mount(true, false, false);
        scroll(1217);
        assertThat(mOutside.requestFocus()).isTrue();
        assertThat(edge(10)).isEqualTo(-17);
        change(mosaic());
        size(120, 180);
        assertThat(edge(10)).isEqualTo(-17);
        assertThat(mOutside.isFocused()).isTrue();
    }

    @Test
    public void accessibilityFocusCanAnchorTheWindowWithoutTakingKeyboardFocus() {
        mount(true, false, true);
        scroll(1217);
        assertThat(mOutside.requestFocus()).isTrue();
        assertThat(
                        control(11)
                                .performAccessibilityAction(
                                        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
                .isTrue();
        change(mosaic());
        size(120, 180);
        assertThat(edge(11)).isEqualTo(103);
        assertThat(control(11).isAccessibilityFocused()).isTrue();
        assertThat(mOutside.isFocused()).isTrue();
    }

    @Test
    public void keyboardAndServiceControlsKeepIndependentFocusWhenBothAreVisible() {
        mount(true, false, true);
        positionAndFocus();
        assertThat(
                        control(10)
                                .performAccessibilityAction(
                                        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
                .isTrue();
        change(mosaic());
        size(120, 180);
        focusedAt(11, 103);
        assertThat(control(10).isAccessibilityFocused()).isTrue();
    }

    @Test
    public void aRemovedStablePhotoUsesTheNearestSurvivingOrdinalForPlacement() {
        mount(true, false, true);
        positionAndFocus();
        change(mosaic());
        mPhotos.mIds.remove(11);
        mPhotos.notifyItemRemoved(11);
        size(120, 180);
        assertThat(mHost.getChildViewHolder(tile(11)).getItemId()).isEqualTo(112);
        assertThat(edge(11)).isEqualTo(103);
    }

    @Test
    public void aGranularInsertMapsTheFocusedPositionalItemAcrossTheSwitch() {
        mount(true, false, false);
        positionAndFocus();
        change(mosaic());
        mPhotos.mIds.add(0, 999L);
        mPhotos.notifyItemInserted(0);
        size(120, 180);
        focusedAt(12, 103);
    }

    @Test
    public void aPositionalFullRefreshKeepsTheVisibleOrdinal() {
        mount(true, false, false);
        positionAndFocus();
        change(mosaic());
        Collections.reverse(mPhotos.mIds);
        mPhotos.notifyDataSetChanged();
        size(120, 180);
        focusedAt(11, 103);
    }

    @Test
    public void theNaturalContentEdgesClampAnUnreachableTileOffset() {
        mount(true, false, true);
        assertThat(control(1).requestFocus()).isTrue();
        change(SectionLayout.grid(2));
        size(120, 180);
        assertThat(edge(1)).isZero();
        change(SectionLayout.rows());
        size(120, 100);
        mHost.scrollToPosition(79);
        size(120, 100);
        scroll(20);
        assertThat(edge(79)).isEqualTo(-20);
        assertThat(control(79).requestFocus()).isTrue();
        change(SectionLayout.grid(2));
        size(120, 100);
        assertThat(edge(79)).isEqualTo(40);
        assertThat(mHost.canScrollVertically(1)).isFalse();
    }

    @Test
    public void clearingTheLookupRecoversTheSameEdgeInTheConstructorPattern() {
        mount(true, false, true);
        positionAndFocus();
        change(mosaic());
        size(120, 180);
        mLayout.setSectionLayoutLookup(null);
        size(120, 180);
        focusedAt(11, 103);
    }

    @Test
    public void aPinnedHeadingAtTheSameEdgeKeepsItsDeepBodyWindowWhenRefreshed() {
        mount(true, false, true);
        change(SectionLayout.grid(2).withPinnedHeader(25));
        size(120, 180);
        mHost.scrollToPosition(61);
        size(120, 180);
        assertThat(control(0).requestFocus()).isTrue();
        final int prior = mHost.computeVerticalScrollOffset();
        mLayout.setSectionLayoutLookup(mPolicy);
        size(120, 180);
        assertThat(mHost.computeVerticalScrollOffset()).isEqualTo(prior);
        assertThat(edge(0)).isZero();
        assertThat(mLayout.findViewByPosition(61)).isNotNull();
    }

    @Test
    public void recreatingTheActivityRestoresTheGalleryAndItsFocusedStablePhoto() {
        try (ActivityController<PolicyScreen> scenario =
                Robolectric.buildActivity(PolicyScreen.class).setup()) {
            PolicyScreen screen = scenario.get();
            screen.size();
            screen.mHost.scrollBy(0, 1217);
            final View old = screen.mManager.findViewByPosition(11).findViewById(CONTROL);
            assertThat(old.requestFocus()).isTrue();
            screen.mPolicy.mLayout = diagonal(true);
            screen.mManager.setSectionLayoutLookup(screen.mPolicy);
            screen.size();
            assertThat(screen.mManager.findViewByPosition(11).getTop()).isEqualTo(103);
            scenario.recreate();
            screen = scenario.get();
            screen.size();
            final View row = screen.mManager.findViewByPosition(11);
            assertThat(row.getTop()).isEqualTo(103);
            assertThat(screen.mHost.findFocus())
                    .isSameAs(row.findViewById(CONTROL))
                    .isNotSameAs(old);
            assertThat(screen.mHost.getChildViewHolder(row).getItemId()).isEqualTo(111);
        }
    }

    public static final class PolicyScreen extends Activity {
        final Policy mPolicy = new Policy();
        RecyclerView mHost;
        PatternLayoutManager mManager;

        @Override
        protected void onCreate(final Bundle saved) {
            super.onCreate(saved);
            mHost = new RecyclerView(this);
            mHost.setId(android.R.id.list);
            mHost.setItemAnimator(null);
            final GridPatternGroupDefinition square =
                    new GridPatternGroupDefinition(
                            true,
                            Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
            mManager =
                    new PatternLayoutManager(
                            RecyclerView.VERTICAL, 0, 1, Collections.singletonList(square));
            mPolicy.mLayout = saved == null ? SectionLayout.rows() : diagonal(true);
            mManager.setSectionLayoutLookup(mPolicy);
            mHost.setLayoutManager(mManager);
            mHost.setAdapter(new Photos(true));
            setContentView(mHost, new ViewGroup.LayoutParams(120, 180));
        }

        void size() {
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, 120, 180);
        }
    }

    private void mount(final boolean vertical, final boolean rtl, final boolean stable) {
        mVertical = vertical;
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AccessibilityManager access =
                (AccessibilityManager) activity.getSystemService(Activity.ACCESSIBILITY_SERVICE);
        shadowOf(access).setEnabled(true);
        shadowOf(access).setTouchExplorationEnabled(true);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mOutside = new View(activity);
        mOutside.setFocusableInTouchMode(true);
        root.addView(mOutside, new FrameLayout.LayoutParams(5, 5));
        mHost = new RecyclerView(activity);
        mHost.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.addView(mHost);
        mHost.setItemAnimator(null);
        final GridPatternGroupDefinition grid =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mLayout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        0,
                        1f,
                        Collections.singletonList(grid));
        mHost.setLayoutManager(mLayout);
        mPhotos = new Photos(stable);
        mHost.setAdapter(mPhotos);
        change(SectionLayout.rows());
        size(120, 180);
    }

    private void positionAndFocus() {
        scroll(1217);
        assertThat(edge(11)).isEqualTo(103);
        assertThat(control(11).requestFocus()).isTrue();
    }

    private void focusedAt(final int position, final int expected) {
        assertThat(mHost.findFocus()).isSameAs(control(position));
        assertThat(edge(position)).isEqualTo(expected);
    }

    private SectionLayout mosaic() {
        return diagonal(mVertical);
    }

    private static SectionLayout diagonal(final boolean vertical) {
        return SectionLayout.mosaic(
                new GridPatternGroupDefinition(
                        vertical,
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 1, 1),
                                new GridPatternItemDefinition(1, 1, 1, 1))));
    }

    private void change(final SectionLayout policy) {
        mPolicy.mLayout = policy;
        mLayout.setSectionLayoutLookup(mPolicy);
    }

    private void scroll(final int distance) {
        mHost.scrollBy(mVertical ? 0 : distance, mVertical ? distance : 0);
    }

    private void padding(final int main, final int cross) {
        if (mVertical) mHost.setPadding(cross, main, cross, 3);
        else mHost.setPadding(main, cross, 3, cross);
    }

    private void size(final int breadth, final int extent) {
        final int w = mVertical ? breadth : extent, h = mVertical ? extent : breadth;
        mHost.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        mHost.layout(0, 0, w, h);
    }

    private View tile(final int position) {
        final View child = mLayout.findViewByPosition(position);
        assertThat(child).as("visible tile at %s", position).isNotNull();
        return child;
    }

    private View control(final int position) {
        return tile(position).findViewById(CONTROL);
    }

    private int edge(final int position) {
        return mVertical ? tile(position).getTop() : tile(position).getLeft();
    }

    private static final class Policy implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        SectionLayout mLayout;

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return mLayout;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View view) {
            super(view);
        }
    }

    private static final class Photos extends RecyclerView.Adapter<Holder> {
        final List<Long> mIds = new ArrayList<>();

        Photos(final boolean stable) {
            setHasStableIds(stable);
            for (int i = 0; i < 80; i++) mIds.add(100L + i);
        }

        @Override
        public int getItemCount() {
            return mIds.size();
        }

        @Override
        public long getItemId(final int pos) {
            return mIds.get(pos);
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final FrameLayout tile = new FrameLayout(parent.getContext());
            final Button secondary = new Button(parent.getContext());
            secondary.setId(CONTROL);
            secondary.setFocusableInTouchMode(true);
            tile.addView(secondary, new FrameLayout.LayoutParams(-1, -1));
            return new Holder(tile);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int pos) {}
    }
}
