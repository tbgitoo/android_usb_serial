#!/data/data/com.termux/files/usr/bin/bash
# A8-H H3 controlled installation (tablet). Idempotent copy-first; does not delete experiments.
set -euo pipefail
HOME="${HOME:?}"
PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
ARCHIVE="$HOME/experiments/ARCHIVE"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
GIT_ROOT="$HOME/git/android_usb_serial"
LOCAL_BIN="$HOME/.local/bin"
LOCAL_LIB="$HOME/.local/lib/android_usb_serial"
CONFIG_DIR="$HOME/.config/arduino-cli"
USB_CONFIG="$HOME/.config/android_usb_serial"

mkdir -p "$ARCHIVE/config-snapshots" "$LOCAL_BIN" "$LOCAL_LIB" "$CONFIG_DIR" "$USB_CONFIG" \
  "$HOME/.android_usb_serial/run" "$HOME/.android_usb_serial/state" \
  "$HOME/.local/lib/serialusb"

if [ ! -f "$HOME/experiments/ARCHIVE/packages-pre-migration-${STAMP}.tgz" ]; then
  tar czf "$ARCHIVE/config-snapshots/packages-pre-migration-${STAMP}.tgz" -C "$HOME" packages 2>/dev/null || true
fi

# Config (absolute data root — do not set directories.data to $HOME/packages)
install -m 0644 "$GIT_ROOT/config/arduino-cli.yaml" "$CONFIG_DIR/arduino-cli.yaml"
install -m 0644 "$GIT_ROOT/config/env.sh" "$USB_CONFIG/env.sh"

# Build manager + bridge from canonical checkout
export TMPDIR="${TMPDIR:-$PREFIX/tmp}"
cd "$GIT_ROOT/manager" && make clean all
cd "$GIT_ROOT/bridge" && make clean ptyserial

install -m 0755 "$GIT_ROOT/manager/bin/android_usb_serial_manager" "$LOCAL_BIN/"
ln -sf android_usb_serial_manager "$LOCAL_BIN/manager" 2>/dev/null || true
install -m 0755 "$GIT_ROOT/bridge/ptyserial" "$LOCAL_BIN/"
install -m 0644 "$GIT_ROOT/bridge/bin/libusbuart.so" "$LOCAL_LIB/"
install -m 0755 "$GIT_ROOT/manager/scripts/ptyserial-launch.sh" "$LOCAL_BIN/ptyserial-launch.sh"

if [ -x "$HOME/experiments/serialusb-a4t/serialusb-list" ]; then
  install -m 0755 "$HOME/experiments/serialusb-a4t/serialusb-list" "$LOCAL_BIN/"
fi
if [ -x "$HOME/experiments/serialusb-a4t/serialusb-receiver" ]; then
  install -m 0755 "$HOME/experiments/serialusb-a4t/serialusb-receiver" "$HOME/.local/lib/serialusb/serialusb-receiver"
fi
# APK still targets ~/experiments/serialusb-a4t/serialusb-receiver until a coordinated APK update (H5/A11).

if [ -x "$HOME/arduino-cli/arduino-cli" ] && [ ! -x "$LOCAL_BIN/arduino-cli" ]; then
  install -m 0755 "$HOME/arduino-cli/arduino-cli" "$LOCAL_BIN/arduino-cli"
fi

echo "H3 install complete stamp=$STAMP"
echo "Run: source $USB_CONFIG/env.sh"
echo "Verify: cd /tmp && arduino-cli config dump --config-file $CONFIG_DIR/arduino-cli.yaml"