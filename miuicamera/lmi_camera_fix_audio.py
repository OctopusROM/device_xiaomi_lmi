#!/usr/bin/env -S uv run --script
# Copyright (C) 2027 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
# /// script
# requires-python = ">=3.9"
# dependencies = []
# ///

# ─── How to run ───
# 1. Install uv (if not installed):
#      curl -LsSf https://astral.sh/uv/install.sh | sh
# 2. Run directly (no venv, no pip install needed):
#      uv run lmi_camera_fix_audio.py base.apk audio.zip
# 3. Or make executable and run:
#      chmod +x lmi_camera_fix_audio.py && ./lmi_camera_fix_audio.py base.apk audio.zip
# ──────────────────
"""Restore the unsupported branch of the 307 camera's AI audio probe."""

from __future__ import annotations

import hashlib
import struct
import sys
import zlib
from typing import Final
from zipfile import ZipFile, ZipInfo

DEX_SHA256: Final = "505aeb0b1f556e5f3dc5d9449a717468c77bdf28f0403b0543771ea0818b157a"


def main() -> None:
    """Emit only the corrected primary DEX for merge_zips."""
    _, apk, output = sys.argv
    with ZipFile(apk) as source:
        dex = bytearray(source.read("classes.dex"))

    # Lc0/a;->b()Z, pc 0x000c: if-eqz v0, +4; const/4 v0, 1; goto +2;
    # const/4 v0, 1; return v0. A zero version must not enable AudioParaManger.
    branch = bytes.fromhex("3800 0400 1210 2802 1210 0f00")
    offset = 0x649F70
    digest = hashlib.sha256(dex).hexdigest()
    if digest != DEX_SHA256 or not dex.startswith(branch, offset):
        sys.exit("Unexpected MiuiCamera DEX: review the AI audio probe before porting")
    dex[offset + 8 : offset + 10] = bytes.fromhex("1200")  # const/4 v0, 0

    # DEX requires a SHA-1 of the body, then Adler-32 including that digest.
    dex[12:32] = hashlib.sha1(dex[32:], usedforsecurity=False).digest()
    struct.pack_into("<I", dex, 8, zlib.adler32(dex[12:]))
    with ZipFile(output, "w") as target:
        target.writestr(ZipInfo("classes.dex"), bytes(dex))


if __name__ == "__main__":
    main()
