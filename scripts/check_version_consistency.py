"""Check the build version, release notes, documentation manifest, and consumer installation examples."""

import argparse
from collections import defaultdict
import importlib.util
import json
import os
import re
import subprocess
import sys
import tomllib
from datetime import date
from pathlib import Path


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

from parchment_verify.manifest import BOM_CONSTRAINT_ARTIFACTS  # noqa: E402
from parchment_verify.source_lex import (  # noqa: E402, F401
    split_top_level_commas,
    strip_comments_and_strings,
    strip_kotlin_comments,
)


VERSION = r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}"
COORDINATE_PART = r"[A-Za-z0-9_.-]+"
HEADING = re.compile(rf"## \[({VERSION})\] - (In preparation|\d{{4}}-\d{{2}}-\d{{2}})")
ARTIFACT_ID_ARG = re.compile(r'\bartifactId\s*=\s*"([^"]+)"')
PUBLISHED_RELEASE = re.compile(rf"\bpublished ({VERSION}) release\b")

SAMPLE_VERSION_ASSIGNMENT = re.compile(r"^\s*versionName[ \t]*=[ \t]*(.*)$", re.MULTILINE)
SAMPLE_VERSION_PROPERTY = re.compile(
    r'providers\s*\.\s*gradleProperty\s*\(\s*"VERSION_NAME"\s*\)\s*\.\s*get\s*\(\s*\)\s*;?\s*'
)
LAYOUT_COMPILER_GROUP_ASSIGNMENT = re.compile(r'^\s*group\s*=\s*(?!")\S', re.MULTILINE)
LAYOUT_COMPILER_VERSION_ASSIGNMENT = re.compile(r'^\s*version\s*=\s*(?!")\S', re.MULTILINE)
LAYOUT_COMPILER_HARDCODED_VERSION = re.compile(r'\bversion\s*=\s*"')
LAYOUT_COMPILER_HARDCODED_GROUP = re.compile(r'\bgroup(?:Id)?\s*=\s*"')
LAYOUT_COMPILER_ARCHIVES_NAME = re.compile(
    r'\barchivesName\s*(?:\.\s*set\s*\(|=\s*)\s*"parchment-layout-compiler"'
)
LAYOUT_COMPILER_PLUGIN_ID = re.compile(r'\bid\s*=\s*"([^"]+)"')
BOM_GRADLE_PROPERTY = re.compile(
    r'\bval\s+(\w+)\s*=\s*providers\s*\.\s*gradleProperty\s*\(\s*"([^"]+)"\s*\)\s*\.\s*get\s*\(\s*\)'
)
BOM_CONSTRAINT_API = re.compile(r'\bapi\s*\(\s*"([^"]+)"\s*\)')
BOM_EXPECTED_ARTIFACTS = BOM_CONSTRAINT_ARTIFACTS
LINT_REGISTRY_ATTR = re.compile(
    r'"Lint-Registry-v2"\s+to\s+"mobi\.parchment\.lint\.ParchmentIssueRegistry"'
)
CATALOG_SKIP_DIRS = frozenset({".git", "work", "planning", "build", ".gradle", "node_modules", "website"})
CATALOG_LIBS_CHAIN_RE = re.compile(r"(?<![A-Za-z0-9_.])libs((?:\s*\.\s*[A-Za-z_][A-Za-z0-9_]*)+)")
CATALOG_SEGMENT_RE = re.compile(r"\.\s*([A-Za-z_][A-Za-z0-9_]*)")
CATALOG_FIND_VERSION_RE = re.compile(r'\bfindVersion\s*\(\s*"([^"]+)"\s*\)')
CATALOG_FIND_LIBRARY_RE = re.compile(r'\bfindLibrary\s*\(\s*"([^"]+)"\s*\)')
CATALOG_FIND_PLUGIN_RE = re.compile(r'\bfindPlugin\s*\(\s*"([^"]+)"\s*\)')
CATALOG_FIND_BUNDLE_RE = re.compile(r'\bfindBundle\s*\(\s*"([^"]+)"\s*\)')
CATALOG_ACCESSOR_PROPERTIES = frozenset(
    {"version", "pluginId", "group", "name", "module", "orNull", "isPresent", "versionConstraint"}
)
DEPENDABOT_REQUIRED_GRADLE_DIRS = ("/", "/examples/compose", "/layout-compiler", "/lint")


def semver(version):
    return tuple(map(int, version.split(".")))


def split_kotlin_args(call_args):
    return split_top_level_commas(
        call_args,
        track_angles=False,
        track_strings=True,
        strip_items=True,
        keep_empty=False,
    )


def split_named_kotlin_arg(arg):
    depth = 0
    in_string = False
    i = 0
    length = len(arg)
    while i < length:
        ch = arg[i]
        if in_string:
            if ch == "\\" and i + 1 < length:
                i += 2
                continue
            if ch == '"':
                in_string = False
        elif ch == '"':
            in_string = True
        elif ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth = max(0, depth - 1)
        elif ch == "=" and depth == 0:
            prev = arg[i - 1] if i > 0 else ""
            nxt = arg[i + 1] if i + 1 < length else ""
            if prev not in ("=", "!", "<", ">") and nxt != "=":
                return arg[:i].strip(), arg[i + 1 :].strip()
        i += 1
    return None, arg


def extract_coordinates_calls(source):
    calls = []
    for match in re.finditer(r"\bcoordinates\s*\(", source):
        start = match.end()
        depth = 1
        in_string = False
        i = start
        while i < len(source) and depth > 0:
            ch = source[i]
            if in_string:
                if ch == "\\" and i + 1 < len(source):
                    i += 2
                    continue
                if ch == '"':
                    in_string = False
            elif ch == '"':
                in_string = True
            elif ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    calls.append(source[start:i])
                    break
            i += 1
    return calls


def parse_property(properties, name):
    values = [value.rstrip("\r") for value in re.findall(rf"^{re.escape(name)}=(.+)$", properties, re.MULTILINE)]
    if len(values) != 1 or not re.fullmatch(COORDINATE_PART, values[0]):
        raise ValueError(f"gradle.properties needs one valid {name}")
    return values[0]


def parse_module_artifact_id(build_script, label):
    uncommented = strip_kotlin_comments(build_script)
    ids = [
        artifact_id
        for call_args in extract_coordinates_calls(uncommented)
        for artifact_id in ARTIFACT_ID_ARG.findall(call_args)
    ]
    if len(ids) != 1 or not re.fullmatch(COORDINATE_PART, ids[0]):
        raise ValueError(f'{label} needs one coordinates(artifactId = "...") declaration')
    return ids[0]


def parse_artifacts(properties, recyclerview_build, adpf_build):
    group = parse_property(properties, "GROUP")
    core = parse_property(properties, "POM_ARTIFACT_ID")
    bridge = parse_module_artifact_id(recyclerview_build, "recyclerview/build.gradle.kts")
    adpf = parse_module_artifact_id(adpf_build, "adpf/build.gradle.kts")
    return {"group": group, "core": core, "bridge": bridge, "adpf": adpf}


def check_sample_version(build_script):
    versions = SAMPLE_VERSION_ASSIGNMENT.findall(build_script)
    if len(versions) != 1 or not SAMPLE_VERSION_PROPERTY.fullmatch(versions[0].partition("//")[0]):
        raise ValueError("sample/build.gradle.kts must set versionName once from the VERSION_NAME Gradle property")


def check_layout_compiler_build(layout_compiler_build):
    uncommented = strip_kotlin_comments(layout_compiler_build)
    if '"../gradle.properties"' not in uncommented:
        raise ValueError(
            "layout-compiler/build.gradle.kts must read GROUP and VERSION_NAME from ../gradle.properties"
        )
    for prop in ("GROUP", "VERSION_NAME"):
        if f'"{prop}"' not in uncommented:
            raise ValueError(f"layout-compiler/build.gradle.kts must read {prop} from ../gradle.properties")
    if LAYOUT_COMPILER_HARDCODED_VERSION.search(uncommented):
        raise ValueError("layout-compiler/build.gradle.kts must not hardcode a version literal")
    if LAYOUT_COMPILER_HARDCODED_GROUP.search(uncommented):
        raise ValueError("layout-compiler/build.gradle.kts must not hardcode a group literal")
    if not LAYOUT_COMPILER_GROUP_ASSIGNMENT.search(uncommented):
        raise ValueError("layout-compiler/build.gradle.kts must assign group from GROUP in ../gradle.properties")
    if not LAYOUT_COMPILER_VERSION_ASSIGNMENT.search(uncommented):
        raise ValueError(
            "layout-compiler/build.gradle.kts must assign version from VERSION_NAME in ../gradle.properties"
        )
    artifact_ids = []
    for call_args in extract_coordinates_calls(uncommented):
        parts = split_kotlin_args(call_args)
        for pos, part in enumerate(parts):
            name, value = split_named_kotlin_arg(part)
            if name is not None:
                if name == "groupId" and value.startswith('"'):
                    raise ValueError("layout-compiler/build.gradle.kts must not hardcode a group literal")
                if name == "version" and value.startswith('"'):
                    raise ValueError("layout-compiler/build.gradle.kts must not hardcode a version literal")
                if name == "artifactId":
                    match = re.fullmatch(r'"([^"]+)"', value)
                    if match:
                        artifact_ids.append(match.group(1))
            else:
                if pos == 0 and value.startswith('"'):
                    raise ValueError("layout-compiler/build.gradle.kts must not hardcode a group literal")
                if pos == 1:
                    match = re.fullmatch(r'"([^"]+)"', value)
                    if match:
                        artifact_ids.append(match.group(1))
                if pos == 2 and value.startswith('"'):
                    raise ValueError("layout-compiler/build.gradle.kts must not hardcode a version literal")
    if artifact_ids != ["parchment-layout-compiler"]:
        raise ValueError(
            'layout-compiler/build.gradle.kts needs one coordinates(artifactId = "parchment-layout-compiler") declaration'
        )
    if not LAYOUT_COMPILER_ARCHIVES_NAME.search(uncommented):
        raise ValueError(
            'layout-compiler/build.gradle.kts must set base.archivesName to "parchment-layout-compiler"'
        )
    plugin_ids = LAYOUT_COMPILER_PLUGIN_ID.findall(uncommented)
    if plugin_ids.count("mobi.parchment.layout-compiler") != 1:
        raise ValueError(
            'layout-compiler/build.gradle.kts must declare Gradle plugin id "mobi.parchment.layout-compiler"'
        )


def check_bom_build(bom_build):
    uncommented = strip_kotlin_comments(bom_build)
    read_props = {prop: name for name, prop in BOM_GRADLE_PROPERTY.findall(uncommented)}
    for prop in ("GROUP", "VERSION_NAME"):
        if prop not in read_props:
            raise ValueError(
                f"bom/build.gradle.kts must read {prop} via providers.gradleProperty(\"{prop}\").get()"
            )
    if LAYOUT_COMPILER_HARDCODED_VERSION.search(uncommented):
        raise ValueError("bom/build.gradle.kts must not hardcode a version literal")
    if LAYOUT_COMPILER_HARDCODED_GROUP.search(uncommented):
        raise ValueError("bom/build.gradle.kts must not hardcode a group literal")
    artifact_ids = []
    for call_args in extract_coordinates_calls(uncommented):
        parts = split_kotlin_args(call_args)
        for pos, part in enumerate(parts):
            name, value = split_named_kotlin_arg(part)
            if name is not None:
                if name == "groupId" and value.startswith('"'):
                    raise ValueError("bom/build.gradle.kts must not hardcode a group literal")
                if name == "version" and value.startswith('"'):
                    raise ValueError("bom/build.gradle.kts must not hardcode a version literal")
                if name == "artifactId":
                    match = re.fullmatch(r'"([^"]+)"', value)
                    if match:
                        artifact_ids.append(match.group(1))
            else:
                if pos == 0 and value.startswith('"'):
                    raise ValueError("bom/build.gradle.kts must not hardcode a group literal")
                if pos == 1:
                    match = re.fullmatch(r'"([^"]+)"', value)
                    if match:
                        artifact_ids.append(match.group(1))
                if pos == 2 and value.startswith('"'):
                    raise ValueError("bom/build.gradle.kts must not hardcode a version literal")
    if artifact_ids != ["parchment-bom"]:
        raise ValueError(
            'bom/build.gradle.kts needs one coordinates(artifactId = "parchment-bom") declaration'
        )
    constraints = BOM_CONSTRAINT_API.findall(uncommented)
    found_artifacts = []
    for coord in constraints:
        parts = coord.split(":")
        if len(parts) != 3:
            raise ValueError(f"bom/build.gradle.kts has malformed BOM constraint {coord!r}")
        group_expr, artifact_id, version_expr = parts
        if group_expr not in ("$" + read_props["GROUP"], "${" + read_props["GROUP"] + "}"):
            raise ValueError(
                f"bom/build.gradle.kts constraint {coord!r} must interpolate GROUP rather than hardcoding group"
            )
        if version_expr not in ("$" + read_props["VERSION_NAME"], "${" + read_props["VERSION_NAME"] + "}"):
            raise ValueError(
                f"bom/build.gradle.kts constraint {coord!r} must interpolate VERSION_NAME rather than hardcoding version"
            )
        found_artifacts.append(artifact_id)
    if sorted(found_artifacts) != sorted(BOM_EXPECTED_ARTIFACTS) or len(found_artifacts) != len(BOM_EXPECTED_ARTIFACTS):
        raise ValueError(
            f"bom/build.gradle.kts constraints {found_artifacts} must match {list(BOM_EXPECTED_ARTIFACTS)}"
        )


def check_lint_build(lint_build):
    uncommented = strip_kotlin_comments(lint_build)
    if '"../gradle.properties"' not in uncommented:
        raise ValueError(
            "lint/build.gradle.kts must read GROUP and VERSION_NAME from ../gradle.properties"
        )
    for prop in ("GROUP", "VERSION_NAME"):
        if f'"{prop}"' not in uncommented:
            raise ValueError(f"lint/build.gradle.kts must read {prop} from ../gradle.properties")
    if LAYOUT_COMPILER_HARDCODED_VERSION.search(uncommented):
        raise ValueError("lint/build.gradle.kts must not hardcode a version literal")
    if LAYOUT_COMPILER_HARDCODED_GROUP.search(uncommented):
        raise ValueError("lint/build.gradle.kts must not hardcode a group literal")
    if not LAYOUT_COMPILER_GROUP_ASSIGNMENT.search(uncommented):
        raise ValueError("lint/build.gradle.kts must assign group from GROUP in ../gradle.properties")
    if not LAYOUT_COMPILER_VERSION_ASSIGNMENT.search(uncommented):
        raise ValueError("lint/build.gradle.kts must assign version from VERSION_NAME in ../gradle.properties")
    if not LINT_REGISTRY_ATTR.search(uncommented):
        raise ValueError(
            'lint/build.gradle.kts must declare manifest attribute "Lint-Registry-v2" to '
            '"mobi.parchment.lint.ParchmentIssueRegistry"'
        )


def check_readme_coordinates(
    readme, recyclerview_readme, published, artifacts, adpf_readme=None, layout_compiler_readme=None
):
    group = re.escape(artifacts["group"])
    core = re.escape(artifacts["core"])
    bridge = re.escape(artifacts["bridge"])
    adpf = re.escape(artifacts["adpf"])
    direct_core = re.compile(rf'implementation\("{group}:{core}:([^"]+)"\)')
    catalog_core = re.compile(
        rf'\b{core}\s*=\s*\{{\s*group\s*=\s*"{group}",\s*name\s*=\s*"{core}",\s*version\s*=\s*"([^"]+)"\s*\}}'
    )
    direct_bridge = re.compile(rf'implementation\("{group}:{bridge}:([^"]+)"\)')
    catalog_bridge = re.compile(
        rf'\b{bridge}\s*=\s*\{{\s*group\s*=\s*"{group}",\s*name\s*=\s*"{bridge}",\s*version\s*=\s*"([^"]+)"\s*\}}'
    )
    direct_adpf = re.compile(rf'implementation\("{group}:{adpf}:([^"]+)"\)')
    plugin_decl = re.compile(r'id\("mobi\.parchment\.layout-compiler"\)\s+version\s+"([^"]+)"')
    any_coordinate = re.compile(
        rf"(?:{group}:(?:{core}|{bridge}|{adpf}|parchment-layout-compiler)|"
        r"mobi\.parchment\.layout-compiler:mobi\.parchment\.layout-compiler\.gradle\.plugin):"
        r"([A-Za-z0-9][A-Za-z0-9._+-]*[A-Za-z0-9]|[A-Za-z0-9])"
    )

    for example in (direct_core, catalog_core, direct_bridge, catalog_bridge):
        if example.findall(readme) != [published]:
            raise ValueError(
                f"README installation examples must each reference {published} once "
                f"for {artifacts['core']} and {artifacts['bridge']}"
            )
    if PUBLISHED_RELEASE.findall(readme) != [published]:
        raise ValueError(f"README must reference the published {published} release once")
    if any(version != published for version in any_coordinate.findall(readme)):
        raise ValueError(f"All README Maven coordinates must reference {published}")

    if direct_bridge.findall(recyclerview_readme) != [published]:
        raise ValueError(
            f"recyclerview/README.md installation example must reference "
            f"{artifacts['group']}:{artifacts['bridge']}:{published} once"
        )
    if any(version != published for version in any_coordinate.findall(recyclerview_readme)):
        raise ValueError(f"All recyclerview/README.md Maven coordinates must reference {published}")

    if adpf_readme is not None:
        if direct_adpf.findall(adpf_readme) != [published]:
            raise ValueError(
                f"adpf/README.md installation example must reference "
                f"{artifacts['group']}:{artifacts['adpf']}:{published} once"
            )
        if any(version != published for version in any_coordinate.findall(adpf_readme)):
            raise ValueError(f"All adpf/README.md Maven coordinates must reference {published}")

    if layout_compiler_readme is not None:
        if plugin_decl.findall(layout_compiler_readme) != [published]:
            raise ValueError(
                f'layout-compiler/README.md plugin example must reference '
                f'id("mobi.parchment.layout-compiler") version "{published}" once'
            )
        if any(version != published for version in any_coordinate.findall(layout_compiler_readme)):
            raise ValueError(f"All layout-compiler/README.md Maven coordinates must reference {published}")


def check_versions(
    properties,
    changelog,
    readme,
    recyclerview_build,
    recyclerview_readme,
    adpf_build,
    tag=None,
    adpf_readme=None,
    layout_compiler_readme=None,
):
    artifacts = parse_artifacts(properties, recyclerview_build, adpf_build)
    versions = [value.rstrip("\r") for value in re.findall(r"^VERSION_NAME=(.*)$", properties, re.MULTILINE)]
    if len(versions) != 1 or not re.fullmatch(VERSION, versions[0]):
        raise ValueError("gradle.properties needs one X.Y.Z VERSION_NAME")
    build_version = versions[0]
    if tag is not None and tag != build_version:
        raise ValueError(f"tag {tag} differs from VERSION_NAME {build_version}")

    lines = [line for line in changelog.splitlines() if line.startswith("## [")]
    if lines[:1] == ["## [Unreleased]"]:
        lines = lines[1:]
    headings = [HEADING.fullmatch(line) for line in lines]
    if not headings or not all(headings):
        raise ValueError("Each CHANGELOG version heading needs a version and a date or 'In preparation'")
    for heading in headings:
        if heading[2] != "In preparation":
            try:
                date.fromisoformat(heading[2])
            except ValueError as error:
                raise ValueError(f"Invalid release date {heading[2]} for {heading[1]}") from error
    if headings[0][1] != build_version:
        raise ValueError("The newest CHANGELOG version must match VERSION_NAME")
    numbers = [semver(heading[1]) for heading in headings]
    if numbers != sorted(set(numbers), reverse=True):
        raise ValueError("CHANGELOG versions must be unique and newest first")
    if any(heading[2] == "In preparation" for heading in headings[1:]):
        raise ValueError("Only the newest CHANGELOG version may be in preparation")
    published_heading = next((heading for heading in headings if heading[2] != "In preparation"), None)
    if published_heading is None:
        raise ValueError("The installation guide needs a published version")
    published, release_date = published_heading[1], published_heading[2]
    check_readme_coordinates(
        readme,
        recyclerview_readme,
        published,
        artifacts,
        adpf_readme=adpf_readme,
        layout_compiler_readme=layout_compiler_readme,
    )
    return published, release_date, artifacts


def resolve_tag_commit(root, version):
    if not (root / ".git").exists():
        return None
    result = subprocess.run(
        ["git", "rev-parse", "--verify", "--quiet", f"refs/tags/{version}^{{commit}}"],
        cwd=root,
        env={**os.environ, "GIT_CONFIG_GLOBAL": os.devnull},
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return None
    commit = result.stdout.strip()
    return commit or None


def check_documentation(manifest, release, catalogs, artifacts, tag_commit=None):
    stable = manifest["stable"]
    preview = manifest["next"]
    if (stable["version"], stable["published"]) != release:
        raise ValueError("The stable documentation version and publication date must match CHANGELOG")
    if manifest["artifacts"] != artifacts:
        raise ValueError(
            "Check website/versions.json artifacts against gradle.properties, "
            "recyclerview/build.gradle.kts, and adpf/build.gradle.kts coordinates"
        )
    if not isinstance(stable.get("label"), str) or not stable["label"].strip():
        raise ValueError("website/versions.json stable.label must be a non-empty string")
    if not isinstance(preview.get("label"), str) or not preview["label"].strip():
        raise ValueError("website/versions.json next.label must be a non-empty string")
    if not isinstance(preview.get("status"), str) or not preview["status"].strip():
        raise ValueError("website/versions.json next.status must be a non-empty string")
    local_match = re.fullmatch(rf"({VERSION})-local", preview["localVersion"])
    if not local_match:
        raise ValueError("The Next dependency version must use X.Y.Z-local")
    if semver(local_match[1]) <= semver(stable["version"]):
        raise ValueError(
            f"The Next dependency version {preview['localVersion']} must be strictly greater than stable {stable['version']}"
        )
    for track in (stable, preview):
        if not re.fullmatch(r"[0-9a-f]{40}", track["commit"]) or track["commit"] == "0" * 40:
            raise ValueError("Use a full Git commit for each documentation track")
    if tag_commit is not None and tag_commit != stable["commit"]:
        raise ValueError(
            f"Git tag {stable['version']} resolves to {tag_commit}, "
            f"not website/versions.json stable.commit {stable['commit']}"
        )
    for catalog in catalogs:
        for channel, ref in (("stable", stable["version"]), ("next", preview["commit"])):
            base = f"https://github.com/TinkerNorth/parchment/blob/{ref}/"
            if not catalog[channel] or not all(row["source"].startswith(base) for row in catalog[channel]):
                raise ValueError(f"Regenerate the {channel} API and sample catalogs for {ref}")


def check_website(root, release, artifacts):
    site = root / "website"
    manifest = json.loads((site / "versions.json").read_text(encoding="utf-8"))
    data = site / "src/data"
    catalogs = [json.loads((data / name).read_text(encoding="utf-8")) for name in ("api.json", "samples.json")]
    tag_commit = resolve_tag_commit(root, manifest["stable"]["version"])
    check_documentation(manifest, release, catalogs, artifacts, tag_commit=tag_commit)


def _catalog_alias_segments(alias):
    return tuple(part for part in re.split(r"[-_.]", alias) if part)


def _match_catalog_chain(seg_pairs, table):
    first_call_idx = len(seg_pairs)
    for idx, (_, is_call) in enumerate(seg_pairs):
        if is_call:
            first_call_idx = idx
            break
    non_call = tuple(name for name, _ in seg_pairs[:first_call_idx])
    for length in range(len(non_call), 0, -1):
        prefix = non_call[:length]
        if prefix in table:
            if length == len(non_call) or non_call[length] in CATALOG_ACCESSOR_PROPERTIES:
                return table[prefix]
            return None
    return None


def collect_gradle_catalog_sources(root):
    root_path = Path(root)
    sources = {}
    for dirpath, dirnames, filenames in os.walk(root_path):
        dirnames[:] = sorted(name for name in dirnames if name not in CATALOG_SKIP_DIRS)
        rel_dir = Path(dirpath).relative_to(root_path)
        in_build_logic = bool(rel_dir.parts) and rel_dir.parts[0] == "build-logic"
        for filename in sorted(filenames):
            if filename.endswith(".gradle.kts") or (in_build_logic and filename.endswith(".kt")):
                file_path = Path(dirpath) / filename
                rel_path = file_path.relative_to(root_path).as_posix()
                sources[rel_path] = file_path.read_text(encoding="utf-8")
    return sources


def check_catalog_usage(catalog_text, sources):
    catalog = tomllib.loads(catalog_text)
    versions = catalog.get("versions", {})
    libraries = catalog.get("libraries", {})
    plugins = catalog.get("plugins", {})
    bundles = catalog.get("bundles", {})

    version_by_seg = {_catalog_alias_segments(key): key for key in versions}
    library_by_seg = {_catalog_alias_segments(key): key for key in libraries}
    plugin_by_seg = {_catalog_alias_segments(key): key for key in plugins}
    bundle_by_seg = {_catalog_alias_segments(key): key for key in bundles}

    used_versions = set()
    used_libraries = set()
    used_plugins = set()
    used_bundles = set()

    for source in sources.values():
        uncommented = strip_kotlin_comments(source)
        for key in CATALOG_FIND_VERSION_RE.findall(uncommented):
            if key in versions:
                used_versions.add(key)
        for key in CATALOG_FIND_LIBRARY_RE.findall(uncommented):
            if key in libraries:
                used_libraries.add(key)
        for key in CATALOG_FIND_PLUGIN_RE.findall(uncommented):
            if key in plugins:
                used_plugins.add(key)
        for key in CATALOG_FIND_BUNDLE_RE.findall(uncommented):
            if key in bundles:
                used_bundles.add(key)

        code = strip_comments_and_strings(source, is_kotlin=True)
        for match in CATALOG_LIBS_CHAIN_RE.finditer(code):
            chain_start = match.start(1)
            seg_pairs = []
            for seg_match in CATALOG_SEGMENT_RE.finditer(match.group(1)):
                abs_end = chain_start + seg_match.end(1)
                cursor = abs_end
                while cursor < len(code) and code[cursor] in " \t":
                    cursor += 1
                is_call = cursor < len(code) and code[cursor] == "("
                seg_pairs.append((seg_match.group(1), is_call))
            if not seg_pairs:
                continue
            head = seg_pairs[0][0]
            if head == "plugins":
                hit = _match_catalog_chain(seg_pairs[1:], plugin_by_seg)
                if hit is not None:
                    used_plugins.add(hit)
            elif head == "versions":
                hit = _match_catalog_chain(seg_pairs[1:], version_by_seg)
                if hit is not None:
                    used_versions.add(hit)
            elif head == "bundles":
                hit = _match_catalog_chain(seg_pairs[1:], bundle_by_seg)
                if hit is not None:
                    used_bundles.add(hit)
            else:
                hit = _match_catalog_chain(seg_pairs, library_by_seg)
                if hit is not None:
                    used_libraries.add(hit)

    for bundle_key in used_bundles:
        bundle_items = bundles.get(bundle_key, ())
        if isinstance(bundle_items, list):
            for lib_alias in bundle_items:
                if lib_alias in libraries:
                    used_libraries.add(lib_alias)

    for table, used_keys in ((libraries, used_libraries), (plugins, used_plugins)):
        for key in used_keys:
            entry = table[key]
            if isinstance(entry, dict):
                version_spec = entry.get("version")
                if isinstance(version_spec, dict) and isinstance(version_spec.get("ref"), str):
                    ref = version_spec["ref"]
                    if ref in versions:
                        used_versions.add(ref)

    unused_sections = []
    for section, defined, used in (
        ("versions", versions, used_versions),
        ("libraries", libraries, used_libraries),
        ("plugins", plugins, used_plugins),
        ("bundles", bundles, used_bundles),
    ):
        missing = sorted(set(defined) - used)
        if missing:
            unused_sections.append(f"[{section}] {', '.join(missing)}")
    if unused_sections:
        raise ValueError(
            "gradle/libs.versions.toml contains unused entries with zero Gradle references: "
            + "; ".join(unused_sections)
        )


def check_version_catalog_usage(root):
    root_path = Path(root)
    catalog_text = (root_path / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    sources = collect_gradle_catalog_sources(root_path)
    if not sources:
        raise ValueError("No Gradle build scripts found when checking gradle/libs.versions.toml usage")
    check_catalog_usage(catalog_text, sources)


def _strip_yaml_comment(line):
    in_single = False
    in_double = False
    i = 0
    while i < len(line):
        ch = line[i]
        if in_double:
            if ch == "\\" and i + 1 < len(line):
                i += 2
                continue
            if ch == '"':
                in_double = False
        elif in_single:
            if ch == "'" and i + 1 < len(line) and line[i + 1] == "'":
                i += 2
                continue
            if ch == "'":
                in_single = False
        else:
            if ch == '"':
                in_double = True
            elif ch == "'":
                in_single = True
            elif ch == "#" and (i == 0 or line[i - 1].isspace()):
                return line[:i].rstrip()
        i += 1
    return line.rstrip()


def _unquote_yaml_scalar(value):
    text = value.strip()
    if len(text) >= 2 and text[0] == text[-1] and text[0] in ('"', "'"):
        inner = text[1:-1]
        if text[0] == "'":
            return inner.replace("''", "'")
        return inner.replace('\\"', '"').replace("\\\\", "\\")
    return text


def _parse_yaml_inline_list(raw):
    text = raw.strip()
    if not (text.startswith("[") and text.endswith("]")):
        raise ValueError(f"Expected YAML inline list, got {raw!r}")
    inner = text[1:-1].strip()
    if not inner:
        return []
    items = []
    buf = []
    in_single = False
    in_double = False
    i = 0
    while i < len(inner):
        ch = inner[i]
        if in_double:
            buf.append(ch)
            if ch == "\\" and i + 1 < len(inner):
                buf.append(inner[i + 1])
                i += 2
                continue
            if ch == '"':
                in_double = False
        elif in_single:
            buf.append(ch)
            if ch == "'" and i + 1 < len(inner) and inner[i + 1] == "'":
                buf.append(inner[i + 1])
                i += 2
                continue
            if ch == "'":
                in_single = False
        else:
            if ch == '"':
                in_double = True
                buf.append(ch)
            elif ch == "'":
                in_single = True
                buf.append(ch)
            elif ch == ",":
                item = _unquote_yaml_scalar("".join(buf))
                if not item:
                    raise ValueError(f"Empty item in YAML list {raw!r}")
                items.append(item)
                buf = []
            else:
                buf.append(ch)
        i += 1
    tail = _unquote_yaml_scalar("".join(buf))
    if not tail:
        raise ValueError(f"Empty trailing item in YAML list {raw!r}")
    items.append(tail)
    return items


def _split_yaml_key_value(content):
    key, sep, rest = content.partition(":")
    if not sep:
        return None, ""
    return key.strip(), rest.strip()


def parse_dependabot_updates(text):
    cleaned = []
    for raw_line in text.splitlines():
        stripped_comment = _strip_yaml_comment(raw_line)
        if not stripped_comment.strip():
            continue
        indent = len(stripped_comment) - len(stripped_comment.lstrip(" "))
        cleaned.append((indent, stripped_comment.lstrip(" ")))

    updates_idx = None
    for idx, (indent, content) in enumerate(cleaned):
        if indent == 0 and content == "updates:":
            updates_idx = idx
            break
    if updates_idx is None:
        raise ValueError(".github/dependabot.yml must declare a top-level updates: list")

    updates = []
    i = updates_idx + 1
    item_indent = None
    while i < len(cleaned):
        indent, content = cleaned[i]
        if indent == 0:
            break
        if item_indent is None:
            if not content.startswith("- "):
                raise ValueError(f".github/dependabot.yml updates must be a YAML sequence, found {content!r}")
            item_indent = indent
        if indent != item_indent or not content.startswith("- "):
            raise ValueError(f"Unexpected indentation in .github/dependabot.yml updates near {content!r}")

        entry = {"package_ecosystem": None, "directory": None, "ignores": []}
        first_kv = content[2:].strip()
        key, val = _split_yaml_key_value(first_kv)
        if key == "package-ecosystem":
            entry["package_ecosystem"] = _unquote_yaml_scalar(val)
        elif key == "directory":
            entry["directory"] = _unquote_yaml_scalar(val)
        i += 1

        field_indent = None
        while i < len(cleaned) and cleaned[i][0] > item_indent:
            f_indent, f_content = cleaned[i]
            if field_indent is None:
                field_indent = f_indent
            if f_indent == field_indent:
                f_key, f_val = _split_yaml_key_value(f_content)
                if f_key == "package-ecosystem":
                    entry["package_ecosystem"] = _unquote_yaml_scalar(f_val)
                    i += 1
                elif f_key == "directory":
                    entry["directory"] = _unquote_yaml_scalar(f_val)
                    i += 1
                elif f_key == "ignore":
                    if f_val:
                        raise ValueError(f"Unsupported inline ignore value in .github/dependabot.yml: {f_val!r}")
                    i += 1
                    ignore_item_indent = None
                    while i < len(cleaned) and cleaned[i][0] > field_indent:
                        ig_indent, ig_content = cleaned[i]
                        if ignore_item_indent is None:
                            if not ig_content.startswith("- "):
                                raise ValueError(
                                    f".github/dependabot.yml ignore: must be a YAML sequence, found {ig_content!r}"
                                )
                            ignore_item_indent = ig_indent
                        if ig_indent != ignore_item_indent or not ig_content.startswith("- "):
                            raise ValueError(
                                f"Unexpected indentation inside .github/dependabot.yml ignore: near {ig_content!r}"
                            )
                        ig_entry = {"dependency_name": None, "versions": [], "update_types": []}
                        sub_key, sub_val = _split_yaml_key_value(ig_content[2:].strip())
                        if sub_key == "dependency-name":
                            ig_entry["dependency_name"] = _unquote_yaml_scalar(sub_val)
                        elif sub_key == "versions" and sub_val:
                            ig_entry["versions"] = _parse_yaml_inline_list(sub_val)
                        elif sub_key == "update-types" and sub_val:
                            ig_entry["update_types"] = _parse_yaml_inline_list(sub_val)
                        i += 1

                        while i < len(cleaned) and cleaned[i][0] > ignore_item_indent:
                            s_indent, s_content = cleaned[i]
                            s_key, s_val = _split_yaml_key_value(s_content)
                            if s_key == "dependency-name":
                                ig_entry["dependency_name"] = _unquote_yaml_scalar(s_val)
                                i += 1
                            elif s_key in ("versions", "update-types"):
                                target_field = "versions" if s_key == "versions" else "update_types"
                                if s_val:
                                    ig_entry[target_field] = _parse_yaml_inline_list(s_val)
                                    i += 1
                                else:
                                    i += 1
                                    block_items = []
                                    while i < len(cleaned) and cleaned[i][0] > s_indent:
                                        _, b_content = cleaned[i]
                                        if not b_content.startswith("- "):
                                            raise ValueError(
                                                f"Expected list item under {s_key}: in .github/dependabot.yml, "
                                                f"found {b_content!r}"
                                            )
                                        block_items.append(_unquote_yaml_scalar(b_content[2:]))
                                        i += 1
                                    ig_entry[target_field] = block_items
                            else:
                                i += 1

                        if not ig_entry["dependency_name"]:
                            raise ValueError(".github/dependabot.yml ignore entry is missing dependency-name")
                        entry["ignores"].append(
                            (
                                ig_entry["dependency_name"],
                                tuple(sorted(ig_entry["versions"])),
                                tuple(sorted(ig_entry["update_types"])),
                            )
                        )
                else:
                    i += 1
            else:
                i += 1

        if not entry["package_ecosystem"] or not entry["directory"]:
            raise ValueError(
                ".github/dependabot.yml update entry must declare both package-ecosystem and directory"
            )
        updates.append(entry)

    if not updates:
        raise ValueError(".github/dependabot.yml updates: list must not be empty")
    return updates


def _format_ignore_rule(rule):
    dep_name, versions, update_types = rule
    parts = [dep_name]
    if versions:
        parts.append(f"versions={list(versions)}")
    if update_types:
        parts.append(f"update-types={list(update_types)}")
    return " ".join(parts)


def _catalog_version_ref_groups(catalog_text):
    catalog = tomllib.loads(catalog_text)
    groups = defaultdict(set)
    for entry in catalog.get("libraries", {}).values():
        if not isinstance(entry, dict):
            continue
        version_spec = entry.get("version")
        if not (isinstance(version_spec, dict) and isinstance(version_spec.get("ref"), str)):
            continue
        coord = entry.get("module")
        if not coord and "group" in entry and "name" in entry:
            coord = f"{entry['group']}:{entry['name']}"
        if isinstance(coord, str):
            groups[version_spec["ref"]].add(coord)
    for entry in catalog.get("plugins", {}).values():
        if not isinstance(entry, dict):
            continue
        version_spec = entry.get("version")
        if not (isinstance(version_spec, dict) and isinstance(version_spec.get("ref"), str)):
            continue
        plugin_id = entry.get("id")
        if isinstance(plugin_id, str):
            groups[version_spec["ref"]].add(plugin_id)
    return dict(groups)


def check_dependabot_config(
    dependabot_text,
    catalog_text=None,
    *,
    required_gradle_dirs=DEPENDABOT_REQUIRED_GRADLE_DIRS,
):
    updates = parse_dependabot_updates(dependabot_text)
    gradle_by_dir = {}
    for entry in updates:
        if entry["package_ecosystem"] != "gradle":
            continue
        directory = entry["directory"]
        if directory in gradle_by_dir:
            raise ValueError(f".github/dependabot.yml declares duplicate gradle directory {directory!r}")
        ignores = entry["ignores"]
        if len(ignores) != len(set(ignores)):
            raise ValueError(f".github/dependabot.yml gradle directory {directory!r} has duplicate ignore entries")
        gradle_by_dir[directory] = frozenset(ignores)

    if not gradle_by_dir:
        raise ValueError(".github/dependabot.yml must declare at least one gradle ecosystem")
    missing_dirs = [directory for directory in required_gradle_dirs if directory not in gradle_by_dir]
    if missing_dirs:
        raise ValueError(
            ".github/dependabot.yml is missing required gradle ecosystems: " + ", ".join(missing_dirs)
        )

    reference_dir = "/" if "/" in gradle_by_dir else sorted(gradle_by_dir)[0]
    reference_ignores = gradle_by_dir[reference_dir]
    divergences = []
    for directory, ignores in sorted(gradle_by_dir.items()):
        if ignores == reference_ignores:
            continue
        missing = sorted(reference_ignores - ignores)
        extra = sorted(ignores - reference_ignores)
        details = []
        if missing:
            details.append("missing: " + ", ".join(_format_ignore_rule(r) for r in missing))
        if extra:
            details.append("extra: " + ", ".join(_format_ignore_rule(r) for r in extra))
        divergences.append(f"{directory} ({'; '.join(details)})")
    if divergences:
        raise ValueError(
            f".github/dependabot.yml gradle ignore pins diverge from {reference_dir}: "
            + "; ".join(divergences)
        )

    if catalog_text is not None:
        ref_groups = _catalog_version_ref_groups(catalog_text)
        ignores_by_dep = defaultdict(set)
        for dep_name, versions, update_types in reference_ignores:
            ignores_by_dep[dep_name].add((versions, update_types))
        for version_ref, coords in sorted(ref_groups.items()):
            ignored_coords = sorted(coord for coord in coords if coord in ignores_by_dep)
            if not ignored_coords:
                continue
            expected_constraints = ignores_by_dep[ignored_coords[0]]
            for coord in sorted(coords):
                if ignores_by_dep.get(coord) != expected_constraints:
                    raise ValueError(
                        f".github/dependabot.yml ignores {ignored_coords[0]} for version.ref={version_ref!r} "
                        f"in gradle/libs.versions.toml, so sibling coordinate {coord} must carry identical ignore pins"
                    )


def check_dependabot_gradle_ignores(root):
    root_path = Path(root)
    dependabot_text = (root_path / ".github/dependabot.yml").read_text(encoding="utf-8")
    catalog_text = (root_path / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    check_dependabot_config(dependabot_text, catalog_text)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag", nargs="?")
    root = Path(__file__).resolve().parents[1]
    try:
        published, release_date, artifacts = check_versions(
            (root / "gradle.properties").read_text(encoding="utf-8"),
            (root / "CHANGELOG.md").read_text(encoding="utf-8"),
            (root / "README.md").read_text(encoding="utf-8"),
            (root / "recyclerview/build.gradle.kts").read_text(encoding="utf-8"),
            (root / "recyclerview/README.md").read_text(encoding="utf-8"),
            (root / "adpf/build.gradle.kts").read_text(encoding="utf-8"),
            parser.parse_args().tag,
            adpf_readme=(root / "adpf/README.md").read_text(encoding="utf-8"),
            layout_compiler_readme=(root / "layout-compiler/README.md").read_text(encoding="utf-8"),
        )
        check_sample_version((root / "sample/build.gradle.kts").read_text(encoding="utf-8"))
        check_layout_compiler_build((root / "layout-compiler/build.gradle.kts").read_text(encoding="utf-8"))
        check_bom_build((root / "bom/build.gradle.kts").read_text(encoding="utf-8"))
        check_lint_build((root / "lint/build.gradle.kts").read_text(encoding="utf-8"))
        check_website(root, (published, release_date), artifacts)
        check_version_catalog_usage(root)
        check_dependabot_gradle_ignores(root)
    except (ValueError, TypeError, KeyError, OSError) as error:
        parser.exit(1, f"{error}\n")
