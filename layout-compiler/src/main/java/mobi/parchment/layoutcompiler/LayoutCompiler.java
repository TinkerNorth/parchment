// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Pure-Java compiler translating Android XML layouts into deterministic, API 21+ safe {@code
 * TypedViewFactory} Java source files.
 */
public final class LayoutCompiler {
    private LayoutCompiler() {}

    public static String compile(
            final Path xmlFile,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater) {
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
                fallbackToLayoutInflater);
    }

    public static String compileXml(
            final String xmlContent,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater) {
        Objects.requireNonNull(xmlContent, "xmlContent");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        final String sourceName = layoutName + ".xml";
        final XmlElement root = LayoutXmlParser.parse(sourceName, xmlContent);
        return compileElement(
                root,
                sourceName,
                layoutName,
                outputPackage,
                className,
                rPackage,
                fallbackToLayoutInflater);
    }

    static String compileElement(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final boolean fallbackToLayoutInflater) {
        Objects.requireNonNull(root, "root");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        try {
            return LayoutJavaGenerator.generate(
                    root, sourceName, layoutName, outputPackage, className, rPackage);
        } catch (final LayoutCompilationException ex) {
            if (fallbackToLayoutInflater && ex.isFallbackEligible()) {
                return LayoutJavaGenerator.generateInflaterFallback(
                        layoutName, outputPackage, className, rPackage);
            }
            throw ex;
        }
    }
}
