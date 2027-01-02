plugins {
    id("parchment.compose-library")
}

// This internal parity fixture and :library share the carousel engine in the composite build.
// The included :library inherits its group from the root project name in settings.gradle.kts.
group = "parchment"

configurations.configureEach {
    if (name == "debugAndroidTestRuntimeClasspath") {
        resolutionStrategy.activateDependencyLocking()
    }
}

android {
    namespace = "mobi.parchment.compose"
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets {
        getByName("androidTest").java.directories.add("../../library/src/androidRulesFixture/java")
        getByName("androidTest").kotlin.directories.add("src/mosaicTrial/kotlin")
        getByName("androidTest").kotlin.directories.add(
            "../../compose-native/src/test/java/mobi/parchment/compose/lazy/interop",
        )
    }
    lint {
        lintConfig = file("lint.xml")
    }
}

dependencies {
    implementation(libs.parchment.core)
    implementation(libs.compose.foundation)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(project(":parchment-compose"))
    testImplementation(libs.junit)
    androidTestImplementation(project(":parchment-compose-native"))
    androidTestImplementation(libs.activity)
    androidTestImplementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.compose.material3)
    androidTestImplementation(libs.compose.test.junit4)
    androidTestImplementation(libs.parchment.recyclerview)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

// A cached compilation can skip resolution of the platform POM that a Maven consumer imports.
val composeBom = libs.compose.bom.get()
val consumerBomPom =
    configurations
        .detachedConfiguration(
            dependencies.create("${composeBom.module}:${composeBom.version}@pom"),
        ).apply { isTransitive = false }

tasks.register<Copy>("stageComposeBomPom") {
    description = "Stage the imported Compose platform for the offline POM consumer."
    from(consumerBomPom)
    into(providers.systemProperty("maven.repo.local").map { File(it, "consumer-inputs") })
}

apply(from = "gradle/quality.gradle.kts")
