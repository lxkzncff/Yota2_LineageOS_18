# YotaPhone 2 (YD201, msm8974): восстановление рабочей Yota-системы с vendor-overlay

**Дата:** 2026-12-17  
**Режим:** read-only исследование. Устройство не подключалось, `adb`/`fastboot` не запускались. `Repo` (кроме чтения), `device/yota/yotaphone2`, `vendor/yota/yotaphone2`, ядро и публикация `Yota2_LineageOS_18` не изменялись. Запись — только в `docs/yota-rebuild/` и `work/yota-rebuild/`.

**Обозначения:** **[Ф]** — проверено по файлу/логу; **[И]** — вывод из фактов, на устройстве в этой задаче не проверялся; **[Г]** — гипотеза.

**Коротко:** рабочая `/system` на 2026-12-17 15:44 не сохранена. Она состояла из базы `quarantine/flash-system.img` (сборка `eng.<user>.20261215.073822`, SHA `744dd8b5…`) плюс ручной overlay, который накатывался в уже работающую систему: HIDL-сервисы audio/health/keymaster/sensors/vndservicemanager (собраны из исходников), HAL-блобы audio из bacon 18.1, полный сенсорный стек stock Yota 6.0.1, 14 stock-QMI библиотек в `/system/lib`, audio XML, stock `rmt_storage`/`rfs_access`, legacy `adbd`, `su`, `epd-manager`, `bootlog`, `YotaEpdShellProto`, обновлённые `SettingsProvider`/`org.lineageos.platform`, а также `debug_autoreboot.rc` и `yota-early-perms.rc`. Boot-образ для восстановления — проверенный `known-good/boot/dkgetrandom2.img` (SHA `6ea8aabb…`). Пересборка **только system** с этим boot достаточна: ramdisk/fstab/qcom-cmdline/QCDT не меняются. `18.1-work` — OnePlus One (bacon), как system не используется.

**Важная поправка к `docs/yota-recovery/REPORT.md`:** прямой разбор `quarantine/flash-system.img` через `debugfs` показал, что в базе **нет** `rmt_storage`, `rfs_access`, `adbd`, `su`, сенсорного стека, stock-QMI в `/system/lib`, audio/health/keymaster/sensors/vnd overlay и `debug_autoreboot.rc`/`yota-early-perms.rc`. Утверждение «в base уже есть stock rmt_storage» не подтверждается. Эти файлы — часть overlay, а не базы (см. `extracted/BASE_AUDIT.txt`).

---

## 0. Ответы на пять вопросов

1. **Как была собрана рабочая система.**
   - База — Yota-сборка `lineage_yotaphone2-userdebug 11 RQ3A.211001.001 eng.<user>.20261215.073822 test-keys` из `quarantine/flash-system.img` [Ф].
   - Overlay собирался **не образом**, а пофайлово: исходниковые HIDL-сервисы и утилиты собирались модулями в WSL-дереве (`m ...`), после чего файлы из `out/target/product/yotaphone2/system` переносились в `/system` устройства; HAL-блобы брались из bacon 18.1 или stock Yota 6.0.1. Следы — каталоги `backup/debug/audio-fix`, `health`, `keymaster*`, `sensors`, `current-sensors`, `stock-qmi`, `twrp-adbd`, `wifi-perms` с датами 16–17 декабря, совпадающими с логами сборки [Ф].
   - Точные команды `adb push`/`cp` не сохранились; их отсутствие — главный пробел. Файловый состав и назначение восстанавливаются по логам init и по `out/` [И].
2. **Что именно входило в overlay.**
   - `built` (27 файлов): `android.hardware.audio.service` + rc, `health@2.1-service` + impl + rc + VINTF, `keymaster@3.0-service` + impl + rc + `libkeymaster3device.so`, `sensors@1.0-service` + rc, `vndservicemanager` + rc, `bootlog`, `epd-manager`, `YotaEpdShellProto.apk`, `su`, `SettingsProvider` (APK/odex/vdex), `org.lineageos.platform` (jar/odex/vdex), `SystemUI` active-only (APK/odex/vdex).
   - `donor-audio` (29 файлов): 6 `vendor/lib/hw` библиотек, 3 `vendor/lib` (libacdb*/libaudioclient_shim), 20 audio XML; 9 бинарных библиотек побайтно совпадают с bacon 18.1. Из XML `mixer_paths.xml` — stock Yota, `audio_policy_configuration.xml` — локальная адаптация (не hash bacon), остальные XML — из bacon/локально [Ф].
   - `donor-sensors` (6): stock Yota `sensors.msm8974.so`, `libsensor1.so`, `libsensor_reg.so`, `sensors.qcom`, `sensor_def_qcomdev.conf` + AOSP wrapper `android.hardware.sensors@1.0-impl.so` (совпадает с bacon) [Ф].
   - `donor-qmi` (14): stock Yota QMI/diag/dsutils/idl/mdmdetect/smemlog/cneqmi библиотеки в `/system/lib`. Это нужно для `/system/bin/sensors.qcom`: по логу/strace он грузит QMI именно из `/system/lib`; при этом GNSS/QMI-демоны из `/vendor/bin` используют 18.1 QMI из `/vendor/lib` [Ф].
   - `donor-helper` (3): stock `rmt_storage` (27764 Б, SHA `ff614564…`) в `/vendor/bin`, stock `rfs_access` (26924 Б, SHA `cd6913e1…`) в `/vendor/bin`, legacy `adbd` (285272 Б, SHA `1f15ee7b…`) в `/system/bin`.
   - `custom` (3): `yota-early-perms.sh` (сохранился дословно), восстановленный `yota-early-perms.rc` и функционально восстановленный `debug_autoreboot.rc` (оригинал утерян).
   - `optional-uncertain` (9): Wi-Fi feature XML и 7 stock sensor feature XML; присутствие в рабочей системе не доказано, для загрузки не нужны.
   - Полный manifest с путями, SHA-256, режимами и происхождением — `extracted/manifest.tsv` (91 строка: 82 обязательных + 9 опциональных).
3. **Достаточно ли пересобрать только system.**
   - **Да**, если не менять boot/ramdisk/kernel/DT/QCDT и first-stage fstab. Проверено: `/fstab.qcom` в ramdisk `dkgetrandom2` равен текущему `device/.../rootdir/etc/fstab.qcom` (SHA `83551416…`) [Ф]. Новые rc и HAL лежат в `/vendor`/`/system`, а не в ramdisk. Boot = `dkgetrandom2.img`.
   - **Новый boot не нужен.** Он понадобится только при изменении cmdline, fstab/first-stage, ramdisk-содержимого, ядра или DTB/QCDT. Не прошивать `out/boot.img`, `boot-fix.img`, `boot-181work-dtb.img`, `18.1-work/boot.img`, bacon boot. Все они либо не проверены с рабочей системой, либо bacon.
4. **Как сохранить EPD manager, YotaEpdShell active-only, su, stock rmt_storage, SystemUI active-only.**
   - `epd-manager` и `YotaEpdShellProto` уже есть в исходниках (`yota-26`), но **не включены в `PRODUCT_PACKAGES`**; их надо собирать и устанавливать явно (в плане — модули `epd-manager`, `YotaEpdShellProto`). `YotaEpdShell` сам стартует из `BOOT_COMPLETED` (`BootReceiver`), а его active-only pin — `EpdShellView.locationActive()` через `AppOpsManager` (`OP_MONITOR_HIGH_POWER_LOCATION`, op 42) [Ф].
   - `su` собирается из исходников, лежит в `/system/xbin/su`; правило `fs_config` для него — `04750 root:shell`. Включать только для отладки. В рабочей системе он был [Ф/И].
   - `rmt_storage` — **только stock Yota 6.0.1** (`known-good/modem/rmt_storage.stock`, `ff614564…`), а не 18.1-вариант (`docs/yota-modem/extracted/from-18.1-gps/rmt_storage`, `0a5f5070…`). 18.1-вариант ищет UIO `oem_data`, которого нет в Yota DT. Stock-вариант работает с UIO `rmtfs`/`/dev/uio0` [Ф, по логу и known-good]. `rmtfs` здесь — ядерное UIO-устройство из DT, отдельный демон не нужен.
   - SystemUI active-only — патч в `frameworks/base/.../statusbar/phone/PhoneStatusBarPolicy.java` (показывать иконку location при `isLocationActive()`, а при `onLocationActiveChanged` — по `active`); он уже есть в WSL-дереве и в `out` (APK `e2767478…`). На 15:44 работал **stock** SystemUI (`00225479…`), active собран в 15:58 и на OLED не проверялся; для текущего требования «не откатывать» в сборку идёт active, но fallback на stock сохранить.
5. **Что осталось неизвестным.** Точный текст `debug_autoreboot.rc`, команды сервисов `sensors_dump`/`hwcdebug`/`epd_start_ui`, точный список/команды копирования, происхождение legacy `adbd`, наличие `SettingsProvider`/`org.lineageos.platform`/wifi-perms в именно 15:44. Это отмечено ниже и в manifest.

---

## 1. Методика и источники

Проверено:

- `quarantine/flash-system.img` → raw `work/yota-recovery/flash-system.raw.img`; `debugfs` 1.46.5; `build.prop`, `/system/vendor`, `/system/bin`, `/system/lib`, `/system/etc`, init/fstab.
- `18.1-work/system.img` (через `18.1-work-system.raw.img` в WSL) — только как донор; сверка hash'ей с `backup/debug/audio-fix` и `sensors`.
- `known-good/boot/dkgetrandom2.img` и распакованный ramdisk `work/yota-recovery/ramdisks/dkgetrandom2/root`; `docs/yota-recovery/extracted/boot/boot-analysis.md`; сравнение fstab с device tree.
- `backup/debug/*` — staging-каталоги предыдущего агента, mtime; known-good лог `stuck-after-systemui/logcat2.txt`; `sensors_qcom.strace`.
- WSL-дерево `<lineage-18.1>`: `out/target/product/yotaphone2/system`, `installed-files.txt`, `build_fingerprint.txt`, build-логи `<home>/*.log`, `git diff` в `frameworks/base`, `lineage-sdk`, `system/core`.
- `Repo/device/yota/yotaphone2`, `Repo/vendor/yota/yotaphone2`, git-коммиты `yota-26`, `yota-27`, known-good `source/`.
- Отчёты: `docs/yota-recovery`, `docs/yota-bootorder`, `docs/yota-sensors`, `docs/yota-modem`, `docs/yota-apps-port`.
- `docs/yota-modem/extracted/stock/system/bin/rfs_access`, `docs/yota-sim/...`, `Repo/lineage-base/flash/adbd.legacy`.

Ограничения: устройство не читалось; утверждения о том, что было «на устройстве 15:44», основаны на known-good логе и условиях задачи; лог после 17:03 отсутствует (см. `yota-recovery`).

---

## 2. Реконструкция рабочей конфигурации 15:44

### 2.1 Boot

| Факт | Значение |
|---|---|
| boot | `known-good/boot/dkgetrandom2.img`, 11 579 392 Б, SHA-256 `6ea8aabb790bf74d1b0a00ad15dad397054b6006e54c62ff6050693e3457ac22` |
| ядро | DKernel `3.4.0_DKernel_+ #9 Wed Dec 16 13:14:44 MSK 2026`, 4 945 016 Б [по отчёту] |
| ramdisk | gzip, 784 576 Б; содержит только `debug_ramdisk/ dev/ fstab.qcom init mnt/ proc/ sys/` |
| QCDT/DTB | 5 844 992 Б, побайтно stock Yota `dt.img`, SHA-256 `8a6c9a8aa516093d12ede3a71ddcd8dc9c4c806a5597db76ab0e85803f8427d4` |
| cmdline | `... androidboot.hardware=qcom ... androidboot.selinux=permissive buildvariant=userdebug` |
| fstab в ramdisk | `/fstab.qcom`, SHA-256 `83551416d1b5fdcd772730bd79125d9291c79ed1c47bddf6790ad3bc0b577c3b` |

Этот boot не использует DT-fstab (в Yota dt.img нет узла `android,fstab`); first-stage берёт `/fstab.qcom` из ramdisk по `ro.boot.hardware=qcom`. fstab из ramdisk побайтно равен device-tree fstab — менять его не требуется.

### 2.2 База

- `quarantine/flash-system.img` (и такой же `incomplete-flash-system.img`): 1 156 182 440 Б, SHA-256 `744dd8b5456dfea0bb161fce13fac75dff1984b15a37e5f053594ded565db5c6`; raw 1 610 612 736 Б, SHA `39ef4587…`; build `lineage_yotaphone2-userdebug 11 RQ3A.211001.001 eng.<user>.20261215.073822 test-keys`, дата `Tue Dec 15 07:37:47 MSK 2026`; fingerprint `YotaPhone/lineage_yotaphone2/yotaphone2:11/RQ3A.211001.001/eng.<user>.20261215.073822:userdebug/test-keys`.
- ext4: 393 216 блоков по 4096 Б; свободно 105 044 блоков (~430 МБ) — место для overlay есть.
- В базе уже есть: `init.qcom.rc` (SHA `11f3cfd5…`), `fstab.qcom` (`83551416…`), `epd-mirror` + `/system/etc/init/epd-mirror.rc`, `EpdMirror.apk`, графика/GNSS/cas/memtrack/rild, пять keymaster-libs, старые `SettingsProvider` (`5bc22d57…`) и `org.lineageos.platform.jar` (`45b2787f…`), stock SystemUI (`00225479…`), `audio.primary.default.so` (`04bfb025…`).
- В базе **нет** `rmt_storage`, `rfs_access`, `adbd`, `su`, epd-manager/bootlog/YotaEpdShell, audio/HAL-overlay, health/keymaster/sensors/vnd, stock-QMI в `/system/lib`, audio XML/mixer_paths, `debug_autoreboot.rc`/`yota-early-perms.rc` (см. `extracted/BASE_AUDIT.txt`). Это ключевой вывод: «просто база + 7 rc-файлов» не воспроизводит рабочую систему.

### 2.3 Overlay: откуда что взято

| Слой | Что | Источник | Доказательство |
|---|---|---|---|
| Audio HIDL service | `vendor/bin/hw/android.hardware.audio.service`, rc | собрано из исходников (лог `audio-service-build.log`, 13:48–13:50; строка `Install: .../system/vendor/bin/hw/android.hardware.audio.service`) | hash совпадает с `out` и `backup/debug/audio-fix` (`a6d1b9bb…`), бинарь не равен bacon (`f2a319da…`) |
| Health | `android.hardware.health@2.1-service`, `health@2.0-impl-2.1.so`, rc, VINTF XML | собрано из исходников (`health-build.log`, 06:13–06:23) | hash = `out`/`backup/debug/health`; не bacon |
| Keymaster | service, impl, rc, `libkeymaster3device.so`; 5 остальных keymaster-libs уже в base | собрано (`keymaster-build.log`, 15:25–15:26) | hash = `out`/`backup/debug/keymaster*`; не bacon |
| Sensors service | `android.hardware.sensors@1.0-service`, rc | собрано (`sensors-build.log`, 07:19–07:20) | hash = `out`/`backup/debug/sensors` |
| vndservicemanager | `vendor/bin/vndservicemanager`, rc | собрано (`vnd-build.log`, 23:07–23:08) | hash = `out`; в base отсутствовал |
| Audio HAL | `audio.primary.msm8974.so`, `android.hardware.audio@2.0-impl.so`, `effect@2.0-impl.so`, `r_submix`, `usb`, `primary.default`, `libacdbloader`, `libacdbrtac`, `libaudioclient_shim` | bacon 18.1 `system.img` | побайтно равны файлам bacon; base не содержал msm8974/impl |
| Audio config | 20 XML в `vendor/etc` | `mixer_paths.xml` — stock Yota 6.0.1 (`work/yota-bootorder/stock-extract/etc/mixer_paths.xml`); `audio_policy_configuration.xml` — локальная адаптация (hash не bacon); остальные — из bacon/локально | hash'и в manifest; `mixer_paths` совпадает со stock |
| Sensors HAL | stock `sensors.msm8974.so` (194292), `libsensor1.so` (52772), `libsensor_reg.so` (22064), `sensors.qcom` (407072), `sensor_def_qcomdev.conf` | stock Yota 6.0.1 (совпадают с `backup/debug/stock-sensors` и `current-sensors`) | в логе HAL регистрируется, `libsensor1` ищет `/dev/socket/sensor_ctl_socket`; hash'и в `HASHES.txt` |
| Sensors wrapper | `android.hardware.sensors@1.0-impl.so` | bacon (AOSP wrapper; hash совпадает) | в base отсутствовал; нужен HIDL passthrough |
| Stock QMI | 14 библиотек в `/system/lib` | stock Yota 6.0.1 (`backup/debug/stock-qmi`, `docs/yota-modem/extracted/stock/system/vendor/lib/`) | `sensors_qcom.strace` грузит `/system/lib/libqmi_*`, `/system/lib/libdiag.so` и т.д. |
| Modem helpers | `vendor/bin/rmt_storage` (stock), `vendor/bin/rfs_access` (stock) | `known-good/modem/rmt_storage.stock`, `docs/yota-modem/extracted/stock/system/bin/rfs_access` | known-good лог: `/vendor/bin/rmt_storage` открывает `/dev/uio0`; 18.1-вариант требует `oem_data` и падал |
| ADB | `system/bin/adbd` | `flash/adbd.legacy` == `backup/debug/twrp-adbd/adbd`, SHA `1f15ee7b…` | в base отсутствует; early-boot bind в логе не сработал; работает APEX adbd |
| EPD | `system/bin/epd-manager` (yota-26), `system/bin/bootlog` (yota-27) | собрано из исходников | known-good лог: `/system/bin/epd-manager` запущен, `bootlog` запущен |
| EPD shell | `system/app/YotaEpdShellProto/YotaEpdShellProto.apk` | собрано (yota-26; `yotaepdshell-build*.log`) | known-good лог: `com.yota.epdshell`; active-only pin в `EpdShellView.java` |
| Root | `system/xbin/su` | собрано (`su-build.log`, 13:33–13:35) | hash = `known-good/root/su` `b1e96752…` |
| Settings / platform | `SettingsProvider.apk` (+oat), `org.lineageos.platform.jar` (+oat) | собрано после базы (10:25, 15:03) с патчами `frameworks/base` и `lineage-sdk` | out newer than base; патчи в `extracted/patches/` |
| SystemUI | active-only APK/odex/vdex | собрано 15:58–15:59; патч `PhoneStatusBarPolicy.java` | hash = `known-good/systemui-active` `e2767478…`; в base stock `00225479…` |
| Custom init | `debug_autoreboot.rc`, `yota-early-perms.rc` + `yota-early-perms.sh` | ручные; скрипт сохранён в `backup/debug/yota-early-perms-current.sh`; rc восстановлены | known-good лог: парсинг rc, сервисы rmt_storage/rfs_access/sensors/... |

Режимы для образа (как их выставит `fs_config` и как их надо выставить при ручном push):

- ELF-бинарники/демоны в `/system/bin`, `/system/xbin`, `/vendor/bin` — `0755 root:shell` (`0:2000`); `su` — `04750 root:shell`;
- `.so`, `.xml`, `.conf`, `.rc`, `.apk` — `0644 root:root` (или `root:shell` для vendor-файлов по правилам fs_config);
- `yota-early-perms.sh` — `0755`, но исполняется через `/system/bin/sh`;
- владелец в образе определяется `mkuserimg_mke2fs`/`fs_config` по пути; при ручном push в работающую систему надо выставлять `chmod` явно.

### 2.4 Как это собиралось (команды)

В WSL сохранились логи отдельных сборок; `run-*.sh` содержат опечатки и реальными командами не являются. Фактические команды — интерактивные `m -j2 <module>` (или `mm`/`mma` для отдельных модулей) в `<lineage-18.1>`:

```bash
cd <lineage-18.1>
source build/envsetup.sh
lunch lineage_yotaphone2-userdebug
m -j2 android.hardware.audio.service
m -j2 android.hardware.health@2.1-service
m -j2 android.hardware.keymaster@3.0-service
m -j2 android.hardware.sensors@1.0-service
m -j2 vndservicemanager
m -j2 su
m -j2 bootlog
m -j2 epd-manager YotaEpdShellProto
m -j2 SettingsProvider org.lineageos.platform
m -j2 SystemUI
```

Подтверждение: `audio-service-build.log` заканчивается `Install: .../system/vendor/bin/hw/android.hardware.audio.service`; `health-build.log` — установкой service/impl; `vnd-build.log` — `Install: .../system/vendor/bin/vndservicemanager`; `su-build.log` — `Install: .../system/xbin/su`; `systemui-active-build.log` — сборкой active SystemUI 15:58–15:59.

Копирование/установка на устройство:

- В `out/system` эти модули уже лежат по правильным путям; именно их hash совпадает с файлами в `backup/debug/*` [Ф].
- Полного `system.img` с overlay нет. На устройстве после прошивки базы файлы появились как отдельные (в логе init у них SELinux-метка `system_file`, а сервисы запускаются), поэтому overlay накатывался вручную поверх работающей системы (adb push/root или TWRP) [И]. Точные команды не сохранены.
- `yota-early-perms.sh` и rc, `debug_autoreboot.rc`, `/system/bin/adbd` в `out` отсутствуют — это ручные файлы/копии.

### 2.5 init и свойства

Фактические rc-файлы рабочей системы (по known-good логу):

```
/vendor/etc/init/hw/init.qcom.rc
/vendor/etc/init/android.hardware.audio.service.rc
/vendor/etc/init/android.hardware.cas@1.2-service.rc
/vendor/etc/init/android.hardware.gnss@1.0-service.legacy.rc
/vendor/etc/init/android.hardware.graphics.allocator@2.0-service.rc
/vendor/etc/init/android.hardware.graphics.composer@2.1-service.rc
/vendor/etc/init/android.hardware.health@2.1-service.rc
/vendor/etc/init/android.hardware.keymaster@3.0-service.rc
/vendor/etc/init/android.hardware.media.omx@1.0-service.rc
/vendor/etc/init/android.hardware.memtrack@1.0-service.rc
/vendor/etc/init/android.hardware.sensors@1.0-service.rc
/vendor/etc/init/boringssl_self_test.rc
/vendor/etc/init/debug_autoreboot.rc
/vendor/etc/init/rild.legacy.rc
/vendor/etc/init/vendor_flash_recovery.rc
/vendor/etc/init/vndservicemanager.rc
/vendor/etc/init/yota-early-perms.rc
```

`init.qcom.rc` (в базе и в источнике) делает только `mount_all` и QMI-сервисы (`qmuxd`, `netmgrd`, `loc_launcher`); остальные сервисы были в `debug_autoreboot.rc` и в собственных rc HAL. `debug_autoreboot.rc` парсил и запускал:

- early-boot: `write /sys/kernel/boot_adsp/boot 1`, `start vendor.audio-hal`, `rmt_storage`, `rfs_access`, `mount bind /system/bin/adbd /apex/com.android.adbd/bin/adbd` (bind завершился `No such device`);
- post-fs-data: `sensors` (`/system/bin/sensors.qcom`);
- boot: `logcat_to_cache*`, `bootlog`, `sensors_dump`, `hwcdebug`;
- `sys.boot_completed=1`: `epd-manager`, `epd_start_ui`.

Точный текст `debug_autoreboot.rc` не сохранён; в `extracted/overlay/vendor/etc/init/debug_autoreboot.rc` лежит функциональная реконструкция (без диагностических `sensors_dump`/`hwcdebug`/`epd_start_ui`, точный синтаксис которых неизвестен). Она — **не байтовая копия**. `yota-early-perms.rc` восстанавливается как `exec -- /system/bin/sh /vendor/bin/yota-early-perms.sh`; в логе это `starting service 'exec N (/system/bin/sh ...)'`.

Свойства:

- fingerprint базы и рабочей системы — `YotaPhone/lineage_yotaphone2/yotaphone2:11/RQ3A.211001.001/eng.<user>.20261215.073822:userdebug/test-keys`;
- `WITH_ADB_INSECURE := true` и `PRODUCT_DEFAULT_PROPERTY_OVERRIDES += persist.sys.usb.config=adb` уже в `device.mk` (yota-23);
- `system.prop` содержит msm8974/Yota значения (density 480, opengles 196608, radio и т.п.), отдельного overlay-property-файла не найдено;
- при новой сборке build id/fingerprint изменится (новый BUILD_NUMBER), но префикс `YotaPhone/lineage_yotaphone2/yotaphone2:11/RQ3A.211001.001/` и суффикс `:userdebug/test-keys` должны сохраниться.

### 2.6 Что именно потеряно

1. Точный `debug_autoreboot.rc` (именно сервисные блоки `rmt_storage`, `rfs_access`, `sensors`, `epd-manager`, `logcat_to_cache*`).
2. Определения/команды `sensors_dump`, `hwcdebug`, `epd_start_ui`.
3. История/команды ручного копирования (`adb push` и т.п.).
4. Точный путь `libsensor1.so`/`libsensor_reg.so`: в отчёте `yota-sensors` проверка упоминает `/system/lib`, но остальные отчёты и manifest исходят из `/vendor/lib`; в рабочем логе HAL успешно грузится. В плане используется `/vendor/lib` (стандарт для HAL), при необходимости можно продублировать в `/system/lib` — файлы малы и идентичны; это **[И]**.
5. Присутствие `wifi-perms` и sensor feature XML в 15:44 не доказано (опциональная группа manifest).
6. Происхождение/работоспособность legacy `/system/bin/adbd` как Android 11 adbd; bind в known-good логе не сработал, APEX adbd стартовал.
7. Полный образ `/system` на 15:44. TWRP-backup/образ нужно искать на устройстве/носителях — это приоритет 0, если найдётся.

---

## 3. Конкретный план пересборки

### 3.1 Предусловия и проверки безопасности

1. Не запускать `adb`/`fastboot` в рамках исследования. Ниже — только host-сборка; прошивка — отдельный шаг после бэкапа.
2. Не делать `repo sync`, `git checkout`, `git clean` в WSL-дереве: там лежат незакоммиченные патчи `frameworks/base` (SystemUI active, SettingsProvider debug), `lineage-sdk` (ProfileTriggerHelper) и `system/core` (first-stage fix + debug). Проверить их наличие:
   ```bash
   cd <lineage-18.1>
   git -C frameworks/base diff --stat
   git -C lineage-sdk diff --stat
   git -C system/core diff --stat
   grep -q isLocationActive frameworks/base/packages/SystemUI/src/com/android/systemui/statusbar/phone/PhoneStatusBarPolicy.java
   ```
3. Проверить boot/fstab:
   ```bash
   sha256sum <workspace>/Repo/lineage-base/known-good/boot/dkgetrandom2.img
   # 6ea8aabb...7ac22
   sha256sum <workspace>/Repo/device/yota/yotaphone2/rootdir/etc/fstab.qcom
   # 83551416...7c3b; равен fstab в ramdisk dkgetrandom2
   ```
4. Убедиться, что в WSL используются актуальные `device/yota/yotaphone2` и `vendor/yota/yotaphone2` из `Repo` (yota-27). В WSL-дереве сейчас совпадают, кроме лишнего `sensors_mock` в `Repo` (не критично).
5. Не собирать `boot`/`recovery`: целевая сборка — `systemimage`, boot остаётся `dkgetrandom2`.

### 3.2 Хост-сборка

Рекомендуемый вариант — скрипт `extracted/scripts/rebuild-system.sh` (в WSL):

```bash
CONFIRM_REBUILD=1 bash <workspace>/docs/yota-rebuild/extracted/scripts/rebuild-system.sh
```

Скрипт последовательно:

1. Проверяет SHA `dkgetrandom2`, fstab и наличие патчей.
2. `source build/envsetup.sh; lunch lineage_yotaphone2-userdebug; m -j2 systemimage` — собирает текущую Yota-систему (включая active SystemUI, SettingsProvider, platform jar, epd-mirror).
3. Дособирает модули, которых нет в `PRODUCT_PACKAGES`: `android.hardware.audio.service`, `health@2.1-service`, `keymaster@3.0-service`, `sensors@1.0-service`, `vndservicemanager`, `bootlog`, `epd-manager`, `YotaEpdShellProto`, `su`.
4. `apply-overlay.sh` проверяет SHA каждого файла из `manifest.tsv` и кладёт donor/custom файлы в `out/.../system`; `built`-файлы уже лежат там после сборки, им выставляется режим.
5. `m -j2 systemimage-nodeps` перепаковывает `system.img` из `out/system` (без пересборки зависимостей).
6. Копирует результат в `work/yota-rebuild/out/yota-system-<timestamp>.img`, пишет SHA, запускает `verify-image.sh`.

Если не нужна полная пересборка (out уже актуален), можно `SKIP_FULL_BUILD=1`, но тогда активность текущих исходников/SystemUI/платформы должна быть проверена отдельно.

Ручной эквивалент (для понимания):

```bash
cd <lineage-18.1>
source build/envsetup.sh
lunch lineage_yotaphone2-userdebug
m -j2 systemimage
m -j2 android.hardware.audio.service android.hardware.health@2.1-service \
     android.hardware.keymaster@3.0-service android.hardware.sensors@1.0-service \
     vndservicemanager bootlog epd-manager YotaEpdShellProto su
bash <workspace>/docs/yota-rebuild/extracted/scripts/apply-overlay.sh
m -j2 systemimage-nodeps
bash <workspace>/docs/yota-rebuild/extracted/scripts/verify-image.sh \
     <lineage-18.1>/out/target/product/yotaphone2/system.img
```

Важно: `apply-overlay.sh` по умолчанию **падает** при несовпадении hash (защита от незаметной регрессии). Если после осознанного изменения кода hash изменился — `--allow-drift`; это должно быть отдельным решением, не «чтобы собралось».

### 3.3 Ожидаемый результат

- `ro.build.fingerprint`: `YotaPhone/lineage_yotaphone2/yotaphone2:11/RQ3A.211001.001/<new build>:userdebug/test-keys`; **не** `oneplus/bacon/A0001`.
- `ro.build.display.id`: `lineage_yotaphone2-userdebug 11 RQ3A.211001.001 <new build> test-keys`.
- `/system/vendor/etc/init/hw/init.qcom.rc` с `mount_all /vendor/etc/fstab.qcom --early/--late`.
- `/system/vendor/etc/fstab.qcom` (1976 Б) на месте.
- В `/system/vendor/etc/init` есть audio/health/keymaster/sensors/vndservicemanager/debug_autoreboot/yota-early-perms.
- В `/system/vendor/bin`: `rmt_storage` = `ff614564…` (не 18.1), `rfs_access` = `cd6913e1…`, `yota-early-perms.sh`, `vndservicemanager`.
- В `/system/vendor/bin/hw`: audio service, health service, keymaster service, sensors service.
- В `/system/vendor/lib`: libsensor1/reg, stock HAL, audio HAL/impl, keymaster/health impl.
- В `/system/vendor/lib/hw`: `sensors.msm8974.so` = `ca2deb81…`, `android.hardware.sensors@1.0-impl.so` = `7966697e…`, `audio.primary.msm8974.so` = `3b722166…`.
- В `/system/lib`: 14 stock-QMI (QMI-only для `/system/bin/sensors.qcom`).
- В `/system/bin`: `sensors.qcom` = `d7f796c3…`, `adbd` = `1f15ee7b…`, `epd-manager`, `bootlog`, `epd-mirror`.
- В `/system/xbin`: `su` mode `04750`.
- В `/system/app/YotaEpdShellProto/YotaEpdShellProto.apk`; в `/system/etc/sensors/sensor_def_qcomdev.conf`.
- SystemUI: active-only APK `e2767478…`, odex `23f92c57…`, vdex `f2a452b5…` (или, если осознанно возвращаем 15:44, stock `00225479…`).

### 3.4 Как потом закрепить в исходниках (не сделано в этой задаче)

Сейчас overlay существует только в `out`. Чтобы `mka systemimage` воспроизводил его без ручных шагов, нужно (отдельной задачей, с коммитами без push):

1. В `device/yota/yotaphone2/device.mk` добавить в `PRODUCT_PACKAGES`: `android.hardware.audio.service`, `android.hardware.health@2.1-service`, `android.hardware.keymaster@3.0-service`, `android.hardware.sensors@1.0-service`, `vndservicemanager`, `epd-manager`, `YotaEpdShellProto`, `bootlog`, `su` (su — только debug); prebuilt-модули audio/sensor/stock-QMI/stock-helpers — через `PRODUCT_PACKAGES` и vendor `Android.mk`.
2. В `vendor/yota/yotaphone2` добавить блобы (audio HAL + XML, stock sensors + QMI, stock rmt_storage/rfs_access/adbd) и `add-vendor-*` модули; `PRODUCT_COPY_FILES` для XML/конфигов.
3. Сервисы из `debug_autoreboot.rc` и `yota-early-perms.rc` перенести в `init.qcom.rc` (`boot_adsp`, rmt_storage/rfs_access, sensors, epd-manager, логгер), `yota-early-perms` заменить на `on early-boot exec sh ...` либо встроенные chown/chmod; затем убрать debug-файлы. Это отдельная задача после восстановления, не менять сейчас.
4. Патчи `frameworks/base`, `lineage-sdk`, `system/core` хранить в `Repo`/коммитах (они сейчас только в WSL-рабочем дереве; выгружены в `extracted/patches/`).
5. Учесть, что `device.mk`/`vendor.mk` сейчас не включают эти модули; без шага 1–2 стандартная сборка их не даст.

### 3.5 Проверка образа до устройства

`verify-image.sh` проверяет:

- fingerprint (Yota, не bacon);
- каждый обязательный файл manifest по SHA-256 через `debugfs`;
- `init.qcom.rc` (`mount_all`), `fstab.qcom`, отсутствие `init.bacon.rc`;
- `rmt_storage`/`rfs_access`/sensor/audio/SystemUI группы.

Дополнительно вручную на образе:

```bash
RAW=.../system.raw.img   # после simg2img
debugfs -R 'stat /system/vendor/bin/rmt_storage' "$RAW"
debugfs -R 'stat /system/vendor/lib/hw/sensors.msm8974.so' "$RAW"
debugfs -R 'cat /system/build.prop' "$RAW" | grep -E 'fingerprint|display.id'
```

После успешной проверки:

- **boot**: `fastboot flash boot Repo/lineage-base/known-good/boot/dkgetrandom2.img` (если на устройстве ещё не он). Не использовать `out/boot.img`, `boot-fix.img`, `boot-181work-dtb.img`, `18.1-work/boot.img`, bacon boot.
- **system**: прошивать только новый `yota-system-<timestamp>.img`; `quarantine/flash-system.img`, `incomplete-flash-system.img` и `18.1-work` не использовать.
- **data**: не wipe. Перед любыми действиями — TWRP backup `data` и текущего `system`, сохранить `/proc/last_kmsg`, `/cache/logcat*`, текущие `/system`-модификации.

### 3.6 Проверка на устройстве после прошивки (будущее, не в этой задаче)

```bash
adb devices
adb shell getprop sys.boot_completed                    # 1
adb shell getprop ro.build.fingerprint                  # YotaPhone/... / userdebug/test-keys
adb shell getprop ro.hardware                           # qcom
adb shell getprop ro.crypto.state                       # unsupported
adb shell df -h /data; adb shell ls /data/system/users/0
adb shell getprop init.svc.vendor.audio-hal
adb shell getprop init.svc.health-hal-2-1
adb shell getprop init.svc.vendor.keymaster-3-0
adb shell getprop init.svc.vendor.sensors-hal-1-0
adb shell getprop init.svc.vndservicemanager
adb shell getprop init.svc.rmt_storage
adb shell getprop init.svc.rfs_access
adb shell getprop init.svc.epd-manager
adb shell ps -A | grep -E 'sensors|rmt_storage|rfs_access|epd|adbd|audio|health|keymaster'
adb shell dumpsys activity services | grep -i -E 'epdshell|EpdShellService'
adb shell dumpsys package com.yota.epdshell | grep -E 'versionName|codePath'
adb shell pidof com.android.systemui
adb shell service list | grep -E 'android.hardware.(audio|health|keymaster|sensors|gnss)'
adb shell sha256sum /system/vendor/bin/rmt_storage \
  /system/vendor/lib/hw/sensors.msm8974.so /system/vendor/lib/libsensor1.so \
  /system/system_ext/priv-app/SystemUI/SystemUI.apk
adb shell su 0 id
adb shell logcat -d -b crash
adb shell dmesg | grep -Ei 'surfaceflinger|zygote|adsp|modem|sensors'
```

Ожидаемо: `boot_completed=1`, Yota fingerprint, все `init.svc.*` = `running`, `/data` смонтирован и не затёрт, SurfaceFlinger не падает в цикл, USB/ADB работает. Если ADB не поднимается, проверить `init.svc.adbd`, `readlink /proc/$(pidof adbd)/exe`, `mount | grep adbd`; помнить, что в known-good логе early-bind **не сработал**, а APEX adbd стартовал — не считать bind обязательным [Ф].

---

## 4. Нужен ли новый boot/ramdisk

**Вывод: для этой задачи — нет.** Пересборка system с `dkgetrandom2` достаточна, если:

- `fstab.qcom` в ramdisk остаётся SHA `83551416…` (совпадает с текущим device tree); first-stage mount не меняется;
- `BoardConfig.mk` cmdline/kernel/DT не меняются;
- новые файлы не требуют изменений ramdisk (`init`/`fstab`) — в плане все новые rc лежат в `/vendor` (system) и `/system/etc/init`.

Почему: first-stage init в `dkgetrandom2` уже содержит патч `init-msm8974-platform-subsystem.patch` (проверка `subsystem` через `Readlink`) и `/fstab.qcom`; второй этап читает `/system/etc/init/hw/init.rc` и `/vendor/etc/init/hw/init.qcom.rc` из новой system. Опыт: working 15:44 уже работал с dkgetrandom2 при base system от 15 декабря (разные сборки init в ramdisk и system); система-часть обновляется независимо.

Когда boot всё же понадобится:

- изменение `fstab.qcom`/first-stage, добавление файлов в ramdisk, смена `androidboot.*`/selinux, смена ядра, изменение DT/QCDT;
- если понадобится обновить `init` в ramdisk (сейчас там init 1 353 240 Б, в system — 780 824 Б; first-stage патч проверен в ramdisk).

В этом случае:

- собирать из `kernel-dk` с Yota stock `dt.img` (QCDT `8a6c9a8a…`) и ramdisk из того же дерева;
- **никогда** не брать bacon `dt.img`/bacon boot (`18.1-work/boot.img` имеет bacon QCDT 225 280 Б и `androidboot.hardware=bacon`);
- `boot-181work-dtb` имеет Yota QCDT, но bacon kernel/ramdisk и **нет fstab** в ramdisk — не использовать;
- `out/boot.img` / `boot-fix.img` (13.8 МБ) не тождественны `dkgetrandom2`; не прошивать без отдельной проверки SHA/QCDT/cmdline.

Проверка QCDT/DTB у boot:

```bash
sha256sum Repo/lineage-base/known-good/boot/dkgetrandom2.img
# 6ea8aabb...
# хвост QCDT: SHA 8a6c9a8aa516093d12ede3a71ddcd8dc9c4c806a5597db76ab0e85803f8427d4
```

---

## 5. Сохранение EPD manager, YotaEpdShell active-only, su, rmt_storage/rmtfs, SystemUI active-only

| Компонент | Где сейчас | Как сохранить/восстановить | Проверка |
|---|---|---|---|
| `epd-manager` | `Repo/device/yota/yotaphone2/epd/epd_manager.cpp`, модуль `epd-manager` (yota-26); `out/system/bin/epd-manager` | включить в сборку (в script — `m epd-manager` + overlay); init-сервис/старт на `sys.boot_completed=1` (в реконструированном rc), как в known-good логе | `getprop init.svc.epd-manager` = running; `/system/bin/epd-manager` = `0a97203b…`; сокет `epd_manager` |
| `YotaEpdShell` active-only | `Repo/device/yota/yotaphone2/epd/YotaEpdShell`, модуль `YotaEpdShellProto`; APK `4f52d429…`; active-only pin в `EpdShellView.locationActive()` (AppOps op 42) | `m YotaEpdShellProto` и установить `/system/app/YotaEpdShellProto/YotaEpdShellProto.apk`; приложение само стартует из `BootReceiver` (BOOT_COMPLETED); **не** откатывать `EpdShellView.java`; `epd_start_ui` из потерянного rc не обязателен | `dumpsys package com.yota.epdshell`; `dumpsys activity services | grep EpdShellService`; active pin на EPD |
| root `su` | `out/system/xbin/su` (собран 13:35), `known-good/root/su` `b1e96752…` | только debug: собрать `su` и положить `/system/xbin/su`; режим `04750` (fs_config), не включать в релиз; owner root:shell | `adb shell su 0 id`; `ls -l /system/xbin/su` |
| `rmt_storage` stock | `known-good/modem/rmt_storage.stock` `ff614564…`; в рабочем логе — `/vendor/bin/rmt_storage`; 18.1-вариант `0a5f5070…` не использовать | положить stock в `/system/vendor/bin/rmt_storage`; сервис `service rmt_storage /vendor/bin/rmt_storage`, `class core`, `user root`; early-boot (как в рабочем debug rc) | `sha256sum` = `ff614564…`; `ps -A | grep rmt_storage`; нет строки `Matching UIO shared mem device not found for oem_data` |
| `rmtfs`/UIO | в DT ядра Yota есть `rmtfs_sharedmem`/UIO `rmtfs`; отдельного `rmtfs`-демона в stock нет; 18.1 `rmt_storage` требует `oem_data` | использовать stock `rmt_storage`; не менять DT; проверить `/sys/class/uio/uio0/name` = `rmtfs`; не подменять stock на 18.1 из `docs/yota-modem/extracted/from-18.1-gps/rmt_storage` | `ls /sys/class/uio/uio0`; dmesg; работа `qmuxd`/модема |
| SystemUI active-only | `frameworks/base/.../PhoneStatusBarPolicy.java` (патч в WSL; `extracted/patches/frameworks-base-SystemUI-active-only.patch`); `out` APK `e2767478…`; known-good `systemui-active/` | не откатывать патч; собрать SystemUI из текущего дерева (скрипт `m systemimage` включает) или восстановить три файла из `known-good/systemui-active`; на 15:44 работал stock `00225479…` — хранить как fallback; active на OLED не проверялся | `pidof com.android.systemui`; path `/system/system_ext/priv-app/SystemUI`; SHA APK/odex/vdex; UI шторка/иконка |
| `yota-early-perms` | `backup/debug/yota-early-perms-current.sh` (`5f7df08b…`) | положить `/system/vendor/bin/yota-early-perms.sh`; rc `exec -- sh ...` на early-boot; **исправить/учесть** `exit 0` в строке 87 до блока sensor-dirs (строки 88–96 никогда не выполнялись) — это отдельная известная проблема, не откат | `logcat`/`getprop`; права EPD/touch/sysfs |

---

## 6. Факты, выводы, гипотезы (сводка)

**[Ф] Проверено по файлам:**

- base SHA/fingerprint/содержимое; base не содержит rmt_storage/rfs_access/adbd/su/sensors/overlay; база имеет 430 МБ свободного места.
- dkgetrandom2 SHA, QCDT = stock Yota dt.img, fstab в ramdisk = device fstab, cmdline permissive.
- out-модули 16–17 декабря собраны из исходников; их hash совпадает со staging-файлами backup/debug; audio HAL-блобы побайтно bacon; `mixer_paths.xml` = stock; `audio_policy_configuration.xml` не bacon.
- sensors.qcom грузит QMI из `/system/lib` (strace), в рабочем логе запущены rmt_storage/rfs_access/sensors/audio/keymaster/health/vnd.
- SystemUI active `e2767478…` собран 15:58; base stock `00225479…`.
- Патчи SystemUI/SettingsProvider/lineage-sdk/system-core присутствуют в WSL-дереве; fstab/init.qcom.rc в Repo и base совпадают (init `11f3…`, fstab `8355…`).

**[И] Выводы (не проверены на устройстве):**

- overlay накатывался вручную в `/system` (adb/TWRP) после прошивки базы; точные команды утеряны.
- `SettingsProvider` и `org.lineageos.platform` из out (10:25/15:03) присутствовали в рабочей системе; на загрузку не влияют, но в текущей сборке появятся автоматически.
- `libsensor1.so`/`libsensor_reg.so` лежат в `/vendor/lib`; проверочная команда `yota-sensors` с `/system/lib` — вероятная опечатка/иной layout.
- `epd_start_ui` не критичен: `YotaEpdShell` стартует из `BootReceiver`; при необходимости можно запустить вручную `am start-foreground-service`.
- legacy `adbd` нужен лишь как fallback; APEX adbd уже стартовал.

**[Г] Гипотезы/неопределённости:**

- точный текст `debug_autoreboot.rc`;
- наличие/путь `wifi-perms` и sensor feature XML;
- влияние proper SELinux-контекстов при сборке образа (вместо ручного push с `system_file`) — permissive должен сохранить работу, но после перехода в enforcing проверить;
- работоспособность legacy adbd в Android 11;
- причина отсутствия сенсоров (race/ADSP/QMI) — см. `yota-sensors`; пересборка этот вопрос не решает.

**Поправки к прежним отчётам:**

- `yota-recovery`: base **не** содержит stock `rmt_storage`; `rmt_storage`/`rfs_access`/`adbd`/`su` — overlay.
- `yota-bootorder`: рекомендация «оставить QMI только в `/vendor/lib`» не описывает рабочую систему 15:44; там был смешанный layout (stock QMI в `/system/lib` + 18.1 в `/vendor/lib`). Для точного восстановления сохраняем смешанный; объединение — отдельная задача с проверкой sensors.
- `yota-modem`: 18.1 `rmt_storage` не использовать; рабочая система использовала stock (подтверждено known-good и логом).
- `yota-recovery`: early-bind adbd в рабочем логе упал (`No such device`), а adbd всё равно стартовал; не считать bind доказанно необходимым. Legacy `adbd` оставить для совместимости/fallback.
- `known-good/system/` сейчас пуст; образ `18.1-work` лежит в `quarantine/18.1-work-bacon-system.img` (не Yota).

---

## 7. Ранжированный исполнимый план

### P0 — восстановить загрузку без потери данных

1. **Сохранить текущее состояние** (позже, при доступе): TWRP backup `Boot`, `System`, `Data`; вытащить текущий `/system`-модификации, `/cache/logcat*`, `/proc/last_kmsg` до перезагрузки; проверить, не найден ли где-то полный pre-incident образ. Не wipe data.
2. **Проверить/зафиксировать boot** `dkgetrandom2` (SHA `6ea8aabb…`) как единственный boot для восстановления.
3. **Собрать новый system** по `rebuild-system.sh` (только host; устройство не трогать). Результат — `work/yota-rebuild/out/yota-system-<timestamp>.img`, SHA, offline-verify.
4. **Прошить только system** (и boot `dkgetrandom2`, если нужно) после бэкапа. Не прошивать `18.1-work`, `flash-system.img`, `incomplete-flash-system.img`, bacon boot.
5. **Проверить** `boot_completed=1`, fingerprint, ADB, `/data`, SystemUI, EPD manager, YotaEpdShell/active pin, su, rmt_storage, sensors HIDL, audio/health/keymaster, GNSS.

### P1 — закрепить воспроизводимость

6. Перенести overlay в `device/yota/yotaphone2` и `vendor/yota/yotaphone2` (PRODUCT_PACKAGES, prebuilt blobs, PRODUCT_COPY_FILES) и закоммитить (без push).
7. Перенести нужные сервисы из `debug_autoreboot.rc` в `init.qcom.rc`, убрать/заменить debug-файлы; `yota-early-perms` встроить в init или оставить проверенный rc.
8. Закрепить патчи `frameworks/base` (SystemUI active, SettingsProvider), `lineage-sdk`, `system/core` в Repo/коммитах; при желании убрать отладочные `Slog`/`LOG` (не откатывая функциональные изменения).
9. Сохранить полный новый образ и его SHA в known-good/рабочем архиве после успешной загрузки; вести TWRP-backup после каждого успешного этапа.

### P2 — отдельные задачи, не мешать восстановлению

10. Разобраться с sensors (порядок запуска/ADSP/QMI) по `docs/yota-sensors`; не подменять стек без необходимости.
11. Проверить active-only SystemUI на OLED; при проблемах — откат только SystemUI на stock-набор, не на bacon.
12. Перенести/убрать диагностические `sensors_dump`/`hwcdebug`/`epd_start_ui`, лишние логи и debug-модификации.
13. Проверить SELinux contexts после сборки образа (permissive → enforcing когда-нибудь).

---

## 8. Приложение: файлы `docs/yota-rebuild/extracted/`

- `manifest.tsv` — 91 запись (82 обязательных, 9 опциональных): `group, status, dest_under_system, source_file, mode, expected_sha256, size, note`.
- `HASHES.txt` — ключевые SHA-256 (изображения, boot, QCDT, rmt_storage, sensors, SystemUI, audio).
- `BASE_AUDIT.txt` — что реально есть/нет в `quarantine/flash-system.img`.
- `overlay/` — rc/XML/conf/script:
  - `vendor/etc/init/{debug_autoreboot.rc (reconstructed), yota-early-perms.rc, android.hardware.audio.service.rc, android.hardware.health@2.1-service.rc, android.hardware.keymaster@3.0-service.rc, android.hardware.sensors@1.0-service.rc, vndservicemanager.rc}`;
  - `vendor/etc/vintf/manifest/android.hardware.health@2.1.xml`;
  - `vendor/etc/` 20 audio XML (включая `mixer_paths.xml`, `audio_policy_configuration.xml`);
  - `vendor/bin/yota-early-perms.sh`;
  - `etc/sensors/sensor_def_qcomdev.conf`;
  - опционально: `vendor/etc/permissions/android.hardware.wifi*.xml`, `etc/permissions/android.hardware.sensor.*.xml`.
- `patches/` — `frameworks-base-SystemUI-active-only.patch`, `frameworks-base-SettingsProvider-debug-logging.patch`, `lineage-sdk-ProfileTriggerHelper-wifi-null.patch`, `system-core-init-firststage-debug.patch`.
- `scripts/` — `rebuild-system.sh`, `apply-overlay.sh`, `verify-image.sh`.
- `README.md` — назначение, предупреждения, ограничения.

Полные бинарные файлы overlay в docs не копировались; их source path, размер и SHA — в `manifest.tsv`.

---

**Итог:** восстановление возможно без отката кода и без wipe данных: собрать system из текущего дерева, поверх `out/system` наложить описанный overlay (скрипт делает это host-side), перепаковать `systemimage-nodeps`, проверить offline, затем прошить только system с `dkgetrandom2` (boot не менять). Главные риски — утерянный `debug_autoreboot.rc`, смешанный QMI-layout (stock в `/system/lib` для sensors.qcom), legacy adbd и непроверенный active SystemUI; все они отмечены и имеют fallback/проверки.
