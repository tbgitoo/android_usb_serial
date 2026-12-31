# serial-discovery v1.5.2 Android patch

| Field | Value |
|-------|--------|
| Upstream | `github.com/arduino/serial-discovery` |
| Tag | `v1.5.2` |
| Commit | `fcbd39ac7c612a1dd8a9a300d0534324315e5908` |
| Patch | `serial-discovery-v1.5.2-android.patch` |

## Apply (clean upstream @ pin)

```bash
git clone --depth 1 --branch v1.5.2 https://github.com/arduino/serial-discovery.git serial-discovery
cd serial-discovery
git checkout fcbd39ac7c612a1dd8a9a300d0534324315e5908
patch -p1 < /path/to/android_usb_serial/patches/serial-discovery-v1.5.2-android.patch
```

## Native Termux build (ARM64 — required)

```bash
cd serial-discovery
go version
go env GOOS GOARCH GOHOSTOS GOHOSTARCH
go build -o serial-discovery .
```

Expected: `GOOS=android`, `GOARCH=arm64`, binary `ELF 64-bit LSB executable, ARM aarch64`.

## Manager socket

Default: `$HOME/.android_usb_serial/run/manager.sock`

Override: `ANDROID_USB_SERIAL_RUN_DIR` (directory containing `manager.sock`).

Discovery uses IPC v1 **LIST_PORTS** only (client role). It does not enumerate `/dev`.

## Tests (mock manager, no USB)

```bash
go test -count=1 ./sync/...
```

Requires `GOOS=android` (run on Termux).