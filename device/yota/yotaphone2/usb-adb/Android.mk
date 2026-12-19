LOCAL_PATH := $(call my-dir)

# IRSC helper: statically linked raw-syscall binary for the legacy Yota kernel.
# Source: irsc_config.c; build with build_irsc_config.sh (not stored in git).
# Installed as /system/bin/irsc_config and started before sensors.qcom.
ifneq ($(wildcard $(LOCAL_PATH)/irsc_config),)
include $(CLEAR_VARS)
LOCAL_MODULE := irsc_config
LOCAL_MODULE_CLASS := EXECUTABLES
LOCAL_SRC_FILES := irsc_config
LOCAL_MODULE_PATH := $(TARGET_OUT)/bin
LOCAL_MODULE_TAGS := optional
include $(BUILD_PREBUILT)
endif
