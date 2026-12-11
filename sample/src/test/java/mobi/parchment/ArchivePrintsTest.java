// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class ArchivePrintsTest {
    @Test
    public void namedSwipeRevealsTheMatchingPrintAndStillAllowsReorderAndUndo() {
        final MenuActivity menu = Robolectric.buildActivity(MenuActivity.class).setup().get();
        menu.findViewById(R.id.open_archive_prints).performClick();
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

    private static ListView<?> layout(final ArchivePrintsActivity screen) {
        final ListView<?> list = screen.findViewById(R.id.parchment_view);
        final int width = View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY);
        list.measure(width, height);
        list.layout(0, 0, 420, 360);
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
