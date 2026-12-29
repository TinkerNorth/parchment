# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Shared Gradle runner with jittered Maven Central 429/5xx retries and Android SDK discovery."""

from __future__ import annotations

from collections.abc import Callable, Sequence
import os
from pathlib import Path
import random
import re
import shutil
import subprocess
import sys
import time
import tomllib

_LOCAL_PROPERTIES_SDK_RE = re.compile(r"^\s*sdk\.dir\s*=\s*(.+?)\s*$")
_MAVEN_CENTRAL_URL_RE = re.compile(r"Could not (?:GET|HEAD)\s+'?https://repo\.maven\.apache\.org/maven2/")
_ANY_DOWNLOAD_RE = re.compile(r"Could not (?:GET|HEAD)\s+")
_STATUS_CODE_RE = re.compile(r"Received status code (\d{3}) from server:")
_UNRELATED_FAILURE_RE = re.compile(r"There were failing tests|Compilation failed")


def read_gradle_property(repo_root: Path, key: str) -> str:
    """Read a single key=value entry from <repo_root>/gradle.properties."""
    props = Path(repo_root) / "gradle.properties"
    if not props.is_file():
        raise FileNotFoundError(f"Missing {props}")
    prefix = f"{key}="
    for line in props.read_text(encoding="utf-8").splitlines():
        if line.startswith(prefix):
            return line.split("=", 1)[1].strip()
    raise ValueError(f"{key} not found in {props}")


def read_version_name(repo_root: Path) -> str:
    """Read VERSION_NAME from <repo_root>/gradle.properties."""
    return read_gradle_property(repo_root, "VERSION_NAME")


def read_kotlin_versions(repo_root: Path) -> dict[str, str]:
    """Read the [versions] table from examples/compose/gradle/libs.versions.toml (falling back to root)."""
    compose_catalog = Path(repo_root) / "examples/compose/gradle/libs.versions.toml"
    root_catalog = Path(repo_root) / "gradle/libs.versions.toml"
    catalog = compose_catalog if compose_catalog.is_file() else root_catalog
    return dict(tomllib.loads(catalog.read_text(encoding="utf-8"))["versions"])


def read_sdk_dir_from_local_properties(repo_root: Path | None) -> Path | None:
    if repo_root is None:
        return None
    props = Path(repo_root) / "local.properties"
    if not props.is_file():
        return None
    for line in props.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith(("#", "!")):
            continue
        match = _LOCAL_PROPERTIES_SDK_RE.match(line)
        if match:
            raw = match.group(1).replace("\\:", ":").replace("\\\\", "\\")
            if raw:
                return Path(raw)
    return None


def sdk_roots(repo_root: Path | None = None, *, include_defaults: bool = True) -> tuple[Path, ...]:
    """Return candidate Android SDK root directories in priority order."""
    roots: list[Path] = []
    seen: set[str] = set()
    for env_name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        value = os.environ.get(env_name, "").strip()
        if value and value not in seen:
            seen.add(value)
            roots.append(Path(value))
    local_sdk = read_sdk_dir_from_local_properties(repo_root)
    if local_sdk is not None and str(local_sdk) not in seen:
        seen.add(str(local_sdk))
        roots.append(local_sdk)
    if include_defaults:
        for default in (Path.home() / "Library/Android/sdk", Path.home() / "Android/Sdk"):
            if str(default) not in seen:
                seen.add(str(default))
                roots.append(default)
    return tuple(roots)


def _version_sort_key(path: Path) -> tuple[int, ...]:
    return tuple(int(part) for part in re.findall(r"\d+", path.parent.name))


def _api_sort_key(platform_dir: Path) -> tuple[int, tuple[int, ...], str]:
    suffix = platform_dir.name.removeprefix("android-")
    parts = suffix.split(".")
    if parts and all(part.isdigit() for part in parts):
        return (1, tuple(int(part) for part in parts), platform_dir.name)
    return (0, (), platform_dir.name)


def find_d8(explicit: Path | None = None, *, repo_root: Path | None = None) -> Path | None:
    """Locate the highest-version Android SDK d8 executable."""
    if explicit is not None:
        if not explicit.is_file():
            raise FileNotFoundError(f"Explicit d8 binary not found: {explicit}")
        return explicit
    on_path = shutil.which("d8")
    if on_path:
        return Path(on_path)
    candidates: list[Path] = []
    for root in sdk_roots(repo_root):
        build_tools = root / "build-tools"
        if not build_tools.is_dir():
            continue
        for name in ("d8", "d8.bat"):
            for tool in build_tools.glob(f"*/{name}"):
                if tool.is_file():
                    candidates.append(tool)
    if not candidates:
        return None
    candidates.sort(key=_version_sort_key)
    return candidates[-1]


def find_apkanalyzer(explicit: str | Path | None = None, *, repo_root: Path | None = None) -> str:
    """Locate Android SDK apkanalyzer on PATH or under ANDROID_HOME/ANDROID_SDK_ROOT."""
    if explicit is not None:
        candidate = Path(explicit)
        if not candidate.is_file():
            raise ValueError(f"Explicit apkanalyzer not found: {candidate}")
        return str(candidate)
    analyzer = shutil.which("apkanalyzer")
    if analyzer:
        return analyzer
    for root in sdk_roots(repo_root, include_defaults=False):
        bin_dir = root / "cmdline-tools/latest/bin"
        for name in ("apkanalyzer", "apkanalyzer.bat"):
            candidate = bin_dir / name
            if candidate.is_file():
                return str(candidate)
    raise ValueError(
        "Add the Android SDK cmdline-tools bin directory to PATH or set ANDROID_HOME/ANDROID_SDK_ROOT"
    )


def find_adb(explicit: str | Path | None = None, *, repo_root: Path | None = None) -> str:
    """Locate Android SDK adb on PATH or under platform-tools."""
    if explicit is not None:
        candidate = Path(explicit)
        if not candidate.is_file():
            raise ValueError(f"Explicit adb not found: {candidate}")
        return str(candidate)
    on_path = shutil.which("adb")
    if on_path:
        return on_path
    for root in sdk_roots(repo_root):
        for name in ("adb", "adb.exe"):
            candidate = root / "platform-tools" / name
            if candidate.is_file():
                return str(candidate)
    raise ValueError("Add Android SDK platform-tools to PATH or set ANDROID_HOME/ANDROID_SDK_ROOT")


def find_javap(explicit: str | Path | None = None) -> str:
    """Locate JDK javap under JAVA_HOME or PATH."""
    if explicit is not None:
        candidate = Path(explicit)
        if not candidate.is_file():
            raise ValueError(f"Explicit javap not found: {candidate}")
        return str(candidate)
    java_home = os.environ.get("JAVA_HOME", "").strip()
    if java_home:
        for name in ("javap", "javap.exe"):
            candidate = Path(java_home) / "bin" / name
            if candidate.is_file():
                return str(candidate)
    found = shutil.which("javap")
    if found:
        return found
    return "javap"


def find_javac(explicit: str | Path | None = None) -> str:
    """Locate JDK javac under JAVA_HOME or PATH."""
    if explicit is not None:
        candidate = Path(explicit)
        if not candidate.is_file():
            raise ValueError(f"javac executable not found at {candidate}")
        return str(candidate)
    java_home = os.environ.get("JAVA_HOME", "").strip()
    if java_home:
        for name in ("javac", "javac.exe"):
            candidate = Path(java_home) / "bin" / name
            if candidate.is_file():
                return str(candidate)
    found = shutil.which("javac")
    if not found:
        raise ValueError("javac not found in JAVA_HOME or PATH")
    return found


def find_android_jar(repo_root: Path | None = None) -> Path | None:
    """Locate the highest-API android.jar from configured Android SDK roots."""
    for root in sdk_roots(repo_root, include_defaults=False):
        platforms_dir = root / "platforms"
        if not platforms_dir.is_dir():
            continue
        jars = [
            (platform_dir, platform_dir / "android.jar")
            for platform_dir in platforms_dir.iterdir()
            if platform_dir.is_dir()
            and platform_dir.name.startswith("android-")
            and (platform_dir / "android.jar").is_file()
        ]
        if jars:
            jars.sort(key=lambda item: _api_sort_key(item[0]))
            return jars[-1][1]
    return None


def is_maven_central_retryable_failure(output: str) -> bool:
    """Return True iff Gradle failed solely due to Maven Central HTTP 429 or 5xx responses."""
    in_failure = False
    failure_blocks = 0
    awaiting_maven_status = False
    saw_retryable = False
    saw_unrelated = False

    for line in output.splitlines():
        if line.startswith("* What went wrong:"):
            in_failure = True
            failure_blocks += 1
            continue
        if line.startswith("* Try:"):
            in_failure = False
            continue
        if not in_failure:
            continue
        if _UNRELATED_FAILURE_RE.search(line):
            saw_unrelated = True
            continue
        if _ANY_DOWNLOAD_RE.search(line):
            if awaiting_maven_status:
                saw_unrelated = True
            if _MAVEN_CENTRAL_URL_RE.search(line):
                awaiting_maven_status = True
            else:
                awaiting_maven_status = False
                saw_unrelated = True
            continue
        status_match = _STATUS_CODE_RE.search(line)
        if status_match is not None:
            code = int(status_match.group(1))
            if awaiting_maven_status and (code == 429 or 500 <= code < 600):
                saw_retryable = True
            else:
                saw_unrelated = True
            awaiting_maven_status = False

    return saw_retryable and failure_blocks == 1 and not awaiting_maven_status and not saw_unrelated


def jittered_backoff_seconds(
    attempt: int,
    *,
    base_delay: float = 15.0,
    max_delay: float = 90.0,
    jitter_ratio: float = 0.25,
    rng: random.Random | None = None,
) -> float:
    """Compute bounded exponential backoff with symmetric jitter for retry attempt >= 1."""
    if attempt < 1:
        raise ValueError(f"attempt must be >= 1, got {attempt}")
    raw = min(float(base_delay) * (2 ** (attempt - 1)), float(max_delay))
    if jitter_ratio <= 0.0:
        return raw
    generator = rng if rng is not None else random
    spread = raw * float(jitter_ratio)
    return max(0.0, raw + generator.uniform(-spread, spread))


def run_gradle(
    repo_root: Path,
    project_dir: Path,
    tasks: Sequence[str],
    *,
    offline: bool = False,
    capture_output: bool = False,
    no_configuration_cache: bool = True,
    extra_flags: Sequence[str] = (),
    max_attempts: int = 3,
    base_delay: float = 15.0,
    max_delay: float = 90.0,
    jitter_ratio: float = 0.25,
    sleep: Callable[[float], None] = time.sleep,
    rng: random.Random | None = None,
) -> subprocess.CompletedProcess[str]:
    """Run ./gradlew on project_dir with jittered retry on Maven Central 429/5xx responses."""
    if max_attempts < 1:
        raise ValueError(f"max_attempts must be >= 1, got {max_attempts}")
    gradlew = Path(repo_root) / "gradlew"
    cmd: list[str] = [str(gradlew), "--console=plain"]
    if no_configuration_cache:
        cmd.append("--no-configuration-cache")
    cmd.extend(["-p", str(project_dir)])
    if offline:
        cmd.append("--offline")
    cmd.extend(extra_flags)
    cmd.extend(tasks)

    for attempt in range(1, max_attempts + 1):
        completed = subprocess.run(
            cmd,
            cwd=repo_root,
            capture_output=True,
            text=True,
        )
        if not capture_output:
            if completed.stdout:
                sys.stdout.write(completed.stdout)
                sys.stdout.flush()
            if completed.stderr:
                sys.stderr.write(completed.stderr)
                sys.stderr.flush()
        if completed.returncode == 0:
            return completed

        combined = f"{completed.stdout}\n{completed.stderr}"
        can_retry = (
            attempt < max_attempts
            and completed.returncode < 128
            and is_maven_central_retryable_failure(combined)
        )
        if not can_retry:
            raise subprocess.CalledProcessError(
                completed.returncode,
                cmd,
                output=completed.stdout,
                stderr=completed.stderr,
            )

        delay = jittered_backoff_seconds(
            attempt,
            base_delay=base_delay,
            max_delay=max_delay,
            jitter_ratio=jitter_ratio,
            rng=rng,
        )
        print(
            f"Maven Central transient HTTP 429/5xx interrupted Gradle; "
            f"retrying (attempt {attempt + 1}/{max_attempts}) in {delay:.1f}s.",
            file=sys.stderr,
            flush=True,
        )
        sleep(delay)

    raise AssertionError("Unreachable retry loop exit")
