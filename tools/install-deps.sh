#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Install build dependencies on Ubuntu 22.04 (WSL2 or native Linux).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

usage() {
  cat <<'EOF'
Usage: tools/install-deps.sh [--dry-run]

Installs the apt packages used by the verified Ubuntu 22.04 build host.
Requires sudo (or root) and network access. Does not install WSL, Ubuntu,
LineageOS, the kernel, vendor blobs or Android SDK tools.

Options:
  --dry-run  print the apt commands without running them
  -h, --help show this help
EOF
}

DRY_RUN=0
while (($#)); do
  case "$1" in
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

if [[ "$(uname -s)" != "Linux" ]]; then
  die "This script must run inside WSL2 or Linux."
fi
if ! is_ubuntu_2204; then
  die "Only Ubuntu 22.04 is supported by this package list; install the packages manually on other distributions."
fi
if [[ "$(uname -m)" != "x86_64" ]]; then
  die "The verified package list targets x86_64 hosts."
fi
command -v apt-get >/dev/null 2>&1 || die "apt-get not found."

if [[ "${EUID:-$(id -u)}" -eq 0 ]]; then
  SUDO=""
elif command -v sudo >/dev/null 2>&1; then
  SUDO="sudo"
else
  die "sudo is required for apt-get (or run as root)."
fi

print_cmd() {
  local prefix=""
  [[ -n "$SUDO" ]] && prefix="sudo "
  printf '%s%s\n' "$prefix" "$*"
}

run_apt() {
  if [[ -n "$SUDO" ]]; then
    "$SUDO" env DEBIAN_FRONTEND=noninteractive apt-get "$@"
  else
    env DEBIAN_FRONTEND=noninteractive apt-get "$@"
  fi
}

if (( DRY_RUN )); then
  print_cmd "apt-get update -qq"
  print_cmd "apt-get install -y -qq ${APT_PACKAGES[*]}"
  exit 0
fi

log "Installing ${#APT_PACKAGES[@]} Ubuntu 22.04 packages (sudo may prompt)..."
run_apt update -qq
run_apt install -y -qq "${APT_PACKAGES[@]}"
log "Dependencies installed. Re-run tools/doctor.sh."
