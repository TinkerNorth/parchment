// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.ContentResolver;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.io.InputStream;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class FollowTailInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void messagesFollowAtTheVerticalTailAndStayPutWhileReadingHistory() {
        exercise(true);
    }

    @Test
    public void horizontalMessagesResumeFollowingAtTheExactThreshold() {
        exercise(false);
    }

    @Test
    public void readingHistoryKeepsTheClippedMessageWhenTheComposerKeyboardOpensAndCloses()
            throws IOException {
        final Instrumentation device = InstrumentationRegistry.getInstrumentation();
        final ContentResolver settings = device.getTargetContext().getContentResolver();
        final String preference = "show_ime_with_hard_keyboard";
        final String original = Settings.Secure.getString(settings, preference);
        try {
            if (!"1".equals(original)) setKeyboardPreference(device, preference, "1");
            exerciseComposer(device);
        } finally {
            if (!"1".equals(original)) setKeyboardPreference(device, preference, original);
        }
    }

    private static void setKeyboardPreference(
            final Instrumentation device, final String preference, final String value)
            throws IOException {
        // The content command accepts Android's current-user handle (-2) on older releases too.
        final String command =
                value == null
                        ? "content delete --user -2 --uri " + Settings.Secure.getUriFor(preference)
                        : "settings --user current put secure " + preference + " " + value;
        final ParcelFileDescriptor output = device.getUiAutomation().executeShellCommand(command);
        try (InputStream stream = new ParcelFileDescriptor.AutoCloseInputStream(output)) {
            // Wait for the provider write before verifying it through the application's resolver.
            while (stream.read() != -1) {}
        }
        final ContentResolver settings = device.getTargetContext().getContentResolver();
        assertEquals(value, Settings.Secure.getString(settings, preference));
    }

    private void exerciseComposer(final Instrumentation device) {
        final ComposerReader reader = new ComposerReader();
        mRule.getScenario().onActivity(reader::openFeed);
        reader.awaitViewport(device, false);
        device.runOnMainSync(reader::readHistory);
        reader.awaitViewport(device, false);
        device.runOnMainSync(reader::showKeyboard);
        reader.awaitViewport(device, true);
        device.runOnMainSync(reader::checkMessage);
        device.runOnMainSync(reader::hideKeyboard);
        reader.awaitViewport(device, false);
        device.runOnMainSync(reader::checkMessage);
    }

    private static final class ComposerReader {
        private static final int HISTORY_POSITION = 45;
        private static final int CLIPPED_EDGE = -17;
        private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        private ListView<BaseAdapter> mList;
        private EditText mComposer;
        private WindowInsetsControllerCompat mController;
        private long mMessageId;
        private int mOriginalHeight;
        private int mHeight;
        private boolean mKeyboardVisible;

        void openFeed(final HarnessActivity activity) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                // Earlier windows need adjustResize to deliver the changing keyboard inset.
                @SuppressWarnings("deprecation")
                final int resize = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
                activity.getWindow().setSoftInputMode(resize);
            }
            WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
            final LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            ViewCompat.setOnApplyWindowInsetsListener(column, ComposerReader::padForSystemWindows);
            mList = new ListView<>(activity);
            mList.setPadding(0, 11, 0, 0);
            mList.setFollowTailThreshold(32);
            final Messages messages = new Messages(true);
            messages.mCount = 180;
            mList.setAdapter(messages);
            column.addView(mList, new LinearLayout.LayoutParams(MATCH, 0, 1f));
            mComposer = new EditText(activity);
            mComposer.setSingleLine();
            mComposer.setShowSoftInputOnFocus(false);
            column.addView(mComposer, MATCH, ViewGroup.LayoutParams.WRAP_CONTENT);
            activity.content().addView(column);
            ViewCompat.requestApplyInsets(column);
            assertTrue(mComposer.requestFocusFromTouch());
            mController = WindowCompat.getInsetsController(activity.getWindow(), mComposer);
            mController.hide(WindowInsetsCompat.Type.ime());
        }

        private static WindowInsetsCompat padForSystemWindows(
                final View column, final WindowInsetsCompat insets) {
            final int types = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime();
            final Insets edges = insets.getInsets(types);
            column.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return insets;
        }

        void readHistory() {
            mOriginalHeight = mList.getHeight();
            mMessageId = mList.getItemIdAtPosition(HISTORY_POSITION);
            mList.scrollToPositionWithOffset(HISTORY_POSITION, CLIPPED_EDGE);
        }

        void showKeyboard() {
            checkMessage();
            mComposer.setShowSoftInputOnFocus(true);
            mController.show(WindowInsetsCompat.Type.ime());
        }

        void hideKeyboard() {
            mController.hide(WindowInsetsCompat.Type.ime());
        }

        void checkMessage() {
            assertTrue(mComposer.hasFocus());
            final View message = mList.findViewWithTag(mMessageId);
            assertNotNull("The message being read must remain attached", message);
            assertEquals(HISTORY_POSITION, mList.getFirstVisiblePosition());
            assertEquals(CLIPPED_EDGE, message.getTop() - mList.getPaddingTop());
        }

        void awaitViewport(final Instrumentation device, final boolean shown) {
            final long end = SystemClock.uptimeMillis() + 8000;
            do {
                device.runOnMainSync(this::readViewport);
                if (mKeyboardVisible == shown && reachedHeight(shown)) return;
                SystemClock.sleep(16);
            } while (SystemClock.uptimeMillis() < end);
            throw new AssertionError(
                    "Expected keyboard visible="
                            + shown
                            + ", observed="
                            + mKeyboardVisible
                            + ", initial height="
                            + mOriginalHeight
                            + ", current="
                            + mHeight);
        }

        private void readViewport() {
            final WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(mComposer);
            mKeyboardVisible = insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
            final View column = (View) mList.getParent();
            final int types = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime();
            if (insets == null || !mComposer.hasWindowFocus() || column.isLayoutRequested()) {
                mHeight = 0;
                return;
            }
            final Insets edges = insets.getInsets(types);
            final int available =
                    column.getHeight() - edges.top - edges.bottom - mComposer.getHeight();
            mHeight = mList.getHeight() == available ? available : 0;
        }

        private boolean reachedHeight(final boolean shown) {
            if (mHeight <= 0) return false;
            if (mOriginalHeight == 0) return true;
            return shown
                    ? mHeight <= mOriginalHeight - Messages.ROW_LENGTH
                    : mHeight == mOriginalHeight;
        }
    }

    private void exercise(final boolean vertical) {
        final int layout =
                vertical
                        ? R.layout.instrumented_surface_list
                        : R.layout.instrumented_cell_spacing_horizontal;
        final ParchmentViewHarness<ListView<BaseAdapter>> host =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), layout, vertical ? 160 : 240, vertical ? 240 : 160);
        final Messages messages = new Messages(vertical);
        host.setAdapter(messages);
        final Reader reader = new Reader(vertical);
        host.apply(reader);
        host.apply(new Append(messages));
        host.apply(new CheckReader(reader));
        host.apply(new Append(messages));
        host.apply(new CheckEnd(vertical, messages));
    }

    private static final class Reader
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        final boolean mVertical;
        View mMessage;
        int mEdge;

        Reader(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            if (mVertical) list.setPadding(0, 7, 0, 9);
            else list.setPadding(7, 0, 9, 0);
            list.setFollowTailThreshold(24);
            ((AbstractAdapterView<?, ?>) list).scrollForInput(-10000);
            ((AbstractAdapterView<?, ?>) list).scrollForInput(25);
            mMessage = list.getChildAt(1);
            mEdge = mVertical ? mMessage.getTop() : mMessage.getLeft();
        }
    }

    private static final class CheckReader
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Reader mReader;

        CheckReader(final Reader reader) {
            mReader = reader;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            assertEquals(list, mReader.mMessage.getParent());
            assertEquals(
                    mReader.mEdge,
                    mReader.mVertical ? mReader.mMessage.getTop() : mReader.mMessage.getLeft());
            ((AbstractAdapterView<?, ?>) list).scrollForInput(-10000);
            ((AbstractAdapterView<?, ?>) list).scrollForInput(24);
        }
    }

    private static final class Append
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Messages mMessages;

        Append(final Messages messages) {
            mMessages = messages;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            final int previous = mMessages.mCount;
            mMessages.mCount += 3;
            mMessages.notifyItemRangeInserted(previous, 3);
        }
    }

    private static final class CheckEnd
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final boolean mVertical;
        private final Messages mMessages;

        CheckEnd(final boolean vertical, final Messages messages) {
            mVertical = vertical;
            mMessages = messages;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            final int last = mMessages.mCount - 1;
            assertEquals(last, list.getLastVisiblePosition());
            final View tail = list.findViewWithTag(mMessages.getItemId(last));
            assertNotNull(tail);
            assertEquals(240 - 9, mVertical ? tail.getBottom() : tail.getRight());
        }
    }

    private static final class Messages extends IncrementalAdapter {
        private static final int ROW_LENGTH = 64;
        private final boolean mVertical;
        private int mCount = 20;

        Messages(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return 900L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView == null
                            ? new TextView(parent.getContext())
                            : (TextView) convertView;
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mVertical ? 160 : ROW_LENGTH, mVertical ? ROW_LENGTH : 160));
            row.setTag(getItemId(position));
            row.setText(Long.toString(getItemId(position)));
            return row;
        }
    }
}
