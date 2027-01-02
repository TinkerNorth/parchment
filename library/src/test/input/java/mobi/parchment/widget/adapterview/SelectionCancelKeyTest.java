// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class SelectionCancelKeyTest {
    private static final int SIZE = 240;
    private static final int ROW = 60;

    @Test
    public void escapeClearsOnceAndConsumesOnlyTheRestOfThisPress() {
        cancelSelection(KeyEvent.KEYCODE_ESCAPE);
    }

    @Test
    public void buttonBClearsOnceAndConsumesOnlyTheRestOfThisPress() {
        cancelSelection(KeyEvent.KEYCODE_BUTTON_B);
    }

    private static void cancelSelection(final int key) {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class)) {
            final Activity activity = controller.setup().visible().windowFocusChanged(true).get();
            final FrameLayout root = new FrameLayout(activity);
            activity.setContentView(root);
            final ListView<FixedRowsAdapter> list = new ListView<>(activity);
            list.setAdapter(new FixedRowsAdapter(8, SIZE, ROW, true));
            ParchmentViewTestFixtures.mountAndLayout(root, list, SIZE, SIZE);
            assertThat(list.getChildAt(1).requestFocus()).isTrue();
            list.setMultiSelectEnabled(true);
            list.setItemChecked(1, true);
            assertThat(list.getCheckedItemIds()).containsExactly(2L);
            assertThat(list.dispatchKeyEvent(new KeyEvent(10, 10, KeyEvent.ACTION_DOWN, key, 0)))
                    .isTrue();
            assertThat(list.getCheckedItemIds()).isEmpty();
            assertThat(list.dispatchKeyEvent(new KeyEvent(10, 510, KeyEvent.ACTION_DOWN, key, 1)))
                    .isTrue();
            list.setItemChecked(2, true);
            assertThat(list.dispatchKeyEvent(new KeyEvent(10, 610, KeyEvent.ACTION_DOWN, key, 2)))
                    .isTrue();
            assertThat(list.dispatchKeyEvent(new KeyEvent(10, 710, KeyEvent.ACTION_UP, key, 0)))
                    .isTrue();
            assertThat(list.getCheckedItemIds()).containsExactly(3L);
            assertThat(list.getChildAt(1).isFocused()).isTrue();
            assertUnhandled(list, KeyEvent.KEYCODE_F1, 730L);
            list.setItemChecked(2, false);
            assertUnhandled(list, key, 800L);
        }
    }

    private static void assertUnhandled(final ListView<?> list, final int key, final long down) {
        assertThat(list.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, key, 0)))
                .isFalse();
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(down, down + 10L, KeyEvent.ACTION_UP, key, 0)))
                .isFalse();
    }
}
