// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Intent;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowLog;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
public final class PhaseProbeTest {
    @Test
    public void eachStyledJumpRecordsDestinationAndBindDeltasForBothEngines() throws Exception {
        for (final String engine : new String[] {"parchment", "recycler"}) {
            final List<JSONArray> ordinals = new ArrayList<>();
            final JSONObject result = run(engine, "jump", true, ordinals, -1);
            assertThat(ordinals).hasSize(16);
            int binds = 0;
            for (int i = 0; i < 16; i++) {
                final JSONArray jump = ordinals.get(i);
                assertThat(jump.getInt(0)).isEqualTo(i);
                assertThat(jump.getInt(1)).isEqualTo((i % 2 == 0 ? 900 : 60) * Cards.UNIT);
                binds += jump.getInt(2);
                assertThat(jump.getLong(5)).isPositive();
            }
            assertThat(binds).isEqualTo(result.getInt("binds"));
            assertThat(result.getInt("visible_accessible_cards")).isEqualTo(3);
        }
    }

    @Test
    public void payloadUpdatesUseTheSameContentOnlyBinderForBothEngines() throws Exception {
        for (final String engine : new String[] {"parchment", "recycler"}) {
            final JSONObject result = run(engine, "payloadChange", false, new ArrayList<>(), -1);
            assertThat(result.getInt("updates")).isEqualTo(24);
            assertThat(result.getInt("payload_binds")).isEqualTo(24);
            assertThat(result.getInt("binds")).isZero();
        }
    }

    @Test
    public void bothEnginesRetainSixLayoutsAcrossRevisitsWithIdenticalRenderedOutput()
            throws Exception {
        String reference = null;
        for (final String engine : new String[] {"parchment", "recycler"}) {
            for (final int capacity : new int[] {0, 6}) {
                final JSONObject result = run(engine, "jump", true, new ArrayList<>(), capacity);
                final int binds = result.getInt("binds");
                assertThat(result.getInt("layout_cache_builds"))
                        .isEqualTo(capacity == 0 ? binds : 6);
                assertThat(result.getInt("layout_cache_hits"))
                        .isEqualTo(capacity == 0 ? 0 : binds - 6);
                assertThat(result.getInt("layout_cache_size")).isEqualTo(capacity);
                final String pixels = result.getString("visible_card_pixels_sha256");
                if (reference == null) reference = pixels;
                assertThat(pixels).isEqualTo(reference);
                assertThat(result.getInt("visible_accessible_cards")).isEqualTo(3);
            }
        }
    }

    private static JSONObject run(
            final String engine,
            final String workload,
            final boolean pattern,
            final List<JSONArray> ordinals,
            final int capacity)
            throws Exception {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), BenchmarkActivity.class);
        intent.putExtra("engine", engine)
                .putExtra("workload", workload)
                .putExtra("pattern", pattern)
                .putExtra("phase_probe", true)
                .putExtra("styled", pattern)
                .putExtra("token", "test");
        if (capacity >= 0) intent.putExtra("layout_cache", capacity);
        ShadowLog.clear();
        Robolectric.buildActivity(BenchmarkActivity.class, intent).setup().visible();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
        for (final ShadowLog.LogItem item : ShadowLog.getLogsForTag("ParchmentBench")) {
            final String marker = "PHASE test ordinal ";
            if (item.msg.startsWith(marker))
                ordinals.add(new JSONArray(item.msg.substring(marker.length())));
            if (item.msg.startsWith("RESULT test ")) return new JSONObject(item.msg.substring(12));
            if (item.throwable != null) throw new AssertionError(item.msg, item.throwable);
        }
        throw new AssertionError("Missing result for " + engine + " " + workload);
    }
}
