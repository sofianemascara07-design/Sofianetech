"""Comprehensive unit & safety compliance tests for AutoPro Cockpit Studio."""

from __future__ import annotations

import json
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from core.adb_guard import DeviceProfile, evaluate_safety
from core.apk_pipeline import export_usb_commercial_kit
from core.license_client import LICENSE_FILE, LicenseClient
from core.translator import (
    load_bundled_dictionaries,
    same_structure,
    sanitize_android_text,
    sig,
    translate_xml_directory,
)


class TranslatorComplianceTests(unittest.TestCase):
    def test_bundled_dictionaries_loaded(self) -> None:
        lookup = load_bundled_dictionaries("fr")
        self.assertGreater(len(lookup), 1300)
        self.assertEqual(lookup.get("机油压力过低"), "Pression d'huile basse")
        self.assertIn("主屏幕：第%1$d屏，共%2$d屏", lookup)

    def test_regex_parity_and_apostrophe_sanitization(self) -> None:
        src = "冷却液温度过高"
        raw_fr = "Surchauffe d'eau"
        safe_fr = sanitize_android_text(raw_fr, src)
        self.assertEqual(safe_fr, "Surchauffe d’eau")
        self.assertTrue(same_structure(src, safe_fr))

        src_ph = "主屏幕：第%1$d屏，共%2$d屏"
        ok_dst = "Écran d’accueil : %1$d sur %2$d"
        bad_dst = "Écran d’accueil : %s sur %2$d"
        self.assertTrue(same_structure(src_ph, ok_dst))
        self.assertFalse(same_structure(src_ph, bad_dst))
        self.assertNotEqual(sig(src_ph), sig(bad_dst))

    def test_xml_translation_preserves_flags_and_rejects_broken_entries(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            res_dir = Path(tmp) / "res"
            val_dir = res_dir / "values"
            val_dir.mkdir(parents=True)
            xml_file = val_dir / "strings.xml"
            xml_file.write_text(
                '<?xml version="1.0" encoding="utf-8"?>\n'
                "<resources>\n"
                '  <string name="oil_warn">机油压力过低</string>\n'
                '  <string name="pager">主屏幕：第%1$d屏，共%2$d屏</string>\n'
                '  <string name="keep_fixed" translatable="false">机油压力过低</string>\n'
                '  <string name="markup_keep">警告 <b>%1$s</b></string>\n'
                "</resources>\n",
                encoding="utf-8",
            )
            stats = translate_xml_directory(res_dir, target_lang="fr", report_dir=Path(tmp) / "rep")
            self.assertEqual(stats.files_scanned, 1)
            self.assertEqual(stats.files_modified, 1)
            self.assertEqual(stats.translated_dict, 2)
            self.assertEqual(stats.skipped_non_translatable, 1)
            self.assertEqual(stats.skipped_child_markup, 1)
            self.assertEqual(stats.rejected_regex, 0)

            out_txt = xml_file.read_text(encoding="utf-8")
            self.assertIn("Pression d’huile basse", out_txt)
            self.assertIn("Écran d’accueil : %1$d sur %2$d", out_txt)
            # translatable="false" untouched
            self.assertIn('<string name="keep_fixed" translatable="false">机油压力过低</string>', out_txt)


class AntiBrickSafetyTests(unittest.TestCase):
    def test_blocks_ark1668_closed_linux(self) -> None:
        prof = DeviceProfile(
            host="192.168.43.100:5555",
            connected=True,
            props={
                "ro.product.model": "Ark1668eSX11A5L_20250910",
                "ro.boot.verifiedbootstate": "green",
            },
        )
        res = evaluate_safety(prof, "/system/app/Launcher.apk")
        self.assertEqual(res.level, "NON_ANDROID_BLOCK")
        self.assertFalse(res.allow_adb_install)

    def test_blocks_vendor_partition(self) -> None:
        prof = DeviceProfile(
            host="192.168.43.100:5555",
            connected=True,
            props={"ro.product.model": "ECARX-E02", "ro.boot.verifiedbootstate": "orange"},
        )
        res = evaluate_safety(prof, "/vendor/app/CanbusHal.apk")
        self.assertEqual(res.level, "AVB_GREEN_BLOCK")
        self.assertFalse(res.allow_adb_install)

    def test_warns_avb_green_locked(self) -> None:
        prof = DeviceProfile(
            host="192.168.43.100:5555",
            connected=True,
            props={
                "ro.product.model": "ECARX-E02",
                "ro.boot.verifiedbootstate": "green",
                "ro.boot.flash.locked": "1",
            },
        )
        res = evaluate_safety(prof, "/system/priv-app/EcarxLauncher.apk")
        self.assertEqual(res.level, "AVB_GREEN_BLOCK")
        self.assertTrue(res.requires_explicit_confirm)


class RemoteLicenseSecurityTests(unittest.TestCase):
    def test_online_activate_seal_and_killswitch(self) -> None:
        state_box = {"revoked": False}

        class MockLicenseHandler(BaseHTTPRequestHandler):
            def do_POST(self) -> None:
                length = int(self.headers.get("Content-Length", "0"))
                body = json.loads(self.rfile.read(length).decode("utf-8") or "{}")
                if self.path == "/api/license/verify":
                    if body.get("key") == "AUTOPRO-TEST-VALID":
                        resp = {
                            "valid": True,
                            "token": "tok_test_123",
                            "message": "Activé",
                            "license": {
                                "maskedKey": "AUTO-****-ALID",
                                "clientName": "Garage Test",
                                "hwid": body.get("hwid"),
                                "tier": "master",
                                "tierLabel": "Pack MASTER DZ",
                                "allowedModules": ["translator", "flash"],
                            },
                        }
                        self.send_response(200)
                    else:
                        resp = {"valid": False, "message": "Clé invalide"}
                        self.send_response(403)
                elif self.path == "/api/license/check-session":
                    if state_box["revoked"]:
                        resp = {"valid": False, "blocked": True, "explicitlyRevoked": True, "reason": "Révoqué admin"}
                        self.send_response(403)
                    else:
                        resp = {"valid": True}
                        self.send_response(200)
                else:
                    resp = {"success": True}
                    self.send_response(200)

                payload = json.dumps(resp).encode("utf-8")
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)

            def log_message(self, format, *args) -> None:
                return

        srv = HTTPServer(("127.0.0.1", 0), MockLicenseHandler)
        port = srv.server_address[1]
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()

        try:
            client = LicenseClient(api_base=f"http://127.0.0.1:{port}")
            client.clear_cache()

            ok_bad, _ = client.activate("WRONG-KEY")
            self.assertFalse(ok_bad)
            self.assertFalse(client.state.valid)

            ok, _ = client.activate("AUTOPRO-TEST-VALID", "Garage Test")
            self.assertTrue(ok)
            self.assertTrue(client.state.valid)
            self.assertTrue(LICENSE_FILE.exists())

            ok_hb, _ = client.check_session_remote()
            self.assertTrue(ok_hb)

            # Kill-switch remotely suspends the license
            state_box["revoked"] = True
            ok_rev, reason = client.check_session_remote()
            self.assertFalse(ok_rev)
            self.assertFalse(client.state.valid)
            self.assertIn("Révoqué", reason)
        finally:
            srv.shutdown()
            srv.server_close()

    def test_usb_kit_export(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            fake_apk = Path(tmp) / "test_signed.apk"
            fake_apk.write_bytes(b"PK\x03\x04dummy")
            kit = export_usb_commercial_kit(fake_apk, Path(tmp) / "usb_kit")
            self.assertTrue((kit / "AutoPro_Cockpit_Translated_Signed.apk").exists())
            self.assertTrue((kit / "Installer_ADB_Windows.bat").exists())
            self.assertTrue((kit / "Restaurer_Original_Windows.bat").exists())
            self.assertTrue((kit / "Installer_ADB_Linux_Mac.sh").exists())


if __name__ == "__main__":
    unittest.main(verbosity=2)
