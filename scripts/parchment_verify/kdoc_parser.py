# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Kotlin explicit-API declaration parser for offline KDoc extraction."""

from __future__ import annotations

from collections.abc import Sequence
import dataclasses
from pathlib import Path

from parchment_verify.kdoc_lexer import (
    _DECL_KEYWORDS,
    _MODIFIERS,
    _TYPE_KEYWORDS,
    _Token,
    _collect_return_type,
    _extract_type_param_names,
    _extract_value_param_names,
    _format_tokens,
    _parse_leading_modifiers,
    _skip_annotation,
    _skip_balanced,
    _skip_supertypes_and_where,
    _tokenize,
)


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


def _parse_companion_object(
    tokens: Sequence[_Token],
    kw_idx: int,
    modifiers: Sequence[str],
    scope: _Scope,
    scopes: list[_Scope],
) -> int:
    n = len(tokens)
    j = kw_idx + 1
    comp_name = "Companion"
    if j < n and tokens[j].kind == "IDENT" and tokens[j].text != "where":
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
        scopes.append(_Scope("COMPANION", owner, True) if is_pub_comp else _Scope("BODY", "", False))
        return j + 1
    return j


def _parse_type_decl(
    tokens: Sequence[_Token],
    kw_idx: int,
    kw: str,
    modifiers: Sequence[str],
    is_public_decl: bool,
    decl_kdoc: str | None,
    *,
    path: Path,
    package_name: str,
    scope: _Scope,
    scopes: list[_Scope],
    declarations: list[PublicDeclaration],
) -> int:
    n = len(tokens)
    j = kw_idx + 1
    if j >= n or tokens[j].kind != "IDENT":
        return kw_idx + 1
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
    signature = f"{' '.join([*kind_mods, kw])} {name}{type_params_sig}"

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
        scopes.append(_Scope("TYPE", next_owner, True) if is_public_decl else _Scope("BODY", "", False))
        return j + 1
    return j


def _parse_fun_decl(
    tokens: Sequence[_Token],
    kw_idx: int,
    modifiers: Sequence[str],
    is_public_decl: bool,
    is_override: bool,
    decl_kdoc: str | None,
    *,
    path: Path,
    package_name: str,
    scope: _Scope,
    scopes: list[_Scope],
    declarations: list[PublicDeclaration],
) -> int:
    n = len(tokens)
    j = kw_idx + 1
    type_params: tuple[str, ...] = ()
    tp_sig = ""
    if j < n and tokens[j].text == "<":
        end_tp = _skip_balanced(tokens, j, "<", ">")
        type_params = _extract_type_param_names(tokens[j + 1 : end_tp - 1])
        tp_sig = _format_tokens(tokens[j:end_tp]) + " "
        j = end_tp

    head_start = j
    while j < n and tokens[j].text not in ("(", "{", "}", ";"):
        if tokens[j].text == "<":
            j = _skip_balanced(tokens, j, "<", ">")
            continue
        j += 1
    if j >= n or tokens[j].text != "(" or j == head_start:
        return kw_idx + 1

    head_tokens = tokens[head_start:j]
    name_tok = head_tokens[-1]
    name = name_tok.text.strip("`")
    head_sig = _format_tokens(head_tokens)

    end_p = _skip_balanced(tokens, j, "(", ")")
    params = _extract_value_param_names(tokens[j + 1 : end_p - 1])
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
        return j + 1
    return j


def _parse_property_decl(
    tokens: Sequence[_Token],
    kw_idx: int,
    kw: str,
    modifiers: Sequence[str],
    is_public_decl: bool,
    is_override: bool,
    decl_kdoc: str | None,
    *,
    path: Path,
    package_name: str,
    scope: _Scope,
    declarations: list[PublicDeclaration],
) -> int:
    n = len(tokens)
    j = kw_idx + 1
    type_params: tuple[str, ...] = ()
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
        return kw_idx + 1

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
    return j


def _parse_typealias_decl(
    tokens: Sequence[_Token],
    kw_idx: int,
    is_public_decl: bool,
    decl_kdoc: str | None,
    *,
    path: Path,
    package_name: str,
    scope: _Scope,
    declarations: list[PublicDeclaration],
) -> int:
    n = len(tokens)
    j = kw_idx + 1
    if j >= n or tokens[j].kind != "IDENT":
        return kw_idx + 1
    name_tok = tokens[j]
    name = name_tok.text.strip("`")
    j += 1
    type_params: tuple[str, ...] = ()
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
    return j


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

        lookahead = _parse_leading_modifiers(tokens, i)
        if lookahead is not None:
            modifiers, kw_idx, saw_file_annotation = lookahead
            if saw_file_annotation:
                pending_kdoc = None
            kw = tokens[kw_idx].text
            decl_kdoc = pending_kdoc
            pending_kdoc = None

            if kw == "object" and "companion" in modifiers:
                i = _parse_companion_object(tokens, kw_idx, modifiers, scope, scopes)
                continue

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
                i = _parse_type_decl(
                    tokens, kw_idx, kw, modifiers, is_public_decl, decl_kdoc,
                    path=path, package_name=package_name, scope=scope,
                    scopes=scopes, declarations=declarations,
                )
                continue
            if kw == "fun":
                i = _parse_fun_decl(
                    tokens, kw_idx, modifiers, is_public_decl, is_override, decl_kdoc,
                    path=path, package_name=package_name, scope=scope,
                    scopes=scopes, declarations=declarations,
                )
                continue
            if kw in ("val", "var"):
                i = _parse_property_decl(
                    tokens, kw_idx, kw, modifiers, is_public_decl, is_override, decl_kdoc,
                    path=path, package_name=package_name, scope=scope,
                    declarations=declarations,
                )
                continue
            if kw == "typealias":
                i = _parse_typealias_decl(
                    tokens, kw_idx, is_public_decl, decl_kdoc,
                    path=path, package_name=package_name, scope=scope,
                    declarations=declarations,
                )
                continue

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
