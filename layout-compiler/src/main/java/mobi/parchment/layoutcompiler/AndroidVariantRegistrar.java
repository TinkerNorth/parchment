// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import com.android.build.api.variant.AndroidComponentsExtension;
import com.android.build.api.variant.ApplicationAndroidComponentsExtension;
import com.android.build.api.variant.LibraryAndroidComponentsExtension;
import com.android.build.api.variant.SourceDirectories;
import com.android.build.api.variant.Variant;
import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.gradle.api.Action;
import org.gradle.api.Project;
import org.gradle.api.file.FileTree;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;

/**
 * Isolated AGP variant wiring so {@link ParchmentLayoutCompilerPlugin} only loads AGP classes once
 * {@code com.android.application} or {@code com.android.library} is present.
 */
final class AndroidVariantRegistrar {
    private AndroidVariantRegistrar() {}

    static void registerApplication(
            final Project project,
            final ParchmentLayoutCompilerExtension extension,
            final AtomicBoolean configured) {
        if (configured.compareAndSet(false, true)) {
            registerVariants(
                    project,
                    extension,
                    project.getExtensions().getByType(ApplicationAndroidComponentsExtension.class));
        }
    }

    static void registerLibrary(
            final Project project,
            final ParchmentLayoutCompilerExtension extension,
            final AtomicBoolean configured) {
        if (configured.compareAndSet(false, true)) {
            registerVariants(
                    project,
                    extension,
                    project.getExtensions().getByType(LibraryAndroidComponentsExtension.class));
        }
    }

    private static <V extends Variant> void registerVariants(
            final Project project,
            final ParchmentLayoutCompilerExtension extension,
            final AndroidComponentsExtension<?, ?, V> androidComponents) {
        final Action<V> configureVariant =
                variant -> registerVariantTask(project, extension, variant);
        androidComponents.onVariants(androidComponents.selector().all(), configureVariant);
    }

    private static void registerVariantTask(
            final Project project,
            final ParchmentLayoutCompilerExtension extension,
            final Variant variant) {
        final String taskName = variant.computeTaskName("generate", "ParchmentLayoutFactories");
        final Provider<String> namespace = variant.getNamespace();
        final SourceDirectories.Layered resSources = variant.getSources().getRes();
        final Provider<List<File>> layoutFilesProvider =
                resSources != null
                        ? resSources
                                .getStatic()
                                .zip(
                                        extension.getLayouts(),
                                        ParchmentLayoutCompilerPlugin::resolveLayoutFiles)
                        : null;
        final Provider<List<FileTree>> qualifiedLayoutTreesProvider =
                resSources != null
                        ? resSources
                                .getStatic()
                                .zip(
                                        extension.getLayouts(),
                                        ParchmentLayoutCompilerPlugin::resolveQualifiedLayoutTrees)
                        : null;
        final Provider<List<File>> includedLayoutFilesProvider =
                resSources != null
                        ? resSources
                                .getStatic()
                                .zip(
                                        extension.getLayouts(),
                                        ParchmentLayoutCompilerPlugin::resolveIncludedLayoutFiles)
                        : null;
        final Provider<List<FileTree>> includedQualifiedLayoutTreesProvider =
                resSources != null
                        ? resSources
                                .getStatic()
                                .zip(
                                        extension.getLayouts(),
                                        ParchmentLayoutCompilerPlugin
                                                ::resolveIncludedQualifiedLayoutTrees)
                        : null;

        final TaskProvider<GenerateLayoutFactoriesTask> taskProvider =
                project.getTasks()
                        .register(
                                taskName,
                                GenerateLayoutFactoriesTask.class,
                                task -> {
                                    task.setGroup("parchment");
                                    task.setDescription(
                                            "Compiles configured Android XML layouts into Parchment"
                                                    + " TypedViewFactory Java sources for variant "
                                                    + variant.getName()
                                                    + ".");
                                    task.getOutputPackage()
                                            .set(
                                                    extension
                                                            .getPackageName()
                                                            .orElse(
                                                                    namespace.map(
                                                                            ParchmentLayoutCompilerPlugin
                                                                                    ::defaultOutputPackage)));
                                    task.getRPackage().set(namespace);
                                    task.getLayouts().set(extension.getLayouts());
                                    task.getFallbackToLayoutInflater()
                                            .set(extension.getFallbackToLayoutInflater());
                                    if (layoutFilesProvider != null) {
                                        task.getLayoutFiles().from(layoutFilesProvider);
                                    }
                                    if (qualifiedLayoutTreesProvider != null) {
                                        task.getQualifiedLayoutFiles()
                                                .from(qualifiedLayoutTreesProvider);
                                    }
                                    if (includedLayoutFilesProvider != null) {
                                        task.getIncludedLayoutFiles()
                                                .from(includedLayoutFilesProvider);
                                    }
                                    if (includedQualifiedLayoutTreesProvider != null) {
                                        task.getIncludedQualifiedLayoutFiles()
                                                .from(includedQualifiedLayoutTreesProvider);
                                    }
                                });

        final SourceDirectories.Flat javaSources = variant.getSources().getJava();
        if (javaSources != null) {
            javaSources.addGeneratedSourceDirectory(
                    taskProvider, GenerateLayoutFactoriesTask::getOutputDirectory);
        }
    }
}
