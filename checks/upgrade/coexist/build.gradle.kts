// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "test.parchment.runner"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "test.parchment.runner.coexist"
        minSdk = 24
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures { compose = true }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
            extraWarnings.set(true)
            freeCompilerArgs.add("-Xreturn-value-checker=check")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "1g"
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

val candidate = providers.gradleProperty("parchmentVersion").get()
val companions = listOf("parchment-compose", "parchment-compose-native", "parchment-coroutines")

dependencies {
    implementation(files("frozen/core.aar"))
    implementation(platform("mobi.parchment:parchment-bom:$candidate"))
    for (module in companions) {
        implementation("mobi.parchment:$module")
    }
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

fun recordInputs(configuration: Configuration): List<String> {
    val name = configuration.name
    val graph = configuration.incoming.resolutionResult
    val requested =
        graph.rootComponent
            .get()
            .dependencies
            .map { it.requested }
            .filterIsInstance<ModuleComponentSelector>()
            .filter { it.group == "mobi.parchment" }
            .map { it.module to it.version }
    val expected = companions.map { it to "" } + ("parchment-bom" to candidate)
    check(requested.sortedBy { it.first } == expected.sortedBy { it.first }) { "Unexpected $name requests: $requested" }

    val records = mutableListOf<String>()
    val selected =
        graph.allComponents
            .map { it.id }
            .filterIsInstance<ModuleComponentIdentifier>()
            .filter { it.group == "mobi.parchment" }
    for (id in selected) {
        if (id.module == "parchment-bom") {
            records.add(listOf(name, id.module, id.version, "-").joinToString("\t"))
        }
    }
    val files = mutableSetOf<ModuleComponentIdentifier>()
    for (artifact in configuration.incoming.artifacts.artifacts) {
        val module = artifact.id.componentIdentifier as? ModuleComponentIdentifier
        if (module?.group == "mobi.parchment") {
            files.add(module)
            records.add(listOf(name, module.module, module.version, artifact.file).joinToString("\t"))
        } else if (module == null) {
            check(artifact.file == file("frozen/core.aar")) { "Unexpected local file in $name: ${artifact.file}" }
            records.add(listOf(name, "frozen", "3.1.0", artifact.file).joinToString("\t"))
        }
    }
    check(files == selected.filter { it.module != "parchment-bom" }.toSet()) { "Missing artifact in $name" }
    return records
}

tasks.register("recordInputs") {
    val destination = layout.buildDirectory.file("inputs.tsv")
    doLast {
        val records = mutableListOf<String>()
        for (variant in listOf("debug", "release")) {
            for (scope in listOf("Compile", "Runtime")) {
                records.addAll(recordInputs(configurations.getByName("$variant${scope}Classpath")))
            }
        }
        val output = destination.get().asFile
        output.parentFile.mkdirs()
        output.writeText(records.sorted().joinToString("\n", postfix = "\n"))
    }
}
