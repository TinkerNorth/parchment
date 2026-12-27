import com.vanniktech.maven.publish.AndroidSingleVariantLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.maven.publish)
}

android {
    namespace = "mobi.parchment.recyclerview"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    lint {
        targetSdk = libs.versions.targetSdk.get().toInt()
        warningsAsErrors = true
        lintConfig = project(":library").file("lint.xml")
    }
}

dependencies {
    api(project(":library"))
    api(libs.recyclerview)
    implementation(libs.poolingcontainer)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.paging.runtime)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.assertj.core)
    testImplementation(libs.androidx.test.core)
}

apply(from = rootProject.file("gradle/android-java-tests.gradle.kts"))

mavenPublishing {
    configure(AndroidSingleVariantLibrary(JavadocJar.None(), SourcesJar.Sources(), "release"))
    publishToMavenCentral()
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates(artifactId = "parchment-recyclerview")
    pom {
        name.set("Parchment RecyclerView")
        description.set("Finite Parchment patterns and group snapping for AndroidX RecyclerView")
    }
}

apply(from = rootProject.file("gradle/android-javadoc.gradle.kts"))
