plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.spotless)
}

spotless {
    java {
        target(
            "library/src/**/*.java",
            "sample/src/**/*.java",
            "benchmark/src/**/*.java",
            "recyclerview/src/**/*.java",
            "adpf/src/**/*.java",
            "website/recipes/*.java",
            "checks/upgrade/**/src/**/*.java",
            "layout-compiler/src/**/*.java",
        )
        targetExclude("**/build/**")
        googleJavaFormat(libs.versions.googleJavaFormat.get()).aosp().reflowLongStrings()
        licenseHeaderFile(rootProject.file("config/spotless/license-header.java"))
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
    format("misc") {
        target("*.md", "*.toml", "**/*.pro", ".gitignore", ".editorconfig", "gradle/libs.versions.toml")
        targetExclude("**/build/**")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

subprojects {
    dependencyLocking {
        lockMode = LockMode.STRICT
    }
    val variants = listOf("releaseRuntimeClasspath", "debugRuntimeClasspath")
    configurations.configureEach {
        if (name in variants) resolutionStrategy.activateDependencyLocking()
    }
    tasks.register("resolveRuntimeDependencies") {
        group = "verification"
        description = "Verifies the device runtime dependencies against this module's Gradle lockfile."
        notCompatibleWithConfigurationCache("Resolves Android variants at execution time.")
        doLast {
            variants.forEach { variant ->
                val graph = configurations.getByName(variant).incoming.resolutionResult
                graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
            }
        }
    }
}
