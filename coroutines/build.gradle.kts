plugins {
    id("parchment.android-library")
    id("parchment.kotlin-android")
    id("parchment.maven-publish")
}

parchmentKotlin {
    explicitApi.set(true)
}

android {
    namespace = "mobi.parchment.coroutines"
    kotlin {
        compilerOptions {
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
            apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
        }
    }
}

val verificationDirectory = providers.gradleProperty("composeVerificationDirectory")
val verificationVersion = "0.0.0-compose-test"

dependencies {
    api(libs.parchment.core) {
        if (verificationDirectory.isPresent) {
            version { require(verificationVersion) }
        }
    }
    api(libs.coroutines.stdlib)
    api(libs.coroutines.core)
    implementation(libs.coroutines.android)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
