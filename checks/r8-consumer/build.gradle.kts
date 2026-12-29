plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "probe.r8"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "probe.r8"
        minSdk = 24
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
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
    implementation("mobi.parchment:parchment:0.0.0-compose-test")
    implementation("mobi.parchment:parchment-recyclerview:0.0.0-compose-test")
    implementation("mobi.parchment:parchment-adpf:0.0.0-compose-test")
    implementation("mobi.parchment:parchment-coroutines:0.0.0-compose-test")
    implementation("mobi.parchment:parchment-compose:0.0.0-compose-test")
    implementation("mobi.parchment:parchment-compose-native:0.0.0-compose-test")
    implementation(libs.activity)
}
