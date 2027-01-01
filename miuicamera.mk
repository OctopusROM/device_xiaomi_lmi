#
# Copyright (C) 2026 The LineageOS Project
#
# SPDX-License-Identifier: Apache-2.0
#

LMI_CAMERA_PATH := device/xiaomi/lmi/miuicamera

PRODUCT_PACKAGES += MiuiCamera

PRODUCT_COPY_FILES += \
    $(LMI_CAMERA_PATH)/device_features/lmi.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/device_features/lmi.xml \
    $(LMI_CAMERA_PATH)/device_features/lmipro.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/device_features/lmipro.xml \
    $(LMI_CAMERA_PATH)/miuicamera-permissions.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/default-permissions/miuicamera-permissions.xml \
    $(LMI_CAMERA_PATH)/privapp-permissions-miuicamera.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/privapp-permissions-miuicamera.xml \
    $(LMI_CAMERA_PATH)/miuicamera-hiddenapi-package-whitelist.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/sysconfig/miuicamera-hiddenapi-package-whitelist.xml \
    $(LMI_CAMERA_PATH)/public.libraries-xiaomi.txt:$(TARGET_COPY_OUT_SYSTEM)/etc/public.libraries-xiaomi.txt

# The common tree already supplies vendor.camera.aux.packagelist.
PRODUCT_PRODUCT_PROPERTIES += \
    ro.com.google.lens.oem_camera_package=com.android.camera

# Use the camera's built-in consent dialog instead of MIUI Security Center.
PRODUCT_SYSTEM_PROPERTIES += \
    persist.vendor.camera.privapp.list=com.android.camera \
    ro.hardware.camera=xiaomi \
    ro.product.mod_device=lmi_global
