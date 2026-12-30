"""Find missing Maven Central publications and compare existing files with the signed bundle."""
import argparse
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
import filecmp
import http.client
import importlib.util
import math
from pathlib import Path
import sys
import tempfile
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


def _bootstrap_parchment_verify():
    if "parchment_verify" in sys.modules:
        return
    try:
        import parchment_verify  # noqa: F401
        return
    except ModuleNotFoundError:
        pass
    pkg_dir = Path(__file__).resolve().parent / "parchment_verify"
    spec = importlib.util.spec_from_file_location(
        "parchment_verify",
        pkg_dir / "__init__.py",
        submodule_search_locations=[str(pkg_dir)],
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load parchment_verify from {pkg_dir}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["parchment_verify"] = mod
    spec.loader.exec_module(mod)


_bootstrap_parchment_verify()

from parchment_verify import manifest as _MANIFEST  # noqa: E402

USER_AGENT = "Parchment-Release-Check/1.0 (+https://github.com/TinkerNorth/parchment)"
PUBLICATIONS = tuple(
    (spec.module, spec.publication_coordinates())
    for spec in _MANIFEST.ALL_ARTIFACTS
)
RETRYABLE_TRANSPORT_ERRORS = (
    URLError,
    TimeoutError,
    http.client.HTTPException,
    ConnectionError,
)


def _current_time(now):
    current = now() if callable(now) else now
    if current is None:
        return datetime.now(timezone.utc)
    if isinstance(current, (int, float)) and not isinstance(current, bool):
        return datetime.fromtimestamp(current, tz=timezone.utc)
    if current.tzinfo is None:
        return current.replace(tzinfo=timezone.utc)
    return current.astimezone(timezone.utc)


def _get_header(headers, name):
    if headers is None:
        return None
    value = headers.get(name)
    if value is not None:
        return value
    target = name.lower()
    if hasattr(headers, "items"):
        for key, candidate in headers.items():
            if key.lower() == target:
                return candidate
    return None


def _parse_retry_after(header_value, *, max_retry_after, now=None):
    if header_value is None:
        return None
    raw = str(header_value).strip()
    if not raw:
        return None
    seconds = None
    if "_" not in raw:
        try:
            seconds = float(raw)
        except ValueError:
            seconds = None
    if seconds is not None:
        if not math.isfinite(seconds) or seconds < 0.0:
            return None
        return min(seconds, float(max_retry_after))
    try:
        retry_at = parsedate_to_datetime(raw)
    except (TypeError, ValueError, OverflowError, IndexError):
        return None
    if retry_at is None:
        return None
    if retry_at.tzinfo is None:
        retry_at = retry_at.replace(tzinfo=timezone.utc)
    else:
        retry_at = retry_at.astimezone(timezone.utc)
    delta = (retry_at - _current_time(now)).total_seconds()
    if not math.isfinite(delta) or delta < 0.0:
        return None
    return min(delta, float(max_retry_after))


def _retry_delay(
    attempt,
    *,
    base_delay,
    max_backoff,
    retry_after=None,
    max_retry_after=120.0,
    now=None,
):
    parsed = _parse_retry_after(retry_after, max_retry_after=max_retry_after, now=now)
    if parsed is not None:
        return parsed
    return min(float(base_delay) * (2 ** (attempt - 1)), float(max_backoff))


def _is_retryable_status(status):
    return status == 429 or 500 <= status < 600


def fetch_file(
    url,
    destination,
    *,
    opener=urlopen,
    sleep=time.sleep,
    max_attempts=6,
    base_delay=5.0,
    max_backoff=60.0,
    max_retry_after=120.0,
    timeout=60,
    now=None,
):
    if max_attempts < 1:
        raise ValueError(f"max_attempts must be at least 1, got {max_attempts}")
    destination = Path(destination)
    for attempt in range(1, max_attempts + 1):
        request = Request(url, headers={"User-Agent": USER_AGENT})
        try:
            with opener(request, timeout=timeout) as response:
                status = getattr(response, "status", None)
                if status is None:
                    status = response.getcode()
                status = int(status)
                if status == 200:
                    payload = response.read()
                    destination.write_bytes(payload)
                    return 200
                if not _is_retryable_status(status):
                    return status
                retry_after = _get_header(getattr(response, "headers", None), "Retry-After")
        except HTTPError as error:
            try:
                status = int(error.code)
                retry_after = _get_header(error.headers, "Retry-After")
            finally:
                error.close()
            if not _is_retryable_status(status):
                return status
        except RETRYABLE_TRANSPORT_ERRORS as error:
            if attempt == max_attempts:
                raise ValueError(
                    f"Failed to fetch {url} after {max_attempts} attempts: {error}"
                ) from error
            delay = _retry_delay(
                attempt,
                base_delay=base_delay,
                max_backoff=max_backoff,
            )
            print(
                f"Maven Central request failed for {url} ({error}); "
                f"retrying (attempt {attempt + 1}/{max_attempts}) in {delay:g}s.",
                file=sys.stderr,
                flush=True,
            )
            sleep(delay)
            continue

        if attempt == max_attempts:
            return status
        delay = _retry_delay(
            attempt,
            base_delay=base_delay,
            max_backoff=max_backoff,
            retry_after=retry_after,
            max_retry_after=max_retry_after,
            now=now,
        )
        print(
            f"Maven Central returned HTTP {status} for {url}; "
            f"retrying (attempt {attempt + 1}/{max_attempts}) in {delay:g}s.",
            file=sys.stderr,
            flush=True,
        )
        sleep(delay)


def _publication_files(coordinates, version):
    for path_prefix, artifact, suffixes in coordinates:
        base = f"https://repo.maven.apache.org/maven2/{path_prefix}/{version}"
        for suffix in suffixes:
            name = f"{artifact}-{version}{suffix}"
            yield name, f"{base}/{name}"


def _missing_files(bundle, files, destination, fetch):
    missing = {}
    for name, url in files.items():
        local = bundle / name
        if not local.is_file():
            raise ValueError(f"Verified bundle is missing {name}")
        status = fetch(url, destination)
        if status == 404:
            missing[name] = url
        elif status != 200:
            raise ValueError(f"Maven Central returned HTTP {status} for {name}")
        elif not filecmp.cmp(local, destination, shallow=False):
            raise ValueError(f"Maven Central {name} differs from the verified bundle")
    return missing


def pending_tasks(bundle, version, fetch):
    """Only absent publications are safe to upload. Never overwrite a partial coordinate."""
    pending = []
    with tempfile.TemporaryDirectory() as temporary:
        destination = Path(temporary) / "download"
        for project, coordinates in PUBLICATIONS:
            files = dict(_publication_files(coordinates, version))
            missing = _missing_files(bundle, files, destination, fetch)
            if len(missing) == len(files):
                pending.append(_MANIFEST.all_artifact_for_module(project).publish_central_task)
            elif missing:
                raise ValueError(
                    f"Maven Central has partial publication for :{project}: missing {', '.join(missing)} (HTTP 404)"
                )
    return pending


def verify_publications(bundle, version, fetch, *, sleep=time.sleep, max_attempts=15):
    """Recheck all files after upload. Only 404s share a bounded propagation wait."""
    if max_attempts < 1:
        raise ValueError(f"max_attempts must be at least 1, got {max_attempts}")
    remaining = {
        name: url for _, coordinates in PUBLICATIONS for name, url in _publication_files(coordinates, version)
    }
    with tempfile.TemporaryDirectory() as temporary:
        destination = Path(temporary) / "download"
        for attempt in range(1, max_attempts + 1):
            remaining = _missing_files(bundle, remaining, destination, fetch)
            if not remaining:
                return
            if attempt == max_attempts:
                raise ValueError(
                    f"Maven Central still missing {', '.join(remaining)} (HTTP 404) after {attempt} attempts"
                )
            delay = _retry_delay(attempt, base_delay=5, max_backoff=60)
            print(
                f"Waiting for {len(remaining)} Maven Central files (HTTP 404). "
                f"Retrying reads in {delay:g}s (attempt {attempt + 1}/{max_attempts}).",
                file=sys.stderr,
                flush=True,
            )
            sleep(delay)


def publication_groups(tasks: list[str]) -> dict[str, list[str]]:
    """Return only trusted manifest tasks for each independent Gradle invocation."""
    build_keys = {".": "root", "examples/compose": "compose"}
    groups = {key: [] for key in build_keys.values()}
    projects = {spec.publish_central_task: spec.build_dir for spec in _MANIFEST.ALL_ARTIFACTS}
    for task in tasks:
        if task not in projects:
            raise ValueError(f"Unknown publication task: {task!r}")
        groups[build_keys[projects[task]]].append(task)
    return groups


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    parser.add_argument("version")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--github-output", action="store_true")
    mode.add_argument(
        "--require-published", action="store_true",
        help="Wait for every Maven file to match the signed bundle without scheduling uploads.",
    )
    args = parser.parse_args(argv)
    try:
        if args.require_published:
            verify_publications(args.bundle, args.version, fetch_file)
            return
        tasks = pending_tasks(args.bundle, args.version, fetch_file)
        if args.github_output:
            for build, selected in publication_groups(tasks).items():
                print(f"{build}_tasks={' '.join(selected)}")
        else:
            print(" ".join(tasks))
    except ValueError as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
