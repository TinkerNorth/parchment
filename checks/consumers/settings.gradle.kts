pluginManagement {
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
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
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
                            else -> error("Unknown reader mode in $settingsDir")
                        }
                    }
                }
            }
            filter { includeGroup("mobi.parchment") }
        }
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
rootProject.name = "reader"
