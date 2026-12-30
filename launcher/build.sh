#!/usr/bin/env bash
# ./build.sh   builds out/launcher.apk for the car, and out/launcher.json for the update check.
# Test build, never for the car:  ./build.sh test <public address> <PC address> [versionCode]   builds out/test.apk
#   TEST_CAR=<address> looks for the phone app there, in the test build only.
#   TEST_CA=<file.pem> also trusts that certificate, in the test build only.
set -euo pipefail
# Needs a JDK, Python 3 and the Android SDK. See README.md for the three settings it reads.
stop() { echo "$1" >&2; exit 1; }
[ -n "${ANDROID_SDK_ROOT:-}" ] || stop "Set ANDROID_SDK_ROOT to your Android SDK folder."
[ -n "${LAUNCHER_KEY:-}" ] || stop "Set LAUNCHER_KEY to your signing key file (a Java keystore)."
[ -n "${LAUNCHER_KEY_PASS:-}" ] || stop "Set LAUNCHER_KEY_PASS to the password of that key."
[ -f "$LAUNCHER_KEY" ] || stop "Signing key not found: $LAUNCHER_KEY"
export LAUNCHER_KEY_PASS
KEY=$(realpath "$LAUNCHER_KEY"); SDK=$(realpath "$ANDROID_SDK_ROOT")
command -v cygpath >/dev/null && { KEY=$(cygpath -m "$KEY"); SDK=$(cygpath -m "$SDK"); }
cd "$(dirname "$0")"
BT=$SDK/build-tools/35.0.0; JAR=$SDK/platforms/android-36/android.jar
[ -d "$BT" ] || stop "The SDK has no build-tools 35.0.0."
[ -f "$JAR" ] || stop "The SDK has no platform android-36."
tool() { local t=$1; shift; if [ -f "$BT/$t.exe" ]; then "$BT/$t.exe" "$@"; elif [ -f "$BT/$t.bat" ]; then "$BT/$t.bat" "$@"; else "$BT/$t" "$@"; fi; }
rm -rf out/work; mkdir -p out/work/gen out/work/cls; cp -r src res out/work/
ADDR=out/work/src/crosstour/launcher/Addresses.java; NAME=launcher; EXTRA=()
if [ "${1:-}" = test ]; then
  NAME=test; EXTRA=(--debug-mode); NET=out/work/res/xml/network.xml
  sed -i "s#\"https://[^\"]*\"#\"${2:?public test address missing}\"#; s#http://10.0.0.52:8080/#${3:?PC test address missing}#" "$ADDR"
  sed -i "s#10.0.0.52#$(echo "$3" | sed 's#.*//##; s#[:/].*##')#" "$NET"
  [ -n "${TEST_CAR:-}" ] && sed -i "s#CAR_TEST = null#CAR_TEST = \"$TEST_CAR\"#" "$ADDR"
  if [ -n "${TEST_CA:-}" ]; then mkdir -p out/work/res/raw; cp "$TEST_CA" out/work/res/raw/test_ca.pem
    sed -i 's#</network-security-config>#<debug-overrides><trust-anchors><certificates src="@raw/test_ca"/><certificates src="system"/></trust-anchors></debug-overrides></network-security-config>#' "$NET"; fi
  [ -n "${4:-}" ] && EXTRA+=(--version-code "$4" --version-name "$4" --replace-version)
elif [ $# -gt 0 ]; then echo "Unknown option: $1"; exit 1; fi
rm -f "out/$NAME.apk"
tool aapt2 compile --dir out/work/res -o out/work/res.zip
tool aapt2 link -o out/work/base.apk -I "$JAR" --manifest AndroidManifest.xml --java out/work/gen ${EXTRA[@]+"${EXTRA[@]}"} out/work/res.zip
javac -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR" -cp "$BT/core-lambda-stubs.jar" -d out/work/cls \
  $(find out/work/src out/work/gen -name '*.java')
python -I -c "import shutil;shutil.make_archive('out/work/classes','zip','out/work/cls')"
tool d8 --release --min-api 26 --lib "$JAR" --output out/work out/work/classes.zip
python -I -c "import zipfile;z=zipfile.ZipFile('out/work/base.apk','a',zipfile.ZIP_DEFLATED);z.write('out/work/classes.dex','classes.dex');z.close()"
tool zipalign -f 4 out/work/base.apk out/work/aligned.apk
tool apksigner sign --ks "$KEY" --ks-pass env:LAUNCHER_KEY_PASS --key-pass env:LAUNCHER_KEY_PASS --ks-key-alias "${LAUNCHER_KEY_ALIAS:-k}" --min-sdk-version 26 --v4-signing-enabled false --out "out/$NAME.apk" out/work/aligned.apk
tool apksigner verify --min-sdk-version 26 "out/$NAME.apk"
VC=$(tool aapt2 dump badging "out/$NAME.apk" | sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p")
SHA=$(sha256sum "out/$NAME.apk" | cut -d' ' -f1)
echo "{\"versionCode\": $VC, \"sha256\": \"$SHA\"}" > "out/$NAME.json"
echo "Update addresses:"; grep -o '"https\?://[^"]*",' "$ADDR"
echo "Built $(pwd -W 2>/dev/null || pwd)/out/$NAME.apk"; echo "versionCode $VC  sha256 $SHA"
