# USB→PTY bridge (`ptyserial`)

Vendored from [tbgitoo/Termux-serial-tty](https://github.com/tbgitoo/Termux-serial-tty) @ **`2fad53d70a3d0f56397549f5c9b748967c4103bd`** (upstream USBUART / Eugene Hutorny, LGPL-2.1 — see `LICENSE`).

## Role in `android_usb_serial`

This directory is the **Stage 2 transport only**: Termux-delivered USB FD → CDC-ACM (e.g. Adafruit CPX) ↔ POSIX PTY. **No USB manager or IPC** in A3 — future manager spawns `termux-usb -e` and consumes `PTY_SLAVE=` / IPC per `plans/versioning_plan_v5_0A.md` (A2).

## Interfaces preserved

| Layer | Contract |
|-------|----------|
| **Termux:API** | `termux-usb -r <path>` then `termux-usb -e ./ptyserial <path>`; FD as **last argv integer** via `termux-callback` |
| **Bridge** | stderr `PTY_SLAVE=/dev/pts/N`; `LD_LIBRARY_PATH=$PWD/bin` for `libusbuart.so` |
| **Arduino discovery** (future) | Report `address` = `pty_path`, `protocol` = `serial`, properties `vid`/`pid` as `0xXXXX` |
| **Arduino serial-monitor** (future) | Opens `boardPort` string via `go.bug.st/serial` — `/dev/pts/N` is a normal POSIX path |

## Build (Termux / Android ARM64)

```sh
cd bridge
make clean all ptyserial
```

Requires: `clang`, `pkg-config`, `libusb-1.0` (Termux packages unchanged in A3).

Outputs (gitignored): `bin/libusbuart.so`, `ptyserial`, `build/*.o`.

## Known-good manual invocation (PTY-S2)

```sh
termux-usb -r /dev/bus/usb/001/00X   # path is dynamic
export LD_LIBRARY_PATH="$PWD/bin"
termux-usb -e ./ptyserial /dev/bus/usb/001/00X
```

Parity test: board → PTY `Hello World`; PTY → `ping\n` → board `pong\n`.

## A3 build-path change

- **`BUILD-DIR`**: `build/` (this repo) instead of `~/usbuart-termux` in upstream `Makefile`.
- **Removed** unused `libusb/libusb` include path from upstream Makefile (Termux uses system headers via `pkg-config`).

## CPX-specific code

`src/cdc_acm.cpp`: VID **0x239a** PID **0x8018**, bulk **0x83** / **0x02**.

## Future manager boundary

Do not pass USB FD across manager→bridge processes. Manager runs `termux-usb -e`; bridge self-registers over IPC (A6–A8) without changing FD argv contract.