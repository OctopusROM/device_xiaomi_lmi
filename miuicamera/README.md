# lmi Camera

The device tree contains the camera payload. Do not sync a separate camera
vendor project: its Android.mk installs links for a different APK. Normal
ROM builds do not require extraction.

Source: `lmi-ota_full-OS3.0.307.0.WAFCNXM-user-16.0-ebcbd6752c-2in1.zip`
(SHA-256 `a518bcec15f6c2d46597d29f5b4ebc31f6a3b6e745201ec3c6ac080ac032461b`).
This is a port, not an authenticated Xiaomi release. MiuiCamera 6.1.000320.1
has an invalid upstream v3 digest and selects the `lmi` camera profile
explicitly. Keep both device feature files and the existing variant and
camera HAL handling. Do not sign this APK with the platform certificate.
Both apps use the ROM's default app certificate; check the package signing
transition and permissions when upgrading an existing installation.

## Reproduce the inputs

In an empty directory with `OTA` set to the archive's absolute path and
`DEVICE` to the device tree, use Android sparse/LP tools, erofs-utils,
Info-ZIP and patchelf (tested with 0.19.3):

```bash
unzip "$OTA" 'images/super.img.*'
simg2img images/super.img.{0..10} super.img
mkdir partitions dump
lpunpack super.img partitions
for p in product system_ext; do
    fsck.erofs --extract="dump/$p" "partitions/$p.img"
done
bash "$DEVICE/miuicamera/import.sh" dump imported
(cd imported && sha256sum -c "$DEVICE/miuicamera/SHA256SUMS")
```

Compare `imported/{miuicamera,extraphoto}` against the corresponding device
directories. The importer verifies all three source APKs, trims trailing
space in the two feature XMLs and splits the camera into two Git-sized
pieces. Soong rejoins them and merges the OCR provider from MiuiScanner
and the AI vision provider and MNN from MiuiExtraPhoto into the camera APK.
At build time `lmi_camera_fix_audio.py` restores the zero-version branch
of `Lc0/a;->b()Z` in the primary DEX. Otherwise even a negative capability
probe makes video preview instantiate MIUI's missing `AudioParaManger`.
The original APK parts remain unchanged. Recheck the method and its callers
before accepting a new DEX hash; the fix must not disable supported versions.

MiuiExtraPhoto 2.2.0.1.0 contains its own document JNI and needs the matching
`gson.jar`. The system-side camera JNI and postprocessing client are from
`system_ext/lib64`. The importer drops only the obsolete `libhidltransport.so`
dependency from the postprocessing client; `libhidlbase.so` stays linked.
Do not replace the device's fixed-up vendor libraries.

## Device checks

Build `MiuiCamera MiuiExtraPhoto` and a complete `lineage_lmi` image. On
both lmi and lmipro, test first launch without MIUI Security Center, front
camera pop-up and recording, rear photo capture and lens switching, portrait,
slow motion, document/ID-card editing, watermarks and reopening saved photos.
Check linker errors, permission denials and camera provider crashes.
In particular, switch from Photo to Video (1080p30) before pressing Record.
Check that the preview and controls become active, then record a short clip
and play it back with sound.

The camera's optional MIUI CameraOpt service is not part of AOSP. This
donor does not declare the AIDL MiSys service used to write custom watermark
files under persist; its older HIDL services do not implement that interface.
Do not grant apps direct access to calibration storage. The donor also lacks
the optional MEIN slow-motion backend and some alternate portrait backends.
