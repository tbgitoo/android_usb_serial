# android_usb_serial

Android USB serial **manager** (planned), **IPC**, and vendored **USB→PTY bridge** for Code::Blocks / Arduino CLI on Termux.

Planning: `codeblocks_macos/plans/versioning_plan_v5_0A.md`.

Point of departure for Termux-serial-tty: https://github.com/skikozou/Termux-serial-tty

## Contents (A3)

| Path | Purpose |
|------|---------|
| `bridge/` | Vendored **ptyserial** + **libusbuart** @ Termux-serial-tty **2fad53d** |
| `patches/` | *(future)* `serial-discovery-v1.5.2-android.patch` |
| Manager / IPC | *(A6+)* not in A3 |

## License

Repository scaffold: see root `LICENSE`. Bridge subtree: LGPL-2.1 in `bridge/LICENSE` (USUART library).
