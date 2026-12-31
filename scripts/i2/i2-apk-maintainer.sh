#!/data/data/com.termux/files/usr/bin/bash
# A10.1-I2 tablet maintainer (manager status + op record recovery tests).
set -euo pipefail

PKG="${SERIALUSB_PKG:-com.tb.serialusbmanager}"
AM="${PREFIX:-/data/data/com.termux/files/usr/bin}/bin/am"
CTL="${HOME}/.local/lib/serialusb/serialusb-runtimectl"
OP_FILE="${HOME}/.android_usb_serial/state/runtimectl-op.json"

uuid_v4() {
    python3 -c 'import uuid; print(uuid.uuid4())'
}

broadcast_runtime() {
    local action="$1"
    local rid="$2"
    "$AM" broadcast -n "${PKG}/com.tb.serialusbmanager.runtime.RuntimeRequestReceiver" \
        -a "$action" --es request_id "$rid"
}

broadcast_maintainer() {
    local mode="$1"
    local rid="$2"
    "$AM" broadcast -n "${PKG}/com.tb.serialusbmanager.runtime.RuntimeMaintainerRequestReceiver" \
        -a com.tb.serialusbmanager.runtime.RUNTIME_MAINTAINER_REQUEST \
        --es mode "$mode" --es request_id "$rid"
}

ensure_ctl() {
    if [[ -x "$CTL" ]]; then
        return 0
    fi
    echo "ctl missing; run I1 ensure first" >&2
    exit 1
}

case "${1:-help}" in
    status-apk)
        ensure_ctl
        rid="$(uuid_v4)"
        echo "REQUEST_MANAGER_STATUS request_id=$rid"
        broadcast_runtime com.tb.serialusbmanager.runtime.REQUEST_MANAGER_STATUS "$rid"
        sleep 4
        cat "$OP_FILE" 2>/dev/null || echo "no op file"
        ;;
    status-direct)
        ensure_ctl
        rid="$(uuid_v4)"
        "$CTL" "$rid" status
        ;;
    status-unreachable)
        rid="$(uuid_v4)"
        ANDROID_USB_SERIAL_MANAGER_SOCK=/nonexistent/manager.sock "$CTL" "$rid" status
        ;;
    query-apk)
        rid="$(uuid_v4)"
        broadcast_runtime com.tb.serialusbmanager.runtime.QUERY_OPERATION_RECORD "$rid"
        sleep 2
        ;;
    query-direct)
        rid="$(uuid_v4)"
        "$CTL" "$rid" operation_record
        ;;
    simulate-long)
        rid="$(uuid_v4)"
        broadcast_maintainer i2_simulate_long "$rid"
        sleep 1
        cat "$OP_FILE"
        ;;
    simulate-dup)
        rid="$(uuid_v4)"
        broadcast_maintainer i2_simulate_long "$rid" || true
        sleep 1
        broadcast_maintainer i2_simulate_long "$(uuid_v4)" || true
        ;;
    simulate-complete)
        rid="$(uuid_v4)"
        broadcast_maintainer i2_simulate_complete "$rid"
        sleep 1
        cat "$OP_FILE"
        ;;
    skip-broadcast-status)
        ensure_ctl
        rid="$(uuid_v4)"
        SERIALUSB_NOTIFY_BROADCAST=0 "$CTL" "$rid" status
        echo "op record:"
        cat "$OP_FILE"
        ;;
    ensure-i2-ctl)
        am broadcast -n "${PKG}/com.tb.serialusbmanager.bootstrap.I1BootstrapRequestReceiver" \
            -a com.tb.serialusbmanager.bootstrap.ENSURE_RUNTIMECTL \
            --es request_id "$(uuid_v4)"
        sleep 4
        "$CTL" "$(uuid_v4)" version
        ;;
    serialusb-list)
        PATH="$HOME/.local/bin:$PATH" serialusb-list | head -1
        ;;
    op)
        cat "$OP_FILE" 2>/dev/null || echo "no op"
        ;;
    sha-ctl)
        sha256sum "$CTL"
        ;;
    help|*)
        echo "Usage: $0 {ensure-i2-ctl|status-direct|status-apk|status-unreachable|query-direct|skip-broadcast-status|simulate-long|simulate-dup|serialusb-list|op}"
        ;;
esac