# Contributor scripts

The scripts in this directory automate preparation and building of LineageOS
18.1 for the YotaPhone 2 (YD201). They do not contain LineageOS, the kernel,
vendor blobs or prebuilt images, and they do not flash the device.

This is an unofficial project, not affiliated with Yota Devices or The
LineageOS Project. The manual build route and limitations are in
[docs/BUILD.md](../docs/BUILD.md).

## Quick start

Run these commands inside WSL2/Linux, from a repository clone on ext4 (not under
`/mnt/...`):

```bash
bash tools/doctor.sh
bash tools/bootstrap.sh --vendor-src /path/to/vendor --yes
bash tools/build.sh
bash tools/verify.sh
```

- `--yes` lets `bootstrap.sh` run `install-deps.sh` when `doctor.sh` reports
  missing apt packages. `sudo` may prompt for a password.
- If vendor blobs are unavailable, omit `--vendor-src`: the build may continue
  without GNSS/QMI/Adreno blobs. `--require-vendor` makes the vendor tree
  mandatory.
- `build.sh` builds `bootimage systemimage` by default. Running `bootstrap.sh`
  without `--yes` installs nothing; run `tools/install-deps.sh` explicitly.

## Scripts

| Script | Purpose |
|---|---|
| `doctor.sh` | Read-only environment check |
| `install-deps.sh` | Install apt packages on Ubuntu 22.04 |
| `bootstrap.sh` | doctor → install-deps (with `--yes`) → setup-tree |
| `setup-tree.sh` | `repo init/sync`, device tree, patches, kernel, vendor |
| `sync-device.sh` | Copy the device tree from the repository into the build tree |
| `build.sh` | `breakfast` + `mka` for the selected targets |
| `verify.sh` | Check that `boot.img`/`system.img` exist |
| `common.sh` | Shared helpers; source it, do not run it directly |

Every script supports `--help`.

### `doctor.sh`

```bash
bash tools/doctor.sh [--tree DIR] [--vendor-src DIR]
```

Checks Linux/WSL, Ubuntu 22.04, x86_64, user, CPU/RAM, free space, apt
packages, commands, Java, the build tree state, device tree, kernel, vendor
tree and applied patches. It changes nothing.

Exit code `0` means no hard errors; `1` means the environment needs attention.
Missing vendor blobs are a warning, not an error.

### `install-deps.sh`

```bash
bash tools/install-deps.sh [--dry-run]
```

Installs the verified package set for Ubuntu 22.04 x86_64 with `apt-get` and
needs `sudo` (or root). It does not install WSL, Ubuntu, `adb`/`fastboot`,
LineageOS, the kernel or vendor blobs. On other distributions it stops with a
message.

### `bootstrap.sh`

```bash
bash tools/bootstrap.sh [--tree DIR] [--vendor-src DIR] \
  [--require-vendor] [--skip-sync] [--jobs N] [--yes] [--dry-run]
```

Runs `doctor.sh`; if it fails and `--yes` is given, runs `install-deps.sh` and
retries the check. Then runs `setup-tree.sh` with the passed options.

`--dry-run` installs and downloads nothing; it only shows the plan.

### `setup-tree.sh`

```bash
bash tools/setup-tree.sh [--tree DIR] [--vendor-src DIR] \
  [--require-vendor] [--skip-sync] [--jobs N] [--dry-run]
```

It does the following:

1. creates the tree directory and runs `repo init` for LineageOS 18.1;
2. runs `repo sync` (unless `--skip-sync`);
3. runs `git lfs pull` for `external/chromium-webview`;
4. idempotently applies the `system/core` patch
   (`tools/patches/init-msm8974-platform-subsystem.patch`);
5. copies `device/yota/yotaphone2` from the repository into the build tree
   (`rsync --delete`; local edits in that copy are overwritten);
6. clones the kernel at the pinned commit
   `9398c289398271234957ea91a5774fcfc56ce4b1` (branch
   `Marshmallow_09/08/2017`), applies `kernel-yota.patch` and copies
   `yotaphone2_defconfig` to `arch/arm/configs/`;
7. copies the vendor tree when `--vendor-src`/`VENDOR_SRC` is provided.

Without a vendor tree it prints a warning and continues. `--require-vendor`
turns this into an error before the long `repo sync`.

After a manual `repo sync`, run `setup-tree.sh` again to restore the patches and
device tree: `repo sync` may overwrite `system/core`.

### `sync-device.sh`

```bash
bash tools/sync-device.sh [--tree DIR] [--device-repo DIR] [--dry-run]
```

Copies `device/yota/yotaphone2` from the repository into the build tree with
`rsync --delete`. The repository clone is the source of truth: commit changes
there first, then synchronize. Local edits in
`<tree>/device/yota/yotaphone2` are overwritten.

### `build.sh`

```bash
bash tools/build.sh [--tree DIR] [--jobs N] [--log FILE] [--dry-run] [target ...]
```

With no targets it builds `bootimage systemimage`:

```bash
bash tools/build.sh
bash tools/build.sh bootimage
bash tools/build.sh epd-manager YotaEpdShellProto
bash tools/build.sh bacon
```

`mka bacon` may stop at the OTA stage because of `TARGET_NO_RECOVERY` (the
device recovery partition is too small); `boot.img`/`system.img` may already
exist by then. The default log path is
`~/.cache/yota2-lineage/build-<date>.log` (override with `--log` or
`YOTA2_LOG_DIR`).

### `verify.sh`

```bash
bash tools/verify.sh [--tree DIR]
```

Checks that `boot.img` and `system.img` exist and reports their sizes, prints
info about other images and warns if an old `recovery.img` is present in
`out/`. It does not hash or flash anything.

## Environment variables

| Variable | Meaning |
|---|---|
| `YOTA2_BUILD_TREE` | Build tree path (takes precedence over `ANDROID_BUILD_TOP`) |
| `ANDROID_BUILD_TOP` | Build tree path if set in the current shell |
| `VENDOR_SRC` | Path to `vendor/yota/yotaphone2` |
| `SYNC_JOBS` | `repo sync` jobs, default 4 |
| `MIN_FREE_GB` | Minimum free space, default 100 GiB |
| `KERNEL_URL`, `KERNEL_BRANCH`, `KERNEL_COMMIT` | Kernel source overrides |
| `YOTA2_LOG_DIR` | Log directory for `build.sh` |

The default build tree is `~/android/lineage-18.1`.

## Environment and external data

- You need **WSL2 + Ubuntu 22.04** or native Linux x86_64. The scripts cannot
  enable WSL, install Ubuntu or enlarge the disk.
- You need **network**, `sudo` and about 150 GB free on ext4. `repo sync` and the
  first build take hours.
- `tools/install-deps.sh` installs apt packages, but **not** `adb`/`fastboot`
  and it does not download vendor blobs.
- Vendor blobs are not in the repository. Look in a local archive, on the device
  (`/system/vendor`, `/vendor/lib` via `adb shell`) or in community sources such
  as the [4pda thread](https://4pda.to/forum/index.php?showtopic=797643&st=5940#entry107596664).
  The project's working vendor tree was collected from the LineageOS 18.1
  bacon (msm8974) image, not stock 6.0.1; do not mix QMI versions. Verify
  rights and SHA-256.
- The scripts **do not flash** the phone. Device preparation (backup, TWRP,
  unlock, ADB debugging, `adb`/`fastboot`) and flashing are described in
  [Readme.1st.en.md](../Readme.1st.en.md) and
  [docs/BUILD.md](../docs/BUILD.md#9-прошивка-и-проверка-на-устройстве).

## For agents

- Run `doctor.sh` first; for missing packages use `bootstrap.sh --yes` or
  `install-deps.sh`.
- `--dry-run` shows the plan without changes; every script supports `--help`.
- Agents should use exit codes and read the `build.sh` log. Do not download
  proprietary blobs autonomously or flash the device without explicit owner
  confirmation.
- Read `Readme.1st.*.md` and `docs/BUILD.md` first; after `repo sync`, run
  `setup-tree.sh` again.

## Common issues

- **`python: not found`** — `python-is-python3` is not installed; run
  `install-deps.sh`.
- **`repo: command not found`** — install the dependencies or activate the
  Ubuntu 22.04 environment.
- **Low disk space / tree on `/mnt`** — move the clone and tree into WSL ext4;
  `setup-tree.sh` refuses to build under `/mnt`.
- **WebView is an LFS pointer** — `setup-tree.sh` runs `git lfs pull`; if you
  did it manually, repeat it in `external/chromium-webview`.
- **No `yotaphone2-vendor.mk`** — the vendor tree is incomplete or the wrong
  directory was passed; retry with the correct `--vendor-src`.
- **Build fails at OTA** — known `TARGET_NO_RECOVERY` limitation; use
  `boot.img`/`system.img` and run `verify.sh`.
- **An old `recovery.img` remains in `out/`** — do not flash it; the current
  configuration does not build recovery.

See [docs/BUILD.md](../docs/BUILD.md) for the manual steps, disk/CPU
requirements and known kernel/ADSP/QMI issues.
