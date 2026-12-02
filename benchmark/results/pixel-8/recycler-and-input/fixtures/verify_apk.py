#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify every APK entry other than checkout metadata. Signing blocks are outside the entries."""
import hashlib
import json
from pathlib import Path
import sys
import zipfile

apk, manifest = map(Path, sys.argv[1:3])
with zipfile.ZipFile(apk) as archive:
    observed = {entry.filename: hashlib.sha256(archive.read(entry)).hexdigest()
                for entry in archive.infolist() if entry.filename != "META-INF/version-control-info.textproto"}
if len(sys.argv) == 4 and sys.argv[3] == "--record":
    with manifest.open("x", encoding="utf-8") as out:
        json.dump(observed, out, indent=2, sort_keys=True)
        out.write("\n")
else:
    expected = json.loads(manifest.read_text())
    differences = [key for key in observed.keys() | expected.keys() if observed.get(key) != expected.get(key)]
    if differences:
        raise SystemExit("APK entry mismatch: " + ", ".join(sorted(differences)))
    print(f"Verified {len(expected)} APK entries. Archive SHA-256 {hashlib.sha256(apk.read_bytes()).hexdigest()}")
