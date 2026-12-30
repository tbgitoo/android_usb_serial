#!/data/data/com.termux/files/usr/bin/bash
# Temporary A4-T RUN_COMMAND delivery observer (fixed path; not production).
set -euo pipefail
REQUEST_ID="${1:?missing request_id}"
MAX_READ=4096
PAYLOAD="$(head -c "$MAX_READ")"
if [[ -z "$PAYLOAD" ]]; then
    echo "a4t-runcommand-receiver: empty stdin" >&2
    exit 2
fi
OBS="${HOME}/.a4t-runcommand-observe-${REQUEST_ID}.json"
printf '%s' "$PAYLOAD" >"$OBS"
chmod 600 "$OBS"
echo "a4t-runcommand-receiver: wrote ${OBS}" >&2