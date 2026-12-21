"""Verify the reference against Central and release AARs built from the documented commit."""
import argparse
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
from hashlib import sha256
import http.client
import math
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

from reference import ARTIFACT_GROUP, MODULES, NEXT, SITE, STABLE


CHECKSUMS = {
    "parchment-3.1.0.aar": "90c5c28d38b1a577b757c3ebd8fa29b2b682a8ab565cb72bdec1baa02d7d7dd9",
    "parchment-recyclerview-3.1.0.aar": "9354ef59e2a0734d07ffb70475b6e50d53cda7611e506b6047ed569b8812441c",
    "parchment-adpf-3.1.0.aar": "1f9eaa9aeb26de457d54385c3d0bd5d1c161b4674c5e57951af8348ec75e9a25",
    "parchment-3.1.0-sources.jar": "9461b64d2365dda8b3f1124f8dcc98c739587dd0ded864af6a2bf504b4cb27bc",
    "parchment-recyclerview-3.1.0-sources.jar": "e7a1a078ba03390d4d2d0b49cc5c5e839a1f469851f5c35ceff12e1820db35a9",
    "parchment-adpf-3.1.0-sources.jar": "71afdbfa15308a01c85d2094b304faef8547377290410609dba105405ae7ac15",
}
GRADLE_RETRY = SITE.parent / "scripts" / "gradle-with-maven-retry.sh"
MAX_DOWNLOAD_ATTEMPTS = 6
BASE_RETRY_SECONDS = 5.0
MAX_BACKOFF_SECONDS = 60.0
MAX_RETRY_AFTER_SECONDS = 120.0
USER_AGENT = "Parchment-Docs-Reference/1.0 (+https://github.com/TinkerNorth/parchment)"
TRANSIENT_ERRORS = (HTTPError, URLError, TimeoutError, http.client.HTTPException, ConnectionError)


def retry_delay(error, attempt, base_delay, *, now=None):
    if isinstance(error, HTTPError) and error.headers:
        header = error.headers.get("Retry-After")
        if header is not None:
            raw = header.strip()
            try:
                parsed = float(raw)
                if math.isfinite(parsed) and parsed >= 0:
                    return min(parsed, MAX_RETRY_AFTER_SECONDS)
            except ValueError:
                try:
                    target = parsedate_to_datetime(raw)
                except (TypeError, ValueError):
                    target = None
                if target is not None:
                    if target.tzinfo is None:
                        target = target.replace(tzinfo=timezone.utc)
                    current = datetime.now(timezone.utc) if now is None else now
                    delta = (target - current).total_seconds()
                    if delta > 0:
                        return min(delta, MAX_RETRY_AFTER_SECONDS)
    return min(base_delay * (2 ** (attempt - 1)), MAX_BACKOFF_SECONDS)


def is_transient_error(error):
    if isinstance(error, HTTPError):
        return error.code == 429 or 500 <= error.code < 600
    return isinstance(error, (URLError, TimeoutError, http.client.HTTPException, ConnectionError))


def download_with_retry(
    url,
    *,
    opener=urlopen,
    sleep=time.sleep,
    max_attempts=MAX_DOWNLOAD_ATTEMPTS,
    base_delay=BASE_RETRY_SECONDS,
    now=None,
):
    for attempt in range(1, max_attempts + 1):
        try:
            request = Request(url, headers={"User-Agent": USER_AGENT})
            with opener(request, timeout=60) as response:
                return response.read()
        except TRANSIENT_ERRORS as error:
            if attempt >= max_attempts or not is_transient_error(error):
                raise
            delay = retry_delay(error, attempt, base_delay, now=now)
            if isinstance(error, HTTPError):
                error.close()
            print(
                f"Transient Maven Central error ({error}). Retrying {url} in {delay:g}s "
                f"(attempt {attempt + 1}/{max_attempts}).",
                file=sys.stderr,
            )
            sleep(delay)
    raise RuntimeError(f"Unreachable retry state for {url}")


def cached_bytes(cache, name, expected):
    if cache is None or cache.is_symlink():
        return None
    entry = cache / name
    if entry.is_symlink() or not entry.is_file():
        return None
    data = entry.read_bytes()
    if sha256(data).hexdigest() == expected:
        return data
    print(f"Ignoring unverified cache entry: {name}", file=sys.stderr)
    return None


def verify_release(folder, download, *, cache=None, seed=None, opener=urlopen, sleep=time.sleep):
    if not download and (cache is not None or seed is not None):
        raise ValueError("Local release checks cannot use a cache")
    if cache is not None and seed is not None:
        raise ValueError("Cache input and output are mutually exclusive")
    if seed is not None and (seed.exists() or seed.is_symlink()):
        raise FileExistsError(seed)
    verified = {}
    group = ARTIFACT_GROUP.replace(".", "/")
    for _, artifact in MODULES:
        for suffix in (".aar", "-sources.jar"):
            name = f"{artifact}-{STABLE}{suffix}"
            expected = CHECKSUMS.get(name)
            if not expected or Path(name).name != name:
                raise ValueError(f"Unverified published artifact: {name}")
            file = folder / name
            data = cached_bytes(cache, name, expected)
            if data is None:
                if download:
                    url = f"https://repo.maven.apache.org/maven2/{group}/{artifact}/{STABLE}/{name}"
                    data = download_with_retry(url, opener=opener, sleep=sleep)
                elif file.is_file():
                    data = file.read_bytes()
                else:
                    raise ValueError(f"Missing published artifact: {name}")
                if sha256(data).hexdigest() != expected:
                    raise ValueError(f"Unverified published artifact: {name}")
            if download:
                file.write_bytes(data)
            if seed is not None:
                verified[name] = data
    if seed is not None:
        seed.mkdir(mode=0o700)
        for name, data in verified.items():
            (seed / name).write_bytes(data)


def assemble_preview(preview, *, offline=False, runner=subprocess.run, os_name=None):
    flags = ["--no-daemon", "--max-workers=2"]
    if offline:
        flags.append("--offline")
    tasks = [":library:assembleRelease", ":recyclerview:assembleRelease", ":adpf:assembleRelease"]
    platform_name = os.name if os_name is None else os_name
    if platform_name == "nt":
        cmd = ["cmd.exe", "/d", "/s", "/c", "gradlew.bat", *flags, *tasks]
    else:
        cmd = ["bash", str(GRADLE_RETRY), *flags, *tasks]
    runner(cmd, cwd=preview, check=True)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sources = parser.add_mutually_exclusive_group()
    sources.add_argument("--stable", type=Path, help="Use locally downloaded release files")
    sources.add_argument("--release-cache", type=Path, help="Read verified files from a cache before trying Central")
    sources.add_argument("--seed-release-cache", type=Path, help="Copy verified Central files to a new directory")
    parser.add_argument("--offline", action="store_true", help="Require local inputs and cached dependencies")
    parser.add_argument(
        "--write",
        action="store_true",
        help="Refresh website/src/data/api.json instead of running reference.py --check",
    )
    args = parser.parse_args(argv)
    if args.offline and not args.stable:
        parser.error("--offline requires --stable")
    with TemporaryDirectory(prefix="parchment-api-") as tmp:
        root = Path(tmp)
        release = args.stable.resolve() if args.stable else root
        verify_release(release, args.stable is None, cache=args.release_cache, seed=args.seed_release_cache)
        preview = root / "preview"
        preview.mkdir()
        archive = root / "source.tar"
        subprocess.run(["git", "archive", "--format=tar", "-o", archive, NEXT], cwd=SITE.parent, check=True)
        subprocess.run(["tar", "-xf", archive], cwd=preview, check=True)
        assemble_preview(preview, offline=args.offline)
        command = [
            sys.executable,
            "-B",
            str(SITE / "scripts/reference.py"),
            "--stable",
            str(release),
            "--next-source",
            str(preview),
            "--next-core",
            str(preview / "library/build/outputs/aar/library-release.aar"),
            "--next-bridge",
            str(preview / "recyclerview/build/outputs/aar/recyclerview-release.aar"),
            "--next-adpf",
            str(preview / "adpf/build/outputs/aar/adpf-release.aar"),
        ]
        if not args.write:
            command.insert(3, "--check")
        subprocess.run(command, check=True)


if __name__ == "__main__":
    main()
