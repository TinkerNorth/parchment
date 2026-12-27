plugins {
    id("com.android.application")
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ktlint)
}

val lockedScopes = listOf("debugRuntimeClasspath", "releaseRuntimeClasspath", "debugAndroidTestRuntimeClasspath")
dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in lockedScopes) resolutionStrategy.activateDependencyLocking()
}

android {
    namespace = "mobi.parchment.showcase"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "mobi.parchment.showcase"
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk =
            shared.versions.targetSdk
                .get()
                .toInt()
    }
    buildFeatures { compose = true }
    lint {
        lintConfig = rootProject.file("../../library/lint.xml")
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
            freeCompilerArgs.add("-Xreturn-value-checker=check")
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
    implementation(project(":parchment-compose-native"))
    implementation(project(":parchment-compose"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.saveable)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity)
    androidTestImplementation(shared.androidx.test.ext.junit)
    androidTestImplementation(shared.androidx.test.runner)
}
