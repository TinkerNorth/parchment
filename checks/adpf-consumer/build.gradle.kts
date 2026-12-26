plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "probe.adpf"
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

dependencies {
    implementation("mobi.parchment:parchment-adpf:0.0.0-consumer-test")
}

apply(from = "record-inputs.gradle.kts")
