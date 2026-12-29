#!/usr/bin/env python3
"""
ipc_coolray.py — Wrapper non-interactif sécurisé autour de ipk_flash.py / ipk_fw.py
pour Geely Coolray SX11 (compteur GEELY_SX11_A5, logiciel STRICT 0007211C20).

Utilisé par :
  - AutoPro Cockpit Studio (Tkinter GUI : AutoProCockpitStudio/app_gui.py)
  - Agent PC Node.js (autopro-pc-agent.mjs via spawn sans shell)

Sortie standard en mode CLI : JSON Lines (une ligne JSON par événement)
  {"event": "log", "level": "info|warn|error|ok", "message": "..."}
  {"event": "progress", "percent": 0..100, "stage": "..."}
  {"event": "result", "ok": true|false, ...}

Sécurité matérielle et logicielle :
  - Allowlist stricte des 4 packs : SPORT-RU, LUXE-RU, NEON-RU, DZAIR-RU
  - Vérification de confinement de chemin (aucun path traversal)
  - Vérification exacte taille (0x3C0000), magic (0x55555555), modèle (GEELY_SX11_A5) et CRC32 header
  - Vérification CRC32 du driver SBL (driver.bin == 0xA26A7CB3)
  - Sonde obligatoire 0007211C20 avant tout flash normal (ne peut pas être contournée)
  - Mode récupération BLACK séparé (exige confirmation explicite "BLACK" + 3 checks)
"""

from __future__ import annotations

import argparse
import glob
import json
import os
import re
import subprocess
import sys
import zlib
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

KNOWN_CLUSTER_SW = "0007211C20"
EXPECTED_MODEL = "GEELY_SX11_A5"
EXPECTED_IMAGE_SIZE = 0x3C0000
EXPECTED_SBL_CRC32 = 0xA26A7CB3
DEFAULT_SBL_NAME = "driver.bin"
DEFAULT_SBL_ADDR = "0x28000800"
DEFAULT_TX_ID = "0x721"
DEFAULT_RX_ID = "0x729"

PACK_CATALOG: List[Dict[str, Any]] = [
    {
        "id": "SPORT-RU",
        "prefix": "SPORT",
        "title": "SPORT-RU",
        "themes": ["GT", "Trek", "Turbo"],
        "themesRu": ["GT", "Трек", "Турбо"],
        "featured": False,
        "accent": "#EF4444",
    },
    {
        "id": "LUXE-RU",
        "prefix": "LUXE",
        "title": "LUXE-RU",
        "themes": ["Roy", "Almaz", "Saphir"],
        "themesRu": ["Роял", "Алмаз", "Сапфир"],
        "featured": False,
        "accent": "#D4AF37",
    },
    {
        "id": "NEON-RU",
        "prefix": "NEON",
        "title": "NEON-RU",
        "themes": ["Cyber", "Laser", "Tokyo"],
        "themesRu": ["Кибер", "Лазер", "Токио"],
        "featured": False,
        "accent": "#A855F7",
    },
    {
        "id": "DZAIR-RU",
        "prefix": "DZAIR",
        "title": "DZAIR-RU",
        "themes": ["Sahara", "Djurdjura", "Kasba"],
        "themesRu": ["Сахара", "Джурджура", "Касба"],
        "featured": True,
        "accent": "#F59E0B",
    },
]

ALLOWED_PACK_IDS = {p["id"] for p in PACK_CATALOG}
PACK_BY_ID = {p["id"]: p for p in PACK_CATALOG}


@dataclass
class PackStatus:
    id: str
    title: str
    themes: List[str]
    themesRu: List[str]
    featured: bool
    accent: str
    present: bool
    valid: bool
    fileName: Optional[str] = None
    sizeBytes: Optional[int] = None
    model: Optional[str] = None
    swVersion: Optional[str] = None
    drawingNo: Optional[str] = None
    error: Optional[str] = None


def _emit(event: str, payload: Dict[str, Any], json_mode: bool = True) -> None:
    if json_mode:
        print(json.dumps({"event": event, **payload}, ensure_ascii=False), flush=True)
    elif event == "log":
        print(str(payload.get("message", "")), flush=True)
    elif event == "progress":
        print(f"[{payload.get('percent', 0)}%] {payload.get('stage', '')}", flush=True)


def find_repo_root() -> Path:
    here = Path(__file__).resolve()
    for parent in (here.parent.parent.parent, here.parent.parent, Path.cwd()):
        if (parent / "ipk_flash.py").is_file() and (parent / "ipk_fw.py").is_file():
            return parent.resolve()
    return here.parent.parent.parent.resolve()


def resolve_default_packs_dir() -> Path:
    root = find_repo_root()
    candidate = (root / "protected_downloads" / "cockpit-coolray").resolve()
    if candidate.is_dir():
        return candidate
    return root


def _ensure_within_base(base_dir: Path, target: Path) -> Path:
    resolved_base = base_dir.resolve()
    resolved_target = target.resolve()
    try:
        resolved_target.relative_to(resolved_base)
    except ValueError as exc:
        raise ValueError(f"Chemin hors du dossier autorisé : {resolved_target.name}") from exc
    return resolved_target


def _import_ipk_modules(scripts_dir: Path):
    sdir = str(scripts_dir.resolve())
    if sdir not in sys.path:
        sys.path.insert(0, sdir)
    import ipk_fw  # type: ignore

    return ipk_fw


def _validate_sbl(packs_dir: Path, scripts_dir: Path) -> Tuple[Optional[Path], Optional[str]]:
    for base in (packs_dir, scripts_dir):
        cand = base / DEFAULT_SBL_NAME
        if cand.is_file():
            safe = _ensure_within_base(base, cand)
            data = safe.read_bytes()
            crc = zlib.crc32(data) & 0xFFFFFFFF
            if crc != EXPECTED_SBL_CRC32:
                return None, f"driver.bin invalide (CRC32 0x{crc:08X} != 0x{EXPECTED_SBL_CRC32:08X})"
            return safe, None
    return None, "driver.bin manquant dans protected_downloads/cockpit-coolray/."


def scan_packs(packs_dir: Path, scripts_dir: Optional[Path] = None) -> Dict[str, Any]:
    sdir = (scripts_dir or find_repo_root()).resolve()
    pdir = packs_dir.resolve()
    sbl_path, sbl_err = _validate_sbl(pdir, sdir) if pdir.is_dir() else (None, "Dossier des packs introuvable.")

    ipk_fw = None
    try:
        ipk_fw = _import_ipk_modules(sdir)
    except Exception as exc:
        return {
            "packsDir": str(pdir),
            "sblPresent": False,
            "sblError": f"Module ipk_fw.py introuvable : {exc}",
            "packs": [
                asdict(
                    PackStatus(
                        id=p["id"],
                        title=p["title"],
                        themes=p["themes"],
                        themesRu=p["themesRu"],
                        featured=p["featured"],
                        accent=p["accent"],
                        present=False,
                        valid=False,
                        error="ipk_fw.py introuvable",
                    )
                )
                for p in PACK_CATALOG
            ],
        }

    results: List[Dict[str, Any]] = []
    for p in PACK_CATALOG:
        pattern = os.path.join(glob.escape(str(pdir)), f"ipk_SX11A5_{p['prefix']}-RU_*.bin")
        matches = sorted(glob.glob(pattern)) if pdir.is_dir() else []
        if not matches:
            results.append(
                asdict(
                    PackStatus(
                        id=p["id"],
                        title=p["title"],
                        themes=p["themes"],
                        themesRu=p["themesRu"],
                        featured=p["featured"],
                        accent=p["accent"],
                        present=False,
                        valid=False,
                        error="Fichier .bin absent du dossier sécurisé",
                    )
                )
            )
            continue

        chosen = _ensure_within_base(pdir, Path(matches[0]))
        size_b = chosen.stat().st_size
        if size_b != EXPECTED_IMAGE_SIZE:
            results.append(
                asdict(
                    PackStatus(
                        id=p["id"],
                        title=p["title"],
                        themes=p["themes"],
                        themesRu=p["themesRu"],
                        featured=p["featured"],
                        accent=p["accent"],
                        present=True,
                        valid=False,
                        fileName=chosen.name,
                        sizeBytes=size_b,
                        error=f"Taille invalide ({size_b} o, attendu {EXPECTED_IMAGE_SIZE} o)",
                    )
                )
            )
            continue

        fw = ipk_fw.parse(str(chosen), expected_model=EXPECTED_MODEL)
        err = None if fw.is_valid else ("; ".join(fw.errors) or "Validation firmware échouée")
        results.append(
            asdict(
                PackStatus(
                    id=p["id"],
                    title=p["title"],
                    themes=p["themes"],
                    themesRu=p["themesRu"],
                    featured=p["featured"],
                    accent=p["accent"],
                    present=True,
                    valid=bool(fw.is_valid),
                    fileName=chosen.name,
                    sizeBytes=size_b,
                    model=fw.model,
                    swVersion=fw.sw_version,
                    drawingNo=fw.drawing_no,
                    error=err,
                )
            )
        )

    return {
        "packsDir": str(pdir),
        "knownClusterSw": KNOWN_CLUSTER_SW,
        "expectedModel": EXPECTED_MODEL,
        "sblPresent": sbl_path is not None,
        "sblError": sbl_err,
        "packs": results,
    }


def list_j2534_adapters(scripts_dir: Optional[Path] = None) -> Dict[str, Any]:
    sdir = (scripts_dir or find_repo_root()).resolve()
    flash_script = sdir / "ipk_flash.py"
    if not flash_script.is_file():
        return {"supported": False, "adapters": [], "error": "ipk_flash.py introuvable."}

    if sys.platform != "win32":
        return {
            "supported": False,
            "platform": sys.platform,
            "adapters": [],
            "message": "La détection J2534 (Tactrix OpenPort 2.0 / Scanmatik SM2 Pro) fonctionne uniquement sous Windows avec pilotes PassThru 04.04.",
        }

    proc = subprocess.run(
        [sys.executable, "-u", str(flash_script), "none", "--list-j2534"],
        cwd=str(sdir),
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=15,
    )
    adapters: List[Dict[str, str]] = []
    lines = (proc.stdout or "").splitlines()
    last_name: Optional[str] = None
    for raw in lines:
        s = raw.strip()
        if not s or s.startswith("Installed J2534") or s.startswith("No J2534"):
            continue
        if raw.startswith("    ") and last_name:
            adapters.append({"name": last_name, "dllPath": s})
            last_name = None
        elif raw.startswith("  "):
            last_name = s

    return {
        "supported": True,
        "platform": sys.platform,
        "adapters": adapters,
        "raw": (proc.stdout or proc.stderr or "").strip(),
        "exitCode": proc.returncode,
    }


def _parse_progress_from_line(line: str) -> Optional[Tuple[int, str]]:
    m_step = re.search(r"\[(\d+)/10\]\s*(.+)", line)
    if m_step:
        step = int(m_step.group(1))
        stage = m_step.group(2).strip()
        step_pct = {
            1: 5,
            2: 10,
            3: 15,
            4: 20,
            5: 25,
            6: 35,
            7: 42,
            8: 90,
            9: 95,
            10: 98,
        }.get(step, 50)
        return step_pct, stage

    m_blk = re.search(r"(SBL|App):\s*block\s+(\d+)/(\d+)", line)
    if m_blk:
        tag, cur, total = m_blk.group(1), int(m_blk.group(2)), max(1, int(m_blk.group(3)))
        if tag == "SBL":
            return 25 + int((cur / total) * 8), f"Transfert driver SBL ({cur}/{total})"
        return 42 + int((cur / total) * 46), f"Transfert firmware ({cur}/{total})"

    if "Done. Verify the cluster boots" in line:
        return 100, "Terminé — redémarrage compteur"
    return None


def _run_ipk_flash(
    args_list: List[str],
    scripts_dir: Path,
    on_log: Callable[[str, str], None],
    on_progress: Optional[Callable[[int, str], None]] = None,
) -> Tuple[int, str]:
    flash_script = scripts_dir / "ipk_flash.py"
    if not flash_script.is_file():
        on_log("error", "ipk_flash.py introuvable dans le dépôt.")
        return 2, "ipk_flash.py introuvable"

    cmd = [sys.executable, "-u", str(flash_script), *args_list]
    collected: List[str] = []
    proc = subprocess.Popen(
        cmd,
        cwd=str(scripts_dir),
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
        bufsize=1,
    )
    assert proc.stdout is not None
    for line in proc.stdout:
        clean = line.rstrip("\r\n")
        if not clean:
            continue
        collected.append(clean)
        level = "info"
        low = clean.lower()
        if "failed" in low or "aborted" in low or "refusing" in low or "error" in low:
            level = "error"
        elif "warning" in low or "note:" in low or "low" in low:
            level = "warn"
        elif "done" in low or "granted" in low or "match" in low or "answer" in low:
            level = "ok"
        on_log(level, clean)
        if on_progress:
            prog = _parse_progress_from_line(clean)
            if prog:
                on_progress(prog[0], prog[1])

    rc = proc.wait()
    return rc, "\n".join(collected)


def probe_cluster(
    adapter_name: str,
    scripts_dir: Path,
    on_log: Callable[[str, str], None],
) -> Dict[str, Any]:
    clean_adapter = adapter_name.strip()
    if not clean_adapter:
        return {"ok": False, "status": "not_connected", "softwareId": "", "message": "Aucune interface J2534 sélectionnée."}

    on_log("info", f"Sonde lecture seule (0x22 F189) via {clean_adapter}...")
    rc, output = _run_ipk_flash(
        [
            "none",
            "--probe",
            "--arm",
            "--interface",
            "j2534",
            "--j2534-name",
            clean_adapter,
            "--txid",
            DEFAULT_TX_ID,
            "--rxid",
            DEFAULT_RX_ID,
        ],
        scripts_dir,
        on_log,
    )
    m_sw = re.search(r"22 F189 \(sw version\):.*?'([^']*)'", output)
    sw_id = m_sw.group(1).strip() if m_sw else ""

    if rc == 0 and KNOWN_CLUSTER_SW in sw_id:
        return {
            "ok": True,
            "status": "compatible",
            "softwareId": sw_id,
            "expectedId": KNOWN_CLUSTER_SW,
            "message": f"Compteur compatible détecté ({sw_id}).",
        }
    if rc == 3:
        return {
            "ok": False,
            "status": "incompatible",
            "softwareId": sw_id,
            "expectedId": KNOWN_CLUSTER_SW,
            "message": f"Compteur INCOMPATIBLE ({sw_id or 'inconnu'} ≠ {KNOWN_CLUSTER_SW}). Flashage strictement bloqué.",
        }
    return {
        "ok": False,
        "status": "not_connected",
        "softwareId": sw_id,
        "expectedId": KNOWN_CLUSTER_SW,
        "message": "Aucune réponse du compteur (vérifier câble J2534, pilote Windows, contact IGN ON).",
    }


def _find_valid_pack_file(pack_id: str, packs_dir: Path, scripts_dir: Path) -> Tuple[Optional[Path], Optional[Path], Optional[str]]:
    if pack_id not in ALLOWED_PACK_IDS:
        return None, None, f"Pack non autorisé : {pack_id}"
    spec = PACK_BY_ID[pack_id]
    pdir = packs_dir.resolve()
    pattern = os.path.join(glob.escape(str(pdir)), f"ipk_SX11A5_{spec['prefix']}-RU_*.bin")
    matches = sorted(glob.glob(pattern)) if pdir.is_dir() else []
    if not matches:
        return None, None, f"Fichier image {pack_id} introuvable dans {pdir}"
    img_path = _ensure_within_base(pdir, Path(matches[0]))
    if img_path.stat().st_size != EXPECTED_IMAGE_SIZE:
        return None, None, f"Taille de {img_path.name} invalide (attendu {EXPECTED_IMAGE_SIZE} octets)"
    ipk_fw = _import_ipk_modules(scripts_dir)
    fw = ipk_fw.parse(str(img_path), expected_model=EXPECTED_MODEL)
    if not fw.is_valid:
        return None, None, "Validation firmware échouée : " + "; ".join(fw.errors)
    sbl_path, sbl_err = _validate_sbl(pdir, scripts_dir)
    if sbl_path is None:
        return None, None, sbl_err
    return img_path, sbl_path, None


def execute_flash(
    pack_id: str,
    adapter_name: str,
    packs_dir: Path,
    scripts_dir: Path,
    checklist_ok: bool,
    recover_black: bool,
    confirm_black: str,
    on_log: Callable[[str, str], None],
    on_progress: Callable[[int, str], None],
) -> Dict[str, Any]:
    if not checklist_ok:
        return {"ok": False, "error": "Checklist pré-flash incomplète (3 confirmations obligatoires)."}

    if recover_black and confirm_black.strip().upper() != "BLACK":
        return {"ok": False, "error": "Confirmation explicite 'BLACK' requise pour la récupération écran noir."}

    img_path, sbl_path, err = _find_valid_pack_file(pack_id, packs_dir, scripts_dir)
    if err or not img_path or not sbl_path:
        return {"ok": False, "error": err or "Pack invalide."}

    if not recover_black:
        on_progress(2, f"Vérification stricte ID logiciel ({KNOWN_CLUSTER_SW})...")
        probe_res = probe_cluster(adapter_name, scripts_dir, on_log)
        if not probe_res.get("ok"):
            return {
                "ok": False,
                "status": probe_res.get("status", "incompatible"),
                "softwareId": probe_res.get("softwareId", ""),
                "error": probe_res.get("message", "Vérification 0007211C20 échouée — flashage annulé."),
            }
    else:
        on_log("warn", "MODE RÉCUPÉRATION ÉCRAN NOIR (BLACK) : sonde ID ignorée — ne coupez PAS le contact 12 V.")
        on_progress(3, "Mode BLACK : recherche du bootloader...")

    args_list = [
        str(img_path),
        "--sbl",
        str(sbl_path),
        "--interface",
        "j2534",
        "--j2534-name",
        adapter_name.strip(),
        "--txid",
        DEFAULT_TX_ID,
        "--rxid",
        DEFAULT_RX_ID,
        "--sbl-addr",
        DEFAULT_SBL_ADDR,
        "--arm",
    ]
    if recover_black:
        args_list.append("--recover")

    on_log("info", f"Démarrage écriture {img_path.name} via {adapter_name.strip()}...")
    rc, _ = _run_ipk_flash(args_list, scripts_dir, on_log, on_progress=on_progress)
    if rc == 0:
        on_progress(100, "TERMINÉ — compteur redémarré")
        return {
            "ok": True,
            "pack": pack_id,
            "fileName": img_path.name,
            "mode": "BLACK" if recover_black else "FLASH",
            "message": "Flashage terminé. Le compteur redémarre automatiquement.",
        }
    return {
        "ok": False,
        "exitCode": rc,
        "mode": "BLACK" if recover_black else "FLASH",
        "error": "Écriture interrompue : NE COUPEZ PAS le contact, utilisez le Mode BLACK avec le même pack.",
    }


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Wrapper non-interactif Geely Coolray SX11 IPC")
    parser.add_argument(
        "--action",
        required=True,
        choices=["list-j2534", "list-packs", "probe", "flash", "recover-black"],
    )
    parser.add_argument("--adapter", default="")
    parser.add_argument("--pack", default="")
    parser.add_argument("--packs-dir", default="")
    parser.add_argument("--scripts-dir", default="")
    parser.add_argument("--chk-ign", action="store_true")
    parser.add_argument("--chk-charger", action="store_true")
    parser.add_argument("--chk-apps-closed", action="store_true")
    parser.add_argument("--confirm-black", default="")
    args = parser.parse_args(argv)

    scripts_dir = Path(args.scripts_dir).resolve() if args.scripts_dir else find_repo_root()
    packs_dir = Path(args.packs_dir).resolve() if args.packs_dir else resolve_default_packs_dir()

    if args.action == "list-j2534":
        res = list_j2534_adapters(scripts_dir)
        _emit("result", {"ok": True, **res})
        return 0

    if args.action == "list-packs":
        res = scan_packs(packs_dir, scripts_dir)
        _emit("result", {"ok": True, **res})
        return 0

    if args.action == "probe":
        res = probe_cluster(
            args.adapter,
            scripts_dir,
            on_log=lambda lvl, msg: _emit("log", {"level": lvl, "message": msg}),
        )
        _emit("result", res)
        return 0 if res.get("ok") else 1

    checklist_ok = bool(args.chk_ign and args.chk_charger and args.chk_apps_closed)
    recover_black = args.action == "recover-black"
    res = execute_flash(
        pack_id=args.pack.strip().upper(),
        adapter_name=args.adapter,
        packs_dir=packs_dir,
        scripts_dir=scripts_dir,
        checklist_ok=checklist_ok,
        recover_black=recover_black,
        confirm_black=args.confirm_black,
        on_log=lambda lvl, msg: _emit("log", {"level": lvl, "message": msg}),
        on_progress=lambda pct, stage: _emit("progress", {"percent": pct, "stage": stage}),
    )
    _emit("result", res)
    return 0 if res.get("ok") else 1


if __name__ == "__main__":
    for _stream in (sys.stdout, sys.stderr):
        try:
            _stream.reconfigure(encoding="utf-8", errors="replace")
        except Exception:
            pass
    sys.exit(main())
