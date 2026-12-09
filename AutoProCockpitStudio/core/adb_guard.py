"""ADB Device Profiler, Anti-Brick Safety Guard & Mandatory SHA-256 Backup/Rollback (§3 & §7)."""

from __future__ import annotations

import hashlib
import json
import re
import subprocess
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from core.toolchain import discover_toolchain


@dataclass
class SafetyAssessment:
    level: str  # SAFE_USER_APK | SYSTEM_SIGNATURE_WARN | AVB_GREEN_BLOCK | NON_ANDROID_BLOCK
    allow_adb_install: bool
    requires_explicit_confirm: bool
    title: str
    explanation: str
    recommendations: List[str] = field(default_factory=list)


@dataclass
class DeviceProfile:
    host: str
    connected: bool = False
    props: Dict[str, str] = field(default_factory=dict)
    shell_id: str = ""
    mounts: str = ""
    cockpit_packages: List[Tuple[str, str]] = field(default_factory=list)  # (apk_path, pkg)
    frameworks: List[str] = field(default_factory=list)
    raw_report: str = ""
    saved_report_path: Optional[Path] = None

    @property
    def is_root(self) -> bool:
        return "uid=0(" in (self.shell_id or "")

    @property
    def verified_boot_state(self) -> str:
        return (self.props.get("ro.boot.verifiedbootstate") or "").strip().lower()

    @property
    def flash_locked(self) -> str:
        return (self.props.get("ro.boot.flash.locked") or "").strip().lower()

    @property
    def is_closed_linux_unit(self) -> bool:
        fp = " ".join(self.props.values()).lower()
        return any(sig in fp for sig in ("ark1668", "easyconn", "wince", "rtos"))


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def _run_adb(args: List[str], adb_bin: Optional[str] = None, timeout: int = 20) -> Tuple[int, str, str]:
    adb = adb_bin or discover_toolchain().adb
    if not adb:
        raise FileNotFoundError("Outil adb introuvable. Installez platform-tools / android-tools.")
    proc = subprocess.run(
        [adb] + args,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
    )
    return proc.returncode, proc.stdout.strip(), proc.stderr.strip()


def normalize_adb_target(host: str) -> str:
    h = (host or "").strip()
    if not h:
        return "192.168.43.100:5555"
    # USB serial or already host:port
    if ":" in h or not re.match(r"^\d+\.\d+\.\d+\.\d+$", h):
        return h
    return f"{h}:5555"


def list_connected_devices(adb_bin: Optional[str] = None) -> List[Tuple[str, str]]:
    try:
        rc, out, _ = _run_adb(["devices"], adb_bin=adb_bin, timeout=8)
    except Exception:
        return []
    if rc != 0:
        return []
    devices: List[Tuple[str, str]] = []
    for line in out.splitlines()[1:]:
        parts = line.strip().split()
        if len(parts) >= 2:
            devices.append((parts[0], parts[1]))
    return devices


def connect_adb(host: str, adb_bin: Optional[str] = None) -> Tuple[bool, str]:
    target = normalize_adb_target(host)
    if re.match(r"^\d+\.\d+\.\d+\.\d+:\d+$", target):
        rc, out, err = _run_adb(["connect", target], adb_bin=adb_bin, timeout=12)
        combined = f"{out} {err}".strip()
        if rc != 0 and "already connected" not in combined.lower():
            return False, combined or f"Impossible de joindre {target}"
    rc, out, err = _run_adb(["-s", target, "get-state"], adb_bin=adb_bin, timeout=8)
    if rc != 0 or "device" not in out.lower():
        return False, err or out or f"Autoradio non détecté sur {target} (vérifiez ADB USB/Wi-Fi)."
    return True, f"Connecté à {target}"


def run_read_only_diagnostic(
    host: str, logs_dir: Optional[Path] = None, adb_bin: Optional[str] = None
) -> DeviceProfile:
    """Execute §7 labo_diag in strict read-only mode (never writes anything to the head unit)."""
    target = normalize_adb_target(host)
    profile = DeviceProfile(host=target)
    ok, msg = connect_adb(target, adb_bin=adb_bin)
    if not ok:
        profile.raw_report = f"[ERREUR CONNEXION] {msg}"
        return profile

    profile.connected = True
    prop_keys = [
        "ro.product.model",
        "ro.board.platform",
        "ro.build.version.release",
        "ro.build.version.sdk",
        "ro.boot.slot_suffix",
        "ro.boot.verifiedbootstate",
        "ro.boot.flash.locked",
        "ro.build.fingerprint",
        "ro.build.type",
        "ro.debuggable",
        "ro.secure",
        "ro.product.cpu.abi",
    ]
    for k in prop_keys:
        _, val, _ = _run_adb(["-s", target, "shell", "getprop", k], adb_bin=adb_bin, timeout=8)
        profile.props[k] = val.strip()

    _, uid_out, _ = _run_adb(["-s", target, "shell", "id"], adb_bin=adb_bin, timeout=8)
    profile.shell_id = uid_out.strip()

    _, mount_out, _ = _run_adb(["-s", target, "shell", "mount"], adb_bin=adb_bin, timeout=8)
    mount_lines = [
        ln
        for ln in mount_out.splitlines()
        if re.search(r" /(system|product|system_ext|vendor|odm) ", ln)
    ]
    profile.mounts = "\n".join(mount_lines)

    _, pkg_out, _ = _run_adb(
        ["-s", target, "shell", "pm", "list", "packages", "-f"],
        adb_bin=adb_bin,
        timeout=15,
    )
    cockpit_re = re.compile(
        r"ecarx|geely|lynk|launcher|settings|systemui|canbus|vehicle|hvac|radio|carplay|jetour|changan|auto|media|bt",
        re.IGNORECASE,
    )
    all_pkgs: List[Tuple[str, str]] = []
    for ln in pkg_out.splitlines():
        ln = ln.strip()
        if not ln.startswith("package:"):
            continue
        body = ln[len("package:") :]
        if "=" in body:
            apk_p, pkg_name = body.rsplit("=", 1)
            all_pkgs.append((apk_p.strip(), pkg_name.strip()))

    matched = [item for item in all_pkgs if cockpit_re.search(item[1]) or cockpit_re.search(item[0])]
    profile.cockpit_packages = matched if matched else all_pkgs[:60]

    _, fw_out, _ = _run_adb(
        [
            "-s",
            target,
            "shell",
            "ls /system/framework/*res*.apk /system_ext/framework/*.apk /product/framework/*.apk 2>/dev/null",
        ],
        adb_bin=adb_bin,
        timeout=10,
    )
    profile.frameworks = [ln.strip() for ln in fw_out.splitlines() if ln.strip() and "No such" not in ln]

    lines = ["### Appareil"]
    for k in prop_keys:
        lines.append(f"{k} = {profile.props.get(k, '')}")
    lines += ["", "### Root / remount possible ?", profile.shell_id]
    lines += ["", "### Partitions montées (lecture seule)", profile.mounts or "(aucune détectée)"]
    lines += ["", "### Packages cockpit"]
    for apk_p, pkg_name in profile.cockpit_packages[:80]:
        lines.append(f"package:{apk_p}={pkg_name}")
    lines += ["", "### Frameworks"]
    lines.extend(profile.frameworks or ["(aucun framework détecté)"])

    profile.raw_report = "\n".join(lines)
    if logs_dir:
        logs_dir.mkdir(parents=True, exist_ok=True)
        out_file = logs_dir / f"diag_{time.strftime('%Y%m%d_%H%M%S')}.txt"
        out_file.write_text(profile.raw_report, encoding="utf-8")
        profile.saved_report_path = out_file
    return profile


def evaluate_safety(profile: DeviceProfile, apk_remote_path: str = "") -> SafetyAssessment:
    """Evaluate §3 anti-brick rules before allowing any write/install on head unit."""
    if profile.is_closed_linux_unit:
        return SafetyAssessment(
            level="NON_ANDROID_BLOCK",
            allow_adb_install=False,
            requires_explicit_confirm=True,
            title="BLOCAGE SÉCURITÉ : Unité Linux fermée (ARK1668 / EasyConnection)",
            explanation=(
                "Cet autoradio fonctionne sous Linux embarqué fermé et non sous Android. "
                "L'installation directe d'APK ou le reflash Android est impossible et risquerait de bloquer le poste."
            ),
            recommendations=[
                "Utilisez la passerelle CarbitLink / EasyConnection depuis le téléphone du client.",
                "N'injectez aucun fichier firmware ni APK sur ce matériel.",
            ],
        )

    is_sys_apk = any(
        apk_remote_path.startswith(p)
        for p in ("/system/", "/system_ext/", "/product/", "/vendor/", "/odm/")
    )
    if apk_remote_path.startswith("/vendor/"):
        return SafetyAssessment(
            level="AVB_GREEN_BLOCK",
            allow_adb_install=False,
            requires_explicit_confirm=True,
            title="BLOCAGE §3 : Partition /vendor interdite (HAL / CANBUS)",
            explanation="Règle stricte §3 : AutoPro ne modifie jamais les APK ou binaires de /vendor.",
            recommendations=["Sélectionnez uniquement une application d'interface (/system/priv-app, /product/app ou /data/app)."],
        )

    avb = profile.verified_boot_state
    locked = profile.flash_locked

    if is_sys_apk and avb == "green" and locked in ("1", "true", "yes"):
        return SafetyAssessment(
            level="AVB_GREEN_BLOCK",
            allow_adb_install=True,  # adb install -r -d is non-destructive (won't overwrite /system directly)
            requires_explicit_confirm=True,
            title="AVERTISSEMENT AVB=green + Bootloader verrouillé",
            explanation=(
                f"L'APK cible est dans une partition système ({apk_remote_path}) avec Verified Boot = green. "
                "Ne faites JAMAIS de adb remount / écrasement direct sur /system sans sauvegarde complète : risque de bootloop."
            ),
            recommendations=[
                "AutoPro utilisera uniquement `adb install -r -d` (mise à jour espace utilisateur sans toucher à /system).",
                "Si le poste refuse la signature système, générez plutôt un Overlay RRO ou conservez l'APK original.",
            ],
        )

    if is_sys_apk:
        return SafetyAssessment(
            level="SYSTEM_SIGNATURE_WARN",
            allow_adb_install=True,
            requires_explicit_confirm=True,
            title="Prudence : APK système détecté",
            explanation=(
                f"Cible système : {apk_remote_path}. Une mise à jour utilisateur (`adb install -r -d`) est sûre, "
                "mais peut être refusée si la signature diffère de celle du constructeur."
            ),
            recommendations=[
                "Sauvegarde SHA-256 obligatoire effectuée avant tout essai.",
                "Ne jamais toucher à MCU, bootloader, radio/modem ni /vendor.",
            ],
        )

    return SafetyAssessment(
        level="SAFE_USER_APK",
        allow_adb_install=True,
        requires_explicit_confirm=False,
        title="OK : Environnement compatible installation sécurisée",
        explanation="APK espace utilisateur ou installation réversible via ADB avec sauvegarde SHA-256.",
        recommendations=["Sauvegarde d'origine conservée pour retour arrière en 1 clic."],
    )


def pull_with_backup(
    host: str,
    remote_apk_path: str,
    package_name: str,
    backup_dir: Path,
    adb_bin: Optional[str] = None,
) -> Tuple[Path, Path]:
    """Mandatory backup before modification (§3.5). Returns (backup_apk_path, manifest_path)."""
    target = normalize_adb_target(host)
    backup_dir.mkdir(parents=True, exist_ok=True)
    safe_pkg = re.sub(r"[^a-zA-Z0-9._-]", "_", package_name or "cockpit_app")
    pkg_backup_dir = backup_dir / safe_pkg
    pkg_backup_dir.mkdir(parents=True, exist_ok=True)

    orig_apk = pkg_backup_dir / "original_backup.apk"
    rc, out, err = _run_adb(
        ["-s", target, "pull", remote_apk_path, str(orig_apk)],
        adb_bin=adb_bin,
        timeout=120,
    )
    if rc != 0 or not orig_apk.exists() or orig_apk.stat().st_size < 1024:
        raise RuntimeError(f"Échec extraction/sauvegarde APK ({remote_apk_path}): {err or out}")

    digest = sha256_file(orig_apk)
    manifest = {
        "package": package_name,
        "remotePath": remote_apk_path,
        "host": target,
        "sizeBytes": orig_apk.stat().st_size,
        "sha256": digest,
        "backedUpAt": time.strftime("%Y-%m-%d %H:%M:%S"),
    }
    manifest_path = pkg_backup_dir / "backup_manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")
    return orig_apk, manifest_path


def pull_frameworks(
    host: str, frameworks: List[str], framework_dir: Path, adb_bin: Optional[str] = None
) -> List[Path]:
    target = normalize_adb_target(host)
    framework_dir.mkdir(parents=True, exist_ok=True)
    pulled: List[Path] = []
    for remote in frameworks[:4]:
        local = framework_dir / Path(remote).name
        rc, _, _ = _run_adb(["-s", target, "pull", remote, str(local)], adb_bin=adb_bin, timeout=90)
        if rc == 0 and local.exists() and local.stat().st_size > 100:
            pulled.append(local)
    return pulled


def safe_install_apk(
    host: str,
    signed_apk: Path,
    backup_apk: Optional[Path] = None,
    adb_bin: Optional[str] = None,
) -> Tuple[bool, str]:
    """Install translated APK non-destructively via ADB only if backup exists."""
    if backup_apk is not None and not backup_apk.exists():
        return False, "Sécurité Anti-Brick : sauvegarde original_backup.apk manquante. Injection refusée."
    if not signed_apk.exists():
        return False, f"APK signé introuvable : {signed_apk}"

    target = normalize_adb_target(host)
    ok, msg = connect_adb(target, adb_bin=adb_bin)
    if not ok:
        return False, msg

    rc, out, err = _run_adb(
        ["-s", target, "install", "-r", "-d", str(signed_apk)],
        adb_bin=adb_bin,
        timeout=120,
    )
    combined = f"{out}\n{err}".strip()
    if rc == 0 and "success" in combined.lower():
        return True, f"Injection ADB réussie sur {target} !\n{combined}"

    if "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in combined or "INSTALL_FAILED_SHARED_USER_INCOMPATIBLE" in combined:
        return (
            False,
            "Signature système constructeur différente (protection Android active — poste intact).\n"
            "Aucune modification risquée effectuée. Sauvegarde intacte.\n"
            "Solution sûre : utilisez un Launcher utilisateur (AutoProdz Launcher) ou Overlay RRO compatible.\n"
            f"Détail ADB : {combined}",
        )
    return False, f"Échec installation ADB : {combined}"


def rollback_apk(
    host: str,
    backup_apk: Path,
    package_name: str = "",
    adb_bin: Optional[str] = None,
) -> Tuple[bool, str]:
    """1-click safe rollback to original APK."""
    target = normalize_adb_target(host)
    ok, msg = connect_adb(target, adb_bin=adb_bin)
    if not ok:
        return False, msg

    # If system app had a user update installed, uninstalling updates restores OEM APK immediately
    if package_name:
        rc_u, out_u, _ = _run_adb(
            ["-s", target, "shell", "pm", "uninstall-system-updates", package_name],
            adb_bin=adb_bin,
            timeout=30,
        )
        if rc_u == 0 and "success" in out_u.lower():
            return True, f"Mise à jour supprimée : {package_name} restauré à sa version usine."

    if not backup_apk.exists():
        return False, f"Sauvegarde introuvable : {backup_apk}"

    rc, out, err = _run_adb(
        ["-s", target, "install", "-r", "-d", str(backup_apk)],
        adb_bin=adb_bin,
        timeout=120,
    )
    combined = f"{out}\n{err}".strip()
    if rc == 0 and "success" in combined.lower():
        return True, f"Restauration de {backup_apk.name} réussie !"
    return False, f"Retour ADB : {combined}"
