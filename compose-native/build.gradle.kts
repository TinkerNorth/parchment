import com.android.build.api.artifact.SingleArtifact
import mobi.parchment.buildlogic.PackageClassArchive

plugins {
    id("parchment.compose-library")
    id("parchment.maven-publish")
}

parchmentKotlin {
    explicitApi.set(true)
}

parchmentCoverage {
    allocationLawClasses.set(
        listOf(
            "mobi.parchment.compose.lazy.observers.DwellAlarmTest",
            "mobi.parchment.compose.lazy.observers.DwellSchedulerTest",
            "mobi.parchment.compose.lazy.state.IndicatorAllocationTest",
            "mobi.parchment.compose.lazy.observers.LayoutObservationAllocationTest",
            "mobi.parchment.compose.lazy.observers.PlaybackAllocationAndOwnershipTest",
            "mobi.parchment.compose.lazy.motion.SpatialMotionAllocationTest",
            "mobi.parchment.compose.lazy.observers.ViewabilityKeySnapshotTest",
        ),
    )
}

android {
    // As in :parchment-compose, keep generated resources out of the Kotlin API package.
    namespace = "mobi.parchment.compose.lazy.library"
}

androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    val pack = tasks.register<PackageClassArchive>("package${variant.name.replaceFirstChar { it.uppercaseChar() }}ClassArchive")
    variant.artifacts
        .use(pack)
        .wiredWithFiles(PackageClassArchive::original, PackageClassArchive::packaged)
        .withName("${project.name}-${variant.name}.aar")
        .toTransform(SingleArtifact.AAR)
}

// Match :library in the local composite for @RestrictTo(LIBRARY_GROUP) on the shared engine.
// The Maven publication uses GROUP from gradle.properties, just like :library.
group = "parchment"

mavenPublishing {
    pom {
        name.set("Parchment Compose Native")
        description.set("Native Jetpack Compose lazy layouts, motion and gestures for Parchment")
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
    api(libs.compose.foundation)
    implementation(libs.compose.saveable)
    implementation(libs.compose.animation)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.core)
    testImplementation(libs.androidx.activity.compose)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.compose.material3)
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.compose.test.manifest)
}

// The host harness uses the Kotlin test fixtures to reach internal scrolling paths.
// Run them against the locked release artifacts in a fresh VM without test instrumentation.
val allocationHost =
    tasks.register<JavaCompile>("compileAllocationHost") {
        source("../benchmark/allocation/AllocHotPathSuite.java")
        destinationDirectory.set(layout.buildDirectory.dir("allocation/classes"))
        options.release.set(21)
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
        val release =
            configurations.getByName("releaseRuntimeClasspath").incoming.artifactView {
                attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "android-classes-jar")
            }
        classpath =
            files(
                tasks.named("bundleLibRuntimeToJarRelease"),
                release.files,
                androidComponents.sdkComponents.bootClasspath,
                tasks.named<Test>("testDebugUnitTest").get().testClassesDirs,
            )
    }

// CI can start Gradle with JDK 17. The probe bytecode requires its own JDK 21+ launcher.
val allocationJavaVersion = providers.gradleProperty("allocationJavaVersion").orElse("21")
val allocationLauncher =
    extensions.getByType<JavaToolchainService>().launcherFor {
        languageVersion.set(allocationJavaVersion.map { JavaLanguageVersion.of(it) })
    }

tasks.register<Exec>("allocBenchmark") {
    group = "verification"
    description = "Checks fourteen release hot paths against the pre-overhaul JVM allocation baseline."
    val host = allocationHost.get()
    val runtime = files(host.destinationDirectory, host.classpath)
    val launcherProvider = allocationLauncher
    inputs.files(runtime)
    commandLine("python3", "-B", "../benchmark/allocation/gate.py")
    argumentProviders.add(
        CommandLineArgumentProvider {
            val launcher = launcherProvider.get()
            listOf(runtime.asPath, launcher.executablePath.asFile.absolutePath)
        },
    )
}
