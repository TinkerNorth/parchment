// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.provider.Property
import org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jlleitschuh.gradle.ktlint.KtlintExtension
import org.jlleitschuh.gradle.ktlint.tasks.KtLintCheckTask

/** Optional configuration surface for [ParchmentKotlinAndroidPlugin]. */
abstract class ParchmentKotlinExtension {
    /** Enables Kotlin `-Xexplicit-api=strict` on this module when set to `true`. */
    abstract val explicitApi: Property<Boolean>
}

/**
 * Shared Kotlin + Android convention plugin for Parchment's Kotlin library and app modules.
 *
 * Configures JVM 17 target, `allWarningsAsErrors`, `extraWarnings`, `-Xreturn-value-checker=check`,
 * optional `-Xexplicit-api=strict`, ktlint formatting checks, strict Lint defaults, and unified
 * JVM/Robolectric test settings (including `-XX:-DoEscapeAnalysis` and `.robolectric/` space-in-home
 * handling).
 */
class ParchmentKotlinAndroidPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val libs = target.libsCatalog()
        val javaVersion = JavaVersion.toVersion(libs.findVersion("java").get().requiredVersion)
        val ktlintVersion = libs.findVersion("ktlint").get().requiredVersion

        target.pluginManager.apply("org.jlleitschuh.gradle.ktlint")

        val extension =
            target.extensions.create("parchmentKotlin", ParchmentKotlinExtension::class.java)
        extension.explicitApi.convention(false)

        target.extensions.configure(KtlintExtension::class.java) { ktlint ->
            ktlint.version.set(ktlintVersion)
            ktlint.android.set(true)
            ktlint.verbose.set(true)
        }

        // Force a fresh run on path changes. ktlint-gradle 14.2.0 skips deletion-only updates.
        val directory = target.projectDir
        target.tasks.withType(KtLintCheckTask::class.java).configureEach { task ->
            val paths =
                task.source.elements.map { files ->
                    files.map { it.asFile.relativeTo(directory).path }.sorted()
                }
            task.inputs.property("ktlintSourcePaths", paths)
        }

        target.pluginManager.withPlugin("com.android.base") {
            val android = target.extensions.getByName("android") as CommonExtension
            android.compileOptions.sourceCompatibility = javaVersion
            android.compileOptions.targetCompatibility = javaVersion
            android.lint.abortOnError = true
            android.lint.checkReleaseBuilds = true
            android.lint.checkTestSources = true
            android.lint.warningsAsErrors = true

            val kotlinExt =
                target.extensions.findByType(KotlinAndroidExtension::class.java)
                    ?: (android as ExtensionAware).extensions.findByType(KotlinAndroidExtension::class.java)
            if (kotlinExt != null) {
                kotlinExt.compilerOptions { options ->
                    options.jvmTarget.set(JvmTarget.JVM_17)
                    options.allWarningsAsErrors.set(true)
                    options.extraWarnings.set(true)
                    options.freeCompilerArgs.add("-Xreturn-value-checker=check")
                }
            }
        }

        target.tasks.withType(KotlinCompile::class.java).configureEach { task ->
            task.compilerOptions.freeCompilerArgs.addAll(
                extension.explicitApi.map { enabled ->
                    if (enabled) listOf("-Xexplicit-api=strict") else emptyList()
                },
            )
        }

        target.configureJavaCompilerWarnings()
        target.configureAndroidJvmUnitTests()
        target.pluginManager.apply(ParchmentCoveragePlugin::class.java)
    }
}

/**
 * Shared Compose convention plugin layering the Kotlin Compose compiler plugin, stability config,
 * and `-PparchmentComposeMetrics=true` reporting (with build-cache bypass when metrics are
 * requested) onto [ParchmentKotlinAndroidPlugin].
 */
class ParchmentComposeLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        if (!target.pluginManager.hasPlugin("com.android.application")) {
            target.pluginManager.apply("parchment.android-library")
        }
        target.pluginManager.apply("parchment.kotlin-android")
        target.pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

        target.pluginManager.withPlugin("com.android.library") {
            target.extensions.configure(LibraryExtension::class.java) { android ->
                android.compileSdk {
                    version = release(37) { minorApiLevel = 1 }
                }
                android.defaultConfig {
                    minSdk = 24
                }
                android.buildFeatures {
                    compose = true
                }
            }
        }

        target.pluginManager.withPlugin("com.android.application") {
            target.extensions.configure(ApplicationExtension::class.java) { android ->
                android.compileSdk {
                    version = release(37) { minorApiLevel = 1 }
                }
                android.buildFeatures {
                    compose = true
                }
            }
        }

        val composeMetricsEnabled =
            target.providers.gradleProperty("parchmentComposeMetrics").orNull == "true"

        target.extensions.configure(ComposeCompilerGradlePluginExtension::class.java) { compiler ->
            val stabilityConf = target.layout.projectDirectory.file("compose-stability.conf")
            if (stabilityConf.asFile.isFile) {
                compiler.stabilityConfigurationFiles.add(stabilityConf)
            }
            if (composeMetricsEnabled) {
                val output = target.layout.buildDirectory.dir("compose-metrics")
                compiler.metricsDestination.set(output)
                compiler.reportsDestination.set(output)
            }
        }

        // Compose compiler metrics are written as side outputs of KotlinCompile; disable Gradle
        // build-cache reuse whenever metrics collection is explicitly enabled.
        target.tasks.withType(KotlinCompile::class.java).configureEach { task ->
            task.outputs.cacheIf("Compose compiler metrics require uncached Kotlin compilation") {
                !composeMetricsEnabled
            }
        }
    }
}
