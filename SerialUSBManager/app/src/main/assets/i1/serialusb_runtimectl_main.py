#!/data/data/com.termux/files/usr/bin/env python3
import datetime
import json
import os
import re
import socket
import subprocess
import sys
import tempfile
import uuid

request_id = sys.argv[1]
op = sys.argv[2]
op_arg3 = sys.argv[3] if len(sys.argv) > 3 else ""
ctl_version = os.environ.get("RUNTIMECTL_VERSION", "i3-0.1.0")
script_dir = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, script_dir)
import runtime_i3_provision as ri3  # noqa: E402

protocol_version = "1"
home = os.environ.get("HOME", "/data/data/com.termux/files/home")
state_dir = os.path.join(home, ".android_usb_serial/state")
op_file = os.path.join(state_dir, "runtimectl-op.json")
run_dir = os.path.join(home, ".android_usb_serial/run")
sock_path = os.environ.get(
    "ANDROID_USB_SERIAL_MANAGER_SOCK",
    os.path.join(run_dir, "manager.sock"),
)

UUID_RE = re.compile(
    r"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-"
    r"[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"
)
USB_PATH_RE = re.compile(r"^/dev/bus/usb/[\d/]+$")
LONG_OPS = frozenset({"install", "repair", "i2_simulate_long"})
ARDUINO_LONG_OPS = frozenset({"arduino_install", "arduino_repair"})
arduino_op_file = os.path.join(state_dir, "arduino-runtimectl-op.json")


def load_ri6():
    try:
        import runtime_i6_arduino_provision as mod  # noqa: E402

        return mod
    except ImportError:
        return None


def fail_arduino_module_missing():
    fail_stderr(
        "arduino_ctl_module_missing",
        "runtime_i6_arduino_provision.py missing under ~/.local/lib/serialusb",
        12,
    )
UNRESOLVED = frozenset({"pending", "running", "interrupted_or_unknown"})
MAX_RESULT_CHARS = 240 * 1024

am_bin = os.path.join(
    os.environ.get("PREFIX", "/data/data/com.termux/files/usr/bin"),
    "bin/am",
)
receiver_pkg = os.environ.get("SERIALUSB_RECEIVER_PACKAGE", "com.tb.serialusbmanager")
runtime_rx = (
    f"{receiver_pkg}/com.tb.serialusbmanager.runtime.RuntimeTermuxResponseReceiver"
)
action = "com.tb.serialusbmanager.transport.SERIALUSB_TERMUX_RESPONSE"


def now_iso():
    return (
        datetime.datetime.now(datetime.timezone.utc)
        .replace(microsecond=0)
        .isoformat()
        .replace("+00:00", "Z")
    )


def fail_stderr(code, message, exit_code=2):
    print(json.dumps({"ok": False, "error": {"code": code, "message": message}}))
    sys.exit(exit_code)


if not UUID_RE.match(request_id):
    fail_stderr("invalid_request_id", "request_id must be UUID v4", 2)

os.makedirs(state_dir, mode=0o700, exist_ok=True)


def read_op():
    if not os.path.isfile(op_file):
        return None
    with open(op_file, encoding="utf-8") as f:
        return json.load(f)


def write_op(doc):
    fd, tmp = tempfile.mkstemp(prefix=".runtimectl-op.", dir=state_dir)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(doc, f, separators=(",", ":"))
        os.chmod(tmp, 0o600)
        os.replace(tmp, op_file)
    finally:
        if os.path.exists(tmp):
            try:
                os.unlink(tmp)
            except OSError:
                pass


def unresolved_long():
    cur = read_op()
    if not cur:
        return None
    if cur.get("op") in LONG_OPS and cur.get("state") in UNRESOLVED:
        return cur
    return None


def reject_duplicate(op_name):
    if op_name not in LONG_OPS:
        return None
    cur = unresolved_long()
    if cur:
        return {
            "code": "duplicate_in_flight",
            "message": "long operation already unresolved",
            "operation_id": cur.get("operation_id"),
        }
    return None


def read_arduino_op():
    ri6 = load_ri6()
    if ri6 is None:
        return None
    return ri6.read_op_record(arduino_op_file)


def write_arduino_op(doc):
    ri6 = load_ri6()
    if ri6 is None:
        return
    ri6.write_op_record(arduino_op_file, doc)


def reject_duplicate_arduino(op_name):
    ri6 = load_ri6()
    if ri6 is None:
        return {"code": "arduino_ctl_module_missing", "message": "I6 python bundle missing"}
    return ri6.duplicate_long_op(arduino_op_file, op_name)


def finish_arduino_short(op_name, ok, operation_id, result=None, error=None):
    doc = read_arduino_op() or {}
    doc.update(
        {
            "request_id": request_id,
            "op": op_name,
            "updated_at": now_iso(),
            "finished_at": now_iso(),
            "state": "succeeded" if ok else "failed",
        }
    )
    if "operation_id" not in doc:
        doc["operation_id"] = operation_id
    if "started_at" not in doc:
        doc["started_at"] = doc["updated_at"]
    if ok and result is not None:
        doc["result"] = result
    if not ok and error is not None:
        doc["error"] = error
    if ok:
        doc.pop("error", None)
    else:
        doc.pop("result", None)
    write_arduino_op(doc)
    return doc


def notify(kind, ok, result=None, error=None):
    if os.environ.get("SERIALUSB_NOTIFY_BROADCAST", "1") != "1":
        return
    args = [
        am_bin,
        "broadcast",
        "-n",
        runtime_rx,
        "-a",
        action,
        "--es",
        "protocol_version",
        protocol_version,
        "--es",
        "request_id",
        request_id,
        "--es",
        "kind",
        kind,
        "--ez",
        "ok",
        "true" if ok else "false",
    ]
    if ok:
        rj = json.dumps(result or {}, separators=(",", ":"))
        if len(rj) > MAX_RESULT_CHARS:
            rj = json.dumps(
                {"code": "result_too_large", "message": "result truncated for broadcast"},
                separators=(",", ":"),
            )
        args.extend(["--es", "result_json", rj])
    else:
        err = error or {}
        args.extend(
            [
                "--es",
                "error_code",
                str(err.get("code", "unknown")),
                "--es",
                "error_message",
                str(err.get("message", ""))[:2048],
            ]
        )
    subprocess.run(args, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)


def ipc_call(method, params, timeout=8.0):
    req = {"ipc_version": 1, "id": request_id[:8], "method": method, "params": params}
    s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    s.settimeout(timeout)
    try:
        s.connect(sock_path)
    except (FileNotFoundError, ConnectionRefusedError, OSError) as exc:
        return None, {"code": "manager_unreachable", "message": str(exc)}
    except socket.timeout:
        return None, {"code": "manager_unreachable", "message": "connect timeout"}
    try:
        s.sendall((json.dumps(req) + "\n").encode())
        buf = b""
        while b"\n" not in buf:
            chunk = s.recv(65536)
            if not chunk:
                break
            buf += chunk
        line = buf.decode().strip()
        if not line:
            return None, {"code": "manager_unreachable", "message": "empty ipc response"}
        return json.loads(line), None
    except socket.timeout:
        return None, {"code": "manager_unreachable", "message": "ipc read timeout"}
    finally:
        s.close()


def fetch_manager_status():
    ping, e1 = ipc_call("PING", {}, timeout=5.0)
    if e1:
        err = dict(e1)
        if not os.path.exists(sock_path):
            err["code"] = "manager_not_running"
            err["message"] = "manager.sock missing (start android_usb_serial_manager)"
        elif "refused" in str(err.get("message", "")).lower():
            err["code"] = "manager_not_running"
        return False, err
    gs, e2 = ipc_call("GET_STATUS", {}, timeout=20.0)
    if e2:
        return False, e2
    lp, e3 = ipc_call("LIST_PORTS", {"provision": False}, timeout=15.0)
    if e3:
        return False, e3
    return True, {"ping": ping, "get_status": gs, "list_ports": lp}


def begin_short(operation_id, op_name):
    write_op(
        {
            "operation_id": operation_id,
            "request_id": request_id,
            "op": op_name,
            "state": "running",
            "started_at": now_iso(),
            "updated_at": now_iso(),
        }
    )


def finish_short(op_name, ok, result=None, error=None):
    doc = read_op() or {}
    doc.update(
        {
            "request_id": request_id,
            "op": op_name,
            "updated_at": now_iso(),
            "finished_at": now_iso(),
            "state": "succeeded" if ok else "failed",
        }
    )
    if "operation_id" not in doc:
        doc["operation_id"] = op_arg3 or f"op-{uuid.uuid4()}"
    if "started_at" not in doc:
        doc["started_at"] = doc["updated_at"]
    if ok and result is not None:
        doc["result"] = result
    if not ok and error is not None:
        doc["error"] = error
    if ok:
        doc.pop("error", None)
    else:
        doc.pop("result", None)
    write_op(doc)
    return doc


operation_id = op_arg3 or f"rt-{uuid.uuid4()}"

if op == "version":
    body = {"runtimectl_version": ctl_version}
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("runtime_result", True, body)
    sys.exit(0)

if op == "probe":
    body = ri3.probe_result(ri3.paths())
    body["runtimectl_version"] = ctl_version
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("runtime_result", True, body)
    sys.exit(0)

if op == "start_manager":
    ok, body = ri3.start_manager_process(ri3.paths())
    body["runtimectl_version"] = ctl_version
    payload = {"ok": ok, "request_id": request_id, "op": op, "result": body}
    if not ok and body.get("code"):
        payload["error"] = {
            k: body[k] for k in ("code", "message") if k in body
        }
    print(json.dumps(payload))
    notify("runtime_result", ok, body if ok else payload.get("error", body))
    sys.exit(0 if ok else 12)

if op == "stop_manager":
    ok, body = ri3.stop_manager_process(ri3.paths())
    body["runtimectl_version"] = ctl_version
    payload = {"ok": ok, "request_id": request_id, "op": op, "result": body}
    if not ok and body.get("code"):
        payload["error"] = {
            k: body[k] for k in ("code", "message") if k in body
        }
    print(json.dumps(payload))
    notify("runtime_result", ok, body if ok else payload.get("error", body))
    sys.exit(0 if ok else 12)

if op == "verify":
    ok, body = ri3.verify_result(ri3.paths())
    body["runtimectl_version"] = ctl_version
    print(
        json.dumps(
            {
                "ok": ok,
                "request_id": request_id,
                "op": op,
                "result": body,
                **(
                    {}
                    if ok
                    else {"error": {"code": "verify_failed", "details": body.get("errors")}}
                ),
            }
        )
    )
    if ok:
        notify("runtime_result", True, body)
    else:
        notify(
            "runtime_result",
            False,
            error={"code": "verify_failed", "message": ",".join(body.get("errors", []))},
        )
    sys.exit(0 if ok else 10)

if op == "operation_record":
    doc = read_op()
    if not doc:
        err = {"code": "no_operation_record", "message": "op record missing"}
        print(json.dumps({"ok": False, "error": err}))
        notify("operation_record", False, error=err)
        sys.exit(3)
    body = {"op_record": doc}
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("operation_record", True, body)
    sys.exit(0)

if op == "connect_serial":
    usb_path = op_arg3.strip() if op_arg3 else ""
    if not usb_path or USB_PATH_RE.match(usb_path) is None:
        fail_stderr("invalid_usb_path", "usb_path must be a /dev/bus/usb/ device path", 2)
    begin_short(operation_id, "connect_serial")
    batch = f"connect-{request_id[:8]}"
    resp, ipc_err = ipc_call(
        "LIST_PORTS",
        {"provision": True, "usb_path": usb_path, "provision_batch": batch},
        timeout=120.0,
    )
    if ipc_err:
        finish_short("connect_serial", False, error=ipc_err)
        print(json.dumps({"ok": False, "request_id": request_id, "op": op, "error": ipc_err}))
        notify("connect_serial", False, error=ipc_err)
        sys.exit(8)
    if not resp or not resp.get("ok"):
        err_body = (resp or {}).get("error") or {
            "code": "ipc_error",
            "message": "manager rejected provision request",
        }
        finish_short("connect_serial", False, error=err_body)
        print(json.dumps({"ok": False, "request_id": request_id, "op": op, "error": err_body}))
        notify("connect_serial", False, error=err_body)
        sys.exit(8)
    body = {
        "provision_request_accepted": True,
        "usb_path": usb_path,
        "provision_batch": batch,
        "connected": False,
        "runtimectl_version": ctl_version,
    }
    finish_short("connect_serial", True, result=body)
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("connect_serial", True, body)
    sys.exit(0)

if op == "disconnect_serial":
    usb_path = op_arg3.strip() if op_arg3 else ""
    if not usb_path or USB_PATH_RE.match(usb_path) is None:
        fail_stderr("invalid_usb_path", "usb_path must be a /dev/bus/usb/ device path", 2)
    begin_short(operation_id, "disconnect_serial")
    resp, ipc_err = ipc_call("DISCONNECT_SERIAL", {"usb_path": usb_path})
    if ipc_err:
        finish_short("disconnect_serial", False, error=ipc_err)
        print(json.dumps({"ok": False, "request_id": request_id, "op": op, "error": ipc_err}))
        notify("disconnect_serial", False, error=ipc_err)
        sys.exit(8)
    if not resp or not resp.get("ok"):
        err_body = (resp or {}).get("error") or {
            "code": "ipc_error",
            "message": "manager rejected disconnect request",
        }
        finish_short("disconnect_serial", False, error=err_body)
        print(json.dumps({"ok": False, "request_id": request_id, "op": op, "error": err_body}))
        notify("disconnect_serial", False, error=err_body)
        sys.exit(8)
    body = {
        "disconnected": True,
        "usb_path": usb_path,
        "runtimectl_version": ctl_version,
    }
    finish_short("disconnect_serial", True, result=body)
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("disconnect_serial", True, body)
    sys.exit(0)

if op == "status":
    begin_short(operation_id, "status")
    ok, payload = fetch_manager_status()
    if not ok:
        finish_short("status", False, error=payload)
        print(json.dumps({"ok": False, "request_id": request_id, "op": op, "error": payload}))
        notify("manager_status", False, error=payload)
        sys.exit(8)
    bundle = {"runtimectl_version": ctl_version, "manager": payload}
    finish_short("status", True, result={"manager_reachable": True})
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": bundle}))
    notify("manager_status", True, bundle)
    sys.exit(0)

if op == "i2_simulate_long":
    dup = reject_duplicate(op)
    if dup:
        print(json.dumps({"ok": False, "error": dup}))
        notify("runtime_result", False, error=dup)
        sys.exit(7)
    write_op(
        {
            "operation_id": operation_id,
            "request_id": request_id,
            "op": "i2_simulate_long",
            "state": "running",
            "started_at": now_iso(),
            "updated_at": now_iso(),
            "result": {"synthetic": True, "note": "I2 test op only"},
        }
    )
    body = {"operation_id": operation_id, "state": "running", "synthetic": True}
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("runtime_result", True, body)
    sys.exit(0)

if op == "i2_simulate_complete":
    cur = read_op()
    if not cur or cur.get("op") != "i2_simulate_long":
        err = {"code": "no_simulate_op", "message": "no i2_simulate_long in flight"}
        print(json.dumps({"ok": False, "error": err}))
        notify("runtime_result", False, error=err)
        sys.exit(9)
    cur["state"] = "succeeded"
    cur["updated_at"] = now_iso()
    cur["finished_at"] = now_iso()
    cur.setdefault("result", {})["completed"] = True
    write_op(cur)
    body = {"op_record": cur}
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("operation_record", True, body)
    sys.exit(0)

if op == "arduino_probe":
    ri6 = load_ri6()
    if ri6 is None:
        fail_arduino_module_missing()
    body = ri6.probe_result(ri6.paths())
    body["runtimectl_version"] = ctl_version
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("runtime_result", True, body)
    sys.exit(0)

if op == "arduino_verify":
    ri6 = load_ri6()
    if ri6 is None:
        fail_arduino_module_missing()
    ok, body = ri6.verify_result(ri6.paths())
    body["runtimectl_version"] = ctl_version
    print(
        json.dumps(
            {
                "ok": ok,
                "request_id": request_id,
                "op": op,
                "result": body,
                **(
                    {}
                    if ok
                    else {"error": {"code": "arduino_verify_failed", "details": body.get("errors")}}
                ),
            }
        )
    )
    if ok:
        notify("runtime_result", True, body)
    else:
        notify(
            "runtime_result",
            False,
            error={
                "code": "arduino_verify_failed",
                "message": ",".join(body.get("errors", [])),
            },
        )
    sys.exit(0 if ok else 10)

if op == "arduino_operation_record":
    doc = read_arduino_op()
    if not doc:
        err = {"code": "no_operation_record", "message": "arduino op record missing"}
        print(json.dumps({"ok": False, "error": err}))
        notify("operation_record", False, error=err)
        sys.exit(3)
    body = {"op_record": doc, "domain": "arduino"}
    print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": body}))
    notify("operation_record", True, body)
    sys.exit(0)

if op in ("arduino_install", "arduino_repair"):
    ri6 = load_ri6()
    if ri6 is None:
        fail_arduino_module_missing()
    dup = reject_duplicate_arduino(op)
    if dup:
        print(json.dumps({"ok": False, "error": dup}))
        notify("runtime_result", False, error=dup)
        sys.exit(7)
    ap = ri6.paths()
    write_arduino_op(
        {
            "operation_id": operation_id,
            "request_id": request_id,
            "op": op,
            "state": "running",
            "started_at": now_iso(),
            "updated_at": now_iso(),
            "progress": [],
            "domain": "arduino",
        }
    )

    def arduino_op_cb(stage, detail):
        doc = read_arduino_op() or {}
        prog = doc.get("progress") or []
        at = now_iso()
        prog.append({"stage": stage, "detail": detail, "at": at})
        doc["progress"] = prog
        doc["current"] = {"stage": stage, "detail": detail, "at": at}
        doc["updated_at"] = at
        write_arduino_op(doc)

    ok, result = ri6.install_or_repair(ap, repair=(op == "arduino_repair"), op_cb=arduino_op_cb)
    if ok:
        finish_arduino_short(op, True, operation_id, result=result)
        print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": result}))
        notify("runtime_result", True, result)
        sys.exit(0)
    finish_arduino_short(op, False, operation_id, error=result)
    print(json.dumps({"ok": False, "request_id": request_id, "op": op, "error": result}))
    notify("runtime_result", False, error=result)
    sys.exit(11)

if op in ("install", "repair"):
    dup = reject_duplicate(op)
    if dup:
        print(json.dumps({"ok": False, "error": dup}))
        notify("runtime_result", False, error=dup)
        sys.exit(7)
    p = ri3.paths()
    write_op(
        {
            "operation_id": operation_id,
            "request_id": request_id,
            "op": op,
            "state": "running",
            "started_at": now_iso(),
            "updated_at": now_iso(),
            "progress": [],
        }
    )

    def op_cb(stage, detail):
        doc = read_op() or {}
        prog = doc.get("progress") or []
        prog.append({"stage": stage, "detail": detail, "at": now_iso()})
        doc["progress"] = prog
        doc["updated_at"] = now_iso()
        write_op(doc)

    ok, result = ri3.install_or_repair(p, repair=(op == "repair"), op_cb=op_cb)
    if ok:
        finish_short(op, True, result=result)
        print(json.dumps({"ok": True, "request_id": request_id, "op": op, "result": result}))
        notify("runtime_result", True, result)
        sys.exit(0)
    finish_short(op, False, error=result)
    print(json.dumps({"ok": False, "request_id": request_id, "op": op, "error": result}))
    notify("runtime_result", False, error=result)
    sys.exit(11)

err = {"code": "unsupported_operation", "message": f"op not allowed: {op}"}
print(json.dumps({"ok": False, "error": err}))
notify("runtime_result", False, error=err)
sys.exit(5)
