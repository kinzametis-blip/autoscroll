#!/usr/bin/env bash
set -euo pipefail

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$RUNNER_TEMP/android-sdk}}"
manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$manager" ]]; then
  manager="$(find "$sdk/cmdline-tools" -type f -name sdkmanager 2>/dev/null | sort -V | tail -1 || true)"
fi

if [[ ! -x "$manager" ]]; then
  temporary="$(mktemp -d)"
  trap 'rm -rf "$temporary"' EXIT
  archive="$temporary/commandline.zip"
  curl --fail --location --silent --show-error --retry 3 --max-time 180 \
    https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip -o "$archive"
  printf '%s  %s\n' c71a5ad028f8cd0ed744b0876beb0007f93d082a7ba3e215685bb2b6420da9d3 "$archive" | sha256sum -c
  unzip -q "$archive" -d "$temporary"
  mkdir -p "$sdk/cmdline-tools"
  mv "$temporary/cmdline-tools" "$sdk/cmdline-tools/17093898"
  manager="$sdk/cmdline-tools/17093898/bin/sdkmanager"
fi

if [[ ! -f "$sdk/licenses/android-sdk-license" ]]; then
  # sdkmanager exits after the final prompt, which can close yes's pipe.
  (set +o pipefail; yes | "$manager" --sdk_root="$sdk" --licenses > /dev/null)
fi
"$manager" --sdk_root="$sdk" --install "$@"
if [[ -n "${GITHUB_ENV:-}" ]]; then
  printf 'ANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' "$sdk" "$sdk" >> "$GITHUB_ENV"
  printf '%s\n' "$(dirname "$manager")" "$sdk/platform-tools" "$sdk/emulator" >> "$GITHUB_PATH"
fi
