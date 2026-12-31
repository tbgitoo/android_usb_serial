# android_usb_serial manager (A6 + A7)

Native singleton manager process for Termux/Android: **`flock`** on `manager.lock`, informational `manager.pid`, Unix stream `manager.sock`, **IPC v1** NDJSON (**PING**, **GET_STATUS**, **LIST_PORTS**), Stage 1 USB enumeration, and **A7** async Stage 2 provisioning via **`termux-usb -e`** (launcher supervision only — **A8** bridge registration not implemented here).

## Runtime directory

Default: `$HOME/.android_usb_serial/run/` (mode **0700**).

Override for tests: `ANDROID_USB_SERIAL_RUN_DIR`.

## Build

```bash
cd manager
make clean all
```

Binary: `bin/android_usb_serial_manager`

## Tests

```bash
make test          # A6-A + A6-B + A6-C + A7
make test-a6a
make test-a6b
make test-a6c
make test-a7
```

Uses a temporary directory under `$TMPDIR` or `$HOME` (Termux has no usable `/tmp`).

### IPC v1 client example

```bash
printf '%s\n' '{"ipc_version":1,"id":"1","method":"PING","params":{}}' \
  | nc -U "$HOME/.android_usb_serial/run/manager.sock"
```

## Run

```bash
./bin/android_usb_serial_manager
```

Environment:

| Variable | Purpose |
|----------|---------|
| `ANDROID_USB_SERIAL_RUN_DIR` | Runtime dir (lock, pid, sock) |
| `ANDROID_USB_SERIAL_STATE_DIR` | `devices.json` directory |
| `ANDROID_USB_SERIAL_SERIALUSB_LIST` | Path to **serialusb-list** (default: `~/experiments/serialusb-a4t/serialusb-list` if executable) |
| `ANDROID_USB_SERIAL_DISABLE_REFRESH` | Set to **1** to disable Stage 1 polling (tests) |
| `ANDROID_USB_SERIAL_TERMUX_USB` | **`termux-usb`** binary (default `$PREFIX/bin/termux-usb`) |
| `ANDROID_USB_SERIAL_PTYSERIAL` | **`ptyserial`** path for `-e` (default `$HOME/experiments/bridge/bin/ptyserial`) |
| `ANDROID_USB_SERIAL_BRIDGE_LIB_DIR` | **`LD_LIBRARY_PATH`** prefix for bridge child (default `$HOME/experiments/bridge/bin`) |
| `ANDROID_USB_SERIAL_PROVISION_LAUNCHER` | *(tests)* executable replacing **`termux-usb`**; argv: `launcher <usb_path>` |
| `ANDROID_USB_SERIAL_PROVISION_AUTH_TIMEOUT_SEC` | Authorization pending timeout (default **120**) |
| `ANDROID_USB_SERIAL_PROVISION_BRIDGE_TIMEOUT_SEC` | Bridge starting without **REGISTER_BRIDGE** (default **180**) |

Second instance exits **2** with *already running (manager.lock held)*.

Graceful shutdown: **SIGTERM** or **SIGINT**.

Stage 1 polls **serialusb-list** every **30 s** (non-blocking subprocess); **GET_STATUS** reports classified devices and provisioning states.

**LIST_PORTS:** `provision=false` → **`ports:[]`** only (no new auth). `provision=true` → Stage 1 kick + async provision for **CDC-ACM candidates**; returns immediately with optional **`pending`**, **`denied`**, **`failed`** diagnostics and echoed **`provision_batch`**. **`ports[]`** stays empty until **A8** (**PTY active** only).

**Stage 2 launch (A7):** manager **`fork()`** + child **`setpgid(0,0)`** + **`execv(termux_usb, ["termux-usb", "-r", "-e", <ptyserial>, <usb_path>])`** — **`-r`** passes **`--ez request true`** so Termux:API can prompt for USB permission on open (matches A1 **`termux-usb -r`** then **`-e`** intent). Launcher stdout/stderr → **`$STATE_DIR/provision_launcher_last.log`**. The real **`ptyserial`** bridge is a **descendant** of Termux:API; the manager **`waitpid()`** only the **launcher PID** (G1-D).

**Interactive tablet test:** `manager/scripts/a7-interactive-provision-test.sh` (run in Termux on device, not SSH).