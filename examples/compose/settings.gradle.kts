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
include(":parchment-compose")
project(":parchment-compose").projectDir = file("../../compose")
include(":parchment-coroutines")
project(":parchment-coroutines").projectDir = file("../../coroutines")
if (providers.gradleProperty("checkPaging").orNull == "true") {
    include(":paging-check")
    project(":paging-check").projectDir = file("../../checks/paging")
}
includeBuild("../..") {
    dependencySubstitution {
        substitute(module("mobi.parchment:parchment")).using(project(":library"))
        substitute(module("mobi.parchment:parchment-recyclerview")).using(project(":recyclerview"))
    }
}
