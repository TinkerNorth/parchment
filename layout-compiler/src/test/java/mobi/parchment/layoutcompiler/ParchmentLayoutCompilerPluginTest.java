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
        assertThatThrownBy(() -> ext.layout("class")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("default"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("null")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ext.layout("true")).isInstanceOf(IllegalArgumentException.class);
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
    public void resolveLayoutTreesPreservesPriorityLayerOrderAndMatchesOnlyConfiguredLayouts()
            throws IOException {
        final Project project =
                ProjectBuilder.builder().withProjectDir(tempFolder.getRoot()).build();
        final Path highRes = tempFolder.newFolder("res-high").toPath();
        final Path lowRes = tempFolder.newFolder("res-low").toPath();

        final Path highB = highRes.resolve("layout/b_row.xml");
        final Path lowB = lowRes.resolve("layout/b_row.xml");
        final Path lowA = lowRes.resolve("layout/a_row.xml");
        final Path lowOther = lowRes.resolve("layout/unrelated_row.xml");
        Files.createDirectories(highB.getParent());
        Files.createDirectories(lowB.getParent());
        Files.writeString(highB, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(lowB, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(lowA, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(lowOther, "<View/>", StandardCharsets.UTF_8);

        final Directory highDir = project.getLayout().getProjectDirectory().dir("res-high");
        final Directory lowDir = project.getLayout().getProjectDirectory().dir("res-low");
        final List<Collection<Directory>> layers = List.of(List.of(highDir), List.of(lowDir));

        final List<FileTree> trees =
                LayoutResourceTrees.resolveLayoutTrees(
                        layers,
                        Map.of(
                                "b_row", "BRowFactory",
                                "a_row", "ARowFactory",
                                "missing_row", "MissingRowFactory"));

        assertThat(trees).hasSize(2);
        assertThat(trees.get(0).getFiles())
                .extracting(f -> f.toPath().toRealPath())
                .containsExactly(highB.toRealPath());
        assertThat(trees.get(1).getFiles())
                .extracting(f -> f.toPath().toRealPath())
                .containsExactlyInAnyOrder(lowA.toRealPath(), lowB.toRealPath());

        // Newly added overlay file in highRes is picked up lazily by the already-constructed tree.
        final Path highA = highRes.resolve("layout/a_row.xml");
        Files.writeString(highA, "<View/>", StandardCharsets.UTF_8);
        assertThat(trees.get(0).getFiles())
                .extracting(f -> f.toPath().toRealPath())
                .containsExactlyInAnyOrder(highA.toRealPath(), highB.toRealPath());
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
                LayoutResourceTrees.resolveQualifiedLayoutTrees(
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
    public void resolveAllBaseAndQualifiedLayoutTreesAreLazyAndOrderLayersByPriority()
            throws IOException {
        final Project project =
                ProjectBuilder.builder().withProjectDir(tempFolder.getRoot()).build();
        final Path highRes = tempFolder.newFolder("inc-high").toPath();
        final Path lowRes = tempFolder.newFolder("inc-low").toPath();

        final Path lowBadge = lowRes.resolve("layout/badge_part.xml");
        final Path lowXxe = lowRes.resolve("layout/xxe_part.xml");
        final Path lowQualOther = lowRes.resolve("layout-land/other_part.xml");
        Files.createDirectories(lowBadge.getParent());
        Files.createDirectories(lowQualOther.getParent());
        Files.writeString(lowBadge, "<View/>", StandardCharsets.UTF_8);
        // Malformed / XXE XML must never be parsed during configuration-time tree wiring.
        Files.writeString(
                lowXxe,
                "<?xml version=\"1.0\"?>\n"
                        + "<!DOCTYPE a [ <!ENTITY b SYSTEM \"file:///etc/passwd\"> ]>\n"
                        + "<View/>\n",
                StandardCharsets.UTF_8);
        Files.writeString(lowQualOther, "<View/>", StandardCharsets.UTF_8);

        final Directory highDir = project.getLayout().getProjectDirectory().dir("inc-high");
        final Directory lowDir = project.getLayout().getProjectDirectory().dir("inc-low");
        final List<Collection<Directory>> layers = List.of(List.of(highDir), List.of(lowDir));

        // Empty layouts map skips wiring trees altogether.
        assertThat(LayoutResourceTrees.resolveAllBaseLayoutTrees(layers, Map.of())).isEmpty();
        assertThat(LayoutResourceTrees.resolveAllQualifiedLayoutTrees(layers, Map.of())).isEmpty();

        final List<FileTree> baseTrees =
                LayoutResourceTrees.resolveAllBaseLayoutTrees(
                        layers, Map.of("card", "CardFactory"));
        final List<FileTree> qualTrees =
                LayoutResourceTrees.resolveAllQualifiedLayoutTrees(
                        layers, Map.of("card", "CardFactory"));
        assertThat(baseTrees).hasSize(2);
        assertThat(qualTrees).hasSize(2);

        // Create new files in highRes AFTER trees were built (simulating configuration-cache hit).
        final Path highShared = highRes.resolve("layout/shared_part.xml");
        final Path highQualBadge = highRes.resolve("layout-sw600dp/badge_part.xml");
        Files.createDirectories(highShared.getParent());
        Files.createDirectories(highQualBadge.getParent());
        Files.writeString(highShared, "<View/>", StandardCharsets.UTF_8);
        Files.writeString(highQualBadge, "<View/>", StandardCharsets.UTF_8);

        assertThat(baseTrees.get(0).getFiles())
                .extracting(f -> f.toPath().toRealPath())
                .containsExactly(highShared.toRealPath());
        assertThat(baseTrees.get(1).getFiles())
                .extracting(f -> f.toPath().toRealPath())
                .containsExactlyInAnyOrder(lowBadge.toRealPath(), lowXxe.toRealPath());

        final List<Path> matchedQual = new ArrayList<>();
        for (final FileTree tree : qualTrees) {
            for (final File f : tree.getFiles()) {
                matchedQual.add(f.toPath().toRealPath());
            }
        }
        assertThat(matchedQual)
                .containsExactlyInAnyOrder(highQualBadge.toRealPath(), lowQualOther.toRealPath());
    }

    @Test
    public void testKitAddingNewIncludeAndVariantOverlayWorksAcrossConfigurationCacheHit()
            throws IOException {
        final Path projectDir = newTestKitProject("testkit-lazy-include-cc");
        final Path cacheDir = tempFolder.newFolder("local-lazy-include-cache").toPath();
        writeSettingsWithLocalBuildCache(projectDir, cacheDir);

        final Path lowLayoutDir = projectDir.resolve("src/main/res/layout");
        Files.createDirectories(lowLayoutDir);
        final Path tileFile = lowLayoutDir.resolve("tile.xml");
        Files.writeString(
                tileFile,
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"180dp\">\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:text=\"BASE\" />\n"
                        + "</FrameLayout>\n",
                StandardCharsets.UTF_8);

        // Wire lazy FileTree layers mirroring AndroidVariantRegistrar (res-high before res-low).
        Files.writeString(
                projectDir.resolve("build.gradle.kts"),
                "import mobi.parchment.layoutcompiler.GenerateLayoutFactoriesTask\n"
                    + "import mobi.parchment.layoutcompiler.ParchmentLayoutCompilerExtension\n\n"
                    + "plugins {\n"
                    + "    id(\"mobi.parchment.layout-compiler\")\n"
                    + "}\n\n"
                    + "parchmentLayoutCompiler {\n"
                    + "    packageName.set(\"com.example.generated\")\n"
                    + "    layout(\"tile\")\n"
                    + "}\n\n"
                    + "val ext = extensions.getByType<ParchmentLayoutCompilerExtension>()\n"
                    + "val resLayers = listOf(\n"
                    + "    layout.projectDirectory.dir(\"src/debug/res\"),\n"
                    + "    layout.projectDirectory.dir(\"src/main/res\"),\n"
                    + ")\n"
                    + "tasks.register<GenerateLayoutFactoriesTask>(\"generateFactories\") {\n"
                    + "    outputPackage.set(ext.packageName.orElse(\"com.example.generated\"))\n"
                    + "    rPackage.set(\"com.example\")\n"
                    + "    layouts.set(ext.layouts)\n"
                    + "    fallbackToLayoutInflater.set(ext.fallbackToLayoutInflater)\n"
                    + "    layoutFiles.from(ext.layouts.map { map ->\n"
                    + "        val patterns = map.keys.map { \"layout/$it.xml\" }\n"
                    + "        resLayers.map { dir -> dir.asFileTree.matching { include(patterns) }"
                    + " }\n"
                    + "    })\n"
                    + "    qualifiedLayoutFiles.from(ext.layouts.map { map ->\n"
                    + "        val patterns = map.keys.map { \"layout-*/$it.xml\" }\n"
                    + "        resLayers.map { dir -> dir.asFileTree.matching { include(patterns) }"
                    + " }\n"
                    + "    })\n"
                    + "    includedLayoutFiles.from(ext.layouts.map { map ->\n"
                    + "        if (map.isEmpty()) emptyList()\n"
                    + "        else resLayers.map { dir -> dir.asFileTree.matching {"
                    + " include(\"layout/*.xml\") } }\n"
                    + "    })\n"
                    + "    includedQualifiedLayoutFiles.from(ext.layouts.map { map ->\n"
                    + "        if (map.isEmpty()) emptyList()\n"
                    + "        else resLayers.map { dir -> dir.asFileTree.matching {"
                    + " include(\"layout-*/*.xml\") } }\n"
                    + "    })\n"
                    + "    outputDirectory.set(layout.buildDirectory.dir(\"generated/parchment\"))\n"
                    + "}\n",
                StandardCharsets.UTF_8);

        final Path tileFactory =
                projectDir.resolve(
                        "build/generated/parchment/com/example/generated/TileFactory.java");

        // 1. Initial run with no <include> stores configuration cache.
        final BuildResult first =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(first.task(":generateFactories").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(first.getOutput()).contains("Configuration cache entry stored.");
        assertThat(Files.readString(tileFactory, StandardCharsets.UTF_8))
                .contains("v1.setText(\"BASE\");");

        // 2. Edit tile.xml to add a brand-new <include layout="@layout/new_badge" /> and create
        // new_badge.xml without changing build.gradle.kts: config cache MUST be reused and the new
        // include MUST be resolved and compiled cleanly.
        Files.writeString(
                lowLayoutDir.resolve("new_badge.xml"),
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"MAIN_BADGE\" />\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                tileFile,
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"180dp\">\n"
                        + "    <include layout=\"@layout/new_badge\" />\n"
                        + "</FrameLayout>\n",
                StandardCharsets.UTF_8);
        final BuildResult addedInclude =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(addedInclude.task(":generateFactories").getOutcome())
                .isEqualTo(TaskOutcome.SUCCESS);
        assertThat(addedInclude.getOutput()).contains("Configuration cache entry reused.");
        assertThat(Files.readString(tileFactory, StandardCharsets.UTF_8))
                .contains("v1.setText(\"MAIN_BADGE\");");

        // 3. Add a higher-priority variant overlay src/debug/res/layout/new_badge.xml while reusing
        // the configuration cache: the debug overlay MUST win over main.
        final Path debugLayoutDir = projectDir.resolve("src/debug/res/layout");
        Files.createDirectories(debugLayoutDir);
        Files.writeString(
                debugLayoutDir.resolve("new_badge.xml"),
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"DEBUG_OVERLAY\" />\n",
                StandardCharsets.UTF_8);
        final BuildResult overlayRun =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(overlayRun.task(":generateFactories").getOutcome())
                .isEqualTo(TaskOutcome.SUCCESS);
        assertThat(overlayRun.getOutput()).contains("Configuration cache entry reused.");
        assertThat(Files.readString(tileFactory, StandardCharsets.UTF_8))
                .contains("v1.setText(\"DEBUG_OVERLAY\");");

        // 4. Add a configuration-qualified override for the newly added include while reusing the
        // configuration cache: strict mode MUST detect it and fail cleanly.
        final Path landBadge = projectDir.resolve("src/main/res/layout-land/new_badge.xml");
        Files.createDirectories(landBadge.getParent());
        Files.writeString(
                landBadge,
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"LAND_BADGE\" />\n",
                StandardCharsets.UTF_8);
        final BuildResult qualFail =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .buildAndFail();
        assertThat(qualFail.getOutput())
                .contains("Configuration cache entry reused.")
                .contains("Layout 'tile' includes layout 'new_badge'")
                .contains("layout-land/new_badge.xml");
    }

    @Test
    public void testKitNarrowedIncludeInputsPreserveBuildCacheWhenUnrelatedLayoutsChange()
            throws IOException {
        final Path projectDir = newTestKitProject("testkit-narrow-cache");
        final Path cacheDir = tempFolder.newFolder("local-narrow-cache").toPath();
        writeSettingsWithLocalBuildCache(projectDir, cacheDir);

        final Path layoutDir = projectDir.resolve("src/main/res/layout");
        final Path landDir = projectDir.resolve("src/main/res/layout-land");
        Files.createDirectories(layoutDir);
        Files.createDirectories(landDir);

        Files.writeString(
                layoutDir.resolve("tile.xml"),
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"180dp\">\n"
                        + "    <include layout=\"@layout/badge\" />\n"
                        + "</FrameLayout>\n",
                StandardCharsets.UTF_8);
        final Path badgeFile = layoutDir.resolve("badge.xml");
        Files.writeString(
                badgeFile,
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"V1\" />\n",
                StandardCharsets.UTF_8);
        final Path unrelatedBase = layoutDir.resolve("unrelated_screen.xml");
        final Path unrelatedLand = landDir.resolve("unrelated_screen.xml");
        Files.writeString(unrelatedBase, "<View/>\n", StandardCharsets.UTF_8);
        Files.writeString(unrelatedLand, "<View/>\n", StandardCharsets.UTF_8);

        Files.writeString(
                projectDir.resolve("build.gradle.kts"),
                "import mobi.parchment.layoutcompiler.GenerateLayoutFactoriesTask\n"
                    + "import mobi.parchment.layoutcompiler.ParchmentLayoutCompilerExtension\n\n"
                    + "plugins {\n"
                    + "    id(\"mobi.parchment.layout-compiler\")\n"
                    + "}\n\n"
                    + "parchmentLayoutCompiler {\n"
                    + "    packageName.set(\"com.example.generated\")\n"
                    + "    layout(\"tile\")\n"
                    + "}\n\n"
                    + "val ext = extensions.getByType<ParchmentLayoutCompilerExtension>()\n"
                    + "tasks.register<GenerateLayoutFactoriesTask>(\"generateFactories\") {\n"
                    + "    outputPackage.set(ext.packageName.orElse(\"com.example.generated\"))\n"
                    + "    rPackage.set(\"com.example\")\n"
                    + "    layouts.set(ext.layouts)\n"
                    + "    fallbackToLayoutInflater.set(ext.fallbackToLayoutInflater)\n"
                    + "    layoutFiles.from(layout.projectDirectory.file(\"src/main/res/layout/tile.xml\"))\n"
                    + "    qualifiedLayoutFiles.from(layout.projectDirectory.dir(\"src/main/res\").asFileTree.matching"
                    + " { include(\"layout-*/tile.xml\") })\n"
                    + "    includedLayoutFiles.from(layout.projectDirectory.file(\"src/main/res/layout/badge.xml\"))\n"
                    + "    includedQualifiedLayoutFiles.from(layout.projectDirectory.dir(\"src/main/res\").asFileTree.matching"
                    + " { include(\"layout-*/badge.xml\") })\n"
                    + "    outputDirectory.set(layout.buildDirectory.dir(\"generated/parchment\"))\n"
                    + "}\n",
                StandardCharsets.UTF_8);

        final BuildResult first =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(first.task(":generateFactories").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);

        // Editing unrelated layouts in both res/layout/ and res/layout-land/ must NOT bust build
        // cache or configuration cache.
        Files.writeString(unrelatedBase, "<FrameLayout/>\n", StandardCharsets.UTF_8);
        Files.writeString(unrelatedLand, "<FrameLayout/>\n", StandardCharsets.UTF_8);
        deleteDirectory(projectDir.resolve("build/generated"));
        final BuildResult cached =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(cached.task(":generateFactories").getOutcome())
                .isEqualTo(TaskOutcome.FROM_CACHE);
        assertThat(cached.getOutput()).contains("Configuration cache entry reused.");

        // Editing transitively included badge.xml MUST invalidate cache and regenerate.
        Files.writeString(
                badgeFile,
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"V2\" />\n",
                StandardCharsets.UTF_8);
        final BuildResult updated =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(updated.task(":generateFactories").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        final Path tileFactory =
                projectDir.resolve(
                        "build/generated/parchment/com/example/generated/TileFactory.java");
        assertThat(Files.readString(tileFactory, StandardCharsets.UTF_8))
                .contains("v1.setText(\"V2\");");
    }

    @Test
    public void
            testKitInlinesIncludesInvalidatesOnIncludedEditsAndDetectsTransitiveQualifiedOverrides()
                    throws IOException {
        final Path projectDir = newTestKitProject("testkit-includes");
        final Path cacheDir = tempFolder.newFolder("local-includes-cache").toPath();
        writeSettingsWithLocalBuildCache(projectDir, cacheDir);

        final Path layoutDir = projectDir.resolve("src/main/res/layout");
        Files.createDirectories(layoutDir);
        Files.writeString(
                layoutDir.resolve("tile.xml"),
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"180dp\">\n"
                        + "    <include layout=\"@layout/content\" />\n"
                        + "</FrameLayout>\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                layoutDir.resolve("content.xml"),
                "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                        + "    <include layout=\"@layout/badge\" />\n"
                        + "</merge>\n",
                StandardCharsets.UTF_8);
        final Path badgeFile = layoutDir.resolve("badge.xml");
        Files.writeString(
                badgeFile,
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"V1\" />\n",
                StandardCharsets.UTF_8);

        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    layout(\"tile\")\n"
                        + "}\n");

        // 1. Initial run inlines 2-level include -> merge -> badge cleanly.
        final BuildResult first =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(first.task(":generateFactories").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        final Path tileFactory =
                projectDir.resolve(
                        "build/generated/parchment/com/example/generated/TileFactory.java");
        assertThat(Files.readString(tileFactory, StandardCharsets.UTF_8))
                .contains("v1.setText(\"V1\");");

        // 2. Modifying transitively included badge.xml invalidates cache and regenerates.
        Files.writeString(
                badgeFile,
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"V2\" />\n",
                StandardCharsets.UTF_8);
        final BuildResult updated =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .build();
        assertThat(updated.task(":generateFactories").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(Files.readString(tileFactory, StandardCharsets.UTF_8))
                .contains("v1.setText(\"V2\");");

        // 3. Adding qualified override res/layout-land/badge.xml fails strict mode naming both
        // top-level 'tile', included 'badge', and 'layout-land/badge.xml'.
        final Path landBadge = projectDir.resolve("src/main/res/layout-land/badge.xml");
        Files.createDirectories(landBadge.getParent());
        Files.writeString(
                landBadge,
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"LAND\" />\n",
                StandardCharsets.UTF_8);
        final BuildResult strictQualFail =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories",
                                "--build-cache",
                                "--configuration-cache",
                                "--stacktrace")
                        .buildAndFail();
        assertThat(strictQualFail.getOutput())
                .contains("Layout 'tile' includes layout 'badge'")
                .contains("layout-land/badge.xml");

        // 4. Enabling fallbackToLayoutInflater emits LayoutInflater fallback for 'tile'.
        writeTaskBuildFile(
                projectDir,
                "parchmentLayoutCompiler {\n"
                        + "    packageName.set(\"com.example.generated\")\n"
                        + "    fallbackToLayoutInflater.set(true)\n"
                        + "    layout(\"tile\")\n"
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
        assertThat(Files.readString(tileFactory, StandardCharsets.UTF_8))
                .contains(
                        "return LayoutInflater.from(context).inflate(R.layout.tile, parent,"
                                + " false);");

        // 5. XXE inside transitive qualified override layout-land/badge.xml fails even in fallback.
        Files.writeString(
                landBadge,
                "<?xml version=\"1.0\"?>\n"
                        + "<!DOCTYPE a [ <!ENTITY b SYSTEM \"file:///etc/passwd\"> ]>\n"
                        + "<View xmlns:android=\"http://schemas.android.com/apk/res/android\""
                        + " android:layout_width=\"1dp\" android:layout_height=\"1dp\" />\n",
                StandardCharsets.UTF_8);
        final BuildResult xxeFail =
                GradleRunner.create()
                        .withProjectDir(projectDir.toFile())
                        .withPluginClasspath()
                        .withArguments(
                                "generateFactories", "--build-cache", "--configuration-cache")
                        .buildAndFail();
        assertThat(xxeFail.getOutput()).contains("badge.xml:");
    }

    @Test
    public void testKitSupportsBuildCacheConfigurationCacheAndStaleCleanup() throws IOException {
        final Path projectDir = newTestKitProject("testkit-cache");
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
        final Path projectDir = newTestKitProject("testkit-qualified");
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
        final Path projectDir = newTestKitProject("testkit-errors");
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

    private Path newTestKitProject(final String name) throws IOException {
        final Path projectDir = tempFolder.newFolder(name).toPath();
        // These tests edit inputs and delete outputs between consecutive builds. Rescan the
        // fixture instead of relying on asynchronous file events reaching the daemon in time.
        Files.writeString(
                projectDir.resolve("gradle.properties"),
                "org.gradle.vfs.watch=false\n",
                StandardCharsets.UTF_8);
        return projectDir;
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
                        + "    layoutFiles.from(ext.layouts.map { map -> map.keys.map {"
                        + " layout.projectDirectory.file(\"src/main/res/layout/$it.xml\").asFile"
                        + " }.filter { it.isFile } })\n"
                        + "    qualifiedLayoutFiles.from(layout.projectDirectory.dir(\"src/main/res\").asFileTree.matching"
                        + " { include(\"layout-*/*.xml\") })\n"
                        + "    includedLayoutFiles.from(layout.projectDirectory.dir(\"src/main/res/layout\").asFileTree.matching"
                        + " { include(\"*.xml\") })\n"
                        + "    includedQualifiedLayoutFiles.from(layout.projectDirectory.dir(\"src/main/res\").asFileTree.matching"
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
