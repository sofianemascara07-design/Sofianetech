"""Toolchain discovery and auto-bootstrapper (adb, java, apktool, zipalign, signer)."""

from __future__ import annotations

import os
import platform
import shutil
import sys
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Dict, List, Optional, Tuple

TOOLS_HOME = Path(
    os.environ.get("AUTOPRO_STUDIO_HOME", str(Path.home() / ".autopro_cockpit_studio"))
) / "tools"

# Official open-source APK toolchain releases (overridable via env vars)
APKTOOL_JAR_URL = os.environ.get(
    "AUTOPRO_APKTOOL_URL",
    "https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar",
)
UBER_SIGNER_URL = os.environ.get(
    "AUTOPRO_UBER_SIGNER_URL",
    "https://github.com/patrickfav/uber-apk-signer/releases/download/v1.3.0/uber-apk-signer-1.3.0.jar",
)


@dataclass
class ToolchainStatus:
    java: Optional[str] = None
    keytool: Optional[str] = None
    adb: Optional[str] = None
    apktool_bin: Optional[str] = None
    apktool_jar: Optional[str] = None
    aapt2: Optional[str] = None
    zipalign: Optional[str] = None
    apksigner: Optional[str] = None
    uber_signer_jar: Optional[str] = None

    @property
    def can_decompile_build(self) -> bool:
        return bool(self.apktool_bin or (self.apktool_jar and self.java))

    @property
    def can_sign(self) -> bool:
        return bool((self.uber_signer_jar and self.java) or self.apksigner)

    @property
    def can_adb(self) -> bool:
        return bool(self.adb)

    @property
    def is_ready_offline_apk(self) -> bool:
        return self.can_decompile_build and self.can_sign

    def summary_dict(self) -> Dict[str, str]:
        return {
            "java": self.java or "MANQUANT",
            "keytool": self.keytool or "MANQUANT",
            "adb": self.adb or "MANQUANT",
            "apktool": self.apktool_bin or self.apktool_jar or "MANQUANT",
            "aapt2": self.aapt2 or "intégré à apktool",
            "zipalign": self.zipalign or "intégré à uber-apk-signer",
            "signer": self.uber_signer_jar or self.apksigner or "MANQUANT",
        }


def _candidate_tool_dirs() -> List[Path]:
    dirs: List[Path] = []
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        dirs.append(Path(meipass) / "tools")
    exe_dir = Path(sys.executable).resolve().parent
    dirs.append(exe_dir / "tools")
    here = Path(__file__).resolve().parent.parent
    dirs.append(here / "tools")
    dirs.append(TOOLS_HOME)
    dirs.append(Path.home() / "bin")
    return dirs


def _find_android_build_tool(name: str) -> Optional[str]:
    is_win = platform.system().lower() == "windows"
    candidates = [f"{name}.exe", f"{name}.bat", name] if is_win else [name]
    sdk_root = (
        os.environ.get("ANDROID_HOME")
        or os.environ.get("ANDROID_SDK_ROOT")
        or ""
    )
    if sdk_root:
        bt_dir = Path(sdk_root) / "build-tools"
        if bt_dir.exists():
            for ver_dir in sorted(bt_dir.iterdir(), reverse=True):
                for cname in candidates:
                    p = ver_dir / cname
                    if p.exists():
                        return str(p)
        pt_dir = Path(sdk_root) / "platform-tools"
        if pt_dir.exists():
            for cname in candidates:
                p = pt_dir / cname
                if p.exists():
                    return str(p)
    return None


def _find_exec(name: str) -> Optional[str]:
    is_win = platform.system().lower() == "windows"
    exe_names = [f"{name}.exe", f"{name}.bat", name] if is_win else [name]
    for d in _candidate_tool_dirs():
        for ename in exe_names:
            p = d / ename
            if p.exists():
                return str(p)
    found = shutil.which(name)
    if found:
        return found
    return _find_android_build_tool(name)


def _find_jar(patterns: Tuple[str, ...]) -> Optional[str]:
    for d in _candidate_tool_dirs():
        if not d.exists():
            continue
        for pat in patterns:
            matches = sorted(d.glob(pat), reverse=True)
            if matches:
                return str(matches[0])
    # Termux / Linux common paths
    for extra in (Path.home(), Path("/data/data/com.termux/files/usr/share/apktool")):
        if extra.exists():
            for pat in patterns:
                matches = sorted(extra.glob(pat), reverse=True)
                if matches:
                    return str(matches[0])
    return None


def discover_toolchain() -> ToolchainStatus:
    return ToolchainStatus(
        java=_find_exec("java"),
        keytool=_find_exec("keytool"),
        adb=_find_exec("adb"),
        apktool_bin=_find_exec("apktool"),
        apktool_jar=_find_jar(("apktool*.jar",)),
        aapt2=_find_exec("aapt2"),
        zipalign=_find_exec("zipalign"),
        apksigner=_find_exec("apksigner"),
        uber_signer_jar=_find_jar(("uber-apk-signer*.jar",)),
    )


def _download_file(url: str, dest: Path, label: str, log_cb: Optional[Callable[[str], None]] = None) -> None:
    if log_cb:
        log_cb(f"Téléchargement {label} -> {dest.name} ...")
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(dest.suffix + ".part")
    req = urllib.request.Request(url, headers={"User-Agent": "AutoProCockpitStudio/2.0"})
    with urllib.request.urlopen(req, timeout=120) as resp, tmp.open("wb") as out:
        while True:
            chunk = resp.read(65536)
            if not chunk:
                break
            out.write(chunk)
    tmp.replace(dest)
    if log_cb:
        log_cb(f"[OK] {dest.name} installé ({dest.stat().st_size // 1024} Ko)")


def ensure_jars_installed(log_cb: Optional[Callable[[str], None]] = None) -> ToolchainStatus:
    """Download apktool.jar & uber-apk-signer.jar locally if absent."""
    st = discover_toolchain()
    if not st.apktool_bin and not st.apktool_jar:
        _download_file(APKTOOL_JAR_URL, TOOLS_HOME / "apktool.jar", "Apktool v2.10.0", log_cb)
    if not st.uber_signer_jar and not st.apksigner:
        _download_file(
            UBER_SIGNER_URL,
            TOOLS_HOME / "uber-apk-signer.jar",
            "Uber Apk Signer v1.3.0",
            log_cb,
        )
    return discover_toolchain()
