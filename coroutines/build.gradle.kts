plugins {
    `maven-publish`
    alias(shared.plugins.android.library)
    alias(libs.plugins.ktlint)
}

dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in setOf("debugRuntimeClasspath", "releaseRuntimeClasspath")) {
        resolutionStrategy.activateDependencyLocking()
    }
}

android {
    namespace = "mobi.parchment.coroutines"
    compileSdk =
        shared.versions.compileSdk
            .get()
            .toInt()
    defaultConfig {
        minSdk =
            shared.versions.minSdk
                .get()
                .toInt()
        consumerProguardFiles("consumer-rules.pro")
    }
    publishing {
        singleVariant("release") { withSourcesJar() }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        checkTestSources = true
        warningsAsErrors = true
    }
    kotlin {
        compilerOptions {
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
            apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
            extraWarnings.set(true)
            freeCompilerArgs.addAll("-Xreturn-value-checker=check", "-Xexplicit-api=strict")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

ktlint {
    version.set(libs.versions.ktlint.get())
    android.set(true)
    verbose.set(true)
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
    lintPublish(shared.parchment.lint)
    testImplementation(shared.junit)
    testImplementation(shared.robolectric)
}

if (verificationDirectory.isPresent) {
    publishing.repositories.maven {
        name = "scratch"
        url = file(verificationDirectory.get()).toURI()
    }
    tasks.withType<PublishToMavenLocal>().configureEach { enabled = false }
    afterEvaluate {
        publishing.publications.create<MavenPublication>("verification") {
            groupId = "mobi.parchment"
            artifactId = "parchment-coroutines"
            version = verificationVersion
            from(components["release"])
        }
    }
}
