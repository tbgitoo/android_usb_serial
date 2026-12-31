#!/data/data/com.termux/files/usr/bin/bash
# Trigger A10.1-P1 inside SerialUSBManager (no GUI). Requires updated APK on device.
set -euo pipefail

AM="${PREFIX:-/data/data/com.termux/files/usr/bin}/bin/am"
PKG="com.tb.serialusbmanager"
RECEIVER="${PKG}/com.tb.serialusbmanager.p1.P1MaintainerRequestReceiver"
ACTION="com.tb.serialusbmanager.p1.MAINTAINER_REQUEST"
P1_ROOT="${HOME}/.android_usb_serial/p1-test"
OP_FILE="${P1_ROOT}/op.json"
LOG_TAGS="P1Maintainer P1Bootstrap P1TermuxResponseRx"
WAIT_SECS="${P1_WAIT_SECS:-20}"

mode="${1:-b2}"
request_id="${2:-$(python3 -c 'import uuid; print(uuid.uuid4())' 2>/dev/null || cat /proc/sys/kernel/random/uuid)}"
operation_id="${3:-p1-ssh-$(date +%s)}"

install -d -m 0700 "$P1_ROOT" "${HOME}/.local/lib/serialusb"
if [[ -f "${HOME}/git/android_usb_serial/scripts/p1/p1-bootstrap-runner.sh" ]]; then
    install -m 0755 "${HOME}/git/android_usb_serial/scripts/p1/p1-bootstrap-runner.sh" \
        "${HOME}/.local/lib/serialusb/p1-bootstrap-runner.sh"
    install -m 0755 "${HOME}/git/android_usb_serial/scripts/p1/p1-query-op.sh" \
        "${HOME}/.local/lib/serialusb/p1-query-op.sh" 2>/dev/null || true
fi

if [[ "${P1_RESET:-}" == "1" ]]; then
    rm -f "$OP_FILE" "${P1_ROOT}/bootstrap-marker.txt"
    echo "P1_RESET=1: cleared prior op record"
fi

wait_for_terminal_op() {
    local want_id="$1"
    local deadline=$((SECONDS + WAIT_SECS))
    local last_msg=0
    while (( SECONDS < deadline )); do
        if [[ -f "$OP_FILE" ]] && command -v python3 >/dev/null 2>&1; then
            read -r rid state < <(python3 -c "
import json, sys
try:
    d=json.load(open(sys.argv[1]))
    print(d.get('request_id',''), d.get('state',''))
except Exception:
    print('', '')
" "$OP_FILE")
            if (( SECONDS - last_msg >= 3 )); then
                echo "… waiting (op request_id=${rid:-?} state=${state:-?}; want ${want_id})" >&2
                last_msg=$SECONDS
            fi
            if [[ "$rid" == "$want_id" && ( "$state" == "succeeded" || "$state" == "failed" ) ]]; then
                echo "$state"
                return 0
            fi
        fi
        sleep 0.3
    done
    return 1
}

echo "mode=$mode request_id=$request_id"
"$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
    --es mode "$mode" --es request_id "$request_id" --es operation_id "$operation_id"

if [[ "$mode" == "query" ]]; then
    sleep 2
else
    if ! final_state="$(wait_for_terminal_op "$request_id")"; then
        echo "timeout (${WAIT_SECS}s): op.json not terminal for request_id=$request_id" >&2
        if [[ -f "$OP_FILE" ]]; then
            echo "--- op.json (stale/partial) ---"
            cat "$OP_FILE"
        fi
        exit 2
    fi
    echo "op_reached_state=$final_state"
fi

if [[ -f "$OP_FILE" ]]; then
    echo "--- op.json ---"
    cat "$OP_FILE"
fi

if command -v logcat >/dev/null 2>&1; then
    echo "--- logcat (${LOG_TAGS}) ---"
    logcat -d 2>/dev/null | grep -E 'P1Maintainer|P1Bootstrap|P1TermuxResponseRx' | tail -25 || true
fi

if [[ "$mode" != "query" && "${final_state:-}" == "succeeded" ]]; then
    echo "PASS $mode"
    exit 0
fi
if [[ "$mode" != "query" ]]; then
    echo "FAIL $mode (see op.json)" >&2
    exit 1
fi