#!/usr/bin/env bash
# Build on host, stage APK on tablet via SSH, install via adb or pm (shared storage).
set -euo pipefail

HOST_ALIAS="${ANDROID_TABLET_SSH:-android-tablet}"
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
APK="$REPO/SerialUSBManager/app/build/outputs/apk/debug/app-debug.apk"
REMOTE_NAME="serialusbmanager-debug.apk"

# Optional: adb connect target (wireless debugging). Example: 192.168.1.119:37891
ANDROID_TABLET_ADB="${ANDROID_TABLET_ADB:-}"

ssh_G() {
    ssh -G "$HOST_ALIAS" 2>/dev/null
}

tablet_hostname() {
    ssh_G | awk '/^hostname /{print $2; exit}'
}

tablet_ssh_port() {
    ssh_G | awk '/^port /{print $2; exit}'
}

(cd "$REPO/SerialUSBManager" && ./gradlew assembleDebug)

if [[ ! -f "$APK" ]]; then
    echo "error: APK not found at $APK" >&2
    exit 1
fi

echo "==> Staging on ${HOST_ALIAS} (~/tmp/${REMOTE_NAME})"
ssh "$HOST_ALIAS" 'mkdir -p "$HOME/tmp"'
scp "$APK" "${HOST_ALIAS}:tmp/${REMOTE_NAME}"

install_via_adb() {
    local serial="$1"
    echo "==> adb install -r (${serial})"
    adb -s "$serial" install -r "$APK"
}

try_adb_install() {
    if ! command -v adb >/dev/null 2>&1; then
        return 1
    fi
    local ip
    ip="$(tablet_hostname)"
  local connect_target="${ANDROID_TABLET_ADB}"
    if [[ -z "$connect_target" && -n "$ip" ]]; then
        connect_target="${ip}:5555"
    fi
    if [[ -n "$connect_target" ]]; then
        echo "==> adb connect ${connect_target} (set ANDROID_TABLET_ADB to override)"
        adb connect "$connect_target" >/dev/null 2>&1 || true
    fi
    local serial
    serial="$(adb devices | awk 'NR>1 && $2=="device" && $1 !~ /^emulator/{print $1; exit}')"
    if [[ -z "$serial" ]]; then
        return 1
    fi
    install_via_adb "$serial"
    return 0
}

try_pm_install_shared() {
    echo "==> pm install via shared storage (requires termux-setup-storage)"
    ssh "$HOST_ALIAS" "bash -s" -- "$REMOTE_NAME" <<'REMOTE'
set -euo pipefail
apk_home="$HOME/tmp/$1"
candidate="/storage/emulated/0/Download/$1"
if ! touch "/storage/emulated/0/Download/.termux-install-probe" 2>/dev/null; then
    exit 1
fi
rm -f "/storage/emulated/0/Download/.termux-install-probe"
cp "$apk_home" "$candidate"
pm install -r "$candidate"
REMOTE
}

if try_adb_install; then
    echo "Installed via adb."
elif try_pm_install_shared; then
    echo "Installed via pm (shared storage)."
else
    cat >&2 <<EOF
error: could not install APK from Termux SSH alone.

Why: Android blocks \`pm install\` on files under Termux \$HOME (SELinux). Your APK is staged at:
  ssh ${HOST_ALIAS} 'ls -la ~/tmp/${REMOTE_NAME}'

Fix (pick one):
  1) USB or wireless adb (recommended):
       export ANDROID_TABLET_ADB=<tablet-ip>:<wireless-debug-port>
       $0
     Enable: Developer options → Wireless debugging (one-time on tablet).

  2) Grant Termux storage (one-time on tablet): run \`termux-setup-storage\`, allow files, then re-run this script.

  3) Package installer UI (one tap): ssh ${HOST_ALIAS} \\
       'am start -a android.intent.action.VIEW -t application/vnd.android.package-archive \\
        -d "content://com.termux.files/home/tmp/${REMOTE_NAME}"'

EOF
    exit 1
fi

echo "P1 trigger: ssh ${HOST_ALIAS} 'bash ~/git/android_usb_serial/scripts/p1/p1-apk-maintainer.sh b2'"