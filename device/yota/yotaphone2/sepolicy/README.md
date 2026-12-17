# Device sepolicy

This directory is on `BOARD_SEPOLICY_DIRS` (see `BoardConfig.mk`). QCOM legacy
domains (`qmuxd`, `netmgrd`, `loc_launcher`, `hal_gnss_default`, ...) come from
`device/qcom/sepolicy-legacy`, which is part of the LineageOS 18.1 manifest.

Until bring-up is done the kernel command line carries
`androidboot.selinux=permissive`, so boot is not blocked by missing device
rules. Device-specific rules (EPD sysfs, `/dev/gps`, firmware partition, etc.)
will be added here as `.te` / `file_contexts` / `genfs_contexts` files.
