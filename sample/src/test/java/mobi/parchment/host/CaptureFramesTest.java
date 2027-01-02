// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.View;
import android.widget.FrameLayout;
import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.PAUSED)
public final class CaptureFramesTest {
    @Rule public final TemporaryFolder mFolder = new TemporaryFolder();

    private final ExecutorService mWriter = Executors.newSingleThreadExecutor();
    private final Counter mSteps = new Counter();
    private CaptureFrames mFrames;

    @Before
    public void open() {
        mFrames = new CaptureFrames(mFolder.getRoot(), mWriter, mSteps);
    }

    @After
    public void close() {
        mFrames.close();
        mWriter.shutdown();
    }

    @Test
    public void overlappingAndClosedRequestsCannotRecycleABusyTarget() {
        final Bitmap original = mFrames.begin(8, 8);
        assertUnavailable();
        assertThat(original.isRecycled()).isFalse();
        mFrames.copied(PixelCopy.ERROR_SOURCE_INVALID);
        mFrames.close();
        assertUnavailable();
    }

    private void assertUnavailable() {
        try {
            mFrames.begin(12, 12);
            fail("Expected capture target to remain unavailable");
        } catch (final IllegalStateException expected) {
            assertThat(expected.getMessage()).contains("unavailable");
        }
    }

    @Test
    public void closeDuringPixelCopyDefersTeardownAndDropsTheLateFrame() {
        final Bitmap target = mFrames.begin(8, 8);
        mFrames.close();
        mFrames.close();
        assertThat(target.isRecycled()).isFalse();
        assertThat(mWriter.isShutdown()).isFalse();
        mFrames.copied(PixelCopy.SUCCESS);
        assertThat(target.isRecycled()).isTrue();
        assertThat(mWriter.isShutdown()).isTrue();
        assertThat(mSteps.mCount).isZero();
        assertThat(mFrames.frameCount()).isZero();
        assertThat(mFolder.getRoot().list()).isEmpty();
    }

    @Test
    public void closeBeforeWriteAcknowledgmentDrainsExactlyOneWriteAndStopsTheWalk()
            throws Exception {
        final Bitmap target = mFrames.begin(8, 8);
        mFrames.copied(PixelCopy.SUCCESS);
        mFrames.close();
        assertThat(target.isRecycled()).isFalse();
        drainWriter();
        assertThat(target.isRecycled()).isTrue();
        assertThat(mWriter.isShutdown()).isTrue();
        assertThat(mSteps.mCount).isZero();
        assertThat(new File(mFolder.getRoot(), "0000.jpg")).isFile();
    }

    @Test
    public void onlyCompletedWritesIncrementFrameNumbersAndTheTargetCanBeReused() throws Exception {
        final Bitmap original = mFrames.begin(8, 8);
        mFrames.copied(PixelCopy.ERROR_SOURCE_INVALID);
        assertThat(mSteps.mCount).isOne();
        assertThat(mFrames.frameCount()).isZero();
        assertThat(mFrames.begin(8, 8)).isSameAs(original);
        mFrames.copied(PixelCopy.SUCCESS);
        assertThat(mFrames.frameCount()).isZero();
        drainWriter();
        assertThat(mFrames.frameCount()).isOne();
        assertThat(mSteps.mCount).isEqualTo(2);
        final Bitmap resized = mFrames.begin(8, 12);
        assertThat(original.isRecycled()).isTrue();
        assertThat(resized.getHeight()).isEqualTo(12);
        mFrames.copied(PixelCopy.SUCCESS);
        drainWriter();
        assertThat(mFrames.frameCount()).isEqualTo(2);
        assertThat(mFolder.getRoot().list()).containsExactlyInAnyOrder("0000.jpg", "0001.jpg");
        mFrames.close();
        assertThat(resized.isRecycled()).isTrue();
        assertThat(mWriter.isShutdown()).isTrue();
    }

    @Test
    public void failedWriteDoesNotLeaveAGapOrBlockFurtherCaptures() throws Exception {
        mFolder.newFolder("0000.jpg");
        mFrames.begin(8, 8);
        mFrames.copied(PixelCopy.SUCCESS);
        drainWriter();
        assertThat(mFrames.frameCount()).isZero();
        assertThat(mSteps.mCount).isOne();
    }

    @Test
    public void hostUsesAnOrdinaryActivityAndWaitsOnlyForVisibleArtwork() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final FrameLayout stage = new FrameLayout(activity);
            final Artwork art = new Artwork(activity);
            stage.addView(art);
            assertThat(CaptureWalkHarness.areAllVisibleCoastImagesLoaded(stage)).isFalse();
            art.setVisibility(View.INVISIBLE);
            assertThat(CaptureWalkHarness.areAllVisibleCoastImagesLoaded(stage)).isTrue();
            art.setVisibility(View.VISIBLE);
            art.mLoaded = true;
            assertThat(CaptureWalkHarness.areAllVisibleCoastImagesLoaded(stage)).isTrue();
            activity.getIntent().putExtra(CaptureWalkHarness.EXTRA_HIDE_CHROME, true);
            assertThat(CaptureHooks.shouldHideChrome(activity)).isTrue();
            assertThat(CaptureHooks.attachSpatial(activity, stage, null, null, false)).isNull();
        }
    }

    @Test
    public void captureIdAndOutputDirRejectPathTraversalAndLogInjection() throws Exception {
        final File root = mFolder.getRoot();
        assertThat(CaptureWalkHarness.sanitizeCaptureId("scroll_01-a")).isEqualTo("scroll_01-a");
        assertThat(CaptureWalkHarness.sanitizeCaptureId("")).isNull();
        assertThat(CaptureWalkHarness.sanitizeCaptureId("../escape")).isNull();
        assertThat(CaptureWalkHarness.sanitizeCaptureId("nested/dir")).isNull();
        assertThat(CaptureWalkHarness.sanitizeCaptureId("nested\\dir")).isNull();
        assertThat(CaptureWalkHarness.sanitizeCaptureId("bad\nid")).isNull();
        assertThat(CaptureWalkHarness.sanitizeCaptureId("bad\rid")).isNull();

        final File resolved = CaptureWalkHarness.resolveOutputDir(root, "scroll_01-a");
        assertThat(resolved).isNotNull();
        assertThat(resolved.getCanonicalPath())
                .isEqualTo(new File(root.getCanonicalFile(), "scroll_01-a").getCanonicalPath());
        assertThat(CaptureWalkHarness.resolveOutputDir(null, "scroll_01-a")).isNull();
        assertThat(CaptureWalkHarness.resolveOutputDir(root, "")).isNull();
        assertThat(CaptureWalkHarness.resolveOutputDir(root, "../escape")).isNull();
        assertThat(CaptureWalkHarness.resolveOutputDir(root, "a/b")).isNull();
        assertThat(CaptureWalkHarness.resolveOutputDir(root, "a\\b")).isNull();
        assertThat(CaptureWalkHarness.resolveOutputDir(root, "bad\nid")).isNull();
    }

    @Test
    public void parsePositionsBoundsInputsAndScrollScheduleAvoidsIntOverflow() {
        assertThat(CaptureWalkHarness.parsePositions("0, 569, -120, 1138"))
                .containsExactly(0, 569, -120, 1138);
        assertThat(CaptureWalkHarness.parsePositions("100000001")).isEmpty();
        assertThat(CaptureWalkHarness.parsePositions("-100000001")).isEmpty();
        assertThat(CaptureWalkHarness.parsePositions(String.valueOf(Integer.MAX_VALUE))).isEmpty();
        assertThat(CaptureWalkHarness.parsePositions(String.valueOf(Integer.MIN_VALUE))).isEmpty();
        assertThat(CaptureWalkHarness.parsePositions("0, abc")).isEmpty();

        final List<CaptureWalkHarness.FrameAction> actions =
                CaptureWalkHarness.buildScrollSchedule(
                        new int[] {Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE}, 2, 0);
        // initHold = 1, plus 2 segments * 2 steps
        assertThat(actions).hasSize(5);
        assertThat(actions.get(0).mTargetOffset).isEqualTo(Integer.MIN_VALUE);
        assertThat(actions.get(1).mTargetOffset).isBetween(-1L, 0L);
        assertThat(actions.get(2).mTargetOffset).isEqualTo(Integer.MAX_VALUE);
        assertThat(actions.get(3).mTargetOffset).isBetween(-1L, 0L);
        assertThat(actions.get(4).mTargetOffset).isEqualTo(Integer.MIN_VALUE);
    }

    private void drainWriter() throws Exception {
        mWriter.submit(new Counter()).get(5, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class Counter implements Runnable {
        private int mCount;

        @Override
        public void run() {
            mCount++;
        }
    }

    private static final class Artwork extends View implements ArtworkReadiness {
        private boolean mLoaded;

        Artwork(final Activity activity) {
            super(activity);
        }

        @Override
        public boolean isArtworkLoaded() {
            return mLoaded;
        }
    }
}
