plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.spotless)
}

spotless {
    val sourceHeader = rootProject.file("config/spotless/license-header.java")
    java {
        target(
            "library/src/**/*.java",
            "sample/src/**/*.java",
            "benchmark/src/**/*.java",
            "recyclerview/src/**/*.java",
            "adpf/src/**/*.java",
            "website/recipes/*.java",
            "website/tests/consumer/*/src/test/**/*.java",
            "checks/upgrade/**/src/**/*.java",
            "layout-compiler/src/**/*.java",
            "lint/src/**/*.java",
        )
        targetExclude("**/build/**")
        googleJavaFormat(libs.versions.googleJavaFormat.get()).aosp().reflowLongStrings()
        licenseHeaderFile(sourceHeader)
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
    format("composeKotlin") {
        target(
            "checks/compose/**/*.kt",
            "checks/compose-native/**/*.kt",
            "checks/coroutines/**/*.kt",
            "checks/consumers/**/*.kt",
            "checks/upgrade/*/src/**/*.kt",
            "checks/upgrade/contracts/**/*.kt",
            "website/recipes/**/*.kt",
            "website/tests/consumer/*/src/test/**/*.kt",
            "compose/src/**/*.kt",
            "compose-native/src/**/*.kt",
            "coroutines/src/**/*.kt",
            "examples/compose/src/**/*.kt",
            "examples/compose/starter/src/**/*.kt",
            "examples/compose/showcase/src/**/*.kt",
            "checks/paging/src/**/*.kt",
            "checks/mosaic-trial/src/**/*.kt",
        )
        // Check the prefix without rewriting other authors' notices.
        val header = sourceHeader.readText().replace("\r\n", "\n")
        forbidRegex(
            "kotlinLicense",
            """\A(?!${Regex.escape(header)})""",
            "Start this file with config/spotless/license-header.java and preserve existing notices.",
        )
    }
    format("misc") {
        target("*.md", "*.toml", "**/*.pro", ".gitignore", ".editorconfig", "gradle/libs.versions.toml")
        targetExclude("**/build/**")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

subprojects {
    plugins.withId("com.android.base") {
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
}
