// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
 * Pure-JVM architecture rules test enforcing zero dependency cycles (Tarjan SCC = 1), strict
 * helper-to-detector layering, and single-source-of-truth symbol catalog ownership across {@code
 * lint/src/main/java}.
 */
public final class LintArchitectureRulesTest {

    private static final int MAX_PRODUCTION_FILE_LINES = 750;
    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("\\b[A-Z][A-Za-z0-9_]*\\b");
    private static final Pattern HARDCODED_PARCHMENT_FQCN =
            Pattern.compile("\"mobi\\.parchment\\.[a-z][\\w.]*\"");

    private static Path resolveLintMainJava() {
        final Path cwd = Paths.get("").toAbsolutePath().normalize();
        if (Files.isDirectory(cwd.resolve("src/main/java/mobi/parchment/lint"))) {
            return cwd.resolve("src/main/java/mobi/parchment/lint");
        }
        if (Files.isDirectory(cwd.resolve("lint/src/main/java/mobi/parchment/lint"))) {
            return cwd.resolve("lint/src/main/java/mobi/parchment/lint");
        }
        throw new AssertionError("Unable to locate lint/src/main/java/mobi/parchment/lint");
    }

    private static Map<String, String> loadMainSources() throws IOException {
        final Path dir = resolveLintMainJava();
        final Map<String, String> sources = new TreeMap<String, String>();
        Files.walk(dir)
                .filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().endsWith(".java"))
                .sorted()
                .forEach(p -> {
                    final String fileName = p.getFileName().toString();
                    final String className =
                            fileName.substring(0, fileName.length() - ".java".length());
                    try {
                        sources.put(
                                className,
                                new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
                    } catch (final IOException e) {
                        throw new RuntimeException(e);
                    }
                });
        return sources;
    }

    private static String stripCommentsAndStrings(final String source) {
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
                    i++;
                }
                i += 2;
            } else if (c == '"') {
                out.append(' ');
                i++;
                while (i < n) {
                    final char sc = source.charAt(i);
                    i++;
                    if (sc == '\\' && i < n) {
                        i++;
                    } else if (sc == '"') {
                        break;
                    }
                }
            } else if (c == '\'') {
                out.append(' ');
                i++;
                while (i < n) {
                    final char sc = source.charAt(i);
                    i++;
                    if (sc == '\\' && i < n) {
                        i++;
                    } else if (sc == '\'') {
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

    private static Map<String, Set<String>> buildDependencyGraph(
            final Map<String, String> sources) {
        final Set<String> knownClasses = sources.keySet();
        final Map<String, Set<String>> graph = new TreeMap<String, Set<String>>();
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            final String owner = entry.getKey();
            final String code = stripCommentsAndStrings(entry.getValue());
            final Set<String> deps = new TreeSet<String>();
            final Matcher m = IDENTIFIER_PATTERN.matcher(code);
            while (m.find()) {
                final String token = m.group();
                if (!owner.equals(token) && knownClasses.contains(token)) {
                    deps.add(token);
                }
            }
            graph.put(owner, deps);
        }
        return graph;
    }

    private static List<List<String>> tarjanSccs(final Map<String, Set<String>> graph) {
        final Map<String, Integer> index = new HashMap<String, Integer>();
        final Map<String, Integer> lowlink = new HashMap<String, Integer>();
        final Set<String> onStack = new HashSet<String>();
        final Deque<String> stack = new ArrayDeque<String>();
        final List<List<String>> sccs = new ArrayList<List<String>>();
        final int[] counter = {0};

        for (final String node : graph.keySet()) {
            if (!index.containsKey(node)) {
                strongConnect(node, graph, index, lowlink, onStack, stack, sccs, counter);
            }
        }
        return sccs;
    }

    private static void strongConnect(
            final String v,
            final Map<String, Set<String>> graph,
            final Map<String, Integer> index,
            final Map<String, Integer> lowlink,
            final Set<String> onStack,
            final Deque<String> stack,
            final List<List<String>> sccs,
            final int[] counter) {
        index.put(v, counter[0]);
        lowlink.put(v, counter[0]);
        counter[0]++;
        stack.push(v);
        onStack.add(v);

        for (final String w : graph.getOrDefault(v, Collections.<String>emptySet())) {
            if (!index.containsKey(w)) {
                strongConnect(w, graph, index, lowlink, onStack, stack, sccs, counter);
                lowlink.put(v, Math.min(lowlink.get(v), lowlink.get(w)));
            } else if (onStack.contains(w)) {
                lowlink.put(v, Math.min(lowlink.get(v), index.get(w)));
            }
        }

        if (lowlink.get(v).equals(index.get(v))) {
            final List<String> component = new ArrayList<String>();
            while (true) {
                final String w = stack.pop();
                onStack.remove(w);
                component.add(w);
                if (w.equals(v)) {
                    break;
                }
            }
            Collections.sort(component);
            sccs.add(component);
        }
    }

    @Test
    public void lintMainSourcesFormStrictlyAcyclicGraphWithMaxSccOne() throws IOException {
        final Map<String, String> sources = loadMainSources();
        assertFalse(
                "Legacy monolithic ParchmentLintSupport must stay retired",
                sources.containsKey("ParchmentLintSupport"));

        final Map<String, Set<String>> graph = buildDependencyGraph(sources);
        final List<List<String>> sccs = tarjanSccs(graph);
        final List<List<String>> cycles = new ArrayList<List<String>>();
        for (final List<String> scc : sccs) {
            if (scc.size() > 1) {
                cycles.add(scc);
            }
        }
        assertTrue(
                "Expected Tarjan max SCC = 1 (zero cycles) across lint/src/main/java, found: "
                        + cycles,
                cycles.isEmpty());
    }

    @Test
    public void helperAndDetectorLayeringIsStrictlyUnidirectional() throws IOException {
        final Map<String, String> sources = loadMainSources();
        final Map<String, Set<String>> graph = buildDependencyGraph(sources);

        assertEquals(
                "ParchmentSymbolCatalog must have zero dependencies on other lint classes",
                Collections.emptySet(),
                graph.get("ParchmentSymbolCatalog"));

        assertTrue(
                "UastCallAndSetterResolver may depend only on ParchmentSymbolCatalog, got: "
                        + graph.get("UastCallAndSetterResolver"),
                Collections.singleton("ParchmentSymbolCatalog")
                        .containsAll(graph.get("UastCallAndSetterResolver")));

        final Set<String> allowedForComposeSupport =
                new HashSet<String>(
                        Arrays.asList("ParchmentSymbolCatalog", "UastCallAndSetterResolver"));
        assertTrue(
                "UastComposeAndSymbolSupport may depend only on catalog & call resolver, got: "
                        + graph.get("UastComposeAndSymbolSupport"),
                allowedForComposeSupport.containsAll(graph.get("UastComposeAndSymbolSupport")));

        assertTrue(
                "SinkAnalysisState may depend only on SinkOriginResolver, got: "
                        + graph.get("SinkAnalysisState"),
                Collections.singleton("SinkOriginResolver")
                        .containsAll(graph.get("SinkAnalysisState")));

        for (final String analyzer :
                Arrays.asList(
                        "SinkOriginResolver",
                        "SinkAnalysisState",
                        "SinkExpressionSupport",
                        "SinkLifecycleVisitor",
                        "SinkLifecycleAnalyzer")) {
            for (final String dep : graph.get(analyzer)) {
                assertFalse(
                        analyzer + " must not depend on detector or registry: " + dep,
                        dep.endsWith("Detector") || "ParchmentIssueRegistry".equals(dep));
            }
        }

        for (final Map.Entry<String, Set<String>> entry : graph.entrySet()) {
            if (entry.getKey().endsWith("Detector")) {
                for (final String dep : entry.getValue()) {
                    assertFalse(
                            "Detector "
                                    + entry.getKey()
                                    + " must not depend on another detector or registry: "
                                    + dep,
                            dep.endsWith("Detector") || "ParchmentIssueRegistry".equals(dep));
                }
            }
        }
    }

    @Test
    public void parchmentFqcnLiteralsLiveExclusivelyInParchmentSymbolCatalog() throws IOException {
        final Map<String, String> sources = loadMainSources();
        final List<String> violations = new ArrayList<String>();
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            final String className = entry.getKey();
            if ("ParchmentSymbolCatalog".equals(className)) {
                continue;
            }
            final Matcher m = HARDCODED_PARCHMENT_FQCN.matcher(entry.getValue());
            while (m.find()) {
                violations.add(className + ": " + m.group());
            }
        }
        assertTrue(
                "Hardcoded mobi.parchment.* FQCN literals outside ParchmentSymbolCatalog: "
                        + violations,
                violations.isEmpty());
    }

    @Test
    public void lintMainSourceFilesStayWithinProductionFileLineCeiling() throws IOException {
        final Path dir = resolveLintMainJava();
        final List<String> violations = new ArrayList<String>();
        Files.walk(dir)
                .filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().endsWith(".java"))
                .sorted()
                .forEach(p -> {
                    try {
                        final int lines = Files.readAllLines(p, StandardCharsets.UTF_8).size();
                        if (lines > MAX_PRODUCTION_FILE_LINES) {
                            violations.add(
                                    p.getFileName()
                                            + " ("
                                            + lines
                                            + " > "
                                            + MAX_PRODUCTION_FILE_LINES
                                            + " LOC)");
                        }
                    } catch (final IOException e) {
                        throw new RuntimeException(e);
                    }
                });
        assertTrue(
                "Production lint source file(s) exceed "
                        + MAX_PRODUCTION_FILE_LINES
                        + " LOC ceiling: "
                        + violations,
                violations.isEmpty());
    }
}
