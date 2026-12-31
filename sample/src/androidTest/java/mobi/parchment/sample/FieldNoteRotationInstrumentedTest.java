// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.sample;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import androidx.core.view.OneShotPreDrawListener;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.DemoActivity;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.Preset;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class FieldNoteRotationInstrumentedTest {
    private static final long TIMEOUT_MS = 10000;
    private static final String DRAFT = "Brisk north wind";
    private static final int ANCHOR = 11;
    private static final int EDGE = 3;
    private static final int FIRST = 0;

    @Test
    public void rotatingWithTheDraftOffscreenRestoresTheSameNoteAndBackwardSelection()
            throws InterruptedException {
        final Context app = ApplicationProvider.getApplicationContext();
        final SampleDestination notes = SampleDestination.demo(Preset.editableFieldNotes);
        final Intent intent = SampleNavigator.intent(app, notes);
        try (ActivityScenario<DemoActivity> screen = ActivityScenario.launch(intent)) {
            final ShortViewport viewport = new ShortViewport();
            screen.onActivity(viewport);
            assertTrue(
                    "Note rows laid out", viewport.mReady.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
            final EnterDraft draft = new EnterDraft();
            screen.onActivity(draft);
            scrollTo(screen, draft.mLast);
            rotateAwayFromDraft(screen);
            scrollTo(screen, FIRST);
            screen.onActivity(new ReadDraft(draft.mId));
        }
    }

    private static final class ShortViewport implements ActivityAction<DemoActivity>, Runnable {
        // All ten notes can fit on tall phones. Only constrain the original activity.
        private static final int ROWS = 4;
        private final CountDownLatch mReady = new CountDownLatch(1);

        @Override
        public void perform(final DemoActivity activity) {
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final View first = list.getChildAt(FIRST);
            assertNotNull(first);
            final int height = ROWS * first.getHeight();
            assertTrue(height > 0);
            final ViewGroup.LayoutParams params = list.getLayoutParams();
            params.height = Math.min(list.getHeight(), height);
            OneShotPreDrawListener.add(list, this);
            list.setLayoutParams(params);
        }

        @Override
        public void run() {
            mReady.countDown();
        }
    }

    private static final class EnterDraft implements ActivityAction<DemoActivity> {
        private long mId;
        private int mLast;

        @Override
        public void perform(final DemoActivity activity) {
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final EditText editor = firstEditor(list);
            assertTrue(list.getAdapter().hasStableIds());
            mId = list.getItemIdAtPosition(FIRST);
            mLast = list.getCount() - 1;
            assertTrue(editor.requestFocusFromTouch());
            final InputConnection input = editor.onCreateInputConnection(new EditorInfo());
            assertNotNull(input);
            assertTrue(input.commitText(DRAFT, 1));
            assertTrue(input.setSelection(ANCHOR, EDGE));
            assertDraft(editor);
        }
    }

    private static void scrollTo(final ActivityScenario<DemoActivity> screen, final int position)
            throws InterruptedException {
        final Seek seek = new Seek(position);
        screen.onActivity(seek);
        final boolean reported = seek.mFinished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        assertTrue("No scroll result for note " + position, reported);
        assertEquals(ScrollCompletion.Outcome.COMPLETED, seek.mOutcome);
    }

    private static final class Seek implements ActivityAction<DemoActivity>, ScrollCompletion {
        private final int mPosition;
        private final CountDownLatch mFinished = new CountDownLatch(1);
        private Outcome mOutcome;

        private Seek(final int position) {
            mPosition = position;
        }

        @Override
        public void perform(final DemoActivity activity) {
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            assertTrue(list.smoothScrollToPosition(mPosition, this));
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mOutcome = outcome;
            mFinished.countDown();
        }
    }

    private static void rotateAwayFromDraft(final ActivityScenario<DemoActivity> screen) {
        final Instrumentation device = InstrumentationRegistry.getInstrumentation();
        final String name = DemoActivity.class.getName();
        final Instrumentation.ActivityMonitor monitor = device.addMonitor(name, null, false);
        try {
            final Rotate rotate = new Rotate();
            screen.onActivity(rotate);
            final Activity replacement = monitor.waitForActivityWithTimeout(TIMEOUT_MS);
            assertNotNull("Rotation must recreate the demo", replacement);
            assertNotSame(rotate.mOriginal, replacement);
            device.waitForIdleSync();
            screen.onActivity(new CheckRestoration(rotate.mExpectedOrientation));
        } finally {
            device.removeMonitor(monitor);
        }
    }

    private static final class Rotate implements ActivityAction<DemoActivity> {
        private DemoActivity mOriginal;
        private int mExpectedOrientation;

        @Override
        public void perform(final DemoActivity activity) {
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            assertEquals(list.getCount() - 1, list.getLastVisiblePosition());
            assertTrue(
                    "The draft must be offscreen before rotation",
                    list.getFirstVisiblePosition() > FIRST);
            assertOtherNotesVisible(list);
            mOriginal = activity;
            final Configuration config = activity.getResources().getConfiguration();
            final boolean portrait = config.orientation == Configuration.ORIENTATION_PORTRAIT;
            mExpectedOrientation =
                    portrait
                            ? Configuration.ORIENTATION_LANDSCAPE
                            : Configuration.ORIENTATION_PORTRAIT;
            final int request =
                    portrait
                            ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                            : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            activity.setRequestedOrientation(request);
        }
    }

    private static final class CheckRestoration implements ActivityAction<DemoActivity> {
        private final int mOrientation;

        private CheckRestoration(final int orientation) {
            mOrientation = orientation;
        }

        @Override
        public void perform(final DemoActivity activity) {
            final Configuration configuration = activity.getResources().getConfiguration();
            assertEquals(mOrientation, configuration.orientation);
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            // Rotating into a tall portrait viewport can bring the whole list onscreen.
            if (list.getFirstVisiblePosition() == FIRST) {
                assertEquals(
                        "Lost the last note after rotation",
                        list.getCount() - 1,
                        list.getLastVisiblePosition());
                assertDraft(firstEditor(list));
            }
            assertOtherNotesVisible(list);
        }
    }

    private static void assertOtherNotesVisible(final ListView<?> list) {
        final int children = list.getChildCount();
        int visible = 0;
        for (int index = 0; index < children; index++) {
            final View row = list.getChildAt(index);
            if (!row.getGlobalVisibleRect(new Rect())) continue;
            final int position = list.getPositionForView(row);
            if (position == FIRST && list.getFirstVisiblePosition() == FIRST) continue;
            assertTrue(position > FIRST);
            final EditText editor = row.findViewById(R.id.field_note_text);
            assertEquals("Draft leaked to note " + position, 0, editor.length());
            visible++;
        }
        assertTrue("No other notes displayed", visible > 0);
    }

    private static final class ReadDraft implements ActivityAction<DemoActivity> {
        private final long mId;

        private ReadDraft(final long id) {
            mId = id;
        }

        @Override
        public void perform(final DemoActivity activity) {
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final EditText editor = firstEditor(list);
            assertEquals(mId, list.getItemIdAtPosition(FIRST));
            assertDraft(editor);
        }
    }

    private static EditText firstEditor(final ListView<?> list) {
        assertEquals(FIRST, list.getFirstVisiblePosition());
        final View row = list.getChildAt(FIRST);
        assertNotNull(row);
        assertEquals(FIRST, list.getPositionForView(row));
        final EditText editor = row.findViewById(R.id.field_note_text);
        assertTrue(editor.getGlobalVisibleRect(new Rect()));
        return editor;
    }

    private static void assertDraft(final EditText editor) {
        final String text = editor.getText().toString();
        assertEquals(DRAFT, text);
        assertEquals(ANCHOR, editor.getSelectionStart());
        assertEquals(EDGE, editor.getSelectionEnd());
    }
}
