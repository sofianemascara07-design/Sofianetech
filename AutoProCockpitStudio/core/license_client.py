"""Remote License Key Manager (HWID lock, online verify, kill-switch heartbeat, offline grace).

Compatible with AutoPro SaaS backend:
  - POST /api/license/verify
  - POST /api/license/check-session
  - POST /api/license/logout
"""

from __future__ import annotations

import base64
import hashlib
import json
import os
import platform
import socket
import subprocess
import time
import urllib.error
import urllib.request
import uuid
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, Optional, Tuple

DEFAULT_API_BASE = os.environ.get(
    "AUTOPRO_API_URL", "https://autopro-suitebacken.onrender.com"
).rstrip("/")

CONFIG_DIR = Path(
    os.environ.get("AUTOPRO_STUDIO_HOME", str(Path.home() / ".autopro_cockpit_studio"))
)
LICENSE_FILE = CONFIG_DIR / "license.json"
HWID_CACHE_FILE = CONFIG_DIR / "hwid.txt"
SEAL_PEPPER = "AUTOPRO-COCKPIT-STUDIO-V2-HWID-SEAL"
OFFLINE_GRACE_SECONDS = 7 * 24 * 3600  # 7 jours hors ligne max après activation serveur


def _is_termux() -> bool:
    return "com.termux" in os.environ.get("PREFIX", "") or Path(
        "/data/data/com.termux"
    ).exists()


def _read_first_nonempty(paths: Tuple[Path, ...]) -> str:
    for p in paths:
        try:
            if p.exists():
                txt = p.read_text(encoding="utf-8", errors="ignore").strip()
                if txt:
                    return txt
        except OSError:
            pass
    return ""


def _read_windows_machine_guid() -> str:
    if platform.system().lower() != "windows":
        return ""
    try:
        import winreg  # type: ignore

        key = winreg.OpenKey(
            winreg.HKEY_LOCAL_MACHINE, r"SOFTWARE\Microsoft\Cryptography"
        )
        val, _ = winreg.QueryValueEx(key, "MachineGuid")
        winreg.CloseKey(key)
        return str(val or "").strip()
    except Exception:
        return ""


def _read_termux_seed() -> str:
    try:
        out = subprocess.check_output(
            ["getprop", "ro.serialno"], stderr=subprocess.DEVNULL, timeout=2
        )
        serial = out.decode("utf-8", errors="ignore").strip()
        if serial:
            return serial
    except Exception:
        pass
    return os.environ.get("HOSTNAME", "") or str(uuid.getnode())


def get_machine_hwid(persist: bool = True) -> str:
    """Return a deterministic machine HWID bound to this PC or Termux phone."""
    if persist and HWID_CACHE_FILE.exists():
        cached = HWID_CACHE_FILE.read_text(encoding="utf-8", errors="ignore").strip()
        if cached:
            return cached

    sys_name = platform.system().lower()
    if _is_termux():
        prefix = "TMX"
        raw_seed = f"termux|{_read_termux_seed()}|{platform.machine()}"
    elif sys_name == "windows":
        prefix = "PC"
        guid = _read_windows_machine_guid()
        raw_seed = f"win|{guid or uuid.getnode()}|{platform.node()}|{platform.machine()}"
    else:
        prefix = "LNX"
        mid = _read_first_nonempty(
            (Path("/etc/machine-id"), Path("/var/lib/dbus/machine-id"))
        )
        raw_seed = f"linux|{mid or uuid.getnode()}|{socket.gethostname()}|{platform.machine()}"

    digest = hashlib.sha256(f"{raw_seed}|{SEAL_PEPPER}".encode("utf-8")).hexdigest().upper()
    hwid = f"{prefix}-{digest[:4]}-{digest[4:8]}-{digest[8:12]}"

    if persist:
        try:
            CONFIG_DIR.mkdir(parents=True, exist_ok=True)
            HWID_CACHE_FILE.write_text(hwid, encoding="utf-8")
        except OSError:
            pass
    return hwid


def _compute_seal(hwid: str, token: str, tier: str, masked_key: str) -> str:
    payload = f"{hwid}|{token}|{tier}|{masked_key}|{SEAL_PEPPER}"
    return hashlib.sha256(payload.encode("utf-8")).hexdigest()


def verify_ap2_offline_proof(
    proof: str, expected_hwid: str, public_spki_b64: str
) -> Tuple[bool, str]:
    """Optional ECDSA P-256 verification for AP2-... proofs if cryptography is available."""
    proof = (proof or "").strip()
    if not proof.startswith("AP2-") or not public_spki_b64.strip():
        return False, "Preuve hors-ligne AP2 indisponible."
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import ec
    except Exception:
        return False, "Module cryptography absent."

    body = proof[4:]
    if "." not in body:
        return False, "Format AP2 invalide."
    payload_b64u, sig_b64u = body.split(".", 1)

    def b64u_dec(val: str) -> bytes:
        pad = "=" * ((4 - len(val) % 4) % 4)
        return base64.urlsafe_b64decode(val + pad)

    try:
        payload_bytes = b64u_dec(payload_b64u)
        sig_bytes = b64u_dec(sig_b64u)
        pub_der = base64.b64decode(public_spki_b64.strip())
        pub_key = serialization.load_der_public_key(pub_der)
        if not isinstance(pub_key, ec.EllipticCurvePublicKey):
            return False, "Clé publique non EC."
        pub_key.verify(sig_bytes, payload_bytes, ec.ECDSA(hashes.SHA256()))
    except Exception as exc:
        return False, f"Signature ECDSA invalide: {exc}"

    parts = payload_bytes.decode("utf-8", errors="replace").split("|")
    if len(parts) != 3:
        return False, "Payload AP2 malformé."
    target_hwid, tier, exp_str = parts[0].strip().upper(), parts[1].strip().lower(), parts[2].strip()
    if target_hwid != "*" and target_hwid != expected_hwid.strip().upper():
        return False, f"Preuve AP2 liée à une autre machine ({target_hwid})."
    try:
        exp_epoch = int(exp_str)
    except ValueError:
        return False, "Expiration AP2 invalide."
    if exp_epoch > 0 and int(time.time()) > exp_epoch:
        return False, "Licence AP2 expirée."
    return True, f"AP2 valide ({tier})"


@dataclass
class LicenseState:
    valid: bool = False
    hwid: str = ""
    token: str = ""
    offline_proof: str = ""
    client_name: str = ""
    masked_key: str = ""
    tier: str = ""
    tier_label: str = ""
    is_admin: bool = False
    expires_at: str = ""
    demo_expires_at: Optional[str] = None
    allowed_modules: list = field(default_factory=list)
    activated_epoch: float = 0.0
    last_checked_epoch: float = 0.0
    status_message: str = "Licence non activée"
    online_verified: bool = False

    @property
    def is_demo(self) -> bool:
        return self.tier == "demo"


class LicenseClient:
    """Client de licence distante sécurisé AutoPro DZ."""

    def __init__(self, api_base: str = DEFAULT_API_BASE) -> None:
        self.api_base = api_base.rstrip("/")
        self.hwid = get_machine_hwid(persist=True)
        self.state = LicenseState(hwid=self.hwid)
        self.load_cached()

    def _http_post_json(
        self, path: str, body: Dict[str, Any], bearer_token: str = "", timeout: int = 12
    ) -> Tuple[int, Dict[str, Any]]:
        url = f"{self.api_base}{path}"
        data = json.dumps(body).encode("utf-8")
        headers = {
            "Content-Type": "application/json; charset=utf-8",
            "Accept": "application/json",
            "User-Agent": "AutoProCockpitStudio/2.0",
        }
        if bearer_token:
            headers["Authorization"] = f"Bearer {bearer_token}"

        req = urllib.request.Request(url, data=data, headers=headers, method="POST")
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                raw = resp.read().decode("utf-8", errors="replace")
                return resp.status, json.loads(raw or "{}")
        except urllib.error.HTTPError as err:
            raw = err.read().decode("utf-8", errors="replace")
            try:
                parsed = json.loads(raw or "{}")
            except json.JSONDecodeError:
                parsed = {"message": raw or f"Erreur HTTP {err.code}"}
            return err.code, parsed
        except Exception as exc:
            raise ConnectionError(f"Serveur AutoPro injoignable ({exc})") from exc

    def _save_cache(self) -> None:
        if not self.state.valid or not self.state.token:
            return
        CONFIG_DIR.mkdir(parents=True, exist_ok=True)
        seal = _compute_seal(
            self.hwid, self.state.token, self.state.tier, self.state.masked_key
        )
        payload = {
            "hwid": self.hwid,
            "token": self.state.token,
            "offlineProof": self.state.offline_proof,
            "clientName": self.state.client_name,
            "maskedKey": self.state.masked_key,
            "tier": self.state.tier,
            "tierLabel": self.state.tier_label,
            "isAdmin": self.state.is_admin,
            "expiresAt": self.state.expires_at,
            "demoExpiresAt": self.state.demo_expires_at,
            "allowedModules": self.state.allowed_modules,
            "activatedEpoch": self.state.activated_epoch,
            "lastCheckedEpoch": self.state.last_checked_epoch,
            "seal": seal,
        }
        LICENSE_FILE.write_text(
            json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8"
        )

    def clear_cache(self, reason: str = "Licence déconnectée ou révoquée.") -> None:
        try:
            if LICENSE_FILE.exists():
                LICENSE_FILE.unlink()
        except OSError:
            pass
        self.state = LicenseState(hwid=self.hwid, status_message=reason)

    def load_cached(self) -> LicenseState:
        if not LICENSE_FILE.exists():
            self.state = LicenseState(hwid=self.hwid, status_message="Activation requise")
            return self.state
        try:
            data = json.loads(LICENSE_FILE.read_text(encoding="utf-8"))
        except Exception:
            self.clear_cache("Cache licence corrompu.")
            return self.state

        if data.get("hwid") != self.hwid:
            self.clear_cache("HWID machine différent : réactivation requise.")
            return self.state

        expected_seal = _compute_seal(
            self.hwid,
            str(data.get("token", "")),
            str(data.get("tier", "")),
            str(data.get("maskedKey", "")),
        )
        if data.get("seal") != expected_seal:
            self.clear_cache("Intégrité du cache licence invalide.")
            return self.state

        tier = str(data.get("tier", ""))
        now = time.time()
        last_chk = float(data.get("lastCheckedEpoch") or 0.0)
        activated = float(data.get("activatedEpoch") or 0.0)

        # Pass démo strict : expire après demoExpiresAt ou 15 min max hors-ligne
        if tier == "demo":
            if now - activated > 15 * 60:
                self.clear_cache("Pass Démo expiré. Demandez une clé Abonné.")
                return self.state
        elif now - last_chk > OFFLINE_GRACE_SECONDS:
            self.state = LicenseState(
                hwid=self.hwid,
                token=str(data.get("token", "")),
                client_name=str(data.get("clientName", "")),
                masked_key=str(data.get("maskedKey", "")),
                tier=tier,
                status_message="Vérification en ligne périodique requise (>7j hors ligne).",
                valid=False,
            )
            return self.state

        self.state = LicenseState(
            valid=True,
            hwid=self.hwid,
            token=str(data.get("token", "")),
            offline_proof=str(data.get("offlineProof", "")),
            client_name=str(data.get("clientName", "")),
            masked_key=str(data.get("maskedKey", "")),
            tier=tier,
            tier_label=str(data.get("tierLabel", "")),
            is_admin=bool(data.get("isAdmin", False)),
            expires_at=str(data.get("expiresAt", "")),
            demo_expires_at=data.get("demoExpiresAt"),
            allowed_modules=list(data.get("allowedModules") or []),
            activated_epoch=activated,
            last_checked_epoch=last_chk,
            status_message="Licence active (cache vérifié)",
            online_verified=False,
        )
        return self.state

    def activate(self, key: str, client_name: str = "") -> Tuple[bool, str]:
        clean_key = (key or "").strip()
        if not clean_key:
            return False, "Veuillez saisir votre clé d'activation AutoPro DZ."

        default_name = client_name.strip() or f"{platform.system()} ({platform.node()})"
        try:
            code, resp = self._http_post_json(
                "/api/license/verify",
                {"key": clean_key, "hwid": self.hwid, "clientName": default_name},
                timeout=15,
            )
        except ConnectionError as exc:
            return False, str(exc)

        if code >= 400 or not resp.get("valid"):
            msg = resp.get("message") or resp.get("error") or f"Clé refusée ({code})."
            return False, str(msg)

        lic = resp.get("license") or {}
        now = time.time()
        self.state = LicenseState(
            valid=True,
            hwid=str(lic.get("hwid") or self.hwid),
            token=str(resp.get("token") or ""),
            offline_proof=str(resp.get("offlineProof") or ""),
            client_name=str(lic.get("clientName") or default_name),
            masked_key=str(lic.get("maskedKey") or "AUTO-PRO"),
            tier=str(lic.get("tier") or "standard"),
            tier_label=str(lic.get("tierLabel") or "Abonné AutoPro DZ"),
            is_admin=bool(lic.get("isAdmin", False)),
            expires_at=str(lic.get("expiresAt") or ""),
            demo_expires_at=lic.get("demoExpiresAt"),
            allowed_modules=list(lic.get("allowedModules") or []),
            activated_epoch=now,
            last_checked_epoch=now,
            status_message=str(resp.get("message") or "Licence activée."),
            online_verified=True,
        )
        self._save_cache()
        return True, self.state.status_message

    def check_session_remote(self) -> Tuple[bool, str]:
        """Verify live session & admin kill-switch via POST /api/license/check-session."""
        if not self.state.token:
            return False, "Aucune session active."
        try:
            code, resp = self._http_post_json(
                "/api/license/check-session",
                {
                    "connectionMode": "termux_studio" if _is_termux() else "pc_studio",
                    "stabilityScore": 100,
                },
                bearer_token=self.state.token,
                timeout=10,
            )
        except ConnectionError:
            # Offline tolerance for lifetime licenses within OFFLINE_GRACE_SECONDS
            if self.state.valid and not self.state.is_demo:
                if time.time() - self.state.last_checked_epoch <= OFFLINE_GRACE_SECONDS:
                    return True, "Mode atelier hors ligne (licence mise en cache valide)."
            return False, "Serveur AutoPro injoignable pour valider la session."

        if code == 401 or code == 403 or resp.get("blocked") or resp.get("explicitlyRevoked") or not resp.get("valid"):
            reason = str(
                resp.get("reason")
                or resp.get("message")
                or resp.get("error")
                or "Session révoquée ou expirée par l'administrateur."
            )
            self.clear_cache(reason)
            return False, reason

        self.state.last_checked_epoch = time.time()
        self.state.online_verified = True
        self.state.status_message = "Connecté · Licence vérifiée en ligne"
        self._save_cache()
        return True, self.state.status_message

    def logout(self) -> None:
        if self.state.token:
            try:
                self._http_post_json(
                    "/api/license/logout", {}, bearer_token=self.state.token, timeout=5
                )
            except Exception:
                pass
        self.clear_cache("Déconnecté.")
