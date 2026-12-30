# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Check Kotlin visibility on both real release artifacts after Android assembly."""

import io
from pathlib import Path
import unittest
from zipfile import ZipFile

from parchment_verify.classfile import extract_public_classes_from_jar_bytes, parse_classfile


REPO_ROOT = Path(__file__).resolve().parents[1]


class ComposeVisibilityTest(unittest.TestCase):
    def test_native_archive_excludes_internal_symbols(self) -> None:
        self.check_archive("compose-native", "$parchment_compose_native")

    def test_interop_archive_excludes_internal_symbols(self) -> None:
        self.check_archive("compose", "$parchment_compose")

    def check_archive(self, label: str, mangled_suffix: str) -> None:
        aar_path = REPO_ROOT / label / "build/outputs/aar" / f"parchment-{label}-release.aar"
        with ZipFile(aar_path) as aar:
            jar_bytes = aar.read("classes.jar")
        public_classes = extract_public_classes_from_jar_bytes(jar_bytes, label=label)
        self.assertGreater(len(public_classes), 0)
        with ZipFile(io.BytesIO(jar_bytes)) as jar:
            internal_class_count = 0
            internal_method_count = 0
            for entry in jar.namelist():
                if not entry.endswith(".class"):
                    continue
                parsed = parse_classfile(jar.read(entry), entry)
                km = parsed.kotlin_metadata
                if km is None:
                    continue
                if not km.is_class_public_api():
                    self.assertNotIn(parsed.internal_name, public_classes)
                    internal_class_count += 1
                else:
                    for method in parsed.methods:
                        if mangled_suffix in method.name:
                            self.assertTrue(
                                km.is_method_non_public(method.name, method.descriptor),
                                f"Mangled internal method {parsed.internal_name}.{method.name} leaked as public!",
                            )
                            internal_method_count += 1
            self.assertGreater(internal_class_count, 0, f"Expected internal classes in {label}")
            self.assertGreater(internal_method_count, 0, f"Expected internal methods in {label}")


if __name__ == "__main__":
    unittest.main()
