// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import org.gradle.api.Task
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.gradle.api.file.FileCollection

fun Task.ktlintSource(): FileCollection = javaClass.getMethod("getSource").invoke(this) as FileCollection

fun Task.addKtlintSources(sources: List<Any>) {
    if (sources.isNotEmpty()) {
        javaClass.getMethod("source", Array<Any>::class.java).invoke(this, sources.toTypedArray())
    }
}

fun Task.isKtlintCheckTask(): Boolean =
    javaClass.name.startsWith("org.jlleitschuh.gradle.ktlint.tasks.KtLintCheckTask")

// The harnesses copy fixtures into temporary projects. Check the original sources
// only on request, keeping them off the Compose compilation classpath.
val consumerSources =
    if (providers.gradleProperty("checkConsumerFixtures").orNull == "true") {
        val required =
            mapOf(
                "app" to listOf("main", "test"),
                "coexist" to listOf("main", "test"),
                "client" to listOf("main", "core", "bridge", "pre31", "v31Core", "v31Bridge"),
            )
        val upgrades =
            required.map { (module, sets) ->
                val sources = fileTree("../../checks/upgrade/$module/src") { include("**/*.kt", "**/*.kts") }
                for (name in sets) {
                    check(!sources.matching { include("$name/**/*.kt") }.isEmpty) {
                        "No Kotlin upgrade fixtures in $module/src/$name"
                    }
                }
                sources
            }
        val contracts = fileTree("../../checks/upgrade/contracts") { include("**/*.kt") }
        check(contracts.dir.resolve("test/parchment/upgrade/InvalidNulls.kt").isFile) {
            "Missing Kotlin nullability probe"
        }
        val recipes = fileTree("../../website/recipes/com/example/coast") { include("*.kt") }
        check(!recipes.isEmpty) { "No Kotlin activities in the website recipes" }
        val guides =
            listOf("app", "bridge").map { module ->
                val tests = fileTree("../../website/tests/consumer/$module/src/test") { include("**/*.kt") }
                check(!tests.isEmpty) { "No Kotlin $module tests in the website consumer" }
                tests
            }
        val readerFiles =
            mapOf(
                "upgrade" to
                    listOf(
                        "settings.gradle.kts",
                        "artifacts.gradle.kts",
                        "app/build.gradle.kts",
                        "client/build.gradle.kts",
                        "coexist/build.gradle.kts",
                    ),
                "compose" to
                    listOf(
                        "build.gradle.kts",
                        "src/main/java/probe/shelf/Reader.kt",
                        "apk/build.gradle.kts",
                        "apk/src/main/java/probe/shelf/apk/ShelfProbeActivity.kt",
                    ),
                "compose-native" to listOf("build.gradle.kts", "src/main/java/probe/lazy/Reader.kt"),
                "coroutines" to listOf("build.gradle.kts", "src/main/java/probe/nativeview/Reader.kt"),
                "consumers" to listOf("record-inputs.gradle.kts", "settings.gradle.kts"),
            )
        val readers =
            readerFiles.map { (module, names) ->
                val sources =
                    fileTree("../../checks/$module") {
                        if (module == "upgrade") {
                            include("*.kts", "*/*.kts")
                        } else {
                            include("**/*.kt", "**/*.kts")
                        }
                    }
                for (name in names) {
                    check(sources.dir.resolve(name).isFile) { "Missing consumer fixture checks/$module/$name" }
                }
                sources
            }
        val buildLogic = fileTree("../../build-logic/src") { include("**/*.kt") }
        check(!buildLogic.isEmpty) { "No Kotlin sources in build-logic/src" }
        upgrades + listOf(contracts, recipes, buildLogic) + guides + readers
    } else {
        emptyList()
    }

// kotlinScriptAdditionalPaths adds every *.kts at each source root. Keep both
// tasks restricted to the selected fixture trees.
val scriptCheck = tasks.named("runKtlintCheckOverKotlinScripts")
scriptCheck.configure { addKtlintSources(consumerSources) }
tasks.named("runKtlintFormatOverKotlinScripts") { addKtlintSources(consumerSources) }

// Keep ktlint's saved findings and formatting snapshot separate from standalone runs.
if (consumerSources.isNotEmpty()) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/consumer-fixtures"))
}

// Run the CLI in its own JVM. The detekt 1.x Gradle plugin uses deprecated Gradle APIs.
val detektCli = configurations.dependencyScope("detektCli")
val detektClasspath =
    configurations.resolvable("detektClasspath") {
        extendsFrom(detektCli.get())
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        }
    }

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    add(detektCli.name, catalog.findLibrary("detekt-cli").get())
}

val detekt =
    tasks.register<JavaExec>("detekt") {
        group = "verification"
        description = "Checks Kotlin modules and any requested consumer fixtures."
        classpath(detektClasspath)
        mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
        val moduleSources =
            rootProject.allprojects.map { module ->
                val sources = module.fileTree("src") { include("**/*.kt", "**/*.kts") }
                val kotlin = sources.matching { include("**/*.kt") }.files
                check(kotlin.isNotEmpty()) { "No Kotlin sources in ${sources.dir}" }
                // A misspelled source set is visible to Detekt but absent from Android's ktlint tasks.
                val checks = module.tasks.filter { it.enabled && it.isKtlintCheckTask() }
                val missing = kotlin - checks.flatMap { it.ktlintSource().files }.toSet()
                check(missing.isEmpty()) { "Kotlin sources missing from ktlint: $missing" }
                sources
            }
        val sources = files(moduleSources, consumerSources)
        if (consumerSources.isNotEmpty()) {
            val allFixtures =
                fileTree("../..") {
                    include("build-logic/src/**/*.kt")
                    include("checks/upgrade/*.kts", "checks/upgrade/*/*.kts")
                    include("checks/upgrade/*/src/**/*.kt", "checks/upgrade/*/src/**/*.kts")
                    include("checks/upgrade/contracts/**/*.kt")
                    include("website/recipes/**/*.kt")
                    include("website/tests/consumer/*/src/test/**/*.kt")
                    include("checks/compose/**/*.kt", "checks/compose/**/*.kts")
                    include("checks/compose-native/**/*.kt", "checks/compose-native/**/*.kts")
                    include("checks/coroutines/**/*.kt", "checks/coroutines/**/*.kts")
                    include("checks/consumers/**/*.kt", "checks/consumers/**/*.kts")
                }
            val covered = sources.files.intersect(scriptCheck.get().ktlintSource().files)
            val missing = allFixtures.files - covered
            check(missing.isEmpty()) { "Consumer fixtures missing from ktlint or detekt: $missing" }
        }
        inputs.files(sources).withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.file("detekt.yml").withPathSensitivity(PathSensitivity.NONE)
        val report = layout.buildDirectory.file("reports/detekt/detekt.html")
        outputs.file(report)
        val paths =
            sources.files
                .map { it.relativeTo(projectDir).path }
                .sorted()
                .joinToString(",")
        args("--input", paths, "--config", "detekt.yml", "--build-upon-default-config")
        args("--report", "html:${report.get().asFile}")
    }

if (findProject(":paging-check") != null && findProject(":mosaic-trial") != null) {
    tasks.register("checkAnalysisSources") {
        group = "verification"
        description = "Checks that a clean CodeQL build compiles every standalone Android Kotlin source."
        notCompatibleWithConfigurationCache("Inspects compiler task results and inputs after execution.")
        val variants =
            mapOf(
                ":" to listOf("Debug", "DebugUnitTest", "DebugAndroidTest"),
                ":parchment-compose" to listOf("Debug", "DebugUnitTest"),
                ":parchment-compose-native" to listOf("Debug", "DebugUnitTest"),
                ":parchment-coroutines" to listOf("Debug", "DebugUnitTest"),
                ":paging-check" to listOf("DebugUnitTest"),
                ":mosaic-trial" to listOf("Debug", "DebugUnitTest"),
                ":showcase" to listOf("Debug", "DebugUnitTest", "DebugAndroidTest"),
            ).let { required ->
                if (findProject(":benchmark-compose") == null) {
                    required
                } else {
                    required + (":benchmark-compose" to listOf("Debug", "DebugUnitTest"))
                }
            }
        val modules = rootProject.allprojects.associateBy { it.path }
        check(modules.keys == variants.keys) { "Expected CodeQL variants for ${modules.keys}" }
        for ((path, module) in modules) {
            val sources = module.fileTree("src") { include("**/*.kt") }
            val compilers = variants.getValue(path).map { module.tasks.named("compile${it}Kotlin") }
            dependsOn(compilers)
            doLast {
                val expected = sources.files
                val covered =
                    compilers.flatMap { provider ->
                        val compiler = provider.get()
                        check(compiler.state.didWork && !compiler.state.skipped) {
                            "CodeQL needs a fresh ${compiler.path}"
                        }
                        val inputs =
                            compiler.inputs.files.files
                                .intersect(expected)
                        check(inputs.isNotEmpty()) { "No Kotlin sources for ${compiler.path}" }
                        inputs
                    }
                val missing = expected - covered.toSet()
                check(missing.isEmpty()) { "Kotlin sources missing from CodeQL in $path: $missing" }
                logger.lifecycle("Verified ${expected.size} Kotlin sources for CodeQL in $path")
            }
        }
    }
}

val checkMosaicInputs =
    tasks.register("checkMosaicInputs") {
        group = "verification"
        description = "Checks the native mosaic example's compile and runtime dependencies."
        val scopes =
            listOf(
                "debugCompileClasspath",
                "debugRuntimeClasspath",
                "releaseCompileClasspath",
                "releaseRuntimeClasspath",
            )
        for (scope in scopes) {
            val modules =
                configurations.named(scope).map { configuration ->
                    val graph = configuration.incoming.resolutionResult
                    graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
                    graph.allComponents.mapNotNull { it.moduleVersion?.module?.toString() }.sorted()
                }
            inputs.property(scope, modules)
            doLast {
                val selected = modules.get()
                check("androidx.compose.foundation:foundation-android" in selected) { "Missing Foundation in $scope" }
                val unexpected =
                    selected.filter {
                        it.startsWith("androidx.recyclerview:") ||
                            it == "parchment:recyclerview" ||
                            it == "mobi.parchment:parchment-recyclerview"
                    }
                check(unexpected.isEmpty()) { "Unexpected RecyclerView in $scope: $unexpected" }
                val paging = selected.filter { it.startsWith("androidx.paging:") }
                check(paging.isEmpty()) { "Unexpected Paging dependency in $scope: $paging" }
            }
        }
    }

tasks.named("check") {
    dependsOn(detekt, checkMosaicInputs)
}
