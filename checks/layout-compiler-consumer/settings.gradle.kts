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
    repositories {
        exclusiveContent {
            forRepository {
                maven { url = uri("consumer-maven") }
            }
            filter { includeGroup("mobi.parchment") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "layout-compiler-consumer"
