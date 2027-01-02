// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Verifies the {@link HelperId} transitive dependency DAG, import completeness/minimalism, and
 * {@code javac --release 17 -Xlint:all -Werror} compilation of every runtime helper template.
 */
public final class RuntimeHelperTemplatesTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void helperDependencyGraphIsStrictlyAcyclic() {
        final Map<HelperId, Integer> state = new HashMap<>();
        for (final HelperId helper : HelperId.values()) {
            assertAcyclic(helper, state);
        }
    }

    @Test
    public void everyHelperIdClosureCompilesCleanlyWithXlintWerrorAndNoUnusedImports()
            throws IOException {
        for (final HelperId helper : HelperId.values()) {
            final EnumSet<HelperId> closure = HelperId.resolveClosure(EnumSet.of(helper));
            final String className = "HelperProbe_" + helper.name();
            final String source = renderProbeClass(className, false, closure);

            final Path srcRoot = tempFolder.newFolder("src-" + helper.name()).toPath();
            final Path outRoot = tempFolder.newFolder("out-" + helper.name()).toPath();
            CompilerTestHarness.compileWithAndroidStubs(
                    srcRoot, outRoot, "com.example.probe", className, source);

            final StringBuilder helpersOnly = new StringBuilder();
            RuntimeHelperTemplates.appendHelpers(helpersOnly, false, closure);
            final String helperCode = helpersOnly.toString();
            for (final String imp : HelperId.collectImports(closure)) {
                final String simpleName = imp.substring(imp.lastIndexOf('.') + 1);
                assertThat(helperCode)
                        .as(
                                "Helper closure for %s declares import %s which must be referenced"
                                        + " in emitted helper source",
                                helper, imp)
                        .containsPattern("\\b" + Pattern.quote(simpleName) + "\\b");
            }
        }
    }

    @Test
    public void fullHelperSetCompilesCleanlyForBothRootMarginVariants() throws IOException {
        final EnumSet<HelperId> allHelpers = EnumSet.allOf(HelperId.class);
        for (final boolean rootNeedsMargins : new boolean[] {false, true}) {
            final String suffix = rootNeedsMargins ? "Margins" : "Plain";
            final String className = "AllHelpersProbe" + suffix;
            final String source = renderProbeClass(className, rootNeedsMargins, allHelpers);

            final Path srcRoot = tempFolder.newFolder("src-all-" + suffix).toPath();
            final Path outRoot = tempFolder.newFolder("out-all-" + suffix).toPath();
            CompilerTestHarness.compileWithAndroidStubs(
                    srcRoot, outRoot, "com.example.probe", className, source);
        }
    }

    @Test
    public void inflaterFallbackEmitterCompilesCleanlyForSameAndDifferentPackages()
            throws IOException {
        final String samePkg =
                InflaterFallbackEmitter.generate(
                        "complex_row",
                        "mobi.parchment.sample",
                        "SamePkgFallbackFactory",
                        "mobi.parchment.sample");
        assertThat(samePkg).doesNotContain("import mobi.parchment.sample.R;");
        CompilerTestHarness.compileWithAndroidStubs(
                tempFolder.newFolder("src-fallback-same").toPath(),
                tempFolder.newFolder("out-fallback-same").toPath(),
                "mobi.parchment.sample",
                "SamePkgFallbackFactory",
                samePkg);

        final String diffPkg =
                InflaterFallbackEmitter.generate(
                        "complex_row",
                        "com.example.generated",
                        "DiffPkgFallbackFactory",
                        "mobi.parchment.sample");
        assertThat(diffPkg).contains("import mobi.parchment.sample.R;");
        CompilerTestHarness.compileWithAndroidStubs(
                tempFolder.newFolder("src-fallback-diff").toPath(),
                tempFolder.newFolder("out-fallback-diff").toPath(),
                "com.example.generated",
                "DiffPkgFallbackFactory",
                diffPkg);
    }

    private static String renderProbeClass(
            final String className,
            final boolean rootNeedsMargins,
            final Set<HelperId> resolvedHelpers) {
        final TreeSet<String> imports = new TreeSet<>();
        imports.add("android.content.Context");
        imports.add("android.view.View");
        imports.add("android.view.ViewGroup");
        imports.add("android.widget.FrameLayout");
        imports.add("android.widget.LinearLayout");
        imports.add("android.widget.RelativeLayout");
        imports.add("java.util.Objects");
        imports.add(AndroidAttributeTables.TYPED_VIEW_FACTORY_FQCN);
        imports.addAll(HelperId.collectImports(resolvedHelpers));

        final StringBuilder out = new StringBuilder(4096);
        RuntimeHelperTemplates.appendFileHeader(out, "com.example.probe", imports);
        out.append("public final class ")
                .append(className)
                .append(" implements TypedViewFactory {\n");
        out.append("    @Override\n");
        out.append(
                "    public View createView(final Context context, final ViewGroup parent, final"
                        + " int viewType) {\n");
        out.append("        Objects.requireNonNull(context, \"context\");\n");
        out.append("        final View root = new View(context);\n");
        out.append("        root.setLayoutParams(createRootLayoutParams(parent, 0, 0));\n");
        out.append("        return root;\n");
        out.append("    }\n");
        RuntimeHelperTemplates.appendHelpers(out, rootNeedsMargins, resolvedHelpers);
        out.append("}\n");
        return out.toString();
    }

    private static void assertAcyclic(final HelperId node, final Map<HelperId, Integer> state) {
        final int current = state.getOrDefault(node, 0);
        if (current == 2) {
            return;
        }
        assertThat(current).as("Cycle detected in HelperId DAG involving %s", node).isNotEqualTo(1);
        state.put(node, 1);
        for (final HelperId dep : node.directDependencies()) {
            assertAcyclic(dep, state);
        }
        state.put(node, 2);
    }
}
