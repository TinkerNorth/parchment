// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/**
 * Pure-JVM code-shape law guarding the {@code :benchmark} module against workload and scenario
 * monoliths.
 */
public final class BenchmarkArchitectureRulesTest {
    private static final int MAX_BENCHMARK_SOURCE_LINES = 700;

    private static final String[] AUDITED_SOURCE_ROOTS = {
        "benchmark/src/main/java", "benchmark/src/phase14/java"
    };

    @Test
    public void benchmarkMainAndPhase14JavaFilesStayWithinLineCeiling() throws IOException {
        final File repoRoot = resolveRepoRoot();
        final List<String> violations = new ArrayList<String>();
        for (final String relativeRoot : AUDITED_SOURCE_ROOTS) {
            final File sourceRoot = new File(repoRoot, relativeRoot);
            assertTrue("Missing benchmark source root: " + relativeRoot, sourceRoot.isDirectory());
            final List<File> javaFiles = new ArrayList<File>();
            collectJavaFiles(sourceRoot, javaFiles);
            assertFalse("No Java sources found in " + relativeRoot, javaFiles.isEmpty());
            for (final File file : javaFiles) {
                final int lines = countLines(readUtf8(file));
                if (lines > MAX_BENCHMARK_SOURCE_LINES) {
                    violations.add(
                            relativize(repoRoot, file)
                                    + ": "
                                    + lines
                                    + " lines (max "
                                    + MAX_BENCHMARK_SOURCE_LINES
                                    + ")");
                }
            }
        }
        assertTrue(
                "Oversized (> "
                        + MAX_BENCHMARK_SOURCE_LINES
                        + " LOC) files in :benchmark:\n"
                        + String.join("\n", violations),
                violations.isEmpty());
    }

    private static File resolveRepoRoot() {
        File cursor = new File(".").getAbsoluteFile();
        while (cursor != null) {
            if (new File(cursor, "settings.gradle.kts").isFile()
                    && new File(cursor, "benchmark").isDirectory()) {
                return cursor;
            }
            cursor = cursor.getParentFile();
        }
        throw new AssertionError("Could not locate repository root from working directory");
    }

    private static void collectJavaFiles(final File dir, final List<File> out) {
        final File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        Arrays.sort(entries);
        for (final File entry : entries) {
            if (entry.isDirectory()) {
                collectJavaFiles(entry, out);
            } else if (entry.getName().endsWith(".java")) {
                out.add(entry);
            }
        }
    }

    private static String readUtf8(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String relativize(final File repoRoot, final File file) {
        final Path relative = repoRoot.toPath().relativize(file.toPath());
        return relative.toString().replace(File.separatorChar, '/');
    }

    private static int countLines(final String content) {
        if (content.isEmpty()) {
            return 0;
        }
        int lines = 1;
        for (int index = 0; index < content.length(); index++) {
            if (content.charAt(index) == '\n') {
                lines++;
            }
        }
        if (content.charAt(content.length() - 1) == '\n') {
            lines--;
        }
        return lines;
    }
}
