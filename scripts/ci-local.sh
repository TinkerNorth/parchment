#!/usr/bin/env bash
# The local Android and security gates. An attached emulator or device also runs the
# instrumented suite. Use --no-instrumented for the host gates alone.
set -euo pipefail
cd "$(dirname "$0")/.."

instrumented=auto
allow_missing=false
skipped=()
for arg in "$@"; do
  case "$arg" in
    --with-instrumented) instrumented=yes ;;
    --no-instrumented) instrumented=no ;;
    --allow-missing) allow_missing=true ;;
    *) echo "Unknown option: $arg" >&2; exit 2 ;;
  esac
done

missing() {
  if [ "$allow_missing" = false ]; then
    echo "$1 is missing. Install it or use --allow-missing." >&2
    exit 1
  fi
  echo "Skipping $2 ($1 is missing)." >&2
  skipped+=("$2")
}

sh scripts/check-action-pins.sh
if python3 -c 'import tomllib, yaml' 2>/dev/null; then
  python3 scripts/security-allowlist.py check
  if command -v "${OSV_SCANNER:-osv-scanner}" >/dev/null; then
    bash scripts/osv-scan.sh -- .
  else
    missing osv-scanner "dependency vulnerability scan"
  fi
else
  missing "Python 3.11+ with PyYAML" "allowlist and dependency vulnerability scans"
fi
if command -v gitleaks >/dev/null; then
  gitleaks git --config=.gitleaks.toml --redact --exit-code=1 .
else
  missing gitleaks "secret scan"
fi

scripts/android-gates.sh build
scripts/stage-release.sh
if [ "$instrumented" != no ]; then
  adb="$(command -v adb || true)"
  if [ -z "$adb" ]; then
    for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "${LOCALAPPDATA:-}/Android/Sdk"; do
      for tool in adb adb.exe; do
        if [ -x "$sdk/platform-tools/$tool" ]; then adb="$sdk/platform-tools/$tool"; break 2; fi
      done
    done
  fi
  if [ -z "$adb" ]; then
    missing adb "instrumented tests"
  elif "$adb" devices | awk '$2 == "device" { found = 1 } END { exit !found }'; then
    scripts/android-gates.sh instrumented
  elif [ "$instrumented" = yes ]; then
    echo "--with-instrumented requires a connected device or emulator." >&2
    exit 1
  else
    echo "Instrumented tests skipped because no device is connected."
  fi
fi
if [ "${#skipped[@]}" -gt 0 ]; then
  printf 'Skipped gate: %s\n' "${skipped[@]}"
else
  echo "All requested gates passed."
fi
