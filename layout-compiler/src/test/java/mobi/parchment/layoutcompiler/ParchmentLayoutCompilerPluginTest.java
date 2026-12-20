// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileTree;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class ParchmentLayoutCompilerPluginTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void extensionValidatesLayoutAndClassNamesAndAutoDerivesPascalCase() {
        final Project project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("mobi.parchment.layout-compiler");

        final ParchmentLayoutCompilerExtension ext =
                project.getExtensions().getByType(ParchmentLayoutCompilerExtension.class);
        assertThat(ext.getFallbackToLayoutInflater().get()).isFalse();

        ext.layout("recycling_card");
        ext.layout("row_2_item");
        ext.layout("custom_card", "CustomRowFactory");

        assertThat(ext.getLayouts().get())
                .containsEntry("recycling_card", "RecyclingCardFactory")
                .containsEntry("row_2_item", "Row2ItemFactory")
                .containsEntry("custom_card", "CustomRowFactory");

        assertThatThrownBy(() -> ext.layout("RecyclingCard"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("123_row"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("../evil"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("card-row"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("valid_row", "class"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("valid_row", "var"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("valid_row", "record"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("valid_row", "_"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("valid_row", "123Factory"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("valid_row", "pkg.FooFactory"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void resolveLayoutFilesSelectsHighestPriorityOverlayInDeterministicOrder()
            throws IOException {
        final Project project =
                ProjectBuilder.builder().withProjectDir(tempFolder.getRoot()).build();
        final Path highRes = tempFolder.newFolder("res-high").toPath();
        final Path lowRes = tempFolder.newFolder("res-low").toPath();

        final Path highB = highRes.resolve("layout/b_row.xml");
        final Path lowB = lowRes.resolve("layout/b_row.xml");
        final Path lowA = lowRes.resolve("layout/a_row.xml");
        Files.createDirectories(highB.getParent());
        Files.createDirectories(lowB.getParent());
        Files.writeString(highB, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(lowB, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(lowA, "<View/>", StandardCharsets.UTF_8);

        final Directory highDir = project.getLayout().getProjectDirectory().dir("res-high");
        final Directory lowDir = project.getLayout().getProjectDirectory().dir("res-low");
        final List<Collection<Directory>> layers = List.of(List.of(highDir), List.of(lowDir));

        final List<File> resolved =
                ParchmentLayoutCompilerPlugin.resolveLayoutFiles(
                        layers,
                        Map.of(
                                "b_row", "BRowFactory",
                                "a_row", "ARowFactory",
                                "missing_row", "MissingRowFactory"));

        assertThat(resolved)
                .extracting(File::toPath)
                .containsExactly(lowA.toRealPath(), highB.toRealPath());
    }

    @Test
    public void resolveQualifiedLayoutTreesMatchesOnlyConfiguredLayoutsAcrossLayers()
            throws IOException {
        final Project project =
                ProjectBuilder.builder().withProjectDir(tempFolder.getRoot()).build();
        final Path highRes = tempFolder.newFolder("q-high").toPath();
        final Path lowRes = tempFolder.newFolder("q-low").toPath();

        final Path landA = highRes.resolve("layout-land/a_row.xml");
        final Path swB = lowRes.resolve("layout-sw600dp/b_row.xml");
        final Path landOther = lowRes.resolve("layout-land/unrelated.xml");
        final Path valuesStrings = lowRes.resolve("values/strings.xml");
        Files.createDirectories(landA.getParent());
        Files.createDirectories(swB.getParent());
        Files.createDirectories(landOther.getParent());
        Files.createDirectories(valuesStrings.getParent());
        Files.writeString(landA, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(swB, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(landOther, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(valuesStrings, "<resources/>", StandardCharsets.UTF_8);

        final Directory highDir = project.getLayout().getProjectDirectory().dir("q-high");
        final Directory lowDir = project.getLayout().getProjectDirectory().dir("q-low");
        final List<Collection<Directory>> layers = List.of(List.of(highDir), List.of(lowDir));

        final List<FileTree> trees =
                ParchmentLayoutCompilerPlugin.resolveQualifiedLayoutTrees(
                        layers, Map.of("a_row", "ARowFactory", "b_row", "BRowFactory"));

        final List<Path> matched = new ArrayList<>();
        for (final FileTree tree : trees) {
            for (final File f : tree.getFiles()) {
                matched.add(f.toPath().toRealPath());
            }
        }
        assertThat(matched).containsExactlyInAnyOrder(landA.toRealPath(), swB.toRealPath());
    }

    @Test
    public void testKitSupportsBuildCacheConfigurationCacheAndStaleCleanup() throws IOException {
        final Path projectDir = tempFolder.newFolder("testkit-cache").toPath();
        final Path cacheDir = tempFolder.newFolder("local-build-cache").toPath();
        writeSettingsWithLocalBuildCache(projectDir, cacheDir);

        final Path layoutDir = projectDir.resolve("src/main/res/layout");
        Files.createDirectories(layoutDir);
        Files.writeString(
                layoutDir.resolve("item_card.xml"),
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        + "    <TextView\n"
                        + "        android:id=\"@+id/title\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\" />\n"
                        + "</LinearLayout>\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                layoutDir.resolve("extra_card.xml"),
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"16dp\" />\n",
                StandardCharsets.UTF_8);

        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    layout(\"item_card\")\n"
                        + "    layout(\"extra_card\")\n"
                        + "}\n");

        // 1. First run: generates both files and stores configuration cache + build cache entries.
        final BuildResult firstRun =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();

        assertThat(firstRun.task(":generateFactories").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(firstRun.getOutput()).contains("Configuration cache entry stored.");

        final Path itemFactory =
                projectDir.resolve(
                        "build/generated/parchment/com/example/generated/ItemCardFactory.java");
        final Path extraFactory =
                projectDir.resolve(
                        "build/generated/parchment/com/example/generated/ExtraCardFactory.java");
        assertThat(itemFactory).exists();
        assertThat(extraFactory).exists();
        assertThat(Files.readString(itemFactory, StandardCharsets.UTF_8))
                .contains("public final class ItemCardFactory implements TypedViewFactory")
                .contains("v1.setId(R.id.title);");

        // 2. Delete output directory and re-run: verifies BOTH Configuration Cache reuse AND
        // @CacheableTask FROM-CACHE hit!
        deleteDirectory(projectDir.resolve("build/generated"));
        final BuildResult cachedRun =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();

        assertThat(cachedRun.task(":generateFactories").getOutcome())
                .isEqualTo(TaskOutcome.FROM_CACHE);
        assertThat(cachedRun.getOutput()).contains("Configuration cache entry reused.");
        assertThat(itemFactory).exists();
        assertThat(extraFactory).exists();

        // 3. Remove extra_card from configuration and verify stale ExtraCardFactory.java is
        // cleaned.
        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    layout(\"item_card\")\n"
                        + "}\n");
        final BuildResult prunedRun =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments("generateFactories", "--configuration-cache", "--stacktrace")
                        .build();

        assertThat(prunedRun.task(":generateFactories").getOutcome())
                .isEqualTo(TaskOutcome.SUCCESS);
        assertThat(itemFactory).exists();
        assertThat(extraFactory).doesNotExist();
    }

    @Test
    public void testKitHandlesConfigurationQualifiedOverridesAndInvalidatesCache()
            throws IOException {
        final Path projectDir = tempFolder.newFolder("testkit-qualified").toPath();
        final Path cacheDir = tempFolder.newFolder("local-qualified-cache").toPath();
        writeSettingsWithLocalBuildCache(projectDir, cacheDir);

        final Path layoutDir = projectDir.resolve("src/main/res/layout");
        Files.createDirectories(layoutDir);
        final String validXml =
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"48dp\" />\n";
        Files.writeString(layoutDir.resolve("card.xml"), validXml, StandardCharsets.UTF_8);

        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    layout(\"card\")\n"
                        + "}\n");

        // 1. Initial cached run with no qualified overrides succeeds and populates build cache.
        final BuildResult initial =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(initial.task(":generateFactories").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        final Path cardFactory =
                projectDir.resolve(
                        "build/generated/parchment/com/example/generated/CardFactory.java");
        assertThat(Files.readString(cardFactory, StandardCharsets.UTF_8))
                .contains("new View(context)")
                .doesNotContain("LayoutInflater");

        // 2. Adding res/layout-land/card.xml MUST invalidate the previously cached build and fail
        // cleanly in strict mode naming layout-land/card.xml.
        final Path landDir = projectDir.resolve("src/main/res/layout-land");
        Files.createDirectories(landDir);
        final Path landCard = landDir.resolve("card.xml");
        Files.writeString(landCard, validXml, StandardCharsets.UTF_8);

        final BuildResult strictFailure =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .buildAndFail();
        assertThat(strictFailure.getOutput())
                .contains("Layout 'card' has configuration-qualified override(s)")
                .contains("layout-land/card.xml");

        // 3. Opting into fallbackToLayoutInflater = true emits LayoutInflater fallback so Android
        // selects the right configuration-qualified XML at runtime.
        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    fallbackToLayoutInflater.set(true)\n"
                        + "    layout(\"card\")\n"
                        + "}\n");
        final BuildResult fallbackRun =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(fallbackRun.task(":generateFactories").getOutcome())
                .isEqualTo(TaskOutcome.SUCCESS);
        assertThat(Files.readString(cardFactory, StandardCharsets.UTF_8))
                .contains(
                        "return LayoutInflater.from(context).inflate(R.layout.card, parent,"
                                + " false);");

        // 4. Malformed XML / XXE inside the qualified override still fails even with fallback.
        Files.writeString(
                landCard,
                "<?xml version=\"1.0\"?>\n"
                        + "<!DOCTYPE a [ <!ENTITY b SYSTEM \"file:///etc/passwd\"> ]>\n"
                        + validXml,
                StandardCharsets.UTF_8);
        final BuildResult xxeFailure =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories", "--build-cache", "--configuration-cache")
                        .buildAndFail();
        assertThat(xxeFailure.getOutput()).contains("card.xml:");
    }

    @Test
    public void testKitFailsCleanlyOnMissingLayoutAndDuplicateClassAndSupportsFallback()
            throws IOException {
        final Path projectDir = tempFolder.newFolder("testkit-errors").toPath();
        Files.writeString(
                projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"testkit-errors\"\n",
                StandardCharsets.UTF_8);

        final Path layoutDir = projectDir.resolve("src/main/res/layout");
        Files.createDirectories(layoutDir);
        Files.writeString(
                layoutDir.resolve("unsupported_card.xml"),
                "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\" />\n",
                StandardCharsets.UTF_8);

        // 1. Missing layout fails cleanly (never silently skipped).
        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    layout(\"missing_card\")\n"
                        + "}\n");
        final BuildResult missingResult =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments("generateFactories", "--configuration-cache")
                        .buildAndFail();
        assertThat(missingResult.getOutput())
                .contains("Configured Parchment layout 'missing_card' was not found");

        // 2. Duplicate generated class name fails cleanly.
        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    layout(\"first_card\", \"SameFactory\")\n"
                        + "    layout(\"second_card\", \"SameFactory\")\n"
                        + "}\n");
        final BuildResult duplicateResult =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments("generateFactories")
                        .buildAndFail();
        assertThat(duplicateResult.getOutput())
                .contains("Duplicate generated factory class name 'SameFactory'");

        // 3. Opt-in fallbackToLayoutInflater generates LayoutInflater fallback cleanly.
        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    fallbackToLayoutInflater.set(true)\n"
                        + "    layout(\"unsupported_card\")\n"
                        + "}\n");
        final BuildResult fallbackResult =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments("generateFactories", "--configuration-cache")
                        .build();
        assertThat(fallbackResult.task(":generateFactories").getOutcome())
                .isEqualTo(TaskOutcome.SUCCESS);
        final Path fallbackFile =
                projectDir.resolve(
                        "build/generated/parchment/com/example/generated/UnsupportedCardFactory.java");
        assertThat(Files.readString(fallbackFile, StandardCharsets.UTF_8))
                .contains(
                        "return LayoutInflater.from(context).inflate(R.layout.unsupported_card,"
                                + " parent, false);");

        // 4. Malformed XML / XXE still fails even with fallbackToLayoutInflater = true.
        Files.writeString(
                layoutDir.resolve("xxe_card.xml"),
                "<?xml version=\"1.0\"?>\n"
                        + "<!DOCTYPE a [ <!ENTITY b SYSTEM \"file:///etc/passwd\"> ]>\n"
                        + "<View xmlns:android=\"http://schemas.android.com/apk/res/android\""
                        + " android:layout_width=\"match_parent\""
                        + " android:layout_height=\"wrap_content\" />\n",
                StandardCharsets.UTF_8);
        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    fallbackToLayoutInflater.set(true)\n"
                        + "    layout(\"xxe_card\")\n"
                        + "}\n");
        final BuildResult xxeResult =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments("generateFactories", "--configuration-cache")
                        .buildAndFail();
        assertThat(xxeResult.getOutput()).contains("xxe_card.xml:");
    }

    private static void writeSettingsWithLocalBuildCache(final Path projectDir, final Path cacheDir)
            throws IOException {
        final String escapedCachePath = cacheDir.toAbsolutePath().toString().replace("\\", "\\\\");
        Files.writeString(
                projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"testkit-cache\"\n"
                        + "buildCache {\n"
                        + "    local {\n"
                        + "        directory = file(\""
                        + escapedCachePath
                        + "\")\n"
                        + "    }\n"
                        + "}\n",
                StandardCharsets.UTF_8);
    }

    private static void writeTaskBuildFile(final Path projectDir, final String extensionBlock)
            throws IOException {
        Files.writeString(
                projectDir.resolve("build.gradle.kts"),
                "import mobi.parchment.layoutcompiler.GenerateLayoutFactoriesTask\n"
                    + "import mobi.parchment.layoutcompiler.ParchmentLayoutCompilerExtension\n\n"
                    + "plugins {\n"
                    + "    id(\"mobi.parchment.layout-compiler\")\n"
                    + "}\n\n"
                        + extensionBlock
                        + "\n"
                        + "val ext = extensions.getByType<ParchmentLayoutCompilerExtension>()\n"
                        + "tasks.register<GenerateLayoutFactoriesTask>(\"generateFactories\") {\n"
                        + "    outputPackage.set(ext.packageName.orElse(\"com.example.generated\"))\n"
                        + "    rPackage.set(\"com.example\")\n"
                        + "    layouts.set(ext.layouts)\n"
                        + "    fallbackToLayoutInflater.set(ext.fallbackToLayoutInflater)\n"
                        + "    layoutFiles.from(layout.projectDirectory.dir(\"src/main/res/layout\").asFileTree.matching"
                        + " { include(\"*.xml\") })\n"
                        + "    qualifiedLayoutFiles.from(layout.projectDirectory.dir(\"src/main/res\").asFileTree.matching"
                        + " { include(\"layout-*/*.xml\") })\n"
                        + "    outputDirectory.set(layout.buildDirectory.dir(\"generated/parchment\"))\n"
                        + "}\n",
                StandardCharsets.UTF_8);
    }

    private static void deleteDirectory(final Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            final List<Path> paths = stream.sorted((a, b) -> b.compareTo(a)).toList();
            for (final Path p : paths) {
                Files.deleteIfExists(p);
            }
        }
    }
}
