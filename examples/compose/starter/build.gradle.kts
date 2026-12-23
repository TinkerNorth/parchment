import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

plugins {
    // The standalone root already loads AGP through shared.plugins.android.library.
    id("com.android.application")
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ktlint)
}

val appRuntimeScopes = listOf("debugRuntimeClasspath", "releaseRuntimeClasspath")
val lockedScopes = appRuntimeScopes + "debugAndroidTestRuntimeClasspath"
dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in lockedScopes) resolutionStrategy.activateDependencyLocking()
}

android {
    namespace = "mobi.parchment.starter"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "mobi.parchment.starter"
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
    implementation(project(":parchment-compose"))
    implementation(libs.activity)
    androidTestImplementation(shared.androidx.test.ext.junit)
    androidTestImplementation(shared.androidx.test.runner)
}

// Runtime locks omit project dependencies and cannot catch a new direct
// dependency on something the wrapper already exports.
val checkStarterInputs =
    tasks.register("checkStarterInputs") {
        group = "verification"
        description = "Checks the starter's Kotlin compiler, Compose plugin and app classpaths."
        notCompatibleWithConfigurationCache("Inspects declared dependencies and resolved Android variants.")
        val kotlinVersion = libs.versions.kotlin.get()
        val compiler = "org.jetbrains.kotlin:kotlin-compiler-embeddable:$kotlinVersion"
        val plugin = "org.jetbrains.kotlin:kotlin-compose-compiler-plugin-embeddable:$kotlinVersion"
        val compilers =
            mapOf(
                "kotlinBuildToolsApiClasspath" to compiler,
                "kotlinCompilerClasspath" to compiler,
                "kotlinCompilerPluginClasspathDebug" to plugin,
                "kotlinCompilerPluginClasspathDebugAndroidTest" to plugin,
                "kotlinCompilerPluginClasspathRelease" to plugin,
            )
        val activity = "androidx.activity:activity:${libs.versions.activity.get()}"
        val stdlib = "org.jetbrains.kotlin:kotlin-stdlib:$kotlinVersion"
        val bom = "androidx.compose:compose-bom:${libs.versions.composeBom.get()}"
        val repository = gradle.includedBuilds.single { it.projectDir == rootProject.file("../..") }
        val projects = setOf(":parchment-compose", ":${repository.name}:library")
        val excluded =
            listOf(
                "mobi.parchment:",
                "androidx.compose.foundation:",
                "androidx.recyclerview:",
                "androidx.paging:",
                "androidx.test",
                "androidx.compose.ui:ui-test",
                "junit:",
                "org.robolectric:",
            )
        val appScopes = appRuntimeScopes + listOf("debugCompileClasspath", "releaseCompileClasspath")
        for (scope in appScopes + compilers.keys) {
            val configuration = configurations.named(scope)
            doLast {
                val graph = configuration.get().incoming.resolutionResult
                graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
                val root = graph.rootComponent.get()
                val selected = graph.allComponents.filterNot { it == root }.map { it.id }
                val modules = selected.filterIsInstance<ModuleComponentIdentifier>().map { it.displayName }
                val tool = compilers[scope]
                if (tool != null) {
                    check(tool in modules) { "Missing $tool in $scope: $modules" }
                    return@doLast
                }

                // Kotlin adds the standard library. Include file dependencies here
                // as they are absent from the component graph.
                val direct =
                    configuration.get().allDependencies.map {
                        if (it is ProjectDependency) it.path else "${it.group}:${it.name}:${it.version}"
                    }
                check(direct.sorted() == listOf(":parchment-compose", activity, stdlib).sorted()) {
                    "Unexpected direct dependencies in $scope: $direct"
                }
                val local = selected.filterIsInstance<ProjectComponentIdentifier>().map { it.buildTreePath }.toSet()
                check(local == projects) { "Expected $projects in $scope, got $local" }
                val missing = listOf(activity, stdlib, bom) - modules.toSet()
                check(missing.isEmpty()) { "Missing modules in $scope: $missing" }
                val unexpected = modules.filter { module -> excluded.any { module.startsWith(it) } }
                check(unexpected.isEmpty()) { "Unexpected starter dependencies in $scope: $unexpected" }
            }
        }
    }

tasks.named("check") { dependsOn(checkStarterInputs) }
