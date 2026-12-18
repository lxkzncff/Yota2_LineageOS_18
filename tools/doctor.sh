#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Read-only environment check for building LineageOS 18.1 for YotaPhone 2.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

usage() {
  cat <<'EOF'
Usage: tools/doctor.sh [options]

Checks that the WSL2/Linux host, packages, tools, disk space and optional
device/kernel/vendor inputs are ready. It never installs or changes anything.

Options:
  --tree DIR        LineageOS build tree (default: $YOTA2_BUILD_TREE,
                    $ANDROID_BUILD_TOP or ~/android/lineage-18.1)
  --vendor-src DIR  check this vendor tree location
  -h, --help        show this help

Environment:
  YOTA2_BUILD_TREE  default build tree path
  ANDROID_BUILD_TOP fallback build tree path
  MIN_FREE_GB       minimum free space required (default: 100)
EOF
}

TREE="$DEFAULT_TREE"
VENDOR_SRC_OPT=""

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

PASSES=0
WARNS=0
FAILS=0

ok_item() {
  PASSES=$((PASSES + 1))
  printf '  %s[ OK ]%s %s\n' "$C_GREEN" "$C_RESET" "$*"
}
warn_item() {
  WARNS=$((WARNS + 1))
  printf '  %s[WARN]%s %s\n' "$C_YELLOW" "$C_RESET" "$*"
}
fail_item() {
  FAILS=$((FAILS + 1))
  printf '  %s[FAIL]%s %s\n' "$C_RED" "$C_RESET" "$*"
}

info "== YotaPhone 2 / LineageOS 18.1 environment check =="
info "Host OS: $(uname -s) $(uname -m)"
info "Repository: $REPO_ROOT"
info "Target tree: $TREE"
info ""

if [[ "$(uname -s)" == "Linux" ]]; then
  if is_wsl; then
    ok_item "Linux host (WSL detected)"
  else
    ok_item "Linux host"
  fi
else
  fail_item "Linux/WSL is required (found $(uname -s))"
fi

if is_ubuntu_2204; then
  ok_item "Ubuntu 22.04"
else
  warn_item "Ubuntu 22.04 is the verified host; tools/install-deps.sh supports only 22.04"
fi

if [[ "$(uname -m)" == "x86_64" ]]; then
  ok_item "x86_64 host architecture"
else
  warn_item "x86_64 is expected; other architectures need different multilib packages"
fi

if [[ "${EUID:-$(id -u)}" -eq 0 ]]; then
  warn_item "Running as root; prefer a normal user with sudo"
else
  ok_item "Non-root user"
fi

cores="$(nproc 2>/dev/null || echo 1)"
if [[ "$cores" =~ ^[0-9]+$ ]]; then
  if (( cores >= 4 )); then
    ok_item "CPU: $cores cores"
  else
    warn_item "CPU: $cores cores (4+ recommended; full builds can take many hours)"
  fi
fi

mem_gib="$(awk '/^MemTotal:/ {printf "%.1f", $2 / 1024 / 1024}' /proc/meminfo 2>/dev/null || true)"
if [[ "$mem_gib" =~ ^[0-9]+([.][0-9]+)?$ ]]; then
  if awk -v m="$mem_gib" 'BEGIN {exit !(m >= 16)}'; then
    ok_item "RAM: approximately ${mem_gib} GiB"
  else
    warn_item "RAM: approximately ${mem_gib} GiB (16+ GiB recommended)"
  fi
fi

case "$TREE" in
  /mnt/*)
    fail_item "Target tree is under /mnt; build it on WSL ext4, not NTFS"
    ;;
esac

avail_gb="$(free_gb_for_path "$TREE" 2>/dev/null || true)"
if [[ -z "$avail_gb" ]]; then
  fail_item "Could not determine free space for $TREE"
elif (( avail_gb >= MIN_FREE_GB )); then
  ok_item "Free space: ${avail_gb} GiB (minimum ${MIN_FREE_GB} GiB)"
else
  fail_item "Free space: ${avail_gb} GiB; need at least ${MIN_FREE_GB} GiB"
fi

if command -v dpkg >/dev/null 2>&1; then
  missing_pkgs=()
  for pkg in "${APT_PACKAGES[@]}"; do
    if ! dpkg -s "$pkg" 2>/dev/null | grep -q '^Status: install ok installed$'; then
      missing_pkgs+=("$pkg")
    fi
  done
  if ((${#missing_pkgs[@]})); then
    fail_item "Missing apt packages (${#missing_pkgs[@]}): ${missing_pkgs[*]}"
  else
    ok_item "Required apt packages are installed"
  fi
else
  warn_item "dpkg not found; package check skipped (use Ubuntu 22.04)"
fi

missing_cmds=()
for cmd in "${REQUIRED_COMMANDS[@]}"; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    missing_cmds+=("$cmd")
  fi
done
if ((${#missing_cmds[@]})); then
  fail_item "Missing commands: ${missing_cmds[*]}"
else
  ok_item "Required commands are available"
fi

for cmd in "${OPTIONAL_COMMANDS[@]}"; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    warn_item "Optional command not found: $cmd"
  fi
done

if command -v java >/dev/null 2>&1; then
  java_version="$(java -version 2>&1 | head -n 1)"
  if [[ "$java_version" == *'"11.'* ]]; then
    ok_item "Java: $java_version"
  else
    warn_item "Java 11 was not detected: $java_version"
  fi
fi

info ""
if [[ -d "$TREE" ]]; then
  if [[ -f "$TREE/build/envsetup.sh" ]]; then
    ok_item "LineageOS tree present"
  else
    fail_item "Directory exists but is not a LineageOS tree: $TREE"
  fi
  if [[ -d "$TREE/.repo" ]]; then
    ok_item "repo state present"
  else
    warn_item ".repo missing; run tools/setup-tree.sh"
  fi
  if [[ -d "$TREE/device/yota/yotaphone2" ]]; then
    ok_item "device tree present"
  else
    warn_item "device/yota/yotaphone2 missing; run tools/setup-tree.sh"
  fi
  if [[ -d "$TREE/kernel/yota/yotaphone2" ]]; then
    ok_item "kernel tree present"
  else
    warn_item "kernel/yota/yotaphone2 missing; run tools/setup-tree.sh"
  fi
else
  info "  [INFO] Build tree does not exist yet: $TREE (run tools/setup-tree.sh)"
fi

if [[ -n "$VENDOR_SRC_OPT" ]]; then
  if [[ ! -d "$VENDOR_SRC_OPT" ]]; then
    fail_item "Vendor source not found: $VENDOR_SRC_OPT"
    VENDOR_SRC=""
  else
    VENDOR_SRC="$(resolve_path "$VENDOR_SRC_OPT")"
  fi
else
  VENDOR_SRC="${VENDOR_SRC:-}"
  if [[ -z "$VENDOR_SRC" && -d "$TREE/$VENDOR_DIR_REL" ]]; then
    VENDOR_SRC="$TREE/$VENDOR_DIR_REL"
  elif [[ -z "$VENDOR_SRC" && -d "$REPO_ROOT/$VENDOR_DIR_REL" ]]; then
    VENDOR_SRC="$REPO_ROOT/$VENDOR_DIR_REL"
  fi
fi

if [[ -n "$VENDOR_SRC" && -d "$VENDOR_SRC" ]]; then
  if [[ -f "$VENDOR_SRC/yotaphone2-vendor.mk" ]]; then
    ok_item "Vendor tree found: $VENDOR_SRC"
  else
    warn_item "Vendor directory found but yotaphone2-vendor.mk is missing: $VENDOR_SRC"
  fi
else
  warn_item "Vendor blobs not found; see Readme.1st.*.md and pass --vendor-src DIR"
fi

INIT_PATCH="$(init_patch_path)"
if [[ -d "$TREE/system/core" && -f "$INIT_PATCH" ]]; then
  if syscore_patch_applied "$TREE"; then
    ok_item "system/core first-stage patch applied"
  else
    warn_item "system/core patch is not applied or cannot be verified (tools/setup-tree.sh applies it)"
  fi
fi

if [[ -f "$TREE/$KERNEL_DIR_REL/include/asm-generic/fcntl.h" && \
      -f "$TREE/$KERNEL_DIR_REL/kernel/timeconst.pl" ]]; then
  if grep -q '#define __O_TMPFILE' "$TREE/$KERNEL_DIR_REL/include/asm-generic/fcntl.h" && \
     grep -q 'if (!@val)' "$TREE/$KERNEL_DIR_REL/kernel/timeconst.pl"; then
    ok_item "kernel-yota patch applied"
  else
    warn_item "kernel-yota patch is not applied (tools/setup-tree.sh applies it)"
  fi
fi

info ""
info "Summary: ${PASSES} OK, ${WARNS} WARN, ${FAILS} FAIL"
if (( FAILS > 0 )); then
  info "Next: run tools/install-deps.sh for missing packages, then re-run tools/doctor.sh."
  exit 1
fi
info "Environment is ready for tools/setup-tree.sh."
