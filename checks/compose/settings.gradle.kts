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
    versionCatalogs { create("ui") { from(files("gradle/compose.versions.toml")) } }
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    url = uri("../consumer-maven")
                    metadataSources {
                        if (providers.gradleProperty("pomOnly").isPresent) {
                            mavenPom()
                            ignoreGradleMetadataRedirection()
                        } else {
                            gradleMetadata()
                        }
                    }
                }
            }
            filter { includeGroup("mobi.parchment") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "reader"
