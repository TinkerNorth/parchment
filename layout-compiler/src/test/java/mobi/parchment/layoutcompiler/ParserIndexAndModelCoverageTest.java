// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Pure-JVM unit tests covering remaining edge branches in {@link XmlAttribute}, {@link XmlElement},
 * {@link LayoutJavaGenerator}, {@link LayoutXmlParser}, {@link Identifiers}, {@link
 * LayoutResourceIndex}, {@link IncludeExpander}, {@link LayoutCompiler}, and {@link
 * LayoutCompilationException}.
 */
public final class ParserIndexAndModelCoverageTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static final String SIMPLE_VIEW =
            "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\" />\n";

    @Test
    public void xmlAttributeAndXmlElementCoverAllEqualsHashCodeAndToStringBranches() {
        final XmlAttribute plain = new XmlAttribute(null, "style", "style", "@style/A");
        assertThat(plain.getNamespaceUri()).isEmpty();
        assertThat(plain.toString()).isEqualTo("style=\"@style/A\"");
        assertThat(plain.equals(plain)).isTrue();
        assertThat(plain.equals("not-an-attr")).isFalse();
        assertThat(plain.equals(null)).isFalse();
        assertThat(plain)
                .isEqualTo(new XmlAttribute("", "style", "style", "@style/A"))
                .hasSameHashCodeAs(new XmlAttribute("", "style", "style", "@style/A"))
                .isNotEqualTo(new XmlAttribute("urn:x", "style", "style", "@style/A"))
                .isNotEqualTo(new XmlAttribute("", "other", "style", "@style/A"))
                .isNotEqualTo(new XmlAttribute("", "style", "x:style", "@style/A"))
                .isNotEqualTo(new XmlAttribute("", "style", "style", "@style/B"));

        final XmlElement childA = new XmlElement("View", 3, List.of(), List.of());
        final XmlElement childB = new XmlElement("Space", 3, List.of(), List.of());
        final XmlElement elem = new XmlElement("FrameLayout", 1, List.of(plain), List.of(childA));
        assertThat(elem.equals(elem)).isTrue();
        assertThat(elem.equals("not-an-elem")).isFalse();
        assertThat(elem.equals(null)).isFalse();
        assertThat(elem)
                .isEqualTo(new XmlElement("FrameLayout", 1, List.of(plain), List.of(childA)))
                .hasSameHashCodeAs(
                        new XmlElement("FrameLayout", 1, List.of(plain), List.of(childA)))
                .isNotEqualTo(new XmlElement("FrameLayout", 2, List.of(plain), List.of(childA)))
                .isNotEqualTo(new XmlElement("LinearLayout", 1, List.of(plain), List.of(childA)))
                .isNotEqualTo(new XmlElement("FrameLayout", 1, List.of(), List.of(childA)))
                .isNotEqualTo(new XmlElement("FrameLayout", 1, List.of(plain), List.of(childB)));
    }

    @Test
    public void layoutJavaGeneratorAndLayoutXmlParserCoverOverloadsNullSourcesAndIoError() {
        final XmlElement parsedFromNull = LayoutXmlParser.parse(null, SIMPLE_VIEW);
        final XmlElement parsedFromEmpty = LayoutXmlParser.parse("", SIMPLE_VIEW);
        assertThat(parsedFromNull).isEqualTo(parsedFromEmpty);

        // Public 5-arg generate() overload + null/empty sourceName in internal generate()
        final String publicGen =
                LayoutJavaGenerator.generate(
                        parsedFromNull,
                        "card_row",
                        "com.example.gen",
                        "CardRowFactory",
                        "com.example");
        final String nullSourceGen =
                LayoutJavaGenerator.generate(
                        parsedFromNull,
                        null,
                        "card_row",
                        "com.example.gen",
                        "CardRowFactory",
                        "com.example");
        final String emptySourceGen =
                LayoutJavaGenerator.generate(
                        parsedFromNull,
                        "",
                        "card_row",
                        "com.example.gen",
                        "CardRowFactory",
                        "com.example");
        assertThat(publicGen).isEqualTo(nullSourceGen).isEqualTo(emptySourceGen);

        // InputStream IOException is wrapped as non-fallback LayoutCompilationException
        final InputStream brokenStream =
                new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("simulated disk failure");
                    }
                };
        assertThatThrownBy(() -> LayoutXmlParser.parse("broken.xml", brokenStream))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isFalse();
                    assertThat(lce.getLineNumber()).isEqualTo(-1);
                    assertThat(lce.getMessage()).contains("simulated disk failure");
                });

        // Public LayoutCompilationException constructor + null/empty sourceName + null detail
        final LayoutCompilationException custom = new LayoutCompilationException(null, -1, null);
        assertThat(custom.isFallbackEligible()).isTrue();
        assertThat(custom.getLineNumber()).isEqualTo(-1);
        assertThat(custom.getMessage()).isEqualTo("<layout>: Layout compilation failed");
        final LayoutCompilationException emptySrc =
                new LayoutCompilationException("", 0, "custom detail");
        assertThat(emptySrc.getMessage()).isEqualTo("<layout>: custom detail");
    }

    @Test
    public void identifiersCoverAllValidationAndNormalizationEdgeBranches() {
        assertThat(Identifiers.isValidLayoutName(null)).isFalse();
        assertThat(Identifiers.isValidClassName(null)).isFalse();
        assertThat(Identifiers.isValidClassName("false")).isFalse();

        assertThat(Identifiers.isValidPackageName(null)).isFalse();
        assertThat(Identifiers.isValidPackageName("")).isFalse();
        assertThat(Identifiers.isValidPackageName("com..example")).isFalse();
        assertThat(Identifiers.isValidPackageName("com.class.app")).isFalse();
        assertThat(Identifiers.isValidPackageName("com.example.app")).isTrue();

        assertThat(Identifiers.isValidFqcn(null)).isFalse();
        assertThat(Identifiers.isValidFqcn("")).isFalse();
        assertThat(Identifiers.isValidFqcn("SingleClass")).isFalse();
        assertThat(Identifiers.isValidFqcn("com.class.Widget")).isFalse();
        assertThat(Identifiers.isValidFqcn("com.example.record")).isFalse();
        assertThat(Identifiers.isValidFqcn("com.example.Widget")).isTrue();

        assertThat(Identifiers.normalizeStyleName(null)).isNull();
        assertThat(Identifiers.normalizeStyleName("class")).isNull();
        assertThat(Identifiers.normalizeStyleName("123Bad")).isNull();
        assertThat(Identifiers.normalizeStyleName("Card.Title")).isEqualTo("Card_Title");

        // Double underscore skips empty split segment cleanly
        assertThat(Identifiers.toFactoryClassName("a__b_c")).isEqualTo("ABCFactory");
    }

    @Test
    public void layoutResourceIndexFiltersNullMissingDirectoryShortAndInvalidFiles()
            throws IOException {
        final Path root = tempFolder.newFolder("idx").toPath();
        final Path missing = root.resolve("layout/missing.xml");
        final Path dir = Files.createDirectories(root.resolve("layout/subdir.xml"));
        final Path dotXml = writeFile(root, "layout/.xml", SIMPLE_VIEW);
        final Path validBase = writeFile(root, "layout/card.xml", SIMPLE_VIEW);
        final Path qualDotXml = writeFile(root, "layout-land/.xml", SIMPLE_VIEW);
        final Path qualTxt = writeFile(root, "layout-land/readme.txt", "hi");
        final Path qualBadName = writeFile(root, "layout-land/BadName.xml", SIMPLE_VIEW);
        final Path qualValid = writeFile(root, "layout-land/card.xml", SIMPLE_VIEW);

        final LayoutResourceIndex index =
                LayoutResourceIndex.fromPaths(
                        Arrays.asList(null, missing, dir, dotXml, validBase),
                        Arrays.asList(
                                null, missing, dir, qualDotXml, qualTxt, qualBadName, qualValid));

        assertThat(index.findBaseLayout("card")).isEqualTo(validBase.toAbsolutePath().normalize());
        assertThat(index.findQualifiedOverrides("card").descriptors())
                .containsExactly("layout-land/card.xml");
    }

    @Test
    public void includeExpanderAndLayoutCompilerCoverRemainingEdgePaths() throws IOException {
        // Un-namespaced non-layout attr, foreign namespace attr, missing layout_width, non-@layout/
        // ref
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\""
                        + " android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/leaf\" extra=\"1\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:3:",
                "Unsupported attribute 'extra' on <include>");
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    xmlns:app=\"http://schemas.android.com/apk/res-auto\"\n"
                        + "    android:layout_width=\"match_parent\""
                        + " android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/leaf\" app:foo=\"1\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported attribute 'app:foo' on <include>");
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\""
                        + " android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/leaf\""
                        + " android:layout_height=\"wrap_content\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:3:",
                "must specify both android:layout_width and android:layout_height");
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\""
                        + " android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"plain_ref\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:3:",
                "Unsupported value 'plain_ref' for layout");

        // <include> targeting <merge> with visibility and with layout_* overrides
        final Map<String, String> mergeMap =
                Map.of(
                        "m",
                        "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" />\n"
                                + "</merge>\n");
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"1dp\""
                                    + " android:layout_height=\"1dp\">\n"
                                    + "    <include layout=\"@layout/m\""
                                    + " android:visibility=\"gone\" />\n"
                                    + "</FrameLayout>\n",
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                mergeMap::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("targeting <merge>");

        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"1dp\""
                                    + " android:layout_height=\"1dp\">\n"
                                    + "    <include layout=\"@layout/m\""
                                    + " android:layout_width=\"1dp\" android:layout_height=\"1dp\""
                                    + " />\n"
                                    + "</FrameLayout>\n",
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                mergeMap::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("targeting <merge>");

        // Direct IncludeExpander with null root and null/empty sourceName in ResolvedInclude
        final XmlElement outerWithInclude =
                LayoutXmlParser.parse(
                        "outer.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\">\n"
                                + "    <include layout=\"@layout/part\" />\n"
                                + "</FrameLayout>\n");
        final XmlElement partElem = LayoutXmlParser.parse("part.xml", SIMPLE_VIEW);
        assertThatThrownBy(() ->
                        IncludeExpander.expandRoot(
                                outerWithInclude,
                                "outer.xml",
                                "outer",
                                (name, src, line) -> new ResolvedInclude(name, "part.xml", null)))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("was not found");
        assertThat(
                        IncludeExpander.expandRoot(
                                        outerWithInclude,
                                        "outer.xml",
                                        "outer",
                                        (name, src, line) ->
                                                new ResolvedInclude(name, null, partElem))
                                .children
                                .get(0)
                                .sourceName)
                .isEqualTo("part.xml");
        assertThat(
                        IncludeExpander.expandRoot(
                                        outerWithInclude,
                                        "outer.xml",
                                        "outer",
                                        (name, src, line) ->
                                                new ResolvedInclude(name, "", partElem))
                                .children
                                .get(0)
                                .sourceName)
                .isEqualTo("part.xml");

        // LayoutCompiler.compile(Path, ..., Function<String, Path>) resolver paths + compileElement
        final Path dir = tempFolder.newFolder("compiler-paths").toPath();
        final Path outerFile =
                writeFile(
                        dir,
                        "outer.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\">\n"
                                + "    <include layout=\"@layout/part\" />\n"
                                + "</FrameLayout>\n");
        final Path partFile = writeFile(dir, "part.xml", SIMPLE_VIEW);
        final Path missingFile = dir.resolve("missing.xml");

        assertThat(
                        LayoutCompiler.compile(
                                outerFile,
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                name -> "part".equals(name) ? partFile : null))
                .contains("final View v1 = new View(context);");
        assertThatThrownBy(() ->
                        LayoutCompiler.compile(
                                outerFile,
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                name -> null))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("was not found");
        assertThatThrownBy(() ->
                        LayoutCompiler.compile(
                                outerFile,
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                name -> missingFile))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("was not found");
        assertThat(
                        LayoutCompiler.compileElement(
                                partElem,
                                "part.xml",
                                "part",
                                "com.example.gen",
                                "PartFactory",
                                "com.example",
                                false))
                .contains("public final class PartFactory");
    }

    private static Path writeFile(final Path root, final String relPath, final String content)
            throws IOException {
        final Path path = root.resolve(relPath);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }
}
