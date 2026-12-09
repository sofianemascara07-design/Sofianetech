"""End-to-End APK Translation, Recompilation, Alignment, Signing & Conformity Pipeline.

Supports both:
  1. Connected head-unit APKs pulled via ADB,
  2. Standalone local .apk files (workshops without a physical head unit / pre-built USB kits).
"""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import time
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable, Dict, List, Optional, Tuple

from core.adb_guard import sha256_file
from core.toolchain import ToolchainStatus, discover_toolchain, ensure_jars_installed
from core.translator import TranslationStats, translate_xml_directory


@dataclass
class ApkPipelineResult:
    success: bool
    input_apk: Path
    output_signed_apk: Optional[Path] = None
    work_dir: Optional[Path] = None
    conformity_report_path: Optional[Path] = None
    translation_stats: Optional[TranslationStats] = None
    verified_signature: bool = False
    verified_zipalign: bool = False
    input_sha256: str = ""
    output_sha256: str = ""
    errors: List[str] = field(default_factory=list)
    logs: List[str] = field(default_factory=list)


def _run_cmd(
    cmd: List[str],
    log_cb: Optional[Callable[[str], None]] = None,
    timeout: int = 300,
) -> Tuple[int, str]:
    proc = subprocess.run(
        cmd,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
    )
    merged = (proc.stdout + "\n" + proc.stderr).strip()
    if log_cb and merged:
        for ln in merged.splitlines()[-25:]:
            log_cb(f"  | {ln}")
    return proc.returncode, merged


def _apktool_cmd(tc: ToolchainStatus) -> List[str]:
    if tc.apktool_bin:
        return [tc.apktool_bin]
    if tc.apktool_jar and tc.java:
        return [tc.java, "-Xmx1024m", "-jar", tc.apktool_jar]
    raise RuntimeError("Apktool introuvable (ni binaire ni apktool.jar + java).")


def ensure_workshop_keystore(work_root: Path, tc: ToolchainStatus) -> Tuple[Path, str, str, str]:
    """Return (keystore_path, store_pass, alias, key_pass), generating if needed."""
    ks = work_root / "autopro_workshop.jks"
    store_pass = "autopro_dz_2026"
    alias = "autopro"
    key_pass = "autopro_dz_2026"
    if ks.exists():
        return ks, store_pass, alias, key_pass

    if not tc.keytool:
        raise RuntimeError("keytool (Java JDK) introuvable pour créer la signature APK.")

    ks.parent.mkdir(parents=True, exist_ok=True)
    cmd = [
        tc.keytool,
        "-genkeypair",
        "-v",
        "-keystore",
        str(ks),
        "-alias",
        alias,
        "-keyalg",
        "RSA",
        "-keysize",
        "2048",
        "-validity",
        "10000",
        "-storepass",
        store_pass,
        "-keypass",
        key_pass,
        "-dname",
        "CN=AutoPro DZ Workshop,O=AutoProCockpitStudio,C=DZ",
    ]
    rc, out = _run_cmd(cmd, timeout=60)
    if rc != 0 or not ks.exists():
        raise RuntimeError(f"Échec création keystore : {out}")
    return ks, store_pass, alias, key_pass


def verify_apk_archive(apk_path: Path) -> Tuple[bool, str]:
    if not apk_path.exists() or apk_path.stat().st_size < 1024:
        return False, "Fichier APK absent ou vide."
    try:
        with zipfile.ZipFile(apk_path, "r") as zf:
            names = set(zf.namelist())
            if "AndroidManifest.xml" not in names:
                return False, "AndroidManifest.xml absent dans l'APK compilé."
            bad = zf.testzip()
            if bad is not None:
                return False, f"Entrée ZIP corrompue : {bad}"
    except Exception as exc:
        return False, f"Archive APK invalide : {exc}"
    return True, "Archive ZIP & AndroidManifest.xml valides"


def run_apk_pipeline(
    input_apk: Path,
    output_dir: Path,
    target_lang: str = "fr",
    frameworks: Optional[List[Path]] = None,
    use_qwen: bool = False,
    qwen_url: str = "http://127.0.0.1:11434/api/generate",
    qwen_model: str = "qwen2.5:3b",
    use_cloud_ai: bool = False,
    api_base: str = "",
    bearer_token: str = "",
    custom_keystore: Optional[Tuple[Path, str, str, str]] = None,
    auto_download_tools: bool = True,
    log_cb: Optional[Callable[[str], None]] = None,
) -> ApkPipelineResult:
    """Full pipeline: Validate -> Backup -> Decompile -> Translate + Regex Check -> Rebuild -> Zipalign -> Sign -> Verify."""
    res = ApkPipelineResult(success=False, input_apk=input_apk)

    def log(msg: str) -> None:
        res.logs.append(msg)
        if log_cb:
            log_cb(msg)

    if not input_apk.exists():
        res.errors.append(f"APK d'entrée introuvable : {input_apk}")
        return res

    res.input_sha256 = sha256_file(input_apk)
    output_dir.mkdir(parents=True, exist_ok=True)
    work_dir = output_dir / f"work_{input_apk.stem}"
    decomp_dir = work_dir / "decompiled"
    fw_cache_dir = work_dir / "apktool_fw"
    reports_dir = output_dir / "rapports"
    res.work_dir = work_dir

    # Always keep a local intact backup copy before touching anything
    backup_copy = output_dir / f"{input_apk.stem}_original_backup.apk"
    if not backup_copy.exists():
        shutil.copy2(input_apk, backup_copy)
        log(f"[SAUVEGARDE] Copie originale conservée : {backup_copy.name}")

    tc = discover_toolchain()
    if auto_download_tools and (not tc.can_decompile_build or not tc.can_sign):
        try:
            tc = ensure_jars_installed(log_cb=log)
        except Exception as exc:
            log(f"[AVERTISSEMENT] Téléchargement auto outils : {exc}")

    if not tc.can_decompile_build:
        res.errors.append(
            "Apktool ou Java absent. Installez Java 17+ et vérifiez apktool dans Outils."
        )
        return res
    if not tc.can_sign:
        res.errors.append(
            "Outil de signature absent (apksigner ou uber-apk-signer.jar + java)."
        )
        return res

    apktool_base = _apktool_cmd(tc)

    # 1. Install framework APKs if provided
    if frameworks:
        fw_cache_dir.mkdir(parents=True, exist_ok=True)
        for fw in frameworks:
            if fw.exists():
                log(f"[FRAMEWORK] Enregistrement {fw.name}...")
                _run_cmd(apktool_base + ["if", str(fw), "-p", str(fw_cache_dir)], log_cb=log)

    # 2. Decompile APK
    if decomp_dir.exists():
        shutil.rmtree(decomp_dir, ignore_errors=True)
    log(f"[1/5] Décompilation de {input_apk.name} avec apktool...")
    d_cmd = apktool_base + ["d", "-f", str(input_apk), "-o", str(decomp_dir)]
    if frameworks and fw_cache_dir.exists():
        d_cmd += ["-p", str(fw_cache_dir)]
    rc, out = _run_cmd(d_cmd, log_cb=log, timeout=300)
    if rc != 0 or not (decomp_dir / "AndroidManifest.xml").exists():
        res.errors.append(f"Échec décompilation apktool : {out}")
        return res

    # 3. Translate res/values*/strings.xml + strict regex parity check
    log(f"[2/5] Traduction XML ({target_lang}) + Contrôle Regex §10 (PH/ESC/TAG)...")
    t_stats = translate_xml_directory(
        res_dir=decomp_dir / "res",
        target_lang=target_lang,
        use_qwen=use_qwen,
        qwen_url=qwen_url,
        qwen_model=qwen_model,
        use_cloud_ai=use_cloud_ai,
        api_base=api_base,
        bearer_token=bearer_token,
        app_name=input_apk.stem,
        report_dir=reports_dir,
        log_cb=log,
    )
    res.translation_stats = t_stats
    log(
        f"      Fichiers scannés={t_stats.files_scanned} | modifiés={t_stats.files_modified} | "
        f"Dico={t_stats.translated_dict} | Qwen={t_stats.translated_qwen} | "
        f"Cloud={t_stats.translated_cloud} | Rejets Regex={t_stats.rejected_regex}"
    )

    # 4. Rebuild APK
    rebuilt_apk = work_dir / f"{input_apk.stem}_rebuilt.apk"
    log("[3/5] Recompilation APK avec aapt2...")
    b_cmd = apktool_base + ["b", str(decomp_dir), "-o", str(rebuilt_apk)]
    if frameworks and fw_cache_dir.exists():
        b_cmd += ["-p", str(fw_cache_dir)]
    rc, out = _run_cmd(b_cmd, log_cb=log, timeout=360)
    if rc != 0 or not rebuilt_apk.exists():
        res.errors.append(f"Échec recompilation apktool : {out}")
        return res

    # 5. Zipalign + Sign (v1/v2/v3)
    aligned_apk = work_dir / f"{input_apk.stem}_aligned.apk"
    signed_apk = output_dir / f"{input_apk.stem}_translated_signed.apk"

    if tc.uber_signer_jar and tc.java and not custom_keystore and not tc.apksigner:
        # uber-apk-signer zipaligns & signs with debug keystore automatically
        log("[4/5] Alignement + Signature APK via uber-apk-signer...")
        uber_out = work_dir / "uber_out"
        if uber_out.exists():
            shutil.rmtree(uber_out, ignore_errors=True)
        uber_out.mkdir(parents=True, exist_ok=True)
        u_cmd = [
            tc.java,
            "-jar",
            tc.uber_signer_jar,
            "--apks",
            str(rebuilt_apk),
            "--out",
            str(uber_out),
            "--allowResign",
        ]
        rc, out = _run_cmd(u_cmd, log_cb=log, timeout=180)
        produced = list(uber_out.glob("*.apk"))
        if rc != 0 or not produced:
            res.errors.append(f"Échec uber-apk-signer : {out}")
            return res
        shutil.copy2(produced[0], signed_apk)
        res.verified_zipalign = True
        res.verified_signature = True
    else:
        source_for_sign = rebuilt_apk
        if tc.zipalign:
            log("[4/5] Alignement zipalign -p -f 4...")
            rc_z, out_z = _run_cmd(
                [tc.zipalign, "-p", "-f", "4", str(rebuilt_apk), str(aligned_apk)],
                log_cb=log,
            )
            if rc_z != 0 or not aligned_apk.exists():
                res.errors.append(f"Échec zipalign : {out_z}")
                return res
            source_for_sign = aligned_apk
            res.verified_zipalign = True

        ks_tuple = custom_keystore or ensure_workshop_keystore(output_dir.parent, tc)
        ks_path, store_pass, alias, key_pass = ks_tuple

        if tc.apksigner:
            log("[4/5] Signature APK (apksigner v1/v2/v3)...")
            shutil.copy2(source_for_sign, signed_apk)
            s_cmd = [
                tc.apksigner,
                "sign",
                "--ks",
                str(ks_path),
                "--ks-key-alias",
                alias,
                "--ks-pass",
                f"pass:{store_pass}",
                "--key-pass",
                f"pass:{key_pass}",
                "--v1-signing-enabled",
                "true",
                "--v2-signing-enabled",
                "true",
                "--v3-signing-enabled",
                "true",
                str(signed_apk),
            ]
            rc_s, out_s = _run_cmd(s_cmd, log_cb=log, timeout=180)
            if rc_s != 0:
                res.errors.append(f"Échec signature apksigner : {out_s}")
                return res
        elif tc.uber_signer_jar and tc.java:
            log("[4/5] Signature APK avec keystore atelier (uber-apk-signer)...")
            uber_out = work_dir / "uber_out"
            if uber_out.exists():
                shutil.rmtree(uber_out, ignore_errors=True)
            uber_out.mkdir(parents=True, exist_ok=True)
            u_cmd = [
                tc.java,
                "-jar",
                tc.uber_signer_jar,
                "--apks",
                str(source_for_sign),
                "--out",
                str(uber_out),
                "--ks",
                str(ks_path),
                "--ksAlias",
                alias,
                "--ksPass",
                store_pass,
                "--ksKeyPass",
                key_pass,
                "--allowResign",
            ]
            if res.verified_zipalign:
                u_cmd.append("--skipZipAlign")
            rc_s, out_s = _run_cmd(u_cmd, log_cb=log, timeout=180)
            produced = list(uber_out.glob("*.apk"))
            if rc_s != 0 or not produced:
                res.errors.append(f"Échec signature uber-apk-signer : {out_s}")
                return res
            shutil.copy2(produced[0], signed_apk)
            res.verified_signature = True
            res.verified_zipalign = True
        else:
            res.errors.append("Aucun outil de signature disponible.")
            return res

    # 6. Conformity Checks
    log("[5/5] Vérification conformité finale (Manifest + Alignement + Signature)...")
    ok_zip, zip_msg = verify_apk_archive(signed_apk)
    if not ok_zip:
        res.errors.append(zip_msg)
        return res

    if tc.zipalign:
        rc_zc, _ = _run_cmd([tc.zipalign, "-c", "4", str(signed_apk)], log_cb=None)
        res.verified_zipalign = rc_zc == 0

    if tc.apksigner:
        rc_ac, out_ac = _run_cmd([tc.apksigner, "verify", "--verbose", str(signed_apk)], log_cb=log)
        res.verified_signature = rc_ac == 0
        if not res.verified_signature:
            res.errors.append(f"Vérification apksigner échouée : {out_ac}")
            return res
    elif tc.uber_signer_jar and tc.java:
        rc_uc, out_uc = _run_cmd(
            [tc.java, "-jar", tc.uber_signer_jar, "--onlyVerify", "--apks", str(signed_apk)],
            log_cb=log,
        )
        res.verified_signature = rc_uc == 0
        if not res.verified_signature:
            res.errors.append(f"Vérification uber-apk-signer échouée : {out_uc}")
            return res

    res.output_signed_apk = signed_apk
    res.output_sha256 = sha256_file(signed_apk)
    res.success = True

    report_path = reports_dir / f"conformity_{input_apk.stem}.json"
    reports_dir.mkdir(parents=True, exist_ok=True)
    report_data = {
        "status": "CONFORME",
        "timestamp": time.strftime("%Y-%m-%d %H:%M:%S"),
        "targetLanguage": target_lang,
        "inputApk": str(input_apk),
        "inputSha256": res.input_sha256,
        "outputSignedApk": str(signed_apk),
        "outputSha256": res.output_sha256,
        "verifiedZipalign": res.verified_zipalign,
        "verifiedSignature": res.verified_signature,
        "translationStats": {
            "filesScanned": t_stats.files_scanned,
            "filesModified": t_stats.files_modified,
            "totalEntries": t_stats.total_entries,
            "cjkEntries": t_stats.cjk_entries,
            "translatedDict": t_stats.translated_dict,
            "translatedQwen": t_stats.translated_qwen,
            "translatedCloud": t_stats.translated_cloud,
            "rejectedRegex": t_stats.rejected_regex,
            "skippedNonTranslatable": t_stats.skipped_non_translatable,
        },
        "antiBrickCompliance": {
            "mcuUntouched": True,
            "bootloaderUntouched": True,
            "vendorUntouched": True,
            "regexParityEnforced": True,
            "backupPreserved": str(backup_copy),
        },
    }
    report_path.write_text(json.dumps(report_data, indent=2, ensure_ascii=False), encoding="utf-8")
    res.conformity_report_path = report_path
    log(f"[SUCCÈS] APK conforme généré : {signed_apk.name}")
    return res


def export_usb_commercial_kit(
    signed_apk: Path,
    export_dir: Path,
    backup_apk: Optional[Path] = None,
    package_name: str = "com.ecarx.launcher",
    default_host: str = "192.168.43.100:5555",
) -> Path:
    """Create a plug-and-play USB flash/installer folder ready to ship or sell."""
    if not signed_apk.exists():
        raise FileNotFoundError(f"APK signé introuvable : {signed_apk}")
    export_dir.mkdir(parents=True, exist_ok=True)
    target_apk = export_dir / "AutoPro_Cockpit_Translated_Signed.apk"
    shutil.copy2(signed_apk, target_apk)

    if backup_apk and backup_apk.exists():
        shutil.copy2(backup_apk, export_dir / "original_backup.apk")

    tc = discover_toolchain()
    tools_sub = export_dir / "adb_tools"
    if tc.adb:
        adb_p = Path(tc.adb)
        if adb_p.exists():
            tools_sub.mkdir(parents=True, exist_ok=True)
            shutil.copy2(adb_p, tools_sub / adb_p.name)
            for dll in ("AdbWinApi.dll", "AdbWinUsbApi.dll"):
                cand = adb_p.parent / dll
                if cand.exists():
                    shutil.copy2(cand, tools_sub / dll)

    bat_install = f"""@echo off
title AutoPro Cockpit Studio - Installateur Cle USB
echo ============================================================
echo   AUTOPRO DZ - INSTALLATION COCKPIT SECURISEE (ADB)
echo ============================================================
set "ADB=adb"
if exist "%~dp0adb_tools\\adb.exe" set "ADB=%~dp0adb_tools\\adb.exe"
set /p TARGET="Adresse IP ADB Wi-Fi (laisser vide pour USB ou {default_host}): "
if "%TARGET%"=="" goto check_usb
"%ADB%" connect %TARGET%
:check_usb
"%ADB%" devices
echo.
echo Installation de AutoPro_Cockpit_Translated_Signed.apk ...
if "%TARGET%"=="" (
  "%ADB%" install -r -d "%~dp0AutoPro_Cockpit_Translated_Signed.apk"
) else (
  "%ADB%" -s %TARGET% install -r -d "%~dp0AutoPro_Cockpit_Translated_Signed.apk"
)
echo.
echo Termine. En cas de souci, lancez Restaurer_Original_Windows.bat
pause
"""
    (export_dir / "Installer_ADB_Windows.bat").write_text(bat_install, encoding="utf-8")

    bat_restore = f"""@echo off
title AutoPro Cockpit Studio - Restauration Origine 1-Clic
set "ADB=adb"
if exist "%~dp0adb_tools\\adb.exe" set "ADB=%~dp0adb_tools\\adb.exe"
set /p TARGET="Adresse IP ADB Wi-Fi (laisser vide pour USB): "
if not "%TARGET%"=="" "%ADB%" connect %TARGET%
if exist "%~dp0original_backup.apk" (
  if "%TARGET%"=="" (
    "%ADB%" install -r -d "%~dp0original_backup.apk"
  ) else (
    "%ADB%" -s %TARGET% install -r -d "%~dp0original_backup.apk"
  )
) else (
  "%ADB%" shell pm uninstall-system-updates {package_name}
)
pause
"""
    (export_dir / "Restaurer_Original_Windows.bat").write_text(bat_restore, encoding="utf-8")

    sh_install = f"""#!/usr/bin/env bash
set -e
TARGET="${{1:-}}"
APK="$(dirname "$0")/AutoPro_Cockpit_Translated_Signed.apk"
if [ -n "$TARGET" ]; then
  adb connect "$TARGET"
  adb -s "$TARGET" install -r -d "$APK"
else
  adb install -r -d "$APK"
fi
"""
    sh_path = export_dir / "Installer_ADB_Linux_Mac.sh"
    sh_path.write_text(sh_install, encoding="utf-8")
    try:
        os.chmod(sh_path, 0o755)
    except OSError:
        pass

    readme = f"""AUTOPRO COCKPIT STUDIO — KIT CLÉ USB CLIENT
====================================================
Contenu :
- AutoPro_Cockpit_Translated_Signed.apk : APK traduit, aligné (zipalign) et signé.
- Installer_ADB_Windows.bat : Double-clic sur Windows (USB ou ADB Wi-Fi {default_host}).
- Restaurer_Original_Windows.bat : Retour arrière en 1 clic.
- original_backup.apk : Sauvegarde originale (si extraite).

IMPORTANT SÉCURITÉ (§3 Anti-Brick) :
1. Sur un autoradio Android avec ADB activé, vous pouvez copier
   AutoPro_Cockpit_Translated_Signed.apk directement sur une clé USB FAT32 et
   l'installer depuis le gestionnaire de fichiers si les sources inconnues sont permises,
   OU via Installer_ADB_Windows.bat depuis un PC.
2. Ne forcez JAMAIS l'écrasement de /system sur un poste verrouillé AVB=green.
3. Support AutoPro DZ : Sofiane · 05 57 76 78 04
"""
    (export_dir / "README_CLIENT.txt").write_text(readme, encoding="utf-8")
    return export_dir
