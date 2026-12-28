"""Check the build version, release notes, documentation manifest, and consumer installation examples."""

import argparse
import json
import os
import re
import subprocess
from datetime import date
from pathlib import Path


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
    r'providers\s*\.\s*gradleProperty\s*\(\s*"([^"]+)"\s*\)\s*\.\s*get\s*\(\s*\)'
)
BOM_CONSTRAINT_API = re.compile(r'\bapi\s*\(\s*"([^"]+)"\s*\)')
BOM_EXPECTED_ARTIFACTS = (
    "parchment",
    "parchment-recyclerview",
    "parchment-adpf",
    "parchment-layout-compiler",
)
LINT_REGISTRY_ATTR = re.compile(
    r'"Lint-Registry-v2"\s+to\s+"mobi\.parchment\.lint\.ParchmentIssueRegistry"'
)


def semver(version):
    return tuple(map(int, version.split(".")))


def strip_kotlin_comments(source):
    out = []
    i = 0
    length = len(source)
    block_depth = 0
    in_string = False
    while i < length:
        ch = source[i]
        nxt = source[i + 1] if i + 1 < length else ""
        if block_depth:
            if ch == "/" and nxt == "*":
                block_depth += 1
                i += 2
            elif ch == "*" and nxt == "/":
                block_depth -= 1
                i += 2
            else:
                if ch == "\n":
                    out.append("\n")
                i += 1
        elif in_string:
            out.append(ch)
            if ch == "\\" and i + 1 < length:
                out.append(nxt)
                i += 2
            else:
                if ch == '"':
                    in_string = False
                i += 1
        elif ch == '"':
            in_string = True
            out.append(ch)
            i += 1
        elif ch == "/" and nxt == "/":
            while i < length and source[i] != "\n":
                i += 1
        elif ch == "/" and nxt == "*":
            block_depth = 1
            i += 2
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def split_kotlin_args(call_args):
    args = []
    current = []
    depth = 0
    in_string = False
    i = 0
    length = len(call_args)
    while i < length:
        ch = call_args[i]
        if in_string:
            current.append(ch)
            if ch == "\\" and i + 1 < length:
                current.append(call_args[i + 1])
                i += 2
                continue
            if ch == '"':
                in_string = False
        elif ch == '"':
            in_string = True
            current.append(ch)
        elif ch in "([{":
            depth += 1
            current.append(ch)
        elif ch in ")]}":
            depth = max(0, depth - 1)
            current.append(ch)
        elif ch == "," and depth == 0:
            part = "".join(current).strip()
            if part:
                args.append(part)
            current = []
        else:
            current.append(ch)
        i += 1
    tail = "".join(current).strip()
    if tail:
        args.append(tail)
    return args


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
    read_props = set(BOM_GRADLE_PROPERTY.findall(uncommented))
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
        if not group_expr.startswith("$"):
            raise ValueError(
                f"bom/build.gradle.kts constraint {coord!r} must interpolate GROUP rather than hardcoding group"
            )
        if not version_expr.startswith("$"):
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
    except (ValueError, TypeError, KeyError, OSError) as error:
        parser.exit(1, f"{error}\n")
