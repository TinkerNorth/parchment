// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class SampleSources {
    private static final Pattern NON_CODE =
            Pattern.compile(
                    "//[^\\r\\n]*|(?s:/\\*.*?\\*/|\"\"\".*?\"\"\")|\"(?:[^\"\\\\]++|\\\\.)*\"|'(?:[^'\\\\]++|\\\\.)*'");

    final String mType;
    final String mCode;

    private SampleSources(final Path root, final Path path) throws IOException {
        final String file = root.relativize(path).toString().replace('\\', '/');
        mType = file.substring(0, file.length() - ".java".length()).replace('/', '.');
        final int separator = mType.lastIndexOf('.');
        final String owner = separator < 0 ? "" : "." + mType.substring(0, separator);
        final String declaration = "package mobi.parchment" + owner + ";";
        final String source = code(Files.readString(path));
        assertThat(source.startsWith(declaration)).as("Package of %s", mType).isTrue();
        mCode = source.substring(declaration.length());
    }

    static String code(final String raw) {
        return NON_CODE.matcher(raw).replaceAll(" ").trim();
    }

    static List<SampleSources> production() throws IOException {
        final List<SampleSources> sources = new ArrayList<>();
        for (final String variant : List.of("main", "debug")) {
            final Path root = Path.of("src", variant, "java", "mobi", "parchment");
            final int before = sources.size();
            try (final var files = Files.walk(root)) {
                for (final Path path : files.toList()) {
                    if (path.toString().endsWith(".java")) {
                        sources.add(new SampleSources(root, path));
                    }
                }
            }
            assertThat(sources.size()).as(variant).isGreaterThan(before);
        }
        return sources;
    }
}
