import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins { alias(libs.plugins.android.application) }

android {
    namespace = "test.parchment.runner"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()
    defaultConfig {
        minSdk = 21
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    flavorDimensions += "surface"
    productFlavors {
        create("core") {
            dimension = "surface"
            applicationIdSuffix = ".core"
        }
        create("bridge") {
            dimension = "surface"
            applicationIdSuffix = ".bridge"
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    add("coreImplementation", files("frozen/core.aar"))
    add("bridgeImplementation", files("frozen/bridge.aar"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

tasks.withType<JavaCompile>().configureEach {
    // -classfile: parchment ships with zero runtime deps; androidx.annotation is compileOnly.
    val lint = listOf("all", "-options", "-classfile")
    options.compilerArgs.addAll(listOf("-Xlint:" + lint.joinToString(","), "-Werror"))
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions { allWarningsAsErrors.set(true) }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "1g"
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showExceptions = true
        showCauses = true
        showStackTraces = true
    }
}

apply(from = "artifacts.gradle.kts")
