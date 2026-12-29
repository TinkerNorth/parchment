# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Pure-Python verifier for AAR baseline-prof.txt / startup-prof.txt and embedded lint.jar."""
from __future__ import annotations

import argparse
from collections.abc import Iterable, Mapping
from dataclasses import dataclass
import importlib.util
from pathlib import Path
import re
import sys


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

from parchment_verify.archives import (  # noqa: E402, F401
    DEFAULT_FORBIDDEN_LINT_PREFIXES,
    ISSUE_REGISTRY_SERVICE,
    EmbeddedLintResult,
    check_embedded_lint_jar,
    open_verified_zip as _open_verified_zip,
)
from parchment_verify.classfile import parse_class_methods  # noqa: E402, F401

DEFAULT_ALLOWED_PROFILE_PREFIXES: tuple[str, ...] = ("Lmobi/parchment/",)
PROFILE_FILENAMES: tuple[str, ...] = ("baseline-prof.txt", "startup-prof.txt")

_HRF_LINE_RE = re.compile(
    r"^(?P<flags>[A-Za-z]*)(?P<class_desc>L[^;\s]+;)(?:->(?P<member>.+))?$"
)
_CLASS_INTERNAL_RE = re.compile(r"^[A-Za-z0-9_$*-]+(?:/[A-Za-z0-9_$*-]+)*$")
_METHOD_NAME_RE = re.compile(r"^(?:<init>|<clinit>|\*{1,2}|[A-Za-z0-9_$*-]+)$")
_PRIMITIVE_TYPES = frozenset(("Z", "B", "C", "S", "I", "J", "F", "D"))


@dataclass(frozen=True)
class ProfileRule:
    flags: str
    class_descriptor: str
    member: str | None
    line_number: int
    source_file: str

    @property
    def internal_name(self) -> str:
        return self.class_descriptor[1:-1]

    @property
    def is_wildcard(self) -> bool:
        return "*" in self.class_descriptor

    @property
    def is_method(self) -> bool:
        return self.member is not None


@dataclass(frozen=True)
class BaselineProfileResult:
    present: bool
    files: tuple[str, ...]
    rule_count: int
    class_count: int
    method_count: int


def _consume_hrf_type(text: str, pos: int, *, allow_void: bool) -> int:
    if pos >= len(text):
        raise ValueError("Truncated type descriptor")
    if text.startswith("**", pos):
        return pos + 2
    ch = text[pos]
    if ch == "*":
        return pos + 1
    if ch in _PRIMITIVE_TYPES or (allow_void and ch == "V"):
        return pos + 1
    if ch == "[":
        return _consume_hrf_type(text, pos + 1, allow_void=False)
    if ch == "L":
        semi = text.find(";", pos + 1)
        if semi == -1:
            raise ValueError(f"Unterminated object type descriptor in {text!r}")
        internal = text[pos + 1 : semi]
        if not internal or "." in internal or not _CLASS_INTERNAL_RE.fullmatch(internal):
            raise ValueError(f"Malformed object type descriptor L{internal};")
        return semi + 1
    raise ValueError(f"Unexpected type descriptor character {ch!r} in {text!r}")


def _parse_hrf_member(member: str) -> tuple[str, tuple[str, ...], str]:
    paren_open = member.find("(")
    if paren_open <= 0:
        raise ValueError(f"Malformed HRF method rule {member!r}: missing parameter list")
    method_name = member[:paren_open]
    if not _METHOD_NAME_RE.fullmatch(method_name):
        raise ValueError(f"Invalid HRF method name {method_name!r}")
    paren_close = member.find(")", paren_open + 1)
    if paren_close == -1:
        raise ValueError(f"Unclosed parameter list in HRF method rule {member!r}")

    params = member[paren_open + 1 : paren_close]
    param_tokens: list[str] = []
    pos = 0
    while pos < len(params):
        end = _consume_hrf_type(params, pos, allow_void=False)
        param_tokens.append(params[pos:end])
        pos = end

    ret = member[paren_close + 1 :]
    if not ret:
        raise ValueError(f"Missing return type in HRF method rule {member!r}")
    ret_end = _consume_hrf_type(ret, 0, allow_void=True)
    if ret_end != len(ret):
        raise ValueError(f"Trailing characters in HRF return type {ret!r}")
    return method_name, tuple(param_tokens), ret


def _validate_hrf_member(member: str) -> None:
    _parse_hrf_member(member)


def _wildcard_to_regex(internal_pattern: str, *, allow_slash_for_single_star: bool = False) -> re.Pattern[str]:
    parts: list[str] = ["^"]
    idx = 0
    length = len(internal_pattern)
    while idx < length:
        if internal_pattern.startswith("**", idx):
            parts.append(".*")
            idx += 2
        elif internal_pattern[idx] == "*":
            parts.append(".*" if allow_slash_for_single_star else "[^/]*")
            idx += 1
        else:
            parts.append(re.escape(internal_pattern[idx]))
            idx += 1
    parts.append("$")
    return re.compile("".join(parts))


def extract_jar_class_methods(
    jar_bytes: bytes,
    label: str = "classes.jar",
) -> dict[str, frozenset[tuple[str, str]]]:
    """Parse all .class entries in a JAR archive into internal_name -> {(name, descriptor)}."""
    class_methods: dict[str, frozenset[tuple[str, str]]] = {}
    with _open_verified_zip(jar_bytes, label) as classes_jar:
        for entry in classes_jar.namelist():
            if not entry.endswith(".class"):
                continue
            internal_name = entry[: -len(".class")]
            _, methods = parse_class_methods(classes_jar.read(entry), f"{label}!{entry}")
            class_methods[internal_name] = methods
    return class_methods


def _parse_jvm_method_descriptor(descriptor: str) -> tuple[tuple[str, ...], str]:
    if not descriptor.startswith("("):
        raise ValueError(f"Invalid JVM method descriptor {descriptor!r}")
    close = descriptor.find(")", 1)
    if close == -1:
        raise ValueError(f"Unclosed JVM method descriptor {descriptor!r}")

    def consume_jvm_type(text: str, pos: int, *, allow_void: bool) -> int:
        if pos >= len(text):
            raise ValueError(f"Truncated JVM type in {descriptor!r}")
        ch = text[pos]
        if ch in _PRIMITIVE_TYPES or (allow_void and ch == "V"):
            return pos + 1
        if ch == "[":
            return consume_jvm_type(text, pos + 1, allow_void=False)
        if ch == "L":
            semi = text.find(";", pos + 1)
            if semi == -1 or semi == pos + 1:
                raise ValueError(f"Malformed JVM object type in {descriptor!r}")
            return semi + 1
        raise ValueError(f"Unexpected JVM descriptor character {ch!r} in {descriptor!r}")

    params_str = descriptor[1:close]
    params: list[str] = []
    pos = 0
    while pos < len(params_str):
        end = consume_jvm_type(params_str, pos, allow_void=False)
        params.append(params_str[pos:end])
        pos = end

    ret_str = descriptor[close + 1 :]
    if not ret_str or consume_jvm_type(ret_str, 0, allow_void=True) != len(ret_str):
        raise ValueError(f"Invalid JVM return type in {descriptor!r}")
    return tuple(params), ret_str


def _match_single_hrf_type(pattern: str, actual: str) -> bool:
    if pattern in ("*", "**"):
        return True
    if pattern.startswith("["):
        return actual.startswith("[") and _match_single_hrf_type(pattern[1:], actual[1:])
    if pattern.startswith("L") and pattern.endswith(";"):
        if not (actual.startswith("L") and actual.endswith(";")):
            return False
        if "*" not in pattern:
            return pattern == actual
        return _wildcard_to_regex(pattern[1:-1]).fullmatch(actual[1:-1]) is not None
    return pattern == actual


def _match_hrf_params(
    pattern_tokens: tuple[str, ...],
    actual_tokens: tuple[str, ...],
) -> bool:
    actual_len = len(actual_tokens)
    dp = [False] * (actual_len + 1)
    dp[0] = True
    for pat in pattern_tokens:
        if pat == "**":
            for j in range(1, actual_len + 1):
                if dp[j - 1]:
                    dp[j] = True
        else:
            next_dp = [False] * (actual_len + 1)
            for j in range(actual_len):
                if dp[j] and _match_single_hrf_type(pat, actual_tokens[j]):
                    next_dp[j + 1] = True
            dp = next_dp
    return dp[actual_len]


def hrf_method_rule_matches_any(
    member: str,
    candidate_methods: Iterable[tuple[str, str]],
) -> bool:
    """Return True iff HRF member pattern matches at least one compiled (name, descriptor) pair."""
    name_pattern, param_patterns, return_pattern = _parse_hrf_member(member)
    desc_pattern = member[member.find("(") :]
    exact_desc = None if "*" in desc_pattern else desc_pattern
    match_any_desc = param_patterns == ("**",) and return_pattern in ("*", "**")

    match_any_name = name_pattern in ("*", "**")
    name_regex = (
        None
        if match_any_name or "*" not in name_pattern
        else _wildcard_to_regex(name_pattern, allow_slash_for_single_star=True)
    )

    for actual_name, actual_desc in candidate_methods:
        if not match_any_name:
            if name_regex is not None:
                if name_regex.fullmatch(actual_name) is None:
                    continue
            elif actual_name != name_pattern:
                continue
        if match_any_desc:
            return True
        if exact_desc is not None:
            if actual_desc == exact_desc:
                return True
            continue
        actual_params, actual_ret = _parse_jvm_method_descriptor(actual_desc)
        if _match_single_hrf_type(return_pattern, actual_ret) and _match_hrf_params(
            param_patterns, actual_params
        ):
            return True
    return False


def verify_profile_rules_against_bytecode(
    rules: Iterable[ProfileRule],
    class_methods: Mapping[str, frozenset[tuple[str, str]]],
    *,
    allowed_prefixes: tuple[str, ...] = DEFAULT_ALLOWED_PROFILE_PREFIXES,
    classes_label: str = "classes.jar",
) -> tuple[int, int]:
    """Validate HRF rules against allowed packages and compiled class/method tables."""
    if not allowed_prefixes:
        raise ValueError("allowed_prefixes must contain at least one descriptor prefix")
    class_count = 0
    method_count = 0
    for rule in rules:
        if not any(rule.class_descriptor.startswith(prefix) for prefix in allowed_prefixes):
            raise ValueError(
                f"{rule.source_file}:{rule.line_number}: HRF rule targets disallowed package "
                f"{rule.class_descriptor!r} (allowed: {', '.join(allowed_prefixes)})"
            )
        if rule.is_wildcard:
            pattern = _wildcard_to_regex(rule.internal_name)
            matched_classes = [cls_name for cls_name in class_methods if pattern.fullmatch(cls_name)]
            if not matched_classes:
                raise ValueError(
                    f"{rule.source_file}:{rule.line_number}: Wildcard rule "
                    f"{rule.class_descriptor!r} matched zero classes in {classes_label}"
                )
        else:
            if rule.internal_name not in class_methods:
                raise ValueError(
                    f"{rule.source_file}:{rule.line_number}: Stale HRF rule references missing "
                    f"class {rule.class_descriptor!r} not present in {classes_label}"
                )
            matched_classes = [rule.internal_name]

        if rule.is_method:
            assert rule.member is not None
            candidate_methods = (
                method
                for cls_name in matched_classes
                for method in class_methods[cls_name]
            )
            if not hrf_method_rule_matches_any(rule.member, candidate_methods):
                full_rule = f"{rule.flags}{rule.class_descriptor}->{rule.member}"
                raise ValueError(
                    f"{rule.source_file}:{rule.line_number}: Unmatched HRF method rule "
                    f"{full_rule!r} matched zero compiled methods in {classes_label}"
                )
            method_count += 1
        else:
            class_count += 1
    return class_count, method_count


def parse_hrf_profile(text: str, source_file: str = "baseline-prof.txt") -> tuple[ProfileRule, ...]:
    rules: list[ProfileRule] = []
    for line_no, raw_line in enumerate(text.splitlines(), start=1):
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        match = _HRF_LINE_RE.fullmatch(line)
        if match is None:
            raise ValueError(f"{source_file}:{line_no}: Invalid HRF rule syntax: {line!r}")
        flags = match.group("flags")
        class_desc = match.group("class_desc")
        member = match.group("member")

        internal = class_desc[1:-1]
        if "." in internal or not _CLASS_INTERNAL_RE.fullmatch(internal):
            raise ValueError(
                f"{source_file}:{line_no}: Invalid class descriptor {class_desc!r}"
            )

        if member is None:
            if flags:
                raise ValueError(
                    f"{source_file}:{line_no}: Class rule must not carry method flags {flags!r}: {line!r}"
                )
        else:
            if not flags:
                raise ValueError(
                    f"{source_file}:{line_no}: Method rule requires [HSP] flags: {line!r}"
                )
            if any(ch not in "HSP" for ch in flags) or len(set(flags)) != len(flags):
                raise ValueError(
                    f"{source_file}:{line_no}: Invalid HRF method flags {flags!r} in {line!r}"
                )
            try:
                _validate_hrf_member(member)
            except ValueError as error:
                raise ValueError(f"{source_file}:{line_no}: {error}") from error

        rules.append(
            ProfileRule(
                flags=flags,
                class_descriptor=class_desc,
                member=member,
                line_number=line_no,
                source_file=source_file,
            )
        )
    if not rules:
        raise ValueError(f"{source_file} contains zero HRF profile rules")
    return tuple(rules)


def check_baseline_profile(
    aar_path: Path,
    *,
    allowed_prefixes: tuple[str, ...] = DEFAULT_ALLOWED_PROFILE_PREFIXES,
    require_present: bool = False,
) -> BaselineProfileResult:
    path = Path(aar_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"AAR file does not exist or is empty: {path}")
    if not allowed_prefixes:
        raise ValueError("allowed_prefixes must contain at least one descriptor prefix")

    with _open_verified_zip(path, path.name) as aar:
        names = set(aar.namelist())
        found_files = tuple(name for name in PROFILE_FILENAMES if name in names)
        if "baseline-prof.txt" not in names:
            if require_present:
                raise ValueError(f"{path.name} is missing required baseline-prof.txt")
            if not found_files:
                return BaselineProfileResult(
                    present=False,
                    files=(),
                    rule_count=0,
                    class_count=0,
                    method_count=0,
                )

        if "classes.jar" not in names:
            raise ValueError(f"{path.name} is missing classes.jar needed to verify profile rules")
        classes_label = f"{path.name}!classes.jar"
        class_methods = extract_jar_class_methods(aar.read("classes.jar"), classes_label)

        all_rules: list[ProfileRule] = []
        for profile_name in found_files:
            content = aar.read(profile_name).decode("utf-8")
            all_rules.extend(parse_hrf_profile(content, source_file=f"{path.name}!{profile_name}"))

    class_count, method_count = verify_profile_rules_against_bytecode(
        all_rules,
        class_methods,
        allowed_prefixes=allowed_prefixes,
        classes_label=classes_label,
    )

    return BaselineProfileResult(
        present=True,
        files=found_files,
        rule_count=len(all_rules),
        class_count=class_count,
        method_count=method_count,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--aar", type=Path, required=True, help="Path to the Android AAR archive")
    parser.add_argument(
        "--require-profile",
        action="store_true",
        help="Fail if baseline-prof.txt is absent from the AAR",
    )
    parser.add_argument(
        "--require-lint",
        action="store_true",
        help="Fail if lint.jar is absent from the AAR",
    )
    parser.add_argument(
        "--allowed-prefix",
        action="append",
        dest="allowed_prefixes",
        help="Allowed HRF class descriptor prefix (repeatable; default: Lmobi/parchment/)",
    )
    args = parser.parse_args(argv)
    prefixes = (
        tuple(args.allowed_prefixes)
        if args.allowed_prefixes
        else DEFAULT_ALLOWED_PROFILE_PREFIXES
    )
    try:
        profile = check_baseline_profile(
            args.aar,
            allowed_prefixes=prefixes,
            require_present=args.require_profile,
        )
        lint = check_embedded_lint_jar(
            args.aar,
            require_present=args.require_lint,
        )
    except (OSError, UnicodeDecodeError, ValueError) as error:
        print(f"AAR extras check failed: {error}", file=sys.stderr)
        return 1

    profile_summary = (
        f"{'+'.join(profile.files)} ({profile.rule_count} rules: "
        f"{profile.class_count} classes, {profile.method_count} methods)"
        if profile.present
        else "profile absent (optional)"
    )
    lint_summary = (
        f"lint.jar ({lint.class_count} classes, registries: {', '.join(lint.service_classes)})"
        if lint.present
        else "lint.jar absent (optional)"
    )
    print(f"Verified {args.aar.name}: {profile_summary}; {lint_summary}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
