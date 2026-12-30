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

Second instance exits **2** with *already running (manager.lock held)*.

Graceful shutdown: **SIGTERM** or **SIGINT**.