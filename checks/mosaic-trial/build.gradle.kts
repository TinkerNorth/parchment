import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.jlleitschuh.gradle.ktlint.tasks.KtLintCheckTask

plugins {
    // The standalone root already loads AGP through shared.plugins.android.library.
    id("com.android.application")
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ktlint)
}

val runtimeScopes = listOf("debugRuntimeClasspath", "releaseRuntimeClasspath")
dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in runtimeScopes) resolutionStrategy.activateDependencyLocking()
}

// These layouts are internal to the example. Compile the same sources without
// linking its AAR, Android test activities or gallery resources.
val mosaic = "src/main/java/mobi/parchment/widget/adapterview/gridpatternview"
val sharedRoots =
    listOf(
        "src/main/java/mobi/parchment/compose",
        mosaic,
        "src/mosaicTrial/kotlin",
    ).map { rootProject.file(it) }

android {
    namespace = "mobi.parchment.measurement.mosaic"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "mobi.parchment.measurement.mosaic"
        minSdk = 31
        targetSdk =
            shared.versions.targetSdk
                .get()
                .toInt()
    }
    sourceSets {
        getByName("main").kotlin.directories.addAll(sharedRoots.map { it.relativeTo(projectDir).path })
    }
    buildFeatures { compose = true }
    buildTypes.getByName("release") {
        isDebuggable = false
        signingConfig = signingConfigs.getByName("debug")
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
    implementation(project(":parchment-compose"))
    implementation(libs.parchment.core)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.activity)
    implementation(libs.coroutines.android)
    testImplementation(shared.junit)
    testImplementation(shared.robolectric)
}

val checkMosaicTrialInputs =
    tasks.register("checkMosaicTrialInputs") {
        group = "verification"
        description = "Checks the private trial's source selection and runtime dependencies."
        val main = tasks.named<KtLintCheckTask>("runKtlintCheckOverMainSourceSet")
        val fixtures = "src/mosaicTrial/kotlin/mobi/parchment/widget/adapterview/gridpatternview"
        val expected =
            listOf(
                "src/main/java/mobi/parchment/compose/LazyMosaic.kt",
                "src/main/java/mobi/parchment/compose/MosaicAnchor.kt",
                "$mosaic/KeyedMosaicItems.kt",
                "$mosaic/MosaicFocus.kt",
                "$mosaic/MosaicPattern.kt",
                "$mosaic/MosaicViewport.kt",
                "$mosaic/VerticalMosaic.kt",
                "$fixtures/SparseTiles.kt",
                "$fixtures/SparseWorkload.kt",
            ).map { rootProject.file(it) }
        val activity = file("src/main/java/mobi/parchment/measurement/mosaic/MosaicTrialActivity.kt")
        val pixels = activity.resolveSibling("TilePixels.kt")
        val telemetry = activity.resolveSibling("MosaicTelemetry.kt")
        val navigation = activity.resolveSibling("SettledNavigation.kt")
        val selected = expected + listOf(activity, pixels, telemetry, navigation)
        inputs.files(selected)
        doLast {
            val checked = main.get().source.files
            check(checked == selected.toSet()) {
                "Unexpected source selection. Extra: ${checked - selected.toSet()}. Missing: ${selected - checked}"
            }
        }
        for (scope in runtimeScopes) {
            val modules =
                configurations.named(scope).map { configuration ->
                    val graph = configuration.incoming.resolutionResult
                    graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
                    graph.allComponents.mapNotNull { it.moduleVersion?.module?.toString() }.sorted()
                }
            inputs.property(scope, modules)
            doLast {
                val selectedModules = modules.get()
                check("androidx.compose.foundation:foundation-android" in selectedModules) { "Missing Foundation in $scope" }
                val unexpected =
                    selectedModules.filter {
                        it.startsWith("androidx.test") ||
                            it.startsWith("androidx.compose.ui:ui-test") ||
                            it.startsWith("junit:") ||
                            it.startsWith("org.robolectric:") ||
                            it.contains("recyclerview")
                    }
                check(unexpected.isEmpty()) { "Unexpected trial dependencies in $scope: $unexpected" }
            }
        }
    }

tasks.named("check") { dependsOn(checkMosaicTrialInputs) }
