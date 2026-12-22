import org.gradle.api.artifacts.component.ModuleComponentIdentifier

tasks.register("recordInputs") {
    val destination = layout.buildDirectory.file("inputs.tsv")
    doLast {
        val records =
            listOf("releaseCompileClasspath", "releaseRuntimeClasspath").flatMap { name ->
                val artifacts =
                    configurations
                        .getByName(name)
                        .incoming.artifacts.artifacts
                artifacts.map { artifact ->
                    val id = artifact.id.componentIdentifier
                    check(id is ModuleComponentIdentifier) { "Unexpected local input ${artifact.file.name} in $name" }
                    listOf(name, id.group, id.module, id.version, artifact.file).joinToString("\t")
                }
            }
        destination
            .get()
            .asFile.parentFile
            .mkdirs()
        destination.get().asFile.writeText(records.sorted().joinToString("\n", postfix = "\n"))
    }
}
