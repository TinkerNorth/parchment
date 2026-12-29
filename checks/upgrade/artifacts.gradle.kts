import org.gradle.api.artifacts.component.ModuleComponentIdentifier

val requiredVersion = providers.gradleProperty("parchmentVersion").get()
val surfaces = mutableMapOf("core" to "parchment", "bridge" to "parchment-recyclerview")
if (providers.gradleProperty("withAdpf").isPresent) {
    surfaces["adpf"] = "parchment-adpf"
}

dependencies {
    for ((surface, artifact) in surfaces) {
        add("${surface}Implementation", "mobi.parchment:$artifact:$requiredVersion")
    }
}

tasks.register("recordInputs") {
    val destination = layout.buildDirectory.file("inputs.tsv")
    doLast {
        val records = mutableListOf<String>()
        for (surface in surfaces.keys) {
            for (variant in listOf("Debug", "Release")) {
                for (scope in listOf("Compile", "Runtime")) {
                    val name = "$surface$variant${scope}Classpath"
                    val artifacts =
                        configurations
                            .getByName(name)
                            .incoming.artifacts.artifacts
                    for (artifact in artifacts) {
                        val module = artifact.id.componentIdentifier as? ModuleComponentIdentifier
                        if (module?.group == "mobi.parchment") {
                            records.add(listOf(name, module.module, module.version, artifact.file).joinToString("\t"))
                        } else if (artifact.file.parentFile == file("frozen")) {
                            records.add(listOf(name, "frozen", surface, artifact.file).joinToString("\t"))
                        }
                    }
                }
            }
        }
        destination
            .get()
            .asFile.parentFile
            .mkdirs()
        destination.get().asFile.writeText(records.sorted().joinToString("\n", postfix = "\n"))
    }
}
