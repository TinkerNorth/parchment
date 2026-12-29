import com.vanniktech.maven.publish.JavaPlatform

plugins {
    `java-platform`
    id("com.vanniktech.maven.publish")
}

val groupId = providers.gradleProperty("GROUP").get()
val versionName = providers.gradleProperty("VERSION_NAME").get()

// Pure constraints-only alignment platform (javaPlatform.allowDependencies() intentionally omitted).
// Kotlin companions (parchment-compose, parchment-coroutines, parchment-compose-native) join these
// constraints once promoted to Maven Central alongside the published Java/NDK/compiler artifacts.
dependencies {
    constraints {
        api("$groupId:parchment:$versionName")
        api("$groupId:parchment-recyclerview:$versionName")
        api("$groupId:parchment-adpf:$versionName")
        api("$groupId:parchment-layout-compiler:$versionName")
    }
}

mavenPublishing {
    configure(JavaPlatform())
    publishToMavenCentral()
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates(artifactId = "parchment-bom")
    pom {
        name.set("Parchment BOM")
        description.set(
            "Bill of Materials aligning published Parchment artifacts to a single release version"
        )
    }
}
