// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.buildlogic

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.dsl.LockMode

private val RESOURCE_PREFIX_MODULES =
    setOf(
        "library",
        "recyclerview",
        "adpf",
        "parchment-compose-native",
        "parchment-coroutines",
    )

private val PURE_JAVA_LIBRARY_MODULES =
    setOf(
        "library",
        "recyclerview",
        "adpf",
    )

private val RUNTIME_LOCKED_SCOPES =
    setOf(
        "debugRuntimeClasspath",
        "releaseRuntimeClasspath",
    )

/**
 * Shared Android library convention plugin for Parchment's Java and Kotlin Android library modules.
 *
 * Configures compileSdk/minSdk/targetSdk, Java 17 bytecode compatibility, strict Lint, shared
 * consumer ProGuard rules, strict runtime dependency locking, JVM/Robolectric unit-test defaults
 * (including `-XX:-DoEscapeAnalysis` and `.robolectric/` space-in-home handling), and
 * `resourcePrefix = "parchment_"` on clean library modules (explicitly excluding
 * `:parchment-compose` until PR D1 removes `compose_shelf.xml`).
 */
public class ParchmentAndroidLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.pluginManager.apply("com.android.library")

        val libs = target.libsCatalog()
        val compileSdkVersion = libs.findVersion("compileSdk").get().requiredVersion.toInt()
        val minSdkVersion = libs.findVersion("minSdk").get().requiredVersion.toInt()
        val targetSdkVersion = libs.findVersion("targetSdk").get().requiredVersion.toInt()
        val javaVersion = JavaVersion.toVersion(libs.findVersion("java").get().requiredVersion)

        target.extensions.configure(LibraryExtension::class.java) { android ->
            android.compileSdk = compileSdkVersion

            android.defaultConfig {
                minSdk = minSdkVersion
                if (target.file("consumer-rules.pro").isFile) {
                    consumerProguardFiles("consumer-rules.pro")
                }
            }

            android.compileOptions {
                sourceCompatibility = javaVersion
                targetCompatibility = javaVersion
            }

            android.testOptions {
                targetSdk = targetSdkVersion
                unitTests.isIncludeAndroidResources = true
            }

            android.lint {
                targetSdk = targetSdkVersion
                abortOnError = true
                warningsAsErrors = true
                checkReleaseBuilds = true
            }

            if (target.name in RESOURCE_PREFIX_MODULES) {
                android.resourcePrefix = "parchment_"
            }
        }

        target.dependencyLocking { locking ->
            locking.lockMode.set(LockMode.STRICT)
        }
        if (target.name != "paging-check") {
            target.configurations.configureEach { configuration ->
                if (configuration.name in RUNTIME_LOCKED_SCOPES) {
                    configuration.resolutionStrategy.activateDependencyLocking()
                }
            }
        }

        if (target.name in PURE_JAVA_LIBRARY_MODULES) {
            target.configureJavaCompilerWarnings()
        }
        target.configureAndroidJvmUnitTests()
    }
}
