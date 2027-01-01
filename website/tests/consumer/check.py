# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Install the documented examples into clean Android consumer projects."""

import argparse
import io
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from textwrap import indent
import zipfile

_HERE = Path(__file__).resolve().parent
if str(_HERE) not in sys.path:
    sys.path.insert(0, str(_HERE))

from fixtures import (
    COROUTINE_SAMPLES,
    NATIVE_SAMPLES,
    DEV_MAVEN_PLACEHOLDER,
    HERE,
    ROOT,
    fragments,
    guide_cases,
    load_manifest,
    preview_bridge_coordinate,
    put,
    tutorial,
)

PREVIEW_REPO_PLACEHOLDER = DEV_MAVEN_PLACEHOLDER


def blocks_from(source, language):
    return re.findall(rf"^```{re.escape(language)}\n(.*?)\n```$", source, re.M | re.S)


def blocks(page, language, track="stable"):
    return blocks_from(tutorial(track, page), language)


def aar_needs_annotation_stubs(repository, version, artifacts=None):
    if artifacts is None:
        artifacts = load_manifest()["artifacts"]
    group_path = Path(*artifacts["group"].split("."))
    core = artifacts["core"]
    aar = repository / group_path / core / version / f"{core}-{version}.aar"
    if not aar.is_file():
        return False
    with zipfile.ZipFile(aar) as bundle:
        jar_bytes = bundle.read("classes.jar")
    with zipfile.ZipFile(io.BytesIO(jar_bytes)) as classes:
        abstract_view = classes.read(
            "mobi/parchment/widget/adapterview/AbstractAdapterView.class"
        )
        viewport_state = (
            classes.read("mobi/parchment/widget/adapterview/ViewportState.class")
            if "mobi/parchment/widget/adapterview/ViewportState.class" in classes.namelist()
            else b""
        )
        return (
            b"Landroidx/annotation/RequiresApi;" in abstract_view
            or b"Landroidx/annotation/RestrictTo;" in viewport_state
        )


def local_maven_uri(repository):
    return repository.resolve(strict=True).as_uri()


def configure_repositories(settings, repository, preview, artifacts=None):
    if preview:
        if repository is None:
            raise ValueError("--preview requires --repository")
        if PREVIEW_REPO_PLACEHOLDER not in settings:
            raise ValueError(
                f"Expected {PREVIEW_REPO_PLACEHOLDER!r} placeholder in next/guides/start/ repositories block"
            )
        return settings.replace(PREVIEW_REPO_PLACEHOLDER, local_maven_uri(repository), 1)
    if repository:
        if artifacts is None:
            artifacts = load_manifest()["artifacts"]
        group = artifacts["group"]
        local = (
            'maven { url = uri("'
            + local_maven_uri(repository)
            + f'"); content {{ includeGroup("{group}") }} }}'
        )
        return settings.replace("repositories {", "repositories {\n        " + local, 1)
    return settings


def configure_preview(app, bridge, preview_guide, repository, manifest):
    artifacts = manifest["artifacts"]
    group = artifacts["group"]
    core_coord = f"{group}:{artifacts['core']}"
    bridge_coord = f"{group}:{artifacts['bridge']}"
    preview_blocks = blocks_from(preview_guide, "kotlin")
    if len(preview_blocks) < 2:
        raise ValueError("Expected settings and dependency Kotlin blocks in next/start.md")
    preview_settings, preview_app = preview_blocks[0], preview_blocks[1]
    if PREVIEW_REPO_PLACEHOLDER not in preview_settings:
        raise ValueError(
            f"Expected local repository URI placeholder {PREVIEW_REPO_PLACEHOLDER} in next/start.md settings block"
        )
    repo_uri = local_maven_uri(repository)
    configured_settings = preview_settings.replace(PREVIEW_REPO_PLACEHOLDER, repo_uri, 1)

    core_pattern = re.compile(rf'implementation\("({re.escape(core_coord)}:[^"]+)"\)')
    core_match = core_pattern.search(preview_app)
    if not core_match:
        raise ValueError(f"Missing preview core dependency for {core_coord} in next/start.md")
    preview_core = core_match[1]
    version = preview_core.rsplit(":", 1)[1]
    expected_local = manifest["next"]["localVersion"]
    if version != expected_local:
        raise ValueError(
            f"Preview core dependency version {version} does not match versions.json {expected_local}"
        )

    bridge_pattern = re.compile(rf"`({re.escape(bridge_coord)}:{re.escape(version)})`")
    bridge_match = bridge_pattern.search(preview_guide)
    if not bridge_match:
        raise ValueError(
            f"Missing preview bridge coordinate {bridge_coord}:{version} in next/start.md"
        )
    preview_bridge = bridge_match[1]

    if "\ndependencies {" not in app:
        raise ValueError("Expected dependencies block in stable/start.md")
    android, _ = app.split("\ndependencies {", 1)
    updated_app = android + "\n" + preview_app

    updated_bridge, bridge_count = re.subn(
        rf'{re.escape(bridge_coord)}:[^"]+', preview_bridge, bridge
    )
    if bridge_count != 1:
        raise ValueError(
            f"Expected one {bridge_coord} dependency in stable/bridge.md, updated {bridge_count}"
        )
    return configured_settings, updated_app, updated_bridge


def manifest_xml(launcher, activities):
    entries = [
        f"""        <activity
            android:name=".{launcher}"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>"""
    ]
    for activity in activities:
        if activity == launcher:
            continue
        entries.append(
            f'        <activity android:name=".{activity}" android:exported="false" />'
        )
    joined = "\n".join(entries)
    return f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application>
{joined}
    </application>
</manifest>"""


PREVIEW_MEDIA = (
    "CoverFlow",
    "Deck",
    "Cube",
    "CarouselM3",
    "TvBrowse",
)

PREVIEW_LAYOUTS = frozenset(
    {
        "motion_coverflow.xml",
        "motion_deck.xml",
        "motion_cube.xml",
        "motion_carousel_m3.xml",
        "motion_tv_browse.xml",
        "motion_tv_card.xml",
    }
)


def app_activities(preview):
    activities = [
        "MainActivity",
        "JavaMainActivity",
        "GridActivity",
        "JavaGridActivity",
        "PatternActivity",
        "JavaPatternActivity",
        "GuideFragments",
        "PreviewFragments",
    ]
    media = [
        "Depth",
        "Parallax",
        "Scenes",
        "Loop",
        "Snap",
        "Paging",
        "Mosaic",
        "Carousel",
        "Stretch",
        "Pinned",
    ]
    for item in media:
        activities.extend([item + "Activity", item + "JavaActivity"])
    if preview:
        for item in PREVIEW_MEDIA:
            activities.extend([item + "Activity", item + "JavaActivity"])
        activities.extend(
            [
                "NextGridActivity",
                "NextGridJavaActivity",
                "NextPatternActivity",
                "NextPatternJavaActivity",
            ]
        )
    return activities


def bridge_activities(_preview=False):
    return [
        "BridgeActivity",
        "JavaGalleryBridgeActivity",
        "PreviewBridgeActivity",
        "BridgeFragments",
    ]


def project(root, repository=None, preview=False, stable=None, blocks=None, meta=None):
    if preview and repository is None:
        raise ValueError("--preview requires --repository")
    manifest = load_manifest()
    artifacts = manifest["artifacts"]
    core_coord = f"{artifacts['group']}:{artifacts['core']}"
    bridge_coord = f"{artifacts['group']}:{artifacts['bridge']}"
    if stable is None or blocks is None or meta is None:
        loaded_stable, loaded_preview, loaded_meta = guide_cases()
        if stable is None:
            stable = loaded_stable
        if meta is None:
            meta = loaded_meta
        if blocks is None:
            blocks = loaded_preview if preview else loaded_stable

    if (
        meta["stable"]["version"] != manifest["stable"]["version"]
        or meta["next"]["version"] != manifest["next"]["localVersion"]
        or meta["artifacts"] != artifacts
    ):
        raise ValueError("Guide inventory metadata does not match website/versions.json")

    settings = configure_repositories(
        blocks.declaration("repositories"), repository, preview, artifacts=artifacts
    )
    extra = """
dependencyResolutionManagement {
    versionCatalogs { create("ui") { from(files("gradle/compose.versions.toml")) } }
}
include(":compose")"""
    if preview:
        extra += '\ninclude(":compose-native", ":coroutines")'
    if preview:
        stable_core = stable.declaration("core")
        if "\ndependencies {" not in stable_core:
            raise ValueError("Expected dependencies block in stable/start.md")
        android, _ = stable_core.split("\ndependencies {", 1)
        version = manifest["next"]["localVersion"]
        next_core = blocks.declaration("core")
        expected_core = f'implementation("{core_coord}:{version}")'
        if expected_core not in next_core:
            raise ValueError(f"Expected {expected_core} in next/guides/start/ core block")
        app = android + "\n" + next_core
        bridge_coordinate = preview_bridge_coordinate(version, artifacts=artifacts)
        bridge = (
            f'dependencies {{\n    implementation("{bridge_coordinate}")\n'
            f"    implementation(libs.paging.runtime)\n}}\n"
            + blocks.declaration("espresso")
        )
        needs_annotation_stubs = aar_needs_annotation_stubs(repository, version, artifacts)
    else:
        stable_version = manifest["stable"]["version"]
        app = blocks.declaration("core")
        if "\ndependencies {" not in app:
            raise ValueError("Expected dependencies block in stable/start.md")
        android, _ = app.split("\ndependencies {", 1)
        expected_core = f'implementation("{core_coord}:{stable_version}")'
        if expected_core not in app:
            raise ValueError(f"Expected {expected_core} in guides/start/ core block")
        bridge_decl = blocks.declaration("bridge")
        expected_bridge = f'implementation("{bridge_coord}:{stable_version}")'
        if expected_bridge not in bridge_decl:
            raise ValueError(f"Expected {expected_bridge} in guides/bridge/ bridge block")
        bridge = (
            bridge_decl
            + "\ndependencies {\n    implementation(libs.paging.runtime)\n}\n"
            + blocks.declaration("espresso")
        )
        # Published 3.0.0+ AARs omit compileOnly androidx.annotation references from public APIs;
        # only inject stubs when an explicit local repository supplies a pre-hygiene AAR.
        needs_annotation_stubs = (
            aar_needs_annotation_stubs(repository, stable_version, artifacts)
            if repository is not None
            else False
        )

    put(
        root / "settings.gradle.kts",
        f"""pluginManagement {{
    repositories {{ google(); mavenCentral(); gradlePluginPortal() }}
}}
{settings}
rootProject.name = "parchment-guide-checks"
include(":app", ":bridge"){extra}""",
    )
    put(root / "gradle.properties", "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2g")
    (root / "gradle").mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", root / "gradle")

    for name, instructions, launcher, activities in (
        ("app", app, "MainActivity", app_activities(preview)),
        ("bridge", android + "\n" + bridge, "BridgeActivity", bridge_activities(preview)),
    ):
        module = root / name
        # Immutable 2.4.0 and pre-hygiene 0ef32355 AARs retain compileOnly androidx.annotation
        # classfile metadata; supply compileOnly stubs only for those AARs so -Xlint:all -Werror
        # stays strictly enabled everywhere, and omit them automatically for clean post-hygiene AARs.
        annotation_stub = (
            "    compileOnly(libs.androidx.annotation)\n"
            if name == "app" and needs_annotation_stubs
            else ""
        )
        put(
            module / "build.gradle.kts",
            f"""plugins {{ alias(libs.plugins.android.application) }}
{instructions}
android {{
    namespace = "com.example.coast"
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
    buildTypes.getByName("release") {{
        isMinifyEnabled = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }}
    testOptions.unitTests.isIncludeAndroidResources = true
}}
kotlin {{
    compilerOptions {{
        allWarningsAsErrors.set(true)
    }}
}}
dependencies {{
{annotation_stub}    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}}
tasks.withType<JavaCompile>().configureEach {{
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}}
tasks.withType<Test>().configureEach {{
    maxParallelForks = 1
    testLogging {{
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }}
}}""",
        )
        put(module / "src/main/AndroidManifest.xml", manifest_xml(launcher, activities))


def grid_activity(example, language, screen, body, imports):
    before, _ = example.split("        setContentView(R.layout.coast)")
    separator = ";" if language == "java" else ""
    header = "\n".join(f"import {item}{separator}" for item in imports)
    before = before.replace("MainActivity", screen).replace(
        "import mobi.parchment.widget.adapterview.listview.ListView" + separator, header
    )
    return before + indent(body, "        ") + "\n    }\n}"


def rewrite_next_grid_layouts(source, layouts):
    rewritten = source
    for old_name, new_name in layouts:
        token = f"R.layout.{old_name}"
        if token not in rewritten:
            raise ValueError(f"Expected {token} in website/src/content/next/grid.md example")
        rewritten = rewritten.replace(token, f"R.layout.{new_name}")
    return rewritten


def copy_test(root, module, name):
    relative = Path(module) / "src/test/java/com/example/coast" / name
    (root / relative).parent.mkdir(parents=True, exist_ok=True)
    shutil.copy(HERE / relative, root / relative)


def next_lab_examples(root):
    """Compile the exact raw files imported by the Next lab code panels."""
    snippets = HERE.parents[1] / "src/data/lab-snippets"
    for pattern, target in (
        ("java/*.java", "app/src/main/java/com/example/labs"),
        ("kotlin/*.kt", "compose-native/src/main/java/com/example/labs"),
        ("res/layout/*.xml", "app/src/main/res/layout"),
    ):
        sources = sorted(snippets.glob(pattern))
        if not sources:
            raise ValueError(f"Missing Next lab examples for {pattern}")
        destination = root / target
        destination.mkdir(parents=True, exist_ok=True)
        for source in sources:
            if (destination / source.name).exists():
                raise ValueError(f"Duplicate lab example {source.name}")
            shutil.copyfile(source, destination / source.name)


def motion_examples(root, preview=False, blocks=None):
    if preview and blocks is None:
        _, blocks, _ = guide_cases()
    source = HERE.parents[1] / "recipes"
    kotlin = source / "com/example/coast"
    app = root / "app/src"
    package = app / "main/java/com/example/coast"
    media = [
        "Depth",
        "Parallax",
        "Scenes",
        "Loop",
        "Snap",
        "Paging",
        "Mosaic",
        "Carousel",
        "Stretch",
        "Pinned",
    ]
    for item in media:
        shutil.copy(kotlin / f"{item}Activity.kt", package)
        shutil.copy(source / f"{item}JavaActivity.java", package)
    if preview:
        for item in PREVIEW_MEDIA:
            shutil.copy(kotlin / f"{item}Activity.kt", package)
            shutil.copy(source / f"{item}JavaActivity.java", package)
    for layout in source.glob("*.xml"):
        if not preview and layout.name in PREVIEW_LAYOUTS:
            continue
        shutil.copy(layout, app / "main/res/layout" / layout.name)
    copy_test(root, "app", "MotionTest.kt")
    copy_test(root, "app", "PreviewMotionTest.kt")
    copy_test(root, "bridge", "PreviewBridgeTest.kt")
    if preview:
        for name, block_key in (
            ("next_place", "place"),
            ("next_coast_grid", "coast_grid"),
            ("next_coast_pattern", "coast_pattern"),
        ):
            put(app / f"main/res/layout/{name}.xml", blocks.example(block_key, "xml"))
        grid_layouts = (("coast_grid", "next_coast_grid"), ("place", "next_place"))
        pattern_layouts = (("coast_pattern", "next_coast_pattern"), ("place", "next_place"))
        put(
            package / "NextGridActivity.kt",
            rewrite_next_grid_layouts(blocks.example("next_grid_kotlin", "kotlin"), grid_layouts),
        )
        put(
            package / "NextPatternActivity.kt",
            rewrite_next_grid_layouts(
                blocks.example("next_pattern_kotlin", "kotlin"), pattern_layouts
            ),
        )
        put(
            package / "NextGridJavaActivity.java",
            rewrite_next_grid_layouts(blocks.example("next_grid_java", "java"), grid_layouts),
        )
        put(
            package / "NextPatternJavaActivity.java",
            rewrite_next_grid_layouts(blocks.example("next_pattern_java", "java"), pattern_layouts),
        )
        next_lab_examples(root)
        copy_test(root, "app", "NextGridTest.kt")
        copy_test(root, "bridge", "NextBridgeTest.kt")


def bridge_host_activities(bridge, preview):
    package = bridge / "java/com/example/coast"
    put(
        package / "BridgeActivity.kt",
        """// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import androidx.recyclerview.widget.RecyclerView
import installGallery

class BridgeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.gallery)
        val gallery = findViewById<RecyclerView>(R.id.gallery)
        installGallery(gallery)
    }
}""",
    )
    put(
        package / "JavaGalleryBridgeActivity.kt",
        """// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import GalleryLayout
import android.app.Activity
import android.os.Bundle
import androidx.recyclerview.widget.RecyclerView

class JavaGalleryBridgeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.gallery)
        val gallery = findViewById<RecyclerView>(R.id.gallery)
        GalleryLayout.install(gallery)
    }
}""",
    )
    put(
        bridge / "res/layout/preview_parallax.xml",
        """<mobi.parchment.widget.adapterview.RecyclerParallaxView
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/parallax_stage"
    android:layout_width="match_parent"
    android:layout_height="match_parent" />""",
    )
    install_import = "" if preview else "import GalleryLayout\n"
    install_body = (
        "        NextBridgeManager.configure(gallery, SimpleAdapter())"
        if preview
        else "        GalleryLayout.install(gallery)\n        gallery.adapter = SimpleAdapter()"
    )
    put(
        package / "PreviewBridgeActivity.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

{install_import}import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import mobi.parchment.widget.adapterview.RecyclerParallaxView

class PreviewBridgeActivity : Activity() {{
    override fun onCreate(savedInstanceState: Bundle?) {{
        super.onCreate(savedInstanceState)
        setContentView(R.layout.preview_parallax)
        val stage = findViewById<RecyclerParallaxView>(R.id.parallax_stage)
        val gallery = RecyclerView(this)
{install_body}
        stage.setPlanes(null, gallery)
    }}

    private class SimpleAdapter : RecyclerView.Adapter<SimpleHolder>() {{
        override fun getItemCount(): Int = 3

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SimpleHolder =
            SimpleHolder(TextView(parent.context))

        override fun onBindViewHolder(holder: SimpleHolder, position: Int) {{
            holder.label.text = "Tile $position"
        }}
    }}

    private class SimpleHolder(val label: TextView) : RecyclerView.ViewHolder(label)
}}""",
    )


def verify_viewport_examples(package, blocks):
    # Run the working-tree recipes on both artifacts before either guide pin advances.
    usage = (ROOT / "docs/USAGE.md").read_text(encoding="utf-8")
    section, = re.findall(r"^## Independent viewport observers\n(.*?)(?=^## )", usage, re.M | re.S)
    for language, filename, padding in (
        ("kotlin", "GuideTest.kt", "        "),
        ("java", "JavaViewportReader.java", "    "),
    ):
        recipe, = blocks_from(section, language)
        staged = (package / filename).read_text(encoding="utf-8")
        if indent(recipe, padding) not in staged:
            raise ValueError(f"Viewport recipe differs from staged {filename}")
        key = f"viewport_{language}"
        if key in blocks.blocks and blocks.fragment(key, language) != recipe:
            raise ValueError(f"Versioned viewport recipe differs from staged {filename}")


def examples(root, preview=False, stable=None, blocks=None):
    if stable is None or blocks is None:
        loaded_stable, loaded_preview, _ = guide_cases()
        if stable is None:
            stable = loaded_stable
        if blocks is None:
            blocks = loaded_preview if preview else stable
    app = root / "app/src/main"
    bridge = root / "bridge/src/main"
    package = app / "java/com/example/coast"
    stable_grid = stable if preview else blocks
    put(app / "res/layout/coast.xml", stable_grid.example("coast", "xml"))
    put(bridge / "res/layout/gallery.xml", stable_grid.example("gallery", "xml"))
    for name in ("place", "coast_grid", "coast_pattern"):
        put(app / f"res/layout/{name}.xml", stable_grid.example(name, "xml"))
    for language, extension, prefix in (("java", "java", "Java"), ("kotlin", "kt", "")):
        example = stable_grid.example(language + "_activity", language)
        fixed = stable_grid.fragment("fixed_" + language, language)
        mosaic = stable_grid.fragment("pattern_" + language, language)
        put(
            package / f"{prefix}MainActivity.{extension}",
            example.replace("MainActivity", prefix + "MainActivity"),
        )
        base = "mobi.parchment.widget.adapterview."
        imports = [
            base + "gridpatternview.GridPatternView",
            base + "gridpatternview.GridPatternItemDefinition",
        ]
        if language == "java":
            imports.append("java.util.Arrays")
        for screen, body, names in (
            ("Grid", fixed, [base + "gridview.GridView"]),
            ("Pattern", mosaic, imports),
        ):
            name = prefix + screen + "Activity"
            put(
                package / f"{name}.{extension}",
                grid_activity(example, language, name, body, names),
            )
        put(
            bridge / f"java/GalleryLayout.{extension}",
            stable_grid.example(language + "_setup", language),
        )
    bridge_host_activities(bridge, preview)
    tasks = [stable_grid.fragment(key, "kotlin") for key in ("tasks", "editable", "snapshot")]
    put(
        package / "Tasks.kt",
        "// SPDX-License-Identifier: Apache-2.0\n"
        "// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.\n\n"
        "package com.example.coast\n\n"
        + "\n\n".join(tasks),
    )
    copy_test(root, "app", "GuideTest.kt")
    copy_test(root, "app", "JavaViewportReader.java")
    verify_viewport_examples(root / "app/src/test/java/com/example/coast", blocks)
    copy_test(root, "bridge", "BridgeTest.kt")


def verify_r8_mapping(mapping_text, kept_exact, retained_any, module_name):
    normalized = mapping_text.replace("\r\n", "\n")
    for symbol in kept_exact:
        pattern = rf"^{re.escape(symbol)} -> {re.escape(symbol)}:$"
        if not re.search(pattern, normalized, re.MULTILINE):
            raise ValueError(
                f"R8 failed to keep {symbol} un-obfuscated in :{module_name} mapping.txt"
            )
    for symbol in retained_any:
        pattern = rf"^{re.escape(symbol)} -> [^\s:]+:$"
        if not re.search(pattern, normalized, re.MULTILINE):
            raise ValueError(
                f"R8 stripped expected class {symbol} from :{module_name} mapping.txt"
            )


def verify_release_outputs(root, preview):
    app_kept = [
        "com.example.coast.MainActivity",
        "com.example.coast.JavaMainActivity",
        "com.example.coast.GridActivity",
        "com.example.coast.PatternActivity",
        "com.example.coast.DepthActivity",
        "com.example.coast.MosaicActivity",
        "com.example.coast.CarouselActivity",
        "com.example.coast.PinnedActivity",
        "mobi.parchment.widget.adapterview.listview.ListView",
        "mobi.parchment.widget.adapterview.gridview.GridView",
        "mobi.parchment.widget.adapterview.gridpatternview.GridPatternView",
        "mobi.parchment.widget.adapterview.ParallaxView",
        "mobi.parchment.widget.adapterview.MaskedCarouselView",
    ]
    if preview:
        app_kept.extend(
            [
                "com.example.coast.CoverFlowActivity",
                "com.example.coast.DeckActivity",
                "com.example.coast.CubeActivity",
                "com.example.coast.CarouselM3Activity",
                "com.example.coast.TvBrowseActivity",
                "com.example.coast.NextGridActivity",
                "com.example.coast.NextPatternActivity",
                "mobi.parchment.widget.adapterview.CarouselIndicatorView",
            ]
        )
    app_mapping = (root / "app/build/outputs/mapping/release/mapping.txt").read_text(encoding="utf-8")
    verify_r8_mapping(app_mapping, app_kept, [], "app")

    bridge_kept = [
        "com.example.coast.BridgeActivity",
        "com.example.coast.JavaGalleryBridgeActivity",
        "com.example.coast.PreviewBridgeActivity",
        "com.example.coast.BridgeFragments",
        "mobi.parchment.widget.adapterview.RecyclerParallaxView",
    ]
    bridge_retained = [
        "mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager",
        "mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper",
    ]
    bridge_mapping = (root / "bridge/build/outputs/mapping/release/mapping.txt").read_text(
        encoding="utf-8"
    )
    verify_r8_mapping(bridge_mapping, bridge_kept, bridge_retained, "bridge")

    aar = root / "compose/build/outputs/aar/compose-release.aar"
    if not aar.is_file():
        raise ValueError(f"Expected release AAR {aar} from :compose:assembleRelease")
    with zipfile.ZipFile(aar) as bundle:
        classes_bytes = bundle.read("classes.jar")
    with zipfile.ZipFile(io.BytesIO(classes_bytes)) as classes:
        names = set(classes.namelist())
    for entry in (
        "mobi/parchment/compose/PrintShelfKt.class",
        "mobi/parchment/compose/ParchmentShelfKt.class",
    ):
        if entry not in names:
            raise ValueError(f"Missing compiled Compose class {entry} in {aar}")

    if preview:
        native_aar = root / "compose-native/build/outputs/aar/compose-native-release.aar"
        if not native_aar.is_file():
            raise ValueError(
                f"Expected release AAR {native_aar} from :compose-native:assembleRelease"
            )
        with zipfile.ZipFile(native_aar) as bundle:
            native_classes_bytes = bundle.read("classes.jar")
        with zipfile.ZipFile(io.BytesIO(native_classes_bytes)) as classes:
            native_names = set(classes.namelist())
        lab_sources = HERE.parents[1] / "src/data/lab-snippets/kotlin"
        for entry in (
            *(f"com/example/coast/lazy/{stem}Kt.class" for stem in NATIVE_SAMPLES.values()),
            *(f"com/example/labs/{source.stem}Kt.class" for source in lab_sources.glob("*.kt")),
            "com/example/coast/lazy/NativeTutorialSamplesKt.class",
            "mobi/parchment/compose/lazy/LazyParchmentPatternKt.class",
        ):
            if entry not in native_names:
                raise ValueError(f"Missing compiled Compose Native class {entry} in {native_aar}")

        coroutines_aar = root / "coroutines/build/outputs/aar/coroutines-release.aar"
        if not coroutines_aar.is_file():
            raise ValueError(
                f"Expected release AAR {coroutines_aar} from :coroutines:assembleRelease"
            )
        with zipfile.ZipFile(coroutines_aar) as bundle:
            coroutines_classes_bytes = bundle.read("classes.jar")
        with zipfile.ZipFile(io.BytesIO(coroutines_classes_bytes)) as classes:
            coroutines_names = set(classes.namelist())
        for entry in (
            *(f"com/example/coast/coroutines/{stem}Kt.class" for stem in COROUTINE_SAMPLES.values()),
            "mobi/parchment/coroutines/ViewportFlowKt.class",
        ):
            if entry not in coroutines_names:
                raise ValueError(
                    f"Missing compiled Coroutines class {entry} in {coroutines_aar}"
                )


def gradle_command(root, *, preview=False, offline=False, os_name=None, repo_root=ROOT):
    platform_name = os.name if os_name is None else os_name
    if platform_name == "nt":
        prefix = [repo_root / "gradlew.bat"]
    else:
        prefix = ["bash", str(repo_root / "scripts/gradle-with-maven-retry.sh")]
    command = [
        *prefix,
        "--no-daemon",
        "--max-workers=2",
        "-p",
        root,
        "assembleDebug",
        "testDebugUnitTest",
        ":app:assembleRelease",
        ":bridge:assembleRelease",
        ":bridge:compileDebugAndroidTestJavaWithJavac",
        ":compose:assembleRelease",
    ]
    if preview:
        command.extend([":compose-native:assembleRelease", ":coroutines:assembleRelease"])
    if offline:
        command.append("--offline")
    return command


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", type=Path, help="Local Maven repository of published artifacts")
    parser.add_argument("--preview", action="store_true", help="Check the staged preview instead")
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
    args = parser.parse_args()
    if args.preview and not args.repository:
        parser.error("--preview requires --repository")
    with tempfile.TemporaryDirectory(prefix="parchment-guides-") as directory:
        root = Path(directory)
        stable, preview, meta = guide_cases()
        active = preview if args.preview else stable
        project(
            root,
            repository=args.repository,
            preview=args.preview,
            stable=stable,
            blocks=active,
            meta=meta,
        )
        examples(root, preview=args.preview, stable=stable, blocks=active)
        motion_examples(root, preview=args.preview, blocks=active)
        fragments(root, active, args.preview, meta)
        active.check()
        command = gradle_command(root, preview=args.preview, offline=args.offline)
        subprocess.run(command, cwd=root, check=True)
        verify_release_outputs(root, args.preview)


if __name__ == "__main__":
    main()
