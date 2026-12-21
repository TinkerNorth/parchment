plugins {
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
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk =
            shared.versions.minSdk
                .get()
                .toInt()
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

dependencies {
    api(libs.parchment.core)
    api(libs.coroutines.core)
    implementation(libs.coroutines.android)
    testImplementation(shared.junit)
    testImplementation(shared.robolectric)
}
