// The Android doclet links inherited methods to the subclass, where no declaration exists.
// The standard JDK doclet links to the declaring type. Include the companion's core dependency
// in its offline reference so cross-module links resolve within the archive.
val coreSources = rootProject.fileTree("library/src/main/java") { include("**/*.java") }
val companion = project.name != "library"
val productName =
    when (project.name) {
        "recyclerview" -> "Parchment RecyclerView"
        "adpf" -> "Parchment ADPF"
        else -> "Parchment"
    }
val apiVersion = providers.gradleProperty("VERSION_NAME").get()
val apiDocs = tasks.register<Javadoc>("releaseJavadoc") {
    val compile = tasks.named<JavaCompile>("compileReleaseJavaWithJavac")
    source(coreSources)
    if (companion) source(fileTree("src/main/java") { include("**/*.java") })
    classpath = files(compile.map { it.classpath }, compile.map { it.options.bootstrapClasspath ?: files() })
    destinationDir = layout.buildDirectory.dir("docs/javadoc").get().asFile
    title = "$productName $apiVersion API"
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

val apiJar = tasks.register<Jar>("releaseJavadocJar") {
    archiveClassifier.set("javadoc")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    inputs.file(rootProject.file("gradle/android-javadoc.gradle.kts"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
    from(apiDocs)
    from(apiDocs) {
        include("allclasses-index.html", "deprecated-list.html")
        rename("allclasses-index.html", "allclasses.html")
        rename("deprecated-list.html", "deprecated.html")
    }
    filteringCharset = "UTF-8"
    // JDK 21 references a stylesheet it does not package. Its font stacks already
    // prefer locally installed DejaVu fonts and provide system fallbacks.
    filesMatching("stylesheet.css") {
        filter { line: String -> line.takeUnless { it == "@import url('resources/fonts/dejavu.css');" } }
    }
    // Keep links to declarations from the previous Dokka archives. Native JDK links and
    // the search index continue to use the full Java signatures.
    filesMatching("**/*.html") {
        val typeName = name.removeSuffix(".html")
        val parameter = Regex("""(?<=[(,])[^(),]+(?=[,)])""")
        val emittedIds = HashSet<String>()
        filter { line: String ->
            val trimmed = line.trimStart()
            val declaration =
                trimmed.startsWith("<section class=\"detail\" id=\"") ||
                    trimmed.startsWith("<h3 id=\"")
            if (declaration) {
                val id = trimmed.substringAfter("id=\"").substringBefore('"')
                emittedIds.add(id)
                val legacy = parameter.replace(id.replace("&lt;init&gt;", typeName)) {
                    when {
                        it.value == "java.lang.Object" -> "Object"
                        it.value.endsWith("[]") || it.value.endsWith("...") -> "kotlin.Array"
                        else -> it.value
                    }
                }
                if (legacy != id && emittedIds.add(legacy)) "$line<span id=\"$legacy\"></span>"
                else line
            } else line
        }
    }
}

val apiElements = configurations.consumable("releaseJavadocElements") {
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.DOCUMENTATION))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named(DocsType.JAVADOC))
    }
    outgoing.artifact(apiJar)
}
components.withType<AdhocComponentWithVariants>().configureEach {
    if (name == "release") addVariantsFromConfiguration(apiElements.get()) {}
}
