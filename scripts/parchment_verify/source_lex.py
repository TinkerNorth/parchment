# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Shared Kotlin/Java comment stripping and delimiter-aware comma splitting."""

from __future__ import annotations

from collections.abc import Callable, Sequence
from typing import TypeVar

T = TypeVar("T")


def strip_kotlin_comments(source: str) -> str:
    """Strip Kotlin // and nested /* ... */ comments while preserving strings and newlines."""
    out: list[str] = []
    i = 0
    length = len(source)
    block_depth = 0
    in_string = False
    in_raw_string = False
    while i < length:
        ch = source[i]
        nxt = source[i + 1] if i + 1 < length else ""
        if block_depth:
            if ch == "/" and nxt == "*":
                block_depth += 1
                i += 2
            elif ch == "*" and nxt == "/":
                block_depth -= 1
                i += 2
            else:
                if ch == "\n":
                    out.append("\n")
                i += 1
        elif in_raw_string:
            if source.startswith('"""', i):
                out.append('"""')
                i += 3
                while i < length and source[i] == '"':
                    out.append('"')
                    i += 1
                in_raw_string = False
            else:
                out.append(ch)
                i += 1
        elif in_string:
            out.append(ch)
            if ch == "\\" and i + 1 < length:
                out.append(nxt)
                i += 2
            else:
                if ch == '"':
                    in_string = False
                i += 1
        elif source.startswith('"""', i):
            in_raw_string = True
            out.append('"""')
            i += 3
        elif ch == '"':
            in_string = True
            out.append(ch)
            i += 1
        elif ch == "/" and nxt == "/":
            while i < length and source[i] != "\n":
                i += 1
        elif ch == "/" and nxt == "*":
            block_depth = 1
            i += 2
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def strip_comments_and_strings(source: str, *, is_kotlin: bool = False) -> str:
    """Strip Java/Kotlin comments and hollow out string/char literals while preserving line numbers."""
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
        elif is_kotlin and ch == "`":
            out.append(ch)
            i += 1
            while i < length and source[i] not in ("`", "\n"):
                out.append(source[i])
                i += 1
            if i < length and source[i] == "`":
                out.append("`")
                i += 1
        elif source.startswith('"""', i):
            out.append('""')
            i += 3
            while i < length:
                if not is_kotlin and source[i] == "\\" and i + 1 < length:
                    if source[i + 1] == "\n":
                        out.append("\n")
                    i += 2
                elif source.startswith('"""', i):
                    i += 3
                    if is_kotlin:
                        while i < length and source[i] == '"':
                            i += 1
                    break
                else:
                    if source[i] == "\n":
                        out.append("\n")
                    i += 1
        elif ch == '"':
            out.append('""')
            i += 1
            while i < length:
                if source[i] == "\\" and i + 1 < length:
                    i += 2
                elif source[i] == '"':
                    i += 1
                    break
                else:
                    if source[i] == "\n":
                        out.append("\n")
                    i += 1
        elif ch == "'":
            out.append("''")
            i += 1
            while i < length:
                if source[i] == "\\" and i + 1 < length:
                    i += 2
                elif source[i] == "'":
                    i += 1
                    break
                else:
                    if source[i] == "\n":
                        out.append("\n")
                    i += 1
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def split_top_level_commas(
    text: str,
    *,
    track_angles: bool = False,
    track_strings: bool = False,
    strip_items: bool = False,
    keep_empty: bool = True,
) -> list[str]:
    """Split text on commas outside balanced brackets, parens, braces, and optional angles/strings."""
    parts: list[str] = []
    buf: list[str] = []
    paren = 0
    bracket = 0
    brace = 0
    angle = 0
    in_string = False
    i = 0
    length = len(text)
    while i < length:
        ch = text[i]
        if track_strings and in_string:
            buf.append(ch)
            if ch == "\\" and i + 1 < length:
                buf.append(text[i + 1])
                i += 2
                continue
            if ch == '"':
                in_string = False
            i += 1
            continue
        if track_strings and ch == '"':
            in_string = True
            buf.append(ch)
            i += 1
            continue
        if ch == "(":
            paren += 1
            buf.append(ch)
        elif ch == ")":
            paren = max(0, paren - 1)
            buf.append(ch)
        elif ch == "[":
            bracket += 1
            buf.append(ch)
        elif ch == "]":
            bracket = max(0, bracket - 1)
            buf.append(ch)
        elif ch == "{":
            brace += 1
            buf.append(ch)
        elif ch == "}":
            brace = max(0, brace - 1)
            buf.append(ch)
        elif track_angles and ch == "<":
            angle += 1
            buf.append(ch)
        elif track_angles and ch == ">":
            angle = max(0, angle - 1)
            buf.append(ch)
        elif ch == "," and paren == 0 and bracket == 0 and brace == 0 and angle == 0:
            chunk = "".join(buf)
            if strip_items:
                chunk = chunk.strip()
            if keep_empty or chunk:
                parts.append(chunk)
            buf = []
        else:
            buf.append(ch)
        i += 1
    if buf:
        chunk = "".join(buf)
        if strip_items:
            chunk = chunk.strip()
        if keep_empty or chunk:
            parts.append(chunk)
    return parts


def split_token_commas(
    tokens: Sequence[T],
    text_getter: Callable[[T], str] = lambda tok: tok.text,  # type: ignore[attr-defined]
) -> list[list[T]]:
    """Split a token sequence on top-level ',' tokens outside (), <>, {}, []."""
    groups: list[list[T]] = []
    current: list[T] = []
    paren = angle = brace = bracket = 0
    for tok in tokens:
        t = text_getter(tok)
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

        if t == "," and paren == angle == brace == bracket == 0:
            if current:
                groups.append(current)
                current = []
        else:
            current.append(tok)
    if current:
        groups.append(current)
    return groups
