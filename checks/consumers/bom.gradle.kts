import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "probe.bom"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 24 }
    buildFeatures { compose = true }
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

val bomVersion = providers.gradleProperty("bomVersion").get()
val bom = "mobi.parchment:parchment-bom:$bomVersion"

fun isolatedRuntime(
    name: String,
    vararg artifacts: String,
): Configuration {
    val configuration =
        configurations.create(name) {
            isCanBeConsumed = false
            isCanBeResolved = true
            attributes {
                attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
                attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            }
        }
    dependencies.add(name, dependencies.platform(bom))
    for (artifact in artifacts) {
        dependencies.add(name, "mobi.parchment:$artifact")
    }
    return configuration
}

val platformOnly = isolatedRuntime("platformOnly")
val bridge = isolatedRuntime("bridge", "parchment", "parchment-recyclerview")
val adpf = isolatedRuntime("adpf", "parchment-adpf")
val compiler = isolatedRuntime("compiler", "parchment-layout-compiler")

dependencies {
    implementation(platform(bom))
    implementation("mobi.parchment:parchment")
    implementation("mobi.parchment:parchment-recyclerview")
    implementation("mobi.parchment:parchment-adpf")
    implementation("mobi.parchment:parchment-compose")
    implementation("mobi.parchment:parchment-compose-native")
    implementation("mobi.parchment:parchment-coroutines")
}

fun report(
    prefix: String,
    configuration: Configuration,
) {
    val graph = configuration.incoming.resolutionResult
    graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
    for (dependency in graph.rootComponent.get().dependencies) {
        val request = dependency.requested
        if (request is ModuleComponentSelector && request.group == "mobi.parchment") {
            val expected = if (request.module == "parchment-bom") bomVersion else ""
            check(request.version == expected) { "Unexpected version on $request in ${configuration.name}" }
        }
    }
    // Require the files as well as the graph, including the build-time compiler JAR.
    val files =
        configuration.incoming.artifacts.artifacts
            .map { it.id.componentIdentifier }
            .toSet()
    for (component in graph.allComponents) {
        val id = component.id
        if (id is ModuleComponentIdentifier && id.group == "mobi.parchment") {
            check((id in files) == (id.module != "parchment-bom")) { "Unexpected artifact inventory for $id" }
            println("$prefix\t${id.group}\t${id.module}\t${id.version}")
        }
    }
}

tasks.register("printResolvedBomCoordinates") {
    doLast {
        report("RESOLVED_PLATFORM", platformOnly)
        report("RESOLVED", bridge)
        report("RESOLVED_ADPF", adpf)
        report("RESOLVED_COMPILER", compiler)
        report("RESOLVED_COMPILE", configurations.getByName("releaseCompileClasspath"))
        report("RESOLVED_RUNTIME", configurations.getByName("releaseRuntimeClasspath"))
    }
}
