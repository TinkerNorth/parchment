buildscript {
    dependencies {
        when (projectDir.parentFile.name) {
            "current" -> classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
            "bundled" -> Unit
            else -> error("Unknown Kotlin compiler mode in $projectDir")
        }
    }
}

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "probe.nativeview"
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
    implementation("mobi.parchment:parchment-coroutines:0.0.0-compose-test")
}

apply(from = "record-inputs.gradle.kts")
