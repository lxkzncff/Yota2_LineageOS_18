# Start here

This is an **unofficial LineageOS 18.1 based** project for the YotaPhone 2
(YD201, Snapdragon 801 / MSM8974). It is an early bring-up, not a finished ROM:
an image built from the current tree may fail to boot, and working with the
device can cause data loss. See [STATUS.md](STATUS.md) for the current state.

The project is not affiliated with Yota Devices or The LineageOS Project and is
not endorsed by them.

## What you need before starting

- **Host:** Windows 11 + WSL2 with Ubuntu 22.04 (the verified setup) or native
  Linux x86_64. Building on Windows itself is not supported.
- **Resources:** about 150 GB free **inside WSL ext4** (not on `/mnt/e`), 16 GB
  RAM, preferably 4+ cores and several hours of build time.
- **Network and `sudo`:** `repo sync` downloads tens of GB, and `apt` needs
  administrator rights.
- **Kernel source:** the setup script clones it from a pinned public commit.
- **Vendor blobs:** they are not in this repository. Provide
  `vendor/yota/yotaphone2` with the GNSS/QMI/Adreno blobs. Possible sources:
  - a device with a compatible installed image: check `/system/vendor` and
    `/vendor/lib` with `adb shell` (it may contain only a subset and may not be
    the matching version set);
  - the project owner's local archive or community sources such as the
    [4pda YotaPhone 2 firmware thread](https://4pda.to/forum/index.php?showtopic=797643&st=5940#entry107596664);
  - the working set used by this project came from the **LineageOS 18.1 bacon**
    (msm8974) image, not stock 6.0.1. Do not mix QMI libraries from different
    versions.
  - Use only files you have the right to use. Do not commit vendor blobs or
    publish them in the public repository.
- **Phone:** back up data (TWRP backup and/or `adb pull /sdcard`), have
  TWRP/a known-good recovery, an unlocked bootloader, USB debugging enabled,
  `adb`/`fastboot` (platform-tools) available, and a charged battery.

> Flashing is not automated by the scripts. Before flashing, read section 9 of
> [docs/BUILD.md](docs/BUILD.md#9-прошивка-и-проверка-на-устройстве) and
> [known-good/README.md](known-good/README.md); verify SHA-256 and never flash
> anything from the quarantine list.

## Tools used

Build host: WSL2 + Ubuntu 22.04, Git, `repo`, Python 3, OpenJDK 11 and the stock
`breakfast`/`mka` workflow from the LineageOS 18.1 tree; `tools/install-deps.sh`
installs the apt packages. Device side: `adb` and `fastboot` from Android
platform-tools, TWRP/a known-good recovery, and `known-good/` for verified
images. The scripts do not flash: flashing and recovery are manual, following
[docs/BUILD.md](docs/BUILD.md#9-прошивка-и-проверка-на-устройстве) and
[known-good/README.md](known-good/README.md).

## Quick start

Run these commands **inside WSL/Linux**, from a clone of the repository on ext4:

```bash
mkdir -p ~/yota2
cd ~/yota2
git clone https://github.com/lxkzncff/Yota2_LineageOS_18.git
cd Yota2_LineageOS_18

# 1. Check the environment (read-only)
bash tools/doctor.sh

# 2. Prepare the build tree. --yes allows apt installation if packages are missing.
#    Without --vendor-src, GNSS/QMI/Adreno blobs will be missing.
bash tools/bootstrap.sh --vendor-src /path/to/vendor --yes

# 3. Build boot.img and system.img (this can take hours)
bash tools/build.sh

# 4. Check that the images exist
bash tools/verify.sh
```

Alternatively, run the steps manually:

```bash
bash tools/doctor.sh
bash tools/install-deps.sh
bash tools/setup-tree.sh --vendor-src /path/to/vendor
bash tools/build.sh
bash tools/verify.sh
```

Without `--yes`, `bootstrap.sh` will not install packages itself; it will ask
you to run `install-deps.sh`. If vendor blobs are not available, omit
`--vendor-src`: the build may still succeed, but the image will lack the
GNSS/QMI/Adreno components. `--require-vendor` makes a missing vendor tree a
hard error.

See [tools/README.en.md](tools/README.en.md) for script options, flags and
environment variables. The manual build path is in
[docs/BUILD.md](docs/BUILD.md); EPD-specific instructions are in
[docs/yota-epd/AGENT.md](docs/yota-epd/AGENT.md).

## If an agent is doing the work

Give the agent this file, [tools/README.en.md](tools/README.en.md) and
[docs/BUILD.md](docs/BUILD.md). It can run `doctor.sh`,
`bootstrap.sh --yes`, `build.sh` and read the logs. A human still has to:

- install WSL2/Ubuntu and allocate disk space;
- provide vendor blobs and confirm the right to use them;
- connect the phone, confirm bootloader/unlock/flash actions and make a backup;
- make licensing and redistribution decisions.

An agent must not flash the phone without explicit confirmation from the owner.
For a build-only task, reaching `verify.sh` is enough; flashing is a separate
step from the documentation.

## Next reading

- [tools/README.en.md](tools/README.en.md) — how to use the scripts;
- [docs/BUILD.md](docs/BUILD.md) — manual build and known issues;
- [CONTRIBUTING.md](CONTRIBUTING.md) — contribution rules, DCO and licenses;
- [STATUS.md](STATUS.md) — what is verified and what is not;
- [known-good/README.md](known-good/README.md) — verified artifacts and SHA-256.

The project comes with no warranty; use it at your own risk.
