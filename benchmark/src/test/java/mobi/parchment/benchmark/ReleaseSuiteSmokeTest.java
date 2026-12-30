// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ReleaseSuiteSmokeTest {
    @Test
    public void warmDragReversalReportsParityInBothEngineOrders() throws JSONException {
        for (int iteration = 0; iteration < 2; iteration++) {
            final List<BenchmarkRecord> pair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                            ReleaseSuiteConfig.ContentProfile.FIXED,
                            ReleaseSuiteConfig.Direction.LTR,
                            1.0f,
                            ReleaseSuiteConfig.RunKind.WARM,
                            iteration);
            assertThat(pair).hasSize(2);
            for (int index = 0; index < pair.size(); index++) {
                final JSONObject row = pair.get(index).toJson();
                assertThat(row.getString("environment")).isEqualTo("host-jvm");
                assertThat(row.getString("engine"))
                        .isEqualTo(index == iteration ? "parchment" : "recycler");
                assertThat(row.getInt("orderIndex")).isEqualTo(index);
                assertThat(row.getInt("iteration")).isEqualTo(iteration);
                assertThat(row.getBoolean("geometryParity")).isTrue();
                assertThat(row.getBoolean("focusParity")).isTrue();
                assertThat(row.getBoolean("accessibilityParity")).isTrue();
                assertThat(row.getBoolean("settled")).isTrue();
            }
        }
    }
}
