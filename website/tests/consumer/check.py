# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Build the published guides as Android consumers, separate from the source tree."""

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from textwrap import indent

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
GUIDES = HERE.parents[1] / "src/content/stable"


def blocks(page, language):
    source = (GUIDES / f"{page}.md").read_text(encoding="utf-8")
    return re.findall(rf"^```{language}\n(.*?)\n```$", source, re.M | re.S)


def put(file, content):
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(content + "\n", encoding="utf-8")


def project(root, repository):
    settings, app, _ = blocks("start", "kotlin")
    bridge, _ = blocks("bridge", "kotlin")
    if repository:
        local = 'maven { url = uri("' + repository.resolve(strict=True).as_uri() + '") }'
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
dependencies {{
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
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
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
    args = parser.parse_args()
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    with tempfile.TemporaryDirectory(prefix="parchment-guides-") as directory:
        root = Path(directory)
        project(root, args.repository)
        examples(root)
        command = [wrapper, "--max-workers=2", "-p", root, "assembleDebug", "testDebugUnitTest"]
        if args.offline:
            command.append("--offline")
        subprocess.run(command, cwd=root, check=True)


if __name__ == "__main__":
    main()
