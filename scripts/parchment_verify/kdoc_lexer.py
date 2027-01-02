# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Kotlin source lexer and signature/modifier helpers for offline KDoc analysis."""

from __future__ import annotations

from collections.abc import Sequence
import dataclasses

from parchment_verify.source_lex import split_token_commas as _split_top_level_commas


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


@dataclasses.dataclass(frozen=True)
class _Token:
    kind: str
    text: str
    line: int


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
            tight = (
                text in no_space_before
                or prev_text in no_space_after
                or (text == "(" and prev_text not in (":", "=", "->", ","))
                or (text == "<" and prev_text not in ("fun", "val", "var", ":", "=", ","))
                or text == "::"
                or prev_text == "::"
            )
            if not tight:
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
