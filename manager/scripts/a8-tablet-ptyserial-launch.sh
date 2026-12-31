#!/data/data/com.termux/files/usr/bin/bash
# Deploy to $A8_EXPERIMENT_DIR/bin/ptyserial-launch.sh — termux-usb -e target for isolated IPC.
set -euo pipefail
A8_BASE="${A8_EXPERIMENT_DIR:-$HOME/experiments/a8-manager-20261231}"
export ANDROID_USB_SERIAL_RUN_DIR="${ANDROID_USB_SERIAL_RUN_DIR:-$A8_BASE/run}"
export ANDROID_USB_SERIAL_MANAGER_SOCK="${ANDROID_USB_SERIAL_MANAGER_SOCK:-$A8_BASE/run/manager.sock}"
export LD_LIBRARY_PATH="${A8_BASE}/bridge/bin:${LD_LIBRARY_PATH:-}"
exec "${A8_BASE}/bridge/ptyserial" "$@"