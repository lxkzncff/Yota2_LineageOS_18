#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Build selected LineageOS 18.1 targets for YotaPhone 2.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

usage() {
  cat <<'EOF'
Usage: tools/build.sh [options] [make-target ...]

Runs build/envsetup.sh, breakfast yotaphone2 and mka for the given targets.
With no targets, builds: bootimage systemimage.

Options:
  --tree DIR    LineageOS build tree (default: $YOTA2_BUILD_TREE,
                $ANDROID_BUILD_TOP or ~/android/lineage-18.1)
  --jobs N      make jobs (default: $(nproc))
  --log FILE    build log path (default: ~/.cache/yota2-lineage/build-<date>.log)
  --dry-run     print the commands and exit
  -h, --help    show this help

Examples:
  tools/build.sh
  tools/build.sh bootimage
  tools/build.sh epd-manager YotaEpdShellProto
  tools/build.sh bacon

Note: mka bacon may stop at the OTA stage on this device because recovery is
disabled (TARGET_NO_RECOVERY). boot.img/system.img can still be produced.
EOF
}

TREE="$DEFAULT_TREE"
JOBS="$(nproc 2>/dev/null || echo 1)"
LOG_FILE=""
DRY_RUN=0
TARGETS=()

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
    --jobs)
      [[ $# -ge 2 ]] || die "--jobs requires a number"
      JOBS="$2"
      shift 2
      ;;
    --jobs=*)
      JOBS="${1#*=}"
      shift
      ;;
    --log)
      [[ $# -ge 2 ]] || die "--log requires a file path"
      LOG_FILE="$2"
      shift 2
      ;;
    --log=*)
      LOG_FILE="${1#*=}"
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
    --)
      shift
      while (($#)); do
        TARGETS+=("$1")
        shift
      done
      ;;
    -*)
      die "Unknown option: $1 (try --help)"
      ;;
    *)
      TARGETS+=("$1")
      shift
      ;;
  esac
done

require_positive_int "$JOBS"
TREE="$(resolve_path "$TREE")"
reject_mnt_path "$TREE"
require_build_tree "$TREE"

if [[ ${#TARGETS[@]} -eq 0 ]]; then
  TARGETS=(bootimage systemimage)
fi

if [[ -z "$LOG_FILE" ]]; then
  LOG_DIR="${YOTA2_LOG_DIR:-$HOME/.cache/yota2-lineage}"
  LOG_FILE="$LOG_DIR/build-$(date +%Y%m%d-%H%M%S).log"
fi
LOG_FILE="$(resolve_path "$LOG_FILE")"

if (( DRY_RUN )); then
  info "[dry-run] build tree: $TREE"
  info "[dry-run] log file: $LOG_FILE"
  info "[dry-run] commands:"
  info "  source build/envsetup.sh"
  info "  breakfast yotaphone2"
  info "  mka ${TARGETS[*]} -j$JOBS"
  exit 0
fi

if [[ ! -d "$TREE/$KERNEL_DIR_REL" ]]; then
  warn "Kernel tree not found: $TREE/$KERNEL_DIR_REL (bootimage will fail)"
fi
if [[ ! -d "$TREE/$VENDOR_DIR_REL" ]]; then
  warn "Vendor tree not found: $TREE/$VENDOR_DIR_REL (build continues without its blobs)"
fi

for target in "${TARGETS[@]}"; do
  if [[ "$target" == "bacon" ]]; then
    warn "mka bacon may stop at the OTA stage (TARGET_NO_RECOVERY); boot/system images may still be produced."
  fi
done

mkdir -p "$(dirname "$LOG_FILE")"
log "Building targets: ${TARGETS[*]} (jobs: $JOBS)"
log "Build tree: $TREE"
log "Log file: $LOG_FILE"

set +e
(
  set -e
  cd "$TREE"
  set +u
  # shellcheck disable=SC1091
  source build/envsetup.sh
  set -u
  breakfast yotaphone2
  mka "${TARGETS[@]}" -j"$JOBS"
) 2>&1 | tee "$LOG_FILE"
rc=${PIPESTATUS[0]}
set -e

if (( rc != 0 )); then
  die "Build failed with exit code $rc. See $LOG_FILE"
fi

log "Build finished."
info "Run: $TOOLS_DIR/verify.sh --tree \"$TREE\""
