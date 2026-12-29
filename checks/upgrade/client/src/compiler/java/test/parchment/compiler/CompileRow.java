// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.compiler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import mobi.parchment.layoutcompiler.LayoutCompiler;

public final class CompileRow {
    private static final String PACKAGE = "test.parchment.upgrade";

    private CompileRow() {}

    public static void main(final String[] args) throws IOException {
        final Path xml = Path.of(args[0]);
        final Path output = Path.of(args[1]);
        final String source =
                LayoutCompiler.compile(
                        xml, "compiled_row", PACKAGE, "CompiledRowFactory", PACKAGE, false);
        if (!source.contains("TypedViewFactory") || !source.contains("R.id.compiled_label")) {
            throw new IllegalStateException("Expected a compiled factory with the row label ID");
        }
        Files.createDirectories(output.getParent());
        Files.writeString(output, source);
    }
}
