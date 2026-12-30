// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLog;

@RunWith(RobolectricTestRunner.class)
public final class TrialLogTest {
    @Test
    public void traceMarkersRetainOnlyPublicLabelsAndKnownStages() {
        ShadowLog.clear();
        final String id = "b20aaf03acf445d197ea30572dcc6533";
        assertThat(TrialLog.requireTrialId("a")).isEqualTo("a");
        assertThat(TrialLog.requireTrialId("A".repeat(80))).hasSize(80);
        TrialLog.failed(TrialLog.requireTrialId(id), TrialLog.Stage.SETUP);
        TrialLog.failed("trial.A_12-3", TrialLog.Stage.FRAME);
        TrialLog.failed(id, TrialLog.Stage.REPORT);
        TrialLog.failed(id, TrialLog.Stage.INJECT);
        assertThat(ShadowLog.getLogsForTag("ParchmentBench"))
                .extracting(item -> item.msg)
                .containsExactly(
                        "FAILED " + id + " setup",
                        "FAILED trial.A_12-3 frame",
                        "FAILED " + id + " report",
                        "FAILED " + id + " inject");
    }

    @Test
    public void malformedLabelsNeverReachTheFailureMarkerOrThrowable() {
        for (final String bad :
                new String[] {null, "", "é", " ", "trial\r", "abc\nRESULT x", "a".repeat(81)}) {
            ShadowLog.clear();
            assertThatThrownBy(() -> TrialLog.requireTrialId(bad))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Expected a public trial ID in the token extra");
            TrialLog.failed(bad, TrialLog.Stage.SETUP);
            assertThat(ShadowLog.getLogsForTag("ParchmentBench"))
                    .singleElement()
                    .satisfies(item -> {
                        assertThat(item.msg).isEqualTo("Rejected benchmark trial ID");
                        assertThat(item.throwable).isNull();
                    });
        }
    }
}
