plugins {
    id("parchment.compose-library")
}

parchmentKotlin {
    explicitApi.set(true)
}

configurations.configureEach {
    if (name == "debugUnitTestRuntimeClasspath") resolutionStrategy.activateDependencyLocking()
}

android {
    namespace = "test.parchment.paging"
}

dependencies {
    constraints {
        // Override vulnerable transitive Guava (GHSA-xxph-c9ww-hj94 / GHSA-v5x9-67m3-7m56).
        testImplementation("com.google.guava:guava:33.8.0-jre")
    }
    testImplementation(project(":parchment-compose"))
    testImplementation(project(":parchment-compose-native"))
    testImplementation(project(":parchment-coroutines"))
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.foundation)
    testImplementation(libs.activity)
    testImplementation(libs.coroutines.android)
    testImplementation(libs.paging.common)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
