// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.fakes.RoboMenu;

@RunWith(RobolectricTestRunner.class)
public final class ArchivePrintsTest {
    @Test
    public void namedSwipeRevealsTheMatchingPrintAndStillAllowsReorderAndUndo() {
        final CatalogActivity menu = GalleryDriver.topic("Touch & focus");
        GalleryDriver.card(menu, "Archive prints").performClick();
        final ActivityController<ArchivePrintsActivity> screen =
                Robolectric.buildActivity(
                                ArchivePrintsActivity.class,
                                shadowOf(menu).getNextStartedActivity())
                        .setup();
        ListView<?> list = layout(screen.get());
        final int count = list.getCount();
        View row = list.getChildAt(1);
        final long key = list.getItemIdAtPosition(1);
        final String title =
                row.<android.widget.TextView>findViewById(R.id.archive_print_title)
                        .getText()
                        .toString();
        assertThat(action(row, "Show actions for " + title))
                .isEqualTo(mobi.parchment.R.id.parchment_swipe_start);
        assertThat(row.performAccessibilityAction(mobi.parchment.R.id.parchment_swipe_start, null))
                .isTrue();
        assertThat(row.findViewById(R.id.archive_confirm).getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(list.getCount()).isEqualTo(count);
        assertThat(row.performAccessibilityAction(mobi.parchment.R.id.parchment_move_later, null))
                .isTrue();
        list = layout(screen.get());
        assertThat(list.getItemIdAtPosition(2)).isEqualTo(key);
        row = list.getChildAt(2);
        assertThat(action(row, "Hide actions for " + title))
                .isEqualTo(mobi.parchment.R.id.parchment_swipe_end);
        row.findViewById(R.id.archive_confirm).performClick();
        assertThat(list.getCount()).isEqualTo(count - 1);
        final long neighbor = list.getItemIdAtPosition(2);
        screen.recreate();
        list = layout(screen.get());
        assertThat(list.getCount()).isEqualTo(count - 1);
        final View first = list.getChildAt(0);
        assertThat(first.performAccessibilityAction(mobi.parchment.R.id.parchment_move_later, null))
                .isTrue();
        screen.get().findViewById(R.id.archive_undo).performClick();
        assertThat(list.getCount()).isEqualTo(count);
        assertThat(list.getItemIdAtPosition(2)).isEqualTo(key);
        assertThat(list.getItemIdAtPosition(3)).isEqualTo(neighbor);
        assertThat(screen.get().findViewById(R.id.archive_result).getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void focusableButtonsOpenAndCancelWithoutRemovingAnyPrint() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final View row = list.getChildAt(0);
        final int count = list.getCount();
        final Button toggle = row.findViewById(R.id.archive_toggle);
        assertThat(toggle.isFocusable()).isTrue();
        toggle.performClick();
        assertThat(row.findViewById(R.id.archive_confirm).getVisibility()).isEqualTo(View.VISIBLE);
        toggle.performClick();
        assertThat(row.findViewById(R.id.archive_confirm).getVisibility()).isEqualTo(View.GONE);
        assertThat(list.getCount()).isEqualTo(count);
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    public void theGripMakesRoomForArchiveControlsAtPhoneWidth() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen, 288);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        final View first = list.getChildAt(0);
        final View grip = first.findViewById(R.id.archive_grip);
        assertThat(gestures.getDragHandle(first, 0)).isSameAs(grip);
        assertThat(grip.getWidth()).isEqualTo(48);
        assertThat(first.findViewById(R.id.archive_print_title).getWidth()).isPositive();
        first.findViewById(R.id.archive_toggle).performClick();
        layout(screen, 288);
        final View open = list.getChildAt(0);
        assertThat(gestures.getDragHandle(open, 0)).isNull();
        assertThat(open.findViewById(R.id.archive_grip).getVisibility()).isEqualTo(View.GONE);
        assertThat(open.findViewById(R.id.archive_print_title).getWidth()).isPositive();
        assertThat(open.findViewById(R.id.archive_confirm).getRight()).isLessThanOrEqualTo(288);
        assertThat(gestures.getDragHandle(list.getChildAt(1), 1)).isNotNull();
        open.findViewById(R.id.archive_toggle).performClick();
        layout(screen, 288);
        assertThat(gestures.getDragHandle(list.getChildAt(0), 0).getVisibility())
                .isEqualTo(View.VISIBLE);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theInsertionLineShowsWhichEdgeWillReceiveThePrint() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        final View row = list.getChildAt(1);
        final Bitmap image =
                Bitmap.createBitmap(row.getWidth(), row.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(image);
        final View grip = row.findViewById(R.id.archive_grip);
        final int middle = grip.getLeft() + grip.getWidth() / 2;
        final int label = row.findViewById(R.id.archive_print_title).getLeft();
        final int bottom = row.getHeight() - 1;
        gestures.onDrawDropTarget(canvas, row, 2, 1);
        assertThat(image.getPixel(middle, 0)).isNotEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(label, 0)).isEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(middle, bottom)).isEqualTo(Color.TRANSPARENT);
        image.eraseColor(Color.TRANSPARENT);
        gestures.onDrawDropTarget(canvas, row, 0, 1);
        assertThat(image.getPixel(middle, 0)).isEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(middle, bottom)).isNotEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(label, bottom)).isEqualTo(Color.TRANSPARENT);
    }

    @Test
    public void theLastPrintRegainsItsGripWhenUndoRestoresThePrintBeforeIt() {
        verifyLastPrint(0);
    }

    @Test
    public void theLastPrintRegainsItsGripWhenUndoRestoresThePrintAfterIt() {
        verifyLastPrint(1);
    }

    @Test
    public void animatedArchiveKeepsAnOutgoingPrintUntilTheTransitionEnds() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final Menu menu = new RoboMenu(screen);
        assertThat(screen.onCreateOptionsMenu(menu)).isTrue();
        final MenuItem animate = menu.findItem(R.id.archive_animate);
        assertThat(animate.getTitle()).isEqualTo("Animate edits");
        assertThat(screen.onOptionsItemSelected(animate)).isTrue();
        final ListView<?> list = layout(screen);
        list.getChildAt(0).findViewById(R.id.archive_toggle).performClick();
        layout(screen);
        final View outgoing = list.getChildAt(0);
        outgoing.findViewById(R.id.archive_confirm).performClick();
        layout(screen);
        assertThat(outgoing.getParent()).isNotNull().isNotSameAs(list);
        assertThat(screen.onOptionsItemSelected(animate)).isTrue();
        assertThat(outgoing.getParent()).isNull();
    }

    private static void verifyLastPrint(final int archivePosition) {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        final int count = list.getCount();
        final long last = list.getItemIdAtPosition(archivePosition == 0 ? count - 1 : 0);
        for (int remaining = count; remaining > 1; remaining--) {
            list.getChildAt(archivePosition).findViewById(R.id.archive_toggle).performClick();
            layout(screen);
            list.getChildAt(archivePosition).findViewById(R.id.archive_confirm).performClick();
            layout(screen);
            assertThat(list.getCount()).isEqualTo(remaining - 1);
        }

        final View only = list.getChildAt(0);
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(last);
        assertThat(gestures.canDrag(0)).isFalse();
        assertThat(gestures.getDragHandle(only, 0)).isNull();
        assertThat(only.findViewById(R.id.archive_grip).getVisibility()).isEqualTo(View.GONE);
        assertThat(only.findViewById(R.id.archive_toggle).isEnabled()).isTrue();

        screen.findViewById(R.id.archive_undo).performClick();
        layout(screen);
        assertThat(list.getCount()).isEqualTo(2);
        assertThat(list.getItemIdAtPosition(archivePosition == 0 ? 1 : 0)).isEqualTo(last);
        for (int position = 0; position < 2; position++) {
            final View row = list.getChildAt(position);
            assertThat(gestures.canDrag(position)).isTrue();
            assertThat(gestures.getDragHandle(row, position).getVisibility())
                    .isEqualTo(View.VISIBLE);
        }
        final long second = list.getItemIdAtPosition(1);
        assertThat(gestures.canDrag(-1)).isFalse();
        assertThat(gestures.canDrag(list.getCount())).isFalse();
        assertThat(
                        list.getChildAt(1)
                                .performAccessibilityAction(
                                        mobi.parchment.R.id.parchment_move_earlier, null))
                .isTrue();
        layout(screen);
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(second);
    }

    @Test
    public void movingTheLeadingPrintKeepsTheVisibleSlotAndRevealsItsNewNeighbors() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final long first = list.getItemIdAtPosition(0);
        final long second = list.getItemIdAtPosition(1);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        assertThat(gestures.onMove(0, 3)).isTrue();
        layout(screen);
        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(list.getChildAt(0).getTop()).isEqualTo(list.getPaddingTop());
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(second);
        assertThat(list.getItemIdAtPosition(3)).isEqualTo(first);
        assertThat(gestures.onMove(3, 0)).isTrue();
        layout(screen);
        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(first);
    }

    private static ListView<?> layout(final ArchivePrintsActivity screen) {
        return layout(screen, 420);
    }

    private static ListView<?> layout(final ArchivePrintsActivity screen, final int pixels) {
        final ListView<?> list = screen.findViewById(R.id.parchment_view);
        final int width = View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY);
        list.measure(width, height);
        list.layout(0, 0, pixels, 360);
        return list;
    }

    private static int action(final View view, final String label) {
        for (final AccessibilityNodeInfo.AccessibilityAction action :
                view.createAccessibilityNodeInfo().getActionList()) {
            if (label.contentEquals(String.valueOf(action.getLabel()))) return action.getId();
        }
        return 0;
    }
}
