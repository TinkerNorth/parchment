// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.CancellationSignal;
import android.os.Looper;
import android.text.PrecomputedText;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 28)
public final class PreparedTextInstrumentedTest {
    private static final String TEXT = "Montréal — القاهرة\nA new listing by the river";
    private static final int WIDTH =
            View.MeasureSpec.makeMeasureSpec(215, View.MeasureSpec.EXACTLY);
    private static final int HEIGHT =
            View.MeasureSpec.makeMeasureSpec(140, View.MeasureSpec.EXACTLY);

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void backgroundShapingProducesTheSameVisibleAndAccessibleMultilineRow()
            throws Exception {
        comparePreparedText(false);
    }

    @Test
    public void nestedSectionUsesItsLocalPreparedTextWithIdenticalPixelsAndServiceText()
            throws Exception {
        comparePreparedText(true);
    }

    private void comparePreparedText(final boolean nested) throws Exception {
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final Rows rows = new Rows(worker);
            final AdapterViewManager recycler = new AdapterViewManager();
            final int start;
            final BaseAdapter adapter;
            if (nested) {
                final Rows prefix = new Rows(worker);
                final SectionAdapter section = new SectionAdapter(1, false);
                section.insertSection(0, rows);
                final SectionAdapter chapters = new SectionAdapter(2, false);
                chapters.insertSection(0, prefix);
                chapters.insertSection(1, section);
                start = prefix.getCount();
                adapter = chapters;
            } else {
                start = 0;
                adapter = rows;
            }
            mRule.getScenario().onActivity(new Predict(recycler, adapter, start));
            worker.shutdown();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
            mRule.getScenario().onActivity(new Compare(recycler, rows, start));
        } finally {
            worker.shutdownNow();
        }
    }

    private static final class Predict implements ActivityAction<HarnessActivity> {
        private final AdapterViewManager mRecycler;
        private final BaseAdapter mAdapter;
        private final int mStart;

        Predict(final AdapterViewManager recycler, final BaseAdapter adapter, final int start) {
            mRecycler = recycler;
            mAdapter = adapter;
            mStart = start;
        }

        @Override
        public void perform(final HarnessActivity host) {
            mRecycler.setAdapter(mAdapter);
            mRecycler.setItemPrefetchEnabled(true);
            mRecycler.recycle(mRecycler.getView(host.content(), mStart, WIDTH, HEIGHT));
            assertTrue(
                    mRecycler.prefetch(host.content(), mStart + 1, WIDTH, HEIGHT, Long.MAX_VALUE));
        }
    }

    private static final class Compare implements ActivityAction<HarnessActivity> {
        private final AdapterViewManager mRecycler;
        private final Rows mRows;

        private final int mStart;

        Compare(final AdapterViewManager recycler, final Rows rows, final int start) {
            mStart = start;
            mRecycler = recycler;
            mRows = rows;
        }

        @Override
        public void perform(final HarnessActivity host) {
            final TextView prepared =
                    (TextView) mRecycler.getView(host.content(), mStart + 1, WIDTH, HEIGHT);
            final TextView ordinary =
                    (TextView) mRecycler.getView(host.content(), mStart + 2, WIDTH, HEIGHT);
            assertEquals(1, mRows.mPreparedBinds);
            final Bitmap image = render(prepared);
            assertTrue(image.sameAs(render(ordinary)));
            final Bitmap empty =
                    Bitmap.createBitmap(
                            image.getWidth(), image.getHeight(), Bitmap.Config.ARGB_8888);
            assertFalse(image.sameAs(empty));
            assertTrue(prepared.getLineCount() > 1);
            assertEquals(TEXT, prepared.createAccessibilityNodeInfo().getText().toString());
            assertEquals(TEXT, ordinary.createAccessibilityNodeInfo().getText().toString());
        }
    }

    private static Bitmap render(final TextView row) {
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        final Bitmap image =
                Bitmap.createBitmap(row.getWidth(), row.getHeight(), Bitmap.Config.ARGB_8888);
        row.draw(new Canvas(image));
        return image;
    }

    private static final class Rows extends BaseAdapter
            implements ItemContentAdapter<String, PrecomputedText> {
        private final Executor mWorker;
        private PrecomputedText.Params mParams;
        private int mPreparedBinds;

        Rows(final Executor worker) {
            mWorker = worker;
        }

        @Override
        public int getCount() {
            return 3;
        }

        @Override
        public String getItem(final int position) {
            return TEXT;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mWorker;
        }

        @Override
        public String getItemPreparationKey(final int position, final int width, final int height) {
            return TEXT;
        }

        @Override
        public PrecomputedText prepareItemContent(
                final String value, final CancellationSignal signal) {
            assertFalse(Looper.getMainLooper().isCurrentThread());
            return PrecomputedText.create(value, mParams);
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convert,
                final ViewGroup parent,
                final PrecomputedText content) {
            assertTrue(Looper.getMainLooper().isCurrentThread());
            mPreparedBinds++;
            return bind(convert, parent, content);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final TextView row = bind(convert, parent, TEXT);
            mParams = row.getTextMetricsParams();
            return row;
        }

        private static TextView bind(
                final View convert, final ViewGroup parent, final CharSequence value) {
            final TextView row =
                    convert == null ? new TextView(parent.getContext()) : (TextView) convert;
            row.setText(value);
            return row;
        }
    }
}
