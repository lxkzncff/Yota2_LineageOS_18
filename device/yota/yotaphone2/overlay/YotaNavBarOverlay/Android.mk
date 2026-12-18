#
# Copyright (C) 2026
#
# SPDX-License-Identifier: Apache-2.0
#

LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)

LOCAL_RRO_THEME := YotaNavBarOverlay
LOCAL_RESOURCE_DIR := $(LOCAL_PATH)/res
LOCAL_PACKAGE_NAME := YotaNavBarOverlay
LOCAL_CERTIFICATE := testkey
LOCAL_SDK_VERSION := current

include $(BUILD_RRO_PACKAGE)
