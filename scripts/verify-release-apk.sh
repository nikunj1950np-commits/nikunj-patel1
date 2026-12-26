#!/usr/bin/env bash
set -euo pipefail

# Local-only hardened release APK build and signature verification script.
# Never modifies signingConfigs.release, never falls back to debug.keystore /
# androiddebugkey, and never prints secrets or private key material.
#
# Required environment variables:
#   KEYSTORE_PATH         Path to production upload keystore (.jks / .keystore)
#   STORE_PASSWORD        Keystore password
#   KEY_PASSWORD          Private key password for alias "upload"
#   EXPECTED_CERT_SHA256  Independently verified production cert SHA-256 hex
#                         (64 hex chars, colons/spaces optional)
#
# Note: app/build.gradle.kts signingConfigs.release hardcodes keyAlias = "upload".
# Note: If your JDK predates JDK 11 and rejects -storepass:env, upgrade to JDK 11+
#       rather than passing passwords on the command line.

KEY_ALIAS_EXPECTED="upload"
APK_PATH="app/build/outputs/apk/release/app-release.apk"
MAPPING_PATH="app/build/outputs/mapping/release/mapping.txt"
CONFIG_PATH="app/build/outputs/mapping/release/configuration.txt"
RESOURCES_PATH="app/build/outputs/mapping/release/resources.txt"
EXPECTED_APP_ID="com.aistudio.indiauswatch.k7m4px"
EXPECTED_VERSION_CODE="1"
EXPECTED_VERSION_NAME="1.0"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

# --- Helper functions ---
normalize_sha256() {
  printf '%s' "$1" | tr -d ':[:space:]' | tr '[:lower:]' '[:upper:]'
}

locate_sdk_tool() {
  local tool_name="$1"
  if command -v "$tool_name" >/dev/null 2>&1; then
    command -v "$tool_name"
    return 0
  fi
  local sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [[ -z "$sdk_root" || ! -d "$sdk_root/build-tools" ]]; then
    return 1
  fi
  local found
  found="$(find "$sdk_root/build-tools" -maxdepth 2 -name "$tool_name" -type f | sort -V | tail -n 1 || true)"
  if [[ -n "$found" ]]; then
    printf '%s\n' "$found"
    return 0
  fi
  return 1
}

# --- 0. Fail-closed environment & fingerprint validation ---
: "${KEYSTORE_PATH:?ERROR: KEYSTORE_PATH environment variable must be set}"
: "${STORE_PASSWORD:?ERROR: STORE_PASSWORD environment variable must be set}"
: "${KEY_PASSWORD:?ERROR: KEY_PASSWORD environment variable must be set}"
: "${EXPECTED_CERT_SHA256:?ERROR: EXPECTED_CERT_SHA256 environment variable must be set}"

if [[ ! -f "$KEYSTORE_PATH" ]]; then
  echo "ERROR: Keystore file not found: $KEYSTORE_PATH" >&2
  exit 1
fi

KEYSTORE_BASENAME="$(basename "$KEYSTORE_PATH")"
if [[ "$KEYSTORE_BASENAME" == "debug.keystore" ]]; then
  echo "FAIL: Refusing to run release verification against debug.keystore." >&2
  exit 1
fi

EXPECTED_SHA256_NORM="$(normalize_sha256 "$EXPECTED_CERT_SHA256")"
if [[ ! "$EXPECTED_SHA256_NORM" =~ ^[0-9A-F]{64}$ ]]; then
  echo "ERROR: EXPECTED_CERT_SHA256 must contain exactly 64 hexadecimal characters (colons optional)." >&2
  exit 1
fi

for cmd in keytool java; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "ERROR: '$cmd' not found on PATH. Install JDK 11+ and retry." >&2
    exit 1
  fi
done

# --- 1. Keystore alias, PrivateKeyEntry, expiry, SHA-256 & KEY_PASSWORD pre-check ---
echo "==> 1. Verifying alias '${KEY_ALIAS_EXPECTED}' (PrivateKeyEntry, validity, SHA-256)"
KEYTOOL_LOG="$TMP_DIR/keytool_list.out"
if ! LC_ALL=C keytool -list -v -keystore "$KEYSTORE_PATH" -alias "$KEY_ALIAS_EXPECTED" \
    -storepass:env STORE_PASSWORD >"$KEYTOOL_LOG" 2>&1; then
  if grep -qiE "illegal option|unrecognized option|unknown option|storepass:env" "$KEYTOOL_LOG"; then
    echo "ERROR: This JDK's keytool does not support -storepass:env." >&2
    echo "Fallback: Upgrade to JDK 11+, or verify interactively with:" >&2
    echo "  keytool -list -v -keystore \"$KEYSTORE_PATH\" -alias \"$KEY_ALIAS_EXPECTED\"" >&2
    echo "  (Never pass passwords directly via -storepass on the command line.)" >&2
  else
    echo "ERROR: keytool failed verifying alias '${KEY_ALIAS_EXPECTED}'." >&2
    cat "$KEYTOOL_LOG" >&2
  fi
  exit 1
fi

# Enforce exact Entry type: PrivateKeyEntry
if ! grep -qE "^Entry type:[[:space:]]*PrivateKeyEntry[[:space:]]*$" "$KEYTOOL_LOG"; then
  ACTUAL_ENTRY="$(grep -E "^Entry type:" "$KEYTOOL_LOG" | head -n 1 || echo "missing")"
  echo "FAIL: Alias '${KEY_ALIAS_EXPECTED}' must be Entry type: PrivateKeyEntry (got: ${ACTUAL_ENTRY})." >&2
  exit 1
fi

# Reject Android Debug cert explicitly
if grep -qi "CN=Android Debug" "$KEYTOOL_LOG"; then
  echo "FAIL: Keystore alias '${KEY_ALIAS_EXPECTED}' uses the Android Debug certificate!" >&2
  exit 1
fi

# Print safe public certificate identity lines only
grep -E "^(Alias name:|Entry type:|Owner:|Issuer:|Valid from:|SHA256:)" "$KEYTOOL_LOG" || true

# Export public certificate (PEM) to inspect validity and SHA-256 without locale fragility
CERT_PEM="$TMP_DIR/upload_cert.pem"
CERT_EXPORT_LOG="$TMP_DIR/keytool_export.out"
if ! keytool -exportcert -rfc -keystore "$KEYSTORE_PATH" -alias "$KEY_ALIAS_EXPECTED" \
    -storepass:env STORE_PASSWORD -file "$CERT_PEM" >"$CERT_EXPORT_LOG" 2>&1; then
  echo "ERROR: Failed to export public certificate for alias '${KEY_ALIAS_EXPECTED}'." >&2
  cat "$CERT_EXPORT_LOG" >&2
  exit 1
fi

# Validity check (Not Before / Not After in UTC)
if command -v openssl >/dev/null 2>&1; then
  OPENSSL_DATES="$(openssl x509 -in "$CERT_PEM" -noout -startdate -enddate 2>&1)" || {
    echo "ERROR: openssl failed to read certificate dates." >&2
    printf '%s\n' "$OPENSSL_DATES" >&2
    exit 1
  }
  printf '%s\n' "$OPENSSL_DATES"
  if command -v python3 >/dev/null 2>&1; then
    python3 - "$OPENSSL_DATES" <<'PY' || exit 1
import sys
from datetime import datetime, timezone

lines = {}
for raw in sys.argv[1].splitlines():
    if "=" in raw:
        k, v = raw.split("=", 1)
        lines[k.strip()] = v.strip()

fmt = "%b %d %H:%M:%S %Y %Z"
nb = datetime.strptime(lines["notBefore"], fmt).replace(tzinfo=timezone.utc)
na = datetime.strptime(lines["notAfter"], fmt).replace(tzinfo=timezone.utc)
now = datetime.now(timezone.utc)
if now < nb:
    print(f"FAIL: Certificate is not yet valid (notBefore={nb.isoformat()}, now={now.isoformat()})", file=sys.stderr)
    sys.exit(1)
if now > na:
    print(f"FAIL: Certificate has expired (notAfter={na.isoformat()}, now={now.isoformat()})", file=sys.stderr)
    sys.exit(1)
print(f"Certificate validity OK (UTC): {nb.isoformat()} .. {na.isoformat()}")
PY
  else
    # Fallback: check expiration via openssl -checkend 0 (notBefore check requires python3)
    if ! openssl x509 -in "$CERT_PEM" -noout -checkend 0 >/dev/null 2>&1; then
      echo "FAIL: Certificate has expired (openssl -checkend 0 failed)." >&2
      exit 1
    fi
    echo "WARNING: python3 unavailable; verified expiration via openssl -checkend 0 only."
  fi

  KEYTOOL_FP_RAW="$(openssl x509 -in "$CERT_PEM" -noout -fingerprint -sha256 | sed -E 's/^.*=//')"
else
  # Fallback if openssl is unavailable: extract SHA256 from keytool output and note date check requirement
  KEYTOOL_FP_RAW="$(grep -E "SHA256:" "$KEYTOOL_LOG" | head -n 1 | sed -E 's/^.*SHA256:[[:space:]]*//')"
  echo "WARNING: openssl unavailable; verify Not Before / Not After validity dates manually."
fi

KEYTOOL_SHA256_NORM="$(normalize_sha256 "$KEYTOOL_FP_RAW")"
if [[ ! "$KEYTOOL_SHA256_NORM" =~ ^[0-9A-F]{64}$ ]]; then
  echo "ERROR: Could not extract valid 64-hex SHA-256 fingerprint from keystore certificate." >&2
  exit 1
fi
if [[ "$KEYTOOL_SHA256_NORM" != "$EXPECTED_SHA256_NORM" ]]; then
  echo "FAIL: Keystore certificate SHA-256 mismatch!" >&2
  echo "  Expected: $EXPECTED_SHA256_NORM" >&2
  echo "  Actual:   $KEYTOOL_SHA256_NORM" >&2
  exit 1
fi
echo "Keystore certificate SHA-256 matches EXPECTED_CERT_SHA256."

# Validate KEY_PASSWORD in memory before the expensive Gradle build (no passwords in argv or temp files).
echo "==> 1b. Pre-checking KEY_PASSWORD against alias '${KEY_ALIAS_EXPECTED}' (in-memory)"
CHECK_KEY_JAVA="$TMP_DIR/VerifyKeyPassword.java"
cat >"$CHECK_KEY_JAVA" <<'JAVA'
import java.io.FileInputStream;
import java.security.Key;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.util.Arrays;

public class VerifyKeyPassword {
    public static void main(String[] args) throws Exception {
        String path = System.getenv("KEYSTORE_PATH");
        String storePassEnv = System.getenv("STORE_PASSWORD");
        String keyPassEnv = System.getenv("KEY_PASSWORD");
        String alias = args[0];
        if (path == null || storePassEnv == null || keyPassEnv == null) {
            System.err.println("ERROR: Missing keystore environment variables.");
            System.exit(1);
        }
        char[] storePass = storePassEnv.toCharArray();
        char[] keyPass = keyPassEnv.toCharArray();
        try {
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            try (FileInputStream fis = new FileInputStream(path)) {
                ks.load(fis, storePass);
            }
            if (!ks.containsAlias(alias) || !ks.isKeyEntry(alias)) {
                System.err.println("FAIL: Alias '" + alias + "' is missing or not a PrivateKeyEntry.");
                System.exit(1);
            }
            Key key = ks.getKey(alias, keyPass);
            if (!(key instanceof PrivateKey)) {
                System.err.println("FAIL: Alias '" + alias + "' did not return a PrivateKey.");
                System.exit(1);
            }
            System.out.println("KEY_PASSWORD verified in memory for alias '" + alias + "'.");
        } finally {
            Arrays.fill(storePass, '\0');
            Arrays.fill(keyPass, '\0');
        }
    }
}
JAVA

KEY_CHECK_LOG="$TMP_DIR/keypass_check.out"
if ! java "$CHECK_KEY_JAVA" "$KEY_ALIAS_EXPECTED" >"$KEY_CHECK_LOG" 2>&1; then
  echo "FAIL: KEY_PASSWORD pre-check failed for alias '${KEY_ALIAS_EXPECTED}'." >&2
  cat "$KEY_CHECK_LOG" >&2
  exit 1
fi
cat "$KEY_CHECK_LOG"

# --- 2. Fresh release build & R8 mapping archival ---
echo "==> 2. Building minified release APK (./gradlew :app:assembleRelease)"
BUILD_MARKER="$TMP_DIR/build_start.marker"
: >"$BUILD_MARKER"
# Ensure Gradle runs cleanly and prints full failure output if it exits non-zero.
if ! ./gradlew :app:assembleRelease; then
  echo "FAIL: ./gradlew :app:assembleRelease failed." >&2
  exit 1
fi

if [[ ! -s "$APK_PATH" ]]; then
  echo "FAIL: Release APK missing or empty at $APK_PATH" >&2
  exit 1
fi
ls -lh "$APK_PATH"

if [[ ! -s "$MAPPING_PATH" ]]; then
  echo "FAIL: R8 mapping.txt missing or empty at $MAPPING_PATH (isMinifyEnabled must be true)." >&2
  exit 1
fi
if [[ ! "$MAPPING_PATH" -nt "$BUILD_MARKER" ]]; then
  echo "FAIL: R8 mapping.txt appears stale (not regenerated by this build)." >&2
  exit 1
fi
if [[ ! -s "$RESOURCES_PATH" ]]; then
  echo "FAIL: R8 resources.txt missing or empty at $RESOURCES_PATH (isShrinkResources must be true)." >&2
  exit 1
fi

ARCHIVE_DIR="release-artifacts/${EXPECTED_VERSION_NAME}-${EXPECTED_VERSION_CODE}-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$ARCHIVE_DIR"
cp "$MAPPING_PATH" "$ARCHIVE_DIR/mapping.txt"
[[ -f "$CONFIG_PATH" ]] && cp "$CONFIG_PATH" "$ARCHIVE_DIR/configuration.txt"
(
  cd "$ARCHIVE_DIR"
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum mapping.txt $(test -f configuration.txt && echo configuration.txt) > SHA256SUMS.txt
  elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 mapping.txt $(test -f configuration.txt && echo configuration.txt) > SHA256SUMS.txt
  fi
)
echo "Archived R8 mapping outside app/build/: $ARCHIVE_DIR (do NOT publish publicly with the APK)."

# --- 3. Locate apksigner ---
echo "==> 3. Locating apksigner"
if ! APKSIGNER="$(locate_sdk_tool apksigner)"; then
  echo "ERROR: apksigner not found on PATH or under ANDROID_HOME/ANDROID_SDK_ROOT build-tools." >&2
  exit 1
fi
echo "Using apksigner: $APKSIGNER"

# --- 4. Non-swallowed apksigner verification (v2/v3 + SHA-256 pinning) ---
echo "==> 4. Verifying APK signature, schemes (v2/v3) & signer SHA-256"
APKSIGNER_LOG="$TMP_DIR/apksigner.out"
if ! "$APKSIGNER" verify --verbose --print-certs "$APK_PATH" >"$APKSIGNER_LOG" 2>&1; then
  echo "FAIL: apksigner verify failed:" >&2
  cat "$APKSIGNER_LOG" >&2
  exit 1
fi
cat "$APKSIGNER_LOG"

if ! grep -qx "Verifies" "$APKSIGNER_LOG"; then
  echo "FAIL: apksigner output missing exact 'Verifies' line." >&2
  exit 1
fi
if grep -qi "CN=Android Debug" "$APKSIGNER_LOG"; then
  echo "FAIL: Release APK is signed with CN=Android Debug!" >&2
  exit 1
fi
if ! grep -qE "^Verified using v2 scheme \(APK Signature Scheme v2\): true$" "$APKSIGNER_LOG"; then
  echo "FAIL: APK Signature Scheme v2 is not verified as true." >&2
  exit 1
fi
if ! grep -qE "^Verified using v3 scheme \(APK Signature Scheme v3\): true$" "$APKSIGNER_LOG"; then
  echo "FAIL: APK Signature Scheme v3 is not verified as true." >&2
  exit 1
fi

APK_FP_RAW="$(grep -E "^Signer #1 certificate SHA-256 digest:" "$APKSIGNER_LOG" | head -n 1 | sed -E 's/^.*digest:[[:space:]]*//')"
APK_SHA256_NORM="$(normalize_sha256 "$APK_FP_RAW")"
if [[ ! "$APK_SHA256_NORM" =~ ^[0-9A-F]{64}$ ]]; then
  echo "FAIL: Could not extract valid Signer #1 SHA-256 digest from apksigner output." >&2
  exit 1
fi
if [[ "$APK_SHA256_NORM" != "$EXPECTED_SHA256_NORM" ]]; then
  echo "FAIL: APK signer SHA-256 does not match EXPECTED_CERT_SHA256!" >&2
  echo "  Expected: $EXPECTED_SHA256_NORM" >&2
  echo "  APK:      $APK_SHA256_NORM" >&2
  exit 1
fi
if [[ "$APK_SHA256_NORM" != "$KEYTOOL_SHA256_NORM" ]]; then
  echo "FAIL: APK signer SHA-256 does not match keystore SHA-256!" >&2
  echo "  Keystore: $KEYTOOL_SHA256_NORM" >&2
  echo "  APK:      $APK_SHA256_NORM" >&2
  exit 1
fi
echo "APK signer SHA-256 verified against both EXPECTED_CERT_SHA256 and keystore."

# --- 5. APK metadata verification via aapt2 ---
echo "==> 5. Verifying APK metadata & merged manifest via aapt2"
if ! AAPT2="$(locate_sdk_tool aapt2)"; then
  echo "ERROR: aapt2 not found on PATH or under ANDROID_HOME/ANDROID_SDK_ROOT build-tools." >&2
  exit 1
fi

BADGING_LOG="$TMP_DIR/aapt2_badging.out"
if ! "$AAPT2" dump badging "$APK_PATH" >"$BADGING_LOG" 2>&1; then
  echo "FAIL: aapt2 dump badging failed:" >&2
  cat "$BADGING_LOG" >&2
  exit 1
fi

PKG_LINE="$(grep -E "^package:" "$BADGING_LOG" | head -n 1 || true)"
echo "$PKG_LINE"
if ! printf '%s\n' "$PKG_LINE" | grep -q "name='${EXPECTED_APP_ID}'"; then
  echo "FAIL: APK applicationId mismatch (expected '${EXPECTED_APP_ID}')." >&2
  exit 1
fi
if ! printf '%s\n' "$PKG_LINE" | grep -q "versionCode='${EXPECTED_VERSION_CODE}'"; then
  echo "FAIL: APK versionCode mismatch (expected '${EXPECTED_VERSION_CODE}')." >&2
  exit 1
fi
if ! printf '%s\n' "$PKG_LINE" | grep -q "versionName='${EXPECTED_VERSION_NAME}'"; then
  echo "FAIL: APK versionName mismatch (expected '${EXPECTED_VERSION_NAME}')." >&2
  exit 1
fi

XML_LOG="$TMP_DIR/aapt2_manifest.out"
if ! "$AAPT2" dump xmltree "$APK_PATH" --file AndroidManifest.xml >"$XML_LOG" 2>&1; then
  echo "FAIL: aapt2 dump xmltree AndroidManifest.xml failed:" >&2
  cat "$XML_LOG" >&2
  exit 1
fi

if ! grep -E "android:allowBackup" "$XML_LOG" | grep -qE "=false|=\(type 0x12\)0x0"; then
  echo "FAIL: Merged APK AndroidManifest.xml does not enforce android:allowBackup=\"false\"." >&2
  grep -E "android:allowBackup" "$XML_LOG" >&2 || echo "  (android:allowBackup attribute missing)" >&2
  exit 1
fi

echo "PASS: Release APK verified (PrivateKeyEntry, validity, KEY_PASSWORD, v2/v3, SHA-256 pin, R8 mapping/shrinking, package/version/allowBackup=false)."
