#!/data/data/com.termux/files/usr/bin/bash
# A8-H H4-A additive archives only (no deletes).
set -euo pipefail
HOME="${HOME:?}"
ARCHIVE="$HOME/experiments/ARCHIVE"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$ARCHIVE/test-evidence" "$ARCHIVE/config-snapshots" "$ARCHIVE/baseline-trees"

manifest="$ARCHIVE/h4a-manifest-${STAMP}.txt"
{
  echo "stamp=$STAMP"
  echo "a9_binary_sha256=$(sha256sum "$HOME/experiments/a9-serial-discovery-20261231/serial-discovery/serial-discovery-a9" 2>/dev/null || echo missing)"
  echo "h3_config=$HOME/.config/arduino-cli/arduino-cli.yaml"
} > "$manifest"

for tree in a7-manager-20261231 a8-manager-20261231 g1r-validation-20261231 a9-serial-discovery-20261231 serialusb-a4t; do
  if [ -d "$HOME/experiments/$tree" ]; then
  tar czf "$ARCHIVE/baseline-trees/${tree}-${STAMP}.tgz" -C "$HOME/experiments" "$tree"
  echo "archived $tree" >> "$manifest"
  fi
done

if [ -f "$HOME/.config/arduino-cli/arduino-cli.yaml" ]; then
  cp -a "$HOME/.config/arduino-cli/arduino-cli.yaml" "$ARCHIVE/config-snapshots/arduino-cli-${STAMP}.yaml"
fi
if [ -f "$HOME/.config/android_usb_serial/env.sh" ]; then
  cp -a "$HOME/.config/android_usb_serial/env.sh" "$ARCHIVE/config-snapshots/env-${STAMP}.sh"
fi

cp "$HOME/git/android_usb_serial/patches/serial-discovery-v1.5.2-android.patch" \
  "$ARCHIVE/test-evidence/serial-discovery-v1.5.2-android-${STAMP}.patch" 2>/dev/null || true

sha256sum "$ARCHIVE/baseline-trees/"*.tgz 2>/dev/null >> "$manifest" || true
echo "H4-A complete: $manifest"