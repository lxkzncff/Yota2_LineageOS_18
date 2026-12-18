#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Copy the repository device tree into an existing LineageOS build tree.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

usage() {
  cat <<'EOF'
Usage: tools/sync-device.sh [options]

Copies device/yota/yotaphone2 from this repository into the build tree.
The build tree copy is overwritten (rsync --delete); keep the repository
clone as the source of truth and commit changes there.

Options:
  --tree DIR         LineageOS build tree
  --device-repo DIR  repository root (default: this repository)
  --dry-run          print the rsync command and exit
  -h, --help         show this help
EOF
}

TREE="$DEFAULT_TREE"
DEVICE_REPO="$DEFAULT_DEVICE_REPO"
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
    --device-repo)
      [[ $# -ge 2 ]] || die "--device-repo requires a directory"
      DEVICE_REPO="$2"
      shift 2
      ;;
    --device-repo=*)
      DEVICE_REPO="${1#*=}"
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

TREE="$(resolve_path "$TREE")"
DEVICE_REPO="$(resolve_path "$DEVICE_REPO")"
reject_mnt_path "$TREE"

SRC="$DEVICE_REPO/device/yota/yotaphone2"
DEST="$TREE/device/yota/yotaphone2"
[[ -f "$SRC/BoardConfig.mk" ]] || die "Device tree not found in repository: $SRC"
[[ -d "$TREE" ]] || die "Build tree not found: $TREE"

if (( DRY_RUN )); then
  info "[dry-run] rsync -a --delete \"$SRC/\" \"$DEST/\""
  exit 0
fi

log "Syncing device tree from $SRC to $DEST"
mkdir -p "$(dirname "$DEST")"
rsync -a --delete "$SRC/" "$DEST/"
log "Device tree synced."
