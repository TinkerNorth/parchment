import com.vanniktech.maven.publish.AndroidSingleVariantLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import java.io.File

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.maven.publish)
}

android {
    namespace = "mobi.parchment.adpf"
    compileSdk = libs.versions.compileSdk.get().toInt()

    val explicitNdkVersion =
        providers.gradleProperty("parchmentNdkVersion").orNull?.trim()?.takeIf { it.isNotEmpty() }
    val preinstalledNdkPath =
        providers.environmentVariable("ANDROID_NDK_LATEST_HOME")
            .orNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: providers.environmentVariable("ANDROID_NDK_HOME")
                .orNull
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
    if (explicitNdkVersion != null) {
        ndkVersion = explicitNdkVersion
    } else if (preinstalledNdkPath != null) {
        val ndkDir = File(preinstalledNdkPath)
        if (ndkDir.isAbsolute && ndkDir.isDirectory && ndkDir.resolve("source.properties").isFile) {
            ndkPath = ndkDir.absolutePath
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        externalNativeBuild {
            cmake {
                arguments(
                    "-DANDROID_STL=none",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                )
            }
        }
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64", "armeabi-v7a", "x86")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1+"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }

    testOptions {
        targetSdk = libs.versions.targetSdk.get().toInt()
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    lint {
        targetSdk = libs.versions.targetSdk.get().toInt()
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
        lintConfig = project(":library").file("lint.xml")
    }
}

dependencies {
    api(project(":library"))
    compileOnly(libs.androidx.annotation)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.assertj.core)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}

apply(from = rootProject.file("gradle/android-java-tests.gradle.kts"))

mavenPublishing {
    configure(AndroidSingleVariantLibrary(JavadocJar.None(), SourcesJar.Sources(), "release"))
    publishToMavenCentral()
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates(artifactId = "parchment-adpf")
    pom {
        name.set("Parchment ADPF")
        description.set(
            "Optional API 36+ ADPF PerformanceHint workload-increase companion for Parchment"
        )
    }
}

apply(from = rootProject.file("gradle/android-javadoc.gradle.kts"))
