// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import java.time.Duration

internal const val DEFAULT_JAVA_TEST_TAG = "parchment.androidJvmTestsConfigured"
internal const val DEFAULT_JAVA_LINT_TAG = "parchment.androidJavaLintConfigured"
private const val UNIT_TEST_TIMEOUT_MINUTES = 10L

internal fun Project.libsCatalog(): VersionCatalog {
    val catalogs = extensions.getByType(VersionCatalogsExtension::class.java)
    return catalogs.named("libs")
}

internal fun Project.configureJavaCompilerWarnings() {
    if (extensions.extraProperties.has(DEFAULT_JAVA_LINT_TAG)) return
    extensions.extraProperties.set(DEFAULT_JAVA_LINT_TAG, true)

    tasks.withType(JavaCompile::class.java).configureEach { task ->
        // -options: AGP's bootclasspath is not a system-modules path. -this-escape: View
        // constructors must call the overridable AttributeSet hook. -classfile: Robolectric's jar
        // references an android.annotation type that is not on the unit-test classpath.
        val lint = mutableListOf("all", "-options", "-this-escape")
        if (task.name.contains("UnitTest")) lint += "-classfile"
        task.options.compilerArgs.addAll(listOf("-Xlint:" + lint.joinToString(","), "-Werror"))
    }
}

internal fun Project.configureAndroidJvmUnitTests() {
    if (extensions.extraProperties.has(DEFAULT_JAVA_TEST_TAG)) return
    extensions.extraProperties.set(DEFAULT_JAVA_TEST_TAG, true)

    val home = System.getProperty("user.home")
    val robolectricHome =
        if (home != null && home.contains(' ')) {
            rootProject.layout.projectDirectory
                .dir(".robolectric")
                .asFile
        } else {
            null
        }

    tasks.withType(Test::class.java).configureEach { task ->
        task.timeout.set(Duration.ofMinutes(UNIT_TEST_TIMEOUT_MINUTES))
        task.testLogging { logging ->
            logging.events("skipped", "failed")
        }
        // A run stopped by the timeout writes no XML, so the previous run's would look current.
        val junitXml = task.reports.junitXml.outputLocation
        task.doFirst {
            junitXml.get().asFile.deleteRecursively()
        }
        task.maxHeapSize = "1g"
        // Disable C2 scalar replacement so ThreadMXBean allocation laws measure true ART-equivalent
        // heap allocations rather than falsely reporting 0 B after HotSpot escape analysis.
        task.jvmArgs("-XX:+ExitOnOutOfMemoryError", "-XX:-DoEscapeAnalysis")
        // Robolectric reaches into these JDK internals and the module system refuses it otherwise.
        task.jvmArgs(
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.base/java.util=ALL-UNNAMED",
            "--add-opens=java.base/java.io=ALL-UNNAMED",
            "--add-opens=java.base/java.net=ALL-UNNAMED",
            "--add-opens=java.base/java.security=ALL-UNNAMED",
            "--add-opens=java.base/java.text=ALL-UNNAMED",
            "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
            "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
        )
        // Robolectric URL-encodes the android-all jar path, so a home directory with a space breaks
        // its native runtime; the gitignored .robolectric/ stands in for ~ on those machines.
        if (robolectricHome != null) {
            task.systemProperty("user.home", robolectricHome.absolutePath)
            task.doFirst {
                robolectricHome.mkdirs()
            }
        }
    }
}
