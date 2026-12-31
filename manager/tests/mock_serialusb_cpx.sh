#!/bin/sh
DIR="$(cd "$(dirname "$0")" && pwd)"
exec cat "$DIR/fixtures/usb_enumeration_cpx_application_v1.json"