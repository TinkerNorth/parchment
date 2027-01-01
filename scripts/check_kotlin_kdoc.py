# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Offline Kotlin explicit-API KDoc completeness gate and Markdown API generator."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import dataclasses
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

from parchment_verify.source_lex import split_token_commas as _split_top_level_commas  # noqa: E402


_MODIFIERS: frozenset[str] = frozenset(
    {
        "public",
        "private",
        "internal",
        "protected",
        "override",
        "abstract",
        "open",
        "final",
        "sealed",
        "data",
        "value",
        "inline",
        "noinline",
        "crossinline",
        "enum",
        "annotation",
        "inner",
        "companion",
        "suspend",
        "operator",
        "infix",
        "tailrec",
        "external",
        "const",
        "lateinit",
        "actual",
        "expect",
        "vararg",
        "reified",
    }
)

_DECL_KEYWORDS: frozenset[str] = frozenset(
    {"class", "interface", "object", "fun", "val", "var", "typealias"}
)

_TYPE_KEYWORDS: frozenset[str] = frozenset({"class", "interface", "object"})

_USE_SITE_TARGETS: frozenset[str] = frozenset(
    {"file", "field", "property", "get", "set", "receiver", "param", "setparam", "delegate"}
)

_BLOCK_TAG_RE = re.compile(
    r"^@(param|property|return|throws|exception|sample|see|since|constructor|receiver|author|suppress)\b(.*)$"
)


@dataclasses.dataclass(frozen=True)
class _Token:
    kind: str
    text: str
    line: int


@dataclasses.dataclass(frozen=True)
class _Scope:
    kind: str  # "FILE", "TYPE", "COMPANION", "BODY"
    owner: str
    is_public: bool


@dataclasses.dataclass(frozen=True)
class PublicDeclaration:
    """A public explicit-API Kotlin declaration extracted from source."""

    file: Path
    line: int
    package: str
    owner: str
    kind: str  # "class", "interface", "object", "fun", "val", "var", "typealias"
    name: str
    signature: str
    params: tuple[str, ...]
    type_params: tuple[str, ...]
    kdoc: str | None
    return_type: str | None = None

    @property
    def qualified_name(self) -> str:
        parts = [p for p in (self.package, self.owner, self.name) if p]
        return ".".join(parts)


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


def _tokenize(source: str) -> list[_Token]:
    tokens: list[_Token] = []
    i = 0
    n = len(source)
    line = 1

    while i < n:
        ch = source[i]
        if ch == "\n":
            line += 1
            i += 1
            continue
        if ch in " \t\r\f":
            i += 1
            continue

        # Line comment
        if ch == "/" and i + 1 < n and source[i + 1] == "/":
            i += 2
            while i < n and source[i] != "\n":
                i += 1
            continue

        # Block comment or KDoc (supports Kotlin nested block comments)
        if ch == "/" and i + 1 < n and source[i + 1] == "*":
            start = i
            start_line = line
            is_kdoc = (
                i + 2 < n
                and source[i + 2] == "*"
                and not (i + 3 < n and source[i + 3] == "/")
            )
            depth = 1
            i += 2
            while i < n and depth > 0:
                if source[i] == "\n":
                    line += 1
                    i += 1
                elif source[i] == "/" and i + 1 < n and source[i + 1] == "*":
                    depth += 1
                    i += 2
                elif source[i] == "*" and i + 1 < n and source[i + 1] == "/":
                    depth -= 1
                    i += 2
                else:
                    i += 1
            if is_kdoc:
                tokens.append(_Token("KDOC", source[start:i], start_line))
            continue

        # Triple-quoted raw string
        if source.startswith('"""', i):
            start_line = line
            start = i
            i += 3
            while i < n:
                if source[i] == "\n":
                    line += 1
                if source.startswith('"""', i):
                    i += 3
                    while i < n and source[i] == '"':
                        i += 1
                    break
                i += 1
            tokens.append(_Token("STRING", source[start:i], start_line))
            continue

        # Regular string or char literal
        if ch in ('"', "'"):
            quote = ch
            start_line = line
            start = i
            i += 1
            while i < n:
                c = source[i]
                if c == "\\":
                    if i + 1 < n and source[i + 1] == "\n":
                        line += 1
                    i += 2
                    continue
                if c == "\n":
                    line += 1
                i += 1
                if c == quote:
                    break
            tokens.append(_Token("STRING", source[start:i], start_line))
            continue

        # Backtick-escaped identifier
        if ch == "`":
            start_line = line
            start = i
            i += 1
            while i < n and source[i] != "`":
                if source[i] == "\n":
                    line += 1
                i += 1
            if i < n:
                i += 1
            tokens.append(_Token("IDENT", source[start:i], start_line))
            continue

        # Identifier
        if ch.isalpha() or ch == "_":
            start = i
            i += 1
            while i < n and (source[i].isalnum() or source[i] == "_"):
                i += 1
            tokens.append(_Token("IDENT", source[start:i], line))
            continue

        # Number
        if ch.isdigit():
            start = i
            i += 1
            while i < n and (source[i].isalnum() or source[i] in "_."):
                i += 1
            tokens.append(_Token("NUMBER", source[start:i], line))
            continue

        # Two-char punctuation
        if source.startswith("->", i) or source.startswith("::", i):
            tokens.append(_Token("PUNCT", source[i : i + 2], line))
            i += 2
            continue

        tokens.append(_Token("PUNCT", ch, line))
        i += 1

    return tokens


def _skip_balanced(tokens: Sequence[_Token], idx: int, open_ch: str, close_ch: str) -> int:
    if idx >= len(tokens) or tokens[idx].text != open_ch:
        return idx
    depth = 0
    while idx < len(tokens):
        text = tokens[idx].text
        if text == open_ch:
            depth += 1
        elif text == close_ch:
            depth -= 1
            if depth == 0:
                return idx + 1
        idx += 1
    return idx


def _skip_annotation(tokens: Sequence[_Token], idx: int) -> tuple[int, bool]:
    """Skip a Kotlin annotation starting at '@'. Returns (next_idx, is_file_target)."""
    n = len(tokens)
    if idx >= n or tokens[idx].text != "@":
        return idx, False
    idx += 1
    is_file = False
    if (
        idx + 1 < n
        and tokens[idx].kind == "IDENT"
        and tokens[idx].text in _USE_SITE_TARGETS
        and tokens[idx + 1].text == ":"
    ):
        is_file = tokens[idx].text == "file"
        idx += 2
    if idx < n and tokens[idx].kind == "IDENT":
        idx += 1
        while idx + 1 < n and tokens[idx].text == "." and tokens[idx + 1].kind == "IDENT":
            idx += 2
    if idx < n and tokens[idx].text == "<":
        idx = _skip_balanced(tokens, idx, "<", ">")
    if idx < n and tokens[idx].text == "(":
        idx = _skip_balanced(tokens, idx, "(", ")")
    return idx, is_file


def _extract_type_param_names(tokens: Sequence[_Token]) -> tuple[str, ...]:
    names: list[str] = []
    for chunk in _split_top_level_commas(tokens):
        j = 0
        while j < len(chunk):
            if chunk[j].text == "@":
                j, _ = _skip_annotation(chunk, j)
                continue
            if chunk[j].kind == "IDENT" and chunk[j].text in ("in", "out", "reified"):
                j += 1
                continue
            if chunk[j].kind == "IDENT":
                names.append(chunk[j].text.strip("`"))
                break
            j += 1
    return tuple(names)


def _extract_value_param_names(tokens: Sequence[_Token]) -> tuple[str, ...]:
    names: list[str] = []
    for chunk in _split_top_level_commas(tokens):
        # Find the first top-level ':' (outside annotations/parens/angles); the identifier
        # immediately before it is always the Kotlin parameter name.
        paren = angle = brace = bracket = 0
        colon_idx = -1
        j = 0
        while j < len(chunk):
            if chunk[j].text == "@" and paren == angle == brace == bracket == 0:
                j, _ = _skip_annotation(chunk, j)
                continue
            t = chunk[j].text
            if t == "(":
                paren += 1
            elif t == ")" and paren > 0:
                paren -= 1
            elif t == "<":
                angle += 1
            elif t == ">" and angle > 0:
                angle -= 1
            elif t == "{":
                brace += 1
            elif t == "}" and brace > 0:
                brace -= 1
            elif t == "[":
                bracket += 1
            elif t == "]" and bracket > 0:
                bracket -= 1
            elif t == ":" and paren == angle == brace == bracket == 0:
                colon_idx = j
                break
            j += 1
        if colon_idx > 0 and chunk[colon_idx - 1].kind == "IDENT":
            names.append(chunk[colon_idx - 1].text.strip("`"))
    return tuple(names)


def _format_tokens(tokens: Sequence[_Token]) -> str:
    if not tokens:
        return ""
    parts: list[str] = []
    no_space_before = {",", ")", "]", ">", ".", ":", "?", ";"}
    no_space_after = {"(", "[", "<", ".", "@", "?"}
    prev_text = ""
    total = len(tokens)
    for idx, tok in enumerate(tokens):
        text = tok.text
        if text == "," and idx + 1 < total and tokens[idx + 1].text == ")":
            continue
        if parts:
            if text in no_space_before or prev_text in no_space_after or text == "(" and prev_text not in (":", "=", "->", ",") or text == "<" and prev_text not in ("fun", "val", "var", ":", "=", ",") or text == "::" or prev_text == "::" or text == ":" and prev_text not in (")", ">"):
                pass
            else:
                parts.append(" ")
        parts.append(text)
        prev_text = text
    return "".join(parts)


def _collect_return_type(tokens: Sequence[_Token], idx: int) -> tuple[str, int]:
    """Read optional ': ReturnType' starting at idx, returning (type_str, next_idx)."""
    n = len(tokens)
    if idx >= n or tokens[idx].text != ":":
        return "", idx
    idx += 1
    type_tokens: list[_Token] = []
    paren = angle = bracket = 0
    while idx < n:
        tok = tokens[idx]
        t = tok.text
        if paren == angle == bracket == 0:
            if t in ("=", "{", "}", ";") or (tok.kind == "IDENT" and t == "where"):
                break
            # Stop if a new top-level declaration/KDoc starts on a subsequent line
            if tok.kind == "KDOC":
                break
            if (
                type_tokens
                and tok.line > type_tokens[-1].line
                and (t == "@" or (tok.kind == "IDENT" and t in (_MODIFIERS | _DECL_KEYWORDS)))
            ):
                break
        if t == "(":
            paren += 1
        elif t == ")" and paren > 0:
            paren -= 1
        elif t == "<":
            angle += 1
        elif t == ">" and angle > 0:
            angle -= 1
        elif t == "[":
            bracket += 1
        elif t == "]" and bracket > 0:
            bracket -= 1
        type_tokens.append(tok)
        idx += 1
    return _format_tokens(type_tokens), idx


def _skip_supertypes_and_where(tokens: Sequence[_Token], idx: int) -> int:
    """Advance past optional ': SuperType(...), Interface' and 'where ...' up to '{' or next decl."""
    n = len(tokens)
    if idx < n and tokens[idx].text == ":":
        idx += 1
        while idx < n:
            tok = tokens[idx]
            if tok.text in ("{", "}", ";") or tok.kind == "KDOC":
                break
            if tok.text == "(":
                idx = _skip_balanced(tokens, idx, "(", ")")
                continue
            if tok.text == "<":
                idx = _skip_balanced(tokens, idx, "<", ">")
                continue
            if tok.text == "@":
                break
            if tok.kind == "IDENT" and tok.text in (_MODIFIERS | _DECL_KEYWORDS):
                break
            if tok.kind == "IDENT" and tok.text == "where":
                break
            idx += 1
    if idx < n and tokens[idx].kind == "IDENT" and tokens[idx].text == "where":
        idx += 1
        while idx < n and tokens[idx].text not in ("{", "}", ";", "="):
            if tokens[idx].text == "<":
                idx = _skip_balanced(tokens, idx, "<", ">")
                continue
            idx += 1
    return idx


def _parse_leading_modifiers(
    tokens: Sequence[_Token], idx: int
) -> tuple[list[str], int, bool] | None:
    """Look ahead over annotations and modifiers to see if a declaration keyword follows."""
    n = len(tokens)
    j = idx
    modifiers: list[str] = []
    saw_file_annotation = False
    while j < n:
        tok = tokens[j]
        if tok.text == "@":
            j, is_file = _skip_annotation(tokens, j)
            if is_file:
                saw_file_annotation = True
            continue
        if tok.kind == "IDENT" and tok.text in _MODIFIERS:
            modifiers.append(tok.text)
            j += 1
            continue
        if tok.kind == "IDENT" and tok.text in _DECL_KEYWORDS:
            return modifiers, j, saw_file_annotation
        return None
    return None


def parse_kotlin_file(path: Path, source: str | None = None) -> tuple[PublicDeclaration, ...]:
    """Parse all explicit-API public declarations from a single Kotlin source file."""
    text = path.read_text(encoding="utf-8") if source is None else source
    tokens = _tokenize(text)
    n = len(tokens)

    package_name = ""
    declarations: list[PublicDeclaration] = []
    scopes: list[_Scope] = [_Scope("FILE", "", True)]
    pending_kdoc: str | None = None

    i = 0
    while i < n:
        scope = scopes[-1]
        tok = tokens[i]

        # Inside a skipped function/lambda/private-type body: only track braces.
        if scope.kind == "BODY":
            if tok.text == "{":
                scopes.append(_Scope("BODY", "", False))
            elif tok.text == "}":
                scopes.pop()
            i += 1
            continue

        if tok.kind == "KDOC":
            pending_kdoc = tok.text
            i += 1
            continue

        if tok.text == "}":
            if len(scopes) > 1:
                scopes.pop()
            pending_kdoc = None
            i += 1
            continue

        if tok.text == "{":
            scopes.append(_Scope("BODY", "", False))
            pending_kdoc = None
            i += 1
            continue

        if tok.text == ";":
            pending_kdoc = None
            i += 1
            continue

        # File header directives: package and import
        if scope.kind == "FILE" and tok.kind == "IDENT" and tok.text == "package":
            pkg_line = tok.line
            i += 1
            parts: list[str] = []
            while i < n and tokens[i].line == pkg_line and tokens[i].text != ";":
                if tokens[i].kind == "IDENT" or tokens[i].text == ".":
                    parts.append(tokens[i].text)
                i += 1
            package_name = "".join(parts)
            pending_kdoc = None
            continue

        if scope.kind == "FILE" and tok.kind == "IDENT" and tok.text == "import":
            imp_line = tok.line
            i += 1
            while i < n and tokens[i].line == imp_line and tokens[i].text != ";":
                i += 1
            pending_kdoc = None
            continue

        # Try to parse a declaration starting at i
        lookahead = _parse_leading_modifiers(tokens, i)
        if lookahead is not None:
            modifiers, kw_idx, saw_file_annotation = lookahead
            if saw_file_annotation:
                pending_kdoc = None
            kw_tok = tokens[kw_idx]
            kw = kw_tok.text
            decl_kdoc = pending_kdoc
            pending_kdoc = None

            # Companion object block: exempt from KDoc itself, but inspect public members inside.
            if kw == "object" and "companion" in modifiers:
                j = kw_idx + 1
                comp_name = "Companion"
                if j < n and tokens[j].kind == "IDENT" and tokens[j].text not in ("where",):
                    comp_name = tokens[j].text.strip("`")
                    j += 1
                j = _skip_supertypes_and_where(tokens, j)
                is_pub_comp = (
                    scope.is_public
                    and "private" not in modifiers
                    and "internal" not in modifiers
                    and "protected" not in modifiers
                )
                if j < n and tokens[j].text == "{":
                    owner = f"{scope.owner}.{comp_name}" if scope.owner else comp_name
                    if is_pub_comp:
                        scopes.append(_Scope("COMPANION", owner, True))
                    else:
                        scopes.append(_Scope("BODY", "", False))
                    i = j + 1
                else:
                    i = j
                continue

            # Anonymous object expression `object : Foo { ... }` or `object { ... }`
            if kw == "object" and (kw_idx + 1 >= n or tokens[kw_idx + 1].kind != "IDENT"):
                j = _skip_supertypes_and_where(tokens, kw_idx + 1)
                if j < n and tokens[j].text == "{":
                    scopes.append(_Scope("BODY", "", False))
                    i = j + 1
                else:
                    i = j
                continue

            is_public_decl = (
                scope.is_public
                and "public" in modifiers
                and "private" not in modifiers
                and "internal" not in modifiers
                and "protected" not in modifiers
            )
            is_override = "override" in modifiers

            if kw in _TYPE_KEYWORDS:
                j = kw_idx + 1
                if j >= n or tokens[j].kind != "IDENT":
                    i = kw_idx + 1
                    continue
                name_tok = tokens[j]
                name = name_tok.text.strip("`")
                j += 1

                type_params: tuple[str, ...] = ()
                type_params_sig = ""
                if j < n and tokens[j].text == "<":
                    end_tp = _skip_balanced(tokens, j, "<", ">")
                    type_params = _extract_type_param_names(tokens[j + 1 : end_tp - 1])
                    type_params_sig = _format_tokens(tokens[j:end_tp])
                    j = end_tp

                # Optional primary constructor annotations / visibility / constructor keyword
                ctor_scan = j
                while ctor_scan < n and tokens[ctor_scan].text == "@":
                    ctor_scan, _ = _skip_annotation(tokens, ctor_scan)
                while (
                    ctor_scan < n
                    and tokens[ctor_scan].kind == "IDENT"
                    and tokens[ctor_scan].text in ("public", "private", "internal", "protected")
                ):
                    ctor_scan += 1
                if (
                    ctor_scan < n
                    and tokens[ctor_scan].kind == "IDENT"
                    and tokens[ctor_scan].text == "constructor"
                ):
                    j = ctor_scan + 1

                params: tuple[str, ...] = ()
                if j < n and tokens[j].text == "(":
                    end_p = _skip_balanced(tokens, j, "(", ")")
                    params = _extract_value_param_names(tokens[j + 1 : end_p - 1])
                    j = end_p

                kind_mods = [
                    m
                    for m in modifiers
                    if m in ("sealed", "data", "value", "enum", "annotation", "abstract", "open", "inner")
                ]
                prefix = " ".join([*kind_mods, kw])
                signature = f"{prefix} {name}{type_params_sig}"

                if is_public_decl:
                    declarations.append(
                        PublicDeclaration(
                            file=path,
                            line=name_tok.line,
                            package=package_name,
                            owner=scope.owner,
                            kind=kw,
                            name=name,
                            signature=signature,
                            params=params,
                            type_params=type_params,
                            kdoc=decl_kdoc,
                        )
                    )

                j = _skip_supertypes_and_where(tokens, j)
                if j < n and tokens[j].text == "{":
                    next_owner = f"{scope.owner}.{name}" if scope.owner else name
                    if is_public_decl:
                        scopes.append(_Scope("TYPE", next_owner, True))
                    else:
                        scopes.append(_Scope("BODY", "", False))
                    i = j + 1
                else:
                    i = j
                continue

            if kw == "fun":
                j = kw_idx + 1
                type_params = ()
                tp_sig = ""
                if j < n and tokens[j].text == "<":
                    end_tp = _skip_balanced(tokens, j, "<", ">")
                    type_params = _extract_type_param_names(tokens[j + 1 : end_tp - 1])
                    tp_sig = _format_tokens(tokens[j:end_tp]) + " "
                    j = end_tp

                # Collect optional receiver + function name up to '('
                head_start = j
                while j < n and tokens[j].text != "(" and tokens[j].text not in ("{", "}", ";"):
                    if tokens[j].text == "<":
                        j = _skip_balanced(tokens, j, "<", ">")
                        continue
                    j += 1
                if j >= n or tokens[j].text != "(" or j == head_start:
                    i = kw_idx + 1
                    continue

                head_tokens = tokens[head_start:j]
                name_tok = head_tokens[-1]
                name = name_tok.text.strip("`")
                head_sig = _format_tokens(head_tokens)

                end_p = _skip_balanced(tokens, j, "(", ")")
                param_tokens = tokens[j + 1 : end_p - 1]
                params = _extract_value_param_names(param_tokens)
                param_sig = _format_tokens(tokens[j:end_p])
                j = end_p

                ret_type, j = _collect_return_type(tokens, j)
                ret_sig = f": {ret_type}" if ret_type else ""
                fun_mods = [m for m in modifiers if m in ("suspend", "inline", "operator", "infix")]
                mod_prefix = (" ".join(fun_mods) + " ") if fun_mods else ""
                signature = f"{mod_prefix}fun {tp_sig}{head_sig}{param_sig}{ret_sig}"

                if is_public_decl and not is_override:
                    declarations.append(
                        PublicDeclaration(
                            file=path,
                            line=name_tok.line,
                            package=package_name,
                            owner=scope.owner,
                            kind="fun",
                            name=name,
                            signature=signature,
                            params=params,
                            type_params=type_params,
                            kdoc=decl_kdoc,
                            return_type=ret_type or None,
                        )
                    )

                if j < n and tokens[j].kind == "IDENT" and tokens[j].text == "where":
                    j = _skip_supertypes_and_where(tokens, j)
                if j < n and tokens[j].text == "{":
                    scopes.append(_Scope("BODY", "", False))
                    i = j + 1
                else:
                    i = j
                continue

            if kw in ("val", "var"):
                j = kw_idx + 1
                type_params = ()
                tp_sig = ""
                if j < n and tokens[j].text == "<":
                    end_tp = _skip_balanced(tokens, j, "<", ">")
                    type_params = _extract_type_param_names(tokens[j + 1 : end_tp - 1])
                    tp_sig = _format_tokens(tokens[j:end_tp]) + " "
                    j = end_tp

                head_start = j
                while j < n and tokens[j].text not in (":", "=", "{", "}", ";"):
                    if tokens[j].text == "<":
                        j = _skip_balanced(tokens, j, "<", ">")
                        continue
                    if j > head_start and tokens[j].line > tokens[j - 1].line and tokens[j].text != ".":
                        break
                    j += 1
                if j == head_start:
                    i = kw_idx + 1
                    continue

                head_tokens = tokens[head_start:j]
                name_tok = head_tokens[-1]
                name = name_tok.text.strip("`")
                head_sig = _format_tokens(head_tokens)

                prop_type, j = _collect_return_type(tokens, j)
                type_sig = f": {prop_type}" if prop_type else ""
                prop_mods = [m for m in modifiers if m in ("const", "lateinit")]
                mod_prefix = (" ".join(prop_mods) + " ") if prop_mods else ""
                signature = f"{mod_prefix}{kw} {tp_sig}{head_sig}{type_sig}"

                if is_public_decl and not is_override:
                    declarations.append(
                        PublicDeclaration(
                            file=path,
                            line=name_tok.line,
                            package=package_name,
                            owner=scope.owner,
                            kind=kw,
                            name=name,
                            signature=signature,
                            params=(),
                            type_params=type_params,
                            kdoc=decl_kdoc,
                        )
                    )
                i = j
                continue

            if kw == "typealias":
                j = kw_idx + 1
                if j >= n or tokens[j].kind != "IDENT":
                    i = kw_idx + 1
                    continue
                name_tok = tokens[j]
                name = name_tok.text.strip("`")
                j += 1
                type_params = ()
                tp_sig = ""
                if j < n and tokens[j].text == "<":
                    end_tp = _skip_balanced(tokens, j, "<", ">")
                    type_params = _extract_type_param_names(tokens[j + 1 : end_tp - 1])
                    tp_sig = _format_tokens(tokens[j:end_tp])
                    j = end_tp
                rhs_sig = ""
                if j < n and tokens[j].text == "=":
                    eq_line = tokens[j].line
                    j += 1
                    rhs_tokens: list[_Token] = []
                    paren = angle = 0
                    while j < n:
                        t = tokens[j].text
                        if (
                            paren == angle == 0
                            and tokens[j].line > eq_line
                            and rhs_tokens
                            and (tokens[j].kind == "KDOC" or t == "@" or tokens[j].text in (_MODIFIERS | _DECL_KEYWORDS))
                        ):
                            break
                        if paren == angle == 0 and t in (";", "}"):
                            break
                        if t == "(":
                            paren += 1
                        elif t == ")" and paren > 0:
                            paren -= 1
                        elif t == "<":
                            angle += 1
                        elif t == ">" and angle > 0:
                            angle -= 1
                        rhs_tokens.append(tokens[j])
                        j += 1
                    rhs_sig = f" = {_format_tokens(rhs_tokens)}"
                if is_public_decl:
                    declarations.append(
                        PublicDeclaration(
                            file=path,
                            line=name_tok.line,
                            package=package_name,
                            owner=scope.owner,
                            kind="typealias",
                            name=name,
                            signature=f"typealias {name}{tp_sig}{rhs_sig}",
                            params=(),
                            type_params=type_params,
                            kdoc=decl_kdoc,
                        )
                    )
                i = j
                continue

        # Non-declaration tokens (e.g., expression bodies, enum entries, annotations without decl)
        if tok.text == "@":
            i, is_file = _skip_annotation(tokens, i)
            if is_file:
                pending_kdoc = None
            continue
        if tok.text == "(":
            i = _skip_balanced(tokens, i, "(", ")")
            continue
        i += 1

    return tuple(declarations)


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


_UNIT_RETURN_TYPES: frozenset[str] = frozenset({"Unit", "kotlin.Unit", "Nothing", "kotlin.Nothing"})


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
                pname, desc = _split_named_tag(body)
                if not pname:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message="Blank @param tag without parameter name",
                        )
                    )
                    continue
                if pname in seen_params:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=f"Duplicate @param '{pname}'",
                        )
                    )
                else:
                    seen_params.add(pname)
                if not desc:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=f"Blank @param '{pname}' description",
                        )
                    )
                if pname not in valid_params:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=(
                                f"Stale @param '{pname}' does not match declared parameters "
                                f"{sorted(valid_params)}"
                            ),
                        )
                    )
            elif tag == "property":
                prop_name, desc = _split_named_tag(body)
                if not prop_name:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message="Blank @property tag without property name",
                        )
                    )
                    continue
                if prop_name in seen_properties:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=f"Duplicate @property '{prop_name}'",
                        )
                    )
                else:
                    seen_properties.add(prop_name)
                if not desc:
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=f"Blank @property '{prop_name}' description",
                        )
                    )
                if prop_name not in set(decl.params):
                    violations.append(
                        KDocViolation(
                            file=decl.file,
                            line=decl.line,
                            qualified_name=decl.qualified_name,
                            message=(
                                f"Stale @property '{prop_name}' does not match primary "
                                f"constructor properties {sorted(set(decl.params))}"
                            ),
                        )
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
                for tag, body in tags:
                    if tag in ("param", "property", "return") and body:
                        lines.append(f"- `@{tag}` {body}")
                if any(tag in ("param", "property", "return") and body for tag, body in tags):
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


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--repo",
        type=Path,
        default=Path(__file__).resolve().parents[1],
        help="Repository root directory (used for default source roots and relative paths)",
    )
    parser.add_argument(
        "--source-root",
        action="append",
        dest="source_roots",
        type=Path,
        default=None,
        help="Kotlin main source root to scan (repeatable; defaults to coroutines/src/main, compose/src/main, and compose-native/src/main)",
    )
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument(
        "--strict",
        action="store_true",
        help="Fail with exit code 1 if any KDoc violation is found (default)",
    )
    mode.add_argument(
        "--report",
        action="store_true",
        help="Report all KDoc findings and exit 0 (audit mode)",
    )
    parser.add_argument(
        "--require-tags",
        action="store_true",
        help="Opt-in check requiring @param/@property for all declared parameters and @return for non-Unit functions",
    )
    parser.add_argument(
        "--emit-md",
        type=Path,
        default=None,
        help="Write deterministic offline Markdown API reference to this file",
    )
    args = parser.parse_args(argv)

    roots: tuple[Path, ...]
    if args.source_roots:
        roots = tuple(args.source_roots)
    else:
        roots = (
            args.repo / "coroutines/src/main",
            args.repo / "compose/src/main",
            args.repo / "compose-native/src/main",
        )

    try:
        result = check_source_roots(
            roots,
            display_root=args.repo,
            require_tags=args.require_tags,
        )
    except (OSError, ValueError) as error:
        print(f"Kotlin KDoc gate error: {error}", file=sys.stderr)
        return 1

    if args.emit_md is not None:
        args.emit_md.parent.mkdir(parents=True, exist_ok=True)
        args.emit_md.write_text(format_markdown_api_reference(result), encoding="utf-8")

    if result.violations:
        stream = sys.stdout if args.report else sys.stderr
        print(
            f"Found {len(result.violations)} Kotlin KDoc violation(s) across "
            f"{len(result.declarations)} public declarations in {len(result.scanned_files)} file(s):",
            file=stream,
        )
        for violation in result.violations:
            print(f"  - {violation.format(result.display_root)}", file=stream)
        return 0 if args.report else 1

    print(
        f"Verified Kotlin KDoc across {len(result.declarations)} public declarations "
        f"in {len(result.scanned_files)} file(s) (0 violations)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
