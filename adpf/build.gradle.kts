import java.io.File
import java.util.Properties

plugins {
    id("parchment.android-library")
    id("parchment.maven-publish")
}

android {
    namespace = "mobi.parchment.adpf"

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
        val sourceProps = ndkDir.resolve("source.properties")
        if (ndkDir.isAbsolute && ndkDir.isDirectory && sourceProps.isFile) {
            val props = Properties()
            sourceProps.inputStream().use(props::load)
            val revision = props.getProperty("Pkg.Revision")?.trim()?.takeIf { it.isNotEmpty() }
            if (revision != null) {
                ndkVersion = revision
                ndkPath = ndkDir.absolutePath
            }
        }
    }

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

    lint {
        lintConfig = project(":library").file("lint.xml")
    }
}

dependencies {
    api(project(":library"))
    compileOnly(libs.androidx.annotation)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.assertj.core)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}

mavenPublishing {
    coordinates(artifactId = "parchment-adpf")
    pom {
        name.set("Parchment ADPF")
        description.set(
            "Optional API 36+ ADPF PerformanceHint workload-increase companion for Parchment"
        )
    }
}

// AdpfNativeContractTest compares the bridge declarations with the native implementation.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree("src/main") { include("cpp/**/*.c", "java/**/*.java") })
        .withPropertyName("nativeBridgeSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
