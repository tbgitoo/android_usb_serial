#!/data/data/com.termux/files/usr/bin/bash
# A10.1-P1 read-only op record query + optional notify broadcast.
set -euo pipefail

readonly P1_ROOT="${HOME}/.android_usb_serial/p1-test"
readonly OP_FILE="${P1_ROOT}/op.json"
readonly ACTION="com.tb.serialusbmanager.transport.SERIALUSB_TERMUX_RESPONSE"

REQUEST_ID="${1:?missing request_id}"
AM="${PREFIX:-/data/data/com.termux/files/usr/bin}/bin/am"
RECEIVER_PKG="${P1_RECEIVER_PACKAGE:-com.tb.serialusbmanager}"
RECEIVER="${RECEIVER_PKG}/com.tb.serialusbmanager.p1.P1TermuxResponseReceiver"

if [[ ! -f "$OP_FILE" ]]; then
    "$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
        --es request_id "$REQUEST_ID" --es kind op_record \
        --es ok false --es error_code not_found >/dev/null 2>&1 || true
    exit 4
fi

payload="$(cat "$OP_FILE")"
if (( ${#payload} > 16384 )); then
    exit 5
fi

# Notify APK (authoritative body remains on disk).
"$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
    --es request_id "$REQUEST_ID" --es kind op_record \
    --es ok true --es op_payload "$payload" >/dev/null 2>&1 || true

exit 0