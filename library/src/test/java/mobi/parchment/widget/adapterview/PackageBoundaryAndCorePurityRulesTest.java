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
 * <p>Trace every implementation dependency. The public 3.1.0 hierarchy and strategy contracts have
 * a separate identity check, so no whole package or implementation file is exempt.
 */
public final class PackageBoundaryAndCorePurityRulesTest {

    private static final Pattern PACKAGE_PATTERN =
            Pattern.compile("^\\s*package\\s+([\\w.]+)", Pattern.MULTILINE);
    private static final Pattern IMPORT_PATTERN =
            Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+)", Pattern.MULTILINE);
    private static final Pattern ENGINE_PLATFORM_REFERENCE =
            Pattern.compile(
                    "\\b(?:android\\.|androidx\\.(?!annotation\\.)|mobi\\.parchment\\.(?!engine\\b))[\\w.]+");
    private static final Pattern LIBRARY_REFERENCE =
            Pattern.compile("\\bmobi\\.parchment\\.[\\w.]+");
    private static final Pattern ABSTRACT_ADAPTER_VIEW_DOWNCAST =
            Pattern.compile(
                    "\\(\\s*(?:mobi\\.parchment\\.widget\\.adapterview\\.)?AbstractAdapterView"
                            + "\\s*(?:<[^(){};]+>)?\\s*\\)");
    private static final Pattern COMPOSE_CONTROLLER_DOWNCAST =
            Pattern.compile("\\b(?:as\\??|is)\\s+\\w*Controller\\b");

    private static final String VIEW_PACKAGE = "mobi.parchment.widget.adapterview";

    // The 3.1.0 public class hierarchy and snap/page protocols cross the parent package.
    // Exclude only the exact type in its declaring file. Other imports in that file and all
    // edges in the implementation graph still participate in the cycle check.
    private static boolean isPublishedContract(
            final String pkg, final String filename, final String imported) {
        if (!VIEW_PACKAGE.equals(pkg) || !imported.startsWith(VIEW_PACKAGE + ".")) return false;
        final String type = imported.substring(VIEW_PACKAGE.length() + 1);
        switch (filename) {
            case "SectionAdapter.java":
                return type.equals("listview.FixedItemExtentProvider")
                        || type.equals("listview.ItemExtentProvider");
            case "MasonryLayoutManager.java":
                return type.equals("masonrygridview.MasonryItemAspectRatios");
            case "SpatialLayoutManager.java":
                // The published Masonry and Justified layouts both extend ListLayoutManager.
                return type.equals("listview.ListLayoutManager");
            case "SnapStrategyFactory.java":
                return type.equals("snapposition.SnapPositionInterface")
                        || type.equals("snapposition.SnapPositionSelector")
                        || type.equals("snapposition.ScrollWithinContentSnapPosition")
                        || type.equals("pageinterval.PageIntervalInterface")
                        || type.equals("pageinterval.PageIntervalSelector");
            default:
                return false;
        }
    }

    private static final String ENGINE_PACKAGE_PREFIX = "mobi.parchment.engine";
    private static final String COMPOSE_INTERNAL_PREFIX = "mobi.parchment.compose.lazy.internal.";
    private static final Pattern ENGINE_TYPE_IDENTIFIER =
            Pattern.compile("\\b[A-Z][A-Za-z0-9_]*\\b");

    /** Zero non-trivial intra-package SCCs are permitted in {@code mobi.parchment.engine}. */
    private static final Map<String, Integer> LEGACY_ENGINE_INTRA_PACKAGE_SCCS =
            Collections.emptyMap();

    @Test
    public void publishedTypesDoNotExemptWholeFilesOrPackages() {
        final String extent = VIEW_PACKAGE + ".listview.ItemExtentProvider";
        assertTrue(isPublishedContract(VIEW_PACKAGE, "SectionAdapter.java", extent));
        assertTrue(!isPublishedContract(VIEW_PACKAGE, "Adapter.java", extent));
        assertTrue(!isPublishedContract(VIEW_PACKAGE, "SectionAdapter.java", extent + "Impl"));
        assertTrue(!isPublishedContract(VIEW_PACKAGE, "SnapStrategyFactory.java", extent));
        assertTrue(!isPublishedContract(VIEW_PACKAGE + ".other", "SectionAdapter.java", extent));
    }

    @Test
    public void scrollAndDeckAnimationUseTheSharedPhysicsEngine() throws NoSuchFieldException {
        final Class<?> physics = mobi.parchment.engine.ScrollPhysicsEngine.class;
        assertEquals(physics, ScrollAnimator.class.getDeclaredField("mPhysics").getType());
        assertEquals(physics, CardDeckEngine.class.getDeclaredField("mPhysicsX").getType());
        assertEquals(physics, CardDeckEngine.class.getDeclaredField("mPhysicsY").getType());
    }

    @Test
    public void androidAnimationRulesNeverKeepTestHooksOnViews() {
        for (final Class<?> view :
                new Class<?>[] {
                    AbstractAdapterView.class, CarouselIndicatorView.class, ParallaxStage.class
                }) {
            for (final java.lang.reflect.Method method : view.getDeclaredMethods()) {
                final String name = method.getName();
                if (!name.endsWith("ForTest")) {
                    continue;
                }
                final boolean getter = name.startsWith("get") && method.getParameterCount() == 0;
                final boolean setter =
                        name.startsWith("set")
                                && method.getParameterCount() == 1
                                && method.getReturnType() == void.class;
                assertFalse(view.getName() + "." + name + " would survive R8", getter || setter);
            }
        }
    }

    @Test
    public void nativeParallaxPlanesImplementTheSharedProjectionContract() {
        assertTrue(
                mobi.parchment.engine.ParallaxProjectionEngine.Plane.class.isAssignableFrom(
                        ParallaxProjection.ViewPlane.class));
    }

    @Test
    public void libraryImplementationPackagesAreAcyclicAndNeverImportChildren() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File librarySrc = new File(repoRoot, "library/src/main/java");
        final List<File> javaFiles = new ArrayList<File>();
        collectSources(librarySrc, ".java", javaFiles);
        assertFalse("Missing sources in " + librarySrc, javaFiles.isEmpty());

        final Map<String, Set<String>> packageGraph = new TreeMap<String, Set<String>>();
        final Set<String> publishedEdges = new TreeSet<String>();
        final Map<String, Integer> actualParentToChild = new TreeMap<String, Integer>();

        for (int index = 0; index < javaFiles.size(); index++) {
            final File file = javaFiles.get(index);
            final String relPath = relativize(repoRoot, file);
            final String stripped =
                    BaselineProfileFreshnessTest.stripCommentsAndStrings(readUtf8(file));
            final String pkg = extractPackage(stripped, relPath);
            ensureNode(packageGraph, pkg);

            final Matcher imports = LIBRARY_REFERENCE.matcher(stripped);
            while (imports.find()) {
                final String imported = imports.group();
                final String targetPkg = extractTargetPackage(imported);
                if (targetPkg.isEmpty() || targetPkg.equals(pkg)) {
                    continue;
                }
                if (isPublishedContract(pkg, file.getName(), imported)) {
                    publishedEdges.add(file.getName() + " -> " + imported);
                    continue;
                }
                packageGraph.get(pkg).add(targetPkg);
                if (targetPkg.startsWith(pkg + ".")) {
                    increment(actualParentToChild, relPath);
                }
            }
        }

        assertEquals("Remove stale contract entries " + publishedEdges, 9, publishedEdges.size());
        // Tarjan SCC analysis over internal :library packages.
        final List<List<String>> sccs = computeTarjanSccs(packageGraph);
        for (final List<String> component : sccs) {
            assertEquals("Package cycle in :library " + component, 1, component.size());
        }
        assertTrue("Parent-to-child imports " + actualParentToChild, actualParentToChild.isEmpty());
    }

    @Test
    public void hostCastRuleDistinguishesTypeCastsFromParametersAndStaticMembers() {
        final String references =
                "void bind(AbstractAdapterView<?, ?> host) {}"
                        + "if (AbstractAdapterView.isVisuallyHiddenChild(view, child)) return;"
                        + "setPosition(AbstractAdapterView.INVALID_POSITION);";
        final String casts =
                "Object first = (AbstractAdapterView) view;Object second = ( AbstractAdapterView<?,"
                        + " ?> ) view;Object last ="
                        + " (mobi.parchment.widget.adapterview.AbstractAdapterView<Adapter,"
                        + " List<View>>) view;";
        assertEquals(0, countMatches(ABSTRACT_ADAPTER_VIEW_DOWNCAST, references));
        assertEquals(3, countMatches(ABSTRACT_ADAPTER_VIEW_DOWNCAST, casts));
    }

    @Test
    public void onlyTheHostPerformsAbstractAdapterViewDowncasts() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File librarySrc = new File(repoRoot, "library/src/main/java");
        final List<File> javaFiles = new ArrayList<File>();
        collectSources(librarySrc, ".java", javaFiles);
        assertFalse("Missing sources in " + librarySrc, javaFiles.isEmpty());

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
        assertTrue("Host downcasts " + actualDowncasts, actualDowncasts.isEmpty());
    }

    @Test
    public void engineGuardFindsInlineFrameworkAndWidgetTypes() {
        assertTrue(ENGINE_PLATFORM_REFERENCE.matcher("void draw(android.view.View view)").find());
        assertTrue(
                ENGINE_PLATFORM_REFERENCE
                        .matcher("mobi.parchment.widget.adapterview.SnapPosition.start")
                        .find());
        assertTrue(ENGINE_PLATFORM_REFERENCE.matcher("androidx.core.view.ViewCompat").find());
        assertFalse(ENGINE_PLATFORM_REFERENCE.matcher("@androidx.annotation.RestrictTo").find());
        assertFalse(
                ENGINE_PLATFORM_REFERENCE.matcher("mobi.parchment.engine.GridSpanEngine").find());
    }

    @Test
    public void libraryEnginePackageRemainsStrictlyPureJvm() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File engineDir = new File(repoRoot, "library/src/main/java/mobi/parchment/engine");
        final List<File> javaFiles = new ArrayList<File>();
        collectSources(engineDir, ".java", javaFiles);
        assertFalse("Missing sources in " + engineDir, javaFiles.isEmpty());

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
            final Matcher reference = ENGINE_PLATFORM_REFERENCE.matcher(stripped);
            while (reference.find()) {
                violations.add(relPath + " references " + reference.group());
            }
        }
        assertTrue(
                "mobi.parchment.engine.* must remain 100% pure-JVM:\n"
                        + String.join("\n", violations),
                violations.isEmpty());
    }

    @Test
    public void libraryEngineIntraPackageSccsMatchExactShrinkingLedger() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File engineDir = new File(repoRoot, "library/src/main/java/mobi/parchment/engine");
        final List<File> javaFiles = new ArrayList<File>();
        collectSources(engineDir, ".java", javaFiles);
        assertFalse("Missing sources in " + engineDir, javaFiles.isEmpty());

        final Map<String, String> strippedByClass = new TreeMap<String, String>();
        for (int index = 0; index < javaFiles.size(); index++) {
            final File file = javaFiles.get(index);
            final String fileName = file.getName();
            if ("package-info.java".equals(fileName)) {
                continue;
            }
            final String className = fileName.substring(0, fileName.length() - ".java".length());
            strippedByClass.put(
                    className,
                    BaselineProfileFreshnessTest.stripCommentsAndStrings(readUtf8(file)));
        }
        assertFalse("Missing engine classes in " + engineDir, strippedByClass.isEmpty());

        final Set<String> knownClasses = strippedByClass.keySet();
        final Map<String, Set<String>> classGraph = new TreeMap<String, Set<String>>();
        for (final Map.Entry<String, String> entry : strippedByClass.entrySet()) {
            final String owner = entry.getKey();
            final Set<String> deps = new TreeSet<String>();
            final Matcher matcher = ENGINE_TYPE_IDENTIFIER.matcher(entry.getValue());
            while (matcher.find()) {
                final String token = matcher.group();
                if (!owner.equals(token) && knownClasses.contains(token)) {
                    deps.add(token);
                }
            }
            classGraph.put(owner, deps);
        }

        final List<List<String>> sccs = computeTarjanSccs(classGraph);
        final Map<String, Integer> actualNonTrivialSccs = new TreeMap<String, Integer>();
        for (int index = 0; index < sccs.size(); index++) {
            final List<String> component = sccs.get(index);
            if (component.size() > 1) {
                actualNonTrivialSccs.put(
                        String.join(",", component), Integer.valueOf(component.size()));
            }
        }

        assertExactLedger(
                "Non-trivial intra-package SCCs are forbidden in mobi.parchment.engine",
                actualNonTrivialSccs,
                LEGACY_ENGINE_INTRA_PACKAGE_SCCS);
    }

    @Test
    public void exactLedgerRejectsBothRegressionsAndStaleSlack() {
        final Map<String, Integer> ledger = new TreeMap<String, Integer>();
        ledger.put("A.java", 3);
        ledger.put("B.java", 2);

        final Map<String, Integer> exact = new TreeMap<String, Integer>(ledger);
        assertExactLedger("Exact match passes", exact, ledger);

        final Map<String, Integer> regressed = new TreeMap<String, Integer>(ledger);
        regressed.put("A.java", 4);
        assertLedgerFails("Regression above cap", regressed, ledger);

        final Map<String, Integer> unexpectedNew = new TreeMap<String, Integer>(ledger);
        unexpectedNew.put("C.java", 1);
        assertLedgerFails("New unlisted violation", unexpectedNew, ledger);

        final Map<String, Integer> shrunkSlack = new TreeMap<String, Integer>(ledger);
        shrunkSlack.put("A.java", 2);
        assertLedgerFails("Stale slack when count drops", shrunkSlack, ledger);

        final Map<String, Integer> missingKey = new TreeMap<String, Integer>(ledger);
        missingKey.remove("B.java");
        assertLedgerFails("Stale entry when violation reaches zero", missingKey, ledger);
    }

    private static void assertLedgerFails(
            final String caseName,
            final Map<String, Integer> actual,
            final Map<String, Integer> ledger) {
        boolean failed = false;
        try {
            assertExactLedger(caseName, actual, ledger);
        } catch (final AssertionError expected) {
            failed = true;
        }
        assertTrue("Expected assertExactLedger to fail for: " + caseName, failed);
    }

    @Test
    public void composeNativeHasOneApiPackageAndFiveAcyclicLayersWithoutControllerCasts()
            throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File composeNativeSrc = new File(repoRoot, "compose-native/src/main/java");
        final List<File> kotlinFiles = new ArrayList<File>();
        collectSources(composeNativeSrc, ".kt", kotlinFiles);
        assertFalse("Missing sources in " + composeNativeSrc, kotlinFiles.isEmpty());

        final Set<String> actualLayers = new TreeSet<String>();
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
                newSplitFiles.add(relPath + " (package " + pkg + ")");
            }

            final int downcasts = countMatches(COMPOSE_CONTROLLER_DOWNCAST, stripped);
            if (downcasts > 0) {
                actualDowncasts.put(relPath, Integer.valueOf(downcasts));
            }

            if (pkg.startsWith(COMPOSE_INTERNAL_PREFIX)) {
                final String layer = pkg.substring(COMPOSE_INTERNAL_PREFIX.length());
                actualLayers.add(layer);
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

        assertEquals(
                new TreeSet<String>(
                        Arrays.asList("core", "focus", "interactions", "layout", "motion")),
                actualLayers);
        assertTrue(
                "New split-package file in :compose-native:\n" + String.join("\n", newSplitFiles),
                newSplitFiles.isEmpty());
        assertTrue("Controller downcasts " + actualDowncasts, actualDowncasts.isEmpty());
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

    @Test
    public void composePublicPackagesContainNoInternalOnlyFiles() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final String[] publicPackageDirs =
                new String[] {
                    "compose/src/main/java/mobi/parchment/compose",
                    "compose-native/src/main/java/mobi/parchment/compose/lazy"
                };
        final List<String> internalOnlyFiles = new ArrayList<String>();
        for (int dirIndex = 0; dirIndex < publicPackageDirs.length; dirIndex++) {
            final File dir = new File(repoRoot, publicPackageDirs[dirIndex]);
            assertTrue("Missing public Compose package directory " + dir, dir.isDirectory());
            final File[] entries = dir.listFiles();
            assertTrue("Unable to list " + dir, entries != null);
            Arrays.sort(entries);
            int kotlinFileCount = 0;
            for (int index = 0; index < entries.length; index++) {
                final File entry = entries[index];
                if (!entry.isFile() || !entry.getName().endsWith(".kt")) {
                    continue;
                }
                kotlinFileCount++;
                if (!hasPublicTopLevelKotlinDeclaration(readUtf8(entry))) {
                    internalOnlyFiles.add(relativize(repoRoot, entry));
                }
            }
            assertTrue("Expected Kotlin files in " + dir, kotlinFileCount > 0);
        }
        assertTrue(
                "Internal-only Kotlin files must live in an .internal package, not public"
                        + " Compose packages:\n"
                        + String.join("\n", internalOnlyFiles),
                internalOnlyFiles.isEmpty());
    }

    @Test
    public void kotlinPublicTopLevelDetectorDistinguishesPublicFromInternalOnlyFiles() {
        assertTrue(
                hasPublicTopLevelKotlinDeclaration(
                        "package p\n@Immutable\npublic fun interface Provider { fun get(): Int }"));
        assertTrue(
                hasPublicTopLevelKotlinDeclaration(
                        "package p\n@Composable\npublic fun ListHost(x: Int) {}"));
        assertTrue(
                hasPublicTopLevelKotlinDeclaration(
                        "package p\nprivate const val A = 1\npublic typealias Alias = Int"));
        assertFalse(
                hasPublicTopLevelKotlinDeclaration(
                        "package p\n"
                                + "/* public class Fake */\n"
                                + "@Suppress(\"public fun fake()\")\n"
                                + "@Immutable\n"
                                + "internal class InternalOnly(val x: Int) {\n"
                                + "    public fun nested() {}\n"
                                + "}\n"
                                + "internal fun interface InternalSam { fun run() }\n"
                                + "private val ANON = object : Any() { public fun x() {} }\n"
                                + "private const val RAW = \"\"\"public class InRaw {}\"\"\""));
    }

    private static boolean hasPublicTopLevelKotlinDeclaration(final String rawSource) {
        final String source = stripKotlinCommentsAndStrings(rawSource);
        final int length = source.length();
        int braceDepth = 0;
        int parenDepth = 0;
        int bracketDepth = 0;
        boolean inHeaderLine = false;
        String visibility = null;
        int i = 0;
        while (i < length) {
            final char ch = source.charAt(i);
            if (ch == '\n') {
                inHeaderLine = false;
                i++;
                continue;
            }
            if (inHeaderLine || ch == ' ' || ch == '\t' || ch == '\r') {
                i++;
                continue;
            }
            if (ch == '{') {
                braceDepth++;
                visibility = null;
                i++;
                continue;
            }
            if (ch == '}') {
                if (braceDepth > 0) {
                    braceDepth--;
                }
                visibility = null;
                i++;
                continue;
            }
            if (ch == '(') {
                parenDepth++;
                i++;
                continue;
            }
            if (ch == ')') {
                if (parenDepth > 0) {
                    parenDepth--;
                }
                i++;
                continue;
            }
            if (ch == '[') {
                bracketDepth++;
                i++;
                continue;
            }
            if (ch == ']') {
                if (bracketDepth > 0) {
                    bracketDepth--;
                }
                i++;
                continue;
            }
            if (braceDepth > 0 || parenDepth > 0 || bracketDepth > 0) {
                i++;
                continue;
            }
            if (ch == ';') {
                visibility = null;
                i++;
                continue;
            }
            if (ch == '`') {
                i++;
                while (i < length && source.charAt(i) != '`') {
                    i++;
                }
                if (i < length) {
                    i++;
                }
                continue;
            }
            if (ch == '@') {
                i = skipKotlinAnnotation(source, i);
                continue;
            }
            if (Character.isJavaIdentifierStart(ch)) {
                final int start = i;
                i++;
                while (i < length && Character.isJavaIdentifierPart(source.charAt(i))) {
                    i++;
                }
                final String token = source.substring(start, i);
                if ("package".equals(token) || "import".equals(token)) {
                    inHeaderLine = true;
                    visibility = null;
                    continue;
                }
                if ("public".equals(token)
                        || "internal".equals(token)
                        || "private".equals(token)
                        || "protected".equals(token)) {
                    visibility = token;
                    continue;
                }
                if ("fun".equals(token) && "interface".equals(peekNextIdentifier(source, i))) {
                    continue;
                }
                if ("object".equals(token) && isAnonymousObjectHead(source, i)) {
                    continue;
                }
                if (isKotlinTopLevelDeclarationKeyword(token)) {
                    final boolean isPublic =
                            !"internal".equals(visibility)
                                    && !"private".equals(visibility)
                                    && !"protected".equals(visibility);
                    visibility = null;
                    if (isPublic) {
                        return true;
                    }
                }
                continue;
            }
            i++;
        }
        return false;
    }

    private static boolean isKotlinTopLevelDeclarationKeyword(final String token) {
        return "class".equals(token)
                || "interface".equals(token)
                || "object".equals(token)
                || "fun".equals(token)
                || "val".equals(token)
                || "var".equals(token)
                || "typealias".equals(token);
    }

    private static String peekNextIdentifier(final String source, final int fromIndex) {
        final int length = source.length();
        int i = fromIndex;
        while (i < length && Character.isWhitespace(source.charAt(i))) {
            i++;
        }
        if (i >= length || !Character.isJavaIdentifierStart(source.charAt(i))) {
            return "";
        }
        final int start = i;
        i++;
        while (i < length && Character.isJavaIdentifierPart(source.charAt(i))) {
            i++;
        }
        return source.substring(start, i);
    }

    private static boolean isAnonymousObjectHead(final String source, final int fromIndex) {
        final int length = source.length();
        int i = fromIndex;
        while (i < length && Character.isWhitespace(source.charAt(i))) {
            i++;
        }
        if (i >= length) {
            return true;
        }
        final char next = source.charAt(i);
        return next == ':' || next == '{';
    }

    private static int skipKotlinAnnotation(final String source, final int atIndex) {
        final int length = source.length();
        int i = atIndex + 1;
        while (i < length) {
            final char c = source.charAt(i);
            if (Character.isJavaIdentifierPart(c) || c == '.' || c == ':') {
                i++;
            } else {
                break;
            }
        }
        while (i < length && (source.charAt(i) == ' ' || source.charAt(i) == '\t')) {
            i++;
        }
        if (i < length && source.charAt(i) == '<') {
            int angle = 1;
            i++;
            while (i < length && angle > 0) {
                final char c = source.charAt(i);
                if (c == '<') {
                    angle++;
                } else if (c == '>') {
                    angle--;
                }
                i++;
            }
            while (i < length && (source.charAt(i) == ' ' || source.charAt(i) == '\t')) {
                i++;
            }
        }
        if (i < length && source.charAt(i) == '(') {
            int parens = 1;
            i++;
            while (i < length && parens > 0) {
                final char c = source.charAt(i);
                if (c == '(') {
                    parens++;
                } else if (c == ')') {
                    parens--;
                }
                i++;
            }
        }
        return i;
    }

    private static String stripKotlinCommentsAndStrings(final String source) {
        final StringBuilder out = new StringBuilder(source.length());
        final int length = source.length();
        int i = 0;
        while (i < length) {
            final char ch = source.charAt(i);
            final char next = i + 1 < length ? source.charAt(i + 1) : '\0';
            if (ch == '/' && next == '/') {
                out.append(' ');
                i += 2;
                while (i < length && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (ch == '/' && next == '*') {
                out.append(' ');
                int depth = 1;
                i += 2;
                while (i < length && depth > 0) {
                    final char c = source.charAt(i);
                    final char n = i + 1 < length ? source.charAt(i + 1) : '\0';
                    if (c == '/' && n == '*') {
                        depth++;
                        i += 2;
                    } else if (c == '*' && n == '/') {
                        depth--;
                        i += 2;
                    } else {
                        if (c == '\n') {
                            out.append('\n');
                        }
                        i++;
                    }
                }
            } else if (ch == '"'
                    && i + 2 < length
                    && source.charAt(i + 1) == '"'
                    && source.charAt(i + 2) == '"') {
                out.append("\"\"");
                i += 3;
                while (i < length) {
                    if (source.charAt(i) == '"'
                            && i + 2 < length
                            && source.charAt(i + 1) == '"'
                            && source.charAt(i + 2) == '"') {
                        i += 3;
                        while (i < length && source.charAt(i) == '"') {
                            i++;
                        }
                        break;
                    }
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
            } else if (ch == '"') {
                out.append("\"\"");
                i++;
                while (i < length) {
                    if (source.charAt(i) == '\\' && i + 1 < length) {
                        i += 2;
                    } else if (source.charAt(i) == '"') {
                        i++;
                        break;
                    } else {
                        if (source.charAt(i) == '\n') {
                            out.append('\n');
                        }
                        i++;
                    }
                }
            } else if (ch == '\'') {
                out.append("''");
                i++;
                while (i < length) {
                    if (source.charAt(i) == '\\' && i + 1 < length) {
                        i += 2;
                    } else if (source.charAt(i) == '\'') {
                        i++;
                        break;
                    } else {
                        i++;
                    }
                }
            } else {
                out.append(ch);
                i++;
            }
        }
        return out.toString();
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

    static void assertExactLedger(
            final String title,
            final Map<String, Integer> actual,
            final Map<String, Integer> ledger) {
        final List<String> regressions = new ArrayList<String>();
        final List<String> staleSlack = new ArrayList<String>();
        for (final Map.Entry<String, Integer> entry : actual.entrySet()) {
            final String key = entry.getKey();
            final int actualCount = entry.getValue().intValue();
            final Integer allowed = ledger.get(key);
            final int expectedCount = allowed != null ? allowed.intValue() : 0;
            if (actualCount > expectedCount) {
                regressions.add(key + ": actual=" + actualCount + ", allowed=" + expectedCount);
            } else if (actualCount < expectedCount) {
                staleSlack.add(
                        key
                                + ": actual="
                                + actualCount
                                + ", ledger="
                                + expectedCount
                                + " (tighten ledger to "
                                + actualCount
                                + ")");
            }
        }
        for (final Map.Entry<String, Integer> entry : ledger.entrySet()) {
            final String key = entry.getKey();
            if (!actual.containsKey(key)) {
                staleSlack.add(
                        key
                                + ": actual=0, ledger="
                                + entry.getValue().intValue()
                                + " (remove stale ledger entry)");
            }
        }
        if (!regressions.isEmpty() || !staleSlack.isEmpty()) {
            final StringBuilder message = new StringBuilder(title);
            if (!regressions.isEmpty()) {
                message.append("\nRegressions:\n").append(String.join("\n", regressions));
            }
            if (!staleSlack.isEmpty()) {
                message.append("\nStale ledger slack:\n").append(String.join("\n", staleSlack));
            }
            assertTrue(message.toString(), false);
        }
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
