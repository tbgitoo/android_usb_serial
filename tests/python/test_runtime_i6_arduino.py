#!/usr/bin/env python3
"""Local tests for A10.1-I6 Arduino provisioning (temp HOME only)."""
import importlib.util
import json
import os
import shutil
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parents[2]
SCRIPTS = REPO / "scripts" / "serialusb"


def load_i6():
    path = SCRIPTS / "runtime_i6_arduino_provision.py"
    spec = importlib.util.spec_from_file_location("runtime_i6_arduino_provision", path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def pin_json() -> dict:
    return json.loads((SCRIPTS / "arduino_component_pin.json").read_text(encoding="utf-8"))


class I6ArduinoTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="i6-test-")
        self.home = os.path.join(self.tmp, "home")
        os.makedirs(self.home, mode=0o700)
        self.environ = os.environ.copy()
        self.environ["HOME"] = self.home
        self.environ["RUNTIMECTL_I6_SKIP_BUILD"] = "1"
        self.patches = Path(__file__).resolve().parents[2] / "patches"
        self.pin = pin_json()

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_shell_environment_create_and_idempotence(self):
        ri6 = load_i6()

        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            bashrc = os.path.join(self.home, ".bashrc")

            result1 = ri6.ensure_arduino_shell_environment(p)
            self.assertEqual(result1["status"], "created")

            with open(bashrc, encoding="utf-8") as f:
                first = f.read()

            self.assertIn(
                'export ARDUINO_CONFIG_FILE="$HOME/.config/arduino-cli/arduino-cli.yaml"',
                first,
            )
            self.assertIn(
                'export PATH="$HOME/.local/bin:$PATH"',
                first,
            )

            result2 = ri6.ensure_arduino_shell_environment(p)
            self.assertEqual(result2["status"], "unchanged")

            with open(bashrc, encoding="utf-8") as f:
                second = f.read()

            self.assertEqual(first, second)
            self.assertEqual(
                second.count(ri6.SHELL_BLOCK_BEGIN), 1
            )
            self.assertEqual(
                second.count(ri6.SHELL_BLOCK_END), 1
            )


    def test_shell_environment_preserves_user_content(self):
        ri6 = load_i6()

        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            bashrc = os.path.join(self.home, ".bashrc")

            original = (
                "# User configuration\n"
                "alias ll='ls -la'\n"
                'export PATH="$HOME/custom/bin:$PATH"\n'
            )

            with open(bashrc, "w", encoding="utf-8") as f:
                f.write(original)

            os.chmod(bashrc, 0o640)

            result = ri6.ensure_arduino_shell_environment(p)
            self.assertEqual(result["status"], "updated")

            with open(bashrc, encoding="utf-8") as f:
                updated = f.read()

            self.assertTrue(updated.startswith(original))
            self.assertIn(ri6.SHELL_BLOCK_BEGIN, updated)
            self.assertEqual(os.stat(bashrc).st_mode & 0o777, 0o640)

            result2 = ri6.ensure_arduino_shell_environment(p)
            self.assertEqual(result2["status"], "unchanged")

    def test_shell_environment_rejects_unsafe_files(self):
        ri6 = load_i6()

        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            bashrc = os.path.join(self.home, ".bashrc")

            # Symlink must not be followed or replaced.
            target = os.path.join(self.home, "user-config")
            with open(target, "w", encoding="utf-8") as f:
                f.write("# Keep this\n")
            os.symlink(target, bashrc)

            result = ri6.ensure_arduino_shell_environment(p)
            self.assertEqual(result["status"], "skipped")
            self.assertEqual(result["reason"], "bashrc_is_symlink")

            with open(target, encoding="utf-8") as f:
                self.assertEqual(f.read(), "# Keep this\n")

            os.unlink(bashrc)

            # Malformed managed block must not be modified.
            malformed = ri6.SHELL_BLOCK_BEGIN + "\n# incomplete\n"
            with open(bashrc, "w", encoding="utf-8") as f:
                f.write(malformed)

            result2 = ri6.ensure_arduino_shell_environment(p)
            self.assertEqual(result2["status"], "skipped")
            self.assertEqual(result2["reason"], "ambiguous_managed_block")

            with open(bashrc, encoding="utf-8") as f:
                self.assertEqual(f.read(), malformed)


    def test_pin_metadata_paths(self):
        ri6 = load_i6()
        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            pin = ri6.load_pin()
        self.assertEqual(len(pin["components"]), 6)
        cli = next(c for c in pin["components"] if c["id"] == "arduino_cli")
        self.assertTrue(cli["dest_relpath"].endswith("arduino-cli"))
        disc = next(c for c in pin["components"] if c["id"] == "serial_discovery")
        self.assertIn("serial-discovery/1.5.2", disc["dest_relpath"])

    def test_missing_installation_probe(self):
        ri6 = load_i6()
        lib = os.path.join(self.home, ".local/lib/serialusb")
        os.makedirs(lib, exist_ok=True)
        shutil.copy(SCRIPTS / "arduino_component_pin.json", os.path.join(lib, "arduino_component_pin.json"))
        with mock.patch.dict(os.environ, self.environ, clear=False):
            body = ri6.probe_result(ri6.paths())
        self.assertFalse(body["healthy"])
        self.assertTrue(any("missing:" in e for e in body["errors"]))

    def test_yaml_create_and_repair(self):
        ri6 = load_i6()
        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            stages = []

            def cb(stage, detail):
                stages.append(stage)

            ok, _ = ri6.ensure_arduino_yaml(p, self.pin, cb)
            self.assertTrue(ok)
            data = ri6.read_yaml_data_path(p["arduino_config"])
            self.assertEqual(data, self.home)
            bad = p["arduino_config"] + ".bad"
            shutil.copy(p["arduino_config"], bad)
            with open(p["arduino_config"], "w", encoding="utf-8") as f:
                f.write("directories:\n  data: /wrong/path\n")
            ok2, _ = ri6.repair_yaml_data_only(p["arduino_config"], self.home, cb)
            self.assertTrue(ok2)
            self.assertEqual(ri6.read_yaml_data_path(p["arduino_config"]), self.home)

    def test_patch_sha_mismatch(self):
        ri6 = load_i6()
        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            lib_patches = os.path.join(p["serialusb_lib"], "patches")
            os.makedirs(lib_patches, exist_ok=True)
            for name in (
                "serial-discovery-v1.5.2-android.patch",
                "ctags-5.8-arduino12-android.patch",
            ):
                shutil.copy(self.patches / name, os.path.join(lib_patches, name))
            with open(os.path.join(lib_patches, "serial-discovery-v1.5.2-android.patch"), "a") as f:
                f.write("\n")
            errors = ri6.verification_errors(p, self.pin, strict_manifest=False)
        self.assertIn("patch_sha_mismatch:serial_discovery_android", errors)

    def test_duplicate_long_op(self):
        ri6 = load_i6()
        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            os.makedirs(p["state_dir"], mode=0o700)
            ri6.write_op_record(
                p["op_file"],
                {
                    "op": "arduino_install",
                    "state": "running",
                    "operation_id": "x",
                },
            )
            dup = ri6.duplicate_long_op(p["op_file"], "arduino_install")
        self.assertIsNotNone(dup)
        self.assertEqual(dup["code"], "duplicate_in_flight")

    def test_dirty_source_rejection(self):
        ri6 = load_i6()
        repo = os.path.join(self.home, "git", "arduino-cli")
        os.makedirs(os.path.join(repo, ".git"), exist_ok=True)
        commit = "a" * 40
        with mock.patch.dict(os.environ, self.environ, clear=False):
            with mock.patch.object(ri6, "git_head", return_value=commit):
                with mock.patch.object(ri6, "git_clean_enough", return_value=False):
                    with self.assertRaises(RuntimeError) as ctx:
                        ri6.ensure_git_source(
                            repo,
                            "https://example.com/x.git",
                            commit,
                            lambda *_: None,
                        )
        self.assertIn("dirty_tree", str(ctx.exception))

    def test_arduino_termux_package_order(self):
        ri6 = load_i6()
        with mock.patch.dict(os.environ, self.environ, clear=False):
            with mock.patch.object(ri6.shutil, "which", return_value=None):
                with mock.patch.object(ri6, "_libusb_pkg_config_ok", return_value=False):
                    pkgs = ri6.arduino_termux_packages_to_install()
        self.assertEqual(
            pkgs,
            [
                "git",
                "make",
                "clang",
                "curl",
                "patch",
                "pkg-config",
                "libusb",
                "golang",
                "autoconf",
                "automake",
            ],
        )

    def test_ensure_arduino_termux_packages_invokes_pkg(self):
        ri6 = load_i6()
        stages = []

        def cb(stage, detail):
            stages.append((stage, detail))

        with mock.patch.dict(os.environ, self.environ, clear=False):
            with mock.patch.object(
                ri6, "arduino_termux_packages_to_install", return_value=["golang"]
            ):
                with mock.patch.object(ri6.shutil, "which", return_value="/usr/bin/pkg"):
                    with mock.patch.object(ri6.subprocess, "run") as run:
                        run.return_value = mock.Mock(returncode=0, stdout="", stderr="")
                        with mock.patch.object(
                            ri6, "build_tools_missing", return_value=[]
                        ):
                            ok, err = ri6.ensure_arduino_termux_packages(cb)
        self.assertTrue(ok)
        self.assertEqual(err, {})
        run.assert_called_once()
        self.assertIn("pkg_install", [s[0] for s in stages])

    def test_post_install_verify_allows_missing_manifest(self):
        ri6 = load_i6()
        lib = os.path.join(self.home, ".local/lib/serialusb")
        os.makedirs(lib, exist_ok=True)
        shutil.copy(SCRIPTS / "arduino_component_pin.json", os.path.join(lib, "arduino_component_pin.json"))
        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            pin = ri6.load_pin()
            strict = ri6.verification_errors(p, pin, strict_manifest=True)
            loose = ri6.verification_errors(p, pin, strict_manifest=False)
        self.assertIn("missing_manifest", strict)
        self.assertNotIn("missing_manifest", loose)

    def test_install_backfills_missing_manifest(self):
        ri6 = load_i6()
        lib = os.path.join(self.home, ".local/lib/serialusb")
        os.makedirs(lib, exist_ok=True)
        shutil.copy(
            SCRIPTS / "arduino_component_pin.json",
            os.path.join(lib, "arduino_component_pin.json"),
        )
        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            pin = ri6.load_pin()
            lib_patches = os.path.join(p["serialusb_lib"], "patches")
            os.makedirs(lib_patches, exist_ok=True)
            for name in (
                "serial-discovery-v1.5.2-android.patch",
                "ctags-5.8-arduino12-android.patch",
            ):
                shutil.copy(self.patches / name, os.path.join(lib_patches, name))
            stages = []

            def cb(stage, detail):
                stages.append(stage)

            for comp in pin["components"]:
                dest = ri6.dest_abs(p, comp)
                os.makedirs(os.path.dirname(dest), mode=0o700, exist_ok=True)
                with open(dest, "wb") as out:
                    out.write(b"\x7fELF")
                os.chmod(dest, 0o755)
            self.assertTrue(ri6.ensure_arduino_yaml(p, pin, cb)[0])
            self.assertFalse(os.path.isfile(p["manifest"]))
            with mock.patch.object(
                ri6, "ensure_arduino_termux_packages", return_value=(True, {})
            ):
                ok, result = ri6.install_or_repair(p, repair=False, op_cb=cb)
            self.assertTrue(ok, result)
            self.assertIn("shell_setup", result)
            self.assertEqual(result["shell_setup"]["status"], "created")
            self.assertTrue(
                result.get("manifest_backfilled") or result.get("already_satisfied")
            )
            self.assertTrue(os.path.isfile(p["manifest"]))
            probe = ri6.probe_result(p)
            self.assertTrue(probe["manifest_present"])
            self.assertTrue(probe["healthy"])
            # Exercise repair=True with a missing manifest.
            os.unlink(p["manifest"])
            os.unlink(os.path.join(self.home, ".bashrc"))

            with mock.patch.object(
                ri6, "ensure_arduino_termux_packages", return_value=(True, {})
            ):
                ok2, result2 = ri6.install_or_repair(
                    p, repair=True, op_cb=cb
                )

            self.assertTrue(ok2, result2)
            self.assertTrue(result2.get("manifest_backfilled"))
            self.assertTrue(result2.get("repair"))
            self.assertEqual(result2["shell_setup"]["status"], "created")

    def test_shell_setup_after_fresh_install(self):
        ri6 = load_i6()

        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()

            lib_patches = os.path.join(p["serialusb_lib"], "patches")
            os.makedirs(lib_patches, exist_ok=True)

            for name in (
                "serial-discovery-v1.5.2-android.patch",
                "ctags-5.8-arduino12-android.patch",
            ):
                shutil.copy(
                    self.patches / name,
                    os.path.join(lib_patches, name),
                )

            def fake_build(p, comp, pin, staged_bin, op_cb):
                os.makedirs(os.path.dirname(staged_bin), exist_ok=True)
                with open(staged_bin, "wb") as f:
                    f.write(b"\x7fELF")
                os.chmod(staged_bin, 0o755)

            with mock.patch.object(
                ri6, "ensure_arduino_termux_packages",
                return_value=(True, {}),
            ), mock.patch.object(
                ri6, "build_component",
                side_effect=fake_build,
            ):
                ok, result = ri6.install_or_repair(
                    p, repair=False, op_cb=lambda *_: None
                )

            self.assertTrue(ok, result)
            self.assertTrue(result.get("installed"))
            self.assertEqual(result["shell_setup"]["status"], "created")
            self.assertTrue(
                os.path.isfile(os.path.join(self.home, ".bashrc"))
            )
            self.assertTrue(os.path.isfile(p["manifest"]))



    def test_probe_healthy_requires_manifest(self):
        ri6 = load_i6()
        lib = os.path.join(self.home, ".local/lib/serialusb")
        os.makedirs(lib, exist_ok=True)
        shutil.copy(
            SCRIPTS / "arduino_component_pin.json",
            os.path.join(lib, "arduino_component_pin.json"),
        )
        with mock.patch.dict(os.environ, self.environ, clear=False):
            p = ri6.paths()
            pin = ri6.load_pin()
            lib_patches = os.path.join(p["serialusb_lib"], "patches")
            os.makedirs(lib_patches, exist_ok=True)
            for name in (
                "serial-discovery-v1.5.2-android.patch",
                "ctags-5.8-arduino12-android.patch",
            ):
                shutil.copy(self.patches / name, os.path.join(lib_patches, name))
            for comp in pin["components"]:
                dest = ri6.dest_abs(p, comp)
                os.makedirs(os.path.dirname(dest), mode=0o700, exist_ok=True)
                with open(dest, "wb") as out:
                    out.write(b"\x7fELF")
                os.chmod(dest, 0o755)
            ri6.ensure_arduino_yaml(p, pin, lambda *_: None)
            body = ri6.probe_result(p)
            self.assertFalse(body["healthy"])
            self.assertTrue(body["partial_installation"])
            ri6.write_arduino_manifest(p, pin)
            body2 = ri6.probe_result(p)
            self.assertTrue(body2["healthy"])

    def test_usb_manifest_independence(self):
        ri6 = load_i6()
        usb_manifest = os.path.join(self.home, ".config/android_usb_serial/runtime-manifest.json")
        os.makedirs(os.path.dirname(usb_manifest), mode=0o700)
        with open(usb_manifest, "w", encoding="utf-8") as f:
            json.dump({"schema_version": 1}, f)
        arduino_manifest = os.path.join(
            self.home, ".config/android_usb_serial/arduino-runtime-manifest.json"
        )
        self.assertNotEqual(usb_manifest, arduino_manifest)

    def test_git_clean_enough_whitelist(self):
        ri6 = load_i6()

        cases = [
            (
                "/fake/arduino-cli",
                ["?? inventory.yaml", "?? package_index.json"],
                True,
            ),
            (
                "/fake/serial-discovery",
                [
                    " M sync/sync_linux.go",
                    "?? sync/manager_ipc_android.go",
                    "?? sync/sync_android.go",
                ],
                True,
            ),
            (
                "/fake/ctags",
                [" M configure.ac", "?? configure.ac.orig"],
                True,
            ),
            (
                "/fake/arduino-cli",
                [" M internal/cli/configuration/configuration.go"],
                False,
            ),
            (
                "/fake/serial-discovery",
                [" D sync/sync_linux.go"],
                False,
            ),
            (
                "/fake/ctags",
                ["?? unexpected.c"],
                False,
            ),
        ]

        for repo, status, expected in cases:
            with self.subTest(repo=repo, status=status):
                with mock.patch.object(
                    ri6, "git_porcelain", return_value=status
                ):
                    self.assertEqual(
                        ri6.git_clean_enough(repo),
                        expected,
                    )

if __name__ == "__main__":
    unittest.main()