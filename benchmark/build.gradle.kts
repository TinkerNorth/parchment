plugins {
    id("com.android.application")
    id("mobi.parchment.layout-compiler")
}

val baseline = providers.gradleProperty("benchmarkBaseline").isPresent
val archive = providers.gradleProperty("benchmarkAar")
val track =
    providers
        .gradleProperty("benchmarkTrack")
        .orElse(if (baseline) "baseline-2.4.0" else "candidate")
        .get()
require(track in setOf("candidate", "baseline-2.4.0", "baseline-3.0.0", "baseline-3.1.0")) {
    "Unsupported benchmarkTrack: $track"
}
require(!(baseline && track != "baseline-2.4.0")) {
    "Cannot combine -PbenchmarkBaseline with -PbenchmarkTrack=$track"
}
require(track == "candidate" || archive.isPresent) {
    "Baseline track '$track' requires -PbenchmarkAar=/absolute/path/to/parchment.aar"
}
require(!archive.isPresent || file(archive.get()).isFile) {
    "Missing benchmark archive: ${archive.get()}"
}
val useLegacyBaselineSources = baseline || track == "baseline-2.4.0"
val isCandidateTrack = track == "candidate" && !archive.isPresent

// A filtered upgrade run must leave the full candidate reports intact.
if (providers.gradleProperty("benchmarkUpgrade").isPresent) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/upgrade/$track"))
}

android {
    namespace = "mobi.parchment.benchmark"
    compileSdk = libs.versions.compileSdk.get().toInt()
    buildFeatures {
        buildConfig = true
    }
    defaultConfig {
        applicationId = "mobi.parchment.benchmark"
        minSdk = 31
        targetSdk = libs.versions.targetSdk.get().toInt()
        buildConfigField("String", "ARTIFACT_TRACK", "\"$track\"")
        buildConfigField("boolean", "PHASE14_AB_ENABLED", isCandidateTrack.toString())
    }
    sourceSets.getByName("main").java.directories.add(
        if (useLegacyBaselineSources) "src/baseline/java" else "src/candidate/java"
    )
    if (isCandidateTrack) {
        for (variant in listOf("debug", "release")) {
            sourceSets.getByName(variant).manifest.srcFile("src/phase14/AndroidManifest.xml")
        }
        sourceSets.getByName("main").java.directories.add("src/phase14/java")
        sourceSets.getByName("main").res.directories.add("src/phase14/res")
        sourceSets.getByName("test").java.directories.add("src/phase14Test/java")
    } else {
        sourceSets.getByName("main").java.directories.add("src/phase14Stub/java")
    }
    buildTypes.getByName("release") {
        signingConfig = signingConfigs.getByName("debug")
        isDebuggable = false
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    lint {
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
        checkTestSources = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
}

if (isCandidateTrack) {
    parchmentLayoutCompiler {
        packageName.set("mobi.parchment.benchmark.generated")
        layout("phase14_bench_card", "Phase14BenchCardFactory")
    }
}

dependencies {
    if (archive.isPresent) implementation(files(archive.get())) else implementation(project(":library"))
    if (isCandidateTrack) implementation(project(":adpf"))
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.assertj.core)
}

apply(from = rootProject.file("gradle/android-java-tests.gradle.kts"))

val suiteOutput = providers.gradleProperty("benchmarkSuiteOutput")
val suiteIterations = providers.gradleProperty("benchmarkSuiteIterations")
tasks.withType<Test>().configureEach {
    if (suiteOutput.isPresent) {
        require(suiteOutput.get().isNotBlank()) { "Provide a nonblank -PbenchmarkSuiteOutput path" }
        systemProperty("parchment.benchmark.suite.output", suiteOutput.get())
        // Each measurement must write a new JSONL file, even when the test inputs match.
        outputs.upToDateWhen { false }
        outputs.doNotCacheIf("Exporting a fresh host benchmark") { true }
    } else {
        filter.excludeTestsMatching("mobi.parchment.benchmark.ReleaseSuiteExportTest")
    }
    if (suiteIterations.isPresent) {
        systemProperty("parchment.benchmark.suite.iterations", suiteIterations.get())
    }
}
