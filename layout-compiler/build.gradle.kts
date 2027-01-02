import com.vanniktech.maven.publish.GradlePlugin
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import java.util.Properties
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.external.javadoc.StandardJavadocDocletOptions
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    `java-gradle-plugin`
    alias(libs.plugins.maven.publish)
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

val groupId = releaseProperty("GROUP")
val versionName = releaseProperty("VERSION_NAME")

group = groupId
version = versionName

base {
    archivesName.set("parchment-layout-compiler")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get().toInt()))
    }
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(libs.versions.java.get().toInt())
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    dirPermissions { unix("0755") }
    filePermissions { unix("0644") }
}

tasks.named<Test>("test") {
    // The compiler tests follow layout includes in the sample and compare the README
    // against the supported attributes. Neither input is on the test classpath.
    inputs.files(fileTree("../sample/src/main/res/layout") { include("*.xml") })
        .withPropertyName("sampleLayouts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("README.md"))
        .withPropertyName("compilerGuide")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

if (providers.gradleProperty("parchmentCoverage").orNull == "true") {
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

tasks.named<Javadoc>("javadoc") {
    title = "Parchment Layout Compiler $versionName API"
    (options as StandardJavadocDocletOptions).apply {
        locale = "en_US"
        encoding = "UTF-8"
        charSet = "UTF-8"
        noTimestamp(true)
        splitIndex(true)
        addBooleanOption("Xdoclint:all", true)
        addBooleanOption("Werror", true)
    }
}

tasks.named<Jar>("javadocJar") {
    val javadocTask = tasks.named<Javadoc>("javadoc")
    from(javadocTask) {
        include("allclasses-index.html", "deprecated-list.html")
        rename("allclasses-index.html", "allclasses.html")
        rename("deprecated-list.html", "deprecated.html")
    }
    filteringCharset = "UTF-8"
    inputs.file(layout.projectDirectory.file("build.gradle.kts"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // JDK 21 references a stylesheet it does not package. Its font stacks already
    // prefer locally installed DejaVu fonts and provide system fallbacks.
    filesMatching("stylesheet.css") {
        filter { line: String ->
            line.takeUnless { it == "@import url('resources/fonts/dejavu.css');" }
        }
    }
    // JDK 17 ConstantsSummaryWriterImpl links TOC entries to the two-segment prefix
    // (e.g. #mobi.parchment) while setting the section id to the full package name
    // when only one package defines constants (JDK-8282452, fixed in JDK 21).
    filesMatching("constant-values.html") {
        val seenIds = HashSet<String>()
        val sectionPattern = Regex("""<section class="constants-summary" id="([^"]+)">""")
        filter { line: String ->
            val match = sectionPattern.find(line)
            if (match != null) {
                val fullId = match.groupValues[1]
                seenIds.add(fullId)
                val parts = fullId.split(".")
                if (parts.size > 2) {
                    val prefix = "${parts[0]}.${parts[1]}"
                    if (seenIds.add(prefix)) "$line<span id=\"$prefix\"></span>" else line
                } else {
                    line
                }
            } else {
                line
            }
        }
    }
}

dependencies {
    compileOnly(libs.android.gradle.api)
    testImplementation(libs.junit)
    testImplementation(libs.assertj.core)
    testImplementation(gradleTestKit())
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

gradlePlugin {
    plugins {
        register("parchmentLayoutCompiler") {
            id = "mobi.parchment.layout-compiler"
            implementationClass = "mobi.parchment.layoutcompiler.ParchmentLayoutCompilerPlugin"
            displayName = "Parchment Layout Compiler"
            description =
                "Build-time Android XML layout compiler generating zero-reflection Parchment" +
                    " TypedViewFactory classes"
        }
    }
}

mavenPublishing {
    configure(GradlePlugin(JavadocJar.None(), SourcesJar.Sources()))
    publishToMavenCentral()
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates(groupId = groupId, artifactId = "parchment-layout-compiler", version = versionName)
    pom {
        name.set("Parchment Layout Compiler")
        description.set(
            "Build-time Android XML layout compiler generating zero-reflection Parchment" +
                " TypedViewFactory classes"
        )
        url.set(releaseProperty("POM_URL"))
        inceptionYear.set(releaseProperty("POM_INCEPTION_YEAR"))
        licenses {
            license {
                name.set(releaseProperty("POM_LICENCE_NAME"))
                url.set(releaseProperty("POM_LICENCE_URL"))
                distribution.set(releaseProperty("POM_LICENCE_DIST"))
            }
        }
        developers {
            developer {
                id.set(releaseProperty("POM_DEVELOPER_ID"))
                name.set(releaseProperty("POM_DEVELOPER_NAME"))
                url.set(releaseProperty("POM_DEVELOPER_URL"))
            }
        }
        scm {
            url.set(releaseProperty("POM_SCM_URL"))
            connection.set(releaseProperty("POM_SCM_CONNECTION"))
            developerConnection.set(releaseProperty("POM_SCM_DEV_CONNECTION"))
        }
    }
}
