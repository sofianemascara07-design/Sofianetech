#!/usr/bin/env python3
"""AutoPro Cockpit Studio — CLI Universelle (Windows / Linux / Termux)."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from core import __version__
from core.adb_guard import (
    evaluate_safety,
    pull_frameworks,
    pull_with_backup,
    rollback_apk,
    run_read_only_diagnostic,
    safe_install_apk,
)
from core.apk_pipeline import export_usb_commercial_kit, run_apk_pipeline
from core.license_client import CONFIG_DIR, LicenseClient
from core.toolchain import discover_toolchain, ensure_jars_installed


def _require_license(client: LicenseClient, check_online: bool = True) -> None:
    if not client.state.valid:
        print(f"[LICENCE REQUISE] Machine HWID : {client.hwid}")
        print("Activez votre clé : python3 cli.py activate --key VOTRE_CLE")
        sys.exit(2)
    if check_online:
        ok, msg = client.check_session_remote()
        if not ok:
            print(f"[LICENCE BLOQUÉE] {msg}")
            sys.exit(2)


def main() -> int:
    parser = argparse.ArgumentParser(
        prog="autopro-studio",
        description=f"AutoPro Cockpit Studio v{__version__} — Traduction & Flash Sécurisé",
    )
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("hwid", help="Afficher le HWID unique de cette machine")
    sub.add_parser("status", help="Afficher l'état de la licence et de la chaîne d'outils")

    p_act = sub.add_parser("activate", help="Activer une licence distante AutoPro DZ")
    p_act.add_argument("--key", required=True, help="Clé d'activation ou Pass Démo")
    p_act.add_argument("--name", default="", help="Nom du client / atelier")

    sub.add_parser("logout", help="Déconnecter cette licence")

    p_tools = sub.add_parser("tools", help="Vérifier ou télécharger apktool / uber-apk-signer")
    p_tools.add_argument("--install-jars", action="store_true", help="Télécharger les JARs manquants")

    p_diag = sub.add_parser("diag", help="Diagnostic lecture seule d'un poste Android (ADB)")
    p_diag.add_argument("--host", default="192.168.43.100:5555", help="IP:PORT ou ID USB ADB")

    p_tr = sub.add_parser(
        "translate-apk",
        help="Traduire, recompiler, aligner et signer un APK (fichier local ou extrait)",
    )
    p_tr.add_argument("--apk", required=True, help="Chemin vers l'APK source")
    p_tr.add_argument("--out", default=str(CONFIG_DIR / "workspace"), help="Dossier de sortie")
    p_tr.add_argument("--lang", default="fr", choices=["fr", "en", "ar"], help="Langue cible")
    p_tr.add_argument("--qwen", action="store_true", help="Activer Qwen local (Ollama)")
    p_tr.add_argument("--qwen-model", default="qwen2.5:3b")
    p_tr.add_argument("--cloud-ai", action="store_true", help="Compléter via Cloud IA AutoPro")
    p_tr.add_argument("--usb-kit", default="", help="Exporter un kit clé USB prêt à vendre dans ce dossier")

    p_pull = sub.add_parser(
        "pull-translate",
        help="Extraire + sauvegarder + traduire + réinjecter un package depuis le poste ADB",
    )
    p_pull.add_argument("--host", default="192.168.43.100:5555")
    p_pull.add_argument("--package", required=True, help="Ex: com.ecarx.launcher")
    p_pull.add_argument("--lang", default="fr", choices=["fr", "en", "ar"])
    p_pull.add_argument("--qwen", action="store_true")
    p_pull.add_argument("--cloud-ai", action="store_true")
    p_pull.add_argument("--install", action="store_true", help="Réinjecter après confirmation sécurité")

    p_rb = sub.add_parser("rollback", help="Restaurer l'APK original sauvegardé")
    p_rb.add_argument("--host", default="192.168.43.100:5555")
    p_rb.add_argument("--backup", required=True, help="Chemin vers original_backup.apk")
    p_rb.add_argument("--package", default="")

    args = parser.parse_args()
    client = LicenseClient()

    if args.cmd == "hwid":
        print(client.hwid)
        return 0

    if args.cmd == "activate":
        ok, msg = client.activate(args.key, args.name)
        print(("[OK] " if ok else "[ERREUR] ") + msg)
        if ok:
            print(f"HWID : {client.hwid} | Titulaire : {client.state.client_name} | Palier : {client.state.tier_label}")
            return 0
        return 1

    if args.cmd == "logout":
        client.logout()
        print("[OK] Session déconnectée.")
        return 0

    if args.cmd == "status":
        print(f"HWID Machine : {client.hwid}")
        print(f"Licence      : {'ACTIVE' if client.state.valid else 'INACTIVE'} ({client.state.status_message})")
        if client.state.valid:
            print(f"Titulaire    : {client.state.client_name} | {client.state.tier_label} | {client.state.masked_key}")
        tc = discover_toolchain()
        print("Chaîne outils:", json.dumps(tc.summary_dict(), ensure_ascii=False, indent=2))
        return 0

    if args.cmd == "tools":
        tc = ensure_jars_installed(print) if args.install_jars else discover_toolchain()
        print(json.dumps(tc.summary_dict(), ensure_ascii=False, indent=2))
        return 0 if tc.is_ready_offline_apk else 1

    if args.cmd == "diag":
        prof = run_read_only_diagnostic(args.host, logs_dir=CONFIG_DIR / "logs")
        print(prof.raw_report)
        if prof.connected:
            safety = evaluate_safety(prof)
            print("\n=== AUDIT ANTI-BRICK §3 ===")
            print(f"[{safety.level}] {safety.title}")
            print(safety.explanation)
            for rec in safety.recommendations:
                print(f"  - {rec}")
            return 0
        return 1

    # Protected commercial operations below
    _require_license(client, check_online=True)

    if args.cmd == "translate-apk":
        out_dir = Path(args.out)
        res = run_apk_pipeline(
            input_apk=Path(args.apk),
            output_dir=out_dir,
            target_lang=args.lang,
            use_qwen=args.qwen,
            qwen_model=args.qwen_model,
            use_cloud_ai=args.cloud_ai,
            api_base=client.api_base,
            bearer_token=client.state.token,
            log_cb=print,
        )
        if not res.success or not res.output_signed_apk:
            print("[ERREUR]", " | ".join(res.errors))
            return 1
        print(f"[CONFORME] APK signé : {res.output_signed_apk}")
        if args.usb_kit:
            kit = export_usb_commercial_kit(
                res.output_signed_apk,
                Path(args.usb_kit),
                backup_apk=out_dir / f"{Path(args.apk).stem}_original_backup.apk",
            )
            print(f"[KIT USB PRÊT] {kit}")
        return 0

    if args.cmd == "pull-translate":
        prof = run_read_only_diagnostic(args.host, logs_dir=CONFIG_DIR / "logs")
        if not prof.connected:
            print(prof.raw_report)
            return 1
        match = [item for item in prof.cockpit_packages if item[1] == args.package]
        if not match:
            print(f"[ERREUR] Package {args.package} introuvable dans pm list packages.")
            return 1
        remote_path = match[0][0]
        safety = evaluate_safety(prof, remote_path)
        print(f"[{safety.level}] {safety.title}\n{safety.explanation}")
        if not safety.allow_adb_install and args.install:
            print("[BLOQUÉ] Opération d'écriture interdite par la sécurité Anti-Brick §3.")
            return 1

        pkg_out = CONFIG_DIR / "workspace" / args.package
        backup_apk, _ = pull_with_backup(
            args.host, remote_path, args.package, CONFIG_DIR / "backup"
        )
        fws = pull_frameworks(args.host, prof.frameworks, pkg_out / "frameworks")
        res = run_apk_pipeline(
            input_apk=backup_apk,
            output_dir=pkg_out,
            target_lang=args.lang,
            frameworks=fws,
            use_qwen=args.qwen,
            use_cloud_ai=args.cloud_ai,
            api_base=client.api_base,
            bearer_token=client.state.token,
            log_cb=print,
        )
        if not res.success or not res.output_signed_apk:
            print("[ERREUR]", " | ".join(res.errors))
            return 1

        if args.install:
            ans = input(f"Confirmer l'installation ADB de {res.output_signed_apk.name} sur {prof.host} ? (oui/non) : ")
            if ans.strip().lower() in ("oui", "o", "yes", "y"):
                ok_i, msg_i = safe_install_apk(prof.host, res.output_signed_apk, backup_apk=backup_apk)
                print(msg_i)
                return 0 if ok_i else 1
        return 0

    if args.cmd == "rollback":
        ok_r, msg_r = rollback_apk(args.host, Path(args.backup), package_name=args.package)
        print(msg_r)
        return 0 if ok_r else 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
