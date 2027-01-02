"""Fail-safe PR change classification and required status gate validation for Android CI."""

import os
from pathlib import Path
import re
import subprocess
import sys


SHA_RE = re.compile(r"[0-9a-f]{40}")
SHARD_COUNT = 6
VALID_SCOPES = frozenset({"android", "host-only", "docs-only"})
PLAIN_FILE_META = re.compile(
    rb":(?:100644 100644 [0-9a-f]+ [0-9a-f]+ M|"
    rb"000000 100644 [0-9a-f]+ [0-9a-f]+ A|"
    rb"100644 000000 [0-9a-f]+ [0-9a-f]+ D)"
)
WEBSITE_TEST_FILE = re.compile(r"website/tests/[\w.-]+\.(?:test|spec|smoke)\.mjs")

EXACT_DOCS_ONLY_PATHS = frozenset(
    {
        "README.md",
        "CHANGELOG.md",
        "CONTRIBUTING.md",
        "SECURITY.md",
        "CODE_OF_CONDUCT.md",
        "THIRD_PARTY.md",
        "LICENSE",
        ".github/FUNDING.yml",
        ".github/pull_request_template.md",
        "website/README.md",
        "website/capture/README.md",
    }
)

EXACT_HOST_ONLY_PATHS = frozenset(
    {
        "ruff.toml",
        ".github/dependabot.yml",
        "lint/src/main/resources/META-INF/services/com.android.tools.lint.client.api.IssueRegistry",
    }
)

EXCLUDED_HOST_ONLY_PATHS = frozenset(
    {
        "scripts/ci_scope.py",
        "scripts/android_reports.py",
        "scripts/android-gates.sh",
        "scripts/stage-release.sh",
        "scripts/gradle-with-maven-retry.sh",
        "scripts/recover-emulator-launcher.sh",
        "scripts/record-input-windows.sh",
        "scripts/check_showcase_launch.py",
        "scripts/check_showcase_apk.py",
        "scripts/verify_process_death.py",
        "scripts/parchment_verify/__init__.py",
        "scripts/parchment_verify/source_lex.py",
    }
)

ISSUE_TEMPLATE_EXTENSIONS = frozenset({".md", ".yml"})
DOCS_EXTENSIONS = frozenset({".md", ".png", ".webp", ".svg", ".jpg", ".jpeg", ".gif"})
WEBSITE_SRC_EXTENSIONS = frozenset(
    {".astro", ".css", ".js", ".mjs", ".json", ".md", ".svg", ".webp", ".png", ".woff2", ".txt"}
)
WEBSITE_PUBLIC_EXTENSIONS = frozenset(
    {".svg", ".webp", ".png", ".mp4", ".gif", ".jpg", ".jpeg", ".ico", ".txt", ".json"}
)
JVM_HOST_SOURCE_EXTENSIONS = frozenset({".java", ".kt", ".xml"})
HOST_SCRIPT_EXTENSIONS = frozenset({".py", ".json"})
CHECKS_CI_EXTENSIONS = frozenset({".txt", ".toml", ".json", ".md"})


def git(*args):
    return subprocess.check_output(["git", *args], timeout=30)


def _is_safe_relative_path(path):
    if not path or path.startswith("/") or "\\" in path:
        return False
    if any(ord(ch) < 32 or ord(ch) == 127 for ch in path):
        return False
    parts = path.split("/")
    return all(part and part not in {".", ".."} for part in parts)


def is_docs_only_path(path):
    if not _is_safe_relative_path(path):
        return False
    if path in EXACT_DOCS_ONLY_PATHS:
        return True
    suffix = Path(path).suffix.lower()
    if path.startswith(".github/ISSUE_TEMPLATE/"):
        return suffix in ISSUE_TEMPLATE_EXTENSIONS
    if path.startswith("docs/"):
        return suffix in DOCS_EXTENSIONS
    if path.startswith("website/src/"):
        return suffix in WEBSITE_SRC_EXTENSIONS
    if path.startswith("website/public/"):
        return suffix in WEBSITE_PUBLIC_EXTENSIONS
    return bool(WEBSITE_TEST_FILE.fullmatch(path))


def is_host_only_path(path):
    if not _is_safe_relative_path(path):
        return False
    if is_docs_only_path(path):
        return True
    if path in EXCLUDED_HOST_ONLY_PATHS:
        return False
    if path in EXACT_HOST_ONLY_PATHS:
        return True
    suffix = Path(path).suffix.lower()
    if path.startswith(("layout-compiler/src/", "lint/src/")):
        return suffix in JVM_HOST_SOURCE_EXTENSIONS
    if path.startswith("scripts/"):
        return suffix in HOST_SCRIPT_EXTENSIONS
    if path.startswith("checks/ci/"):
        return suffix in CHECKS_CI_EXTENSIONS
    return False


def scope_flags(scope):
    if scope == "docs-only":
        return "false", "false"
    if scope == "host-only":
        return "true", "false"
    return "true", "true"


def classify_diff_records(raw):
    fields = raw.split(b"\0")
    if len(fields) < 3 or len(fields) % 2 != 1 or fields[-1]:
        return "android"
    all_docs_only = True
    for index in range(0, len(fields) - 1, 2):
        meta = fields[index]
        raw_path = fields[index + 1]
        if not PLAIN_FILE_META.fullmatch(meta):
            return "android"
        try:
            path = raw_path.decode("utf-8")
        except UnicodeDecodeError:
            return "android"
        if not is_docs_only_path(path):
            all_docs_only = False
            if not is_host_only_path(path):
                return "android"
    return "docs-only" if all_docs_only else "host-only"


def classify_scope(event, merge, base, head):
    if event != "pull_request" or not all(SHA_RE.fullmatch(sha) for sha in (merge, base, head)):
        return "android"
    try:
        parents = git("rev-list", "--parents", "-1", "HEAD").split()
        if parents != [sha.encode() for sha in (merge, base, head)]:
            return "android"
        raw = git(
            "diff",
            "--raw",
            "-z",
            "--no-renames",
            "--no-ext-diff",
            "--ignore-submodules=none",
            base,
            merge,
            "--",
        )
    except (OSError, subprocess.SubprocessError) as error:
        print(f"Cannot verify the comparison, running all checks. {error}", file=sys.stderr)
        return "android"
    return classify_diff_records(raw)


def check_build_gate(event, classification, scope, run_android, run_emulators=None):
    if event != "pull_request":
        raise ValueError("Only pull requests qualify for the docs-only build fast path")
    if (
        classification != "success"
        or scope != "docs-only"
        or run_android != "false"
        or (run_emulators is not None and run_emulators != "false")
    ):
        raise ValueError(
            f"Invalid docs-only build state: classification={classification}, "
            f"scope={scope}, run_android={run_android}, run_emulators={run_emulators}"
        )


def check_scope(event, classification, scope, run_android, run_emulators):
    if classification != "success" or scope not in VALID_SCOPES:
        raise ValueError("Change classification did not finish successfully")
    expected_run_android, expected_run_emulators = scope_flags(scope)
    if run_android != expected_run_android:
        raise ValueError(f"Mismatched run_android={run_android} for scope={scope}")
    if run_emulators != expected_run_emulators:
        raise ValueError(f"Mismatched run_emulators={run_emulators} for scope={scope}")
    if scope != "android" and event != "pull_request":
        raise ValueError(f"Only pull requests qualify for the {scope} exception")


def check_host_results(event, classification, scope, run_android, run_emulators, results):
    check_scope(event, classification, scope, run_android, run_emulators)
    android_build = scope != "docs-only"
    for job in ("HOST_CORE", "HOST_COMPOSE", "COVERAGE_GATE"):
        expected = "success" if android_build else "skipped"
        result = results.get(job)
        if result != expected:
            raise ValueError(f"Expected {job}={expected} for {event} scope={scope}, got {result}")


def check_build_results(event, classification, scope, run_android, run_emulators, results):
    check_scope(event, classification, scope, run_android, run_emulators)
    android_build = scope != "docs-only"
    rehearsal = event == "pull_request" and android_build
    required = {
        "HOST_BUILD": True,
        "CONSUMERS": android_build,
        "STAGE": rehearsal,
        "REHEARSAL": rehearsal,
        "INVENTORY": rehearsal,
    }
    for job, applicable in required.items():
        expected = "success" if applicable else "skipped"
        result = results.get(job)
        if result != expected:
            raise ValueError(f"Expected {job}={expected} for {event} scope={scope}, got {result}")


def check_instrumented_gate(event, classification, scope, run_android, run_emulators, devices):
    check_scope(event, classification, scope, run_android, run_emulators)
    expected_devices = "success" if scope == "android" else "skipped"
    if devices != expected_devices:
        raise ValueError(f"Unexpected emulator result {devices} for scope={scope}")


def check_root_markdown_hygiene(root):
    for path in sorted(Path(root).glob("*.md")):
        if not path.is_file():
            continue
        text = path.read_text(encoding="utf-8")
        if text and not text.endswith("\n"):
            raise ValueError(f"{path.name} must end with a newline")
        for line_number, line in enumerate(text.split("\n"), start=1):
            if line != line.rstrip():
                raise ValueError(f"{path.name}:{line_number} contains trailing whitespace")


def main(argv=None):
    args = sys.argv[1:] if argv is None else argv
    event = os.environ["GITHUB_EVENT_NAME"]
    if args == ["classify"]:
        scope = classify_scope(
            event,
            os.getenv("GITHUB_SHA", ""),
            os.getenv("BASE_SHA", ""),
            os.getenv("HEAD_SHA", ""),
        )
        run_android, run_emulators = scope_flags(scope)
        print(f"scope={scope}")
        print(f"run_android={run_android}")
        print(f"run_emulators={run_emulators}")
    elif args == ["check-build"]:
        check_build_gate(
            event,
            os.environ["CLASSIFICATION"],
            os.environ["SCOPE"],
            os.environ["RUN_ANDROID"],
            os.getenv("RUN_EMULATORS"),
        )
        check_root_markdown_hygiene(Path.cwd())
    elif args == ["check-host"]:
        check_host_results(
            event,
            os.environ["CLASSIFICATION"],
            os.environ["SCOPE"],
            os.environ["RUN_ANDROID"],
            os.environ["RUN_EMULATORS"],
            os.environ,
        )
    elif args == ["check-results"]:
        check_build_results(
            event,
            os.environ["CLASSIFICATION"],
            os.environ["SCOPE"],
            os.environ["RUN_ANDROID"],
            os.environ["RUN_EMULATORS"],
            os.environ,
        )
    elif args in (["check"], ["check-instrumented"]):
        check_instrumented_gate(
            event,
            os.environ["CLASSIFICATION"],
            os.environ["SCOPE"],
            os.environ["RUN_ANDROID"],
            os.environ["RUN_EMULATORS"],
            os.environ["DEVICES"],
        )
        if os.environ["SCOPE"] == "android":
            # An empty artifact-ids input would download every artifact in the run.
            ids = [os.getenv(f"SHARD_{index}", "") for index in range(SHARD_COUNT)]
            if len(set(ids)) != SHARD_COUNT or not all(re.fullmatch(r"[1-9][0-9]*", value) for value in ids):
                raise ValueError(f"Expected {SHARD_COUNT} distinct shard artifact IDs")
    else:
        sys.exit("Usage: ci_scope.py classify|check-build|check-host|check-results|check-instrumented")


if __name__ == "__main__":
    main()
