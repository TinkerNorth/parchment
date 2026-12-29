// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.buildlogic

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
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.external.javadoc.StandardJavadocDocletOptions
import org.jetbrains.dokka.gradle.DokkaExtension
import org.jetbrains.dokka.gradle.engine.plugins.DokkaHtmlPluginParameters
import java.util.Properties

/** One release variant for Maven Local and Central, including offline Java or Kotlin reference. */
public class ParchmentMavenPublishPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val kotlin = target.pluginManager.hasPlugin("parchment.kotlin-android")
        if (kotlin) {
            loadPublicationProperties(target)
            target.tasks.withType(AbstractArchiveTask::class.java).configureEach { archive ->
                archive.isPreserveFileTimestamps = false
                archive.isReproducibleFileOrder = true
                archive.dirPermissions { it.unix("0755") }
                archive.filePermissions { it.unix("0644") }
            }
        }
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

        val apiJar = if (kotlin) registerKotlinDocs(target) else registerReproducibleAndroidJavadoc(target)
        publishDocumentation(target, apiJar)
    }

    // The standalone examples/compose build does not inherit the root gradle.properties.
    // Feed the shared POM metadata to Vanniktech before applying it, preserving -P overrides.
    private fun loadPublicationProperties(target: Project) {
        val rootProperties = target.rootProject.layout.projectDirectory.file("../../gradle.properties")
        val properties = Properties()
        target.providers.fileContents(rootProperties).asText.get().reader().use(properties::load)
        val extra = target.extensions.extraProperties
        for (key in properties.stringPropertyNames()) {
            if (key == "GROUP" || key == "VERSION_NAME" || key.startsWith("POM_")) {
                if (!extra.has(key)) extra.set(key, properties.getProperty(key))
            }
        }
        extra.set("POM_ARTIFACT_ID", target.name)
    }

    private fun registerKotlinDocs(target: Project): TaskProvider<Jar> {
        target.pluginManager.apply("org.jetbrains.dokka")
        val dokka = target.extensions.getByType(DokkaExtension::class.java)
        dokka.moduleVersion.set(target.property("VERSION_NAME").toString())
        dokka.pluginsConfiguration.withType(DokkaHtmlPluginParameters::class.java).configureEach { html ->
            // The default includes the year of generation, which can change between release jobs.
            html.footerMessage.set("© 2014 Emir Hasanbegovic and Parchment contributors.")
        }
        val html = dokka.dokkaPublications.named("html")
        html.configure { publication ->
            publication.offlineMode.set(true)
            publication.failOnWarning.set(true)
            // Only document declarations in this module. Dokka emits broken fragment links
            // for inherited Android View overloads when the SDK reference is unavailable.
            publication.suppressInheritedMembers.set(true)
        }
        return target.tasks.register("releaseJavadocJar", Jar::class.java) { jar ->
            jar.archiveClassifier.set("javadoc")
            jar.dependsOn("dokkaGeneratePublicationHtml")
            jar.from(html.flatMap { it.outputDirectory })
            // Dokka's loader supplies #main at runtime. Keep the standalone navigation
            // document's skip links usable before JavaScript runs, too.
            val skipTarget = "index.html#main"
            jar.inputs.property("navigationSkipTarget", skipTarget)
            jar.filteringCharset = "UTF-8"
            jar.filesMatching("navigation.html") { details ->
                details.filter { line: String ->
                    line.replace("class=\"toc--skip-link\" href=\"\"", "class=\"toc--skip-link\" href=\"$skipTarget\"")
                }
            }
        }
    }

    private fun registerReproducibleAndroidJavadoc(target: Project): TaskProvider<Jar> {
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

        return apiJar
    }

    private fun publishDocumentation(target: Project, apiJar: TaskProvider<Jar>) {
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
}
