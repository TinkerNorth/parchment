#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unified multi-dimensional ratcheting coverage gate for Parchment.

Parses all four repository coverage formats:
1. JaCoCo XML (LINE, BRANCH, INSTRUCTION, METHOD, COMPLEXITY, CLASS), excluding
   compiler-generated synthetics (`ComposableSingletons$*`, `R`, `R$*`,
   `BuildConfig`, `Manifest*`, and `:layout-compiler`-generated
   `mobi/parchment/generated/*`).
2. Native C `llvm-cov` JSON (`run_c_coverage.py --json-out` or raw `llvm-cov export`).
3. Python `coverage.py` JSON (`run_python_coverage.py --json-out` or raw `coverage json`).
4. Website JS LCOV (`website/coverage/lcov.info`).

Enforces module-level floors, high-integrity package floors, a per-class floor with an
exact shrinking exception ledger, a monotonic anti-slack ratchet (`max_slack_pp`), and an
optional PR diff / new-code coverage gate (`--diff-base <sha>`).
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
import contextlib
from dataclasses import dataclass
import json
import math
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

REPO_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CONFIG = Path("checks/budgets/coverage.json")

JACOCO_COUNTERS: tuple[str, ...] = (
    "line",
    "branch",
    "instruction",
    "method",
    "complexity",
    "class",
)
JACOCO_XML_TO_KEY: dict[str, str] = {key.upper(): key for key in JACOCO_COUNTERS}
LLVM_COUNTERS: tuple[str, ...] = ("line", "branch", "region", "function")
PYTHON_COUNTERS: tuple[str, ...] = ("line", "branch")
LCOV_COUNTERS: tuple[str, ...] = ("line", "branch", "function")
FORMAT_COUNTERS: dict[str, tuple[str, ...]] = {
    "jacoco": JACOCO_COUNTERS,
    "llvm-cov-json": LLVM_COUNTERS,
    "python-json": PYTHON_COUNTERS,
    "lcov": LCOV_COUNTERS,
}
HUNK_HEADER_RE = re.compile(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@")


@dataclass(frozen=True)
class Counter:
    covered: int
    total: int

    @property
    def missed(self) -> int:
        return self.total - self.covered

    @property
    def percent(self) -> float:
        return 100.0 if self.total == 0 else round((self.covered / self.total) * 100.0, 2)


@dataclass(frozen=True)
class LinePoint:
    line_covered: bool
    branches_covered: int = 0
    branches_total: int = 0


@dataclass(frozen=True)
class ModuleReport:
    module: str
    fmt: str
    counters: Mapping[str, Counter]
    packages: Mapping[str, Mapping[str, Counter]]
    classes: Mapping[str, Mapping[str, Counter]]
    line_map: Mapping[str, Mapping[int, LinePoint]]
    excluded_synthetics: int = 0


@dataclass(frozen=True)
class DiffEvaluation:
    base_ref: str
    lines_covered: int
    lines_total: int
    branches_covered: int
    branches_total: int
    uncovered_lines: Mapping[str, tuple[int, ...]]
    uncovered_branches: Mapping[str, tuple[tuple[int, int, int], ...]]
    failures: tuple[str, ...]

    @property
    def line_percent(self) -> float:
        return 100.0 if self.lines_total == 0 else round((self.lines_covered / self.lines_total) * 100.0, 2)

    @property
    def branch_percent(self) -> float:
        return (
            100.0
            if self.branches_total == 0
            else round((self.branches_covered / self.branches_total) * 100.0, 2)
        )


@dataclass(frozen=True)
class GateEvaluation:
    reports: Mapping[str, ModuleReport]
    floor_failures: tuple[str, ...]
    ratchet_failures: tuple[str, ...]
    class_failures: tuple[str, ...]
    diff_eval: DiffEvaluation | None
    ratchet_snippet: Mapping[str, object]

    @property
    def passed(self) -> bool:
        diff_failed = self.diff_eval is not None and bool(self.diff_eval.failures)
        return not (self.floor_failures or self.ratchet_failures or self.class_failures or diff_failed)


GENERATED_PACKAGE_PREFIX = "mobi/parchment/generated/"


def is_excluded_jacoco_class(raw_name: str) -> bool:
    """Return True for compiler-generated or layout-compiler-generated classes excluded from gates."""
    if raw_name.startswith(GENERATED_PACKAGE_PREFIX):
        return True
    simple = raw_name.rsplit("/", 1)[-1]
    return (
        simple in ("R", "BuildConfig")
        or simple.startswith("R$")
        or simple.startswith("Manifest")
        or simple.startswith("ComposableSingletons$")
    )


def top_level_class_name(raw_name: str) -> str:
    """Map an internal JVM class name (including nested/lambda `$`) to its owning top-level class."""
    return raw_name.replace("/", ".").split("$", 1)[0]


def _resolve_jacoco_source_path(
    repo_root: Path,
    source_roots: Sequence[str],
    pkg_slash: str,
    source_filename: str,
) -> str:
    rel_suffix = f"{pkg_slash}/{source_filename}" if pkg_slash else source_filename
    for root in source_roots:
        cleaned = root.strip("/")
        candidate = f"{cleaned}/{rel_suffix}" if cleaned and cleaned != "." else rel_suffix
        if (repo_root / candidate).is_file():
            return candidate
    primary = source_roots[0].strip("/") if source_roots else ""
    return f"{primary}/{rel_suffix}" if primary and primary != "." else rel_suffix


def parse_jacoco_xml(
    xml_path: Path,
    module: str,
    *,
    repo_root: Path,
    source_roots: Sequence[str] = (),
) -> ModuleReport:
    """Parse a JaCoCo XML report across all 6 counters while filtering synthetic classes."""
    root = ET.parse(xml_path).getroot()
    if root.tag != "report":
        raise ValueError(f"{xml_path}: expected <report> root element, got <{root.tag}>")

    mod_acc: dict[str, list[int]] = {key: [0, 0] for key in JACOCO_COUNTERS}
    pkg_acc: dict[str, dict[str, list[int]]] = {}
    cls_acc: dict[str, dict[str, list[int]]] = {}
    line_map: dict[str, dict[int, LinePoint]] = {}
    excluded = 0

    for pkg in root.findall("package"):
        pkg_slash = pkg.attrib.get("name", "")
        pkg_dot = pkg_slash.replace("/", ".")
        pkg_bucket = pkg_acc.setdefault(pkg_dot, {key: [0, 0] for key in JACOCO_COUNTERS})

        if pkg_slash == "mobi/parchment/generated" or pkg_slash.startswith(GENERATED_PACKAGE_PREFIX):
            excluded += len(pkg.findall("class"))
            continue

        for cls in pkg.findall("class"):
            raw_name = cls.attrib.get("name", "")
            if is_excluded_jacoco_class(raw_name):
                excluded += 1
                continue
            top_name = top_level_class_name(raw_name)
            cls_bucket = cls_acc.setdefault(top_name, {key: [0, 0] for key in JACOCO_COUNTERS})
            for counter in cls.findall("counter"):
                key = JACOCO_XML_TO_KEY.get(counter.attrib.get("type", ""))
                if key is None:
                    continue
                covered = int(counter.attrib["covered"])
                total = covered + int(counter.attrib["missed"])
                mod_acc[key][0] += covered
                mod_acc[key][1] += total
                pkg_bucket[key][0] += covered
                pkg_bucket[key][1] += total
                cls_bucket[key][0] += covered
                cls_bucket[key][1] += total

        for sf in pkg.findall("sourcefile"):
            sf_name = sf.attrib.get("name", "")
            if not sf_name or sf_name in ("R.java", "BuildConfig.java"):
                continue
            rel_path = _resolve_jacoco_source_path(repo_root, source_roots, pkg_slash, sf_name)
            file_lines = line_map.setdefault(rel_path, {})
            for line_el in sf.findall("line"):
                nr = int(line_el.attrib["nr"])
                mi = int(line_el.attrib.get("mi", "0"))
                ci = int(line_el.attrib.get("ci", "0"))
                mb = int(line_el.attrib.get("mb", "0"))
                cb = int(line_el.attrib.get("cb", "0"))
                if mi == 0 and ci == 0 and mb == 0 and cb == 0:
                    continue
                file_lines[nr] = LinePoint(
                    line_covered=ci > 0,
                    branches_covered=cb,
                    branches_total=mb + cb,
                )

    return ModuleReport(
        module=module,
        fmt="jacoco",
        counters={key: Counter(cov, tot) for key, (cov, tot) in mod_acc.items()},
        packages={
            pkg_name: {key: Counter(cov, tot) for key, (cov, tot) in counts.items()}
            for pkg_name, counts in pkg_acc.items()
            if any(tot > 0 for _, tot in counts.values())
        },
        classes={
            cls_name: {key: Counter(cov, tot) for key, (cov, tot) in counts.items()}
            for cls_name, counts in cls_acc.items()
        },
        line_map=line_map,
        excluded_synthetics=excluded,
    )


def _normalize_relpath(raw_path: str, repo_root: Path, source_roots: Sequence[str] = ()) -> str:
    cleaned = raw_path.replace("\\", "/")
    for root_candidate in (repo_root, repo_root.resolve()):
        root_str = root_candidate.as_posix().rstrip("/") + "/"
        if cleaned.startswith(root_str):
            cleaned = cleaned[len(root_str) :]
            break
    if cleaned.startswith("/"):
        with contextlib.suppress(ValueError):
            cleaned = Path(cleaned).resolve().relative_to(repo_root.resolve()).as_posix()
    cleaned = cleaned.lstrip("./")
    if (repo_root / cleaned).is_file():
        return cleaned
    for root in source_roots:
        prefix = root.strip("/")
        if prefix and prefix != "." and not cleaned.startswith(prefix + "/"):
            candidate = f"{prefix}/{cleaned}"
            if (repo_root / candidate).is_file():
                return candidate
    if source_roots:
        prefix = source_roots[0].strip("/")
        if prefix and prefix != "." and not cleaned.startswith(prefix + "/"):
            return f"{prefix}/{cleaned}"
    return cleaned


def parse_llvm_cov_json(
    json_path: Path,
    module: str,
    *,
    repo_root: Path,
    source_roots: Sequence[str] = (),
) -> ModuleReport:
    """Parse Native C llvm-cov JSON (run_c_coverage.py normalized or raw llvm-cov export)."""
    payload = json.loads(json_path.read_text(encoding="utf-8"))
    if not isinstance(payload, dict):
        raise ValueError(f"{json_path}: expected JSON object")

    metric_keys = (
        ("line", "lines"),
        ("branch", "branches"),
        ("region", "regions"),
        ("function", "functions"),
    )
    counters: dict[str, Counter] = {}
    line_map: dict[str, dict[int, LinePoint]] = {}

    if "totals" in payload and "files" in payload:
        totals = payload["totals"]
        for dim, raw_key in metric_keys:
            entry = totals[raw_key]
            counters[dim] = Counter(int(entry["covered"]), int(entry["total"]))
        for relpath, file_data in payload["files"].items():
            norm = _normalize_relpath(relpath, repo_root, source_roots)
            raw_lc = file_data.get("line_coverage")
            if isinstance(raw_lc, dict):
                pts: dict[int, LinePoint] = {}
                for line_str, info in raw_lc.items():
                    pts[int(line_str)] = LinePoint(
                        line_covered=int(info.get("hits", 0)) > 0,
                        branches_covered=int(info.get("branches_covered", 0)),
                        branches_total=int(info.get("branches_total", 0)),
                    )
                line_map[norm] = pts
    elif "data" in payload and isinstance(payload["data"], list) and payload["data"]:
        first = payload["data"][0]
        totals = first.get("totals", {})
        for dim, raw_key in metric_keys:
            entry = totals[raw_key]
            counters[dim] = Counter(int(entry["covered"]), int(entry["count"]))
        for entry in first.get("files", []):
            norm = _normalize_relpath(str(entry.get("filename", "")), repo_root, source_roots)
            hits: dict[int, int] = {}
            for seg in entry.get("segments", []):
                if isinstance(seg, list) and len(seg) >= 5 and bool(seg[3]) and not (len(seg) > 5 and seg[5]):
                    ln = int(seg[0])
                    cnt = int(seg[2])
                    hits[ln] = cnt if ln not in hits else max(hits[ln], cnt)
            br: dict[int, list[int]] = {}
            for b in entry.get("branches", []):
                if isinstance(b, list) and len(b) >= 6:
                    ln = int(b[0])
                    bucket = br.setdefault(ln, [0, 0])
                    bucket[0] += int(int(b[4]) > 0) + int(int(b[5]) > 0)
                    bucket[1] += 2
            pts = {
                ln: LinePoint(
                    line_covered=hits.get(ln, 0) > 0,
                    branches_covered=br.get(ln, [0, 0])[0],
                    branches_total=br.get(ln, [0, 0])[1],
                )
                for ln in sorted(set(hits) | set(br))
            }
            if pts:
                line_map[norm] = pts
    else:
        raise ValueError(f"{json_path}: unrecognized llvm-cov JSON schema")

    return ModuleReport(
        module=module,
        fmt="llvm-cov-json",
        counters=counters,
        packages={},
        classes={},
        line_map=line_map,
    )


def parse_python_json(
    json_path: Path,
    module: str,
    *,
    repo_root: Path,
    source_roots: Sequence[str] = (),
) -> ModuleReport:
    """Parse Python coverage.py JSON (run_python_coverage.py normalized or raw coverage json)."""
    payload = json.loads(json_path.read_text(encoding="utf-8"))
    if not isinstance(payload, dict) or not isinstance(payload.get("totals"), dict):
        raise ValueError(f"{json_path}: invalid coverage.py JSON payload")

    totals = payload["totals"]
    if isinstance(totals.get("lines"), dict) and isinstance(totals.get("branches"), dict):
        counters = {
            "line": Counter(int(totals["lines"]["covered"]), int(totals["lines"]["total"])),
            "branch": Counter(int(totals["branches"]["covered"]), int(totals["branches"]["total"])),
        }
    elif "num_statements" in totals:
        counters = {
            "line": Counter(int(totals["covered_lines"]), int(totals["num_statements"])),
            "branch": Counter(int(totals.get("covered_branches", 0)), int(totals.get("num_branches", 0))),
        }
    else:
        raise ValueError(f"{json_path}: missing line/branch totals in coverage.py JSON")

    line_map: dict[str, dict[int, LinePoint]] = {}
    files = payload.get("files", {})
    if isinstance(files, dict):
        for relpath, entry in files.items():
            if not isinstance(entry, dict):
                continue
            exec_lines = {int(x) for x in entry.get("executed_lines", ())}
            miss_lines = {int(x) for x in entry.get("missing_lines", ())}
            br_cov: dict[int, int] = {}
            br_tot: dict[int, int] = {}
            for pair in entry.get("executed_branches", ()):
                if isinstance(pair, list) and pair:
                    ln = int(pair[0])
                    br_cov[ln] = br_cov.get(ln, 0) + 1
                    br_tot[ln] = br_tot.get(ln, 0) + 1
            for pair in entry.get("missing_branches", ()):
                if isinstance(pair, list) and pair:
                    ln = int(pair[0])
                    br_tot[ln] = br_tot.get(ln, 0) + 1
            all_lines = exec_lines | miss_lines | set(br_tot)
            if not all_lines:
                continue
            norm = _normalize_relpath(relpath, repo_root, source_roots)
            line_map[norm] = {
                ln: LinePoint(
                    line_covered=ln in exec_lines,
                    branches_covered=br_cov.get(ln, 0),
                    branches_total=br_tot.get(ln, 0),
                )
                for ln in sorted(all_lines)
            }

    return ModuleReport(
        module=module,
        fmt="python-json",
        counters=counters,
        packages={},
        classes={},
        line_map=line_map,
    )


def parse_lcov(
    lcov_path: Path,
    module: str,
    *,
    repo_root: Path,
    source_roots: Sequence[str] = (),
) -> ModuleReport:
    """Parse an LCOV tracefile (such as Node 26 V8 website/coverage/lcov.info)."""
    lines_cov = 0
    lines_tot = 0
    branches_cov = 0
    branches_tot = 0
    funcs_cov = 0
    funcs_tot = 0
    line_map: dict[str, dict[int, LinePoint]] = {}

    current_sf: str | None = None
    da: dict[int, int] = {}
    brda: dict[int, list[int]] = {}
    fnda: dict[str, int] = {}
    lf: int | None = None
    lh: int | None = None
    brf: int | None = None
    brh: int | None = None
    fnf: int | None = None
    fnh: int | None = None

    def flush() -> None:
        nonlocal lines_cov, lines_tot, branches_cov, branches_tot, funcs_cov, funcs_tot
        if current_sf is None:
            return
        file_lf = lf if lf is not None else len(da)
        file_lh = lh if lh is not None else sum(1 for hits in da.values() if hits > 0)
        file_brf = brf if brf is not None else sum(v[1] for v in brda.values())
        file_brh = brh if brh is not None else sum(v[0] for v in brda.values())
        file_fnf = fnf if fnf is not None else len(fnda)
        file_fnh = fnh if fnh is not None else sum(1 for hits in fnda.values() if hits > 0)

        lines_cov += file_lh
        lines_tot += file_lf
        branches_cov += file_brh
        branches_tot += file_brf
        funcs_cov += file_fnh
        funcs_tot += file_fnf

        norm = _normalize_relpath(current_sf, repo_root, source_roots)
        pts = line_map.setdefault(norm, {})
        for ln in sorted(set(da) | set(brda)):
            bc, bt = brda.get(ln, [0, 0])
            pts[ln] = LinePoint(line_covered=da.get(ln, 0) > 0, branches_covered=bc, branches_total=bt)

    for raw_line in lcov_path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line:
            continue
        if line.startswith("SF:"):
            current_sf = line[3:].strip()
            da, brda, fnda = {}, {}, {}
            lf = lh = brf = brh = fnf = fnh = None
        elif line == "end_of_record":
            flush()
            current_sf = None
        elif line.startswith("DA:"):
            parts = line[3:].split(",")
            if len(parts) >= 2:
                ln = int(parts[0])
                hits = int(parts[1])
                da[ln] = max(da.get(ln, 0), hits)
        elif line.startswith("BRDA:"):
            parts = line[5:].split(",")
            if len(parts) >= 4:
                ln = int(parts[0])
                taken = parts[3].strip()
                bucket = brda.setdefault(ln, [0, 0])
                bucket[1] += 1
                if taken != "-" and int(taken) > 0:
                    bucket[0] += 1
        elif line.startswith("FNDA:"):
            parts = line[5:].split(",", 1)
            if len(parts) == 2:
                fnda[parts[1]] = max(fnda.get(parts[1], 0), int(parts[0]))
        elif line.startswith("LF:"):
            lf = int(line[3:])
        elif line.startswith("LH:"):
            lh = int(line[3:])
        elif line.startswith("BRF:"):
            brf = int(line[4:])
        elif line.startswith("BRH:"):
            brh = int(line[4:])
        elif line.startswith("FNF:"):
            fnf = int(line[4:])
        elif line.startswith("FNH:"):
            fnh = int(line[4:])

    if current_sf is not None:
        flush()
    if lines_tot == 0 and branches_tot == 0 and funcs_tot == 0 and not line_map:
        raise ValueError(f"{lcov_path}: empty LCOV report")

    return ModuleReport(
        module=module,
        fmt="lcov",
        counters={
            "line": Counter(lines_cov, lines_tot),
            "branch": Counter(branches_cov, branches_tot),
            "function": Counter(funcs_cov, funcs_tot),
        },
        packages={},
        classes={},
        line_map=line_map,
    )


def parse_report(
    report_path: Path,
    module: str,
    fmt: str,
    *,
    repo_root: Path,
    source_roots: Sequence[str] = (),
) -> ModuleReport:
    if fmt == "jacoco":
        return parse_jacoco_xml(report_path, module, repo_root=repo_root, source_roots=source_roots)
    if fmt == "llvm-cov-json":
        return parse_llvm_cov_json(report_path, module, repo_root=repo_root, source_roots=source_roots)
    if fmt == "python-json":
        return parse_python_json(report_path, module, repo_root=repo_root, source_roots=source_roots)
    if fmt == "lcov":
        return parse_lcov(report_path, module, repo_root=repo_root, source_roots=source_roots)
    raise ValueError(f"Unsupported coverage format {fmt!r} for module {module!r}")


def calibrated_floor(actual_percent: float, *, cushion_pp: float = 0.8, exact_100: bool = False) -> float:
    """Compute a calibrated floor <= actual with at most 1.0 pp rounding cushion."""
    if exact_100 and actual_percent >= 100.0:
        return 100.0
    if actual_percent <= 0.0:
        return 0.0
    floored = math.floor(max(0.0, actual_percent - cushion_pp) * 10.0) / 10.0
    return round(min(actual_percent, floored), 1)


def parse_git_diff_added_lines(diff_text: str) -> dict[str, set[int]]:
    """Parse `git diff -U0` output into `{repo_relative_path: {added_or_modified_line_numbers}}`."""
    changed: dict[str, set[int]] = {}
    current_path: str | None = None
    for line in diff_text.splitlines():
        if line.startswith("+++ "):
            raw_target = line[4:].strip()
            if raw_target == "/dev/null":
                current_path = None
            elif raw_target.startswith("b/"):
                current_path = raw_target[2:]
            else:
                current_path = raw_target
            continue
        if current_path is None:
            continue
        match = HUNK_HEADER_RE.match(line)
        if not match:
            continue
        start = int(match.group(1))
        count = 1 if match.group(2) is None else int(match.group(2))
        if count <= 0:
            continue
        bucket = changed.setdefault(current_path, set())
        bucket.update(range(start, start + count))
    return changed


def collect_git_diff(repo_root: Path, diff_base: str) -> str:
    """Run `git diff -U0` between `diff_base` and HEAD, falling back cleanly on shallow checkouts."""
    for diff_range in (f"{diff_base}...HEAD", diff_base):
        result = subprocess.run(
            ["git", "diff", "-U0", "--no-renames", "--no-ext-diff", diff_range],
            cwd=repo_root,
            text=True,
            capture_output=True,
            timeout=30,
        )
        if result.returncode == 0:
            return result.stdout
    raise RuntimeError(f"git diff failed against base {diff_base!r}")


def evaluate_diff_coverage(
    changed_lines: Mapping[str, set[int]],
    reports: Mapping[str, ModuleReport],
    diff_cfg: Mapping[str, object],
    *,
    base_ref: str,
) -> DiffEvaluation:
    """Check new/modified executable lines and branches against the diff coverage gate."""
    unified_lines: dict[str, dict[int, LinePoint]] = {}
    for report in reports.values():
        for relpath, pts in report.line_map.items():
            dest = unified_lines.setdefault(relpath, {})
            for ln, pt in pts.items():
                prev = dest.get(ln)
                if prev is None:
                    dest[ln] = pt
                else:
                    dest[ln] = LinePoint(
                        line_covered=prev.line_covered or pt.line_covered,
                        branches_covered=max(prev.branches_covered, pt.branches_covered),
                        branches_total=max(prev.branches_total, pt.branches_total),
                    )

    lines_cov = 0
    lines_tot = 0
    branches_cov = 0
    branches_tot = 0
    uncovered_lines: dict[str, tuple[int, ...]] = {}
    uncovered_branches: dict[str, tuple[tuple[int, int, int], ...]] = {}

    for relpath, line_numbers in sorted(changed_lines.items()):
        file_pts = unified_lines.get(relpath)
        if not file_pts:
            continue
        missed_ln: list[int] = []
        missed_br: list[tuple[int, int, int]] = []
        for ln in sorted(line_numbers):
            pt = file_pts.get(ln)
            if pt is None:
                continue
            lines_tot += 1
            if pt.line_covered:
                lines_cov += 1
            else:
                missed_ln.append(ln)
            if pt.branches_total > 0:
                branches_tot += pt.branches_total
                branches_cov += pt.branches_covered
                if pt.branches_covered < pt.branches_total:
                    missed_br.append((ln, pt.branches_covered, pt.branches_total))
        if missed_ln:
            uncovered_lines[relpath] = tuple(missed_ln)
        if missed_br:
            uncovered_branches[relpath] = tuple(missed_br)

    min_line = float(diff_cfg["min_line"])
    min_branch = float(diff_cfg["min_branch"])
    min_exec_lines = int(diff_cfg["min_executable_lines"])
    min_branches = int(diff_cfg["min_branches"])

    failures: list[str] = []
    line_pct = 100.0 if lines_tot == 0 else round((lines_cov / lines_tot) * 100.0, 2)
    branch_pct = 100.0 if branches_tot == 0 else round((branches_cov / branches_tot) * 100.0, 2)
    if lines_tot >= min_exec_lines and line_pct < min_line:
        failures.append(
            f"PR diff line coverage {line_pct:.2f}% ({lines_cov}/{lines_tot}) is below "
            f"new-code floor {min_line:.2f}%"
        )
    if branches_tot >= min_branches and branch_pct < min_branch:
        failures.append(
            f"PR diff branch coverage {branch_pct:.2f}% ({branches_cov}/{branches_tot}) is below "
            f"new-code floor {min_branch:.2f}%"
        )

    return DiffEvaluation(
        base_ref=base_ref,
        lines_covered=lines_cov,
        lines_total=lines_tot,
        branches_covered=branches_cov,
        branches_total=branches_tot,
        uncovered_lines=uncovered_lines,
        uncovered_branches=uncovered_branches,
        failures=tuple(failures),
    )


def load_config(config_path: Path) -> dict[str, object]:
    if not config_path.is_file():
        raise FileNotFoundError(f"Coverage budget config not found: {config_path}")
    data = json.loads(config_path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or data.get("schema_version") != 1:
        raise ValueError(f"{config_path}: expected schema_version == 1")
    for key in ("max_slack_pp", "diff_gate", "class_floor", "modules", "packages"):
        if key not in data:
            raise ValueError(f"{config_path}: missing required top-level key {key!r}")
    return data


def _check_dimension(
    label: str,
    dim: str,
    counter: Counter,
    floor: float,
    max_slack_pp: float,
    floor_failures: list[str],
    ratchet_failures: list[str],
    *,
    exact_100: bool = False,
) -> float | None:
    actual = counter.percent
    if actual < floor:
        floor_failures.append(
            f"{label} {dim} coverage {actual:.2f}% ({counter.covered}/{counter.total}) "
            f"is below floor {floor:.2f}%"
        )
        return None
    slack = round(actual - floor, 2)
    if slack > max_slack_pp:
        suggested = calibrated_floor(actual, exact_100=exact_100)
        ratchet_failures.append(
            f"{label} {dim} coverage {actual:.2f}% exceeds floor {floor:.2f}% by "
            f"{slack:.2f} pp (> {max_slack_pp:.2f} pp ratchet limit) — raise floor to {suggested:.1f}%"
        )
        return suggested
    return None


def evaluate_coverage(
    repo_root: Path,
    config: Mapping[str, object],
    *,
    scope: str = "android-ci",
    diff_base: str | None = None,
    diff_text: str | None = None,
    report_overrides: Mapping[str, Path] | None = None,
) -> GateEvaluation:
    """Parse configured coverage reports and enforce floors, class ledgers, ratchet, and PR diff."""
    max_slack_pp = float(config["max_slack_pp"])
    modules_cfg = config["modules"]
    packages_cfg = config["packages"]
    class_cfg = config["class_floor"]
    diff_cfg = config["diff_gate"]
    if not isinstance(modules_cfg, dict) or not isinstance(packages_cfg, dict):
        raise ValueError("Invalid modules or packages configuration")
    if not isinstance(class_cfg, dict) or not isinstance(diff_cfg, dict):
        raise ValueError("Invalid class_floor or diff_gate configuration")

    reports: dict[str, ModuleReport] = {}
    overrides = report_overrides or {}

    for mod_name, mod_spec in modules_cfg.items():
        if not isinstance(mod_spec, dict):
            raise ValueError(f"Invalid spec for module {mod_name!r}")
        req_scopes = mod_spec.get("required_in_scopes", ["all"])
        required = scope in req_scopes or scope == "all"
        report_path = overrides.get(mod_name, repo_root / str(mod_spec["report"]))
        if not report_path.is_file():
            if required:
                raise FileNotFoundError(
                    f"Required coverage report missing for {mod_name!r}: {report_path}"
                )
            continue
        reports[mod_name] = parse_report(
            report_path,
            mod_name,
            str(mod_spec["format"]),
            repo_root=repo_root,
            source_roots=tuple(mod_spec.get("source_roots", ())),
        )

    floor_failures: list[str] = []
    ratchet_failures: list[str] = []
    class_failures: list[str] = []
    ratchet_modules: dict[str, dict[str, float]] = {}
    ratchet_packages: dict[str, dict[str, float]] = {}
    ratchet_class_removals: dict[str, list[str]] = {}
    ratchet_class_updates: dict[str, dict[str, dict[str, float]]] = {}

    # 1. Module-level multi-dimensional floors + anti-slack ratchet.
    for mod_name, report in reports.items():
        mod_spec = modules_cfg[mod_name]
        floors = mod_spec["floors"]
        expected_dims = FORMAT_COUNTERS[report.fmt]
        for dim in expected_dims:
            if dim not in floors:
                raise ValueError(f"Missing {dim!r} floor for module {mod_name!r}")
            exact_100 = mod_name == "native-c" and dim == "function"
            suggested = _check_dimension(
                f"module:{mod_name}",
                dim,
                report.counters[dim],
                float(floors[dim]),
                max_slack_pp,
                floor_failures,
                ratchet_failures,
                exact_100=exact_100,
            )
            if suggested is not None:
                ratchet_modules.setdefault(mod_name, {})[dim] = suggested

    # 2. High-integrity package floors + anti-slack ratchet.
    for pkg_name, pkg_spec in packages_cfg.items():
        mod_name = str(pkg_spec["module"])
        if mod_name not in reports:
            continue
        report = reports[mod_name]
        pkg_counters = report.packages.get(pkg_name)
        if pkg_counters is None:
            floor_failures.append(f"package:{pkg_name} not found in module {mod_name!r} JaCoCo report")
            continue
        floors = pkg_spec["floors"]
        for dim in JACOCO_COUNTERS:
            if dim not in floors:
                raise ValueError(f"Missing {dim!r} floor for package {pkg_name!r}")
            suggested = _check_dimension(
                f"package:{pkg_name}",
                dim,
                pkg_counters[dim],
                float(floors[dim]),
                max_slack_pp,
                floor_failures,
                ratchet_failures,
            )
            if suggested is not None:
                ratchet_packages.setdefault(pkg_name, {})[dim] = suggested

    # 3. Per-class floor + exact shrinking exception ledger.
    min_cls_line = float(class_cfg["min_line"])
    min_cls_branch = float(class_cfg["min_branch"])
    exceptions_by_mod = class_cfg.get("exceptions", {})

    for mod_name, report in reports.items():
        if report.fmt != "jacoco":
            continue
        mod_exceptions = exceptions_by_mod.get(mod_name, {})
        seen_exempt: set[str] = set()
        for cls_name, cls_counters in sorted(report.classes.items()):
            line_c = cls_counters["line"]
            branch_c = cls_counters["branch"]
            if line_c.total == 0:
                continue
            line_ok = line_c.percent >= min_cls_line
            branch_ok = branch_c.total == 0 or branch_c.percent >= min_cls_branch

            if cls_name not in mod_exceptions:
                if not line_ok:
                    class_failures.append(
                        f"class:{mod_name}/{cls_name} line coverage {line_c.percent:.2f}% "
                        f"({line_c.covered}/{line_c.total}) is below per-class floor {min_cls_line:.2f}%"
                    )
                if not branch_ok:
                    class_failures.append(
                        f"class:{mod_name}/{cls_name} branch coverage {branch_c.percent:.2f}% "
                        f"({branch_c.covered}/{branch_c.total}) is below per-class floor {min_cls_branch:.2f}%"
                    )
                continue

            seen_exempt.add(cls_name)
            ledger = mod_exceptions[cls_name]
            if line_ok and branch_ok:
                ratchet_failures.append(
                    f"class:{mod_name}/{cls_name} graduated above per-class floor "
                    f"(line={line_c.percent:.2f}%, branch={branch_c.percent:.2f}%) — "
                    f"remove from class_floor.exceptions[{mod_name!r}]"
                )
                ratchet_class_removals.setdefault(mod_name, []).append(cls_name)
                continue

            entry_updates: dict[str, float] = {}
            line_floor = float(ledger["line"])
            if line_c.percent < line_floor:
                class_failures.append(
                    f"class:{mod_name}/{cls_name} line coverage {line_c.percent:.2f}% "
                    f"({line_c.covered}/{line_c.total}) regressed below exception ledger floor {line_floor:.2f}%"
                )
            elif not line_ok and round(line_c.percent - line_floor, 2) > max_slack_pp:
                new_line = calibrated_floor(line_c.percent)
                ratchet_failures.append(
                    f"class:{mod_name}/{cls_name} line coverage {line_c.percent:.2f}% exceeds ledger "
                    f"floor {line_floor:.2f}% by {line_c.percent - line_floor:.2f} pp — raise to {new_line:.1f}%"
                )
                entry_updates["line"] = new_line

            if branch_c.total > 0 and "branch" in ledger:
                branch_floor = float(ledger["branch"])
                if branch_c.percent < branch_floor:
                    class_failures.append(
                        f"class:{mod_name}/{cls_name} branch coverage {branch_c.percent:.2f}% "
                        f"({branch_c.covered}/{branch_c.total}) regressed below exception ledger floor "
                        f"{branch_floor:.2f}%"
                    )
                elif not branch_ok and round(branch_c.percent - branch_floor, 2) > max_slack_pp:
                    new_branch = calibrated_floor(branch_c.percent)
                    ratchet_failures.append(
                        f"class:{mod_name}/{cls_name} branch coverage {branch_c.percent:.2f}% exceeds ledger "
                        f"floor {branch_floor:.2f}% by {branch_c.percent - branch_floor:.2f} pp — "
                        f"raise to {new_branch:.1f}%"
                    )
                    entry_updates["branch"] = new_branch
            if entry_updates:
                ratchet_class_updates.setdefault(mod_name, {})[cls_name] = entry_updates

        stale = sorted(set(mod_exceptions) - seen_exempt)
        for cls_name in stale:
            ratchet_failures.append(
                f"class:{mod_name}/{cls_name} in class_floor.exceptions[{mod_name!r}] "
                f"no longer exists in JaCoCo report — remove stale entry"
            )
            ratchet_class_removals.setdefault(mod_name, []).append(cls_name)

    # 4. Optional PR diff / new-code coverage gate.
    diff_eval: DiffEvaluation | None = None
    if diff_base is not None or diff_text is not None:
        raw_diff = diff_text if diff_text is not None else collect_git_diff(repo_root, diff_base or "HEAD")
        changed = parse_git_diff_added_lines(raw_diff)
        diff_eval = evaluate_diff_coverage(
            changed,
            reports,
            diff_cfg,
            base_ref=diff_base or "custom-diff",
        )

    ratchet_snippet: dict[str, object] = {}
    if ratchet_modules:
        ratchet_snippet["modules"] = ratchet_modules
    if ratchet_packages:
        ratchet_snippet["packages"] = ratchet_packages
    if ratchet_class_removals:
        ratchet_snippet["remove_class_exceptions"] = ratchet_class_removals
    if ratchet_class_updates:
        ratchet_snippet["update_class_exceptions"] = ratchet_class_updates

    return GateEvaluation(
        reports=reports,
        floor_failures=tuple(floor_failures),
        ratchet_failures=tuple(ratchet_failures),
        class_failures=tuple(class_failures),
        diff_eval=diff_eval,
        ratchet_snippet=ratchet_snippet,
    )


def build_calibrated_config(
    config: Mapping[str, object],
    reports: Mapping[str, ModuleReport],
) -> dict[str, object]:
    """Return a deep copy of `config` with floors and class exceptions calibrated from `reports`."""
    updated = json.loads(json.dumps(config))
    min_cls_line = float(updated["class_floor"]["min_line"])
    min_cls_branch = float(updated["class_floor"]["min_branch"])

    for mod_name, report in reports.items():
        floors: dict[str, float] = {}
        for dim in FORMAT_COUNTERS[report.fmt]:
            exact_100 = mod_name == "native-c" and dim == "function"
            floors[dim] = calibrated_floor(report.counters[dim].percent, exact_100=exact_100)
        updated["modules"][mod_name]["floors"] = floors

    for pkg_name, pkg_spec in updated["packages"].items():
        mod_name = pkg_spec["module"]
        if mod_name not in reports or pkg_name not in reports[mod_name].packages:
            continue
        pkg_counters = reports[mod_name].packages[pkg_name]
        pkg_spec["floors"] = {
            dim: calibrated_floor(pkg_counters[dim].percent) for dim in JACOCO_COUNTERS
        }

    exceptions = updated["class_floor"].setdefault("exceptions", {})
    for mod_name, report in reports.items():
        if report.fmt != "jacoco":
            continue
        mod_exc: dict[str, dict[str, float]] = {}
        for cls_name, cls_counters in sorted(report.classes.items()):
            line_c = cls_counters["line"]
            branch_c = cls_counters["branch"]
            if line_c.total == 0:
                continue
            line_ok = line_c.percent >= min_cls_line
            branch_ok = branch_c.total == 0 or branch_c.percent >= min_cls_branch
            if not (line_ok and branch_ok):
                entry: dict[str, float] = {"line": calibrated_floor(line_c.percent)}
                if branch_c.total > 0:
                    entry["branch"] = calibrated_floor(branch_c.percent)
                mod_exc[cls_name] = entry
        if mod_exc:
            exceptions[mod_name] = mod_exc
        else:
            exceptions.pop(mod_name, None)

    return updated


def _fmt_counter(counters: Mapping[str, Counter], key: str) -> str:
    c = counters.get(key)
    if c is None:
        return "—"
    return f"{c.percent:.2f}% ({c.covered}/{c.total})"


def format_markdown_summary(evaluation: GateEvaluation, config: Mapping[str, object]) -> str:
    """Render a multi-dimensional coverage summary table suitable for $GITHUB_STEP_SUMMARY."""
    status_badge = "PASS" if evaluation.passed else "FAIL"
    lines = [
        f"## Multi-Dimensional Coverage Gate ({status_badge})",
        "",
        "| Module | Format | Line | Branch | Instruction / Region | Method / Function | Complexity | Class |",
        "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    for mod_name, report in evaluation.reports.items():
        c = report.counters
        third = _fmt_counter(c, "instruction") if "instruction" in c else _fmt_counter(c, "region")
        fourth = _fmt_counter(c, "method") if "method" in c else _fmt_counter(c, "function")
        lines.append(
            f"| `{mod_name}` | `{report.fmt}` | {_fmt_counter(c, 'line')} | "
            f"{_fmt_counter(c, 'branch')} | {third} | {fourth} | "
            f"{_fmt_counter(c, 'complexity')} | {_fmt_counter(c, 'class')} |"
        )

    packages_cfg = config.get("packages", {})
    pkg_rows: list[str] = []
    if isinstance(packages_cfg, dict):
        for pkg_name, pkg_spec in packages_cfg.items():
            mod_name = str(pkg_spec["module"])
            report = evaluation.reports.get(mod_name)
            if report is None or pkg_name not in report.packages:
                continue
            pc = report.packages[pkg_name]
            pkg_rows.append(
                f"| `{pkg_name}` | `{mod_name}` | {_fmt_counter(pc, 'line')} | "
                f"{_fmt_counter(pc, 'branch')} | {_fmt_counter(pc, 'instruction')} | "
                f"{_fmt_counter(pc, 'method')} | {_fmt_counter(pc, 'complexity')} | "
                f"{_fmt_counter(pc, 'class')} |"
            )
    if pkg_rows:
        lines.extend(
            [
                "",
                "### High-Integrity Package Floors",
                "",
                "| Package | Module | Line | Branch | Instruction | Method | Complexity | Class |",
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |",
                *pkg_rows,
            ]
        )

    if evaluation.diff_eval is not None:
        de = evaluation.diff_eval
        diff_status = "PASS" if not de.failures else "FAIL"
        lines.extend(
            [
                "",
                f"### PR Diff / New-Code Coverage ({diff_status}, base `{de.base_ref}`)",
                "",
                f"- **Changed executable lines:** {de.line_percent:.2f}% ({de.lines_covered}/{de.lines_total})",
                f"- **Changed branches:** {de.branch_percent:.2f}% ({de.branches_covered}/{de.branches_total})",
            ]
        )

    if not evaluation.passed:
        lines.extend(["", "### Failures", ""])
        for msg in (
            *evaluation.floor_failures,
            *evaluation.class_failures,
            *evaluation.ratchet_failures,
            *(evaluation.diff_eval.failures if evaluation.diff_eval else ()),
        ):
            lines.append(f"- {msg}")
    return "\n".join(lines) + "\n"


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true", help="Enforce floors, class ledger, ratchet, and diff gate")
    mode.add_argument("--report", action="store_true", help="Print coverage summary without failing on thresholds")
    mode.add_argument(
        "--calibrate",
        action="store_true",
        help="Print a calibrated checks/budgets/coverage.json generated from current reports",
    )
    parser.add_argument("--repo", type=Path, default=REPO_ROOT, help="Repository root directory")
    parser.add_argument(
        "--config",
        type=Path,
        default=None,
        help="Path to coverage.json (defaults to <repo>/checks/budgets/coverage.json)",
    )
    parser.add_argument(
        "--scope",
        choices=("android-ci", "website", "all"),
        default="android-ci",
        help="Required report scope (default: android-ci)",
    )
    parser.add_argument(
        "--diff-base",
        default=None,
        help="Optional git base SHA/ref for PR diff new-code coverage enforcement",
    )
    parser.add_argument(
        "--summary-md",
        type=Path,
        default=None,
        help="Optional file path to append Markdown summary (e.g. $GITHUB_STEP_SUMMARY)",
    )
    parser.add_argument(
        "--write",
        action="store_true",
        help="With --calibrate, write the updated config back to --config in place",
    )
    args = parser.parse_args(argv)

    repo_root = args.repo.resolve()
    config_path = (repo_root / DEFAULT_CONFIG) if args.config is None else args.config
    try:
        config = load_config(config_path)
        evaluation = evaluate_coverage(
            repo_root,
            config,
            scope=args.scope,
            diff_base=args.diff_base,
        )
    except (OSError, ValueError, KeyError, ET.ParseError, subprocess.SubprocessError, RuntimeError) as error:
        print(f"Coverage gate error: {error}", file=sys.stderr)
        return 1

    if args.calibrate:
        updated = build_calibrated_config(config, evaluation.reports)
        rendered = json.dumps(updated, indent=2, sort_keys=False) + "\n"
        if args.write:
            config_path.write_text(rendered, encoding="utf-8")
        else:
            print(rendered, end="")
        return 0

    summary = format_markdown_summary(evaluation, config)
    print(summary, end="")
    if args.summary_md is not None:
        args.summary_md.parent.mkdir(parents=True, exist_ok=True)
        with args.summary_md.open("a", encoding="utf-8") as handle:
            handle.write(summary)

    if args.report:
        return 0

    if not evaluation.passed:
        for group_name, items in (
            ("Floor breaches", evaluation.floor_failures),
            ("Per-class floor breaches", evaluation.class_failures),
            ("Anti-slack ratchet required", evaluation.ratchet_failures),
            ("PR diff coverage breaches", evaluation.diff_eval.failures if evaluation.diff_eval else ()),
        ):
            if items:
                print(f"\n{group_name}:", file=sys.stderr)
                for item in items:
                    print(f"  - {item}", file=sys.stderr)
        if evaluation.ratchet_snippet:
            print(
                "\nUpdated ratchet snippet (apply to checks/budgets/coverage.json or run "
                "`python3 scripts/check_coverage.py --calibrate`):",
                file=sys.stderr,
            )
            print(json.dumps(evaluation.ratchet_snippet, indent=2, sort_keys=True), file=sys.stderr)
        if evaluation.diff_eval and (
            evaluation.diff_eval.uncovered_lines or evaluation.diff_eval.uncovered_branches
        ):
            print("\nUncovered changed lines/branches:", file=sys.stderr)
            for rel, lns in sorted(evaluation.diff_eval.uncovered_lines.items()):
                print(f"  - {rel}: uncovered lines {list(lns)}", file=sys.stderr)
            for rel, brs in sorted(evaluation.diff_eval.uncovered_branches.items()):
                formatted = ", ".join(f"L{ln}({cov}/{tot})" for ln, cov, tot in brs)
                print(f"  - {rel}: partial branches {formatted}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
