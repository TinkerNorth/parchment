// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import org.gradle.api.attributes.Category
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitivity
import org.jlleitschuh.gradle.ktlint.tasks.KtLintCheckTask

plugins {
    `java-gradle-plugin`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ktlint)
}

java {
    toolchain {
        languageVersion.set(
            JavaLanguageVersion.of(
                libs.versions.java
                    .get()
                    .toInt(),
            ),
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
        extraWarnings.set(true)
    }
}

ktlint {
    version.set(libs.versions.ktlint.get())
    android.set(true)
    verbose.set(true)
}

// Force a fresh run on path changes. ktlint-gradle 14.2.0 skips deletion-only updates.
tasks.withType(KtLintCheckTask::class.java).configureEach {
    val baseDir = project.projectDir
    val paths =
        source.elements.map { files ->
            files.map { it.asFile.relativeTo(baseDir).path }.sorted()
        }
    inputs.property("ktlintSourcePaths", paths)
}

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

dependencies {
    implementation(libs.android.gradle.plugin)
    implementation(libs.compose.compiler.gradle.plugin)
    implementation(libs.dokka.gradle.plugin)
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.ktlint.gradle.plugin)
    implementation(libs.maven.publish.gradle.plugin)
    add(detektCli.name, libs.detekt.cli)
}

val detekt =
    tasks.register<JavaExec>("detekt") {
        group = "verification"
        description = "Runs Detekt static analysis over build-logic Kotlin sources."
        classpath(detektClasspath)
        mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
        val sources = fileTree("src") { include("**/*.kt") }
        val configFile = layout.projectDirectory.file("../examples/compose/detekt.yml")
        val report = layout.buildDirectory.file("reports/detekt/detekt.html")
        inputs.files(sources).withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.file(configFile).withPathSensitivity(PathSensitivity.NONE)
        outputs.file(report)
        val inputPaths =
            sources.files
                .map { it.relativeTo(projectDir).path }
                .sorted()
                .joinToString(",")
        args(
            "--input",
            inputPaths,
            "--config",
            configFile.asFile.absolutePath,
            "--build-upon-default-config",
            "--report",
            "html:${report.get().asFile.absolutePath}",
        )
    }

tasks.named("check") {
    dependsOn(detekt)
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "parchment.android-library"
            implementationClass = "mobi.parchment.buildlogic.ParchmentAndroidLibraryPlugin"
        }
        register("kotlinAndroid") {
            id = "parchment.kotlin-android"
            implementationClass = "mobi.parchment.buildlogic.ParchmentKotlinAndroidPlugin"
        }
        register("composeLibrary") {
            id = "parchment.compose-library"
            implementationClass = "mobi.parchment.buildlogic.ParchmentComposeLibraryPlugin"
        }
        register("mavenPublish") {
            id = "parchment.maven-publish"
            implementationClass = "mobi.parchment.buildlogic.ParchmentMavenPublishPlugin"
        }
        register("coverage") {
            id = "parchment.coverage"
            implementationClass = "mobi.parchment.buildlogic.ParchmentCoveragePlugin"
        }
    }
}
