"""Require the union of API 35 shard reports to match every discovered JUnit @Test method."""

from dataclasses import dataclass
import importlib.util
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET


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

from parchment_verify.source_lex import (  # noqa: E402, F401
    split_top_level_commas as _split_top_level_commas,
    strip_comments_and_strings,
)


TARGET_API_LEVEL = 35
TEST_ANNOTATION_RE = re.compile(r"@\s*(?:org\s*\.\s*junit\s*\.\s*)?Test\b")
PACKAGE_RE = re.compile(r"^\s*package\s+([\w.]+)", re.MULTILINE)
ANNOTATION_NAME_RE = re.compile(r"@\s*(?:[a-z]+:)?([A-Za-z_]\w*(?:\s*\.\s*[A-Za-z_]\w*)*)")
JAVA_METHOD_RE = re.compile(
    r"\s*(?:public\s+(?:final\s+)?|final\s+public\s+)void\s+([A-Za-z_$][\w$]*)\s*\("
)
KOTLIN_METHOD_RE = re.compile(
    r"\s*(?:(?:public|final|open)\s+)*fun\s+(?:`([^`\r\n]+)`|([A-Za-z_$][\w$]*))\s*\("
)
CLASS_HEADER_RE = re.compile(
    r"(?<![.\w:$])(?:(?:public|protected|private|internal|final|open|abstract|static|sealed|inner|data|enum|value)\s+)*"
    r"class\s+([A-Za-z_$][\w$]*)\b"
)
UNSUPPORTED_RUNNER_RE = re.compile(r"\b(?:Parameterized|Enclosed|Suite|Theories)\b")
SDK_PARAM_RE = re.compile(r"^\s*(minSdkVersion|maxSdkVersion)\s*=\s*(\d+)\s*$")

TEST_NAMES = frozenset({"Test", "org.junit.Test"})
IGNORE_NAMES = frozenset({"Ignore", "org.junit.Ignore"})
RUN_WITH_NAMES = frozenset({"RunWith", "org.junit.runner.RunWith"})
SDK_SUPPRESS_NAMES = frozenset({"SdkSuppress", "androidx.test.filters.SdkSuppress"})
CONFIG_NAMES = frozenset({"Config", "org.robolectric.annotation.Config"})
TEST_ANNOTATIONS = TEST_NAMES | IGNORE_NAMES | RUN_WITH_NAMES | SDK_SUPPRESS_NAMES | CONFIG_NAMES
_ANNOTATION_PATTERN = "|".join(map(re.escape, sorted(TEST_ANNOTATIONS)))
ANNOTATION_ALIAS_RE = re.compile(
    rf"(?:^|;)\s*import\s+(?:{_ANNOTATION_PATTERN})\s+as\b"
    rf"|\btypealias\s+(?:`[^`\n]+`|\w+)\s*=\s*(?:{_ANNOTATION_PATTERN})\b",
    re.MULTILINE,
)
PROJECTS = {
    "library": ("library", (1, 2, 3, 4)),
    "adpf": ("adpf", (1,)),
    "sample": ("sample", (4,)),
    "compose": ("examples/compose", (0, 5)),
    "showcase": ("examples/compose/showcase", (5,)),
}


@dataclass(frozen=True)
class TestSpec:
    active: frozenset[str]
    ignored: frozenset[str]


@dataclass(frozen=True)
class ClassScope:
    name: str
    body_start: int
    body_end: int
    is_top_level: bool
    is_abstract: bool
    is_ignored: bool
    annotations: tuple[tuple[str, str | None], ...]


def _skip_whitespace(source, pos):
    length = len(source)
    while pos < length and source[pos].isspace():
        pos += 1
    return pos


def _skip_balanced_parens(source, pos):
    depth = 0
    length = len(source)
    while pos < length:
        ch = source[pos]
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return pos + 1
        pos += 1
    return pos


def _consume_annotation_chain(source, start):
    annotations = []
    pos = start
    length = len(source)
    while pos < length:
        match = ANNOTATION_NAME_RE.match(source, pos)
        if not match:
            break
        name = "".join(match.group(1).split())
        pos = _skip_whitespace(source, match.end())
        raw_args = None
        if pos < length and source[pos] == "(":
            args_end = _skip_balanced_parens(source, pos)
            raw_args = source[pos + 1 : args_end - 1]
            pos = args_end
        annotations.append((name, raw_args))
        next_pos = _skip_whitespace(source, pos)
        if next_pos < length and source[next_pos] == "@":
            pos = next_pos
        else:
            return tuple(annotations), pos
    return tuple(annotations), pos


def _annotation_chains(source, *, is_kotlin=False):
    chains = []
    pos = 0
    length = len(source)
    while pos < length:
        ch = source[pos]
        if is_kotlin and ch == "`":
            pos += 1
            while pos < length and source[pos] not in ("`", "\n"):
                pos += 1
            if pos < length and source[pos] == "`":
                pos += 1
            continue
        if ch == "@":
            annotations, end = _consume_annotation_chain(source, pos)
            if annotations:
                chains.append((pos, end, annotations))
                pos = end
                continue
        pos += 1
    return chains


def _validate_annotations_for_api35(annotations, file):
    for name, raw_args in annotations:
        if name in RUN_WITH_NAMES and UNSUPPORTED_RUNNER_RE.search(raw_args or ""):
            raise ValueError(f"Unsupported JUnit runner @RunWith({raw_args}) in {file}")
        if name in SDK_SUPPRESS_NAMES:
            if raw_args is None or not raw_args.strip():
                continue
            for item in _split_top_level_commas(raw_args):
                match = SDK_PARAM_RE.match(item)
                if not match:
                    raise ValueError(f"Unsupported @SdkSuppress({raw_args}) in {file}")
                key, raw_value = match.group(1), match.group(2)
                value = int(raw_value)
                if key == "minSdkVersion" and value > TARGET_API_LEVEL:
                    raise ValueError(
                        f"Unsupported @SdkSuppress(minSdkVersion={value}) > API {TARGET_API_LEVEL} in {file}"
                    )
                if key == "maxSdkVersion" and value < TARGET_API_LEVEL:
                    raise ValueError(
                        f"Unsupported @SdkSuppress(maxSdkVersion={value}) < API {TARGET_API_LEVEL} in {file}"
                    )


def _brace_depths(source, *, is_kotlin=False):
    depths = [0] * (len(source) + 1)
    depth = 0
    i = 0
    length = len(source)
    while i < length:
        depths[i] = depth
        ch = source[i]
        if is_kotlin and ch == "`":
            i += 1
            while i < length and source[i] not in ("`", "\n"):
                depths[i] = depth
                i += 1
            if i < length and source[i] == "`":
                depths[i] = depth
                i += 1
            continue
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth = max(0, depth - 1)
        i += 1
    depths[length] = depth
    return depths


def _find_class_body(source, start, header_limit, *, is_kotlin=False):
    pos = start
    length = len(source)
    paren_depth = 0
    while pos < header_limit:
        ch = source[pos]
        if is_kotlin and ch == "`":
            pos += 1
            while pos < header_limit and source[pos] not in ("`", "\n"):
                pos += 1
            if pos < header_limit and source[pos] == "`":
                pos += 1
            continue
        if ch == "(":
            paren_depth += 1
        elif ch == ")":
            paren_depth = max(0, paren_depth - 1)
        elif ch in ";}" and paren_depth == 0:
            return None
        elif ch == "{" and paren_depth == 0:
            body_start = pos
            brace_depth = 1
            pos += 1
            while pos < length and brace_depth > 0:
                c = source[pos]
                if is_kotlin and c == "`":
                    pos += 1
                    while pos < length and source[pos] not in ("`", "\n"):
                        pos += 1
                    if pos < length and source[pos] == "`":
                        pos += 1
                    continue
                if c == "{":
                    brace_depth += 1
                elif c == "}":
                    brace_depth -= 1
                    if brace_depth == 0:
                        return body_start, pos
                pos += 1
            return body_start, length
        pos += 1
    return None


def _class_scopes(stripped, chains, *, is_kotlin=False):
    depths = _brace_depths(stripped, is_kotlin=is_kotlin)
    annotations_before = {}
    for _, end, annotations in chains:
        annotations_before[_skip_whitespace(stripped, end)] = annotations

    scopes = []
    matches = list(CLASS_HEADER_RE.finditer(stripped))
    for idx, match in enumerate(matches):
        header_start = match.start()
        header_end = match.end()
        header_limit = matches[idx + 1].start() if idx + 1 < len(matches) else len(stripped)
        body = _find_class_body(stripped, header_end, header_limit, is_kotlin=is_kotlin)
        if body is None:
            continue
        body_start, body_end = body
        class_annotations = annotations_before.get(header_start, ())
        is_abstract = bool(re.search(r"\babstract\b", stripped[header_start:header_end]))
        is_ignored = any(name in IGNORE_NAMES for name, _ in class_annotations)
        scopes.append(
            ClassScope(
                name=match.group(1),
                body_start=body_start,
                body_end=body_end,
                is_top_level=(depths[header_start] == 0),
                is_abstract=is_abstract,
                is_ignored=is_ignored,
                annotations=class_annotations,
            )
        )
    return scopes


def _api35_names(file, class_annotations, method_annotations, method_name):
    _validate_annotations_for_api35(class_annotations, file)
    _validate_annotations_for_api35(method_annotations, file)
    return (method_name,)


def discover_tests(project):
    return discover_source_tests(project / "src/androidTest", _api35_names)


def discover_source_tests(directory, case_names, *, parameterized_suite=None):
    active = set()
    ignored = set()
    for file in sorted(directory.rglob("*")):
        if file.suffix not in (".java", ".kt"):
            continue
        is_kotlin = file.suffix == ".kt"
        source = file.read_text(encoding="utf-8")
        stripped = strip_comments_and_strings(source, is_kotlin=is_kotlin)
        if is_kotlin and ANNOTATION_ALIAS_RE.search(stripped):
            raise ValueError(f"Unsupported test annotation alias in {file}")
        chains = _annotation_chains(stripped, is_kotlin=is_kotlin)
        scopes = _class_scopes(stripped, chains, is_kotlin=is_kotlin)

        for _, _, annotations in chains:
            for name, raw_args in annotations:
                if name in RUN_WITH_NAMES and UNSUPPORTED_RUNNER_RE.search(raw_args or ""):
                    if file == parameterized_suite and (raw_args or "").strip() == "Parameterized.class":
                        continue
                    raise ValueError(f"Unsupported JUnit runner @RunWith({raw_args}) in {file}")

        method_re = KOTLIN_METHOD_RE if is_kotlin else JAVA_METHOD_RE
        found_in_file = []
        for chain_start, chain_end, annotations in chains:
            ann_names = {name for name, _ in annotations}
            if not (TEST_NAMES & ann_names):
                continue

            enclosing_candidates = [
                scope for scope in scopes if scope.body_start < chain_start < scope.body_end
            ]
            if not enclosing_candidates:
                raise ValueError(f"Unsupported @Test outside class {file.stem} in {file}")
            enclosing = max(enclosing_candidates, key=lambda scope: scope.body_start)
            if enclosing.is_abstract:
                raise ValueError(
                    f"Unsupported @Test in abstract class {enclosing.name} in {file}"
                )
            if not enclosing.is_top_level or enclosing.name != file.stem:
                raise ValueError(
                    f"Unsupported @Test outside top-level class {file.stem} "
                    f"(found in {enclosing.name}) in {file}"
                )

            method_match = method_re.match(stripped, chain_end)
            if not method_match:
                raise ValueError(f"Unsupported test declaration in {file}")
            method_name = method_match.group(1) or (method_match.group(2) if is_kotlin else None)
            is_ignored = enclosing.is_ignored or bool(IGNORE_NAMES & ann_names)
            names = case_names(file, enclosing.annotations, annotations, method_name)
            found_in_file.append((names, is_ignored))

        raw_test_annotations = len(TEST_ANNOTATION_RE.findall(stripped))
        if len(found_in_file) != raw_test_annotations:
            raise ValueError(f"Unsupported test declaration in {file}")
        if not found_in_file:
            continue

        package = PACKAGE_RE.search(stripped)
        if not package:
            raise ValueError(f"Missing package in {file}")
        for names, is_ignored in found_in_file:
            for name in names:
                key = f"{package.group(1)}.{file.stem}#{name}"
                if key in active or key in ignored:
                    raise ValueError(f"Duplicate declaration {key}")
                if is_ignored:
                    ignored.add(key)
                else:
                    active.add(key)

    if not active and not ignored:
        raise ValueError(f"No tests found under {directory}")
    return TestSpec(active=frozenset(active), ignored=frozenset(ignored))


def expected_tests(project):
    return set(discover_tests(project).active)


def _parse_non_negative_int(value, label, path):
    if value is None or not value.isdigit():
        raise ValueError(f"Missing or invalid {label} attribute in {path}")
    return int(value)


def _validate_suite(suite, path):
    cases = suite.findall("testcase")
    if suite.find(".//testsuite") is not None or suite.findall(".//testcase") != cases:
        raise ValueError(f"Nested JUnit results in {path}")
    if not cases:
        raise ValueError(f"Empty testsuite in {path}")
    tests_count = _parse_non_negative_int(suite.get("tests"), "tests", path)
    if tests_count != len(cases):
        raise ValueError(f"Inconsistent case count in {path}")
    for key in ("errors", "failures"):
        if suite.get(key) != "0":
            raise ValueError(f"Missing or nonzero {key} count in {path}")
    skipped_attr = _parse_non_negative_int(suite.get("skipped"), "skipped", path)
    skipped_cases = 0
    for case in cases:
        if not case.get("classname") or not case.get("name"):
            raise ValueError(f"Missing testcase classname or name in {path}")
        if case.find("failure") is not None or case.find("error") is not None:
            raise ValueError(f"Unsuccessful case in {path}")
        if case.find("skipped") is not None:
            skipped_cases += 1
    if len(suite.findall(".//skipped")) != skipped_cases:
        raise ValueError(f"Misplaced or duplicate skipped result in {path}")
    if skipped_attr != skipped_cases:
        raise ValueError(f"Inconsistent skipped count in {path}")
    return len(cases), skipped_cases


def read_report(path):
    root = ET.parse(path).getroot()
    if any(element.tag in {"failure", "error"} for element in root.iter()):
        raise ValueError(f"Unsuccessful case in {path}")
    if root.tag == "testsuite":
        _validate_suite(root, path)
        return [root]
    if root.tag == "testsuites":
        suites = root.findall("testsuite")
        if not suites:
            raise ValueError(f"Missing suites in {path}")
        total_cases = 0
        total_skipped = 0
        for suite in suites:
            cases, skipped = _validate_suite(suite, path)
            total_cases += cases
            total_skipped += skipped
        if (
            root.findall(".//testsuite") != suites
            or len(root.findall(".//testcase")) != total_cases
            or len(root.findall(".//skipped")) != total_skipped
        ):
            raise ValueError(f"Misplaced JUnit results in {path}")
        if root.get("tests") is not None and root.get("tests") != str(total_cases):
            raise ValueError(f"Inconsistent root case count in {path}")
        for key in ("errors", "failures"):
            if root.get(key) is not None and root.get(key) != "0":
                raise ValueError(f"Nonzero root {key} count in {path}")
        if root.get("skipped") is not None and root.get("skipped") != str(total_skipped):
            raise ValueError(f"Inconsistent root skipped count in {path}")
        return suites
    raise ValueError(f"Unsupported XML root <{root.tag}> in {path}")


def merge_reports(root, reports):
    result = ET.Element("testsuites", failures="0", errors="0")
    consumed = set()
    total_tests = 0
    total_skipped = 0
    for label, (project, shards) in PROJECTS.items():
        spec = discover_tests(root / project)
        seen_passed = set()
        seen_skipped = set()
        for shard in shards:
            folder = reports / f"device-xml-{shard}" / label
            files = sorted(folder.glob("TEST-*.xml"))
            if not files:
                raise ValueError(f"Missing reports under {folder}")
            for file in files:
                consumed.add(file)
                for suite in read_report(file):
                    for case in suite.findall("testcase"):
                        key = f"{case.get('classname')}#{case.get('name')}"
                        if key in seen_passed or key in seen_skipped:
                            raise ValueError(f"Duplicate result for {key} in {file}")
                        if case.find("skipped") is not None:
                            seen_skipped.add(key)
                        else:
                            seen_passed.add(key)
                    result.append(suite)
        if spec.active != seen_passed:
            raise ValueError(
                f"{label} active mismatch: missing {sorted(spec.active - seen_passed)}, "
                f"extra {sorted(seen_passed - spec.active)}"
            )
        if spec.ignored != seen_skipped:
            raise ValueError(
                f"{label} ignored mismatch: missing {sorted(spec.ignored - seen_skipped)}, "
                f"unexpected skips {sorted(seen_skipped - spec.ignored)}"
            )
        total_tests += len(seen_passed) + len(seen_skipped)
        total_skipped += len(seen_skipped)
    if consumed != set(reports.rglob("*.xml")):
        raise ValueError("Unexpected XML report outside a configured shard")
    result.set("tests", str(total_tests))
    result.set("skipped", str(total_skipped))
    return result


if __name__ == "__main__":
    merged = merge_reports(Path.cwd(), Path(sys.argv[1]))
    ET.ElementTree(merged).write(sys.argv[2], encoding="utf-8", xml_declaration=True)
    total = int(merged.get("tests", "0"))
    skipped = int(merged.get("skipped", "0"))
    passed = total - skipped
    if skipped:
        print(f"{passed} instrumented tests passed exactly once ({skipped} @Ignore skipped).")
    else:
        print(f"{passed} instrumented tests passed exactly once.")
