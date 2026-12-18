#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# One-command entry point: doctor -> optional install-deps -> setup-tree.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

usage() {
  cat <<'EOF'
Usage: tools/bootstrap.sh [options]

Checks the environment (doctor.sh), optionally installs missing Ubuntu 22.04
packages when --yes is given, then prepares the build tree (setup-tree.sh).

Options:
  --tree DIR         LineageOS build tree (default: $YOTA2_BUILD_TREE,
                     $ANDROID_BUILD_TOP or ~/android/lineage-18.1)
  --vendor-src DIR   vendor tree location
  --require-vendor   fail if no vendor tree is supplied
  --skip-sync        do not run repo sync
  --jobs N           repo sync jobs (default: 4)
  --yes              if doctor fails, run install-deps.sh (sudo may prompt)
                     and then retry the check
  --dry-run          print the plan; do not install or download
  -h, --help         show this help

Without --yes, missing packages must be installed explicitly with
tools/install-deps.sh. Vendor blobs are never downloaded automatically.
EOF
}

TREE="$DEFAULT_TREE"
VENDOR_SRC_OPT=""
REQUIRE_VENDOR=0
SKIP_SYNC=0
SYNC_JOBS="${SYNC_JOBS:-4}"
YES=0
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
    --yes)
      YES=1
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
TREE="$(resolve_path "$TREE")"
SETUP_ARGS=(--tree "$TREE" --jobs "$SYNC_JOBS")
DOCTOR_ARGS=(--tree "$TREE")
if [[ -n "$VENDOR_SRC_OPT" ]]; then
  SETUP_ARGS+=(--vendor-src "$VENDOR_SRC_OPT")
  DOCTOR_ARGS+=(--vendor-src "$VENDOR_SRC_OPT")
fi
if (( REQUIRE_VENDOR )); then
  SETUP_ARGS+=(--require-vendor)
fi
if (( SKIP_SYNC )); then
  SETUP_ARGS+=(--skip-sync)
fi

if (( DRY_RUN )); then
  info "[dry-run] tools/doctor.sh ${DOCTOR_ARGS[*]}"
  info "[dry-run] tools/install-deps.sh (only if doctor fails and --yes is given)"
  "$TOOLS_DIR/setup-tree.sh" "${SETUP_ARGS[@]}" --dry-run
  exit 0
fi

if "$TOOLS_DIR/doctor.sh" "${DOCTOR_ARGS[@]}"; then
  log "Environment check passed."
else
  if (( YES )); then
    warn "Environment check failed; installing missing dependencies (--yes)..."
    "$TOOLS_DIR/install-deps.sh"
    "$TOOLS_DIR/doctor.sh" "${DOCTOR_ARGS[@]}" || \
      die "Environment is still not ready after installing dependencies."
  else
    die "Environment check failed. Run tools/install-deps.sh, or re-run bootstrap with --yes."
  fi
fi

"$TOOLS_DIR/setup-tree.sh" "${SETUP_ARGS[@]}"
