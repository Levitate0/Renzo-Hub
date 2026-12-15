#!/usr/bin/env bash
# Builds RenzoHub-Setup.exe from this Linux host (HANDOFF_renzo-hub_desktop-exe.md §7):
#   1. uber JAR with the WINDOWS Skiko natives (-PhubDesktopOs=windows)
#   2. a Windows JRE image, cross-linked with the local jlink against a
#      Windows JDK's jmods (downloaded once, cached)
#   3. an NSIS launcher exe + NSIS installer
#   4. Authenticode signing with osslsigncode (hub-codesign.pfx)
#
# Environment:
#   SIGN_DIR  folder holding hub-codesign.pfx and hub-codesign-password.txt.
#             Required, unless ALLOW_UNSIGNED=1 is set for a local test build.
#   VERSION   installer version string  (default: versionName in app/build.gradle.kts)
#   WORK      scratch/cache dir         (default <repo>/build/windows-exe)
#   OUT_DIR   where RenzoHub-Setup.exe lands (default <repo>/build/out)
set -euo pipefail

HUB="$(cd "$(dirname "$0")/.." && pwd)"
VERSION="${VERSION:-$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$HUB/app/build.gradle.kts" | head -1)}"
[ -n "$VERSION" ] || { echo "VERSION unset and no versionName found in app/build.gradle.kts"; exit 1; }
# Per-checkout, not a fixed /tmp path another local user could pre-create.
WORK="${WORK:-$HUB/build/windows-exe}"
OUT_DIR="${OUT_DIR:-$HUB/build/out}"
SIGN_DIR="${SIGN_DIR:-}"
ALLOW_UNSIGNED="${ALLOW_UNSIGNED:-}"
# Fail before the long build, not after it: an unsigned installer must be asked for.
if [ -z "$SIGN_DIR" ] && [ "$ALLOW_UNSIGNED" != 1 ]; then
  echo "SIGN_DIR is not set. Point it at the signing folder, or set ALLOW_UNSIGNED=1 for an unsigned test build."
  exit 1
fi
# The JRE bundled into a signed installer: an exact Temurin build, pinned by
# Adoptium's published sha256 (not "latest", which changes under the script).
JDK_VER="21.0.13+9"
JDK_ZIP_URL="https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13%2B9/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13_9.zip"
JDK_SHA256="a4dbaa05fca4bd89d84584e58c459bd732efebb1722af80ab13c6516832004f9"
ICON="$HUB/hub-desktop/windows/renzohub.ico"
# libvlc for the built-in anime player (VlcRuntime finds <app>/vlc), from
# VideoLAN's own embedding package, which they publish as LGPL-2.1-or-later:
# the release binaries minus the plugins that wrap GPL libraries (x264,
# postproc, libdvdnav, libmad, faad2, the Qt GUI). NOT the vlc-*-win64.zip —
# that is the GPL application build. Pinned by the nupkg's sha256.
VLC_VER="3.0.24"
VLC_NUPKG_URL="https://api.nuget.org/v3-flatcontainer/videolan.libvlc.windows/$VLC_VER/videolan.libvlc.windows.$VLC_VER.nupkg"
VLC_SHA256="3da3f37ee2b2b10e5c788d830a3b513658c36521ea1b0f966ed86eb69f41ef3c"

# The Windows jmods are Java 21 (class 65) — a 17 jlink can't read them, and
# which JDK is first on PATH varies by shell. Pin to a 21 jlink explicitly.
if [ -x /opt/jdk21/bin/jlink ]; then
  JLINK=/opt/jdk21/bin/jlink
else
  JLINK=jlink
fi

# Downloads are re-verified against their pinned sha256 on every run, cached
# or not, and always unpacked fresh from the verified file.
fetch() { # url sha256 file
  if ! echo "$2  $3" | sha256sum -c --quiet - >/dev/null 2>&1; then
    curl -sfL -o "$3" "$1"
    echo "$2  $3" | sha256sum -c --quiet - || { echo "checksum mismatch: $3"; exit 1; }
  fi
}

echo "── 1/5 uber jar (windows natives)"
(cd "$HUB" && ./gradlew -q :hub-desktop:packageUberJarForCurrentOS -PhubDesktopOs=windows)
JAR="$(ls "$HUB"/hub-desktop/build/compose/jars/*.jar | head -1)"
# NOT `grep -q`: with pipefail, -q's early exit SIGPIPEs unzip and fails the
# pipeline even on a match.
unzip -l "$JAR" | grep skiko-windows-x64.dll > /dev/null || { echo "jar lacks Windows natives"; exit 1; }

echo "── 2/5 windows JRE image"
mkdir -p "$WORK"
fetch "$JDK_ZIP_URL" "$JDK_SHA256" "$WORK/win-jdk.zip"
rm -rf "$WORK/win-jdk" "$WORK"/jdk-*
(cd "$WORK" && unzip -q win-jdk.zip && mv jdk-* win-jdk)
tr -d '\r' < "$WORK/win-jdk/release" | grep -qxF "JAVA_RUNTIME_VERSION=\"$JDK_VER-LTS\"" || { echo "Windows JDK is not $JDK_VER"; exit 1; }  # the file has CRLF endings
rm -rf "$WORK/jre"
"$JLINK" --module-path "$WORK/win-jdk/jmods" \
      --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.accessibility \
      --output "$WORK/jre" --no-header-files --no-man-pages --compress zip-6

echo "── 3/5 staging + launcher exe"
rm -rf "$WORK/stage"
mkdir -p "$WORK/stage"
cp "$JAR" "$WORK/stage/RenzoHub.jar"
# What the in-app updater compares: a release with a different JRE or libVLC
# needs the full installer, anything else only patches RenzoHub.jar.
echo "jdk$JDK_VER;vlc$VLC_VER" > "$WORK/stage/runtime.txt"
cp -r "$WORK/jre" "$WORK/stage/jre"
# A javaw.exe copy branded Renzo Hub, so Task Manager doesn't list the app as
# "OpenJDK Platform binary". resedit edits PE resources in plain JS; both
# packages pinned (exact versions, not ranges).
RESEDIT="$WORK/resedit"
if [ ! -d "$RESEDIT/node_modules/resedit" ]; then
  mkdir -p "$RESEDIT" && echo '{"private":true}' > "$RESEDIT/package.json"
  (cd "$RESEDIT" && npm install --no-audit --no-fund --silent --save-exact resedit@3.0.2 pe-library@2.0.1)
fi
cp "$HUB/hub-desktop/windows/brand-javaw.mjs" "$RESEDIT/"
node "$RESEDIT/brand-javaw.mjs" "$WORK/stage/jre/bin/javaw.exe" "$WORK/stage/jre/bin/RenzoHub.exe" "$ICON"
# libvlc + plugins. Pruned of what an embedded player never loads (scripting,
# streaming/mux output, visualisations, discovery) and of the four plugins the
# package still carries under a GPL label; the guard below then refuses to
# ship ANY plugin whose embedded licence string says GPL.
VLC_PKG="$WORK/libvlc-$VLC_VER"
fetch "$VLC_NUPKG_URL" "$VLC_SHA256" "$WORK/libvlc.nupkg"
rm -rf "$VLC_PKG"
mkdir -p "$VLC_PKG" && unzip -q "$WORK/libvlc.nupkg" 'build/x64/*' -d "$VLC_PKG"
mkdir -p "$WORK/stage/vlc"
cp -p "$VLC_PKG/build/x64/libvlc.dll" "$VLC_PKG/build/x64/libvlccore.dll" "$WORK/stage/vlc/"
cp -rp "$VLC_PKG/build/x64/plugins" "$WORK/stage/vlc/plugins"
(cd "$WORK/stage/vlc/plugins" && rm -rf lua services_discovery stream_out access_output mux visualization video_splitter \
  && rm -f codec/libx26410b_plugin.dll audio_filter/libheadphone_channel_mixer_plugin.dll \
     audio_filter/libdolby_surround_decoder_plugin.dll)
GPL_PLUGINS="$(grep -rla 'GNU General Public License, version 2 or later' "$WORK/stage/vlc/plugins" || true)"
[ -z "$GPL_PLUGINS" ] || { echo "GPL-licensed libvlc plugins would ship:"; echo "$GPL_PLUGINS"; exit 1; }
cp "$HUB/hub-desktop/windows/libvlc-LGPL-2.1.txt" "$WORK/stage/vlc/COPYING.LIB.txt"
cat > "$WORK/stage/vlc/NOTICE.txt" <<NOTICE
Renzo Hub's built-in video player uses libVLC $VLC_VER by VideoLAN,
licensed under the GNU Lesser General Public License, version 2.1 or later
(COPYING.LIB.txt). These are VideoLAN's unmodified binaries, from their
VideoLAN.LibVLC.Windows package. Source code:
https://download.videolan.org/pub/videolan/vlc/$VLC_VER/vlc-$VLC_VER.tar.xz
You may replace the files in this folder with your own build of libVLC.
NOTICE
makensis -DOUTDIR="$WORK/stage" -DICON="$ICON" "$HUB/hub-desktop/windows/renzohub-launcher.nsi" >/dev/null

echo "── 4/5 signing the launcher, building + signing the installer"
# The Hub's own identity (CN=Levitate Media), generated 2026-08-14 — the old
# codesign.pfx signs as "Renzo Shiori", which is the app this exe replaces.
# Signing material is never in the repo: point SIGN_DIR at it (checked at the top).
if [ -n "$SIGN_DIR" ]; then
  PFX="$SIGN_DIR/hub-codesign.pfx"
  [ -r "$PFX" ] && [ -r "$SIGN_DIR/hub-codesign-password.txt" ] \
    || { echo "SIGN_DIR is set but hub-codesign.pfx / hub-codesign-password.txt are not readable there"; exit 1; }
  # The password reaches osslsigncode through -readpass, never argv (which
  # any local user can read from the process list). A private copy without
  # the trailing newline keeps the exact value `$(cat …)` used to pass.
  PASS_FILE="$(umask 077 && mktemp)"
  trap 'rm -f "$PASS_FILE"' EXIT
  printf '%s' "$(cat "$SIGN_DIR/hub-codesign-password.txt")" > "$PASS_FILE"
  sign() {
    osslsigncode sign -pkcs12 "$PFX" -readpass "$PASS_FILE" \
      -n "Renzo Hub" -i "https://github.com/Levitate0/Renzo-Hub" -t http://timestamp.digicert.com \
      -in "$1" -out "$1.signed" && mv "$1.signed" "$1"
  }
else
  echo "   ALLOW_UNSIGNED=1 — skipping Authenticode signing (the exe will be UNSIGNED)."
  sign() { :; }
fi
sign "$WORK/stage/RenzoHub.exe"
sign "$WORK/stage/jre/bin/RenzoHub.exe"
mkdir -p "$OUT_DIR"
makensis -DVERSION="$VERSION" -DSRC="$WORK/stage" -DICON="$ICON" \
  -DOUTFILE="$WORK/RenzoHub-Setup.exe" \
  "$HUB/hub-desktop/windows/renzohub-installer.nsi" >/dev/null
sign "$WORK/RenzoHub-Setup.exe"

echo "── 5/5 export"
cp "$WORK/RenzoHub-Setup.exe" "$OUT_DIR/RenzoHub-Setup.exe"
# Published too: in-app updates fetch the changed entries from it by range.
cp "$WORK/stage/RenzoHub.jar" "$WORK/stage/runtime.txt" "$OUT_DIR/"
(cd "$OUT_DIR" && sha256sum RenzoHub-Setup.exe > RenzoHub-Setup.exe.sha256)
ls -la "$OUT_DIR/RenzoHub-Setup.exe"
echo "done: $OUT_DIR/RenzoHub-Setup.exe"
