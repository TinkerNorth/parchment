// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.sample;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.concurrent.TimeoutException;
import mobi.parchment.ArchivePrintsActivity;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ArchiveActionsInstrumentedTest {
    private static final int FIRST = 0;
    private static final int SECOND = 1;
    private static final int THIRD = 2;

    @Test
    public void afterSwipeAndAccessibleReorderEnterArchivesTheMovedPrintAndUndoRestoresItsSlot()
            throws TimeoutException {
        final Reader reader = new Reader();
        try (ActivityScenario<ArchivePrintsActivity> screen =
                ActivityScenario.launch(ArchivePrintsActivity.class)) {
            reader.visible(reader.mShow);
            final Swipe swipe = new Swipe();
            screen.onActivity(swipe);
            final long[] original = order(screen, View.GONE);
            swipe.reveal(reader.mDevice);
            reader.rowAction(reader.mConfirm, reader.mHide);
            reader.rowAction(reader.mShow, reader.mShow);
            assertArrayEquals(original, order(screen, View.GONE));

            reader.rowAction(reader.mConfirm, reader.mLater);
            final long[] moved = swapLeadingPrints(original);
            assertArrayEquals(moved, order(screen, View.GONE));
            reader.pressEnterOnArchive();
            reader.visible(reader.mStatus);
            final long[] archived = Arrays.copyOfRange(original, SECOND, original.length);
            assertArrayEquals(archived, order(screen, View.VISIBLE));

            reader.click(reader.mUndo);
            reader.visible(reader.mShow);
            assertArrayEquals(moved, order(screen, View.GONE));
        }
    }

    @Test
    public void undoAfterRecreationFollowsTheMovedSuccessorAndRemainsConsumed()
            throws TimeoutException {
        final Reader reader = new Reader();
        try (ActivityScenario<ArchivePrintsActivity> screen =
                ActivityScenario.launch(ArchivePrintsActivity.class)) {
            final long[] original = order(screen, View.GONE);
            reader.rowAction(reader.mShow, reader.mShow);
            reader.click(reader.mConfirm);
            reader.visible(reader.mStatus);
            final long[] archived = Arrays.copyOfRange(original, SECOND, original.length);
            assertArrayEquals(archived, order(screen, View.VISIBLE));

            screen.recreate();
            reader.visible(reader.mStatus);
            assertArrayEquals(archived, order(screen, View.VISIBLE));
            reader.rowAction(reader.mShowSuccessor, reader.mLater);
            final long[] reordered = swapLeadingPrints(archived);
            assertArrayEquals(reordered, order(screen, View.VISIBLE));
            reader.click(reader.mUndo);
            reader.visible(reader.mShow);
            final long[] restored = original.clone();
            restored[FIRST] = original[THIRD];
            restored[SECOND] = original[FIRST];
            restored[THIRD] = original[SECOND];
            assertArrayEquals(restored, order(screen, View.GONE));

            screen.recreate();
            reader.visible(reader.mShow);
            assertArrayEquals(restored, order(screen, View.GONE));
        }
    }

    private static long[] swapLeadingPrints(final long[] ids) {
        final long[] moved = ids.clone();
        moved[FIRST] = ids[SECOND];
        moved[SECOND] = ids[FIRST];
        return moved;
    }

    private static long[] order(
            final ActivityScenario<ArchivePrintsActivity> screen, final int resultVisibility) {
        final ReadOrder read = new ReadOrder(resultVisibility);
        screen.onActivity(read);
        return read.mIds;
    }

    private static final class ReadOrder implements ActivityAction<ArchivePrintsActivity> {
        private final int mResultVisibility;
        private long[] mIds;

        private ReadOrder(final int resultVisibility) {
            mResultVisibility = resultVisibility;
        }

        @Override
        public void perform(final ArchivePrintsActivity activity) {
            final View result = activity.findViewById(R.id.archive_result);
            assertEquals(mResultVisibility, result.getVisibility());
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            assertTrue(list.getAdapter().hasStableIds());
            final int count = list.getCount();
            assertTrue(count > THIRD);
            mIds = new long[count];
            for (int position = 0; position < count; position++) {
                mIds[position] = list.getItemIdAtPosition(position);
            }
        }
    }

    private static final class Swipe implements ActivityAction<ArchivePrintsActivity> {
        private static final float EDGE_FRACTION = 0.15f;
        private float mStart;
        private float mEnd;
        private float mY;

        @Override
        public void perform(final ArchivePrintsActivity activity) {
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final View row = list.getChildAt(FIRST);
            assertNotNull(row);
            assertEquals(FIRST, list.getPositionForView(row));
            final Rect bounds = new Rect();
            assertTrue(row.getGlobalVisibleRect(bounds));
            final int[] location = new int[2];
            row.getLocationOnScreen(location);
            final float inset = row.getWidth() * EDGE_FRACTION;
            final float left = location[0] + inset;
            final float right = location[0] + row.getWidth() - inset;
            final boolean rtl = list.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            mStart = rtl ? left : right;
            mEnd = rtl ? right : left;
            mY = location[1] + row.getHeight() / 2f;
        }

        private void reveal(final Instrumentation device) {
            final long down = SystemClock.uptimeMillis();
            final float middle = (mStart + mEnd) / 2f;
            send(device, down, MotionEvent.ACTION_DOWN, mStart);
            send(device, down, MotionEvent.ACTION_MOVE, middle);
            send(device, down, MotionEvent.ACTION_MOVE, mEnd);
            send(device, down, MotionEvent.ACTION_UP, mEnd);
            device.waitForIdleSync();
        }

        private void send(
                final Instrumentation device, final long down, final int action, final float x) {
            final long now = SystemClock.uptimeMillis();
            final MotionEvent event = MotionEvent.obtain(down, now, action, x, mY, 0);
            try {
                event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                device.sendPointerSync(event);
            } finally {
                event.recycle();
            }
        }
    }

    private static final class Reader {
        private static final long TIMEOUT_MS = 5000;
        private static final long QUIET_MS = 80;
        private final Instrumentation mDevice = InstrumentationRegistry.getInstrumentation();
        private final UiAutomation mService = mDevice.getUiAutomation();
        private final String mShow;
        private final String mShowSuccessor;
        private final String mHide;
        private final String mConfirm;
        private final String mStatus;
        private final String mLater;
        private final String mUndo;

        private Reader() {
            final Context app = ApplicationProvider.getApplicationContext();
            final String[] prints = app.getResources().getStringArray(R.array.atlas_details);
            mShow = app.getString(R.string.archive_show_named, prints[FIRST]);
            mShowSuccessor = app.getString(R.string.archive_show_named, prints[SECOND]);
            mHide = app.getString(R.string.archive_hide_named, prints[FIRST]);
            mConfirm = app.getString(R.string.archive_confirm_named, prints[FIRST]);
            mStatus = app.getString(R.string.archive_status, prints[FIRST]);
            mLater = app.getString(mobi.parchment.R.string.parchment_move_later);
            mUndo = app.getString(R.string.archive_undo);
        }

        private void rowAction(final String control, final String label) throws TimeoutException {
            final AccessibilityNodeInfo button = visible(control);
            final AccessibilityNodeInfo row = button.getParent();
            assertNotNull("No parent for " + control, row);
            assertTrue(row.refresh());
            for (final AccessibilityAction action : row.getActionList()) {
                if (!TextUtils.equals(label, action.getLabel())) continue;
                final int id = action.getId();
                assertTrue(label, row.performAction(id));
                mDevice.waitForIdleSync();
                return;
            }
            throw new AssertionError("Missing row action " + label + " for " + control);
        }

        private void pressEnterOnArchive() throws TimeoutException {
            final AccessibilityNodeInfo archive = visible(mConfirm);
            assertTrue(archive.isFocusable());
            assertTrue(
                    archive.isFocused()
                            || archive.performAction(AccessibilityNodeInfo.ACTION_FOCUS));
            mDevice.waitForIdleSync();
            final AccessibilityNodeInfo focus =
                    mService.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            assertNotNull("No keyboard focus on Archive", focus);
            assertTrue(focus.refresh() && focus.isVisibleToUser());
            assertTrue(TextUtils.equals(mConfirm, focus.getContentDescription()));
            mDevice.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);
            mDevice.waitForIdleSync();
        }

        private void click(final String label) throws TimeoutException {
            final AccessibilityNodeInfo node = visible(label);
            assertTrue(label, node.isClickable());
            assertTrue(label, node.performAction(AccessibilityNodeInfo.ACTION_CLICK));
            mDevice.waitForIdleSync();
        }

        private AccessibilityNodeInfo visible(final String label) throws TimeoutException {
            final long deadline = SystemClock.uptimeMillis() + TIMEOUT_MS;
            do {
                mService.waitForIdle(QUIET_MS, TIMEOUT_MS);
                final AccessibilityNodeInfo root = mService.getRootInActiveWindow();
                if (root == null || !root.refresh()) continue;
                for (final AccessibilityNodeInfo node :
                        root.findAccessibilityNodeInfosByText(label)) {
                    if (!node.refresh() || !node.isVisibleToUser()) continue;
                    if (TextUtils.equals(label, node.getContentDescription())) return node;
                    if (TextUtils.equals(label, node.getText())) return node;
                }
            } while (SystemClock.uptimeMillis() < deadline);
            throw new AssertionError("Missing accessible print or control " + label);
        }
    }
}
