#!/bin/bash
# Build the static raw-syscall IRSC helper from irsc_config.c.
# Requires the ARM Android GCC toolchain from the Lineage 18.1 prebuilts tree
# (or any compatible arm-linux-androideabi-gcc with -nostdlib -static).
set -e
CC="${CC:-$HOME/android/lineage-18.1/prebuilts/gcc/linux-x86/arm/arm-linux-androideabi-4.9/bin/arm-linux-androideabi-gcc}"
HERE="$(cd "$(dirname "$0")" && pwd)"
"$CC" -nostdlib -static -ffreestanding -fno-builtin -fno-stack-protector -O2 \
    -Wl,-e,_start -o "$HERE/irsc_config" "$HERE/irsc_config.c"
file "$HERE/irsc_config"
