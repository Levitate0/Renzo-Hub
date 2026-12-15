#!/usr/bin/env bash
# Writes $OUT_DIR/hub-update.json, the file the in-app updater reads from the
# latest release (core/.../update/HubUpdates.kt). Run after the APK and EXE
# are in OUT_DIR; upload it with RenzoHub.apk, RenzoHub-Setup.exe and
# RenzoHub.jar.
#   tools/hub-update-manifest.sh <release-notes.md>
set -euo pipefail
HUB="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="${OUT_DIR:-$HUB/build/out}"
NOTES="${1:?release notes file}"
CODE="$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' "$HUB/app/build.gradle.kts" | head -1)"
NAME="$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$HUB/app/build.gradle.kts" | head -1)"
python3 - "$OUT_DIR" "$CODE" "$NAME" "$NOTES" <<'PY'
import hashlib, json, os, sys
out, code, name, notes = sys.argv[1:]
def asset(f):
    p = os.path.join(out, f)
    h = hashlib.sha256()
    with open(p, 'rb') as fh:
        for b in iter(lambda: fh.read(1 << 20), b''): h.update(b)
    return {"name": f, "sha256": h.hexdigest(), "size": os.path.getsize(p)}
m = {
    "versionCode": int(code), "versionName": name,
    "notes": open(notes).read().strip(),
    "runtime": open(os.path.join(out, "runtime.txt")).read().strip(),
    "apk": asset("RenzoHub.apk"), "jar": asset("RenzoHub.jar"), "setup": asset("RenzoHub-Setup.exe"),
}
json.dump(m, open(os.path.join(out, "hub-update.json"), "w"), indent=1)
print("hub-update.json:", name, code)
PY
