#!/usr/bin/env bash
set -euo pipefail
apk="$(realpath "${1:?Gunakan: scripts/verify-apk.sh app-debug.apk}")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Atur ANDROID_HOME atau ANDROID_SDK_ROOT}}"
tools="$sdk/build-tools/36.0.0"

"$tools/zipalign" -c -P 16 4 "$apk"
"$tools/apksigner" verify --verbose --print-certs "$apk"
badging="$("$tools/aapt" dump badging "$apk")"
grep -E '^(package:|sdkVersion:|targetSdkVersion:|native-code:)' <<< "$badging"
grep -F "package: name='id.kinzametis.autoscroll' versionCode='1' versionName='1.0.0'" <<< "$badging" >/dev/null
grep -Fx "sdkVersion:'26'" <<< "$badging" >/dev/null
grep -Fx "targetSdkVersion:'36'" <<< "$badging" >/dev/null
if grep -q "uses-permission.*android.permission.INTERNET" <<< "$badging"; then
  echo "APK mencantumkan izin INTERNET" >&2
  exit 1
fi
python3 - "$apk" <<'PY'
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

expected = {"arm64-v8a", "x86_64"}
with zipfile.ZipFile(sys.argv[1]) as apk, tempfile.TemporaryDirectory() as directory:
    native = [name for name in apk.namelist() if name.startswith("lib/") and name.endswith(".so")]
    if {name.split("/")[1] for name in native} != expected:
        raise SystemExit(f"ABI tidak sesuai: {native}")
    for name in native:
        path = Path(directory, Path(name).name)
        path.write_bytes(apk.read(name))
        headers = subprocess.check_output(["readelf", "-lW", path], text=True)
        alignments = [int(line.split()[-1], 16) for line in headers.splitlines()
                      if line.lstrip().startswith("LOAD ")]
        if not alignments or any(value < 16384 for value in alignments):
            raise SystemExit(f"ELF gagal alignment 16 KB: {name}")
        print(f"ELF 16 KB: {name}")
PY
sha256sum "$apk"
