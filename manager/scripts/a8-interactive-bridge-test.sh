#!/data/data/com.termux/files/usr/bin/bash
# A8 interactive bridge registration test — run in Termux on the tablet (not over SSH).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../../.." && pwd)"
BASE="${A8_EXPERIMENT_DIR:-$HOME/experiments/a8-manager-20261231}"
RUN="${ANDROID_USB_SERIAL_RUN_DIR:-$HOME/.android_usb_serial/run}"
STATE="${ANDROID_USB_SERIAL_STATE_DIR:-$HOME/.android_usb_serial/state}"
if [[ -n "${A8_EXPERIMENT_DIR:-}" ]]; then
  RUN="${ANDROID_USB_SERIAL_RUN_DIR:-$BASE/run}"
  STATE="${ANDROID_USB_SERIAL_STATE_DIR:-$BASE/state}"
fi
LOG="${A8_LOG_FILE:-$BASE/a8-interactive-$(date -u +%Y%m%dT%H%M%SZ).log}"
LAUNCHER_LOG="$STATE/provision_launcher_last.log"
LIST="${ANDROID_USB_SERIAL_SERIALUSB_LIST:-$HOME/.local/bin/serialusb-list}"
MANAGER_BIN="${ANDROID_USB_SERIAL_MANAGER_BIN:-$HOME/.local/bin/android_usb_serial_manager}"
if [[ ! -x "$MANAGER_BIN" && -x "$REPO_ROOT/manager/bin/android_usb_serial_manager" ]]; then
  MANAGER_BIN="$REPO_ROOT/manager/bin/android_usb_serial_manager"
fi
# Launcher wrapper exports RUN_DIR / manager.sock for termux-callback child.
PTYSERIAL="${ANDROID_USB_SERIAL_PTYSERIAL:-$HOME/.local/bin/ptyserial-launch.sh}"
BRIDGE_LIB="${ANDROID_USB_SERIAL_BRIDGE_LIB_DIR:-$HOME/.local/lib/android_usb_serial}"
REAL_PTYSERIAL="${A8_PTYSERIAL_BIN:-$HOME/.local/bin/ptyserial}"
if [[ -n "${A8_EXPERIMENT_DIR:-}" ]]; then
  PTYSERIAL="${ANDROID_USB_SERIAL_PTYSERIAL:-$BASE/bin/ptyserial-launch.sh}"
  BRIDGE_LIB="${ANDROID_USB_SERIAL_BRIDGE_LIB_DIR:-$BASE/bridge/bin}"
  REAL_PTYSERIAL="${A8_PTYSERIAL_BIN:-$BASE/bridge/ptyserial}"
fi
BATCH="interactive-$(date -u +%Y%m%dT%H%M%SZ)-$$"

export PATH="$PREFIX/bin:$PATH"
export ANDROID_USB_SERIAL_RUN_DIR="$RUN"
export ANDROID_USB_SERIAL_STATE_DIR="$STATE"
export ANDROID_USB_SERIAL_SERIALUSB_LIST="$LIST"
export ANDROID_USB_SERIAL_PTYSERIAL="$PTYSERIAL"
export ANDROID_USB_SERIAL_BRIDGE_LIB_DIR="$BRIDGE_LIB"
export ANDROID_USB_SERIAL_TERMUX_USB="${ANDROID_USB_SERIAL_TERMUX_USB:-$PREFIX/bin/termux-usb}"

mkdir -p "$RUN" "$STATE" "$BASE"
chmod 700 "$RUN" "$STATE"

if [[ "${A8_PREP_ONLY:-0}" == "1" ]]; then
  echo "=== A8_PREP_ONLY: validation only (no provision) ==="
  echo "RUN_DIR=$RUN"
  echo "STATE_DIR=$STATE"
  echo "manager.sock=$RUN/manager.sock"
  echo "Manager: $MANAGER_BIN"
  echo "ptyserial (launcher): $PTYSERIAL"
  echo "ptyserial (binary): $REAL_PTYSERIAL"
  [[ -x "$MANAGER_BIN" ]] || { echo "MISSING manager binary"; exit 1; }
  [[ -x "$REAL_PTYSERIAL" ]] || { echo "MISSING bridge ptyserial"; exit 1; }
  [[ -x "$PTYSERIAL" ]] || { echo "MISSING ptyserial launcher wrapper"; exit 1; }
  if strings "$REAL_PTYSERIAL" 2>/dev/null | grep -q 'REGISTER_BRIDGE'; then
    echo "OK: ptyserial embeds A8 manager IPC (REGISTER_BRIDGE)"
  else
    echo "WARN: REGISTER_BRIDGE string not found in ptyserial"
  fi
  echo "Prep complete. Run in Termux without A8_PREP_ONLY=1 for interactive provisioning."
  exit 0
fi

exec > >(tee -a "$LOG") 2>&1
echo "=== A8 interactive bridge test $(date -u +%Y-%m-%dT%H:%M:%SZ) ==="
echo "RUN_DIR=$RUN"
echo "STATE_DIR=$STATE"
echo "LOG=$LOG"
echo "PROVISION_BATCH=$BATCH"
echo "Manager: $MANAGER_BIN"
echo "ptyserial (launcher): $PTYSERIAL"
echo "ptyserial (binary): $REAL_PTYSERIAL"
echo "manager.sock: $RUN/manager.sock"
echo ""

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

echo "--- Surviving bridge / manager conflict check ---"
if pgrep -f "${REAL_PTYSERIAL}\$" 2>/dev/null || pgrep -f "${BASE}/bridge/ptyserial\$" 2>/dev/null; then
  echo "ERROR: existing ptyserial process(es) detected."
  echo "Resolve conflicts manually before running A8 (do not kill unrelated bridges)."
  exit 2
fi
if [[ -f "$RUN/manager.pid" ]]; then
  oldpid="$(cat "$RUN/manager.pid" 2>/dev/null || true)"
  if [[ -n "$oldpid" ]] && kill -0 "$oldpid" 2>/dev/null; then
    echo "Manager already running on RUN_DIR (pid $oldpid)."
    MGR_PID="$oldpid"
  fi
fi

if [[ -z "$MGR_PID" ]]; then
  "$MANAGER_BIN" &
  MGR_PID=$!
  STARTED_BY_SCRIPT=1
  echo "Started manager pid $MGR_PID"
  for _ in $(seq 1 50); do
    [[ -f "$RUN/manager.pid" ]] && break
    sleep 0.1
  done
  sleep 1
fi

echo "--- PING ---"
ipc '{"ipc_version":1,"id":"a8-ping","method":"PING","params":{}}'

echo ""
echo "--- Stage 1 CPX classification (4s refresh) ---"
sleep 4
ipc '{"ipc_version":1,"id":"a8-gs0","method":"GET_STATUS","params":{}}'

echo ""
echo "--- LIST_PORTS provision=false ---"
ipc '{"ipc_version":1,"id":"a8-lp0","method":"LIST_PORTS","params":{"provision":false}}'

echo ""
echo "=== Wait for CDC candidate (plug CPX if needed; stage1 ~4s refresh) ==="
CANDIDATE_OK=0
for _w in $(seq 1 30); do
  GS_WAIT="$(ipc '{"ipc_version":1,"id":"a8-wait","method":"GET_STATUS","params":{}}')"
  if echo "$GS_WAIT" | grep -q '"state":"candidate"'; then
    CANDIDATE_OK=1
    echo "$GS_WAIT"
    break
  fi
  if echo "$GS_WAIT" | grep -qE '"state":"(pty_active|bridge_starting)"'; then
    CANDIDATE_OK=1
    echo "$GS_WAIT"
    break
  fi
  sleep 2
done
if [[ "$CANDIDATE_OK" != "1" ]]; then
  echo "WARN: No candidate yet — provision stays armed until replug (manager) or timeout."
fi

echo ""
echo "=== provision=true (batch=$BATCH) ==="
echo "Approve USB permission when prompted (after termux-usb -r runs)."
ipc "{\"ipc_version\":1,\"id\":\"a8-lp1\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":true,\"provision_batch\":\"$BATCH\"}}"

do_provision_if_candidate() {
  local batch_retry="interactive-$(date -u +%Y%m%dT%H%M%SZ)-$$-r"
  echo "--- Re-provision (candidate, no LIST_PORTS PTY) batch=$batch_retry ---"
  ipc "{\"ipc_version\":1,\"id\":\"a8-lpR\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":true,\"provision_batch\":\"$batch_retry\"}}"
}

PTY_ACTIVE=0
REG_ID=""
PTY_PATH=""
for n in $(seq 1 40); do
  sleep 5
  echo ""
  echo "--- poll $n ($(date -u +%H:%M:%SZ)) ---"
  ipc '{"ipc_version":1,"id":"a8-pingm","method":"PING","params":{}}'
  GS="$(ipc '{"ipc_version":1,"id":"a8-gsm","method":"GET_STATUS","params":{}}')"
  LP="$(ipc '{"ipc_version":1,"id":"a8-lpm","method":"LIST_PORTS","params":{"provision":false}}')"
  echo "GET_STATUS: $GS"
  echo "LIST_PORTS: $LP"
  if echo "$GS" | grep -q '"state":"candidate"' && ! echo "$LP" | grep -q '"/dev/pts/'; then
    do_provision_if_candidate "$GS"
  fi
  if echo "$GS" | grep -q '"state":"pty_active"'; then
    PTY_ACTIVE=1
  fi
  if echo "$GS" | grep -q '0x239A' && echo "$GS" | grep -q '0x8018'; then
    :
  fi
  if echo "$LP" | grep -q '"/dev/pts/'; then
    PTY_PATH="$(echo "$LP" | python3 -c "import json,sys; r=json.loads(sys.stdin.read()); p=r.get('result',{}).get('ports',[]); print(p[0]['pty_path'] if p else '')" 2>/dev/null || true)"
    REG_ID="$(echo "$LP" | python3 -c "import json,sys; r=json.loads(sys.stdin.read()); p=r.get('result',{}).get('ports',[]); print(p[0].get('registration_id','') if p else '')" 2>/dev/null || true)"
  fi
  if [[ "$PTY_ACTIVE" == "1" && -n "$PTY_PATH" ]]; then
    echo ""
    echo "=== A8 SUCCESS (pending USER-VERIFIED) ==="
    echo "registration_id=$REG_ID"
    echo "pty_path=$PTY_PATH"
    echo "Full log: $LOG"
    exit 0
  fi
  if echo "$GS" | grep -q '"state":"failed"'; then
    echo "=== FAILED ==="
    [[ -f "$LAUNCHER_LOG" ]] && cat "$LAUNCHER_LOG"
    exit 1
  fi
done

echo ""
echo "=== TIMEOUT: pty_active / LIST_PORTS PTY not observed in 200s ==="
[[ -f "$LAUNCHER_LOG" ]] && { echo "--- provision_launcher_last.log ---"; cat "$LAUNCHER_LOG"; }
echo "Full log: $LOG"
exit 1