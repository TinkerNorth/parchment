// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.testing.Test
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

private const val COVERAGE_PROPERTY = "parchmentCoverage"
private const val ANDROID_TEST_COVERAGE_PROPERTY = "parchmentAndroidTestCoverage"
private const val UNIT_TEST_TASK_NAME = "testDebugUnitTest"
private const val ALLOCATION_LAWS_TASK_NAME = "testDebugAllocationLaws"

/** Optional configuration surface for [ParchmentCoveragePlugin]. */
abstract class ParchmentCoverageExtension {
    /**
     * Fully-qualified JUnit test class names whose strict heap-allocation assertions must execute
     * in the uninstrumented `testDebugAllocationLaws` task rather than under JaCoCo probes.
     */
    abstract val allocationLawClasses: ListProperty<String>
}

/**
 * Unified JaCoCo coverage convention plugin for Parchment's Android and JVM modules.
 *
 * Activated strictly via `-PparchmentCoverage=true` so default local test runs stay fast and
 * uninstrumented. Android instrumented-test coverage remains strictly opt-in behind
 * `-PparchmentAndroidTestCoverage=true` so `jacoco.agent:runtime` is never injected into
 * `debugRuntimeClasspath` (preserving `LockMode.STRICT` and APK hygiene).
 *
 * When a module registers [ParchmentCoverageExtension.allocationLawClasses], this plugin creates an
 * uninstrumented `testDebugAllocationLaws` task (with `JacocoTaskExtension.isEnabled = false` and
 * `-XX:-DoEscapeAnalysis` preserved) and excludes those classes from `testDebugUnitTest` whenever
 * `-PparchmentCoverage=true` is active.
 */
class ParchmentCoveragePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val libs = target.libsCatalog()
        val jacocoVersion = libs.findVersion("jacoco").get().requiredVersion
        val coverageEnabled =
            target.providers.gradleProperty(COVERAGE_PROPERTY).orNull == "true"
        val androidTestCoverageEnabled =
            target.providers.gradleProperty(ANDROID_TEST_COVERAGE_PROPERTY).orNull == "true"

        val extension =
            target.extensions.create("parchmentCoverage", ParchmentCoverageExtension::class.java)
        extension.allocationLawClasses.convention(emptyList())

        target.pluginManager.withPlugin("com.android.library") {
            configureAndroidLibraryCoverage(
                target = target,
                jacocoVersion = jacocoVersion,
                coverageEnabled = coverageEnabled,
                androidTestCoverageEnabled = androidTestCoverageEnabled,
            )
            configureRobolectricJacocoSupport(target, coverageEnabled)
            configureAllocationLawIsolation(target, extension, coverageEnabled)
        }

        target.pluginManager.withPlugin("com.android.application") {
            configureAndroidApplicationCoverage(
                target = target,
                jacocoVersion = jacocoVersion,
                coverageEnabled = coverageEnabled,
                androidTestCoverageEnabled = androidTestCoverageEnabled,
            )
            configureRobolectricJacocoSupport(target, coverageEnabled)
            configureAllocationLawIsolation(target, extension, coverageEnabled)
        }

        target.pluginManager.withPlugin("java") {
            if (!target.pluginManager.hasPlugin("com.android.base") && coverageEnabled) {
                configureJvmCoverage(target, jacocoVersion)
            }
        }
    }
}

private fun configureAndroidLibraryCoverage(
    target: Project,
    jacocoVersion: String,
    coverageEnabled: Boolean,
    androidTestCoverageEnabled: Boolean,
) {
    target.extensions.configure(LibraryExtension::class.java) { android ->
        android.testCoverage.jacocoVersion = jacocoVersion
        if (coverageEnabled) {
            android.buildTypes.named("debug") { debug ->
                debug.enableUnitTestCoverage = true
                if (androidTestCoverageEnabled) {
                    debug.enableAndroidTestCoverage = true
                }
            }
            android.testOptions.unitTests.all { test ->
                configureRobolectricJacocoExtension(test)
            }
        }
    }
}

private fun configureAndroidApplicationCoverage(
    target: Project,
    jacocoVersion: String,
    coverageEnabled: Boolean,
    androidTestCoverageEnabled: Boolean,
) {
    target.extensions.configure(ApplicationExtension::class.java) { android ->
        android.testCoverage.jacocoVersion = jacocoVersion
        if (coverageEnabled) {
            android.buildTypes.named("debug") { debug ->
                debug.enableUnitTestCoverage = true
                if (androidTestCoverageEnabled) {
                    debug.enableAndroidTestCoverage = true
                }
            }
            android.testOptions.unitTests.all { test ->
                configureRobolectricJacocoExtension(test)
            }
        }
    }
}

private fun configureJvmCoverage(
    target: Project,
    jacocoVersion: String,
) {
    target.pluginManager.apply("jacoco")
    target.extensions.configure(JacocoPluginExtension::class.java) { jacoco ->
        jacoco.toolVersion = jacocoVersion
    }
    target.tasks.named("jacocoTestReport", JacocoReport::class.java) { report ->
        report.dependsOn(target.tasks.named("test"))
        report.reports { reports ->
            reports.xml.required.set(true)
            reports.xml.outputLocation.set(
                target.layout.buildDirectory.file("reports/jacoco/test/report.xml"),
            )
            reports.html.required.set(true)
        }
    }
}

private fun configureRobolectricJacocoExtension(task: Test) {
    if (task.name == ALLOCATION_LAWS_TASK_NAME) return
    // Robolectric loads bytecode in SandboxClassLoader without a CodeSource location;
    // includeNoLocationClasses is required for JaCoCo to record Robolectric test execution,
    // while excluding jdk.internal.* prevents JDK 17+ reflection/lambda instrumentation faults
    // and excluding mobi.parchment.generated.* avoids probing generated layout factories.
    task.extensions.findByType(JacocoTaskExtension::class.java)?.apply {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*", "mobi.parchment.generated.*")
    }
}

private fun configureRobolectricJacocoSupport(
    target: Project,
    coverageEnabled: Boolean,
) {
    if (!coverageEnabled) return
    target.afterEvaluate {
        target.tasks.withType(Test::class.java).configureEach { task ->
            configureRobolectricJacocoExtension(task)
        }
    }
}

private fun configureAllocationLawIsolation(
    target: Project,
    extension: ParchmentCoverageExtension,
    coverageEnabled: Boolean,
) {
    target.pluginManager.withPlugin("jacoco") {
        target.tasks.withType(Test::class.java).configureEach { task ->
            if (task.name == ALLOCATION_LAWS_TASK_NAME) {
                task.extensions.findByType(JacocoTaskExtension::class.java)?.isEnabled = false
            }
        }
    }

    target.afterEvaluate {
        val allocationClasses = extension.allocationLawClasses.get()
        if (allocationClasses.isEmpty()) {
            return@afterEvaluate
        }

        val unitTestProvider = target.tasks.named(UNIT_TEST_TASK_NAME, Test::class.java)
        if (coverageEnabled) {
            unitTestProvider.configure { unitTest ->
                for (className in allocationClasses) {
                    unitTest.exclude("${className.replace('.', '/')}.class")
                    unitTest.filter.excludeTestsMatching(className)
                }
            }
        }

        target.tasks.register(ALLOCATION_LAWS_TASK_NAME, Test::class.java) { allocTask ->
            allocTask.group = "verification"
            allocTask.description =
                "Runs allocation-law unit tests without JaCoCo instrumentation."
            allocTask.extensions.findByType(JacocoTaskExtension::class.java)?.isEnabled = false

            val unitTest = unitTestProvider.get()
            allocTask.testClassesDirs = unitTest.testClassesDirs
            allocTask.classpath = unitTest.classpath
            allocTask.workingDir = unitTest.workingDir
            allocTask.systemProperties(unitTest.systemProperties)
            for (provider in unitTest.jvmArgumentProviders) {
                if (!provider.javaClass.name.contains("jacoco", ignoreCase = true)) {
                    allocTask.jvmArgumentProviders.add(provider)
                }
            }
            for (className in allocationClasses) {
                allocTask.include("${className.replace('.', '/')}.class")
                allocTask.filter.includeTestsMatching(className)
            }
            allocTask.filter.isFailOnNoMatchingTests = true
        }
    }
}
