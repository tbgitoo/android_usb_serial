#!/data/data/com.termux/files/usr/bin/bash
# A10 — Arduino CLI + patched serial-discovery with real CPX (tablet; SSH-safe prompts).
set -euo pipefail
source "${HOME}/.config/android_usb_serial/env.sh"
export PATH="$HOME/.local/bin:$PREFIX/bin:$PATH"
CFG="${A10_ARDUINO_CLI_CONFIG:-$HOME/.config/arduino-cli/arduino-cli.yaml}"
CLI="${A10_ARDUINO_CLI:-$HOME/.local/bin/arduino-cli}"
COUNTDOWN_SEC="${A10_COUNTDOWN_SEC:-15}"
RUN_DIR="${ANDROID_USB_SERIAL_RUN_DIR:-$HOME/.android_usb_serial/run}"
SOCK="$RUN_DIR/manager.sock"

action_banner() {
  local msg="$1"
  printf '\a\a\a' 2>/dev/null || true
  echo "" >&2
  local i
  for i in 1 2 3 4 5; do
    echo ">>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>" >&2
  done
  echo ">>> ${msg}" >&2
  for i in 1 2 3 4 5; do
    echo ">>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>" >&2
  done
  echo "" >&2
}

countdown_plug() {
  local s
  action_banner "PLUG CPX in ${COUNTDOWN_SEC}s — USB Allow may appear during board list"
  for (( s = COUNTDOWN_SEC; s >= 1; s-- )); do
    echo "*** PLUG CPX IN ${s} ... ***" >&2
    sleep 1
  done
  action_banner "PLUG CPX NOW"
}

countdown_unplug() {
  local s
  action_banner "UNPLUG CPX in ${COUNTDOWN_SEC}s after port seen"
  for (( s = COUNTDOWN_SEC; s >= 1; s-- )); do
    echo "*** UNPLUG CPX IN ${s} ... ***" >&2
    sleep 1
  done
  action_banner "UNPLUG CPX NOW"
}

ensure_manager() {
  if [[ -S "$SOCK" ]]; then
    echo "Manager socket present: $SOCK"
    return 0
  fi
  echo "Starting production manager (no socket at $SOCK)"
  "$HOME/.local/bin/android_usb_serial_manager" &
  local i
  for i in $(seq 1 15); do
    [[ -S "$SOCK" ]] && return 0
    sleep 1
  done
  echo "ERROR: manager.sock not created" >&2
  exit 1
}

ipc() {
  python3 - "$1" <<'PY'
import json, os, socket, sys
req = json.loads(sys.argv[1])
sock_path = os.path.join(os.environ["ANDROID_USB_SERIAL_RUN_DIR"], "manager.sock")
s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
s.settimeout(20)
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

board_list_json() {
  (cd /tmp && "$CLI" board list --config-file "$CFG" --format json 2>&1)
}

echo "A10 CPX discovery test"
echo "CLI=$CLI"
echo "CONFIG=$CFG"
ensure_manager
ipc '{"ipc_version":1,"id":"ping","method":"PING","params":{}}'

action_banner "PHASE 1: empty bus — board list (no CPX)"
termux-usb -l 2>/dev/null || true
EMPTY_JSON="$(board_list_json || true)"
echo "$EMPTY_JSON"
if echo "$EMPTY_JSON" | grep -q '/dev'; then
  echo "WARN: empty-bus JSON mentions /dev" >&2
fi
if echo "$EMPTY_JSON" | grep -qi 'permission denied'; then
  echo "ERROR: /dev enumeration still failing" >&2
  exit 1
fi

countdown_plug
action_banner "PHASE 2: board list — TAP USB ALLOW if prompted"
FOUND_PTYS=""
for i in $(seq 1 12); do
  echo "--- board list poll $i ---"
  termux-usb -l 2>/dev/null || true
  ipc '{"ipc_version":1,"id":"gs","method":"GET_STATUS","params":{}}' || true
  OUT="$(board_list_json || true)"
  echo "$OUT"
  if echo "$OUT" | grep -qE '"/dev/pts/[0-9]+"'; then
    FOUND_PTYS="$(echo "$OUT" | grep -oE '"/dev/pts/[0-9]+"' | head -1 | tr -d '"')"
    echo "=== PORT DISCOVERED: $FOUND_PTYS ==="
    break
  fi
  if (( i <= 4 || i % 2 == 0 )); then
    action_banner "Waiting for PTY in board list (poll $i) — Allow USB if dialog visible"
  fi
  sleep 5
done

if [[ -z "$FOUND_PTYS" ]]; then
  echo "ERROR: no /dev/pts in board list after polls" >&2
  exit 1
fi

echo "--- LIST_PORTS ---"
ipc '{"ipc_version":1,"id":"lp","method":"LIST_PORTS","params":{"provision":false}}'

countdown_unplug
action_banner "PHASE 3: after unplug — board list should drop port"
for i in $(seq 1 8); do
  sleep 4
  echo "--- removal poll $i ---"
  termux-usb -l 2>/dev/null || true
  OUT="$(board_list_json || true)"
  echo "$OUT"
  if ! echo "$OUT" | grep -qE '"/dev/pts/[0-9]+"'; then
    echo "=== REMOVE OK: no PTY in board list ==="
    echo "=== A10 CPX DISCOVERY SUCCESS ==="
    exit 0
  fi
done

echo "ERROR: PTY still listed after unplug" >&2
exit 1