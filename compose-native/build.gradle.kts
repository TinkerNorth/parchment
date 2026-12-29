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

// Match :library's Gradle group so @RestrictTo(LIBRARY_GROUP) on mobi.parchment.engine.*
// recognizes :parchment-compose-native as a same-group sibling in both the composite build
// (where :library inherits rootProject.name = "parchment") and published Maven verification
// (where :library resolves as mobi.parchment:parchment).
group = if (verificationDirectory.isPresent) "mobi.parchment" else "parchment"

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
    testImplementation(libs.androidx.activity.compose)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.compose.material3)
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.compose.test.manifest)
}
