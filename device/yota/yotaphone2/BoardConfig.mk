#
# Copyright (C) 2026
#
# SPDX-License-Identifier: Apache-2.0
#
# Board configuration for YotaPhone 2 (Yota Devices YD201, msm8974).
#
# Values below are grounded in:
#   * stock 6.0.1 boot.img header (tools/unpack_boot.py) - kernel/ramdisk/dt
#     offsets, page size, command line;
#   * stock kernel config extracted from boot601/vmlinux.bin (IKCFG) -
#     32-bit ARM, binder without 64-bit ABI;
#   * /proc/partitions on the device and the TWRP recovery fstab - partition
#     sizes and names.
#

DEVICE_PATH := device/yota/yotaphone2

# Bootloader / platform
TARGET_BOOTLOADER_BOARD_NAME := MSM8974
TARGET_NO_BOOTLOADER := true
TARGET_NO_RADIOIMAGE := true
TARGET_BOARD_PLATFORM := msm8974

# Architecture: YD201 is a 32-bit armv7 device. The 3.4 stock kernel has no
# 64-bit binder ABI (CONFIG_ANDROID_BINDER_IPC_32BIT does not exist there),
# so userspace must use the 32-bit binder wire format.
TARGET_ARCH := arm
TARGET_ARCH_VARIANT := armv7-a-neon
TARGET_CPU_ABI := armeabi-v7a
TARGET_CPU_ABI2 := armeabi
TARGET_CPU_VARIANT := krait
TARGET_USES_64_BIT_BINDER := false

# Kernel image
BOARD_KERNEL_IMAGE_NAME := zImage
BOARD_KERNEL_BASE := 0x00000000
BOARD_KERNEL_PAGESIZE := 2048
BOARD_KERNEL_SEPARATED_DT := true
BOARD_DTBTOOL_ARGS := --force-v2
BOARD_MKBOOTIMG_ARGS := --ramdisk_offset 0x01000000 --tags_offset 0x00000100
BOARD_KERNEL_CMDLINE := console=ttyHSL0,115200,n8 androidboot.hardware=qcom user_debug=31 msm_rtb.filter=0x3b7 ehci-hcd.park=3 androidboot.bootdevice=msm_sdcc.1 androidboot.selinux=permissive

TARGET_KERNEL_SOURCE := kernel/yota/yotaphone2
TARGET_KERNEL_CONFIG := yotaphone2_defconfig

# Partitions (bytes; confirmed against /proc/partitions on stock 6.0.1).
BOARD_FLASH_BLOCK_SIZE := 131072
BOARD_BOOTIMAGE_PARTITION_SIZE := 16777216
BOARD_RECOVERYIMAGE_PARTITION_SIZE := 16777216
BOARD_SYSTEMIMAGE_PARTITION_SIZE := 1610612736
BOARD_USERDATAIMAGE_PARTITION_SIZE := 27375697920
BOARD_CACHEIMAGE_PARTITION_SIZE := 1073741824
BOARD_CACHEIMAGE_FILE_SYSTEM_TYPE := ext4
TARGET_USERIMAGES_USE_EXT4 := true
TARGET_USERIMAGES_USE_F2FS := true

# The recovery partition is only 16 MiB; a 18.1 recovery image (kernel 7 MiB
# + dt.img 5.8 MiB + recovery ramdisk 7.2 MiB) does not fit. Keep the stock /
# TWRP recovery on the device and skip building recovery.img; the OTA zip does
# not contain recovery.img for this device anyway.
TARGET_NO_RECOVERY := true

# OTA assert
TARGET_OTA_ASSERT_DEVICE := yotaphone2,YD201

# Graphics
TARGET_USES_ION := true
TARGET_ADDITIONAL_GRALLOC_10_USAGE_BITS := 0x02000000U
TARGET_DISABLE_POSTRENDER_CLEANUP := true

# Qualcomm hardware
BOARD_USES_QCOM_HARDWARE := true
# No dedicated vendor partition on YD201: install vendor files under
# /system/vendor (non-Treble layout, same as msm8974-common).
PRODUCT_VENDOR_MOVE_ENABLED := true

# Device properties
TARGET_SYSTEM_PROP += $(DEVICE_PATH)/system.prop

# Recovery fstab. Also required for the OTA package: build/make sets
# build_ota_package=false when recovery_fstab is empty, and then `mka bacon`
# has no zip to link.
TARGET_RECOVERY_FSTAB := $(DEVICE_PATH)/rootdir/etc/fstab.qcom
# build/make defines recovery_fstab only inside `ifdef BUILDING_RECOVERY_IMAGE`.
# With TARGET_NO_RECOVERY that block is skipped, build_ota_package becomes
# false and `mka bacon` has no zip dependency. Provide the variable explicitly.
recovery_fstab := $(DEVICE_PATH)/rootdir/etc/fstab.qcom

# SELinux. device/qcom/sepolicy-legacy provides the QCOM legacy domains used by
# qmuxd, netmgrd and loc_launcher (GNSS/QMI stack, see vendor/yota/yotaphone2).
include device/qcom/sepolicy-legacy/sepolicy.mk
BOARD_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy

# Inherit from the proprietary board config, when present.
-include vendor/yota/yotaphone2/BoardConfigVendor.mk
