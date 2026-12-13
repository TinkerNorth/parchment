// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
public final class PrintSelectionTest {
    private final ActivityController<PrintSelectionActivity> mScreen =
            Robolectric.buildActivity(PrintSelectionActivity.class).setup();

    @Test
    public void tappingThenHoldingAddsAnInclusiveRangeToPreviousChecks() {
        final GridView<?> grid = grid();
        assertThat(grid.isMultiSelectEnabled()).isTrue();
        assertThat(clear().isEnabled()).isFalse();
        checkCount(0);
        touch(grid, 0, false);
        touch(grid, 2, false);
        touch(grid, 4, true);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 2, 3, 4);
        checkCount(4);
        assertThat(clear().isEnabled()).isTrue();
        touch(grid, 2, false);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 3, 4);
        assertThat(grid.getChildAt(2).isActivated()).isFalse();
        checkCount(3);
        clear().performClick();
        assertThat(grid.getCheckedItemIds()).isEmpty();
        assertThat(clear().isEnabled()).isFalse();
        checkCount(0);
    }

    @Test
    public void aHoldCanStartAndExtendTheSelectionBackwardsAfterRecreation() {
        touch(grid(), 3, true);
        checkCount(1);
        mScreen.recreate();
        final GridView<?> grid = grid();
        assertThat(grid.getCheckedItemIds()).containsExactly(3);
        assertThat(grid.getChildAt(3).isActivated()).isTrue();
        checkCount(1);
        touch(grid, 0, true);
        assertThat(grid.getCheckedItemIds()).containsExactly(3, 2, 1, 0);
        checkCount(4);
    }

    @Test
    public void keyboardRangesExtendShrinkAndClearInTheGrid() {
        final GridView<?> grid = grid();
        grid.getChildAt(0).requestFocus();
        key(grid, KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0);
        key(grid, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_SHIFT_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 1);
        key(grid, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 1, 2, 3);
        key(grid, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 1);
        checkCount(2);
        key(grid, KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON);
        checkCount(grid.getCount());
        key(grid, KeyEvent.KEYCODE_ESCAPE, 0);
        checkCount(0);
    }

    @Test
    public void aRangeCanBeginOffscreenAndRecycledTilesReflectOnlyTheirOwnChecks() {
        final GridView<?> grid = grid();
        touch(grid, 1, false);
        final int distance = grid.scrollByPixels(grid.getHeight());
        assertThat(distance).isPositive();
        assertThat(grid.getFirstVisiblePosition()).isGreaterThan(1);
        for (int child = 0; child < grid.getChildCount(); child++) {
            assertThat(grid.getChildAt(child).isActivated()).isFalse();
        }
        final int end = grid.getPositionForView(grid.getChildAt(2));
        touch(grid, 2, true);
        checkCount(end);
        grid.scrollByPixels(-distance);
        assertThat(grid.getChildAt(0).isActivated()).isFalse();
        assertThat(grid.getChildAt(1).isActivated()).isTrue();
        assertThat(grid.getChildAt(2).isActivated()).isTrue();
    }

    @Test
    public void controlArrowsSkipPrintsAndControlShiftAddsARange() {
        final GridView<?> grid = grid();
        grid.getChildAt(0).requestFocus();
        key(grid, KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON);
        key(grid, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0);
        final int addRange = KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON;
        key(grid, KeyEvent.KEYCODE_DPAD_RIGHT, addRange);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 2, 3);
        checkCount(3);
    }

    @Test
    public void accessibleChoicesAndTheVisibleSelectionStayInSync() {
        final GridView<?> grid = grid();
        final View tile = grid.getChildAt(1);
        final AccessibilityNodeInfo info = tile.createAccessibilityNodeInfo();
        assertThat(info.getContentDescription().toString()).contains("Fog Arch");
        assertThat(info.isCheckable()).isTrue();
        assertThat(tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SELECT, null))
                .isTrue();
        assertThat(tile.isActivated()).isTrue();
        checkCount(1);
        assertThat(
                        tile.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_CLEAR_SELECTION, null))
                .isTrue();
        assertThat(tile.isActivated()).isFalse();
        checkCount(0);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theCircleFillsGoldAndShowsACheckOnlyWhenSelected() {
        final GridView<?> grid = grid();
        final View mark = grid.getChildAt(1).findViewById(R.id.print_selection_mark);
        final Bitmap image =
                Bitmap.createBitmap(mark.getWidth(), mark.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(image);
        mark.draw(canvas);
        final int empty = image.getPixel(13, 6);
        touch(grid, 1, false);
        mark.draw(canvas);
        assertThat(image.getPixel(13, 6)).isEqualTo(mScreen.get().getColor(R.color.suite_gold));
        assertThat(image.getPixel(11, 16))
                .isEqualTo(mScreen.get().getColor(R.color.suite_on_accent));
        image.eraseColor(0);
        clear().performClick();
        mark.draw(canvas);
        assertThat(image.getPixel(13, 6)).isEqualTo(empty);
    }

    @Test
    @Config(qualifiers = "w320dp-h540dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theCountAndActionsLeaveRoomForTheGridAtLargeTextSizes() {
        RuntimeEnvironment.setFontScale(2f);
        mScreen.recreate();
        final GridView<?> grid = grid();
        final TextView status = mScreen.get().findViewById(R.id.print_selection_status);
        assertThat(status.getResources().getConfiguration().fontScale).isEqualTo(2f);
        assertThat(status.getLayout().getLineEnd(0)).isGreaterThanOrEqualTo("Selected".length());
        assertThat(status.getLineCount()).isLessThanOrEqualTo(2);
        assertThat(grid.getHeight()).isGreaterThan(180);
        assertThat(grid.getChildAt(1).getLeft()).isGreaterThan(grid.getChildAt(0).getLeft());
    }

    @Test
    public void theKeyboardGuideCanBeConsultedWithoutLosingChecks() {
        touch(grid(), 0, false);
        mScreen.get().findViewById(R.id.print_selection_help).performClick();
        final Dialog dialog = ShadowDialog.getLatestDialog();
        assertThat(dialog.isShowing()).isTrue();
        final TextView instructions = dialog.findViewById(android.R.id.message);
        assertThat(instructions.getText().toString()).contains("Ctrl", "Shift", "Escape");
        mScreen.recreate();
        assertThat(dialog.isShowing()).isFalse();
        final Dialog restored = ShadowDialog.getLatestDialog();
        assertThat(restored.isShowing()).isTrue();
        restored.dismiss();
        checkCount(1);
    }

    private GridView<?> grid() {
        shadowOf(Looper.getMainLooper()).idle();
        return mScreen.get().findViewById(R.id.parchment_view);
    }

    private View clear() {
        return mScreen.get().findViewById(R.id.print_selection_clear);
    }

    private void checkCount(final int checked) {
        final TextView status = mScreen.get().findViewById(R.id.print_selection_status);
        assertThat(status.getText().toString())
                .isEqualTo("Selected " + checked + " of " + CoastAdapter.itemCount());
    }

    private static void key(final View view, final int code, final int modifiers) {
        final KeyEvent down = new KeyEvent(1, 2, KeyEvent.ACTION_DOWN, code, 0, modifiers);
        assertThat(view.dispatchKeyEvent(down)).isTrue();
        assertThat(view.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))).isTrue();
    }

    private static void touch(final GridView<?> grid, final int child, final boolean hold) {
        final View tile = grid.getChildAt(child);
        final float x = tile.getLeft() + tile.getWidth() / 2f;
        final float y = Math.min(grid.getHeight() - 1, tile.getTop() + tile.getHeight() / 2f);
        final long start = SystemClock.uptimeMillis();
        final MotionEvent down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0);
        grid.dispatchTouchEvent(down);
        down.recycle();
        if (hold) {
            shadowOf(Looper.getMainLooper())
                    .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 1));
        }
        final MotionEvent up =
                MotionEvent.obtain(
                        start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0);
        grid.dispatchTouchEvent(up);
        up.recycle();
    }
}
