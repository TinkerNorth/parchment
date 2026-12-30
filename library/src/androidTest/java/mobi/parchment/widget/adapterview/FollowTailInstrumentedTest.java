// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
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
    public void nativeViewportOpensAtTheEndAfterRecreationWhileLoading() {
        recreateWhileLoading(false);
    }

    @Test
    public void recyclerViewportOpensAtTheEndAfterRecreationWhileLoading() {
        recreateWhileLoading(true);
    }

    private static void recreateWhileLoading(final boolean recycler) {
        final Intent intent =
                new Intent(ApplicationProvider.getApplicationContext(), LoadingFeed.class);
        intent.putExtra(LoadingFeed.RECYCLER, recycler);
        final Instrumentation device = InstrumentationRegistry.getInstrumentation();
        try (final ActivityScenario<LoadingFeed> scenario = ActivityScenario.launch(intent)) {
            device.waitForIdleSync();
            scenario.onActivity(LoadingFeed::checkEmpty);
            scenario.recreate();
            device.waitForIdleSync();
            scenario.onActivity(LoadingFeed::loadAfterRestore);
            device.waitForIdleSync();
            scenario.onActivity(LoadingFeed::checkLastMessage);
        }
    }

    public static final class LoadingFeed extends Activity {
        private static final String RECYCLER = "recycler";
        private static final int COUNT = 20;
        private final Messages mMessages = new Messages(true);
        private final RecyclerRows mRows = new RecyclerRows();
        private ViewGroup mHost;
        private PatternLayoutManager mLayout;
        private boolean mRestored;

        @Override
        protected void onCreate(final Bundle state) {
            super.onCreate(state);
            if (getIntent().getBooleanExtra(RECYCLER, false)) {
                final RecyclerView list = new RecyclerView(this);
                final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
                final GridPatternGroupDefinition group =
                        new GridPatternGroupDefinition(true, Collections.singletonList(tile));
                mLayout =
                        new PatternLayoutManager(
                                RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(group));
                mLayout.setStackFromEnd(true);
                list.setLayoutManager(mLayout);
                list.setItemAnimator(null);
                list.setAdapter(mRows);
                mHost = list;
            } else {
                final ListView<Messages> list = new ListView<>(this);
                list.setStackFromEnd(true);
                mMessages.mCount = 0;
                list.setAdapter(mMessages);
                mHost = list;
            }
            mHost.setId(android.R.id.list);
            mHost.setPadding(0, 3, 0, 9);
            final FrameLayout content = new FrameLayout(this);
            content.addView(mHost, 160, 200);
            setContentView(content);
        }

        @Override
        protected void onRestoreInstanceState(final Bundle state) {
            super.onRestoreInstanceState(state);
            mRestored = true;
        }

        void checkEmpty() {
            assertTrue(mHost.isLaidOut());
            assertEquals(0, mHost.getChildCount());
        }

        void loadAfterRestore() {
            assertTrue(mRestored);
            checkEmpty();
            if (mLayout == null) {
                mMessages.mCount = COUNT;
                mMessages.notifyDataSetChanged();
            } else {
                mRows.mCount = COUNT;
                mRows.notifyDataSetChanged();
            }
        }

        void checkLastMessage() {
            final View last =
                    mLayout == null
                            ? mHost.findViewWithTag(mMessages.getItemId(COUNT - 1))
                            : mLayout.findViewByPosition(COUNT - 1);
            assertNotNull("The last loaded message must be attached", last);
            assertEquals(mHost.getHeight() - mHost.getPaddingBottom(), last.getBottom());
        }
    }

    private static final class RecyclerRows extends RecyclerView.Adapter<Holder> {
        private int mCount;

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {}
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View row) {
            super(row);
        }
    }

    @Test
    public void readingHistoryKeepsTheClippedMessageWhenTheComposerKeyboardOpensAndCloses()
            throws IOException {
        exerciseKeyboard(false, false);
    }

    @Test
    public void keyboardInATailStartedFeedKeepsTheClippedMessage() throws IOException {
        exerciseKeyboard(false, true);
    }

    @Test
    public void keyboardInAReversedTailStartedFeedKeepsTheClippedMessage() throws IOException {
        exerciseKeyboard(true, true);
    }

    private void exerciseKeyboard(final boolean reverse, final boolean stack) throws IOException {
        final Instrumentation device = InstrumentationRegistry.getInstrumentation();
        final ContentResolver settings = device.getTargetContext().getContentResolver();
        final String preference = "show_ime_with_hard_keyboard";
        final String original = Settings.Secure.getString(settings, preference);
        try {
            if (!"1".equals(original)) setKeyboardPreference(device, preference, "1");
            exerciseComposer(device, new ComposerReader(reverse, stack));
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

    private void exerciseComposer(final Instrumentation device, final ComposerReader reader) {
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
        private final boolean mReverse;
        private final boolean mStack;
        private ListView<BaseAdapter> mList;
        private EditText mComposer;
        private WindowInsetsControllerCompat mController;
        private long mMessageId;
        private int mOriginalHeight;
        private int mHeight;
        private boolean mKeyboardVisible;

        ComposerReader(final boolean reverse, final boolean stack) {
            mReverse = reverse;
            mStack = stack;
        }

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
            mList.setReverseLayout(mReverse);
            mList.setStackFromEnd(mStack);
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
            if (mStack) assertEquals(mList.getCount() - 1, mList.getLastVisiblePosition());
            mOriginalHeight = mList.getHeight();
            mMessageId = mList.getItemIdAtPosition(HISTORY_POSITION);
            final int available =
                    mOriginalHeight - mList.getPaddingTop() - mList.getPaddingBottom();
            final int edge =
                    mReverse ? available - Messages.ROW_LENGTH - CLIPPED_EDGE : CLIPPED_EDGE;
            mList.scrollToPositionWithOffset(HISTORY_POSITION, edge);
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
            final int edge =
                    mReverse
                            ? mList.getHeight() - mList.getPaddingBottom() - message.getBottom()
                            : message.getTop() - mList.getPaddingTop();
            assertEquals(CLIPPED_EDGE, edge);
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
