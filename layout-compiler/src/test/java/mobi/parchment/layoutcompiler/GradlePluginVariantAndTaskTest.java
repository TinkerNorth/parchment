// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import kotlin.jvm.functions.Function1;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Fast in-JVM Gradle {@link ProjectBuilder} tests for {@link AndroidVariantRegistrar}, {@link
 * GenerateLayoutFactoriesTask}, and {@link LayoutResourceTrees} with zero TestKit overhead.
 */
public final class GradlePluginVariantAndTaskTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static final String SIMPLE_VIEW =
            "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\" />\n";

    @Test
    public void registerApplicationWiresVariantTaskSourcesAndIsIdempotent() throws Exception {
        final Path projectDir = tempFolder.newFolder("app-proj").toPath();
        final Project project =
                ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        final ParchmentLayoutCompilerExtension ext =
                project.getExtensions()
                        .create(
                                ParchmentLayoutCompilerPlugin.EXTENSION_NAME,
                                ParchmentLayoutCompilerExtension.class);
        ext.getFallbackToLayoutInflater().convention(Boolean.FALSE);
        ext.layout("card_row");

        final Path resDir = projectDir.resolve("src/main/res");
        writeXml(resDir, "layout/card_row.xml", SIMPLE_VIEW);
        final Directory gradleResDir =
                project.getLayout().getProjectDirectory().dir("src/main/res");
        final Provider<List<Collection<Directory>>> resStatic =
                project.provider(() -> List.of(List.of(gradleResDir)));

        final AtomicReference<TaskProvider<?>> wiredTaskRef = new AtomicReference<>();
        final AtomicReference<Object> wiredDirFnRef = new AtomicReference<>();
        final AtomicInteger onVariantsCalls = new AtomicInteger();

        try (URLClassLoader loader = AgpVariantStubHarness.openStubClassLoader(tempFolder)) {
            final Class<?> appExtType =
                    loader.loadClass(
                            "com.android.build.api.variant.ApplicationAndroidComponentsExtension");
            final Object debugVariant =
                    AgpVariantStubHarness.createVariantProxy(
                            loader,
                            "debug",
                            "generateDebugParchmentLayoutFactories",
                            project.provider(() -> "com.example.app"),
                            AgpVariantStubHarness.createLayeredResProxy(loader, resStatic),
                            AgpVariantStubHarness.createFlatJavaProxy(
                                    loader, wiredTaskRef, wiredDirFnRef));
            final Object appExt =
                    AgpVariantStubHarness.createComponentsProxy(
                            loader, appExtType, onVariantsCalls, List.of(debugVariant));
            AgpVariantStubHarness.addExtension(project, appExtType, "androidComponents", appExt);

            final Class<?> registrar =
                    loader.loadClass("mobi.parchment.layoutcompiler.AndroidVariantRegistrar");
            final Method registerApp =
                    registrar.getDeclaredMethod(
                            "registerApplication",
                            Project.class,
                            ParchmentLayoutCompilerExtension.class,
                            AtomicBoolean.class);
            registerApp.setAccessible(true);

            final AtomicBoolean configured = new AtomicBoolean(false);
            registerApp.invoke(null, project, ext, configured);
            registerApp.invoke(null, project, ext, configured);
            assertThat(configured.get()).isTrue();
            assertThat(onVariantsCalls.get()).isEqualTo(1);
            assertThat(wiredTaskRef.get()).isNotNull();

            final GenerateLayoutFactoriesTask task =
                    (GenerateLayoutFactoriesTask)
                            project.getTasks().getByName("generateDebugParchmentLayoutFactories");
            assertThat(task.getGroup()).isEqualTo("parchment");
            assertThat(task.getDescription()).contains("debug");
            assertThat(task.getOutputPackage().get()).isEqualTo("com.example.app.generated");
            assertThat(task.getRPackage().get()).isEqualTo("com.example.app");
            assertThat(task.getLayouts().get()).containsEntry("card_row", "CardRowFactory");
            assertThat(task.getFallbackToLayoutInflater().get()).isFalse();
            assertThat(task.getLayoutFiles().getFiles()).hasSize(1);
            assertThat(task.getIncludedLayoutFiles().getFiles()).hasSize(1);

            final Path outDir = projectDir.resolve("build/generated/parchment");
            task.getOutputDirectory().set(outDir.toFile());
            final DirectoryProperty wiredProp =
                    (DirectoryProperty)
                            Function1.class
                                    .getMethod("invoke", Object.class)
                                    .invoke(wiredDirFnRef.get(), task);
            assertThat(wiredProp).isSameAs(task.getOutputDirectory());

            task.generate();
            final Path generated = outDir.resolve("com/example/app/generated/CardRowFactory.java");
            assertThat(generated).isRegularFile();
            assertThat(Files.readString(generated, StandardCharsets.UTF_8))
                    .contains("public final class CardRowFactory implements TypedViewFactory");
        }
    }

    @Test
    public void registerLibraryHandlesExplicitPackageNullSourcesAndIdempotency() throws Exception {
        final Path projectDir = tempFolder.newFolder("lib-proj").toPath();
        final Project project =
                ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        final ParchmentLayoutCompilerExtension ext =
                project.getExtensions()
                        .create(
                                ParchmentLayoutCompilerPlugin.EXTENSION_NAME,
                                ParchmentLayoutCompilerExtension.class);
        ext.getFallbackToLayoutInflater().set(Boolean.TRUE);
        ext.getPackageName().set("com.custom.factories");
        ext.layout("row_item", "RowItemFactory");

        final AtomicInteger onVariantsCalls = new AtomicInteger();
        try (URLClassLoader loader = AgpVariantStubHarness.openStubClassLoader(tempFolder)) {
            final Class<?> libExtType =
                    loader.loadClass(
                            "com.android.build.api.variant.LibraryAndroidComponentsExtension");
            final Object releaseVariant =
                    AgpVariantStubHarness.createVariantProxy(
                            loader,
                            "release",
                            "generateReleaseParchmentLayoutFactories",
                            project.provider(() -> "com.example.lib"),
                            null,
                            null);
            final Object libExt =
                    AgpVariantStubHarness.createComponentsProxy(
                            loader, libExtType, onVariantsCalls, List.of(releaseVariant));
            AgpVariantStubHarness.addExtension(project, libExtType, "androidComponents", libExt);

            final Class<?> registrar =
                    loader.loadClass("mobi.parchment.layoutcompiler.AndroidVariantRegistrar");
            final Method registerLib =
                    registrar.getDeclaredMethod(
                            "registerLibrary",
                            Project.class,
                            ParchmentLayoutCompilerExtension.class,
                            AtomicBoolean.class);
            registerLib.setAccessible(true);

            final AtomicBoolean configured = new AtomicBoolean(false);
            registerLib.invoke(null, project, ext, configured);
            registerLib.invoke(null, project, ext, configured);
            assertThat(onVariantsCalls.get()).isEqualTo(1);

            final GenerateLayoutFactoriesTask task =
                    (GenerateLayoutFactoriesTask)
                            project.getTasks().getByName("generateReleaseParchmentLayoutFactories");
            assertThat(task.getOutputPackage().get()).isEqualTo("com.custom.factories");
            assertThat(task.getRPackage().get()).isEqualTo("com.example.lib");
            assertThat(task.getFallbackToLayoutInflater().get()).isTrue();
            assertThat(task.getLayoutFiles().getFiles()).isEmpty();
            assertThat(task.getQualifiedLayoutFiles().getFiles()).isEmpty();
            assertThat(task.getIncludedLayoutFiles().getFiles()).isEmpty();
            assertThat(task.getIncludedQualifiedLayoutFiles().getFiles()).isEmpty();
        }
    }

    @Test
    public void generateTaskCleansStaleOutputsHandlesEmptyLayoutsAndCompilesWithFallback()
            throws IOException {
        final Path projectDir = tempFolder.newFolder("task-proj").toPath();
        final Project project =
                ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        final Path resDir = projectDir.resolve("res");
        final Path card =
                writeXml(
                        resDir,
                        "layout/card.xml",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\">\n"
                                + "    <include layout=\"@layout/part\" />\n"
                                + "</FrameLayout>\n");
        final Path part = writeXml(resDir, "layout/part.xml", SIMPLE_VIEW);
        final Path qualifiedPart = writeXml(resDir, "layout-land/part.xml", SIMPLE_VIEW);
        final Path outDir = projectDir.resolve("out");

        final GenerateLayoutFactoriesTask emptyTask =
                project.getTasks().register("genEmpty", GenerateLayoutFactoriesTask.class).get();
        emptyTask.getOutputPackage().set("com.example.gen");
        emptyTask.getRPackage().set("com.example");
        emptyTask.getLayouts().set(Map.of());
        emptyTask.getOutputDirectory().set(outDir.toFile());
        emptyTask.generate();
        assertThat(outDir).isDirectory();

        final Path staleFile = outDir.resolve("old/pkg/StaleFactory.java");
        Files.createDirectories(staleFile.getParent());
        Files.writeString(staleFile, "stale", StandardCharsets.UTF_8);

        final GenerateLayoutFactoriesTask compileTask =
                project.getTasks().register("genCompile", GenerateLayoutFactoriesTask.class).get();
        compileTask.getOutputPackage().set("com.example.gen");
        compileTask.getRPackage().set("com.example");
        compileTask.getLayouts().set(Map.of("card", "CardFactory"));
        compileTask.getFallbackToLayoutInflater().set(Boolean.TRUE);
        compileTask.getLayoutFiles().from(card.toFile());
        compileTask.getIncludedLayoutFiles().from(part.toFile());
        compileTask.getQualifiedLayoutFiles().from(qualifiedPart.toFile());
        compileTask.getIncludedQualifiedLayoutFiles().from(qualifiedPart.toFile());
        compileTask.getOutputDirectory().set(outDir.toFile());
        compileTask.generate();

        assertThat(staleFile).doesNotExist();
        final Path cardFactory = outDir.resolve("com/example/gen/CardFactory.java");
        assertThat(cardFactory).isRegularFile();
        assertThat(Files.readString(cardFactory, StandardCharsets.UTF_8))
                .contains("LayoutInflater.from(context).inflate(R.layout.card, parent, false)");
    }

    @Test
    public void generateTaskRejectsInvalidPackagesBatchConfigAndIoCollision() throws IOException {
        final Path projectDir = tempFolder.newFolder("task-err").toPath();
        final Project project =
                ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        final Path resDir = projectDir.resolve("res");
        final Path card = writeXml(resDir, "layout/card.xml", SIMPLE_VIEW);

        final GenerateLayoutFactoriesTask badPkgTask =
                project.getTasks().register("badPkg", GenerateLayoutFactoriesTask.class).get();
        badPkgTask.getOutputPackage().set("com.class.bad");
        badPkgTask.getRPackage().set("com.example");
        badPkgTask.getLayouts().set(Map.of());
        badPkgTask.getOutputDirectory().set(projectDir.resolve("out1").toFile());
        assertThatThrownBy(badPkgTask::generate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outputPackage");

        final GenerateLayoutFactoriesTask missingLayoutTask =
                project.getTasks()
                        .register("missingLayout", GenerateLayoutFactoriesTask.class)
                        .get();
        missingLayoutTask.getOutputPackage().set("com.example.gen");
        missingLayoutTask.getRPackage().set("com.example");
        missingLayoutTask.getLayouts().set(Map.of("missing_row", "MissingRowFactory"));
        missingLayoutTask.getOutputDirectory().set(projectDir.resolve("out2").toFile());
        assertThatThrownBy(missingLayoutTask::generate)
                .isInstanceOf(GradleException.class)
                .hasMessageContaining("missing_row")
                .hasCauseInstanceOf(LayoutBatchCompiler.BatchConfigurationException.class);

        final Path fileInsteadOfDir = projectDir.resolve("not-a-dir");
        Files.writeString(fileInsteadOfDir, "occupied", StandardCharsets.UTF_8);
        final GenerateLayoutFactoriesTask ioTask =
                project.getTasks().register("ioErr", GenerateLayoutFactoriesTask.class).get();
        ioTask.getOutputPackage().set("com.example.gen");
        ioTask.getRPackage().set("com.example");
        ioTask.getLayouts().set(Map.of("card", "CardFactory"));
        ioTask.getLayoutFiles().from(card.toFile());
        ioTask.getOutputDirectory().set(fileInsteadOfDir.toFile());
        assertThatThrownBy(ioTask::generate)
                .isInstanceOf(GradleException.class)
                .hasMessageContaining("Failed to generate Parchment layout factories")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    public void layoutResourceTreesHandlesEmptyNullAndInvalidInputs() throws IOException {
        final Path projectDir = tempFolder.newFolder("trees-proj").toPath();
        final Project project =
                ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        final Directory dir = project.getLayout().getProjectDirectory();

        assertThat(LayoutResourceTrees.defaultOutputPackage("com.example"))
                .isEqualTo("com.example.generated");
        assertThat(LayoutResourceTrees.resolveLayoutTrees(List.of(), Map.of("row", "RowFactory")))
                .isEmpty();
        assertThat(
                        LayoutResourceTrees.resolveLayoutTrees(
                                List.of(List.of(dir)), Map.of("BadName", "RowFactory")))
                .isEmpty();
        assertThat(
                        LayoutResourceTrees.resolveLayoutTrees(
                                Collections.singletonList(null), Map.of("row", "RowFactory")))
                .isEmpty();
        assertThat(LayoutResourceTrees.resolveAllBaseLayoutTrees(List.of())).isEmpty();
        assertThat(LayoutResourceTrees.resolveAllBaseLayoutTrees(Collections.singletonList(null)))
                .isEmpty();
        assertThat(
                        LayoutResourceTrees.resolveAllQualifiedLayoutTrees(
                                List.of(List.of(dir)), Map.of()))
                .isEmpty();
    }

    private static Path writeXml(final Path root, final String relPath, final String content)
            throws IOException {
        final Path path = root.resolve(relPath);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }
}
