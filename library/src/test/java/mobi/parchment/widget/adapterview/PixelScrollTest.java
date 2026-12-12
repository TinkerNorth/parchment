// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class PixelScrollTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final FrameLayout mScreen = new FrameLayout(mActivity);

    @Test
    public void aLogicalRtlSeekUsesThePhysicalLeftEdgeAndSignedPixelDelta() {
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        final IndexedRows rows = new IndexedRows(50000000);
        final ListView<?> list = open(R.layout.reveal_selecting_horizontal, rows);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        list.setUseLogicalDirection(true);
        layout(list);
        final int target = 41000000;
        list.scrollToPositionWithOffset(target, -11);
        layout(list);
        assertThat(row(list, target).getLeft()).isEqualTo(5);
        final long origin = list.getScrollOffsetPixels();
        assertThat(origin).isEqualTo(-4100000000L + 171);
        assertThat(list.scrollByPixels(-18)).isEqualTo(-18);
        assertThat(row(list, target).getLeft()).isEqualTo(23);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(origin - 18);
        assertThat(rows.mBinds).isLessThan(32);
    }

    @Test
    public void reversedOffsetsUseThePhysicalItemEdgeAndPhysicalSignedLongs() {
        final IndexedRows rows = new IndexedRows(50000000);
        final ListView<?> list = open(R.layout.surface_vertical_padded_list_view, rows);
        list.setReverseLayout(true);
        layout(list);
        final int requested = 41000000;
        list.scrollToPositionWithOffset(requested, -13);
        layout(list);
        assertThat(row(list, requested).getTop()).isEqualTo(17);
        final long origin = -4100000000L + 153;
        assertThat(list.getScrollOffsetPixels()).isEqualTo(origin);
        assertThat(list.scrollByPixels(12)).isEqualTo(12);
        assertThat(row(list, requested).getTop()).isEqualTo(5);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(origin + 12);
        assertThat(list.scrollByPixels(-19)).isEqualTo(-19);
        assertThat(row(list, requested).getTop()).isEqualTo(24);
        assertThat(rows.mBinds).isLessThan(28);
    }

    @Test
    public void actualForwardAndBackwardConsumptionMatchesTheDrawnContentAndFiniteBounds() {
        final ListView<?> list =
                open(R.layout.surface_vertical_padded_list_view, new IndexedRows(10));
        assertThat(list.getScrollOffsetPixels()).isZero();
        assertThat(list.scrollByPixels(37)).isEqualTo(37);
        assertThat(row(list, 0).getTop()).isEqualTo(-7);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(37);
        assertThat(list.scrollByPixels(4000)).isEqualTo(723);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(760);
        assertThat(row(list, 9).getBottom()).isEqualTo(270);
        assertThat(list.scrollByPixels(8)).isZero();
        assertThat(list.scrollByPixels(Integer.MIN_VALUE)).isEqualTo(-760);
        assertThat(list.getScrollOffsetPixels()).isZero();
    }

    @Test
    public void deepIndexedPositionUsesSignedPaddingRelativeEdgeAndKeepsTheLongCoordinate() {
        final IndexedRows rows = new IndexedRows(50000000);
        final ListView<?> list = open(R.layout.surface_vertical_padded_list_view, rows);
        final int position = 41000000;
        list.scrollToPositionWithOffset(position, -13);
        layout(list);
        assertThat(row(list, position).getTop()).isEqualTo(17);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(4100000013L);
        assertThat(rows.mBinds).isLessThan(20);
        assertThat(list.getSelectedItemPosition()).isEqualTo(-1);
        list.scrollToPositionWithOffset(position, 24);
        layout(list);
        assertThat(row(list, position).getTop()).isEqualTo(54);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(4099999976L);
    }

    @Test
    public void unknownUnindexedPrefixAndCircularOriginNeverBecomeAnEstimatedPixelCount() {
        final ListView<?> plain = open(R.layout.surface_vertical_padded_list_view, new Rows(500));
        plain.scrollToPositionWithOffset(150, -7);
        layout(plain);
        assertThat(row(plain, 150).getTop()).isEqualTo(23);
        assertThat(plain.getScrollOffsetPixels()).isEqualTo(Long.MIN_VALUE);
        final ListView<?> loop = open(R.layout.settle_list_centered_loop, new IndexedRows(10));
        assertThat(loop.getScrollOffsetPixels()).isEqualTo(Long.MIN_VALUE);
    }

    @Test
    public void centeredFiniteReadingLineCanHaveANegativeOffsetIncludingMinusOne() {
        final ListView<?> list = open(R.layout.settle_list_center, new IndexedRows(24));
        final int edge = row(list, 0).getTop();
        assertThat(edge).isPositive();
        assertThat(list.getScrollOffsetPixels()).isEqualTo(-edge);
        assertThat(list.scrollByPixels(edge - 1)).isEqualTo(edge - 1);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(-1);
    }

    @Test
    public void stoppingAnActiveSeekLeavesTheExactUnsnappedViewportIdleAcrossLaterFrames() {
        final ListView<?> list = open(R.layout.settle_list_start, new IndexedRows(80));
        assertThat(list.scrollByPixels(37)).isEqualTo(37);
        list.smoothScrollToPosition(27);
        final long before = list.getScrollOffsetPixels();
        assertThat(list.getScrollItemState().getTargetPosition()).isEqualTo(27);
        assertThat(before).isEqualTo(37);
        list.stopScroll();
        assertThat(list.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        assertThat(list.getScrollOffsetPixels()).isEqualTo(before);
        list.scrollToPositionWithOffset(36, 22);
        list.stopScroll();
        layout(list);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(before);
    }

    @Test
    public void horizontalDeltaChangesLeftEdgeAndKeepsTheInheritedViewCanvasAtZero() {
        final ListView<?> list = open(R.layout.reveal_selecting_horizontal, new IndexedRows(50));
        list.scrollToPositionWithOffset(14, -11);
        layout(list);
        assertThat(row(list, 14).getLeft()).isEqualTo(5);
        assertThat(list.scrollByPixels(-18)).isEqualTo(-18);
        assertThat(row(list, 14).getLeft()).isEqualTo(23);
        assertThat(list.getScrollX()).isZero();
        assertThat(list.getScrollOffsetPixels()).isEqualTo(1393);
    }

    @Test
    public void extremeSignedEdgesClampToARealEndpointAndBoundIndexedBinding() {
        final IndexedRows rows = new IndexedRows(800);
        final ListView<?> list = open(R.layout.surface_vertical_padded_list_view, rows);
        list.scrollToPositionWithOffset(400, Integer.MAX_VALUE);
        layout(list);
        assertThat(list.getScrollOffsetPixels()).isZero();
        list.scrollToPositionWithOffset(400, Integer.MIN_VALUE);
        layout(list);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(79760);
        assertThat(rows.mBinds).isLessThan(25);
    }

    @Test
    public void anUnindexedPlacementOutsideTheEntireFiniteDatasetClampsAtItsActualContent() {
        final ListView<?> list = open(R.layout.surface_vertical_padded_list_view, new Rows(8));
        list.scrollToPositionWithOffset(4, -1500);
        layout(list);
        assertThat(row(list, 7)).isNotNull();
        assertThat(row(list, 7).getBottom()).isEqualTo(270);
        list.scrollToPositionWithOffset(4, 1400);
        layout(list);
        assertThat(row(list, 0)).isNotNull();
        assertThat(row(list, 0).getTop()).isEqualTo(30);
    }

    @Test
    public void aNewPlacementFromTheMovementCallbackEndsTheOlderMultiFrameNudge() {
        final ListView<?> list = open(R.layout.surface_vertical_padded_list_view, new Rows(800));
        final PlaceOnMovement listener = new PlaceOnMovement();
        list.setOnScrollListener(listener);
        assertThat(list.scrollByPixels(12000)).isEqualTo(240);
        assertThat(row(list, 40)).isNull();
        layout(list);
        assertThat(row(list, 40).getTop()).isEqualTo(43);
    }

    @Test
    public void anUnindexedDeepEndpointReturnsTheDrawnDistanceWhenTheRequestPassesItsLastRow() {
        final ListView<?> list = open(R.layout.settle_list_center, new Rows(80));
        list.scrollToPositionWithOffset(78, 40);
        layout(list);
        final int before = row(list, 79).getTop();
        assertThat(list.getScrollOffsetPixels())
                .isEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
        final int consumed = list.scrollByPixels(4000);
        final int after = row(list, 79).getTop();
        assertThat(before - after).isPositive();
        assertThat(consumed).isEqualTo(before - after);
    }

    private static final class PlaceOnMovement implements OnScrollListener {
        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            view.setOnScrollListener(null);
            view.scrollToPositionWithOffset(40, 13);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private ListView<?> open(final int resource, final Rows rows) {
        mActivity.setContentView(mScreen);
        mScreen.removeAllViews();
        @SuppressWarnings("unchecked") // The inflated host is populated with the local adapter.
        final ListView<BaseAdapter> list =
                (ListView<BaseAdapter>)
                        mActivity.getLayoutInflater().inflate(resource, mScreen, false);
        list.setAdapter(rows);
        mScreen.addView(list, new FrameLayout.LayoutParams(300, 300));
        layout(list);
        return list;
    }

    private static View row(final ListView<?> list, final int position) {
        return ((AbstractAdapterView<?, ?>) list).sceneLayout().getViewForPosition(position);
    }

    private static void layout(final View host) {
        final int spec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        host.forceLayout();
        host.measure(spec, spec);
        host.layout(0, 0, 300, 300);
    }

    private static class Rows extends BaseAdapter {
        final int mCount;
        int mBinds;

        Rows(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mBinds++;
            if (convert != null) return convert;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return row;
        }
    }

    private static final class IndexedRows extends Rows implements FixedItemExtentProvider {
        IndexedRows(final int count) {
            super(count);
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return 100;
        }
    }
}
