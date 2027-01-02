// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
 * Pure-JVM architecture law asserting that top-level classes in {@code mobi.parchment.engine} form
 * a strictly acyclic directed graph (Tarjan max SCC size == 1).
 */
public final class EngineAcyclicityTest {

    private static final Pattern IDENTIFIER_PATTERN =
            Pattern.compile("\\b[A-Za-z_][A-Za-z0-9_]*\\b");

    @Test
    public void engineTopLevelClassesFormStrictlyAcyclicDag() throws IOException {
        final File repoRoot = resolveRepoRoot();
        final File engineDir = new File(repoRoot, "library/src/main/java/mobi/parchment/engine");
        final File[] entries = engineDir.listFiles();
        assertTrue("Missing engine source directory " + engineDir, entries != null);
        Arrays.sort(entries);

        final Map<String, File> classFiles = new TreeMap<String, File>();
        for (int index = 0; index < entries.length; index++) {
            final File entry = entries[index];
            final String name = entry.getName();
            if (!entry.isFile() || !name.endsWith(".java") || "package-info.java".equals(name)) {
                continue;
            }
            classFiles.put(name.substring(0, name.length() - ".java".length()), entry);
        }
        assertTrue("Expected engine sources in " + engineDir, classFiles.size() >= 25);

        final Map<String, Set<String>> graph = new TreeMap<String, Set<String>>();
        for (final String className : classFiles.keySet()) {
            graph.put(className, new TreeSet<String>());
        }

        for (final Map.Entry<String, File> entry : classFiles.entrySet()) {
            final String sourceClass = entry.getKey();
            final String raw =
                    new String(
                            Files.readAllBytes(entry.getValue().toPath()), StandardCharsets.UTF_8);
            final String stripped = stripCommentsAndStrings(raw);
            final Matcher matcher = IDENTIFIER_PATTERN.matcher(stripped);
            final Set<String> edges = graph.get(sourceClass);
            while (matcher.find()) {
                final String token = matcher.group();
                if (!token.equals(sourceClass) && classFiles.containsKey(token)) {
                    edges.add(token);
                }
            }
        }

        final List<List<String>> sccs = computeTarjanSccs(graph);
        final List<List<String>> cycles = new ArrayList<List<String>>();
        for (int index = 0; index < sccs.size(); index++) {
            final List<String> component = sccs.get(index);
            if (component.size() > 1) {
                cycles.add(component);
            }
        }
        assertTrue(
                "Intra-package cycles detected in mobi.parchment.engine (Tarjan max SCC must be 1):"
                        + " "
                        + cycles,
                cycles.isEmpty());
    }

    @Test
    public void tarjanDetectorCatchesCyclesAndIgnoresCommentsAndStrings() {
        final Map<String, Set<String>> cyclic = new TreeMap<String, Set<String>>();
        cyclic.put("Alpha", new TreeSet<String>(Collections.singletonList("Beta")));
        cyclic.put("Beta", new TreeSet<String>(Collections.singletonList("Gamma")));
        cyclic.put("Gamma", new TreeSet<String>(Collections.singletonList("Alpha")));
        cyclic.put("Leaf", new TreeSet<String>());

        final List<List<String>> sccs = computeTarjanSccs(cyclic);
        int maxSize = 0;
        for (int index = 0; index < sccs.size(); index++) {
            maxSize = Math.max(maxSize, sccs.get(index).size());
        }
        assertEquals(3, maxSize);

        final String code =
                "// Alpha\n"
                        + "/* Beta */ final String s = \"Gamma\";\n"
                        + "final char c = '\\'';\n"
                        + "final int x = Leaf.VALUE;\n";
        final String stripped = stripCommentsAndStrings(code);
        assertFalse(stripped.contains("Alpha"));
        assertFalse(stripped.contains("Beta"));
        assertFalse(stripped.contains("Gamma"));
        assertTrue(stripped.contains("Leaf"));
    }

    private static File resolveRepoRoot() {
        File cursor = new File(".").getAbsoluteFile();
        while (cursor != null) {
            if (new File(cursor, "settings.gradle.kts").isFile()
                    && new File(cursor, "library").isDirectory()) {
                return cursor;
            }
            cursor = cursor.getParentFile();
        }
        throw new AssertionError("Could not locate repository root from working directory");
    }

    private static List<List<String>> computeTarjanSccs(final Map<String, Set<String>> graph) {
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

    private static String stripCommentsAndStrings(final String source) {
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
                i += 2;
                while (i < length) {
                    if (source.charAt(i) == '*' && i + 1 < length && source.charAt(i + 1) == '/') {
                        i += 2;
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
                        if (source.charAt(i) == '\n') {
                            out.append('\n');
                        }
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
}
