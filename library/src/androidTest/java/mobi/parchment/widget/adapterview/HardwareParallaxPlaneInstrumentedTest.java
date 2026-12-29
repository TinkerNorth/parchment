// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.animation.ValueAnimator;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class HardwareParallaxPlaneInstrumentedTest {

    private static final int STAGE_WIDTH = 300;
    private static final int STAGE_HEIGHT = 300;
    private static final int[] BG_SCENE_COLORS =
            new int[] {Color.rgb(40, 120, 200), Color.rgb(60, 180, 90), Color.rgb(170, 90, 210)};
    private static final int FG_BADGE_COLOR = Color.rgb(220, 60, 40);

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void parallaxViewRealHardwareBufferAndSurfaceControlScrollToggleAndTeardown()
            throws Exception {
        Assume.assumeTrue(
                "Requires Android 14 (API 34+)",
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE);

        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final AtomicReference<ParallaxView> stageRef = new AtomicReference<>();
        final AtomicReference<ListView<ColoredRows>> bgRef = new AtomicReference<>();
        final AtomicReference<ListView<ColoredRows>> fgRef = new AtomicReference<>();

        try (final AnimatorScaleScope scaleScope = AnimatorScaleScope.capture(instrumentation)) {
            scaleScope.setScale(1f);
            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final ParallaxView stage = new ParallaxView(activity);
                        final ListView<ColoredRows> background = new ListView<>(activity);
                        final ListView<ColoredRows> foreground = new ListView<>(activity);
                        background.setBackgroundColor(Color.rgb(20, 40, 80));
                        background.setAdapter(new ColoredRows(12, 420, BG_SCENE_COLORS, false));
                        foreground.setAdapter(
                                new ColoredRows(12, 500, new int[] {FG_BADGE_COLOR}, true));
                        stage.addView(background);
                        stage.addView(foreground);
                        activity.content()
                                .addView(
                                        stage,
                                        new FrameLayout.LayoutParams(
                                                STAGE_WIDTH, STAGE_HEIGHT, Gravity.CENTER));
                        assertFalse(stage.isHardwareBackgroundPlaneEnabled());
                        assertFalse(stage.isHardwareBackgroundPlaneActive());

                        stage.setHardwareBackgroundPlaneEnabled(true);
                        assertTrue(stage.isHardwareBackgroundPlaneEnabled());
                        assertSame(background, stage.getChildAt(0));
                        assertSame(foreground, stage.getChildAt(1));

                        stageRef.set(stage);
                        bgRef.set(background);
                        fgRef.set(foreground);
                    });
            instrumentation.waitForIdleSync();
            awaitFrames(stageRef.get(), 4);

            awaitActiveState(stageRef.get(), true, 3000L);
            // Verify real SurfaceFlinger composition: z=-2 hardware background shows through
            // transparent foreground regions AND stays strictly behind opaque foreground UI.
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[0],
                    FG_BADGE_COLOR);

            // Exercise small pure-DPU deltas and return cleanly to Scene 0, then scroll to Scene 1
            // and verify real SurfaceFlinger background pixels genuinely change from Scene 0 to 1.
            final int[] smallDeltas = new int[] {-16, -24, -32, 72};
            for (final int delta : smallDeltas) {
                mActivity
                        .getScenario()
                        .onActivity(activity ->
                                ((AbstractAdapterView<?, ?>) fgRef.get()).scrollForInput(delta));
                awaitFrames(stageRef.get(), 2);
            }
            mActivity
                    .getScenario()
                    .onActivity(activity ->
                            ((AbstractAdapterView<?, ?>) fgRef.get()).scrollForInput(-500));
            awaitFrames(stageRef.get(), 3);
            awaitActiveState(stageRef.get(), true, 3000L);
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[1],
                    FG_BADGE_COLOR);

            // Switch to ONE_SCENE and cut Scene 1 -> Scene 2 reusing the exact convertView;
            // real SurfaceFlinger background pixels must update cleanly from Scene 1 to Scene 2.
            final AtomicReference<View> oneSceneChildBefore = new AtomicReference<>();
            mActivity
                    .getScenario()
                    .onActivity(activity ->
                            stageRef.get()
                                    .setOptions(
                                            new ParallaxOptions.Builder()
                                                    .presentation(
                                                            ParallaxOptions.Presentation.ONE_SCENE)
                                                    .build()));
            awaitFrames(stageRef.get(), 3);
            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        assertEquals(1, bgRef.get().getChildCount());
                        oneSceneChildBefore.set(bgRef.get().getChildAt(0));
                        assertNotNull(oneSceneChildBefore.get());
                    });
            awaitActiveState(stageRef.get(), true, 3000L);
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[1],
                    FG_BADGE_COLOR);

            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        ((AbstractAdapterView<?, ?>) fgRef.get()).scrollForInput(-500);
                        assertEquals(1, bgRef.get().getChildCount());
                        assertSame(oneSceneChildBefore.get(), bgRef.get().getChildAt(0));
                    });
            awaitFrames(stageRef.get(), 3);
            awaitActiveState(stageRef.get(), true, 3000L);
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[2],
                    FG_BADGE_COLOR);

            // Restore STRIP and return to Scene 0 before testing toggle off/on/teardown.
            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        stageRef.get().setOptions(ParallaxOptions.DEFAULT);
                        ((AbstractAdapterView<?, ?>) fgRef.get()).scrollForInput(500);
                        ((AbstractAdapterView<?, ?>) fgRef.get()).scrollForInput(500);
                    });
            awaitFrames(stageRef.get(), 3);

            // Toggle off -> on -> off cleanly with zero leaks and global cap returning to 0.
            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final ParallaxView stage = stageRef.get();
                        stage.setHardwareBackgroundPlaneEnabled(false);
                        assertFalse(stage.isHardwareBackgroundPlaneEnabled());
                        assertFalse(stage.isHardwareBackgroundPlaneActive());
                        assertEquals(2, stage.getChildCount());
                        assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
                    });
            awaitFrames(stageRef.get(), 2);
            // Canvas fallback produces identical composited pixels after disabling hardware plane.
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[0],
                    FG_BADGE_COLOR);

            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final ParallaxView stage = stageRef.get();
                        stage.setHardwareBackgroundPlaneEnabled(true);
                        assertTrue(stage.isHardwareBackgroundPlaneEnabled());
                    });
            awaitFrames(stageRef.get(), 4);
            awaitActiveState(stageRef.get(), true, 3000L);

            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final ParallaxView stage = stageRef.get();
                        stage.setHardwareBackgroundPlaneEnabled(false);
                        activity.content().removeView(stage);
                        assertFalse(stage.isHardwareBackgroundPlaneActive());
                        assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
                    });
            instrumentation.waitForIdleSync();
            assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
        }
    }

    @Test
    public void parallaxViewReducedMotionScaleZeroFallsBackToCanvasAndRecovers() throws Exception {
        Assume.assumeTrue(
                "Requires Android 14 (API 34+)",
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE);

        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final AtomicReference<ParallaxView> stageRef = new AtomicReference<>();

        try (final AnimatorScaleScope scaleScope = AnimatorScaleScope.capture(instrumentation)) {
            scaleScope.setScale(1f);
            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final ParallaxView stage = new ParallaxView(activity);
                        final ListView<ColoredRows> background = new ListView<>(activity);
                        final ListView<ColoredRows> foreground = new ListView<>(activity);
                        background.setBackgroundColor(Color.rgb(20, 40, 80));
                        background.setAdapter(new ColoredRows(6, 420, BG_SCENE_COLORS, false));
                        foreground.setAdapter(
                                new ColoredRows(6, 500, new int[] {FG_BADGE_COLOR}, true));
                        stage.addView(background);
                        stage.addView(foreground);
                        activity.content()
                                .addView(
                                        stage,
                                        new FrameLayout.LayoutParams(
                                                STAGE_WIDTH, STAGE_HEIGHT, Gravity.CENTER));
                        stage.setHardwareBackgroundPlaneEnabled(true);
                        stageRef.set(stage);
                    });
            instrumentation.waitForIdleSync();
            awaitFrames(stageRef.get(), 4);
            awaitActiveState(stageRef.get(), true, 3000L);
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[0],
                    FG_BADGE_COLOR);

            // Switch to reduced motion (scale = 0): plane falls back cleanly to Canvas while
            // rendering identical composited pixels and releasing global slot back to 0.
            scaleScope.setScale(0f);
            awaitFrames(stageRef.get(), 3);
            awaitActiveState(stageRef.get(), false, 3000L);
            assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[0],
                    FG_BADGE_COLOR);

            // Restore motion (scale = 1): plane recovers and re-activates cleanly.
            scaleScope.setScale(1f);
            awaitFrames(stageRef.get(), 4);
            awaitActiveState(stageRef.get(), true, 3000L);
            assertCompositedPixels(
                    instrumentation.getUiAutomation(),
                    stageRef.get(),
                    BG_SCENE_COLORS[0],
                    FG_BADGE_COLOR);

            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final ParallaxView stage = stageRef.get();
                        stage.setHardwareBackgroundPlaneEnabled(false);
                        activity.content().removeView(stage);
                        assertFalse(stage.isHardwareBackgroundPlaneActive());
                        assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
                    });
            instrumentation.waitForIdleSync();
            assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
        }
    }

    @Test
    public void recyclerParallaxViewHardwarePlaneParityAndThreadChecks() throws Exception {
        Assume.assumeTrue(
                "Requires Android 14 (API 34+)",
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE);

        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final AtomicReference<RecyclerParallaxView> stageRef = new AtomicReference<>();
        final AtomicReference<ListView<ColoredRows>> bgRef = new AtomicReference<>();
        final AtomicReference<RecyclerView> rvRef = new AtomicReference<>();

        try (final AnimatorScaleScope scaleScope = AnimatorScaleScope.capture(instrumentation)) {
            scaleScope.setScale(1f);
            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final RecyclerParallaxView stage = new RecyclerParallaxView(activity);
                        final ListView<ColoredRows> background = new ListView<>(activity);
                        background.setBackgroundColor(Color.rgb(30, 30, 30));
                        background.setAdapter(
                                new ColoredRows(
                                        10, 400, new int[] {Color.rgb(70, 140, 90)}, false));

                        final RecyclerView recycler = new RecyclerView(activity);
                        final PatternLayoutManager layout =
                                new PatternLayoutManager(
                                        RecyclerView.VERTICAL,
                                        0,
                                        1,
                                        Collections.singletonList(
                                                new GridPatternGroupDefinition(
                                                        true,
                                                        Collections.singletonList(
                                                                new GridPatternItemDefinition(
                                                                        0, 0, 1, 1)))));
                        recycler.setLayoutManager(layout);
                        recycler.setItemAnimator(null);
                        recycler.setAdapter(new TransparentCards(10));

                        stage.setPlanes(background, recycler);
                        stage.setHardwareBackgroundPlaneEnabled(true);
                        activity.content()
                                .addView(
                                        stage,
                                        new FrameLayout.LayoutParams(
                                                STAGE_WIDTH, STAGE_HEIGHT, Gravity.CENTER));
                        assertSame(background, stage.getChildAt(0));
                        assertSame(recycler, stage.getChildAt(1));
                        assertTrue(stage.isHardwareBackgroundPlaneEnabled());

                        stageRef.set(stage);
                        bgRef.set(background);
                        rvRef.set(recycler);
                    });
            instrumentation.waitForIdleSync();
            awaitFrames(stageRef.get(), 4);

            awaitActiveState(stageRef.get(), true, 3000L);

            // Verify worker-thread checkThread() enforcement on all 3 RecyclerParallaxView methods.
            assertThrowsIllegalStateOnWorkerThread(
                    () -> stageRef.get().setHardwareBackgroundPlaneEnabled(false));
            assertThrowsIllegalStateOnWorkerThread(
                    () -> stageRef.get().isHardwareBackgroundPlaneEnabled());
            assertThrowsIllegalStateOnWorkerThread(
                    () -> stageRef.get().isHardwareBackgroundPlaneActive());

            // Scroll RecyclerView foreground and verify setPlanes() preserves surface host.
            mActivity.getScenario().onActivity(activity -> rvRef.get().scrollBy(0, 60));
            awaitFrames(stageRef.get(), 3);

            mActivity
                    .getScenario()
                    .onActivity(activity -> {
                        final RecyclerParallaxView stage = stageRef.get();
                        stage.setPlanes(bgRef.get(), rvRef.get());
                        assertSame(bgRef.get(), stage.getChildAt(0));
                        assertSame(rvRef.get(), stage.getChildAt(1));
                        stage.setHardwareBackgroundPlaneEnabled(false);
                        activity.content().removeView(stage);
                        assertFalse(stage.isHardwareBackgroundPlaneActive());
                        assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
                    });
            instrumentation.waitForIdleSync();
            assertEquals(0, HardwareParallaxPlane.activePlaneCountForTest());
        }
    }

    private static void assertThrowsIllegalStateOnWorkerThread(final Runnable action)
            throws InterruptedException {
        final AtomicReference<Throwable> workerError = new AtomicReference<>();
        final Thread worker =
                new Thread(() -> {
                    try {
                        action.run();
                    } catch (final Throwable t) {
                        workerError.set(t);
                    }
                });
        worker.start();
        worker.join(3000L);
        assertNotNull("Expected IllegalStateException on worker thread", workerError.get());
        assertTrue(
                "Expected IllegalStateException, got " + workerError.get(),
                workerError.get() instanceof IllegalStateException);
    }

    private void awaitActiveState(
            final ParallaxStage stage, final boolean expected, final long timeoutMs)
            throws InterruptedException {
        final long deadline = SystemClock.uptimeMillis() + timeoutMs;
        final AtomicBoolean current = new AtomicBoolean(!expected);
        while (SystemClock.uptimeMillis() < deadline) {
            mActivity
                    .getScenario()
                    .onActivity(activity -> current.set(stage.isHardwareBackgroundPlaneActive()));
            if (current.get() == expected) {
                return;
            }
            awaitFrames(stage, 1);
        }
        assertEquals(
                "Expected hardware background plane active=" + expected, expected, current.get());
    }

    private void awaitFrames(final View view, final int count) throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        mActivity
                .getScenario()
                .onActivity(activity -> {
                    final FrameTicker ticker = new FrameTicker(view, count, latch);
                    view.invalidate();
                    view.postOnAnimation(ticker);
                });
        assertTrue("Timed out awaiting " + count + " frames", latch.await(5, TimeUnit.SECONDS));
    }

    private void assertCompositedPixels(
            final UiAutomation uiAutomation,
            final View stage,
            final int expectedBgColor,
            final int expectedFgBadgeColor) {
        final int[] location = new int[2];
        mActivity.getScenario().onActivity(activity -> stage.getLocationOnScreen(location));
        final int bgX = location[0] + 25;
        final int bgY = location[1] + 25;
        final int fgX = location[0] + STAGE_WIDTH / 2;
        final int fgY = location[1] + STAGE_HEIGHT / 2;

        final long deadline = SystemClock.uptimeMillis() + 3000L;
        int lastBgPixel = 0;
        int lastFgPixel = 0;
        while (SystemClock.uptimeMillis() < deadline) {
            final Bitmap screenshot = uiAutomation.takeScreenshot();
            assertNotNull(screenshot);
            try {
                lastBgPixel = screenshot.getPixel(bgX, bgY);
                lastFgPixel = screenshot.getPixel(fgX, fgY);
                if (colorsClose(lastBgPixel, expectedBgColor)
                        && colorsClose(lastFgPixel, expectedFgBadgeColor)) {
                    return;
                }
            } finally {
                screenshot.recycle();
            }
            SystemClock.sleep(32L);
        }
        throw new AssertionError(
                "Composited pixels did not match: bg=0x"
                        + Integer.toHexString(lastBgPixel)
                        + " (expected 0x"
                        + Integer.toHexString(expectedBgColor)
                        + "), fg=0x"
                        + Integer.toHexString(lastFgPixel)
                        + " (expected 0x"
                        + Integer.toHexString(expectedFgBadgeColor)
                        + ")");
    }

    private static boolean colorsClose(final int actual, final int expected) {
        return Math.abs(Color.red(actual) - Color.red(expected)) <= 4
                && Math.abs(Color.green(actual) - Color.green(expected)) <= 4
                && Math.abs(Color.blue(actual) - Color.blue(expected)) <= 4;
    }

    private static final class FrameTicker implements Runnable {
        private final View mView;
        private int mRemaining;
        private final CountDownLatch mLatch;

        FrameTicker(final View view, final int count, final CountDownLatch latch) {
            mView = view;
            mRemaining = count;
            mLatch = latch;
        }

        @Override
        public void run() {
            if (--mRemaining <= 0) {
                mLatch.countDown();
            } else {
                mView.postOnAnimation(this);
            }
        }
    }

    /**
     * Self-contained scope that sets {@code settings put global animator_duration_scale}, awaits
     * propagation to both {@link Settings.Global} and {@link ValueAnimator#areAnimatorsEnabled()},
     * and unconditionally restores the original setting on {@link #close()}.
     */
    private static final class AnimatorScaleScope implements AutoCloseable {
        private static final long SYNC_TIMEOUT_MS = 8_000L;
        private static final long POLL_INTERVAL_MS = 20L;
        private static final float SCALE_EPSILON = 0.001f;

        private final UiAutomation mUiAutomation;
        private final ContentResolver mResolver;
        private final String mOriginalRaw;

        private AnimatorScaleScope(
                final UiAutomation uiAutomation,
                final ContentResolver resolver,
                final String originalRaw) {
            mUiAutomation = uiAutomation;
            mResolver = resolver;
            mOriginalRaw = originalRaw;
        }

        static AnimatorScaleScope capture(final Instrumentation instrumentation)
                throws IOException {
            final UiAutomation uiAutomation = instrumentation.getUiAutomation();
            final ContentResolver resolver =
                    instrumentation.getTargetContext().getContentResolver();
            final String originalRaw =
                    runShellCommand(uiAutomation, "settings get global animator_duration_scale")
                            .trim();
            return new AnimatorScaleScope(uiAutomation, resolver, originalRaw);
        }

        void setScale(final float scale) throws IOException {
            final String value = scale <= 0f ? "0" : Float.toString(scale);
            runShellCommand(mUiAutomation, "settings put global animator_duration_scale " + value);
            awaitScale(scale);
        }

        @Override
        public void close() throws IOException {
            if (mOriginalRaw.isEmpty() || "null".equalsIgnoreCase(mOriginalRaw)) {
                runShellCommand(mUiAutomation, "settings delete global animator_duration_scale");
                awaitScale(1f);
                return;
            }
            runShellCommand(
                    mUiAutomation, "settings put global animator_duration_scale " + mOriginalRaw);
            final float expected;
            try {
                expected = Float.parseFloat(mOriginalRaw);
            } catch (final NumberFormatException ignored) {
                return;
            }
            awaitScale(expected);
        }

        private void awaitScale(final float expected) {
            final long deadline = SystemClock.uptimeMillis() + SYNC_TIMEOUT_MS;
            final boolean expectEnabled = expected > 0f;
            float actual =
                    Settings.Global.getFloat(
                            mResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            while ((Math.abs(actual - expected) > SCALE_EPSILON
                            || !animatorsEnabledMatches(expectEnabled))
                    && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(POLL_INTERVAL_MS);
                actual =
                        Settings.Global.getFloat(
                                mResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            }
            assertEquals(
                    "Timed out waiting for animator_duration_scale == " + expected,
                    expected,
                    actual,
                    SCALE_EPSILON);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                assertEquals(
                        "Timed out waiting for ValueAnimator.areAnimatorsEnabled() == "
                                + expectEnabled,
                        expectEnabled,
                        ValueAnimator.areAnimatorsEnabled());
            }
        }

        private static boolean animatorsEnabledMatches(final boolean expected) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                return ValueAnimator.areAnimatorsEnabled() == expected;
            }
            return true;
        }

        private static String runShellCommand(final UiAutomation uiAutomation, final String command)
                throws IOException {
            final ParcelFileDescriptor descriptor = uiAutomation.executeShellCommand(command);
            assertNotNull("Shell command failed to return descriptor: " + command, descriptor);
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[256];
            try (final InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(descriptor)) {
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    if (read > 0) {
                        out.write(buffer, 0, read);
                    }
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final class ColoredRows extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mHeight;
        private final int[] mColors;
        private final boolean mCenteredBadgeOnly;

        ColoredRows(
                final int count,
                final int height,
                final int[] colors,
                final boolean centeredBadgeOnly) {
            mCount = count;
            mHeight = height;
            mColors = colors;
            mCenteredBadgeOnly = centeredBadgeOnly;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mHeight;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final int color = mColors[position % mColors.length];
            final StripedView view =
                    convertView instanceof StripedView
                            ? (StripedView) convertView
                            : new StripedView(parent.getContext(), color, mCenteredBadgeOnly);
            view.setColor(color);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return view;
        }
    }

    private static final class StripedView extends View {
        private final Paint mPaint = new Paint();
        private final boolean mCenteredBadgeOnly;

        StripedView(final Context context, final int color, final boolean centeredBadgeOnly) {
            super(context);
            mPaint.setColor(color);
            mCenteredBadgeOnly = centeredBadgeOnly;
        }

        void setColor(final int color) {
            if (mPaint.getColor() != color) {
                mPaint.setColor(color);
                invalidate();
            }
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            if (Color.alpha(mPaint.getColor()) == 0) {
                return;
            }
            if (mCenteredBadgeOnly) {
                final float cx = getWidth() * 0.5f;
                final float cy = getHeight() * 0.5f;
                canvas.drawRect(cx - 50f, cy - 50f, cx + 50f, cy + 50f, mPaint);
            } else {
                canvas.drawRect(0f, 0f, getWidth(), getHeight(), mPaint);
            }
        }
    }

    private static final class CardHolder extends RecyclerView.ViewHolder {
        CardHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class TransparentCards extends RecyclerView.Adapter<CardHolder> {
        private final int mCount;

        TransparentCards(final int count) {
            mCount = count;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public CardHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View card = new View(parent.getContext());
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 300));
            return new CardHolder(card);
        }

        @Override
        public void onBindViewHolder(final CardHolder holder, final int position) {}
    }
}
