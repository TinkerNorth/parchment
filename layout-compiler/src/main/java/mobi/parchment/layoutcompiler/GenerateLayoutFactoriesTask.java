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
import java.util.List;
import java.util.Map;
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
    /** Creates the Gradle task instance (managed by Gradle). */
    public GenerateLayoutFactoriesTask() {}

    /**
     * Returns the Java package name into which factory classes are generated.
     *
     * @return the output package property
     */
    @Input
    public abstract Property<String> getOutputPackage();

    /**
     * Returns the Android namespace package containing the module's {@code R} class.
     *
     * @return the {@code R} package property
     */
    @Input
    public abstract Property<String> getRPackage();

    /**
     * Returns the mapping from Android layout resource name (without {@code .xml}) to generated
     * factory class name.
     *
     * @return the layouts map property
     */
    @Input
    public abstract MapProperty<String, String> getLayouts();

    /**
     * Returns whether unsupported layouts fall back to {@code LayoutInflater} rather than failing
     * the build.
     *
     * @return the fallback mode property
     */
    @Input
    public abstract Property<Boolean> getFallbackToLayoutInflater();

    /**
     * Returns the resolved base {@code res/layout/<name>.xml} input files for configured layouts.
     *
     * @return the configured layout files collection
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    @IgnoreEmptyDirectories
    public abstract ConfigurableFileCollection getLayoutFiles();

    /**
     * Returns configuration-qualified {@code res/layout-<qualifiers>/<name>.xml} input files
     * matching configured layouts.
     *
     * @return the qualified layout override files collection
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    @IgnoreEmptyDirectories
    public abstract ConfigurableFileCollection getQualifiedLayoutFiles();

    /**
     * Returns candidate base {@code res/layout/*.xml} input files across static resource layers in
     * priority order so transitive {@code <include>} references and newly added variant overlays
     * are resolved lazily during task execution without configuration-cache staleness.
     *
     * @return the candidate included base layout files collection
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    @IgnoreEmptyDirectories
    public abstract ConfigurableFileCollection getIncludedLayoutFiles();

    /**
     * Returns configuration-qualified {@code res/layout-<qualifiers>/*.xml} input files across
     * static resource layers so qualified overrides on transitively included layouts invalidate
     * build caches and are detected accurately during task execution without configuration-time XML
     * parsing.
     *
     * @return the candidate included qualified layout files collection
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    @IgnoreEmptyDirectories
    public abstract ConfigurableFileCollection getIncludedQualifiedLayoutFiles();

    /**
     * Returns the output directory receiving generated Java source files.
     *
     * @return the generated source directory property
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /** Compiles all configured layouts into deterministic Java factory source files. */
    @TaskAction
    public void generate() {
        final String outputPackage =
                Identifiers.requireValidPackageName(getOutputPackage().get(), "outputPackage");
        final String rPackage =
                Identifiers.requireValidPackageName(getRPackage().get(), "rPackage");
        final Map<String, String> layouts = getLayouts().get();
        final boolean fallback =
                Boolean.TRUE.equals(getFallbackToLayoutInflater().getOrElse(Boolean.FALSE));

        final Path outRoot =
                getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        try {
            cleanOutputDirectory(outRoot);
            final LayoutResourceIndex index = buildResourceIndex();
            final Map<String, String> generatedSources =
                    LayoutBatchCompiler.compileBatch(
                            index, layouts, outputPackage, rPackage, fallback);
            if (generatedSources.isEmpty()) {
                return;
            }
            final Path packageDir = resolvePackageDirectory(outRoot, outputPackage);
            Files.createDirectories(packageDir);
            for (final Map.Entry<String, String> entry : generatedSources.entrySet()) {
                final String className = entry.getKey();
                final Path targetFile =
                        packageDir.resolve(className + ".java").toAbsolutePath().normalize();
                if (!targetFile.startsWith(outRoot)) {
                    throw new GradleException(
                            "Generated file path escapes output directory: " + className + ".java");
                }
                Files.writeString(targetFile, entry.getValue(), StandardCharsets.UTF_8);
            }
        } catch (final LayoutBatchCompiler.BatchConfigurationException ex) {
            throw new GradleException(ex.getMessage(), ex);
        } catch (final IOException ex) {
            throw new GradleException(
                    "Failed to generate Parchment layout factories: " + ex.getMessage(), ex);
        }
    }

    private LayoutResourceIndex buildResourceIndex() {
        final List<Path> basePaths = new ArrayList<>();
        collectPaths(basePaths, getLayoutFiles());
        collectPaths(basePaths, getIncludedLayoutFiles());

        final List<Path> qualifiedPaths = new ArrayList<>();
        collectPaths(qualifiedPaths, getQualifiedLayoutFiles());
        collectPaths(qualifiedPaths, getIncludedQualifiedLayoutFiles());

        return LayoutResourceIndex.fromPaths(basePaths, qualifiedPaths);
    }

    private static void collectPaths(
            final List<Path> target, final ConfigurableFileCollection collection) {
        for (final File file : collection.getFiles()) {
            target.add(file.toPath());
        }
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
