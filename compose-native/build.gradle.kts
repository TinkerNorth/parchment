plugins {
    id("parchment.compose-library")
    id("parchment.maven-publish")
}

parchmentKotlin {
    explicitApi.set(true)
}

android {
    namespace = "mobi.parchment.compose.lazy"
}

val verificationDirectory = providers.gradleProperty("composeVerificationDirectory")
val verificationVersion = "0.0.0-compose-test"

dependencies {
    api(libs.parchment.core) {
        if (verificationDirectory.isPresent) {
            version { require(verificationVersion) }
        }
    }
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.compose.ui)
    api(libs.compose.foundation)
    implementation(libs.compose.saveable)
    implementation(libs.compose.animation)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.core)
}
