// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    static List<FileTree> resolveLayoutTrees(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        return resolveNamedLayoutTrees(resLayers, layouts, "layout/");
    }

    static List<FileTree> resolveQualifiedLayoutTrees(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        return resolveNamedLayoutTrees(resLayers, layouts, "layout-*/");
    }

    static List<FileTree> resolveAllBaseLayoutTrees(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        if (layouts.isEmpty()) {
            return Collections.emptyList();
        }
        return resolveAllBaseLayoutTrees(resLayers);
    }

    static List<FileTree> resolveAllBaseLayoutTrees(final List<Collection<Directory>> resLayers) {
        return resolveAllLayoutTrees(resLayers, "layout/*.xml");
    }

    static List<FileTree> resolveAllQualifiedLayoutTrees(
            final List<Collection<Directory>> resLayers, final Map<String, String> layouts) {
        if (layouts.isEmpty()) {
            return Collections.emptyList();
        }
        return resolveAllQualifiedLayoutTrees(resLayers);
    }

    static List<FileTree> resolveAllQualifiedLayoutTrees(
            final List<Collection<Directory>> resLayers) {
        return resolveAllLayoutTrees(resLayers, "layout-*/*.xml");
    }

    private static List<FileTree> resolveNamedLayoutTrees(
            final List<Collection<Directory>> resLayers,
            final Map<String, String> layouts,
            final String dirPrefix) {
        if (layouts.isEmpty() || resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        final Set<String> validLayoutNames = new TreeSet<>();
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
            patterns.add(dirPrefix + layoutName + ".xml");
        }
        final List<FileTree> trees = new ArrayList<>();
        // AGP SourceDirectories.Layered orders layers from highest priority (index 0) to lowest.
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

    private static List<FileTree> resolveAllLayoutTrees(
            final List<Collection<Directory>> resLayers, final String pattern) {
        if (resLayers.isEmpty()) {
            return Collections.emptyList();
        }
        final List<FileTree> trees = new ArrayList<>();
        // AGP SourceDirectories.Layered orders layers from highest priority (index 0) to lowest.
        for (final Collection<Directory> layer : resLayers) {
            if (layer == null) {
                continue;
            }
            for (final Directory directory : layer) {
                trees.add(directory.getAsFileTree().matching(filter -> filter.include(pattern)));
            }
        }
        return trees;
    }
}
