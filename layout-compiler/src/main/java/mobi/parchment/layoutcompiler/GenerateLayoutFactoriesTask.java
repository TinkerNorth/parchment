// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Cacheable Gradle task compiling configured Android XML layouts into deterministic, API 21+ safe
 * Parchment {@code TypedViewFactory} Java classes.
 */
@CacheableTask
public abstract class GenerateLayoutFactoriesTask extends DefaultTask {
    @Input
    public abstract Property<String> getOutputPackage();

    @Input
    public abstract Property<String> getRPackage();

    @Input
    public abstract MapProperty<String, String> getLayouts();

    @Input
    public abstract Property<Boolean> getFallbackToLayoutInflater();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    @IgnoreEmptyDirectories
    public abstract ConfigurableFileCollection getLayoutFiles();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    @IgnoreEmptyDirectories
    public abstract ConfigurableFileCollection getQualifiedLayoutFiles();

    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    @TaskAction
    public void generate() {
        final String outputPackage =
                Identifiers.requireValidPackageName(getOutputPackage().get(), "outputPackage");
        final String rPackage =
                Identifiers.requireValidPackageName(getRPackage().get(), "rPackage");
        final TreeMap<String, String> sortedLayouts = new TreeMap<>(getLayouts().get());
        final boolean fallback =
                Boolean.TRUE.equals(getFallbackToLayoutInflater().getOrElse(Boolean.FALSE));

        final Map<String, String> seenClasses = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : sortedLayouts.entrySet()) {
            final String layoutName = Identifiers.requireValidLayoutName(entry.getKey());
            final String className = Identifiers.requireValidClassName(entry.getValue());
            final String previous = seenClasses.putIfAbsent(className, layoutName);
            if (previous != null) {
                throw new GradleException(
                        "Duplicate generated factory class name '"
                                + className
                                + "' configured for both layouts '"
                                + previous
                                + "' and '"
                                + layoutName
                                + "'.");
            }
        }

        final Path outRoot =
                getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        try {
            cleanOutputDirectory(outRoot);
            if (sortedLayouts.isEmpty()) {
                return;
            }

            final Map<String, Path> availableLayouts = indexLayoutFiles();
            final Map<String, QualifiedOverrides> qualifiedOverrides = indexQualifiedLayoutFiles();
            final Path packageDir = resolvePackageDirectory(outRoot, outputPackage);
            Files.createDirectories(packageDir);

            for (final Map.Entry<String, String> entry : sortedLayouts.entrySet()) {
                final String layoutName = entry.getKey();
                final String className = entry.getValue();
                final Path xmlPath = availableLayouts.get(layoutName);
                if (xmlPath == null || !Files.isRegularFile(xmlPath)) {
                    throw new GradleException(
                            "Configured Parchment layout '"
                                    + layoutName
                                    + "' was not found (expected res/layout/"
                                    + layoutName
                                    + ".xml).");
                }
                final String source;
                final QualifiedOverrides overrides = qualifiedOverrides.get(layoutName);
                if (overrides != null && !overrides.descriptors.isEmpty()) {
                    if (!fallback) {
                        throw LayoutCompilationException.unsupported(
                                layoutName + ".xml",
                                -1,
                                "Layout '"
                                        + layoutName
                                        + "' has configuration-qualified override(s) ("
                                        + String.join(", ", overrides.descriptors)
                                        + ") that cannot be compiled statically; remove the"
                                        + " qualified override(s) or enable"
                                        + " fallbackToLayoutInflater.");
                    }
                    // Validate base and qualified XML even when falling back so malformed XML and
                    // XXE payloads always fail.
                    LayoutXmlParser.parse(xmlPath);
                    for (final Path overridePath : overrides.paths) {
                        LayoutXmlParser.parse(overridePath);
                    }
                    source =
                            LayoutJavaGenerator.generateInflaterFallback(
                                    layoutName, outputPackage, className, rPackage);
                } else {
                    source =
                            LayoutCompiler.compile(
                                    xmlPath,
                                    layoutName,
                                    outputPackage,
                                    className,
                                    rPackage,
                                    fallback);
                }
                final Path targetFile =
                        packageDir.resolve(className + ".java").toAbsolutePath().normalize();
                if (!targetFile.startsWith(outRoot)) {
                    throw new GradleException(
                            "Generated file path escapes output directory: " + className + ".java");
                }
                Files.writeString(targetFile, source, StandardCharsets.UTF_8);
            }
        } catch (final IOException ex) {
            throw new GradleException(
                    "Failed to generate Parchment layout factories: " + ex.getMessage(), ex);
        }
    }

    private Map<String, Path> indexLayoutFiles() {
        final Map<String, Path> byName = new LinkedHashMap<>();
        for (final File file : getLayoutFiles().getFiles()) {
            if (!file.isFile()) {
                continue;
            }
            final String fileName = file.getName();
            if (!fileName.endsWith(".xml") || fileName.length() <= 4) {
                continue;
            }
            final String layoutName = fileName.substring(0, fileName.length() - 4);
            byName.putIfAbsent(layoutName, file.toPath().toAbsolutePath().normalize());
        }
        return byName;
    }

    private Map<String, QualifiedOverrides> indexQualifiedLayoutFiles() {
        final Map<String, QualifiedOverrides> byName = new LinkedHashMap<>();
        for (final File file : getQualifiedLayoutFiles().getFiles()) {
            if (!file.isFile()) {
                continue;
            }
            final File parentDir = file.getParentFile();
            if (parentDir == null || !parentDir.getName().startsWith("layout-")) {
                continue;
            }
            final String fileName = file.getName();
            if (!fileName.endsWith(".xml") || fileName.length() <= 4) {
                continue;
            }
            final String layoutName = fileName.substring(0, fileName.length() - 4);
            final String descriptor = parentDir.getName() + "/" + fileName;
            final QualifiedOverrides overrides =
                    byName.computeIfAbsent(layoutName, ignored -> new QualifiedOverrides());
            overrides.descriptors.add(descriptor);
            overrides.paths.add(file.toPath().toAbsolutePath().normalize());
        }
        for (final QualifiedOverrides overrides : byName.values()) {
            overrides.paths.sort(Comparator.naturalOrder());
        }
        return byName;
    }

    private static final class QualifiedOverrides {
        final TreeSet<String> descriptors = new TreeSet<>();
        final List<Path> paths = new ArrayList<>();
    }

    private static Path resolvePackageDirectory(final Path outRoot, final String outputPackage) {
        Path current = outRoot;
        for (final String segment : outputPackage.split("\\.", -1)) {
            current = current.resolve(segment);
        }
        final Path normalized = current.toAbsolutePath().normalize();
        if (!normalized.startsWith(outRoot)) {
            throw new GradleException(
                    "Resolved package directory escapes output directory: " + outputPackage);
        }
        return normalized;
    }

    private static void cleanOutputDirectory(final Path outRoot) throws IOException {
        if (!Files.exists(outRoot)) {
            Files.createDirectories(outRoot);
            return;
        }
        final List<Path> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(outRoot)) {
            stream.forEach(entries::add);
        }
        entries.sort(Comparator.reverseOrder());
        for (final Path entry : entries) {
            final Path normalized = entry.toAbsolutePath().normalize();
            if (normalized.equals(outRoot)) {
                continue;
            }
            if (!normalized.startsWith(outRoot)) {
                throw new GradleException(
                        "Refusing to delete path outside output directory: " + normalized);
            }
            Files.deleteIfExists(normalized);
        }
    }
}
