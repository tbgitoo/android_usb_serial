#!/data/data/com.termux/files/usr/bin/bash
# A7 interactive USB provisioning smoke test — run in Termux on the tablet (not over SSH).
# Uses isolated experiment paths only; does not touch ~/.android_usb_serial/run.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MGR_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
BASE="$(cd "$MGR_ROOT/.." && pwd)"
RUN="${A7_RUN_DIR:-$BASE/run-interactive}"
STATE="${A7_STATE_DIR:-$BASE/state-interactive}"
LOG="$BASE/a7-interactive-$(date -u +%Y%m%dT%H%M%SZ).log"
LAUNCHER_LOG="$STATE/provision_launcher_last.log"
LIST="${ANDROID_USB_SERIAL_SERIALUSB_LIST:-$HOME/experiments/serialusb-a4t/serialusb-list}"
PTYSERIAL="${ANDROID_USB_SERIAL_PTYSERIAL:-$HOME/experiments/android_usb_serial-zombiefix-20261230/bridge/ptyserial}"
BRIDGE_LIB="${ANDROID_USB_SERIAL_BRIDGE_LIB_DIR:-$HOME/experiments/android_usb_serial-zombiefix-20261230/bridge/bin}"
BATCH="interactive-$(date -u +%Y%m%dT%H%M%SZ)-$$"

export PATH="$PREFIX/bin:$PATH"
export ANDROID_USB_SERIAL_RUN_DIR="$RUN"
export ANDROID_USB_SERIAL_STATE_DIR="$STATE"
export ANDROID_USB_SERIAL_SERIALUSB_LIST="$LIST"
export ANDROID_USB_SERIAL_PTYSERIAL="$PTYSERIAL"
export ANDROID_USB_SERIAL_BRIDGE_LIB_DIR="$BRIDGE_LIB"
export ANDROID_USB_SERIAL_TERMUX_USB="${ANDROID_USB_SERIAL_TERMUX_USB:-$PREFIX/bin/termux-usb}"

mkdir -p "$RUN" "$STATE"
chmod 700 "$RUN" "$STATE"

exec > >(tee -a "$LOG") 2>&1
echo "=== A7 interactive provision test $(date -u +%Y-%m-%dT%H:%M:%SZ) ==="
echo "RUN_DIR=$RUN"
echo "STATE_DIR=$STATE"
echo "LOG=$LOG"
echo "PROVISION_BATCH=$BATCH"
echo "Manager binary: $MGR_ROOT/bin/android_usb_serial_manager"
echo "termux-usb: $ANDROID_USB_SERIAL_TERMUX_USB"
echo "ptyserial: $PTYSERIAL"
echo ""

ipc() {
  python3 - "$1" <<'PY'
import json, os, socket, sys
req = json.loads(sys.argv[1])
sock_path = os.path.join(os.environ["ANDROID_USB_SERIAL_RUN_DIR"], "manager.sock")
s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
s.settimeout(15)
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

MGR_PID=""
STARTED_BY_SCRIPT=0

cleanup() {
  if [[ "$STARTED_BY_SCRIPT" == "1" && -n "$MGR_PID" ]] && kill -0 "$MGR_PID" 2>/dev/null; then
    echo ""
    echo "--- Shutting down manager pid $MGR_PID (started by this script) ---"
    kill -TERM "$MGR_PID" 2>/dev/null || true
    for _ in $(seq 1 50); do
      kill -0 "$MGR_PID" 2>/dev/null || break
      sleep 0.1
    done
  fi
}
trap cleanup EXIT

if [[ -f "$RUN/manager.pid" ]]; then
  oldpid="$(cat "$RUN/manager.pid" 2>/dev/null || true)"
  if [[ -n "$oldpid" ]] && kill -0 "$oldpid" 2>/dev/null; then
    echo "Manager already running on isolated RUN_DIR (pid $oldpid). Using existing instance."
    echo "Stop it first if you want a fresh run: kill -TERM $oldpid"
    MGR_PID="$oldpid"
  fi
fi

if [[ -z "$MGR_PID" ]]; then
  cd "$MGR_ROOT"
  ./bin/android_usb_serial_manager &
  MGR_PID=$!
  STARTED_BY_SCRIPT=1
  echo "Started manager pid $MGR_PID"
  for _ in $(seq 1 50); do
    [[ -f "$RUN/manager.pid" ]] && break
    sleep 0.1
  done
  sleep 1
fi

echo "--- Stage 1: serialusb-list (CPX check) ---"
"$LIST" | python3 -c "import json,sys; d=json.load(sys.stdin); print('devices:', len(d.get('devices',[]))); [print(' ',x.get('path'), hex(x.get('vendor_id',0)), hex(x.get('product_id',0))) for x in d.get('devices',[])]"

echo ""
echo "--- PING ---"
ipc '{"ipc_version":1,"id":"a7i-ping","method":"PING","params":{}}'

echo ""
echo "--- GET_STATUS (wait for Stage 1 refresh) ---"
sleep 4
ipc '{"ipc_version":1,"id":"a7i-gs0","method":"GET_STATUS","params":{}}'

echo ""
echo "--- LIST_PORTS provision=false ---"
ipc '{"ipc_version":1,"id":"a7i-lp0","method":"LIST_PORTS","params":{"provision":false}}'

GS_CAND="$(ipc '{"ipc_version":1,"id":"a7i-gs1","method":"GET_STATUS","params":{}}')"
if [[ "$GS_CAND" != *'"state":"candidate"'* ]]; then
  echo ""
  echo "WARN: No CDC-ACM candidate in GET_STATUS. Connect Adafruit CPX and re-run."
  echo "$GS_CAND"
fi

echo ""
echo "=== LIST_PORTS provision=true (once) batch=$BATCH ==="
echo "Watch the tablet screen for a USB permission dialog (may or may not appear)."
echo "If prompted, tap Allow. Waiting up to 130s for state changes..."
ipc "{\"ipc_version\":1,\"id\":\"a7i-lp1\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":true,\"provision_batch\":\"$BATCH\"}}"

PROVISION_OK=0
PTYSEEN=0
for n in $(seq 1 26); do
  sleep 5
  echo ""
  echo "--- poll $n ($(date -u +%H:%M:%S)) ---"
  ipc '{"ipc_version":1,"id":"a7i-pingm","method":"PING","params":{}}'
  GS="$(ipc '{"ipc_version":1,"id":"a7i-gsm","method":"GET_STATUS","params":{}}')"
  echo "$GS"
  if echo "$GS" | grep -qE '"state":"(bridge_starting|authorization_pending)"'; then
    PROVISION_OK=1
  fi
  if ps 2>/dev/null | grep -E '[t]ermux-usb|[p]tyserial|[t]ermux-callback' ; then
    echo "(termux/pty processes above)"
    PTYSEEN=1
    PROVISION_OK=1
  else
    echo "(no termux-usb / ptyserial in ps)"
  fi
  if echo "$GS" | grep -q '"state":"failed"'; then
  echo ""
  echo "=== PROVISION FAILED (manager state) ==="
  echo "$GS" | python3 -c "import json,sys; r=json.loads(sys.stdin.read()); d=r.get('result',{}).get('devices',[]); [print('last_error:',x.get('last_error')) for x in d]" 2>/dev/null || true
  if [[ -f "$LAUNCHER_LOG" ]]; then
    echo "--- provision_launcher_last.log ---"
    cat "$LAUNCHER_LOG"
  fi
  echo "Full log: $LOG"
  exit 1
  fi
  if echo "$GS" | grep -q '"state":"authorization_denied"'; then
    echo "=== authorization_denied ==="
    [[ -f "$LAUNCHER_LOG" ]] && cat "$LAUNCHER_LOG"
    exit 1
  fi
done

echo ""
if [[ "$PTYSEEN" == "1" ]] || [[ "$PROVISION_OK" == "1" ]]; then
  echo "=== PROVISION PARTIAL SUCCESS (A7): launcher/bridge process activity observed ==="
  echo "Note: LIST_PORTS ports[] may still be empty until A8 registers the bridge."
else
  echo "=== INCONCLUSIVE: no failed state but no bridge activity seen in 130s ==="
  [[ -f "$LAUNCHER_LOG" ]] && { echo "--- provision_launcher_last.log ---"; cat "$LAUNCHER_LOG"; }
fi
echo "Full log: $LOG"
echo "Report this output (and whether Android showed a permission dialog) to your maintainer."