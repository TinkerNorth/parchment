// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.selection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.AdapterView;
import android.widget.TextView;
import mobi.parchment.PrintSelectionActivity;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenu;
import org.robolectric.fakes.RoboMenuItem;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w360dp-h720dp-mdpi")
public final class PrintSelectionControllersTest {

    @After
    public void clearTvOverride() {
        TvMode.setOverrideForTest(null);
    }

    @Test
    public void controllerKeysDriveMenuZoomBackwardRangeClearAndIgnoreRepeats() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_print_selection);
            final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity);
            final PrintSelectionController controller =
                    new PrintSelectionController(activity, warmer, false, null, null);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                final GridView<?> grid = activity.findViewById(R.id.parchment_view);
                final int initialCols = grid.getResolvedLaneCount();

                // Repeat MENU / START / L1 / R1 / X / Y are consumed without side effects.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_MENU, repeat(KeyEvent.KEYCODE_MENU)))
                        .isTrue();
                assertThat(ShadowDialog.getLatestDialog()).isNull();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_START,
                                        repeat(KeyEvent.KEYCODE_BUTTON_START)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_L1,
                                        repeat(KeyEvent.KEYCODE_BUTTON_L1)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_R1,
                                        repeat(KeyEvent.KEYCODE_BUTTON_R1)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_X,
                                        repeat(KeyEvent.KEYCODE_BUTTON_X)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_Y,
                                        repeat(KeyEvent.KEYCODE_BUTTON_Y)))
                        .isTrue();
                assertThat(grid.getResolvedLaneCount()).isEqualTo(initialCols);

                // Unhandled key returns false.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_SPACE, down(KeyEvent.KEYCODE_SPACE)))
                        .isFalse();

                // CHANNEL_DOWN zooms out (more columns), CHANNEL_UP zooms in (fewer columns).
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_CHANNEL_DOWN,
                                        down(KeyEvent.KEYCODE_CHANNEL_DOWN)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(controller.pinchZoomController().getCurrentColumnCount())
                        .isEqualTo(initialCols + 1);

                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_CHANNEL_UP,
                                        down(KeyEvent.KEYCODE_CHANNEL_UP)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(controller.pinchZoomController().getCurrentColumnCount())
                        .isEqualTo(initialCols);

                // BUTTON_X with no prior checks and no focused child falls back to first visible.
                grid.scrollToPositionWithOffset(0, 0);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_X, down(KeyEvent.KEYCODE_BUTTON_X)))
                        .isTrue();
                assertThat(grid.getCheckedItemIds()).containsExactly(0L);

                // Check item 3 then focus item 1 and press BUTTON_X to select backwards [3, 2, 1].
                grid.clearChoices();
                grid.setItemChecked(3, true);
                grid.getChildAt(1).setFocusableInTouchMode(true);
                assertThat(grid.getChildAt(1).requestFocus()).isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_X, down(KeyEvent.KEYCODE_BUTTON_X)))
                        .isTrue();
                assertThat(grid.getCheckedItemIds()).containsExactly(3L, 2L, 1L);

                // BUTTON_Y clears choices.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_Y, down(KeyEvent.KEYCODE_BUTTON_Y)))
                        .isTrue();
                assertThat(grid.getCheckedItemIds()).isEmpty();

                // BUTTON_START opens TV options dialog; clicking TV options button reopens cleanly.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_START,
                                        down(KeyEvent.KEYCODE_BUTTON_START)))
                        .isTrue();
                final AlertDialog first = ShadowAlertDialog.getLatestAlertDialog();
                assertThat(first).isNotNull();
                assertThat(first.isShowing()).isTrue();

                activity.findViewById(R.id.print_selection_tv_options).performClick();
                assertThat(first.isShowing()).isFalse();
                final AlertDialog second = ShadowAlertDialog.getLatestAlertDialog();
                assertThat(second).isNotSameAs(first);
                assertThat(second.isShowing()).isTrue();
                second.dismiss();

                // Negative anchor clears status content description; positive sets range label.
                final TextView status = activity.findViewById(R.id.print_selection_status);
                controller.onRangeSelectionChanged(-1, -1, 0);
                assertThat(status.getContentDescription()).isNull();
                controller.onRangeSelectionChanged(2, 0, 3);
                assertThat(status.getContentDescription().toString()).contains("1", "3");

                // Double close is safe.
                controller.close();
                controller.close();
                assertThat(controller.adpfSink()).isNull();
            } finally {
                controller.close();
                warmer.close();
            }
        }
    }

    @Test
    public void tvOptionsDialogExercisesAllFourOptionsAndAllSubtitleCombinations() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_print_selection);
            final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity);
            final PrintSelectionController controller =
                    new PrintSelectionController(activity, warmer, false, null, null);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                final ActionBar bar = activity.getActionBar();
                assertThat(bar).isNotNull();
                assertThat(bar.getSubtitle()).isNull();

                // Option 2: enable Lasso -> lasso-only subtitle.
                controller.showTvOptionsDialog();
                shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2);
                assertThat(controller.isLassoEnabled()).isTrue();
                assertThat(bar.getSubtitle().toString()).contains("Lasso");

                // Option 3: enable Hinge while Lasso active -> lasso + hinge subtitle.
                controller.showTvOptionsDialog();
                shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(3);
                assertThat(controller.isHingeEnabled()).isTrue();
                assertThat(bar.getSubtitle().toString()).contains("Lasso", "hinge");

                // Option 1: zoom out while Hinge active -> re-applies hinge and updates subtitle.
                controller.showTvOptionsDialog();
                shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(controller.pinchZoomController().getCurrentColumnCount()).isEqualTo(3);

                // Option 0: zoom in.
                controller.showTvOptionsDialog();
                shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(controller.pinchZoomController().getCurrentColumnCount()).isEqualTo(2);

                // Option 2 again: disable Lasso while Hinge remains -> hinge-only subtitle.
                controller.showTvOptionsDialog();
                shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2);
                assertThat(controller.isLassoEnabled()).isFalse();
                assertThat(controller.isHingeEnabled()).isTrue();
                assertThat(bar.getSubtitle().toString()).contains("hinge").doesNotContain("Lasso");

                // Option 3 again: disable Hinge while zoom columns set -> columns-only subtitle.
                controller.showTvOptionsDialog();
                shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(3);
                assertThat(controller.isHingeEnabled()).isFalse();
                assertThat(bar.getSubtitle()).isNotNull();
                assertThat(bar.getSubtitle().toString()).doesNotContain("hinge", "Lasso");

                // Sync menu checks handles populated menu and empty menu cleanly.
                final Menu fullMenu = new RoboMenu(activity);
                activity.getMenuInflater().inflate(R.menu.print_selection, fullMenu);
                controller.syncMenuChecks(fullMenu);
                assertThat(fullMenu.findItem(R.id.print_selection_lasso).isChecked()).isFalse();
                assertThat(fullMenu.findItem(R.id.print_selection_hinge).isChecked()).isFalse();
                controller.syncMenuChecks(new RoboMenu(activity));

                // Unknown menu item returns false.
                assertThat(controller.onOptionsItemSelected(new RoboMenuItem(999_999))).isFalse();
            } finally {
                controller.close();
                warmer.close();
            }
        }
    }

    @Test
    public void layoutModesHandlesInvalidFocalPositionLayoutResizeAndIdempotentClose() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_print_selection);
            final GridView<mobi.parchment.ui.widget.CoastAdapter> grid =
                    activity.findViewById(R.id.parchment_view);
            final PrintSelectionLayoutModes modes =
                    new PrintSelectionLayoutModes(
                            activity, grid, new NoOpRangeSelectListener(), null);
            try {
                // applyHingeBounds when disabled is a no-op.
                modes.applyHingeBounds();
                assertThat(modes.isHingeEnabled()).isFalse();

                // Column tier callback with INVALID_POSITION and INVALID_ROW_ID formats 0 safely.
                modes.onColumnTierChanged(
                        3, 2, AdapterView.INVALID_ROW_ID, AdapterView.INVALID_POSITION);
                assertThat(grid.getContentDescription().toString()).contains("#0", "id 0");

                // Enabling hinge and resizing grid triggers hinge layout listener.
                assertThat(modes.applyOption(R.id.print_selection_hinge)).isTrue();
                grid.layout(0, 0, 320, 600);
                // Same size layout does not crash; resized layout re-applies bounds.
                grid.layout(0, 0, 320, 600);
                grid.layout(0, 0, 400, 600);
                assertThat(modes.isHingeEnabled()).isTrue();

                // Saving state preserves zoom columns, lasso, and hinge flags.
                final Bundle saved = new Bundle();
                modes.saveState(saved);
                assertThat(saved.getInt("zoomColumns")).isEqualTo(3);
                assertThat(saved.getBoolean("hingeEnabled")).isTrue();
                assertThat(saved.getBoolean("lassoEnabled")).isFalse();

                // Double close is idempotent.
                modes.close();
                modes.close();
                assertThat(modes.pinchZoomController()).isNull();
                assertThat(modes.dragRangeSelectController()).isNull();
            } finally {
                modes.close();
            }
        }
    }

    @Test
    public void printSelectionActivityOptionsMenuAndUncreatedDestroyWorkCleanly() {
        try (final ActivityController<PrintSelectionActivity> controller =
                Robolectric.buildActivity(PrintSelectionActivity.class).setup()) {
            final PrintSelectionActivity activity = controller.get();
            final Menu menu = new RoboMenu(activity);
            assertThat(activity.onCreateOptionsMenu(menu)).isTrue();
            assertThat(activity.onPrepareOptionsMenu(menu)).isTrue();

            final MenuItem lasso = menu.findItem(R.id.print_selection_lasso);
            assertThat(activity.onOptionsItemSelected(lasso)).isTrue();
            assertThat(lasso.isChecked()).isTrue();

            assertThat(activity.onOptionsItemSelected(new RoboMenuItem(android.R.id.copy)))
                    .isFalse();
            assertThat(activity.onOptionsItemSelected(new RoboMenuItem(android.R.id.home)))
                    .isTrue();
            assertThat(activity.isFinishing()).isTrue();
        }
        // Destroying an uncreated activity is a safe no-op.
        Robolectric.buildActivity(PrintSelectionActivity.class).destroy();
    }

    private static KeyEvent down(final int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    private static KeyEvent repeat(final int keyCode) {
        return new KeyEvent(0L, 10L, KeyEvent.ACTION_DOWN, keyCode, 1);
    }

    private static final class NoOpRangeSelectListener
            implements mobi.parchment.widget.adapterview.DragRangeSelectController
                    .OnRangeSelectListener {
        @Override
        public void onRangeSelectionChanged(
                final int anchorPosition, final int currentPosition, final int selectedCount) {}
    }
}
