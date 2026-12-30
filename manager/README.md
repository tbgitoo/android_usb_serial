# android_usb_serial manager (A6-A)

Native singleton manager process for Termux/Android: **`flock`** on `manager.lock`, informational `manager.pid`, Unix stream `manager.sock`.

## Runtime directory

Default: `$HOME/.android_usb_serial/run/` (mode **0700**).

Override for tests: `ANDROID_USB_SERIAL_RUN_DIR`.

## Build

```bash
cd manager
make clean all
```

Binary: `bin/android_usb_serial_manager`

## Tests (A6-A integration)

```bash
make test
```

Uses a temporary directory under `$TMPDIR` or `$HOME` (Termux has no usable `/tmp`).

## Run

```bash
./bin/android_usb_serial_manager
```

Second instance exits **2** with *already running (manager.lock held)*.

Graceful shutdown: **SIGTERM** or **SIGINT**.