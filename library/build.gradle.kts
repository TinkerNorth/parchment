plugins {
    id("parchment.android-library")
    id("parchment.maven-publish")
}

parchmentCoverage {
    allocationLawClasses.set(
        listOf(
            "mobi.parchment.widget.adapterview.HotPathAllocationLawsTest",
            "mobi.parchment.engine.EngineSpiAllocationAndContractTest",
            "mobi.parchment.widget.adapterview.AdapterSwapReentryTest",
        ),
    )
}

android {
    sourceSets.getByName("androidTest").java.srcDir(project(":recyclerview").file("src/pagingFixture/java"))
    sourceSets.getByName("androidTest").java.srcDir("src/androidRulesFixture/java")
    sourceSets {
        getByName("test").java.directories.addAll(
            listOf(
                "src/test/layout/java",
                "src/test/motion/java",
                "src/test/input/java",
                "src/test/observers/java",
                "src/test/parallax/java",
                "src/test/adapters/java",
                "src/test/architecture/java",
            ),
        )
    }
    namespace = "mobi.parchment"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

dependencies {
    compileOnly(libs.androidx.annotation)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.assertj.core)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(project(":recyclerview"))
    androidTestImplementation(libs.paging.runtime)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.espresso.core)
}

// Architecture, profile, resource and documentation assertions read these files directly.
// A cached test result must describe the same source tree as its XML report.
tasks.withType<Test>().configureEach {
    val contracts = fileTree("..") {
        include(
            "*/src/main/java/**/*.java",
            "*/src/main/java/**/*.kt",
            "examples/compose/showcase/src/main/java/**/*.java",
            "examples/compose/showcase/src/main/java/**/*.kt",
            "library/src/main/res/values/*.xml",
            "sample/build.gradle.kts",
            "sample/src/main/AndroidManifest.xml",
            "examples/compose/showcase/src/main/AndroidManifest.xml",
            "**/*-prof.txt",
            "README.md", "*/README.md", "CONTRIBUTING.md", "THIRD_PARTY.md",
            "docs/**/*.md",
            ".github/workflows/*.yml",
        )
        exclude("planning/**", "**/build/**", "**/.gradle/**", "**/node_modules/**", "**/work/**")
    }
    inputs.files(contracts)
        .withPropertyName("repositoryContracts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
