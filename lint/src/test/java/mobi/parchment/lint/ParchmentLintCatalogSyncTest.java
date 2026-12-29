// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Pure-JVM source synchronization tests verifying {@link ParchmentSymbolCatalog} stays 100% aligned
 * with actual production declarations across {@code :library}, {@code :recyclerview}, {@code
 * :adpf}, {@code :compose}, and {@code :compose-native}.
 */
public final class ParchmentLintCatalogSyncTest {

    private static final Pattern PACKAGE_PATTERN =
            Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;?", Pattern.MULTILINE);

    private static final Pattern JAVA_TYPE_PATTERN =
            Pattern.compile(
                    "^\\s*(?:(?:public|protected|private|abstract|final|static|sealed|non-sealed)\\s+)*"
                        + "(?:class|interface|enum|record)\\s+(\\w+)",
                    Pattern.MULTILINE);

    private static final Pattern JAVA_SUBCLASS_PATTERN =
            Pattern.compile(
                    "public\\s+(?:abstract\\s+|final\\s+)*class\\s+(\\w+)"
                            + "(?:<[^>]+>)?\\s+extends\\s+(AbstractAdapterView|ParallaxStage)\\b");

    private static final Pattern KOTLIN_TYPE_PATTERN =
            Pattern.compile(
                    "^\\s*(?:(?:public|internal|private|open|abstract|sealed|final|data|value|enum|annotation|inner|fun)\\s+)*"
                        + "(?:class|interface|object)\\s+(\\w+)",
                    Pattern.MULTILINE);

    private static final Pattern KOTLIN_PUBLIC_CLASS_PATTERN =
            Pattern.compile(
                    "^\\s*public\\s+(?:(?:open|abstract|sealed|final|data|value|enum|annotation)\\s+)*"
                        + "(?:class|interface|object)\\s+(\\w+)",
                    Pattern.MULTILINE);

    private static final Pattern KOTLIN_PUBLIC_FUN_PATTERN =
            Pattern.compile(
                    "^\\s*public\\s+(?:(?:inline|suspend)\\s+)*fun\\s+"
                            + "(?:<[^>]+>\\s+)?(?:[\\w.<>?]+\\.)?(\\w+)\\s*\\(",
                    Pattern.MULTILINE);

    private static final Pattern KOTLIN_PUBLIC_REMEMBER_RETURN_PATTERN =
            Pattern.compile(
                    "public\\s+(?:inline\\s+)?fun\\s+(?:<[^>]+>\\s+)?(remember\\w+)\\s*"
                            + "\\((?:[^()]|\\([^()]*\\))*\\)\\s*:\\s*([\\w.]+)",
                    Pattern.DOTALL);

    private static final Pattern KOTLIN_COMPOSABLE_PUBLIC_FUN_PATTERN =
            Pattern.compile(
                    "@Composable\\s+(?:@[\\w.()\"=\\s,]+\\s+)*public\\s+(?:inline\\s+)?fun\\s+"
                            + "(?:<[^>]+>\\s+)?(\\w+)\\s*\\(",
                    Pattern.MULTILINE);

    private static final Pattern KOTLIN_SCOPE_MARKER_DECL_PATTERN =
            Pattern.compile(
                    "@ParchmentScopeMarker(?:\\s+@[\\w.()\"=\\s,]+)*\\s+public\\s+"
                        + "(?:(?:open|abstract|sealed|final)\\s+)*(?:interface|class)\\s+(\\w+)",
                    Pattern.MULTILINE);

    private static final Pattern KOTLIN_ITEMS_METHOD_PATTERN =
            Pattern.compile("\\bfun\\s+(?:<[^>]+>\\s+)?(?:(\\w+)\\.)?items(?:Indexed)?\\s*\\(");

    private static Path resolveRepoRoot() {
        final Path cwd = Paths.get("").toAbsolutePath().normalize();
        if (Files.isDirectory(cwd.resolve("library/src/main/java"))) {
            return cwd;
        }
        final Path parent = cwd.getParent();
        if (parent != null && Files.isDirectory(parent.resolve("library/src/main/java"))) {
            return parent;
        }
        throw new AssertionError("Unable to locate repository root from " + cwd);
    }

    private static List<Path> collectSourceFiles(final Path rootDir) throws IOException {
        if (!Files.isDirectory(rootDir)) {
            throw new AssertionError("Expected source directory to exist: " + rootDir);
        }
        final List<Path> files = new ArrayList<Path>();
        Files.walk(rootDir)
                .filter(Files::isRegularFile)
                .filter(p -> {
                    final String name = p.getFileName().toString();
                    return name.endsWith(".java") || name.endsWith(".kt");
                })
                .sorted()
                .forEach(files::add);
        return files;
    }

    private static String stripComments(final String source) {
        final StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        final int n = source.length();
        while (i < n) {
            final char c = source.charAt(i);
            final char next = i + 1 < n ? source.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                i += 2;
            } else if (c == '"') {
                out.append(c);
                i++;
                while (i < n) {
                    final char sc = source.charAt(i);
                    out.append(sc);
                    i++;
                    if (sc == '\\' && i < n) {
                        out.append(source.charAt(i));
                        i++;
                    } else if (sc == '"') {
                        break;
                    }
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static String extractPackage(final String text) {
        final Matcher m = PACKAGE_PATTERN.matcher(text);
        return m.find() ? m.group(1) : "";
    }

    @Test
    public void everyCatalogFqcnResolvesToRealProductionDeclarationWithZeroPhantoms()
            throws IOException {
        final Path repoRoot = resolveRepoRoot();
        final String[] sourceRoots = {
            "library/src/main/java",
            "recyclerview/src/main/java",
            "adpf/src/main/java",
            "compose/src/main/java",
            "compose-native/src/main/java",
        };
        final Set<String> allDeclaredSymbols = new HashSet<String>();
        for (final String rel : sourceRoots) {
            for (final Path file : collectSourceFiles(repoRoot.resolve(rel))) {
                final String text =
                        stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                final String pkg = extractPackage(text);
                if (pkg.isEmpty()) {
                    continue;
                }
                if (file.getFileName().toString().endsWith(".java")) {
                    final Matcher tm = JAVA_TYPE_PATTERN.matcher(text);
                    while (tm.find()) {
                        allDeclaredSymbols.add(pkg + "." + tm.group(1));
                    }
                } else {
                    final Matcher km = KOTLIN_TYPE_PATTERN.matcher(text);
                    while (km.find()) {
                        allDeclaredSymbols.add(pkg + "." + km.group(1));
                    }
                    final Matcher fm = KOTLIN_PUBLIC_FUN_PATTERN.matcher(text);
                    while (fm.find()) {
                        allDeclaredSymbols.add(pkg + "." + fm.group(1));
                    }
                }
            }
        }

        final Set<String> phantoms = new TreeSet<String>();
        for (final String fqcn : ParchmentSymbolCatalog.ALL_PARCHMENT_FQCNS) {
            if (!allDeclaredSymbols.contains(fqcn)) {
                phantoms.add(fqcn);
            }
        }
        assertTrue(
                "Phantom FQCN(s) in ParchmentSymbolCatalog not found in production sources: "
                        + phantoms,
                phantoms.isEmpty());

        // Regression guard: ensure the 4 previously drifted phantom scope types remain absent.
        assertFalse(
                ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS.contains(
                        "mobi.parchment.compose.lazy.ParchmentGridScope"));
        assertFalse(
                ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS.contains(
                        "mobi.parchment.compose.lazy.ParchmentSpatialScope"));
        assertFalse(
                ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS.contains(
                        "mobi.parchment.compose.lazy.ParchmentCarouselScope"));
        assertFalse(
                ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS.contains(
                        "mobi.parchment.compose.lazy.ParchmentPagerScope"));
        assertTrue(
                ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS.contains(
                        "mobi.parchment.compose.lazy.ParchmentCardDeckScope"));
    }

    @Test
    public void everyPublicAbstractAdapterViewAndParallaxStageSubclassIsInCollectionCatalog()
            throws IOException {
        final Path repoRoot = resolveRepoRoot();
        final String[] roots = {"library/src/main/java", "recyclerview/src/main/java"};
        final Set<String> discovered = new TreeSet<String>();
        discovered.add("mobi.parchment.widget.adapterview.AbstractAdapterView");
        for (final String rel : roots) {
            for (final Path file : collectSourceFiles(repoRoot.resolve(rel))) {
                if (!file.getFileName().toString().endsWith(".java")) {
                    continue;
                }
                final String text =
                        stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                final String pkg = extractPackage(text);
                final Matcher m = JAVA_SUBCLASS_PATTERN.matcher(text);
                while (m.find()) {
                    discovered.add(pkg + "." + m.group(1));
                }
            }
        }

        assertTrue(
                "Expected ParallaxView in discovered subclasses",
                discovered.contains("mobi.parchment.widget.adapterview.ParallaxView"));
        assertTrue(
                "Expected RecyclerParallaxView in discovered subclasses",
                discovered.contains("mobi.parchment.widget.adapterview.RecyclerParallaxView"));

        final Set<String> missing = new TreeSet<String>();
        for (final String fqcn : discovered) {
            if (!ParchmentSymbolCatalog.PARCHMENT_COLLECTION_FQCNS.contains(fqcn)) {
                missing.add(fqcn);
            }
        }
        assertTrue(
                "Public AbstractAdapterView / ParallaxStage subclass(es) missing from"
                        + " ParchmentSymbolCatalog.PARCHMENT_COLLECTION_FQCNS: "
                        + missing,
                missing.isEmpty());
    }

    @Test
    public void everyPublicLazyDslScopeInComposeNativeIsCoveredByScopeCatalog() throws IOException {
        final Path repoRoot = resolveRepoRoot();
        final Path composeNativeRoot = repoRoot.resolve("compose-native/src/main/java");
        final Set<String> lazyDslScopes = new TreeSet<String>();
        final Map<String, String> allPublicScopesBySimpleName = new HashMap<String, String>();
        final Set<String> scopesWithItemsApi = new TreeSet<String>();

        for (final Path file : collectSourceFiles(composeNativeRoot)) {
            if (!file.getFileName().toString().endsWith(".kt")) {
                continue;
            }
            final String text =
                    stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            final String pkg = extractPackage(text);

            final Matcher scopeMarkerMatcher = KOTLIN_SCOPE_MARKER_DECL_PATTERN.matcher(text);
            while (scopeMarkerMatcher.find()) {
                lazyDslScopes.add(pkg + "." + scopeMarkerMatcher.group(1));
            }

            final Matcher classMatcher = KOTLIN_PUBLIC_CLASS_PATTERN.matcher(text);
            while (classMatcher.find()) {
                final String simple = classMatcher.group(1);
                if (simple.endsWith("Scope")) {
                    allPublicScopesBySimpleName.put(simple, pkg + "." + simple);
                }
            }

            final Matcher itemsMatcher = KOTLIN_ITEMS_METHOD_PATTERN.matcher(text);
            while (itemsMatcher.find()) {
                final String receiver = itemsMatcher.group(1);
                if (receiver != null && receiver.endsWith("Scope")) {
                    scopesWithItemsApi.add(pkg + "." + receiver);
                }
            }
        }

        lazyDslScopes.addAll(scopesWithItemsApi);
        assertFalse("Expected at least one lazy DSL scope", lazyDslScopes.isEmpty());

        final Set<String> missing = new TreeSet<String>();
        for (final String scopeFqcn : lazyDslScopes) {
            if (!ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS.contains(scopeFqcn)) {
                missing.add(scopeFqcn);
            }
        }
        assertTrue(
                "Compose-native lazy DSL *Scope(s) missing from"
                        + " ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS: "
                        + missing,
                missing.isEmpty());

        // Also ensure every entry in PARCHMENT_SCOPE_FQCNS is an actual public *Scope.
        for (final String catalogScope : ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS) {
            final String simple = ParchmentSymbolCatalog.simpleNameOf(catalogScope);
            assertTrue(
                    "Catalog scope not found among public compose-native *Scope types: "
                            + catalogScope,
                    catalogScope.equals(allPublicScopesBySimpleName.get(simple)));
        }
    }

    @Test
    public void everyPublicRememberedStateAndControllerInComposeModulesIsCoveredByStateCatalog()
            throws IOException {
        final Path repoRoot = resolveRepoRoot();
        final Set<String> expectedTracked = new TreeSet<String>();

        // 1. All public *Controller classes and remember*Controller/State/Store return types in
        // :compose.
        final Path composeRoot = repoRoot.resolve("compose/src/main/java");
        final Map<String, String> simpleToFqcn = new HashMap<String, String>();
        simpleToFqcn.put("ShelfStateStore", ParchmentSymbolCatalog.SHELF_STATE_STORE_FQCN);
        for (final Path file : collectSourceFiles(composeRoot)) {
            if (!file.getFileName().toString().endsWith(".kt")) {
                continue;
            }
            final String text =
                    stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            final String pkg = extractPackage(text);
            final Matcher cm = KOTLIN_PUBLIC_CLASS_PATTERN.matcher(text);
            while (cm.find()) {
                final String simple = cm.group(1);
                simpleToFqcn.put(simple, pkg + "." + simple);
                if (simple.endsWith("Controller")
                        || simple.endsWith("State")
                        || simple.endsWith("Tracker")) {
                    expectedTracked.add(pkg + "." + simple);
                }
            }
        }

        // 2. All public *State / *Controller / *Tracker classes in :compose-native.
        final Path composeNativeRoot = repoRoot.resolve("compose-native/src/main/java");
        for (final Path file : collectSourceFiles(composeNativeRoot)) {
            if (!file.getFileName().toString().endsWith(".kt")) {
                continue;
            }
            final String text =
                    stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            final String pkg = extractPackage(text);
            final Matcher cm = KOTLIN_PUBLIC_CLASS_PATTERN.matcher(text);
            while (cm.find()) {
                final String simple = cm.group(1);
                simpleToFqcn.put(simple, pkg + "." + simple);
                if (simple.endsWith("State")
                        || simple.endsWith("Controller")
                        || simple.endsWith("Tracker")) {
                    expectedTracked.add(pkg + "." + simple);
                }
            }
        }

        // 3. All public remember*State / remember*Controller / remember*Tracker /
        // rememberShelfStateStore return types across both Compose modules.
        final Path[] composeRoots = {composeRoot, composeNativeRoot};
        for (final Path root : composeRoots) {
            for (final Path file : collectSourceFiles(root)) {
                if (!file.getFileName().toString().endsWith(".kt")) {
                    continue;
                }
                final String text =
                        stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                final Matcher rm = KOTLIN_PUBLIC_REMEMBER_RETURN_PATTERN.matcher(text);
                while (rm.find()) {
                    final String funName = rm.group(1);
                    final String retType = rm.group(2);
                    if (funName.endsWith("State")
                            || funName.endsWith("Controller")
                            || funName.endsWith("Tracker")
                            || funName.endsWith("Store")) {
                        final String fqcn = simpleToFqcn.get(retType);
                        if (fqcn != null) {
                            expectedTracked.add(fqcn);
                        }
                    }
                }
            }
        }

        final Set<String> missing = new TreeSet<String>();
        for (final String fqcn : expectedTracked) {
            if (!ParchmentSymbolCatalog.TRACKED_STATE_FQCNS.contains(fqcn)) {
                missing.add(fqcn);
            }
        }
        assertTrue(
                "Public Compose state/controller/tracker type(s) missing from"
                        + " ParchmentSymbolCatalog.TRACKED_STATE_FQCNS: "
                        + missing,
                missing.isEmpty());
    }

    @Test
    public void everyPublicComposeBridgeAndNativeLazyHostIsCoveredByHostCatalogs()
            throws IOException {
        final Path repoRoot = resolveRepoRoot();
        final Set<String> bridgeHosts = new TreeSet<String>();
        for (final Path file : collectSourceFiles(repoRoot.resolve("compose/src/main/java"))) {
            if (!file.getFileName().toString().endsWith(".kt")) {
                continue;
            }
            final String text =
                    stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            final String pkg = extractPackage(text);
            final Matcher m = KOTLIN_COMPOSABLE_PUBLIC_FUN_PATTERN.matcher(text);
            while (m.find()) {
                final String name = m.group(1);
                if (name.startsWith("Parchment")) {
                    bridgeHosts.add(pkg + "." + name);
                }
            }
        }
        final Set<String> missingBridge = new TreeSet<String>();
        for (final String fqcn : bridgeHosts) {
            if (!ParchmentSymbolCatalog.COMPOSE_BRIDGE_HOST_FQCNS.contains(fqcn)) {
                missingBridge.add(fqcn);
            }
        }
        assertTrue(
                "Missing :compose bridge host(s) in COMPOSE_BRIDGE_HOST_FQCNS: " + missingBridge,
                missingBridge.isEmpty());

        final Set<String> lazyHosts = new TreeSet<String>();
        for (final Path file :
                collectSourceFiles(repoRoot.resolve("compose-native/src/main/java"))) {
            if (!file.getFileName().toString().endsWith(".kt")) {
                continue;
            }
            final String text =
                    stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            final String pkg = extractPackage(text);
            final Matcher m = KOTLIN_COMPOSABLE_PUBLIC_FUN_PATTERN.matcher(text);
            while (m.find()) {
                final String name = m.group(1);
                if (name.startsWith("Lazy") && name.contains("Parchment")) {
                    lazyHosts.add(pkg + "." + name);
                }
            }
        }
        final Set<String> missingLazy = new TreeSet<String>();
        for (final String fqcn : lazyHosts) {
            if (!ParchmentSymbolCatalog.NATIVE_LAZY_HOST_FQCNS.contains(fqcn)) {
                missingLazy.add(fqcn);
            }
        }
        assertTrue(
                "Missing :compose-native lazy host(s) in NATIVE_LAZY_HOST_FQCNS: " + missingLazy,
                missingLazy.isEmpty());
    }

    @Test
    public void derivedSimpleNameTablesMatchTheirCanonicalFqcnSets() {
        assertDerivedSimpleNamesMatch(
                ParchmentSymbolCatalog.PARCHMENT_SCOPE_FQCNS,
                ParchmentSymbolCatalog.PARCHMENT_SCOPE_TYPES);
        assertDerivedSimpleNamesMatch(
                ParchmentSymbolCatalog.SINGLE_OWNER_CONTROLLER_FQCNS,
                ParchmentSymbolCatalog.SINGLE_OWNER_CONTROLLER_TYPES);
        assertDerivedSimpleNamesMatch(
                ParchmentSymbolCatalog.TRACKED_STATE_FQCNS,
                ParchmentSymbolCatalog.TRACKED_STATE_TYPES);
        assertDerivedSimpleNamesMatch(
                ParchmentSymbolCatalog.PATTERN_DEFINITION_FQCNS,
                ParchmentSymbolCatalog.PATTERN_DEFINITION_TYPES);
        assertDerivedSimpleNamesMatch(
                Collections.singleton(ParchmentSymbolCatalog.ADPF_SINK_FQCN),
                ParchmentSymbolCatalog.ADPF_SINK_TYPES);
    }

    private static void assertDerivedSimpleNamesMatch(
            final Set<String> fqcns, final Set<String> combinedTypes) {
        for (final String fqcn : fqcns) {
            assertTrue("Missing FQCN " + fqcn, combinedTypes.contains(fqcn));
            final String simple = ParchmentSymbolCatalog.simpleNameOf(fqcn);
            assertTrue("Missing derived simple name " + simple, combinedTypes.contains(simple));
        }
    }
}
