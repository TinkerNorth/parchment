# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Gate Compose compiler stability and skippability reports (*-classes.txt, *-composables.txt)."""
from __future__ import annotations

import argparse
from collections import Counter
import csv
from dataclasses import dataclass
import importlib.util
import io
import json
from pathlib import Path
import re
import sys
from zipfile import BadZipFile, ZipFile


def _bootstrap_parchment_verify() -> None:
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

from parchment_verify.classfile import (  # noqa: E402, F401
    ACC_BRIDGE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
    extract_public_classes_from_jar_bytes as _public_classes_from_jar_bytes,
    parse_classfile,
    parse_classfile_header as _parse_classfile_header,
)
from parchment_verify.source_lex import split_top_level_commas as _shared_split_commas  # noqa: E402

VISIBILITIES = frozenset(("public", "internal", "private", "protected"))
CLASS_STABILITIES = frozenset(("stable", "unstable", "runtime"))
PARAM_STABILITIES = frozenset(
    ("stable", "unstable", "runtime", "uncertain", "certain", "static", "different", "same")
)
_UNSTABLE_PARAM_STABILITIES = frozenset(("unstable", "runtime", "uncertain"))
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
_PARAM_STABILITY_TOKENS = frozenset(("stable", "unstable", "runtime", "uncertain"))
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
    include_non_public: bool = False

    def summary(self) -> str:
        scope = "All named declarations" if self.include_non_public else "Public declarations"
        skippable = len(self.skippable_restartable_public_composables)
        restartable_total = len(self.restartable_public_composables)
        if restartable_total == 0:
            pct_str = "n/a"
        else:
            pct = 100.0 * skippable / restartable_total
            pct_str = f"{pct:.0f}%" if abs(pct - round(pct)) < 1e-9 else f"{pct:.1f}%"
        return (
            f"{scope} | classes {len(self.public_classes)} ({len(self.unstable_classes)} unstable) "
            f"| composables {len(self.public_composables)} "
            f"| skippable among restartable {skippable}/{restartable_total} ({pct_str})"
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
    return _shared_split_commas(
        param_text,
        track_angles=True,
        track_strings=False,
        strip_items=True,
        keep_empty=False,
    )


def _parse_param(raw_param: str, source_file: str, line_no: int) -> ComposableParam:
    cleaned = raw_param.strip().rstrip(",")
    match = _PARAM_LINE_RE.match(cleaned)
    if match is None:
        raise ValueError(
            f"{source_file}:{line_no}: Unrecognized composable parameter line: {raw_param!r}"
        )
    head_tokens = match.group("head").split()
    if not head_tokens:
        raise ValueError(
            f"{source_file}:{line_no}: Missing parameter name in: {raw_param!r}"
        )
    # Compose 2.x Strong Skipping omits stability modifiers for runtime/uncertain parameters
    # (e.g., `allowedDirections: Set<ParchmentCardSwipeDirection>? = @dynamic <expression>`).
    if len(head_tokens) == 1:
        return ComposableParam(
            name=head_tokens[0],
            param_type=match.group("type").strip(),
            stability="runtime",
            unused=False,
            raw=cleaned,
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
        expanded.add(dotted.replace("$", "."))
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


def _read_classes_jar_bytes(archive_path: Path) -> tuple[bytes, str]:
    path = Path(archive_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"Archive does not exist or is empty: {path}")
    raw_bytes = path.read_bytes()
    if path.suffix == ".aar":
        try:
            with ZipFile(io.BytesIO(raw_bytes)) as aar:
                if "classes.jar" not in aar.namelist():
                    raise ValueError(f"{path.name} is missing classes.jar")
                return aar.read("classes.jar"), f"{path.name}!classes.jar"
        except BadZipFile as error:
            raise ValueError(f"{path.name} is not a valid zip archive") from error
    if path.suffix == ".jar":
        return raw_bytes, path.name
    raise ValueError(f"Unsupported archive type for --archive: {path.name}")


def load_public_classes_from_archive(archive_path: Path) -> frozenset[str]:
    jar_bytes, label = _read_classes_jar_bytes(archive_path)
    raw_names = _public_classes_from_jar_bytes(jar_bytes, label)
    if not raw_names:
        raise ValueError(f"Archive {Path(archive_path).name} contains zero public non-synthetic classes")
    return _expand_class_names(raw_names)


def load_public_api_from_archive(
    archive_path: Path,
) -> tuple[frozenset[str], frozenset[str] | None]:
    """Return (public_class_names, public_kotlin_function_names_or_None) decoded via Kotlin @Metadata."""
    api = _read_archive_api(archive_path)
    return api.public_classes, api.public_functions


@dataclass(frozen=True)
class _ArchiveApi:
    public_classes: frozenset[str]
    public_functions: frozenset[str] | None
    stability_classes: frozenset[str]
    public_composables: tuple[tuple[str, int], ...]


# Compose places the compiler-injected Composer and change/default masks after user parameters.
_COMPOSER = "Landroidx/compose/runtime/Composer;"
_JVM_PARAMETER = re.compile(r"\[*(?:L[^;]+;|[BCDFIJSZ])")


def _read_archive_api(archive_path: Path) -> _ArchiveApi:
    jar_bytes, label = _read_classes_jar_bytes(archive_path)
    public_internal = _public_classes_from_jar_bytes(jar_bytes, label)
    if not public_internal:
        raise ValueError(f"Archive {Path(archive_path).name} contains zero public non-synthetic classes")

    saw_kotlin_metadata = False
    public_functions: set[str] = set()
    stability_classes: set[str] = set()
    public_composables: list[tuple[str, int]] = []
    try:
        with ZipFile(io.BytesIO(jar_bytes)) as jar:
            for entry in jar.namelist():
                if not entry.endswith(".class"):
                    continue
                cls = parse_classfile(jar.read(entry), f"{label}!{entry}")
                dotted_owner = cls.internal_name.replace("/", ".").replace("$", ".")
                if cls.kotlin_metadata is not None:
                    saw_kotlin_metadata = True
                if any(
                    field.name == "$stable" and field.descriptor == "I" and field.access_flags & ACC_STATIC
                    for field in cls.fields
                ):
                    stability_classes.add(dotted_owner)
                if cls.internal_name not in public_internal:
                    continue
                is_facade = cls.kotlin_metadata is not None and cls.kotlin_metadata.kind in (2, 5)
                owner = cls.internal_name.rpartition("/")[0].replace("/", ".") if is_facade else dotted_owner
                for method in cls.methods:
                    if not (method.access_flags & ACC_PUBLIC):
                        continue
                    if method.access_flags & (ACC_SYNTHETIC | ACC_BRIDGE):
                        continue
                    if cls.kotlin_metadata is not None and cls.kotlin_metadata.is_method_non_public(
                        method.name, method.descriptor
                    ):
                        continue
                    base_name = method.name.split("-", 1)[0]
                    qualified_name = f"{owner}.{base_name}" if owner else base_name
                    public_functions.add(base_name)
                    public_functions.add(qualified_name)
                    params = method.descriptor.partition(")")[0]
                    before, composer, masks = params.rpartition(_COMPOSER)
                    if composer and re.fullmatch(r"I+", masks):
                        # Member reports include the dispatch receiver in addition to JVM arguments.
                        receiver = 0 if method.access_flags & ACC_STATIC else 1
                        arity = len(_JVM_PARAMETER.findall(before)) + receiver
                        public_composables.append((qualified_name, arity))
    except BadZipFile as error:
        raise ValueError(f"{label} is not a valid zip archive") from error

    return _ArchiveApi(
        _expand_class_names(public_internal),
        frozenset(public_functions) if saw_kotlin_metadata else None,
        frozenset(stability_classes),
        tuple(public_composables),
    )


def _is_allowlisted(name: str, allowlist: frozenset[str]) -> bool:
    if name in allowlist:
        return True
    short = name.rsplit(".", 1)[-1]
    return short in allowlist


def check_metrics(
    report: ComposeMetricsReport,
    *,
    allowlist: frozenset[str] = frozenset(),
    include_non_public: bool = False,
    public_classes: frozenset[str] | None = None,
    public_composables: frozenset[str] | None = None,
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

    if include_non_public:
        checked_composables = report.composables
    elif public_composables is not None:
        checked_composables = tuple(
            comp
            for comp in report.composables
            if comp.visibility == "public" and comp.name in public_composables
        )
    else:
        checked_composables = tuple(
            comp for comp in report.composables if comp.visibility == "public"
        )

    unstable_classes: list[ClassMetric] = []
    violations: list[str] = []

    # A parallel test compile can replace the release reports with valid, unrelated files.
    # An empty intersection must never count as a fully stable release.
    if not include_non_public:
        if public_classes is not None and not checked_classes:
            violations.append("no matching public classes in the reports; check the compilation variant")
        if public_composables is not None and not checked_composables:
            violations.append("no matching public composables in the reports; check the compilation variant")

    for cls in checked_classes:
        if cls.stability == "unstable":
            unstable_classes.append(cls)
            if not _is_allowlisted(cls.name, allowlist):
                unstable_fields = [f for f in cls.fields if f.startswith("unstable ")]
                detail = f" ({'; '.join(unstable_fields)})" if unstable_fields else ""
                violations.append(
                    f"{cls.source_file}: unstable {cls.visibility} class {cls.name}{detail}"
                )

    restartable_checked = tuple(comp for comp in checked_composables if comp.restartable)
    skippable_restartable = tuple(comp for comp in restartable_checked if comp.skippable)

    for comp in checked_composables:
        if _is_allowlisted(comp.name, allowlist):
            continue
        if comp.restartable and not comp.skippable:
            violations.append(
                f"{comp.source_file}: non-skippable restartable {comp.visibility} composable {comp.name}"
            )
        unstable_params = [
            param
            for param in comp.params
            if not param.unused and param.stability in _UNSTABLE_PARAM_STABILITIES
        ]
        if unstable_params:
            param_summary = ", ".join(
                f"{param.name}: {param.param_type}" for param in unstable_params
            )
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
        include_non_public=include_non_public,
    )


def _check_named_composables(path: Path, report: ComposeMetricsReport) -> None:
    # The compiler CSV covers the same named functions as the text, including non-public helpers.
    columns = ("package", "name", "composable", "skippable", "restartable", "readonly", "inline", "isLambda")
    with path.open(newline="", encoding="utf-8") as stream:
        rows = csv.DictReader(stream, strict=True)
        if not rows.fieldnames or any(rows.fieldnames.count(key) != 1 for key in columns):
            raise ValueError(f"{path.name}: missing or duplicate Compose compiler columns")
        actual = Counter(tuple(row[key] for key in columns) for row in rows)
    expected = Counter(
        (c.name, c.name.rsplit(".", 1)[-1], "1", str(int(c.skippable)), str(int(c.restartable)),
         str(int(c.readonly)), str(int(c.inline)), "0")
        for c in report.composables
    )
    if actual != expected:
        raise ValueError(f"{path.name}: named composables or flags differ from the text report")


def _require_complete(
    root: Path, report: ComposeMetricsReport, api: _ArchiveApi, result: ComposeMetricsCheckResult,
) -> None:
    """Check coverage against the staged AAR and the pinned Compose compiler's release outputs."""
    module = "parchment-compose-native"
    for files, suffix in ((report.class_files, "classes"), (report.composable_files, "composables")):
        path = root / f"{module}-{suffix}.txt"
        if files != (path,):
            raise ValueError(f"Expected exactly one release report: {path}")
    metadata = root / "release" / f"{module}-module.json"
    metrics = json.loads(metadata.read_text(encoding="utf-8"))
    if not isinstance(metrics, dict):
        raise ValueError(f"{metadata}: expected a Compose module metrics object")
    counts = Counter(c.stability for c in report.classes)
    totals = {
        "totalClasses": len(report.classes),
        "effectivelyStableClasses": counts["stable"],
        "inferredUnstableClasses": counts["unstable"],
        "inferredUncertainClasses": counts["runtime"],
    }
    for key, expected in totals.items():
        value = metrics.get(key)
        if type(value) is not int or value != expected:
            raise ValueError(f"{metadata}: expected {key}={expected} from class report, got {value!r}")
    # The module total also counts lambdas absent from the named reports.
    total = metrics.get("totalComposables")
    if type(total) is not int or total < len(report.composables):
        raise ValueError(f"{metadata}: expected totalComposables >= {len(report.composables)}, got {total!r}")

    unnamed = total - len(report.composables)
    for flag in ("skippable", "restartable", "readonly"):
        key = f"{flag}Composables"
        named = sum(getattr(entry, flag) for entry in report.composables)
        value = metrics.get(key)
        if type(value) is not int or not named <= value <= named + unnamed:
            raise ValueError(f"{metadata}: expected {key} between {named} and {named + unnamed}, got {value!r}")

    # The pinned plugin emits a static int $stable for each class in its stability report.
    classes = Counter(c.name for c in report.classes)
    required = Counter(api.stability_classes)
    if classes != required:
        raise ValueError(
            f"Class report differs from staged $stable fields: missing {sorted(required - classes)}, "
            f"unexpected or duplicate {sorted(classes - required)}"
        )
    hidden = (api.stability_classes & api.public_classes) - {c.name for c in result.public_classes}
    if hidden:
        raise ValueError(f"Public classes hidden in the compiler report: {sorted(hidden)}")
    if api.public_functions is None or not api.public_composables:
        raise ValueError("Staged archive must have Kotlin metadata and public Compose methods")
    methods = Counter((c.name, len(c.params)) for c in result.public_composables)
    expected_methods = Counter(api.public_composables)
    if methods != expected_methods:
        raise ValueError(
            "Public composable names and parameter counts differ from staged archive: "
            f"missing {sorted((expected_methods - methods).elements())}, "
            f"unexpected {sorted((methods - expected_methods).elements())}"
        )
    _check_named_composables(root / f"{module}-composables.csv", report)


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
            "Optional .aar or .jar archive whose Kotlin @Metadata public classes and composables "
            "filter *-classes.txt and *-composables.txt"
        ),
    )
    parser.add_argument(
        "--include-non-public",
        action="store_true",
        help="Also enforce stability/skippability on internal/private/protected declarations",
    )
    parser.add_argument(
        "--require-complete",
        action="store_true",
        help="Check Native Compose release report coverage against the staged --archive AAR",
    )
    args = parser.parse_args(argv)
    try:
        if args.require_complete:
            if args.archive is None or args.archive.suffix != ".aar":
                raise ValueError("--require-complete requires a staged .aar via --archive")
            if args.public_classes is not None or args.include_non_public:
                raise ValueError("--require-complete cannot use --public-classes or --include-non-public")
        allowlist = load_allowlist(args.allowlist)
        public_classes: frozenset[str] | None = None
        public_composables: frozenset[str] | None = None
        if args.public_classes is not None:
            public_classes = load_public_classes(args.public_classes)
        api = _read_archive_api(args.archive) if args.archive is not None else None
        if api is not None:
            public_composables = api.public_functions
            public_classes = (
                api.public_classes if public_classes is None else (public_classes & api.public_classes)
            )
        report = discover_reports(args.report_dir)
        result = check_metrics(
            report,
            allowlist=allowlist,
            include_non_public=args.include_non_public,
            public_classes=public_classes,
            public_composables=public_composables,
        )
        if args.require_complete and api is not None:
            _require_complete(args.report_dir, report, api, result)
    except (OSError, ValueError, csv.Error) as error:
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
