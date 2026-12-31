#!/bin/sh
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
if [ -n "${ANDROID_USB_SERIAL_FIXTURE_DIR:-}" ]; then
  FIXTURE_DIR="$ANDROID_USB_SERIAL_FIXTURE_DIR"
elif [ -d "$SCRIPT_DIR/../../tests/fixtures/usb_enumeration" ]; then
  FIXTURE_DIR="$(cd "$SCRIPT_DIR/../../tests/fixtures/usb_enumeration" && pwd)"
else
  FIXTURE_DIR="$(cd "$SCRIPT_DIR/fixtures" && pwd)"
fi
exec cat "$FIXTURE_DIR/usb_enumeration_cpx_application_v1.json"