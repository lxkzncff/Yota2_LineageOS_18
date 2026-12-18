#
# Copyright (C) 2026
#
# SPDX-License-Identifier: Apache-2.0
#

LOCAL_PATH := device/yota/yotaphone2

# GNSS HIDL interface + legacy QTI implementation are built from
# hardware/lineage/interfaces/gnss/1.0-legacy (Soong). The service module
# installs its own android.hardware.gnss@1.0-service.legacy.rc; the prebuilt
# gps.msm8974.so HAL and the rest of the QTI blobs come from the vendor tree.
PRODUCT_PACKAGES += \
    android.hardware.gnss@1.0-impl.legacy \
    android.hardware.gnss@1.0-service.legacy

# Display / graphics HIDL stack built from hardware/qcom-caf/msm8974/display
# (same set as msm8974-common). Front LCD is controlled by hwcomposer.msm8974;
# the EPD framebuffer is handled separately (see CONTEXT.md).
PRODUCT_PACKAGES += \
    android.hardware.graphics.allocator@2.0-impl \
    android.hardware.graphics.allocator@2.0-service \
    android.hardware.graphics.composer@2.1-service \
    android.hardware.graphics.mapper@2.0-impl-2.1 \
    android.hardware.memtrack@1.0-impl \
    android.hardware.memtrack@1.0-service \
    gralloc.msm8974 \
    hwcomposer.msm8974 \
    memtrack.msm8974 \
    liboverlay

# EPD mirror daemon (screencap -> s1d13522 framebuffer) and its front-screen
# toggle app. The daemon listens on the abstract socket "epd_mirror".
PRODUCT_PACKAGES += \
    epd-mirror \
    EpdMirror

# Verified EPD stack: root fb3 manager and the always-on EPD shell.
# See docs/yota-epd/AGENT.md for permissions and verification steps.
PRODUCT_PACKAGES += \
    epd-manager \
    YotaEpdShellProto

# Prebuilt GNSS/QMI blobs and transport daemons.
$(call inherit-product-if-exists, vendor/yota/yotaphone2/yotaphone2-vendor.mk)

# fstab: the ramdisk copy is the first-stage fstab (/fstab.qcom, because the
# Yota dt.img has no /firmware/android/fstab node); the vendor copy is used by
# mount_all in init.qcom.rc for the second stage.
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/etc/fstab.qcom:$(TARGET_COPY_OUT_RAMDISK)/fstab.qcom \
    $(LOCAL_PATH)/rootdir/etc/fstab.qcom:$(TARGET_COPY_OUT_VENDOR)/etc/fstab.qcom

# GPS configuration files (same target as bacon/msm8974-common: system/etc).
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/gps/gps.conf:$(TARGET_COPY_OUT_SYSTEM)/etc/gps.conf \
    $(LOCAL_PATH)/gps/flp.conf:$(TARGET_COPY_OUT_SYSTEM)/etc/flp.conf \
    $(LOCAL_PATH)/gps/izat.conf:$(TARGET_COPY_OUT_SYSTEM)/etc/izat.conf \
    $(LOCAL_PATH)/gps/sap.conf:$(TARGET_COPY_OUT_SYSTEM)/etc/sap.conf

# GNSS feature permission (plain permissions XML may still be copied).
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/permissions/android.hardware.location.gps.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.location.gps.xml

# VINTF fragments must go through the build (18.1 Makefile rejects VINTF XML
# in PRODUCT_COPY_FILES).
DEVICE_MANIFEST_FILE += \
    device/yota/yotaphone2/configs/manifest/android.hardware.gnss@1.0-service.legacy.xml
DEVICE_MANIFEST_FILE += \
    device/yota/yotaphone2/configs/manifest/android.hardware.audio@2.0.xml \
    device/yota/yotaphone2/configs/manifest/android.hardware.audio.effect@2.0.xml

# QMI/GNSS init services plus first/second stage mounts.
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/etc/init.qcom.rc:$(TARGET_COPY_OUT_VENDOR)/etc/init/hw/init.qcom.rc

# System navigation bar: framework config_showNavigationBar defaults to false
# on this device; enable it with a static product RRO.
PRODUCT_PACKAGES += \
    YotaNavBarOverlay

# Bring-up: make adb reachable over USB from the very first boot, without
# auth. The default Lineage userdebug build sets ro.adb.secure=1 and
# persist.sys.usb.config=none, so a fresh install exposes no USB device at all
# until the user enables USB debugging in the (possibly broken) UI.
WITH_ADB_INSECURE := true
PRODUCT_DEFAULT_PROPERTY_OVERRIDES += persist.sys.usb.config=adb
