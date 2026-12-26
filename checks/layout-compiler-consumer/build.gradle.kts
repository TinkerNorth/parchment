plugins {
    alias(libs.plugins.android.library)
    id("mobi.parchment.layout-compiler") version "0.0.0-consumer-test"
}

android {
    namespace = "probe.compiler"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()
    defaultConfig { minSdk = 21 }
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

parchmentLayoutCompiler {
    packageName.set("probe.compiler.generated")
    layout("compiled_card_row", "CompiledCardRowFactory")
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

dependencies {
    implementation("mobi.parchment:parchment:0.0.0-consumer-test")
}
