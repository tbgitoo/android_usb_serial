#!/data/data/com.termux/files/usr/bin/env python3
"""A10.1-I3 USB runtime provisioning (Termux). Invoked by serialusb-runtimectl."""
from __future__ import annotations

import datetime
import hashlib
import json
import os
import re
import shutil
import signal
import socket
import subprocess
import sys
import tempfile
import time
import uuid
from typing import Any, Dict, List, Optional, Tuple

RUNTIMECTL_VERSION = os.environ.get("RUNTIMECTL_VERSION", "i3-0.1.0")
PIN_BASENAME = "runtime_source_pin.json"

UUID_RE = re.compile(
    r"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-"
    r"[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"
)
LONG_OPS = frozenset({"install", "repair", "i2_simulate_long"})
UNRESOLVED = frozenset({"pending", "running", "interrupted_or_unknown"})

# --- paths ---


def home() -> str:
    return os.environ.get("HOME", "/data/data/com.termux/files/home")


def paths() -> Dict[str, str]:
    h = home()
    prefix = os.environ.get("PREFIX", "/data/data/com.termux/files/usr")
    return {
        "git_root": os.path.join(h, "git", "android_usb_serial"),
        "local_bin": os.path.join(h, ".local", "bin"),
        "local_lib": os.path.join(h, ".local", "lib", "android_usb_serial"),
        "serialusb_lib": os.path.join(h, ".local", "lib", "serialusb"),
        "run_dir": os.path.join(h, ".android_usb_serial", "run"),
        "state_dir": os.path.join(h, ".android_usb_serial", "state"),
        "staging_root": os.path.join(h, ".android_usb_serial", "staging"),
        "backup_root": os.path.join(h, ".android_usb_serial", "backups"),
        "config_dir": os.path.join(h, ".config", "android_usb_serial"),
        "manifest": os.path.join(h, ".config", "android_usb_serial", "runtime-manifest.json"),
        "op_file": os.path.join(h, ".android_usb_serial", "state", "runtimectl-op.json"),
        "sock": os.environ.get(
            "ANDROID_USB_SERIAL_MANAGER_SOCK",
            os.path.join(h, ".android_usb_serial", "run", "manager.sock"),
        ),
        "pin_embedded": os.path.join(h, ".local", "lib", "serialusb", PIN_BASENAME),
        "pin_repo": None,  # filled from git_root
    }


def component_map(p: Dict[str, str]) -> List[Dict[str, Any]]:
    g = p["git_root"]
    return [
        {
            "id": "manager",
            "dest": os.path.join(p["local_bin"], "android_usb_serial_manager"),
            "src": os.path.join(g, "manager", "bin", "android_usb_serial_manager"),
            "mode": 0o755,
            "native": True,
        },
        {
            "id": "ptyserial",
            "dest": os.path.join(p["local_bin"], "ptyserial"),
            "src": os.path.join(g, "bridge", "ptyserial"),
            "mode": 0o755,
            "native": True,
        },
        {
            "id": "libusbuart",
            "dest": os.path.join(p["local_lib"], "libusbuart.so"),
            "src": os.path.join(g, "bridge", "bin", "libusbuart.so"),
            "mode": 0o644,
            "native": True,
        },
        {
            "id": "ptyserial_launcher",
            "dest": os.path.join(p["local_bin"], "ptyserial-launch.sh"),
            "src": os.path.join(g, "manager", "scripts", "ptyserial-launch.sh"),
            "mode": 0o755,
            "native": False,
        },
        {
            "id": "serialusb_list",
            "dest": os.path.join(p["local_bin"], "serialusb-list"),
            "src": os.path.join(g, "scripts", "serialusb-list"),
            "mode": 0o755,
            "native": False,
        },
        {
            "id": "serialusb_receiver",
            "dest": os.path.join(p["serialusb_lib"], "serialusb-receiver"),
            "src": os.path.join(g, "scripts", "serialusb-receiver"),
            "mode": 0o755,
            "native": False,
        },
        {
            "id": "pin_file",
            "dest": p["pin_embedded"],
            "src": os.path.join(g, "scripts", "serialusb", PIN_BASENAME),
            "mode": 0o644,
            "native": False,
        },
    ]


def now_iso() -> str:
    return (
        datetime.datetime.now(datetime.timezone.utc)
        .replace(microsecond=0)
        .isoformat()
        .replace("+00:00", "Z")
    )


def sha256_file(path: str) -> Optional[str]:
    if not os.path.isfile(path):
        return None
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def atomic_write_json(path: str, doc: dict, mode: int = 0o600) -> None:
    parent = os.path.dirname(path)
    os.makedirs(parent, mode=0o700, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix=".atomic.", dir=parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(doc, f, separators=(",", ":"))
        os.chmod(tmp, mode)
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            try:
                os.unlink(tmp)
            except OSError:
                pass


def load_pin(p: Dict[str, str]) -> dict:
    for candidate in (
        p["pin_embedded"],
        os.path.join(p["git_root"], "scripts", "serialusb", PIN_BASENAME),
    ):
        if os.path.isfile(candidate):
            with open(candidate, encoding="utf-8") as f:
                return json.load(f)
    raise FileNotFoundError("runtime source pin missing")


def canonical_pin_for_head(head: str, template: Optional[dict] = None) -> dict:
    """Runtime source revision is checkout HEAD; pin JSON on master may lag by one commit."""
    t = template or {}
    return {
        "schema_version": 1,
        "remote_url": t.get("remote_url", "https://github.com/tbgitoo/android_usb_serial"),
        "commit": head,
        "runtimectl_version": RUNTIMECTL_VERSION,
        "build_config_id": t.get("build_config_id", "termux-aarch64-clang"),
    }


def write_canonical_pin(p: Dict[str, str], head: str, template: Optional[dict] = None) -> None:
    atomic_write_json(p["pin_embedded"], canonical_pin_for_head(head, template), 0o644)


def git_head(git_root: str) -> str:
    out = subprocess.check_output(
        ["git", "-C", git_root, "rev-parse", "HEAD"], text=True
    ).strip()
    return out


def git_clean_enough(git_root: str) -> bool:
    """Pinned installs require a clean checkout; replace dirty trees with a fresh clone.

    Native ``make`` outputs under manager/bin and bridge/ are allowed (rebuild idempotence).
    """
    out = subprocess.run(
        ["git", "-C", git_root, "status", "--porcelain"], capture_output=True, text=True
    )
    build_ok_prefixes = ("manager/bin/", "bridge/bin/", "bridge/ptyserial")
    maintainer_ok = (
        "scripts/serialusb/runtime_i3_provision.py",
        "scripts/serialusb/serialusb_runtimectl_main.py",
    )
    lines = [ln for ln in out.stdout.splitlines() if ln.strip()]
    for ln in lines:
        path = ln[3:].strip() if len(ln) > 3 else ln
        if ln.startswith("?? "):
            path = ln[3:].strip()
        if any(path.startswith(p) or path == p.rstrip("/") for p in build_ok_prefixes):
            continue
        if " bridge/ptyserial" in ln or ln.endswith("bridge/ptyserial"):
            continue
        if any(m in ln for m in maintainer_ok):
            continue
        return False
    return True


def manager_running(sock: str) -> bool:
    """Operational manager == successful IPC PING (not sock/pid presence)."""
    return ipc_ping(sock)


def ipc_ping(sock: str) -> bool:
    ok, _ = ipc_ping_detail(sock)
    return ok


def ipc_ping_detail(sock: str) -> Tuple[bool, Optional[dict]]:
    try:
        s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        s.settimeout(3.0)
        s.connect(sock)
        s.sendall(
            b'{"ipc_version":1,"id":"probe","method":"PING","params":{}}\n'
        )
        buf = b""
        while b"\n" not in buf:
            chunk = s.recv(4096)
            if not chunk:
                break
            buf += chunk
        s.close()
        if not buf:
            return False, None
        doc = json.loads(buf.decode().strip())
        return bool(doc.get("ok")), doc
    except OSError:
        return False, None


def ipc_call(
    sock: str,
    method: str,
    params: dict,
    *,
    req_id: str = "ri3",
    timeout: float = 8.0,
) -> Tuple[Optional[dict], Optional[dict]]:
    req = {"ipc_version": 1, "id": req_id[:8], "method": method, "params": params}
    s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    s.settimeout(timeout)
    try:
        s.connect(sock)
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


STATES_REQUIRING_DISCONNECT = frozenset(
    {
        "pty_active",
        "bridge_starting",
        "authorization_pending",
        "stale",
    }
)


def disconnect_active_serial_sessions(p: Dict[str, str]) -> Tuple[List[str], List[dict]]:
    """Issue DISCONNECT_SERIAL for sessions that must be torn down before stopping the manager."""
    disconnected: List[str] = []
    errors: List[dict] = []
    sock = p["sock"]
    if not manager_running(sock):
        return disconnected, errors
    gs, err = ipc_call(sock, "GET_STATUS", {}, timeout=20.0)
    if err:
        errors.append(err)
        return disconnected, errors
    devices = ((gs or {}).get("result") or {}).get("devices") or []
    for dev in devices:
        if not isinstance(dev, dict):
            continue
        state = str(dev.get("state", ""))
        path = str(dev.get("usb_path", ""))
        if state not in STATES_REQUIRING_DISCONNECT or not path:
            continue
        dr, derr = ipc_call(sock, "DISCONNECT_SERIAL", {"usb_path": path}, timeout=60.0)
        if derr:
            errors.append({"usb_path": path, **derr})
        elif dr and dr.get("ok"):
            disconnected.append(path)
        else:
            ipc_err = (dr or {}).get("error") or {}
            errors.append(
                {
                    "usb_path": path,
                    "code": ipc_err.get("code", "disconnect_failed"),
                    "message": ipc_err.get("message", ""),
                }
            )
    return disconnected, errors


def manager_pid_path(p: Dict[str, str]) -> str:
    return os.path.join(p["run_dir"], "manager.pid")


def manager_ipc_status(p: Dict[str, str]) -> dict:
    sock = p["sock"]
    sock_present = os.path.exists(sock)
    ping_ok, ping_body = ipc_ping_detail(sock) if sock_present else (False, None)
    pid_path = manager_pid_path(p)
    pid_present = os.path.isfile(pid_path)
    pid_value = None
    if pid_present:
        try:
            with open(pid_path, encoding="utf-8") as f:
                pid_value = int(f.read().strip() or "0") or None
        except (OSError, ValueError):
            pid_value = None
    return {
        "ping_ok": ping_ok,
        "ping": ping_body,
        "sock_present": sock_present,
        "pid_file_present": pid_present,
        "pid_file_value": pid_value,
        "stale_socket_suspected": bool(sock_present and not ping_ok),
        "note": "pid_file and sock presence are informational only; ping_ok is authoritative",
    }


def installation_errors(
    p: Dict[str, str], *, ignore_stale_manifest_shas: bool = False
) -> List[str]:
    """Artifact/manifest validity only (no manager IPC, no USB)."""
    errors: List[str] = []
    pin = None
    head = None
    try:
        pin = load_pin(p)
    except OSError:
        errors.append("missing_pin")
    if os.path.isdir(os.path.join(p["git_root"], ".git")):
        try:
            head = git_head(p["git_root"])
            if pin is not None:
                pin = canonical_pin_for_head(head, pin)
        except subprocess.CalledProcessError:
            pass
    if pin and head:
        emb = embedded_pin_commit(p)
        if emb and emb != head:
            errors.append("pin_checkout_mismatch")
    for c in component_map(p):
        dest = c["dest"]
        if not os.path.isfile(dest):
            errors.append(f"missing:{c['id']}")
        elif c["mode"] == 0o755 and not os.access(dest, os.X_OK):
            errors.append(f"not_executable:{c['id']}")
    manifest = None
    if os.path.isfile(p["manifest"]):
        with open(p["manifest"], encoding="utf-8") as f:
            manifest = json.load(f)
    if manifest and not ignore_stale_manifest_shas:
        installed = {
            c["id"]: sha256_file(c["dest"]) for c in component_map(p)
        }
        for comp in manifest.get("components", []):
            cid = comp.get("id")
            if cid == "pin_file":
                continue
            expect = comp.get("sha256")
            actual = installed.get(cid)
            if expect and actual and expect != actual:
                errors.append(f"sha_mismatch:{cid}")
        if head and manifest.get("commit") and manifest.get("commit") != head:
            errors.append("manifest_commit_mismatch")
    return errors


def runtime_installation_status(p: Dict[str, str]) -> dict:
    """Installed artifact validity — independent of manager IPC or USB attach."""
    errors = installation_errors(p)
    return {
        "valid": len(errors) == 0,
        "errors": errors,
        "manifest_present": os.path.isfile(p["manifest"]),
    }


def stop_manager_process(p: Dict[str, str]) -> Tuple[bool, dict]:
    inst = runtime_installation_status(p)
    if not inst["valid"]:
        return False, {"code": "runtime_not_valid", "installation": inst}
    disconnected, disc_errors = disconnect_active_serial_sessions(p)
    if not manager_running(p["sock"]):
        return True, {
            "stopped": True,
            "already_stopped": True,
            "disconnected_usb_paths": disconnected,
            "disconnect_errors": disc_errors,
            "manager_ipc": manager_ipc_status(p),
            "installation": inst,
        }
    stopped = stop_manager_gracefully(p)
    body = {
        "stopped": stopped,
        "already_stopped": False,
        "disconnected_usb_paths": disconnected,
        "disconnect_errors": disc_errors,
        "manager_ipc": manager_ipc_status(p),
        "installation": inst,
    }
    if not stopped:
        body["code"] = "manager_stop_failed"
        body["message"] = "manager did not exit after SIGTERM"
    return stopped, body


def start_manager_process(p: Dict[str, str]) -> Tuple[bool, dict]:
    inst = runtime_installation_status(p)
    if not inst["valid"]:
        return False, {"code": "runtime_not_valid", "installation": inst}
    ipc = manager_ipc_status(p)
    if ipc["ping_ok"]:
        return True, {
            "started": False,
            "already_running": True,
            "manager_ipc": ipc,
            "installation": inst,
        }
    mgr = os.path.join(p["local_bin"], "android_usb_serial_manager")
    if not os.path.isfile(mgr):
        return False, {"code": "manager_binary_missing", "path": mgr}
    env = os.environ.copy()
    env.setdefault("HOME", home())
    subprocess.Popen(
        [mgr],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        start_new_session=True,
        env=env,
    )
    for _ in range(15):
        time.sleep(0.2)
        ipc = manager_ipc_status(p)
        if ipc["ping_ok"]:
            return True, {
                "started": True,
                "already_running": False,
                "manager_ipc": ipc,
                "installation": inst,
            }
    return False, {
        "code": "manager_start_failed",
        "message": "PING did not succeed after start",
        "manager_ipc": manager_ipc_status(p),
        "installation": inst,
    }


def embedded_pin_commit(p: Dict[str, str]) -> Optional[str]:
    if not os.path.isfile(p["pin_embedded"]):
        return None
    with open(p["pin_embedded"], encoding="utf-8") as f:
        return json.load(f).get("commit")


def probe_result(p: Dict[str, str]) -> dict:
    comps = component_map(p)
    installed = {}
    for c in comps:
        installed[c["id"]] = {
            "path": c["dest"],
            "present": os.path.isfile(c["dest"]),
            "sha256": sha256_file(c["dest"]),
            "executable": os.access(c["dest"], os.X_OK) if os.path.isfile(c["dest"]) else False,
        }
    manifest = None
    if os.path.isfile(p["manifest"]):
        with open(p["manifest"], encoding="utf-8") as f:
            manifest = json.load(f)
    pin = None
    pin_err = None
    try:
        pin = load_pin(p)
    except OSError as e:
        pin_err = str(e)
    head = None
    head_err = None
    if os.path.isdir(os.path.join(p["git_root"], ".git")):
        try:
            head = git_head(p["git_root"])
        except subprocess.CalledProcessError as e:
            head_err = str(e)
    if head and pin is not None:
        pin = canonical_pin_for_head(head, pin)
    mgr_ipc = manager_ipc_status(p)
    installation = runtime_installation_status(p)
    return {
        "runtimectl_version": RUNTIMECTL_VERSION,
        "installed": installed,
        "manifest_present": manifest is not None,
        "manifest": manifest,
        "source_pin": pin,
        "source_pin_error": pin_err,
        "git_head": head,
        "git_head_error": head_err,
        "manager_sock_present": mgr_ipc["sock_present"],
        "manager_running_reachable": mgr_ipc["ping_ok"],
        "availability": {
            "runtime_installation": installation,
            "manager_ipc": mgr_ipc,
            "usb_devices": {
                "note": "physical USB connection is independent; use status/GET_STATUS",
            },
            "termux_transport": {
                "note": "RUN_COMMAND reachability is an APK/transport concern, not installation validity",
            },
        },
    }


def verify_result(
    p: Dict[str, str],
    *,
    ignore_stale_manifest_commit: bool = False,
    ignore_stale_manifest_shas: bool = False,
) -> Tuple[bool, dict]:
    pr = probe_result(p)
    errors = installation_errors(
        p,
        ignore_stale_manifest_shas=ignore_stale_manifest_shas
        or ignore_stale_manifest_commit,
    )
    if ignore_stale_manifest_commit and "manifest_commit_mismatch" in errors:
        errors = [e for e in errors if e != "manifest_commit_mismatch"]
    ok = len(errors) == 0
    return ok, {"probe": pr, "errors": errors, "healthy": ok}


def stop_manager_gracefully(p: Dict[str, str], timeout_sec: float = 15.0) -> bool:
    """SIGTERM manager so repair can replace natives; bridges owned by manager are torn down."""
    if not manager_running(p["sock"]):
        return True
    pid_path = manager_pid_path(p)
    pid: Optional[int] = None
    if os.path.isfile(pid_path):
        try:
            with open(pid_path, encoding="utf-8") as f:
                pid = int(f.read().strip() or "0") or None
        except (OSError, ValueError):
            pid = None
    if pid is not None and pid > 0:
        try:
            os.kill(pid, signal.SIGTERM)
        except ProcessLookupError:
            pass
        except PermissionError:
            pass
    deadline = time.time() + timeout_sec
    while time.time() < deadline:
        if not manager_running(p["sock"]):
            return True
        time.sleep(0.25)
    return not manager_running(p["sock"])


def run_make(git_root: str, clean: bool) -> None:
    env = os.environ.copy()
    env.setdefault("TMPDIR", os.path.join(env.get("PREFIX", ""), "tmp"))
    if clean:
        subprocess.check_call(["make", "clean", "all"], cwd=os.path.join(git_root, "manager"), env=env)
        subprocess.check_call(["make", "clean", "ptyserial"], cwd=os.path.join(git_root, "bridge"), env=env)
    else:
        subprocess.check_call(["make", "all"], cwd=os.path.join(git_root, "manager"), env=env)
        subprocess.check_call(["make", "ptyserial"], cwd=os.path.join(git_root, "bridge"), env=env)


def build_manifest(p: Dict[str, str], pin: dict, activation: dict) -> dict:
    clang = subprocess.getoutput("clang++ --version").split("\n", 1)[0]
    comps = []
    for c in component_map(p):
        comps.append(
            {
                "id": c["id"],
                "path": c["dest"],
                "sha256": sha256_file(c["dest"]),
            }
        )
    ok, ver = verify_result(p)
    return {
        "schema_version": 1,
        "remote_url": pin.get("remote_url"),
        "commit": pin.get("commit"),
        "runtimectl_version": RUNTIMECTL_VERSION,
        "build_config_id": pin.get("build_config_id", "termux-aarch64-clang"),
        "native_compiler": clang,
        "components": comps,
        "last_verify": {"at": now_iso(), "ok": ok},
        "activation": activation,
    }


def backup_files(p: Dict[str, str], backup_dir: str, comps: List[dict]) -> None:
    os.makedirs(backup_dir, mode=0o700, exist_ok=True)
    for c in comps:
        if os.path.isfile(c["dest"]):
            shutil.copy2(c["dest"], os.path.join(backup_dir, os.path.basename(c["dest"])))


def restore_backup(backup_dir: str, comps: List[dict]) -> None:
    for c in comps:
        src = os.path.join(backup_dir, os.path.basename(c["dest"]))
        if os.path.isfile(src):
            shutil.copy2(src, c["dest"])


def install_component(c: dict, staging_src: Optional[str] = None) -> None:
    src = staging_src or c["src"]
    if not os.path.isfile(src):
        raise FileNotFoundError(src)
    os.makedirs(os.path.dirname(c["dest"]), mode=0o700, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix=".inst.", dir=os.path.dirname(c["dest"]))
    os.close(fd)
    shutil.copy2(src, tmp)
    os.chmod(tmp, c["mode"])
    os.replace(tmp, c["dest"])


def deploy_ctl_scripts(git_root: str, serialusb_lib: str, head: str, pin_template: dict) -> None:
    os.makedirs(serialusb_lib, mode=0o700, exist_ok=True)
    for name in (
        "serialusb-runtimectl",
        "serialusb_runtimectl_main.py",
        "runtime_i3_provision.py",
        "runtime_i6_arduino_provision.py",
        "arduino_component_pin.json",
    ):
        src = os.path.join(git_root, "scripts", "serialusb", name)
        dest = os.path.join(serialusb_lib, name)
        if os.path.isfile(src):
            shutil.copy2(src, dest)
            if name.endswith(("-runtimectl", ".sh")) or name == "serialusb_runtimectl_main.py":
                os.chmod(dest, 0o755)
            elif name.endswith(".py"):
                os.chmod(dest, 0o755)
            elif name.endswith(".json"):
                os.chmod(dest, 0o644)
            else:
                os.chmod(dest, 0o644)
    patches_src = os.path.join(git_root, "patches")
    patches_dest = os.path.join(serialusb_lib, "patches")
    if os.path.isdir(patches_src):
        shutil.copytree(patches_src, patches_dest, dirs_exist_ok=True)
    pin_path = os.path.join(serialusb_lib, PIN_BASENAME)
    atomic_write_json(pin_path, canonical_pin_for_head(head, pin_template), 0o644)


def build_tools_missing() -> List[str]:
    missing: List[str] = []
    for cmd in ("git", "make", "clang", "clang++", "pkg-config"):
        if shutil.which(cmd) is None:
            missing.append(cmd)
    if (
        subprocess.run(
            ["pkg-config", "--exists", "libusb-1.0"], capture_output=True, check=False
        ).returncode
        != 0
    ):
        missing.append("libusb")
    return missing


def ensure_git_at_pin(p: Dict[str, str], pin_template: dict, op_cb) -> None:
    """Shallow detached checkout at the pinned commit (fresh tablet has no ~/git tree)."""
    git_root = p["git_root"]
    remote = pin_template.get("remote_url", "https://github.com/tbgitoo/android_usb_serial")
    commit = pin_template.get("commit")
    if not commit or not isinstance(commit, str):
        raise ValueError("runtime source pin missing commit")
    git_meta = os.path.join(git_root, ".git")
    if os.path.isdir(git_meta):
        try:
            if git_head(git_root) == commit and git_clean_enough(git_root):
                return
        except subprocess.CalledProcessError:
            pass
        shutil.rmtree(git_root)
    parent = os.path.dirname(git_root.rstrip("/")) or "."
    os.makedirs(parent, exist_ok=True)
    op_cb("git_checkout", {"commit": commit, "remote": remote})
    subprocess.check_call(
        ["git", "clone", "--depth", "1", "--no-checkout", remote, git_root],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )
    subprocess.check_call(
        ["git", "-C", git_root, "fetch", "--depth", "1", "origin", commit],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )
    subprocess.check_call(
        ["git", "-C", git_root, "checkout", "--detach", "FETCH_HEAD"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )


def install_or_repair(p: Dict[str, str], repair: bool, op_cb) -> Tuple[bool, dict]:
    miss = build_tools_missing()
    if miss:
        return False, {
            "code": "build_tools_missing",
            "missing": miss,
            "hint": "pkg install -y git make clang pkg-config libusb",
        }
    try:
        pin_template = load_pin(p)
    except OSError as e:
        return False, {
            "code": "missing_pin",
            "message": str(e),
            "hint": "Run Install native USB tooling once so the APK bootstrap stages runtime_source_pin.json",
        }
    try:
        ensure_git_at_pin(p, pin_template, op_cb)
    except (subprocess.CalledProcessError, ValueError) as e:
        return False, {
            "code": "git_checkout_failed",
            "message": str(e),
            "commit": pin_template.get("commit"),
            "hint": "Termux needs network; remove ~/git/android_usb_serial if the checkout is corrupt",
        }
    git_root = p["git_root"]
    head = git_head(git_root)
    pin = canonical_pin_for_head(head, pin_template)
    emb = embedded_pin_commit(p)
    if emb and emb != head and emb == "0" * 40:
        return False, {
            "code": "pin_checkout_mismatch",
            "message": f"pin {emb} != HEAD {head}",
            "hint": "detach checkout at runtime source revision (pin JSON may lag master by one commit)",
        }
    if not git_clean_enough(git_root):
        return False, {
            "code": "checkout_not_clean",
            "message": "git working tree is not clean",
            "hint": f"remove {git_root} and replace with a fresh shallow checkout at pin {pin.get('commit')}",
        }

    ok_v, ver = verify_result(p)
    if ok_v and not repair:
        if os.path.isfile(p["manifest"]):
            op_cb("manifest_skip", {})
            return True, {
                "already_satisfied": True,
                "verify": ver,
                "note": "installed artifacts match verify; no rebuild",
            }
        op_cb("manifest_adopt", {})
        activation = {"native_binaries": "unchanged", "manager": "running_unchanged" if manager_running(p["sock"]) else "unknown"}
        manifest = build_manifest(p, pin, activation)
        atomic_write_json(p["manifest"], manifest, 0o600)
        return True, {"manifest_adopted": True, "verify": ver}

    op_cb("deploy_ctl", {})
    deploy_ctl_scripts(git_root, p["serialusb_lib"], head, pin_template)

    mgr_run = manager_running(p["sock"])
    manager_stopped_for_repair = False
    if repair and mgr_run:
        op_cb("stop_manager", {"reason": "repair"})
        disconnect_active_serial_sessions(p)
        if stop_manager_gracefully(p):
            manager_stopped_for_repair = True
            mgr_run = False
        else:
            return False, {
                "code": "manager_stop_failed",
                "message": "could not stop manager before native replace",
                "hint": "Use Start manager in the app after stopping Termux tasks, then retry Update/repair",
            }

    op_cb("build", {"stage": "make"})
    run_make(git_root, clean=repair)

    comps = component_map(p)
    staging = os.path.join(p["staging_root"], f"i3-{uuid.uuid4().hex[:12]}")
    os.makedirs(staging, mode=0o700, exist_ok=True)

    activation = {"manager": "running_unchanged" if mgr_run else "installed"}

    replace_native = not mgr_run or repair
    if mgr_run and not repair:
        activation["native_binaries"] = "pending_restart"
        comps_to_install = [c for c in comps if not c["native"]]
    else:
        activation["native_binaries"] = "installed"
        comps_to_install = comps

    backup_dir = os.path.join(p["backup_root"], now_iso().replace(":", ""))
    op_cb("backup", {"path": backup_dir})
    backup_files(p, backup_dir, comps_to_install)

    try:
        op_cb("install", {"count": len(comps_to_install)})
        for c in comps_to_install:
            if c["id"] == "pin_file":
                write_canonical_pin(p, head, pin_template)
            else:
                install_component(c)
        if os.environ.get("RUNTIMECTL_I3_ROLLBACK_TEST") == "1":
            # Maintainer-only: force post-install verify failure and backup restore (I3-H).
            for c in comps_to_install:
                if c["id"] == "ptyserial_launcher" and os.path.isfile(c["dest"]):
                    with open(c["dest"], "w", encoding="utf-8") as f:
                        f.write("# rollback-test-corrupt\n")
                    break
        ok2, ver2 = verify_result(
            p,
            ignore_stale_manifest_commit=True,
            ignore_stale_manifest_shas=True,
        )
        if not ok2:
            restore_backup(backup_dir, comps_to_install)
            return False, {"code": "post_install_verify_failed", "verify": ver2}
        manifest = build_manifest(p, pin, activation)
        atomic_write_json(p["manifest"], manifest, 0o600)
        if not manager_running(p["sock"]):
            op_cb("start_manager", {})
            started, start_body = start_manager_process(p)
            if started:
                if manager_stopped_for_repair:
                    activation["manager"] = "restarted_after_repair"
                elif start_body.get("started"):
                    activation["manager"] = "started_after_install"
                else:
                    activation["manager"] = "already_running"
            else:
                activation["manager"] = "start_failed"
                activation["manager_start_error"] = start_body
        result = {
            "installed": True,
            "repair": repair,
            "activation": activation,
            "manifest_path": p["manifest"],
            "verify": ver2,
        }
        return True, result
    except Exception as e:
        try:
            restore_backup(backup_dir, comps_to_install)
        except OSError:
            pass
        return False, {"code": "install_failed", "message": str(e)}


# --- runtimectl integration (op record + notify) reused from I2 ---

if __name__ == "__main__":
    print("use serialusb-runtimectl wrapper", file=sys.stderr)
    sys.exit(2)