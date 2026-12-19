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

# --- USB / MTP+ADB (yota-34) ------------------------------------------------
# USB HAL 1.0-basic (UsbService/UsbPortManager) + accessory feature needed for
# SystemServer to create UsbService. MTP uses the legacy MtpDevHandle fallback
# on /dev/mtp_usb; see usb-adb/MTP.md.
PRODUCT_PACKAGES += \
    android.hardware.usb@1.0-service.basic

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/permissions/android.hardware.usb.accessory.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.usb.accessory.xml \
    $(LOCAL_PATH)/usb-adb/usb_mtp_default.sh:$(TARGET_COPY_OUT_SYSTEM)/bin/usb_mtp_default.sh

# --- Sensors (yota-35) ------------------------------------------------------
# Legacy QTI sensor HAL + IRSC helper (unblocks QMI when
# CONFIG_MSM_IPC_ROUTER_SECURITY=y), stock sensor feature permissions, and
# system-as-root mount points required by fstab (/persist for sns.reg and
# sensors_settings, /firmware for adsp/modem firmware, /misc).
# See usb-adb/SENSORS.md and usb-adb/SENSORBOX.md.
# irsc_config is built from usb-adb/irsc_config.c (usb-adb/build_irsc_config.sh)
# and is not stored in git; package it only when supplied.
ifneq ($(wildcard $(LOCAL_PATH)/usb-adb/irsc_config),)
PRODUCT_PACKAGES += irsc_config
endif

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/mountpoints/persist/.keep:$(TARGET_COPY_OUT_ROOT)/persist/.keep \
    $(LOCAL_PATH)/rootdir/mountpoints/firmware/.keep:$(TARGET_COPY_OUT_ROOT)/firmware/.keep \
    $(LOCAL_PATH)/rootdir/mountpoints/misc/.keep:$(TARGET_COPY_OUT_ROOT)/misc/.keep \
    $(LOCAL_PATH)/configs/permissions/android.hardware.sensor.accelerometer.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.sensor.accelerometer.xml \
    $(LOCAL_PATH)/configs/permissions/android.hardware.sensor.compass.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.sensor.compass.xml \
    $(LOCAL_PATH)/configs/permissions/android.hardware.sensor.gyroscope.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.sensor.gyroscope.xml \
    $(LOCAL_PATH)/configs/permissions/android.hardware.sensor.light.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.sensor.light.xml \
    $(LOCAL_PATH)/configs/permissions/android.hardware.sensor.proximity.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.sensor.proximity.xml \
    $(LOCAL_PATH)/configs/permissions/android.hardware.sensor.stepcounter.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.sensor.stepcounter.xml \
    $(LOCAL_PATH)/configs/permissions/android.hardware.sensor.stepdetector.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/android.hardware.sensor.stepdetector.xml

# Stock AKM8963/AKMD library loaded by sensors.qcom for magnetic calibration.
# Binary is not stored in git; copy it into prebuilts/ (see prebuilts/README.md).
ifneq ($(wildcard $(LOCAL_PATH)/prebuilts/libAKM8963.so),)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/prebuilts/libAKM8963.so:$(TARGET_COPY_OUT_VENDOR)/lib/libAKM8963.so
endif