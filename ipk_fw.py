#!/usr/bin/env python3
"""
ipk_fw.py — Parser / validator for Geely SX11_A5 instrument-cluster (IPK) app images.

Recovered from the Sunray app's firmware model (z1.z "ParsedFirmware") and confirmed
against a real image (ipk_SX11A5_..._app_0x10040000.bin).

Header layout (0x100 bytes, big-endian multi-byte fields), observed:
  0x00  u32  magic              = 0x55555555
  0x04  u32  flags/format       (e.g. 0x00FF0B00)
  0x08  u32  stored checksum    (the value the cluster's CRC routine 0x0202 must match)
  0x0C  u32  0xFFFFFFFF (pad)
  0x10  ...  format/version words
  0x20  str  software version   ("V01.00.12.Rel01")
  0x30  str  part/serial        ("8892922938")
  0x40  str  drawing no         ("0007211C20/AA")
  0x70  str  hw/display ver     ("V3.4")
  0x80  str  supplier part no   ("900006099")
  0x90  str  MODEL              ("GEELY_SX11_A5")   <- must match the cluster
  0x100 ...  payload: Cortex-M image, loaded at flashAddress (0x10040000)

This module does NOT talk to hardware. It only reads and checks a file.
"""
from __future__ import annotations
import struct
import zlib
from dataclasses import dataclass, field

MAGIC = 0x55555555
HEADER_LEN = 0x100
DEFAULT_FLASH_ADDR = 0x10040000
# Payload / erase sizing, recovered byte-for-byte from the app's parser y1.h.a:
#   m02      = file[0 : min(len, 0x3D0000)]            (the WHOLE file, header included)
#   i9       = crcRegionLength = little-endian u32 @ offset 4
#   trimLen  = file length after trimming the trailing 0xFF bytes
#   min      = min( roundUp1024( max(i9+256, max(trimLen, 1024)) ), 0x3D0000 )
#   payload  = m02[0:min]  (0xFF-padded if shorter)    -> flashed verbatim at 0x10040000
#   eraseSize= min (or 0x3D0000-1 if min == 0x3D0000)
#   crc      = zlib.crc32(payload)                     (java.util.zip.CRC32 == zlib)
ERASE_CAP = 0x3D0000          # app cap: Math.min(..., 3997696)
ERASE_ALIGN = 1024


def _cstr(b: bytes, off: int, n: int) -> str:
    raw = b[off:off + n]
    z = raw.find(b"\x00")
    if z >= 0:
        raw = raw[:z]
    return raw.decode("latin-1", "replace").strip()


@dataclass
class ParsedFirmware:
    file_name: str
    raw_file_size: int
    magic_valid: bool
    model: str
    model_valid: bool
    sw_version: str
    part_number: str
    drawing_no: str
    hw_version: str
    supplier_no: str
    flash_address: int
    header_stored_crc: int          # little-endian u32 at 0x08 (app's header CRC region check)
    header_crc_valid: bool = False
    crc_region_len: int = 0         # i9 = little-endian u32 at 0x04
    payload: bytes = field(repr=False, default=b"")   # == app's bArr2 (flashed verbatim)
    erase_size: int = 0             # == app's z.m (RoutineControl FF00 size)
    transfer_crc: int = 0           # == app's z.n = zlib.crc32(payload); sent to routine 0x0202
    errors: list = field(default_factory=list)
    warnings: list = field(default_factory=list)

    @property
    def is_valid(self) -> bool:
        return self.magic_valid and self.model_valid and self.header_crc_valid and not self.errors


def parse(path: str, expected_model: str = "GEELY_SX11_A5") -> ParsedFirmware:
    with open(path, "rb") as f:
        data = f.read()

    errors, warnings = [], []
    if len(data) < HEADER_LEN + 0x1000:
        errors.append(f"file too small ({len(data)} bytes)")

    magic = struct.unpack_from(">I", data, 0x00)[0] if len(data) >= 4 else 0
    magic_valid = (magic == MAGIC)
    if not magic_valid:
        errors.append(f"bad magic 0x{magic:08X} (expected 0x{MAGIC:08X})")

    # The app reads multi-byte header fields LITTLE-endian (x4.a.m):
    crc_region_len = struct.unpack_from("<I", data, 0x04)[0] if len(data) >= 0x08 else 0  # i9
    stored_crc = struct.unpack_from("<I", data, 0x08)[0] if len(data) >= 0x0C else 0       # m6
    model = _cstr(data, 0x90, 0x20)
    model_valid = (model == expected_model)
    if not model_valid:
        errors.append(f"model '{model}' != expected '{expected_model}'")

    # --- replicate y1.h.a payload / erase / CRC sizing exactly ---------------
    # m02 = whole file, capped at 0x3D0000 (the app's app-image branch, magic @ offset 0)
    m02 = data[:min(len(data), ERASE_CAP)]

    # header CRC region check: zlib CRC32 over m02[256 : 256+i9] must equal stored_crc
    header_crc_valid = False
    if 0 < crc_region_len and 0x100 + crc_region_len <= len(m02):
        computed = zlib.crc32(m02[0x100:0x100 + crc_region_len]) & 0xFFFFFFFF
        header_crc_valid = (computed == stored_crc)
        if not header_crc_valid:
            errors.append(f"header CRC mismatch: stored 0x{stored_crc:08X}, computed 0x{computed:08X}")
    else:
        errors.append(f"invalid header CRC region length 0x{crc_region_len:X}")

    # trim trailing 0xFF, then round the transfer/erase length up to 1024, capped at 0x3D0000
    length = len(m02) - 1
    while length >= 0 and m02[length] == 0xFF:
        length -= 1
    trimmed_len = length + 1
    size = min(((max(crc_region_len + 0x100, max(trimmed_len, ERASE_ALIGN)) + ERASE_ALIGN - 1)
                // ERASE_ALIGN) * ERASE_ALIGN, ERASE_CAP)
    if len(m02) >= size:
        payload = m02[:size]
    else:
        payload = m02 + b"\xff" * (size - len(m02))
    erase_size = ERASE_CAP - 1 if len(payload) == ERASE_CAP else len(payload)
    transfer_crc = zlib.crc32(payload) & 0xFFFFFFFF

    fw = ParsedFirmware(
        file_name=path.rsplit("/", 1)[-1],
        raw_file_size=len(data),
        magic_valid=magic_valid,
        model=model,
        model_valid=model_valid,
        sw_version=_cstr(data, 0x20, 0x10),
        part_number=_cstr(data, 0x30, 0x10),
        drawing_no=_cstr(data, 0x40, 0x10),
        hw_version=_cstr(data, 0x70, 0x10),
        supplier_no=_cstr(data, 0x80, 0x10),
        flash_address=DEFAULT_FLASH_ADDR,
        header_stored_crc=stored_crc,
        header_crc_valid=header_crc_valid,
        crc_region_len=crc_region_len,
        payload=payload,                 # flashed verbatim at 0x10040000 (header INCLUDED)
        erase_size=erase_size,
        transfer_crc=transfer_crc,
        errors=errors,
        warnings=warnings,
    )

    # Sanity on the Cortex-M vector table (it sits at file offset 0x100, after the header):
    if len(payload) >= HEADER_LEN + 8:
        sp, reset = struct.unpack_from("<II", payload, HEADER_LEN)
        if not (0x20000000 <= sp <= 0x2FFFFFFF):
            warnings.append(f"vector-table SP 0x{sp:08X} not in SRAM range")
        if not (fw.flash_address <= reset <= fw.flash_address + len(payload)):
            warnings.append(f"reset vector 0x{reset:08X} outside app region")
    return fw


def pretty(fw: ParsedFirmware) -> str:
    lines = [
        f"file            : {fw.file_name} ({fw.raw_file_size} B / 0x{fw.raw_file_size:X})",
        f"magic           : {'OK 0x55555555' if fw.magic_valid else 'BAD'}",
        f"model           : {fw.model}  [{'OK' if fw.model_valid else 'MISMATCH'}]",
        f"sw version      : {fw.sw_version}",
        f"part number     : {fw.part_number}",
        f"drawing no      : {fw.drawing_no}",
        f"hw version      : {fw.hw_version}",
        f"supplier no     : {fw.supplier_no}",
        f"flash address   : 0x{fw.flash_address:08X}  (payload flashed verbatim, header included)",
        f"payload size    : {len(fw.payload)} B (0x{len(fw.payload):X})  [0xFF-trimmed + 1024-aligned]",
        f"erase size      : {fw.erase_size} B (0x{fw.erase_size:X})  (RoutineControl FF00)",
        f"header CRC      : 0x{fw.header_stored_crc:08X}  region 0x{fw.crc_region_len:X}  [{'OK' if fw.header_crc_valid else 'BAD'}]",
        f"transfer CRC32  : 0x{fw.transfer_crc:08X}  (sent to cluster routine 0x0202)",
        f"VALID           : {fw.is_valid}",
    ]
    for e in fw.errors:
        lines.append(f"  ERROR  : {e}")
    for w in fw.warnings:
        lines.append(f"  warning: {w}")
    return "\n".join(lines)


if __name__ == "__main__":
    import sys
    if len(sys.argv) < 2:
        print("usage: python3 -I ipk_fw.py <app_image.bin>")
        raise SystemExit(2)
    print(pretty(parse(sys.argv[1])))
