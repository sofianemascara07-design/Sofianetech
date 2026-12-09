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

        self.nb.add(self.tab_diag, text="1. Diagnostic & Anti-Brick")
        self.nb.add(self.tab_studio, text="2. Traduction & APK Studio")
        self.nb.add(self.tab_usb, text="3. Injection & Kit Clé USB")
        self.nb.add(self.tab_tools, text="4. Outils & Conformité")

        self._build_tab_diag()
        self._build_tab_studio()
        self._build_tab_usb()
        self._build_tab_tools()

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


def main() -> None:
    root = tk.Tk()
    AutoProStudioApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
