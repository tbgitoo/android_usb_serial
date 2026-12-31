#!/data/data/com.termux/files/usr/bin/bash
# A10.1-I1 bootstrap: install serialusb-runtimectl to canonical path (generated asset).
set -euo pipefail

readonly BOOTSTRAP_VERSION="i1-0.1.0"
readonly EXPECTED_CTL_SHA256="2c87c9b273ccacaeda795c605b89341bd0a28eae636258e967fd81e22f6ca345"
readonly LIB_DIR="${HOME}/.local/lib/serialusb"
readonly CTL_PATH="${LIB_DIR}/serialusb-runtimectl"
readonly I1_ROOT="${HOME}/.android_usb_serial/i1-bootstrap"
readonly OP_FILE="${I1_ROOT}/op.json"
readonly ACTION="com.tb.serialusbmanager.transport.SERIALUSB_TERMUX_RESPONSE"
readonly RECEIVER_PKG="${I1_RECEIVER_PACKAGE:-com.tb.serialusbmanager}"
readonly RECEIVER="${RECEIVER_PKG}/com.tb.serialusbmanager.bootstrap.I1TermuxResponseReceiver"

REQUEST_ID="${1:?missing request_id}"
OPERATION_ID="${2:-}"
AM="${PREFIX:-/data/data/com.termux/files/usr/bin}/bin/am"

validate_request_id() {
    [[ "$1" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$ ]]
}

if ! validate_request_id "$REQUEST_ID"; then
    echo "i1-bootstrap: invalid request_id" >&2
    exit 2
fi

if [[ -z "$OPERATION_ID" ]]; then
    OPERATION_ID="i1-$(date +%s)-$$"
fi

mkdir -p "$LIB_DIR" "$I1_ROOT"
chmod 700 "$I1_ROOT"

write_op_atomic() {
    local body="$1"
    local tmp="${I1_ROOT}/.op.tmp.$$"
    umask 077
    printf '%s' "$body" >"$tmp"
    mv -f "$tmp" "$OP_FILE"
    chmod 600 "$OP_FILE"
}

now_iso() {
    date -u +"%Y-%m-%dT%H:%M:%SZ"
}

sha256_file() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{print $1}'
    else
        python3 -c "import hashlib,sys; print(hashlib.sha256(open(sys.argv[1],'rb').read()).hexdigest())" "$1"
    fi
}

notify_broadcast() {
    local ok="$1"
    local err_code="${2:-}"
    if [[ "$ok" == "true" ]]; then
        "$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
            --es request_id "$REQUEST_ID" --es kind i1_bootstrap_result \
            --es ok true --es bootstrap_version "$BOOTSTRAP_VERSION" >/dev/null 2>&1 || true
    else
        "$AM" broadcast -n "$RECEIVER" -a "$ACTION" \
            --es request_id "$REQUEST_ID" --es kind i1_bootstrap_result \
            --es ok false --es bootstrap_version "$BOOTSTRAP_VERSION" \
            --es error_code "$err_code" >/dev/null 2>&1 || true
    fi
}

install_embedded_ctl() {
    local dest="$1"
    local tmp="${dest}.staging.$$"
    umask 077
    base64 -d >"$tmp" <<'@@I1_CTL_B64@@'
IyEvZGF0YS9kYXRhL2NvbS50ZXJtdXgvZmlsZXMvdXNyL2Jpbi9iYXNoCiMgQTEwLjEtSTEgY2Fub25pY2FsIHJ1bnRpbWUgY29udHJvbCBlbnRyeSAocmVhZC1vbmx5IG9wcyBpbiBJMSkuCnNldCAtZXVvIHBpcGVmYWlsCgpyZWFkb25seSBSVU5USU1FQ1RMX1ZFUlNJT049ImkxLTAuMS4wIgpyZWFkb25seSBTRUxGPSIke0JBU0hfU09VUkNFWzBdOi0kMH0iCgpSRVFVRVNUX0lEPSIkezE6P21pc3NpbmcgcmVxdWVzdF9pZH0iCk9QPSIkezI6P21pc3Npbmcgb3BlcmF0aW9ufSIKCnZhbGlkYXRlX3JlcXVlc3RfaWQoKSB7CiAgICBbWyAiJDEiID1+IF5bMC05YS1mQS1GXXs4fS1bMC05YS1mQS1GXXs0fS00WzAtOWEtZkEtRl17M30tWzg5YWJBQl1bMC05YS1mQS1GXXszfS1bMC05YS1mQS1GXXsxMn0kIF1dCn0KCmpzb25fZXNjYXBlKCkgewogICAgcHJpbnRmICclcycgIiQxIiB8IHB5dGhvbjMgLWMgJ2ltcG9ydCBqc29uLHN5czsgcHJpbnQoanNvbi5kdW1wcyhzeXMuc3RkaW4ucmVhZCgpKSknIDI+L2Rldi9udWxsIFwKICAgICAgICB8fCBwcmludGYgJyVzJyAiJDEiCn0KCmlmICEgdmFsaWRhdGVfcmVxdWVzdF9pZCAiJFJFUVVFU1RfSUQiOyB0aGVuCiAgICBlY2hvICd7Im9rIjpmYWxzZSwiZXJyb3IiOnsiY29kZSI6ImludmFsaWRfcmVxdWVzdF9pZCIsIm1lc3NhZ2UiOiJyZXF1ZXN0X2lkIG11c3QgYmUgVVVJRCB2NCJ9fScgPiYyCiAgICBleGl0IDIKZmkKCmNhc2UgIiRPUCIgaW4KICAgIHZlcnNpb24pCiAgICAgICAgcHJpbnRmICd7Im9rIjp0cnVlLCJyZXF1ZXN0X2lkIjoiJXMiLCJvcCI6InZlcnNpb24iLCJyZXN1bHQiOnsicnVudGltZWN0bF92ZXJzaW9uIjoiJXMifX1cbicgXAogICAgICAgICAgICAiJFJFUVVFU1RfSUQiICIkUlVOVElNRUNUTF9WRVJTSU9OIgogICAgICAgIDs7CiAgICBwcm9iZSkKICAgICAgICBob21lPSIke0hPTUU6LS9kYXRhL2RhdGEvY29tLnRlcm11eC9maWxlcy9ob21lfSIKICAgICAgICBjdGxfcGF0aD0iJGhvbWUvLmxvY2FsL2xpYi9zZXJpYWx1c2Ivc2VyaWFsdXNiLXJ1bnRpbWVjdGwiCiAgICAgICAgc29jaz0iJGhvbWUvLmFuZHJvaWRfdXNiX3NlcmlhbC9ydW4vbWFuYWdlci5zb2NrIgogICAgICAgIGN0bF9vaz1mYWxzZQogICAgICAgIHNvY2tfcHJlc2VudD1mYWxzZQogICAgICAgIGlmIFtbIC14ICIkY3RsX3BhdGgiIF1dOyB0aGVuCiAgICAgICAgICAgIGN0bF9vaz10cnVlCiAgICAgICAgZmkKICAgICAgICBpZiBbWyAtUyAiJHNvY2siIHx8IC1lICIkc29jayIgXV07IHRoZW4KICAgICAgICAgICAgc29ja19wcmVzZW50PXRydWUKICAgICAgICBmaQogICAgICAgIHByaW50ZiAneyJvayI6dHJ1ZSwicmVxdWVzdF9pZCI6IiVzIiwib3AiOiJwcm9iZSIsInJlc3VsdCI6eyJydW50aW1lY3RsX3ZlcnNpb24iOiIlcyIsImN0bF9pbnN0YWxsZWQiOiVzLCJtYW5hZ2VyX3NvY2tfcHJlc2VudCI6JXN9fVxuJyBcCiAgICAgICAgICAgICIkUkVRVUVTVF9JRCIgIiRSVU5USU1FQ1RMX1ZFUlNJT04iICIkY3RsX29rIiAiJHNvY2tfcHJlc2VudCIKICAgICAgICA7OwogICAgKikKICAgICAgICBlY2hvICd7Im9rIjpmYWxzZSwiZXJyb3IiOnsiY29kZSI6InVuc3VwcG9ydGVkX29wZXJhdGlvbiIsIm1lc3NhZ2UiOiJvcCBub3QgYWxsb3dlZCBpbiBJMSJ9fScgPiYyCiAgICAgICAgZXhpdCA1CiAgICAgICAgOzsKZXNhYwoKZXhpdCAwCg==
@@I1_CTL_B64@@
    chmod 755 "$tmp"
    printf '%s' "$tmp"
}

started="$(now_iso)"
write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"running\",\"started_at\":\"$started\",\"updated_at\":\"$started\"}"

# A: absent — install. B: matching — skip. C: mismatch — fail. D: partial — recover.
if [[ -e "$CTL_PATH" && ! -x "$CTL_PATH" ]]; then
    finished="$(now_iso)"
    write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"failed\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"error\":{\"code\":\"ctl_exists_not_executable\",\"message\":\"canonical path occupied by non-executable file; not overwritten\"}}"
    notify_broadcast false "ctl_exists_not_executable"
    exit 4
fi

if [[ -f "$CTL_PATH" && -x "$CTL_PATH" ]]; then
    actual_sha="$(sha256_file "$CTL_PATH")"
    if [[ "$actual_sha" == "$EXPECTED_CTL_SHA256" ]]; then
        finished="$(now_iso)"
        write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"succeeded\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"result\":{\"already_installed\":true,\"ctl_sha256\":\"$actual_sha\"}}"
        notify_broadcast true
        exit 0
    fi
    finished="$(now_iso)"
    write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"failed\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"error\":{\"code\":\"ctl_sha_mismatch\",\"message\":\"existing runtimectl does not match APK asset; not overwritten\",\"actual_sha256\":\"$actual_sha\",\"expected_sha256\":\"$EXPECTED_CTL_SHA256\"}}"
    notify_broadcast false "ctl_sha_mismatch"
    exit 4
fi

rm -f "${CTL_PATH}.staging."* 2>/dev/null || true
staged="$(install_embedded_ctl "$CTL_PATH")"
staged_sha="$(sha256_file "$staged")"
if [[ "$staged_sha" != "$EXPECTED_CTL_SHA256" ]]; then
    rm -f "$staged"
    finished="$(now_iso)"
    write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"failed\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"error\":{\"code\":\"integrity_check_failed\",\"message\":\"staged asset failed SHA-256 verification\"}}"
    notify_broadcast false "integrity_check_failed"
    exit 6
fi
mv -f "$staged" "$CTL_PATH"
chmod 755 "$CTL_PATH"

finished="$(now_iso)"
write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"succeeded\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"result\":{\"installed\":true,\"ctl_path\":\"$CTL_PATH\",\"ctl_sha256\":\"$staged_sha\"}}"
notify_broadcast true
exit 0