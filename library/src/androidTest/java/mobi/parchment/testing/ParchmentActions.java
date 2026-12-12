// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.testing;

import android.os.SystemClock;
import android.view.View;
import android.widget.Adapter;
import androidx.test.espresso.PerformException;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.espresso.util.HumanReadables;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.hamcrest.Matcher;

/** Espresso actions for native Parchment collections. Copy this source to androidTest. */
public final class ParchmentActions {
    private ParchmentActions() {}

    /** Scrolls a native list, grid or pattern to the record and waits for its request outcome. */
    public static ViewAction scrollToStableId(
            final long id, final SnapAlignment alignment, final long timeoutMillis) {
        return new NativeSeek(id, alignment, timeoutMillis);
    }

    /** Waits for a laid-out native collection at rest. */
    public static ViewAction awaitSettled(final long timeoutMillis) {
        return new NativeRest(timeoutMillis);
    }

    /** Waits for the stable tile to meet the area threshold continuously for the given dwell. */
    public static ViewAction awaitVisibleTile(
            final long id,
            final double fraction,
            final long dwellMillis,
            final long timeoutMillis) {
        return new NativeExposure(id, fraction, dwellMillis, timeoutMillis);
    }

    abstract static class Action implements ViewAction {
        private final Class<? extends View> mType;
        private final String mName;
        private final long mTimeout;

        Action(final Class<? extends View> type, final String name, final long timeout) {
            if (timeout <= 0) throw new IllegalArgumentException("The timeout must be positive");
            mType = type;
            mName = name;
            mTimeout = timeout;
        }

        @Override
        public final String getDescription() {
            return mName;
        }

        @Override
        public final Matcher<View> getConstraints() {
            return ViewMatchers.isAssignableFrom(mType);
        }

        @Override
        public final void perform(final UiController ui, final View host) {
            final long start = SystemClock.uptimeMillis();
            final long deadline = start + Math.min(mTimeout, Long.MAX_VALUE - start);
            final Result result = begin(ui, host, deadline);
            try {
                while (true) {
                    final String failure = result.failure();
                    if (failure != null) throw fail(host, failure);
                    if (result.done()) return;
                    if (!host.isAttachedToWindow()) throw fail(host, "The collection detached");
                    final long remaining = deadline - SystemClock.uptimeMillis();
                    if (remaining <= 0)
                        throw fail(host, "Timed out after " + mTimeout + " ms. " + result.status());
                    ui.loopMainThreadForAtLeast(Math.min(16, remaining));
                }
            } finally {
                result.close();
            }
        }

        final PerformException fail(final View host, final String reason) {
            return new PerformException.Builder()
                    .withActionDescription(mName)
                    .withViewDescription(HumanReadables.describe(host))
                    .withCause(new AssertionError(reason))
                    .build();
        }

        abstract Result begin(UiController ui, View host, long deadline);
    }

    interface Result {
        boolean done();

        default String failure() {
            return null;
        }

        default String status() {
            return "Still waiting for the collection.";
        }

        default void close() {}
    }

    static final class Receipt implements Result, ScrollCompletion {
        private Outcome mOutcome;

        @Override
        public void onFinished(final Outcome outcome) {
            mOutcome = outcome;
        }

        @Override
        public boolean done() {
            return mOutcome == Outcome.COMPLETED;
        }

        @Override
        public String failure() {
            return mOutcome == null || done() ? null : "The scroll finished with " + mOutcome;
        }

        @Override
        public String status() {
            return "Waiting for the scroll completion callback.";
        }
    }

    static final class Visible implements Result, OnTileExposureListener {
        private final long mId;
        private boolean mVisible;
        private TileExposureSubscription mSubscription;

        Visible(final long id) {
            mId = id;
        }

        void watch(final TileExposureSubscription observation) {
            mSubscription = observation;
        }

        @Override
        public void onTileEntered(final TileExposure tile) {
            final Long id = tile.getStableId();
            if (id != null && id.longValue() == mId) mVisible = true;
        }

        @Override
        public void onTileExited(final TileExposure tile) {
            final Long id = tile.getStableId();
            if (id != null && id.longValue() == mId) mVisible = false;
        }

        @Override
        public boolean done() {
            return mVisible;
        }

        @Override
        public String status() {
            return "Waiting for the requested visible area and continuous dwell.";
        }

        @Override
        public void close() {
            mSubscription.close();
        }
    }

    private static final class NativeSeek extends Action {
        private final long mId;
        private final SnapAlignment mLine;

        NativeSeek(final long id, final SnapAlignment line, final long timeout) {
            super(AbstractAdapterView.class, "Scroll to stable item " + id, timeout);
            mId = id;
            mLine = line;
        }

        @Override
        Result begin(final UiController ui, final View host, final long deadline) {
            final Receipt receipt = new Receipt();
            final boolean accepted;
            if (host instanceof ListView<?>)
                accepted = ((ListView<?>) host).smoothScrollToItemId(mId, mLine, receipt);
            else if (host instanceof GridView<?>)
                accepted = ((GridView<?>) host).smoothScrollToItemId(mId, mLine, receipt);
            else if (host instanceof GridPatternView<?>)
                accepted = ((GridPatternView<?>) host).smoothScrollToItemId(mId, mLine, receipt);
            else
                throw fail(
                        host, "An aligned stable-ID seek requires a native list, grid or pattern");
            if (!accepted) throw fail(host, "The collection rejected stable item " + mId);
            return receipt;
        }
    }

    private static final class NativeRest extends Action {
        NativeRest(final long timeout) {
            super(AbstractAdapterView.class, "Wait for the native collection to settle", timeout);
        }

        @Override
        Result begin(final UiController ui, final View host, final long deadline) {
            return new Resting((AbstractAdapterView<?, ?>) host);
        }
    }

    private static final class Resting implements Result {
        private final AbstractAdapterView<?, ?> mView;

        Resting(final AbstractAdapterView<?, ?> view) {
            mView = view;
        }

        @Override
        public boolean done() {
            if (!mView.isLaidOut() || mView.isLayoutRequested()) return false;
            final ScrollItemState state = mView.getScrollItemState();
            return state.getScrollState() == ScrollState.idle
                    && (mView.getCount() == 0 || state.getCurrentPosition() >= 0);
        }

        @Override
        public String status() {
            return "Current motion is " + mView.getScrollItemState().getScrollState();
        }
    }

    private static final class NativeExposure extends Action {
        private final long mId;
        private final double mFraction;
        private final long mDwell;

        NativeExposure(final long id, final double fraction, final long dwell, final long timeout) {
            super(AbstractAdapterView.class, exposureDescription(id, fraction, dwell), timeout);
            mId = id;
            mFraction = fraction;
            mDwell = dwell;
        }

        @Override
        Result begin(final UiController ui, final View host, final long deadline) {
            final AbstractAdapterView<?, ?> view = (AbstractAdapterView<?, ?>) host;
            final Adapter adapter = view.getAdapter();
            if (adapter != null && !adapter.hasStableIds())
                throw fail(host, "The adapter must supply stable IDs");
            final Visible result = new Visible(mId);
            result.watch(view.observeTileExposure(mFraction, mDwell, result));
            return result;
        }
    }

    static String exposureDescription(final long id, final double fraction, final long dwell) {
        return "Wait for stable item "
                + id
                + " at visible fraction "
                + fraction
                + " for "
                + dwell
                + " ms";
    }
}
