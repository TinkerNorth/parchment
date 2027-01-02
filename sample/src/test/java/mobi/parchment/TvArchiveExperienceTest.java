// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static mobi.parchment.TvExperienceTestFixture.dispatchKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
public final class TvArchiveExperienceTest {
    private final TvExperienceTestFixture mFixture = new TvExperienceTestFixture();

    @Before
    public void resetTvState() {
        mFixture.setUp();
    }

    @After
    public void tearDownTvState() {
        mFixture.tearDown();
    }

    @Test
    public void archivingTheMovingPrintExitsMoveModeAndUndoKeepsItClosed() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final long first = list.getItemIdAtPosition(0);
            final View toggle = list.getChildAt(0).findViewById(R.id.archive_toggle);
            assertThat(toggle.requestFocusFromTouch()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(activity.isReorderingForTest()).isTrue();
            assertThat(toggle.performClick()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            final View confirm = list.getChildAt(0).findViewById(R.id.archive_confirm);
            assertThat(confirm.isShown()).isTrue();
            assertThat(confirm.performClick()).isTrue();
            assertThat(list.getItemIdAtPosition(0)).isNotEqualTo(first);
            assertThat(activity.isReorderingForTest()).isFalse();
            final TextView move = activity.findViewById(R.id.archive_move_mode);
            assertThat(move.getText().toString())
                    .isEqualTo(activity.getString(R.string.archive_move_mode));
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(first);
            assertThat(activity.isReorderingForTest()).isFalse();
        }
    }

    @Test
    public void movingAPrintPastTheVisibleRowsKeepsTheMovedPrintInFocus() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final int target = list.getChildCount();
            assertThat(target).isBetween(1, list.getCount() - 1);
            final long moved = list.getItemIdAtPosition(0);
            final View toggle = list.getChildAt(0).findViewById(R.id.archive_toggle);
            assertThat(toggle.requestFocusFromTouch()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(activity.isReorderingForTest()).isTrue();
            for (int index = 0; index < target; index++) {
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertThat(list.getItemIdAtPosition(target)).isEqualTo(moved);
            assertThat(list.getLastVisiblePosition()).isGreaterThanOrEqualTo(target);
            assertThat(list.getPositionForView(list.findFocus())).isEqualTo(target);
            assertThat(list.findFocus().getTag()).isEqualTo((int) moved);
            for (int index = target; index > 0; index--) {
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(moved);
            assertThat(list.getPositionForView(list.findFocus())).isZero();
            assertThat(list.findFocus().getTag()).isEqualTo((int) moved);
        }
    }

    @Test
    public void confirmingBeforeLayoutStillFocusesTheMovedPrint() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getPositionForView(list.findFocus())).isEqualTo(1);
            assertThat(list.findFocus().getTag()).isEqualTo((int) list.getItemIdAtPosition(1));

            // A subsequent choice supersedes the move once its focus has landed.
            final View other = list.getChildAt(1).findViewById(R.id.archive_toggle);
            final long selected = (Integer) other.getTag();
            assertThat(selected).isNotEqualTo(list.getItemIdAtPosition(1));
            assertThat(other.requestFocus()).isTrue();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            for (int index = 0; index < list.getCount(); index++) {
                assertThat(list.getItemIdAtPosition(index)).isNotEqualTo(selected);
            }
        }
    }

    @Test
    public void archiveBeforeTheNextFrameUsesTheConfirmedPrintInsteadOfItsNeighbor() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            final long moved = list.getItemIdAtPosition(1);
            final long neighbor = list.getItemIdAtPosition(0);
            final long following = list.getItemIdAtPosition(2);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(neighbor);
            assertThat(list.getItemIdAtPosition(1)).isEqualTo(following);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getItemIdAtPosition(1)).isEqualTo(moved);
        }
    }

    @Test
    public void archivePrintsSupportsDpadReorderArchiveAndUndoWithoutTouch() {
        final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final long firstId = list.getItemIdAtPosition(0);
            final long secondId = list.getItemIdAtPosition(1);
            assertThat(activity.<View>findViewById(R.id.archive_move_mode).getVisibility())
                    .isEqualTo(View.VISIBLE);

            // Enter reorder mode via BUTTON_Y, move item 0 down to 1, exit via DPAD_CENTER.
            list.getChildAt(0).requestFocus();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(activity.isReorderingForTest()).isTrue();

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(secondId);
            assertThat(list.getItemIdAtPosition(1)).isEqualTo(firstId);

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(activity.isReorderingForTest()).isFalse();

            // BUTTON_X archives focused row; BUTTON_L1 undoes.
            final int beforeArchive = list.getCount();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(beforeArchive - 1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getCount()).isEqualTo(beforeArchive);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void theNewlyFocusedPrintSupersedesTheConfirmedMoveBeforePreDraw() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            focusThirdPrintBeforeDraw(list);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getItemIdAtPosition(1)).isZero();
            assertThat(list.getItemIdAtPosition(2)).isEqualTo(3L);
        }
    }

    @Test
    public void pendingFocusDoesNotStealTheNewlyFocusedPrintAtPreDraw() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            focusThirdPrintBeforeDraw(list);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.findFocus()).isNotNull();
            assertThat(list.findFocus().getTag()).isEqualTo(2);
        }
    }

    @Test
    public void choosingSoundBeforePreDrawCancelsTheArchiveShortcutTarget() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = moveAndConfirmBeforeLayout(activity);
            final int count = list.getCount();
            final View sound = activity.findViewById(R.id.tv_sound_toggle);
            assertThat(sound.requestFocusFromTouch()).isTrue();
            assertThat(sound.isFocused()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(count);
            assertThat(list.getItemIdAtPosition(1)).isZero();
            assertThat(activity.findViewById(R.id.archive_result).getVisibility())
                    .isEqualTo(View.GONE);
        }
    }

    @Test
    public void pendingMoveCannotTakeFocusBackFromTheSoundControl() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            moveAndConfirmBeforeLayout(activity);
            final View sound = activity.findViewById(R.id.tv_sound_toggle);
            assertThat(sound.requestFocusFromTouch()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.getWindow().getDecorView().findFocus()).isSameAs(sound);
        }
    }

    @Test
    public void returningToMoveBeforeDrawDoesNotReviveTheArchiveShortcut() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = moveAndConfirmBeforeLayout(activity);
            final int count = list.getCount();
            chooseSoundThenMove(activity);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(count);
            assertThat(list.getItemIdAtPosition(1)).isZero();
        }
    }

    @Test
    public void returningToMoveBeforeDrawKeepsFocusOnMove() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            moveAndConfirmBeforeLayout(activity);
            chooseSoundThenMove(activity);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.findViewById(R.id.archive_move_mode).isFocused()).isTrue();
        }
    }

    @Test
    public void reattachingPrintsBeforeDrawDropsThePendingArchiveTarget() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = moveAndConfirmBeforeLayout(activity);
            final int count = list.getCount();
            final ViewGroup parent = (ViewGroup) list.getParent();
            final int index = parent.indexOfChild(list);
            parent.removeView(list);
            parent.addView(list, index);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(count);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.findViewById(R.id.archive_move_mode).isFocused()).isTrue();
        }
    }

    @Test
    public void secondArchiveBeforeLayoutLeavesTheNeighborAndUndoTargetAlone() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            final int original = list.getCount();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getCount()).isEqualTo(original - 1);
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(1L);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getItemIdAtPosition(1)).isZero();
        }
    }

    @Test
    public void archiveShortcutLeavesPrintsAloneWhenTheHeaderHasFocus() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = controller.get().findViewById(R.id.parchment_view);
            final int original = list.getCount();
            final View header = controller.get().findViewById(R.id.archive_move_mode);
            assertThat(header.requestFocusFromTouch()).isTrue();
            assertThat(header.isFocused()).isTrue();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(original);
            assertThat(list.getItemIdAtPosition(0)).isZero();
        }
    }

    @Test
    public void confirmingWithoutMovingStillArchivesTheFocusedPrint() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = controller.get().findViewById(R.id.parchment_view);
            final View toggle = list.getChildAt(2).findViewById(R.id.archive_toggle);
            assertThat(toggle.requestFocusFromTouch()).isTrue();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_Y);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_DPAD_CENTER);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getItemIdAtPosition(0)).isZero();
            assertThat(list.getItemIdAtPosition(2)).isEqualTo(3L);
        }
    }

    private static ListView<?> moveAndConfirmBeforeLayout(final ArchivePrintsActivity activity) {
        shadowOf(Looper.getMainLooper()).idle();
        final ListView<?> list = activity.findViewById(R.id.parchment_view);
        final long moved = list.getItemIdAtPosition(0);
        final View toggle = list.getChildAt(0).findViewById(R.id.archive_toggle);
        assertThat(toggle.requestFocusFromTouch()).isTrue();
        dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(activity.isReorderingForTest()).isFalse();
        assertThat(list.getItemIdAtPosition(1)).isEqualTo(moved);
        return list;
    }

    private static void focusThirdPrintBeforeDraw(final ListView<?> list) {
        list.measure(
                View.MeasureSpec.makeMeasureSpec(list.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(list.getHeight(), View.MeasureSpec.EXACTLY));
        list.layout(list.getLeft(), list.getTop(), list.getRight(), list.getBottom());
        for (int index = 0; index < list.getChildCount(); index++) {
            final View toggle = list.getChildAt(index).findViewById(R.id.archive_toggle);
            if (Integer.valueOf(2).equals(toggle.getTag())) {
                assertThat(toggle.requestFocusFromTouch()).isTrue();
                assertThat(list.findFocus()).isSameAs(toggle);
                return;
            }
        }
        throw new AssertionError("Expected print 2 to be bound");
    }

    private static void chooseSoundThenMove(final ArchivePrintsActivity activity) {
        assertThat(activity.findViewById(R.id.tv_sound_toggle).requestFocusFromTouch()).isTrue();
        assertThat(activity.findViewById(R.id.archive_move_mode).requestFocusFromTouch()).isTrue();
    }
}
