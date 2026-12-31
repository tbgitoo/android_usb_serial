#!/data/data/com.termux/files/usr/bin/bash
# Trigger A10.1-P1 inside SerialUSBManager (no GUI). Requires updated APK on device.
set -euo pipefail

AM="${PREFIX:-/data/data/com.termux/files/usr/bin}/bin/am"
PKG="com.tb.serialusbmanager"
RECEIVER="${PKG}/com.tb.serialusbmanager.p1.P1MaintainerRequestReceiver"
ACTION="com.tb.serialusbmanager.p1.MAINTAINER_REQUEST"
P1_ROOT="${HOME}/.android_usb_serial/p1-test"
LOG_TAGS="P1Maintainer:P1Bootstrap:P1TermuxResponseRx"

mode="${1:-b2}"
request_id="${2:-$(python3 -c 'import uuid; print(uuid.uuid4())' 2>/dev/null || cat /proc/sys/kernel/random/uuid)}"
operation_id="${3:-p1-ssh-$(date +%s)}"

install -d -m 0700 "$P1_ROOT" "${HOME}/.local/lib/serialusb"
if [[ -f "${HOME}/git/android_usb_serial/scripts/p1/p1-bootstrap-runner.sh" ]]; then
    install -m 0755 "${HOME}/git/android_usb_serial/scripts/p1/p1-bootstrap-runner.sh" \
        "${HOME}/.local/lib/serialusb/p1-bootstrap-runner.sh"
fi

echo "mode=$mode request_id=$request_id"
"$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
    --es mode "$mode" --es request_id "$request_id" --es operation_id "$operation_id"

sleep 2
if [[ -f "$P1_ROOT/op.json" ]]; then
    echo "--- op.json ---"
    cat "$P1_ROOT/op.json"
fi

if command -v logcat >/dev/null 2>&1; then
    echo "--- logcat (${LOG_TAGS}) ---"
    logcat -d -s $LOG_TAGS 2>/dev/null | tail -20 || true
fi