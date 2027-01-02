// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.testing.rules.AccessibilitySyncRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class MaskedCarouselInstrumentedTest {
    @Rule public final AccessibilitySyncRule mAccessibility = new AccessibilitySyncRule();

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void screenPixelsServiceBoundsAndInjectedTapsAgreeFromPreviewToLastPhoto()
            throws TimeoutException, IOException {
        final Instrumentation instrument = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrument.getUiAutomation();
        AccessibilitySyncRule.awaitAccessibilityEnabled(
                instrument.getTargetContext(), AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        final Gallery gallery = new Gallery();
        mActivity.getScenario().onActivity(gallery);
        instrument.waitForIdleSync();
        final Frame rest = frame(gallery, 0, 1);
        assertEquals(gallery.mPeek, rest.mBounds.width());
        assertScreenPixels(service, rest, "rest");
        final AccessibilityNodeInfo preview = photo(service, 1);
        final Rect bounds = new Rect();
        preview.getBoundsInScreen(bounds);
        assertEquals(rest.mBounds, bounds);
        tap(instrument, bounds.left + 2, bounds.centerY());
        assertEquals(1, gallery.mPhotos.mLastClick);
        tap(instrument, bounds.left - 5, bounds.centerY());
        assertEquals(1, gallery.mPhotos.mClicks);
        assertTrue(preview.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        instrument.waitForIdleSync();
        assertEquals(2, gallery.mPhotos.mClicks);

        final int step = gallery.mFull + 10;
        final Frame halfway = frame(gallery, -step / 2, 1);
        assertTrue(halfway.mBounds.width() > gallery.mPeek);
        assertTrue(halfway.mBounds.width() < gallery.mFull);
        assertEquals(rest.mFull, halfway.mFull);
        assertScreenPixels(service, halfway, "halfway");
        final Frame tail = frame(gallery, -10000, 19);
        assertEquals(gallery.mFull, tail.mBounds.width());
        assertScreenPixels(service, tail, "last");
        assertEquals(tail.mBounds.right, rest.mBounds.right);
    }

    private Frame frame(final Gallery gallery, final int delta, final int position) {
        final Frame frame = new Frame(gallery, delta, position);
        mActivity.getScenario().onActivity(frame);
        return frame;
    }

    private static void tap(final Instrumentation instrument, final int x, final int y) {
        final long down = SystemClock.uptimeMillis();
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            final MotionEvent event =
                    MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            instrument.sendPointerSync(event);
            event.recycle();
        }
        instrument.waitForIdleSync();
    }

    private static AccessibilityNodeInfo photo(final UiAutomation service, final int position)
            throws TimeoutException {
        service.waitForIdle(100, 5000);
        final String description = "Photo " + position;
        return AccessibilitySyncRule.awaitMatchingNode(
                service,
                new VisiblePhotoMatcher(description),
                AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
    }

    private static final class VisiblePhotoMatcher implements Predicate<AccessibilityNodeInfo> {
        private final String mDescription;

        VisiblePhotoMatcher(final String description) {
            mDescription = description;
        }

        @Override
        public boolean test(final AccessibilityNodeInfo node) {
            return node != null
                    && node.getContentDescription() != null
                    && mDescription.contentEquals(node.getContentDescription())
                    && node.isVisibleToUser();
        }
    }

    private static void assertScreenPixels(
            final UiAutomation service, final Frame frame, final String stage) throws IOException {
        final long deadline = SystemClock.uptimeMillis() + 3000;
        do {
            final Bitmap screen = service.takeScreenshot();
            assertNotNull(screen);
            try {
                final int y = frame.mBounds.centerY();
                final int from = (frame.mFull - frame.mBounds.width()) / 2;
                boolean matches = true;
                for (int dx = 2; dx < frame.mBounds.width() - 2; dx += 5) {
                    matches &=
                            Photo.color(frame.mPosition, from + dx)
                                    == screen.getPixel(frame.mBounds.left + dx, y);
                }
                if (matches) {
                    if ("true"
                            .equals(
                                    InstrumentationRegistry.getArguments()
                                            .getString("captureCarousel"))) {
                        final File file =
                                new File(
                                        InstrumentationRegistry.getInstrumentation()
                                                .getTargetContext()
                                                .getCacheDir(),
                                        "carousel-" + stage + ".png");
                        final Bitmap strip =
                                Bitmap.createBitmap(
                                        screen,
                                        frame.mOriginX,
                                        frame.mBounds.top,
                                        320,
                                        frame.mBounds.height());
                        try (FileOutputStream output = new FileOutputStream(file)) {
                            strip.compress(Bitmap.CompressFormat.PNG, 100, output);
                        } finally {
                            strip.recycle();
                        }
                    }
                    return;
                }
            } finally {
                screen.recycle();
            }
            SystemClock.sleep(16);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError(
                "Screen did not show the unscaled source at " + stage + " " + frame.mBounds);
    }

    private static final class Gallery implements ActivityAction<HarnessActivity> {
        final Photos mPhotos = new Photos();
        MaskedCarouselView<Photos> mView;
        int mFull;
        int mPeek;

        @Override
        public void perform(final HarnessActivity activity) {
            final View inflated =
                    activity.getLayoutInflater()
                            .inflate(
                                    R.layout.instrumented_masked_carousel,
                                    activity.content(),
                                    false);
            mView = inflated.findViewById(R.id.parchment_view);
            mView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            mView.setAdapter(mPhotos);
            activity.content()
                    .addView(mView, new FrameLayout.LayoutParams(320, 80, Gravity.CENTER));
            mPeek =
                    Math.min(
                            100, Math.round(48 * mView.getResources().getDisplayMetrics().density));
            mFull = 300 - 10 - mPeek;
        }
    }

    private static final class Frame implements ActivityAction<HarnessActivity> {
        final Gallery mGallery;
        final int mDelta;
        final int mPosition;
        final Rect mBounds = new Rect();
        int mFull;
        int mOriginX;

        Frame(final Gallery gallery, final int delta, final int position) {
            mGallery = gallery;
            mDelta = delta;
            mPosition = position;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final MaskedCarouselView<Photos> view = mGallery.mView;
            if (mDelta != 0) view.scrollForInput(mDelta);
            final View row = view.sceneLayout().getViewForPosition(mPosition);
            assertNotNull(row);
            final int[] origin = new int[2];
            view.getLocationOnScreen(origin);
            mOriginX = origin[0];
            row.getHitRect(mBounds);
            mBounds.offset(origin[0], origin[1]);
            mFull = CarouselWindow.contentOf(row).getMeasuredWidth();
            assertEquals(mGallery.mFull, mFull);
        }
    }

    private static final class Photos extends BaseAdapter {
        volatile int mClicks;
        volatile int mLastClick = -1;

        @Override
        public int getCount() {
            return 20;
        }

        @Override
        public Long getItem(final int position) {
            return (long) position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final Photo photo =
                    convert == null ? new Photo(parent.getContext(), this) : (Photo) convert;
            photo.mPosition = position;
            photo.setContentDescription("Photo " + position);
            photo.invalidate();
            return photo;
        }
    }

    private static final class Photo extends View implements View.OnClickListener {
        private final Photos mPhotos;
        private final Paint mPaint = new Paint();
        int mPosition;

        Photo(final Context context, final Photos photos) {
            super(context);
            mPhotos = photos;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setOnClickListener(this);
        }

        static int color(final int position, final int x) {
            return Color.rgb(22 + (position * 9) % 200, (x * 3) & 255, x & 255);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            for (int x = 0; x < getWidth(); x++) {
                mPaint.setColor(color(mPosition, x));
                canvas.drawRect(x, 0, x + 1, getHeight(), mPaint);
            }
        }

        @Override
        public void onClick(final View ignored) {
            mPhotos.mLastClick = mPosition;
            mPhotos.mClicks++;
        }
    }
}
