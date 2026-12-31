#!/data/data/com.termux/files/usr/bin/bash
# G1-R interactive CPX lifecycle — run locally in Termux (not over SSH).
set -euo pipefail

usage() {
  echo "Usage: $0 <shutdown|liveness|restart|unplug>"
  echo "  Select one scenario per run. At most one provision=true per invocation."
  exit 1
}

MODE="${1:-}"
[[ "$MODE" == "shutdown" || "$MODE" == "liveness" || "$MODE" == "restart" || "$MODE" == "unplug" ]] || usage

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MGR_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
BASE="${G1R_EXPERIMENT_DIR:-$HOME/experiments/g1r-validation-20261231}"
RUN="${ANDROID_USB_SERIAL_RUN_DIR:-$BASE/run}"
STATE="${ANDROID_USB_SERIAL_STATE_DIR:-$BASE/state}"
LOG="$BASE/g1r-interactive-${MODE}-$(date -u +%Y%m%dT%H%M%SZ).log"
LIST="${ANDROID_USB_SERIAL_SERIALUSB_LIST:-$HOME/experiments/serialusb-a4t/serialusb-list}"
PTYSERIAL="${ANDROID_USB_SERIAL_PTYSERIAL:-$BASE/bin/ptyserial-launch.sh}"
BRIDGE_LIB="${ANDROID_USB_SERIAL_BRIDGE_LIB_DIR:-$BASE/bridge/bin}"
BATCH="g1r-${MODE}-$(date -u +%Y%m%dT%H%M%SZ)-$$"

export PATH="$PREFIX/bin:$PATH"
export ANDROID_USB_SERIAL_RUN_DIR="$RUN"
export ANDROID_USB_SERIAL_STATE_DIR="$STATE"
export ANDROID_USB_SERIAL_SERIALUSB_LIST="$LIST"
export ANDROID_USB_SERIAL_PTYSERIAL="$PTYSERIAL"
export ANDROID_USB_SERIAL_BRIDGE_LIB_DIR="$BRIDGE_LIB"
export ANDROID_USB_SERIAL_TERMUX_USB="${ANDROID_USB_SERIAL_TERMUX_USB:-$PREFIX/bin/termux-usb}"

mkdir -p "$RUN" "$STATE" "$BASE/bin"
chmod 700 "$RUN" "$STATE"

ipc() {
  python3 - "$1" <<'PY'
import json, os, socket, sys
req = json.loads(sys.argv[1])
sock_path = os.path.join(os.environ["ANDROID_USB_SERIAL_RUN_DIR"], "manager.sock")
s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
s.settimeout(30)
s.connect(sock_path)
s.sendall((json.dumps(req) + "\n").encode())
buf = b""
while b"\n" not in buf:
    chunk = s.recv(65536)
    if not chunk:
        break
    buf += chunk
print(buf.decode().rstrip())
s.close()
PY
}

cleanup_owned() {
  [[ -n "${MGR_PID:-}" ]] && kill -TERM "$MGR_PID" 2>/dev/null || true
  wait "$MGR_PID" 2>/dev/null || true
}

trap cleanup_owned EXIT

exec > >(tee -a "$LOG") 2>&1
echo "=== G1-R interactive mode=$MODE $(date -u +%Y-%m-%dT%H:%M:%SZ) ==="
echo "BASE=$BASE RUN=$RUN STATE=$STATE LOG=$LOG BATCH=$BATCH"

[[ -x "$MGR_ROOT/bin/android_usb_serial_manager" ]] || { echo "Missing manager binary"; exit 1; }
[[ -x "$PTYSERIAL" ]] || echo "WARN: launcher $PTYSERIAL missing"

if [[ -f "$RUN/manager.lock" ]] || [[ -S "$RUN/manager.sock" ]]; then
  echo "BLOCKER: run dir already has manager runtime; clear or use another G1R_EXPERIMENT_DIR"
  exit 2
fi

"$MGR_ROOT/bin/android_usb_serial_manager" &
MGR_PID=$!
sleep 1
ipc '{"ipc_version":1,"id":"ping","method":"PING","params":{}}' | grep -q '"ok":true' || { echo "Manager not responsive"; exit 1; }

echo ""
echo "Connect CPX (0x239A:0x8018). When ready for USB permission, press Enter."
read -r _
echo "Issuing ONE provision=true (batch $BATCH)..."
PROV=$(ipc "{\"ipc_version\":1,\"id\":\"prov\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":true,\"provision_batch\":\"$BATCH\"}}")
echo "$PROV"

case "$MODE" in
  shutdown|liveness|restart)
    echo "Waiting up to 120s for pty_active..."
    for i in $(seq 1 24); do
      ST=$(ipc '{"ipc_version":1,"id":"st","method":"GET_STATUS","params":{}}')
      echo "poll $i: $ST"
      echo "$ST" | grep -q '"pty_active"' && break
      sleep 5
    done
    ;;
  unplug)
    echo "After bridge is active, you will be asked to unplug CPX."
    for i in $(seq 1 24); do
      ST=$(ipc '{"ipc_version":1,"id":"st","method":"GET_STATUS","params":{}}')
      echo "$ST" | grep -q '"pty_active"' && break
      sleep 5
    done
    echo "Unplug CPX now, then press Enter."
    read -r _
    ST=$(ipc '{"ipc_version":1,"id":"st2","method":"GET_STATUS","params":{}}')
    echo "$ST"
    LP=$(ipc '{"ipc_version":1,"id":"lp","method":"LIST_PORTS","params":{"provision":false}}')
    echo "$LP"
  ;;
esac

case "$MODE" in
  shutdown)
    echo "Sending SIGTERM to manager (owned PID $MGR_PID)..."
    kill -TERM "$MGR_PID"
    wait "$MGR_PID" || true
    MGR_PID=""
    echo "Observe ptyserial exit / GOODBYE in bridge stderr if present."
    ;;
  restart)
    echo "SIGKILL manager (simulate crash); bridges should survive..."
    kill -KILL "$MGR_PID"
    wait "$MGR_PID" 2>/dev/null || true
    MGR_PID=""
    sleep 2
    "$MGR_ROOT/bin/android_usb_serial_manager" &
    MGR_PID=$!
    sleep 1
    ipc '{"ipc_version":1,"id":"ping2","method":"PING","params":{}}'
    LP=$(ipc '{"ipc_version":1,"id":"lp","method":"LIST_PORTS","params":{"provision":false}}')
    echo "LIST_PORTS after restart: $LP"
    ;;
  liveness)
  LP=$(ipc '{"ipc_version":1,"id":"lp","method":"LIST_PORTS","params":{"provision":false}}')
    echo "LIST_PORTS: $LP"
    echo "Leave bridge running; verify discovery / GET_STATUS stability manually."
    MGR_PID=""
    ;;
esac

echo "Done. Log: $LOG"