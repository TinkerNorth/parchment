import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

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
    namespace = "mobi.parchment.compose.library"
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
    implementation(libs.compose.saveable)
    implementation(libs.androidx.core)
    implementation(libs.pooling.container)
    lintPublish(shared.parchment.lint)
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
            artifactId = "parchment-compose"
            version = verificationVersion
            from(components["release"])
        }
    }
}

val checkComposeInputs =
    tasks.register("checkComposeInputs") {
        group = "verification"
        description = "Checks :parchment-compose Kotlin compiler, Compose plugin, and library classpaths."
        notCompatibleWithConfigurationCache("Inspects resolved compiler and Android variant classpaths.")
        val kotlinVersion = libs.versions.kotlin.get()
        val compiler = "org.jetbrains.kotlin:kotlin-compiler-embeddable:$kotlinVersion"
        val plugin = "org.jetbrains.kotlin:kotlin-compose-compiler-plugin-embeddable:$kotlinVersion"
        val requiredCompilers =
            mapOf(
                "kotlinBuildToolsApiClasspath" to compiler,
                "kotlinCompilerClasspath" to compiler,
                "kotlinCompilerPluginClasspathDebug" to plugin,
                "kotlinCompilerPluginClasspathRelease" to plugin,
            )
        val excluded =
            listOf(
                "androidx.compose.foundation:",
                "androidx.recyclerview:",
                "androidx.paging:",
                "androidx.test",
                "androidx.compose.ui:ui-test",
                "junit:",
                "org.robolectric:",
            )
        val libraryScopes =
            listOf(
                "debugCompileClasspath",
                "releaseCompileClasspath",
                "debugRuntimeClasspath",
                "releaseRuntimeClasspath",
            )
        val compilerPluginConfigurations =
            configurations.matching {
                it.name.startsWith("kotlinCompilerPluginClasspath") &&
                    it.name != "kotlinCompilerPluginClasspath" &&
                    it.isCanBeResolved
            }
        val requiredConfigurations =
            (requiredCompilers.keys + libraryScopes).associateWith { scope ->
                configurations.named(scope)
            }
        doLast {
            val checkedCompilers = LinkedHashMap<String, Pair<Configuration, String>>()
            for ((scope, expected) in requiredCompilers) {
                checkedCompilers[scope] = requiredConfigurations.getValue(scope).get() to expected
            }
            for (configuration in compilerPluginConfigurations) {
                checkedCompilers.putIfAbsent(configuration.name, configuration to plugin)
            }
            for ((scope, pair) in checkedCompilers) {
                val (configuration, expected) = pair
                val graph = configuration.incoming.resolutionResult
                graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
                val root = graph.rootComponent.get()
                val modules =
                    graph.allComponents
                        .filterNot { it == root }
                        .map { it.id }
                        .filterIsInstance<ModuleComponentIdentifier>()
                        .map { it.displayName }
                check(expected in modules) { "Missing $expected in $scope: $modules" }
            }
            for (scope in libraryScopes) {
                val configuration = requiredConfigurations.getValue(scope).get()
                val graph = configuration.incoming.resolutionResult
                graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
                val root = graph.rootComponent.get()
                val modules =
                    graph.allComponents
                        .filterNot { it == root }
                        .map { it.id }
                        .filterIsInstance<ModuleComponentIdentifier>()
                        .map { it.displayName }
                val unexpected = modules.filter { module -> excluded.any { module.startsWith(it) } }
                check(unexpected.isEmpty()) { "Unexpected :parchment-compose dependencies in $scope: $unexpected" }
            }
        }
    }

tasks.named("check") { dependsOn(checkComposeInputs) }
