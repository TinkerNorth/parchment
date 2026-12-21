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
                    url = uri("consumer-maven")
                    metadataSources {
                        when (settingsDir.name) {
                            "metadata" -> gradleMetadata()
                            "pom" -> {
                                mavenPom()
                                ignoreGradleMetadataRedirection()
                            }
                            else -> error("Unknown Compose reader mode in $settingsDir")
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
