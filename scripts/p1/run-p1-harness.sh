#!/data/data/com.termux/files/usr/bin/bash
# Maintainer harness for A10.1-P1 on reference tablet (isolated paths only).
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
P1_DIR="$REPO_ROOT/scripts/p1"
TARGET="${HOME}/.android_usb_serial/p1-test"
INSTALL_RUNNER="${HOME}/.local/lib/serialusb/p1-bootstrap-runner.sh"

echo "=== P1 harness (does not modify production serialusb-*) ==="
mkdir -p "${HOME}/.android_usb_serial/p1-test" "${HOME}/.local/lib/serialusb"
install -m 0755 "$P1_DIR/p1-bootstrap-runner.sh" "$INSTALL_RUNNER"
install -m 0755 "$P1_DIR/p1-query-op.sh" "${HOME}/.local/lib/serialusb/p1-query-op.sh"

REQUEST_ID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen)"
OP_ID="p1-harness-$(date +%s)"
echo "request_id=$REQUEST_ID"

# B2-style: fixed script on disk, RUN_COMMAND targets INSTALL_RUNNER
echo "Manual B2: am startservice … RUN_COMMAND_PATH=$INSTALL_RUNNER"
echo "For APK path (RUN_COMMAND via SerialUSBManager): scripts/p1/p1-apk-maintainer.sh b1|b2|query"

"$INSTALL_RUNNER" "$REQUEST_ID" "$OP_ID"
echo "Op record:"
cat "${TARGET}/op.json" 2>/dev/null || true