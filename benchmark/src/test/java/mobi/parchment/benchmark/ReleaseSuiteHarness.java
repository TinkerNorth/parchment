// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;

final class ReleaseSuiteHarness {
    private ReleaseSuiteHarness() {}

    static BenchmarkRecord runCase(final ReleaseSuiteConfig config) {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            final Activity activity = controller.setup().visible().get();
            final FrameLayout container = new FrameLayout(activity);
            activity.setContentView(container);
            final SuiteFixtures.FrameDriver driver = new RobolectricFrameDriver();
            return ReleaseSuiteRunner.run(activity, container, config, driver, null, 0L, 0L);
        }
    }

    static List<BenchmarkRecord> runCounterbalancedPair(
            final ReleaseSuiteConfig.Workload workload,
            final ReleaseSuiteConfig.ContentProfile profile,
            final ReleaseSuiteConfig.Direction direction,
            final float fontScale,
            final ReleaseSuiteConfig.RunKind runKind,
            final int iteration) {
        final ReleaseSuiteConfig.Engine firstEngine =
                iteration % 2 == 0
                        ? ReleaseSuiteConfig.Engine.PARCHMENT
                        : ReleaseSuiteConfig.Engine.RECYCLER;
        final ReleaseSuiteConfig.Engine secondEngine =
                iteration % 2 == 0
                        ? ReleaseSuiteConfig.Engine.RECYCLER
                        : ReleaseSuiteConfig.Engine.PARCHMENT;
        final List<BenchmarkRecord> pair = new ArrayList<>(2);
        final ReleaseSuiteConfig firstConfig =
                ReleaseSuiteConfig.builder(workload, firstEngine)
                        .contentProfile(profile)
                        .direction(direction)
                        .fontScale(fontScale)
                        .runKind(runKind)
                        .iteration(iteration)
                        .orderIndex(0)
                        .build();
        final ReleaseSuiteConfig secondConfig =
                ReleaseSuiteConfig.builder(workload, secondEngine)
                        .contentProfile(profile)
                        .direction(direction)
                        .fontScale(fontScale)
                        .runKind(runKind)
                        .iteration(iteration)
                        .orderIndex(1)
                        .build();
        pair.add(runCase(firstConfig));
        pair.add(runCase(secondConfig));
        return pair;
    }

    private static final class RobolectricFrameDriver implements SuiteFixtures.FrameDriver {
        @Override
        public void advanceFrameMillis(final long millis) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
        }
    }
}
