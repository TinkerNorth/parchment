// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.Test;

/**
 * Keeps {@code layout-compiler/README.md} synchronized with {@link ViewKind} and {@link
 * AndroidAttributeTables} so newly added built-in views, attributes, flag counts, or strict API 21+
 * rejections never drift out of documentation.
 */
public final class LayoutCompilerDocsSyncTest {
    @Test
    public void readmeDocumentsAllBuiltInViewsAndCounts() throws IOException {
        final String readme = readLayoutCompilerReadme();

        int builtInCount = 0;
        for (final ViewKind kind : ViewKind.values()) {
            if (kind == ViewKind.CUSTOM) {
                continue;
            }
            builtInCount++;
            assertThat(readme)
                    .as(
                            "Built-in view <%s> must be documented in layout-compiler/README.md",
                            kind.simpleName)
                    .contains("`" + kind.simpleName + "`");
        }
        assertThat(readme).contains("Built-in Views (" + builtInCount + ")");
        assertThat(readme)
                .contains(
                        "("
                                + AndroidAttributeTables.FOREGROUND_GRAVITY_FLAGS.size()
                                + " API 21+ flags")
                .contains("(" + AndroidAttributeTables.INPUT_TYPE_FLAGS.size() + " API 21+ flags")
                .contains("(" + AndroidAttributeTables.IME_OPTIONS_FLAGS.size() + " API 21+ flags")
                .contains("up to depth " + AndroidAttributeTables.MAX_INCLUDE_DEPTH);
    }

    @Test
    public void readmeDocumentsAllSupportedAttributesAndStrictRejections() throws IOException {
        final String readme = readLayoutCompilerReadme();

        final Set<String> individuallyDocumentedAttrs = new LinkedHashSet<>();
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.COMMON_VIEW_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.VIEW_GROUP_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.LINEAR_LAYOUT_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.SCROLL_VIEW_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.IMAGE_VIEW_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.TEXT_VIEW_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.EDIT_TEXT_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.COMPOUND_BUTTON_ATTRS);
        individuallyDocumentedAttrs.addAll(AndroidAttributeTables.PROGRESS_BAR_ATTRS);
        individuallyDocumentedAttrs.add("gravity");
        individuallyDocumentedAttrs.add("layout_width");
        individuallyDocumentedAttrs.add("layout_height");
        individuallyDocumentedAttrs.add("layout_gravity");
        individuallyDocumentedAttrs.add("layout_weight");

        for (final String attr : individuallyDocumentedAttrs) {
            assertThat(readme)
                    .as(
                            "Supported attribute android:%s must be documented in"
                                    + " layout-compiler/README.md",
                            attr)
                    .containsPattern("`(?:android:)?" + attr + "`");
        }

        // Grouped wildcard families
        assertThat(readme)
                .contains(
                        "all "
                                + AndroidAttributeTables.LAYOUT_MARGIN_ATTRS.size()
                                + " `android:layout_margin*`")
                .contains(
                        "all "
                                + AndroidAttributeTables.PADDING_ATTRS.size()
                                + " `android:padding*`")
                .contains("`style`");

        // Strict API 21+ rejections
        for (final String rejectedAttr : AndroidAttributeTables.STRICT_REJECTED_ATTRS.keySet()) {
            assertThat(readme)
                    .as("Strict rejected attribute android:%s must be documented", rejectedAttr)
                    .contains("`android:" + rejectedAttr + "`");
        }
        for (final String rejectedFlag :
                AndroidAttributeTables.UNSUPPORTED_INPUT_TYPE_FLAGS.keySet()) {
            assertThat(readme)
                    .as("Strict rejected inputType flag %s must be documented", rejectedFlag)
                    .contains("`android:inputType=\"" + rejectedFlag + "\"`");
        }
        assertThat(readme)
                .contains("`android:focusable=\"auto\"`")
                .contains("`android:imeOptions=\"flagNoPersonalizedLearning\"`")
                .contains("`android:minWidth` / `android:minHeight` on `ProgressBar`");
    }

    private static String readLayoutCompilerReadme() throws IOException {
        final Path direct = Path.of("README.md").toAbsolutePath().normalize();
        if (Files.isRegularFile(direct)
                && direct.getParent() != null
                && "layout-compiler".equals(direct.getParent().getFileName().toString())) {
            return Files.readString(direct, StandardCharsets.UTF_8);
        }
        final Path fromRoot = Path.of("layout-compiler", "README.md").toAbsolutePath().normalize();
        assertThat(fromRoot).isRegularFile();
        return Files.readString(fromRoot, StandardCharsets.UTF_8);
    }
}
