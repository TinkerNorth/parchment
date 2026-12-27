# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Pure-Python verifier for AAR baseline-prof.txt / startup-prof.txt and embedded lint.jar."""
from __future__ import annotations

import argparse
from collections.abc import Iterable, Mapping
from dataclasses import dataclass
import io
from pathlib import Path
import re
import struct
import sys
from zipfile import BadZipFile, ZipFile

ISSUE_REGISTRY_SERVICE = "META-INF/services/com.android.tools.lint.client.api.IssueRegistry"
DEFAULT_ALLOWED_PROFILE_PREFIXES: tuple[str, ...] = ("Lmobi/parchment/",)
DEFAULT_FORBIDDEN_LINT_PREFIXES: tuple[str, ...] = (
    "kotlin/",
    "kotlinx/",
    "com/android/tools/lint/",
    "org/jetbrains/uast/",
    "com/intellij/",
)
PROFILE_FILENAMES: tuple[str, ...] = ("baseline-prof.txt", "startup-prof.txt")

_HRF_LINE_RE = re.compile(
    r"^(?P<flags>[A-Za-z]*)(?P<class_desc>L[^;\s]+;)(?:->(?P<member>.+))?$"
)
_CLASS_INTERNAL_RE = re.compile(r"^[A-Za-z0-9_$*-]+(?:/[A-Za-z0-9_$*-]+)*$")
_METHOD_NAME_RE = re.compile(r"^(?:<init>|<clinit>|\*{1,2}|[A-Za-z0-9_$*-]+)$")
_FQCN_RE = re.compile(r"^[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*$")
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


@dataclass(frozen=True)
class EmbeddedLintResult:
    present: bool
    service_classes: tuple[str, ...]
    class_count: int


def _open_verified_zip(source: Path | bytes, label: str) -> ZipFile:
    try:
        zf = ZipFile(io.BytesIO(source)) if isinstance(source, bytes) else ZipFile(source)
    except BadZipFile as error:
        raise ValueError(f"{label} is not a valid zip archive") from error
    try:
        names = zf.namelist()
        if len(set(names)) != len(names):
            raise ValueError(f"{label} contains duplicate zip entries")
        bad_entry = zf.testzip()
        if bad_entry is not None:
            raise ValueError(f"{label} has corrupt zip entry {bad_entry!r}")
    except Exception:
        zf.close()
        raise
    return zf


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


def parse_class_methods(
    data: bytes,
    label: str = "<class>",
) -> tuple[str, frozenset[tuple[str, str]]]:
    """Parse (internal_class_name, frozenset[(method_name, descriptor)]) from JVMS classfile bytes."""
    if len(data) < 10:
        raise ValueError(f"{label} is truncated ({len(data)} bytes)")
    magic, _, _, cp_count = struct.unpack_from(">IHHH", data, 0)
    if magic != 0xCAFEBABE:
        raise ValueError(f"{label} does not have a valid 0xCAFEBABE class header")
    if cp_count < 1:
        raise ValueError(f"{label} has invalid constant pool count {cp_count}")

    pos = 10
    cp: list[tuple[int | str, object] | None] = [None] * cp_count
    index = 1
    try:
        while index < cp_count:
            tag = data[pos]
            pos += 1
            if tag == 1:  # CONSTANT_Utf8
                (length,) = struct.unpack_from(">H", data, pos)
                pos += 2
                end = pos + length
                if end > len(data):
                    raise ValueError(f"{label} has truncated CONSTANT_Utf8 at cp[{index}]")
                cp[index] = ("Utf8", data[pos:end].decode("utf-8", "replace"))
                pos = end
            elif tag in (3, 4):  # Integer, Float
                pos += 4
            elif tag in (5, 6):  # Long, Double (occupy two constant pool slots)
                pos += 8
                if index + 1 >= cp_count:
                    raise ValueError(f"{label} two-slot constant extends past cp_count at cp[{index}]")
                index += 1
            elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
                (ref,) = struct.unpack_from(">H", data, pos)
                pos += 2
                cp[index] = (tag, ref)
            elif tag in (9, 10, 11, 12, 17, 18):  # Fieldref..InvokeDynamic
                pos += 4
            elif tag == 15:  # MethodHandle
                pos += 3
            else:
                raise ValueError(f"{label} has unsupported constant pool tag {tag} at cp[{index}]")
            if pos > len(data):
                raise ValueError(f"{label} constant pool extends past EOF at cp[{index}]")
            index += 1

        _, this_class, _, iface_count = struct.unpack_from(">HHHH", data, pos)
        pos += 8 + 2 * iface_count
        if pos > len(data):
            raise ValueError(f"{label} interfaces table extends past EOF")

        (fields_count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        for _ in range(fields_count):
            _, _, _, attr_count = struct.unpack_from(">HHHH", data, pos)
            pos += 8
            for _ in range(attr_count):
                _, attr_len = struct.unpack_from(">HI", data, pos)
                pos += 6 + attr_len
                if pos > len(data):
                    raise ValueError(f"{label} field attribute extends past EOF")

        (methods_count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        methods: list[tuple[str, str]] = []
        for _ in range(methods_count):
            _, name_idx, desc_idx, attr_count = struct.unpack_from(">HHHH", data, pos)
            pos += 8
            name_entry = cp[name_idx] if 0 < name_idx < cp_count else None
            desc_entry = cp[desc_idx] if 0 < desc_idx < cp_count else None
            if (
                name_entry is None
                or name_entry[0] != "Utf8"
                or desc_entry is None
                or desc_entry[0] != "Utf8"
            ):
                raise ValueError(
                    f"{label} method has invalid name/descriptor constant pool indices "
                    f"({name_idx}, {desc_idx})"
                )
            methods.append((str(name_entry[1]), str(desc_entry[1])))
            for _ in range(attr_count):
                _, attr_len = struct.unpack_from(">HI", data, pos)
                pos += 6 + attr_len
                if pos > len(data):
                    raise ValueError(f"{label} method attribute extends past EOF")
    except (IndexError, struct.error) as error:
        raise ValueError(f"{label} is truncated or malformed Java bytecode") from error

    cls_entry = cp[this_class] if 0 < this_class < cp_count else None
    if cls_entry is None or cls_entry[0] != 7:
        raise ValueError(f"{label} has invalid this_class constant pool index {this_class}")
    owner_idx = cls_entry[1]
    owner_entry = cp[owner_idx] if isinstance(owner_idx, int) and 0 < owner_idx < cp_count else None
    if owner_entry is None or owner_entry[0] != "Utf8":
        raise ValueError(f"{label} has invalid this_class name index {owner_idx}")
    return str(owner_entry[1]), frozenset(methods)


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


def _parse_service_loader_classes(text: str, label: str) -> tuple[str, ...]:
    classes: list[str] = []
    for line_no, raw_line in enumerate(text.splitlines(), start=1):
        line = raw_line.split("#", 1)[0].strip()
        if not line:
            continue
        if not _FQCN_RE.fullmatch(line):
            raise ValueError(f"{label}:{line_no}: Invalid IssueRegistry class name {line!r}")
        classes.append(line)
    if not classes:
        raise ValueError(f"{label} declares no IssueRegistry implementation")
    return tuple(classes)


def check_embedded_lint_jar(
    aar_path: Path,
    *,
    require_present: bool = False,
    forbidden_prefixes: tuple[str, ...] = DEFAULT_FORBIDDEN_LINT_PREFIXES,
) -> EmbeddedLintResult:
    path = Path(aar_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"AAR file does not exist or is empty: {path}")

    with _open_verified_zip(path, path.name) as aar:
        if "lint.jar" not in aar.namelist():
            if require_present:
                raise ValueError(f"{path.name} is missing required lint.jar")
            return EmbeddedLintResult(present=False, service_classes=(), class_count=0)
        lint_bytes = aar.read("lint.jar")

    label = f"{path.name}!lint.jar"
    with _open_verified_zip(lint_bytes, label) as lint_jar:
        names = lint_jar.namelist()
        name_set = set(names)
        if ISSUE_REGISTRY_SERVICE not in name_set:
            raise ValueError(f"{label} is missing {ISSUE_REGISTRY_SERVICE}")

        service_text = lint_jar.read(ISSUE_REGISTRY_SERVICE).decode("utf-8")
        service_classes = _parse_service_loader_classes(
            service_text, f"{label}!{ISSUE_REGISTRY_SERVICE}"
        )

        class_entries = [entry for entry in names if entry.endswith(".class")]
        if not class_entries:
            raise ValueError(f"{label} contains zero compiled .class entries")

        for entry in class_entries:
            for prefix in forbidden_prefixes:
                if entry.startswith(prefix):
                    raise ValueError(
                        f"{label} bundles forbidden shaded class {entry!r} (prefix {prefix!r})"
                    )
            data = lint_jar.read(entry)
            if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
                raise ValueError(f"{label}!{entry} does not have a valid 0xCAFEBABE class header")

        for fqcn in service_classes:
            expected_entry = fqcn.replace(".", "/") + ".class"
            if expected_entry not in name_set:
                raise ValueError(
                    f"{label} service {fqcn!r} points to missing class {expected_entry!r}"
                )

    return EmbeddedLintResult(
        present=True,
        service_classes=service_classes,
        class_count=len(class_entries),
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
