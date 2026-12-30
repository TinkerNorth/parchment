import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

plugins {
    id("parchment.compose-library")
    id("parchment.maven-publish")
}

parchmentKotlin {
    explicitApi.set(true)
}

android {
    namespace = "mobi.parchment.compose.library"
    resourcePrefix = "parchment_"
}

mavenPublishing {
    pom {
        name.set("Parchment Compose")
        description.set("Jetpack Compose hosts and state for Parchment Android views")
    }
}

val versionName = property("VERSION_NAME").toString()

dependencies {
    api(libs.parchment.core) {
        version { require(versionName) }
    }
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.compose.ui)
    implementation(libs.compose.saveable)
    implementation(libs.androidx.core)
    implementation(libs.pooling.container)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.activity)
    testImplementation(libs.compose.foundation)
}

fun resolveExternalModules(configuration: Configuration): List<String> {
    val graph = configuration.incoming.resolutionResult
    graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
    val root = graph.rootComponent.get()
    return graph.allComponents
        .filterNot { it == root }
        .map { it.id }
        .filterIsInstance<ModuleComponentIdentifier>()
        .map { it.displayName }
        .sorted()
}

val checkComposeInputs =
    tasks.register("checkComposeInputs") {
        group = "verification"
        description = "Checks :parchment-compose Kotlin compiler, Compose plugin, and library classpaths."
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
        val resolvedCompilers =
            provider {
                val scopes = LinkedHashMap<String, List<String>>()
                for (scope in requiredCompilers.keys) {
                    scopes[scope] = resolveExternalModules(configurations.getByName(scope))
                }
                for (configuration in configurations) {
                    if (configuration.name.startsWith("kotlinCompilerPluginClasspath") &&
                        configuration.name != "kotlinCompilerPluginClasspath" &&
                        configuration.isCanBeResolved
                    ) {
                        scopes.putIfAbsent(configuration.name, resolveExternalModules(configuration))
                    }
                }
                scopes
            }
        val resolvedLibraries =
            provider {
                libraryScopes.associateWith { scope ->
                    resolveExternalModules(configurations.getByName(scope))
                }
            }
        inputs.property("resolvedCompilers", resolvedCompilers)
        inputs.property("resolvedLibraries", resolvedLibraries)
        doLast {
            for ((scope, modules) in resolvedCompilers.get()) {
                val expected = requiredCompilers[scope] ?: plugin
                check(expected in modules) { "Missing $expected in $scope: $modules" }
            }
            for ((scope, modules) in resolvedLibraries.get()) {
                val unexpected = modules.filter { module -> excluded.any { module.startsWith(it) } }
                check(unexpected.isEmpty()) { "Unexpected :parchment-compose dependencies in $scope: $unexpected" }
            }
        }
    }

tasks.named("check") { dependsOn(checkComposeInputs) }
