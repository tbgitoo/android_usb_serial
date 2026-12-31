#!/data/data/com.termux/files/usr/bin/bash
# termux-usb -e callback target for production manager (canonical runtime paths).
set -euo pipefail
HOME="${HOME:?}"
CONFIG="${HOME}/.config/android_usb_serial/env.sh"
if [ -f "$CONFIG" ]; then
  # shellcheck disable=SC1090
  . "$CONFIG"
else
  export ANDROID_USB_SERIAL_RUN_DIR="${ANDROID_USB_SERIAL_RUN_DIR:-$HOME/.android_usb_serial/run}"
  export ANDROID_USB_SERIAL_MANAGER_SOCK="${ANDROID_USB_SERIAL_MANAGER_SOCK:-$ANDROID_USB_SERIAL_RUN_DIR/manager.sock}"
  export LD_LIBRARY_PATH="${ANDROID_USB_SERIAL_BRIDGE_LIB_DIR:-$HOME/.local/lib/android_usb_serial}:${LD_LIBRARY_PATH:-}"
fi
export LD_LIBRARY_PATH="${ANDROID_USB_SERIAL_BRIDGE_LIB_DIR:-$HOME/.local/lib/android_usb_serial}:${LD_LIBRARY_PATH:-}"
# Real binary (manager sets ANDROID_USB_SERIAL_PTYSERIAL to this wrapper for termux-usb -e).
exec "${ANDROID_USB_SERIAL_PTYSERIAL_BIN:-$HOME/.local/bin/ptyserial}" "$@"