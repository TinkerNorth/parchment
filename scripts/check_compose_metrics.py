# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Gate Compose compiler stability and skippability reports (*-classes.txt, *-composables.txt)."""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import io
from pathlib import Path
import re
import struct
import sys
from zipfile import BadZipFile, ZipFile

ACC_PUBLIC = 0x0001
ACC_SYNTHETIC = 0x1000

VISIBILITIES = frozenset(("public", "internal", "private", "protected"))
CLASS_STABILITIES = frozenset(("stable", "unstable", "runtime"))
PARAM_STABILITIES = frozenset(
    ("stable", "unstable", "runtime", "uncertain", "certain", "static", "different", "same")
)
COMPOSABLE_FLAGS = frozenset(
    (
        "restartable",
        "skippable",
        "readonly",
        "inline",
        "replaceable",
        "movable",
        "explicitgroups",
        "open",
        "override",
        "final",
        "abstract",
        "operator",
    )
)

_CLASS_HEADER_RE = re.compile(
    r"^(?:(?P<vis1>public|internal|private|protected)\s+)?"
    r"(?P<stability>stable|unstable|runtime)"
    r"(?:\s+(?P<vis2>public|internal|private|protected))?"
    r"\s+class\s+(?P<name>[^\s{]+)\s*\{$"
)
_RUNTIME_STABILITY_RE = re.compile(r"^<runtime stability>\s*=\s*(.*)$")
_SCHEME_RE = re.compile(r'scheme\("([^"]*)"\)')
_FUN_HEAD_RE = re.compile(
    r"^(?P<prefix>.*?)\bfun\s+(?:<[^>]+>\s+)?(?P<name>`[^`]+`|[^\s(]+)\s*\((?P<rest>.*)$"
)
_PARAM_MODIFIERS = frozenset(
    ("unused", "stable", "unstable", "runtime", "uncertain", "certain", "static", "different", "same")
)
_PARAM_STABILITY_TOKENS = frozenset(("stable", "unstable", "runtime"))
_PARAM_LINE_RE = re.compile(r"^(?P<head>[^:]+?)\s*:\s*(?P<type>.+)$")


@dataclass(frozen=True)
class ClassMetric:
    name: str
    stability: str
    visibility: str
    fields: tuple[str, ...]
    runtime_stability: str | None
    source_file: str


@dataclass(frozen=True)
class ComposableParam:
    name: str
    param_type: str
    stability: str
    unused: bool
    raw: str


@dataclass(frozen=True)
class ComposableMetric:
    name: str
    visibility: str
    restartable: bool
    skippable: bool
    readonly: bool
    inline: bool
    scheme: str | None
    params: tuple[ComposableParam, ...]
    return_type: str | None
    source_file: str


@dataclass(frozen=True)
class ComposeMetricsReport:
    class_files: tuple[Path, ...]
    composable_files: tuple[Path, ...]
    classes: tuple[ClassMetric, ...]
    composables: tuple[ComposableMetric, ...]


@dataclass(frozen=True)
class ComposeMetricsCheckResult:
    public_classes: tuple[ClassMetric, ...]
    unstable_classes: tuple[ClassMetric, ...]
    public_composables: tuple[ComposableMetric, ...]
    restartable_public_composables: tuple[ComposableMetric, ...]
    skippable_restartable_public_composables: tuple[ComposableMetric, ...]
    violations: tuple[str, ...]

    def summary(self) -> str:
        restartable_total = len(self.restartable_public_composables)
        if restartable_total == 0:
            pct_str = "100%"
        else:
            pct = 100.0 * len(self.skippable_restartable_public_composables) / restartable_total
            pct_str = f"{pct:.0f}%" if abs(pct - round(pct)) < 1e-9 else f"{pct:.1f}%"
        return (
            f"{len(self.public_classes)} public classes ({len(self.unstable_classes)} unstable), "
            f"{len(self.public_composables)} public composables ({pct_str} skippable)"
        )


def parse_classes_report(text: str, source_file: str = "<classes>") -> tuple[ClassMetric, ...]:
    classes: list[ClassMetric] = []
    lines = text.splitlines()
    index = 0
    while index < len(lines):
        raw_line = lines[index].strip()
        index += 1
        if not raw_line:
            continue
        match = _CLASS_HEADER_RE.match(raw_line)
        if match is None:
            raise ValueError(f"{source_file}:{index}: Unrecognized class report line: {raw_line!r}")
        vis1 = match.group("vis1")
        vis2 = match.group("vis2")
        if vis1 is not None and vis2 is not None:
            raise ValueError(f"{source_file}:{index}: Duplicate visibility on class line: {raw_line!r}")
        visibility = vis1 or vis2 or "public"
        stability = match.group("stability")
        name = match.group("name")

        fields: list[str] = []
        runtime_stability: str | None = None
        closed = False
        while index < len(lines):
            body_line = lines[index].strip()
            index += 1
            if not body_line:
                continue
            if body_line == "}":
                closed = True
                break
            runtime_match = _RUNTIME_STABILITY_RE.match(body_line)
            if runtime_match is not None:
                runtime_value = runtime_match.group(1).strip()
                runtime_stability = runtime_value or None
            else:
                fields.append(body_line)
        if not closed:
            raise ValueError(f"{source_file}: Unclosed class block for {name!r}")
        classes.append(
            ClassMetric(
                name=name,
                stability=stability,
                visibility=visibility,
                fields=tuple(fields),
                runtime_stability=runtime_stability,
                source_file=source_file,
            )
        )
    return tuple(classes)


def _split_top_level_commas(param_text: str) -> list[str]:
    parts: list[str] = []
    current: list[str] = []
    angle_depth = 0
    paren_depth = 0
    bracket_depth = 0
    for ch in param_text:
        if ch == "<":
            angle_depth += 1
        elif ch == ">" and angle_depth > 0:
            angle_depth -= 1
        elif ch == "(":
            paren_depth += 1
        elif ch == ")" and paren_depth > 0:
            paren_depth -= 1
        elif ch == "[":
            bracket_depth += 1
        elif ch == "]" and bracket_depth > 0:
            bracket_depth -= 1
        if ch == "," and angle_depth == 0 and paren_depth == 0 and bracket_depth == 0:
            chunk = "".join(current).strip()
            if chunk:
                parts.append(chunk)
            current = []
        else:
            current.append(ch)
    tail = "".join(current).strip()
    if tail:
        parts.append(tail)
    return parts


def _parse_param(raw_param: str, source_file: str, line_no: int) -> ComposableParam:
    cleaned = raw_param.strip().rstrip(",")
    match = _PARAM_LINE_RE.match(cleaned)
    if match is None:
        raise ValueError(
            f"{source_file}:{line_no}: Unrecognized composable parameter line: {raw_param!r}"
        )
    head_tokens = match.group("head").split()
    if len(head_tokens) < 2:
        raise ValueError(
            f"{source_file}:{line_no}: Missing parameter stability/modifier in: {raw_param!r}"
        )
    name = head_tokens[-1]
    modifiers = head_tokens[:-1]
    for token in modifiers:
        if token not in _PARAM_MODIFIERS:
            raise ValueError(
                f"{source_file}:{line_no}: Unknown composable parameter modifier {token!r} in {raw_param!r}"
            )
    unused = "unused" in modifiers
    stability_tokens = [tok for tok in modifiers if tok in _PARAM_STABILITY_TOKENS]
    if len(stability_tokens) > 1:
        raise ValueError(
            f"{source_file}:{line_no}: Conflicting parameter stability tokens {stability_tokens!r} in {raw_param!r}"
        )
    stability = stability_tokens[0] if stability_tokens else modifiers[-1]
    return ComposableParam(
        name=name,
        param_type=match.group("type").strip(),
        stability=stability,
        unused=unused,
        raw=cleaned,
    )


def _find_closing_paren(text: str) -> int:
    depth = 1
    for idx, ch in enumerate(text):
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return idx
    return -1


def _parse_composable_prefix(
    prefix: str, source_file: str, line_no: int
) -> tuple[str, set[str], str | None]:
    scheme: str | None = None
    scheme_match = _SCHEME_RE.search(prefix)
    if scheme_match is not None:
        scheme = scheme_match.group(1)
        prefix = prefix[: scheme_match.start()] + " " + prefix[scheme_match.end() :]

    visibility = "public"
    seen_visibility = False
    flags: set[str] = set()
    for token in prefix.split():
        if token in VISIBILITIES:
            if seen_visibility:
                raise ValueError(
                    f"{source_file}:{line_no}: Duplicate visibility token {token!r}"
                )
            visibility = token
            seen_visibility = True
        elif token in COMPOSABLE_FLAGS:
            flags.add(token)
        else:
            raise ValueError(
                f"{source_file}:{line_no}: Unknown composable modifier {token!r}"
            )
    return visibility, flags, scheme


def parse_composables_report(
    text: str, source_file: str = "<composables>"
) -> tuple[ComposableMetric, ...]:
    composables: list[ComposableMetric] = []
    lines = text.splitlines()
    index = 0
    while index < len(lines):
        raw_line = lines[index].strip()
        start_line = index + 1
        index += 1
        if not raw_line:
            continue
        match = _FUN_HEAD_RE.match(raw_line)
        if match is None:
            raise ValueError(
                f"{source_file}:{start_line}: Unrecognized composable report line: {raw_line!r}"
            )
        visibility, flags, scheme = _parse_composable_prefix(
            match.group("prefix"), source_file, start_line
        )
        name = match.group("name")
        rest = match.group("rest")

        params: list[ComposableParam] = []
        return_type: str | None = None
        close_idx = _find_closing_paren(rest)
        if close_idx != -1:
            param_chunk = rest[:close_idx].strip()
            trailing = rest[close_idx + 1 :].strip()
            if param_chunk:
                for piece in _split_top_level_commas(param_chunk):
                    params.append(_parse_param(piece, source_file, start_line))
            if trailing.startswith(":"):
                return_type = trailing[1:].strip() or None
        else:
            if rest.strip():
                for piece in _split_top_level_commas(rest):
                    params.append(_parse_param(piece, source_file, start_line))
            closed = False
            while index < len(lines):
                body_line = lines[index].strip()
                line_no = index + 1
                index += 1
                if not body_line:
                    continue
                if body_line.startswith(")"):
                    trailing = body_line[1:].strip()
                    if trailing.startswith(":"):
                        return_type = trailing[1:].strip() or None
                    closed = True
                    break
                params.append(_parse_param(body_line, source_file, line_no))
            if not closed:
                raise ValueError(
                    f"{source_file}:{start_line}: Unclosed composable signature for {name!r}"
                )

        composables.append(
            ComposableMetric(
                name=name,
                visibility=visibility,
                restartable="restartable" in flags,
                skippable="skippable" in flags,
                readonly="readonly" in flags,
                inline="inline" in flags,
                scheme=scheme,
                params=tuple(params),
                return_type=return_type,
                source_file=source_file,
            )
        )
    return tuple(composables)


def load_allowlist(path: Path | None) -> frozenset[str]:
    if path is None:
        return frozenset()
    allowlist_path = Path(path)
    if not allowlist_path.is_file():
        raise ValueError(f"Allowlist file does not exist: {allowlist_path}")
    entries: set[str] = set()
    for line in allowlist_path.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        entries.add(stripped)
    return frozenset(entries)


def discover_reports(report_dir: Path) -> ComposeMetricsReport:
    root = Path(report_dir)
    if not root.is_dir():
        raise ValueError(f"Compose metrics report directory does not exist: {root}")
    class_files = tuple(sorted(p for p in root.rglob("*-classes.txt") if p.is_file()))
    composable_files = tuple(sorted(p for p in root.rglob("*-composables.txt") if p.is_file()))
    if not class_files:
        raise ValueError(f"No *-classes.txt Compose compiler reports found under {root}")
    if not composable_files:
        raise ValueError(f"No *-composables.txt Compose compiler reports found under {root}")

    classes: list[ClassMetric] = []
    for path in class_files:
        rel = path.relative_to(root).as_posix()
        classes.extend(parse_classes_report(path.read_text(encoding="utf-8"), source_file=rel))

    composables: list[ComposableMetric] = []
    for path in composable_files:
        rel = path.relative_to(root).as_posix()
        composables.extend(
            parse_composables_report(path.read_text(encoding="utf-8"), source_file=rel)
        )

    if not composables:
        raise ValueError(
            f"Compose compiler reports under {root} contained zero composables"
        )
    return ComposeMetricsReport(
        class_files=class_files,
        composable_files=composable_files,
        classes=tuple(classes),
        composables=tuple(composables),
    )


def _expand_class_names(raw_names: set[str]) -> frozenset[str]:
    expanded: set[str] = set()
    for entry in raw_names:
        dotted = entry.replace("/", ".")
        expanded.add(entry)
        expanded.add(dotted)
        tail = dotted.rsplit(".", 1)[-1]
        expanded.add(tail)
        expanded.add(tail.replace("$", "."))
        expanded.add(tail.rsplit("$", 1)[-1])
    return frozenset(expanded)


def load_public_classes(path: Path) -> frozenset[str]:
    file_path = Path(path)
    if not file_path.is_file():
        raise ValueError(f"Public classes file does not exist: {file_path}")
    raw_names: set[str] = set()
    for line in file_path.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        raw_names.add(stripped)
    if not raw_names:
        raise ValueError(f"Public classes file contains zero class names: {file_path}")
    return _expand_class_names(raw_names)


def _parse_classfile_header(data: bytes) -> tuple[str, int]:
    if len(data) < 16:
        raise ValueError("Truncated Java classfile")
    magic, _, _, cp_count = struct.unpack_from(">IHHH", data, 0)
    if magic != 0xCAFEBABE:
        raise ValueError("Invalid Java classfile magic")
    pos = 10
    cp: list[tuple[str, object] | None] = [None] * cp_count
    index = 1
    while index < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:
            (length,) = struct.unpack_from(">H", data, pos)
            pos += 2
            cp[index] = ("Utf8", data[pos : pos + length].decode("utf-8", "replace"))
            pos += length
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            index += 1
        elif tag in (7, 8, 16, 19, 20):
            (ref,) = struct.unpack_from(">H", data, pos)
            pos += 2
            if tag == 7:
                cp[index] = ("Class", ref)
        elif tag in (9, 10, 11, 12, 17, 18):
            pos += 4
        elif tag == 15:
            pos += 3
        else:
            raise ValueError(f"Unsupported constant pool tag {tag}")
        index += 1
    access_flags, this_class = struct.unpack_from(">HH", data, pos)
    cls_entry = cp[this_class]
    if cls_entry is None or cls_entry[0] != "Class":
        raise ValueError("Malformed this_class constant pool entry")
    name_idx = cls_entry[1]
    if not isinstance(name_idx, int):
        raise ValueError("Malformed this_class name index")
    utf8_entry = cp[name_idx]
    if utf8_entry is None or utf8_entry[0] != "Utf8":
        raise ValueError("Malformed class name constant pool entry")
    internal_name = utf8_entry[1]
    if not isinstance(internal_name, str):
        raise ValueError("Malformed class name UTF-8 payload")
    return internal_name, access_flags


def _is_anonymous_or_special(internal_name: str) -> bool:
    simple = internal_name.rsplit("/", 1)[-1]
    if simple in ("package-info", "module-info"):
        return True
    return any(part.isdigit() for part in simple.split("$")[1:])


def _public_classes_from_jar_bytes(jar_bytes: bytes, label: str) -> set[str]:
    raw_names: set[str] = set()
    try:
        with ZipFile(io.BytesIO(jar_bytes)) as jar:
            for entry in jar.namelist():
                if not entry.endswith(".class"):
                    continue
                internal_name, access_flags = _parse_classfile_header(jar.read(entry))
                if not (access_flags & ACC_PUBLIC) or (access_flags & ACC_SYNTHETIC):
                    continue
                if _is_anonymous_or_special(internal_name):
                    continue
                raw_names.add(internal_name)
    except BadZipFile as error:
        raise ValueError(f"{label} is not a valid zip archive") from error
    return raw_names


def load_public_classes_from_archive(archive_path: Path) -> frozenset[str]:
    path = Path(archive_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"Archive does not exist or is empty: {path}")
    raw_bytes = path.read_bytes()
    if path.suffix == ".aar":
        try:
            with ZipFile(io.BytesIO(raw_bytes)) as aar:
                if "classes.jar" not in aar.namelist():
                    raise ValueError(f"{path.name} is missing classes.jar")
                jar_bytes = aar.read("classes.jar")
        except BadZipFile as error:
            raise ValueError(f"{path.name} is not a valid zip archive") from error
        raw_names = _public_classes_from_jar_bytes(jar_bytes, f"{path.name}!classes.jar")
    elif path.suffix == ".jar":
        raw_names = _public_classes_from_jar_bytes(raw_bytes, path.name)
    else:
        raise ValueError(f"Unsupported archive type for --archive: {path.name}")
    if not raw_names:
        raise ValueError(f"Archive {path.name} contains zero public non-synthetic classes")
    return _expand_class_names(raw_names)


def check_metrics(
    report: ComposeMetricsReport,
    *,
    allowlist: frozenset[str] = frozenset(),
    include_non_public: bool = False,
    public_classes: frozenset[str] | None = None,
) -> ComposeMetricsCheckResult:
    if include_non_public:
        checked_classes = report.classes
    elif public_classes is not None:
        checked_classes = tuple(
            cls
            for cls in report.classes
            if cls.visibility == "public" and cls.name in public_classes
        )
    else:
        checked_classes = tuple(cls for cls in report.classes if cls.visibility == "public")
    checked_composables = tuple(
        comp for comp in report.composables if include_non_public or comp.visibility == "public"
    )
    unstable_classes: list[ClassMetric] = []
    violations: list[str] = []

    for cls in checked_classes:
        if cls.stability == "unstable":
            unstable_classes.append(cls)
            if cls.name not in allowlist:
                unstable_fields = [f for f in cls.fields if f.startswith("unstable ")]
                detail = f" ({'; '.join(unstable_fields)})" if unstable_fields else ""
                violations.append(
                    f"{cls.source_file}: unstable {cls.visibility} class {cls.name}{detail}"
                )

    restartable_checked = tuple(comp for comp in checked_composables if comp.restartable)
    skippable_restartable = tuple(comp for comp in restartable_checked if comp.skippable)

    for comp in checked_composables:
        if comp.name in allowlist:
            continue
        if comp.restartable and not comp.skippable:
            violations.append(
                f"{comp.source_file}: non-skippable restartable {comp.visibility} composable {comp.name}"
            )
        unstable_params = [param for param in comp.params if param.stability == "unstable"]
        if unstable_params:
            param_summary = ", ".join(f"{param.name}: {param.param_type}" for param in unstable_params)
            violations.append(
                f"{comp.source_file}: {comp.visibility} composable {comp.name} has unstable parameter(s): {param_summary}"
            )

    return ComposeMetricsCheckResult(
        public_classes=checked_classes,
        unstable_classes=tuple(unstable_classes),
        public_composables=checked_composables,
        restartable_public_composables=restartable_checked,
        skippable_restartable_public_composables=skippable_restartable,
        violations=tuple(violations),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "report_dir",
        type=Path,
        help="Directory containing Compose compiler *-classes.txt and *-composables.txt reports",
    )
    parser.add_argument(
        "--allowlist",
        type=Path,
        default=None,
        help="Optional newline-delimited allowlist of explicitly documented class/composable names",
    )
    parser.add_argument(
        "--public-classes",
        type=Path,
        default=None,
        help=(
            "Optional newline-delimited file of public API class names to intersect against "
            "*-classes.txt (needed when Kotlin omits internal visibility on class reports)"
        ),
    )
    parser.add_argument(
        "--archive",
        type=Path,
        default=None,
        help=(
            "Optional .aar or .jar archive whose non-synthetic ACC_PUBLIC classes filter "
            "*-classes.txt (use --public-classes when Kotlin internal classes are present)"
        ),
    )
    parser.add_argument(
        "--include-non-public",
        action="store_true",
        help="Also enforce stability/skippability on internal/private/protected declarations",
    )
    args = parser.parse_args(argv)
    try:
        allowlist = load_allowlist(args.allowlist)
        public_classes: frozenset[str] | None = None
        if args.public_classes is not None:
            public_classes = load_public_classes(args.public_classes)
        if args.archive is not None:
            archive_classes = load_public_classes_from_archive(args.archive)
            public_classes = (
                archive_classes if public_classes is None else (public_classes & archive_classes)
            )
        report = discover_reports(args.report_dir)
        result = check_metrics(
            report,
            allowlist=allowlist,
            include_non_public=args.include_non_public,
            public_classes=public_classes,
        )
    except (OSError, ValueError) as error:
        print(f"Compose metrics check failed: {error}", file=sys.stderr)
        return 1

    if result.violations:
        print(result.summary(), file=sys.stderr)
        for violation in result.violations:
            print(f"  - {violation}", file=sys.stderr)
        return 1

    print(result.summary())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
