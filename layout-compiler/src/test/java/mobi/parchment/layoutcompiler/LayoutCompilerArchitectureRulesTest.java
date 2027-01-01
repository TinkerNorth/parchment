// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * Pure-JVM bytecode architecture gate enforcing Tarjan SCC = 1 (zero cycles across all top-level
 * classes in {@code mobi.parchment.layoutcompiler}) and strict stage isolation across the 4-unit
 * compiler pipeline and Gradle plugin wiring.
 */
public final class LayoutCompilerArchitectureRulesTest {
    private static final String PACKAGE_PREFIX = "mobi/parchment/layoutcompiler/";
    private static final Pattern DESCRIPTOR_CLASS_PATTERN = Pattern.compile("L([^;]+);");
    private static final int MAX_PRODUCTION_FILE_LINES = 750;
    private static final int MAX_TEST_FILE_LINES = 600;
    private static final int MAX_STUB_FIXTURE_LINES = 200;
    private static final Map<String, Integer> LEGACY_TEST_FILE_LINE_CAPS =
            Map.of("ParchmentLayoutCompilerPluginTest.java", 1_043);

    @Test
    public void topLevelClassGraphHasZeroCyclesTarjanSccEqualsOne() throws Exception {
        final Map<String, Set<String>> internalGraph = buildTopLevelInternalDependencyGraph();
        assertThat(internalGraph)
                .containsKeys(
                        "ParchmentLayoutCompilerPlugin",
                        "AndroidVariantRegistrar",
                        "LayoutResourceTrees",
                        "GenerateLayoutFactoriesTask",
                        "LayoutResourceIndex",
                        "LayoutBatchCompiler",
                        "LayoutCompiler",
                        "LayoutJavaGenerator",
                        "IncludeExpander",
                        "ValueParser",
                        "JavaSourceWriter",
                        "WidgetAttributeEmitters",
                        "RuntimeHelperTemplates");

        final List<List<String>> cycles =
                findStronglyConnectedComponentsLargerThanOne(internalGraph);
        assertThat(cycles)
                .as("Expected zero cyclic strongly connected components in layout-compiler")
                .isEmpty();
    }

    @Test
    public void pluginAndPipelineStageBoundariesAreStrictlyRespected() throws Exception {
        final Map<String, Set<String>> allDeps = buildTopLevelAllDependenciesGraph();

        // 1. Plugin <-> AndroidVariantRegistrar bidirectional cycle is permanently broken.
        assertThat(internalDepsOf(allDeps, "AndroidVariantRegistrar"))
                .doesNotContain("ParchmentLayoutCompilerPlugin");

        // 2. ValueParser is pure and side-effect-free: zero dependency on writer or emitters.
        assertThat(internalDepsOf(allDeps, "ValueParser"))
                .doesNotContain(
                        "JavaSourceWriter",
                        "WidgetAttributeEmitters",
                        "BaseViewEmitter",
                        "TextViewEmitter",
                        "ImageViewEmitter",
                        "CompoundViewEmitter",
                        "LayoutParamsEmitter",
                        "MarginEmitter",
                        "PaddingEmitter",
                        "RuntimeHelperTemplates",
                        "DefStyleHelperTemplates",
                        "TextAppearanceHelperTemplates",
                        "ColorAndThemeHelperTemplates",
                        "InflaterFallbackEmitter",
                        "LayoutJavaGenerator");

        // 3. Stage 1 IncludeExpander never depends on value parsing, writer, emitters, or
        // templates.
        assertThat(internalDepsOf(allDeps, "IncludeExpander"))
                .doesNotContain(
                        "ValueParser",
                        "JavaSourceWriter",
                        "WidgetAttributeEmitters",
                        "RuntimeHelperTemplates",
                        "LayoutJavaGenerator");

        // 4. Stage 4 templates never depend back on writer, emitters, expander, or value parser.
        for (final String templateClass :
                List.of(
                        "RuntimeHelperTemplates",
                        "DefStyleHelperTemplates",
                        "TextAppearanceHelperTemplates",
                        "ColorAndThemeHelperTemplates")) {
            assertThat(internalDepsOf(allDeps, templateClass))
                    .doesNotContain(
                            "JavaSourceWriter",
                            "ValueParser",
                            "IncludeExpander",
                            "WidgetAttributeEmitters",
                            "LayoutJavaGenerator");
        }

        // 5. LayoutCompiler never reaches into LayoutJavaGenerator inner classes.
        final Set<String> layoutCompilerRaw = allDeps.getOrDefault("LayoutCompiler", Set.of());
        assertThat(layoutCompilerRaw)
                .noneMatch(dep -> dep.startsWith(PACKAGE_PREFIX + "LayoutJavaGenerator$"));

        // 6. Pure-JVM batch compiler & resource index have zero Gradle or AGP dependencies.
        for (final String pureJvmClass :
                List.of(
                        "LayoutResourceIndex",
                        "LayoutBatchCompiler",
                        "LayoutCompiler",
                        "LayoutJavaGenerator",
                        "IncludeExpander",
                        "ValueParser",
                        "JavaSourceWriter",
                        "RuntimeHelperTemplates")) {
            assertThat(allDeps.getOrDefault(pureJvmClass, Set.of()))
                    .as("%s must remain pure-JVM with zero Gradle or AGP imports", pureJvmClass)
                    .noneMatch(dep ->
                            dep.startsWith("org/gradle/") || dep.startsWith("com/android/build/"));
        }
    }

    @Test
    public void productionSourceFilesRespect750LineCeiling() throws IOException {
        final Path mainSrcDir = resolveModuleDir().resolve("src/main/java");
        assertThat(mainSrcDir).isDirectory();
        final Map<String, Integer> violations = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(mainSrcDir)) {
            final List<Path> javaFiles =
                    walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                            .sorted()
                            .toList();
            assertThat(javaFiles).isNotEmpty();
            for (final Path file : javaFiles) {
                final int lines = Files.readAllLines(file, StandardCharsets.UTF_8).size();
                if (lines > MAX_PRODUCTION_FILE_LINES) {
                    violations.put(mainSrcDir.relativize(file).toString(), lines);
                }
            }
        }
        assertThat(violations)
                .as(
                        "Production Java files in layout-compiler/src/main/java must stay <= %d"
                                + " lines",
                        MAX_PRODUCTION_FILE_LINES)
                .isEmpty();
    }

    @Test
    public void testSourceFilesRespect600LineCeilingAndStubFixturesStayExternalized()
            throws IOException {
        final Path moduleDir = resolveModuleDir();
        final Path testSrcDir = moduleDir.resolve("src/test/java");
        assertThat(testSrcDir).isDirectory();
        final Map<String, Integer> violations = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(testSrcDir)) {
            final List<Path> javaFiles =
                    walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                            .sorted()
                            .toList();
            assertThat(javaFiles).isNotEmpty();
            for (final Path file : javaFiles) {
                final String fileName = file.getFileName().toString();
                final int lines = Files.readAllLines(file, StandardCharsets.UTF_8).size();
                final int limit =
                        "AndroidStubFixture.java".equals(fileName)
                                ? MAX_STUB_FIXTURE_LINES
                                : LEGACY_TEST_FILE_LINE_CAPS.getOrDefault(
                                        fileName, MAX_TEST_FILE_LINES);
                if (lines > limit) {
                    violations.put(fileName + " (limit " + limit + ")", lines);
                }
            }
        }
        assertThat(violations)
                .as(
                        "Test Java files in layout-compiler/src/test/java must stay within their"
                                + " line ceilings")
                .isEmpty();

        final Path stubsDir = moduleDir.resolve("src/test/resources/android-stubs");
        assertThat(stubsDir).isDirectory();
        final List<String> discoveredStubs;
        try (Stream<Path> walk = Files.walk(stubsDir)) {
            discoveredStubs =
                    walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                            .map(p -> stubsDir.relativize(p).toString().replace('\\', '/'))
                            .sorted()
                            .toList();
        }
        assertThat(discoveredStubs)
                .as("AndroidStubFixture.STUB_PATHS must match src/test/resources/android-stubs/")
                .containsExactlyElementsOf(AndroidStubFixture.STUB_PATHS);
    }

    private static Path resolveModuleDir() {
        final Path direct = Path.of("src/main/java").toAbsolutePath().normalize();
        if (Files.isDirectory(direct)
                && direct.getParent() != null
                && direct.getParent().getParent() != null
                && direct.getParent().getParent().getParent() != null
                && "layout-compiler"
                        .equals(
                                direct.getParent()
                                        .getParent()
                                        .getParent()
                                        .getFileName()
                                        .toString())) {
            return direct.getParent().getParent().getParent();
        }
        final Path fromRoot = Path.of("layout-compiler").toAbsolutePath().normalize();
        assertThat(fromRoot.resolve("src/main/java")).isDirectory();
        return fromRoot;
    }

    private static Set<String> internalDepsOf(
            final Map<String, Set<String>> allDeps, final String topLevelClass) {
        final Set<String> internal = new TreeSet<>();
        for (final String raw : allDeps.getOrDefault(topLevelClass, Set.of())) {
            if (raw.startsWith(PACKAGE_PREFIX)) {
                final String target = toTopLevelSimpleName(raw);
                if (!target.equals(topLevelClass)) {
                    internal.add(target);
                }
            }
        }
        return internal;
    }

    private static Map<String, Set<String>> buildTopLevelInternalDependencyGraph()
            throws IOException, URISyntaxException {
        final Map<String, Set<String>> allDeps = buildTopLevelAllDependenciesGraph();
        final Map<String, Set<String>> graph = new TreeMap<>();
        for (final String node : allDeps.keySet()) {
            graph.put(node, internalDepsOf(allDeps, node));
        }
        return graph;
    }

    private static Map<String, Set<String>> buildTopLevelAllDependenciesGraph()
            throws IOException, URISyntaxException {
        final Path classesRoot =
                Path.of(
                        LayoutCompiler.class
                                .getProtectionDomain()
                                .getCodeSource()
                                .getLocation()
                                .toURI());
        final Path packageDir = classesRoot.resolve("mobi/parchment/layoutcompiler");
        assertThat(packageDir).isDirectory();

        final Map<String, Set<String>> rawByTopLevel = new TreeMap<>();
        try (Stream<Path> stream = Files.list(packageDir)) {
            final List<Path> classFiles =
                    stream.filter(p -> p.getFileName().toString().endsWith(".class"))
                            .sorted()
                            .toList();
            for (final Path classFile : classFiles) {
                final String fileName = classFile.getFileName().toString();
                if ("package-info.class".equals(fileName)) {
                    continue;
                }
                final String internalName =
                        PACKAGE_PREFIX + fileName.substring(0, fileName.length() - 6);
                final String topLevel = toTopLevelSimpleName(internalName);
                final Set<String> refs = parseClassFileReferences(classFile);
                rawByTopLevel.computeIfAbsent(topLevel, ignored -> new TreeSet<>()).addAll(refs);
            }
        }
        return rawByTopLevel;
    }

    private static String toTopLevelSimpleName(final String internalName) {
        final String simple = internalName.substring(PACKAGE_PREFIX.length());
        final int dollar = simple.indexOf('$');
        return dollar >= 0 ? simple.substring(0, dollar) : simple;
    }

    private static Set<String> parseClassFileReferences(final Path classFile) throws IOException {
        final Set<String> refs = new LinkedHashSet<>();
        try (DataInputStream in =
                new DataInputStream(new BufferedInputStream(Files.newInputStream(classFile)))) {
            final int magic = in.readInt();
            assertThat(magic).isEqualTo(0xCAFEBABE);
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            final int cpCount = in.readUnsignedShort();

            final String[] utf8 = new String[cpCount];
            final List<Integer> classNameIndices = new ArrayList<>();
            final List<Integer> descriptorIndices = new ArrayList<>();

            for (int i = 1; i < cpCount; i++) {
                final int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> utf8[i] = in.readUTF();
                    case 3, 4 -> in.readInt();
                    case 5, 6 -> {
                        in.readLong();
                        i++;
                    }
                    case 7 -> classNameIndices.add(in.readUnsignedShort());
                    case 8, 19, 20 -> in.readUnsignedShort();
                    case 9, 10, 11, 17, 18 -> {
                        in.readUnsignedShort();
                        in.readUnsignedShort();
                    }
                    case 12 -> {
                        in.readUnsignedShort();
                        descriptorIndices.add(in.readUnsignedShort());
                    }
                    case 15 -> {
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    }
                    case 16 -> descriptorIndices.add(in.readUnsignedShort());
                    default ->
                            throw new IllegalStateException(
                                    "Unsupported constant pool tag: " + tag);
                }
            }

            // Skip access_flags, this_class, super_class, interfaces
            in.readUnsignedShort();
            in.readUnsignedShort();
            in.readUnsignedShort();
            final int interfacesCount = in.readUnsignedShort();
            for (int i = 0; i < interfacesCount; i++) {
                in.readUnsignedShort();
            }
            readMemberDescriptors(in, utf8, descriptorIndices); // fields
            readMemberDescriptors(in, utf8, descriptorIndices); // methods
            readAttributeSignatureDescriptors(in, utf8, descriptorIndices); // class attributes

            for (final int idx : classNameIndices) {
                final String name = utf8[idx];
                if (name == null) {
                    continue;
                }
                if (name.startsWith("[")) {
                    addDescriptorRefs(name, refs);
                } else {
                    refs.add(name);
                }
            }
            for (final int idx : descriptorIndices) {
                final String desc = utf8[idx];
                if (desc != null) {
                    addDescriptorRefs(desc, refs);
                }
            }
        }
        return refs;
    }

    private static void readMemberDescriptors(
            final DataInputStream in, final String[] utf8, final List<Integer> descriptorIndices)
            throws IOException {
        final int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.readUnsignedShort(); // access_flags
            in.readUnsignedShort(); // name_index
            descriptorIndices.add(in.readUnsignedShort()); // descriptor_index
            readAttributeSignatureDescriptors(in, utf8, descriptorIndices);
        }
    }

    private static void readAttributeSignatureDescriptors(
            final DataInputStream in, final String[] utf8, final List<Integer> descriptorIndices)
            throws IOException {
        final int attrCount = in.readUnsignedShort();
        for (int i = 0; i < attrCount; i++) {
            final int nameIdx = in.readUnsignedShort();
            final int length = in.readInt();
            final String attrName = utf8[nameIdx];
            if ("Signature".equals(attrName) && length == 2) {
                descriptorIndices.add(in.readUnsignedShort());
            } else {
                skipFully(in, length);
            }
        }
    }

    private static void skipFully(final DataInputStream in, final int bytes) throws IOException {
        int remaining = bytes;
        while (remaining > 0) {
            final int skipped = in.skipBytes(remaining);
            if (skipped <= 0) {
                in.readByte();
                remaining--;
            } else {
                remaining -= skipped;
            }
        }
    }

    private static void addDescriptorRefs(final String descriptor, final Set<String> refs) {
        final Matcher matcher = DESCRIPTOR_CLASS_PATTERN.matcher(descriptor);
        while (matcher.find()) {
            refs.add(matcher.group(1));
        }
    }

    private static List<List<String>> findStronglyConnectedComponentsLargerThanOne(
            final Map<String, Set<String>> graph) {
        final Map<String, Integer> index = new HashMap<>();
        final Map<String, Integer> lowlink = new HashMap<>();
        final Set<String> onStack = new LinkedHashSet<>();
        final Deque<String> stack = new ArrayDeque<>();
        final List<List<String>> nonTrivialSccs = new ArrayList<>();
        final int[] nextIndex = {0};

        for (final String node : graph.keySet()) {
            if (!index.containsKey(node)) {
                strongConnect(
                        node, graph, index, lowlink, onStack, stack, nextIndex, nonTrivialSccs);
            }
        }
        return nonTrivialSccs;
    }

    private static void strongConnect(
            final String v,
            final Map<String, Set<String>> graph,
            final Map<String, Integer> index,
            final Map<String, Integer> lowlink,
            final Set<String> onStack,
            final Deque<String> stack,
            final int[] nextIndex,
            final List<List<String>> nonTrivialSccs) {
        final int currentIndex = nextIndex[0]++;
        index.put(v, currentIndex);
        lowlink.put(v, currentIndex);
        stack.push(v);
        onStack.add(v);

        for (final String w : graph.getOrDefault(v, Set.of())) {
            if (!graph.containsKey(w)) {
                continue;
            }
            if (!index.containsKey(w)) {
                strongConnect(w, graph, index, lowlink, onStack, stack, nextIndex, nonTrivialSccs);
                lowlink.put(v, Math.min(lowlink.get(v), lowlink.get(w)));
            } else if (onStack.contains(w)) {
                lowlink.put(v, Math.min(lowlink.get(v), index.get(w)));
            }
        }

        if (lowlink.get(v).equals(index.get(v))) {
            final List<String> component = new ArrayList<>();
            while (true) {
                final String w = stack.pop();
                onStack.remove(w);
                component.add(w);
                if (w.equals(v)) {
                    break;
                }
            }
            if (component.size() > 1) {
                nonTrivialSccs.add(component);
            }
        }
    }
}
