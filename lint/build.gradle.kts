import java.util.Properties
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.api.tasks.bundling.Jar
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    `java-library`
}

val rootProps =
    Properties().apply {
        providers
            .fileContents(layout.projectDirectory.file("../gradle.properties"))
            .asText
            .get()
            .reader()
            .use(::load)
    }

fun releaseProperty(key: String): String =
    providers.gradleProperty(key).orNull
        ?: requireNotNull(rootProps.getProperty(key)) { "Missing $key in ../gradle.properties" }

group = releaseProperty("GROUP")
version = releaseProperty("VERSION_NAME")

val agpVersion = libs.versions.agp.get()
val agpParts = agpVersion.split(".")
val lintVersion = "${agpParts[0].toInt() + 23}.${agpParts[1]}.${agpParts[2]}"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get().toInt()))
    }
}

val coverageEnabled =
    providers.gradleProperty("parchmentCoverage").map(String::toBoolean).orElse(false).get()

tasks.withType<JavaCompile>().configureEach {
    options.release.set(libs.versions.java.get().toInt())
    if (coverageEnabled) {
        // Preserve SourceFile and LineNumberTable when measuring JaCoCo line coverage while
        // still omitting LocalVariableTable so shipped parchment-lint.jar stays lean.
        options.isDebug = true
        options.debugOptions.debugLevel = "lines,source"
    } else {
        // Omit debug tables from published release lint.jar so every bundled AAR stays lean.
        options.isDebug = false
    }
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    dirPermissions { unix("0755") }
    filePermissions { unix("0644") }
}

tasks.named<Jar>("jar") {
    manifest {
        attributes("Lint-Registry-v2" to "mobi.parchment.lint.ParchmentIssueRegistry")
    }
}

dependencies {
    constraints {
        compileOnly("com.google.guava:guava:33.8.0-jre") {
            because("Fixes GHSA-xxph-c9ww-hj94")
        }
        testImplementation("com.google.guava:guava:33.8.0-jre") {
            because("Fixes GHSA-xxph-c9ww-hj94")
        }
    }
    compileOnly("com.android.tools.lint:lint-api:$lintVersion")
    compileOnly("com.android.tools.lint:lint-checks:$lintVersion")
    testImplementation("com.android.tools.lint:lint:$lintVersion")
    testImplementation("com.android.tools.lint:lint-tests:$lintVersion")
    testImplementation(libs.junit)
}

dependencyLocking {
    lockMode.set(LockMode.STRICT)
}

configurations.named("compileClasspath") {
    resolutionStrategy.activateDependencyLocking()
}

configurations.named("runtimeClasspath") {
    resolutionStrategy.activateDependencyLocking()
}

// The catalog and architecture tests inspect declarations across the Android modules.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree("..") {
        include("*/src/main/java/**/*.java", "*/src/main/java/**/*.kt")
        exclude("planning/**")
    })
        .withPropertyName("detectorSourceContracts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

if (coverageEnabled) {
    apply(plugin = "jacoco")
    extensions.configure<JacocoPluginExtension> {
        toolVersion = libs.versions.jacoco.get()
    }
    tasks.named<JacocoReport>("jacocoTestReport") {
        dependsOn(tasks.named("test"))
        reports {
            xml.required.set(true)
            xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/test/report.xml"))
            html.required.set(true)
        }
    }
}
