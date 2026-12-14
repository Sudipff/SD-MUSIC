#!/usr/bin/env bash
set -euo pipefail

KEYSTORE_OUT="${1:-release-keystore.jks}"
KEY_ALIAS="${2:-sdmusic}"

if ! command -v keytool >/dev/null 2>&1; then
  echo "Error: keytool (JDK 17) is required to generate an Android signing keystore."
  exit 1
fi

if [ -f "$KEYSTORE_OUT" ]; then
  echo "Error: $KEYSTORE_OUT already exists. Choose a different path or remove it first."
  exit 1
fi

echo "Generating Android release keystore at: $KEYSTORE_OUT (alias: $KEY_ALIAS)"
keytool -genkeypair -v \
  -keystore "$KEYSTORE_OUT" \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -alias "$KEY_ALIAS"

echo ""
echo "Keystore created. Add these GitHub Actions Repository Secrets:"
echo "  ANDROID_KEYSTORE_BASE64   -> output of: base64 -w 0 $KEYSTORE_OUT (macOS: base64 -i $KEYSTORE_OUT | tr -d '\\n')"
echo "  ANDROID_KEYSTORE_PASSWORD -> your keystore password"
echo "  ANDROID_KEY_ALIAS         -> $KEY_ALIAS"
echo "  ANDROID_KEY_PASSWORD      -> your key password"
echo ""
echo "IMPORTANT: Never commit $KEYSTORE_OUT to Git."
