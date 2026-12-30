import com.vanniktech.maven.publish.JavaPlatform

plugins {
    `java-platform`
    id("com.vanniktech.maven.publish")
}

val groupId = providers.gradleProperty("GROUP").get()
val versionName = providers.gradleProperty("VERSION_NAME").get()

// Constrain the whole candidate release without adding any libraries to consumer classpaths.
dependencies {
    constraints {
        api("$groupId:parchment:$versionName")
        api("$groupId:parchment-recyclerview:$versionName")
        api("$groupId:parchment-adpf:$versionName")
        api("$groupId:parchment-layout-compiler:$versionName")
        api("$groupId:parchment-compose:$versionName")
        api("$groupId:parchment-compose-native:$versionName")
        api("$groupId:parchment-coroutines:$versionName")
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
