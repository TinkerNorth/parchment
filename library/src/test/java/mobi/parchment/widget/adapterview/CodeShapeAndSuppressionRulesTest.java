// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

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
 * Pure-JVM code-shape and suppression law tests with explicit shrinking legacy ledgers.
 *
 * <p>Enforces:
 *
 * <ul>
 *   <li>No new oversized {@code :library} Java source files ({@code > 1,000} lines) and no growth
 *       in existing legacy oversized files.
 *   <li>Zero new Java lambdas ({@code ->}), method references ({@code ::}), or anonymous inner
 *       classes in {@code library/src/main/java} (per {@code CONTRIBUTING.md}).
 *   <li>Zero new {@code @Suppress} / {@code @SuppressWarnings} annotations across main Android
 *       modules.
 *   <li>Zero new {@code DeprecationLevel.HIDDEN} compatibility shims in {@code :compose} and {@code
 *       :compose-native}.
 * </ul>
 */
public final class CodeShapeAndSuppressionRulesTest {

    private static final int MAX_LIBRARY_FILE_LINES = 1_000;

    private static final Pattern JAVA_LAMBDA_PATTERN = Pattern.compile("->");
    private static final Pattern JAVA_METHOD_REF_PATTERN = Pattern.compile("::");
    private static final Pattern JAVA_ANONYMOUS_CLASS_PATTERN =
            Pattern.compile("\\bnew\\s+[A-Z][\\w.<>?,\\s]*\\([^;{}]*\\)\\s*\\{");
    private static final Pattern SUPPRESS_PATTERN =
            Pattern.compile("@Suppress(?:Warnings)?\\s*\\([^)]*\\)");
    private static final Pattern HIDDEN_SHIM_PATTERN = Pattern.compile("DeprecationLevel\\.HIDDEN");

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
                            "examples/compose/showcase/src/main/java"));

    /** Shrinking ledger: 18 legacy `:library` files over 1,000 LOC (burn to 0 in Wave B). */
    private static final Map<String, Integer> LEGACY_OVERSIZED_LIBRARY_FILES =
            buildLegacyOversizedFilesLedger();

    /** Shrinking ledger: 7 lambdas (`->`) in 2 `:library` files (burn to 0 in Wave B1/B4). */
    private static final Map<String, Integer> LEGACY_LIBRARY_LAMBDAS =
            buildLegacyLibraryLambdaLedger();

    /** Shrinking ledger: 5 method refs (`::`) in 4 `:library` files (burn to 0 in Wave B1/B4). */
    private static final Map<String, Integer> LEGACY_LIBRARY_METHOD_REFS =
            buildLegacyLibraryMethodRefLedger();

    /** Shrinking ledger: 3 anonymous classes in 3 `:library` files (burn to 0 in Wave B1/B2). */
    private static final Map<String, Integer> LEGACY_LIBRARY_ANONYMOUS_CLASSES =
            buildLegacyLibraryAnonymousClassLedger();

    /** Shrinking ledger: 23 `@Suppress` / `@SuppressWarnings` across 18 main files. */
    private static final Map<String, Integer> LEGACY_SUPPRESSIONS = buildLegacySuppressionLedger();

    /**
     * Shrinking ledger: 17 `DeprecationLevel.HIDDEN` shims across `:compose` & `:compose-native`.
     */
    private static final Map<String, Integer> LEGACY_HIDDEN_SHIMS = buildLegacyHiddenShimLedger();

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
            if (lineCount > MAX_LIBRARY_FILE_LINES) {
                oversized.put(
                        PackageBoundaryAndCorePurityRulesTest.relativize(repoRoot, file),
                        Integer.valueOf(lineCount));
            }
        }
        PackageBoundaryAndCorePurityRulesTest.assertWithinLedger(
                "New or expanded oversized (> "
                        + MAX_LIBRARY_FILE_LINES
                        + " LOC) files in :library",
                oversized,
                LEGACY_OVERSIZED_LIBRARY_FILES);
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

        PackageBoundaryAndCorePurityRulesTest.assertWithinLedger(
                "New Java lambdas (->) forbidden in library/src/main/java",
                actualLambdas,
                LEGACY_LIBRARY_LAMBDAS);
        PackageBoundaryAndCorePurityRulesTest.assertWithinLedger(
                "New Java method references (::) forbidden in library/src/main/java",
                actualMethodRefs,
                LEGACY_LIBRARY_METHOD_REFS);
        PackageBoundaryAndCorePurityRulesTest.assertWithinLedger(
                "New anonymous inner classes forbidden in library/src/main/java",
                actualAnonymous,
                LEGACY_LIBRARY_ANONYMOUS_CLASSES);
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

        PackageBoundaryAndCorePurityRulesTest.assertWithinLedger(
                "New or increased @Suppress / @SuppressWarnings in main modules",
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

        PackageBoundaryAndCorePurityRulesTest.assertWithinLedger(
                "New or increased DeprecationLevel.HIDDEN shims", actualShims, LEGACY_HIDDEN_SHIMS);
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
                8513);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/AdapterAnimator.java",
                1068);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewManager.java",
                4063);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CardDeckTouchController.java",
                2341);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CardTransformPresets.java",
                1377);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CarouselAutoPlayController.java",
                1273);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CarouselIndicatorView.java",
                1120);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/GridPinchZoomController.java",
                1097);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/HardwareParallaxPlane.java",
                2127);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/LayoutManager.java", 8845);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/MaskedCarouselLayout.java",
                1288);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/ParallaxProjection.java",
                1082);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/ParallaxStage.java", 1487);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/ScrollTrajectoryPredictor.java",
                1090);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/SectionAdapter.java",
                1360);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/WorkingRangeTracker.java",
                1357);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/GridPatternLayoutManager.java",
                2239);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/listview/ExtentSumTree.java",
                1724);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Integer> buildLegacyLibraryLambdaLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/HardwareParallaxPlane.java",
                6);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/ThermalGovernor.java", 1);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Integer> buildLegacyLibraryMethodRefLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/HardwareParallaxPlane.java",
                2);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/ParallaxStage.java", 1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/ScrollAnimator.java", 1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/ThermalGovernor.java", 1);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Integer> buildLegacyLibraryAnonymousClassLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/LayoutManagerState.java",
                1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/ThermalGovernor.java", 1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/listview/ItemExtentIndex.java",
                1);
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
        map.put("compose/src/main/java/mobi/parchment/compose/CarouselStyle.kt", 2);
        map.put("compose/src/main/java/mobi/parchment/compose/HostControllerBridge.kt", 1);
        map.put("compose/src/main/java/mobi/parchment/compose/ParchmentDensity.kt", 1);
        map.put("compose/src/main/java/mobi/parchment/compose/ParchmentHostController.kt", 1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCardDeck.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentHapticDetents.kt",
                2);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPlaybackFocus.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSectionScrubber.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSemantics.kt",
                1);
        map.put("sample/src/main/java/mobi/parchment/AtlasPair.java", 1);
        map.put(
                "examples/compose/showcase/src/main/java/mobi/parchment/showcase/PhotoLibraryScreen.kt",
                1);
        map.put(
                "examples/compose/showcase/src/main/java/mobi/parchment/showcase/ShowcaseActivity.kt",
                1);
        map.put(
                "examples/compose/showcase/src/main/java/mobi/parchment/showcase/SpatialGalleryScreen.kt",
                2);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Integer> buildLegacyHiddenShimLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put("compose/src/main/java/mobi/parchment/compose/CarouselStyle.kt", 4);
        map.put("compose/src/main/java/mobi/parchment/compose/ParchmentDensity.kt", 2);
        map.put("compose/src/main/java/mobi/parchment/compose/ParchmentItemCallbacks.kt", 1);
        map.put("compose/src/main/java/mobi/parchment/compose/ParchmentShelf.kt", 1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCardDeck.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCarousel.kt",
                1);
        map.put("compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentGrid.kt", 1);
        map.put("compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentList.kt", 1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentMasonryGrid.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentCarouselItemScope.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentHapticDetents.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPlaybackFocus.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSpatialMotionPolicy.kt",
                1);
        return Collections.unmodifiableMap(map);
    }
}
