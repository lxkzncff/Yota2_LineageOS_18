#
# Copyright (C) 2026
#
# SPDX-License-Identifier: Apache-2.0
#

# YD201 is a 32-bit arm device (msm8974): no core_64_bit here.
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base_telephony.mk)

# Inherit from yotaphone2 device
$(call inherit-product, device/yota/yotaphone2/device.mk)

# Inherit some common Lineage stuff
$(call inherit-product, vendor/lineage/config/common_full_phone.mk)

PRODUCT_NAME := lineage_yotaphone2
PRODUCT_DEVICE := yotaphone2
PRODUCT_MANUFACTURER := Yota Devices
PRODUCT_BRAND := YotaPhone
PRODUCT_MODEL := YD201

PRODUCT_GMS_CLIENTID_BASE := android-yotaphone2
