# SPDX-License-Identifier: Apache-2.0

ifeq ($(wildcard packages/apps/DolbyAtmos/Android.bp),)
$(error TARGET_LMI_DOLBY requires packages/apps/DolbyAtmos; sync the lmi Dolby manifest)
endif

include hardware/dolby/dolby.mk

# Use the standalone UI. Do not advertise spatializer or head tracking on the
# source-built Kona audio HAL, which has no spatializer output implementation.
PRODUCT_PACKAGES := $(filter-out \
    OplusDolby RemovePackagesDolby DolbyFrameworksResCommon libspatialaudio, \
    $(PRODUCT_PACKAGES))
PRODUCT_PACKAGES += DolbyAtmos

# Use software DAP, not the legacy Qualcomm DS2 DSP integration.
AUDIO_FEATURE_ENABLED_DS2_DOLBY_DAP := false
PRODUCT_VENDOR_PROPERTIES := $(filter-out \
    vendor.audio.dolby.ds2.% audio.spatializer.% ro.audio.spatializer_% \
    ro.audio.headtracking_enabled=% ro.audio.stereo_spatialization_enabled=% \
    persist.vendor.audio.spatializer.%, \
    $(PRODUCT_VENDOR_PROPERTIES))
PRODUCT_COPY_FILES := $(filter-out \
    hardware/dolby/configs/android.hardware.sensor.dynamic.head_tracker.xml:%, \
    $(PRODUCT_COPY_FILES))
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/dolby/audio_effects.xml:$(TARGET_COPY_OUT_VENDOR)/etc/audio_effects.xml \
    $(LOCAL_PATH)/dolby/audio_io_policy.conf:$(TARGET_COPY_OUT_VENDOR)/etc/audio_io_policy.conf \
    $(LOCAL_PATH)/dolby/audio_policy_configuration.xml:$(TARGET_COPY_OUT_VENDOR)/etc/audio_policy_configuration.xml

$(call soong_config_set,xiaomi_kona,codec2_performance,//$(LOCAL_PATH):lmi_dolby_codec2_performance)
