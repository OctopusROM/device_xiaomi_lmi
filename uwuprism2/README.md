# uwuPrism2 on lmi

Prebuilt `arm64-v8a` release APK of
[uwuAOSP/platform_packages_apps_uwuPrism2](https://github.com/uwuAOSP/platform_packages_apps_uwuPrism2)
(`uwu-17.0` commit `e8b7d8ae4087e8429e5546fc2e7587457f427729`), providing
on-device PP-OCRv6 text extraction and screenshot/image editing.

## Why prebuilt

On Android 16 (`android-16.0.0_r4` / LineageOS 23.2 / AxionOS), building
upstream `uwuPrism2` directly from source via Soong has two incompatibilities:

1. `prebuilts/sdk/current/androidx` ships `material3-android:1.4.0-alpha17`,
   which lacks `TooltipAnchorPosition` used in `EditorScreen.kt:818`.
2. Upstream depends on `onnxruntime-android`, `libonnxruntime`, and
   `libonnxruntime4j_jni` from `uwuAOSP/platform_vendor_uwu-prebuilts`, whose
   `cronet/Android.bp` collides with AOSP/Axion `external/cronet`.

Importing an unsigned `arm64-v8a` Gradle release APK built against SDK 36
(`material3:1.5.0-alpha13`, `onnxruntime-android:1.22.0`) keeps the integration
self-contained in `device/xiaomi/lmi` and lets Soong sign it with the ROM's
default certificate (`default_dev_cert: true`) under `/product/app/uwuPrism2`.

## Build adjustments over upstream `e8b7d8ae4087`

1. `app/src/main/java/org/uwuaosp/prism2/EditorActivity.kt`: treat explicit
   `Intent.ACTION_VIEW` with non-null `intent.data` as edit launch
   (`launchedForEdit = intent.action == Intent.ACTION_EDIT || (intent.action == Intent.ACTION_VIEW && intent.data != null)`),
   because Android 16 SystemUI dispatches `ACTION_VIEW` when tapping the
   screenshot preview thumbnail (while Android 17 uses `ACTION_EDIT`).
2. `app/build.gradle`:
   - Remove `signingConfig signingConfigs.debug` from `release` so the stored
     APK is cleanly unsigned before Soong signs it.
   - Set `androidResources { noCompress += 'onnx' }` and
     `packaging { jniLibs { useLegacyPackaging false } }` to match upstream
     `Android.bp` (`aaptflags: ["-0", "onnx"]`, `use_embedded_native_libs: true`
     / `android:extractNativeLibs="false"`), required for loading embedded JNI
     libraries directly from `/product/app/`.

## Reproducing the APK

```bash
./gradlew -PprismAbi=arm64-v8a assembleRelease --no-daemon
```

- Output: `app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk`
- Installed as: `uwuprism2/uwuPrism2.apk`
- SHA-256: `73b5abb81e51e570d2ff5bf57d7fd0bf6cb6c30844708372447be9237c3f7e9e`
