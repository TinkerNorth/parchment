#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Reconstruct the two phase-probe APKs and immutable-layout control in a new directory."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]


def check_digest(actual, expected, description):
    if actual != expected:
        raise ValueError(f"{description}: expected {expected}, found {actual}")


def source_blob(path, oid):
    # Also permit direct reproduction from the working tree before its first commit.
    source = REPO / path
    if source.is_file():
        data = source.read_bytes()
        header = f"blob {len(data)}\0".encode()
        if hashlib.sha1(header + data).hexdigest() == oid:
            return data
    return subprocess.check_output(["git", "-C", REPO, "cat-file", "blob", oid])


def apk_payload(apk):
    with zipfile.ZipFile(apk) as archive:
        hashes = {name: hashlib.sha256(archive.read(name)).hexdigest() for name in archive.namelist()}
        if len(hashes) != len(archive.infolist()):
            raise ValueError("Duplicate APK entry")
    return hashlib.sha256(json.dumps(hashes, sort_keys=True, separators=(",", ":")).encode()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    specs = json.loads((HERE / "build-inputs.json").read_text())
    out = args.output.resolve()
    out.mkdir()
    work = out / "work"
    work.mkdir()
    archive = out / "project.tar"
    subprocess.run(["git", "-C", REPO, "archive", "-o", archive, specs["project"]], check=True)
    subprocess.run(["tar", "-xf", archive, "-C", work], check=True)
    archive.unlink()
    environment = dict(os.environ, GIT_CEILING_DIRECTORIES=str(out))

    def run(*command):
        subprocess.run(command, cwd=work, env=environment, check=True)

    gradle = ["./gradlew", "--max-workers=2"]
    if args.offline:
        gradle.insert(1, "--offline")
    for name in ("base", "candidate"):
        if name == "candidate":
            run("git", "apply", HERE / "measured-core.patch")
        run(*gradle, ":library:assembleRelease")
        aar = out / (name + ".aar")
        shutil.copyfile(work / "library/build/outputs/aar/library-release.aar", aar)
        check_digest(hashlib.sha256(aar.read_bytes()).hexdigest(), specs["aar_sha256"][name], name)

    for path, oid in specs["benchmark_files"].items():
        file = work / path
        file.parent.mkdir(exist_ok=True, parents=True)
        file.write_bytes(source_blob(path, oid))
    for apk, core in (("layout-cache", "candidate"), ("paired-base", "base"),
                      ("paired-candidate", "candidate")):
        if apk == "paired-base":
            run("git", "apply", HERE / "before-layout-cache.patch")
        run(*gradle, f"-PbenchmarkAar={out / (core + '.aar')}", ":benchmark:assembleRelease")
        path = out / (apk + ".apk")
        shutil.copyfile(work / "benchmark/build/outputs/apk/release/benchmark-release.apk", path)
        check_digest(apk_payload(path), specs["apk_zip_content_sha256"][apk], apk)
        print(f"{apk} ZIP entries verified", flush=True)


if __name__ == "__main__":
    main()
