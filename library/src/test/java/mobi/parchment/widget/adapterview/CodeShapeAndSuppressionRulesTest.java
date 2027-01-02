// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Pure-JVM code-shape and suppression law tests with exact zero-drift shrinking legacy ledgers.
 *
 * <p>Enforces:
 *
 * <ul>
 *   <li>No new oversized production source files ({@code > 1,000} lines) across {@code :library}
 *       and all other production modules, and exact shrinking counts for existing oversized files.
 *   <li>Zero new Java lambdas ({@code ->}), method references ({@code ::}), or anonymous inner
 *       classes in {@code library/src/main/java} (per {@code CONTRIBUTING.md}).
 *   <li>Exact suppression counts ({@code @Suppress} / {@code @SuppressWarnings}) across all audited
 *       main modules including {@code :layout-compiler} and {@code :lint}.
 *   <li>Zero {@code DeprecationLevel.HIDDEN} compatibility shims in Kotlin modules.
 * </ul>
 */
public final class CodeShapeAndSuppressionRulesTest {

    private static final int MAX_PRODUCTION_FILE_LINES = 1_000;

    private static final Pattern JAVA_LAMBDA_PATTERN = Pattern.compile("->");
    private static final Pattern JAVA_METHOD_REF_PATTERN = Pattern.compile("::");
    private static final Pattern JAVA_ANONYMOUS_CLASS_PATTERN =
            Pattern.compile("\\bnew\\s+[A-Z][\\w.<>?,\\s]*\\([^;{}]*\\)\\s*\\{");
    private static final Pattern SUPPRESS_PATTERN =
            Pattern.compile("@Suppress(?:Warnings)?\\s*\\([^)]*\\)");
    private static final Pattern HIDDEN_SHIM_PATTERN = Pattern.compile("DeprecationLevel\\.HIDDEN");

    private static final List<String> NON_LIBRARY_PRODUCTION_MODULES =
            Collections.unmodifiableList(
                    Arrays.asList(
                            "recyclerview/src/main/java",
                            "adpf/src/main/java",
                            "compose/src/main/java",
                            "compose-native/src/main/java",
                            "coroutines/src/main/java",
                            "sample/src/main/java",
                            "examples/compose/showcase/src/main/java",
                            "layout-compiler/src/main/java",
                            "lint/src/main/java"));

    private static final List<String> SUPPRESSION_AUDITED_MODULES =
            Collections.unmodifiableList(
                    Arrays.asList(
                            "library/src/main/java",
                            "recyclerview/src/main/java",
                            "adpf/src/main/java",
                            "compose/src/main/java",
                            "compose-native/src/main/java",
                            "coroutines/src/main/java",
                            "sample/src/main/java",
                            "examples/compose/showcase/src/main/java",
                            "layout-compiler/src/main/java",
                            "lint/src/main/java"));

    /** Only the two remaining legacy host files in {@code :library} can exceed 1,000 LOC. */
    private static final Map<String, Integer> LEGACY_OVERSIZED_LIBRARY_FILES =
            buildLegacyOversizedFilesLedger();

    /** Zero non-library production files may exceed 1,000 LOC going forward. */
    private static final Map<String, Integer> LEGACY_OVERSIZED_NON_LIBRARY_FILES =
            Collections.emptyMap();

    /** Exact per-file counts for remaining production suppressions. */
    private static final Map<String, Integer> LEGACY_SUPPRESSIONS = buildLegacySuppressionLedger();

    /** Zero hidden compatibility shims are permitted going forward. */
    private static final Map<String, Integer> LEGACY_HIDDEN_SHIMS = Collections.emptyMap();

    @Test
    public void libraryFilesRespectThousandLineCeiling() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File librarySrc = new File(repoRoot, "library/src/main/java");
        final List<File> javaFiles = new ArrayList<File>();
        PackageBoundaryAndCorePurityRulesTest.collectSources(librarySrc, ".java", javaFiles);

        final Map<String, Integer> oversized = new TreeMap<String, Integer>();
        for (int index = 0; index < javaFiles.size(); index++) {
            final File file = javaFiles.get(index);
            final int lineCount = countLines(PackageBoundaryAndCorePurityRulesTest.readUtf8(file));
            if (lineCount > MAX_PRODUCTION_FILE_LINES) {
                oversized.put(
                        PackageBoundaryAndCorePurityRulesTest.relativize(repoRoot, file),
                        Integer.valueOf(lineCount));
            }
        }
        PackageBoundaryAndCorePurityRulesTest.assertExactLedger(
                "Oversized (> "
                        + MAX_PRODUCTION_FILE_LINES
                        + " LOC) files in :library drifted from exact ledger",
                oversized,
                LEGACY_OVERSIZED_LIBRARY_FILES);
    }

    @Test
    public void nonLibraryProductionFilesRespectThousandLineCeiling() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final Map<String, Integer> oversized = new TreeMap<String, Integer>();

        for (int moduleIndex = 0;
                moduleIndex < NON_LIBRARY_PRODUCTION_MODULES.size();
                moduleIndex++) {
            final String moduleRelPath = NON_LIBRARY_PRODUCTION_MODULES.get(moduleIndex);
            final File srcRoot = new File(repoRoot, moduleRelPath);
            assertTrue("Expected production source root: " + moduleRelPath, srcRoot.isDirectory());
            final List<File> files = new ArrayList<File>();
            PackageBoundaryAndCorePurityRulesTest.collectSources(srcRoot, ".java", files);
            PackageBoundaryAndCorePurityRulesTest.collectSources(srcRoot, ".kt", files);
            for (int fileIndex = 0; fileIndex < files.size(); fileIndex++) {
                final File file = files.get(fileIndex);
                final int lineCount =
                        countLines(PackageBoundaryAndCorePurityRulesTest.readUtf8(file));
                if (lineCount > MAX_PRODUCTION_FILE_LINES) {
                    oversized.put(
                            PackageBoundaryAndCorePurityRulesTest.relativize(repoRoot, file),
                            Integer.valueOf(lineCount));
                }
            }
        }

        PackageBoundaryAndCorePurityRulesTest.assertExactLedger(
                "Oversized (> "
                        + MAX_PRODUCTION_FILE_LINES
                        + " LOC) files in non-library production modules drifted from exact ledger",
                oversized,
                LEGACY_OVERSIZED_NON_LIBRARY_FILES);
    }

    @Test
    public void libraryMainJavaAddsNoNewLambdasMethodRefsOrAnonymousClasses() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File librarySrc = new File(repoRoot, "library/src/main/java");
        final List<File> javaFiles = new ArrayList<File>();
        PackageBoundaryAndCorePurityRulesTest.collectSources(librarySrc, ".java", javaFiles);

        final Map<String, Integer> actualLambdas = new TreeMap<String, Integer>();
        final Map<String, Integer> actualMethodRefs = new TreeMap<String, Integer>();
        final Map<String, Integer> actualAnonymous = new TreeMap<String, Integer>();

        for (int index = 0; index < javaFiles.size(); index++) {
            final File file = javaFiles.get(index);
            final String relPath = PackageBoundaryAndCorePurityRulesTest.relativize(repoRoot, file);
            final String stripped =
                    BaselineProfileFreshnessTest.stripCommentsAndStrings(
                            PackageBoundaryAndCorePurityRulesTest.readUtf8(file));

            final int lambdas =
                    PackageBoundaryAndCorePurityRulesTest.countMatches(
                            JAVA_LAMBDA_PATTERN, stripped);
            if (lambdas > 0) {
                actualLambdas.put(relPath, Integer.valueOf(lambdas));
            }
            final int methodRefs =
                    PackageBoundaryAndCorePurityRulesTest.countMatches(
                            JAVA_METHOD_REF_PATTERN, stripped);
            if (methodRefs > 0) {
                actualMethodRefs.put(relPath, Integer.valueOf(methodRefs));
            }
            final int anonymous =
                    PackageBoundaryAndCorePurityRulesTest.countMatches(
                            JAVA_ANONYMOUS_CLASS_PATTERN, stripped);
            if (anonymous > 0) {
                actualAnonymous.put(relPath, Integer.valueOf(anonymous));
            }
        }

        PackageBoundaryAndCorePurityRulesTest.assertExactLedger(
                "New Java lambdas (->) forbidden in library/src/main/java",
                actualLambdas,
                Collections.emptyMap());
        PackageBoundaryAndCorePurityRulesTest.assertExactLedger(
                "New Java method references (::) forbidden in library/src/main/java",
                actualMethodRefs,
                Collections.emptyMap());
        PackageBoundaryAndCorePurityRulesTest.assertExactLedger(
                "New anonymous inner classes forbidden in library/src/main/java",
                actualAnonymous,
                Collections.emptyMap());
    }

    @Test
    public void mainModulesAddNoNewSuppressOrSuppressWarningsAnnotations() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final Map<String, Integer> actualSuppressions = new TreeMap<String, Integer>();

        for (int moduleIndex = 0; moduleIndex < SUPPRESSION_AUDITED_MODULES.size(); moduleIndex++) {
            final File srcRoot = new File(repoRoot, SUPPRESSION_AUDITED_MODULES.get(moduleIndex));
            if (!srcRoot.isDirectory()) {
                continue;
            }
            final List<File> files = new ArrayList<File>();
            PackageBoundaryAndCorePurityRulesTest.collectSources(srcRoot, ".java", files);
            PackageBoundaryAndCorePurityRulesTest.collectSources(srcRoot, ".kt", files);
            for (int fileIndex = 0; fileIndex < files.size(); fileIndex++) {
                final File file = files.get(fileIndex);
                final String raw = PackageBoundaryAndCorePurityRulesTest.readUtf8(file);
                final int count =
                        PackageBoundaryAndCorePurityRulesTest.countMatches(SUPPRESS_PATTERN, raw);
                if (count > 0) {
                    actualSuppressions.put(
                            PackageBoundaryAndCorePurityRulesTest.relativize(repoRoot, file),
                            Integer.valueOf(count));
                }
            }
        }

        PackageBoundaryAndCorePurityRulesTest.assertExactLedger(
                "@Suppress / @SuppressWarnings in main modules drifted from exact ledger",
                actualSuppressions,
                LEGACY_SUPPRESSIONS);
    }

    @Test
    public void kotlinModulesAddNoNewHiddenDeprecationShims() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final Map<String, Integer> actualShims = new TreeMap<String, Integer>();
        final String[] kotlinRoots =
                new String[] {
                    "compose/src/main/java",
                    "compose-native/src/main/java",
                    "coroutines/src/main/java",
                    "examples/compose/showcase/src/main/java"
                };

        for (int rootIndex = 0; rootIndex < kotlinRoots.length; rootIndex++) {
            final File srcRoot = new File(repoRoot, kotlinRoots[rootIndex]);
            if (!srcRoot.isDirectory()) {
                continue;
            }
            final List<File> files = new ArrayList<File>();
            PackageBoundaryAndCorePurityRulesTest.collectSources(srcRoot, ".kt", files);
            for (int fileIndex = 0; fileIndex < files.size(); fileIndex++) {
                final File file = files.get(fileIndex);
                final String stripped =
                        BaselineProfileFreshnessTest.stripCommentsAndStrings(
                                PackageBoundaryAndCorePurityRulesTest.readUtf8(file));
                final int count =
                        PackageBoundaryAndCorePurityRulesTest.countMatches(
                                HIDDEN_SHIM_PATTERN, stripped);
                if (count > 0) {
                    actualShims.put(
                            PackageBoundaryAndCorePurityRulesTest.relativize(repoRoot, file),
                            Integer.valueOf(count));
                }
            }
        }

        PackageBoundaryAndCorePurityRulesTest.assertExactLedger(
                "DeprecationLevel.HIDDEN shims forbidden in Kotlin modules",
                actualShims,
                LEGACY_HIDDEN_SHIMS);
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

    private static Map<String, Integer> buildLegacyOversizedFilesLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/AbstractAdapterView.java",
                2672);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/LayoutManager.java", 2825);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Integer> buildLegacySuppressionLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewGestureDetector.java",
                2);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/CheckedItems.java", 1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CollectionAccessibility.java",
                2);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/ChapterAccessibility.java",
                1);
        map.put(
                "recyclerview/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/PatternLayoutManager.java",
                1);
        map.put("compose/src/main/java/mobi/parchment/compose/CarouselStyle.kt", 1);
        map.put("compose/src/main/java/mobi/parchment/compose/ParchmentDensity.kt", 1);
        map.put("compose/src/main/java/mobi/parchment/compose/ParchmentHostController.kt", 1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentHapticDetents.kt",
                2);
        return Collections.unmodifiableMap(map);
    }
}
