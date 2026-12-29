// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.buildlogic

import com.android.build.api.dsl.LibraryExtension
import com.vanniktech.maven.publish.AndroidSingleVariantLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.MavenPublishBaseExtension
import com.vanniktech.maven.publish.SourcesJar
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.DocsType
import org.gradle.api.attributes.Usage
import org.gradle.api.component.AdhocComponentWithVariants
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.maven.tasks.PublishToMavenLocal
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.external.javadoc.StandardJavadocDocletOptions

private const val VERIFICATION_VERSION = "0.0.0-compose-test"

/**
 * Shared Maven publication convention plugin for Parchment Android libraries.
 *
 * - In the root `parchment` build (`:library`, `:recyclerview`, `:adpf`), wires Vanniktech
 *   Maven Central publishing alongside the reproducible offline JDK Javadoc JAR and
 *   `releaseJavadocElements` variant (`DocsType.JAVADOC`).
 * - In the standalone `examples/compose` build (`:parchment-compose`, `:parchment-compose-native`,
 *   `:parchment-coroutines`), configures `singleVariant("release") { withSourcesJar() }` and the
 *   isolated `-PcomposeVerificationDirectory=...` scratch Maven repository publication used by the
 *   offline consumer verifiers.
 */
public class ParchmentMavenPublishPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        if (target.rootProject.name == "parchment") {
            configureVanniktechAndJavadoc(target)
        } else {
            configureScratchVerificationPublishing(target)
        }
    }

    private fun configureVanniktechAndJavadoc(target: Project) {
        target.pluginManager.apply("com.vanniktech.maven.publish")

        target.extensions.configure(MavenPublishBaseExtension::class.java) { publishing ->
            publishing.configure(
                AndroidSingleVariantLibrary(
                    javadocJar = JavadocJar.None(),
                    sourcesJar = SourcesJar.Sources(),
                    variant = "release",
                ),
            )
            publishing.publishToMavenCentral()
            if (target.providers.gradleProperty("signingInMemoryKey").isPresent) {
                publishing.signAllPublications()
            }
        }

        registerReproducibleAndroidJavadoc(target)
    }

    private fun registerReproducibleAndroidJavadoc(target: Project) {
        // The Android doclet links inherited methods to the subclass, where no declaration exists.
        // The standard JDK doclet links to the declaring type. Include the companion's core
        // dependency in its offline reference so cross-module links resolve within the archive.
        val coreSources =
            target.rootProject.fileTree("library/src/main/java") { tree ->
                tree.include("**/*.java")
            }
        val companion = target.name != "library"
        val productName =
            when (target.name) {
                "recyclerview" -> "Parchment RecyclerView"
                "adpf" -> "Parchment ADPF"
                else -> "Parchment"
            }
        val apiVersion = target.providers.gradleProperty("VERSION_NAME").get()

        val apiDocs =
            target.tasks.register("releaseJavadoc", Javadoc::class.java) { javadoc ->
                val compile =
                    target.tasks.named("compileReleaseJavaWithJavac", JavaCompile::class.java)
                javadoc.source(coreSources)
                if (companion) {
                    javadoc.source(
                        target.fileTree("src/main/java") { tree ->
                            tree.include("**/*.java")
                        },
                    )
                }
                javadoc.classpath =
                    target.files(
                        compile.map { it.classpath },
                        compile.map { it.options.bootstrapClasspath ?: target.files() },
                    )
                javadoc.setDestinationDir(target.layout.buildDirectory.dir("docs/javadoc").get().asFile)
                javadoc.title = "$productName $apiVersion API"
                (javadoc.options as StandardJavadocDocletOptions).apply {
                    locale = "en_US"
                    encoding = "UTF-8"
                    charSet = "UTF-8"
                    noTimestamp(true)
                    splitIndex(true)
                    addBooleanOption("Xdoclint:all", true)
                    addBooleanOption("Werror", true)
                }
            }

        val apiJar =
            target.tasks.register("releaseJavadocJar", Jar::class.java) { jar ->
                jar.archiveClassifier.set("javadoc")
                jar.isPreserveFileTimestamps = false
                jar.isReproducibleFileOrder = true
                val pluginSource =
                    target.rootProject.file(
                        "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentMavenPublishPlugin.kt",
                    )
                if (pluginSource.isFile) {
                    jar.inputs.file(pluginSource).withPathSensitivity(PathSensitivity.RELATIVE)
                }
                jar.from(apiDocs)
                jar.from(apiDocs) { spec ->
                    spec.include("allclasses-index.html", "deprecated-list.html")
                    spec.rename("allclasses-index.html", "allclasses.html")
                    spec.rename("deprecated-list.html", "deprecated.html")
                }
                jar.filteringCharset = "UTF-8"
                // JDK 21 references a stylesheet it does not package. Its font stacks already
                // prefer locally installed DejaVu fonts and provide system fallbacks.
                jar.filesMatching("stylesheet.css") { details ->
                    details.filter { line: String ->
                        line.takeUnless { it == "@import url('resources/fonts/dejavu.css');" }
                    }
                }
                // Keep links to declarations from the previous Dokka archives. Native JDK links
                // and the search index continue to use the full Java signatures.
                jar.filesMatching("**/*.html") { details ->
                    val typeName = details.name.removeSuffix(".html")
                    val parameter = Regex("""(?<=[(,])[^(),]+(?=[,)])""")
                    val emittedIds = HashSet<String>()
                    details.filter { line: String ->
                        val trimmed = line.trimStart()
                        val declaration =
                            trimmed.startsWith("<section class=\"detail\" id=\"") ||
                                trimmed.startsWith("<h3 id=\"")
                        if (declaration) {
                            val id = trimmed.substringAfter("id=\"").substringBefore('"')
                            emittedIds.add(id)
                            val legacy =
                                parameter.replace(id.replace("&lt;init&gt;", typeName)) { match ->
                                    when {
                                        match.value == "java.lang.Object" -> "Object"
                                        match.value.endsWith("[]") || match.value.endsWith("...") ->
                                            "kotlin.Array"
                                        else -> match.value
                                    }
                                }
                            if (legacy != id && emittedIds.add(legacy)) {
                                "$line<span id=\"$legacy\"></span>"
                            } else {
                                line
                            }
                        } else {
                            line
                        }
                    }
                }
            }

        val apiElements =
            target.configurations.consumable("releaseJavadocElements") { config ->
                config.attributes { attrs ->
                    attrs.attribute(
                        Category.CATEGORY_ATTRIBUTE,
                        target.objects.named(Category::class.java, Category.DOCUMENTATION),
                    )
                    attrs.attribute(
                        Usage.USAGE_ATTRIBUTE,
                        target.objects.named(Usage::class.java, Usage.JAVA_RUNTIME),
                    )
                    attrs.attribute(
                        Bundling.BUNDLING_ATTRIBUTE,
                        target.objects.named(Bundling::class.java, Bundling.EXTERNAL),
                    )
                    attrs.attribute(
                        DocsType.DOCS_TYPE_ATTRIBUTE,
                        target.objects.named(DocsType::class.java, DocsType.JAVADOC),
                    )
                }
                config.outgoing.artifact(apiJar)
            }

        target.components.withType(AdhocComponentWithVariants::class.java).configureEach { component ->
            if (component.name == "release") {
                component.addVariantsFromConfiguration(apiElements.get()) {}
            }
        }
    }

    private fun configureScratchVerificationPublishing(target: Project) {
        target.pluginManager.apply("maven-publish")

        target.extensions.configure(LibraryExtension::class.java) { android ->
            android.publishing {
                singleVariant("release") {
                    withSourcesJar()
                }
            }
        }

        val verificationDirectory = target.providers.gradleProperty("composeVerificationDirectory")
        if (verificationDirectory.isPresent) {
            target.extensions.configure(PublishingExtension::class.java) { publishing ->
                publishing.repositories.maven { repo ->
                    repo.name = "scratch"
                    repo.url = target.file(verificationDirectory.get()).toURI()
                }
            }
            target.tasks.withType(PublishToMavenLocal::class.java).configureEach { task ->
                task.enabled = false
            }
            target.afterEvaluate {
                target.extensions.configure(PublishingExtension::class.java) { publishing ->
                    publishing.publications.create("verification", MavenPublication::class.java) { pub ->
                        pub.groupId = "mobi.parchment"
                        pub.artifactId = target.name
                        pub.version = VERIFICATION_VERSION
                        pub.from(target.components.getByName("release"))
                    }
                }
            }
        }
    }
}
