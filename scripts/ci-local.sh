#!/usr/bin/env bash
# The local Android and security gates. By default, instrumented tests only target a
# connected Android emulator (emulator-\d+ with ro.kernel.qemu=1) so a plugged-in phone
# or Android TV is never targeted silently. Pass --allow-physical-device to opt into
# physical hardware, or --no-instrumented for the host gates alone.
set -euo pipefail
cd "$(dirname "$0")/.."

instrumented=auto
allow_missing=false
allow_physical=false
skipped=()
for arg in "$@"; do
  case "$arg" in
    --with-instrumented) instrumented=yes ;;
    --no-instrumented) instrumented=no ;;
    --allow-missing) allow_missing=true ;;
    --allow-physical-device) allow_physical=true ;;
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

is_verified_emulator() {
  local adb_bin="$1"
  local serial="$2"
  [[ "$serial" =~ ^emulator-[0-9]+$ ]] || return 1
  local qemu
  qemu="$("$adb_bin" -s "$serial" shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r\n')"
  [ "$qemu" = "1" ]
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
  else
    connected=()
    while IFS= read -r serial; do
      [ -n "$serial" ] && connected+=("$serial")
    done < <("$adb" devices | awk '$2 == "device" { print $1 }')

    selected=""
    if [ -n "${ANDROID_SERIAL:-}" ]; then
      found=false
      for serial in "${connected[@]+"${connected[@]}"}"; do
        if [ "$serial" = "$ANDROID_SERIAL" ]; then
          found=true
          break
        fi
      done
      if [ "$found" = false ]; then
        if [ "$instrumented" = yes ]; then
          echo "ANDROID_SERIAL=$ANDROID_SERIAL is not an online adb device." >&2
          exit 1
        fi
        echo "Instrumented tests skipped because ANDROID_SERIAL=$ANDROID_SERIAL is not connected."
      elif [ "$allow_physical" = false ] && ! is_verified_emulator "$adb" "$ANDROID_SERIAL"; then
        echo "Refusing to target non-emulator ANDROID_SERIAL=$ANDROID_SERIAL without --allow-physical-device." >&2
        exit 1
      else
        selected="$ANDROID_SERIAL"
      fi
    else
      for serial in "${connected[@]+"${connected[@]}"}"; do
        if is_verified_emulator "$adb" "$serial"; then
          selected="$serial"
          break
        fi
      done
      if [ -z "$selected" ] && [ "$allow_physical" = true ] && [ "${#connected[@]}" -gt 0 ]; then
        selected="${connected[0]}"
      fi
      if [ -z "$selected" ]; then
        if [ "$instrumented" = yes ]; then
          if [ "${#connected[@]}" -gt 0 ]; then
            echo "--with-instrumented refused physical device(s) (${connected[*]}); start an emulator or pass --allow-physical-device." >&2
          else
            echo "--with-instrumented requires a connected emulator (or --allow-physical-device with hardware)." >&2
          fi
          exit 1
        elif [ "${#connected[@]}" -gt 0 ]; then
          echo "Instrumented tests skipped: only physical device(s) connected (${connected[*]}); pass --allow-physical-device to opt in."
        else
          echo "Instrumented tests skipped because no emulator is connected."
        fi
      fi
    fi

    if [ -n "$selected" ]; then
      ANDROID_SERIAL="$selected" scripts/android-gates.sh instrumented
    fi
  fi
fi
if [ "${#skipped[@]}" -gt 0 ]; then
  printf 'Skipped gate: %s\n' "${skipped[@]}"
else
  echo "All requested gates passed."
fi
