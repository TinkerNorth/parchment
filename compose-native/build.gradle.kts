plugins {
    `maven-publish`
    alias(shared.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ktlint)
}

dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in setOf("debugRuntimeClasspath", "releaseRuntimeClasspath")) {
        resolutionStrategy.activateDependencyLocking()
    }
}

android {
    namespace = "mobi.parchment.compose.lazy"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }
    publishing {
        singleVariant("release") { withSourcesJar() }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    buildFeatures { compose = true }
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

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    if (providers.gradleProperty("parchmentComposeMetrics").orNull == "true") {
        val output = layout.buildDirectory.dir("compose-metrics")
        metricsDestination.set(output)
        reportsDestination.set(output)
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
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.compose.ui)
    api(libs.compose.foundation)
    implementation(libs.compose.saveable)
    implementation(libs.compose.animation)
    lintPublish(shared.parchment.lint)
    testImplementation(shared.junit)
    testImplementation(shared.robolectric)
    testImplementation(libs.coroutines.core)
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
            artifactId = "parchment-compose-native"
            version = verificationVersion
            from(components["release"])
        }
    }
}
