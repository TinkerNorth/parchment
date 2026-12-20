// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileTree;

/**
 * Optional Gradle plugin ({@code mobi.parchment.layout-compiler}) compiling configured Android XML
 * layouts into pure-Java {@code TypedViewFactory} classes registered per Android variant.
 */
public final class ParchmentLayoutCompilerPlugin implements Plugin<Project> {
    /** Name of the Gradle DSL extension registered on projects applying this plugin. */
    public static final String EXTENSION_NAME = "parchmentLayoutCompiler";

    /** Creates the Gradle plugin instance. */
    public ParchmentLayoutCompilerPlugin() {}

    @Override
    public void apply(final Project project) {
        final ParchmentLayoutCompilerExtension extension =
                project.getExtensions()
                        .create(EXTENSION_NAME, ParchmentLayoutCompilerExtension.class);
        extension.getFallbackToLayoutInflater().convention(Boolean.FALSE);

        final AtomicBoolean configured = new AtomicBoolean(false);
        project.getPluginManager()
                .withPlugin(
                        "com.android.application",
                        applied ->
                                AndroidVariantRegistrar.registerApplication(
                                        project, extension, configured));
        project.getPluginManager()
                .withPlugin(
                        "com.android.library",
                        applied ->
                                AndroidVariantRegistrar.registerLibrary(
                                        project, extension, configured));
    }

    static String defaultOutputPackage(final String namespace) {
        return namespace + ".generated";
    }

    static List<File> resolveLayoutFiles(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        if (layouts.isEmpty() || resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        final TreeMap<String, String> sortedLayouts = new TreeMap<>(layouts);
        final List<File> resolved = new ArrayList<>(sortedLayouts.size());
        for (final String layoutName : sortedLayouts.keySet()) {
            if (!Identifiers.isValidLayoutName(layoutName)) {
                continue;
            }
            final File match = findHighestPriorityLayout(resLayers, layoutName);
            if (match != null) {
                resolved.add(match);
            }
        }
        return resolved;
    }

    static List<FileTree> resolveQualifiedLayoutTrees(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        if (layouts.isEmpty() || resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        final TreeSet<String> validLayoutNames = new TreeSet<>();
        for (final String layoutName : layouts.keySet()) {
            if (Identifiers.isValidLayoutName(layoutName)) {
                validLayoutNames.add(layoutName);
            }
        }
        if (validLayoutNames.isEmpty()) {
            return Collections.emptyList();
        }
        final List<String> patterns = new ArrayList<>(validLayoutNames.size());
        for (final String layoutName : validLayoutNames) {
            patterns.add("layout-*/" + layoutName + ".xml");
        }
        final List<FileTree> trees = new ArrayList<>();
        for (final Collection<Directory> layer : resLayers) {
            if (layer == null) {
                continue;
            }
            for (final Directory directory : layer) {
                trees.add(directory.getAsFileTree().matching(filter -> filter.include(patterns)));
            }
        }
        return trees;
    }

    static List<File> resolveIncludedLayoutFiles(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        if (layouts.isEmpty() || resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        return resolveAllBaseLayoutFiles(resLayers);
    }

    static List<FileTree> resolveIncludedQualifiedLayoutTrees(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        if (layouts.isEmpty() || resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        return resolveAllQualifiedLayoutTrees(resLayers);
    }

    static List<File> resolveAllBaseLayoutFiles(final List<Collection<Directory>> resLayers) {
        if (resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        final TreeMap<String, File> resolved = new TreeMap<>();
        // AGP SourceDirectories.Layered orders layers from highest priority (index 0) to lowest.
        for (final Collection<Directory> layer : resLayers) {
            if (layer == null) {
                continue;
            }
            for (final Directory directory : layer) {
                final Path baseDir = directory.getAsFile().toPath().toAbsolutePath().normalize();
                final Path layoutDir = baseDir.resolve("layout").toAbsolutePath().normalize();
                if (!layoutDir.startsWith(baseDir) || !Files.isDirectory(layoutDir)) {
                    continue;
                }
                final List<File> candidates =
                        new ArrayList<>(
                                directory
                                        .getAsFileTree()
                                        .matching(filter -> filter.include("layout/*.xml"))
                                        .getFiles());
                candidates.sort(Comparator.comparing(File::getName));
                for (final File file : candidates) {
                    if (!file.isFile()) {
                        continue;
                    }
                    final Path candidatePath = file.toPath().toAbsolutePath().normalize();
                    if (!candidatePath.startsWith(layoutDir)) {
                        continue;
                    }
                    final String fileName = file.getName();
                    if (!fileName.endsWith(".xml") || fileName.length() <= 4) {
                        continue;
                    }
                    final String layoutName = fileName.substring(0, fileName.length() - 4);
                    if (Identifiers.isValidLayoutName(layoutName)) {
                        resolved.putIfAbsent(layoutName, candidatePath.toFile());
                    }
                }
            }
        }
        return new ArrayList<>(resolved.values());
    }

    static List<FileTree> resolveAllQualifiedLayoutTrees(
            final List<Collection<Directory>> resLayers) {
        if (resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        final List<FileTree> trees = new ArrayList<>();
        for (final Collection<Directory> layer : resLayers) {
            if (layer == null) {
                continue;
            }
            for (final Directory directory : layer) {
                trees.add(
                        directory
                                .getAsFileTree()
                                .matching(filter -> filter.include("layout-*/*.xml")));
            }
        }
        return trees;
    }

    private static File findHighestPriorityLayout(
            final List<Collection<Directory>> resLayers, final String layoutName) {
        final String relativePath = "layout/" + layoutName + ".xml";
        // AGP SourceDirectories.Layered orders layers from highest priority (index 0) to lowest.
        for (final Collection<Directory> layer : resLayers) {
            if (layer == null) {
                continue;
            }
            for (final Directory directory : layer) {
                final Path baseDir = directory.getAsFile().toPath().toAbsolutePath().normalize();
                final Path candidatePath =
                        directory
                                .file(relativePath)
                                .getAsFile()
                                .toPath()
                                .toAbsolutePath()
                                .normalize();
                if (!candidatePath.startsWith(baseDir)) {
                    continue;
                }
                final File candidate = candidatePath.toFile();
                if (candidate.isFile()) {
                    return candidate;
                }
            }
        }
        return null;
    }
}
