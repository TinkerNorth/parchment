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

// Match :library in the local composite for @RestrictTo(LIBRARY_GROUP) on the shared engine.
// The Maven publication uses GROUP from gradle.properties, just like :library.
group = "parchment"

mavenPublishing {
    pom {
        name.set("Parchment Compose Native")
        description.set("Native Jetpack Compose lazy layouts, motion and gestures for Parchment")
    }
}

val versionName = property("VERSION_NAME").toString()

dependencies {
    api(libs.parchment.core) {
        version { require(versionName) }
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
