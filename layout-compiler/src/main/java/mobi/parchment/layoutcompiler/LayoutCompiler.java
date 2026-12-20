// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;

/**
 * Pure-Java compiler translating Android XML layouts into deterministic, API 21+ safe {@code
 * TypedViewFactory} Java source files.
 */
public final class LayoutCompiler {
    private LayoutCompiler() {}

    /**
     * Compiles an Android layout XML file on disk into a Parchment {@code TypedViewFactory} Java
     * source string.
     *
     * @param xmlFile path to the Android layout XML file
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @param fallbackToLayoutInflater {@code true} to emit a {@code LayoutInflater} fallback on
     *     unsupported constructs, or {@code false} to fail strictly
     * @return generated Java source code
     */
    public static String compile(
            final Path xmlFile,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater) {
        return compile(
                xmlFile,
                layoutName,
                outputPackage,
                className,
                rPackage,
                fallbackToLayoutInflater,
                (LayoutJavaGenerator.IncludeResolver) null);
    }

    /**
     * Compiles an Android layout XML file on disk into a Parchment {@code TypedViewFactory} Java
     * source string, resolving static {@code <include layout="@layout/..." />} tags via {@code
     * includeResolver}.
     *
     * @param xmlFile path to the Android layout XML file
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @param fallbackToLayoutInflater {@code true} to emit a {@code LayoutInflater} fallback on
     *     unsupported constructs, or {@code false} to fail strictly
     * @param includeResolver optional function mapping a validated layout name (without {@code
     *     .xml}) to its XML file {@link Path}, or {@code null} when unavailable
     * @return generated Java source code
     */
    public static String compile(
            final Path xmlFile,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater,
            final Function<String, Path> includeResolver) {
        final LayoutJavaGenerator.IncludeResolver resolver =
                includeResolver == null
                        ? null
                        : (includedName, referrerSource, referrerLine) -> {
                            if (!Identifiers.isValidLayoutName(includedName)) {
                                return null;
                            }
                            final Path includedPath = includeResolver.apply(includedName);
                            if (includedPath == null || !Files.isRegularFile(includedPath)) {
                                return null;
                            }
                            final Path includedFileName = includedPath.getFileName();
                            final String includedSource =
                                    includedFileName != null
                                            ? includedFileName.toString()
                                            : includedName + ".xml";
                            return new LayoutJavaGenerator.ResolvedInclude(
                                    includedName,
                                    includedSource,
                                    LayoutXmlParser.parse(includedPath));
                        };
        return compile(
                xmlFile,
                layoutName,
                outputPackage,
                className,
                rPackage,
                fallbackToLayoutInflater,
                resolver);
    }

    static String compile(
            final Path xmlFile,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater,
            final LayoutJavaGenerator.IncludeResolver includeResolver) {
        Objects.requireNonNull(xmlFile, "xmlFile");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        final Path fileName = xmlFile.getFileName();
        final String sourceName = fileName != null ? fileName.toString() : layoutName + ".xml";
        final XmlElement root = LayoutXmlParser.parse(xmlFile);
        return compileElement(
                root,
                sourceName,
                layoutName,
                outputPackage,
                className,
                rPackage,
                fallbackToLayoutInflater,
                includeResolver);
    }

    /**
     * Compiles Android layout XML content from a string into a Parchment {@code TypedViewFactory}
     * Java source string.
     *
     * @param xmlContent raw UTF-8 Android layout XML content
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @param fallbackToLayoutInflater {@code true} to emit a {@code LayoutInflater} fallback on
     *     unsupported constructs, or {@code false} to fail strictly
     * @return generated Java source code
     */
    public static String compileXml(
            final String xmlContent,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater) {
        return compileXml(
                xmlContent,
                layoutName,
                outputPackage,
                className,
                rPackage,
                fallbackToLayoutInflater,
                null);
    }

    /**
     * Compiles Android layout XML content from a string into a Parchment {@code TypedViewFactory}
     * Java source string, resolving static {@code <include layout="@layout/..." />} tags via {@code
     * includeResolver}.
     *
     * @param xmlContent raw UTF-8 Android layout XML content
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @param fallbackToLayoutInflater {@code true} to emit a {@code LayoutInflater} fallback on
     *     unsupported constructs, or {@code false} to fail strictly
     * @param includeResolver optional function mapping a validated layout name (without {@code
     *     .xml}) to its raw UTF-8 XML content, or {@code null} when unavailable
     * @return generated Java source code
     */
    public static String compileXml(
            final String xmlContent,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater,
            final Function<String, String> includeResolver) {
        Objects.requireNonNull(xmlContent, "xmlContent");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        final String sourceName = layoutName + ".xml";
        final XmlElement root = LayoutXmlParser.parse(sourceName, xmlContent);
        final LayoutJavaGenerator.IncludeResolver resolver =
                includeResolver == null
                        ? null
                        : (includedName, referrerSource, referrerLine) -> {
                            if (!Identifiers.isValidLayoutName(includedName)) {
                                return null;
                            }
                            final String includedXml = includeResolver.apply(includedName);
                            if (includedXml == null) {
                                return null;
                            }
                            final String includedSource = includedName + ".xml";
                            return new LayoutJavaGenerator.ResolvedInclude(
                                    includedName,
                                    includedSource,
                                    LayoutXmlParser.parse(includedSource, includedXml));
                        };
        return compileElement(
                root,
                sourceName,
                layoutName,
                outputPackage,
                className,
                rPackage,
                fallbackToLayoutInflater,
                resolver);
    }

    static String compileElement(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater) {
        return compileElement(
                root,
                sourceName,
                layoutName,
                outputPackage,
                className,
                rPackage,
                fallbackToLayoutInflater,
                null);
    }

    static String compileElement(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater,
            final LayoutJavaGenerator.IncludeResolver includeResolver) {
        Objects.requireNonNull(root, "root");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        try {
            return LayoutJavaGenerator.generate(
                    root,
                    sourceName,
                    layoutName,
                    outputPackage,
                    className,
                    rPackage,
                    includeResolver);
        } catch (final LayoutCompilationException ex) {
            if (fallbackToLayoutInflater && ex.isFallbackEligible()) {
                return LayoutJavaGenerator.generateInflaterFallback(
                        layoutName, outputPackage, className, rPackage);
            }
            throw ex;
        }
    }
}
