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
At build time `lmi_camera_patch_dex.py` applies targeted, byte-verified DEX
patches to the donor APK while leaving the original APK parts unchanged:

- `classes.dex`: restores the zero-version branch of `Lc0/a;->b()Z` so video
  preview does not instantiate MIUI's missing `AudioParaManger`, and redirects
  four legacy beauty `shineType` branches (`"4"`, `"6"`, `"9"`, `"11"`) in
  `Lf1/h1;.c` that require HAL JSON beauty (`optionconfig.supported`), which
  lmi's HAL does not implement.
- `classes2.dex` (reindexed to `classes3.dex`): `Lza/c;.n` queries the
  static `com.xiaomi.camera.supportedfeatures.beautyVersion` characteristic
  directly. It is 3 on lmi, but is not a writable capture request key. The
  donor mistook its absence from the request list for version 2 and emitted
  type `"1"`, which `FragmentBeauty` rejects. Other request keys are unchanged.
  `Lza/q1;.k` and `Lza/p1;.onCaptureCompleted` also wait for and attach
  `TotalCaptureResult` for the app's Leica watermark path on Qualcomm.
- `leica_watermark/` (`lmi_camera_leica_dex`, emitted as `classes2.dex` ahead
  of `classes3.dex`): provides a JPEG-capable `na.c` so app-side Leica
  watermarking runs on lmi's HAL JPEG still captures (decoding JPEG to I420,
  preserving EXIF orientation and focal/exposure metadata, and updating output
  dimensions) without altering `Llmi;.o6()` (`Lcd/b;.v2()`) for other
  subsystems. The Java stubs are compile-time dependencies only.
- For single JPEGs (`shotType=0`), `n8.a.g` skips the donor's JPEG filter
  path on Qualcomm. The YUV processor needs a hardware buffer and the JPEG
  builder `n8.a.e` drops the punch-in item. `na.StillWatermark` instead
  uses the shot's `ph.r` flags, device and time renderers (`oa.a`, `oa.b`)
  and the selected punch-in bitmap (`Q.m`) with its capture coordinates.
  It draws in display coordinates and retains the encoded dimensions and
  EXIF rotation. Disabled, Leica, non-JPEG and parallel shots bypass it.
  Keep the template owned by the preview; do not query location on save.
- Keep the donor resource table and both copies of `res/CKx.xml` and
  `res/Mi5.xml`. Android's default `Resources` only sees white placeholders.
  MiuiCamera's `af.d.getDrawable` resolves `ic_cv_logo` (menu preview) and
  `ic_cv_logo_p3` (P3 JPEG) via `df.a` under `assets/obfu_res/`. Changing
  either path breaks that lookup. The genrule checks the **merged** APK;
  to check a built or pulled APK separately, run
  `python3 miuicamera/lmi_camera_patch_dex.py --check-resources MiuiCamera.apk`.

Recheck the patched offsets, callers, stub signatures, resource paths and
image before accepting new donor hashes.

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

In Photo and Portrait, open the beauty/filter panel on both cameras, move
the smoothing slider, select a filter and return to preview. Check front
Night mode as well. There should be no `unknown beauty type` exception.
Choose Leica watermark and verify the preview and a saved rear-camera
JPEG in the gallery: look for the red badge, model, focal length, aperture,
shutter and ISO. Check portrait/landscape rotation, square crop and a second
shot with watermark off. The second image must not have a border.

In normal Photo mode, check the original saved JPEG, not just the viewfinder:
try Standard with device only, time only and both, then Punch-in with two
different templates. Test top and bottom positions in portrait and landscape.
Switch back to Leica and Off to rule out leftover layers.

The camera's optional MIUI CameraOpt service is not part of AOSP. This
donor does not declare the AIDL MiSys service used to write custom watermark
files under persist; its older HIDL services do not implement that interface.
Do not grant apps direct access to calibration storage. The donor also lacks
the optional MEIN slow-motion backend and some alternate portrait backends.
