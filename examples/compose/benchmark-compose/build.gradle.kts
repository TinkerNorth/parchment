import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("parchment.compose-library")
}

val lockedScopes =
    listOf(
        "debugRuntimeClasspath",
        "releaseRuntimeClasspath",
        "debugUnitTestRuntimeClasspath",
    )
dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in lockedScopes) resolutionStrategy.activateDependencyLocking()
}

android {
    namespace = "mobi.parchment.benchmark.compose"
    defaultConfig {
        applicationId = "mobi.parchment.benchmark.compose"
        minSdk = 31
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
    }
    buildTypes.getByName("release") {
        signingConfig = signingConfigs.getByName("debug")
        isDebuggable = false
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

// Share the exact package-private Phase 14 measurement code without depending on the Views APK.
@CacheableTask
abstract class SyncBenchmarkTelemetry : DefaultTask() {
    @get:Inject
    abstract val fs: FileSystemOperations

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copySources() {
        fs.sync {
            into(outputDir)
            into("mobi/parchment/benchmark") {
                from(sources)
            }
        }
    }
}

val syncTelemetry =
    tasks.register<SyncBenchmarkTelemetry>("syncTelemetry") {
        val benchmark = rootProject.layout.projectDirectory.dir("../../benchmark/src")
        sources.from(
            benchmark.file("main/java/mobi/parchment/benchmark/BenchmarkTelemetry.java"),
            benchmark.file("main/java/mobi/parchment/benchmark/TrialLog.java"),
            benchmark.file("main/java/mobi/parchment/benchmark/FrameMetricsListener.java"),
            benchmark.file("phase14/java/mobi/parchment/benchmark/Phase14FrameCollector.java"),
        )
    }

androidComponents {
    onVariants { variant ->
        variant.sources.java?.addGeneratedSourceDirectory(syncTelemetry, SyncBenchmarkTelemetry::outputDir)
    }
}

dependencies {
    constraints {
        // Keep Robolectric's test runtime aligned with the Paging checks.
        testImplementation("com.google.guava:guava:33.8.0-jre")
    }
    implementation(project(":parchment-compose-native"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
