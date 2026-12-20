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
    "parchment-3.0.0.aar": "98a4db2a13d6bf7a89dd4c17b9792b2ac1b00051df8de6bcb9d72a2352a607c9",
    "parchment-recyclerview-3.0.0.aar": "66fc6d2e7f05ac957a788ccc7f5f9e6f24fb94ff7fbfd9b0a4541af07991a569",
    "parchment-3.0.0-sources.jar": "1310d18f46fa2c4b4b5bbb2310f3ab8ca043fdef709baa5cf3f42443410047b9",
    "parchment-recyclerview-3.0.0-sources.jar": "bce2386f31103d26b041aeae6e36d649a6b13d1904706af4b1d563a4aa553940",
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


def verify_release(folder, download, *, opener=urlopen, sleep=time.sleep):
    group = ARTIFACT_GROUP.replace(".", "/")
    for _, artifact in MODULES:
        for suffix in (".aar", "-sources.jar"):
            name = f"{artifact}-{STABLE}{suffix}"
            file = folder / name
            if download:
                url = f"https://repo.maven.apache.org/maven2/{group}/{artifact}/{STABLE}/{name}"
                file.write_bytes(download_with_retry(url, opener=opener, sleep=sleep))
            if not file.is_file():
                raise ValueError(f"Missing published artifact: {name}")
            if sha256(file.read_bytes()).hexdigest() != CHECKSUMS.get(name):
                raise ValueError(f"Unverified published artifact: {name}")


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
    parser.add_argument("--stable", type=Path, help="Use locally downloaded release files")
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
        verify_release(release, args.stable is None)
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
