#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Shared helpers for the Yota2_LineageOS_18 contributor scripts.

if [[ -z "${BASH_VERSION:-}" ]]; then
  echo "This script requires bash." >&2
  exit 1
fi

TOOLS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$TOOLS_DIR/.." && pwd)"
DEVICE_DIR="$REPO_ROOT/device/yota/yotaphone2"
DEFAULT_DEVICE_REPO="$REPO_ROOT"

KERNEL_URL="${KERNEL_URL:-https://github.com/domnescu/android_kernel_yotaphone2.git}"
KERNEL_BRANCH="${KERNEL_BRANCH:-Marshmallow_09/08/2017}"
KERNEL_COMMIT="${KERNEL_COMMIT:-9398c289398271234957ea91a5774fcfc56ce4b1}"
KERNEL_DIR_REL="kernel/yota/yotaphone2"
VENDOR_DIR_REL="vendor/yota/yotaphone2"

DEFAULT_TREE="${YOTA2_BUILD_TREE:-${ANDROID_BUILD_TOP:-$HOME/android/lineage-18.1}}"
MIN_FREE_GB="${MIN_FREE_GB:-100}"

# Packages verified on the WSL2 Ubuntu 22.04 build machine. Keep this list in
# sync with tools/README.*.md and tools/install-deps.sh.
APT_PACKAGES=(
  bc bison build-essential ccache curl flex g++-multilib gcc-multilib
  git git-lfs gnupg gperf imagemagick lib32readline-dev lib32z1-dev
  libelf-dev liblz4-tool libsdl1.2-dev libssl-dev libxml2 libxml2-utils
  lzop pngcrush rsync schedtool squashfs-tools xsltproc zip zlib1g-dev
  repo python3 ca-certificates libncurses5 libtinfo5
  openjdk-11-jdk-headless python-is-python3 unzip libc6-dev-i386
)

REQUIRED_COMMANDS=(
  git git-lfs repo python python3 rsync curl make gcc g++ java bc bison
  flex gperf zip unzip patch lzop pngcrush xsltproc schedtool mksquashfs
  convert
)

OPTIONAL_COMMANDS=(ccache)

if [[ -t 2 ]]; then
  C_GREEN=$'\033[32m'
  C_YELLOW=$'\033[33m'
  C_RED=$'\033[31m'
  C_RESET=$'\033[0m'
else
  C_GREEN=""
  C_YELLOW=""
  C_RED=""
  C_RESET=""
fi

log() { printf '[yota2] %s\n' "$*"; }
info() { printf '%s\n' "$*"; }
warn() { printf '%sWARN:%s %s\n' "$C_YELLOW" "$C_RESET" "$*" >&2; }
err() { printf '%sERROR:%s %s\n' "$C_RED" "$C_RESET" "$*" >&2; }
die() { err "$*"; exit 1; }

resolve_path() { realpath -m -- "$1"; }

is_wsl() {
  [[ -r /proc/version ]] && grep -qi microsoft /proc/version
}

os_release_field() {
  local key="$1" file=/etc/os-release value
  [[ -r "$file" ]] || return 1
  value="$(awk -F= -v k="$key" '$1 == k {gsub(/"/, "", $2); print $2; exit}' "$file")"
  [[ -n "$value" ]] || return 1
  printf '%s\n' "$value"
}

is_ubuntu_2204() {
  [[ "$(os_release_field ID 2>/dev/null || true)" == "ubuntu" && \
     "$(os_release_field VERSION_ID 2>/dev/null || true)" == "22.04" ]]
}

free_gb_for_path() {
  local path="$1" avail_kb
  [[ -n "$path" ]] || path="$PWD"
  while [[ ! -e "$path" && "$path" != "/" ]]; do
    path="$(dirname "$path")"
  done
  avail_kb="$(df -Pk "$path" 2>/dev/null | awk 'NR == 2 {print $4}')"
  [[ -n "$avail_kb" ]] || return 1
  printf '%s\n' "$((avail_kb / 1024 / 1024))"
}

reject_mnt_path() {
  case "$1" in
    /mnt/*) die "Build tree must be on WSL ext4 (not under /mnt): $1" ;;
  esac
}

require_command() {
  command -v "$1" >/dev/null 2>&1 || die "Required command not found: $1"
}

require_positive_int() {
  [[ "$1" =~ ^[1-9][0-9]*$ ]] || die "Expected a positive integer, got: $1"
}

require_repo_root() {
  [[ -f "$DEVICE_DIR/BoardConfig.mk" ]] || \
    die "Run this script from a clone of Yota2_LineageOS_18 (missing $DEVICE_DIR/BoardConfig.mk)"
}

require_build_tree() {
  local tree="$1"
  [[ -d "$tree" ]] || die "Build tree not found: $tree"
  [[ -f "$tree/build/envsetup.sh" ]] || \
    die "Not a LineageOS tree (missing build/envsetup.sh): $tree"
  [[ -d "$tree/device/yota/yotaphone2" ]] || \
    die "Device tree is not synced into $tree/device/yota/yotaphone2"
}

init_patch_path() {
  printf '%s\n' "$REPO_ROOT/tools/patches/init-msm8974-platform-subsystem.patch"
}

kernel_patch_path() {
  printf '%s\n' "$REPO_ROOT/tools/patches/kernel-yota.patch"
}

syscore_patch_applied() {
  local tree="$1" patch
  patch="$(init_patch_path)"
  if [[ -d "$tree/system/core" ]] && \
     git -C "$tree/system/core" apply --reverse --check "$patch" >/dev/null 2>&1; then
    return 0
  fi
  # The patch may be present together with local bring-up logging; accept the
  # characteristic change in that case instead of requiring an exact reverse.
  [[ -f "$tree/system/core/init/devices.cpp" ]] && \
    grep -q 'have_subsystem = Readlink' "$tree/system/core/init/devices.cpp" && \
    grep -q 'subsystem_link_path.find("/bus/platform")' "$tree/system/core/init/devices.cpp"
}
