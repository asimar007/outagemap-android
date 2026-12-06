#!/usr/bin/env bash
#
# Builds dist/outage-map-<version>.apk from source, end to end, without Gradle:
#   1. refreshes the service list from web/lib/services.ts (when bun is installed)
#   2. compiles resources (aapt2) and Kotlin (kotlinc), converts to dex (d8)
#   3. aligns and signs the APK, then verifies it
#
# Needs: a JDK 17+, the Kotlin compiler (kotlinc 2.0+), and Android build tools
# (aapt2, d8 or dx, zipalign, apksigner) with platform 34. With an Android SDK installed,
# ANDROID_HOME is enough; the script finds the rest. bun is optional.
# Debian and Ubuntu package the build tools without d8 (apt install aapt zipalign apksigner
# dalvik-exchange); the script then dexes with dx, which needs no lambda desugaring because
# the Kotlin is compiled with class-based lambdas.
set -euo pipefail

# Runs from the repository's scripts/ folder or from android/scripts/.
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
if [ -d "$SCRIPT_DIR/../app/src/main" ]; then
  ANDROID_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
  ROOT="$(cd "$ANDROID_DIR/.." && pwd)"
else
  ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
  ANDROID_DIR="$ROOT/android"
fi
WEB="$ROOT/web"
MAIN="$ANDROID_DIR/app/src/main"
OUT="$ROOT/build"
DIST="$ROOT/dist"
KEYSTORE_DIR="$ANDROID_DIR/keystore"

PACKAGE="com.outagemap.app"
MIN_SDK=26
TARGET_SDK=34

step() { printf '\n\033[1m==> %s\033[0m\n' "$*"; }
fail() { printf '\033[31merror:\033[0m %s\n' "$*" >&2; exit 1; }

# ---------- Tools ----------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
if [ -d "$SDK/build-tools" ]; then
  BT="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
  [ -n "$BT" ] && PATH="$BT:$PATH"
fi
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-$TARGET_SDK/android.jar}"
[ -f "$ANDROID_JAR" ] || fail "android.jar for API $TARGET_SDK not found. Set ANDROID_HOME or ANDROID_JAR."
for tool in javac keytool aapt2 zipalign apksigner python3; do
  command -v "$tool" >/dev/null || fail "$tool is not on PATH"
done
if command -v d8 >/dev/null; then
  DEXER=d8
elif command -v dx >/dev/null; then
  DEXER=dx
elif command -v dalvik-exchange >/dev/null; then
  DEXER=dalvik-exchange
else
  fail "neither d8 nor dx is on PATH"
fi
KOTLINC="${KOTLINC:-$(command -v kotlinc || true)}"
[ -n "$KOTLINC" ] || fail "kotlinc is not on PATH. Install the Kotlin compiler (e.g. sdk install kotlin) or set KOTLINC."
KOTLIN_HOME="${KOTLIN_HOME:-$(cd "$(dirname "$(readlink -f "$KOTLINC")")/.." && pwd)}"
STDLIB="$KOTLIN_HOME/lib/kotlin-stdlib.jar"
[ -f "$STDLIB" ] || fail "kotlin-stdlib.jar not found in $KOTLIN_HOME/lib. Set KOTLIN_HOME."

INFO="$MAIN/java/com/outagemap/app/BuildInfo.kt"
VERSION_CODE="$(sed -n 's/.*VERSION_CODE = \([0-9][0-9]*\).*/\1/p' "$INFO")"
VERSION_NAME="$(sed -n 's/.*VERSION_NAME = "\([^"]*\)".*/\1/p' "$INFO")"
[ -n "$VERSION_CODE" ] && [ -n "$VERSION_NAME" ] || fail "could not read the version from BuildInfo.kt"
echo "Outage Map $VERSION_NAME ($VERSION_CODE), min SDK $MIN_SDK, target SDK $TARGET_SDK, $("$KOTLINC" -version 2>&1 | tail -1), dex: $DEXER"

rm -rf "$OUT"
mkdir -p "$OUT" "$DIST"

# ---------- 1. Service list ----------
step "Service list"
if command -v bun >/dev/null && [ -d "$WEB" ]; then
  [ -d "$WEB/node_modules" ] || (cd "$WEB" && bun install --frozen-lockfile)
  (cd "$WEB" && bun scripts/export-services.ts "$MAIN/assets/services.json")
else
  echo "bun or web/ not found: using the committed android/app/src/main/assets/services.json"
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
# Class-based lambdas and SAM conversions: no invokedynamic, so the bytecode needs no desugaring.
"$KOTLINC" -no-reflect -no-jdk -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class \
  -cp "$ANDROID_JAR:$OUT/classes" -d "$OUT/classes" @"$OUT/sources.txt"

step "Converting to dex"
mkdir -p "$OUT/dex"
if [ "$DEXER" = d8 ]; then
  d8 --release --min-api "$MIN_SDK" --lib "$ANDROID_JAR" --output "$OUT/dex" \
    $(find "$OUT/classes" -name '*.class') "$STDLIB"
else
  # dx doesn't desugar: prove no app code can reach bytecode that would need it (invokedynamic),
  # and leave out the standard library's Java 9 module descriptor, which Android never reads.
  mkdir -p "$OUT/stdlib"
  (cd "$OUT/stdlib" && unzip -q -o "$STDLIB" -x 'META-INF/*')
  python3 "$SCRIPT_DIR/dex_safety.py" "$OUT/classes" "$OUT/stdlib" com/outagemap/
  "$DEXER" --dex --min-sdk-version="$MIN_SDK" --output="$OUT/dex/classes.dex" "$OUT/classes" "$OUT/stdlib"
fi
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
if [ ! -f "$KS" ]; then
  echo "No signing key yet: creating $KS"
  mkdir -p "$KEYSTORE_DIR"
  PASS="$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')"
  keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias outagemap -keyalg RSA -keysize 4096 \
    -validity 10000 -dname "CN=Outage Map, O=Outage Map" -storepass "$PASS" -keypass "$PASS" >/dev/null
  printf 'storeFile=outagemap-release.jks\nstorePassword=%s\nkeyAlias=outagemap\nkeyPassword=%s\n' "$PASS" "$PASS" > "$KS_PROPS"
fi
STORE_PASS="$(sed -n 's/^storePassword=//p' "$KS_PROPS")"
KEY_ALIAS="$(sed -n 's/^keyAlias=//p' "$KS_PROPS")"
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
