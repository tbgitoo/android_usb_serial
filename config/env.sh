# Source from ~/.config/android_usb_serial/env.sh (A8-H canonical runtime).
# Absolute paths — safe from any cwd.

: "${HOME:?HOME must be set}"

export ANDROID_USB_SERIAL_RUN_DIR="${ANDROID_USB_SERIAL_RUN_DIR:-$HOME/.android_usb_serial/run}"
export ANDROID_USB_SERIAL_STATE_DIR="${ANDROID_USB_SERIAL_STATE_DIR:-$HOME/.android_usb_serial/state}"
export ANDROID_USB_SERIAL_MANAGER_SOCK="${ANDROID_USB_SERIAL_MANAGER_SOCK:-$ANDROID_USB_SERIAL_RUN_DIR/manager.sock}"

export ANDROID_USB_SERIAL_SERIALUSB_LIST="${ANDROID_USB_SERIAL_SERIALUSB_LIST:-$HOME/.local/bin/serialusb-list}"
# termux-usb -e target; A8/coordinated scripts may override with ptyserial-launch.sh
export ANDROID_USB_SERIAL_PTYSERIAL="${ANDROID_USB_SERIAL_PTYSERIAL:-$HOME/.local/bin/ptyserial}"
export ANDROID_USB_SERIAL_STAGE1_REFRESH_INTERVAL_SEC="${ANDROID_USB_SERIAL_STAGE1_REFRESH_INTERVAL_SEC:-8}"
export ANDROID_USB_SERIAL_BRIDGE_LIB_DIR="${ANDROID_USB_SERIAL_BRIDGE_LIB_DIR:-$HOME/.local/lib/android_usb_serial}"
export ANDROID_USB_SERIAL_TERMUX_USB="${ANDROID_USB_SERIAL_TERMUX_USB:-${PREFIX:-/data/data/com.termux/files/usr}/bin/termux-usb}"

export PATH="$HOME/.local/bin:${PATH:-}"

export ARDUINO_CLI_CONFIG_FILE="${ARDUINO_CLI_CONFIG_FILE:-$HOME/.config/arduino-cli/arduino-cli.yaml}"