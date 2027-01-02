#!/usr/bin/env -S uv run --script
# Copyright (C) 2027 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
# /// script
# requires-python = ">=3.9"
# dependencies = []
# ///

"""Build-time DEX and resource patcher for lmi's 307 MiuiCamera APK.

Applies targeted, byte-verified compatibility fixes for lmi on AOSP:
1. classes.dex:
   - Restore the zero-version branch of Lc0/a;->b()Z so video preview does not
     instantiate MIUI's missing AudioParaManger.
   - Route four unsupported legacy shineType branches ("4", "6", "9", "11") in
     Lf1/h1;.c to the supported BeautySmoothLevelFragment ("2"),
     because lmi's HAL lacks HAL JSON beauty (optionconfig.supported).
2. classes2.dex (emitted as classes3.dex):
   - Read the static beautyVersion characteristic in Lza/c;.n without requiring
     that it also be a writable capture request key. Leave the request keys alone.
   - Bypass the Spreadtrum-only gate (Lcd/c;.l) in Lza/q1;.k and
     Lza/p1;.onCaptureCompleted so still capture waits for and attaches
     TotalCaptureResult whenever Leica watermark (Lza/q1;.C) is enabled.
3. Leica watermark DEX (emitted as classes2.dex):
   - Supplies the JPEG-capable replacement Lna/c; ahead of classes3.dex in ART's
     multidex lookup order, shifting original classes2..7.dex to classes3..8.dex.
4. Restore the missing ic_cv_logo drawables from the same OTA's MiuiExtraPhoto.
"""

from __future__ import annotations

import hashlib
import struct
import sys
import zlib
from dataclasses import dataclass
from typing import Final
from zipfile import ZipFile, ZipInfo

CLASSES1_SHA256: Final = (
    "505aeb0b1f556e5f3dc5d9449a717468c77bdf28f0403b0543771ea0818b157a"
)
CLASSES2_SHA256: Final = (
    "920120a90554174575156c4f28d8c9c06fc5196824cf5fa73802d9ad697249c3"
)
RESOURCES_SHA256: Final = (
    "7cc5177fefa53a08fa0b4a8c900e8da6e1b7a8e7c016f14c41d1276bea290b09"
)
LOGO_SHA256: Final = "eaa6a2f15e4bd32aeddf9b8df3c3b2d3cdc2fda1c08c94ec53d335156082114a"
LOGO_PATHS: Final = (("res/CKx.xml", "res/CK.webp"), ("res/Mi5.xml", "res/Mi.webp"))
ORIG_DEX_COUNT: Final = 7
ARG_COUNT: Final = 5


@dataclass(frozen=True)
class BytePatch:
    """A fixed-size DEX edit and the surrounding instructions it requires."""

    label: str
    offset: int
    expected: bytes
    patch_offset: int
    replacement: bytes


CLASSES1_PATCHES: Final[tuple[BytePatch, ...]] = (
    # Lc0/a;->b()Z, pc 0x000c: zero version must not enable AudioParaManger.
    BytePatch(
        label="Lc0/a;->b()Z",
        offset=0x649F70,
        expected=bytes.fromhex("3800 0400 1210 2802 1210 0f00"),
        patch_offset=0x649F70 + 8,
        replacement=bytes.fromhex("1200"),  # const/4 v0, 0
    ),
    # Lf1/h1;.c mode 161 (pc 033f): if-eqz v1, +0x22 -> goto/16 +0x22 (shineType "2")
    BytePatch(
        label="Lf1/h1;.c mode 161",
        offset=0x7C473A,
        expected=bytes.fromhex("3801 2200"),
        patch_offset=0x7C473A,
        replacement=bytes.fromhex("2900 2200"),
    ),
    # Lf1/h1;.c mode 183 (pc 04d6): if-eqz v2, +0x38 -> goto/16 +0x38 (shineType "2")
    BytePatch(
        label="Lf1/h1;.c mode 183",
        offset=0x7C4A68,
        expected=bytes.fromhex("3802 3800"),
        patch_offset=0x7C4A68,
        replacement=bytes.fromhex("2900 3800"),
    ),
    # Lf1/h1;.c front photo 163 (pc 05f9): go to the shineType "2" branch.
    BytePatch(
        label="Lf1/h1;.c front 163",
        offset=0x7C4CAE,
        expected=bytes.fromhex("3903 2b01"),
        patch_offset=0x7C4CAE,
        replacement=bytes.fromhex("2900 2b01"),
    ),
    # Lf1/h1;.c pc 019e: load the same "2" as h1.u() for the front night
    # item at pc 08ae. Keep the panel instead of dropping its only entry.
    BytePatch(
        label="Lf1/h1;.c front 173",
        offset=0x7C43F8,
        expected=bytes.fromhex("1a0e 5109"),
        patch_offset=0x7C43F8,
        replacement=bytes.fromhex("1a0e 8f09"),
    ),
)

CLASSES2_PATCHES: Final[tuple[BytePatch, ...]] = (
    # CameraCharacteristics contains beautyVersion=3 on lmi. The AOSP request
    # key list does not; let the donor's null-aware characteristic reader run.
    BytePatch(
        label="Lza/c;.n read beautyVersion",
        offset=0x8B2160,
        expected=bytes.fromhex("6e20 e9f7 1200 0a01 3801 0b00"),
        patch_offset=0x8B2168,
        replacement=bytes.fromhex("0000 0000"),
    ),
    # Lza/q1;.k (pc 001a..0022): sget-boolean v1, Lcd/c;.l; if-eqz v1, +8 -> nop; nop
    BytePatch(
        label="Lza/q1;.k wait capture result for Leica",
        offset=0x8DCDD4,
        expected=bytes.fromhex("6301 7a0c 3801 0800 5531 defc"),
        patch_offset=0x8DCDD8,
        replacement=bytes.fromhex("0000 0000"),
    ),
    # Lza/p1;.onCaptureCompleted (pc 00ac): keep the Leica check at pc 00ae.
    BytePatch(
        label="Lza/p1;.onCaptureCompleted attach capture result for Leica",
        offset=0x8DBF4C,
        expected=bytes.fromhex("6308 7a0c 3808 0c00 5568 defc"),
        patch_offset=0x8DBF50,
        replacement=bytes.fromhex("0000 0000"),
    ),
)


def apply_patches(
    dex: bytearray,
    expected_sha256: str,
    patches: tuple[BytePatch, ...],
    name: str,
) -> bytes:
    """Verify hash and context bytes, apply all patches, and update DEX checksums."""
    digest = hashlib.sha256(dex).hexdigest()
    if digest != expected_sha256:
        sys.exit(
            f"Unexpected MiuiCamera {name} SHA-256 ({digest}): review patches first",
        )

    for p in patches:
        if not dex.startswith(p.expected, p.offset):
            sys.exit(f"Unexpected bytecode at {name} {p.label} (0x{p.offset:x})")
        dex[p.patch_offset : p.patch_offset + len(p.replacement)] = p.replacement

    # DEX requires a SHA-1 of the body, then Adler-32 including that digest.
    dex[12:32] = hashlib.sha1(dex[32:], usedforsecurity=False).digest()
    struct.pack_into("<I", dex, 8, zlib.adler32(dex[12:]))
    return bytes(dex)


def camera_resources(source: ZipFile) -> bytes:
    """Redirect both white XML placeholders without moving string pool offsets."""
    table = source.read("resources.arsc")
    if hashlib.sha256(table).hexdigest() != RESOURCES_SHA256:
        sys.exit("Unexpected MiuiCamera resource table: recheck Leica drawable IDs")
    for old, new in LOGO_PATHS:
        if old not in source.namelist() or new in source.namelist():
            sys.exit(f"Unexpected MiuiCamera drawable layout: {old} -> {new}")
        if len(old) != len(new) or table.count(old.encode()) != 1:
            sys.exit(f"Invalid resource string substitution: {old} -> {new}")
        table = table.replace(old.encode(), new.encode())
    return table


def main() -> None:
    """Emit patched resources and reindexed DEX files for merge_zips."""
    if len(sys.argv) != ARG_COUNT:
        sys.exit(
            "Usage: lmi_camera_patch_dex.py base.apk leica.jar extra.apk patch.zip",
        )
    _, apk_path, leica_jar_path, extra_path, output_path = sys.argv

    with ZipFile(extra_path) as extra:
        logo = extra.read("assets/cloud_watermark/leica/88/leica.webp")
    if hashlib.sha256(logo).hexdigest() != LOGO_SHA256:
        sys.exit("Unexpected MiuiExtraPhoto Leica artwork")

    with ZipFile(leica_jar_path) as leica_jar:
        leica_dex = leica_jar.read("classes.dex")
    if not leica_dex.startswith(b"dex\n"):
        sys.exit("leica_dex.jar does not contain a valid classes.dex")

    with ZipFile(apk_path) as source:
        table = camera_resources(source)
        expected = ["classes.dex"]
        expected.extend(f"classes{i}.dex" for i in range(2, ORIG_DEX_COUNT + 1))
        actual = [
            n
            for n in source.namelist()
            if n.startswith("classes") and n.endswith(".dex")
        ]
        if sorted(actual) != expected:
            sys.exit("Unexpected MiuiCamera DEX layout")
        patched_dex1 = apply_patches(
            bytearray(source.read("classes.dex")),
            CLASSES1_SHA256,
            CLASSES1_PATCHES,
            "classes.dex",
        )
        patched_dex2 = apply_patches(
            bytearray(source.read("classes2.dex")),
            CLASSES2_SHA256,
            CLASSES2_PATCHES,
            "classes2.dex",
        )
        trailing = [
            (i + 1, source.read(f"classes{i}.dex"))
            for i in range(3, ORIG_DEX_COUNT + 1)
        ]

    with ZipFile(output_path, "w") as target:
        target.writestr(ZipInfo("resources.arsc"), table)
        for _, path in LOGO_PATHS:
            target.writestr(ZipInfo(path), logo)
        target.writestr(ZipInfo("classes.dex"), patched_dex1)
        target.writestr(ZipInfo("classes2.dex"), leica_dex)
        target.writestr(ZipInfo("classes3.dex"), patched_dex2)
        for new_idx, payload in trailing:
            target.writestr(ZipInfo(f"classes{new_idx}.dex"), payload)


if __name__ == "__main__":
    main()
