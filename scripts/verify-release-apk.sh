#!/usr/bin/env bash
set -euo pipefail

# Local-only release APK build and signature verification script.
# Never falls back to debug.keystore / androiddebugkey and never prints secrets.
#
# Required environment variables:
#   KEYSTORE_PATH   Absolute or relative path to the production upload keystore (.jks/.keystore)
#   STORE_PASSWORD  Keystore password
#   KEY_PASSWORD    Private key password for alias "upload"
#
# Note: app/build.gradle.kts signingConfigs.release hardcodes keyAlias = "upload".

: "${KEYSTORE_PATH:?ERROR: KEYSTORE_PATH environment variable must be set}"
: "${STORE_PASSWORD:?ERROR: STORE_PASSWORD environment variable must be set}"
: "${KEY_PASSWORD:?ERROR: KEY_PASSWORD environment variable must be set}"

KEY_ALIAS_EXPECTED="upload"
APK_PATH="app/build/outputs/apk/release/app-release.apk"

if [[ ! -f "$KEYSTORE_PATH" ]]; then
  echo "ERROR: Keystore file not found: $KEYSTORE_PATH" >&2
  exit 1
fi

if ! command -v keytool >/dev/null 2>&1; then
  echo "ERROR: keytool not found on PATH. Install JDK 11+ and retry." >&2
  exit 1
fi

echo "==> 1. Verifying alias '${KEY_ALIAS_EXPECTED}' in production keystore"
KEYTOOL_HELP="$(keytool -list -help 2>&1 || true)"
if printf '%s\n' "$KEYTOOL_HELP" | grep -q -- '-storepass'; then
  set +e
  KEYTOOL_OUT="$(keytool -list -v -keystore "$KEYSTORE_PATH" -alias "$KEY_ALIAS_EXPECTED" \
    -storepass:env STORE_PASSWORD 2>&1)"
  KEYTOOL_RC=$?
  set -e
  if [[ $KEYTOOL_RC -ne 0 ]]; then
    if printf '%s\n' "$KEYTOOL_OUT" | grep -qiE "illegal option|unrecognized option|unknown option|storepass:env"; then
      echo "ERROR: This JDK's keytool does not support -storepass:env." >&2
      echo "Fallback: Upgrade to JDK 11+, or verify the alias interactively with:" >&2
      echo "  keytool -list -v -keystore \"$KEYSTORE_PATH\" -alias \"$KEY_ALIAS_EXPECTED\"" >&2
      echo "  (Do not pass passwords directly via -storepass on the command line.)" >&2
    else
      echo "ERROR: keytool failed to verify alias '${KEY_ALIAS_EXPECTED}' (exit ${KEYTOOL_RC})." >&2
      printf '%s\n' "$KEYTOOL_OUT" >&2
    fi
    exit 1
  fi
  # Print certificate identity lines without dumping unrelated secrets.
  printf '%s\n' "$KEYTOOL_OUT" | grep -E "Alias name:|Entry type:|Owner:|Issuer:|Valid from:|SHA256:" || true
  if printf '%s\n' "$KEYTOOL_OUT" | grep -qi "CN=Android Debug"; then
    echo "FAIL: Keystore alias '${KEY_ALIAS_EXPECTED}' uses the Android Debug certificate!" >&2
    exit 1
  fi
else
  echo "ERROR: keytool -list output did not confirm -storepass support." >&2
  echo "Fallback: Verify manually with: keytool -list -v -keystore \"$KEYSTORE_PATH\" -alias \"$KEY_ALIAS_EXPECTED\"" >&2
  exit 1
fi

echo "==> 2. Building minified release APK (./gradlew :app:assembleRelease)"
./gradlew :app:assembleRelease

if [[ ! -f "$APK_PATH" ]]; then
  echo "ERROR: Expected release APK not found at $APK_PATH" >&2
  exit 1
fi
ls -lh "$APK_PATH"

echo "==> 3. Locating apksigner"
if command -v apksigner >/dev/null 2>&1; then
  APKSIGNER="$(command -v apksigner)"
else
  SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [[ -z "$SDK_ROOT" || ! -d "$SDK_ROOT/build-tools" ]]; then
    echo "ERROR: apksigner not on PATH and ANDROID_HOME/ANDROID_SDK_ROOT build-tools directory not found." >&2
    exit 1
  fi
  APKSIGNER="$(find "$SDK_ROOT/build-tools" -maxdepth 2 -name apksigner -type f | sort -V | tail -n 1)"
  if [[ -z "$APKSIGNER" ]]; then
    echo "ERROR: apksigner binary not found under $SDK_ROOT/build-tools." >&2
    exit 1
  fi
fi
echo "Using apksigner: $APKSIGNER"

echo "==> 4. Verifying APK signature and certificates"
VERIFY_OUT="$("$APKSIGNER" verify --verbose --print-certs "$APK_PATH" 2>&1)"
printf '%s\n' "$VERIFY_OUT"

echo "==> 5. Signing scheme summary"
printf '%s\n' "$VERIFY_OUT" | grep -E "Verified using v[0-9]|Number of signers:" || true

if printf '%s\n' "$VERIFY_OUT" | grep -qi "CN=Android Debug"; then
  echo "FAIL: Release APK is signed with CN=Android Debug!" >&2
  exit 1
fi

if ! printf '%s\n' "$VERIFY_OUT" | grep -qi "Verifies"; then
  echo "FAIL: apksigner did not confirm signature verification." >&2
  exit 1
fi

echo "PASS: Release APK built and verified with a non-debug certificate."
