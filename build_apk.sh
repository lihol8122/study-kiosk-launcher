#!/usr/bin/env bash
set -euo pipefail

# StudyKioskLauncher CLI APK Build Script (FR-05, SECURITY-09, SECURITY-12)
# Usage:
#   SIGNING_STORE_PASS=... SIGNING_KEY_PASS=... ./build_apk.sh
#   or place variables in signing/signing.env (gitignored)
#   or pass --dev-debug for a disposable local debug keystore.

DEV_DEBUG=0
for arg in "$@"; do
  if [ "$arg" = "--dev-debug" ]; then
    DEV_DEBUG=1
  fi
done

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
SIGNING_ENV="$ROOT_DIR/signing/signing.env"
if [ -f "$SIGNING_ENV" ]; then
  # shellcheck disable=SC1090
  source "$SIGNING_ENV"
fi

SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS_VERSION="${ANDROID_BUILD_TOOLS:-35.0.0}"
BUILD_TOOLS="$SDK_DIR/build-tools/$BUILD_TOOLS_VERSION"
PLATFORM_JAR="$SDK_DIR/platforms/android-34/android.jar"

VERSION_CODE="${APP_VERSION_CODE:-1}"
VERSION_NAME="${APP_VERSION_NAME:-1.0.0}"
KEY_ALIAS="${SIGNING_KEY_ALIAS:-kiosklauncher}"
KEYSTORE="${SIGNING_KEYSTORE:-$ROOT_DIR/signing/kiosklauncher.keystore}"

# Fail-closed signing credential check (SECURITY-09, SECURITY-12)
if [ "$DEV_DEBUG" -eq 1 ]; then
  KEYSTORE="$ROOT_DIR/build_direct/dev-debug.keystore"
  SIGNING_STORE_PASS="${SIGNING_STORE_PASS:-devdebugpass}"
  SIGNING_KEY_PASS="${SIGNING_KEY_PASS:-$SIGNING_STORE_PASS}"
  KEY_ALIAS="devdebug"
else
  if [ -z "${SIGNING_STORE_PASS:-}" ] || [ -z "${SIGNING_KEY_PASS:-}" ]; then
    echo "ERROR: SIGNING_STORE_PASS and SIGNING_KEY_PASS must be set (via env or signing/signing.env)." >&2
    echo "       For local debug builds only, pass --dev-debug." >&2
    exit 1
  fi
fi

# Validate optional server URL override is HTTPS (SECURITY-01)
if [ -n "${APP_SERVER_URL:-}" ]; then
  case "$APP_SERVER_URL" in
    https://*) ;;
    *)
      echo "ERROR: APP_SERVER_URL must start with https://" >&2
      exit 1
      ;;
  esac
fi

APP_MAIN="$ROOT_DIR/app/src/main"
BUILD_DIR="$ROOT_DIR/build_direct"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
DEX_DIR="$BUILD_DIR/dex"
RES_DIR="$BUILD_DIR/res_compiled"
OUT_DIR="$ROOT_DIR/dist"
STAGED_RES="$BUILD_DIR/res_staged"

rm -rf "$BUILD_DIR" "$OUT_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$DEX_DIR" "$RES_DIR" "$OUT_DIR" "$STAGED_RES"
cp -R "$APP_MAIN/res/." "$STAGED_RES/"

if [ -n "${APP_SERVER_URL:-}" ]; then
  sed -i.bak "s|<string name=\"default_server_url\">.*</string>|<string name=\"default_server_url\">${APP_SERVER_URL}</string>|" "$STAGED_RES/values/strings.xml"
  rm -f "$STAGED_RES/values/strings.xml.bak"
fi

echo "[1/6] Compiling resources with aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$STAGED_RES" -o "$RES_DIR/resources.zip"

echo "[2/6] Linking resources and generating R.java..."
"$BUILD_TOOLS/aapt2" link \
  -o "$BUILD_DIR/unsigned.apk" \
  -I "$PLATFORM_JAR" \
  --manifest "$APP_MAIN/AndroidManifest.xml" \
  --java "$GEN_DIR" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  "$RES_DIR/resources.zip"

echo "[3/6] Compiling Java sources..."
find "$APP_MAIN/java" "$GEN_DIR" -name "*.java" > "$BUILD_DIR/sources.list"
javac \
  --release 8 \
  -encoding UTF-8 \
  -classpath "$PLATFORM_JAR" \
  -d "$OBJ_DIR" \
  @"$BUILD_DIR/sources.list"

echo "[4/6] Converting bytecode to DEX with d8..."
CLASS_FILES=$(find "$OBJ_DIR" -name "*.class")
"$BUILD_TOOLS/d8" \
  --min-api 23 \
  --lib "$PLATFORM_JAR" \
  --output "$DEX_DIR" \
  $CLASS_FILES

echo "[5/6] Packaging classes.dex and aligning APK..."
cp "$BUILD_DIR/unsigned.apk" "$BUILD_DIR/unaligned.apk"
(cd "$DEX_DIR" && zip -q -u "$BUILD_DIR/unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

echo "[6/6] Signing APK..."
if [ "$DEV_DEBUG" -eq 1 ] && [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair \
    -keystore "$KEYSTORE" \
    -storepass "$SIGNING_STORE_PASS" \
    -keypass "$SIGNING_KEY_PASS" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 365 \
    -dname "CN=StudyKioskDev, OU=Dev, O=StudyKiosk, L=Seoul, C=KR" >/dev/null 2>&1
elif [ ! -f "$KEYSTORE" ]; then
  echo "ERROR: Keystore not found at $KEYSTORE" >&2
  exit 1
fi

FINAL_APK="$OUT_DIR/StudyKioskLauncher-v${VERSION_NAME}.apk"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass "env:SIGNING_STORE_PASS" \
  --key-pass "env:SIGNING_KEY_PASS" \
  --ks-key-alias "$KEY_ALIAS" \
  --out "$FINAL_APK" \
  "$BUILD_DIR/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$FINAL_APK" | head -n 8
ls -lh "$FINAL_APK"
echo "SUCCESS: $FINAL_APK"
