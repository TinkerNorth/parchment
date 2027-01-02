# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""KDoc tag validation, source-root scanning, and Markdown API generation."""

from __future__ import annotations

from collections.abc import Sequence
import dataclasses
from pathlib import Path
import re

from parchment_verify.kdoc_lexer import _TYPE_KEYWORDS
from parchment_verify.kdoc_parser import PublicDeclaration, parse_kotlin_file


_BLOCK_TAG_RE = re.compile(
    r"^@(param|property|return|throws|exception|sample|see|since|constructor|receiver|author|suppress)\b(.*)$"
)

_UNIT_RETURN_TYPES: frozenset[str] = frozenset({"Unit", "kotlin.Unit", "Nothing", "kotlin.Nothing"})


@dataclasses.dataclass(frozen=True)
class KDocViolation:
    """A single KDoc completeness or tag-consistency violation."""

    file: Path
    line: int
    qualified_name: str
    message: str

    def format(self, display_root: Path | None = None) -> str:
        rel = self.file
        if display_root is not None:
            try:
                rel = self.file.relative_to(display_root)
            except ValueError:
                rel = self.file
        return f"{rel}:{self.line}: {self.qualified_name}: {self.message}"


@dataclasses.dataclass(frozen=True)
class KDocCheckResult:
    """Aggregated declarations and violations across scanned Kotlin source roots."""

    scanned_files: tuple[Path, ...]
    declarations: tuple[PublicDeclaration, ...]
    violations: tuple[KDocViolation, ...]
    display_root: Path | None = None


def _clean_kdoc_lines(raw_kdoc: str) -> list[str]:
    body = raw_kdoc.strip()
    if body.startswith("/**"):
        body = body[3:]
    if body.endswith("*/"):
        body = body[:-2]
    cleaned: list[str] = []
    for raw_line in body.splitlines():
        line = raw_line.strip()
        if line.startswith("*"):
            line = line[1:]
            if line.startswith(" "):
                line = line[1:]
        cleaned.append(line.rstrip())
    return cleaned


def _parse_kdoc(raw_kdoc: str) -> tuple[str, list[tuple[str, str]]]:
    """Return (summary_text, [(tag_name, tag_body), ...]) from a raw KDoc block."""
    summary_lines: list[str] = []
    tags: list[tuple[str, list[str]]] = []

    for line in _clean_kdoc_lines(raw_kdoc):
        match = _BLOCK_TAG_RE.match(line)
        if match:
            tags.append((match.group(1), [match.group(2).strip()]))
        elif tags:
            if line:
                tags[-1][1].append(line)
        else:
            summary_lines.append(line)

    summary = "\n".join(summary_lines).strip()
    parsed_tags = [(tag, " ".join(part for part in parts if part).strip()) for tag, parts in tags]
    return summary, parsed_tags


def _split_named_tag(body: str) -> tuple[str, str]:
    stripped = body.strip()
    if not stripped:
        return "", ""
    parts = stripped.split(None, 1)
    name = parts[0]
    if len(name) >= 2 and name.startswith("[") and name.endswith("]"):
        name = name[1:-1]
    name = name.strip("`")
    desc = parts[1].strip() if len(parts) > 1 else ""
    return name, desc


def _validate_named_tag(
    decl: PublicDeclaration,
    *,
    tag_name: str,
    body: str,
    seen: set[str],
    valid_names: set[str],
    stale_label: str,
    violations: list[KDocViolation],
) -> None:
    name, desc = _split_named_tag(body)
    if not name:
        violations.append(
            KDocViolation(
                file=decl.file,
                line=decl.line,
                qualified_name=decl.qualified_name,
                message=f"Blank @{tag_name} tag without {tag_name if tag_name == 'property' else 'parameter'} name",
            )
        )
        return
    if name in seen:
        violations.append(
            KDocViolation(
                file=decl.file,
                line=decl.line,
                qualified_name=decl.qualified_name,
                message=f"Duplicate @{tag_name} '{name}'",
            )
        )
    else:
        seen.add(name)
    if not desc:
        violations.append(
            KDocViolation(
                file=decl.file,
                line=decl.line,
                qualified_name=decl.qualified_name,
                message=f"Blank @{tag_name} '{name}' description",
            )
        )
    if name not in valid_names:
        violations.append(
            KDocViolation(
                file=decl.file,
                line=decl.line,
                qualified_name=decl.qualified_name,
                message=f"Stale @{tag_name} '{name}' does not match {stale_label} {sorted(valid_names)}",
            )
        )


def validate_declarations(
    declarations: Sequence[PublicDeclaration],
    *,
    require_tags: bool = False,
) -> tuple[KDocViolation, ...]:
    """Validate KDoc presence, non-emptiness, and @param/@property/@return consistency."""
    violations: list[KDocViolation] = []

    for decl in declarations:
        if decl.kdoc is None:
            violations.append(
                KDocViolation(
                    file=decl.file,
                    line=decl.line,
                    qualified_name=decl.qualified_name,
                    message=f"Missing KDoc block on public {decl.kind}",
                )
            )
            continue

        summary, tags = _parse_kdoc(decl.kdoc)
        if not summary:
            violations.append(
                KDocViolation(
                    file=decl.file,
                    line=decl.line,
                    qualified_name=decl.qualified_name,
                    message=f"Empty KDoc summary on public {decl.kind}",
                )
            )

        valid_params = set(decl.params) | set(decl.type_params)
        seen_params: set[str] = set()
        seen_properties: set[str] = set()
        seen_return = False

        for tag, body in tags:
            if tag == "param":
                _validate_named_tag(
                    decl,
                    tag_name="param",
                    body=body,
                    seen=seen_params,
                    valid_names=valid_params,
                    stale_label="declared parameters",
                    violations=violations,
                )
            elif tag == "property":
                _validate_named_tag(
                    decl,
                    tag_name="property",
                    body=body,
                    seen=seen_properties,
                    valid_names=set(decl.params),
                    stale_label="primary constructor properties",
                    violations=violations,
                )
            elif tag == "return":
                if seen_return:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message="Duplicate @return tag",
                        )
                    )
                seen_return = True
                if not body:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message="Blank @return tag",
                        )
                    )

        if require_tags:
            documented_params = seen_params | seen_properties
            for tp in decl.type_params:
                if tp not in seen_params:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=f"Missing @param tag for type parameter '{tp}'",
                        )
                    )
            for param in decl.params:
                if param not in documented_params:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=f"Missing @param/@property tag for parameter '{param}'",
                        )
                    )
            if (
                decl.kind == "fun"
                and decl.return_type is not None
                and decl.return_type.strip() not in _UNIT_RETURN_TYPES
                and not seen_return
            ):
                violations.append(
                    KDocViolation(
                        file=decl.file,
                        line=decl.line,
                        qualified_name=decl.qualified_name,
                        message=f"Missing @return tag on non-Unit function returning {decl.return_type}",
                    )
                )

    return tuple(violations)


def check_source_roots(
    source_roots: Sequence[Path],
    *,
    display_root: Path | None = None,
    require_tags: bool = False,
) -> KDocCheckResult:
    """Scan Kotlin files under source_roots and validate all public KDoc blocks."""
    kt_files: list[Path] = []
    for root in source_roots:
        if not root.exists():
            raise ValueError(f"Kotlin source root does not exist: {root}")
        if root.is_file():
            if root.suffix != ".kt":
                raise ValueError(f"Expected a .kt file or directory: {root}")
            kt_files.append(root)
        else:
            kt_files.extend(sorted(root.rglob("*.kt")))
    unique_files = tuple(sorted(set(kt_files)))
    if not unique_files:
        raise ValueError(f"No .kt source files found under: {[str(r) for r in source_roots]}")

    all_decls: list[PublicDeclaration] = []
    for path in unique_files:
        all_decls.extend(parse_kotlin_file(path))
    violations = validate_declarations(all_decls, require_tags=require_tags)
    return KDocCheckResult(
        scanned_files=unique_files,
        declarations=tuple(all_decls),
        violations=violations,
        display_root=display_root,
    )


def format_markdown_api_reference(result: KDocCheckResult) -> str:
    """Deterministically generate a Markdown API reference grouped by package and type."""
    lines = [
        "# Kotlin API reference",
        "",
        f"Generated offline from {len(result.scanned_files)} Kotlin source file(s) "
        f"({len(result.declarations)} public declarations).",
        "",
    ]

    by_package: dict[str, list[PublicDeclaration]] = {}
    for decl in result.declarations:
        by_package.setdefault(decl.package or "<root>", []).append(decl)

    for pkg in sorted(by_package):
        lines.append(f"## Package `{pkg}`")
        lines.append("")
        decls = by_package[pkg]
        top_types = sorted(
            (d for d in decls if not d.owner and d.kind in (_TYPE_KEYWORDS | {"typealias"})),
            key=lambda d: (d.name, d.signature),
        )
        top_callables = sorted(
            (d for d in decls if not d.owner and d.kind not in (_TYPE_KEYWORDS | {"typealias"})),
            key=lambda d: (d.name, d.signature),
        )
        members_by_type: dict[str, list[PublicDeclaration]] = {}
        for d in decls:
            if d.owner:
                top_owner = d.owner.split(".", 1)[0]
                members_by_type.setdefault(top_owner, []).append(d)

        for typ in top_types:
            lines.append(f"### `{typ.signature}`")
            lines.append("")
            if typ.kdoc:
                summary, tags = _parse_kdoc(typ.kdoc)
                if summary:
                    lines.append(summary)
                    lines.append("")
                emitted_tag = False
                for tag, body in tags:
                    if tag in ("param", "property", "return") and body:
                        lines.append(f"- `@{tag}` {body}")
                        emitted_tag = True
                if emitted_tag:
                    lines.append("")
            members = sorted(
                members_by_type.get(typ.name, ()),
                key=lambda m: (m.owner, m.name, m.signature),
            )
            if members:
                lines.append("**Public members:**")
                lines.append("")
                for member in members:
                    prefix = f"{member.owner}." if "." in member.owner else ""
                    summary = _parse_kdoc(member.kdoc)[0] if member.kdoc else ""
                    first_sentence = summary.splitlines()[0] if summary else "_No KDoc._"
                    lines.append(f"- `{prefix}{member.signature}` — {first_sentence}")
                lines.append("")

        if top_callables:
            lines.append("### Top-level functions and properties")
            lines.append("")
            for item in top_callables:
                lines.append(f"- `{item.signature}`")
                if item.kdoc:
                    summary, tags = _parse_kdoc(item.kdoc)
                    if summary:
                        for sline in summary.splitlines():
                            lines.append(f"  {sline}" if sline else "")
                    for tag, body in tags:
                        if tag in ("param", "return") and body:
                            lines.append(f"  - `@{tag}` {body}")
                else:
                    lines.append("  _No KDoc._")
            lines.append("")

    return "\n".join(lines).rstrip() + "\n"
