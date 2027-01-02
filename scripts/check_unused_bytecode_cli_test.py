#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""CLI, JAR/AAR loading, scoped index merge, and repo auto-discovery tests for check_unused_bytecode.py."""

from __future__ import annotations

from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
from zipfile import ZipFile

from check_unused_bytecode import (
    DEFAULT_AUDITED_APP_MODULES,
    DEFAULT_AUDITED_LIBRARY_MODULES,
    AuditResult,
    compare_against_ledger,
    discover_repo_inputs,
    format_report,
    load_and_merge_indices,
    load_classes_from_path,
    load_ledger,
    main,
    parse_layout_xml_classes,
    parse_manifest_classes,
    parse_proguard_rules,
    parse_service_and_plugin_roots,
    proguard_pattern_matches,
    write_ledger,
)
from check_unused_bytecode_test import _SyntheticClassBuilder
from parchment_verify.classfile import (
    ACC_ABSTRACT,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PRIVATE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SUPER,
)
from parchment_verify.classfile_test import _flags_with_visibility, _make_d1, _proto_varint
from parchment_verify.unused_bytecode_io import scope_modules


class CheckUnusedBytecodeCliTest(unittest.TestCase):
    def test_load_classes_jar_aar_dir_and_cli_ledger_enforcement(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cls_dir = root / "classes"
            (cls_dir / "demo").mkdir(parents=True)

            host = _SyntheticClassBuilder("demo/Host")
            host.add_method(ACC_PUBLIC, "ok", "()V", code=bytes([0xB1]))
            host.add_method(ACC_PRIVATE, "unused", "()V", code=bytes([0xB1]))
            (cls_dir / "demo/Host.class").write_bytes(host.build())

            reg = _SyntheticClassBuilder("demo/MyRegistry", access_flags=ACC_SUPER)
            reg.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
            jar_path = root / "lib.jar"
            with ZipFile(jar_path, "w") as zf:
                zf.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nLint-Registry-v2: demo.MyRegistry\n")
                zf.writestr("demo/MyRegistry.class", reg.build())
            aar_path = root / "lib.aar"
            with ZipFile(aar_path, "w") as aar:
                aar.writestr("classes.jar", jar_path.read_bytes())

            loaded_jar, roots_jar = load_classes_from_path(jar_path)
            self.assertIn("demo/MyRegistry", loaded_jar)
            self.assertIn("demo/MyRegistry", roots_jar)
            loaded_aar, roots_aar = load_classes_from_path(aar_path)
            self.assertIn("demo/MyRegistry", loaded_aar)
            self.assertIn("demo/MyRegistry", roots_aar)

            with self.assertRaises(FileNotFoundError):
                load_classes_from_path(root / "missing.jar")
            bad_file = root / "bad.txt"
            bad_file.write_text("hi", encoding="utf-8")
            with self.assertRaises(ValueError):
                load_classes_from_path(bad_file)

            ledger = root / "ledger.json"
            with redirect_stdout(io.StringIO()):
                rc = main(["--write-ledger", "--main-classes", str(cls_dir), "--ledger", str(ledger)])
            self.assertEqual(rc, 0)
            self.assertEqual(load_ledger(ledger), (frozenset({"method demo/Host.unused:()V"}), frozenset()))

            with redirect_stdout(io.StringIO()):
                self.assertEqual(main(["--check", "--main-classes", str(cls_dir), "--ledger", str(ledger)]), 0)

            empty_ledger = root / "empty.json"
            write_ledger(empty_ledger, AuditResult(1, (), (), ()))
            out_reg = io.StringIO()
            with redirect_stdout(out_reg):
                rc_reg = main(["--check", "--main-classes", str(cls_dir), "--ledger", str(empty_ledger)])
            self.assertEqual(rc_reg, 1)
            self.assertIn("NEW dead production symbols", out_reg.getvalue())

            stale_ledger = root / "stale.json"
            write_ledger(
                stale_ledger,
                AuditResult(1, ("method demo/Host.unused:()V", "method demo/Host.gone:()V"), ("class demo/Gone",), ()),
            )
            out_stale = io.StringIO()
            with redirect_stdout(out_stale):
                rc_stale = main(["--check", "--main-classes", str(cls_dir), "--ledger", str(stale_ledger)])
            self.assertEqual(rc_stale, 1)
            self.assertIn("STALE dead ledger entries", out_stale.getvalue())
            self.assertIn("STALE test_only ledger entries", out_stale.getvalue())

            with redirect_stdout(io.StringIO()):
                rc_max = main(["--check", "--max-only", "--main-classes", str(cls_dir), "--ledger", str(stale_ledger)])
            self.assertEqual(rc_max, 0)

            out_json = io.StringIO()
            with redirect_stdout(out_json):
                rc_rep = main(["--report", "--format", "json", "--main-classes", str(cls_dir)])
            self.assertEqual(rc_rep, 0)
            self.assertEqual(json.loads(out_json.getvalue())["dead"], ["method demo/Host.unused:()V"])

            bad_ledger = root / "bad_ledger.json"
            bad_ledger.write_text('{"schema_version": 99}', encoding="utf-8")
            with redirect_stderr(io.StringIO()):
                self.assertEqual(main(["--check", "--main-classes", str(cls_dir), "--ledger", str(bad_ledger)]), 2)

            res = AuditResult(1, ("method a",), ("class b",), ())
            diff = compare_against_ledger(res, frozenset(), frozenset(), exact=True)
            self.assertFalse(diff.passed)
            self.assertIn("NEW test-only", format_report(res, diff))
            self.assertIn("Dead production symbols", format_report(res, None))
            self.assertIn("Test-only production symbols", format_report(res, None))

    def test_repo_auto_discovery_scoped_index_merge_and_edge_cases(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with self.assertRaisesRegex(FileNotFoundError, "Missing compiled bytecode"):
                discover_repo_inputs(root, require_all_modules=True)
            with self.assertRaisesRegex(ValueError, "Unknown scope"):
                scope_modules("bogus")

            for idx, mod in enumerate(DEFAULT_AUDITED_LIBRARY_MODULES):
                cls_name = f"demo/Mod{idx}"
                b = _SyntheticClassBuilder(cls_name)
                b.add_method(ACC_PUBLIC, "run", "()V", code=bytes([0xB1]))
                if idx == 0:
                    out_dir = root / mod / "build/intermediates/javac/debug/compileDebugJavaWithJavac/classes/demo"
                    out_dir.mkdir(parents=True)
                    (out_dir / f"Mod{idx}.class").write_bytes(b.build())
                    anon = _SyntheticClassBuilder("demo/Mod0$1")
                    anon.add_method(ACC_PUBLIC, "run", "()V", code=bytes([0xB1]))
                    (out_dir / "Mod0$1.class").write_bytes(anon.build())
                    (out_dir / "ComposableSingletons$AppKt.class").write_bytes(
                        _SyntheticClassBuilder("demo/ComposableSingletons$AppKt").build()
                    )
                    (out_dir / "Mod0$WhenMappings.class").write_bytes(
                        _SyntheticClassBuilder("demo/Mod0$WhenMappings").build()
                    )
                    (out_dir / "package-info.class").write_bytes(b"ignored")

                    outer_dead = _SyntheticClassBuilder("demo/DeadOuter", access_flags=ACC_SUPER)
                    outer_dead.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
                    inner_dead = _SyntheticClassBuilder("demo/DeadOuter$DeadInner", access_flags=ACC_SUPER)
                    inner_dead.add_inner("demo/DeadOuter$DeadInner", "demo/DeadOuter", "DeadInner", ACC_PUBLIC)
                    (out_dir / "DeadOuter.class").write_bytes(outer_dead.build())
                    (out_dir / "DeadOuter$DeadInner.class").write_bytes(inner_dead.build())

                    pub_inner = _SyntheticClassBuilder("demo/Mod0$PubInner")
                    pub_inner.add_inner("demo/Mod0$PubInner", "demo/Mod0", "PubInner", ACC_PUBLIC)
                    pub_inner.add_field(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "serialVersionUID", "J")
                    pub_inner.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "Companion", "Ldemo/Mod0$PubInner$Companion;")
                    pub_inner.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "INSTANCE", "Ldemo/Mod0$PubInner;")
                    (out_dir / "Mod0$PubInner.class").write_bytes(pub_inner.build())

                    vft_cls = _SyntheticClassBuilder("demo/VftSeam", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
                    vft_cls.add_class_annotations((("Landroidx/annotation/VisibleForTesting;", ()),))
                    (out_dir / "VftSeam.class").write_bytes(vft_cls.build())

                    det = _SyntheticClassBuilder(
                        "demo/MyDetector",
                        access_flags=ACC_SUPER,
                        super_name="com/android/tools/lint/detector/api/Detector",
                    )
                    det.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
                    (out_dir / "MyDetector.class").write_bytes(det.build())

                    ifc = _SyntheticClassBuilder("demo/PubIface", access_flags=ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT)
                    ifc.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "TAG", "Ljava/lang/Object;")
                    (out_dir / "PubIface.class").write_bytes(ifc.build())

                    v_proto = _proto_varint(1, _flags_with_visibility(3)) + _proto_varint(3, 0)
                    d1_v, d2_v = _make_d1(v_proto, strings=["demo/KtVal"])
                    ktv = _SyntheticClassBuilder("demo/KtVal", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
                    ktv.add_kotlin_metadata(1, d1_v, d2_v)
                    ktv.add_method(ACC_PUBLIC | ACC_STATIC, "box-impl", "(I)Ldemo/KtVal;", code=bytes([0x01, 0xB0]))
                    ktv.add_method(ACC_PUBLIC, "unbox-impl", "()I", code=bytes([0x03, 0xAC]))
                    ktv.add_method(ACC_PRIVATE | ACC_STATIC, "getProp$delegate", "(Ldemo/KtVal;)Ljava/lang/Object;", code=bytes([0x01, 0xB0]))
                    (out_dir / "KtVal.class").write_bytes(ktv.build())
                elif idx == 1:
                    jar_file = (
                        root / mod / "build/intermediates/compile_library_classes_jar/debug/bundleLibCompileToJarDebug/classes.jar"
                    )
                    jar_file.parent.mkdir(parents=True)
                    with ZipFile(jar_file, "w") as zf:
                        zf.writestr("META-INF/services/demo.Svc", "# comment\ndemo.Mod1\n")
                        zf.writestr("META-INF/gradle-plugins/demo.properties", "implementation-class=demo.Mod1\n")
                        zf.writestr("demo/package-info.class", b"skip")
                        zf.writestr(f"{cls_name}.class", b.build())
                else:
                    out_dir = root / mod / "build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes/demo"
                    out_dir.mkdir(parents=True)
                    (out_dir / f"Mod{idx}.class").write_bytes(b.build())

            for mod in DEFAULT_AUDITED_APP_MODULES:
                out_dir = root / mod / "build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes/demo"
                out_dir.mkdir(parents=True)
                app_act = _SyntheticClassBuilder("demo/ShowcaseAct", super_name="android/app/Activity")
                app_act.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
                app_act.add_method(
                    ACC_PRIVATE,
                    "previewFn",
                    "()V",
                    code=bytes([0xB1]),
                    anns=(("Landroidx/compose/ui/tooling/preview/Preview;", ()),),
                )
                (out_dir / "ShowcaseAct.class").write_bytes(app_act.build())

            sample_dir = root / "sample/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes/demo"
            sample_dir.mkdir(parents=True)
            consumer = _SyntheticClassBuilder("demo/SampleApp")
            consumer.add_method(
                ACC_PUBLIC,
                "boot",
                "()V",
                code=struct.pack(">BH", 0x13, consumer.cls("demo/MyDetector")) + bytes([0xB1]),
            )
            (sample_dir / "SampleApp.class").write_bytes(consumer.build())

            test_dir = root / "library/build/intermediates/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes/demo"
            test_dir.mkdir(parents=True)
            t_cls = _SyntheticClassBuilder("demo/SeamTest")
            t_cls.add_method(ACC_PUBLIC, "t", "()V", code=struct.pack(">BH", 0x13, t_cls.cls("demo/VftSeam")) + bytes([0xB1]))
            (test_dir / "SeamTest.class").write_bytes(t_cls.build())

            (root / "examples/compose/showcase/src/main").mkdir(parents=True, exist_ok=True)
            (root / "examples/compose/showcase/src/main/AndroidManifest.xml").write_text(
                '<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
                '<application><activity android:name=".ShowcaseAct"/><service android:name="ShowcaseAct"/></application>'
                "</manifest>\n",
                encoding="utf-8",
            )
            (root / "library/src/main").mkdir(parents=True, exist_ok=True)
            (root / "library/src/main/AndroidManifest.xml").write_text("<not-valid-xml", encoding="utf-8")
            (root / "library/src/main/res/layout").mkdir(parents=True, exist_ok=True)
            (root / "library/src/main/res/layout/bad.xml").write_text("<broken", encoding="utf-8")
            (root / "library/src/main/res/layout/ok.xml").write_text('<view class="demo.Mod0"/>\n', encoding="utf-8")
            (root / "library/consumer-rules.pro").write_text(
                "-keepclassmembers class demo.Mod? extends java.lang.Object { <fields>; <methods>; <init>(...); }\n",
                encoding="utf-8",
            )
            (root / "checks/abi/3.1.0").mkdir(parents=True, exist_ok=True)

            # Write ledger via full --repo auto-discovery
            with redirect_stdout(io.StringIO()):
                self.assertEqual(main(["--write-ledger", "--repo", str(root), "--require-all-modules"]), 0)
            out_json = io.StringIO()
            with redirect_stdout(out_json):
                self.assertEqual(main(["--check", "--repo", str(root), "--require-all-modules", "--format", "json"]), 0)
            payload = json.loads(out_json.getvalue())
            self.assertTrue(payload["diff"]["passed"])
            self.assertIn("class demo/DeadOuter", payload["dead"])
            self.assertNotIn("class demo/DeadOuter$DeadInner", payload["dead"])
            self.assertIn("class demo/VftSeam", payload["exempt_test_seams"])

            # Emit scoped indices (.json AND .json.gz) and verify exact merge parity!
            core_idx = root / "idx/core.json.gz"
            compose_idx = root / "idx/compose.json"
            with redirect_stdout(io.StringIO()):
                self.assertEqual(
                    main(["--emit-index", str(core_idx), "--repo", str(root), "--scope", "core", "--require-all-modules"]),
                    0,
                )
                self.assertEqual(
                    main(["--emit-index", str(compose_idx), "--repo", str(root), "--scope", "compose", "--require-all-modules"]),
                    0,
                )
            merged_out = io.StringIO()
            with redirect_stdout(merged_out):
                self.assertEqual(
                    main([
                        "--check",
                        "--repo", str(root),
                        "--index", str(core_idx),
                        "--index", str(compose_idx),
                        "--format", "json",
                    ]),
                    0,
                )
            merged_payload = json.loads(merged_out.getvalue())
            self.assertTrue(merged_payload["diff"]["passed"])
            self.assertEqual(merged_payload["dead"], payload["dead"])
            self.assertEqual(merged_payload["test_only"], payload["test_only"])
            self.assertEqual(merged_payload["exempt_test_seams"], payload["exempt_test_seams"])

            # Index error paths
            with self.assertRaises(FileNotFoundError):
                load_and_merge_indices([root / "no-such-index.json"])
            bad_idx = root / "bad-idx.json"
            bad_idx.write_text('{"schema_version": 9}', encoding="utf-8")
            with self.assertRaises(ValueError):
                load_and_merge_indices([bad_idx])

            # Corrupt jar / aar missing classes.jar / empty main classes error paths
            corrupt_jar = root / "corrupt.jar"
            corrupt_jar.write_bytes(b"not-a-zip")
            with self.assertRaises(ValueError):
                load_classes_from_path(corrupt_jar)
            no_classes_aar = root / "empty.aar"
            with ZipFile(no_classes_aar, "w") as zf:
                zf.writestr("AndroidManifest.xml", "<manifest/>")
            with self.assertRaisesRegex(ValueError, "missing classes.jar"):
                load_classes_from_path(no_classes_aar)
            corrupt_aar = root / "bad.aar"
            corrupt_aar.write_bytes(b"not-a-zip")
            with self.assertRaises(ValueError):
                load_classes_from_path(corrupt_aar)
            empty_dir = root / "empty_dir"
            empty_dir.mkdir()
            with redirect_stderr(io.StringIO()):
                self.assertEqual(main(["--check", "--main-classes", str(empty_dir)]), 2)
            with redirect_stderr(io.StringIO()):
                self.assertEqual(main(["--write-ledger", "--main-classes", str(sample_dir)]), 2)

            # Metadata parser helpers and invalid ledger shapes
            self.assertTrue(proguard_pattern_matches("demo/**", "demo/a/b/Foo"))
            self.assertTrue(proguard_pattern_matches("demo/*", "demo/Foo"))
            self.assertFalse(proguard_pattern_matches("demo/*", "demo/a/Foo"))
            self.assertTrue(proguard_pattern_matches("demo/F?o", "demo/Foo"))
            self.assertEqual(parse_proguard_rules((root / "missing.pro",)), [])
            self.assertEqual(parse_manifest_classes((root / "missing.xml",), ()), set())
            self.assertEqual(parse_layout_xml_classes((root / "missing_res",)), set())
            self.assertEqual(parse_service_and_plugin_roots((root / "missing_meta",)), set())
            mf_pkg = root / "pkg_manifest.xml"
            mf_pkg.write_text(
                '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="demo">'
                '<application><activity android:name="UnqualAct"/><activity android:name=""/><activity android:name="demo.FullAct"/></application>'
                "</manifest>\n",
                encoding="utf-8",
            )
            self.assertEqual(parse_manifest_classes((mf_pkg,), ()), {"demo/UnqualAct", "demo/FullAct"})

            for bad_payload in (
                {"schema_version": 1, "dead": "nope", "test_only": []},
                {"schema_version": 1, "dead": [], "test_only": [123]},
            ):
                bp = root / "bad_shape.json"
                bp.write_text(json.dumps(bad_payload), encoding="utf-8")
                with self.assertRaises(ValueError):
                    load_ledger(bp)
            with self.assertRaises(FileNotFoundError):
                load_ledger(root / "no_such_ledger.json")


if __name__ == "__main__":
    unittest.main()
