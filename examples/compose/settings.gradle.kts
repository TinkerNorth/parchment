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
include(":starter")
include(":showcase")
include(":parchment-compose")
project(":parchment-compose").projectDir = file("../../compose")
include(":parchment-compose-native")
project(":parchment-compose-native").projectDir = file("../../compose-native")
include(":parchment-coroutines")
project(":parchment-coroutines").projectDir = file("../../coroutines")
if (providers.gradleProperty("checkPaging").orNull == "true") {
    include(":paging-check")
    project(":paging-check").projectDir = file("../../checks/paging")
}
if (providers.gradleProperty("checkMosaicTrial").orNull == "true") {
    include(":mosaic-trial")
    project(":mosaic-trial").projectDir = file("../../checks/mosaic-trial")
}
includeBuild("../../lint")
includeBuild("../..") {
    dependencySubstitution {
        substitute(module("mobi.parchment:parchment")).using(project(":library"))
        substitute(module("mobi.parchment:parchment-recyclerview")).using(project(":recyclerview"))
    }
}
