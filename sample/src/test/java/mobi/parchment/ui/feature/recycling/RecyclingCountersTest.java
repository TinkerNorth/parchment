// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.recycling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class RecyclingCountersTest {

    @Test
    public void countersAccumulateBeforeDetachAndBecomeSafeNoOpsAfterDetach() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final View page =
                    LayoutInflater.from(activity).inflate(R.layout.activity_recycling, null, false);
            activity.setContentView(page);
            final RecyclingCounters counters = new RecyclingCounters(page);

            assertThat(counters.created()).isEqualTo(1);
            counters.reused();
            assertThat(counters.bound()).isEqualTo(2);
            counters.prepared();
            counters.unbound();
            counters.released();
            // Redundant changed() while already pending coalesces cleanly.
            counters.changed();

            shadowOf(Looper.getMainLooper()).idle();
            assertThat(page.<TextView>findViewById(R.id.recycling_created).getText().toString())
                    .contains("1");
            assertThat(page.<TextView>findViewById(R.id.recycling_reused).getText().toString())
                    .contains("1");
            assertThat(page.<TextView>findViewById(R.id.recycling_binds).getText().toString())
                    .contains("2");

            // After detach, every counter callback and direct run() is a safe no-op.
            counters.detach();
            assertThat(counters.created()).isZero();
            counters.reused();
            assertThat(counters.bound()).isZero();
            counters.prepared();
            counters.unbound();
            counters.released();
            counters.changed();
            counters.run();

            assertThat(page.<TextView>findViewById(R.id.recycling_created).getText().toString())
                    .contains("1");
        }
    }
}
