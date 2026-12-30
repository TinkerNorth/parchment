pluginManagement {
    includeBuild("../../build-logic")
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("androidx.*")
            }
        }
        google {
            content {
                includeGroupByRegex("com\\.google.*")
            }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("androidx.*")
            }
        }
        google {
            content {
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
    }
}
rootProject.name = "parchment-compose-example"
include(":showcase")
if (providers.gradleProperty("enableComposeBenchmark").orNull == "true") {
    include(":benchmark-compose")
}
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
