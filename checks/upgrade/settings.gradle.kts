pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val staged = providers.gradleProperty("staged").orNull
        if (staged != null) {
            exclusiveContent {
                forRepository {
                    maven {
                        url = uri(staged)
                        metadataSources {
                            mavenPom()
                            ignoreGradleMetadataRedirection()
                        }
                    }
                }
                filter { includeGroup("mobi.parchment") }
            }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "parchment-upgrade"
