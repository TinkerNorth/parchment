// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Pure-JVM executable architecture laws enforcing package acyclicity (Tarjan SCC), core engine
 * purity, parent-to-child boundary discipline, downcast limits, and {@code :compose-native}
 * split-package / internal-DAG rules.
 *
 * <p>Every legacy violation is pinned in an explicit shrinking ledger: any PR that introduces a new
 * violation or increases a file's legacy count fails immediately, while Waves B1–C3 burn every
 * ledger entry to zero.
 */
public final class PackageBoundaryAndCorePurityRulesTest {

    private static final Pattern PACKAGE_PATTERN =
            Pattern.compile("^\\s*package\\s+([\\w.]+)", Pattern.MULTILINE);
    private static final Pattern IMPORT_PATTERN =
            Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+)", Pattern.MULTILINE);
    private static final Pattern ABSTRACT_ADAPTER_VIEW_DOWNCAST =
            Pattern.compile("\\(\\s*AbstractAdapterView\\b");
    private static final Pattern COMPOSE_CONTROLLER_DOWNCAST =
            Pattern.compile("\\b(?:as\\??|is)\\s+\\w*Controller\\b");

    /** Shrinking ledger: 7 legacy `:library` packages currently in 1 SCC (burn to 0 in Wave B5). */
    private static final Set<String> LEGACY_LIBRARY_CYCLE_PACKAGES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.widget.adapterview",
                                    "mobi.parchment.widget.adapterview.gridpatternview",
                                    "mobi.parchment.widget.adapterview.gridview",
                                    "mobi.parchment.widget.adapterview.listview",
                                    "mobi.parchment.widget.adapterview.masonrygridview",
                                    "mobi.parchment.widget.adapterview.pageinterval",
                                    "mobi.parchment.widget.adapterview.snapposition")));

    /**
     * Shrinking ledger: 26 legacy parent-to-child subpackage imports across 15 `:library` files
     * (burn to 0 across Waves B2–B5; `snapposition`/`pageinterval` frozen 3.1.0 seam isolated).
     */
    private static final Map<String, Integer> LEGACY_LIBRARY_PARENT_TO_CHILD_EDGES =
            buildLegacyParentChildLedger();

    /**
     * Shrinking ledger: 49 legacy `AbstractAdapterView` downcasts outside `AbstractAdapterView`
     * across 14 `:library` files (burn to 0 across Waves B2–B4).
     */
    private static final Map<String, Integer> LEGACY_LIBRARY_DOWNCASTS =
            buildLegacyLibraryDowncastLedger();

    /**
     * Shrinking ledger: 8 legacy `:compose-native` split-package files in `widget.adapterview*`
     * (burn to 0 in Wave C1 via Topology Y `mobi.parchment.engine.*`).
     */
    private static final Set<String> LEGACY_COMPOSE_NATIVE_SPLIT_FILES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/CarouselSurface.kt",
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/ParallaxBridge.kt",
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/ScrollPhysicsSurface.kt",
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/SpatialLayoutBridge.kt",
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/PatternViewportBridge.kt",
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/gridview/GridSpanSurface.kt",
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/listview/ExtentRunParams.kt",
                                    "compose-native/src/main/java/mobi/parchment/widget/adapterview/listview/ListExtentSurface.kt")));

    /**
     * Shrinking ledger: 11 legacy `:compose-native` `*Controller` type downcasts across 5 files
     * (burn to 0 in Wave C1 via `IndexedExtentSource`/`CarouselPageSource`).
     */
    private static final Map<String, Integer> LEGACY_COMPOSE_NATIVE_CONTROLLER_DOWNCASTS =
            buildLegacyComposeDowncastLedger();

    private static final String ENGINE_PACKAGE_PREFIX = "mobi.parchment.engine";
    private static final String COMPOSE_INTERNAL_PREFIX = "mobi.parchment.compose.lazy.internal.";

    @Test
    public void libraryPackageGraphHasNoNewCyclesOrParentToChildImports() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File librarySrc = new File(repoRoot, "library/src/main/java");
        final List<File> javaFiles = new ArrayList<File>();
        collectSources(librarySrc, ".java", javaFiles);

        final Map<String, Set<String>> packageGraph = new TreeMap<String, Set<String>>();
        final Map<String, Integer> actualParentToChild = new TreeMap<String, Integer>();

        for (int index = 0; index < javaFiles.size(); index++) {
            final File file = javaFiles.get(index);
            final String relPath = relativize(repoRoot, file);
            final String stripped =
                    BaselineProfileFreshnessTest.stripCommentsAndStrings(readUtf8(file));
            final String pkg = extractPackage(stripped, relPath);
            ensureNode(packageGraph, pkg);

            final Matcher imports = IMPORT_PATTERN.matcher(stripped);
            while (imports.find()) {
                final String imported = imports.group(1);
                if (!imported.startsWith("mobi.parchment.")) {
                    continue;
                }
                final String targetPkg = extractTargetPackage(imported);
                if (targetPkg.isEmpty() || targetPkg.equals(pkg)) {
                    continue;
                }
                packageGraph.get(pkg).add(targetPkg);
                if (targetPkg.startsWith(pkg + ".")) {
                    increment(actualParentToChild, relPath);
                }
            }
        }

        // Tarjan SCC analysis over internal :library packages.
        final List<List<String>> sccs = computeTarjanSccs(packageGraph);
        final List<String> illegalCyclePackages = new ArrayList<String>();
        for (int index = 0; index < sccs.size(); index++) {
            final List<String> scc = sccs.get(index);
            if (scc.size() <= 1) {
                continue;
            }
            for (int pkgIndex = 0; pkgIndex < scc.size(); pkgIndex++) {
                final String cyclePkg = scc.get(pkgIndex);
                if (!LEGACY_LIBRARY_CYCLE_PACKAGES.contains(cyclePkg)) {
                    illegalCyclePackages.add(cyclePkg + " (in SCC " + scc + ")");
                }
            }
        }
        assertTrue(
                "New package cycle detected in :library:\n"
                        + String.join("\n", illegalCyclePackages),
                illegalCyclePackages.isEmpty());

        assertWithinLedger(
                "New or increased parent->child subpackage imports in :library",
                actualParentToChild,
                LEGACY_LIBRARY_PARENT_TO_CHILD_EDGES);
    }

    @Test
    public void libraryHasNoNewAbstractAdapterViewDowncasts() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File librarySrc = new File(repoRoot, "library/src/main/java");
        final List<File> javaFiles = new ArrayList<File>();
        collectSources(librarySrc, ".java", javaFiles);

        final Map<String, Integer> actualDowncasts = new TreeMap<String, Integer>();
        for (int index = 0; index < javaFiles.size(); index++) {
            final File file = javaFiles.get(index);
            final String relPath = relativize(repoRoot, file);
            if (relPath.endsWith("/AbstractAdapterView.java")) {
                continue;
            }
            final String stripped =
                    BaselineProfileFreshnessTest.stripCommentsAndStrings(readUtf8(file));
            final int count = countMatches(ABSTRACT_ADAPTER_VIEW_DOWNCAST, stripped);
            if (count > 0) {
                actualDowncasts.put(relPath, Integer.valueOf(count));
            }
        }
        assertWithinLedger(
                "New or increased AbstractAdapterView downcasts in :library",
                actualDowncasts,
                LEGACY_LIBRARY_DOWNCASTS);
    }

    @Test
    public void libraryEnginePackageRemainsStrictlyPureJvm() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File engineDir = new File(repoRoot, "library/src/main/java/mobi/parchment/engine");
        if (!engineDir.isDirectory()) {
            return;
        }
        final List<File> javaFiles = new ArrayList<File>();
        collectSources(engineDir, ".java", javaFiles);

        final List<String> violations = new ArrayList<String>();
        for (int index = 0; index < javaFiles.size(); index++) {
            final File file = javaFiles.get(index);
            final String relPath = relativize(repoRoot, file);
            final String stripped =
                    BaselineProfileFreshnessTest.stripCommentsAndStrings(readUtf8(file));
            final String pkg = extractPackage(stripped, relPath);
            if (!pkg.equals(ENGINE_PACKAGE_PREFIX)
                    && !pkg.startsWith(ENGINE_PACKAGE_PREFIX + ".")) {
                violations.add(relPath + " has unexpected package " + pkg);
            }
            final Matcher imports = IMPORT_PATTERN.matcher(stripped);
            while (imports.find()) {
                final String imported = imports.group(1);
                if (imported.startsWith("android.")) {
                    violations.add(relPath + " imports Android framework type: " + imported);
                } else if (imported.startsWith("androidx.")
                        && !imported.startsWith("androidx.annotation.")) {
                    violations.add(relPath + " imports non-annotation AndroidX type: " + imported);
                }
            }
        }
        assertTrue(
                "mobi.parchment.engine.* must remain 100% pure-JVM:\n"
                        + String.join("\n", violations),
                violations.isEmpty());
    }

    @Test
    public void composeNativeEnforcesSplitPackageLedgerControllerDowncastsAndInternalDag()
            throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File composeNativeSrc = new File(repoRoot, "compose-native/src/main/java");
        final List<File> kotlinFiles = new ArrayList<File>();
        collectSources(composeNativeSrc, ".kt", kotlinFiles);

        final List<String> newSplitFiles = new ArrayList<String>();
        final Map<String, Integer> actualDowncasts = new TreeMap<String, Integer>();
        final List<String> dagViolations = new ArrayList<String>();

        for (int index = 0; index < kotlinFiles.size(); index++) {
            final File file = kotlinFiles.get(index);
            final String relPath = relativize(repoRoot, file);
            final String stripped =
                    BaselineProfileFreshnessTest.stripCommentsAndStrings(readUtf8(file));
            final String pkg = extractPackage(stripped, relPath);

            if (!"mobi.parchment.compose.lazy".equals(pkg)
                    && !pkg.startsWith(COMPOSE_INTERNAL_PREFIX)) {
                if (!LEGACY_COMPOSE_NATIVE_SPLIT_FILES.contains(relPath)) {
                    newSplitFiles.add(relPath + " (package " + pkg + ")");
                }
            }

            final int downcasts = countMatches(COMPOSE_CONTROLLER_DOWNCAST, stripped);
            if (downcasts > 0) {
                actualDowncasts.put(relPath, Integer.valueOf(downcasts));
            }

            if (pkg.startsWith(COMPOSE_INTERNAL_PREFIX)) {
                final String layer = pkg.substring(COMPOSE_INTERNAL_PREFIX.length());
                final Matcher imports = IMPORT_PATTERN.matcher(stripped);
                while (imports.find()) {
                    final String imported = imports.group(1);
                    if (!imported.startsWith(COMPOSE_INTERNAL_PREFIX)) {
                        continue;
                    }
                    final String targetPkg = kotlinImportPackage(imported);
                    if (!targetPkg.startsWith(COMPOSE_INTERNAL_PREFIX)) {
                        continue;
                    }
                    final String targetLayer =
                            targetPkg.substring(COMPOSE_INTERNAL_PREFIX.length());
                    if (!isAllowedComposeInternalEdge(layer, targetLayer)) {
                        dagViolations.add(
                                relPath
                                        + ": forbidden internal edge "
                                        + layer
                                        + " -> "
                                        + targetLayer);
                    }
                }
            }
        }

        assertTrue(
                "New split-package file in :compose-native:\n" + String.join("\n", newSplitFiles),
                newSplitFiles.isEmpty());
        assertWithinLedger(
                "New or increased *Controller downcasts in :compose-native",
                actualDowncasts,
                LEGACY_COMPOSE_NATIVE_CONTROLLER_DOWNCASTS);
        assertTrue(
                "Forbidden :compose-native internal layer edges (allowed: core <- focus <-"
                        + " {layout, motion, interactions}):\n"
                        + String.join("\n", dagViolations),
                dagViolations.isEmpty());
    }

    @Test
    public void kotlinMembersRespectTheDeclaringPackageAndForbiddenEdgesRemainVisible() {
        final String focus = COMPOSE_INTERNAL_PREFIX + "focus";
        assertEquals(focus, kotlinImportPackage(focus + ".parchmentItemFocusAndSemantics"));
        assertEquals(focus, kotlinImportPackage(focus + ".FocusNav.move"));
        assertEquals(focus, kotlinImportPackage(focus + "."));
        final String nested = kotlinImportPackage(focus + ".other.member");
        assertEquals(focus + ".other", nested);
        assertFalse(
                isAllowedComposeInternalEdge(
                        "layout", nested.substring(COMPOSE_INTERNAL_PREFIX.length())));
        assertFalse(isAllowedComposeInternalEdge("core", "focus"));
        assertFalse(isAllowedComposeInternalEdge("motion", "layout"));
    }

    private static String kotlinImportPackage(final String imported) {
        // A Kotlin import can name a lowercase top-level function or property. The pattern
        // also leaves a trailing period for a wildcard, so drop the final identifier first.
        return extractTargetPackage(imported.substring(0, imported.lastIndexOf('.')));
    }

    private static boolean isAllowedComposeInternalEdge(
            final String fromLayer, final String toLayer) {
        if (fromLayer.equals(toLayer)) {
            return true;
        }
        if ("core".equals(fromLayer)) {
            return false;
        }
        if ("focus".equals(fromLayer)) {
            return "core".equals(toLayer);
        }
        if ("layout".equals(fromLayer)
                || "motion".equals(fromLayer)
                || "interactions".equals(fromLayer)) {
            return "core".equals(toLayer) || "focus".equals(toLayer);
        }
        return false;
    }

    private static Map<String, Integer> buildLegacyParentChildLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/AbstractAdapterView.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewManager.java",
                2);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/CellDivider.java", 2);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/GridPinchZoomController.java",
                2);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/LayoutManager.java", 5);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/LayoutManagerBridge.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/MaskedCarouselLayout.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/MasonryLayoutManager.java",
                1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/PatternDividers.java", 1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/RowMeasurement.java", 1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/ScrollDirectionManager.java",
                1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/SectionAdapter.java", 2);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/SnapAlignment.java", 3);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/SpatialLayoutManager.java",
                1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/TailFollow.java", 2);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Integer> buildLegacyLibraryDowncastLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/AdapterAnimator.java", 1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/AsyncPoolWarmer.java", 1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CardDeckTouchController.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CardTransformPresets.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/ChildTouchGestureListener.java",
                2);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/CollectionEdgeEffectFactory.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/FocusKeylineController.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/HardwareParallaxPlane.java",
                1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/ItemAccessibilityDelegate.java",
                4);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/LayoutManager.java", 25);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/ParallaxStage.java", 8);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/PassiveWindow.java", 1);
        map.put(
                "library/src/main/java/mobi/parchment/widget/adapterview/ScrollDirectionManager.java",
                1);
        map.put("library/src/main/java/mobi/parchment/widget/adapterview/TailFollow.java", 1);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Integer> buildLegacyComposeDowncastLedger() {
        final Map<String, Integer> map = new TreeMap<String, Integer>();
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentAutoPlayController.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPageIndicator.kt",
                1);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPlaybackFocus.kt",
                6);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSnapFlingBehavior.kt",
                2);
        map.put(
                "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSnapPhysicsSupport.kt",
                1);
        return Collections.unmodifiableMap(map);
    }

    static void assertWithinLedger(
            final String title,
            final Map<String, Integer> actual,
            final Map<String, Integer> ledger) {
        final List<String> regressions = new ArrayList<String>();
        for (final Map.Entry<String, Integer> entry : actual.entrySet()) {
            final String key = entry.getKey();
            final int actualCount = entry.getValue().intValue();
            final Integer allowed = ledger.get(key);
            final int maxAllowed = allowed != null ? allowed.intValue() : 0;
            if (actualCount > maxAllowed) {
                regressions.add(key + ": actual=" + actualCount + ", maxAllowed=" + maxAllowed);
            }
        }
        assertTrue(title + ":\n" + String.join("\n", regressions), regressions.isEmpty());
    }

    static List<List<String>> computeTarjanSccs(final Map<String, Set<String>> graph) {
        final TarjanState state = new TarjanState(graph);
        for (final String node : graph.keySet()) {
            if (!state.mIndices.containsKey(node)) {
                state.strongConnect(node);
            }
        }
        return state.mSccs;
    }

    private static final class TarjanState {
        private final Map<String, Set<String>> mGraph;
        private final Map<String, Integer> mIndices = new HashMap<String, Integer>();
        private final Map<String, Integer> mLowLink = new HashMap<String, Integer>();
        private final Deque<String> mStack = new ArrayDeque<String>();
        private final Set<String> mOnStack = new HashSet<String>();
        private final List<List<String>> mSccs = new ArrayList<List<String>>();
        private int mNextIndex;

        TarjanState(final Map<String, Set<String>> graph) {
            mGraph = graph;
        }

        void strongConnect(final String vertex) {
            final int vertexIndex = mNextIndex++;
            mIndices.put(vertex, Integer.valueOf(vertexIndex));
            mLowLink.put(vertex, Integer.valueOf(vertexIndex));
            mStack.push(vertex);
            mOnStack.add(vertex);

            final Set<String> neighbors = mGraph.get(vertex);
            if (neighbors != null) {
                for (final String target : neighbors) {
                    if (!mGraph.containsKey(target)) {
                        continue;
                    }
                    if (!mIndices.containsKey(target)) {
                        strongConnect(target);
                        final int merged =
                                Math.min(
                                        mLowLink.get(vertex).intValue(),
                                        mLowLink.get(target).intValue());
                        mLowLink.put(vertex, Integer.valueOf(merged));
                    } else if (mOnStack.contains(target)) {
                        final int merged =
                                Math.min(
                                        mLowLink.get(vertex).intValue(),
                                        mIndices.get(target).intValue());
                        mLowLink.put(vertex, Integer.valueOf(merged));
                    }
                }
            }

            if (mLowLink.get(vertex).intValue() == mIndices.get(vertex).intValue()) {
                final List<String> component = new ArrayList<String>();
                while (true) {
                    final String member = mStack.pop();
                    mOnStack.remove(member);
                    component.add(member);
                    if (member.equals(vertex)) {
                        break;
                    }
                }
                Collections.sort(component);
                mSccs.add(component);
            }
        }
    }

    static void collectSources(final File dir, final String suffix, final List<File> out) {
        final File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        Arrays.sort(entries);
        for (int index = 0; index < entries.length; index++) {
            final File entry = entries[index];
            if (entry.isDirectory()) {
                collectSources(entry, suffix, out);
            } else if (entry.getName().endsWith(suffix)) {
                out.add(entry);
            }
        }
    }

    static String relativize(final File repoRoot, final File file) {
        final Path relative = repoRoot.toPath().relativize(file.toPath());
        return relative.toString().replace(File.separatorChar, '/');
    }

    static String readUtf8(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String extractPackage(final String stripped, final String relPath) {
        final Matcher matcher = PACKAGE_PATTERN.matcher(stripped);
        assertTrue("Missing package declaration in " + relPath, matcher.find());
        return matcher.group(1);
    }

    private static String extractTargetPackage(final String imported) {
        final String[] parts = imported.split("\\.");
        final StringBuilder sb = new StringBuilder();
        for (int index = 0; index < parts.length; index++) {
            final String segment = parts[index];
            if (segment.isEmpty() || !Character.isLowerCase(segment.charAt(0))) {
                break;
            }
            if (sb.length() > 0) {
                sb.append('.');
            }
            sb.append(segment);
        }
        return sb.toString();
    }

    private static void ensureNode(final Map<String, Set<String>> graph, final String pkg) {
        if (!graph.containsKey(pkg)) {
            graph.put(pkg, new TreeSet<String>());
        }
    }

    private static void increment(final Map<String, Integer> counts, final String key) {
        final Integer existing = counts.get(key);
        counts.put(key, Integer.valueOf(existing != null ? existing.intValue() + 1 : 1));
    }

    static int countMatches(final Pattern pattern, final String text) {
        final Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }
}
