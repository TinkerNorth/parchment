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
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
            apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
        }
    }
}

mavenPublishing {
    pom {
        name.set("Parchment Coroutines")
        description.set("Kotlin coroutine and Flow adapters for Parchment Android views")
    }
}

val versionName = property("VERSION_NAME").toString()

dependencies {
    api(libs.parchment.core) {
        version { require(versionName) }
    }
    api(libs.coroutines.stdlib)
    api(libs.coroutines.core)
    implementation(libs.coroutines.android)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
