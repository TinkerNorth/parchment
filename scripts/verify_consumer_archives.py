"""Verify offline Gradle resolution of staged Maven sources and Javadoc archives."""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZipFile


def _bootstrap_parchment_verify():
    if "parchment_verify" in sys.modules:
        return
    try:
        import parchment_verify  # noqa: F401
        return
    except ModuleNotFoundError:
        pass
    pkg_dir = Path(__file__).resolve().parent / "parchment_verify"
    spec = importlib.util.spec_from_file_location(
        "parchment_verify",
        pkg_dir / "__init__.py",
        submodule_search_locations=[str(pkg_dir)],
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load parchment_verify from {pkg_dir}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["parchment_verify"] = mod
    spec.loader.exec_module(mod)


_bootstrap_parchment_verify()

from check_bom_artifact import check_bom_directory  # noqa: E402
from check_maven_archives import check_resolved_archives  # noqa: E402
from parchment_verify import manifest as _MANIFEST  # noqa: E402
from parchment_verify.archives import sha256_file as _sha256  # noqa: E402
from parchment_verify.gradle_runner import (  # noqa: E402
    find_android_jar as _find_android_jar,
    find_javac as _shared_find_javac,
    read_kotlin_versions,
    read_sdk_dir_from_local_properties as _read_sdk_dir_from_local_properties,
)
_PLUGIN_MARKER = _MANIFEST.default_plugin_artifact().marker
MAVEN_GROUP_ID = _MANIFEST.MAVEN_GROUP_ID
LAYOUT_COMPILER_PLUGIN_ID = _PLUGIN_MARKER.plugin_id
BINARY_ARTIFACTS = tuple(spec for spec in _MANIFEST.ALL_ARTIFACTS if spec.packaging != "pom")
MODULES = tuple((spec.module, spec.artifact_id) for spec in _MANIFEST.ALL_ARTIFACTS)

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
    artifacts_kt = ", ".join(_kotlin_string(spec.artifact_id) for spec in BINARY_ARTIFACTS)
    javadoc_variants_kt = ", ".join(
        f"{_kotlin_string(spec.artifact_id)} to {_kotlin_string(spec.javadoc_variant)}"
        for spec in BINARY_ARTIFACTS
    )
    return f"""import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.DocsType
import org.gradle.api.attributes.Usage

repositories {{
    maven {{
        url = uri({_kotlin_string(repo_uri)})
        metadataSources {{ gradleMetadata() }}
    }}
}}

val artifacts = listOf({artifacts_kt})
val javadocVariants = mapOf({javadoc_variants_kt})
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
        dependencies.add(project.dependencies.create("{MAVEN_GROUP_ID}:$artifact:$versionName"))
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
                    val expectedVariant = javadocVariants.getValue(artifact)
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
    artifacts_kt = ", ".join(_kotlin_string(spec.artifact_id) for spec in BINARY_ARTIFACTS)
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

val artifacts = listOf({artifacts_kt})
val versionName = {version_str}

{_kotlin_json_helper()}

tasks.register("resolveCompanionArchives") {{
    doLast {{
        val lines = mutableListOf<String>()
        lines.add("{{")
        artifacts.forEachIndexed {{ idx, artifact ->
            val result = dependencies.createArtifactResolutionQuery()
                .forModule("{MAVEN_GROUP_ID}", artifact, versionName)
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
    id("{LAYOUT_COMPILER_PLUGIN_ID}") version {version_str}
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


_PACKAGE_RE = re.compile(r"^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)\s*;", re.MULTILINE)
_R_IMPORT_RE = re.compile(r"^\s*import\s+([A-Za-z_][A-Za-z0-9_.]*)\.R\s*;", re.MULTILINE)
_R_REF_RE = re.compile(r"\bR\.(id|layout|string|dimen|color|drawable|style|attr)\.([A-Za-z_][A-Za-z0-9_]*)\b")


def _find_javac(javac_executable=None):
    try:
        return _shared_find_javac(javac_executable)
    except ValueError as error:
        raise ValueError(f"gradle-plugin: {error}") from error


def _write_java_source(src_root, rel_path, content):
    target = src_root / rel_path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    return target


def _write_android_compile_stubs(src_root):
    stubs = {
        "android/content/Context.java": "package android.content;\npublic class Context {}\n",
        "android/view/View.java": (
            "package android.view;\n"
            "import android.content.Context;\n"
            "public class View {\n"
            "    public View(final Context context) {}\n"
            "    public void setId(final int id) {}\n"
            "    public void setLayoutParams(final ViewGroup.LayoutParams params) {}\n"
            "}\n"
        ),
        "android/view/ViewGroup.java": (
            "package android.view;\n"
            "import android.content.Context;\n"
            "public class ViewGroup extends View {\n"
            "    public static class LayoutParams {\n"
            "        public static final int MATCH_PARENT = -1;\n"
            "        public static final int WRAP_CONTENT = -2;\n"
            "        public LayoutParams(final int width, final int height) {}\n"
            "    }\n"
            "    public ViewGroup(final Context context) { super(context); }\n"
            "    public void addView(final View child, final LayoutParams params) {}\n"
            "}\n"
        ),
        "android/widget/LinearLayout.java": (
            "package android.widget;\n"
            "import android.content.Context;\n"
            "import android.view.ViewGroup;\n"
            "public class LinearLayout extends ViewGroup {\n"
            "    public static final int HORIZONTAL = 0;\n"
            "    public static final int VERTICAL = 1;\n"
            "    public static class LayoutParams extends ViewGroup.LayoutParams {\n"
            "        public LayoutParams(final int width, final int height) { super(width, height); }\n"
            "    }\n"
            "    public LinearLayout(final Context context) { super(context); }\n"
            "    public void setOrientation(final int orientation) {}\n"
            "}\n"
        ),
        "android/widget/FrameLayout.java": (
            "package android.widget;\n"
            "import android.content.Context;\n"
            "import android.view.ViewGroup;\n"
            "public class FrameLayout extends ViewGroup {\n"
            "    public static class LayoutParams extends ViewGroup.LayoutParams {\n"
            "        public LayoutParams(final int width, final int height) { super(width, height); }\n"
            "    }\n"
            "    public FrameLayout(final Context context) { super(context); }\n"
            "}\n"
        ),
        "android/widget/RelativeLayout.java": (
            "package android.widget;\n"
            "import android.content.Context;\n"
            "import android.view.ViewGroup;\n"
            "public class RelativeLayout extends ViewGroup {\n"
            "    public static class LayoutParams extends ViewGroup.LayoutParams {\n"
            "        public LayoutParams(final int width, final int height) { super(width, height); }\n"
            "    }\n"
            "    public RelativeLayout(final Context context) { super(context); }\n"
            "}\n"
        ),
        "android/widget/TextView.java": (
            "package android.widget;\n"
            "import android.content.Context;\n"
            "import android.view.View;\n"
            "public class TextView extends View {\n"
            "    public TextView(final Context context) { super(context); }\n"
            "}\n"
        ),
    }
    return [_write_java_source(src_root, rel, body) for rel, body in sorted(stubs.items())]


def _write_minimal_r_java(src_root, source_text):
    r_import = _R_IMPORT_RE.search(source_text)
    r_package = r_import.group(1) if r_import else "com.example"
    grouped = {}
    for kind, field_name in _R_REF_RE.findall(source_text):
        grouped.setdefault(kind, set()).add(field_name)
    if not grouped:
        grouped["id"] = {"title"}

    lines = [f"package {r_package};", "public final class R {"]
    next_id = 0x7F010001
    for kind in sorted(grouped):
        lines.append(f"    public static final class {kind} {{")
        for field_name in sorted(grouped[kind]):
            lines.append(f"        public static final int {field_name} = 0x{next_id:08x};")
            next_id += 1
        lines.append("    }")
    lines.append("}")
    rel_path = f"{r_package.replace('.', '/')}/R.java"
    return _write_java_source(src_root, rel_path, "\n".join(lines) + "\n")


def compile_generated_factory(
    generated_path,
    core_aar_path,
    *,
    javac_executable=None,
    android_jar=None,
    repo_root=None,
):
    gen_path = Path(generated_path)
    if not gen_path.is_file() or gen_path.stat().st_size == 0:
        raise ValueError(f"gradle-plugin: missing generated factory at {gen_path}")
    aar_path = Path(core_aar_path)
    if not aar_path.is_file() or aar_path.stat().st_size == 0:
        raise ValueError(f"gradle-plugin: missing core AAR at {aar_path}")

    source_text = gen_path.read_text(encoding="utf-8")
    pkg_match = _PACKAGE_RE.search(source_text)
    if pkg_match is None:
        raise ValueError(f"gradle-plugin: generated {gen_path.name} is missing a package declaration")
    package_rel = pkg_match.group(1).replace(".", "/")

    javac = _find_javac(javac_executable)
    sdk_jar = Path(android_jar) if android_jar is not None else _find_android_jar(repo_root=repo_root)
    if sdk_jar is not None and not sdk_jar.is_file():
        raise ValueError(f"gradle-plugin: android.jar not found at {sdk_jar}")

    with tempfile.TemporaryDirectory(prefix="parchment-factory-javac-") as tmp:
        tmp_path = Path(tmp)
        classes_jar = tmp_path / "classes.jar"
        try:
            with ZipFile(aar_path) as aar:
                if "classes.jar" not in aar.namelist():
                    raise ValueError(f"gradle-plugin: core AAR {aar_path.name} is missing classes.jar")
                classes_jar.write_bytes(aar.read("classes.jar"))
        except BadZipFile as error:
            raise ValueError(f"gradle-plugin: core AAR {aar_path.name} is not a valid zip archive") from error

        src_root = tmp_path / "src"
        classes_out = tmp_path / "out"
        classes_out.mkdir()

        java_sources = [
            _write_java_source(src_root, f"{package_rel}/{gen_path.name}", source_text),
            _write_minimal_r_java(src_root, source_text),
        ]
        classpath_entries = [str(classes_jar)]
        if sdk_jar is not None:
            classpath_entries.append(str(sdk_jar))
        else:
            java_sources.extend(_write_android_compile_stubs(src_root))

        command = [
            javac,
            "--release",
            "17",
            "-Xlint:all",
            "-Werror",
            "-proc:none",
            "-cp",
            os.pathsep.join(classpath_entries),
            "-d",
            str(classes_out),
            *(str(src) for src in sorted(java_sources)),
        ]
        proc = subprocess.run(command, capture_output=True, text=True)
        if proc.returncode != 0:
            diagnostics = (proc.stderr or proc.stdout or "").strip()
            raise ValueError(
                f"gradle-plugin: javac failed compiling {gen_path.name} against {aar_path.name}:\n{diagnostics}"
            )

        expected_rel_class = f"{package_rel}/{gen_path.stem}.class"
        compiled_class = classes_out / expected_rel_class
        if not compiled_class.is_file() or compiled_class.read_bytes()[:4] != b"\xca\xfe\xba\xbe":
            raise ValueError(
                f"gradle-plugin: javac did not emit valid bytecode at {expected_rel_class}"
            )
        return expected_rel_class


def verify_manifest(mode, manifest, repo_dir, version, repo_root, archive_checker=check_resolved_archives):
    counts = {}
    for spec in BINARY_ARTIFACTS:
        module = spec.module
        artifact = spec.artifact_id
        entry = manifest.get(artifact)
        if not isinstance(entry, dict):
            raise ValueError(f"{mode}: missing resolved entry for {artifact}")
        staged_prefix = spec.staged_prefix(Path(repo_dir), version)
        staged_dir = staged_prefix.parent
        staged_primary = Path(f"{staged_prefix}{spec.primary_suffix}")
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


def copy_imported_bom(gradle_home: Path, destination: Path, version: str, digest: str) -> None:
    """Expose only the exact platform POM imported by our published Kotlin POMs."""
    cache = gradle_home / "caches/modules-2/files-2.1/androidx.compose/compose-bom" / version
    name = f"compose-bom-{version}.pom"
    for candidate in sorted(cache.glob(f"*/{name}")):
        if _sha256(candidate) == digest:
            target = destination / "androidx/compose/compose-bom" / version / name
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(candidate, target)
            return
    raise ValueError(f"Missing verified androidx.compose:compose-bom:{version} POM in {cache}")


def prepare_pom_repository(repo: Path, version: str, root: Path, destination: Path) -> None:
    # Maven parses dependencyManagement imports even for non-transitive documentation
    # queries. Keep Gradle metadata and other cached Parchment versions out of this test.
    bom_version = read_kotlin_versions(root)["composeBom"]
    pin = (root / "checks/consumers/compose-bom.sha256").read_text(encoding="utf-8").split()
    if len(pin) != 2 or pin[1] != f"compose-bom-{bom_version}.pom":
        raise ValueError(f"Review the offline POM pin for androidx.compose:compose-bom:{bom_version}")
    home = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    copy_imported_bom(home, destination, bom_version, pin[0])
    for spec in BINARY_ARTIFACTS:
        prefix = spec.staged_prefix(repo, version)
        target = spec.staged_prefix(destination, version)
        target.parent.mkdir(parents=True, exist_ok=True)
        for suffix in spec.all_suffixes:
            if suffix != ".module":
                shutil.copyfile(f"{prefix}{suffix}", f"{target}{suffix}")


def verify_kotlin_publications(repo, version):
    from verify_compose_consumer import verify_compose_metadata, verify_coroutines_metadata
    from verify_compose_native_consumer import verify_compose_native_metadata

    for module, verify in (
        ("compose", verify_compose_metadata),
        ("compose-native", verify_compose_native_metadata),
        ("coroutines", verify_coroutines_metadata),
    ):
        spec = _MANIFEST.all_artifact_for_module(module)
        verify(Path(f"{spec.staged_prefix(repo, version)}{spec.primary_suffix}"), version)


def verify_consumer_resolution(repo_dir, version, gradlew, repo_root):
    repo_path = Path(repo_dir).resolve()
    root_path = Path(repo_root).resolve()
    check_bom_directory(_MANIFEST.BOM_ARTIFACT.staged_prefix(repo_path, version).parent, version)
    verify_kotlin_publications(repo_path, version)
    with tempfile.TemporaryDirectory(prefix="parchment-consumer-") as tmp:
        tmp_path = Path(tmp)
        pom_repo = tmp_path / "pom-repository"
        prepare_pom_repository(repo_path, version, root_path, pom_repo)
        for mode, builder, repository in (
            ("gradle-metadata", metadata_consumer_build_script, repo_path),
            ("pom-only", pom_consumer_build_script, pom_repo),
        ):
            consumer_dir = tmp_path / mode
            consumer_dir.mkdir()
            output_path = tmp_path / f"{mode}.json"
            manifest = _run_consumer(
                gradlew,
                mode,
                builder(repository, version, output_path),
                output_path,
                consumer_dir,
            )
            counts = verify_manifest(mode, manifest, repo_path, version, root_path)
            summary = ", ".join(
                f"{spec.artifact_id} ({counts[spec.module]} pages)" for spec in BINARY_ARTIFACTS
            )
            print(f"Verified offline {mode} consumer resolution for {version}: {summary}")
        plugin_dir = tmp_path / "gradle-plugin"
        plugin_dir.mkdir()
        generated = _run_gradle_plugin_consumer(gradlew, repo_path, version, plugin_dir)
        verify_generated_factory(generated)
        core_aar = (
            repo_path / "mobi" / "parchment" / "parchment" / version / f"parchment-{version}.aar"
        )
        compile_generated_factory(generated, core_aar, repo_root=root_path)
        print(
            f"Verified offline gradle-plugin consumer resolution for {version}: "
            f"{LAYOUT_COMPILER_PLUGIN_ID} ({generated.name})"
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
