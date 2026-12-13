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
import tempfile
from textwrap import indent
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
CONTENT = HERE.parents[1] / "src/content"
GUIDES = CONTENT / "stable"
NEXT_GUIDES = CONTENT / "next"


def blocks(page, language, directory=GUIDES):
    source = (directory / f"{page}.md").read_text(encoding="utf-8")
    return re.findall(rf"^```{language}\n(.*?)\n```$", source, re.M | re.S)


def put(file, content):
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(content + "\n", encoding="utf-8")


def aar_needs_annotation_stubs(repository, version):
    aar = repository / "mobi/parchment/parchment" / version / f"parchment-{version}.aar"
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


def project(root, repository, preview=False):
    settings, app, _ = blocks("start", "kotlin")
    bridge, _ = blocks("bridge", "kotlin")
    needs_annotation_stubs = not preview
    if preview:
        track = (NEXT_GUIDES / "start.md").read_text(encoding="utf-8")
        preview_core = re.search(r'implementation\("(mobi\.parchment:parchment:[^"]+)"\)', track)[1]
        version = preview_core.rsplit(":", 1)[1]
        app = re.sub(r'mobi\.parchment:parchment:[^"]+', preview_core, app)
        bridge = re.sub(
            r'mobi\.parchment:parchment-recyclerview:[^"]+',
            f"mobi.parchment:parchment-recyclerview:{version}",
            bridge,
        )
        # Pinned pre-hygiene preview AARs (0ef32355) still expose compileOnly @RequiresApi and
        # ViewportObservers.Source (@RestrictTo(Scope.LIBRARY_GROUP)) on AbstractAdapterView;
        # post-hygiene AARs remove both and need no annotation stubs on the consumer classpath.
        needs_annotation_stubs = aar_needs_annotation_stubs(repository, version)
    if repository:
        local = (
            'maven { url = uri("'
            + repository.resolve(strict=True).as_uri()
            + '"); content { includeGroup("mobi.parchment") } }'
        )
        settings = settings.replace("repositories {", "repositories {\n        " + local, 1)
    put(root / "settings.gradle.kts", f"""pluginManagement {{
    repositories {{ google(); mavenCentral(); gradlePluginPortal() }}
}}
{settings}
rootProject.name = "parchment-guide-checks"
include(":app", ":bridge")""")
    put(root / "gradle.properties", "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2g")
    (root / "gradle").mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", root / "gradle")
    android, _ = app.split("\ndependencies {")
    for name, instructions in (("app", app), ("bridge", android + "\n" + bridge)):
        module = root / name
        # Immutable 2.4.0 and pre-hygiene 0ef32355 AARs retain compileOnly androidx.annotation
        # classfile metadata; supply compileOnly stubs only for those AARs so -Xlint:all -Werror
        # stays strictly enabled everywhere, and omit them automatically for clean post-hygiene AARs.
        annotation_stub = (
            "    compileOnly(libs.androidx.annotation)\n"
            if name == "app" and needs_annotation_stubs
            else ""
        )
        put(module / "build.gradle.kts", f"""plugins {{ alias(libs.plugins.android.application) }}
{instructions}
android {{
    namespace = "com.example.coast"
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
    testLogging {{
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }}
}}""")
        put(module / "src/main/AndroidManifest.xml", "<manifest><application /></manifest>")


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


def motion_examples(root, preview):
    source = HERE.parents[1] / "recipes"
    app = root / "app/src"
    package = app / "main/java/com/example/coast"
    media = ["Depth", "Parallax", "Scenes", "Loop", "Snap", "Paging", "Mosaic"]
    preview_layouts = {"carousel", "pinned", "stretch", "tile", "heading"}
    if preview:
        media.extend(["Carousel", "Stretch", "Pinned"])
    for item in media:
        for name in (item + "Activity.kt", item + "JavaActivity.java"):
            shutil.copy(source / name, package / name)
    for layout in source.glob("*.xml"):
        if layout.stem.removeprefix("motion_") in preview_layouts and not preview:
            continue
        shutil.copy(layout, app / "main/res/layout" / layout.name)
    tests = app / "test/java/com/example/coast"
    shutil.copy(HERE / "MotionTest.kt", tests)
    if preview:
        next_tile, next_grid, next_pattern = blocks("grid", "xml", NEXT_GUIDES)
        for name, layout in (
            ("next_place", next_tile),
            ("next_coast_grid", next_grid),
            ("next_coast_pattern", next_pattern),
        ):
            put(app / f"main/res/layout/{name}.xml", layout)
        next_grid_kt, next_pattern_kt = blocks("grid", "kotlin", NEXT_GUIDES)
        next_grid_java, next_pattern_java = blocks("grid", "java", NEXT_GUIDES)
        grid_layouts = (("coast_grid", "next_coast_grid"), ("place", "next_place"))
        pattern_layouts = (("coast_pattern", "next_coast_pattern"), ("place", "next_place"))
        put(package / "NextGridActivity.kt", rewrite_next_grid_layouts(next_grid_kt, grid_layouts))
        put(
            package / "NextPatternActivity.kt",
            rewrite_next_grid_layouts(next_pattern_kt, pattern_layouts),
        )
        put(
            package / "NextGridJavaActivity.java",
            rewrite_next_grid_layouts(next_grid_java, grid_layouts),
        )
        put(
            package / "NextPatternJavaActivity.java",
            rewrite_next_grid_layouts(next_pattern_java, pattern_layouts),
        )
        shutil.copy(HERE / "PreviewMotionTest.kt", tests)


def examples(root):
    app = root / "app/src/main"
    bridge = root / "bridge/src/main"
    package = app / "java/com/example/coast"
    coast, = blocks("start", "xml")
    tile, grid, pattern = blocks("grid", "xml")
    gallery, = blocks("bridge", "xml")
    for name, layout in (("coast", coast), ("place", tile), ("coast_grid", grid),
                         ("coast_pattern", pattern)):
        put(app / f"res/layout/{name}.xml", layout)
    put(bridge / "res/layout/gallery.xml", gallery)
    for language, extension, prefix in (("java", "java", "Java"), ("kotlin", "kt", "")):
        example = blocks("start", language)[-1]
        fixed, mosaic = blocks("grid", language)
        put(package / f"{prefix}MainActivity.{extension}",
            example.replace("MainActivity", prefix + "MainActivity"))
        base = "mobi.parchment.widget.adapterview."
        imports = [base + "gridpatternview.GridPatternView",
                   base + "gridpatternview.GridPatternItemDefinition"]
        if language == "java":
            imports.append("java.util.Arrays")
        for screen, body, names in (("Grid", fixed, [base + "gridview.GridView"]),
                                    ("Pattern", mosaic, imports)):
            name = prefix + screen + "Activity"
            put(package / f"{name}.{extension}", grid_activity(example, language, name, body, names))
        put(bridge / f"java/GalleryLayout.{extension}", blocks("bridge", language)[-1])
    put(package / "Tasks.kt", "package com.example.coast\n\n" + "\n\n".join(blocks("adapters", "kotlin")))
    for module, test in (("app", "GuideTest.kt"), ("bridge", "BridgeTest.kt")):
        tests = root / module / "src/test/java/com/example/coast"
        tests.mkdir(parents=True)
        shutil.copy(HERE / test, tests)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", type=Path, help="Local Maven repository of published artifacts")
    parser.add_argument("--preview", action="store_true", help="Check the staged preview instead")
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
    args = parser.parse_args()
    if args.preview and not args.repository:
        parser.error("--preview requires --repository")
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    with tempfile.TemporaryDirectory(prefix="parchment-guides-") as directory:
        root = Path(directory)
        project(root, args.repository, args.preview)
        examples(root)
        motion_examples(root, args.preview)
        command = [
            wrapper,
            "--no-daemon",
            "--max-workers=2",
            "-p",
            root,
            "assembleDebug",
            "testDebugUnitTest",
        ]
        if args.offline:
            command.append("--offline")
        subprocess.run(command, cwd=root, check=True)


if __name__ == "__main__":
    main()
