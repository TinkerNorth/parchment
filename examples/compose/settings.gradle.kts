pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    versionCatalogs { create("shared") { from(files("../../gradle/libs.versions.toml")) } }
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "parchment-compose-example"
includeBuild("../..") {
    dependencySubstitution {
        substitute(module("mobi.parchment:parchment")).using(project(":library"))
    }
}
