pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        gradlePluginPortal()
        mavenCentral()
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
        substitute(module("mobi.parchment:parchment-recyclerview")).using(project(":recyclerview"))
    }
}
