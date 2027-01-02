# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for compose_visibility_integration.py using synthetic AARs."""

from __future__ import annotations

import io
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import compose_visibility_integration as cvi


def _encode_varint(val: int) -> bytes:
    out = bytearray()
    while val > 0x7F:
        out.append((val & 0x7F) | 0x80)
        val >>= 7
    out.append(val)
    return bytes(out)


def _proto_varint(field_num: int, val: int) -> bytes:
    return _encode_varint((field_num << 3) | 0) + _encode_varint(val)


def _proto_bytes(field_num: int, data: bytes) -> bytes:
    return _encode_varint((field_num << 3) | 2) + _encode_varint(len(data)) + data


def _bit_encode(raw: bytes) -> list[str]:
    padded = bytearray(raw)
    out = bytearray()
    bits = 0
    buf = 0
    for b in padded:
        buf |= b << bits
        bits += 8
        while bits >= 7:
            out.append(buf & 0x7F)
            buf >>= 7
            bits -= 7
    if bits > 0:
        out.append(buf & 0x7F)
    return ["".join(chr((c + 1) & 0x7F) for c in out)]


def _make_d1(proto_msg: bytes, strings: list[str]) -> tuple[list[str], list[str]]:
    str_table = b""
    for idx, s in enumerate(strings):
        rec = _proto_varint(1, 1) + _proto_varint(2, idx) + _proto_bytes(6, s.encode("utf-8"))
        str_table += _proto_bytes(1, rec)
    payload = _encode_varint(len(str_table)) + str_table + proto_msg
    return _bit_encode(payload), strings


def _kotlin_classfile(
    internal_name: str,
    *,
    kind: int,
    d1: list[str],
    d2: list[str],
    methods: tuple[tuple[int, str, str], ...] = (),
) -> bytes:
    pool: list[bytes] = []

    def add_utf8(text: str) -> int:
        raw = text.encode("utf-8")
        pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    def add_int(value: int) -> int:
        pool.append(struct.pack(">Bi", 3, value))
        return len(pool)

    def add_class(name: str) -> int:
        idx = add_utf8(name)
        pool.append(struct.pack(">BH", 7, idx))
        return len(pool)

    this_idx = add_class(internal_name)
    super_idx = add_class("java/lang/Object")
    rva_idx = add_utf8("RuntimeVisibleAnnotations")
    meta_desc = add_utf8("Lkotlin/Metadata;")
    k_key = add_utf8("k")
    k_val = add_int(kind)
    d1_key = add_utf8("d1")
    d1_vals = [add_utf8(s) for s in d1]
    d2_key = add_utf8("d2")
    d2_vals = [add_utf8(s) for s in d2]

    encoded_methods = bytearray()
    for flags, mname, mdesc in methods:
        encoded_methods.extend(struct.pack(">HHHH", flags, add_utf8(mname), add_utf8(mdesc), 0))

    ann = bytearray(struct.pack(">HHH", 1, meta_desc, 3))
    ann.extend(struct.pack(">HBH", k_key, ord("I"), k_val))
    ann.extend(struct.pack(">HBH", d1_key, ord("["), len(d1_vals)))
    for idx in d1_vals:
        ann.extend(struct.pack(">BH", ord("s"), idx))
    ann.extend(struct.pack(">HBH", d2_key, ord("["), len(d2_vals)))
    for idx in d2_vals:
        ann.extend(struct.pack(">BH", ord("s"), idx))

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHHH", 0x0011, this_idx, super_idx, 0, 0))
    out.extend(struct.pack(">H", len(methods)))
    out.extend(encoded_methods)
    out.extend(struct.pack(">HHI", 1, rva_idx, len(ann)))
    out.extend(ann)
    return bytes(out)


def _write_synthetic_aar(aar_path: Path, mangled_suffix: str) -> None:
    # Visibility bits in Kotlin metadata flags: bits [3:1] -> 0=internal, 3=public
    int_proto = _proto_varint(1, 0 << 1) + _proto_varint(3, 0)
    int_d1, int_d2 = _make_d1(int_proto, ["demo/InternalHelper"])
    internal_cls = _kotlin_classfile("demo/InternalHelper", kind=1, d1=int_d1, d2=int_d2)

    strings = ["demo/PublicWidget", "render", "()V", "hidden", "()I", mangled_suffix.lstrip("$")]
    pub_fn = (
        _proto_varint(9, 3 << 1)
        + _proto_varint(6, 1)
        + _proto_bytes(100, _proto_varint(1, 1) + _proto_varint(2, 2))
    )
    int_fn = (
        _proto_varint(9, 0 << 1)
        + _proto_varint(6, 3)
        + _proto_bytes(100, _proto_varint(1, 3) + _proto_varint(2, 4))
    )
    pub_proto = (
        _proto_varint(1, 3 << 1)
        + _proto_varint(3, 0)
        + _proto_bytes(9, pub_fn)
        + _proto_bytes(9, int_fn)
        + _proto_varint(101, 5)
    )
    pub_d1, pub_d2 = _make_d1(pub_proto, strings)
    public_cls = _kotlin_classfile(
        "demo/PublicWidget",
        kind=1,
        d1=pub_d1,
        d2=pub_d2,
        methods=(
            (0x0001, "render", "()V"),
            (0x0001, f"hidden{mangled_suffix}", "()I"),
        ),
    )

    # Also add a plain non-Kotlin class and non-class resource to exercise skip branches.
    plain_pool = [
        struct.pack(">BH", 1, 10) + b"demo/Plain",
        struct.pack(">BH", 7, 1),
        struct.pack(">BH", 1, 16) + b"java/lang/Object",
        struct.pack(">BH", 7, 3),
    ]
    plain_cls = (
        struct.pack(">IHHH", 0xCAFEBABE, 0, 61, 5)
        + b"".join(plain_pool)
        + struct.pack(">HHHHHHH", 0x0001, 2, 4, 0, 0, 0, 0)
    )

    jar_buf = io.BytesIO()
    with ZipFile(jar_buf, "w") as jar:
        jar.writestr("META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\n")
        jar.writestr("demo/InternalHelper.class", internal_cls)
        jar.writestr("demo/PublicWidget.class", public_cls)
        jar.writestr("demo/Plain.class", plain_cls)

    aar_path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(aar_path, "w") as aar:
        aar.writestr("classes.jar", jar_buf.getvalue())


class ComposeVisibilityIntegrationUnitTest(unittest.TestCase):
    def test_both_archive_checks_pass_against_synthetic_aars(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write_synthetic_aar(
                root / "compose-native/build/outputs/aar/parchment-compose-native-release.aar",
                "$parchment_compose_native",
            )
            _write_synthetic_aar(
                root / "compose/build/outputs/aar/parchment-compose-release.aar",
                "$parchment_compose",
            )
            with patch.object(cvi, "REPO_ROOT", root):
                case = cvi.ComposeVisibilityTest()
                case.test_native_archive_excludes_internal_symbols()
                case.test_interop_archive_excludes_internal_symbols()
