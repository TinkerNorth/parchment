// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ReleaseSuiteExportTest {
    private static final String OUTPUT_PROPERTY = "parchment.benchmark.suite.output";
    private static final String ITERATIONS_PROPERTY = "parchment.benchmark.suite.iterations";
    private static final int DEFAULT_EXPORT_ITERATIONS = 5;

    @Test
    public void exportHostJvmComparativeSuiteWhenOutputPathIsProvided()
            throws IOException, JSONException {
        final String outputPath = System.getProperty(OUTPUT_PROPERTY);
        if (outputPath == null || outputPath.isEmpty()) {
            final List<BenchmarkRecord> smoke =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                            ReleaseSuiteConfig.ContentProfile.FIXED,
                            ReleaseSuiteConfig.Direction.LTR,
                            1.0f,
                            ReleaseSuiteConfig.RunKind.WARM,
                            0);
            assertThat(smoke).hasSize(2);
            for (final BenchmarkRecord record : smoke) {
                assertThat(record.toJson().getString("environment")).isEqualTo("host-jvm");
            }
            return;
        }

        final String iterationsRaw = System.getProperty(ITERATIONS_PROPERTY);
        final int iterations =
                iterationsRaw == null || iterationsRaw.isEmpty()
                        ? DEFAULT_EXPORT_ITERATIONS
                        : Integer.parseInt(iterationsRaw);
        final List<BenchmarkRecord> records = new ArrayList<>();

        for (final ReleaseSuiteConfig.Workload workload : ReleaseSuiteConfig.Workload.values()) {
            for (final ReleaseSuiteConfig.RunKind runKind : ReleaseSuiteConfig.RunKind.values()) {
                for (int iteration = 0; iteration < iterations; iteration++) {
                    records.addAll(
                            ReleaseSuiteHarness.runCounterbalancedPair(
                                    workload,
                                    ReleaseSuiteConfig.ContentProfile.FIXED,
                                    ReleaseSuiteConfig.Direction.LTR,
                                    1.0f,
                                    runKind,
                                    iteration));
                }
            }
        }

        final AxisScenario[] axisScenarios = {
            new AxisScenario(
                    ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                    ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                    ReleaseSuiteConfig.Direction.LTR,
                    1.0f),
            new AxisScenario(
                    ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                    ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                    ReleaseSuiteConfig.Direction.RTL,
                    1.0f),
            new AxisScenario(
                    ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                    ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                    ReleaseSuiteConfig.Direction.LTR,
                    1.5f),
            new AxisScenario(
                    ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                    ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                    ReleaseSuiteConfig.Direction.LTR,
                    2.0f),
            new AxisScenario(
                    ReleaseSuiteConfig.Workload.PAGED_RELEASE,
                    ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                    ReleaseSuiteConfig.Direction.RTL,
                    1.0f),
            new AxisScenario(
                    ReleaseSuiteConfig.Workload.STICKY_HEADERS_MUTATION,
                    ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                    ReleaseSuiteConfig.Direction.LTR,
                    1.5f),
            new AxisScenario(
                    ReleaseSuiteConfig.Workload.VARIABLE_HEIGHT_JUMP,
                    ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                    ReleaseSuiteConfig.Direction.LTR,
                    2.0f)
        };

        for (final AxisScenario scenario : axisScenarios) {
            for (int iteration = 0; iteration < iterations; iteration++) {
                records.addAll(
                        ReleaseSuiteHarness.runCounterbalancedPair(
                                scenario.mWorkload,
                                scenario.mProfile,
                                scenario.mDirection,
                                scenario.mFontScale,
                                ReleaseSuiteConfig.RunKind.WARM,
                                iteration));
            }
        }

        final Path target = Paths.get(outputPath);
        final Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (final BufferedWriter writer =
                Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            for (final BenchmarkRecord record : records) {
                writer.write(record.toJson().toString());
                writer.newLine();
            }
        }
        assertThat(records).isNotEmpty();
    }

    private static final class AxisScenario {
        final ReleaseSuiteConfig.Workload mWorkload;
        final ReleaseSuiteConfig.ContentProfile mProfile;
        final ReleaseSuiteConfig.Direction mDirection;
        final float mFontScale;

        AxisScenario(
                final ReleaseSuiteConfig.Workload workload,
                final ReleaseSuiteConfig.ContentProfile profile,
                final ReleaseSuiteConfig.Direction direction,
                final float fontScale) {
            mWorkload = workload;
            mProfile = profile;
            mDirection = direction;
            mFontScale = fontScale;
        }
    }
}
