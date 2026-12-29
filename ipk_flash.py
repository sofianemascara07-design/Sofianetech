#!/usr/bin/env python3
"""
ipk_flash.py — Standalone reflash tool for the Geely SX11_A5 instrument cluster (IPK).

This replicates, on a PC with a USB-CAN adapter, the exact UDS-over-CAN reflash sequence
that the Sunray head-unit app performs. The sequence, service bytes and security-access
key algorithm were recovered by reverse-engineering sunray-release-1.4.5-125.apk
(class com.dmkcv.sunray.ipk / diagnostics.core.CanService / domain.SecurityAccessManager /
z1.r). See README.md for the evidence trail.

  !!!  FLASHING AN INSTRUMENT CLUSTER CAN BRICK IT. READ THE README FIRST.  !!!
  - Default mode is --dry-run: nothing is transmitted, every frame is only printed.
  - Real transmission requires --arm AND a full-charge supply on the cluster.
  - Confirm RX/TX CAN IDs, the security level, and the SBL load address for YOUR bench
    before arming. Wrong values at best abort, at worst corrupt the bootloader.

Transport note: Sunray tunnels these frames through the car's vendor VHAL property;
on a bench you talk to the cluster's diagnostic CAN directly via ISO-TP (ISO 15765-2).

Dependencies for real runs:  pip install python-can can-isotp
Dry-run needs neither.
"""
from __future__ import annotations
import os
import argparse
import subprocess
import datetime
import sys
import time
import zlib

import ipk_fw

# ----------------------------------------------------------------------------- UDS consts
SID_DIAGNOSTIC_SESSION_CONTROL = 0x10
SID_ECU_RESET                  = 0x11
SID_SECURITY_ACCESS            = 0x27
SID_COMMUNICATION_CONTROL      = 0x28
SID_WRITE_DATA_BY_ID           = 0x2E
SID_ROUTINE_CONTROL            = 0x31
SID_REQUEST_DOWNLOAD           = 0x34
SID_TRANSFER_DATA              = 0x36
SID_REQUEST_TRANSFER_EXIT      = 0x37
SID_CONTROL_DTC_SETTING        = 0x85
SID_READ_DATA_BY_ID            = 0x22
NRC_RESPONSE_PENDING           = 0x78

SESSION_DEFAULT      = 0x01
SESSION_PROGRAMMING  = 0x02
SESSION_EXTENDED     = 0x03

# RoutineControl identifiers (recovered from FotaID + z1.r log strings)
RID_CHECK_CRC        = 0x0202   # "0202: calculating CRC on cluster"
RID_ERASE_FLASH      = 0xFF00   # "FF00: erasing flash (7F 31 78)"
RID_CHECK_DEPEND     = 0xFF01   # "FF01: verifying header and NvM"

ROUTINE_START        = 0x01
ROUTINE_STATUS_DONE  = 0x04     # z1.r.m(): positive 71 01 <rid> 04

NRC_NAMES = {
    0x13: "incorrectMessageLengthOrInvalidFormat", 0x22: "conditionsNotCorrect",
    0x24: "requestSequenceError", 0x31: "requestOutOfRange", 0x33: "securityAccessDenied",
    0x35: "invalidKey", 0x36: "exceededNumberOfAttempts", 0x37: "requiredTimeDelayNotExpired",
    0x72: "generalProgrammingFailure", 0x73: "wrongBlockSequenceCounter",
    0x78: "responsePending", 0x7E: "subFunctionNotSupportedInActiveSession",
    0x7F: "serviceNotSupportedInActiveSession",
}

# ----------------------------------------------------------------------------- key algorithms
def calculate_key_flash(seed: bytes, secret: bytes) -> bytes:
    """Programming-session key. From SecurityAccessManager.calculateKeyFlash."""
    assert len(seed) == 4 and len(secret) == 4
    x = [(seed[i] ^ secret[i]) & 0xFF for i in range(4)]
    return bytes([
        ((x[2] << 6) & 0xC0) | ((x[3] >> 2) & 0x3F),
        ((x[3] << 6) & 0xC0) | (x[0] & 0x3F),
        (x[0] & 0xFC) | ((x[1] >> 6) & 0x03),
        (x[2] & 0x03) | (x[1] & 0xFC),
    ])


def calculate_key_l1(seed: bytes, secret: bytes) -> bytes:
    """Extended-session key. From SecurityAccessManager.calculateKeyL1 (not used for flash)."""
    assert len(seed) == 4 and len(secret) == 4
    x = [(seed[i] ^ secret[i]) & 0xFF for i in range(4)]
    return bytes([
        ((x[3] << 4) & 0xF0) | (x[3] & 0xF0),
        ((x[1] << 4) & 0xF0) | ((x[0] >> 4) & 0x0F),
        (x[1] & 0xF0) | ((x[2] >> 4) & 0x0F),
        (x[2] & 0x0F) | ((x[0] << 4) & 0xF0),
    ])


def date_bcd(d: datetime.date | None = None) -> bytes:
    """YY MM DD in BCD, as z1.r currentDateBcd() produces for DID F199."""
    d = d or datetime.date.today()
    def bcd(n): return ((n // 10) << 4) | (n % 10)
    return bytes([bcd(d.year % 100), bcd(d.month), bcd(d.day)])


class UdsError(Exception):
    pass


class AdapterLost(UdsError):
    """The J2534 adapter was open and is gone from the USB now."""


class NegativeResponse(UdsError):
    def __init__(self, sid, nrc):
        self.sid, self.nrc = sid, nrc
        super().__init__(f"NRC 0x{nrc:02X} ({NRC_NAMES.get(nrc, 'unknown')}) on service 0x{sid:02X}")


# ----------------------------------------------------------------------------- transport
class IsoTpLink:
    """Thin ISO-TP wrapper. In dry-run it only logs the service PDUs."""
    def __init__(self, channel, interface, txid, rxid, dry_run=True,
                 bitrate=500000, p2=5.0, p2_star=15.0):
        self.txid, self.rxid = txid, rxid
        self.dry_run = dry_run
        self.p2, self.p2_star = p2, p2_star
        self.stack = None
        if not dry_run:
            import can
            import isotp
            kw = {"channel": channel, "interface": interface}
            # Most USB-CAN backends (slcan, seeedstudio, usb2can, socketcan via `ip link`)
            # accept a bitrate; some (pre-configured socketcan) ignore it. Pass it when set.
            if bitrate:
                kw["bitrate"] = bitrate
            try:
                self._bus = can.Bus(**kw)
            except TypeError:
                kw.pop("bitrate", None)
                self._bus = can.Bus(**kw)
            addr = isotp.Address(isotp.AddressingMode.Normal_11bits,
                                 txid=txid, rxid=rxid)
            params = {"blocking_send": True, "tx_padding": 0x00}
            self.stack = isotp.NotifierBasedCanStack(self._bus, address=addr, params=params)
            self.stack.start()

    def request(self, payload: bytes, p2=None) -> bytes:
        """Send one UDS request, return the positive response payload (incl. SID echo).
        Handles 0x78 responsePending by waiting p2_star."""
        p2 = p2 or self.p2
        if self.dry_run:
            print(f"      TX {self.txid:03X}> {payload.hex(' ').upper()}")
            return b""  # no response simulated in dry-run
        deadline_p2 = p2
        self.stack.send(payload)
        start = time.time()
        while True:
            self.stack.process()
            if self.stack.available():
                resp = bytes(self.stack.recv())
                if len(resp) >= 3 and resp[0] == 0x7F:
                    if resp[2] == NRC_RESPONSE_PENDING:
                        start = time.time()
                        deadline_p2 = self.p2_star
                        continue
                    raise NegativeResponse(resp[1], resp[2])
                return resp
            if time.time() - start > deadline_p2:
                raise UdsError(f"timeout waiting for response to {payload[:1].hex().upper()}")
            time.sleep(0.001)

    def close(self):
        if self.stack:
            self.stack.stop()
            self._bus.shutdown()


class ElmLink:
    """Transport for OBDLink / ELM327-compatible adapters over a serial port (USB or
    Bluetooth SPP). The adapter does ISO-TP itself (CAN Auto-Formatting ON).

    Capability reality:
      * Reads / probe (requests <= 7 bytes, multi-frame responses): works on any ELM327.
      * Multi-frame SENDS (the 0x36 TransferData blocks, 0x2E writes > 4 bytes): need an
        STN-based OBDLink (SX/EX/MX+). Classic ELM327 clones cannot and will error.
      * Flashing over Bluetooth is slow and fragile — use USB, and prefer a raw-CAN
        adapter (slcan/socketcan/PCAN) for the big App download when you can.
    Defaults to ISO 15765-4, 11-bit, 500 kbit/s (ATSP6). For 250k you need an STN STP
    config, not covered here.
    """
    def __init__(self, port, txid, rxid, dry_run=True, baud=115200,
                 bitrate=500000, p2=5.0, p2_star=15.0):
        self.txid, self.rxid = txid, rxid
        self.dry_run = dry_run
        self.p2, self.p2_star = p2, p2_star
        self.ser = None
        if bitrate != 500000:
            print(f"warning: ELM path assumes 500k (ATSP6); --bitrate {bitrate} ignored here")
        if not dry_run:
            import serial  # pyserial
            self.ser = self._sync(serial, port, baud)
            for cmd in ("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATCAF1",
                        "ATSP6", f"ATSH{txid:03X}", f"ATCRA{rxid:03X}", "ATAT1", "ATSTFF"):
                self._at(cmd)

    def _sync(self, serial, port, baud):
        """Garbled replies usually mean the serial baud is wrong. Try the requested
        baud first, then the common ELM/OBDLink rates, and keep the one whose ATI
        reply looks like a real adapter (ELM327 / STN / OBDLink)."""
        import time as _t
        bauds, seen = [], set()
        for b in (baud, 115200, 38400, 9600, 230400, 57600, 500000, 2000000):
            if b not in seen:
                seen.add(b); bauds.append(b)
        tried = []
        for b in bauds:
            tried.append(b)
            try:
                s = serial.Serial(port, baudrate=b, timeout=0.2)
            except Exception as e:
                raise UdsError(f"cannot open {port}: {e}")
            try:
                s.reset_input_buffer()
                s.write(b"ATZ\r"); _t.sleep(0.4); s.reset_input_buffer()
                s.write(b"ATI\r")
                buf = b""; end = _t.time() + 1.5
                while _t.time() < end:
                    chunk = s.read(128)
                    if chunk:
                        buf += chunk
                        if b">" in buf:
                            break
                up = buf.decode("latin-1", "replace").upper()
                if any(k in up for k in ("ELM", "STN", "OBD", "V1.", "V2.", "SCANTOOL")):
                    print(f"adapter synced at {b} baud: {buf.decode('latin-1','replace').strip()!r}")
                    return s
            except Exception:
                pass
            try:
                s.close()
            except Exception:
                pass
        raise UdsError(
            "could not sync with the adapter at any baud (tried "
            + ", ".join(str(x) for x in tried) + ").\n"
            "  - Is COM" + "? the OBDLink and not another device? "
            "(Device Manager > Ports)\n"
            "  - Is the OBDLink powered (plugged to the bench 12V on pin 16)?\n"
            "  - Is it a genuine ELM327/STN adapter? Pass --serial-baud <n> to force one.")

    def _read_until_prompt(self, timeout):
        import time as _t
        buf = b""
        end = _t.time() + timeout
        while _t.time() < end:
            chunk = self.ser.read(256)
            if chunk:
                buf += chunk
                if b">" in buf:
                    break
        return buf.decode("latin-1", "replace")

    def _at(self, cmd, timeout=3.0):
        self.ser.reset_input_buffer()
        self.ser.write((cmd + "\r").encode())
        return self._read_until_prompt(timeout)

    def request(self, payload: bytes, p2=None) -> bytes:
        p2 = p2 or self.p2
        if self.dry_run:
            print(f"      TX {self.txid:03X}> {payload.hex(' ').upper()}  (ELM/OBDLink)")
            return b""
        self.ser.reset_input_buffer()
        self.ser.write((payload.hex().upper() + "\r").encode())
        deadline = p2
        while True:
            raw = self._read_until_prompt(deadline)
            up = raw.upper()
            for bad in ("NO DATA", "CAN ERROR", "BUFFER FULL", "UNABLE TO CONNECT",
                        "STOPPED", "FB ERROR", "?"):
                if bad in up:
                    raise UdsError(f"ELM/OBDLink error: {bad.strip()} (raw: {raw.strip()!r})")
            hexs = "".join(c for line in raw.splitlines()
                           for c in line.strip() if c in "0123456789abcdefABCDEF")
            if len(hexs) < 2:
                raise UdsError(f"no/short response from adapter (raw: {raw.strip()!r})")
            resp = bytes.fromhex(hexs[: len(hexs) - (len(hexs) % 2)])
            if len(resp) >= 3 and resp[0] == 0x7F:
                if resp[2] == NRC_RESPONSE_PENDING:
                    deadline = self.p2_star
                    continue
                raise NegativeResponse(resp[1], resp[2])
            return resp

    def close(self):
        if self.ser:
            try:
                self.ser.close()
            except Exception:
                pass


def list_j2534():
    """Enumerate installed J2534 pass-thru devices from the Windows registry.
    Returns list of (name, dll_path). Windows only."""
    import winreg
    out, seen = [], set()
    roots = [r"SOFTWARE\WOW6432Node\PassThruSupport.04.04",
             r"SOFTWARE\PassThruSupport.04.04"]
    for root in roots:
        try:
            base = winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, root)
        except OSError:
            continue
        i = 0
        while True:
            try:
                sub = winreg.EnumKey(base, i); i += 1
            except OSError:
                break
            try:
                sk = winreg.OpenKey(base, sub)
                name = winreg.QueryValueEx(sk, "Name")[0]
                dll = winreg.QueryValueEx(sk, "FunctionLibrary")[0]
                if dll not in seen:
                    seen.add(dll); out.append((name, dll))
            except OSError:
                pass
    return out


class J2534Link:
    """J2534 PassThru transport for the SM2 Pro (and other J2534 VCIs), over ISO15765.
    Windows only; loads the device's J2534 DLL via ctypes. The DLL performs ISO-TP
    segmentation and flow control, so this is a fast, reliable path for the full flash.
    """
    ISO15765 = 6
    STATUS_NOERROR = 0
    ERR_BUFFER_EMPTY = 0x10
    FLOW_CONTROL_FILTER = 3
    TX_MSG_TYPE = 0x01            # RxStatus bit: a loopback of our own TX
    ISO15765_FRAME_PAD = 0x40     # TxFlags: pad CAN frames to 8 bytes
    LOST = (0x08, 0x1A, 0x02)     # adapter gone from the USB while it was open
    write_ms = 1000               # how long the DLL may take to send one request

    def __init__(self, dll_path, txid, rxid, dry_run=True, bitrate=500000,
                 p2=5.0, p2_star=15.0, name=None):
        self.txid, self.rxid = txid, rxid
        self.dry_run = dry_run
        self.p2, self.p2_star = p2, p2_star
        self.bitrate = bitrate
        self.name = name
        if "openport" in f"{name} {dll_path}".lower() or "op20pt32" in str(dll_path).lower():
            self.write_ms = 5000      # the OpenPort needs longer than 1 s for a full block
        self._lib = None
        self._dev = self._chan = None
        if dry_run:
            return
        import ctypes
        self.ct = ctypes
        self._MSG = self._msg_struct(ctypes)
        self._lib = ctypes.WinDLL(dll_path)
        self._dev = ctypes.c_ulong()
        self._chan = ctypes.c_ulong()
        self._open()
        self._chk(self._lib.PassThruConnect(self._dev, self.ISO15765, 0, bitrate,
                                            ctypes.byref(self._chan)), "Connect")
        self._filter()

    def _open(self):
        """PassThruOpen. Spec allows NULL pName for the default device, but some
        vendor DLLs (incl. clone SM2 Pro builds) reject NULL with INVALID_PARAMETER
        and require a specific/non-null name buffer. Try several forms."""
        ct = self.ct
        # pin the signature: long PassThruOpen(void*, unsigned long*)
        try:
            self._lib.PassThruOpen.argtypes = [ct.c_void_p, ct.POINTER(ct.c_ulong)]
            self._lib.PassThruOpen.restype = ct.c_long
        except Exception:
            pass
        empty = ct.create_string_buffer(1)              # valid non-null "" buffer
        namebuf = (ct.create_string_buffer(self.name.encode("latin-1", "replace"))
                   if self.name else None)
        attempts = [("NULL", None), ("empty", ct.cast(empty, ct.c_void_p))]
        if namebuf is not None:
            attempts.append(("namebuf", ct.cast(namebuf, ct.c_void_p)))
            attempts.append(("wide", ct.cast(ct.create_unicode_buffer(self.name), ct.c_void_p)))
        last_rc = None
        for label, pname in attempts:
            try:
                rc = self._lib.PassThruOpen(pname, ct.byref(self._dev))
            except Exception as e:
                last_rc = -1
                continue
            if (rc & 0xFFFFFFFF) == self.STATUS_NOERROR:
                return
            last_rc = rc
        self._chk(last_rc, f"Open (tried {', '.join(a[0] for a in attempts)})")

    @staticmethod
    def _msg_struct(ct):
        class PASSTHRU_MSG(ct.Structure):
            _fields_ = [("ProtocolID", ct.c_ulong), ("RxStatus", ct.c_ulong),
                        ("TxFlags", ct.c_ulong), ("Timestamp", ct.c_ulong),
                        ("DataSize", ct.c_ulong), ("ExtraDataIndex", ct.c_ulong),
                        ("Data", ct.c_ubyte * 4128)]
        return PASSTHRU_MSG

    J2534_ERRORS = {
        0x01: "ERR_NOT_SUPPORTED", 0x02: "ERR_INVALID_CHANNEL_ID",
        0x03: "ERR_INVALID_PROTOCOL_ID", 0x04: "ERR_NULL_PARAMETER",
        0x05: "ERR_INVALID_IOCTL_VALUE", 0x06: "ERR_INVALID_FLAGS",
        0x07: "ERR_FAILED", 0x08: "ERR_DEVICE_NOT_CONNECTED",
        0x09: "ERR_TIMEOUT", 0x0A: "ERR_INVALID_MSG",
        0x0B: "ERR_INVALID_TIME_INTERVAL", 0x0C: "ERR_EXCEEDED_LIMIT",
        0x0D: "ERR_INVALID_MSG_ID", 0x0E: "ERR_DEVICE_IN_USE",
        0x0F: "ERR_INVALID_IOCTL_ID", 0x10: "ERR_BUFFER_EMPTY",
        0x11: "ERR_BUFFER_FULL", 0x12: "ERR_BUFFER_OVERFLOW",
        0x13: "ERR_PIN_INVALID", 0x14: "ERR_CHANNEL_IN_USE",
        0x15: "ERR_MSG_PROTOCOL_ID", 0x16: "ERR_INVALID_FILTER_ID",
        0x17: "ERR_NO_FLOW_CONTROL", 0x18: "ERR_NOT_UNIQUE",
        0x19: "ERR_INVALID_BAUDRATE", 0x1A: "ERR_INVALID_DEVICE_ID",
    }

    def _last_error(self):
        """Ask the J2534 DLL for its own textual last-error (80-byte buffer)."""
        try:
            buf = self.ct.create_string_buffer(80)
            self._lib.PassThruGetLastError(buf)
            return buf.value.decode("latin-1", "replace").strip()
        except Exception:
            return ""

    def _chk(self, rc, where):
        if rc != self.STATUS_NOERROR:
            code = rc & 0xFFFFFFFF
            name = self.J2534_ERRORS.get(code, "UNKNOWN")
            detail = self._last_error()
            msg = f"J2534 PassThru{where} failed (code 0x{code:X} {name})"
            if detail:
                msg += f": {detail}"
            if code == 0x08:
                msg += ("\n  -> ERR_DEVICE_NOT_CONNECTED: the driver loaded but no adapter is "
                        "detected.\n     Check: USB cable plugged in, device LED on, shows in "
                        "Device Manager with no yellow mark, try another USB port (not a hub).")
            if code in self.LOST and where in ("WriteMsgs", "ReadMsgs"):
                raise AdapterLost(msg)
            raise UdsError(msg)

    def volts(self):
        """12 V seen by the adapter on the OBD plug (READ_VBATT), or None."""
        try:
            mv = self.ct.c_ulong(0)
            if self._lib.PassThruIoctl(self._dev, 3, None, self.ct.byref(mv)) == 0:
                return mv.value / 1000.0
        except Exception:
            pass
        return None

    def _mk(self, canid, payload=b""):
        m = self._MSG()
        m.ProtocolID = self.ISO15765
        m.TxFlags = self.ISO15765_FRAME_PAD
        data = canid.to_bytes(4, "big") + payload
        m.DataSize = len(data)
        for i, b in enumerate(data):
            m.Data[i] = b
        return m

    def _filter(self):
        ct = self.ct
        mask = self._mk(0xFFFFFFFF)       # match all ID bits
        patt = self._mk(self.rxid)        # ECU response id
        flow = self._mk(self.txid)        # our flow-control / request id
        fid = ct.c_ulong()
        self._chk(self._lib.PassThruStartMsgFilter(self._chan, self.FLOW_CONTROL_FILTER,
                  ct.byref(mask), ct.byref(patt), ct.byref(flow), ct.byref(fid)), "StartMsgFilter")

    def request(self, payload: bytes, p2=None) -> bytes:
        p2 = p2 or self.p2
        if self.dry_run:
            print(f"      TX {self.txid:03X}> {payload.hex(' ').upper()}  (J2534)")
            return b""
        ct = self.ct
        tx = self._mk(self.txid, payload)
        n = ct.c_ulong(1)
        self._chk(self._lib.PassThruWriteMsgs(self._chan, ct.byref(tx), ct.byref(n), self.write_ms),
                  "WriteMsgs")
        return self.receive(p2)

    def receive(self, p2) -> bytes:
        ct = self.ct
        deadline = time.time() + p2
        while time.time() < deadline:
            rx = self._MSG()
            cnt = ct.c_ulong(1)
            rc = self._lib.PassThruReadMsgs(self._chan, ct.byref(rx), ct.byref(cnt), 200)
            if (rc & 0xFFFFFFFF) in self.LOST:
                self._chk(rc, "ReadMsgs")
            if rc == self.ERR_BUFFER_EMPTY or cnt.value == 0:
                continue
            self._chk(rc, "ReadMsgs")
            if rx.RxStatus & self.TX_MSG_TYPE:      # our own loopback
                continue
            if rx.DataSize <= 4:                     # ISO-TP indication frame, no payload
                continue
            resp = bytes(rx.Data[4:rx.DataSize])
            if len(resp) >= 3 and resp[0] == 0x7F:
                if resp[2] == NRC_RESPONSE_PENDING:
                    deadline = time.time() + self.p2_star
                    continue
                raise NegativeResponse(resp[1], resp[2])
            return resp
        raise UdsError("J2534 timeout waiting for response")

    def drain(self):
        """Drop answers that came too late, so that they are not taken for the next one."""
        ct, rx = self.ct, self._MSG()
        for _ in range(50):
            cnt = ct.c_ulong(1)
            if self._lib.PassThruReadMsgs(self._chan, ct.byref(rx), ct.byref(cnt), 20) or not cnt.value:
                break

    def close(self):
        try:
            if self._lib and self._chan is not None:
                self._lib.PassThruDisconnect(self._chan)
            if self._lib and self._dev is not None:
                self._lib.PassThruClose(self._dev)
        except Exception:
            pass


_J2534_IFACES = ("j2534", "sm2", "sm2pro", "sm2-pro", "passthru")
_ELM_IFACES = ("elm327", "obdlink", "elm", "stn")

class J2534Can(J2534Link):
    """Raw CAN frames through a J2534 VCI (protocol CAN, 11-bit ids). Used only by --bench-theme
    to play the head unit's part on a bench. Written to the J2534 spec, not yet seen on hardware."""
    CAN = 5

    def __init__(self, dll_path, dry_run=True, bitrate=500000, name=None):
        self.dry_run = dry_run
        self.name = name
        self._lib = None
        self._dev = self._chan = None
        if dry_run:
            return
        import ctypes
        self.ct = ctypes
        self._MSG = self._msg_struct(ctypes)
        self._lib = ctypes.WinDLL(dll_path)
        self._dev = ctypes.c_ulong()
        self._chan = ctypes.c_ulong()
        self._open()
        self._chk(self._lib.PassThruConnect(self._dev, self.CAN, 0, bitrate,
                                            ctypes.byref(self._chan)), "Connect")

    def send(self, canid, data: bytes):
        if self.dry_run:
            return
        ct = self.ct
        m = self._MSG()
        m.ProtocolID = self.CAN
        m.TxFlags = 0
        raw = canid.to_bytes(4, "big") + data
        m.DataSize = len(raw)
        for i, b in enumerate(raw):
            m.Data[i] = b
        n = ct.c_ulong(1)
        self._chk(self._lib.PassThruWriteMsgs(self._chan, ct.byref(m), ct.byref(n), 100), "WriteMsgs")


def _j2534can_listen_all(self):
    """accept every 11-bit id (PASS filter with mask 0)"""
    ct = self.ct

    def blank():
        m = self._MSG()
        m.ProtocolID = self.CAN
        m.DataSize = 4
        return m
    mask, patt = blank(), blank()
    fid = ct.c_ulong()
    self._chk(self._lib.PassThruStartMsgFilter(self._chan, 1, ct.byref(mask), ct.byref(patt),
                                               None, ct.byref(fid)), "StartMsgFilter")


def _j2534can_recv(self, timeout_ms=200):
    """one frame as (can id, data) or None"""
    ct = self.ct
    rx = self._MSG()
    cnt = ct.c_ulong(1)
    rc = self._lib.PassThruReadMsgs(self._chan, ct.byref(rx), ct.byref(cnt), timeout_ms)
    if (rc & 0xFFFFFFFF) in (self.ERR_BUFFER_EMPTY, 0x09) or cnt.value == 0:
        return None
    self._chk(rc, "ReadMsgs")
    if rx.RxStatus & self.TX_MSG_TYPE or rx.DataSize < 4:
        return None
    return int.from_bytes(bytes(rx.Data[0:4]), "big"), bytes(rx.Data[4:rx.DataSize])


J2534Can.listen_all = _j2534can_listen_all
J2534Can.recv = _j2534can_recv


def sniff(args):
    """LISTEN ONLY: log the CAN bus for --seconds and print every frame whose data changes.
    Used to find which frame the head unit sends when a setting (language...) is changed."""
    print(f"CAN LISTEN (nothing is sent) for {args.seconds:.0f} s -> {args.sniff}")
    if not args.arm:
        print("(dry run. Add --arm)")
        return 0
    iface = args.interface.lower()
    if iface in _J2534_IFACES:
        dll, name = _resolve_j2534_dll(args)
        link = J2534Can(dll, dry_run=False, bitrate=args.bitrate, name=name)
        link.listen_all()
        recv, close = link.recv, link.close
    elif iface in _ELM_IFACES:
        print("This needs raw CAN frames: use the SM2 Pro (J2534) or a raw-CAN adapter (slcan/pcan).")
        return 1
    else:
        import can
        bus = can.Bus(interface=args.interface, channel=args.channel, bitrate=args.bitrate)

        def recv():
            m = bus.recv(0.2)
            return (m.arbitration_id, bytes(m.data)) if m else None
        close = bus.shutdown
    last, count, t0 = {}, {}, time.time()
    try:
        with open(args.sniff, "w") as f:
            f.write("time_s,can_id,data\n")
            while time.time() - t0 < args.seconds:
                fr = recv()
                if not fr:
                    continue
                cid, data = fr
                t = time.time() - t0
                count[cid] = count.get(cid, 0) + 1
                if last.get(cid) != data:
                    if cid in last and count[cid] > 3:
                        old = last[cid]
                        mark = " ".join(("%02X" % b) if i < len(old) and old[i] == b else ("[%02X]" % b)
                                        for i, b in enumerate(data))
                        print(f"{t:7.2f}s  {cid:03X}  {mark}")
                    f.write(f"{t:.3f},{cid:03X},{data.hex().upper()}\n")
                    last[cid] = data
    except KeyboardInterrupt:
        print("stopped.")
    except UdsError as e:
        print(f"LISTEN FAILED: {e}")
        return 1
    finally:
        close()
    print(f"{len(count)} different ids seen: " + " ".join("%03X" % c for c in sorted(count)))
    print(f"log saved: {args.sniff}")
    return 0


# Day / night request as the head unit sends it: CAN id 0x2A8, byte 4 bits 7..6 (1 = day, 2 = night).
# Found in the firmware: rx message 0x2F, signal 0x140, handler at file offset 0xF94CC.
THEME_CAN_ID = 0x2A8
THEME_VALUES = {"day": 1, "night": 2}


def bench_theme(args):
    """BENCH ONLY: send the day/night frame every 100 ms for --seconds. No diagnostic service,
    nothing is stored: when the frames stop the cluster keeps the last look until power-off."""
    data = bytearray(8)
    data[4] = THEME_VALUES[args.bench_theme] << 6
    frame = bytes(data)
    print(f"BENCH day/night: CAN {THEME_CAN_ID:03X}  {frame.hex(' ').upper()}  every 100 ms "
          f"for {args.seconds} s  ->  {args.bench_theme}")
    print("Bench only. Do NOT use in the car: the head unit sends this frame itself.")
    if not args.arm:
        print("(dry run: nothing sent. Add --arm)")
        return 0
    iface = args.interface.lower()
    if iface in _J2534_IFACES:
        dll, name = _resolve_j2534_dll(args)
        link = J2534Can(dll, dry_run=False, bitrate=args.bitrate, name=name)
        send, close = link.send, link.close
    elif iface in _ELM_IFACES:
        print("This needs raw CAN frames: use the SM2 Pro (J2534) or a raw-CAN adapter (slcan/pcan).")
        return 1
    else:
        import can
        bus = can.Bus(interface=args.interface, channel=args.channel, bitrate=args.bitrate)
        send = lambda i, d: bus.send(can.Message(arbitration_id=i, data=d, is_extended_id=False))
        close = bus.shutdown
    try:
        end = time.time() + args.seconds
        n = 0
        while time.time() < end:
            send(THEME_CAN_ID, frame)
            n += 1
            time.sleep(0.1)
        print(f"sent {n} frames.")
    except KeyboardInterrupt:
        print("stopped.")
    except UdsError as e:
        print(f"BENCH SEND FAILED: {e}")
        return 1
    finally:
        close()
    return 0



def _resolve_j2534_dll(args):
    """Return (dll_path, device_name). device_name may be None."""
    if getattr(args, "j2534_dll", None):
        return args.j2534_dll, getattr(args, "j2534_name", None)
    devs = list_j2534()
    if not devs:
        raise UdsError("No J2534 device found in the registry. Install the driver of your adapter.")
    if getattr(args, "j2534_name", None):
        found = [d for d in devs if args.j2534_name.lower() in d[0].lower()]
        if len(found) > 1:
            return pick_connected_j2534(found)
        if found:
            return found[0][1], found[0][0]
        raise UdsError(f"No J2534 device matching '{args.j2534_name}'. Found: "
                       + ", ".join(n for n, _ in devs))
    if len(devs) == 1:
        return devs[0][1], devs[0][0]
    # The Scanmatik driver registers "SM2 USB" and "SM3 USB" with one DLL each, whatever is
    # plugged in: take the one that finds its adapter.
    return pick_connected_j2534(devs)


def pick_connected_j2534(devs):
    """Open and close each installed J2534 device; return (dll_path, name) of the first that answers."""
    import ctypes
    errors = []
    for name, dll in sorted(devs, key=lambda d: "sm2" not in d[0].lower()):
        probe = object.__new__(J2534Link)
        probe.ct, probe.name, probe._dev = ctypes, name, ctypes.c_ulong()
        try:
            probe._lib = ctypes.WinDLL(dll)
            probe._open()
            probe._lib.PassThruClose(probe._dev)
        except (UdsError, OSError) as e:
            errors.append(f"{name}: {str(e).splitlines()[0]}")
            continue
        time.sleep(0.5)
        print(f"J2534 adapter found: {name}")
        return dll, name
    raise UdsError("No connected J2534 adapter. Tried:\n  " + "\n  ".join(errors))


def make_link(args, dry):
    """Pick the transport by --interface."""
    iface = args.interface.lower()
    if iface in _ELM_IFACES:
        return ElmLink(args.channel, args.txid, args.rxid, dry_run=dry,
                       baud=args.serial_baud, bitrate=args.bitrate)
    if iface in _J2534_IFACES:
        dll, name = (None, None) if dry else _resolve_j2534_dll(args)
        if dll:
            print(f"J2534 DLL: {dll}" + (f"  device: {name}" if name else ""))
        return J2534Link(dll, args.txid, args.rxid, dry_run=dry, bitrate=args.bitrate,
                         name=name)
    return IsoTpLink(args.channel, args.interface, args.txid, args.rxid,
                     dry_run=dry, bitrate=args.bitrate)


# ----------------------------------------------------------------------------- UDS helpers
def _expect(resp: bytes, req_sid: int, dry: bool):
    if dry:
        return resp
    if not resp:
        raise UdsError(f"no response to service 0x{req_sid:02X}")
    if resp[0] == 0x7F:
        raise NegativeResponse(resp[1], resp[2])
    if resp[0] != req_sid + 0x40:
        raise UdsError(f"unexpected SID 0x{resp[0]:02X} (wanted 0x{req_sid + 0x40:02X})")
    return resp


BLOCK_WAIT_S = 2.0      # a data block is answered in milliseconds; the session ends after about 5 s of silence
BLOCK_TRIES = 4


class IpkFlasher:
    def __init__(self, link: IsoTpLink, secret: bytes, sec_level: int, tester_id: bytes):
        self.link = link
        self.secret = secret
        self.sec_level = sec_level            # requestSeed subfunction (sendKey = +1)
        self.tester_id = tester_id
        self.dry = link.dry_run
        self.erased = False                   # erase confirmed and no application block sent since
        self.blank = False                    # erased by the run before, nothing sent since
        self.verified = False                 # the cluster confirmed the CRC of the whole image

    def _req(self, payload: bytes, p2=None) -> bytes:
        return _expect(self.link.request(payload, p2), payload[0], self.dry)

    # -- primitive services --------------------------------------------------
    def session(self, s):            return self._req(bytes([SID_DIAGNOSTIC_SESSION_CONTROL, s]))
    def control_dtc(self, on):       return self._req(bytes([SID_CONTROL_DTC_SETTING, 0x01 if on else 0x02]))
    def comm_control(self, sub, ty): return self._req(bytes([SID_COMMUNICATION_CONTROL, sub, ty]))
    def ecu_reset(self, sub=0x01):   return self._req(bytes([SID_ECU_RESET, sub]))

    def write_did(self, did, data): return self._req(bytes([SID_WRITE_DATA_BY_ID, did >> 8, did & 0xFF]) + data)
    def read_did(self, did):        return self._req(bytes([SID_READ_DATA_BY_ID, did >> 8, did & 0xFF]))

    def security_access(self):
        if self.dry:
            self.link.request(bytes([SID_SECURITY_ACCESS, self.sec_level]))
            print(f"      (seed would arrive here; key = calculateKeyFlash(seed, {self.secret.hex().upper()}))")
            self.link.request(bytes([SID_SECURITY_ACCESS, self.sec_level + 1]) + b"\x00\x00\x00\x00")
            return
        # NRC 0x37 (requiredTimeDelayNotExpired) is an anti-bruteforce / post-reset delay,
        # NOT "already unlocked" — wait it out and retry the seed request until it clears.
        seed = None
        for attempt in range(15):
            try:
                seed_resp = self._req(bytes([SID_SECURITY_ACCESS, self.sec_level]))
            except NegativeResponse as e:
                if e.nrc == 0x37:
                    print(f"      seed time-delay (NRC 0x37); waiting 2s, retry {attempt + 1}/15...")
                    time.sleep(2.0)
                    continue
                raise
            seed = seed_resp[2:6]
            break
        if seed is None:
            raise UdsError("security access: time-delay (NRC 0x37) never cleared after 15 retries "
                           "(~30s). Power-cycle the cluster and try again.")
        if seed == b"\x00\x00\x00\x00":
            return  # genuinely already unlocked (seed all-zero)
        key = calculate_key_flash(seed, self.secret)
        self._req(bytes([SID_SECURITY_ACCESS, self.sec_level + 1]) + key)
        print("      security access granted.")

    def routine(self, action, rid, params=b"", p2=None, check_done=True):
        resp = self._req(bytes([SID_ROUTINE_CONTROL, action, rid >> 8, rid & 0xFF]) + params, p2)
        if not self.dry and check_done and action == ROUTINE_START and len(resp) >= 5:
            if resp[4] != ROUTINE_STATUS_DONE:
                raise UdsError(f"routine 0x{rid:04X} status 0x{resp[4]:02X} != 0x04")
        return resp

    def request_download(self, addr, size, fmt_id=0x00, alfid=0x44):
        req = bytes([SID_REQUEST_DOWNLOAD, fmt_id, alfid]) + addr.to_bytes(4, "big") + size.to_bytes(4, "big")
        resp = self._req(req)
        if self.dry:
            return 0x400  # assumed block length for dry-run planning
        lfid = (resp[1] >> 4) & 0x0F
        max_block = int.from_bytes(resp[2:2 + lfid], "big")
        return max_block

    def _send_block(self, seq: int, chunk: bytes, name: str):
        """One 0x36 block. If a frame was lost on the way the cluster says nothing: send the same block with
        the same counter again, quickly, before its session ends. The CRC at the end checks the result."""
        request = bytes([SID_TRANSFER_DATA, seq]) + chunk
        if not isinstance(self.link, J2534Link) or self.dry:
            self._req(request)
            return
        for attempt in range(BLOCK_TRIES):
            try:
                answer = self._req(request, BLOCK_WAIT_S)
                while len(answer) > 1 and answer[1] != seq:       # a late answer to an earlier block
                    answer = _expect(self.link.receive(BLOCK_WAIT_S), SID_TRANSFER_DATA, False)
                if attempt:
                    print(f"      {name}: OK again, going on.", flush=True)
                    time.sleep(0.3)
                    self.link.drain()
                return
            except NegativeResponse as e:
                if attempt and e.nrc == 0x73:     # wrong counter on a repeat: it had this block already
                    print(f"      {name}: already received, going on.", flush=True)
                    self.link.drain()
                    return
                raise
            except AdapterLost:
                raise                             # nothing can be sent again without the adapter
            except UdsError as e:
                if attempt + 1 == BLOCK_TRIES:
                    raise
                print(f"      {name}: no answer ({str(e).splitlines()[0]}), sending it again "
                      f"({attempt + 1}/{BLOCK_TRIES - 1})...", flush=True)

    def transfer_blocks(self, data: bytes, max_block: int, tag: str):
        payload_per = max(1, max_block - 2)   # minus SID + block-seq-counter
        seq = 1
        total = (len(data) + payload_per - 1) // payload_per
        blk = 0                                # absolute block index (for the progress display)
        for i in range(0, len(data), payload_per):
            chunk = data[i:i + payload_per]
            self._send_block(seq & 0xFF, chunk, f"{tag} block {blk + 1}")
            blk += 1
            if (blk % 64 == 0) or (i + payload_per >= len(data)):
                # blk climbs 1..total; seq is the UDS 0x36 counter that wraps 0x00..0xFF (shown fyi)
                print(f"      {tag}: block {blk}/{total} ({min(i+payload_per,len(data))}/{len(data)} B)")
            seq = (seq + 1) & 0xFF        # 0x36 block-seq-counter wraps 0x00..0xFF; ECU validates
        self._req(bytes([SID_REQUEST_TRANSFER_EXIT]))


# ----------------------------------------------------------------------------- the 10-step flow
def flash(fw: ipk_fw.ParsedFirmware, sbl: bytes, f: IpkFlasher, *,
          flash_addr: int, erase_size: int, sbl_addr: int, recover: bool = False,
          skip_erase: bool = False):
    log = print
    log("[1/10] Preparing CAN bus (10 03, 85 02, 28 03 01)...")
    for step in (lambda: f.session(SESSION_EXTENDED),
                 lambda: f.control_dtc(on=False),         # 85 02
                 lambda: f.comm_control(0x03, 0x01)):     # 28 03 01  disable rx+tx, normal+NM
        try:
            step()
        except UdsError as e:
            if not recover:
                raise
            # only the boot loader is left after an interrupted flash; it may refuse or ignore these
            log(f"      NOTE: {e} - going on (recovery).")

    log("[2/10] Entering Programming Session (10 02)...")
    for left in range(4 if recover else 0, -1, -1):
        try:
            f.session(SESSION_PROGRAMMING)
            break
        except UdsError as e:
            if not left:
                raise
            log(f"      NOTE: {e} - trying again (recovery).")
            time.sleep(1)

    log(f"[3/10] Security access (27 {f.sec_level:02X}/{f.sec_level+1:02X}, calculateKeyFlash)...")
    f.security_access()

    log("[4/10] Writing fingerprint DIDs F198 and F199...")
    # F198 (repair-shop code) and F199 (programming date) are informational UDS
    # fingerprint DIDs: they record who/when programmed, but they do NOT gate the
    # erase/download/verify steps. Some clusters enforce a fixed length for them and
    # answer NRC 0x13 (incorrectMessageLength) or 0x31/0x22 if the exact length/DID
    # doesn't match. The Sunray app writes them, but a reject here must NOT abort the
    # flash. So write them best-effort and continue on any negative response.
    for did, val, name in ((0xF198, f.tester_id, "repair-shop code"),
                           (0xF199, date_bcd(), "programming date")):
        try:
            f.write_did(did, val)
            log(f"      wrote {did:04X} ({name}, {len(val)} B).")
        except NegativeResponse as e:
            log(f"      NOTE: {did:04X} ({name}) not written (NRC 0x{e.nrc:02X}) "
                f"- informational DID only, continuing with flash.")

    log(f"[5/10] Uploading flash driver / SBL ({len(sbl)} B) to RAM @0x{sbl_addr:08X}...")
    mb = f.request_download(sbl_addr, len(sbl))
    f.transfer_blocks(sbl, mb, "SBL")
    # Verify + activate the SBL exactly like the app: 31 01 0202 <zlib_crc32(sbl) BE4> -> status 04
    sbl_crc = zlib.crc32(sbl) & 0xFFFFFFFF
    log(f"       Verifying flash driver (31 01 0202, crc=0x{sbl_crc:08X})...")
    f.routine(ROUTINE_START, RID_CHECK_CRC, sbl_crc.to_bytes(4, "big"), p2=f.link.p2_star)

    # The app's erase/download record is: <ALFID=0x44> <addr BE4> <size BE4>.
    def erase():
        log(f"[6/10] Erasing code flash (31 01 FF00, addr=0x{flash_addr:08X}, size=0x{erase_size:X})...")
        erase_params = bytes([0x44]) + flash_addr.to_bytes(4, "big") + erase_size.to_bytes(4, "big")
        f.erased = f.blank = False
        f.routine(ROUTINE_START, RID_ERASE_FLASH, erase_params, p2=f.link.p2_star)
        f.erased = True

    if isinstance(f.link, J2534Link) and not f.dry:
        volts = f.link.volts()
        if volts:
            log(f"       12 V on the OBD plug: {volts:.1f} V" + ("  <- LOW" if volts < 11.5 else ""))
    if skip_erase:
        log("[6/10] Already erased before the adapter was lost: not erased again.")
        f.erased = True
    else:
        erase()

    log(f"[7/10] RequestDownload app ({len(fw.payload)} B) @0x{flash_addr:08X}...")
    try:
        mb = f.request_download(flash_addr, len(fw.payload))
    except NegativeResponse as e:
        if not skip_erase:
            raise
        log(f"      NOTE: {e} - the cluster wants its erase first.")
        erase()
        mb = f.request_download(flash_addr, len(fw.payload))
    f.erased = f.blank = False                # from the first block on, only a new erase makes it blank again
    f.transfer_blocks(fw.payload, mb, "App")

    # The app sends the EXPECTED zlib CRC of exactly the transferred bytes; the cluster
    # computes its own CRC over the flashed region and replies status 04 only if they match.
    log(f"[8/10] Verifying CRC32 in flash (31 01 0202, crc=0x{fw.transfer_crc:08X})...")
    f.routine(ROUTINE_START, RID_CHECK_CRC, fw.transfer_crc.to_bytes(4, "big"), p2=f.link.p2_star)
    log("       cluster CRC check returned status 0x04 (MATCH).")
    f.verified = True

    log("[9/10] Checking programming dependencies & model (31 01 FF01)...")
    f.routine(ROUTINE_START, RID_CHECK_DEPEND, p2=f.link.p2_star)

    log("[10/10] Resetting cluster and restoring CAN (11 01 -> 10 03 -> 28 00 01 -> 85 01)...")
    f.ecu_reset(0x01)                       # hard reset
    time.sleep(0.5 if not f.dry else 0)
    try:
        f.session(SESSION_EXTENDED)
        f.comm_control(0x00, 0x01)          # 28 00 01  enable rx+tx
        f.control_dtc(on=True)              # 85 01
    except (UdsError, NegativeResponse) as e:
        # the image is in and its CRC matched: a slow start is not a failed flash
        log(f"      NOTE: after the restart: {e}")
    log("Done. Verify the cluster boots and shows the new version.")


class ClusterSilent(UdsError):
    """No answer at all: power, plug or cable. Starting again by itself is of no use."""


def wait_for_cluster(f: IpkFlasher, seconds: float):
    """Recovery: call the cluster until it answers, so that its power can be cut and put back meanwhile.
    The boot loader may answer only one of the two session requests, so both are tried."""
    print(f"Calling the cluster for up to {seconds:.0f} s...", flush=True)
    end, last, tries = time.time() + seconds, None, 0
    while time.time() < end:
        session = SESSION_PROGRAMMING if tries % 2 else SESSION_EXTENDED
        tries += 1
        try:
            f.link.request(bytes([SID_DIAGNOSTIC_SESSION_CONTROL, session]), 0.4)
        except NegativeResponse:
            pass                            # a refusal is an answer too
        except UdsError as e:
            last = e
            if tries % 10 == 0:
                print("  no answer yet: put the 12 V off and on again", flush=True)
            continue
        print("The cluster answers. Do not touch anything now.\n")
        time.sleep(0.5)
        f.link.drain()
        return
    raise ClusterSilent(f"the cluster does not answer ({last})")


MAX_DROPS = 5


def go_on_after_drop(argv, args, erased: bool) -> int:
    """The adapter left the USB. A fresh process finds it again (the driver keeps the lost one otherwise)."""
    line = [a for a in argv if a != "--erased"]
    if "--after-drop" in line:
        i = line.index("--after-drop")
        del line[i:i + 2]
    line += ["--after-drop", str(args.after_drop + 1)] + (["--erased"] if erased else [])
    return subprocess.call([sys.executable, "-u", os.path.abspath(__file__)] + line)


def link_after_drop(args, seconds=600.0):
    print("Looking for the adapter again...", flush=True)
    end, tries = time.time() + seconds, 0
    while True:
        try:
            link = make_link(args, dry=False)
            print("The adapter is back. Do not touch anything now.", flush=True)
            return link
        except (UdsError, OSError) as e:
            tries += 1
            if tries == 3:
                print("Not there. Pull the USB plug of the adapter, count to 5, put it in ANOTHER USB port of the PC.\n"
                      "Leave the OBD plug and the 12 V of the cluster alone. Do not close this window.", flush=True)
            if time.time() > end:
                raise UdsError(f"the adapter did not come back: {e}")
            time.sleep(2)


# ----------------------------------------------------------------------------- probe (read-only)
KNOWN_CLUSTER = "0007211C20"      # drawing number (22 F189) of the only cluster these images were made for


def probe(f: IpkFlasher):
    """Read-only connectivity check: no session change that writes, no erase, no download.
    Use this first (over OBD USB or Bluetooth) to confirm wiring, bitrate and CAN IDs."""
    print("PROBE (read-only): entering extended session and reading identifiers...")
    f.session(SESSION_EXTENDED)                       # 10 03 (reversible, no flash change)
    software = ""
    for did, name in [(0xF186, "active session"), (0xF190, "VIN"),
                      (0xF189, "sw version"), (0xF191, "hw part no")]:
        try:
            resp = f.read_did(did)
            data = resp[3:] if (not f.dry and len(resp) >= 3) else b""
            printable = data.decode("latin-1", "replace") if data else ""
            if did == 0xF190:                         # no VIN in a window that people photograph
                printable, data = "(read, not shown)" if data else "", b""
            if did == 0xF189:
                software = printable
            print(f"  22 {did:04X} ({name}): {data.hex(' ').upper()}  '{printable}'")
        except (UdsError, NegativeResponse) as e:
            print(f"  22 {did:04X} ({name}): {e}")
    print("Probe done. The adapter and the cluster answer.")
    return software


def did_scan(f: IpkFlasher, start: int, end: int, out_path: str):
    """READ-ONLY sweep: 10 03 then 22 <did> for every DID in [start, end]. Sends no write
    service at all. Saves every DID that answered positively to a JSON file, so two scans
    (before/after changing a setting in the cluster menu) can be compared with --did-diff."""
    import json, time
    print(f"DID SCAN (read-only): 22 {start:04X}..{end:04X}  ->  {out_path}")
    f.session(SESSION_EXTENDED)                       # 10 03 (reversible)
    found, nrcs, silent, t0 = {}, {}, 0, time.time()
    total = end - start + 1
    for n, did in enumerate(range(start, end + 1), 1):
        try:
            resp = f.read_did(did)
            silent = 0
            data = resp[3:] if len(resp) >= 3 else b""
            found[f"{did:04X}"] = data.hex().upper()
            print(f"  22 {did:04X}: {data.hex(' ').upper()}  '{data.decode('latin-1', 'replace')}'")
        except NegativeResponse as e:
            silent = 0
            nrcs[e.nrc] = nrcs.get(e.nrc, 0) + 1
            if e.nrc == 0x7F:                          # session dropped -> re-enter and go on
                try: f.session(SESSION_EXTENDED)
                except UdsError: pass
        except UdsError as e:                          # timeout / garbage
            silent += 1
            if silent >= 20:
                print(f"  20 requests in a row without an answer (last: {e}). Stopping at {did:04X}.")
                break
        if n % 512 == 0:
            el = time.time() - t0
            print(f"  ... {n}/{total} ({100 * n // total}%)  found {len(found)}  "
                  f"elapsed {el:.0f}s  eta {el / n * (total - n):.0f}s")
    with open(out_path, "w", encoding="utf-8") as fh:
        json.dump({"start": f"{start:04X}", "end": f"{end:04X}", "dids": found}, fh, indent=1)
    print(f"Scan done: {len(found)} DIDs answered. NRC counts: "
          + ", ".join(f"0x{k:02X}x{v}" for k, v in sorted(nrcs.items())))
    print(f"Saved to {out_path}")


def did_diff(path_a: str, path_b: str):
    """Compare two --did-scan files (no hardware needed)."""
    import json
    a = json.load(open(path_a, encoding="utf-8"))["dids"]
    b = json.load(open(path_b, encoding="utf-8"))["dids"]
    changed = [(d, a.get(d), b.get(d)) for d in sorted(set(a) | set(b)) if a.get(d) != b.get(d)]
    print(f"{path_a}: {len(a)} DIDs   {path_b}: {len(b)} DIDs   different: {len(changed)}")
    for d, va, vb in changed:
        print(f"  {d}:  {va if va is not None else '(no answer)'}  ->  {vb if vb is not None else '(no answer)'}")
    if not changed:
        print("  No DID changed between the two scans.")
    return 0


# ----------------------------------------------------------------------------- security self-test
def sec_test(f: IpkFlasher):
    """Confirm the programming security level + seed/key algorithm WITHOUT erasing or
    writing any flash. Enters programming session, does 27 seed/key, reports the result,
    then resets the cluster back to normal. No RequestDownload, no erase, no RoutineControl.
    A power-cycle fully restores the cluster regardless."""
    print("SECURITY TEST (no erase, no write): validating 27 seed/key...")
    print("[1/4] Extended session (10 03)...")
    f.session(SESSION_EXTENDED)
    print("[2/4] Programming session (10 02)...")
    f.session(SESSION_PROGRAMMING)
    print(f"[3/4] Security access: requestSeed (27 {f.sec_level:02X})...")
    seed_resp = None
    for attempt in range(15):
        try:
            seed_resp = f._req(bytes([SID_SECURITY_ACCESS, f.sec_level]))
            break
        except NegativeResponse as e:
            if e.nrc == 0x37:   # time-delay (e.g. just after a reset) -> wait and retry
                print(f"       seed time-delay (NRC 0x37); waiting 2s, retry {attempt + 1}/15...")
                time.sleep(2.0)
                continue
            raise
    if seed_resp is None:
        print("       seed time-delay never cleared (~30s). Power-cycle and retry.")
        return False
    seed = seed_resp[2:6]
    print(f"       seed = {seed.hex(' ').upper()}")
    if seed == b"\x00\x00\x00\x00":
        print("       cluster reports ALREADY UNLOCKED (seed = 00 00 00 00). Security OK.")
    else:
        key = calculate_key_flash(seed, f.secret)
        print(f"       secret = {f.secret.hex().upper()}  ->  computed key = {key.hex(' ').upper()}")
        print(f"[    ] sendKey (27 {f.sec_level+1:02X})...")
        try:
            f._req(bytes([SID_SECURITY_ACCESS, f.sec_level + 1]) + key)
            print("       *** SECURITY ACCESS GRANTED — key algorithm is CORRECT ***")
        except NegativeResponse as e:
            print(f"       SECURITY REJECTED: {e}")
            print("       -> wrong key algo, wrong --sec-level, or wrong --secret. Do NOT flash yet.")
            print("[4/4] Resetting cluster (11 01) to restore normal mode...")
            try:
                f.ecu_reset(0x01)
            except (UdsError, NegativeResponse):
                pass
            return False
    print("[4/4] Resetting cluster (11 01) to restore normal mode...")
    try:
        f.ecu_reset(0x01)
    except (UdsError, NegativeResponse):
        pass
    print("Security test done. Nothing was erased or written.")
    return True


# ----------------------------------------------------------------------------- art dump (read-only)
ART_TABLE_OFF, ART_TABLE_N = 0xDCD10, 1296        # image id -> address table inside the app image
ART_LO, ART_HI = 0x80000000, 0x84000000           # external-flash window ReadMemoryByAddress allows


def read_mem(f: IpkFlasher, addr: int, size: int) -> bytes:
    """UDS 0x23 ReadMemoryByAddress, format 0x14 (4-byte address, 1-byte size). Reads only."""
    resp = f._req(bytes([0x23, 0x14]) + addr.to_bytes(4, "big") + bytes([size]))
    return resp[1:1 + size]


def dump_art(f: IpkFlasher, image_path: str, outdir: str, headers_only: bool, only=None):
    """Copy the cluster's picture data (stored outside the app image) to the PC.
    READ-ONLY: only service 0x23 is used, default session, nothing is written or erased.
    Resumable: finished pictures are skipped on the next run; Ctrl+C is safe at any time."""
    import struct
    with open(image_path, "rb") as fh:
        img = fh.read()
    if img[:4] != b"\x55\x55\x55\x55":
        raise UdsError("the app image is needed to know where the pictures are (wrong file?)")
    table = struct.unpack(f"<{ART_TABLE_N}I", img[ART_TABLE_OFF:ART_TABLE_OFF + 4 * ART_TABLE_N])
    ids = {}
    for i, a in enumerate(table):
        ids.setdefault(a, []).append(i)
    ext = sorted(a for a in ids if ART_LO <= a < ART_HI)
    high = sorted(a for a in ids if a >= ART_HI)
    if only:                                          # a few pictures by id, wherever they are
        ext, high = sorted({table[i] for i in only}), []
    os.makedirs(outdir, exist_ok=True)
    print(f"ART DUMP (read-only): {len(ext)} pictures in the readable window, "
          f"{len(high)} above it (0x{ART_HI:08X}+).")
    if f.dry:
        f.link.request(bytes([0x23, 0x14]) + ext[0].to_bytes(4, "big") + bytes([20]))
        print("      (dry run: one request shown, nothing sent)")
        return True
    # -- can the pictures above the window be read at all? (one harmless read) --
    if high:
        try:
            h = read_mem(f, high[0], 20)
            print(f"  note: 0x{high[0]:08X} IS readable: {h.hex(' ').upper()}")
            with open(os.path.join(outdir, "high_probe.txt"), "w") as fh:
                fh.write(f"{high[0]:08X} {h.hex()}\n")
        except (UdsError, NegativeResponse) as e:
            print(f"  note: pictures above 0x{ART_HI:08X} are not readable ({e}).")
    # -- phase 1: the 20-byte header of every picture --
    idx_path = os.path.join(outdir, "index.csv")
    heads = {}
    if os.path.exists(idx_path):
        with open(idx_path) as fh:
            for line in fh:
                p = line.strip().split(";")
                if len(p) >= 2 and len(p[1]) == 40:
                    heads[int(p[0], 16)] = bytes.fromhex(p[1])
    t0 = time.time()
    for n, a in enumerate(ext):
        if a in heads:
            continue
        for attempt in range(3):
            try:
                heads[a] = read_mem(f, a, 20)
                break
            except (UdsError, NegativeResponse) as e:
                err = e
                time.sleep(0.3)
        else:
            print(f"  header 0x{a:08X}: {err}")
            continue
        with open(idx_path, "a") as fh:
            size, w, h = struct.unpack("<IHH", heads[a][:8])
            fh.write(f"{a:08X};{heads[a].hex()};{size};{w};{h};{heads[a][10]};{heads[a][11]};"
                     f"{' '.join(str(i) for i in ids[a])}\n")
        if n % 25 == 0:
            print(f"  headers {n + 1}/{len(ext)}")
    print(f"  headers done: {len(heads)}/{len(ext)} in {time.time() - t0:.0f}s -> {idx_path}")
    if headers_only:
        print("Headers only: send me the file art\\index.csv.")
        return True
    if only:
        for a in ext:
            if a not in heads:
                print(f"  picture {ids[a]} at 0x{a:08X} cannot be read with the image that is in the cluster now.")
        ext = [a for a in ext if a in heads]
    # -- phase 2: the picture data, smallest first --
    todo = []
    for k, a in enumerate(ext):
        size = struct.unpack("<I", heads[a][:4])[0] if a in heads else 0
        limit = (ext[k + 1] - a) if k + 1 < len(ext) else 0x100000
        if not 20 <= size <= limit:
            size = limit if a not in heads else min(limit, 0x100000)   # odd header: take the gap
        todo.append((size, a))
    todo.sort()
    total = sum(s for s, _ in todo)
    done_bytes = 0
    chunk = 0xFF
    t0 = time.time(); got = 0
    for n, (size, a) in enumerate(todo):
        path = os.path.join(outdir, f"{a:08X}.bin")
        if os.path.exists(path) and os.path.getsize(path) == size:
            done_bytes += size
            continue
        part = path + ".part"
        buf = bytearray()
        if os.path.exists(part):
            with open(part, "rb") as fh:
                buf = bytearray(fh.read())[:size]
        fails = 0
        with open(part, "ab") as fh:
            fh.truncate(len(buf))
            while len(buf) < size:
                want = min(chunk, size - len(buf))
                try:
                    d = read_mem(f, a + len(buf), want)
                    if len(d) != want:
                        raise UdsError(f"short answer {len(d)}/{want}")
                except (UdsError, NegativeResponse) as e:
                    fails += 1
                    if chunk > 0x20 and (isinstance(e, NegativeResponse) or fails >= 2):
                        chunk //= 2
                        print(f"  {e} -> smaller blocks ({chunk} bytes)")
                        fails = 0
                    if fails >= 6:
                        print(f"  giving up on 0x{a:08X} for now: {e}")
                        break
                    time.sleep(0.3)
                    continue
                fails = 0
                buf += d; fh.write(d); got += want
                if (len(buf) // want) % 64 == 0:
                    fh.flush()
                    rate = got / max(1e-3, time.time() - t0)
                    left = (total - done_bytes - len(buf)) / max(1.0, rate)
                    print(f"  picture {n + 1}/{len(todo)}  0x{a:08X}  {len(buf) * 100 // size:3d}%   "
                          f"{rate / 1024:.1f} KB/s   about {left / 60:.0f} min left      ", end="\r")
        if len(buf) == size:
            os.replace(part, path)
            done_bytes += size
    print(f"\nDone: {done_bytes // 1024} of {total // 1024} KB saved in '{outdir}'. "
          f"Zip that folder and send it. Run again to continue if it stopped.")
    return done_bytes == total


# ----------------------------------------------------------------------------- language switch
LANG_DID = 0xFDD0                       # 1 stored byte; the 3LANG image reads it as the language
LANG_VALUES = {"en": 100, "fr": 101, "ar": 102}
LANG_BACKUP = "fdd0_original.txt"


THEME_MAX = 52                          # 100 + language + 3 * theme must stay a byte


def theme_names():
    """Names of the backgrounds in the MULTI image (themes.json next to this script)."""
    try:
        import json
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "themes.json")) as fh:
            return [str(x) for x in json.load(fh)["themes"]]
    except Exception:
        return []


def fdd0_split(v):
    """FDD0 byte -> (language index, theme index); anything outside the range is EN + theme 0."""
    if v is None or not (100 <= v < 100 + 3 * THEME_MAX):
        return 0, 0
    return (v - 100) % 3, (v - 100) // 3


def set_lang(f: IpkFlasher, lang: str = None, theme: str = None, reset: bool = True):
    """Switch the language (3LANG / MULTI image) and / or the day background (MULTI image).
    No flash is erased or written: extended session, security level 01 (key from the cluster's
    own level-1 routine), then ONE WriteDataByIdentifier of the 1-byte DID FDD0, read back, reset.
    FDD0 = 100 + language (0 EN, 1 FR, 2 AR) + 3 * theme. Changing one keeps the other.
    In the stock firmware FDD0 is the number of drive cycles after which an old fault is aged
    out (0 = default 100); 100..138 keeps that function practically unchanged."""
    names = theme_names()
    print("[1/6] Extended session (10 03)...")
    f.session(SESSION_EXTENDED)
    print("[2/6] Reading the current value (22 FD D0)...")
    cur = f.read_did(LANG_DID)
    old = cur[3] if (not f.dry and len(cur) >= 4) else None
    if old is not None:
        print(f"       current FDD0 = {old} (0x{old:02X})")
        if not os.path.exists(LANG_BACKUP):
            with open(LANG_BACKUP, "w") as fh:
                fh.write(f"{old}\n")
            print(f"       original value saved in {LANG_BACKUP}")
    li, ti = fdd0_split(old)
    if old is not None:
        tn = names[ti] if ti < len(names) else "?"
        print(f"       now: language {('en', 'fr', 'ar')[li]}, theme {ti} {tn}")
    if lang == "show" or theme == "show":
        return True
    if lang == "restore":
        if not os.path.exists(LANG_BACKUP):
            print(f"       no {LANG_BACKUP} here: nothing to restore.")
            return False
        with open(LANG_BACKUP) as fh:
            val = int(fh.read().strip())
    else:
        if lang:
            li = LANG_VALUES[lang] - 100
        if theme is not None:
            t = theme.strip()
            up = [n.upper() for n in names]
            if t.upper() in up:
                ti = up.index(t.upper())
            elif t.isdigit():
                ti = int(t)
            else:
                print(f"       unknown theme '{theme}'. Known: {', '.join(names) or 'numbers only'}")
                return False
            if ti >= (len(names) or THEME_MAX):
                print(f"       theme {ti} does not exist (0..{(len(names) or THEME_MAX) - 1}).")
                return False
        val = 100 + li + 3 * ti
    if not 0 <= val <= 255:
        print(f"       value {val} is not a byte.")
        return False
    print("[3/6] Security access level 01 (27 01 / 27 02)...")
    if f.dry:
        f.link.request(bytes([SID_SECURITY_ACCESS, 0x01]))
        f.link.request(bytes([SID_SECURITY_ACCESS, 0x02]) + b"\x00\x00\x00\x00")
    else:
        seed = None
        for attempt in range(15):
            try:
                seed = f._req(bytes([SID_SECURITY_ACCESS, 0x01]))[2:6]
                break
            except NegativeResponse as e:
                if e.nrc == 0x37:
                    print(f"       time-delay (NRC 0x37); waiting 2s, retry {attempt + 1}/15...")
                    time.sleep(2.0)
                    continue
                raise
        if seed is None:
            print("       time-delay never cleared. Power-cycle the cluster and retry.")
            return False
        print(f"       seed = {seed.hex(' ').upper()}")
        if seed != b"\x00\x00\x00\x00":
            key = calculate_key_l1(seed, f.secret)
            print(f"       key  = {key.hex(' ').upper()}")
            f._req(bytes([SID_SECURITY_ACCESS, 0x02]) + key)   # a refusal raises: nothing is written
        print("       security access granted.")
    print(f"[4/6] Writing FDD0 = {val} (2E FD D0 {val:02X})...")
    f.write_did(LANG_DID, bytes([val]))
    print("[5/6] Reading it back...")
    back = f.read_did(LANG_DID)
    if not f.dry and (len(back) < 4 or back[3] != val):
        print(f"       READ-BACK MISMATCH: {back.hex(' ').upper()}")
        return False
    if reset:
        print("[6/6] Resetting the cluster (11 01)...")
        try:
            f.ecu_reset(0x01)
        except (UdsError, NegativeResponse):
            pass
    else:
        print("[6/6] No reset asked: back to the default session (10 01)...")
        try:
            f.session(0x01)
        except (UdsError, NegativeResponse):
            pass
    print(f"Done: FDD0 = {val}. Nothing was erased or flashed.")
    return True


# ----------------------------------------------------------------------------- CLI
def main(argv=None):
    ap = argparse.ArgumentParser(description="Reflash a Geely SX11_A5 instrument cluster over CAN (ISO-TP/UDS).")
    ap.add_argument("app_image", help="app partition image (…_app_0x10040000.bin)")
    ap.add_argument("--sbl", default="driver.bin", help="flash-driver / SBL binary (default: driver.bin)")
    ap.add_argument("--secret", default="31235671", help="4-byte security secret, hex (IPK=31235671)")
    ap.add_argument("--sec-level", type=lambda s: int(s, 0), default=0x11,
                    help="SecurityAccess requestSeed subfunction (sendKey=+1); default 0x11 "
                         "(programming 'Level 11' = 27 11 / 27 12, from the Sunray app)")
    ap.add_argument("--tester-id", default="53554E524159",
                    help="DID F198 value, hex (default 'SUNRAY')")
    ap.add_argument("--flash-addr", type=lambda s: int(s, 0), default=ipk_fw.DEFAULT_FLASH_ADDR)
    ap.add_argument("--erase-size", type=lambda s: int(s, 0), default=None,
                    help=f"bytes to erase; default = computed payload size (1024-aligned, cap {hex(ipk_fw.ERASE_CAP)})")
    ap.add_argument("--sbl-addr", type=lambda s: int(s, 0), default=0x28000800,
                    help="RAM load address for the SBL (default 0x28000800, from the Sunray app)")
    ap.add_argument("--recover", action="store_true",
                    help="cluster left without a program by an interrupted flash: wait for it, then flash")
    ap.add_argument("--after-drop", type=int, default=0, help=argparse.SUPPRESS)
    ap.add_argument("--erased", action="store_true", help=argparse.SUPPRESS)
    ap.add_argument("--interface", default="socketcan",
                    help="transport: j2534/sm2pro (SM2 Pro & other J2534 VCIs), "
                         "obdlink/elm327 (serial), or socketcan/slcan/pcan/... (python-can)")
    ap.add_argument("--j2534-dll", default=None,
                    help="path to the J2534 DLL (else auto-detected from the registry)")
    ap.add_argument("--j2534-name", default=None,
                    help="pick a J2534 device by (partial) registry name, e.g. SM2")
    ap.add_argument("--list-j2534", action="store_true",
                    help="list installed J2534 devices and exit")
    ap.add_argument("--channel", default="can0",
                    help="can0 (socketcan); or serial port for slcan/obdlink: /dev/ttyUSB0, "
                         "/dev/rfcomm0 (Bluetooth), COM5 (Windows)")
    ap.add_argument("--serial-baud", type=int, default=115200,
                    help="serial baud for elm327/obdlink (default 115200; OBDLink USB can go higher)")
    ap.add_argument("--elm-allow-write", action="store_true",
                    help="allow flashing over an ELM/OBDLink serial adapter (experimental, USB only)")
    ap.add_argument("--bitrate", type=lambda s: int(s, 0), default=500000,
                    help="CAN bitrate (default 500000; diagnostic CAN is usually 500k, some are 250k)")
    ap.add_argument("--txid", type=lambda s: int(s, 0), default=0x721, help="tester->IPK CAN id (0x721)")
    ap.add_argument("--rxid", type=lambda s: int(s, 0), default=0x729, help="IPK->tester CAN id (0x729)")
    ap.add_argument("--probe", action="store_true",
                    help="read-only connectivity test (no erase/write); run this first over OBD")
    ap.add_argument("--sec-test", dest="sec_test", action="store_true",
                    help="validate 27 seed/key in programming session (NO erase/write); run after probe")
    ap.add_argument("--did-scan", dest="did_scan", action="store_true",
                    help="READ-ONLY: read every DID in --did-range and save the answers (needs --arm)")
    ap.add_argument("--did-range", default="0000-FFFF", help="hex range for --did-scan, e.g. F100-F1FF")
    ap.add_argument("--did-out", default="did_scan.json", help="output file for --did-scan")
    ap.add_argument("--did-diff", nargs=2, metavar=("A.json", "B.json"),
                    help="compare two --did-scan files (no hardware needed)")
    ap.add_argument("--set-lang", dest="set_lang", choices=["en", "fr", "ar", "show", "restore"],
                    help="3LANG image only: switch language by writing DID FDD0 (no flashing). "
                         "'show' only reads, 'restore' writes back the value saved on first use")
    ap.add_argument("--set-theme", dest="set_theme", metavar="N|NAME|show",
                    help="MULTI image only: choose the day background by number or name "
                         "(themes.json), keeps the language. Same single FDD0 write as --set-lang")
    ap.add_argument("--no-reset", dest="no_reset", action="store_true",
                    help="with --set-lang / --set-theme: do not reset the cluster after the write "
                         "(to see if the change shows without a restart)")
    ap.add_argument("--dump-art", dest="dump_art", choices=["headers", "all"],
                    help="READ-ONLY: copy the cluster's external picture data to the folder 'art' "
                         "(service 0x23 only). 'headers' = sizes only (1-2 min), 'all' = everything")
    ap.add_argument("--art-ids", dest="art_ids", help="with --dump-art all: only these picture ids, e.g. 899,918")
    ap.add_argument("--art-dir", default="art", help="output folder for --dump-art")
    ap.add_argument("--bench-theme", dest="bench_theme", choices=["day", "night"],
                    help="BENCH ONLY: send the head unit's day/night CAN frame (0x2A8) for --seconds")
    ap.add_argument("--seconds", type=float, default=20.0, help="duration for --bench-theme / --sniff")
    ap.add_argument("--sniff", metavar="LOG.csv",
                    help="LISTEN ONLY: log raw CAN for --seconds and print frames whose data changes")
    ap.add_argument("--arm", action="store_true", help="actually transmit the flash (default is dry-run)")
    args = ap.parse_args(argv)

    if args.did_diff:
        return did_diff(*args.did_diff)
    if args.bench_theme:
        return bench_theme(args)
    if args.sniff:
        return sniff(args)

    if args.list_j2534:
        try:
            devs = list_j2534()
        except Exception as e:
            print(f"Could not read J2534 registry ({e}). Are you on Windows with the driver installed?")
            return 2
        if not devs:
            print("No J2534 devices found. Install the driver of your adapter first.")
        else:
            print("Installed J2534 devices:")
            for name, dll in devs:
                print(f"  {name}\n    {dll}")
        return 0

    secret = bytes.fromhex(args.secret)
    tester = bytes.fromhex(args.tester_id)
    if len(secret) != 4:
        ap.error("--secret must be 4 bytes")

    # --- probe mode: read-only, no firmware image needed to be valid ---
    if args.probe:
        if args.app_image.lower() not in ("none", "-", ""):
            try:
                print(ipk_fw.pretty(ipk_fw.parse(args.app_image)), "\n")
            except Exception:
                pass
        if not args.arm:
            print("Probe needs a live bus; re-run with --arm (probe only reads, it does not flash).")
            return 2
        link = make_link(args, dry=False)
        f = IpkFlasher(link, secret, args.sec_level, tester)
        try:
            software = probe(f)
        except (UdsError, NegativeResponse) as e:
            print(f"PROBE FAILED: {e}")
            return 1
        finally:
            link.close()
        return 0 if KNOWN_CLUSTER in software else 3      # 3 = it answers, but it is not the known cluster

    # --- DID scan: read-only sweep of service 0x22 ---
    if args.did_scan:
        if not args.arm:
            print("DID scan needs a live bus; re-run with --arm (it only reads, it never writes).")
            return 2
        lo, hi = (int(x, 16) for x in args.did_range.split("-"))
        if not (0 <= lo <= hi <= 0xFFFF):
            ap.error("--did-range must be like 0000-FFFF")
        link = make_link(args, dry=False)
        f = IpkFlasher(link, secret, args.sec_level, tester)
        try:
            did_scan(f, lo, hi, args.did_out)
        except (UdsError, NegativeResponse) as e:
            print(f"DID SCAN FAILED: {e}")
            return 1
        finally:
            link.close()
        return 0

    # --- security self-test: programming session + 27 seed/key, no erase/write ---
    if args.sec_test:
        if args.app_image.lower() not in ("none", "-", ""):
            try:
                print(ipk_fw.pretty(ipk_fw.parse(args.app_image)), "\n")
            except Exception:
                pass
        if not args.arm:
            print("Security test needs a live bus; re-run with --arm (it only does 27 seed/key, "
                  "no erase/write).")
            return 2
        link = make_link(args, dry=False)
        f = IpkFlasher(link, secret, args.sec_level, tester)
        try:
            ok = sec_test(f)
        except (UdsError, NegativeResponse) as e:
            print(f"SECURITY TEST FAILED: {e}")
            return 1
        finally:
            link.close()
        return 0 if ok else 1

    # --- picture dump: read-only (service 0x23) ---
    if args.dump_art:
        link = make_link(args, dry=not args.arm)
        f = IpkFlasher(link, secret, args.sec_level, tester)
        try:
            dump_art(f, args.app_image, args.art_dir, args.dump_art == "headers",
                     [int(i) for i in args.art_ids.split(",")] if args.art_ids else None)
        except KeyboardInterrupt:
            print("\nStopped. Run it again to continue where it left off.")
        except (UdsError, NegativeResponse) as e:
            print(f"ART DUMP FAILED: {e}")
            return 1
        finally:
            link.close()
        return 0

    # --- language switch for the 3LANG image: one 1-byte DID write, no flashing ---
    if args.set_lang or args.set_theme:
        link = make_link(args, dry=not args.arm)
        f = IpkFlasher(link, secret, args.sec_level, tester)
        if not args.arm:
            print("DRY RUN - nothing is sent. Add --arm to talk to the cluster.\n")
        try:
            ok = set_lang(f, args.set_lang, args.set_theme, reset=not args.no_reset)
        except (UdsError, NegativeResponse) as e:
            print(f"LANGUAGE SWITCH FAILED: {e}\nNothing else was sent.")
            return 1
        finally:
            link.close()
        return 0 if ok else 1

    fw = ipk_fw.parse(args.app_image)
    print(ipk_fw.pretty(fw))
    print()
    if not fw.is_valid:
        print("Refusing: firmware image failed validation.")
        return 2

    with open(args.sbl, "rb") as fh:
        sbl = fh.read()
    # The Sunray app refuses its own SBL unless CRC32==0xA26A7CB3 ("Embedded flash driver is
    # corrupted"). Mirror that check so a wrong/truncated driver.bin can never be uploaded.
    import zlib as _zlib
    sbl_crc = _zlib.crc32(sbl) & 0xFFFFFFFF
    SBL_EXPECTED_CRC = 0xA26A7CB3
    if sbl_crc != SBL_EXPECTED_CRC:
        print(f"Refusing: SBL (driver.bin) CRC32 0x{sbl_crc:08X} != expected 0x{SBL_EXPECTED_CRC:08X}. "
              "Wrong or corrupted flash-driver file.")
        return 2
    # erase size = the app's z.m (payload length, 0xFF-trimmed + 1024-aligned); matches the
    # transfer length so the cluster CRCs exactly what we wrote.
    erase_size = args.erase_size if args.erase_size is not None else fw.erase_size
    if erase_size % 4:
        print(f"warning: erase-size 0x{erase_size:X} is not 4-byte aligned")

    dry = not args.arm
    print("=== DRY RUN (no CAN traffic) ===" if dry else "=== ARMED — WILL WRITE TO THE CLUSTER ===")
    is_elm = args.interface.lower() in ("elm327", "obdlink", "elm", "stn")
    if not dry and is_elm and not args.elm_allow_write:
        print("Refusing to flash over an ELM/OBDLink serial adapter without --elm-allow-write.\n"
              "  Multi-frame block sends need an STN-based OBDLink (SX/EX/MX+), are slow, and are\n"
              "  unverified here; Bluetooth is not suitable. Prefer a raw-CAN adapter (slcan/PCAN)\n"
              "  for the write, or pass --elm-allow-write to proceed at your own risk (USB only).")
        return 2
    sbl_addr = args.sbl_addr if args.sbl_addr is not None else 0x28000800

    resumed = args.after_drop > 0 and not dry
    try:
        link = link_after_drop(args) if resumed else make_link(args, dry=dry)
    except UdsError as e:
        if not resumed:
            raise
        print(f"\nFLASH ABORTED: {e}")
        return 1
    recover = args.recover or resumed
    skip_erase = args.erased and resumed
    lost = False
    f = IpkFlasher(link, secret, args.sec_level, tester)
    f.blank = skip_erase
    try:
        if args.recover and not isinstance(link, J2534Link):
            raise UdsError("--recover needs a J2534 adapter (SM2 Pro, OpenPort)")
        rounds = 3 if recover and not dry else 1
        for left in range(rounds - 1, -1, -1):
            try:
                if recover and not dry:
                    wait_for_cluster(f, 180)
                flash(fw, sbl, f, flash_addr=args.flash_addr, erase_size=erase_size, sbl_addr=sbl_addr,
                      recover=recover, skip_erase=skip_erase)
                break
            except (ClusterSilent, AdapterLost):
                raise
            except UdsError as e:
                if not left:
                    raise
                skip_erase = False
                print(f"\nStopped: {e}\nStarting again from the beginning ({left} more).\n", flush=True)
                time.sleep(3)
                link.drain()
    except AdapterLost as e:
        print(f"\nADAPTER LOST: {str(e).splitlines()[0]}")
        lost = True
    except (UdsError, NegativeResponse) as e:
        print(f"\nFLASH ABORTED: {e}")
        return 1
    finally:
        link.close()
    if lost and f.verified:
        print("The whole image is in and checked. Put the 12 V of the cluster off for 10 seconds and on again.")
        return 0
    if lost:
        # erased by an earlier run and lost again before the first block: still blank
        if args.after_drop >= MAX_DROPS:
            print(f"The adapter was lost {MAX_DROPS + 1} times. Other USB cable, other PC or other adapter.\n"
                  "The cluster stays black until a flash goes through; it is not dead.")
            return 1
        print(f"Going on by itself ({args.after_drop + 1}/{MAX_DROPS}).", flush=True)
        return go_on_after_drop(list(sys.argv[1:] if argv is None else argv), args, f.erased or f.blank)
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except UdsError as error:             # no driver, no adapter: a plain message is enough
        print(f"STOPPED: {error}")
        sys.exit(1)
