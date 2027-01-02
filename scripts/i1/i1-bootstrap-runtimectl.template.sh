#!/data/data/com.termux/files/usr/bin/bash
# A10.1-I1 bootstrap: install serialusb-runtimectl to canonical path (generated asset).
set -euo pipefail

readonly BOOTSTRAP_VERSION="@@I1_BOOTSTRAP_VERSION@@"
readonly EXPECTED_CTL_SHA256="@@EXPECTED_CTL_SHA256@@"
readonly EXPECTED_MAIN_PY_SHA256="@@EXPECTED_MAIN_PY_SHA256@@"
readonly EXPECTED_PROVISION_PY_SHA256="@@EXPECTED_PROVISION_PY_SHA256@@"
readonly EXPECTED_I6_PY_SHA256="@@EXPECTED_I6_PY_SHA256@@"
readonly EXPECTED_ARDUINO_PIN_JSON_SHA256="@@EXPECTED_ARDUINO_PIN_JSON_SHA256@@"
readonly EXPECTED_PIN_JSON_SHA256="@@EXPECTED_PIN_JSON_SHA256@@"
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
@@I1_CTL_B64_BODY@@
@@I1_CTL_B64@@
    chmod 755 "$tmp"
    printf '%s' "$tmp"
}

install_embedded_python_bundle() {
    local main_dest="${LIB_DIR}/serialusb_runtimectl_main.py"
    local prov_dest="${LIB_DIR}/runtime_i3_provision.py"
    local i6_dest="${LIB_DIR}/runtime_i6_arduino_provision.py"
    local arduino_pin_dest="${LIB_DIR}/arduino_component_pin.json"
    local tmp main_sha prov_sha i6_sha pin_arduino_sha

    umask 077
    tmp="${main_dest}.staging.$$"
    base64 -d >"$tmp" <<'@@I1_MAIN_PY_B64@@'
@@I1_MAIN_PY_B64_BODY@@
@@I1_MAIN_PY_B64@@
    main_sha="$(sha256_file "$tmp")"
    if [[ "$main_sha" != "$EXPECTED_MAIN_PY_SHA256" ]]; then
        rm -f "$tmp"
        return 1
    fi
    chmod 755 "$tmp"
    mv -f "$tmp" "$main_dest"

    tmp="${prov_dest}.staging.$$"
    base64 -d >"$tmp" <<'@@I1_PROVISION_PY_B64@@'
@@I1_PROVISION_PY_B64_BODY@@
@@I1_PROVISION_PY_B64@@
    prov_sha="$(sha256_file "$tmp")"
    if [[ "$prov_sha" != "$EXPECTED_PROVISION_PY_SHA256" ]]; then
        rm -f "$tmp"
        return 1
    fi
    chmod 755 "$tmp"
    mv -f "$tmp" "$prov_dest"

    tmp="${i6_dest}.staging.$$"
    base64 -d >"$tmp" <<'@@I1_I6_PY_B64@@'
@@I1_I6_PY_B64_BODY@@
@@I1_I6_PY_B64@@
    i6_sha="$(sha256_file "$tmp")"
    if [[ "$i6_sha" != "$EXPECTED_I6_PY_SHA256" ]]; then
        rm -f "$tmp"
        return 1
    fi
    chmod 755 "$tmp"
    mv -f "$tmp" "$i6_dest"

    tmp="${arduino_pin_dest}.staging.$$"
    base64 -d >"$tmp" <<'@@I1_ARDUINO_PIN_JSON_B64@@'
@@I1_ARDUINO_PIN_JSON_B64_BODY@@
@@I1_ARDUINO_PIN_JSON_B64@@
    pin_arduino_sha="$(sha256_file "$tmp")"
    if [[ "$pin_arduino_sha" != "$EXPECTED_ARDUINO_PIN_JSON_SHA256" ]]; then
        rm -f "$tmp"
        return 1
    fi
    chmod 644 "$tmp"
    mv -f "$tmp" "$arduino_pin_dest"

    local pin_dest="${LIB_DIR}/runtime_source_pin.json"
    tmp="${pin_dest}.staging.$$"
    base64 -d >"$tmp" <<'@@I1_PIN_JSON_B64@@'
@@I1_PIN_JSON_B64_BODY@@
@@I1_PIN_JSON_B64@@
    local pin_sha
    pin_sha="$(sha256_file "$tmp")"
    if [[ "$pin_sha" != "$EXPECTED_PIN_JSON_SHA256" ]]; then
        rm -f "$tmp"
        return 1
    fi
    chmod 644 "$tmp"
    mv -f "$tmp" "$pin_dest"
    return 0
}

started="$(now_iso)"
write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"running\",\"started_at\":\"$started\",\"updated_at\":\"$started\"}"

actual_sha=""

# A: absent — install. B: matching — skip. C: mismatch — trusted APK upgrade. D: partial — recover.
if [[ -e "$CTL_PATH" && ! -x "$CTL_PATH" ]]; then
    finished="$(now_iso)"
    write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"failed\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"error\":{\"code\":\"ctl_exists_not_executable\",\"message\":\"canonical path occupied by non-executable file; not overwritten\"}}"
    notify_broadcast false "ctl_exists_not_executable"
    exit 4
fi

if [[ -f "$CTL_PATH" && -x "$CTL_PATH" ]]; then
    actual_sha="$(sha256_file "$CTL_PATH")"
    if [[ "$actual_sha" == "$EXPECTED_CTL_SHA256" ]]; then
        if ! install_embedded_python_bundle; then
            finished="$(now_iso)"
            write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"failed\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"error\":{\"code\":\"ctl_python_bundle_failed\",\"message\":\"failed to stage serialusb python bundle (I3+I6)\"}}"
            notify_broadcast false "ctl_python_bundle_failed"
            exit 7
        fi
        finished="$(now_iso)"
        write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"succeeded\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"result\":{\"already_installed\":true,\"ctl_sha256\":\"$actual_sha\"}}"
        notify_broadcast true
        exit 0
    fi
    # Trusted APK-controlled upgrade to new versioned ctl (I2+).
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

if ! install_embedded_python_bundle; then
    finished="$(now_iso)"
    write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"failed\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"error\":{\"code\":\"ctl_python_bundle_failed\",\"message\":\"failed to stage serialusb python bundle (I3+I6)\"}}"
    notify_broadcast false "ctl_python_bundle_failed"
    exit 7
fi

finished="$(now_iso)"
upgraded="false"
if [[ -n "$actual_sha" ]]; then
    upgraded="true"
fi
write_op_atomic "{\"operation_id\":\"$OPERATION_ID\",\"request_id\":\"$REQUEST_ID\",\"op\":\"i1_bootstrap_runtimectl\",\"bootstrap_version\":\"$BOOTSTRAP_VERSION\",\"state\":\"succeeded\",\"started_at\":\"$started\",\"finished_at\":\"$finished\",\"updated_at\":\"$finished\",\"result\":{\"installed\":true,\"upgraded\":$upgraded,\"previous_ctl_sha256\":\"$actual_sha\",\"ctl_path\":\"$CTL_PATH\",\"ctl_sha256\":\"$staged_sha\"}}"
notify_broadcast true
exit 0