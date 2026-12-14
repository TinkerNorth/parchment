plugins {
    alias(libs.plugins.android.application)
}

val baseline = providers.gradleProperty("benchmarkBaseline").isPresent
val archive = providers.gradleProperty("benchmarkAar")

android {
    namespace = "mobi.parchment.benchmark"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "mobi.parchment.benchmark"
        minSdk = 31
        targetSdk = libs.versions.targetSdk.get().toInt()
    }
    sourceSets.getByName("main").java.directories.add(
        if (baseline) "src/baseline/java" else "src/candidate/java"
    )
    buildTypes.getByName("release") {
        signingConfig = signingConfigs.getByName("debug")
        isDebuggable = false
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    lint { warningsAsErrors = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    if (archive.isPresent) implementation(files(archive.get())) else implementation(project(":library"))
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
        systemProperty("parchment.benchmark.suite.output", suiteOutput.get())
    }
    if (suiteIterations.isPresent) {
        systemProperty("parchment.benchmark.suite.iterations", suiteIterations.get())
    }
}
