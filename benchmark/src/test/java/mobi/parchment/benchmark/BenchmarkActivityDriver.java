// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.HandlerThread;
import android.os.Looper;
import java.time.Duration;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

final class BenchmarkActivityDriver {
    private BenchmarkActivityDriver() {}

    static void run(final Intent intent) throws InterruptedException {
        try (ActivityController<BenchmarkActivity> controller =
                Robolectric.buildActivity(BenchmarkActivity.class, intent).setup().visible()) {
            final BenchmarkActivity activity = controller.get();
            final FrameSamples frames = ReflectionHelpers.getField(activity, "mFrames");
            final HandlerThread worker = ReflectionHelpers.getField(frames, "mThread");
            advanceToLastFrame(activity);
            // The main clock is virtual. Give the real listener time to exit before
            // advancing past the report timeout.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
            worker.join(5000L);
            assertThat(worker.isAlive()).isFalse();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.mInputDone.getCount()).isZero();
        }
    }

    static void advanceToLastFrame(final BenchmarkActivity activity) {
        for (int i = 0; i < 300; i++) {
            if ((long) ReflectionHelpers.getField(activity, "mEnd") != 0L) return;
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        throw new AssertionError("Benchmark did not reach its last frame");
    }
}
