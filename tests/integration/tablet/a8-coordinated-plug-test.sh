#!/data/data/com.termux/files/usr/bin/bash
# Multi-cycle unplug/replug + provision. Countdown before every cable action (SSH-safe).
set -euo pipefail
source "${HOME}/.config/android_usb_serial/env.sh"
export PATH="$HOME/.local/bin:$PREFIX/bin:$PATH"
# Prefer launch wrapper (termux-callback env); manager needs an executable path (not PATH lookup).
_LAUNCH_SH="$HOME/.local/bin/ptyserial-launch.sh"
if [[ -x "$_LAUNCH_SH" ]]; then
  export ANDROID_USB_SERIAL_PTYSERIAL="$_LAUNCH_SH"
elif [[ -x "${HOME}/.local/bin/ptyserial" ]]; then
  export ANDROID_USB_SERIAL_PTYSERIAL="${HOME}/.local/bin/ptyserial"
else
  echo "ERROR: no PTY launcher under ~/.local/bin (ptyserial-launch.sh or ptyserial)" >&2
  exit 1
fi
echo "PTY launcher: $ANDROID_USB_SERIAL_PTYSERIAL"

COUNTDOWN_SEC="${A8_COORD_COUNTDOWN_SEC:-15}"
COORD_PLUG_ROUNDS="${A8_COORD_PLUG_ROUNDS:-2}"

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

countdown_cable() {
  local action="$1"
  local headline="$2"
  local tick_msg="$3"
  local final_msg="$4"
  local s
  action_banner "${headline}"
  for (( s = COUNTDOWN_SEC; s >= 1; s-- )); do
    echo "*** ${tick_msg} IN ${s} ... ***" >&2
    sleep 1
  done
  action_banner "${final_msg}"
}

countdown_unplug() {
  local label="${1:-}"
  countdown_cable UNPLUG \
    "${label}UNPLUG THE CPX in ${COUNTDOWN_SEC}s (remove USB from tablet)" \
    "UNPLUG CPX" \
    "UNPLUG THE CPX USB CABLE FROM THE TABLET NOW"
}

# Start state: device should already be unplugged (no cable action — just time to read the banner).
countdown_confirm_unplugged() {
  local label="${1:-}"
  local s
  action_banner "${label}START UNPLUGGED — keep CPX disconnected; confirming empty bus in ${COUNTDOWN_SEC}s"
  for (( s = COUNTDOWN_SEC; s >= 1; s-- )); do
    echo "*** STAY UNPLUGGED (${s}) — plug comes later ***" >&2
    sleep 1
  done
  action_banner "Checking bus is empty (CPX should still be unplugged)"
}

countdown_plug() {
  local label="${1:-}"
  countdown_cable PLUG \
    "${label}PLUG THE CPX in ${COUNTDOWN_SEC}s (connect USB to tablet)" \
    "PLUG CPX" \
    "PLUG THE CPX USB CABLE INTO THE TABLET NOW"
}

termux_bus_empty() {
  local out
  out="$(termux-usb -l 2>/dev/null || true)"
  [[ -z "$out" ]] && return 0
  [[ "$out" =~ ^[[:space:]]*\[[[:space:]]*\][[:space:]]*$ ]] && return 0
  return 1
}

wait_empty_bus() {
  local deadline=$((SECONDS + 90))
  local n=0
  while (( SECONDS < deadline )); do
    n=$((n + 1))
    echo "--- wait empty $n (termux-usb -l + GET_STATUS) ---"
    termux-usb -l 2>/dev/null || echo "(termux-usb empty)"
    ipc '{"ipc_version":1,"id":"tu","method":"GET_STATUS","params":{}}'
    if termux_bus_empty; then
      local gs
      gs="$(ipc '{"ipc_version":1,"id":"tue","method":"GET_STATUS","params":{}}')"
      if echo "$gs" | grep -Fq '"devices":[]'; then
        echo "OK: bus empty"
        return 0
      fi
    fi
    if (( n == 1 || n % 3 == 0 )); then
      action_banner "STILL WAITING — UNPLUG THE CPX (need termux-usb [] and GET_STATUS devices=[])"
    fi
    sleep 3
  done
  echo "ERROR: bus not empty after 90s"
  return 1
}

wait_candidate() {
  local deadline=$((SECONDS + 90))
  local n=0
  while (( SECONDS < deadline )); do
    n=$((n + 1))
    echo "--- wait candidate $n ---"
    termux-usb -l 2>/dev/null || echo "(termux-usb empty)"
    local gs
    gs="$(ipc '{"ipc_version":1,"id":"tr","method":"GET_STATUS","params":{}}')"
    echo "$gs"
    if echo "$gs" | grep -q '"state":"candidate"'; then
      echo "OK: candidate visible"
      return 0
    fi
    if (( n == 1 || n % 3 == 0 )); then
      action_banner "STILL WAITING — PLUG THE CPX NOW (need state=candidate in GET_STATUS above)"
    fi
    sleep 3
  done
  echo "ERROR: no candidate after 90s"
  return 1
}

provision_until_port() {
  local tag="$1"
  local BATCH="coord-${tag}-$(date -u +%Y%m%dT%H%M%SZ)-$$"
  action_banner "TAP USB ALLOW ON THE TABLET when the dialog appears (${tag} batch=$BATCH)"
  ipc "{\"ipc_version\":1,\"id\":\"tp\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":true,\"provision_batch\":\"$BATCH\"}}"

  local i GS LP RB
  for i in $(seq 1 20); do
    sleep 4
    echo "--- ${tag} poll $i ---"
    GS="$(ipc '{"ipc_version":1,"id":"tg","method":"GET_STATUS","params":{}}')"
    LP="$(ipc '{"ipc_version":1,"id":"tl","method":"LIST_PORTS","params":{"provision":false}}')"
    echo "GET_STATUS: $GS"
    echo "LIST_PORTS: $LP"
    if echo "$LP" | grep -q '"/dev/pts/'; then
      echo "=== ${tag} PROVISION SUCCESS ==="
      return 0
    fi
    if echo "$GS" | grep -q '"state":"bridge_starting"'; then
      if (( i <= 3 || i % 2 == 0 )); then
        action_banner "TAP USB ALLOW ON THE TABLET (still bridge_starting — ${tag})"
      fi
    fi
    if echo "$GS" | grep -qE '"state":"(candidate|failed)"' && ! echo "$LP" | grep -q '"/dev/pts/'; then
      RB="${BATCH}-r$i"
      echo "--- reprovision $RB ---"
      ipc "{\"ipc_version\":1,\"id\":\"tpr\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":true,\"provision_batch\":\"$RB\"}}"
    fi
  done

  echo "ERROR: ${tag} provision timeout"
  if [[ -f "$ANDROID_USB_SERIAL_STATE_DIR/provision_launcher_last.log" ]]; then
    echo "--- provision_launcher_last.log ---"
    cat "$ANDROID_USB_SERIAL_STATE_DIR/provision_launcher_last.log"
  fi
  return 1
}

MGR_PID=""
cleanup() {
  if [[ -n "$MGR_PID" ]] && kill -0 "$MGR_PID" 2>/dev/null; then
    kill -TERM "$MGR_PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT

kill -TERM "$(cat "$ANDROID_USB_SERIAL_RUN_DIR/manager.pid" 2>/dev/null)" 2>/dev/null || true
sleep 2
"$HOME/.local/bin/android_usb_serial_manager" &
MGR_PID=$!
sleep 3
echo "MANAGER_PID=$MGR_PID"
echo "Plan: empty → plug×${COORD_PLUG_ROUNDS} (provision each) → unplug after each → final empty"

# --- Initial: normally unplugged already (no unplug countdown) ---
action_banner "PHASE 0: begin with CPX UNPLUGGED — script will ask you to PLUG later"
countdown_confirm_unplugged "PHASE 0: "
wait_empty_bus

round=1
while (( round <= COORD_PLUG_ROUNDS )); do
  echo ""
  action_banner "PHASE ${round}A: plug + provision (round ${round}/${COORD_PLUG_ROUNDS})"
  countdown_plug "PHASE ${round}A: "
  wait_candidate
  provision_until_port "r${round}"

  echo ""
  action_banner "PHASE ${round}B: unplug after round ${round}"
  countdown_unplug "PHASE ${round}B: "
  wait_empty_bus
  echo "=== ROUND ${round} COMPLETE (plug + unplug) ==="
  round=$((round + 1))
done

action_banner "ALL PHASES COMPLETE: unplugged → plugged → unplugged ×${COORD_PLUG_ROUNDS} — final state empty"
echo "=== FULL SUCCESS ==="
exit 0