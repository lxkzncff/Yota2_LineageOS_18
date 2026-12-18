#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Verify that expected build artifacts exist.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

usage() {
  cat <<'EOF'
Usage: tools/verify.sh [--tree DIR]

Checks that the expected YotaPhone 2 images exist in the LineageOS output
directory and prints their sizes. Does not hash or flash anything.

Options:
  --tree DIR  LineageOS build tree (default: $YOTA2_BUILD_TREE,
              $ANDROID_BUILD_TOP or ~/android/lineage-18.1)
  -h, --help  show this help
EOF
}

TREE="$DEFAULT_TREE"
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
reject_mnt_path "$TREE"
require_build_tree "$TREE"

OUT="$TREE/out/target/product/yotaphone2"
if [[ ! -d "$OUT" ]]; then
  die "Output directory not found: $OUT"
fi

missing=0
for file in boot.img system.img; do
  if [[ -s "$OUT/$file" ]]; then
    size_mb="$(awk -v b="$(stat -c '%s' "$OUT/$file")" 'BEGIN {printf "%.1f", b / 1024 / 1024}')"
    printf '  [ OK ] %-12s %s MiB  (%s)\n' "$file" "$size_mb" \
      "$(stat -c '%y' "$OUT/$file")"
  else
    printf '  %s[FAIL]%s %-12s missing in %s\n' "$C_RED" "$C_RESET" "$file" "$OUT"
    missing=1
  fi
done

for file in dt.img ramdisk.img cache.img userdata.img; do
  if [[ -s "$OUT/$file" ]]; then
    size_mb="$(awk -v b="$(stat -c '%s' "$OUT/$file")" 'BEGIN {printf "%.1f", b / 1024 / 1024}')"
    printf '  [INFO] %-12s %s MiB\n' "$file" "$size_mb"
  else
    warn "$file not found in $OUT"
  fi
done

if [[ -e "$OUT/recovery.img" ]]; then
  warn "recovery.img is present but is not built by the current configuration (TARGET_NO_RECOVERY); do not flash it."
fi

if (( missing )); then
  die "Required artifacts are missing."
fi
log "Required artifacts are present."
