# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Wrap guide fragments in the smallest Android context needed to compile and run them."""

import functools
import json
import os
from pathlib import Path
import posixpath
import re
import shlex
import subprocess
from textwrap import indent
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
SITE = HERE.parents[1]
ROOT = SITE.parent
TUTORIALS = SITE / "scripts/tutorial.mjs"
VALID_KINDS = frozenset({"example", "fragment", "command", "declaration"})
ANDROID_NS_URI = "http://schemas.android.com/apk/res/android"
DEV_MAVEN_PLACEHOLDER = "/absolute/path/to/parchment/build/dev-maven"
COMPANION_VERIFIER = "scripts/verify_compose_consumer.py"
VERIFY_COMPANIONS = f"python3 -B {COMPANION_VERIFIER}"
COMPOSE_SHOWCASE = """./gradlew -p examples/compose :showcase:assembleDebug
adb install -r examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk
adb shell am start -W -n mobi.parchment.showcase/.ShowcaseActivity"""
COMPOSE_NATIVE_ASSEMBLE = "./gradlew -p examples/compose :parchment-compose-native:assembleRelease"
VERIFY_COMPOSE_NATIVE = "python3 -B scripts/verify_compose_native_consumer.py --offline"
COMPOSE_NATIVE_METRICS = r"""./gradlew -p examples/compose :parchment-compose-native:compileReleaseKotlin \
  -PparchmentComposeMetrics=true --rerun-tasks
python3 -B scripts/check_compose_metrics.py compose-native/build/compose-metrics"""
CAROUSEL_HOST = r"""adb shell am instrument -w -e class mobi.parchment.compose.CarouselHostTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner"""
SCROLLED_MASONRY = r"""adb shell am instrument -w -e class mobi.parchment.compose.ScrolledMasonryTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner"""
MOSAIC_SCHEDULE = "python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl"
PINNED_COMMANDS = {
    "mosaic_schedule": (MOSAIC_SCHEDULE, "scripts/mosaic_schedule.py"),
    "verify_companions": (VERIFY_COMPANIONS, COMPANION_VERIFIER),
    "compose_showcase": (COMPOSE_SHOWCASE, "examples/compose/README.md"),
    "tutorial_compose_native_showcase": (COMPOSE_SHOWCASE, "examples/compose/README.md"),
    "compose_native_assemble": (COMPOSE_NATIVE_ASSEMBLE, "compose-native/build.gradle.kts"),
    "verify_compose_native": (VERIFY_COMPOSE_NATIVE, "scripts/verify_compose_native_consumer.py"),
    "compose_native_metrics": (COMPOSE_NATIVE_METRICS, "scripts/check_compose_metrics.py"),
    "carousel_host": (
        CAROUSEL_HOST,
        "examples/compose/src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt",
    ),
    "scrolled_masonry": (
        SCROLLED_MASONRY,
        "examples/compose/src/androidTest/java/mobi/parchment/compose/ScrolledMasonryTest.kt",
    ),
}


def git_env():
    env = os.environ.copy()
    env["GIT_CONFIG_GLOBAL"] = os.devnull
    return env


def put(file, content):
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(content.rstrip() + "\n", encoding="utf-8")


def git_show(ref, path):
    return subprocess.check_output(
        ["git", "show", f"{ref}:{path}"],
        cwd=ROOT,
        env=git_env(),
        encoding="utf-8",
    )


def git_list_tree(ref, directory):
    output = subprocess.check_output(
        ["git", "ls-tree", "-r", "--name-only", ref, "--", directory],
        cwd=ROOT,
        env=git_env(),
        encoding="utf-8",
    )
    return [line for line in output.splitlines() if line]


def git_object_type(spec):
    result = subprocess.run(
        ["git", "cat-file", "-t", spec],
        cwd=ROOT,
        env=git_env(),
        text=True,
        capture_output=True,
        check=False,
    )
    if result.returncode != 0:
        return None
    return result.stdout.strip()


def require_git_object(spec, expected_type, context):
    actual = git_object_type(spec)
    if actual != expected_type:
        raise ValueError(
            f"{context}: expected git {expected_type} at {spec!r}, found {actual!r}"
        )


class Cases:
    def __init__(self, blocks):
        for key, entry in blocks.items():
            kind = entry.get("kind")
            if kind not in VALID_KINDS:
                raise ValueError(f"Unknown block kind {kind!r} for {key!r}")
            if not entry.get("language"):
                raise ValueError(f"Missing language for {key!r}")
            if not entry.get("source"):
                raise ValueError(f"Empty source for {key!r}")
        self.blocks = blocks
        self.used = set()

    def take(self, key, kind, language=None):
        if key not in self.blocks:
            raise KeyError(f"Unknown guide block {key!r}")
        entry = self.blocks[key]
        if entry["kind"] != kind:
            raise ValueError(
                f"Guide block {key!r} has kind {entry['kind']!r}, expected {kind!r}"
            )
        if language is not None and entry["language"] != language:
            raise ValueError(
                f"Guide block {key!r} has language {entry['language']!r}, expected {language!r}"
            )
        self.used.add(key)
        return entry["source"]

    def example(self, key, language=None):
        return self.take(key, "example", language)

    def fragment(self, key, language=None):
        return self.take(key, "fragment", language)

    def command(self, key, language="sh"):
        return self.take(key, "command", language)

    def declaration(self, key, language="kotlin"):
        return self.take(key, "declaration", language)

    def keys_of_kind(self, kind):
        return sorted(key for key, entry in self.blocks.items() if entry["kind"] == kind)

    def check(self):
        unused = sorted(self.blocks.keys() - self.used)
        if unused:
            raise ValueError(f"Missing consumer fixtures for {unused}")
        counts = {
            kind: sum(1 for entry in self.blocks.values() if entry["kind"] == kind)
            for kind in sorted(VALID_KINDS)
        }
        summary = ", ".join(f"{kind}={count}" for kind, count in counts.items() if count)
        print(
            f"Verified fixtures for all {len(self.blocks)} guide blocks ({summary})",
            flush=True,
        )


def load_manifest():
    return json.loads((SITE / "versions.json").read_text(encoding="utf-8"))


def tutorial(track, page):
    output = subprocess.check_output(
        ["node", str(TUTORIALS), track, page],
        cwd=ROOT,
        env=git_env(),
        encoding="utf-8",
    )
    if not output.strip():
        raise ValueError(f"Empty tutorial output for {track}/{page}")
    return output


@functools.lru_cache(maxsize=1)
def _guide_cases_json():
    return subprocess.check_output(
        ["node", str(HERE / "guides.mjs")],
        cwd=SITE,
        env=git_env(),
        encoding="utf-8",
    )


def guide_cases():
    payload = json.loads(_guide_cases_json())
    return Cases(payload["stable"]), Cases(payload["next"]), payload["meta"]


def preview_bridge_coordinate(preview_version, artifacts=None):
    if artifacts is None:
        artifacts = load_manifest()["artifacts"]
    bridge_coord = f"{artifacts['group']}:{artifacts['bridge']}"
    guide = tutorial("next", "start")
    matches = sorted(
        set(re.findall(rf"{re.escape(bridge_coord)}:([0-9A-Za-z._-]+)", guide))
    )
    if matches != [preview_version]:
        raise ValueError(
            f"Expected {bridge_coord}:{preview_version} in "
            f"website/src/content/next/start.md, found {matches}"
        )
    return f"{bridge_coord}:{preview_version}"


def _verify_gradle_command(key, tokens, ref):
    project_dir = None
    properties = []
    tasks = []
    index = 1
    while index < len(tokens):
        token = tokens[index]
        if token == "-p":
            if index + 1 >= len(tokens):
                raise ValueError(f"{key}: missing directory after -p")
            if project_dir is not None:
                raise ValueError(f"{key}: ambiguous Gradle project, repeated -p")
            project_dir = tokens[index + 1]
            index += 2
            continue
        if token.startswith("-P"):
            prop_name = token[2:].split("=", 1)[0]
            properties.append(prop_name)
        elif token.startswith(":"):
            match = re.fullmatch(r":([\w.-]+):([\w-]+)", token)
            if not match:
                raise ValueError(f"{key}: expected :module:task, found {token!r}")
            tasks.append(match.groups())
        elif not token.startswith("-"):
            tasks.append((None, token))
        index += 1

    settings_text = None
    if project_dir is not None:
        require_git_object(f"{ref}:{project_dir}", "tree", f"{key} (-p)")
        require_git_object(f"{ref}:{project_dir}/build.gradle.kts", "blob", f"{key} (-p)")
        require_git_object(f"{ref}:{project_dir}/settings.gradle.kts", "blob", f"{key} (-p)")
        settings_text = git_show(ref, f"{project_dir}/settings.gradle.kts")

    prefix = f"{project_dir}/" if project_dir else ""
    candidates = []
    assembled = []
    for module, task in tasks:
        directory = prefix + (f"{module}/" if module else "")
        if module and settings_text is not None:
            match = re.search(
                rf'project\(":{re.escape(module)}"\)\.projectDir\s*=\s*file\("([^"]+)"\)',
                settings_text,
            )
            if match:
                resolved = posixpath.normpath(posixpath.join(project_dir, match.group(1)))
                if resolved in (".", "") or resolved.startswith(".."):
                    raise ValueError(
                        f"{key}: invalid projectDir {match.group(1)!r} for :{module}"
                    )
                directory = resolved + "/"
        build = directory + "build.gradle.kts"
        candidates.append(build)
        if module:
            require_git_object(f"{ref}:{build}", "blob", f"{key} (module :{module})")
        if task == "connectedDebugAndroidTest":
            require_git_object(f"{ref}:{directory}src/androidTest", "tree", f"{key} (androidTest)")
        if task == "assembleDebug":
            if not module:
                raise ValueError(f"{key}: assembleDebug needs an explicit module")
            assembled.append(directory.rstrip("/"))

    if not candidates:
        candidates.append(prefix + "build.gradle.kts")
    for prop_name in properties:
        if prop_name == "VERSION_NAME":
            gradle_props = git_show(ref, prefix + "gradle.properties")
            if not re.search(r"^VERSION_NAME=", gradle_props, re.M):
                raise ValueError(f"{key}: VERSION_NAME missing from {ref}:{prefix}gradle.properties")
        else:
            if not any(f'gradleProperty("{prop_name}")' in git_show(ref, path) for path in candidates):
                raise ValueError(
                    f"{key}: Gradle property {prop_name!r} not declared in {candidates} at {ref}"
                )
    return assembled


def _verify_adb_install(key, tokens, assembled):
    apks = [arg for arg in tokens[2:] if arg.endswith(".apk")]
    if apks != [tokens[-1]]:
        raise ValueError(f"{key}: adb install needs one APK")
    module, separator, _ = apks[0].partition("/build/outputs/apk/")
    if not separator or not module:
        raise ValueError(f"{key}: adb install needs one module APK under build/outputs/apk/")
    if assembled != [module]:
        raise ValueError(f"{key}: adb install module {module!r} does not match assembled modules {assembled}")
    return module


def _verify_adb_start(key, tokens, ref, module):
    if tokens.count("-n") != 1:
        raise ValueError(f"{key}: expected one component after -n")
    flag_index = tokens.index("-n")
    if flag_index + 1 >= len(tokens):
        raise ValueError(f"{key}: missing component after -n")
    if module is None:
        raise ValueError(f"{key}: adb start requires a preceding adb install")
    component = tokens[flag_index + 1]
    if "/" not in component:
        raise ValueError(f"{key}: invalid component {component!r}")
    app_id, activity_name = component.split("/", 1)
    if activity_name.startswith("."):
        activity_class = app_id + activity_name
    else:
        activity_class = activity_name

    build = f"{module}/build.gradle.kts"
    if f'applicationId = "{app_id}"' not in git_show(ref, build):
        raise ValueError(f"{key}: applicationId {app_id!r} not found in {ref}:{build}")

    manifest = f"{module}/src/main/AndroidManifest.xml"
    manifest_xml = git_show(ref, manifest)
    root = ET.fromstring(manifest_xml)
    attr = f"{{{ANDROID_NS_URI}}}name"
    declared = set()
    for element in root.findall(".//activity"):
        raw = element.attrib.get(attr, "")
        declared.add(app_id + raw if raw.startswith(".") else raw)
    if activity_class not in declared:
        raise ValueError(f"{key}: activity {activity_class!r} not declared in {ref}:{manifest}")

    rel_base = f"{module}/src/main/java/" + activity_class.replace(".", "/")
    if (
        git_object_type(f"{ref}:{rel_base}.java") != "blob"
        and git_object_type(f"{ref}:{rel_base}.kt") != "blob"
    ):
        raise ValueError(f"{key}: activity source {rel_base}.java/.kt missing at {ref}")


def validate_shell_command(key, script, ref, expected_commands=None):
    syntax = subprocess.run(["sh", "-n"], text=True, input=script, capture_output=True, check=False)
    if syntax.returncode != 0:
        raise ValueError(f"{key}: shell syntax check failed: {syntax.stderr.strip()}")
    lines = [line for line in script.replace("\\\n", " ").splitlines() if line.strip()]
    parsed = [shlex.split(line) for line in lines]
    if expected_commands is not None:
        if parsed != [shlex.split(command) for command in expected_commands]:
            raise ValueError(f"Review the shell commands for {key}")
    if key in PINNED_COMMANDS:
        command, source = PINNED_COMMANDS[key]
        if script != command:
            raise ValueError(f"Review the shell commands for {key}")
        require_git_object(f"{ref}:{source}", "blob", key)

    assembled = []
    installed = None
    launched = False
    for tokens in parsed:
        if not tokens:
            continue
        if "--directory" in tokens:
            dir_index = tokens.index("--directory")
            if dir_index + 1 >= len(tokens):
                raise ValueError(f"{key}: missing directory after --directory")
            directory = tokens[dir_index + 1]
            require_git_object(f"{ref}:{directory}", "tree", f"{key} (--directory)")
        if tokens[0] == "./gradlew":
            assembled.extend(_verify_gradle_command(key, tokens, ref))
        elif tokens[:2] == ["adb", "install"]:
            if installed is not None:
                raise ValueError(f"{key}: ambiguous launcher, multiple adb install commands")
            installed = _verify_adb_install(key, tokens, assembled)
        elif tokens[:4] == ["adb", "shell", "am", "start"]:
            if launched:
                raise ValueError(f"{key}: ambiguous launcher, multiple adb start commands")
            _verify_adb_start(key, tokens, ref, installed)
            launched = True
        elif tokens[:3] == ["git", "fetch", "origin"] and len(tokens) >= 4:
            commit = tokens[3]
            if commit != ref:
                raise ValueError(f"{key}: git fetch ref {commit!r} does not match {ref!r}")
            require_git_object(commit, "commit", f"{key} (git fetch)")
        elif tokens[:3] == ["git", "checkout", "--detach"] and len(tokens) >= 4:
            commit = tokens[3]
            if commit != ref:
                raise ValueError(f"{key}: git checkout ref {commit!r} does not match {ref!r}")
            require_git_object(commit, "commit", f"{key} (git checkout)")
    if installed and not launched:
        raise ValueError(f"{key}: adb install requires an adb start command")


def shell_commands(blocks, preview, meta):
    track = "next" if preview else "stable"
    ref = meta[track]["ref"]
    expected = {
        "server": [
            "python3 -m http.server 8734 --bind 127.0.0.1 --directory sample/src/main/res/drawable-nodpi",
        ],
        "usb": [
            "export ANDROID_SERIAL=YOUR_DEVICE_SERIAL",
            "adb reverse tcp:8734 tcp:8734",
            "./gradlew -PparchmentUsbArtwork=true :sample:assembleDebug",
            "adb install -r sample/build/outputs/apk/debug/sample-debug.apk",
            "adb shell am start -n mobi.parchment.sample/mobi.parchment.MenuActivity",
        ],
        "compose_test": ["./gradlew -p examples/compose connectedDebugAndroidTest"],
    }
    if preview:
        version = meta["next"]["version"]
        repo = meta["repo"]
        expected.update(
            {
                "verify_companions": [VERIFY_COMPANIONS],
                "mosaic_schedule": [MOSAIC_SCHEDULE],
                "compose_showcase": COMPOSE_SHOWCASE.splitlines(),
                "tutorial_compose_native_showcase": COMPOSE_SHOWCASE.splitlines(),
                "compose_native_assemble": [COMPOSE_NATIVE_ASSEMBLE],
                "verify_compose_native": [VERIFY_COMPOSE_NATIVE],
                "compose_native_metrics": COMPOSE_NATIVE_METRICS.replace("\\\n", " ").splitlines(),
                "carousel_host": [CAROUSEL_HOST.replace("\\\n", " ")],
                "scrolled_masonry": [SCROLLED_MASONRY.replace("\\\n", " ")],
                "checkout": [
                    f"git clone {repo}.git",
                    "cd parchment",
                    "git fetch origin " + ref,
                    "git checkout --detach " + ref,
                    "./gradlew :sample:installDebug",
                ],
                "stage": [
                    f"./gradlew -PVERSION_NAME={version} -Dmaven.repo.local=$PWD/build/dev-maven "
                    ":library:publishToMavenLocal :recyclerview:publishToMavenLocal",
                ],
            }
        )
    declared_commands = blocks.keys_of_kind("command")
    if sorted(expected.keys()) != declared_commands:
        raise ValueError(
            f"Shell command mismatch: expected {sorted(expected.keys())}, classified {declared_commands}"
        )
    for key, commands in expected.items():
        script = blocks.command(key)
        validate_shell_command(key, script, ref, commands)


def fill_template(name, blocks, boundaries):
    fragments = {}
    for key, (first, second, split_at) in boundaries.items():
        source = blocks.fragment(key, "java")
        boundary = source.index(split_at)
        fragments[first] = source[:boundary].rstrip()
        fragments[second] = source[boundary:]

    def expand(match):
        spaces, key = match.groups()
        body = fragments[key] if key in fragments else blocks.fragment(key, "java")
        return indent(body, spaces)

    template = (HERE / (name + ".java.in")).read_text(encoding="utf-8")
    rendered = re.sub(r"^( *)\{\{(\w+)}}$", expand, template, flags=re.MULTILINE)
    leftover = re.findall(r"\{\{\w+}}", rendered)
    if leftover:
        raise ValueError(f"Unfilled template placeholders in {name}.java.in: {leftover}")
    return rendered


def layouts(main, blocks, preview=False):
    standalone = [
        "pair",
        "horizontal",
        "divider",
        "adaptive",
        "threshold",
        "masonry",
        "justified",
        "carousel",
    ]
    if preview:
        standalone.extend(
            [
                "tutorial_spatial_xml",
                "tutorial_deck_xml",
                "tutorial_carousel_xml",
                "tutorial_tv_rail_xml",
            ]
        )
        validate_tv_manifest(blocks.example("tutorial_tv_manifest", "xml"))
    for key in standalone:
        put(main / f"res/layout/{key}.xml", blocks.example(key, "xml"))
    contextual = ["sizing", "snap", "paging", "circular"]
    for key in contextual:
        children = blocks.fragment(key, "xml")
        if key == "circular":
            children = f"""<mobi.parchment.widget.adapterview.listview.ListView
                android:layout_width="match_parent" android:layout_height="match_parent"
                {children} />"""
        put(
            main / f"res/layout/{key}.xml",
            f"""<FrameLayout
            xmlns:android="http://schemas.android.com/apk/res/android"
            xmlns:parchment="http://schemas.android.com/apk/res-auto"
            android:layout_width="match_parent" android:layout_height="match_parent">
            {children}
        </FrameLayout>""",
        )
    put(
        main / "res/values/context.xml",
        """<resources>
        <item type="id" name="parchment_view"/>
        <item type="id" name="grip"/>
        <dimen name="gallery_title_height">48dp</dimen>
        <dimen name="follow_distance">16dp</dimen>
    </resources>""",
    )


def android_tests(bridge, blocks, ref):
    test = bridge / "src/androidTest/java"
    for filename in ("ParchmentActions.java", "PatternActions.java"):
        path = "mobi/parchment/testing/" + filename
        put(test / path, git_show(ref, "library/src/androidTest/java/" + path))
    imports, body = blocks.fragment("native_action", "java").split("\n\n// Inside the test,", 1)
    pattern_body = blocks.fragment("pattern_action", "java")
    put(
        test / "com/example/coast/Actions.java",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import mobi.parchment.testing.PatternActions;
{imports}

final class Actions {{
    void testAfterLaunch() {{
        // Inside the test,{body}
        {pattern_body}
    }}
}}""",
    )


def _core_dependency_block(blocks):
    core_decl = blocks.declaration("core")
    return (
        "dependencies {" + core_decl.split("\ndependencies {", 1)[1]
        if "\ndependencies {" in core_decl
        else core_decl
    )


def _split_kotlin_imports(source):
    lines = source.splitlines()
    imports = []
    index = 0
    while index < len(lines) and (lines[index].startswith("import ") or not lines[index].strip()):
        if lines[index].startswith("import "):
            imports.append(lines[index])
        index += 1
    body = "\n".join(lines[index:]).strip()
    if not body:
        raise ValueError("Empty Kotlin snippet body after imports")
    return "\n".join(imports), body


def validate_tv_manifest(source):
    root = ET.fromstring(source)
    if root.tag != "manifest":
        raise ValueError(f"Expected <manifest> root in tutorial_tv_manifest, found <{root.tag}>")
    name_attr = f"{{{ANDROID_NS_URI}}}name"
    required_attr = f"{{{ANDROID_NS_URI}}}required"
    banner_attr = f"{{{ANDROID_NS_URI}}}banner"
    features = {
        el.attrib.get(name_attr): el.attrib.get(required_attr)
        for el in root.findall("uses-feature")
    }
    for feature in (
        "android.software.leanback",
        "android.hardware.touchscreen",
        "android.hardware.gamepad",
    ):
        if features.get(feature) != "false":
            raise ValueError(
                f"tutorial_tv_manifest must declare {feature} with android:required=\"false\""
            )
    app = root.find("application")
    if app is None or not app.attrib.get(banner_attr):
        raise ValueError("tutorial_tv_manifest <application> must declare android:banner")
    categories = {el.attrib.get(name_attr) for el in root.findall(".//category")}
    if "android.intent.category.LEANBACK_LAUNCHER" not in categories:
        raise ValueError("tutorial_tv_manifest must declare LEANBACK_LAUNCHER category")


def next_feature_fragments(blocks):
    snippets = {
        key: indent(blocks.fragment(key, "java"), "        ")
        for key in (
            "carousel_autoplay",
            "spatial_motion",
            "card_deck",
            "crop_parallax",
            "fold_hinge",
            "tv_ten_foot",
            "accordion",
            "collapsing_chrome",
            "haptic_detents",
            "drag_range_select",
            "pinch_zoom",
            "prepend_anchor",
            "playback_focus",
        )
    }
    return f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.widget.Adapter;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.CarouselAutoPlayController;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.FoldHingeBounds;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.ImageCropParallax;
import mobi.parchment.widget.adapterview.ItemMotionPose;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener;
import mobi.parchment.widget.adapterview.OnPrependAnchorListener;
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.PrependAnchorPolicy;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class NextFeatureFragments {{
    private static final int CHAPTER_KEY = 1;

    private NextFeatureFragments() {{}}

    public static CarouselAutoPlayController carouselAutoPlay(
            final CarouselIndicatorView indicator,
            final MaskedCarouselView<?> carousel,
            final CarouselAutoPlayController.OnAutoPlayProgressListener progressBridge) {{
{snippets["carousel_autoplay"]}
        return autoPlay;
    }}

    public static void spatialMotion(final GridPatternView<?> gallery) {{
{snippets["spatial_motion"]}
    }}

    public static CardDeckTouchController cardDeck(
            final ListView<?> deckList,
            final CardDeckTouchController.OnCardDismissedListener dismissListener,
            final CardDeckTouchController.OnCardUndoListener undoListener) {{
{snippets["card_deck"]}
        return deck;
    }}

    public static void cropParallax(
            final View photoView,
            final ItemMotionPose pose,
            final float maxTravelPx,
            final float overscanPx) {{
{snippets["crop_parallax"]}
    }}

    public static void foldHinge(
            final GridView<?> gridView, final Rect hingeRectInHostPx) {{
{snippets["fold_hinge"]}
    }}

    public static PlaybackFocusConfig tvTenFoot(
            final ListView<Adapter> shelf,
            final ShelfStateStore shelves,
            final long railId,
            final Adapter railAdapter,
            final CardDeckTouchController deck,
            final CarouselAutoPlayController autoPlay) {{
{snippets["tv_ten_foot"]}
        return tvPlayback;
    }}

    public static void accordion(
            final SectionAdapter sections,
            final Adapter chapterAdapter,
            final Bundle outState) {{
{snippets["accordion"]}
    }}

    public static CollapsingChromeTracker collapsingChrome(
            final ListView<?> listView,
            final float heroHeightPx,
            final float hideThresholdPx,
            final float showThresholdPx,
            final CollapsingChromeTracker.OnChromeStateChangedListener chromeListener) {{
{snippets["collapsing_chrome"]}
        return chrome;
    }}

    public static void hapticDetents(final ListView<?> listView) {{
{snippets["haptic_detents"]}
    }}

    public static DragRangeSelectController dragRangeSelect(
            final GridView<?> grid,
            final DragRangeSelectController.OnRangeSelectListener rangeListener) {{
{snippets["drag_range_select"]}
        return lasso;
    }}

    public static GridPinchZoomController pinchZoom(
            final GridView<?> gridView,
            final GridPinchZoomController.OnColumnTierChangedListener tierListener) {{
{snippets["pinch_zoom"]}
        return pinchZoom;
    }}

    public static void prependAnchor(
            final ListView<?> feedList,
            final OnPrependAnchorListener prependBannerListener) {{
{snippets["prepend_anchor"]}
    }}

    public static ActivePlaybackFocusController playbackFocus(
            final ListView<?> listView,
            final PlaybackEligibilityPredicate videoEligibility,
            final OnActivePlaybackItemListener playbackListener) {{
{snippets["playback_focus"]}
        return playback;
    }}
}}"""


def _has_card_deck_save_state(ref):
    if not ref:
        return False
    source = git_show(
        ref,
        "library/src/main/java/mobi/parchment/widget/adapterview/CardDeckTouchController.java",
    )
    return "public Bundle saveState()" in source and "public void restoreState(" in source


def next_tutorial_fragments(blocks, ref=None):
    snippets = {
        key: indent(blocks.fragment(key, "java"), "        ")
        for key in (
            "tutorial_spatial_views_presets",
            "tutorial_spatial_views_custom",
            "tutorial_deck_views_controller",
            "tutorial_deck_views_state",
            "tutorial_carousel_views",
            "tutorial_tv_views_browse",
        )
    }
    has_save_state = _has_card_deck_save_state(ref)
    deck_state_type = "CardDeckTouchController" if has_save_state else "DeckStateController"
    deck_state_compat = (
        ""
        if has_save_state
        else """
    interface DeckStateController {
        Bundle saveState();

        void restoreState(Bundle state);
    }
"""
    )
    return f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.os.Bundle;
import android.view.View;
import android.widget.Adapter;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.CarouselAutoPlayController;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.ItemMotionPose;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.MotionTransform3D;
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SpatialMotionPolicy;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class NextTutorialFragments {{{deck_state_compat}
    private NextTutorialFragments() {{}}

    public static void spatialPresets(final ListView<?> gallery, final int presetIndex) {{
{snippets["tutorial_spatial_views_presets"]}
    }}

    public static void customSpatialPolicy(final ListView<?> gallery) {{
{snippets["tutorial_spatial_views_custom"]}
    }}

    public static CardDeckTouchController swipeDeck(
            final ListView<?> deckList,
            final View likeBadge,
            final View nopeBadge,
            final View superBadge,
            final View pinButton,
            final Runnable onTogglePin,
            final CardDeckTouchController.OnCardDismissedListener dismissListener,
            final CardDeckTouchController.OnCardUndoListener undoListener,
            final CardDeckTouchController.OnCardFocusListener focusListener) {{
{snippets["tutorial_deck_views_controller"]}
        return deck;
    }}

    public static long[] deckStateRoundTrip(
            final {deck_state_type} deck,
            final Bundle outState,
            final Bundle savedInstanceState,
            long[] deckOrderIds) {{
{snippets["tutorial_deck_views_state"]}
        return deckOrderIds;
    }}

    public static CarouselAutoPlayController m3Carousel(
            final MaskedCarouselView<?> carousel, final CarouselIndicatorView indicator) {{
{snippets["tutorial_carousel_views"]}
        return autoPlay;
    }}

    public static ActivePlaybackFocusController tvBrowse(
            final ListView<Adapter> rail,
            final ShelfStateStore shelves,
            final long railId,
            final Adapter railAdapter,
            final ListView<?> spatialGallery,
            final CardDeckTouchController deck,
            final CarouselAutoPlayController autoPlay,
            final OnActivePlaybackItemListener playbackListener) {{
{snippets["tutorial_tv_views_browse"]}
        return playback;
    }}
}}"""


def compose_native(root, blocks, ref, core_deps):
    module = root / "compose-native"
    for full_path in git_list_tree(ref, "compose-native/src/main"):
        rel_path = full_path.removeprefix("compose-native/")
        put(module / rel_path, git_show(ref, full_path))
    if not (module / "src/main/AndroidManifest.xml").exists():
        put(module / "src/main/AndroidManifest.xml", "<manifest/>")
    pattern_body = indent(blocks.fragment("compose_native_pattern", "kotlin"), "    ")
    put(
        module / "src/main/java/com/example/coast/lazy/NativePatternSample.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.lazy

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition

internal data class PrintItem(val id: Long)

@Composable
internal fun PrintTile(print: PrintItem, modifier: Modifier) {{
    check(print.toString().isNotEmpty() && modifier.toString().isNotEmpty())
}}

@Composable
internal fun NativePatternSample(prints: List<PrintItem>) {{
{pattern_body}
}}""",
    )
    spatial_body = indent(blocks.fragment("tutorial_spatial_compose", "kotlin"), "    ")
    deck_body = indent(blocks.fragment("tutorial_deck_compose", "kotlin"), "    ")
    carousel_body = indent(blocks.fragment("tutorial_carousel_compose", "kotlin"), "    ")
    list_body = indent(blocks.fragment("tutorial_compose_native_list", "kotlin"), "    ")
    grid_body = indent(blocks.fragment("tutorial_compose_native_grid", "kotlin"), "    ")
    shelf_body = indent(blocks.fragment("tutorial_compose_native_spatial", "kotlin"), "    ")
    tv_browse_body = indent(blocks.fragment("tutorial_tv_compose_browse", "kotlin"), "    ")
    tv_media_body = indent(
        blocks.fragment("tutorial_tv_compose_spatial_deck_carousel", "kotlin"), "    "
    )
    put(
        module / "src/main/java/com/example/coast/lazy/NativeTutorialSamples.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.lazy

import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.itemsIndexed
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentAutoPlayFocusPause
import mobi.parchment.compose.lazy.parchmentFocusToAlign
import mobi.parchment.compose.lazy.parchmentHapticDetents
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.parchmentPlaybackFocusTarget
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.parchmentTvFocusGroup
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SnapAlignment

@Composable
internal fun ChapterBanner(pinProgress: Float) {{
    check(pinProgress.isFinite())
}}

@Composable
internal fun PrintRow(print: PrintItem, modifier: Modifier) {{
    check(print.toString().isNotEmpty() && modifier.toString().isNotEmpty())
}}

@Composable
internal fun PrintCard(print: PrintItem, modifier: Modifier) {{
    check(print.toString().isNotEmpty() && modifier.toString().isNotEmpty())
}}

@Composable
internal fun DeckCard(card: PrintItem, onPinClick: () -> Unit) {{
    check(card.toString().isNotEmpty() && onPinClick.toString().isNotEmpty())
}}

@Composable
internal fun DeckActionBar(
    canUndo: Boolean,
    onNope: () -> Unit,
    onLike: () -> Unit,
    onSuperLike: () -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
) {{
    check(
        canUndo.toString().isNotEmpty() &&
            onNope.toString().isNotEmpty() &&
            onLike.toString().isNotEmpty() &&
            onSuperLike.toString().isNotEmpty() &&
            onUndo.toString().isNotEmpty() &&
            onReset.toString().isNotEmpty(),
    )
}}

@Composable
internal fun CarouselPrintCard(print: PrintItem, captionModifier: Modifier) {{
    check(print.toString().isNotEmpty() && captionModifier.toString().isNotEmpty())
}}

@Composable
internal fun NativeSpatialTutorialSample(prints: List<PrintItem>, presetIndex: Int) {{
{spatial_body}
}}

@Composable
internal fun NativeCardDeckTutorialSample(
    cards: List<PrintItem>,
    onDismissed: (Int, Long, ParchmentCardSwipeDirection) -> Unit,
    onTogglePin: (Long) -> Unit,
) {{
{deck_body}
}}

@Composable
internal fun NativeCarouselTutorialSample(prints: List<PrintItem>) {{
{carousel_body}
}}

@Composable
internal fun NativeListQuickstartSample(prints: List<PrintItem>) {{
{list_body}
}}

@Composable
internal fun NativeGridQuickstartSample(
    prints: List<PrintItem>,
    onColumnTierChanged: (Int) -> Unit,
) {{
{grid_body}
}}

@Composable
internal fun NativeSpatialQuickstartSample(prints: List<PrintItem>) {{
{shelf_body}
}}

@Composable
internal fun NativeTvBrowseTutorialSample(prints: List<PrintItem>) {{
{tv_browse_body}
}}

@Composable
internal fun NativeTvSpatialDeckCarouselTutorialSample(
    prints: List<PrintItem>,
    onTogglePin: (Long) -> Unit,
) {{
{tv_media_body}
}}""",
    )
    put(
        module / "build.gradle.kts",
        f"""plugins {{
    alias(libs.plugins.android.library)
    alias(ui.plugins.compose.compiler)
}}
android {{
    namespace = "mobi.parchment.compose.lazy"
    compileSdk {{ version = release(37) {{ minorApiLevel = 1 }} }}
    defaultConfig {{ minSdk = 24 }}
    buildFeatures {{ compose = true }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
}}
kotlin {{
    compilerOptions {{
        allWarningsAsErrors.set(true)
    }}
}}
{core_deps}
dependencies {{
    implementation(platform(ui.compose.bom))
    implementation(ui.compose.runtime)
    implementation(ui.compose.ui)
    implementation(ui.compose.foundation)
    implementation(ui.compose.saveable)
    implementation(ui.compose.animation)
}}""",
    )


def coroutines(root, blocks, ref, core_deps):
    module = root / "coroutines"
    for full_path in git_list_tree(ref, "coroutines/src/main"):
        rel_path = full_path.removeprefix("coroutines/")
        put(module / rel_path, git_show(ref, full_path))
    if not (module / "src/main/AndroidManifest.xml").exists():
        put(module / "src/main/AndroidManifest.xml", "<manifest/>")

    pkg = module / "src/main/java/com/example/coast/coroutines"

    vp_imports, vp_body = _split_kotlin_imports(blocks.fragment("coroutines_viewport", "kotlin"))
    put(
        pkg / "CoroutinesGuideViewport.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ViewportState
{vp_imports}

private fun showRange(state: ViewportState) {{
    check(state.toString().isNotEmpty())
}}

internal fun coroutinesViewport(
    screenScope: CoroutineScope,
    gallery: AbstractAdapterView<*, *>,
): Job {{
{indent(vp_body, "    ")}
    return reading
}}""",
    )

    lc_imports, lc_body = _split_kotlin_imports(blocks.fragment("coroutines_lifecycle", "kotlin"))
    put(
        pkg / "CoroutinesGuideLifecycle.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Job
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ViewportState
{lc_imports}

private fun showRange(state: ViewportState) {{
    check(state.toString().isNotEmpty())
}}

internal fun coroutinesLifecycle(
    viewLifecycleOwner: LifecycleOwner,
    gallery: AbstractAdapterView<*, *>,
): Job {{
{indent(lc_body, "    ")}
    return watching
}}""",
    )

    sc_imports, sc_body = _split_kotlin_imports(blocks.fragment("coroutines_scroll", "kotlin"))
    put(
        pkg / "CoroutinesGuideScroll.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.listview.ListView
{sc_imports}

private fun showResult(
    outcome: ScrollCompletion.Outcome?,
    byId: ScrollCompletion.Outcome?,
) {{
    check(outcome?.name != "" || byId?.name != "")
}}

internal fun coroutinesScroll(
    screenScope: CoroutineScope,
    gallery: AbstractAdapterView<*, *>,
    listView: ListView<*>,
    position: Int,
    itemId: Long,
): Job {{
{indent(sc_body, "    ")}
    return waiting
}}""",
    )

    ad_imports, ad_body = _split_kotlin_imports(blocks.fragment("coroutines_adapter", "kotlin"))
    put(
        pkg / "CoroutinesGuideAdapter.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import mobi.parchment.widget.adapterview.AsyncListAdapter
{ad_imports}

internal fun coroutinesAdapter(
    screenScope: CoroutineScope,
    adapter: AsyncListAdapter<String>,
    updatedItems: List<String>,
    onPublished: () -> Unit,
): Pair<Executor, Job> {{
{indent(ad_body, "    ")}
    return diffExecutor to publishing
}}""",
    )

    ck_imports, ck_body = _split_kotlin_imports(blocks.fragment("coroutines_checked", "kotlin"))
    put(
        pkg / "CoroutinesGuideChecked.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import mobi.parchment.widget.adapterview.AbstractAdapterView
{ck_imports}

private fun renderSelection(ids: List<Long>) {{
    check(ids.toString().isNotEmpty())
}}

internal fun coroutinesChecked(
    screenScope: CoroutineScope,
    gallery: AbstractAdapterView<*, *>,
): Job {{
{indent(ck_body, "    ")}
    return selection
}}""",
    )

    wr_imports, wr_body = _split_kotlin_imports(
        blocks.fragment("coroutines_working_range", "kotlin")
    )
    put(
        pkg / "CoroutinesGuideWorkingRange.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot
import mobi.parchment.widget.adapterview.WorkingRangeTier
{wr_imports}

private fun updateBounds(snapshot: WorkingRangeSnapshot) {{
    check(snapshot.toString().isNotEmpty())
}}

private fun startPrep(position: Int, tier: WorkingRangeTier) {{
    check(position >= -1 && tier.name.isNotEmpty())
}}

private fun cancelPrep(position: Int, tier: WorkingRangeTier) {{
    check(position >= -1 && tier.name.isNotEmpty())
}}

private fun cancelAllPendingPrep() = Unit

private fun renderWorkingRange(snapshot: WorkingRangeSnapshot) {{
    check(snapshot.toString().isNotEmpty())
}}

internal fun coroutinesWorkingRange(
    screenScope: CoroutineScope,
    gallery: AbstractAdapterView<*, *>,
): Pair<Job, Job> {{
{indent(wr_body, "    ")}
    return ranges to snapshots
}}""",
    )

    um_imports, um_body = _split_kotlin_imports(
        blocks.fragment("coroutines_upcoming_media", "kotlin")
    )
    put(
        pkg / "CoroutinesGuideUpcomingMedia.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener
{um_imports}

internal fun coroutinesUpcomingMedia(
    screenScope: CoroutineScope,
    gallery: AbstractAdapterView<*, *>,
    media: OnUpcomingMediaListener,
): Job {{
{indent(um_body, "    ")}
    return loading
}}""",
    )

    ss_imports, ss_body = _split_kotlin_imports(
        blocks.fragment("coroutines_saved_state", "kotlin")
    )
    ss_unreg = blocks.fragment("coroutines_unregister_saved_state", "kotlin")
    put(
        pkg / "CoroutinesGuideSavedState.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast.coroutines

import androidx.savedstate.SavedStateRegistryOwner
{ss_imports}

internal fun coroutinesSavedState(owner: SavedStateRegistryOwner): ShelfStateStore {{
{indent(ss_body, "    ")}
{indent(ss_unreg, "    ")}
    return shelves
}}""",
    )

    put(
        module / "build.gradle.kts",
        f"""plugins {{
    alias(libs.plugins.android.library)
}}
android {{
    namespace = "mobi.parchment.coroutines"
    compileSdk {{ version = release(37) {{ minorApiLevel = 1 }} }}
    defaultConfig {{ minSdk = 24 }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
}}
kotlin {{
    compilerOptions {{
        allWarningsAsErrors.set(true)
    }}
}}
{core_deps}
dependencies {{
    implementation(ui.coroutines.core)
    implementation(ui.coroutines.android)
    implementation(platform(ui.compose.bom))
    implementation(ui.compose.ui)
}}""",
    )


def compose(root, blocks, ref):
    module = root / "compose"
    source = "examples/compose/"
    share = "src/main/java/mobi/parchment/compose/ParchmentShelf.kt"
    compose_catalog = git_show(ref, source + "gradle/libs.versions.toml")
    put(root / "gradle/compose.versions.toml", compose_catalog)
    layout = "src/main/res/layout/compose_shelf.xml"
    library = git_object_type(f"{ref}:compose/{share}") == "blob"
    namespace = "mobi.parchment.compose.library" if library else "mobi.parchment.compose"
    if library:
        for full_path in git_list_tree(ref, "compose/src/main"):
            rel_path = full_path.removeprefix("compose/")
            put(module / rel_path, git_show(ref, full_path))
    else:
        for path in (share, layout):
            put(module / path, git_show(ref, source + path))
        if git_object_type(f"{ref}:compose") == "tree":
            state = "src/main/java/mobi/parchment/compose/ShelfState.kt"
            put(module / state, git_show(ref, "compose/" + state))
    if not (module / "src/main/AndroidManifest.xml").exists():
        put(module / "src/main/AndroidManifest.xml", "<manifest/>")
    put(
        module / "src/main/java/mobi/parchment/compose/PrintShelf.kt",
        f"""// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

{blocks.fragment("composable", "kotlin")}""",
    )
    core_deps = _core_dependency_block(blocks)
    extra_deps = []
    if re.search(r"^\s*compose-runtime\s*=", compose_catalog, re.MULTILINE):
        extra_deps.append("    implementation(ui.compose.runtime)")
    if re.search(r"^\s*androidx-core\s*=", compose_catalog, re.MULTILINE):
        extra_deps.append("    implementation(ui.androidx.core)")
    if re.search(r"^\s*pooling-container\s*=", compose_catalog, re.MULTILINE):
        extra_deps.append("    implementation(ui.pooling.container)")
    extra_deps_block = ("\n" + "\n".join(extra_deps)) if extra_deps else ""
    put(
        module / "build.gradle.kts",
        f"""plugins {{
    alias(libs.plugins.android.library)
    alias(ui.plugins.compose.compiler)
}}
android {{
    namespace = "{namespace}"
    compileSdk {{ version = release(37) {{ minorApiLevel = 1 }} }}
    defaultConfig {{ minSdk = 24 }}
    buildFeatures {{ compose = true }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
}}
kotlin {{
    compilerOptions {{
        allWarningsAsErrors.set(true)
    }}
}}
{core_deps}
dependencies {{
    implementation(platform(ui.compose.bom))
    implementation(ui.compose.ui)
    implementation(ui.compose.saveable){extra_deps_block}
}}""",
    )
    return core_deps


def fragments(root, blocks, preview, meta):
    shell_commands(blocks, preview, meta)
    main = root / "app/src/main"
    app = main / "java/com/example/coast"
    ref = meta["next" if preview else "stable"]["ref"]
    layouts(main, blocks, preview)
    put(
        app / "GuideFragments.java",
        fill_template(
            "GuideFragments",
            blocks,
            {"listener": ("listener_type", "listener_bind", "listView.setOnScrollListener(")},
        ),
    )
    put(
        app / "PreviewFragments.java",
        fill_template(
            "PreviewFragments",
            blocks,
            {
                "layouts": ("layouts_type", "layouts_bind", "gallery.setSectionLayoutLookup("),
                "scrub": ("scrub_type", "scrub_bind", "scrubber.setOnSectionScrubListener("),
                "tail": ("tail_follow", "tail_clear", "// When the reader turns off following:"),
            },
        ),
    )
    if preview:
        put(app / "NextFeatureFragments.java", next_feature_fragments(blocks))
        put(app / "NextTutorialFragments.java", next_tutorial_fragments(blocks, ref))
    bridge = root / "bridge"
    put(
        bridge / "src/main/res/values/ids.xml",
        """<resources>
        <item type="id" name="recycler_gallery"/>
        <item type="id" name="prints"/>
    </resources>""",
    )
    put(
        bridge / "src/main/java/com/example/coast/BridgeFragments.java",
        fill_template("BridgeFragments", blocks, {}),
    )
    if preview:
        put(
            bridge / "src/main/java/com/example/coast/NextBridgeManager.java",
            fill_template(
                "NextBridgeManager",
                blocks,
                {
                    "manager": (
                        "manager_imports",
                        "manager_body",
                        "GridPatternGroupDefinition group =",
                    ),
                },
            ),
        )
    android_tests(bridge, blocks, ref)
    core_deps = compose(root, blocks, ref)
    if preview:
        compose_native(root, blocks, ref, core_deps)
        coroutines(root, blocks, ref, core_deps)
