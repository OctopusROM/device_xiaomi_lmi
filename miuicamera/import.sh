#!/bin/bash
# SPDX-License-Identifier: Apache-2.0
#
# Run with an empty output directory. Input is an unpacked lmi OS3.0.307.0
# product/ and system_ext/ tree, not a mounted or running device.
set -euo pipefail
export TZ=UTC

src=$(realpath "${1:?usage: bash import.sh <dump> <new-output-directory>}")
out=${2:?missing output directory}
mkdir "$out"
cd "$out"
mkdir -p miuicamera/{device_features,lib64} extraphoto

camera=$src/product/priv-app/MiuiCamera/MiuiCamera.apk
extra=$src/product/priv-app/MiuiExtraPhoto/MiuiExtraPhoto.apk
scanner=$src/product/data-app/MiuiScanner/MiuiScanner.apk
client=$src/system_ext/lib64/libmicampostproc_client.so
printf '%s  %s\n' \
    a4184926f87f7176265d7bfc7abfb5ed6bebdce698439c68742c8339dfaf047e "$camera" \
    3d4be1b1fa75d32fcf236fde266ba75db4dda871705c7e23baa3537fe11d7697 "$extra" \
    bdad5d59f8d792f91e9e0b8c22aea470dc29012e177ea353ad23ed725d075bb8 "$scanner" \
    337fd36d5ca4921b8b7fca7be05b706b17f445492a58964c35fd8853766717c2 "$client" \
    | sha256sum -c -

# Keep each Git object below 100 MiB, without modifying the donor APK.
split -d -b 90M "$camera" miuicamera/MiuiCamera.apk.
cp "$extra" "$src/system_ext/framework/gson.jar" extraphoto/
cp "$src/system_ext/lib64/"{libcamera_algoup_jni.xiaomi,libcamera_mianode_jni.xiaomi,vendor.xiaomi.hardware.campostproc@1.0}.so miuicamera/lib64/
# Android 16 provides the HIDL symbols in libhidlbase, not the empty
# libhidltransport compatibility stub. Never modify the input dump.
patchelf --remove-needed libhidltransport.so \
    --output miuicamera/lib64/libmicampostproc_client.so "$client"
for variant in lmi lmipro; do
    awk '{sub(/[[:space:]]+$/, ""); print} $0 == "</features>" {exit}' \
        "$src/product/etc/device_features/$variant.xml" \
        > "miuicamera/device_features/$variant.xml"
done

# The OCR and saliency wrappers do not ship their providers in MiuiCamera.
# Supply these in the APK namespace, never in the global linker search path.
unzip -q "$scanner" lib/arm64-v8a/libmiocr.so
unzip -q "$extra" lib/arm64-v8a/{libMNN,libmialgo_ai_vision}.so
zip -q -X -0 -m miuicamera/algorithms.zip lib/arm64-v8a/{libMNN,libmialgo_ai_vision,libmiocr}.so
rmdir lib/arm64-v8a lib
