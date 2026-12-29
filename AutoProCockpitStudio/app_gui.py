#!/usr/bin/env python3
"""AutoPro Cockpit Studio — Interface Commerciale Windows & Linux (Tkinter Dark UI)."""

from __future__ import annotations

import json
import os
import queue
import threading
import time
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk
from typing import Optional

from core import __app_name__, __support_contact__, __version__
from core.adb_guard import (
    DeviceProfile,
    evaluate_safety,
    list_connected_devices,
    pull_frameworks,
    pull_with_backup,
    rollback_apk,
    run_read_only_diagnostic,
    safe_install_apk,
)
from core.apk_pipeline import ApkPipelineResult, export_usb_commercial_kit, run_apk_pipeline
from core.ipc_coolray import (
    KNOWN_CLUSTER_SW,
    PACK_CATALOG,
    execute_flash,
    find_repo_root,
    list_j2534_adapters,
    probe_cluster,
    resolve_default_packs_dir,
    scan_packs,
)
from core.license_client import CONFIG_DIR, LicenseClient
from core.toolchain import discover_toolchain, ensure_jars_installed

BG_ROOT = "#090D16"
BG_CARD = "#111827"
BG_INPUT = "#1E293B"
FG_TEXT = "#F8FAFC"
FG_MUTED = "#94A3B8"
ACCENT_CYAN = "#22D3EE"
ACCENT_AMBER = "#F59E0B"
ACCENT_GREEN = "#10B981"
ACCENT_RED = "#EF4444"


class AutoProStudioApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title(f"{__app_name__} v{__version__} · Licence Commerciale")
        self.root.geometry("1120x740")
        self.root.minsize(960, 640)
        self.root.configure(bg=BG_ROOT)

        self.client = LicenseClient()
        self.log_queue: queue.Queue[str] = queue.Queue()
        self.current_profile: Optional[DeviceProfile] = None
        self.last_pipeline: Optional[ApkPipelineResult] = None
        self.last_backup_apk: Optional[Path] = None

        # État module Coolray SX11 IPC
        self.ipc_scripts_dir: Path = find_repo_root()
        self.ipc_packs_dir: Path = resolve_default_packs_dir()
        self.ipc_packs_state: dict = {}
        self.ipc_selected_pack = tk.StringVar(value="DZAIR-RU")
        self.ipc_adapter = tk.StringVar(value="")
        self.ipc_sw_status: str = "not_connected"  # compatible | incompatible | not_connected
        self.ipc_sw_id: str = ""
        self.ipc_busy: bool = False
        self.ipc_chk_ign = tk.BooleanVar(value=False)
        self.ipc_chk_charger = tk.BooleanVar(value=False)
        self.ipc_chk_apps = tk.BooleanVar(value=False)
        self.ipc_confirm_black = tk.StringVar(value="")
        self.ipc_black_open = tk.BooleanVar(value=False)
        self.ipc_pack_frames: dict[str, tk.Frame] = {}
        self.ipc_pack_status_labels: dict[str, tk.Label] = {}

        self._setup_styles()
        self._build_header()
        self.body_frame = tk.Frame(self.root, bg=BG_ROOT)
        self.body_frame.pack(fill="both", expand=True, padx=14, pady=(0, 14))

        self._render_current_screen()
        self._poll_logs()
        self._start_heartbeat_loop()

    def _setup_styles(self) -> None:
        style = ttk.Style()
        try:
            style.theme_use("clam")
        except Exception:
            pass
        style.configure("TNotebook", background=BG_ROOT, borderwidth=0)
        style.configure(
            "TNotebook.Tab",
            background=BG_INPUT,
            foreground=FG_MUTED,
            padding=(14, 8),
            font=("Segoe UI", 10, "bold"),
        )
        style.map(
            "TNotebook.Tab",
            background=[("selected", BG_CARD)],
            foreground=[("selected", ACCENT_CYAN)],
        )

    def _build_header(self) -> None:
        hdr = tk.Frame(self.root, bg=BG_CARD, highlightbackground="#1F2937", highlightthickness=1)
        hdr.pack(fill="x", padx=14, pady=12)

        left = tk.Frame(hdr, bg=BG_CARD)
        left.pack(side="left", padx=14, pady=10)
        tk.Label(
            left,
            text=f"{__app_name__}  v{__version__}",
            bg=BG_CARD,
            fg=FG_TEXT,
            font=("Segoe UI", 14, "bold"),
        ).pack(anchor="w")
        tk.Label(
            left,
            text=f"Traduction Cockpit Android (FR / EN / AR) · Anti-Brick §3 · {__support_contact__}",
            bg=BG_CARD,
            fg=FG_MUTED,
            font=("Segoe UI", 9),
        ).pack(anchor="w")

        right = tk.Frame(hdr, bg=BG_CARD)
        right.pack(side="right", padx=14, pady=10)

        self.lbl_lic_badge = tk.Label(
            right,
            text="",
            bg=BG_INPUT,
            fg=ACCENT_AMBER,
            font=("Segoe UI", 9, "bold"),
            padx=10,
            pady=5,
        )
        self.lbl_lic_badge.pack(side="left", padx=(0, 8))

        tk.Button(
            right,
            text=f"HWID: {self.client.hwid}",
            command=self._copy_hwid,
            bg=BG_INPUT,
            fg=ACCENT_CYAN,
            relief="flat",
            font=("Consolas", 9, "bold"),
            padx=10,
            pady=5,
            cursor="hand2",
        ).pack(side="left", padx=(0, 8))

        self.btn_logout = tk.Button(
            right,
            text="Déconnecter",
            command=self._logout,
            bg="#374151",
            fg=FG_TEXT,
            relief="flat",
            font=("Segoe UI", 9, "bold"),
            padx=10,
            pady=5,
            cursor="hand2",
        )
        self.btn_logout.pack(side="left")

    def _refresh_header_badge(self) -> None:
        st = self.client.state
        if st.valid:
            self.lbl_lic_badge.config(
                text=f"ACTIF · {st.client_name} ({st.masked_key})",
                fg=ACCENT_GREEN,
            )
            self.btn_logout.pack(side="left")
        else:
            self.lbl_lic_badge.config(text="VERROUILLÉ · Licence requise", fg=ACCENT_AMBER)
            self.btn_logout.pack_forget()

    def _copy_hwid(self) -> None:
        self.root.clipboard_clear()
        self.root.clipboard_append(self.client.hwid)
        messagebox.showinfo("HWID copié", f"Identifiant machine copié :\n{self.client.hwid}")

    def _render_current_screen(self) -> None:
        for w in self.body_frame.winfo_children():
            w.destroy()
        self._refresh_header_badge()
        if not self.client.state.valid:
            self._build_license_gate()
        else:
            self._build_workspace_tabs()

    def _build_license_gate(self) -> None:
        card = tk.Frame(
            self.body_frame,
            bg=BG_CARD,
            highlightbackground="#334155",
            highlightthickness=1,
            padx=32,
            pady=28,
        )
        card.place(relx=0.5, rely=0.5, anchor="center", width=560)

        tk.Label(
            card,
            text="Activation Licence Distante AutoPro DZ",
            bg=BG_CARD,
            fg=FG_TEXT,
            font=("Segoe UI", 16, "bold"),
        ).pack(anchor="w")
        tk.Label(
            card,
            text=(
                "Ce logiciel professionnel est lié de manière unique à l'empreinte matérielle (HWID) "
                "de votre PC ou téléphone. Chaque clé est contrôlée à distance via votre espace AutoPro."
            ),
            bg=BG_CARD,
            fg=FG_MUTED,
            wraplength=490,
            justify="left",
            font=("Segoe UI", 10),
        ).pack(anchor="w", pady=(6, 16))

        tk.Label(card, text="Empreinte HWID de cette machine :", bg=BG_CARD, fg=ACCENT_CYAN, font=("Segoe UI", 9, "bold")).pack(anchor="w")
        hwid_row = tk.Frame(card, bg=BG_INPUT, padx=10, pady=8)
        hwid_row.pack(fill="x", pady=(4, 14))
        tk.Label(hwid_row, text=self.client.hwid, bg=BG_INPUT, fg=FG_TEXT, font=("Consolas", 11, "bold")).pack(side="left")
        tk.Button(hwid_row, text="Copier", command=self._copy_hwid, bg=ACCENT_CYAN, fg="#081018", relief="flat", font=("Segoe UI", 9, "bold"), padx=10).pack(side="right")

        tk.Label(card, text="Nom client / Atelier (optionnel) :", bg=BG_CARD, fg=FG_TEXT, font=("Segoe UI", 9, "bold")).pack(anchor="w")
        self.ent_client = tk.Entry(card, bg=BG_INPUT, fg=FG_TEXT, insertbackground=FG_TEXT, relief="flat", font=("Segoe UI", 11))
        self.ent_client.pack(fill="x", ipady=6, pady=(4, 12))

        tk.Label(card, text="Clé d'activation AutoPro (ou Pass Démo) :", bg=BG_CARD, fg=FG_TEXT, font=("Segoe UI", 9, "bold")).pack(anchor="w")
        self.ent_key = tk.Entry(card, bg=BG_INPUT, fg=ACCENT_CYAN, insertbackground=FG_TEXT, relief="flat", font=("Consolas", 12, "bold"))
        self.ent_key.pack(fill="x", ipady=8, pady=(4, 12))

        self.lbl_gate_status = tk.Label(card, text=self.client.state.status_message, bg=BG_CARD, fg=ACCENT_AMBER, wraplength=490, justify="left", font=("Segoe UI", 9, "bold"))
        self.lbl_gate_status.pack(anchor="w", pady=(0, 12))

        self.btn_activate = tk.Button(
            card,
            text="Activer maintenant (Serveur AutoPro)",
            command=self._do_activate,
            bg=ACCENT_CYAN,
            fg="#081018",
            relief="flat",
            font=("Segoe UI", 11, "bold"),
            pady=10,
            cursor="hand2",
        )
        self.btn_activate.pack(fill="x")

    def _do_activate(self) -> None:
        key = self.ent_key.get().strip()
        name = self.ent_client.get().strip()
        self.btn_activate.config(state="disabled", text="Vérification serveur en cours...")
        self.lbl_gate_status.config(text="Connexion au serveur de licences AutoPro...", fg=ACCENT_CYAN)

        def worker() -> None:
            ok, msg = self.client.activate(key, name)
            self.root.after(0, lambda: self._on_activate_done(ok, msg))

        threading.Thread(target=worker, daemon=True).start()

    def _on_activate_done(self, ok: bool, msg: str) -> None:
        if not self.btn_activate.winfo_exists():
            return
        self.btn_activate.config(state="normal", text="Activer maintenant (Serveur AutoPro)")
        if ok:
            messagebox.showinfo("Activation réussie", msg)
            self._render_current_screen()
        else:
            self.lbl_gate_status.config(text=msg, fg=ACCENT_RED)

    def _logout(self) -> None:
        self.client.logout()
        self._render_current_screen()

    def _build_workspace_tabs(self) -> None:
        self.nb = ttk.Notebook(self.body_frame)
        self.nb.pack(fill="both", expand=True)

        self.tab_diag = tk.Frame(self.nb, bg=BG_CARD)
        self.tab_studio = tk.Frame(self.nb, bg=BG_CARD)
        self.tab_usb = tk.Frame(self.nb, bg=BG_CARD)
        self.tab_tools = tk.Frame(self.nb, bg=BG_CARD)
        self.tab_coolray_ipc = tk.Frame(self.nb, bg=BG_CARD)

        self.nb.add(self.tab_diag, text="1. Diagnostic & Anti-Brick")
        self.nb.add(self.tab_studio, text="2. Traduction & APK Studio")
        self.nb.add(self.tab_usb, text="3. Injection & Kit Clé USB")
        self.nb.add(self.tab_tools, text="4. Outils & Conformité")
        self.nb.add(self.tab_coolray_ipc, text="5. Coolray SX11 IPC")

        self._build_tab_diag()
        self._build_tab_studio()
        self._build_tab_usb()
        self._build_tab_tools()
        self._build_tab_coolray_ipc()

        # Bottom persistent console log
        log_wrap = tk.Frame(self.body_frame, bg=BG_CARD, highlightbackground="#1F2937", highlightthickness=1)
        log_wrap.pack(fill="x", pady=(10, 0))
        tk.Label(log_wrap, text="Journal d'exécution & Contrôle de conformité", bg=BG_CARD, fg=FG_MUTED, font=("Segoe UI", 8, "bold")).pack(anchor="w", padx=10, pady=(6, 2))
        self.txt_console = tk.Text(log_wrap, height=7, bg="#05080F", fg="#A7F3D0", font=("Consolas", 9), relief="flat", state="disabled")
        self.txt_console.pack(fill="x", padx=10, pady=(0, 8))

    def _log(self, msg: str) -> None:
        self.log_queue.put(f"[{time.strftime('%H:%M:%S')}] {msg}")

    def _poll_logs(self) -> None:
        try:
            while True:
                line = self.log_queue.get_nowait()
                if hasattr(self, "txt_console") and self.txt_console.winfo_exists():
                    self.txt_console.config(state="normal")
                    self.txt_console.insert("end", line + "\n")
                    self.txt_console.see("end")
                    self.txt_console.config(state="disabled")
        except queue.Empty:
            pass
        self.root.after(150, self._poll_logs)

    def _start_heartbeat_loop(self) -> None:
        def loop() -> None:
            while True:
                time.sleep(60)
                if self.client.state.valid:
                    ok, msg = self.client.check_session_remote()
                    if not ok:
                        self.root.after(0, lambda m=msg: self._on_kill_switch(m))

        threading.Thread(target=loop, daemon=True).start()

    def _on_kill_switch(self, reason: str) -> None:
        messagebox.showwarning("Licence suspendue ou expirée", reason)
        self._render_current_screen()

    # ---------------- TAB 1: DIAGNOSTIC ----------------
    def _build_tab_diag(self) -> None:
        top = tk.Frame(self.tab_diag, bg=BG_CARD)
        top.pack(fill="x", padx=16, pady=12)

        tk.Label(top, text="Cible ADB (IP:PORT Wi-Fi ou ID USB) :", bg=BG_CARD, fg=FG_TEXT, font=("Segoe UI", 10, "bold")).pack(side="left")
        self.var_adb_host = tk.StringVar(value="192.168.43.100:5555")
        tk.Entry(top, textvariable=self.var_adb_host, bg=BG_INPUT, fg=ACCENT_CYAN, relief="flat", font=("Consolas", 11, "bold"), width=24).pack(side="left", padx=10, ipady=4)

        tk.Button(top, text="Détecter USB", command=self._scan_adb_usb, bg=BG_INPUT, fg=FG_TEXT, relief="flat", font=("Segoe UI", 9, "bold"), padx=10, pady=6).pack(side="left", padx=4)
        tk.Button(top, text="Lancer Diagnostic Lecture Seule (labo_diag)", command=self._run_diag, bg=ACCENT_CYAN, fg="#081018", relief="flat", font=("Segoe UI", 10, "bold"), padx=14, pady=6).pack(side="left", padx=6)

        self.lbl_safety_banner = tk.Label(
            self.tab_diag,
            text="Aucune unité analysée. En l'absence de poste physique, utilisez directement l'onglet 2 en mode Fichier APK Local.",
            bg=BG_INPUT,
            fg=FG_MUTED,
            anchor="w",
            justify="left",
            wraplength=980,
            padx=12,
            pady=8,
            font=("Segoe UI", 9, "bold"),
        )
        self.lbl_safety_banner.pack(fill="x", padx=16, pady=(0, 8))

        mid = tk.Frame(self.tab_diag, bg=BG_CARD)
        mid.pack(fill="both", expand=True, padx=16, pady=(0, 12))

        left_box = tk.Frame(mid, bg=BG_CARD)
        left_box.pack(side="left", fill="both", expand=True, padx=(0, 8))
        tk.Label(left_box, text="Rapport matériel & partitions (lecture seule)", bg=BG_CARD, fg=FG_MUTED, font=("Segoe UI", 9, "bold")).pack(anchor="w")
        self.txt_diag = tk.Text(left_box, bg="#05080F", fg=FG_TEXT, font=("Consolas", 9), relief="flat")
        self.txt_diag.pack(fill="both", expand=True, pady=(4, 0))

        right_box = tk.Frame(mid, bg=BG_CARD, width=330)
        right_box.pack(side="right", fill="y")
        tk.Label(right_box, text="Applications Cockpit détectées", bg=BG_CARD, fg=FG_MUTED, font=("Segoe UI", 9, "bold")).pack(anchor="w")
        self.list_pkgs = tk.Listbox(right_box, bg="#05080F", fg=ACCENT_AMBER, font=("Consolas", 9), relief="flat", width=44)
        self.list_pkgs.pack(fill="both", expand=True, pady=(4, 8))
        tk.Button(right_box, text="Extraire & Sauvegarder APK sélectionné", command=self._pull_selected_apk, bg=ACCENT_AMBER, fg="#081018", relief="flat", font=("Segoe UI", 9, "bold"), pady=8).pack(fill="x")

    def _scan_adb_usb(self) -> None:
        devs = list_connected_devices()
        if not devs:
            messagebox.showinfo("ADB USB", "Aucun appareil ADB USB/Wi-Fi détecté pour le moment.")
            return
        self.var_adb_host.set(devs[0][0])
        self._log(f"Appareils ADB détectés : {devs}")

    def _run_diag(self) -> None:
        host = self.var_adb_host.get().strip()
        self._log(f"Lancement diagnostic lecture seule sur {host}...")

        def worker() -> None:
            prof = run_read_only_diagnostic(host, logs_dir=CONFIG_DIR / "logs")
            self.root.after(0, lambda: self._on_diag_done(prof))

        threading.Thread(target=worker, daemon=True).start()

    def _on_diag_done(self, prof: DeviceProfile) -> None:
        self.current_profile = prof
        self.txt_diag.delete("1.0", "end")
        self.txt_diag.insert("1.0", prof.raw_report)
        self.list_pkgs.delete(0, "end")
        for apk_p, pkg in prof.cockpit_packages:
            self.list_pkgs.insert("end", f"{pkg}  [{apk_p}]")

        if prof.connected:
            safety = evaluate_safety(prof)
            color = ACCENT_RED if not safety.allow_adb_install else (ACCENT_AMBER if safety.requires_explicit_confirm else ACCENT_GREEN)
            self.lbl_safety_banner.config(text=f"{safety.title} — {safety.explanation}", fg=color)
            self._log(f"Diagnostic terminé : {safety.level}")
        else:
            self.lbl_safety_banner.config(text=prof.raw_report, fg=ACCENT_RED)

    def _pull_selected_apk(self) -> None:
        if not self.current_profile or not self.current_profile.connected:
            messagebox.showwarning("Diagnostic requis", "Lancez d'abord le diagnostic ADB.")
            return
        sel = self.list_pkgs.curselection()
        if not sel:
            messagebox.showwarning("Sélection requise", "Sélectionnez un package dans la liste.")
            return
        apk_remote, pkg = self.current_profile.cockpit_packages[sel[0]]
        safety = evaluate_safety(self.current_profile, apk_remote)
        if not safety.allow_adb_install:
            messagebox.showerror("Sécurité Anti-Brick", f"{safety.title}\n\n{safety.explanation}")
            return

        self._log(f"Extraction + sauvegarde SHA-256 de {pkg} ({apk_remote})...")

        def worker() -> None:
            try:
                backup_apk, _ = pull_with_backup(
                    self.current_profile.host, apk_remote, pkg, CONFIG_DIR / "backup"
                )
                pull_frameworks(
                    self.current_profile.host,
                    self.current_profile.frameworks,
                    CONFIG_DIR / "workspace" / pkg / "frameworks",
                )
                self.root.after(0, lambda: self._on_pull_done(pkg, backup_apk))
            except Exception as exc:
                self.root.after(0, lambda e=str(exc): messagebox.showerror("Erreur extraction", e))

        threading.Thread(target=worker, daemon=True).start()

    def _on_pull_done(self, pkg: str, backup_apk: Path) -> None:
        self.last_backup_apk = backup_apk
        self.var_apk_path.set(str(backup_apk))
        self.var_pkg_name.set(pkg)
        self._log(f"[OK] Sauvegarde protégée : {backup_apk}")
        messagebox.showinfo("Sauvegarde prête", f"APK extrait et sauvegardé :\n{backup_apk}\n\nPassez à l'onglet Traduction & APK Studio.")
        self.nb.select(self.tab_studio)

    # ---------------- TAB 2: TRANSLATE & APK STUDIO ----------------
    def _build_tab_studio(self) -> None:
        frm = tk.Frame(self.tab_studio, bg=BG_CARD)
        frm.pack(fill="both", expand=True, padx=16, pady=14)

        tk.Label(frm, text="Mode Sans Voiture OU Poste Connecté : traduisez et compilez un APK Android prêt à vendre ou injecter.", bg=BG_CARD, fg=ACCENT_CYAN, font=("Segoe UI", 10, "bold")).pack(anchor="w", pady=(0, 12))

        row1 = tk.Frame(frm, bg=BG_CARD)
        row1.pack(fill="x", pady=4)
        tk.Label(row1, text="Fichier APK source :", bg=BG_CARD, fg=FG_TEXT, width=20, anchor="w", font=("Segoe UI", 9, "bold")).pack(side="left")
        self.var_apk_path = tk.StringVar()
        tk.Entry(row1, textvariable=self.var_apk_path, bg=BG_INPUT, fg=FG_TEXT, relief="flat", font=("Consolas", 10)).pack(side="left", fill="x", expand=True, ipady=5, padx=6)
        tk.Button(row1, text="Parcourir .apk...", command=self._choose_apk, bg=ACCENT_AMBER, fg="#081018", relief="flat", font=("Segoe UI", 9, "bold"), padx=12, pady=5).pack(side="left")

        row2 = tk.Frame(frm, bg=BG_CARD)
        row2.pack(fill="x", pady=6)
        tk.Label(row2, text="Dossier de sortie :", bg=BG_CARD, fg=FG_TEXT, width=20, anchor="w", font=("Segoe UI", 9, "bold")).pack(side="left")
        self.var_out_dir = tk.StringVar(value=str(CONFIG_DIR / "builds"))
        tk.Entry(row2, textvariable=self.var_out_dir, bg=BG_INPUT, fg=FG_TEXT, relief="flat", font=("Consolas", 10)).pack(side="left", fill="x", expand=True, ipady=5, padx=6)
        tk.Button(row2, text="Choisir dossier...", command=self._choose_outdir, bg=BG_INPUT, fg=FG_TEXT, relief="flat", font=("Segoe UI", 9, "bold"), padx=12, pady=5).pack(side="left")

        opts = tk.Frame(frm, bg=BG_INPUT, padx=12, pady=12)
        opts.pack(fill="x", pady=12)

        tk.Label(opts, text="Langue cible :", bg=BG_INPUT, fg=FG_TEXT, font=("Segoe UI", 9, "bold")).grid(row=0, column=0, sticky="w")
        self.var_lang = tk.StringVar(value="fr")
        ttk.Combobox(opts, textvariable=self.var_lang, values=["fr", "en", "ar"], state="readonly", width=8).grid(row=0, column=1, padx=(8, 24), sticky="w")

        self.var_use_qwen = tk.BooleanVar(value=False)
        tk.Checkbutton(opts, text="Qwen local (Ollama 127.0.0.1:11434)", variable=self.var_use_qwen, bg=BG_INPUT, fg=FG_TEXT, selectcolor=BG_CARD, activebackground=BG_INPUT).grid(row=0, column=2, sticky="w", padx=12)

        self.var_use_cloud = tk.BooleanVar(value=True)
        tk.Checkbutton(opts, text="Complément Cloud IA AutoPro (chaînes restantes)", variable=self.var_use_cloud, bg=BG_INPUT, fg=ACCENT_CYAN, selectcolor=BG_CARD, activebackground=BG_INPUT).grid(row=0, column=3, sticky="w", padx=12)

        tk.Label(opts, text="Moteur hors-ligne inclus : 1 427 Master + 60 Coolray · Contrôle Regex §10 (PH/ESC/TAG) automatique.", bg=BG_INPUT, fg=ACCENT_GREEN, font=("Segoe UI", 9)).grid(row=1, column=0, columnspan=4, sticky="w", pady=(8, 0))

        self.btn_compile_apk = tk.Button(
            frm,
            text="Traduire + Recompiler + Aligner + Signer APK (Conforme Anti-Brick)",
            command=self._run_apk_build,
            bg=ACCENT_GREEN,
            fg="#051B11",
            relief="flat",
            font=("Segoe UI", 11, "bold"),
            pady=12,
            cursor="hand2",
        )
        self.btn_compile_apk.pack(fill="x", pady=6)

        self.lbl_build_result = tk.Label(frm, text="En attente d'un APK source...", bg=BG_INPUT, fg=FG_MUTED, anchor="w", justify="left", wraplength=980, padx=12, pady=12, font=("Consolas", 9))
        self.lbl_build_result.pack(fill="both", expand=True, pady=(8, 0))

    def _choose_apk(self) -> None:
        p = filedialog.askopenfilename(title="Sélectionner un fichier APK", filetypes=[("Android APK", "*.apk")])
        if p:
            self.var_apk_path.set(p)

    def _choose_outdir(self) -> None:
        p = filedialog.askdirectory(title="Choisir le dossier de sortie")
        if p:
            self.var_out_dir.set(p)

    def _run_apk_build(self) -> None:
        apk_str = self.var_apk_path.get().strip()
        if not apk_str or not Path(apk_str).exists():
            messagebox.showwarning("APK manquant", "Sélectionnez un fichier .apk valide.")
            return
        self.btn_compile_apk.config(state="disabled", text="Compilation APK en cours (apktool + regex + signature)...")
        out_dir = Path(self.var_out_dir.get().strip() or (CONFIG_DIR / "builds"))

        def worker() -> None:
            res = run_apk_pipeline(
                input_apk=Path(apk_str),
                output_dir=out_dir,
                target_lang=self.var_lang.get(),
                use_qwen=self.var_use_qwen.get(),
                use_cloud_ai=self.var_use_cloud.get(),
                api_base=self.client.api_base,
                bearer_token=self.client.state.token,
                log_cb=self._log,
            )
            self.root.after(0, lambda: self._on_apk_build_done(res))

        threading.Thread(target=worker, daemon=True).start()

    def _on_apk_build_done(self, res: ApkPipelineResult) -> None:
        self.btn_compile_apk.config(state="normal", text="Traduire + Recompiler + Aligner + Signer APK (Conforme Anti-Brick)")
        self.last_pipeline = res
        if res.success and res.output_signed_apk:
            st = res.translation_stats
            summary = (
                f"STATUT : CONFORME & SIGNÉ\n"
                f"APK Sortie : {res.output_signed_apk}\n"
                f"SHA-256    : {res.output_sha256}\n"
                f"Zipalign   : {'OK' if res.verified_zipalign else 'N/A'} | Signature : {'OK' if res.verified_signature else 'ÉCHEC'}\n"
                f"Traduction : Dico={st.translated_dict if st else 0} | Qwen={st.translated_qwen if st else 0} | Cloud={st.translated_cloud if st else 0} | Rejets Regex={st.rejected_regex if st else 0}\n"
                f"Rapport    : {res.conformity_report_path}"
            )
            self.lbl_build_result.config(text=summary, fg=ACCENT_GREEN)
            self.var_signed_apk.set(str(res.output_signed_apk))
            messagebox.showinfo("Compilation APK réussie", f"APK traduit et signé prêt :\n{res.output_signed_apk}")
        else:
            err_txt = "STATUT : ÉCHEC\n" + "\n".join(res.errors)
            self.lbl_build_result.config(text=err_txt, fg=ACCENT_RED)
            messagebox.showerror("Erreur Pipeline APK", "\n".join(res.errors))

    # ---------------- TAB 3: INJECTION & USB KIT ----------------
    def _build_tab_usb(self) -> None:
        frm = tk.Frame(self.tab_usb, bg=BG_CARD)
        frm.pack(fill="both", expand=True, padx=16, pady=14)

        r1 = tk.Frame(frm, bg=BG_CARD)
        r1.pack(fill="x", pady=5)
        tk.Label(r1, text="APK traduit & signé :", bg=BG_CARD, fg=FG_TEXT, width=20, anchor="w", font=("Segoe UI", 9, "bold")).pack(side="left")
        self.var_signed_apk = tk.StringVar()
        tk.Entry(r1, textvariable=self.var_signed_apk, bg=BG_INPUT, fg=ACCENT_GREEN, relief="flat", font=("Consolas", 10)).pack(side="left", fill="x", expand=True, ipady=5, padx=6)
        tk.Button(r1, text="Parcourir...", command=lambda: self.var_signed_apk.set(filedialog.askopenfilename(filetypes=[("APK", "*.apk")]) or self.var_signed_apk.get()), bg=BG_INPUT, fg=FG_TEXT, relief="flat", padx=10, pady=5).pack(side="left")

        r2 = tk.Frame(frm, bg=BG_CARD)
        r2.pack(fill="x", pady=5)
        tk.Label(r2, text="Package cible (optionnel) :", bg=BG_CARD, fg=FG_TEXT, width=20, anchor="w", font=("Segoe UI", 9, "bold")).pack(side="left")
        self.var_pkg_name = tk.StringVar(value="com.ecarx.launcher")
        tk.Entry(r2, textvariable=self.var_pkg_name, bg=BG_INPUT, fg=FG_TEXT, relief="flat", font=("Consolas", 10)).pack(side="left", fill="x", expand=True, ipady=5, padx=6)

        btns = tk.Frame(frm, bg=BG_CARD)
        btns.pack(fill="x", pady=16)

        tk.Button(
            btns,
            text="1. Exporter Kit Clé USB Vente (APK + .bat + Sauvegarde)",
            command=self._export_usb_kit,
            bg=ACCENT_AMBER,
            fg="#081018",
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            padx=16,
            pady=12,
            cursor="hand2",
        ).pack(side="left", fill="x", expand=True, padx=(0, 8))

        tk.Button(
            btns,
            text="2. Injecter sur poste ADB connecté",
            command=self._install_adb_now,
            bg=ACCENT_CYAN,
            fg="#081018",
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            padx=16,
            pady=12,
            cursor="hand2",
        ).pack(side="left", fill="x", expand=True, padx=4)

        tk.Button(
            btns,
            text="3. Restaurer Original (1-Clic)",
            command=self._rollback_now,
            bg=ACCENT_RED,
            fg=FG_TEXT,
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            padx=16,
            pady=12,
            cursor="hand2",
        ).pack(side="left", fill="x", expand=True, padx=(8, 0))

        info = (
            "MODE VENTE SANS VOITURE (CLÉ USB / PC CLIENT) :\n"
            "• Utilisez 'Exporter Kit Clé USB Vente' pour générer un dossier autonome contenant :\n"
            "  - AutoPro_Cockpit_Translated_Signed.apk (installable directement sur autoradio Android via clé USB ou ADB)\n"
            "  - Installer_ADB_Windows.bat + adb.exe (double-clic depuis n'importe quel PC Windows)\n"
            "  - Restaurer_Original_Windows.bat + original_backup.apk (retour arrière usine garanti)\n"
            "• Conformité §3 : aucune écriture sur MCU, bootloader, modem ni /vendor."
        )
        tk.Label(frm, text=info, bg=BG_INPUT, fg=FG_MUTED, justify="left", anchor="nw", padx=14, pady=14, font=("Segoe UI", 10)).pack(fill="both", expand=True)

    def _export_usb_kit(self) -> None:
        apk_p = Path(self.var_signed_apk.get().strip())
        if not apk_p.exists():
            messagebox.showwarning("APK manquant", "Traduisez d'abord un APK ou sélectionnez un APK signé.")
            return
        dest = filedialog.askdirectory(title="Sélectionner la clé USB ou le dossier d'export")
        if not dest:
            return
        try:
            kit_dir = export_usb_commercial_kit(
                apk_p,
                Path(dest) / f"AutoPro_USB_Kit_{apk_p.stem}",
                backup_apk=self.last_backup_apk,
                package_name=self.var_pkg_name.get().strip() or "com.ecarx.launcher",
                default_host=self.var_adb_host.get().strip() or "192.168.43.100:5555",
            )
            self._log(f"Kit Clé USB exporté : {kit_dir}")
            messagebox.showinfo("Kit Clé USB prêt", f"Dossier prêt à copier/vendre :\n{kit_dir}")
        except Exception as exc:
            messagebox.showerror("Erreur export USB", str(exc))

    def _install_adb_now(self) -> None:
        apk_p = Path(self.var_signed_apk.get().strip())
        if not apk_p.exists():
            messagebox.showwarning("APK manquant", "Sélectionnez un APK signé.")
            return
        host = self.var_adb_host.get().strip()
        if not messagebox.askyesno(
            "Confirmation Anti-Brick §3",
            f"Injecter {apk_p.name} sur {host} via `adb install -r -d` ?\n\n"
            "Aucune partition /system ou MCU ne sera écrasée.",
        ):
            return
        ok, msg = safe_install_apk(host, apk_p, backup_apk=self.last_backup_apk)
        self._log(msg)
        if ok:
            messagebox.showinfo("Succès ADB", msg)
        else:
            messagebox.showwarning("Information ADB", msg)

    def _rollback_now(self) -> None:
        host = self.var_adb_host.get().strip()
        backup = self.last_backup_apk
        if not backup or not backup.exists():
            picked = filedialog.askopenfilename(title="Sélectionner original_backup.apk", filetypes=[("APK", "*.apk")])
            if not picked:
                return
            backup = Path(picked)
        ok, msg = rollback_apk(host, backup, package_name=self.var_pkg_name.get().strip())
        self._log(msg)
        messagebox.showinfo("Restauration", msg)

    # ---------------- TAB 4: TOOLS & CONFORMITY ----------------
    def _build_tab_tools(self) -> None:
        frm = tk.Frame(self.tab_tools, bg=BG_CARD)
        frm.pack(fill="both", expand=True, padx=16, pady=14)

        tk.Button(
            frm,
            text="Télécharger / Réparer automatiquement apktool.jar & uber-apk-signer.jar",
            command=self._install_tools,
            bg=ACCENT_CYAN,
            fg="#081018",
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            padx=14,
            pady=10,
        ).pack(anchor="w", pady=(0, 12))

        self.txt_tools = tk.Text(frm, bg="#05080F", fg=FG_TEXT, font=("Consolas", 10), relief="flat", height=12)
        self.txt_tools.pack(fill="both", expand=True)
        self._refresh_tools_view()

    def _refresh_tools_view(self) -> None:
        tc = discover_toolchain()
        self.txt_tools.delete("1.0", "end")
        self.txt_tools.insert("1.0", "=== ÉTAT DE LA CHAÎNE D'OUTILS ===\n")
        self.txt_tools.insert("end", json.dumps(tc.summary_dict(), indent=2, ensure_ascii=False))
        self.txt_tools.insert("end", f"\n\nDossier de travail : {CONFIG_DIR}")

    def _install_tools(self) -> None:
        def worker() -> None:
            try:
                ensure_jars_installed(self._log)
                self.root.after(0, self._refresh_tools_view)
            except Exception as exc:
                self.root.after(0, lambda e=str(exc): messagebox.showerror("Erreur outils", e))

        threading.Thread(target=worker, daemon=True).start()

    # ---------------- TAB 5: COOLRAY SX11 IPC ----------------
    def _build_tab_coolray_ipc(self) -> None:
        canvas = tk.Canvas(self.tab_coolray_ipc, bg=BG_CARD, highlightthickness=0)
        scrollbar = ttk.Scrollbar(self.tab_coolray_ipc, orient="vertical", command=canvas.yview)
        frm = tk.Frame(canvas, bg=BG_CARD)

        frm.bind("<Configure>", lambda _e: canvas.configure(scrollregion=canvas.bbox("all")))
        win_id = canvas.create_window((0, 0), window=frm, anchor="nw")
        canvas.bind("<Configure>", lambda e: canvas.itemconfigure(win_id, width=e.width))
        canvas.configure(yscrollcommand=scrollbar.set)

        canvas.pack(side="left", fill="both", expand=True)
        scrollbar.pack(side="right", fill="y")

        pad = tk.Frame(frm, bg=BG_CARD, padx=14, pady=10)
        pad.pack(fill="both", expand=True)

        # Header
        hdr = tk.Frame(pad, bg=BG_CARD)
        hdr.pack(fill="x", pady=(0, 8))
        tk.Label(
            hdr,
            text=f"Geely Coolray SX11 — Thèmes Compteur Numérique (GEELY_SX11_A5 · {KNOWN_CLUSTER_SW})",
            bg=BG_CARD,
            fg=FG_TEXT,
            font=("Segoe UI", 12, "bold"),
        ).pack(side="left")
        self.lbl_ipc_sw_badge = tk.Label(
            hdr,
            text="Non connecté",
            bg="#451A03",
            fg=ACCENT_AMBER,
            font=("Segoe UI", 9, "bold"),
            padx=10,
            pady=4,
        )
        self.lbl_ipc_sw_badge.pack(side="right")

        # Folder row
        dir_row = tk.Frame(pad, bg=BG_INPUT, padx=10, pady=7)
        dir_row.pack(fill="x", pady=(0, 6))
        tk.Label(dir_row, text="Dossier packs (.bin + driver.bin) :", bg=BG_INPUT, fg=FG_MUTED, font=("Segoe UI", 9, "bold")).pack(side="left")
        self.var_ipc_dir = tk.StringVar(value=str(self.ipc_packs_dir))
        tk.Entry(dir_row, textvariable=self.var_ipc_dir, bg=BG_CARD, fg=FG_TEXT, relief="flat", font=("Consolas", 9)).pack(side="left", fill="x", expand=True, padx=8, ipady=3)
        tk.Button(dir_row, text="Parcourir...", command=self._ipc_pick_dir, bg="#334155", fg=FG_TEXT, relief="flat", font=("Segoe UI", 8, "bold"), padx=10, pady=4, cursor="hand2").pack(side="left", padx=(0, 6))
        tk.Button(dir_row, text="Actualiser", command=self._ipc_refresh_packs, bg=ACCENT_CYAN, fg="#081018", relief="flat", font=("Segoe UI", 8, "bold"), padx=10, pady=4, cursor="hand2").pack(side="left")

        # J2534 row
        j_row = tk.Frame(pad, bg=BG_INPUT, padx=10, pady=7)
        j_row.pack(fill="x", pady=(0, 8))
        tk.Label(j_row, text="Interface J2534 :", bg=BG_INPUT, fg=FG_MUTED, font=("Segoe UI", 9, "bold")).pack(side="left")
        self.cmb_ipc_j2534 = ttk.Combobox(j_row, textvariable=self.ipc_adapter, width=36, state="normal")
        self.cmb_ipc_j2534.pack(side="left", padx=8)
        self.cmb_ipc_j2534.bind("<<ComboboxSelected>>", lambda _e: self._ipc_update_buttons())
        self.ipc_adapter.trace_add("write", lambda *_a: self._ipc_update_buttons())
        tk.Button(j_row, text="Détecter J2534", command=self._ipc_scan_j2534, bg="#334155", fg=FG_TEXT, relief="flat", font=("Segoe UI", 8, "bold"), padx=10, pady=4, cursor="hand2").pack(side="left", padx=(0, 6))
        self.btn_ipc_probe = tk.Button(
            j_row,
            text=f"Identifier ({KNOWN_CLUSTER_SW})",
            command=self._ipc_probe_cluster,
            bg=ACCENT_CYAN,
            fg="#081018",
            relief="flat",
            font=("Segoe UI", 9, "bold"),
            padx=12,
            pady=4,
            cursor="hand2",
        )
        self.btn_ipc_probe.pack(side="left")

        # 4 Pack cards
        tk.Label(
            pad,
            text="Catalogue des 4 packs (Classique + 3 thèmes · Jour/Nuit · couleur véhicule dans Paramètres du compteur) :",
            bg=BG_CARD,
            fg=FG_MUTED,
            font=("Segoe UI", 9, "bold"),
        ).pack(anchor="w", pady=(2, 4))

        cards_grid = tk.Frame(pad, bg=BG_CARD)
        cards_grid.pack(fill="x", pady=(0, 4))
        for col_idx, pack in enumerate(PACK_CATALOG):
            cards_grid.columnconfigure(col_idx, weight=1, uniform="ipc_pack")
            pid = pack["id"]
            selected = pid == self.ipc_selected_pack.get()
            card = tk.Frame(
                cards_grid,
                bg="#0F172A",
                highlightbackground=pack["accent"] if selected else "#334155",
                highlightthickness=2 if selected else 1,
                padx=10,
                pady=8,
                cursor="hand2",
            )
            card.grid(row=0, column=col_idx, sticky="nsew", padx=(0 if col_idx == 0 else 6, 0))
            self.ipc_pack_frames[pid] = card

            accent_bar = tk.Frame(card, bg=pack["accent"], height=3)
            accent_bar.pack(fill="x", pady=(0, 6))

            title_text = f"{pid} ★" if pack.get("featured") else pid
            lbl_t = tk.Label(card, text=title_text, bg="#0F172A", fg=FG_TEXT, font=("Segoe UI", 10, "bold"), anchor="w")
            lbl_t.pack(fill="x")

            themes_txt = " · ".join(f"{fr} ({ru})" if fr != ru else fr for fr, ru in zip(pack["themes"], pack["themesRu"]))
            lbl_sub = tk.Label(card, text=f"Classique + {themes_txt}", bg="#0F172A", fg=FG_MUTED, font=("Segoe UI", 8), wraplength=210, justify="left", anchor="w")
            lbl_sub.pack(fill="x", pady=(3, 6))

            lbl_st = tk.Label(card, text="Analyse...", bg="#1E293B", fg=ACCENT_AMBER, font=("Segoe UI", 8, "bold"), padx=6, pady=2, anchor="w")
            lbl_st.pack(fill="x")
            self.ipc_pack_status_labels[pid] = lbl_st

            for widget in (card, accent_bar, lbl_t, lbl_sub, lbl_st):
                widget.bind("<Button-1>", lambda _e, p=pid: self._ipc_select_pack(p))

        self.lbl_ipc_sbl = tk.Label(pad, text="Driver SBL (driver.bin) : vérification...", bg=BG_CARD, fg=FG_MUTED, font=("Consolas", 8), anchor="w")
        self.lbl_ipc_sbl.pack(fill="x", pady=(2, 8))

        # Permanent warnings
        warn_box = tk.Frame(pad, bg="#2A1215", highlightbackground="#7F1D1D", highlightthickness=1, padx=10, pady=8)
        warn_box.pack(fill="x", pady=(0, 8))
        tk.Label(
            warn_box,
            text=(
                "AVERTISSEMENTS PERMANENTS :\n"
                "• Aucun firmware d'origine (stock) n'est inclus : retour arrière impossible sans fichier d'usine.\n"
                "• Langues après flash : Français, Anglais, Russe uniquement (PAS d'Arabe).\n"
                "• L'affichage d'ouverture de porte conserve l'image d'usine.\n"
                "• Pack Souqbiza × VCS gratuit (non commercial) — vérifié sur ordinateur, non encore testé sur véhicule réel."
            ),
            bg="#2A1215",
            fg="#FCA5A5",
            justify="left",
            anchor="w",
            font=("Segoe UI", 8, "bold"),
        ).pack(fill="x")

        # Mandatory checklist + Flash action
        chk_box = tk.Frame(pad, bg=BG_INPUT, padx=10, pady=8)
        chk_box.pack(fill="x", pady=(0, 8))
        tk.Label(chk_box, text="Checklist pré-flash obligatoire (3/3 requises) :", bg=BG_INPUT, fg=ACCENT_CYAN, font=("Segoe UI", 9, "bold")).pack(anchor="w", pady=(0, 4))

        for var, txt in (
            (self.ipc_chk_ign, "1. Moteur éteint, contact mis (IGN ON)."),
            (self.ipc_chk_charger, "2. Chargeur de maintien 12 V branché sur la batterie."),
            (self.ipc_chk_apps, "3. Tous les autres logiciels de diagnostic Windows fermés."),
        ):
            tk.Checkbutton(
                chk_box,
                text=txt,
                variable=var,
                command=self._ipc_update_buttons,
                bg=BG_INPUT,
                fg=FG_TEXT,
                selectcolor=BG_CARD,
                activebackground=BG_INPUT,
                activeforeground=FG_TEXT,
                font=("Segoe UI", 9),
            ).pack(anchor="w")

        act_row = tk.Frame(pad, bg=BG_CARD)
        act_row.pack(fill="x", pady=(2, 6))
        self.btn_ipc_flash = tk.Button(
            act_row,
            text="Lancer le flashage du compteur",
            command=lambda: self._ipc_start_flash(recover_black=False),
            bg="#334155",
            fg=FG_MUTED,
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            padx=16,
            pady=9,
            state="disabled",
            cursor="hand2",
        )
        self.btn_ipc_flash.pack(side="left", fill="x", expand=True)

        # Progress & active flash warning
        self.lbl_ipc_danger = tk.Label(
            pad,
            text="",
            bg=BG_CARD,
            fg=ACCENT_RED,
            font=("Segoe UI", 9, "bold"),
            anchor="center",
            pady=2,
        )
        self.lbl_ipc_danger.pack(fill="x")

        prog_row = tk.Frame(pad, bg=BG_CARD)
        prog_row.pack(fill="x", pady=(0, 6))
        self.ipc_progress = ttk.Progressbar(prog_row, mode="determinate", maximum=100)
        self.ipc_progress.pack(fill="x")
        self.lbl_ipc_stage = tk.Label(prog_row, text="En attente — aucune écriture lancée.", bg=BG_CARD, fg=FG_MUTED, font=("Consolas", 8), anchor="w")
        self.lbl_ipc_stage.pack(fill="x", pady=(2, 0))

        # Collapsible Emergency BLACK Mode
        tk.Checkbutton(
            pad,
            text="Afficher la procédure d'urgence : Récupération Écran Noir (Mode BLACK)",
            variable=self.ipc_black_open,
            command=self._ipc_toggle_black_section,
            bg=BG_CARD,
            fg=ACCENT_AMBER,
            selectcolor=BG_INPUT,
            activebackground=BG_CARD,
            activeforeground=ACCENT_AMBER,
            font=("Segoe UI", 9, "bold"),
        ).pack(anchor="w", pady=(4, 2))

        self.ipc_black_frame = tk.Frame(pad, bg="#2B1406", highlightbackground=ACCENT_AMBER, highlightthickness=1, padx=10, pady=8)
        tk.Label(
            self.ipc_black_frame,
            text="Uniquement si le flash a été interrompu et que l'écran reste noir. Ne coupez PAS le contact 12 V et utilisez le même pack.",
            bg="#2B1406",
            fg="#FDE68A",
            font=("Segoe UI", 8, "bold"),
            wraplength=920,
            justify="left",
            anchor="w",
        ).pack(fill="x", pady=(0, 6))
        brow = tk.Frame(self.ipc_black_frame, bg="#2B1406")
        brow.pack(fill="x")
        tk.Label(brow, text="Tapez exactement BLACK :", bg="#2B1406", fg=FG_TEXT, font=("Segoe UI", 9, "bold")).pack(side="left")
        tk.Entry(brow, textvariable=self.ipc_confirm_black, bg=BG_CARD, fg=ACCENT_AMBER, insertbackground=FG_TEXT, relief="flat", width=16, font=("Consolas", 10, "bold")).pack(side="left", padx=8, ipady=3)
        self.ipc_confirm_black.trace_add("write", lambda *_a: self._ipc_update_buttons())
        self.btn_ipc_black = tk.Button(
            brow,
            text="Lancer récupération Mode BLACK",
            command=lambda: self._ipc_start_flash(recover_black=True),
            bg="#78350F",
            fg="#FDE68A",
            relief="flat",
            font=("Segoe UI", 9, "bold"),
            padx=12,
            pady=5,
            state="disabled",
            cursor="hand2",
        )
        self.btn_ipc_black.pack(side="left")

        self._ipc_refresh_packs()
        self._ipc_update_buttons()

    def _ipc_toggle_black_section(self) -> None:
        if self.ipc_black_open.get():
            self.ipc_black_frame.pack(fill="x", pady=(2, 6))
        else:
            self.ipc_black_frame.pack_forget()

    def _ipc_select_pack(self, pack_id: str) -> None:
        self.ipc_selected_pack.set(pack_id)
        for pack in PACK_CATALOG:
            pid = pack["id"]
            frame = self.ipc_pack_frames.get(pid)
            if frame:
                selected = pid == pack_id
                frame.configure(
                    highlightbackground=pack["accent"] if selected else "#334155",
                    highlightthickness=2 if selected else 1,
                )
        self._ipc_update_buttons()

    def _ipc_pick_dir(self) -> None:
        chosen = filedialog.askdirectory(title="Choisir le dossier des packs Coolray SX11", initialdir=str(self.ipc_packs_dir))
        if chosen:
            self.var_ipc_dir.set(chosen)
            self.ipc_packs_dir = Path(chosen).resolve()
            self._ipc_refresh_packs()

    def _ipc_refresh_packs(self) -> None:
        raw_dir = self.var_ipc_dir.get().strip()
        if raw_dir:
            self.ipc_packs_dir = Path(raw_dir).resolve()
        info = scan_packs(self.ipc_packs_dir, self.ipc_scripts_dir)
        self.ipc_packs_state = info
        for p in info.get("packs", []):
            pid = p["id"]
            lbl = self.ipc_pack_status_labels.get(pid)
            if not lbl:
                continue
            if p.get("valid"):
                lbl.config(text=f"Valide · {p.get('fileName')}", fg=ACCENT_GREEN, bg="#052E16")
            elif p.get("present"):
                lbl.config(text=f"Invalide : {p.get('error') or 'erreur'}", fg=ACCENT_RED, bg="#450A0A")
            else:
                lbl.config(text="Fichier .bin absent", fg=ACCENT_AMBER, bg="#451A03")
        if info.get("sblPresent"):
            self.lbl_ipc_sbl.config(text="Driver SBL (driver.bin) : présent & CRC32 valide (0xA26A7CB3)", fg=ACCENT_GREEN)
        else:
            self.lbl_ipc_sbl.config(text=f"Driver SBL : {info.get('sblError') or 'driver.bin manquant'}", fg=ACCENT_AMBER)
        self._ipc_update_buttons()

    def _ipc_scan_j2534(self) -> None:
        self._log("Recherche des interfaces J2534 (Tactrix OpenPort 2.0 / Scanmatik SM2 Pro)...")

        def worker() -> None:
            res = list_j2534_adapters(self.ipc_scripts_dir)
            self.root.after(0, lambda: self._on_ipc_j2534_done(res))

        threading.Thread(target=worker, daemon=True).start()

    def _on_ipc_j2534_done(self, res: dict) -> None:
        adapters = [a.get("name", "") for a in res.get("adapters", []) if a.get("name")]
        self.cmb_ipc_j2534["values"] = adapters
        if adapters:
            if not self.ipc_adapter.get().strip():
                self.ipc_adapter.set(adapters[0])
            self._log(f"[OK] Interfaces J2534 détectées : {adapters}")
        else:
            msg = res.get("message") or res.get("error") or "Aucune interface J2534 détectée."
            self._log(f"[INFO] {msg}")
            messagebox.showinfo("Détection J2534", msg)
        self._ipc_update_buttons()

    def _ipc_probe_cluster(self) -> None:
        adapter = self.ipc_adapter.get().strip()
        if not adapter:
            messagebox.showwarning("Interface requise", "Sélectionnez ou saisissez une interface J2534.")
            return
        self.ipc_busy = True
        self._ipc_update_buttons()
        self.lbl_ipc_stage.config(text=f"Sonde lecture seule (0x22 F189) via {adapter}...", fg=ACCENT_CYAN)

        def worker() -> None:
            res = probe_cluster(adapter, self.ipc_scripts_dir, on_log=lambda lvl, msg: self._log(f"[IPC/{lvl.upper()}] {msg}"))
            self.root.after(0, lambda: self._on_ipc_probe_done(res))

        threading.Thread(target=worker, daemon=True).start()

    def _on_ipc_probe_done(self, res: dict) -> None:
        self.ipc_busy = False
        self.ipc_sw_status = str(res.get("status") or "not_connected")
        self.ipc_sw_id = str(res.get("softwareId") or "")
        if self.ipc_sw_status == "compatible":
            self.lbl_ipc_sw_badge.config(text=f"Compatible · {self.ipc_sw_id}", bg="#052E16", fg=ACCENT_GREEN)
            self.lbl_ipc_stage.config(text=res.get("message", "Compteur compatible."), fg=ACCENT_GREEN)
        elif self.ipc_sw_status == "incompatible":
            self.lbl_ipc_sw_badge.config(text=f"Incompatible · {self.ipc_sw_id or 'INCONNU'}", bg="#450A0A", fg=ACCENT_RED)
            self.lbl_ipc_stage.config(text=res.get("message", "Compteur incompatible."), fg=ACCENT_RED)
        else:
            self.lbl_ipc_sw_badge.config(text="Non connecté", bg="#451A03", fg=ACCENT_AMBER)
            self.lbl_ipc_stage.config(text=res.get("message", "Aucune réponse du compteur."), fg=ACCENT_AMBER)
        self._ipc_update_buttons()

    def _ipc_selected_pack_valid(self) -> bool:
        sel = self.ipc_selected_pack.get()
        for p in self.ipc_packs_state.get("packs", []):
            if p.get("id") == sel:
                return bool(p.get("valid"))
        return False

    def _ipc_update_buttons(self) -> None:
        if not hasattr(self, "btn_ipc_flash"):
            return
        checklist_ok = bool(self.ipc_chk_ign.get() and self.ipc_chk_charger.get() and self.ipc_chk_apps.get())
        adapter_ok = bool(self.ipc_adapter.get().strip())
        files_ok = bool(self._ipc_selected_pack_valid() and self.ipc_packs_state.get("sblPresent"))

        can_flash = (not self.ipc_busy) and adapter_ok and checklist_ok and files_ok and (self.ipc_sw_status == "compatible")
        self.btn_ipc_flash.config(
            state="normal" if can_flash else "disabled",
            bg=ACCENT_GREEN if can_flash else "#334155",
            fg="#051B11" if can_flash else FG_MUTED,
        )
        self.btn_ipc_probe.config(state="disabled" if self.ipc_busy else "normal")

        can_black = (
            (not self.ipc_busy)
            and adapter_ok
            and checklist_ok
            and files_ok
            and self.ipc_confirm_black.get().strip().upper() == "BLACK"
        )
        self.btn_ipc_black.config(
            state="normal" if can_black else "disabled",
            bg=ACCENT_AMBER if can_black else "#78350F",
            fg="#081018" if can_black else "#FDE68A",
        )

    def _ipc_start_flash(self, recover_black: bool) -> None:
        pack_id = self.ipc_selected_pack.get()
        adapter = self.ipc_adapter.get().strip()
        mode_lbl = "RÉCUPÉRATION MODE BLACK" if recover_black else "FLASHAGE COMPTEUR"
        if not messagebox.askyesno(
            f"Confirmation {mode_lbl}",
            f"Pack : {pack_id}\nInterface : {adapter}\n\n"
            "Aucun firmware stock n'est inclus. Langues FR/EN/RU uniquement (pas d'Arabe).\n"
            "Confirmez-vous le lancement ?",
        ):
            return

        self.ipc_busy = True
        self.ipc_progress["value"] = 0
        self.lbl_ipc_danger.config(text="⚠ NE PAS DÉBRANCHER LE CÂBLE NI COUPER LE CONTACT ⚠")
        self._ipc_update_buttons()

        confirm_txt = self.ipc_confirm_black.get().strip()
        chk_ok = bool(self.ipc_chk_ign.get() and self.ipc_chk_charger.get() and self.ipc_chk_apps.get())

        def worker() -> None:
            res = execute_flash(
                pack_id=pack_id,
                adapter_name=adapter,
                packs_dir=self.ipc_packs_dir,
                scripts_dir=self.ipc_scripts_dir,
                checklist_ok=chk_ok,
                recover_black=recover_black,
                confirm_black=confirm_txt,
                on_log=lambda lvl, msg: self._log(f"[IPC/{lvl.upper()}] {msg}"),
                on_progress=lambda pct, stage: self.root.after(0, lambda p=pct, s=stage: self._on_ipc_progress(p, s)),
            )
            self.root.after(0, lambda: self._on_ipc_flash_done(res))

        threading.Thread(target=worker, daemon=True).start()

    def _on_ipc_progress(self, percent: int, stage: str) -> None:
        self.ipc_progress["value"] = max(0, min(100, percent))
        self.lbl_ipc_stage.config(text=f"[{percent}%] {stage}", fg=ACCENT_CYAN)

    def _on_ipc_flash_done(self, res: dict) -> None:
        self.ipc_busy = False
        self.lbl_ipc_danger.config(text="")
        if res.get("ok"):
            self.ipc_progress["value"] = 100
            self.lbl_ipc_stage.config(text=res.get("message", "Flashage terminé."), fg=ACCENT_GREEN)
            messagebox.showinfo("Flashage terminé", res.get("message", "Le compteur redémarre automatiquement."))
        else:
            err = res.get("error", "Écriture interrompue.")
            self.lbl_ipc_stage.config(text=err, fg=ACCENT_RED)
            messagebox.showerror("Opération IPC interrompue", err)
        self._ipc_update_buttons()


def main() -> None:
    root = tk.Tk()
    AutoProStudioApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
