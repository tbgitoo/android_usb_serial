#!/data/data/com.termux/files/usr/bin/env python3
"""A10.1-I6 optional Arduino toolchain provisioning (Termux). Invoked by serialusb-runtimectl."""
from __future__ import annotations

import datetime
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import uuid
from typing import Any, Callable, Dict, List, Optional, Tuple

ARDUINO_CTL_VERSION = os.environ.get("RUNTIMECTL_ARDUINO_VERSION", "i6-0.1.0")
PIN_BASENAME = "arduino_component_pin.json"
ARDUINO_LONG_OPS = frozenset({"arduino_install", "arduino_repair"})
UNRESOLVED = frozenset({"pending", "running", "interrupted_or_unknown"})

OpCb = Callable[[str, Any], None]


def home() -> str:
    return os.environ.get("HOME", "/data/data/com.termux/files/home")


def paths() -> Dict[str, str]:
    h = home()
    return {
        "home": h,
        "git_parent": os.path.join(h, "git"),
        "local_bin": os.path.join(h, ".local", "bin"),
        "packages_root": os.path.join(h, "packages", "builtin", "tools"),
        "config_dir": os.path.join(h, ".config", "android_usb_serial"),
        "manifest": os.path.join(
            h, ".config", "android_usb_serial", "arduino-runtime-manifest.json"
        ),
        "arduino_config": os.path.join(h, ".config", "arduino-cli", "arduino-cli.yaml"),
        "state_dir": os.path.join(h, ".android_usb_serial", "state"),
        "op_file": os.path.join(h, ".android_usb_serial", "state", "arduino-runtimectl-op.json"),
        "staging_root": os.path.join(h, ".android_usb_serial", "staging", "arduino"),
        "backup_root": os.path.join(h, ".android_usb_serial", "backups", "arduino"),
        "usb_git_root": os.path.join(h, "git", "android_usb_serial"),
        "serialusb_lib": os.path.join(h, ".local", "lib", "serialusb"),
        "pin_embedded": os.path.join(h, ".local", "lib", "serialusb", PIN_BASENAME),
    }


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


SHELL_BLOCK_BEGIN = "# BEGIN SerialUSBManager Arduino CLI"
SHELL_BLOCK_END = "# END SerialUSBManager Arduino CLI"

SHELL_BLOCK = """\
# BEGIN SerialUSBManager Arduino CLI
export ARDUINO_CONFIG_FILE="$HOME/.config/arduino-cli/arduino-cli.yaml"

case ":$PATH:" in
    *":$HOME/.local/bin:"*) ;;
    *) export PATH="$HOME/.local/bin:$PATH" ;;
esac
# END SerialUSBManager Arduino CLI
"""


def ensure_arduino_shell_environment(p: Dict[str, str]) -> dict:
    """Best-effort interactive Bash setup; never required for native tooling."""
    bashrc = os.path.join(p["home"], ".bashrc")

    try:
        if os.path.islink(bashrc):
            return {
                "status": "skipped",
                "reason": "bashrc_is_symlink",
            }

        if os.path.exists(bashrc):
            with open(bashrc, "r", encoding="utf-8") as f:
                original = f.read()
            mode = os.stat(bashrc).st_mode & 0o777
        else:
            original = ""
            mode = 0o600

        begin_count = original.count(SHELL_BLOCK_BEGIN)
        end_count = original.count(SHELL_BLOCK_END)

        if begin_count != end_count or begin_count > 1:
            return {
                "status": "skipped",
                "reason": "ambiguous_managed_block",
            }

        if begin_count == 1:
            start = original.index(SHELL_BLOCK_BEGIN)
            end = original.index(SHELL_BLOCK_END) + len(SHELL_BLOCK_END)

            updated = original[:start] + SHELL_BLOCK.rstrip("\n") + original[end:]
        else:
            separator = "" if not original else (
                "\n" if original.endswith("\n") else "\n\n"
            )
            updated = original + separator + SHELL_BLOCK

        if updated == original:
            return {"status": "unchanged", "path": bashrc}

        fd, tmp = tempfile.mkstemp(
            prefix=".bashrc.", dir=p["home"]
        )
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                f.write(updated)
            os.chmod(tmp, mode)
            os.replace(tmp, bashrc)
        finally:
            if os.path.exists(tmp):
                os.unlink(tmp)

        return {
            "status": "updated" if original else "created",
            "path": bashrc,
        }

    except (OSError, UnicodeError) as e:
        return {
            "status": "skipped",
            "reason": str(e),
        }


def load_pin() -> dict:
    script_dir = os.path.dirname(os.path.abspath(__file__))
    for candidate in (
        paths()["pin_embedded"],
        os.path.join(script_dir, PIN_BASENAME),
        os.path.join(paths()["usb_git_root"], "scripts", "serialusb", PIN_BASENAME),
    ):
        if os.path.isfile(candidate):
            with open(candidate, encoding="utf-8") as f:
                return json.load(f)
    raise FileNotFoundError("arduino component pin missing")


def dest_abs(p: Dict[str, str], comp: dict) -> str:
    return os.path.join(p["home"], comp["dest_relpath"])


def git_dir(p: Dict[str, str], comp: dict) -> str:
    return os.path.join(p["git_parent"], comp["git_dir"])


def patches_dir(p: Dict[str, str]) -> str:
    for candidate in (
        os.path.join(p["serialusb_lib"], "patches"),
        os.path.join(p["usb_git_root"], "patches"),
        os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "patches"),
    ):
        if os.path.isdir(candidate):
            return os.path.abspath(candidate)
    raise FileNotFoundError("patches directory not found")


def resolve_patch(pin: dict, patch_id: str) -> Tuple[str, dict]:
    meta = pin["patches"][patch_id]
    patch_path = os.path.join(patches_dir(paths()), meta["filename"])
    if not os.path.isfile(patch_path):
        raise FileNotFoundError(patch_path)
    expect = meta.get("sha256")
    actual = sha256_file(patch_path)
    if expect and actual and expect != actual:
        raise ValueError(f"patch sha mismatch for {patch_id}")
    return patch_path, meta


def git_head(repo: str) -> str:
    return subprocess.check_output(
        ["git", "-C", repo, "rev-parse", "HEAD"], text=True
    ).strip()


def git_porcelain(repo: str) -> List[str]:
    out = subprocess.run(
        ["git", "-C", repo, "status", "--porcelain"], capture_output=True, text=True
    )
    return [ln for ln in out.stdout.splitlines() if ln.strip()]


def git_clean_enough(
    repo: str,
    allowed_untracked_prefixes: Optional[List[str]] = None,
) -> bool:
    """Allow known I6 patch/build artifacts; reject unexpected changes."""
    name = os.path.basename(os.path.normpath(repo))

    allowed_untracked = set(allowed_untracked_prefixes or [])
    allowed_modified = set()

    if name == "arduino-cli":
        allowed_untracked.update({
            "inventory.yaml",
            "library_index.json",
            "library_index.json.sig",
            "package_index.json",
            "package_index.json.sig",
        })

    elif name == "serial-discovery":
        allowed_modified.add("sync/sync_linux.go")
        allowed_untracked.update({
            "sync/manager_ipc_android.go",
            "sync/sync_android.go",
            "sync/sync_android_test.go",
        })

    elif name == "ctags":
        allowed_modified.add("configure.ac")
        allowed_untracked.add("configure.ac.orig")

    for ln in git_porcelain(repo):
        status = ln[:2]
        path = ln[3:].strip()

        if status == "??" and path in allowed_untracked:
            continue

        if status in (" M", "M ") and path in allowed_modified:
            continue

        return False

    return True


def ensure_git_source(
    repo: str,
    remote: str,
    commit: str,
    op_cb: OpCb,
    *,
    allowed_untracked: Optional[List[str]] = None,
) -> None:
    """Checkout pinned commit; preserve correct clean trees; never reset --hard."""
    git_meta = os.path.join(repo, ".git")
    if os.path.isdir(git_meta):
        try:
            head = git_head(repo)
        except subprocess.CalledProcessError as e:
            raise RuntimeError(f"git head failed: {repo}") from e
        if head != commit:
            raise RuntimeError(
                f"wrong_revision:{repo} head={head[:12]} expected={commit[:12]}"
            )
        if not git_clean_enough(repo, allowed_untracked):
            raise RuntimeError(f"dirty_tree:{repo}")
        op_cb(
            "git_download",
            {
                "repo": os.path.basename(repo.rstrip("/")),
                "commit": commit,
                "phase": "present",
            },
        )
        return
    parent = os.path.dirname(repo) or "."
    os.makedirs(parent, exist_ok=True)
    repo_name = os.path.basename(repo.rstrip("/"))
    op_cb(
        "git_download",
        {
            "repo": repo_name,
            "remote": remote,
            "commit": commit,
            "phase": "clone",
        },
    )
    subprocess.check_call(
        ["git", "clone", "--depth", "1", "--no-checkout", remote, repo],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )
    op_cb(
        "git_download",
        {"repo": repo_name, "commit": commit, "phase": "fetch"},
    )
    subprocess.check_call(
        ["git", "-C", repo, "fetch", "--depth", "1", "origin", commit],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )
    op_cb(
        "git_download",
        {"repo": repo_name, "commit": commit, "phase": "checkout"},
    )
    subprocess.check_call(
        ["git", "-C", repo, "checkout", "--detach", "FETCH_HEAD"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )


def patch_already_applied(repo: str, patch_id: str, pin: dict) -> bool:
    if patch_id == "serial_discovery_android":
        return os.path.isfile(os.path.join(repo, "sync", "manager_ipc_android.go"))
    if patch_id == "ctags_android":
        cfg = os.path.join(repo, "configure.ac")
        if not os.path.isfile(cfg):
            return False
        with open(cfg, encoding="utf-8", errors="replace") as f:
            return "int main(void)" in f.read()
    return False


def apply_patch_if_needed(
    repo: str, patch_id: str, pin: dict, op_cb: OpCb
) -> Tuple[bool, str]:
    if patch_already_applied(repo, patch_id, pin):
        return False, "already_applied"
    patch_path, _ = resolve_patch(pin, patch_id)
    op_cb("patch_apply", {"patch_id": patch_id, "repo": repo})
    subprocess.check_call(
        ["patch", "-p1", "-i", patch_path], cwd=repo, stdout=subprocess.DEVNULL
    )
    return True, "applied"


def _libusb_pkg_config_ok() -> bool:
    if shutil.which("pkg-config") is None:
        return False
    return (
        subprocess.run(
            ["pkg-config", "--exists", "libusb-1.0"], capture_output=True, check=False
        ).returncode
        == 0
    )


def _arduino_termux_pkg_specs() -> List[Tuple[str, Callable[[], bool]]]:
    return [
        ("git", lambda: shutil.which("git") is not None),
        ("make", lambda: shutil.which("make") is not None),
        ("clang", lambda: shutil.which("clang") is not None),
        ("curl", lambda: shutil.which("curl") is not None),
        ("patch", lambda: shutil.which("patch") is not None),
        ("pkg-config", lambda: shutil.which("pkg-config") is not None),
        ("libusb", _libusb_pkg_config_ok),
        ("golang", lambda: shutil.which("go") is not None),
        (
            "autoconf",
            lambda: shutil.which("autoconf") is not None
            and shutil.which("autoheader") is not None,
        ),
        ("automake", lambda: shutil.which("automake") is not None),
    ]


def arduino_termux_packages_to_install() -> List[str]:
    """Pkg names still missing for a full I6 install (stable order)."""
    return [pkg for pkg, satisfied in _arduino_termux_pkg_specs() if not satisfied()]


def build_tools_missing(for_install: bool) -> List[str]:
    missing: List[str] = []
    for cmd in ("git", "go", "clang", "make", "patch", "curl"):
        if shutil.which(cmd) is None:
            missing.append(cmd)
    if for_install:
        for cmd in ("autoheader", "autoconf", "automake"):
            if shutil.which(cmd) is None:
                missing.append(cmd)
    if not _libusb_pkg_config_ok():
        missing.append("libusb")
    return missing


def ensure_arduino_termux_packages(op_cb: OpCb) -> Tuple[bool, dict]:
    """Install missing Termux build packages one-by-one (APK-visible progress)."""
    pkgs = arduino_termux_packages_to_install()
    total = len(pkgs)
    if total == 0:
        op_cb("pkg_install", {"phase": "skip", "message": "build packages already present"})
        return True, {}
    pkg_bin = shutil.which("pkg")
    if pkg_bin is None:
        return False, {
            "code": "termux_pkg_unavailable",
            "message": "pkg not found (Termux package manager)",
        }
    for index, pkg in enumerate(pkgs, start=1):
        op_cb(
            "pkg_install",
            {"pkg": pkg, "step": index, "total": total, "phase": "start"},
        )
        proc = subprocess.run(
            [pkg_bin, "install", "-y", pkg],
            capture_output=True,
            text=True,
            check=False,
        )
        if proc.returncode != 0:
            tail = (proc.stderr or proc.stdout or "")[-2048:]
            op_cb(
                "pkg_install",
                {
                    "pkg": pkg,
                    "step": index,
                    "total": total,
                    "phase": "failed",
                    "stderr_tail": tail,
                },
            )
            return False, {
                "code": "arduino_pkg_install_failed",
                "pkg": pkg,
                "stderr_tail": tail,
            }
        op_cb(
            "pkg_install",
            {"pkg": pkg, "step": index, "total": total, "phase": "done"},
        )
    still = build_tools_missing(for_install=True)
    if still:
        return False, {
            "code": "arduino_build_tools_missing",
            "missing": still,
            "message": "packages installed but tools still missing",
        }
    return True, {}


def go_android_env() -> dict:
    env = os.environ.copy()
    env["GOOS"] = "android"
    env["GOARCH"] = "arm64"
    return env


def build_component(
    p: Dict[str, str],
    comp: dict,
    pin: dict,
    staging_bin: str,
    op_cb: OpCb,
) -> None:
    repo = git_dir(p, comp)
    kind = comp["install_kind"]
    name = comp["binary_name"]
    remote = comp["remote_url"]
    commit = comp["commit"]
    allowed: List[str] = []
    if kind == "dfu_cgo_builtin":
        allowed = [
            "dfu-util-0.11",
            "dfu-util_dfuse_mem.c",
            "dfu-util_dfu_util.c",
            "dfu-util_quirks.c",
        ]
    ensure_git_source(repo, remote, commit, op_cb, allowed_untracked=allowed)
    pid = comp.get("patch_id")
    if pid:
        apply_patch_if_needed(repo, pid, pin, op_cb)
    os.makedirs(os.path.dirname(staging_bin), mode=0o700, exist_ok=True)
    if os.environ.get("RUNTIMECTL_I6_SKIP_BUILD") == "1":
        if os.path.isfile(dest_abs(p, comp)):
            shutil.copy2(dest_abs(p, comp), staging_bin)
            os.chmod(staging_bin, 0o755)
            return
        raise FileNotFoundError(f"skip-build but no installed {comp['id']}")
    if kind == "go_binary_root":
        op_cb("build", {"component": comp["id"], "kind": kind})
        subprocess.check_call(
            ["go", "build", "-o", staging_bin, "."],
            cwd=repo,
            env=os.environ.copy(),
        )
    elif kind == "go_binary_builtin":
        op_cb("build", {"component": comp["id"], "kind": kind})
        subprocess.check_call(
            ["go", "build", "-o", staging_bin, "."],
            cwd=repo,
            env=go_android_env(),
        )
    elif kind == "dfu_cgo_builtin":
        prepare_dfu_util_sources(repo, op_cb)
        prefix = os.environ.get("PREFIX", "/data/data/com.termux/files/usr")
        env = go_android_env()
        env["CGO_ENABLED"] = "1"
        env["CC"] = "clang"
        src = repo
        env["CGO_CPPFLAGS"] = (
            f"-DHAVE_UNISTD_H -DHAVE_NANOSLEEP -DHAVE_ERR -I. -I{src}/dfu-util-0.11/src "
            f"-I{prefix}/include/libusb-1.0"
        )
        env["CGO_CFLAGS"] = f"{env['CGO_CPPFLAGS']} -Wall"
        env["CGO_LDFLAGS"] = f"-L{prefix}/lib -lusb-1.0"
        op_cb("build", {"component": comp["id"], "kind": kind})
        subprocess.check_call(["go", "build", "-o", staging_bin, "."], cwd=repo, env=env)
    elif kind == "ctags_autotools_builtin":
        op_cb("build", {"component": comp["id"], "stage": "autoconf"})
        subprocess.check_call(["autoheader"], cwd=repo)
        subprocess.check_call(["autoconf"], cwd=repo)
        build_dir = os.path.join(repo, ".i6-build")
        if os.path.isdir(build_dir):
            shutil.rmtree(build_dir)
        os.makedirs(build_dir, exist_ok=True)
        configure = os.path.join(repo, "configure")
        if not os.path.isfile(configure):
            raise FileNotFoundError(f"configure missing after autoconf: {configure}")
        subprocess.check_call(
            [configure, "CC=clang", "CFLAGS=-O2"],
            cwd=build_dir,
        )
        op_cb("build", {"component": comp["id"], "stage": "make"})
        subprocess.check_call(["make", "ctags"], cwd=build_dir)
        built = os.path.join(build_dir, "ctags")
        shutil.copy2(built, staging_bin)
    else:
        raise ValueError(f"unknown install_kind {kind}")
    os.chmod(staging_bin, 0o755)


def prepare_dfu_util_sources(repo: str, op_cb: OpCb) -> None:
    marker = os.path.join(repo, "dfu-util_dfuse_mem.c")
    if os.path.isfile(marker):
        return
    op_cb("dfu_prepare", {"repo": repo})
    subprocess.check_call(
        [
            "bash",
            "-c",
            'curl -fsSL "https://dfu-util.sourceforge.net/releases/dfu-util-0.11.tar.gz" | tar xz && '
            "cp dfu-util-0.11/src/dfuse_mem.c dfu-util_dfuse_mem.c && "
            "cp dfu-util-0.11/src/dfu_util.c dfu-util_dfu_util.c && "
            "cp dfu-util-0.11/src/quirks.c dfu-util_quirks.c && "
            "chmod -x dfu-util_quirks.c",
        ],
        cwd=repo,
    )


def baseline_yaml_text(home_abs: str) -> str:
    return (
        "board_manager:\n"
        "  additional_urls:\n"
        "    - https://adafruit.github.io/arduino-board-index/package_adafruit_index.json\n"
        "directories:\n"
        f"  data: {home_abs}\n"
    )


def read_yaml_data_path(path: str) -> Optional[str]:
    if not os.path.isfile(path):
        return None
    with open(path, encoding="utf-8") as f:
        text = f.read()
    in_directories = False
    for line in text.splitlines():
        if re.match(r"^\s*directories\s*:", line):
            in_directories = True
            continue
        if in_directories:
            m = re.match(r"^\s{2,}data\s*:\s*(.+)\s*$", line)
            if m:
                return m.group(1).strip().strip("'\"")
            if line and not line.startswith(" "):
                break
    return None


def yaml_needs_repair(path: str, home_abs: str) -> Tuple[bool, Optional[str]]:
    if not os.path.isfile(path):
        return True, None
    current = read_yaml_data_path(path)
    if current is None:
        return True, "missing_directories_data"
    if current != home_abs:
        return True, f"incorrect_directories_data:{current}"
    if "packages" in current and current.rstrip("/").endswith("packages"):
        return True, "nested_packages_path"
    return False, None


def repair_yaml_data_only(path: str, home_abs: str, op_cb: OpCb) -> Tuple[bool, Optional[dict]]:
    """Minimal repair: set directories.data; preserve unrelated keys when safe."""
    if not os.path.isfile(path):
        op_cb("arduino_config_create", {"path": path})
        os.makedirs(os.path.dirname(path), mode=0o700, exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(baseline_yaml_text(home_abs))
        os.chmod(path, 0o644)
        op_cb("arduino_config_done", {"path": path})
        return True, None
    with open(path, encoding="utf-8") as f:
        lines = f.readlines()
    replaced = False
    in_directories = False
    out: List[str] = []
    for line in lines:
        if re.match(r"^\s*directories\s*:\s*$", line):
            in_directories = True
            out.append(line)
            continue
        if in_directories and re.match(r"^\s{2,}data\s*:", line):
            indent = re.match(r"^(\s+)", line)
            pad = indent.group(1) if indent else "  "
            out.append(f"{pad}data: {home_abs}\n")
            replaced = True
            in_directories = False
            continue
        out.append(line)
    if not replaced:
        if "directories:" not in "".join(lines):
            out.append(f"directories:\n  data: {home_abs}\n")
            replaced = True
        else:
            return False, {
                "code": "yaml_unsafe",
                "message": "cannot safely repair directories.data in existing yaml",
            }
    backup = f"{path}.i6-backup-{uuid.uuid4().hex[:8]}"
    shutil.copy2(path, backup)
    op_cb("arduino_config_repair", {"path": path, "backup": backup})
    with open(path, "w", encoding="utf-8") as f:
        f.writelines(out)
    return True, {"backup": backup}


def ensure_arduino_yaml(p: Dict[str, str], pin: dict, op_cb: OpCb) -> Tuple[bool, Optional[dict]]:
    home_abs = p["home"]
    path = p["arduino_config"]
    needs, reason = yaml_needs_repair(path, home_abs)
    if not needs:
        return True, None
    ok, detail = repair_yaml_data_only(path, home_abs, op_cb)
    if not ok:
        return False, detail
    return True, {"repaired": True, "reason": reason, **(detail or {})}


def component_installed_meta(p: Dict[str, str], comp: dict) -> dict:
    dest = dest_abs(p, comp)
    return {
        "id": comp["id"],
        "path": dest,
        "present": os.path.isfile(dest),
        "executable": os.access(dest, os.X_OK) if os.path.isfile(dest) else False,
        "sha256": sha256_file(dest),
        "commit": comp["commit"],
        "version": comp["version"],
    }


def source_status(p: Dict[str, str], comp: dict) -> dict:
    repo = git_dir(p, comp)
    st: Dict[str, Any] = {"git_dir": repo, "present": os.path.isdir(os.path.join(repo, ".git"))}
    if not st["present"]:
        st["head"] = None
        st["clean"] = None
        return st
    try:
        st["head"] = git_head(repo)
    except subprocess.CalledProcessError:
        st["head"] = None
    st["clean"] = git_clean_enough(repo)
    st["pin_match"] = st.get("head") == comp["commit"]
    return st


def verification_errors(
    p: Dict[str, str], pin: dict, *, strict_manifest: bool = True
) -> List[str]:
    errors: List[str] = []
    home_abs = p["home"]
    for comp in pin["components"]:
        meta = component_installed_meta(p, comp)
        if not meta["present"]:
            errors.append(f"missing:{comp['id']}")
        elif not meta["executable"]:
            errors.append(f"not_executable:{comp['id']}")
        src = source_status(p, comp)
        if src["present"] and src.get("head") and not src.get("pin_match"):
            errors.append(f"wrong_source_revision:{comp['id']}")
        if src["present"] and src.get("clean") is False and not src.get("pin_match"):
            errors.append(f"dirty_source:{comp['id']}")
    needs, reason = yaml_needs_repair(p["arduino_config"], home_abs)
    if needs:
        errors.append(f"arduino_config:{reason or 'needs_repair'}")
    if strict_manifest and os.path.isfile(p["manifest"]):
        with open(p["manifest"], encoding="utf-8") as f:
            man = json.load(f)
        for comp in man.get("components", []):
            cid = comp.get("id")
            installed = component_installed_meta(
                p, next(c for c in pin["components"] if c["id"] == cid)
            )
            expect = comp.get("sha256")
            if expect and installed["sha256"] and expect != installed["sha256"]:
                errors.append(f"sha_mismatch:{cid}")
        cfg_sha = man.get("arduino_cli_config", {}).get("sha256")
        actual_cfg = sha256_file(p["arduino_config"])
        if cfg_sha and actual_cfg and cfg_sha != actual_cfg:
            errors.append("arduino_config_sha_mismatch")
    elif strict_manifest and not os.path.isfile(p["manifest"]):
        errors.append("missing_manifest")
    for patch_id, patch_meta in pin.get("patches", {}).items():
        try:
            path, _ = resolve_patch(pin, patch_id)
            actual = sha256_file(path)
            if patch_meta.get("sha256") and actual != patch_meta["sha256"]:
                errors.append(f"patch_sha_mismatch:{patch_id}")
        except ValueError:
            errors.append(f"patch_sha_mismatch:{patch_id}")
        except OSError:
            errors.append(f"patch_missing:{patch_id}")
    return errors


def probe_result(p: Dict[str, str]) -> dict:
    try:
        pin = load_pin()
    except OSError as exc:
        return {
            "arduino_ctl_version": ARDUINO_CTL_VERSION,
            "pin_error": str(exc),
            "installed": False,
            "healthy": False,
        }
    installed = {c["id"]: component_installed_meta(p, c) for c in pin["components"]}
    errors = verification_errors(p, pin, strict_manifest=False)
    manifest = None
    if os.path.isfile(p["manifest"]):
        with open(p["manifest"], encoding="utf-8") as f:
            manifest = json.load(f)
    any_present = any(v["present"] for v in installed.values())
    manifest_on_disk = manifest is not None
    return {
        "arduino_ctl_version": ARDUINO_CTL_VERSION,
        "pin": {"schema_version": pin.get("schema_version"), "build_config_id": pin.get("build_config_id")},
        "installed": installed,
        "sources": {c["id"]: source_status(p, c) for c in pin["components"]},
        "manifest_present": manifest is not None,
        "manifest": manifest,
        "arduino_cli_config": {
            "path": p["arduino_config"],
            "present": os.path.isfile(p["arduino_config"]),
            "directories_data": read_yaml_data_path(p["arduino_config"]),
            "sha256": sha256_file(p["arduino_config"]),
        },
        "partial_installation": any_present and (len(errors) > 0 or not manifest_on_disk),
        "healthy": len(errors) == 0 and any_present and manifest_on_disk,
        "errors": errors,
        "usb_runtime_independent": True,
    }


def verify_result(p: Dict[str, str], *, strict_manifest: bool = True) -> Tuple[bool, dict]:
    pin = load_pin()
    errors = verification_errors(p, pin, strict_manifest=strict_manifest)
    body = {"probe": probe_result(p), "errors": errors, "healthy": len(errors) == 0}
    return len(errors) == 0, body


def backup_installed(paths_list: List[str], backup_dir: str) -> None:
    os.makedirs(backup_dir, mode=0o700, exist_ok=True)
    for path in paths_list:
        if os.path.isfile(path):
            shutil.copy2(path, os.path.join(backup_dir, os.path.basename(path)))


def restore_backup(paths_list: List[str], backup_dir: str) -> None:
    for path in paths_list:
        src = os.path.join(backup_dir, os.path.basename(path))
        if os.path.isfile(src):
            shutil.copy2(src, path)


def install_component_binary(staging_src: str, dest: str, mode: int = 0o755) -> None:
    os.makedirs(os.path.dirname(dest), mode=0o700, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix=".arduino-inst.", dir=os.path.dirname(dest))
    os.close(fd)
    shutil.copy2(staging_src, tmp)
    os.chmod(tmp, mode)
    os.replace(tmp, dest)


def maybe_backup_serial_discovery(dest: str) -> None:
    if not os.path.isfile(dest):
        return
    bak = dest + ".m1-pre-a10.bak"
    if not os.path.isfile(bak):
        shutil.copy2(dest, bak)


def build_manifest_doc(p: Dict[str, str], pin: dict) -> dict:
    comps = []
    for c in pin["components"]:
        meta = component_installed_meta(p, c)
        entry = {
            "id": c["id"],
            "name": c["name"],
            "version": c["version"],
            "commit": c["commit"],
            "path": meta["path"],
            "sha256": meta["sha256"],
        }
        pid = c.get("patch_id")
        if pid and pid in pin.get("patches", {}):
            entry["patch_id"] = pid
            entry["patch_sha256"] = pin["patches"][pid]["sha256"]
        comps.append(entry)
    errors = verification_errors(p, pin, strict_manifest=False)
    ok = len(errors) == 0
    patch_shas = {
        k: v["sha256"] for k, v in pin.get("patches", {}).items()
    }
    return {
        "schema_version": 1,
        "arduino_ctl_version": ARDUINO_CTL_VERSION,
        "build_config_id": pin.get("build_config_id"),
        "components": comps,
        "patches_sha256": patch_shas,
        "arduino_cli_config": {
            "path": p["arduino_config"],
            "sha256": sha256_file(p["arduino_config"]),
            "directories_data": read_yaml_data_path(p["arduino_config"]),
        },
        "last_verify": {"at": now_iso(), "ok": ok},
    }


def write_arduino_manifest(p: Dict[str, str], pin: dict) -> None:
    atomic_write_json(p["manifest"], build_manifest_doc(p, pin), 0o600)


def install_or_repair(
    p: Dict[str, str], repair: bool, op_cb: OpCb
) -> Tuple[bool, dict]:
    pkg_ok, pkg_err = ensure_arduino_termux_packages(op_cb)
    if not pkg_ok:
        return False, pkg_err
    try:
        pin = load_pin()
    except OSError as e:
        return False, {"code": "missing_arduino_pin", "message": str(e)}
    errors_loose = verification_errors(p, pin, strict_manifest=False)
    if not errors_loose:
        manifest_backfilled = False
        if not os.path.isfile(p["manifest"]):
            op_cb("manifest_write", {"path": p["manifest"], "phase": "backfill"})
            write_arduino_manifest(p, pin)
            manifest_backfilled = True
        errors_strict = verification_errors(p, pin, strict_manifest=True)
        if not errors_strict:
            _, ver_body = verify_result(p, strict_manifest=True)
            if not repair:
                shell_setup = ensure_arduino_shell_environment(p)
                return True, {
                    "already_satisfied": True,
                    "shell_setup": shell_setup,
                    "verify": ver_body,
                    "manifest_backfilled": manifest_backfilled,
                    "manifest_path": p["manifest"],
                    "note": "Arduino toolchain matches pins and manifest",
                }
            if manifest_backfilled:
                shell_setup = ensure_arduino_shell_environment(p)
                return True, {
                    "repair": True,
                    "shell_setup": shell_setup,
                    "manifest_backfilled": True,
                    "verify": ver_body,
                    "manifest_path": p["manifest"],
                }
    staging = os.path.join(p["staging_root"], uuid.uuid4().hex[:12])
    os.makedirs(staging, mode=0o700, exist_ok=True)
    dests: List[str] = [dest_abs(p, c) for c in pin["components"]]
    total = len(pin["components"])
    backup_dir = os.path.join(p["backup_root"], now_iso().replace(":", ""))
    op_cb("backup", {"path": backup_dir})
    backup_installed(dests, backup_dir)
    try:
        for index, comp in enumerate(pin["components"], start=1):
            dest = dest_abs(p, comp)
            comp_name = comp.get("name", comp["id"])

            def unit_op_cb(
                stage: str,
                detail: Any,
                *,
                _i: int = index,
                _n: int = total,
                _name: str = comp_name,
                _cid: str = comp["id"],
            ) -> None:
                if isinstance(detail, dict):
                    merged = {
                        **detail,
                        "step": _i,
                        "total": _n,
                        "name": detail.get("name") or _name,
                        "component": detail.get("component") or _cid,
                    }
                else:
                    merged = {
                        "step": _i,
                        "total": _n,
                        "name": _name,
                        "component": _cid,
                        "raw": detail,
                    }
                op_cb(stage, merged)

            op_cb(
                "component_unit",
                {
                    "component": comp["id"],
                    "name": comp_name,
                    "step": index,
                    "total": total,
                    "phase": "start",
                },
            )
            staged_bin = os.path.join(staging, comp["binary_name"])
            build_component(p, comp, pin, staged_bin, unit_op_cb)
            op_cb(
                "install_component",
                {
                    "component": comp["id"],
                    "name": comp.get("name", comp["id"]),
                    "dest": dest,
                    "step": index,
                    "total": total,
                },
            )
            if comp["id"] == "serial_discovery":
                maybe_backup_serial_discovery(dest)
            install_component_binary(staged_bin, dest)
            op_cb(
                "component_unit",
                {
                    "component": comp["id"],
                    "name": comp.get("name", comp["id"]),
                    "step": index,
                    "total": total,
                    "phase": "done",
                },
            )
        ok_yaml, yaml_detail = ensure_arduino_yaml(p, pin, op_cb)
        if not ok_yaml:
            restore_backup(dests, backup_dir)
            return False, {"code": "arduino_config_failed", **(yaml_detail or {})}
        ok2, ver2 = verify_result(p, strict_manifest=False)
        if not ok2:
            restore_backup(dests, backup_dir)
            return False, {"code": "post_install_verify_failed", "verify": ver2}
        write_arduino_manifest(p, pin)
        op_cb("manifest_write", {"path": p["manifest"], "phase": "install"})
        shell_setup = ensure_arduino_shell_environment(p)
        return True, {
            "installed": True,
            "shell_setup": shell_setup,
            "repair": repair,
            "verify": ver2,
            "manifest_path": p["manifest"],
            "arduino_config": yaml_detail,
        }
    except Exception as e:
        return False, {"code": "arduino_install_failed", "message": str(e)}
    finally:
        shutil.rmtree(staging, ignore_errors=True)


def read_op_record(op_file: str) -> Optional[dict]:
    if not os.path.isfile(op_file):
        return None
    with open(op_file, encoding="utf-8") as f:
        return json.load(f)


def write_op_record(op_file: str, doc: dict) -> None:
    state_dir = os.path.dirname(op_file)
    os.makedirs(state_dir, mode=0o700, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix=".arduino-op.", dir=state_dir)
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


def duplicate_long_op(op_file: str, op_name: str) -> Optional[dict]:
    if op_name not in ARDUINO_LONG_OPS:
        return None
    cur = read_op_record(op_file)
    if cur and cur.get("op") in ARDUINO_LONG_OPS and cur.get("state") in UNRESOLVED:
        return {
            "code": "duplicate_in_flight",
            "message": "arduino long operation already unresolved",
            "operation_id": cur.get("operation_id"),
        }
    return None


if __name__ == "__main__":
    print("use serialusb-runtimectl arduino_* operations", file=sys.stderr)
    sys.exit(2)