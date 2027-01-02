# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Dependabot Gradle ecosystem ignore-pin synchronization checks."""

from __future__ import annotations

from collections import defaultdict
from pathlib import Path
import tomllib


DEPENDABOT_REQUIRED_GRADLE_DIRS = ("/", "/examples/compose", "/layout-compiler", "/lint")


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


def _parse_ignore_sequence(cleaned, start_idx, field_indent):
    ignores = []
    i = start_idx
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
        ignores.append(
            (
                ig_entry["dependency_name"],
                tuple(sorted(ig_entry["versions"])),
                tuple(sorted(ig_entry["update_types"])),
            )
        )
    return ignores, i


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
                    ignores, i = _parse_ignore_sequence(cleaned, i + 1, field_indent)
                    entry["ignores"].extend(ignores)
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
