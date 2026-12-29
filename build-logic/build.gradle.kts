// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

plugins {
    `java-gradle-plugin`
    alias(libs.plugins.kotlin.jvm)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get().toInt()))
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(libs.android.gradle.plugin)
    implementation(libs.compose.compiler.gradle.plugin)
    implementation(libs.dokka.gradle.plugin)
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.ktlint.gradle.plugin)
    implementation(libs.maven.publish.gradle.plugin)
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
    }
}
