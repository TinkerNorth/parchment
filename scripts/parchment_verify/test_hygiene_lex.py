# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Lightweight Java/Kotlin source lexing helpers for test-hygiene scanning."""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
import re

_ANNOTATION_NAME_RE = re.compile(r"@\s*(?:[a-z]+:)?([A-Za-z_]\w*(?:\s*\.\s*[A-Za-z_]\w*)*)")
_CLASS_HEADER_RE = re.compile(
    r"(?<![.\w:$])((?:(?:public|protected|private|internal|final|open|abstract|static|sealed|inner|data|enum|value)\s+)*)"
    r"class\s+([A-Za-z_$][\w$]*)\b"
)
_BODY_TOKEN_RE = re.compile(
    r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[A-Za-z_$][\w$]*|\d+(?:[._]\d+)*[fFdDlL]?|\S'
)


@dataclass(frozen=True)
class ClassScope:
    name: str
    modifiers: frozenset[str]
    body_start: int
    body_end: int
    is_top_level: bool
    annotations: tuple[tuple[str, str | None], ...]


def skip_ws(text: str, pos: int) -> int:
    length = len(text)
    while pos < length and text[pos].isspace():
        pos += 1
    return pos


def _skip_backtick(text: str, pos: int, limit: int) -> int:
    pos += 1
    while pos < limit and text[pos] not in ("`", "\n"):
        pos += 1
    return pos + 1 if pos < limit and text[pos] == "`" else pos


def skip_string_literal(text: str, pos: int, *, is_kotlin: bool) -> int:
    length = len(text)
    if text.startswith('"""', pos):
        pos += 3
        while pos < length:
            if not is_kotlin and text[pos] == "\\" and pos + 1 < length:
                pos += 2
            elif text.startswith('"""', pos):
                pos += 3
                if is_kotlin:
                    while pos < length and text[pos] == '"':
                        pos += 1
                return pos
            else:
                pos += 1
        return pos
    quote = text[pos]
    pos += 1
    while pos < length:
        if text[pos] == "\\" and pos + 1 < length:
            pos += 2
        elif text[pos] == quote:
            return pos + 1
        else:
            pos += 1
    return pos


def skip_balanced(
    text: str,
    pos: int,
    open_ch: str,
    close_ch: str,
    *,
    is_kotlin: bool = False,
    with_strings: bool = False,
) -> int:
    depth = 0
    length = len(text)
    while pos < length:
        ch = text[pos]
        if with_strings and ch in ('"', "'"):
            pos = skip_string_literal(text, pos, is_kotlin=is_kotlin)
            continue
        if is_kotlin and ch == "`":
            pos = _skip_backtick(text, pos, length)
            continue
        if ch == open_ch:
            depth += 1
        elif ch == close_ch:
            depth -= 1
            if depth == 0:
                return pos + 1
        pos += 1
    return pos


def strip_comments_preserve_strings(source: str, *, is_kotlin: bool = False) -> str:
    """Strip // and /* ... */ comments while preserving string/char literals and line numbers."""
    out: list[str] = []
    i = 0
    length = len(source)
    while i < length:
        ch = source[i]
        nxt = source[i + 1] if i + 1 < length else ""
        if ch == "/" and nxt == "/":
            out.append(" ")
            i += 2
            while i < length and source[i] != "\n":
                i += 1
        elif ch == "/" and nxt == "*":
            out.append(" ")
            depth = 1
            i += 2
            while i < length and depth > 0:
                c = source[i]
                n = source[i + 1] if i + 1 < length else ""
                if is_kotlin and c == "/" and n == "*":
                    depth += 1
                    i += 2
                elif c == "*" and n == "/":
                    depth -= 1
                    i += 2
                else:
                    if c == "\n":
                        out.append("\n")
                    i += 1
        elif ch in ('"', "'"):
            end = skip_string_literal(source, i, is_kotlin=is_kotlin)
            out.append(source[i:end])
            i = end
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def normalize_test_body(body: str) -> str:
    """Canonical token sequence ignoring comments and whitespace while preserving string literals."""
    return " ".join(_BODY_TOKEN_RE.findall(body))


def annotation_chains(
    stripped: str,
    *,
    is_kotlin: bool = False,
) -> list[tuple[int, int, tuple[tuple[str, str | None], ...]]]:
    chains: list[tuple[int, int, tuple[tuple[str, str | None], ...]]] = []
    pos = 0
    length = len(stripped)
    while pos < length:
        ch = stripped[pos]
        if is_kotlin and ch == "`":
            pos = _skip_backtick(stripped, pos, length)
            continue
        if ch == "@":
            start = pos
            anns: list[tuple[str, str | None]] = []
            while pos < length:
                m = _ANNOTATION_NAME_RE.match(stripped, pos)
                if not m:
                    break
                name = "".join(m.group(1).split())
                pos = skip_ws(stripped, m.end())
                raw_args: str | None = None
                if pos < length and stripped[pos] == "(":
                    end_p = skip_balanced(stripped, pos, "(", ")", is_kotlin=is_kotlin)
                    raw_args = stripped[pos + 1 : end_p - 1]
                    pos = end_p
                anns.append((name, raw_args))
                nxt = skip_ws(stripped, pos)
                if nxt < length and stripped[nxt] == "@":
                    pos = nxt
                else:
                    break
            if anns:
                chains.append((start, pos, tuple(anns)))
                continue
        pos += 1
    return chains


def _brace_depths(stripped: str, *, is_kotlin: bool = False) -> list[int]:
    depths = [0] * (len(stripped) + 1)
    depth = 0
    i = 0
    length = len(stripped)
    while i < length:
        depths[i] = depth
        ch = stripped[i]
        if is_kotlin and ch == "`":
            end = _skip_backtick(stripped, i, length)
            for j in range(i, end):
                depths[j] = depth
            i = end
            continue
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth = max(0, depth - 1)
        i += 1
    depths[length] = depth
    return depths


def parse_class_scopes(
    stripped: str,
    chains: Sequence[tuple[int, int, tuple[tuple[str, str | None], ...]]],
    *,
    is_kotlin: bool = False,
) -> list[ClassScope]:
    depths = _brace_depths(stripped, is_kotlin=is_kotlin)
    anns_before = {skip_ws(stripped, end): anns for _, end, anns in chains}
    matches = list(_CLASS_HEADER_RE.finditer(stripped))
    scopes: list[ClassScope] = []
    for idx, match in enumerate(matches):
        header_start = match.start()
        header_end = match.end()
        header_limit = matches[idx + 1].start() if idx + 1 < len(matches) else len(stripped)
        pos = header_end
        paren = 0
        body_start = -1
        while pos < header_limit:
            ch = stripped[pos]
            if is_kotlin and ch == "`":
                pos = _skip_backtick(stripped, pos, header_limit)
                continue
            if ch == "(":
                paren += 1
            elif ch == ")":
                paren = max(0, paren - 1)
            elif ch in ";}" and paren == 0:
                break
            elif ch == "{" and paren == 0:
                body_start = pos
                break
            pos += 1
        mods = frozenset(match.group(1).split())
        if body_start < 0:
            scopes.append(
                ClassScope(
                    name=match.group(2),
                    modifiers=mods,
                    body_start=header_end,
                    body_end=header_end,
                    is_top_level=(depths[header_start] == 0),
                    annotations=anns_before.get(header_start, ()),
                )
            )
            continue
        body_end = skip_balanced(stripped, body_start, "{", "}", is_kotlin=is_kotlin) - 1
        scopes.append(
            ClassScope(
                name=match.group(2),
                modifiers=mods,
                body_start=body_start,
                body_end=body_end,
                is_top_level=(depths[header_start] == 0),
                annotations=anns_before.get(header_start, ()),
            )
        )
    return scopes


def extract_method_body(
    source_no_comments: str,
    stripped: str,
    param_open_pos: int,
    *,
    is_kotlin: bool,
) -> str:
    line_no = stripped.count("\n", 0, param_open_pos)
    offset = sum(len(ln) for ln in source_no_comments.splitlines(keepends=True)[:line_no])
    paren_idx = source_no_comments.find("(", offset)
    if paren_idx < 0:
        return ""
    pos = skip_balanced(source_no_comments, paren_idx, "(", ")", is_kotlin=is_kotlin, with_strings=True)
    length = len(source_no_comments)
    while pos < length:
        ch = source_no_comments[pos]
        if ch == "{":
            end_brace = skip_balanced(source_no_comments, pos, "{", "}", is_kotlin=is_kotlin, with_strings=True)
            return source_no_comments[pos + 1 : max(pos + 1, end_brace - 1)]
        if is_kotlin and ch == "=":
            expr_start = pos + 1
            expr_end = expr_start
            p_depth = b_depth = k_depth = 0
            while expr_end < length:
                c = source_no_comments[expr_end]
                if c == '"':
                    expr_end = skip_string_literal(source_no_comments, expr_end, is_kotlin=True)
                    continue
                if c == "(":
                    p_depth += 1
                elif c == ")":
                    p_depth = max(0, p_depth - 1)
                elif c == "{":
                    b_depth += 1
                elif c == "}":
                    if b_depth == 0:
                        break
                    b_depth -= 1
                elif c == "[":
                    k_depth += 1
                elif c == "]":
                    k_depth = max(0, k_depth - 1)
                elif c == "\n" and p_depth == 0 and b_depth == 0 and k_depth == 0:
                    nxt = skip_ws(source_no_comments, expr_end)
                    if nxt >= length or source_no_comments[nxt] in ("@", "}") or re.match(
                        r"(?:public|private|internal|protected|fun|val|var|class|override)\b",
                        source_no_comments[nxt:],
                    ):
                        break
                expr_end += 1
            return source_no_comments[expr_start:expr_end]
        if ch == ";":
            return ""
        pos += 1
    return ""


def extract_annotation_text(
    source_no_comments: str,
    stripped: str,
    chain_start: int,
    chain_end: int,
) -> str:
    start_line = stripped.count("\n", 0, chain_start)
    end_line = stripped.count("\n", 0, chain_end)
    chunk = "\n".join(source_no_comments.splitlines()[start_line : end_line + 1])
    ann_tokens: list[str] = []
    pos = 0
    length = len(chunk)
    while pos < length:
        if chunk[pos] == "@":
            m = _ANNOTATION_NAME_RE.match(chunk, pos)
            if not m:
                pos += 1
                continue
            name = "".join(m.group(1).split())
            pos = skip_ws(chunk, m.end())
            if pos < length and chunk[pos] == "(":
                end_p = skip_balanced(chunk, pos, "(", ")", is_kotlin=True, with_strings=True)
                ann_tokens.append(f"@{name}({normalize_test_body(chunk[pos + 1 : end_p - 1])})")
                pos = end_p
            else:
                ann_tokens.append(f"@{name}")
            continue
        pos += 1
    return " ".join(sorted(ann_tokens))
