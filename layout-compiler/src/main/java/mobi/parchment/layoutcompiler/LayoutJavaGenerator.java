// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Objects;

/**
 * Generates deterministic, zero-warning, API 21+ safe {@code TypedViewFactory} Java source code
 * from a parsed {@link XmlElement} tree.
 */
public final class LayoutJavaGenerator {
    private LayoutJavaGenerator() {}

    /**
     * Generates a compiled Parchment {@code TypedViewFactory} Java source file for {@code root}.
     *
     * @param root parsed root {@link XmlElement} of the layout
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @return generated Java source code
     */
    public static String generate(
            final XmlElement root,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        Identifiers.requireValidLayoutName(layoutName);
        return generate(
                root, layoutName + ".xml", layoutName, outputPackage, className, rPackage, null);
    }

    static String generate(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        return generate(root, sourceName, layoutName, outputPackage, className, rPackage, null);
    }

    static String generate(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final IncludeResolver includeResolver) {
        Objects.requireNonNull(root, "root");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        final String safeSourceName =
                sourceName == null || sourceName.isEmpty() ? layoutName + ".xml" : sourceName;
        final ExpandedElement expandedRoot =
                IncludeExpander.expandRoot(root, safeSourceName, layoutName, includeResolver);
        final JavaSourceWriter writer =
                new JavaSourceWriter(layoutName, outputPackage, className, rPackage);
        WidgetAttributeEmitters.emitTree(expandedRoot, writer);
        return writer.renderSource();
    }

    /**
     * Generates a {@code LayoutInflater}-backed fallback {@code TypedViewFactory} Java source file
     * for {@code layoutName}.
     *
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @return generated fallback Java source code
     */
    public static String generateInflaterFallback(
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        return InflaterFallbackEmitter.generate(layoutName, outputPackage, className, rPackage);
    }
}
