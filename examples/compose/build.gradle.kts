plugins {
    alias(shared.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ktlint)
}

dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in setOf("debugRuntimeClasspath", "debugAndroidTestRuntimeClasspath", "releaseRuntimeClasspath")) {
        resolutionStrategy.activateDependencyLocking()
    }
}

android {
    namespace = "mobi.parchment.compose"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

// Run the CLI in its own JVM. The detekt 1.x Gradle plugin uses deprecated Gradle APIs.
val detektCli = configurations.dependencyScope("detektCli")
val detektClasspath =
    configurations.resolvable("detektClasspath") {
        extendsFrom(detektCli.get())
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        }
    }

dependencies {
    add(detektCli.name, libs.detekt.cli)
    implementation(libs.parchment.core)
    implementation(libs.compose.foundation)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(project(":parchment-compose"))
    androidTestImplementation(libs.activity)
    androidTestImplementation(libs.parchment.recyclerview)
    androidTestImplementation(shared.androidx.test.ext.junit)
    androidTestImplementation(shared.androidx.test.runner)
}

val detekt =
    tasks.register<JavaExec>("detekt") {
        group = "verification"
        description = "Checks the Compose library, example and instrumentation tests."
        classpath(detektClasspath)
        mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
        val roots =
            listOf("src", "../../compose/src").map { directory ->
                val sources = fileTree(directory) { include("**/*.kt", "**/*.kts") }
                check(!sources.isEmpty) { "No Kotlin sources in $directory" }
                sources
            }
        inputs.files(roots).withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.file("detekt.yml").withPathSensitivity(PathSensitivity.NONE)
        val report = layout.buildDirectory.file("reports/detekt/detekt.html")
        outputs.file(report)
        val paths = roots.joinToString(",") { it.dir.relativeTo(projectDir).path }
        args("--input", paths, "--config", "detekt.yml", "--build-upon-default-config")
        args("--report", "html:${report.get().asFile}")
    }

tasks.named("check") {
    dependsOn(detekt)
}
