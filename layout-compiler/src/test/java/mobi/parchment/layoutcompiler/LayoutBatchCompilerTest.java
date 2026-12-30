// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Pure-JVM unit tests for {@link LayoutResourceIndex} and {@link LayoutBatchCompiler} verifying the
 * unified top-level and transitive {@code <include>} qualified-override and fallback paths without
 * Gradle TestKit.
 */
public final class LayoutBatchCompilerTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static final String SIMPLE_VIEW =
            "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\" />\n";

    @Test
    public void indexRespectsVariantPriorityAndFiltersInvalidEntries() throws IOException {
        final Path highRes = tempFolder.newFolder("high").toPath();
        final Path lowRes = tempFolder.newFolder("low").toPath();

        final Path highCard = writeXml(highRes, "layout/card.xml", SIMPLE_VIEW);
        final Path lowCard = writeXml(lowRes, "layout/card.xml", SIMPLE_VIEW);
        final Path lowPart = writeXml(lowRes, "layout/part.xml", SIMPLE_VIEW);
        final Path badName = writeXml(lowRes, "layout/BadName.xml", SIMPLE_VIEW);
        final Path nonXml = writeXml(lowRes, "layout/readme.txt", "hello");
        final Path landCard = writeXml(highRes, "layout-land/card.xml", SIMPLE_VIEW);
        final Path swCard = writeXml(lowRes, "layout-sw600dp/card.xml", SIMPLE_VIEW);
        final Path notLayoutDir = writeXml(lowRes, "values/card.xml", "<resources/>");

        final LayoutResourceIndex index =
                LayoutResourceIndex.fromPaths(
                        List.of(highCard, lowCard, lowPart, badName, nonXml),
                        List.of(swCard, landCard, notLayoutDir));

        assertThat(index.findBaseLayout("card")).isEqualTo(highCard.toAbsolutePath().normalize());
        assertThat(index.findBaseLayout("part")).isEqualTo(lowPart.toAbsolutePath().normalize());
        assertThat(index.findBaseLayout("BadName")).isNull();
        assertThat(index.findBaseLayout("readme")).isNull();

        final LayoutResourceIndex.QualifiedOverrides overrides =
                index.findQualifiedOverrides("card");
        assertThat(overrides).isNotNull();
        assertThat(overrides.descriptors())
                .containsExactly("layout-land/card.xml", "layout-sw600dp/card.xml");
        assertThat(overrides.paths())
                .containsExactlyInAnyOrder(
                        landCard.toAbsolutePath().normalize(), swCard.toAbsolutePath().normalize());
    }

    @Test
    public void overlayReplacesTheTransitiveIncludeGraphAndOnlyItsOwnerCanFallBack()
            throws IOException {
        final Path high = tempFolder.newFolder("overlay").toPath();
        final Path low = tempFolder.newFolder("base").toPath();
        final Path card = writeXml(low, "layout/card.xml", frameIncluding("header"));
        final Path standalone = writeXml(low, "layout/standalone.xml", SIMPLE_VIEW);
        final Path oldHeader = writeXml(low, "layout/header.xml", frameIncluding("old_badge"));
        final Path oldBadge = writeXml(low, "layout/old_badge.xml", SIMPLE_VIEW);
        final Path oldLand = writeXml(low, "layout-land/old_badge.xml", SIMPLE_VIEW);
        final Path header = writeXml(high, "layout/header.xml", frameIncluding("wrapper"));
        final Path wrapper =
                writeXml(
                        low,
                        "layout/wrapper.xml",
                        "<merge><include layout=\"@layout/badge\" /></merge>");
        final Path badge =
                writeXml(low, "layout/badge.xml", SIMPLE_VIEW.replace("<View", "<Space"));
        final Map<String, String> layouts = new LinkedHashMap<>();
        layouts.put("standalone", "AStandaloneFactory");
        layouts.put("card", "ZCardFactory");

        // The old branch has a qualified leaf. It must not poison the selected static graph.
        final List<Path> bases =
                List.of(header, oldHeader, oldBadge, wrapper, badge, standalone, card);
        final LayoutResourceIndex index = LayoutResourceIndex.fromPaths(bases, List.of(oldLand));
        final Map<String, String> generated =
                LayoutBatchCompiler.compileBatch(
                        index, layouts, "com.example.gen", "com.example", false);
        assertThat(generated.keySet()).containsExactly("ZCardFactory", "AStandaloneFactory");
        assertThat(generated.get("ZCardFactory"))
                .contains("new Space(context)")
                .doesNotContain("LayoutInflater");

        final Path wide = writeXml(high, "layout-sw600dp/badge.xml", SIMPLE_VIEW);
        final LayoutResourceIndex qualified =
                LayoutResourceIndex.fromPaths(bases, List.of(oldLand, wide));
        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                qualified, layouts, "com.example.gen", "com.example", false))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("wrapper.xml")
                .hasMessageContaining("layout-sw600dp/badge.xml")
                .hasMessageNotContaining("old_badge");
        final Map<String, String> fallback =
                LayoutBatchCompiler.compileBatch(
                        qualified, layouts, "com.example.gen", "com.example", true);
        assertThat(fallback.get("ZCardFactory"))
                .contains("LayoutInflater.from(context).inflate(R.layout.card, parent, false)")
                .doesNotContain("new Space(context)");
        assertThat(fallback.get("AStandaloneFactory"))
                .isEqualTo(generated.get("AStandaloneFactory"));
    }

    private static String frameIncluding(final String name) {
        return "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\""
                + " android:layout_width=\"match_parent\" android:layout_height=\"wrap_content\">"
                + "<include layout=\"@layout/"
                + name
                + "\" /></FrameLayout>";
    }

    @Test
    public void topLevelQualifiedOverrideFailsStrictlyAndFallsBackWhenEnabled() throws IOException {
        final Path res = tempFolder.newFolder("res-top").toPath();
        final Path base = writeXml(res, "layout/hero_row.xml", SIMPLE_VIEW);
        final Path land = writeXml(res, "layout-land/hero_row.xml", SIMPLE_VIEW);
        final Path sw600 = writeXml(res, "layout-sw600dp/hero_row.xml", SIMPLE_VIEW);

        final LayoutResourceIndex index =
                LayoutResourceIndex.fromPaths(List.of(base), List.of(sw600, land));

        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                index,
                                Map.of("hero_row", "HeroRowFactory"),
                                "com.example.gen",
                                "com.example",
                                false))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isTrue();
                    assertThat(lce.getMessage())
                            .contains("hero_row")
                            .contains("layout-land/hero_row.xml, layout-sw600dp/hero_row.xml");
                });

        final Map<String, String> generated =
                LayoutBatchCompiler.compileBatch(
                        index,
                        Map.of("hero_row", "HeroRowFactory"),
                        "com.example.gen",
                        "com.example",
                        true);
        assertThat(generated).containsOnlyKeys("HeroRowFactory");
        assertThat(generated.get("HeroRowFactory"))
                .contains("LayoutInflater.from(context).inflate(R.layout.hero_row, parent, false)");
    }

    @Test
    public void transitiveIncludeQualifiedOverrideFailsStrictlyAndFallsBackWhenEnabled()
            throws IOException {
        final Path res = tempFolder.newFolder("res-inc").toPath();
        final Path outer =
                writeXml(
                        res,
                        "layout/outer_row.xml",
                        "<LinearLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\">\n"
                                + "    <include layout=\"@layout/middle_part\" />\n"
                                + "</LinearLayout>\n");
        final Path middle =
                writeXml(
                        res,
                        "layout/middle_part.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\">\n"
                                + "    <include layout=\"@layout/leaf_badge\" />\n"
                                + "</FrameLayout>\n");
        final Path leaf = writeXml(res, "layout/leaf_badge.xml", SIMPLE_VIEW);
        final Path leafSw600 = writeXml(res, "layout-sw600dp/leaf_badge.xml", SIMPLE_VIEW);

        final LayoutResourceIndex index =
                LayoutResourceIndex.fromPaths(List.of(outer, middle, leaf), List.of(leafSw600));

        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                index,
                                Map.of("outer_row", "OuterRowFactory"),
                                "com.example.gen",
                                "com.example",
                                false))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isTrue();
                    assertThat(lce.getMessage())
                            .contains("middle_part.xml:4:")
                            .contains("outer_row")
                            .contains("leaf_badge")
                            .contains("layout-sw600dp/leaf_badge.xml");
                });

        final Map<String, String> generated =
                LayoutBatchCompiler.compileBatch(
                        index,
                        Map.of("outer_row", "OuterRowFactory"),
                        "com.example.gen",
                        "com.example",
                        true);
        assertThat(generated.get("OuterRowFactory"))
                .contains(
                        "LayoutInflater.from(context).inflate(R.layout.outer_row, parent, false)");
    }

    @Test
    public void malformedOrXxeOverrideAlwaysFailsEvenInFallbackMode() throws IOException {
        final String xxePayload =
                "<?xml version=\"1.0\"?>\n"
                        + "<!DOCTYPE a [ <!ENTITY b SYSTEM \"file:///etc/passwd\"> ]>\n"
                        + "<View/>\n";

        final Path topRes = tempFolder.newFolder("res-xxe-top").toPath();
        final Path topBase = writeXml(topRes, "layout/card.xml", SIMPLE_VIEW);
        final Path topQual = writeXml(topRes, "layout-land/card.xml", xxePayload);
        final LayoutResourceIndex topIndex =
                LayoutResourceIndex.fromPaths(List.of(topBase), List.of(topQual));

        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                topIndex,
                                Map.of("card", "CardFactory"),
                                "com.example.gen",
                                "com.example",
                                true))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex ->
                        assertThat(((LayoutCompilationException) ex).isFallbackEligible())
                                .isFalse());

        final Path incRes = tempFolder.newFolder("res-xxe-inc").toPath();
        final Path outer =
                writeXml(
                        incRes,
                        "layout/outer.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\">\n"
                                + "    <include layout=\"@layout/part\" />\n"
                                + "</FrameLayout>\n");
        final Path partBase = writeXml(incRes, "layout/part.xml", SIMPLE_VIEW);
        final Path partQual = writeXml(incRes, "layout-land/part.xml", "<View");
        final LayoutResourceIndex incIndex =
                LayoutResourceIndex.fromPaths(List.of(outer, partBase), List.of(partQual));

        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                incIndex,
                                Map.of("outer", "OuterFactory"),
                                "com.example.gen",
                                "com.example",
                                true))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex ->
                        assertThat(((LayoutCompilationException) ex).isFallbackEligible())
                                .isFalse());
    }

    @Test
    public void rejectsDuplicateClassNamesMissingLayoutsAndIncludeCycles() throws IOException {
        final Path res = tempFolder.newFolder("res-errors").toPath();
        final Path a =
                writeXml(
                        res,
                        "layout/a.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\">\n"
                                + "    <include layout=\"@layout/b\" />\n"
                                + "</FrameLayout>\n");
        final Path b =
                writeXml(
                        res,
                        "layout/b.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\">\n"
                                + "    <include layout=\"@layout/a\" />\n"
                                + "</FrameLayout>\n");
        final LayoutResourceIndex index = LayoutResourceIndex.fromPaths(List.of(a, b), List.of());

        assertThat(
                        LayoutBatchCompiler.compileBatch(
                                index, Map.of(), "com.example.gen", "com.example", false))
                .isEmpty();

        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                index,
                                Map.of("a", "SameFactory", "b", "SameFactory"),
                                "com.example.gen",
                                "com.example",
                                false))
                .isInstanceOf(LayoutBatchCompiler.BatchConfigurationException.class)
                .hasMessageContaining("Duplicate generated factory class name 'SameFactory'");

        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                index,
                                Map.of("missing_row", "MissingRowFactory"),
                                "com.example.gen",
                                "com.example",
                                false))
                .isInstanceOf(LayoutBatchCompiler.BatchConfigurationException.class)
                .hasMessageContaining("Configured Parchment layout 'missing_row' was not found");

        assertThatThrownBy(() ->
                        LayoutBatchCompiler.compileBatch(
                                index,
                                Map.of("a", "AFactory"),
                                "com.example.gen",
                                "com.example",
                                true))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isFalse();
                    assertThat(lce.getMessage()).contains("a -> b -> a");
                });
    }

    private static Path writeXml(final Path root, final String relPath, final String content)
            throws IOException {
        final Path path = root.resolve(relPath);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }
}
