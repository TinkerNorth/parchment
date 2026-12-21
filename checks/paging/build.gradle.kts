plugins {
    alias(shared.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ktlint)
}

dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name == "debugUnitTestRuntimeClasspath") resolutionStrategy.activateDependencyLocking()
}

android {
    namespace = "test.parchment.paging"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 24 }
    buildFeatures { compose = true }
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
    testImplementation(project(":parchment-compose"))
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.foundation)
    testImplementation(libs.activity)
    testImplementation(libs.coroutines.android)
    testImplementation(shared.paging.common)
    testImplementation(shared.junit)
    testImplementation(shared.robolectric)
}
