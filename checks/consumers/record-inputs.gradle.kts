import org.gradle.api.artifacts.ResolvableDependencies
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

fun selectedModule(
    scope: String,
    id: ComponentIdentifier,
): String {
    check(id is ModuleComponentIdentifier) { "Unexpected local input ${id.displayName} in $scope" }
    return listOf(scope, id.group, id.module, id.version).joinToString("\t")
}

tasks.register("recordInputs") {
    val destination = layout.buildDirectory
    doLast {
        val directory = destination.get().asFile
        directory.mkdirs()
        val scopes = listOf("releaseCompileClasspath", "releaseRuntimeClasspath")

        fun writeReport(
            name: String,
            rows: (String, ResolvableDependencies) -> List<String>,
        ) {
            val records = scopes.flatMap { scope -> rows(scope, configurations.getByName(scope).incoming) }
            directory.resolve(name).writeText(records.sorted().joinToString("\n", postfix = "\n"))
        }

        writeReport("inputs.tsv") { scope, incoming ->
            incoming.artifacts.artifacts.map { artifact ->
                "${selectedModule(scope, artifact.id.componentIdentifier)}\t${artifact.file}"
            }
        }
        writeReport("components.tsv") { scope, incoming ->
            val graph = incoming.resolutionResult
            graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>().forEach { throw it.failure }
            val root = graph.rootComponent.get()
            graph.allComponents.filterNot { it == root }.map { selectedModule(scope, it.id) }
        }
        writeReport("direct.tsv") { scope, incoming ->
            val root = incoming.resolutionResult.rootComponent.get()
            root.dependencies.map { dependency ->
                val requested = dependency.requested
                check(!dependency.isConstraint && requested is ModuleComponentSelector) {
                    "Unexpected direct dependency $dependency in $scope"
                }
                check(requested.version.isNotBlank()) { "Missing version for $requested in $scope" }
                listOf(scope, requested.group, requested.module, requested.version).joinToString("\t")
            }
        }
    }
}
