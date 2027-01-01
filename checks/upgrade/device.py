"""Run one standalone upgrade probe on an explicitly selected Android test device."""

import argparse
import contextlib
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile


PHASES = (
    "control-2.4.0",
    "binary-2.4.0",
    "control-3.0.0",
    "binary-3.0.0",
    "control-3.1.0",
    "binary-3.1.0",
    "source",
)


def surfaces(with_adpf):
    return ("core", "bridge", "adpf") if with_adpf else ("core", "bridge")


def phase_surfaces(phase):
    return surfaces(phase in ("control-3.1.0", "binary-3.1.0", "source"))


def _adb_path():
    adb = shutil.which("adb")
    if adb:
        return adb
    sdk = os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]
    return str(Path(sdk) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb"))


def passed(output):
    lines = output.splitlines()
    return ("INSTRUMENTATION_RESULT: upgrade=passed" in lines
            and "INSTRUMENTATION_CODE: -1" in lines
            and "INSTRUMENTATION_FAILED" not in output)


def prepare_device(serial, sdk):
    adb = _adb_path()
    keyguard_step = (
        ["shell", "wm", "dismiss-keyguard"]
        if sdk >= 26
        else ["shell", "input", "keyevent", "KEYCODE_MENU"]
    )
    steps = (
        ["shell", "input", "keyevent", "KEYCODE_WAKEUP"],
        keyguard_step,
        ["shell", "svc", "power", "stayon", "true"],
    )
    for step in steps:
        result = subprocess.run(
            [adb, "-s", serial, *step],
            check=False,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=30,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
        )
        label = " ".join(step)
        if result.returncode == 0:
            print(f"Prepared {serial} (API {sdk}): {label}", flush=True)
        else:
            detail = (result.stdout or "").strip()
            suffix = f" [{detail}]" if detail else ""
            print(
                f"Ignored non-zero exit ({result.returncode}) preparing {serial} (API {sdk}): "
                f"{label}{suffix}",
                flush=True,
            )


_THREADTIME_PREFIX = (
    r"(?:\d{4}-)?\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d+\s+\d+\s+\d+\s+"
)
CRASH_LOG_FATAL_RE = re.compile(rf"^(?:{_THREADTIME_PREFIX}F\s+|F/)")
CRASH_LOG_TAG_RE = re.compile(
    rf"^(?:{_THREADTIME_PREFIX}(?:"
    r"[VDIWEF]\s+(?:DEBUG|debuggerd(?:64)?|AndroidRuntime|TestRunner|"
    r"UpgradeInstrumentation|tombstoned|crash_dump(?:32|64)?|System\.err)\b|"
    r"[WEF]\s+(?:libc|art|dex2oat|ActivityManager)\b"
    r")|"
    r"[VDIWEF]/(?:DEBUG|debuggerd(?:64)?|AndroidRuntime|TestRunner|"
    r"UpgradeInstrumentation|tombstoned|crash_dump(?:32|64)?|System\.err)\b|"
    r"[WEF]/(?:libc|art|dex2oat|ActivityManager)\b)"
)
CRASH_LOG_MARKERS = (
    "*** *** ***",
    "Fatal signal",
    "FATAL EXCEPTION",
    "Abort message",
    "backtrace:",
    "SIGSEGV",
    "SIGABRT",
    "SIGBUS",
    "SIGFPE",
    "SIGILL",
    "Native crash",
    "art/runtime",
    "FORTIFY",
    "JNI DETECTED ERROR",
    "Runtime aborting",
    "Check failed",
    "ANR in",
    "test.parchment.runner",
)


def _clear_logcat(adb, serial):
    with contextlib.suppress(OSError, subprocess.SubprocessError):
        subprocess.run(
            [adb, "-s", serial, "logcat", "-c"],
            check=False,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=15,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
        )


def _is_crash_log_line(line):
    return (
        bool(CRASH_LOG_FATAL_RE.search(line))
        or bool(CRASH_LOG_TAG_RE.search(line))
        or any(marker in line for marker in CRASH_LOG_MARKERS)
    )


def _extract_crash_logcat(raw_output, max_lines=120, fallback_lines=60):
    lines = [line for line in raw_output.splitlines() if line.strip()]
    if not lines:
        return ""
    matched = [line for line in lines if _is_crash_log_line(line)]
    selected = matched[-max_lines:] if matched else lines[-fallback_lines:]
    return "\n".join(selected)


def _capture_crash_logcat(adb, serial, max_lines=120, fallback_lines=60):
    try:
        result = subprocess.run(
            [adb, "-s", serial, "logcat", "-d", "-v", "threadtime"],
            check=False,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=15,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
        )
    except (OSError, subprocess.SubprocessError) as exc:
        return f"<logcat unavailable: {exc}>"
    if result.returncode != 0:
        detail = (result.stdout or "").strip()
        suffix = f": {detail}" if detail else ""
        return f"<logcat exited {result.returncode}{suffix}>"
    return _extract_crash_logcat(result.stdout or "", max_lines=max_lines, fallback_lines=fallback_lines)


def verify(serial, apk, surface, expected_api=None):
    adb = _adb_path()

    def run(*args):
        result = subprocess.run([adb, "-s", serial, *args], check=True, text=True,
                                encoding="utf-8", errors="replace",
                                timeout=120, stdout=subprocess.PIPE)
        return result.stdout.strip()

    package = "test.parchment.runner." + surface
    installed = run("shell", "pm", "list", "packages", package)
    if "package:" + package in installed.splitlines():
        raise RuntimeError(f"{package} already installed on {serial}, refusing to replace it")
    api = run("shell", "getprop", "ro.build.version.sdk")
    if not re.fullmatch(r"[0-9]+", api):
        raise RuntimeError(f"Could not determine Android SDK for {serial}")
    if expected_api is not None and int(api) != expected_api:
        raise RuntimeError(f"Expected API {expected_api} on {serial}, got {api}")
    result = run("install", "--no-streaming", apk)
    if "Success" not in result.splitlines():
        raise RuntimeError(f"Install failed on {serial}: {result}")
    try:
        name = package + "/test.parchment.runner.UpgradeInstrumentation"
        _clear_logcat(adb, serial)
        try:
            output = run("shell", "am", "instrument", "-w", name)
        except subprocess.SubprocessError as exc:
            logcat = _capture_crash_logcat(adb, serial)
            message = f"Probe failed on {serial}, API {api}: {exc}"
            if logcat:
                message = f"{message}\n--- device logcat ---\n{logcat}"
            raise RuntimeError(message) from exc
        if not passed(output):
            logcat = _capture_crash_logcat(adb, serial)
            message = f"Probe failed on {serial}, API {api}: {output}"
            if logcat:
                message = f"{message}\n--- device logcat ---\n{logcat}"
            raise RuntimeError(message)
    finally:
        run("uninstall", package)
    print(f"Android {api} passed {apk.name}", flush=True)
    return int(api)


def resolve_avd_base(avd):
    raw = str(avd).strip()
    if not raw:
        raise ValueError("AVD name or path must not be blank")
    separators = {os.sep, "/"}
    if os.altsep:
        separators.add(os.altsep)
    if any(sep in raw for sep in separators):
        return Path(raw)
    avd_home = os.environ.get("ANDROID_AVD_HOME", "").strip()
    if avd_home:
        return Path(avd_home) / raw
    emulator_home = os.environ.get("ANDROID_EMULATOR_HOME", "").strip()
    if emulator_home:
        return Path(emulator_home) / "avd" / raw
    user_home = os.environ.get("ANDROID_USER_HOME", "").strip()
    if user_home:
        return Path(user_home) / "avd" / raw
    sdk_home = os.environ.get("ANDROID_SDK_HOME", "").strip()
    if sdk_home:
        return Path(sdk_home) / ".android" / "avd" / raw
    return Path.home() / ".android" / "avd" / raw


def _parse_megabytes(raw):
    match = re.fullmatch(r"([0-9]+)\s*(?:([kmgKMG])[bB]?|([bB]))?", raw.strip())
    if not match:
        return None
    value = int(match.group(1))
    if match.group(3):
        return value // (1024 * 1024)
    unit = (match.group(2) or "m").lower()
    if unit == "g":
        return value * 1024
    if unit == "k":
        return value // 1024
    return value


def _match_ini_key(line, key):
    stripped = line.lstrip()
    if not stripped or stripped.startswith(("#", ";")):
        return None
    lhs, sep, rhs = line.partition("=")
    if sep and lhs.strip() == key:
        return rhs.strip()
    return None


def _ini_values(lines, key):
    values = []
    for line in lines:
        matched = _match_ini_key(line, key)
        if matched is not None:
            values.append(matched)
    return values


def _get_ini_value(lines, key):
    values = _ini_values(lines, key)
    return values[-1] if values else None


def _set_ini_key(lines, key, value):
    updated = []
    replaced = False
    for line in lines:
        if _match_ini_key(line, key) is not None:
            if not replaced:
                updated.append(f"{key}={value}")
                replaced = True
        else:
            updated.append(line)
    if not replaced:
        updated.append(f"{key}={value}")
    return updated


def _write_text_atomic(path, text):
    tmp_path = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="w",
            encoding="utf-8",
            dir=path.parent,
            prefix=f".{path.name}.",
            suffix=".tmp",
            delete=False,
        ) as handle:
            tmp_path = Path(handle.name)
            handle.write(text)
            handle.flush()
        os.replace(tmp_path, path)
    except BaseException:
        if tmp_path is not None and tmp_path.exists():
            tmp_path.unlink()
        raise


def prepare_avd(avd, image, min_ram_mb=0, min_heap_mb=0):
    if not isinstance(image, str) or not re.fullmatch(r"[0-9]+(?:\.[0-9]+)?", image):
        raise ValueError(f"Invalid Android image version: {image!r}")
    if min_ram_mb < 0:
        raise ValueError(f"min_ram_mb must be non-negative: {min_ram_mb}")
    if min_heap_mb < 0:
        raise ValueError(f"min_heap_mb must be non-negative: {min_heap_mb}")

    avd_base = resolve_avd_base(avd)
    ini_path = avd_base.parent / f"{avd_base.name}.ini"
    config_path = avd_base.parent / f"{avd_base.name}.avd" / "config.ini"
    if not ini_path.is_file():
        raise FileNotFoundError(f"Missing AVD ini file: {ini_path}")
    if not config_path.is_file():
        raise FileNotFoundError(f"Missing AVD config.ini file: {config_path}")

    expected_target = f"android-{image}"
    valid_targets = {expected_target}
    if image.endswith(".0"):
        valid_targets.add(f"android-{image[:-2]}")

    ini_lines = ini_path.read_text(encoding="utf-8").splitlines()
    ini_targets = _ini_values(ini_lines, "target")
    if not ini_targets or ini_targets[-1] not in valid_targets:
        ini_lines = _set_ini_key(ini_lines, "target", expected_target)
        _write_text_atomic(ini_path, "\n".join(ini_lines) + "\n")
    elif len(ini_targets) > 1:
        ini_lines = _set_ini_key(ini_lines, "target", ini_targets[-1])
        _write_text_atomic(ini_path, "\n".join(ini_lines) + "\n")

    config_lines = config_path.read_text(encoding="utf-8").splitlines()
    config_changed = False
    config_targets = _ini_values(config_lines, "target")
    if config_targets:
        if config_targets[-1] not in valid_targets:
            config_lines = _set_ini_key(config_lines, "target", expected_target)
            config_changed = True
        elif len(config_targets) > 1:
            config_lines = _set_ini_key(config_lines, "target", config_targets[-1])
            config_changed = True
    if min_ram_mb > 0:
        ram_values = _ini_values(config_lines, "hw.ramSize")
        parsed_ram = _parse_megabytes(ram_values[-1]) if ram_values else None
        if parsed_ram is None or parsed_ram < min_ram_mb:
            config_lines = _set_ini_key(config_lines, "hw.ramSize", min_ram_mb)
            config_changed = True
        elif len(ram_values) > 1:
            config_lines = _set_ini_key(config_lines, "hw.ramSize", ram_values[-1])
            config_changed = True
    if min_heap_mb > 0:
        heap_values = _ini_values(config_lines, "vm.heapSize")
        parsed_heap = _parse_megabytes(heap_values[-1]) if heap_values else None
        if parsed_heap is None or parsed_heap < min_heap_mb:
            config_lines = _set_ini_key(config_lines, "vm.heapSize", min_heap_mb)
            config_changed = True
        elif len(heap_values) > 1:
            config_lines = _set_ini_key(config_lines, "vm.heapSize", heap_values[-1])
            config_changed = True
    if config_changed:
        _write_text_atomic(config_path, "\n".join(config_lines) + "\n")

    summary_keys = (
        "target",
        "hw.ramSize",
        "vm.heapSize",
        "hw.lcd.width",
        "hw.lcd.height",
        "hw.lcd.density",
        "image.sysdir.1",
    )
    print(f"Prepared AVD {ini_path}: target={_get_ini_value(ini_lines, 'target')}", flush=True)
    for key in summary_keys:
        value = _get_ini_value(config_lines, key)
        if value is not None:
            print(f"  {key}={value}", flush=True)


def check_bundle(directory, serial, sdk):
    results = json.loads((directory / "results.json").read_text(encoding="utf-8"))
    if not isinstance(results, dict) or set(results.keys()) != set(PHASES):
        got = sorted(results) if isinstance(results, dict) else type(results).__name__
        raise ValueError(
            f"Unexpected phases in {directory / 'results.json'}: expected {list(PHASES)}, got {got}"
        )
    prepare_device(serial, sdk)
    for phase in PHASES:
        for surface in phase_surfaces(phase):
            for variant in ("Debug", "Release"):
                key = surface + variant
                apk = directory / f"{phase}-{key}.apk"
                sha = hashlib.sha256(apk.read_bytes()).hexdigest()
                if sha != results[phase][key]["sha256"]:
                    raise ValueError(f"Unexpected digest for {apk}")
                verify(serial, apk, surface, sdk)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", nargs="?", type=Path)
    parser.add_argument("--serial")
    parser.add_argument("--api", type=int)
    parser.add_argument("--prepare-avd", help="Normalize an AVD name or base path before boot")
    parser.add_argument("--image", help="Expected Android SDK image suffix (e.g. 35 or 37.0)")
    parser.add_argument("--min-ram-mb", type=int, default=0)
    parser.add_argument("--min-heap-mb", type=int, default=0)
    args = parser.parse_args(argv)
    if args.prepare_avd is not None:
        if not args.prepare_avd.strip():
            parser.error("--prepare-avd must not be blank")
        if not args.image:
            parser.error("--image is required with --prepare-avd")
        if not re.fullmatch(r"[0-9]+(?:\.[0-9]+)?", args.image):
            parser.error(f"invalid --image value: {args.image!r}")
        if args.min_ram_mb < 0:
            parser.error("--min-ram-mb must be non-negative")
        if args.min_heap_mb < 0:
            parser.error("--min-heap-mb must be non-negative")
        prepare_avd(args.prepare_avd, args.image, args.min_ram_mb, args.min_heap_mb)
        return
    if args.directory is None or not args.serial or args.api is None:
        parser.error("directory, --serial, and --api are required unless --prepare-avd is given")
    check_bundle(args.directory, args.serial, args.api)


if __name__ == "__main__":
    main()
