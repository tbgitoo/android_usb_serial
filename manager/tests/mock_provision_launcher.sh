#!/bin/sh
# Mock termux-usb -e bridge launcher for manager A7 host tests.
# argv[1] = usb_path
USB="$1"
LOG="${MOCK_PROVISION_LOG:-}"
if [ -n "$LOG" ]; then
  echo "start pid=$$ usb=$USB" >>"$LOG"
fi
sleep "${MOCK_PROVISION_SLEEP:-0}"
exit "${MOCK_PROVISION_EXIT:-0}"