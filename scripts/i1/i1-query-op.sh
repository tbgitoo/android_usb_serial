#!/data/data/com.termux/files/usr/bin/bash
# Read authoritative I1 bootstrap op record (disk, not broadcast).
set -euo pipefail

REQUEST_ID="${1:?missing request_id}"
OP_FILE="${HOME}/.android_usb_serial/i1-bootstrap/op.json"

if [[ ! -f "$OP_FILE" ]]; then
    echo "missing op file: $OP_FILE" >&2
    exit 1
fi

python3 - <<'PY' "$REQUEST_ID" "$OP_FILE"
import json, sys
req, path = sys.argv[1], sys.argv[2]
with open(path, encoding="utf-8") as f:
    doc = json.load(f)
if doc.get("request_id") != req:
    print(json.dumps({"ok": False, "error": "request_id_mismatch"}))
    sys.exit(2)
print(json.dumps({"ok": True, "op": doc}))
PY