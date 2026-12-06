#!/usr/bin/env bash
#
# Builds dist/outage-map-<version>.apk from source, end to end, without Gradle:
#   1. refreshes the service list from web/lib/services.ts (only when web/ and bun
#      are available; otherwise the committed assets/services.json is used)
#   2. compiles resources (aapt2) and Kotlin (kotlinc), converts to dex (d8)
#   3. aligns and signs the APK, then verifies it
#
# Needs: a JDK 17+, the Kotlin compiler (kotlinc 2.0+), python3, and Android build
# tools (aapt2, d8, zipalign, apksigner) with platform 34. With an Android SDK
# installed, ANDROID_HOME is enough; the script finds the rest. bun is optional.
#
# Signing: uses android/keystore/. If the key is missing the build stops, because a
# new key cannot sign updates over the installed app. For a first build, run with
# ALLOW_NEW_KEY=1 to create one.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WEB="$ROOT/web"
MAIN="$ROOT/android/app/src/main"
OUT="$ROOT/build"
DIST="$ROOT/dist"
KEYSTORE_DIR="$ROOT/android/keystore"

PACKAGE="com.outagemap.app"
MIN_SDK=26
TARGET_SDK=34

step() { printf '\n\033[1m==> %s\033[0m\n' "$*"; }
fail() { printf '\033[31merror:\033[0m %s\n' "$*" >&2; exit 1; }

# ---------- Tools ----------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  for d in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    [ -d "$d" ] && SDK="$d" && break
  done
  SDK="${SDK:-$HOME/Android/Sdk}"
fi
if [ -d "$SDK/build-tools" ]; then
  BT="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
  [ -n "$BT" ] && PATH="$BT:$PATH"
fi
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-$TARGET_SDK/android.jar}"
[ -f "$ANDROID_JAR" ] || fail "android.jar for API $TARGET_SDK not found. Set ANDROID_HOME or ANDROID_JAR."
for tool in javac keytool aapt2 d8 zipalign apksigner python3; do
  command -v "$tool" >/dev/null || fail "$tool is not on PATH"
done
KOTLINC="${KOTLINC:-$(command -v kotlinc || true)}"
[ -n "$KOTLINC" ] || fail "kotlinc is not on PATH. Install the Kotlin compiler (e.g. sdk install kotlin) or set KOTLINC."
KOTLIN_HOME="${KOTLIN_HOME:-$(cd "$(dirname "$(readlink -f "$KOTLINC")")/.." && pwd)}"
STDLIB="$KOTLIN_HOME/lib/kotlin-stdlib.jar"
[ -f "$STDLIB" ] || fail "kotlin-stdlib.jar not found in $KOTLIN_HOME/lib. Set KOTLIN_HOME."

INFO="$MAIN/java/com/outagemap/app/BuildInfo.kt"
VERSION_CODE="$(sed -n 's/.*VERSION_CODE = \([0-9][0-9]*\).*/\1/p' "$INFO")"
VERSION_NAME="$(sed -n 's/.*VERSION_NAME = "\([^"]*\)".*/\1/p' "$INFO")"
[ -n "$VERSION_CODE" ] && [ -n "$VERSION_NAME" ] || fail "could not read the version from BuildInfo.kt"
echo "Outage Map $VERSION_NAME ($VERSION_CODE), min SDK $MIN_SDK, target SDK $TARGET_SDK, $("$KOTLINC" -version 2>&1 | tail -1)"

rm -rf "$OUT"
mkdir -p "$OUT" "$DIST"

# ---------- 1. Service list ----------
step "Service list"
if command -v bun >/dev/null && [ -d "$WEB" ]; then
  [ -d "$WEB/node_modules" ] || (cd "$WEB" && bun install --frozen-lockfile)
  (cd "$WEB" && bun scripts/export-services.ts "$MAIN/assets/services.json")
else
  echo "web/ or bun not found: using the committed android/app/src/main/assets/services.json"
fi
[ -f "$MAIN/assets/services.json" ] || fail "android/app/src/main/assets/services.json is missing"

# ---------- 2. Resources ----------
step "Compiling resources"
aapt2 compile --dir "$MAIN/res" -o "$OUT/res.zip"
sed "s#<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">#<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"$PACKAGE\">#" \
  "$MAIN/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
grep -q "package=\"$PACKAGE\"" "$OUT/AndroidManifest.xml" || fail "could not set the package in the manifest"
mkdir -p "$OUT/gen"
aapt2 link -o "$OUT/base.apk" -I "$ANDROID_JAR" --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -A "$MAIN/assets" --java "$OUT/gen" --auto-add-overlay "$OUT/res.zip"

# ---------- 3. Kotlin ----------
step "Compiling Kotlin"
mkdir -p "$OUT/classes"
javac -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -encoding UTF-8 -nowarn -Xlint:-options \
  -d "$OUT/classes" "$OUT/gen/com/outagemap/app/R.java"
find "$MAIN/java" -name '*.kt' > "$OUT/sources.txt"
"$KOTLINC" -no-reflect -no-jdk -jvm-target 1.8 -cp "$ANDROID_JAR:$OUT/classes" -d "$OUT/classes" @"$OUT/sources.txt"

step "Converting to dex"
mkdir -p "$OUT/dex"
d8 --release --min-api "$MIN_SDK" --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$STDLIB"
[ -f "$OUT/dex/classes.dex" ] || fail "no classes.dex produced"

# ---------- 4. Package and sign ----------
step "Packaging and signing"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
python3 - "$OUT/unsigned.apk" "$OUT/dex" <<'PY'
import glob, os, sys, zipfile
with zipfile.ZipFile(sys.argv[1], "a", zipfile.ZIP_DEFLATED) as z:
    for dex in sorted(glob.glob(os.path.join(sys.argv[2], "classes*.dex"))):
        z.write(dex, os.path.basename(dex))
PY
zipalign -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KS="$KEYSTORE_DIR/outagemap-release.jks"
KS_PROPS="$KEYSTORE_DIR/keystore.properties"
if [ ! -f "$KS" ] || [ ! -f "$KS_PROPS" ]; then
  if [ "${ALLOW_NEW_KEY:-}" != "1" ]; then
    fail "no signing key in $KEYSTORE_DIR. A new key cannot sign updates over the installed app, so this build refuses to create one. Restore the backup, or run ALLOW_NEW_KEY=1 $0 for a first build."
  fi
  echo "No signing key yet: creating $KS (back it up privately)"
  mkdir -p "$KEYSTORE_DIR"
  chmod 700 "$KEYSTORE_DIR"
  PASS="$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')"
  keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias outagemap -keyalg RSA -keysize 4096 \
    -validity 10000 -dname "CN=Outage Map, O=Outage Map" -storepass "$PASS" -keypass "$PASS" >/dev/null
  printf 'storeFile=outagemap-release.jks\nstorePassword=%s\nkeyAlias=outagemap\nkeyPassword=%s\n' "$PASS" "$PASS" > "$KS_PROPS"
fi
chmod 600 "$KS" "$KS_PROPS"
STORE_PASS="$(sed -n 's/^storePassword=//p' "$KS_PROPS")"
KEY_ALIAS="$(sed -n 's/^keyAlias=//p' "$KS_PROPS")"
[ -n "$STORE_PASS" ] && [ -n "$KEY_ALIAS" ] || fail "could not read storePassword/keyAlias from $KS_PROPS"
APK="$DIST/outage-map-$VERSION_NAME.apk"
apksigner sign --ks "$KS" --ks-key-alias "$KEY_ALIAS" --ks-pass "pass:$STORE_PASS" --key-pass "pass:$STORE_PASS" \
  --out "$APK" "$OUT/aligned.apk"
rm -f "$APK.idsig"

# ---------- 5. Verify ----------
step "Verifying"
apksigner verify --verbose "$APK" | grep -E '^Verified using|^Verifies'
zipalign -c -p 4 "$APK" && echo "Alignment: OK"
python3 - "$APK" <<'PY'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
names = set(z.namelist())
for required in ["classes.dex", "AndroidManifest.xml", "resources.arsc", "assets/services.json"]:
    if required not in names:
        sys.exit(f"{required} missing from the APK")
if z.getinfo("resources.arsc").compress_type != zipfile.ZIP_STORED:
    sys.exit("resources.arsc must be stored uncompressed for target SDK 30+")
dex = sorted(n for n in names if n.startswith("classes") and n.endswith(".dex"))
print(f"Contents: {', '.join(dex)}, services.json; resources.arsc stored uncompressed")
PY
aapt2 dump badging "$APK" | grep -E "^package:|sdkVersion|targetSdkVersion|uses-permission:|^application-label:"

echo
echo "APK: $APK ($(du -h "$APK" | cut -f1))"
