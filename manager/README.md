# android_usb_serial manager (A6-A / A6-B)

Native singleton manager process for Termux/Android: **`flock`** on `manager.lock`, informational `manager.pid`, Unix stream `manager.sock`, **IPC v1** NDJSON (**PING**, **GET_STATUS**, **LIST_PORTS**).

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
make test          # A6-A + A6-B integration
make test-a6a
make test-a6b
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

Second instance exits **2** with *already running (manager.lock held)*.

Graceful shutdown: **SIGTERM** or **SIGINT**.

Stage 1 polls **serialusb-list** every **30 s** (non-blocking subprocess); **GET_STATUS** reports classified devices; **LIST_PORTS** remains PTY-only (**empty** until **A8**).