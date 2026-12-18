#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Prepare a LineageOS 18.1 build tree for YotaPhone 2.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

usage() {
  cat <<'EOF'
Usage: tools/setup-tree.sh [options]

Initializes/syncs ~/android/lineage-18.1 (or --tree), copies the device tree,
applies the system/core patch, clones the pinned kernel source, applies the
kernel patch and copies the defconfig. Safe to re-run; repo sync is skipped
with --skip-sync.

Options:
  --tree DIR         LineageOS build tree (default: $YOTA2_BUILD_TREE,
                     $ANDROID_BUILD_TOP or ~/android/lineage-18.1)
  --vendor-src DIR   directory containing vendor/yota/yotaphone2 contents
  --require-vendor   fail if --vendor-src / VENDOR_SRC is not supplied
  --skip-sync        do not run repo sync (use an existing tree)
  --jobs N           repo sync jobs (default: 4)
  --dry-run          print the planned steps and exit
  -h, --help         show this help

Environment:
  VENDOR_SRC         fallback for --vendor-src
  SYNC_JOBS          fallback for --jobs
  YOTA2_BUILD_TREE   fallback target tree
  MIN_FREE_GB        minimum free space (default: 100)

Vendor blobs are not included in this repository. See Readme.1st.*.md for
possible places to look for a compatible vendor tree.
EOF
}

TREE="$DEFAULT_TREE"
VENDOR_SRC_OPT=""
REQUIRE_VENDOR=0
SKIP_SYNC=0
SYNC_JOBS="${SYNC_JOBS:-4}"
DRY_RUN=0

while (($#)); do
  case "$1" in
    --tree)
      [[ $# -ge 2 ]] || die "--tree requires a directory"
      TREE="$2"
      shift 2
      ;;
    --tree=*)
      TREE="${1#*=}"
      shift
      ;;
    --vendor-src)
      [[ $# -ge 2 ]] || die "--vendor-src requires a directory"
      VENDOR_SRC_OPT="$2"
      shift 2
      ;;
    --vendor-src=*)
      VENDOR_SRC_OPT="${1#*=}"
      shift
      ;;
    --require-vendor)
      REQUIRE_VENDOR=1
      shift
      ;;
    --skip-sync)
      SKIP_SYNC=1
      shift
      ;;
    --jobs)
      [[ $# -ge 2 ]] || die "--jobs requires a number"
      SYNC_JOBS="$2"
      shift 2
      ;;
    --jobs=*)
      SYNC_JOBS="${1#*=}"
      shift
      ;;
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      die "Unknown option: $1 (try --help)"
      ;;
  esac
done

require_positive_int "$SYNC_JOBS"
require_repo_root
TREE="$(resolve_path "$TREE")"
reject_mnt_path "$TREE"

VENDOR_SRC="${VENDOR_SRC_OPT:-${VENDOR_SRC:-}}"
if [[ -z "$VENDOR_SRC" && -d "$REPO_ROOT/$VENDOR_DIR_REL" ]]; then
  VENDOR_SRC="$REPO_ROOT/$VENDOR_DIR_REL"
fi

VENDOR_SRC_OK=0
if [[ -n "$VENDOR_SRC" ]]; then
  VENDOR_SRC="$(resolve_path "$VENDOR_SRC")"
  [[ -d "$VENDOR_SRC" ]] || die "Vendor source directory not found: $VENDOR_SRC"
  VENDOR_SRC_OK=1
  [[ -f "$VENDOR_SRC/yotaphone2-vendor.mk" ]] || \
    warn "yotaphone2-vendor.mk not found in $VENDOR_SRC; continuing anyway"
fi
if (( REQUIRE_VENDOR )) && (( ! VENDOR_SRC_OK )); then
  die "Vendor blobs are required (--require-vendor), but no --vendor-src/VENDOR_SRC was supplied."
fi

if (( DRY_RUN )); then
  cat <<EOF
[dry-run] target tree: $TREE
[dry-run] repo init/sync (jobs: $SYNC_JOBS, skip-sync: $SKIP_SYNC)
[dry-run] git -C external/chromium-webview lfs pull
[dry-run] apply tools/patches/init-msm8974-platform-subsystem.patch to system/core
[dry-run] rsync device/yota/yotaphone2 into the build tree
[dry-run] clone $KERNEL_URL @ $KERNEL_COMMIT, apply kernel-yota.patch, copy defconfig
[dry-run] vendor source: ${VENDOR_SRC:-<missing>}
[dry-run] no changes were made
EOF
  exit 0
fi

for cmd in git git-lfs repo rsync patch; do
  require_command "$cmd"
done

avail_gb="$(free_gb_for_path "$TREE" 2>/dev/null || true)"
[[ -n "$avail_gb" ]] || die "Could not determine free space for $TREE"
if (( avail_gb < MIN_FREE_GB )); then
  die "Not enough free space on $TREE: ${avail_gb} GiB, need ${MIN_FREE_GB} GiB."
fi

mkdir -p "$TREE"

if [[ ! -d "$TREE/.repo" ]]; then
  log "Initializing LineageOS 18.1 tree in $TREE"
  (
    cd "$TREE"
    repo init -u https://github.com/LineageOS/android.git -b lineage-18.1 \
      -g default,-mips,-darwin
  )
else
  log "Existing .repo found; skipping repo init"
fi

if (( SKIP_SYNC )); then
  log "Skipping repo sync (--skip-sync)"
else
  log "Running repo sync (downloads tens of GB and may take a long time)..."
  (
    cd "$TREE"
    repo sync -c -j"$SYNC_JOBS" --force-sync --no-clone-bundle --no-tags
  )
fi

[[ -f "$TREE/build/envsetup.sh" ]] || \
  die "LineageOS tree is incomplete: $TREE/build/envsetup.sh is missing"

if [[ -d "$TREE/external/chromium-webview/.git" ]]; then
  log "Fetching git-lfs content for Chromium WebView"
  git -C "$TREE/external/chromium-webview" lfs pull
else
  warn "external/chromium-webview is missing; skipping git lfs pull"
fi

PATCH_INIT="$(init_patch_path)"
[[ -f "$PATCH_INIT" ]] || die "Missing patch: $PATCH_INIT"
if syscore_patch_applied "$TREE"; then
  log "system/core first-stage patch already applied"
elif ! git -C "$TREE/system/core" apply --check "$PATCH_INIT" >/dev/null 2>&1; then
  die "system/core patch does not apply cleanly and does not look applied. Inspect $TREE/system/core/init/devices.cpp."
else
  log "Applying system/core first-stage patch"
  git -C "$TREE/system/core" apply "$PATCH_INIT"
fi

log "Syncing device tree from repository"
mkdir -p "$TREE/device/yota"
rsync -a --delete "$DEVICE_DIR/" "$TREE/device/yota/yotaphone2/"

KERNEL_DIR="$TREE/$KERNEL_DIR_REL"
if [[ ! -d "$KERNEL_DIR/.git" ]]; then
  if [[ -d "$KERNEL_DIR" && -n "$(ls -A "$KERNEL_DIR" 2>/dev/null || true)" ]]; then
    warn "Kernel directory exists without .git; using it as-is: $KERNEL_DIR"
  else
    log "Cloning kernel source (pinned commit $KERNEL_COMMIT)"
    mkdir -p "$(dirname "$KERNEL_DIR")"
    git clone -b "$KERNEL_BRANCH" "$KERNEL_URL" "$KERNEL_DIR"
    git -C "$KERNEL_DIR" checkout "$KERNEL_COMMIT"
  fi
else
  log "Kernel git checkout already present"
fi

PATCH_KERNEL="$(kernel_patch_path)"
[[ -f "$PATCH_KERNEL" ]] || die "Missing patch: $PATCH_KERNEL"
if grep -q '#define __O_TMPFILE' "$KERNEL_DIR/include/asm-generic/fcntl.h" 2>/dev/null && \
   grep -q 'if (!@val)' "$KERNEL_DIR/kernel/timeconst.pl" 2>/dev/null; then
  log "kernel-yota patch already applied"
else
  log "Applying kernel-yota patch"
  patch --batch -p1 -d "$KERNEL_DIR" < "$PATCH_KERNEL"
fi

install -d "$KERNEL_DIR/arch/arm/configs"
install -m 0644 "$TREE/device/yota/yotaphone2/kernel/yotaphone2_defconfig" \
  "$KERNEL_DIR/arch/arm/configs/yotaphone2_defconfig"

if (( VENDOR_SRC_OK )); then
  log "Syncing vendor tree from $VENDOR_SRC"
  mkdir -p "$TREE/vendor/yota"
  rsync -a --delete "$VENDOR_SRC/" "$TREE/vendor/yota/yotaphone2/"
else
  warn "Vendor tree not supplied; GNSS/QMI/Adreno blobs will be missing."
  warn "Look for a compatible vendor tree (working set: LineageOS 18.1 bacon image), a local archive or community sources such as 4pda; verify licenses and SHA-256."
fi

log "Tree is ready: $TREE"
info ""
info "Next steps:"
info "  $TOOLS_DIR/build.sh --tree \"$TREE\""
info "  $TOOLS_DIR/verify.sh --tree \"$TREE\""
info ""
info "If you run repo sync later, re-run setup-tree.sh to reapply local patches."
