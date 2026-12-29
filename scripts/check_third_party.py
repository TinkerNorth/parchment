# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Check the offline attribution inventory from Gradle and npm metadata."""

from __future__ import annotations

import argparse
from collections import Counter, defaultdict
import json
import os
from pathlib import Path
import sys
import tomllib


DOCS = Path("docs/third-party")
SKIP = {".git", ".gradle", ".kotlin", ".cxx", "build", "out", "node_modules", "planning"}


def gradle_files(root: Path) -> list[Path]:
    locks = []
    for directory, subdirs, files in os.walk(root):
        subdirs[:] = [name for name in subdirs if name not in SKIP]
        for name in files:
            if name.endswith("gradle.lockfile"):
                locks.append((Path(directory) / name).relative_to(root))
    return sorted(locks)


def gradle_rows(root: Path) -> list[str]:
    origins = defaultdict(list)
    lines = [
        "## Gradle",
        "",
        "| Lockfile | Coordinates | Empty configurations |",
        "| --- | ---: | --- |",
    ]
    for path in gradle_files(root):
        count = 0
        empty = ""
        for row in (root / path).read_text(encoding="utf-8").splitlines():
            if not row or row.startswith("#"):
                continue
            gav, separator, scopes = row.partition("=")
            if gav == "empty" and separator:
                empty = scopes.replace(",", ", ")
                continue
            if not scopes or gav.count(":") != 2 or not all(gav.split(":")):
                raise ValueError(f"Invalid {path} row: {row!r}")
            origins[gav].append(path.parent.as_posix())
            count += 1
        lines.append(f"| [{path}](../../{path}) | {count} | {empty or '—'} |")

    catalog = tomllib.loads((root / "gradle/libs.versions.toml").read_text(encoding="utf-8"))
    for lib in catalog["libraries"].values():
        module = lib.get("module") or f"{lib['group']}:{lib['name']}"
        if module.startswith("mobi.parchment:"):
            continue
        version = lib.get("version")
        if not version:  # Managed by a platform such as the Compose BOM.
            if not any(key.rsplit(":", 1)[0] == module for key in origins):
                raise ValueError(f"No locked version for {module}")
            continue
        if isinstance(version, dict):
            version = catalog["versions"][version["ref"]]
        origins[f"{module}:{version}"].append("catalog")

    licenses = {}
    reviews = tomllib.loads((root / DOCS / "gradle-licenses.toml").read_text(encoding="utf-8"))
    for label, coordinates in reviews.items():
        for gav in coordinates:
            if not label.strip() or gav in licenses:
                raise ValueError(f"Missing or duplicate license review for {gav}")
            licenses[gav] = label
    if origins.keys() != licenses.keys():
        raise ValueError(
            f"Review {DOCS}/gradle-licenses.toml\n"
            f"Missing: {sorted(origins.keys() - licenses.keys())}\n"
            f"Unused: {sorted(licenses.keys() - origins.keys())}"
        )

    lines.extend([
        "",
        "Each directory identifies the lockfile above. Follow it for the exact compile,",
        "runtime or test configuration. The label `catalog` marks explicit version",
        "pins in the [library catalog](../../gradle/libs.versions.toml).",
        "Versionless Compose aliases take their versions from the locked graph.",
        "",
        "| Maven coordinate | Reviewed license or notice | Lock directories and pins |",
        "| --- | --- | --- |",
    ])
    for gav, sources in sorted(origins.items()):
        lines.append(f"| `{gav}` | {licenses[gav]} | {', '.join(sources)} |")
    return lines


def npm_rows(root: Path) -> list[str]:
    packages = json.loads((root / "website/package-lock.json").read_text(encoding="utf-8"))["packages"]
    manifest = json.loads((root / "website/package.json").read_text(encoding="utf-8"))
    declared = {}
    for key, kind in (("dependencies", "direct"), ("devDependencies", "direct dev")):
        if manifest.get(key, {}) != packages[""].get(key, {}):
            raise ValueError(f"website/package.json {key} differ from package-lock.json")
        for name in manifest.get(key, {}):
            path = f"node_modules/{name}"
            if path not in packages:
                raise ValueError(f"Missing locked package for {name}")
            declared[path] = kind

    entries = Counter()
    for path, package in packages.items():
        if not path:
            continue
        name = package.get("name") or path.rsplit("node_modules/", 1)[-1]
        if not package.get("version") or not package.get("license", "").strip():
            raise ValueError(f"Missing npm version or license for {path}")
        kind = declared.get(path, "transitive")
        entries[name, package["version"], package["license"], kind] += 1

    lines = [
        "## Website",
        "",
        f"The [npm lockfile](../../website/package-lock.json) lists {sum(entries.values())} external",
        "package locations, including nested and optional platform packages. Counts",
        "combine matching locations. License expressions come from the lockfile.",
        "",
        "| Package | Version | License | Dependency | Locations |",
        "| --- | --- | --- | --- | ---: |",
    ]
    for (name, version, label, kind), count in sorted(entries.items()):
        lines.append(f"| `{name}` | {version} | {label} | {kind} | {count} |")
    return lines


def render(root: Path) -> str:
    return "\n".join([
        "# Third-party dependency inventory",
        "",
        "See [third-party attributions](../../THIRD_PARTY.md) for scope, source notices",
        "and review instructions. Regenerate with `python3 scripts/check_third_party.py --write`.",
        "",
        *gradle_rows(root),
        "",
        *npm_rows(root),
        "",
    ])


def check(root: Path, *, write: bool) -> None:
    expected = render(root)
    output = root / DOCS / "inventory.md"
    if write:
        output.write_text(expected, encoding="utf-8")
    elif not output.is_file() or output.read_text(encoding="utf-8") != expected:
        raise ValueError(f"{output} is missing or stale. Run python3 scripts/check_third_party.py --write")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true", help="regenerate the reviewed inventory")
    args = parser.parse_args()
    try:
        check(Path(__file__).resolve().parents[1], write=args.write)
    except (OSError, KeyError, ValueError) as error:
        sys.exit(str(error))
