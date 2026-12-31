#!/data/data/com.termux/files/usr/bin/bash
# A10.1-I1 tablet maintainer: ENSURE bootstrap + ctl ops (does not touch production manager bridge).
set -euo pipefail

PKG="${SERIALUSB_PKG:-com.tb.serialusbmanager}"
AM="${PREFIX:-/data/data/com.termux/files/usr/bin}/bin/am"
CTL="${HOME}/.local/lib/serialusb/serialusb-runtimectl"
OP_FILE="${HOME}/.android_usb_serial/i1-bootstrap/op.json"

uuid_v4() {
    python3 -c 'import uuid; print(uuid.uuid4())'
}

broadcast_maintainer() {
    local mode="$1"
    local rid="$2"
    "$AM" broadcast -n "${PKG}/com.tb.serialusbmanager.bootstrap.I1MaintainerRequestReceiver" \
        -a com.tb.serialusbmanager.bootstrap.I1_MAINTAINER_REQUEST \
        --es mode "$mode" --es request_id "$rid"
}

broadcast_ensure() {
    local rid="$1"
    "$AM" broadcast -n "${PKG}/com.tb.serialusbmanager.bootstrap.I1BootstrapRequestReceiver" \
        -a com.tb.serialusbmanager.bootstrap.ENSURE_RUNTIMECTL \
        --es request_id "$rid"
}

wait_op() {
    local rid="$1"
    local i=0
    while [[ $i -lt 40 ]]; do
        if [[ -f "$OP_FILE" ]]; then
            if python3 -c "import json; d=json.load(open('$OP_FILE')); exit(0 if d.get('request_id')=='$rid' and d.get('state') in ('succeeded','failed') else 1)" 2>/dev/null; then
                cat "$OP_FILE"
                return 0
            fi
        fi
        sleep 0.5
        i=$((i + 1))
    done
    echo "timeout waiting for op.json rid=$rid" >&2
    return 1
}

sha_ctl() {
    if [[ -f "$CTL" ]]; then
        sha256sum "$CTL" | awk '{print $1}'
    fi
}

case "${1:-help}" in
    ensure)
        rid="$(uuid_v4)"
        echo "ENSURE production bootstrap request_id=$rid"
        broadcast_ensure "$rid"
        wait_op "$rid"
        sha_ctl
        ;;
    ensure-b1)
        rid="$(uuid_v4)"
        broadcast_maintainer ensure_b1 "$rid"
        wait_op "$rid"
        sha_ctl
        ;;
    ensure-b2)
        rid="$(uuid_v4)"
        broadcast_maintainer ensure_b2 "$rid"
        wait_op "$rid"
        sha_ctl
        ;;
    ctl-probe)
        rid="$(uuid_v4)"
        broadcast_maintainer ctl_probe "$rid"
        sleep 2
        ;;
    ctl-version)
        rid="$(uuid_v4)"
        broadcast_maintainer ctl_version "$rid"
        sleep 2
        ;;
    direct-probe)
        rid="$(uuid_v4)"
        "$CTL" "$rid" probe
        ;;
    direct-version)
        rid="$(uuid_v4)"
        "$CTL" "$rid" version
        ;;
    direct-bad-id)
        "$CTL" "not-a-uuid" version || true
        ;;
    direct-bad-op)
        rid="$(uuid_v4)"
        "$CTL" "$rid" install || true
        ;;
    sha)
        sha_ctl
        ;;
    op)
        cat "$OP_FILE" 2>/dev/null || echo "no op file"
        ;;
    help|*)
        echo "Usage: $0 {ensure|ensure-b1|ensure-b2|ctl-probe|direct-probe|direct-version|direct-bad-id|direct-bad-op|sha|op}"
        ;;
esac