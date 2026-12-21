import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    alias(libs.plugins.android.library)
    alias(ui.plugins.compose.compiler)
}

android {
    namespace = "probe.shelf"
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
dependencies {
    implementation("mobi.parchment:parchment-compose:0.0.0-compose-test")
}

tasks.register("recordInputs") {
    val destination = layout.buildDirectory.file("inputs.tsv")
    doLast {
        val records = mutableListOf<String>()
        for (name in listOf("releaseCompileClasspath", "releaseRuntimeClasspath")) {
            val artifacts =
                configurations
                    .getByName(name)
                    .incoming.artifacts.artifacts
            for (artifact in artifacts) {
                val id = artifact.id.componentIdentifier
                check(id is ModuleComponentIdentifier) { "Unexpected local input ${artifact.file.name} in $name" }
                records.add(listOf(name, id.group, id.module, id.version, artifact.file).joinToString("\t"))
            }
        }
        destination
            .get()
            .asFile.parentFile
            .mkdirs()
        destination.get().asFile.writeText(records.sorted().joinToString("\n", postfix = "\n"))
    }
}
