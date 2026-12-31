#!/data/data/com.termux/files/usr/bin/bash
# A10.1-P1 isolated bootstrap test — never touches production runtime paths.
set -euo pipefail

readonly BOOTSTRAP_VERSION="p1-0.1.0"
readonly P1_ROOT="${HOME}/.android_usb_serial/p1-test"
readonly OP_FILE="${P1_ROOT}/op.json"
readonly MARKER="${P1_ROOT}/bootstrap-marker.txt"
readonly ACTION="com.tb.serialusbmanager.transport.SERIALUSB_TERMUX_RESPONSE"
readonly MAX_STDIN=8192

REQUEST_ID="${1:?missing request_id}"
OPERATION_ID="${2:-}"
AM="${PREFIX:-/data/data/com.termux/files/usr/bin}/bin/am"

validate_request_id() {
    [[ "$1" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$ ]]
}

if ! validate_request_id "$REQUEST_ID"; then
    echo "p1-bootstrap: invalid request_id" >&2
    exit 2
fi

if [[ -z "$OPERATION_ID" ]]; then
    OPERATION_ID="p1-$(date +%s)-$$"
fi

# RUN_COMMAND allowlist on reference tablet covers com.tb.serialusbmanager only.
RECEIVER_PKG="${P1_RECEIVER_PACKAGE:-com.tb.serialusbmanager}"
RECEIVER="${RECEIVER_PKG}/com.tb.serialusbmanager.p1.P1TermuxResponseReceiver"

mkdir -p "$P1_ROOT"
chmod 700 "$P1_ROOT"

write_op_atomic() {
    local body="$1"
    local tmp="${P1_ROOT}/.op.tmp.$$"
    umask 077
    printf '%s' "$body" >"$tmp"
    mv -f "$tmp" "$OP_FILE"
    chmod 600 "$OP_FILE"
}

now_iso() {
    date -u +"%Y-%m-%dT%H:%M:%SZ"
}

if [[ -f "$OP_FILE" ]]; then
    if command -v python3 >/dev/null 2>&1; then
        existing_state="$(python3 -c "
import json, sys
try:
    d=json.load(open(sys.argv[1]))
    print(d.get('state',''))
except Exception:
    print('')
" "$OP_FILE")"
        if [[ "$existing_state" == "running" || "$existing_state" == "pending" ]]; then
            write_op_atomic "$(python3 -c "
import json, datetime
print(json.dumps({
  'operation_id': '$OPERATION_ID',
  'request_id': '$REQUEST_ID',
  'op': 'p1_bootstrap',
  'bootstrap_version': '$BOOTSTRAP_VERSION',
  'state': 'failed',
  'started_at': datetime.datetime.utcnow().strftime('%Y-%m-%dT%H:%M:%SZ'),
  'finished_at': datetime.datetime.utcnow().strftime('%Y-%m-%dT%H:%M:%SZ'),
  'error': {'code': 'duplicate_in_flight', 'message': 'prior op not terminal'}
}, separators=(',', ':')))
")"
            "$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
                --es request_id "$REQUEST_ID" --es kind bootstrap_result \
                --es ok false --es bootstrap_version "$BOOTSTRAP_VERSION" \
                --es error_code duplicate_in_flight >/dev/null 2>&1 || true
            exit 3
        fi
    fi
fi

started="$(now_iso)"
write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"p1_bootstrap\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"running\",\"started_at\":\"$started\",\"updated_at\":\"$started\"}"

# Optional stdin JSON (bounded) — ignored except for logging; content must not override paths.
if [[ ! -t 0 ]]; then
    head -c "$MAX_STDIN" >/dev/null || true
fi

printf '%s %s\n' "$BOOTSTRAP_VERSION" "$REQUEST_ID" >"$MARKER"
chmod 600 "$MARKER"

finished="$(now_iso)"
write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"p1_bootstrap\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"succeeded\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"result\":{\"marker\":\"$MARKER\"}}"

"$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
    --es request_id "$REQUEST_ID" --es kind bootstrap_result \
    --es ok true --es bootstrap_version "$BOOTSTRAP_VERSION" >/dev/null 2>&1

exit 0