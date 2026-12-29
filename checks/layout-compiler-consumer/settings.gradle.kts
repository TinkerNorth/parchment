pluginManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven { url = uri("consumer-maven") }
            }
            filter {
                includeGroup("mobi.parchment")
                includeGroup("mobi.parchment.layout-compiler")
            }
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
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven { url = uri("consumer-maven") }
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
rootProject.name = "layout-compiler-consumer"
