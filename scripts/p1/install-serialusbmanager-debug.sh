#!/usr/bin/env bash
# Build on host, scp debug APK to tablet, install via SSH (same package id / RUN_COMMAND grant).
set -euo pipefail

HOST_ALIAS="${ANDROID_TABLET_SSH:-android-tablet}"
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
APK="$REPO/SerialUSBManager/app/build/outputs/apk/debug/app-debug.apk"
(cd "$REPO/SerialUSBManager" && ./gradlew assembleDebug)
scp "$APK" "${HOST_ALIAS}:tmp/serialusbmanager-debug.apk"
ssh "$HOST_ALIAS" 'pm install -r "$HOME/tmp/serialusbmanager-debug.apk"'

echo "Installed. P1 trigger: bash scripts/p1/p1-apk-maintainer.sh b1|b2|query [request_id] [operation_id]"