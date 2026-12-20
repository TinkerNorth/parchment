"""Verify offline Gradle resolution of staged Maven sources and Javadoc archives."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile

from check_maven_archives import check_resolved_archives

MODULES = (
    ("library", "parchment"),
    ("recyclerview", "parchment-recyclerview"),
    ("adpf", "parchment-adpf"),
    ("layout-compiler", "parchment-layout-compiler"),
)

SAMPLE_ROW_XML = """<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:orientation="vertical">
    <TextView
        android:id="@+id/title"
        android:layout_width="match_parent"
        android:layout_height="wrap_content" />
</LinearLayout>
"""


def _kotlin_string(value):
    return json.dumps(str(value)).replace("$", "\\$")


def _kotlin_json_helper():
    return """fun jsonString(value: String): String =
    buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\\\' -> append("\\\\\\\\")
                '"' -> append("\\\\\\"")
                '\\n' -> append("\\\\n")
                '\\r' -> append("\\\\r")
                '\\t' -> append("\\\\t")
                else -> append(ch)
            }
        }
        append('"')
    }"""


def metadata_consumer_build_script(repo_dir, version, output_path):
    repo_uri = Path(repo_dir).resolve().as_uri()
    out_str = _kotlin_string(Path(output_path).resolve())
    version_str = _kotlin_string(version)
    return f"""import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.DocsType
import org.gradle.api.attributes.Usage

repositories {{
    maven {{
        url = uri({_kotlin_string(repo_uri)})
    }}
}}

val artifacts = listOf("parchment", "parchment-recyclerview", "parchment-adpf", "parchment-layout-compiler")
val versionName = {version_str}

{_kotlin_json_helper()}

fun docsConfiguration(name: String, artifact: String, docsType: String) =
    configurations.create(name) {{
        isCanBeConsumed = false
        isCanBeResolved = true
        isTransitive = false
        attributes {{
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.DOCUMENTATION))
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
            attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named(docsType))
        }}
        dependencies.add(project.dependencies.create("mobi.parchment:$artifact:$versionName"))
    }}

val configs = artifacts.associateWith {{ artifact ->
    mapOf(
        "sources" to Pair(DocsType.SOURCES, docsConfiguration("${{artifact}}Sources", artifact, DocsType.SOURCES)),
        "javadoc" to Pair(DocsType.JAVADOC, docsConfiguration("${{artifact}}Javadoc", artifact, DocsType.JAVADOC)),
    )
}}

tasks.register("resolveCompanionArchives") {{
    doLast {{
        val lines = mutableListOf<String>()
        lines.add("{{")
        artifacts.forEachIndexed {{ idx, artifact ->
            val resolved = configs.getValue(artifact).mapValues {{ (kind, pair) ->
                val (expectedDocsType, cfg) = pair
                val resolvedArtifacts = cfg.incoming.artifacts.artifacts.toList()
                require(resolvedArtifacts.size == 1) {{
                    "Expected exactly 1 $kind artifact for $artifact via Gradle metadata, got ${{resolvedArtifacts.size}}: $resolvedArtifacts"
                }}
                val resolvedArtifact = resolvedArtifacts.single()
                val attrs = resolvedArtifact.variant.attributes
                val resolvedDocsType = attrs.getAttribute(DocsType.DOCS_TYPE_ATTRIBUTE)?.name
                require(resolvedDocsType == expectedDocsType) {{
                    "Expected DocsType=$expectedDocsType for $artifact ($kind), got $resolvedDocsType (${{resolvedArtifact.variant.displayName}})"
                }}
                if (expectedDocsType == DocsType.JAVADOC) {{
                    val expectedVariant =
                        if (artifact == "parchment-layout-compiler") "javadocElements" else "releaseJavadocElements"
                    require(resolvedArtifact.variant.displayName.contains(expectedVariant)) {{
                        "Expected $expectedVariant variant for $artifact, got ${{resolvedArtifact.variant.displayName}}"
                    }}
                }}
                resolvedArtifact.file.absolutePath
            }}
            val comma = if (idx < artifacts.lastIndex) "," else ""
            val srcJson = jsonString(resolved.getValue("sources"))
            val docJson = jsonString(resolved.getValue("javadoc"))
            lines.add("  \\"$artifact\\": {{\\"sources\\": $srcJson, \\"javadoc\\": $docJson}}$comma")
        }}
        lines.add("}}")
        file({out_str}).writeText(lines.joinToString("\\n") + "\\n", Charsets.UTF_8)
    }}
}}
"""


def pom_consumer_build_script(repo_dir, version, output_path):
    repo_uri = Path(repo_dir).resolve().as_uri()
    out_str = _kotlin_string(Path(output_path).resolve())
    version_str = _kotlin_string(version)
    return f"""import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.UnresolvedArtifactResult
import org.gradle.jvm.JvmLibrary
import org.gradle.language.base.artifact.SourcesArtifact
import org.gradle.language.java.artifact.JavadocArtifact

repositories {{
    maven {{
        url = uri({_kotlin_string(repo_uri)})
        metadataSources {{
            mavenPom()
            ignoreGradleMetadataRedirection()
        }}
    }}
}}

val artifacts = listOf("parchment", "parchment-recyclerview", "parchment-adpf", "parchment-layout-compiler")
val versionName = {version_str}

{_kotlin_json_helper()}

tasks.register("resolveCompanionArchives") {{
    doLast {{
        val lines = mutableListOf<String>()
        lines.add("{{")
        artifacts.forEachIndexed {{ idx, artifact ->
            val result = dependencies.createArtifactResolutionQuery()
                .forModule("mobi.parchment", artifact, versionName)
                .withArtifacts(JvmLibrary::class.java, SourcesArtifact::class.java, JavadocArtifact::class.java)
                .execute()
            val components = result.resolvedComponents.toList()
            require(components.size == 1) {{
                "Expected 1 resolved POM component for $artifact, got ${{components.size}}"
            }}
            val component = components.single()
            fun singleArtifact(type: Class<out org.gradle.api.component.Artifact>, kind: String): String {{
                val results = component.getArtifacts(type).toList()
                val failures = results.filterIsInstance<UnresolvedArtifactResult>()
                require(failures.isEmpty()) {{
                    "Failed to resolve $kind for $artifact via POM: ${{failures.map {{ it.failure.message }}}}"
                }}
                val files = results.filterIsInstance<ResolvedArtifactResult>().map {{ it.file }}
                require(files.size == 1) {{
                    "Expected exactly 1 $kind file for $artifact via POM, got ${{files.size}}: $files"
                }}
                return files.single().absolutePath
            }}
            val srcJson = jsonString(singleArtifact(SourcesArtifact::class.java, "sources"))
            val docJson = jsonString(singleArtifact(JavadocArtifact::class.java, "javadoc"))
            val comma = if (idx < artifacts.lastIndex) "," else ""
            lines.add("  \\"$artifact\\": {{\\"sources\\": $srcJson, \\"javadoc\\": $docJson}}$comma")
        }}
        lines.add("}}")
        file({out_str}).writeText(lines.joinToString("\\n") + "\\n", Charsets.UTF_8)
    }}
}}
"""


def gradle_plugin_consumer_settings_script(repo_dir):
    repo_uri = Path(repo_dir).resolve().as_uri()
    return f"""pluginManagement {{
    repositories {{
        maven {{
            url = uri({_kotlin_string(repo_uri)})
        }}
    }}
}}
rootProject.name = "parchment-gradle-plugin-consumer"
"""


def gradle_plugin_consumer_build_script(version):
    version_str = _kotlin_string(version)
    return f"""import mobi.parchment.layoutcompiler.GenerateLayoutFactoriesTask
import mobi.parchment.layoutcompiler.ParchmentLayoutCompilerExtension

plugins {{
    id("mobi.parchment.layout-compiler") version {version_str}
}}

parchmentLayoutCompiler {{
    packageName.set("com.example.generated")
    layout("sample_row", "SampleRowFactory")
}}

val ext = extensions.getByType<ParchmentLayoutCompilerExtension>()
tasks.register<GenerateLayoutFactoriesTask>("generateFactories") {{
    outputPackage.set(ext.packageName.orElse("com.example.generated"))
    rPackage.set("com.example")
    layouts.set(ext.layouts)
    fallbackToLayoutInflater.set(ext.fallbackToLayoutInflater)
    layoutFiles.from(
        layout.projectDirectory.dir("src/main/res/layout").asFileTree.matching {{ include("*.xml") }}
    )
    qualifiedLayoutFiles.from(
        layout.projectDirectory.dir("src/main/res").asFileTree.matching {{ include("layout-*/*.xml") }}
    )
    outputDirectory.set(layout.buildDirectory.dir("generated/parchment"))
}}
"""


def verify_generated_factory(generated_path):
    path = Path(generated_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"gradle-plugin: missing generated factory at {path}")
    source = path.read_text(encoding="utf-8")
    for expected in (
        "package com.example.generated;",
        "public final class SampleRowFactory implements TypedViewFactory",
        "R.id.title",
    ):
        if expected not in source:
            raise ValueError(f"gradle-plugin: generated {path.name} is missing {expected!r}")
    if "LayoutInflater" in source:
        raise ValueError(f"gradle-plugin: generated {path.name} unexpectedly fell back to LayoutInflater")


def _sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify_manifest(mode, manifest, repo_dir, version, repo_root, archive_checker=check_resolved_archives):
    counts = {}
    for module, artifact in MODULES:
        entry = manifest.get(artifact)
        if not isinstance(entry, dict):
            raise ValueError(f"{mode}: missing resolved entry for {artifact}")
        staged_dir = Path(repo_dir) / "mobi" / "parchment" / artifact / version
        primary_suffix = ".jar" if module == "layout-compiler" else ".aar"
        staged_primary = staged_dir / f"{artifact}-{version}{primary_suffix}"
        resolved_paths = {}
        for kind in ("sources", "javadoc"):
            raw = entry.get(kind)
            if not raw:
                raise ValueError(f"{mode}: missing resolved {kind} path for {artifact}")
            resolved = Path(raw)
            if not resolved.is_file() or resolved.stat().st_size == 0:
                raise ValueError(f"{mode}: missing resolved {kind} archive at {resolved}")
            staged = staged_dir / f"{artifact}-{version}-{kind}.jar"
            if not staged.is_file():
                raise ValueError(f"{mode}: missing staged {kind} archive at {staged}")
            if _sha256(resolved) != _sha256(staged):
                raise ValueError(
                    f"{mode}: SHA-256 mismatch between resolved {resolved} and staged {staged}"
                )
            resolved_paths[kind] = resolved
        counts[module] = archive_checker(
            module,
            version,
            staged_primary,
            resolved_paths["sources"],
            resolved_paths["javadoc"],
            Path(repo_root),
        )
    return counts


def _run_consumer(gradlew, mode, build_script, output_path, consumer_dir):
    (consumer_dir / "settings.gradle.kts").write_text(
        f'rootProject.name = "parchment-{mode}-consumer"\n',
        encoding="utf-8",
    )
    (consumer_dir / "build.gradle.kts").write_text(build_script, encoding="utf-8")
    command = [
        str(Path(gradlew).resolve()),
        "--offline",
        "--no-daemon",
        "-Dorg.gradle.vfs.watch=false",
        "--console=plain",
        "--no-configuration-cache",
        "--warning-mode=fail",
        "-p",
        str(consumer_dir),
        "resolveCompanionArchives",
    ]
    subprocess.run(command, check=True)
    return json.loads(output_path.read_text(encoding="utf-8"))


def _run_gradle_plugin_consumer(gradlew, repo_dir, version, consumer_dir):
    (consumer_dir / "settings.gradle.kts").write_text(
        gradle_plugin_consumer_settings_script(repo_dir),
        encoding="utf-8",
    )
    (consumer_dir / "build.gradle.kts").write_text(
        gradle_plugin_consumer_build_script(version),
        encoding="utf-8",
    )
    layout_dir = consumer_dir / "src/main/res/layout"
    layout_dir.mkdir(parents=True, exist_ok=True)
    (layout_dir / "sample_row.xml").write_text(SAMPLE_ROW_XML, encoding="utf-8")
    command = [
        str(Path(gradlew).resolve()),
        "--offline",
        "--no-daemon",
        "-Dorg.gradle.vfs.watch=false",
        "--console=plain",
        "--configuration-cache",
        "--warning-mode=fail",
        "-p",
        str(consumer_dir),
        "generateFactories",
    ]
    subprocess.run(command, check=True)
    return consumer_dir / "build/generated/parchment/com/example/generated/SampleRowFactory.java"


def verify_consumer_resolution(repo_dir, version, gradlew, repo_root):
    repo_path = Path(repo_dir).resolve()
    root_path = Path(repo_root).resolve()
    with tempfile.TemporaryDirectory(prefix="parchment-consumer-") as tmp:
        tmp_path = Path(tmp)
        for mode, builder in (
            ("gradle-metadata", metadata_consumer_build_script),
            ("pom-only", pom_consumer_build_script),
        ):
            consumer_dir = tmp_path / mode
            consumer_dir.mkdir()
            output_path = tmp_path / f"{mode}.json"
            manifest = _run_consumer(
                gradlew,
                mode,
                builder(repo_path, version, output_path),
                output_path,
                consumer_dir,
            )
            counts = verify_manifest(mode, manifest, repo_path, version, root_path)
            summary = ", ".join(
                f"{artifact} ({counts[module]} pages)" for module, artifact in MODULES
            )
            print(f"Verified offline {mode} consumer resolution for {version}: {summary}")
        plugin_dir = tmp_path / "gradle-plugin"
        plugin_dir.mkdir()
        generated = _run_gradle_plugin_consumer(gradlew, repo_path, version, plugin_dir)
        verify_generated_factory(generated)
        print(
            f"Verified offline gradle-plugin consumer resolution for {version}: "
            f"mobi.parchment.layout-compiler ({generated.name})"
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repo", type=Path, help="Staged local Maven repository directory")
    parser.add_argument("version", help="Staged artifact VERSION_NAME")
    parser.add_argument("--gradlew", type=Path, default=Path("./gradlew"))
    parser.add_argument("--repo-root", type=Path, default=Path("."))
    args = parser.parse_args()
    try:
        verify_consumer_resolution(args.repo, args.version, args.gradlew, args.repo_root)
    except (OSError, ValueError, json.JSONDecodeError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Offline consumer archive verification failed: {error}\n")
