// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class LayoutXmlParserTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void parsesNestedElementsWithLineNumbersAndNamespaces() {
        final String xml =
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    xmlns:tools=\"http://schemas.android.com/tools\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\"\n"
                    + "    tools:context=\".MainActivity\">\n"
                    + "    <TextView\n"
                    + "        style=\"@style/SuiteHeading\"\n"
                    + "        android:layout_width=\"match_parent\"\n"
                    + "        android:layout_height=\"wrap_content\" />\n"
                    + "</LinearLayout>\n";

        final XmlElement root = LayoutXmlParser.parse("sample.xml", xml);
        assertThat(root.getTag()).isEqualTo("LinearLayout");
        assertThat(root.getLineNumber()).isEqualTo(6);
        assertThat(root.getAttributes())
                .extracting(XmlAttribute::getQualifiedName)
                .containsExactly("android:layout_width", "android:layout_height", "tools:context");
        assertThat(root.getChildren()).hasSize(1);

        final XmlElement child = root.getChildren().get(0);
        assertThat(child.getTag()).isEqualTo("TextView");
        assertThat(child.getLineNumber()).isEqualTo(10);
        assertThat(child.getAttributes())
                .extracting(XmlAttribute::getLocalName)
                .containsExactly("style", "layout_width", "layout_height");
    }

    @Test
    public void rejectsDoctypeXxeEntityPayload() {
        final String xxe =
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                        + "<!DOCTYPE layout [\n"
                        + "  <!ENTITY secret SYSTEM \"file:///etc/passwd\">\n"
                        + "]>\n"
                        + "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"&secret;\" />\n";

        assertThatThrownBy(() -> LayoutXmlParser.parse("xxe.xml", xxe))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isFalse();
                    assertThat(lce.getSourceName()).isEqualTo("xxe.xml");
                    assertThat(lce.getMessage()).contains("xxe.xml:");
                });
    }

    @Test
    public void rejectsExternalSystemDoctype() {
        final String dtd =
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<!DOCTYPE LinearLayout SYSTEM \"http://evil.example/layout.dtd\">\n"
                    + "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\" />\n";

        assertThatThrownBy(() -> LayoutXmlParser.parse("dtd.xml", dtd))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex ->
                        assertThat(((LayoutCompilationException) ex).isFallbackEligible())
                                .isFalse());
    }

    @Test
    public void rejectsParameterEntityDtd() {
        final String paramEntity =
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                        + "<!DOCTYPE layout [\n"
                        + "  <!ENTITY % pe SYSTEM \"file:///etc/passwd\">\n"
                        + "  %pe;\n"
                        + "]>\n"
                        + "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n";

        assertThatThrownBy(() -> LayoutXmlParser.parse("pe.xml", paramEntity))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex ->
                        assertThat(((LayoutCompilationException) ex).isFallbackEligible())
                                .isFalse());
    }

    @Test
    public void rejectsMalformedXmlAndStrayTextAndNamespacedTags() {
        final String unclosed =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <View android:layout_width=\"match_parent\" />\n";

        assertThatThrownBy(() -> LayoutXmlParser.parse("broken.xml", unclosed))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isFalse();
                    assertThat(lce.getMessage()).contains("broken.xml:");
                });

        final String strayText =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    stray text\n"
                        + "</LinearLayout>\n";

        assertThatThrownBy(() -> LayoutXmlParser.parse("stray.xml", strayText))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isFalse();
                    assertThat(lce.getMessage()).contains("Unexpected character data");
                });

        final String namespacedTag =
                "<foo:Bar xmlns:foo=\"http://example.com/foo\"\n"
                        + "    xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n";

        assertThatThrownBy(() -> LayoutXmlParser.parse("ns.xml", namespacedTag))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex ->
                        assertThat(((LayoutCompilationException) ex).isFallbackEligible())
                                .isFalse());
    }

    @Test
    public void rejectsMissingFile() {
        final Path missing = tempFolder.getRoot().toPath().resolve("does_not_exist.xml");
        assertThatThrownBy(() -> LayoutXmlParser.parse(missing))
                .isInstanceOf(LayoutCompilationException.class)
                .satisfies(ex -> {
                    final LayoutCompilationException lce = (LayoutCompilationException) ex;
                    assertThat(lce.isFallbackEligible()).isFalse();
                    assertThat(lce.getMessage()).contains("does_not_exist.xml:");
                });
    }

    @Test
    public void xmlElementImplementsValueEqualityHashCodeAndToString() {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <View android:layout_width=\"10dp\" android:layout_height=\"10dp\""
                        + " />\n"
                        + "</LinearLayout>\n";

        final XmlElement first = LayoutXmlParser.parse("a.xml", xml);
        final XmlElement second = LayoutXmlParser.parse("b.xml", xml);
        final XmlElement different =
                LayoutXmlParser.parse(
                        "c.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\" />\n");

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first.toString()).isEqualTo("<LinearLayout line=3 attrs=2 children=1>");
    }
}
