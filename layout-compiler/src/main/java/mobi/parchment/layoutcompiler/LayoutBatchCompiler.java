// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Pure-JVM batch layout compiler unifying top-level and transitive {@code <include>}
 * configuration-qualified override detection and {@code LayoutInflater} fallback handling into a
 * single code path independent of Gradle APIs.
 */
final class LayoutBatchCompiler {
    private LayoutBatchCompiler() {}

    static final class BatchConfigurationException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        BatchConfigurationException(final String message) {
            super(message);
        }
    }

    static Map<String, String> compileBatch(
            final LayoutResourceIndex index,
            final Map<String, String> layouts,
            final String outputPackage,
            final String rPackage,
            final boolean fallbackToLayoutInflater) {
        Objects.requireNonNull(index, "index");
        Objects.requireNonNull(layouts, "layouts");
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidPackageName(rPackage, "rPackage");

        final TreeMap<String, String> sortedLayouts = new TreeMap<>(layouts);
        final Map<String, String> seenClasses = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : sortedLayouts.entrySet()) {
            final String layoutName = Identifiers.requireValidLayoutName(entry.getKey());
            final String className = Identifiers.requireValidClassName(entry.getValue());
            final String previous = seenClasses.putIfAbsent(className, layoutName);
            if (previous != null) {
                throw new BatchConfigurationException(
                        "Duplicate generated factory class name '"
                                + className
                                + "' configured for both layouts '"
                                + previous
                                + "' and '"
                                + layoutName
                                + "'.");
            }
        }

        if (sortedLayouts.isEmpty()) {
            return Collections.emptyMap();
        }

        final Map<String, String> generatedSources = new LinkedHashMap<>(sortedLayouts.size());
        for (final Map.Entry<String, String> entry : sortedLayouts.entrySet()) {
            final String layoutName = entry.getKey();
            final String className = entry.getValue();
            final String source =
                    compileConfiguredLayout(
                            index,
                            layoutName,
                            className,
                            outputPackage,
                            rPackage,
                            fallbackToLayoutInflater);
            generatedSources.put(className, source);
        }
        return Collections.unmodifiableMap(generatedSources);
    }

    private static String compileConfiguredLayout(
            final LayoutResourceIndex index,
            final String layoutName,
            final String className,
            final String outputPackage,
            final String rPackage,
            final boolean fallback) {
        final Path xmlPath = index.findBaseLayout(layoutName);
        if (xmlPath == null || !Files.isRegularFile(xmlPath)) {
            throw new BatchConfigurationException(
                    "Configured Parchment layout '"
                            + layoutName
                            + "' was not found (expected res/layout/"
                            + layoutName
                            + ".xml).");
        }

        // Unified fallback boundary covering top-level qualified overrides, transitive <include>
        // qualified overrides, and unsupported XML tags/attributes in one code path.
        try {
            final LayoutResourceIndex.QualifiedOverrides topLevelOverrides =
                    index.findQualifiedOverrides(layoutName);
            if (topLevelOverrides != null && !topLevelOverrides.isEmpty()) {
                throw failQualifiedOverrides(
                        xmlPath,
                        topLevelOverrides,
                        layoutName + ".xml",
                        -1,
                        "Layout '"
                                + layoutName
                                + "' has configuration-qualified override(s) ("
                                + String.join(", ", topLevelOverrides.descriptors())
                                + ") that cannot be compiled statically; remove the qualified"
                                + " override(s) or enable fallbackToLayoutInflater.",
                        fallback);
            }
            final IncludeResolver includeResolver =
                    createIncludeResolver(layoutName, index, fallback);
            return LayoutCompiler.compile(
                    xmlPath,
                    layoutName,
                    outputPackage,
                    className,
                    rPackage,
                    false,
                    includeResolver);
        } catch (final LayoutCompilationException ex) {
            if (fallback && ex.isFallbackEligible()) {
                return LayoutJavaGenerator.generateInflaterFallback(
                        layoutName, outputPackage, className, rPackage);
            }
            throw ex;
        }
    }

    private static IncludeResolver createIncludeResolver(
            final String topLevelLayoutName,
            final LayoutResourceIndex index,
            final boolean fallback) {
        return (includedName, referrerSource, referrerLine) -> {
            if (!Identifiers.isValidLayoutName(includedName)) {
                return null;
            }
            final Path includedPath = index.findBaseLayout(includedName);
            if (includedPath == null || !Files.isRegularFile(includedPath)) {
                return null;
            }
            final LayoutResourceIndex.QualifiedOverrides overrides =
                    index.findQualifiedOverrides(includedName);
            if (overrides != null && !overrides.isEmpty()) {
                throw failQualifiedOverrides(
                        includedPath,
                        overrides,
                        referrerSource,
                        referrerLine,
                        "Layout '"
                                + topLevelLayoutName
                                + "' includes layout '"
                                + includedName
                                + "' which has configuration-qualified override(s) ("
                                + String.join(", ", overrides.descriptors())
                                + ") that cannot be compiled statically; remove the qualified"
                                + " override(s) or enable fallbackToLayoutInflater.",
                        fallback);
            }
            final Path includedFileName = includedPath.getFileName();
            final String includedSource =
                    includedFileName != null ? includedFileName.toString() : includedName + ".xml";
            return new ResolvedInclude(
                    includedName, includedSource, LayoutXmlParser.parse(includedPath));
        };
    }

    private static LayoutCompilationException failQualifiedOverrides(
            final Path basePath,
            final LayoutResourceIndex.QualifiedOverrides overrides,
            final String referrerSource,
            final int referrerLine,
            final String message,
            final boolean fallback) {
        if (fallback) {
            // Validate base and qualified XML even when falling back so malformed XML and XXE
            // payloads always fail.
            LayoutXmlParser.parse(basePath);
            for (final Path overridePath : overrides.paths()) {
                LayoutXmlParser.parse(overridePath);
            }
        }
        return LayoutCompilationException.unsupported(referrerSource, referrerLine, message);
    }
}
