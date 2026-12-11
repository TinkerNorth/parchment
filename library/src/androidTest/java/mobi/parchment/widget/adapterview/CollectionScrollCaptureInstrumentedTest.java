// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.media.Image;
import android.media.ImageReader;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.ScrollCaptureCallback;
import android.view.ScrollCaptureSession;
import android.view.ScrollCaptureTarget;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 31)
public final class CollectionScrollCaptureInstrumentedTest {
    private static final int W = 160;
    private static final int H = 192;
    private static final int ROW = 48;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void systemCaptureRendersDifferentFiniteStripsStopsAtTheEndAndRestoresTheReader()
            throws InterruptedException {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                mount(R.layout.instrumented_surface_list);
        final Capture capture = new Capture(harness.view());
        InstrumentationRegistry.getInstrumentation().runOnMainSync(capture::scrollFromStart);
        assertEquals(0, harness.children().topOfAdapterPosition(2));
        assertEquals(new Rect(0, 0, W, H), capture.search());
        try (ImageReader reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3)) {
            capture.start(reader);
            try {
                capture.checkStrip(0, H, 2);
                capture.checkStrip(H, H, 6);
                capture.checkStrip(2 * H, H / 2, 10);
                assertTrue(capture.request(3 * H).isEmpty());
                capture.checkStrip(-H, -2 * ROW, 2 * ROW, 0);
                assertTrue(capture.request(-2 * H).isEmpty());
            } finally {
                capture.end();
            }
        }
        assertEquals(0, harness.children().topOfAdapterPosition(2));
        assertEquals(0, harness.view().getScrollY());
    }

    @Test
    public void circularContentDeclinesAnUnboundedSystemCapture() throws InterruptedException {
        final Capture capture = new Capture(mount(R.layout.instrumented_surface_circular).view());
        final Rect area = capture.search();
        assertTrue(area == null || area.isEmpty());
    }

    @Test
    public void searchExcludesPaddingAndSkipsHorizontalShelves() throws InterruptedException {
        final Capture padded = new Capture(mount(R.layout.instrumented_surface_padded_list).view());
        assertEquals(new Rect(0, 50, W, H - 50), padded.search());
        final Capture horizontal =
                new Capture(mount(R.layout.instrumented_orientation_horizontal).view());
        final Rect area = horizontal.search();
        assertTrue(area == null || area.isEmpty());
    }

    @Test
    public void canceledImageRequestLeavesTheReaderWhereTheSessionStarted()
            throws InterruptedException {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                mount(R.layout.instrumented_surface_list);
        final Capture capture = new Capture(harness.view());
        capture.search();
        try (ImageReader reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3)) {
            capture.start(reader);
            try {
                capture.checkStrip(H, H, 4);
                final int top = harness.children().topOfAdapterPosition(4);
                capture.canceledRequest();
                assertEquals(top, harness.children().topOfAdapterPosition(4));
            } finally {
                capture.end();
            }
        }
        assertEquals(0, harness.children().topOfAdapterPosition(0));
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> mount(final int resource) {
        return mount(resource, new Rows());
    }

    @Test
    public void updatedDataStopsTheCaptureAndRestoresTheOriginalItemById()
            throws InterruptedException {
        final Rows rows = new Rows();
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                mount(R.layout.instrumented_surface_list, rows);
        final Capture capture = new Capture(harness.view());
        InstrumentationRegistry.getInstrumentation().runOnMainSync(capture::scrollFromStart);
        capture.search();
        try (ImageReader reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3)) {
            capture.start(reader);
            try {
                capture.checkStrip(H, H, 6);
                InstrumentationRegistry.getInstrumentation().runOnMainSync(rows::prepend);
                assertTrue(capture.request(H).isEmpty());
            } finally {
                capture.end();
            }
        }
        assertEquals(1002L, rows.getItemId(3));
        assertEquals(0, harness.children().topOfAdapterPosition(3));
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> mount(final int resource, final Rows rows) {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(mActivity.getScenario(), resource, W, H);
        harness.apply(CollectionScrollCaptureInstrumentedTest::useUndecoratedRowColors);
        harness.setAdapter(rows);
        return harness;
    }

    private static void useUndecoratedRowColors(final ListView<BaseAdapter> view) {
        view.setDefaultFocusHighlightEnabled(false);
    }

    private static final class Capture {
        private final ListView<BaseAdapter> mView;
        private final CancellationSignal mSignal = new CancellationSignal();
        private final Semaphore mImages = new Semaphore(0);
        private ScrollCaptureCallback mCallback;
        private Rect mBounds;
        private ScrollCaptureSession mSession;
        private ImageReader mReader;
        private Rect mRequest;
        private Result mAnswer;
        private CountDownLatch mReady;

        Capture(final ListView<BaseAdapter> view) {
            mView = view;
        }

        void scrollFromStart() {
            ((AbstractAdapterView<?, ?>) mView).scrollForInput(-2 * ROW);
        }

        Rect search() throws InterruptedException {
            mAnswer = new Result();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(this::find);
            if (mCallback == null) return null;
            mBounds = mAnswer.get();
            return mBounds;
        }

        private void find() {
            mView.dispatchScrollCaptureSearch(new Rect(0, 0, W, H), new Point(), this::target);
            if (mCallback != null) mCallback.onScrollCaptureSearch(mSignal, mAnswer);
        }

        private void target(final ScrollCaptureTarget target) {
            if (target.getContainingView() == mView) mCallback = target.getCallback();
        }

        void start(final ImageReader reader) throws InterruptedException {
            mReader = reader;
            reader.setOnImageAvailableListener(
                    this::imageAvailable, new Handler(Looper.getMainLooper()));
            mSession = new ScrollCaptureSession(reader.getSurface(), mBounds, new Point());
            mReady = new CountDownLatch(1);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(this::begin);
            assertTrue(mReady.await(5, TimeUnit.SECONDS));
        }

        private void imageAvailable(final ImageReader reader) {
            mImages.release();
        }

        private void begin() {
            mCallback.onScrollCaptureStart(mSession, mSignal, mReady::countDown);
        }

        Rect request(final int y) throws InterruptedException {
            mRequest = new Rect(0, y, W, y + H);
            mAnswer = new Result();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(this::render);
            return mAnswer.get();
        }

        private void render() {
            mCallback.onScrollCaptureImageRequest(mSession, mSignal, mRequest, mAnswer);
        }

        void canceledRequest() {
            mRequest = new Rect(0, 2 * H, W, 3 * H);
            mAnswer = new Result();
            mSignal.cancel();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(this::render);
            assertEquals(1, mAnswer.mReady.getCount());
            assertEquals(0, mImages.availablePermits());
        }

        void checkStrip(final int y, final int height, final int firstRow)
                throws InterruptedException {
            checkStrip(y, y, height, firstRow);
        }

        void checkStrip(final int requestY, final int y, final int height, final int firstRow)
                throws InterruptedException {
            final Rect captured = request(requestY);
            assertEquals(new Rect(0, y, W, y + height), captured);
            assertTrue(mImages.tryAcquire(5, TimeUnit.SECONDS));
            try (Image image = mReader.acquireNextImage()) {
                assertNotNull(image);
                final Image.Plane plane = image.getPlanes()[0];
                final ByteBuffer buffer = plane.getBuffer();
                final int offset = 4 * plane.getRowStride() + 6 * plane.getPixelStride();
                assertEquals(
                        color(firstRow),
                        Color.rgb(
                                buffer.get(offset) & 255,
                                buffer.get(offset + 1) & 255,
                                buffer.get(offset + 2) & 255));
            }
        }

        void end() throws InterruptedException {
            mReady = new CountDownLatch(1);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(this::finish);
            assertTrue(mReady.await(5, TimeUnit.SECONDS));
        }

        private void finish() {
            mCallback.onScrollCaptureEnd(mReady::countDown);
        }
    }

    private static final class Result implements Consumer<Rect> {
        private final CountDownLatch mReady = new CountDownLatch(1);
        private Rect mArea;

        @Override
        public void accept(final Rect area) {
            mArea = area == null ? null : new Rect(area);
            mReady.countDown();
        }

        Rect get() throws InterruptedException {
            assertTrue(mReady.await(5, TimeUnit.SECONDS));
            return mArea;
        }
    }

    private static int color(final int position) {
        return Color.rgb(19 + position * 13, 33 + position * 9, 175 - position * 7);
    }

    private static final class Rows extends BaseAdapter {
        private int mPrepended;

        void prepend() {
            mPrepended++;
            notifyDataSetChanged();
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return 12 + mPrepended;
        }

        @Override
        public Integer getItem(final int position) {
            return position - mPrepended;
        }

        @Override
        public long getItemId(final int position) {
            return 1000L + position - mPrepended;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            row.setLayoutParams(new ViewGroup.LayoutParams(-1, ROW));
            row.setBackgroundColor(color(getItem(position)));
            return row;
        }
    }
}
