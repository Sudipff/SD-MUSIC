#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
MODE="${1:-debug}"

cd "$PROJECT_DIR"

if [ -x "./gradlew" ]; then
  GRADLE_CMD="./gradlew"
elif command -v gradle >/dev/null 2>&1; then
  GRADLE_CMD="gradle"
else
  echo "Error: Neither ./gradlew nor gradle was found on PATH."
  echo "Install Gradle 8.11.1 or open sd-music-android in Android Studio."
  exit 1
fi

case "$MODE" in
  debug)
    "$GRADLE_CMD" assembleDebug --stacktrace
    echo "Debug APK: $PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
    ;;
  release)
    "$GRADLE_CMD" assembleRelease --stacktrace
    echo "Release APK dir: $PROJECT_DIR/app/build/outputs/apk/release/"
    ;;
  bundle)
    "$GRADLE_CMD" bundleRelease --stacktrace
    echo "Release AAB dir: $PROJECT_DIR/app/build/outputs/bundle/release/"
    ;;
  lint)
    "$GRADLE_CMD" lintDebug --stacktrace
    echo "Lint report: $PROJECT_DIR/app/build/reports/lint-results-debug.html"
    ;;
  all)
    "$GRADLE_CMD" lintDebug assembleDebug assembleRelease bundleRelease --stacktrace
    ;;
  *)
    echo "Usage: $0 [debug|release|bundle|lint|all]"
    exit 1
    ;;
esac
