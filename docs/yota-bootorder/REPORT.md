# YotaPhone 2 (YD201, msm8974): порядок инициализации оборудования

**Stock Android 6.0.1 (6.0.1-RU1.1.47) и текущая LineageOS 18.1 / Android 11**

Дата: 2026-12-17  
Режим: только исследование (read-only). Устройство не подключалось, `adb`/`fastboot` не запускались, исходники в `Repo`, `<lineage-18.1>` и ядро не изменялись. Изменения только в `docs/yota-bootorder/` и `work/yota-bootorder/`.

**Материалы:**

- `docs/yota-bootorder/extracted/` — извлечённые stock/current конфиги, DTS, логи и manifest;
- `work/yota-bootorder/` — вспомогательные скрипты и сырые результаты;
- stock image: `Repo\6.0.1-RU1.1.47\system.img`;
- stock ramdisk: `Repo\boot601\ramdisk_root`;
- текущее дерево/продукт: `Repo\device\yota\yotaphone2`, `<lineage-18.1>/out/target/product/yotaphone2`;
- текущее ядро: `<kernel-dk>`;
- предыдущие отчёты: `docs/yota-modem`, `docs/yota-sensors`, `docs/yota-gps`, `docs/yota-wifi`, `docs/yota-camera`, `docs/yota-nfc`.

В тексте явно разделены:

- **[Ф]** — проверенный факт по локальному файлу/строке/логу;
- **[И]** — вывод из исходников или измеримого состояния (не проверялся на устройстве в этом отчёте);
- **[Г]** — гипотеза/то, что нужно проверить на устройстве.

---

## 0. Краткий ответ

1. **Ядро и device tree Yota уже поддерживают всё нужное.** В `Repo\kernel-src` и `kernel-dk` есть узлы `qcom,msm-adsp-loader`, `qcom,pil-q6v5-lpass`, `qcom,pil-q6v5-mss`, `qcom,pil-pronto`, `rmtfs_sharedmem`, `pn544`, `cyttsp5`, `s1d13522`; в конфигурации включены `CONFIG_MSM_ADSP_LOADER`, `CONFIG_SENSORS_ADSP`, `CONFIG_MSM_PIL_LPASS_QDSP6V5`, `CONFIG_MSM_PIL_MSS_QDSP6V5`, `CONFIG_MSM_PIL_PRONTO`, `CONFIG_WCNSS_CORE`, `CONFIG_UIO_MSM_SHAREDMEM`. **[Ф]** Активный DTB по содержимому совпадает со stock (проверено для `dtb_028`, model `8974Pro-AA/AB MTP`). Значит, для ADSP/modem/sensors/NFC/touch/EPD **не требуется менять DT**; проблема — в init/userspace/упаковке. **[И]**

2. **Из трёх основных подсистем (ADSP, modem, WCNSS) только ADSP требует явного sysfs-триггера из init.** В stock это `write /sys/kernel/boot_adsp/boot 1` в `on early-boot` (`init.qcom.rc:49`). Modem загружается по открытию `/dev/smdcntl0` драйвером `qmuxd`; WCNSS загружается ядром из probe драйвера `wcnss_wlan`. **[Ф]** `adsp-loader` вызывает `subsystem_get("adsp")` и ждёт завершения загрузки; после успешной записи ADSP уже `ONLINE` (это не асинхронный «запустил и забыл»). **[Ф]**

3. **Stock-порядок по классам:** `core` (qseecomd, rmt_storage, rfs_access, qcom class scripts) → `main` (qmuxd, netmgrd, adsprpcd, wcnss-service, rild) → `late_start` (sensors, loc_launcher, audiod, qcamerasvr). `rmt_storage`/`rfs_access` должны быть **до** `qmuxd`, потому что именно `qmuxd` открывает `/dev/smdcntl0` и тем самым запускает модем. **[Ф]**

4. **В текущем продукте этого порядка нет.** В `Repo\device\yota\yotaphone2\rootdir\etc\init.qcom.rc` нет `boot_adsp`, нет `rmt_storage`/`rfs_access`, нет `sensors`, `wcnss-service`, `adsprpcd`, `qcamerasvr`; в `vendor/yota/yotaphone2` нет соответствующих бинарников и библиотек. Нет QCOM-правил в `ueventd` и нет `qmi_config.xml`. `gnss` и `sensors` HIDL-сервисы имеют `class hal`, то есть стартуют раньше `qmuxd` и раньше появления sensor-сокета. **[Ф]**

5. **Текущий запущенный образ — ручная смесь, а не продукт.** В логах присутствует `/vendor/etc/init/debug_autoreboot.rc`, которого нет в дереве/продукте. Он стартует `sensors` в `post-fs-data` (до ADSP), `audio-hal` в `early-boot`, `rmt_storage`/`rfs_access` в `early-boot`, запускает модем в `early-boot` (до того как `qmuxd` открыл `smdcntl0`), а `qmuxd` при этом стартует только в `nonencrypted`. Это не stock-порядок и не воспроизводится сборкой. **[Ф по логам]**

6. **ADSP/sensors: подтверждён сценарий «ADSP не поднят» (H2), а не только гонка тайминга (H1).** В логе текущего образа нет строки загрузки ADSP (`pil-q6v5-lpass ... loading`), есть только probe `using secure boot`; ручная запись `1` поднимает `adsp.mdt/adsp.b*`. Демон `sensors.qcom` стартует в `post-fs-data` до записи ADSP и до инициализации SNS, поэтому `/dev/socket/sensor_ctl_socket` не появляется. **[Ф/И]** После исправления ADSP демон нужно стартовать уже **после** синхронной загрузки ADSP; в A11 это можно сделать прямо в `on early-boot` (улучшение относительно stock, где он стартовал в `late_start`).

7. **Modem/QMI: использовать один набор QMI.** В текущем продукте QMI-библиотеки — 18.1 в `/vendor/lib`; в ручном образе на устройстве дополнительно лежат stock 6.0.1 QMI в `/system/lib` — это не воспроизводится сборкой и создаёт риск смешения версий. Рекомендуется: QMI 18.1 только в `/vendor/lib`, все QMI-клиенты — в `/vendor/bin`; stock `rmt_storage` оставить как единственное осознанное исключение (он не требует `oem_data` и не падает в Yota-совместимом UIO; проверено на устройстве). Также нужны: `qmi_config.xml` в `/system/etc/data/`, `librmnetctl.so` для `netmgrd`, QMI RIL-библиотеки и `rild.libpath`/`rild.libargs`. **[Ф/И]**

8. **GNSS:** пользовательская часть уже есть (HIDL-обёртка, `gps.msm8974.so`, `loc_launcher`, `gps.conf`), но HIDL-сервис стартует с `class hal` до `qmuxd`. После оживления модема это не обязательно фатально (процесс повторяет QMI), но для чистого порядка его следует перевести в `class late_start` (или стартовать по готовности `qmuxd`/модема). **`loc_launcher` уже `late_start`; менять его класс не нужно.** **[Ф/И]**

9. **Wi-Fi:** до починки host driver и userspace Wi-Fi не заработает ни при каком порядке. Нужно: `CONFIG_PRONTO_WLAN=y` (сейчас в device-defconfig опции нет, в `kernel-dk/.config` — `=m`, а `pronto_wlan.ko`/`wlan.ko` не собраны), `wcnss_service` + его библиотеки, WCNSS-конфиги, HIDL Wi-Fi/wpa_supplicant/hostapd/wificond. Сервис `wcnss-service` — `class main` (после `qmuxd` по порядку определения) + каталоги `/data/vendor/wifi`. WCNSS PIL при этом уже загружается ядром автоматически. **[Ф/И]**

10. **Удалить/перенести ручные хаки:** `debug_autoreboot.rc` (ранние `sensors`, ранний `audio-hal`, ранний запуск модема, `sensors_dump`, `hwcdebug` и т.п.), `yota-early-perms.rc` перенести в проверяемый rc; `WITH_ADB_INSECURE` и `persist.sys.usb.config=adb` — только на время bring-up. Всё нужное должно быть в `init.qcom.rc` и в `vendor/yota/yotaphone2`.

---

## 1. Источники, метод и границы достоверности

### 1.1. Что именно проверено

- Stock `system.img` смонтирован через `debugfs`; извлечены `/etc`, `/vendor/etc`, `/vendor/firmware`, `/build.prop`, ключевые бинарники и списки `/lib`, `/vendor/lib`, `/lib/hw`, `/vendor/lib/hw`. Полный список — в `extracted/MANIFEST.md`.
- Stock ramdisk (`Repo\boot601\ramdisk_root`) прочитан целиком: `init.rc`, `init.qcom.rc`, `init.target.rc`, `fstab.qcom`, `init.class_main.sh`, `init.qcom.sh`, `init.qcom.early_boot.sh`, `init.qcom.usb.rc`, `ueventd.qcom.rc`, `default.prop`.
- Из stock `boot.img`/`dt.img` взяты DTB. Активный вариант определён по строке из `backup/debug/last_kmsg.txt:11`:
  `model: Qualcomm MSM 8974Pro-AA/AB MTP` → `dtb_028`. В дереве 30 вариантов DTB; это **вывод по модели**, а не прямое чтение `/sys/firmware/devicetree` с устройства. **[И]**
- Текущий продукт: `<lineage-18.1>/out/target/product/yotaphone2` (файлы `system/...`, `ramdisk`, `root`), текущее дерево `Repo\device\yota\yotaphone2`.
- Логи: `backup/debug/logcat2.txt`, `logcat3.txt`, `last_kmsg.txt`. Они относятся к конкретным запускам ручного образа и не доказывают поведение чистого продукта. **[Ф для тех запусков]**
- Предыдущие отчёты использованы как источник уже проверенных локальных находок (особенно `docs/yota-modem`, `docs/yota-sensors`, `docs/yota-gps`, `docs/yota-wifi`).

### 1.2. Ограничения

- Содержимое `/vendor/etc/init/debug_autoreboot.rc` и `/vendor/etc/init/yota-early-perms.rc` в дереве отсутствует; доступны только строки лога. Поэтому точная команда, которая на `debug_autoreboot.rc:94` инициирует загрузку модема, не установлена.
- Раздел `modem` (firmware-раздел) не дампился; наличие `adsp.mdt`/`modem.mdt`/`wcnss.mdt` подтверждается логами загрузки и ручным `write 1`.
- Утверждения о том, что HIDL-обёртка загружает legacy HAL лениво, о поведении `wcnss-service` при гонке с `qmuxd`, о совместимости конкретных 18.1 RIL-библиотек — это **[И]/[Г]**, требующие проверки на устройстве.

---

## 2. Stock Android 6.0.1: как на самом деле идёт инициализация

### 2.1. Ядро и DT: кто загружает подсистемы

| Подсистема | DT / имя | `qcom,firmware-name` | Кто инициирует загрузку | Что видно в DT | Источник |
|---|---|---|---|---|---|
| ADSP / LPASS | `qcom,lpass@fe200000`, совместимость `qcom,pil-q6v5-lpass` | `adsp` | **init**: `write /sys/kernel/boot_adsp/boot 1` | `qcom,msm-adsp-loader` с `qcom,adsp-state = <0>` | `kernel-src/arch/arm/boot/dts/msm8974.dtsi:1782-1804`, `init.qcom.rc:49` |
| Modem / MSS | `qcom,mss@fc880000`, `qcom,pil-q6v5-mss` | `mba` (затем `modem`) | **`qmuxd`**: `open("/dev/smdcntl0")` → `smd_pkt_open` → `subsystem_get("modem")` | `qcom,pil-self-auth`, MBA | `kernel-dk/arch/arm/mach-msm/smd_pkt.c:838`, `pil-q6v5-mss.c:245,380` |
| WCNSS / Pronto | `qcom,pronto@fb21b000`, `qcom,pil-pronto`; `qcom,wcnss-wlan@fb000000` | `wcnss` | **ядро**: `subsystem_get("wcnss")` из probe `wcnss_wlan` | `qcom,has-pronto-hw`, `qcom,wcnss-pm` | `kernel-dk/drivers/net/wireless/wcnss/wcnss_wlan.c:2601-2603` |
| RMTFS (UIO) | `rmtfs_sharedmem` | — | kernel UIO; userspace `rmt_storage` ищет UIO по имени `rmtfs` | только `reg-names = "rmtfs"`; `oem_data` нет | `msm8974.dtsi:357-361`, `rmt_storage` |
| RFS | `dsp_sharedmem`/`mdm_sharedmem` | — | userspace `rfs_access` | `rfsa_dsp`/`rfsa_mdm` | DTS |
| NFC | `pn544@28` | — | драйвер ядра; HAL/framework позже | `nxp,pn544`, GPIO, `vreg_*` | DTS |
| Touch | `tsc1@26`, `tsc2@28` | — | драйвер cyttsp5; прошивка встроена в ядро | `cy,cyttsp5_i2c_adapter` front/back | DTS, `CONFIG_EXTRA_FIRMWARE` |
| EPD | `s1d13522fb`, `s1d13522@0` | — | драйвер + userspace `epd_device.default.so`/Yota EPD | `qcom,s1d13522`; прошивка `epson/cmds1d13522.fw` встроена | DTS, `CONFIG_EXTRA_FIRMWARE` |

Ключевые следствия:

- `qcom,adsp-state = <0>` означает «ADSP выключен». Пока в `boot_adsp` не записано `1`, `adsp_loader_do()` не вызывает `subsystem_get("adsp")`. **[Ф]** Это ровно текущая проблема: в нашем `init.qcom.rc` записи нет.
- `subsystem_restart.c` (текущее ядро) в `subsystem_get()` вызывает `subsys_start()`, а `subsys_start()` ждёт `err_ready` и только после этого ставит состояние `ONLINE`. То есть запись в `boot_adsp` **блокирует** init до фактической готовности ADSP. **[Ф]** Это важно для планирования: после `write 1` можно сразу стартовать `sensors.qcom` и не бояться, что SNS ещё не поднят.
- Modem не грузится «сам по себе»: в DT имя подсистемы `modem`, но узел MSS имеет `firmware-name = "mba"`; загрузка MBA и затем modem происходит через `subsystem_get("modem")`. Инициатор — открытие SMD-пакета (в штатном случае `qmuxd`). Значит, **`rmt_storage` должен успеть стартовать до `qmuxd`**. **[Ф/И]**
- WCNSS PIL загружается из probe ядра, а не init-скриптом. `wcnss-service` нужен для QMI-калибровки/NV и работает поверх уже загруженного WCNSS. **[Ф/И]**
- Kernel config stock/current (по `Repo/device/.../kernel/yotaphone2_defconfig` и `kernel-dk/.config`) содержит `CONFIG_MSM_ADSP_LOADER=y`, `CONFIG_SENSORS_ADSP=y`, `CONFIG_MSM_PIL_LPASS_QDSP6V5=y`, `CONFIG_MSM_PIL_MSS_QDSP6V5=y`, `CONFIG_MSM_PIL_PRONTO=y`, `CONFIG_WCNSS_CORE=y`, `CONFIG_MSM_ADSPRPC=y`, `CONFIG_UIO_MSM_SHAREDMEM=y`, `CONFIG_MSM_SMD_QMI=y`, `CONFIG_MSM_IPC_ROUTER=y`. **[Ф]**
- `CONFIG_MSM_ADSPRPC=y` в текущем ядре означает встроенный `adsprpc`, а не модуль. Stock `init.target.rc:96` делает `insmod /system/lib/modules/adsprpc.ko`, но такого файла в stock `system.img` нет. Для A11 эта строка не нужна и вводит в заблуждение. **[Ф]**

### 2.2. Как init находит firmware

- Stock `init` (бинарник) содержит строки `/etc/firmware`, `/vendor/firmware` и `/firmware/image`. Firmware-запросы ядра (`request_firmware` → uevent) обслуживает init; путь `/firmware/image` — штатный для Yota. **[Ф]**
- В A11 firmware-загрузчик — `ueventd`; `/system/etc/ueventd.rc:1` содержит:
  `firmware_directories /etc/firmware/ /odm/firmware/ /vendor/firmware/ /firmware/image/`.
  То есть адаптировать A11 к `/firmware/image` **не нужно** — путь уже есть. **[Ф]**
- Stock `init.qcom.modem_links.sh` создаёт симлинки из `/system/etc/firmware` на `/firmware/image/*` (modem/adsp/wcnss/mba). В доступных rc/скриптах вызова этого скрипта не найдено; в stock `init` строки `init.qcom.modem_links.sh`/`syspart_fixup` также не найдены. По выводам — это legacy-скрипт, **не полагаться на него**. В A11 он не нужен. **[Ф/И]**
- `qmi_config.xml` — отдельная история: `qmuxd` жёстко открывает `/system/etc/data/qmi_config.xml` (строка есть и в stock 6.0.1, и в 18.1 `qmuxd`). В текущем продукте этого файла нет. **[Ф]**
- `qmi_fw.conf` в stock отсутствует; искать/создавать его для функциональности не нужно (он упоминается в библиотеках как необязательный debug-конфиг). **[Ф/И, см. также yota-modem]**

### 2.3. Монтирование и последовательность стадий

Stock `fstab.qcom` содержит только `/system`, `/data` и USB. `/cache`, `/persist`, `/firmware` монтируются явно в `init.target.rc` (`on fs`):

```rc
on fs
    mount_all fstab.qcom
    wait /dev/block/platform/msm_sdcc.1/by-name/cache
    mount ext4 ... /cache nosuid nodev barrier=1
    wait /dev/block/platform/msm_sdcc.1/by-name/persist
    mount ext4 ... /persist nosuid nodev barrier=1
    wait /dev/block/platform/msm_sdcc.1/by-name/modem
    mount vfat ... /firmware ro context=u:object_r:firmware_file:s0,...
```

Это даёт `/firmware` **до** `early-boot`; следовательно, `write /sys/kernel/boot_adsp/boot 1` в `early-boot` выполняется, когда файлы прошивки уже доступны. **[Ф]** В A11 `/firmware` прописан в fstab без `latemount` и монтируется в `on fs` через `mount_all --early`, то есть тоже до `early-boot`. **[Ф]**

Stock `init.rc` (упрощённо):

| Стадия | Что делает stock |
|---|---|
| `on early-init`/`init` | базовые каталоги, свойства, debugfs |
| `on fs` | `mount_all fstab.qcom`; `/cache`, `/persist`, `/firmware` (в `init.target.rc`) |
| `on post-fs` | logd, remount rootfs, права |
| `on post-fs-data` | vold, logd, /data-деревья; в `init.qcom.rc` создаются `/data/misc/wifi`, `/data/misc/location`, `/data/nfc`, `/data/time` и т.д. |
| `on load_persist_props_action` | persist-свойства |
| `on firmware_mounts_complete` | `rm /dev/.booting` |
| `on early-boot` | **`write /sys/kernel/boot_adsp/boot 1`**; `exec /init.qcom.early_boot.sh`; в `init.target.rc` — права EPD sysfs |
| `on boot` | `class_start core`; `insmod adsprpc.ko`; `start qcamerasvr`; права/сервисы |
| `on nonencrypted` | `class_start main`; `class_start late_start` |
| `on property:vold.decrypt=trigger_restart_framework` | повторный `class_start main/late_start` + `start qcom-c_main-sh` |

`init.qcom.rc` импортирует `init.qcom.usb.rc` и `init.target.rc`. Order классов в stock: `core` → `main` → `late_start`. `init.class_main.sh` (сервис `qcom-c_main-sh`, `class main`) запускает `qmuxd`, а затем (при `ro.use_data_netmgrd=true`) `netmgrd`; `init.qcom.sh` (сервис `qcom-sh`, `class late_start`) запускает `sensors`.

#### Сводная временная шкала stock

| # | Момент / триггер | Что происходит | Кто / сервис | Зависимость |
|---|---|---|---|---|
| 1 | Kernel probe | Регистрируются PIL-драйверы adsp/modem/wcnss; создаётся `/sys/kernel/boot_adsp/boot`; UIO `rmtfs`; probe `wcnss_wlan` запрашивает `wcnss.mdt`; pn544/cyttsp5/s1d13522 probe; touch/EPD firmware уже в ядре | kernel, `adsp-loader`, `pil-*`, `wcnss_wlan`, UIO, NFC/touch/EPD | WCNSS firmware ждёт `/firmware` |
| 2 | `on fs` | `mount_all fstab.qcom`; монтируются `/system`, `/data` (как в fstab), `/cache`, `/persist`, `/firmware` | init, `init.target.rc` | `/firmware` до early-boot |
| 3 | `on post-fs-data` | vold/logd, каталоги `/data/misc/*`, `/data/nfc`, `/data/time`, location-каталоги | init, `init.qcom.rc` | — |
| 4 | `on early-boot` | **`write /sys/kernel/boot_adsp/boot 1`**; `exec /init.qcom.early_boot.sh`; права EPD sysfs | init, `adsp-loader`; скрипт | `/firmware` уже смонтирован; запись ждёт ADSP |
| 5 | `on boot` / `class_start core` | `qseecomd`, `rmt_storage`/`rfs_access` (по `ro.boot.emmc`), `qcom-c_core-sh`; `insmod adsprpc.ko`; `start qcamerasvr` | `core`; `init.target.rc` | rmt/rfs до `main`/`qmuxd` |
| 6 | `on nonencrypted` / `trigger_restart_framework` → `class_start main` | `qcom-c_main-sh` → **`qmuxd`** → `open(/dev/smdcntl0)` → загрузка modem; `netmgrd`; `adsprpcd`; `wcnss-service`; `thermal-engine`; `rild`; IMS-демоны | `main` | Модем появляется здесь, после rmt/rfs |
| 7 | `class_start late_start` | `qcom-sh` → `start_sensors` (если `/dev/sensors`); `loc_launcher`; `audiod`; `time_daemon`; `qcamerasvr` (уже стартовал по `on boot`) | `late_start` | sensors — после ADSP; QMI LOC — после модема |
| 8 | Framework / user | SensorService загружает legacy HAL; `LocationManager`/GNSS; Wi-Fi при включении (`wpa_supplicant`, `wcnss`); NfcService; аудио/дисплей/EPD; USB/ADB | system_server, HAL, `system/bin` | зависит от готовности QMI/ADSP |
| 9 | USB/ADB | `init.qcom.usb.rc` / `init.usb.configfs.rc`, `adbd`, свойства `sys.usb.config` | init, adbd | не зависит от QMI/ADSP |

Замечание к шагу 6: в stock `qmuxd` и `wcnss-service` оба в `main`; `qmuxd` имеет `disabled` и стартует из скрипта, поэтому формальный порядок «сначала wcnss-service, потом qmuxd» возможен. В bacon 18.1 `qmuxd` — обычный `main`-сервис и объявлен раньше `wcnss-service`; для A11 это лучше. **[И]**

### 2.4. Stock-сервисы, классы и триггеры

| Сервис | Путь | RC | Класс / статус | Запуск | Роль и зависимости |
|---|---|---|---|---|---|
| `rmt_storage` | `/system/bin/rmt_storage` | `init.qcom.rc:399-405` | `core`, `disabled` | `on property:ro.boot.emmc=true` | UIO `rmtfs`, QMI-сервер EFS/storage; должен быть до модема |
| `rfs_access` | `/system/bin/rfs_access` | `init.qcom.rc:407-413` | `core` | auto + `on property:ro.boot.emmc=true` | RFS-сервер для модема/DSP |
| `qmuxd` | `/system/bin/qmuxd` | `init.qcom.rc:481-485` | `main`, `disabled` | `init.class_main.sh` при `ro.baseband` | QMI-мультиплексор; открывает `/dev/smdcntlN` и запускает модем |
| `netmgrd` | `/system/bin/netmgrd` | `init.qcom.rc:487-489` | `main`, `disabled` | `init.class_main.sh` при `ro.use_data_netmgrd=true` | data/rmnet; зависит от QMI |
| `sensors` | `/system/bin/sensors.qcom` | `init.qcom.rc:491-495` | `late_start`, `disabled` | `init.qcom.sh` (`start_sensors`) | SNS на ADSP; QMI over IPC Router; создаёт `/dev/socket/sensor_ctl_socket` |
| `qcom-sh` | `/system/bin/sh /init.qcom.sh` | `init.qcom.rc:651-654` | `late_start` | auto | создаёт `/data/misc/sensors`, стартует `sensors` |
| `loc_launcher` | `/system/bin/loc_launcher` | `init.qcom.rc:623-626` | `late_start` | auto | QMI LOC/IZat; зависит от QMI |
| `qcamerasvr` | `/system/bin/mm-qcamera-daemon` | `init.target.rc:201-204` | `late_start`, также `start qcamerasvr` в `on boot` | `start qcamerasvr` (`init.target.rc:97`) | камера; нужен ADSP/QMI-слой |
| `audiod` | `/system/bin/audiod` | `init.target.rc:260-263` | `late_start` | auto | audio-демон |
| `adsprpcd` | `/system/bin/adsprpcd` | `init.target.rc:255-258` | `main` | auto | userspace ADSP RPC; kernel `adsprpc` |
| `wcnss-service` | `/system/bin/wcnss_service` | `init.target.rc:322-326` | `main`, oneshot | auto | QMI-калибровка WCNSS/NV; зависит от модема/QMI |
| `qseecomd` | `/system/bin/qseecomd` | `init.target.rc:227-230` | `core` | auto | TEE/QSEE; не является триггером модема |
| `thermal-engine` | `/system/vendor/bin/thermal-engine` | `init.target.rc:242-248` | `main` | auto | thermal |
| `time_daemon` | `/system/bin/time_daemon` | `init.target.rc:250-253` | `late_start` | auto | время |
| `ril-daemon` | `/system/bin/rild` | `init.rc:644-649` | `main` | auto | RIL; `rild.libpath`/`rild.libargs` из build.prop |
| `wpa_supplicant` | `/system/bin/wpa_supplicant` | `init.qcom.rc:547-559` | `main`, `disabled` | framework/HAL при включении Wi-Fi | Wi-Fi supplicant |
| `hostapd` | `/system/bin/hostapd` | `init.qcom.rc:691-696` | `late_start`, `disabled` | framework | softAP |
| `qcom-post-boot` | `/system/bin/sh .../init.qcom.post_boot.sh` | `init.qcom.rc:656-660` | `late_start`, `disabled` | `sys.boot_completed=1` | mpdecision/qosmgrd и т.п. |

В `init.target.rc` также выставляются `restart_level related` для `subsys0..2` (`init.target.rc:152-163`); в текущем A11 этого нет. На отсутствие ADSP это не влияет, но на поведение при сбоях влиять может. **[И]**

### 2.5. Stock-свойства и условия

| Свойство/условие | Значение / эффект | Где |
|---|---|---|
| `ro.baseband` | `msm` на Yota; от него зависит `init.class_main.sh` (запуск `qmuxd`) | свойство устройства |
| `rild.libpath` | `/vendor/lib/libril-qc-qmi-1.so` | stock `build.prop` |
| `rild.libargs` | `-d /dev/smd0` | stock `build.prop` |
| `ro.use_data_netmgrd` | `true` → `init.class_main.sh` стартует `netmgrd` | stock `build.prop` |
| `wifi.interface` | `wlan0` | `init.qcom.rc` `on boot` |
| `ro.nfc.port` | `I2C` | stock `build.prop` |
| `persist.sys.usb.config` | `mtp`; `ro.adb.secure=1` | stock `default.prop` |
| `persist.sys.ssr.enable_debug` | пишется в `/sys/module/subsystem_restart/parameters/enable_debug` | `init.qcom.rc:48` |
| `ro.boot.emmc` | условие запуска `rmt_storage`/`rfs_access` | `init.qcom.rc` |
| `ro.qc.sdk.sensors.gestures=true`, `persist.sys.ssr.*` и др. | sensor/SSR-настройки | stock `build.prop` |

Важно: `androidboot.emmc=true` **нет** в командной строке stock `boot.img` (проверено; там `console=... androidboot.hardware=qcom ... androidboot.bootdevice=msm_sdcc.1`). Но stock-сервис всё равно запускается по `ro.boot.emmc=true`. Вероятно, свойство докидывает загрузчик. Для A11 **не стоит на это полагаться**: лучше, как в Lineage 18.1 bacon, запускать `rmt_storage`/`rfs_access` безусловно из `class core`. **[Ф + И]**

### 2.6. Firmware, разделы и файлы

| Что | Где в stock | Примечание |
|---|---|---|
| `modem.mdt`, `modem.b*` | `/firmware/image/` (раздел modem, vfat) | грузит PIL MSS по `qmuxd` |
| `mba.mdt`, `mba.b*` | `/firmware/image/` | MBA-стадия модема |
| `adsp.mdt`, `adsp.b*` | `/firmware/image/` | грузит `boot_adsp` |
| `wcnss.mdt`, `wcnss.b*` | `/firmware/image/` | грузит probe `wcnss_wlan` |
| WCNSS NV/конфиг | `/etc/wifi/WCNSS_qcom_cfg.ini`, `/etc/wifi/WCNSS_qcom_wlan_nv.bin`, `/etc/firmware/wlan/prima/WCNSS_cfg.dat` | на A11 ожидаются в `/vendor/firmware/wlan/prima` (см. yota-wifi) |
| sensor config | `/etc/sensors/sensor_def_qcomdev.conf` | демон ищет `/etc/sensors/` → `/system/etc/sensors/` |
| qmi config | `/etc/data/qmi_config.xml` | `qmuxd` открывает жёстко `/system/etc/data/qmi_config.xml` |
| NFC firmware | `/vendor/firmware/libpn544_fw.so` | HAL `nfc.default.so` |
| GPU/видео/audio firmware | `/etc/firmware/{a330_*,venus.*,...}` | часть не требуется для boot-порядка |
| host Wi-Fi driver | `/lib/modules/wlan.ko` → `/system/lib/modules/pronto/pronto_wlan.ko` | `init.qcom.wifi.sh` также умеет выбирать `prima_wlan.ko`; на Yota — pronto |
| touch/EPD firmware | встроены в ядро через `CONFIG_EXTRA_FIRMWARE` | `epson/cmds1d13522.fw`, `cypress/cyttsp5_{front,back}.fw` |
| `adsprpc.ko` | в `/lib/modules` **отсутствует** | stock `init.target.rc` всё равно делает `insmod`; в A11 `adsprpc` встроен (`=y`) |

### 2.7. Где stock-схема сама по себе неидеальна

1. `rmt_storage`/`rfs_access` привязаны к `ro.boot.emmc=true`, а не к факту монтирования/готовности UIO. Для A11 лучше безусловный `class core` (как bacon 18.1). **[Ф/И]**
2. `qmuxd` в stock — `disabled` и запускается из shell-скрипта на `vold.decrypt=trigger_restart_framework`; `qmuxd` и `wcnss-service` оба в `main`, порядок зависит от порядка определения/запуска сервисов. В bacon 18.1 `qmuxd` просто auto в `main`, а `wcnss-service` определён позже. Это проще и детерминированнее. **[И]**
3. `sensors.qcom` в stock стартует в `late_start`; система может успеть запросить sensor HAL раньше появления сокета. В A11 с HIDL-обёрткой это особенно заметно (сервис в `class hal`). Поскольку запись `boot_adsp` синхронна, демон можно безопасно стартовать **раньше**, сразу после ADSP, и тем самым убрать гонку. **[И]**
4. `init.qcom.modem_links.sh`/`init.qcom.syspart_fixup.sh` — legacy без вызова; не тащить в A11. **[Ф/И]**
5. `adsprpc.ko` insmod в stock — no-op/ошибка (файла нет; драйвер встроен). Не копировать. **[Ф]**
6. `ro.boot.emmc` как условие — хрупко (см. выше). **[Ф/И]**
7. Нет property-сигналов готовности подсистем; сервисы полагаются на порядок классов и внутренние retry. Для A11 можно улучшить это property-триггерами (см. §5).

---

## 3. Текущая LineageOS 18.1: что есть и чего нет

### 3.1. Инвентаризация продукта

Проверено по `out/target/product/yotaphone2` (не по логам устройства):

| Компонент | В продукте | Stock-аналог | Следствие |
|---|---|---|---|
| `boot_adsp` write в init | **нет** | `init.qcom.rc:49` | ADSP не поднимается |
| `rmt_storage` бинарник/сервис | **нет** | `/system/bin/rmt_storage`, `class core` | модем не получает EFS/storage-сервер |
| `rfs_access` бинарник/сервис | **нет** | `/system/bin/rfs_access`, `class core` | RFS-сервер для модема отсутствует |
| `qmuxd`, `netmgrd`, `loc_launcher` | **есть** в `/vendor/bin` | `/system/bin` | 18.1-версии; QMI transport есть |
| `sensors.qcom` | **нет** | `/system/bin/sensors.qcom` | SNS-демон отсутствует |
| `sensors.msm8974.so` | **нет** | `/vendor/lib/hw/sensors.msm8974.so` | HIDL-обёртке нечего загружать |
| `libsensor1.so`, `libsensor_reg.so` | **нет** | `/vendor/lib/` | sensor HAL не запустится |
| `sensor_def_qcomdev.conf` | нет в продукте; в дереве нет копирования | `/etc/sensors/` | демон не найдёт конфиг |
| sensor HIDL service | **есть** (`/vendor/bin/hw/...sensors@1.0-service`, rc `class hal`) | — | сервис стартует, но legacy HAL и демона нет |
| `wcnss_service` + библиотеки | **нет** | `/system/bin/wcnss_service` | калибровка/NV WCNSS не выполняется |
| `wlan.ko`/`pronto_wlan.ko` | **нет** | `/system/lib/modules/pronto/pronto_wlan.ko` | host-драйвера Wi-Fi нет; в kernel-dk `.config` `CONFIG_PRONTO_WLAN=m`, но `.ko` не собран |
| `CONFIG_PRONTO_WLAN` в device defconfig | **нет** | — | сборка не воспроизводит включение |
| HIDL Wi-Fi / wpa_supplicant / hostapd | **нет** (только `wificond`) | `/system/bin/wpa_supplicant`, `hostapd` | userspace Wi-Fi отсутствует |
| `adsprpcd` | **нет** | `/system/bin/adsprpcd` | ADSP RPC-демон отсутствует |
| `audiod` | **нет** | `/system/bin/audiod` | audio-демон отсутствует |
| `audio.primary.msm8974.so` | **нет** (есть только `audio.primary.default.so`) | `/lib/hw/audio.primary.msm8974.so` | A11 audio HAL не имеет нужного legacy-модуля; сервис `vendor.audio-hal` есть |
| `mm-qcamera-daemon`, `camera.msm8974.so` | **нет** | `/system/bin/mm-qcamera-daemon`, `/lib/hw/camera.msm8974.so` | камера не работает; см. docs/yota-camera |
| `nfc.default.so`, `libnfc*`, `libpn544_fw.so` | **нет** | `/lib/hw/nfc.default.so`, `/vendor/firmware/libpn544_fw.so` | NFC HAL/firmware отсутствуют |
| `librmnetctl.so` | **нет** | `/system/lib/librmnetctl.so` | `netmgrd` падает на линкере |
| QMI RIL libs (`libril-qc-qmi-1.so` и др.) | **нет** | `/vendor/lib` | A11 `rild` не активирует QMI RIL |
| `rild.libpath`/`rild.libargs` | **нет** в product build.prop | stock `build.prop` | `rild` уходит в sleep loop |
| `/vendor/ueventd.rc` | **нет** | stock `ueventd.qcom.rc` в ramdisk | нет прав на `/dev/smdcntl*`, `/dev/adsprpc-smd`, `/dev/wcnss*`, `/dev/pn544` |
| `qmi_config.xml` | **нет** | `/etc/data/qmi_config.xml` | `qmuxd` не находит жёстко заданный путь |
| QMI-библиотеки | 18.1 в `/vendor/lib` | stock в `/vendor/lib` (`libqmi`, `libqmi_*`, `libqmiservices`) | в продукте один набор; на ручном устройстве дополнительно лежат stock-копии в `/system/lib` (смесь) |
| `/firmware` mount | **есть** в fstab (vfat, без `latemount`) | `init.target.rc` | монтируется в `on fs`; хорошо |
| `ueventd.rc` `firmware_directories` | **есть**: `/firmware/image/` | stock init ищет `/firmware/image` | firmware-путь совместим |
| sensor/location dirs в init | location `mq`/`xtwifi` есть; sensor-каталогов нет | `/data/misc/sensors`, `/persist/sensors` | демон не стартует/не имеет прав |
| EPD/touch sysfs permissions | **нет** | stock `init.target.rc` early-boot/boot | EPD/secure touch приложения не получат доступ |
| `qseecomd`, `thermal-engine`, `time_daemon` | **нет** | stock core/main/late_start | не в приоритете, но это тоже разрыв с stock |
| `fstab` `/firmware` | `wait`; монтируется в fs | так же | ок |
| `fstab` `/persist` | есть, монтируется в fs | stock монтирует вручную в fs | ок для sensors/WCNSS |
| `fstab` `/data` | `latemount`, без encryption | stock `encryptable=footer` | для нынешнего bring-up ок; encryption — отдельная задача |

Текущий `rootdir/etc/init.qcom.rc` определяет только `qmuxd`, `netmgrd`, `loc_launcher` (строки 36, 41, 48) и создаёт qmux-каталоги/каталоги location. **Записи `boot_adsp` нет; `rmt_storage`, `rfs_access`, `sensors`, `wcnss-service`, `adsprpcd`, `qcamerasvr` отсутствуют.** **[Ф]**

Текущие HIDL rc (из продукта):

- `android.hardware.gnss@1.0-service.legacy.rc`: `class hal`;
- `android.hardware.sensors@1.0-service.rc`: `class hal`;
- `android.hardware.audio.service.rc`: `class hal`;
- `rild.legacy.rc`: `class main`;
- `vendor.audio-hal`/`vendor.sensors-hal-1-0`/`vendor.gnss_service` — имена сервисов в A11.

В `out/system/etc/ueventd.rc` есть только стандартные правила A11 и `firmware_directories`; правил `smdcntl`, `rmtfs`, `adsprpc-smd`, `wcnss`, `pn544` нет. **[Ф]**

### 3.2. Текущий запущенный образ: что видно по логам

В `backup/debug/logcat2.txt` (загрузка 01-01 03:01) присутствуют `debug_autoreboot.rc` и `yota-early-perms.rc`, которых нет в `Repo\device\...` и в `out`. Основные события:

```text
03:01:21.985  init: starting service 'sensors'...             # debug_autoreboot.rc:44, post-fs-data
03:01:22.344  init: starting service 'vendor.audio-hal'...    # debug_autoreboot.rc:1, early-boot
03:01:22.409  init: starting service 'rmt_storage'...         # debug_autoreboot.rc:91, early-boot
03:01:22.415  init: starting service 'rfs_access'...
03:01:22.473  ueventd: firmware: loading 'modem.mdt' ...      # после debug_autoreboot.rc:94
03:01:22.580  pil-q6v5-mss: modem: loading from 0x08000000 to 0x0ce00000
03:01:26.509  init: starting service 'vendor.gnss_service'... # class hal
03:01:26.769  init: starting service 'vendor.sensors-hal-1-0'...# class hal
03:01:27.879  init: starting service 'qmuxd'...               # nonencrypted/main
```

Отсюда:

- **sensors стартует до ADSP** (post-fs-data < early-boot) — неправильный порядок. **[Ф]**
- **audio-hal стартует в early-boot, ещё до записи ADSP** — неправильный порядок (если audio зависит от ADSP). **[Ф]**
- **modem грузится в early-boot** после `debug_autoreboot.rc:94`, до `qmuxd` (который стартует только в `nonencrypted`), и до успешного `rmt_storage` (тот в это время падал). Это не stock-модель. **[Ф]**
- В логе **нет** строки `pil-q6v5-lpass ... loading ...`; есть только `using secure boot` — это probe драйвера, а не загрузка образа. **[Ф]**
- `rmt_storage` в этом образе — 18.1: `logcat3.txt`:
  `Matching UIO shared mem device not found for oem_data` → `Failed in getting the physical address for OEM shared mem`.
  Stock 6.0.1 `rmt_storage` таких строк не содержит и требует только `rmtfs`. **[Ф; см. evidence/rmt-storage-uio.txt]**
- По сообщению lead, после замены 18.1 `rmt_storage` на stock 6.0.1 модем/QMI перестали падать (`dog.c:1496` исчез), `qmuxd`/`loc`/QMI стабилизировались. Это подтверждает, что порядок/наличие AP-side серверов важнее, чем просто наличие QMI-клиентов. **[Ф по сообщению lead; логи этого этапа в отчёте не перепроверялись]**

Текущий продукт не воспроизводит даже то, что реально исполняется: `rmt_storage`/`rfs_access`/`sensors`/`audio-hal`-ранний старт есть только в ручном `debug_autoreboot.rc`; в дереве/продукте их нет. `init.qcom.rc` в логе совпадает с продуктом (строки 19 и 29), а дополнительных сервисов нет. Это и есть «смешанный образ». **[Ф]**

### 3.3. Классификация проблем

#### Подтверждённые отсутствующие/неправильные элементы

- отсутствует `boot_adsp` write;
- отсутствуют `rmt_storage`/`rfs_access` (бинарники и сервисы);
- отсутствует sensor-стек: `sensors.qcom`, `sensors.msm8974.so`, `libsensor1`, `libsensor_reg`, `sensor_def_qcomdev.conf`, каталоги `/data/misc/sensors`/`/persist/sensors`;
- отсутствуют QCOM-правила `ueventd`;
- отсутствует `qmi_config.xml`;
- отсутствует `librmnetctl.so`;
- отсутствуют RIL-библиотеки/свойства;
- отсутствуют `wcnss_service`, WCNSS-конфиги, host-драйвер Wi-Fi, Wi-Fi userspace;
- отсутствуют camera/NFC/audio HAL/демоны;
- отсутствуют EPD/secure-touch/Cypress sysfs permissions;
- HIDL `gnss` и `sensors` стартуют в `class hal` раньше `qmuxd`/сенсорного сокета.

#### Дублирование и смешение версий

- На ручном устройстве: stock QMI в `/system/lib` + 18.1 QMI в `/vendor/lib`; в продукте QMI только в `/vendor/lib`. Для QMI-клиентов, запущенных из `/system/bin` (например, ручной `sensors.qcom`), это может означать загрузку stock-версии из `/system/lib`. Требуется один набор: все QMI-клиенты — в `/vendor/bin`, библиотеки — только в `/vendor/lib`. **[И; подтверждено структурой продукта и предыдущими отчётами]**
- Ручной `debug_autoreboot.rc` дублирует/заменяет отсутствующие сервисы; его нужно удалить, а нужные действия перенести в `init.qcom.rc`.
- `qmi_fw.conf` — не нужен (в stock отсутствует; не путать с обязательным `qmi_config.xml`). **[Ф/И]**

#### Ошибочный порядок в ручном образе

- `sensors` в `post-fs-data` (до ADSP);
- `audio-hal` в `early-boot` до ADSP;
- загрузка модема в `early-boot` до `rmt_storage`/`qmuxd`;
- `rmt_storage`/`rfs_access` запускаются, но 18.1-версия падает; stock-версия работает;
- `qmuxd` в `nonencrypted` — это нормально для stock, но в ручном образе он оказывается позже раннего модема и HIDL-сервисов.

#### Гипотезы/что ещё проверить

- Достаточно ли старта `sensors.qcom` в `early-boot` после `write boot_adsp 1` для гарантированного появления сокета к моменту, когда framework запросит sensor HAL. **[Г]** Это безопасно по ADSP (запись синхронна), но всё равно нужна проверка на устройстве.
- Восстановится ли текущий `vendor.gnss_service` после появления `qmuxd`/модема без перевода в `late_start`. **[Г]**
- Достаточно ли `class main` для `wcnss-service` (после `qmuxd`) или нужен property-gate на ONLINE модема. **[Г]**
- Точная совместимость 18.1 RIL-библиотек и `/dev/smd0` с A11 `rild` (пользователь radio) — отдельная задача `docs/yota-modem`. **[Г]**

### 3.4. Сопоставление stock и текущего продукта по приоритетным узлам

| Узел | Stock 6.0.1 | Текущий продукт | Текущий ручной образ | Вывод |
|---|---|---|---|---|
| ADSP | init write в early-boot | нет | нет (ADSP не загружен) | P0: добавить write |
| Modem/QMI серверы | stock rmt/rfs, class core до qmuxd | нет | 18.1 rmt падает; после замены на stock — стабильно | P0: stock rmt/rfs + порядок |
| Modem/QMI транспорт | stock qmuxd/netmgrd | 18.1 qmuxd/netmgrd | работает после rmt fix | 18.1 набор оставить |
| Sensors | sensors.qcom late_start, QMI to ADSP | нет | sensors.qcom есть, стартует слишком рано; sock нет | P0: бинарники + ранний старт после ADSP |
| GNSS | HAL по запросу framework; loc_launcher late | HIDL + HAL есть, class hal | HIDL стартует до qmuxd, QMI ошибки | P1: class late_start/гейт |
| Wi-Fi | kernel WCNSS, wcnss-service main, host driver по включению | нет service/драйвера/конфигов | Wi-Fi нет | P1: wcnss-service + driver + userspace |
| Camera | qcamerasvr + HAL/daemon | нет | камеры нет | P2 |
| NFC | pn544 + nfc.default.so + firmware | нет | NFC нет | P2/P3 |
| Audio | adsprpcd main, audiod late, HAL | audio HAL service есть, legacy HALU нет | audio-hal рано (до ADSP) | P2/P3: после ADSP + блибы |
| EPD/touch | early sysfs permissions | epd-mirror late_start, прав нет | часть прав в yota-early-perms | P3 |

---

## 4. Целевой порядок для Android 11

### 4.1. Граф зависимостей

```text
KERNEL / DT
  ├─ wcnss_wlan probe ──> request_firmware("wcnss.mdt") ──> нужен смонтированный /firmware
  ├─ rmtfs UIO ──> /sys/class/uio/... name=rmtfs
  ├─ sensors_adsp probe ──> /dev/sensors
  ├─ pn544 / cyttsp5 / s1d13522 / EPD fb
  └─ PIL: adsp (state 0, ждёт userspace), modem (нагрузка по smd_pkt_open), wcnss (probe)

INIT
  fs:  /system, /vendor, /firmware, /persist, /cache
  late-fs: /data (latemount)
  post-fs-data: каталоги sensors/wifi/camera/location
  early-boot:
      wait /firmware/image/adsp.mdt
      write /sys/kernel/boot_adsp/boot 1     (ждёт ADSP ONLINE)
      start sensors                           (сразу после ADSP; сокет появится до boot/HAL)
  boot:
      class hal  -> audio/GNSS/sensors HIDL (GNSS лучше позже)
      class core -> rmt_storage, rfs_access, qseecomd
  nonencrypted / trigger_restart_framework:
      class main -> qmuxd -> modem ONLINE -> netmgrd, rild, wcnss-service, adsprpcd
      class late_start -> loc_launcher, qcamerasvr, audiod, epd-mirror, GNSS (при переносе)

SERVICES
  rmt_storage/rfs_access ──> qmuxd (open /dev/smdcntl0) ──> modem ONLINE
  modem ONLINE ──> QMI: rild, netmgrd, wcnss-service, loc_launcher, GNSS
  ADSP ONLINE ──> sensors.qcom ──> sensor_ctl_socket ──> legacy sensor HAL/HIDL
  ADSP ONLINE ──> adsprpcd ──> audio/camera HALs
  qmuxd ──> GNSS/loc_launcher (QMI LOC)
```

### 4.2. Рекомендуемый init.qcom.rc (минимальный P0)

Ниже — минимальный набор для ADSP/sensors и modem/QMI. Он предполагает, что бинарники/библиотеки уже добавлены в `vendor/yota/yotaphone2` (список — в §4.3). Строки `mkdir` для qmux можно оставить как в текущем продукте.

```rc
on fs
    mount_all /vendor/etc/fstab.qcom --early

on late-fs
    mount_all /vendor/etc/fstab.qcom --late

on early-boot
    # stock/bacon 18.1: RLIMIT_MEMLOCK = 64 MiB
    setrlimit 8 67108864 67108864

    # /firmware уже смонтирован в on fs; adsp-loader ждёт завершения PIL
    wait /firmware/image/adsp.mdt
    write /sys/kernel/boot_adsp/boot 1

    # Улучшение относительно stock: стартуем SNS-демон сразу после ADSP,
    # чтобы сокет существовал до class_start hal (boot).
    # При необходимости добавить: wait /dev/sensors
    start sensors

on boot
    mkdir /dev/socket/qmux_radio 2770 radio radio
    mkdir /dev/socket/qmux_audio 2770 media audio
    mkdir /dev/socket/qmux_bluetooth 2770 bluetooth bluetooth
    mkdir /dev/socket/qmux_gps 0770 gps gps
    mkdir /dev/socket/netmgr 0750 radio radio

on post-fs-data
    mkdir /data/misc/location 0770 gps gps
    mkdir /data/misc/location/mq 0770 gps gps
    mkdir /data/misc/location/xtwifi 0770 gps gps

    # stock/bacon 18.1: каталоги и настройки SNS
    mkdir /persist/sensors 0775 system root
    write /persist/sensors/sensors_settings 1
    chmod 0644 /persist/sensors/sensors_settings
    chown system root /persist/sensors/sensors_settings
    mkdir /data/misc/sensors 0775 system system

    # для Wi-Fi userspace (bacon 18.1)
    mkdir /data/vendor/wifi 0770 wifi wifi
    mkdir /data/vendor/wifi/wpa 0770 wifi wifi
    mkdir /data/vendor/wifi/wpa/sockets 0770 wifi wifi

    # для камеры
    mkdir /data/misc/camera 0770 camera camera

# QMI-серверы, нужные модему для EFS/RFS.
# Запускаются в core, то есть до qmuxd (main).
service rmt_storage /vendor/bin/rmt_storage
    class core
    user root
    group system wakelock

service rfs_access /vendor/bin/rfs_access
    class core
    user system
    group system net_raw

# QMI transport. В product уже есть; порядок определения важен:
# qmuxd должен стартовать раньше wcnss-service/netmgrd/остальных QMI-клиентов.
service qmuxd /vendor/bin/qmuxd
    class main
    user radio
    group radio audio bluetooth gps diag

service netmgrd /vendor/bin/netmgrd
    class main
    user root
    group root wifi wakelock radio inet

# SNS-демон. Класс late_start — как в stock/bacon; но мы стартуем его
# явно в early-boot после ADSP.
service sensors /vendor/bin/sensors.qcom
    class late_start
    user root
    group root

service loc_launcher /vendor/bin/loc_launcher
    class late_start
    user root
    group gps inet net_raw diag net_admin wifi
```

Пояснения к сниппету:

- `wait /firmware/image/adsp.mdt` — не «сон», а ожидание конкретного файла; если `/firmware` не смонтирован, это сразу диагностируется. Если не хочется блокировки на случай отсутствия файла, строку можно убрать: `/firmware` уже монтируется fstab с `wait`. **[И]**
- `start sensors` в `early-boot` — осознанное отличие от stock: `boot_adsp` синхронный, поэтому ADSP уже `ONLINE`. Это убирает гонку «HAL запросил сокет раньше демона» и не требует править AOSP HIDL-обёртку sensors. **[И]**
- `rmt_storage`/`rfs_access` в `class core` стартуют в `on boot` (после `hal`, но до `main`), что гарантирует их наличие до `qmuxd`. **[И]**
- `qmuxd`/`netmgrd`/`loc_launcher` уже есть в продукте; в минимальном P0-плане их можно не дублировать, если файл с ними уже присутствует. Важно сохранить порядок определения: `qmuxd` раньше `netmgrd`; `wcnss-service`/`adsprpcd` (если добавляются) — после `qmuxd`.
- `wait /dev/sensors` я не включил в обязательный сниппет: узел создаётся драйвером `sensors_adsp` на probe; если на конкретной сборке его нет, это отдельная ошибка, и `wait` приведёт к зависанию загрузки. Проверьте `ls -l /dev/sensors` до включения. **[И]**

### 4.3. Что ещё нужно добавить в продукт

Пункты ниже сгруппированы по компонентам; строгий порядок по влиянию — в итоговой таблице §7.

#### P0 (modem/QMI, ADSP/sensors)

1. **ADSP:** добавить строку `write /sys/kernel/boot_adsp/boot 1` (см. §4.2). DT/ядро менять не нужно. **[Ф]**
2. **rmt_storage/rfs_access:** положить **stock 6.0.1** `rmt_storage` и stock `rfs_access` в `vendor/yota/yotaphone2/proprietary/bin/`, добавить в `vendor/Android.mk` как `add-vendor-bin`, в `yotaphone2-vendor.mk` — в `PRODUCT_PACKAGES`. Сервисы — как в §4.2. **Не брать 18.1 `rmt_storage`** (он ищет UIO `oem_data`). **[Ф]**
3. **QMI-консистентность:**
   - QMI-библиотеки 18.1 оставить в `/vendor/lib` (в продукте так и есть);
   - удалить/не добавлять stock QMI в `/system/lib` (на ручном устройстве его нужно убрать вручную);
   - все QMI-клиенты (`sensors.qcom`, `wcnss_service`, QMI RIL) — в `/vendor/bin`, чтобы они использовали `/vendor/lib`;
   - `qmi_config.xml` из stock положить в `/system/etc/data/qmi_config.xml` (не в `/vendor/etc/data`).
4. **ueventd:** добавить `/vendor/ueventd.rc` (именно `/vendor/ueventd.rc`; A11 `ueventd` читает `/vendor/ueventd.rc`, а не `/vendor/etc/ueventd.rc`). Минимально:

```rc
/dev/smdcntl0 0640 radio radio
/dev/smdcntl1 0640 radio radio
/dev/smdcntl2 0640 radio radio
/dev/smdcntl3 0640 radio radio
/dev/smdcntl4 0640 radio radio
/dev/smdcntl5 0640 radio radio
/dev/smdcntl6 0640 radio radio
/dev/smdcntl7 0640 radio radio
/dev/rmnet_mux_ctrl 0640 radio radio
/dev/adsprpc-smd 0664 system system
/dev/wcnss_wlan 0660 system system
/dev/wcnss_ctrl 0660 system system
/dev/qseecom 0660 system drmrpc
/dev/pn544 0660 nfc nfc
/sys/devices/virtual/smdpkt/smdcntl* open_timeout 0664 radio radio
```

   Строки `/dev/smdcntlN` и `adsprpc-smd` критичны для `qmuxd`/audio/camera. Полный stock `ueventd.qcom.rc` можно взять за основу, но **не копировать слепо**: в A11 группы (`diag`, `qcom_diag`) и сервисные пользователи могут отличаться; в текущем `init.qcom.rc` `qmuxd` уже использует `diag`, а не `qcom_diag`. **[Ф/И]**
5. **librmnetctl:** добавить 18.1 `librmnetctl.so` в `/vendor/lib` (из `Repo/lineage-base`/`docs/yota-modem`), иначе `netmgrd` падает на линкере.
6. **RIL:** добавить QMI RIL-библиотеки 18.1 + зависимости (см. `docs/yota-modem`), в `system.prop`:

```properties
rild.libpath=/vendor/lib/libril-qc-qmi-1.so
rild.libargs=-d /dev/smd0
```

   `rild` (`rild.legacy.rc`) уже `class main`. Проверить права `/dev/smd0`: текущий A11 `rild` работает как `radio`, а stock `ueventd.qcom.rc` даёт `/dev/smd0 0660 system system`; при необходимости добавить правило для `radio` или запускать `rild` от root, как в stock. **[И]**
7. **sensor-стек:**
   - `/vendor/bin/sensors.qcom` (stock 6.0.1; по предыдущим отчётам бинарник идентичен используемому в bacon 18.1);
   - `/vendor/lib/hw/sensors.msm8974.so` (stock Yota 6.0.1);
   - `/vendor/lib/libsensor1.so`, `/vendor/lib/libsensor_reg.so`;
   - `/system/etc/sensors/sensor_def_qcomdev.conf` (важно: демон ищет `/etc/sensors/`, то есть `/system/etc/sensors/`, а не `/vendor/etc/sensors/`);
   - сервис `sensors` и каталоги (см. §4.2).
   HIDL-обёртка уже в продукте; менять её `class hal` не требуется, если демон стартует в early-boot после ADSP. **[Ф/И]**

#### P1 (GNSS, Wi-Fi)

8. **GNSS:** перенести HIDL-сервис из `class hal` в `class late_start`:
   исходник: `hardware/lineage/interfaces/gnss/1.0-legacy/android.hardware.gnss@1.0-service.legacy.rc`
   (в продукте — `/vendor/etc/init/android.hardware.gnss@1.0-service.legacy.rc`). Это гарантирует старт после `qmuxd` (main). Альтернатива без правки модуля — временный триггер:
   `on property:init.svc.qmuxd=running` → `restart vendor.gnss_service`; но правка класса чище. **[И]**
   `loc_launcher` уже `late_start`; `gps.msm8974.so`, HIDL-обёртка, QMI LOC-библиотеки, `gps.conf`/`izat.conf` в продукте есть. После оживления модема QMI LOC должен заработать; проверять `dumpsys location` и лог QMI.
9. **Wi-Fi:**
   - kernel: добавить `CONFIG_PRONTO_WLAN=y` в `device/yota/yotaphone2/kernel/yotaphone2_defconfig` (сейчас опции нет; в `kernel-dk/.config` `=m`, но модуль не собран). Причина `=y`: в ядре 3.4 нет `finit_module`, а A11 init/`libwifi-hal` используют его для загрузки `.ko`; встраивание — путь bacon/предыдущего отчёта. **[Ф/И]**
   - `wcnss_service` + `libwcnss_qmi.so` (и QMI-зависимости) из bacon 18.1; сервис `wcnss-service` (`class main`, `user system`, `group system wifi radio`, `oneshot`), **определить после `qmuxd`**;
   - конфиги WCNSS из stock Yota: `WCNSS_cfg.dat`, `WCNSS_qcom_cfg.ini`, `WCNSS_qcom_wlan_nv.bin` в `/vendor/firmware/wlan/prima/`; проверить `/persist/WCNSS_qcom_wlan_nv.bin`;
   - каталоги `/data/vendor/wifi*` (см. §4.2);
   - HIDL Wi-Fi (`android.hardware.wifi@1.0-service.legacy`), `wpa_supplicant`/`hostapd`/`wificond` — собрать/добавить по `docs/yota-wifi`; сейчас в продукте только `wificond`;
   - WCNSS PIL/прошивка уже грузятся ядром; после `/firmware` mount и `wcnss-service` будет калибровка. **[Ф/И]**
10. **GNSS/Wi-Fi property-gate (опционально, но чище):** `wcnss-service` и GNSS можно стартовать не «по class main», а по готовности модема. Для этого нужен маленький oneshot-скрипт, который ждёт `ONLINE` у `/sys/bus/msm_subsys/devices/subsys*/name=modem` (с таймаутом) и выставляет `vendor.modem.ready=1`; в rc — `on property:vendor.modem.ready=1` → `start wcnss-service`/`start vendor.gnss_service`. Это не сон, а ожидание реального состояния; таймаут обязателен, чтобы не зависнуть. **[И/Г]**
    Пример логики:

```sh
# /vendor/bin/wait-modem.sh (executable)
i=0
while [ "$i" -lt 100 ]; do
    for d in /sys/bus/msm_subsys/devices/subsys*; do
        [ -r "$d/name" ] || continue
        [ "$(cat "$d/name" 2>/dev/null)" = "modem" ] || continue
        if [ "$(cat "$d/state" 2>/dev/null)" = "ONLINE" ]; then
            setprop vendor.modem.ready 1
            exit 0
        fi
    done
    i=$((i+1))
    sleep 0.2
done
exit 1
```

    Для sensor-демона такой gate не нужен: ADSP синхронный; достаточно `start sensors` после `write boot_adsp 1`. **[И]**

#### P2 (camera, audio)

11. **Camera:** в продукте отсутствуют `camera.msm8974.so`, `mm-qcamera-daemon`, `qcamerasvr`, camera-конфиги. Добавить по `docs/yota-camera`; сервис:

```rc
service qcamerasvr /vendor/bin/mm-qcamera-daemon
    class late_start
    user camera
    group camera system inet input graphics
```

   Зависимости: ADSP (после §4.2), `adsprpc-smd`/`adsprpc` (встроен), `adsprpcd` (main), `/data/misc/camera`. В stock `qcamerasvr` также явно стартовал в `on boot` после ADSP; для A11 можно оставить `late_start` или добавить `on boot start qcamerasvr`, когда камера понадобится. **[И]**
12. **Audio:** сервис `vendor.audio-hal` уже `class hal` и стартует после early-boot; с ADSP он получит рабочий RPC. Но в продукте нет `adsprpcd` (main), `audiod` (late_start) и `audio.primary.msm8974.so`; добавить их и конфиги (`audio_policy`, mixer/acdb — по stock/предыдущим наработкам). **Не стартовать audio-hal в `early-boot` до ADSP, как делает ручной debug-RC.** **[Ф/И]**
13. **qseecomd/thermal/time:** если нужны keymaster/DRM/thermal/time, добавить stock/bacon-аналоги: `qseecomd` `class core`, `thermal-engine` `class main`, `time_daemon` `class late_start`. Это не вход в приоритетный список, но без них поведение будет отличаться от stock. **[И]**

#### P3 (NFC, EPD/touch, USB/ADB, cleanup)

14. **NFC:** ядро уже с `CONFIG_PN544_NFC=y` и DTS `pn544@28`; в продукте нет `nfc.default.so`, `libnfc*`, `/vendor/firmware/libpn544_fw.so` и правила `/dev/pn544`. Добавить HAL/firmware/ueventd-правило (см. `docs/yota-nfc`); отдельного раннего сервиса в stock не было — NFC поднимается framework при включении. Если A11 требует HIDL `android.hardware.nfc@1.x`, нужна обёртка/порт по `docs/yota-nfc`. **[Ф/И]**
15. **EPD/touch:** перенести из stock `init.target.rc`:
    - `on early-boot`: `chown/chmod` для `/sys/class/graphics/fb*/dithering_select`, `clear_artifacts`, `update_disable`, `update_area`, `splash_timeout`;
    - `on boot`: права `secure_touch*`, Cypress sysfs, `/dev/pn544`, `/dev/adsprpc-smd`.
    Для текущего `epd-mirror` (root) права не блокирующие, но для Yota-приложений/secure touch нужны. Touch/EPD firmware встроены в ядро — менять DT не нужно. **[Ф/И]**
16. **USB/ADB:** оставить на время bring-up `WITH_ADB_INSECURE := true`/`persist.sys.usb.config=adb`, но помнить, что stock — `ro.adb.secure=1`, `persist.sys.usb.config=mtp`; перед релизом вернуть. `adb_root.rc` — стандартный userdebug-компонент Lineage, а не Yota-хак; ручной `debug_autoreboot.rc` с bind-mount `adbd` (в логе — ошибка `No such device`) нужно убрать. **[Ф/И]**

### 4.4. Kernel/DT

| Вопрос | Вывод |
|---|---|
| Нужно ли менять DT для `boot_adsp`? | **Нет.** Узел `qcom,msm-adsp-loader` с состоянием 0 уже есть; грузит его `adsp-loader`; не хватает только записи из init. |
| Нужно ли менять DT для rmtfs? | **Нет.** `rmtfs_sharedmem` есть; `oem_data` нет. Использовать stock `rmt_storage`. |
| Нужно ли менять DT для modem/WCNSS/sensors/NFC/touch/EPD? | **Нет** для boot-порядка: нужные узлы есть, активный текущий DTB совпадает со stock по содержимому. |
| Нужно ли включать kernel-опции? | Для ADSP/modem/sensors — уже включены. Для Wi-Fi — **да**, `CONFIG_PRONTO_WLAN=y` (и пересборка), см. §4.3. |
| `adsprpc.ko` insmod? | **Не нужен**; `CONFIG_MSM_ADSPRPC=y`. `/dev/adsprpc-smd` создаёт встроенный драйвер. |
| `restart_level related`? | Stock выставляет для subsys0..2; можно повторить для parity, но это не причина отсутствия ADSP. **[И]** |
| `qmi_fw.conf`? | Не нужен; обязателен только `qmi_config.xml` в `/system/etc/data`. |

### 4.5. Какие ручные хаки убрать/куда перенести

| Хак/ручной элемент | Что с ним делать |
|---|---|
| `/vendor/etc/init/debug_autoreboot.rc` | Удалить. Перенести нужное: `boot_adsp` (появится в `init.qcom.rc`), `rmt_storage`/`rfs_access` (штатные сервисы), `sensors` (штатный сервис, но старт после ADSP), `audio-hal` (оставить `class hal`), ранний запуск модема — убрать (модем должен грузиться из `qmuxd`). Диагностические `sensors_dump`, `hwcdebug`, `bootlog`, `epd_start_ui` — не в production. (`adb_root` в проверенных логах приходит из штатного `/system/etc/init/adb_root.rc`, дублирования нет.) |
| `/vendor/etc/init/yota-early-perms.rc` + `yota-early-perms.sh` | Перенести нужные `chown/chmod` в `init.qcom.rc` (`on early-boot`/`on boot`), чтобы не было неучтённых файлов в образе. Содержимое скрипта по логам частично видно (права `restart_level`, EPD и т.п.); проверить и оформить как проверяемый rc. |
| `WITH_ADB_INSECURE := true`, `persist.sys.usb.config=adb` | Оставить только на bring-up; перед релизом вернуть безопасные значения. |
| `/system/lib/libqmi*.so` (stock) на ручном устройстве | Убрать; QMI только в `/vendor/lib`. |
| `/system/bin/sensors.qcom` и прочие ручные копии | Перенести в `vendor/yota/yotaphone2/proprietary` и собирать продукт. |
| `sensors_mock` (в `Repo/device`, нет в текущем lineage-дереве) | Не тащить в production; использовать только как отладочный инструмент. |
| `strace`, прочие отладочные бинарники в образе | Убрать из production. |

---

## 5. Проверка на устройстве

Команды ниже — для lead (у него root/`su 0`). В этом отчёте они не запускались.

### 5.1. Базовая проверка загрузки

```sh
mount | grep ' /firmware '
ls -l /firmware/image/adsp.mdt /firmware/image/adsp.b00 /firmware/image/modem.mdt /firmware/image/wcnss.mdt
for d in /sys/bus/msm_subsys/devices/subsys*; do
    echo "$(cat $d/name) $(cat $d/state)"
done
```

Ожидание: `/firmware` смонтирован; файлы есть; среди подсистем есть `adsp ... ONLINE`, `modem ... ONLINE`, `wcnss ... ONLINE` (WCNSS может появиться раньше, adsp/modem — после init-действий). **[И]**

Дополнительно:

```sh
dmesg | grep -Ei 'adsp|pil-q6v5-lpass|wcnss|modem: loading|subsystem'
logcat -d | grep -Ei 'adsp|pil-q6v5-lpass|q6/ADSP image is loaded'
```

Успех ADSP: в dmesg/logcat есть загрузка `adsp` и/или `Q6/ADSP image is loaded`, состояние `adsp ... ONLINE`. Отсутствие загрузки при наличии `/sys/kernel/boot_adsp/boot` — значит, init снова не записал узел.

### 5.2. Сервисы и узлы

```sh
for s in rmt_storage rfs_access qmuxd netmgrd sensors vendor.sensors-hal-1-0 \
         vendor.gnss_service loc_launcher wcnss-service adsprpcd qcamerasvr \
         vendor.audio-hal; do
    printf '%-30s %s\n' "$s" "$(getprop init.svc.$s)"
done

ls -l /dev/smdcntl0 /dev/uio* /dev/adsprpc-smd /dev/sensors \
      /dev/wcnss_ctrl /dev/wcnss_wlan /dev/pn544 /dev/socket/sensor_ctl_socket \
      /dev/socket/qmux_radio/qmux_connect_socket /dev/socket/qmux_gps/qmux_connect_socket
```

Ожидание:

- `rmt_storage`, `rfs_access` — `running` (не циклический restart); в logcat нет `oem_data`/`Failed in getting the physical address for OEM shared mem`;
- `qmuxd`, `netmgrd` — `running`; `qmuxd` открыл `/dev/smdcntl0`;
- `sensors` — `running`; `/dev/socket/sensor_ctl_socket` существует;
- `vendor.sensors-hal-1-0` — `running`; после старта демона HAL должен получить непустой список (проверять `dumpsys sensorservice` / `logcat`);
- `vendor.gnss_service` — `running`; после `qmuxd`/модема нет бесконечных `qmi_client ... errno=[2]` (или они заканчиваются после старта модема);
- `wcnss-service` — `running` (oneshot может завершиться успешно); Wi-Fi появится после host-драйвера/HAL;
- `qcamerasvr`/`adsprpcd`/`vendor.audio-hal` — по мере добавления.

### 5.3. Modem/QMI

```sh
ps -A | grep -E 'rmt_storage|rfs_access|qmuxd|netmgrd'
ls -l /system/lib/libqmi* /vendor/lib/libqmi* 2>/dev/null
# для pid qmuxd:
cat /proc/$(pidof qmuxd)/maps | grep -E 'libqmi|libqmi_client'
dmesg | grep -Ei 'dog.c|Fatal error on the modem|restart_level|subsystem failure'
logcat -d | grep -Ei 'rmt_storage|rfs_access|qmuxd|netmgrd|librmnetctl|qmi_client'
```

Ожидание: все четыре сервиса живы; в `maps` используются `/vendor/lib`-библиотеки; нет `dog.c:1496`; нет `librmnetctl.so not found`; `qmi_config.xml` доступен по `/system/etc/data/qmi_config.xml`.

RIL (после добавления библиотек/свойств):

```sh
getprop rild.libpath; getprop rild.libargs
getprop init.svc.ril-daemon
lshal | grep -i radio || true
logcat -d | grep -E 'RIL_Init|RIL Daemon|IRadio|rild'
```

Ожидание: `RIL_Init rilInit completed` / `RIL_register completed`, сервис `android.hardware.radio@...` виден, RILJ находит IRadio. Если снова `RIL_Init starting sleep loop` — снова не задан `rild.libpath`/не найдена библиотека.

### 5.4. Sensors / GNSS / Wi-Fi / camera / NFC / audio

**Sensors.** `getprop init.svc.sensors`; `ls -l /dev/socket/sensor_ctl_socket`; `dumpsys sensorservice`; `logcat -d -s sensors.qcom`.  
Критерий: сокет есть; `dumpsys sensorservice` показывает акселерометр/датчики, а не пустой список; нет `sensor1 open failed`.

**GNSS.** `getprop init.svc.vendor.gnss_service`; `getprop init.svc.loc_launcher`; `lshal` (искать `gnss`); `dumpsys location`; `logcat -d -e 'loc_api|qmi_client|loc_launcher'`.  
Критерий: сервис зарегистрирован, QMI LOC не сыпет `unable to connect` после старта модема; fix проверять на улице.

**Wi-Fi.** `getprop init.svc.wcnss-service`; `ls /sys/class/net/wlan0`; `iw dev`/`ip link`; `dumpsys wifi`; `logcat -d -e 'wcnss|wpa_supplicant|wificond'`.  
Критерий: есть `wlan0`/wiphy; HAL/Wi-Fi сервисы зарегистрированы; `wcnss-service` не падает.

**Camera.** `getprop init.svc.qcamerasvr`; `ls /dev/video*`; `dumpsys media.camera`; `logcat -d -e 'camera|qcamerasvr'`.  
Критерий: демон жив; HAL/сервис камеры регистрируется; приложение видит камеру.

**NFC.** `ls -l /dev/pn544`; `lshal` (искать `nfc`); `dumpsys nfc`; `getprop` (искать `nfc`).  
Критерий: устройство и HAL доступны; NfcService стартует.

**Audio.** `getprop init.svc.vendor.audio-hal`; `getprop init.svc.adsprpcd`; `dumpsys media.audio_flinger`; `logcat -d -e 'adsprpc|audio'`.  
Критерий: audio HAL/adsprpcd живы; воспроизведение/запись работают.

**EPD.** `ls -l /sys/class/graphics/fb*/epd*` (или `fb*/`); `getprop init.svc.epd-mirror`; `dumpsys SurfaceFlinger`.  
Критерий: `epd-mirror` запущен, sysfs доступны приложениям/EPD-сервисам.

**USB/ADB.** `getprop sys.usb.state`; `getprop init.svc.adbd`; хостовый `adb devices`.  
Критерий: adbd работает.

### 5.5. Проверка, что ручные хаки точно ушли

```sh
ls /vendor/etc/init/debug_autoreboot.rc 2>/dev/null     # должно быть "No such file"
ls /vendor/etc/init/yota-early-perms.rc 2>/dev/null
grep -R "debug_autoreboot\|sensors_dump\|hwcdebug" /vendor/etc/init 2>/dev/null
```

---

## 6. Остаточные риски и открытые вопросы

1. **Старт `sensors.qcom` в early-boot.** Это улучшение, но требует проверки: демон должен успеть создать `sensor_ctl_socket` до первого запроса HAL. Если не успевает — добавить property-gate на сокет (не увеличивать sleep). **[Г]**
2. **HIDL sensor HAL и ленивая загрузка.** В логе HAL-модуль реально открылся позже старта HIDL-сервиса; это согласуется с ленивой загрузкой через passthrough. Если после ADSP всё равно будет `sensor1 open failed`, проверить точное время появления сокета и при необходимости временно перевести HIDL-сервис в `late_start`/`disabled` + property-триггер. **[Г]**
3. **GNSS.** Если после оживления модема `vendor.gnss_service` не восстанавливается из состояния раннего QMI-отказа, перенос класса в `late_start` или рестарт по `qmuxd` обязателен. **[Г]**
4. **WCNSS service/QMI.** `wcnss-service` стартует в `main` сразу после `qmuxd`, когда модем может быть ещё не `ONLINE`. Bacon-схема работает, но для строгого порядка лучше property-gate на `modem ONLINE`. **[Г]**
5. **QMI RIL/свойства/`/dev/smd0`.** Закрытие QMI RIL-библиотек и прав — отдельная задача, см. `docs/yota-modem`; в этом отчёте оно не проверялось. **[Г]**
6. **Права ueventd в A11.** Стоковые правила используют группы `qcom_diag`/`system`; в A11 текущий `qmuxd` уже использует `diag`, а `/dev/smd0` может требовать другой группы для `rild` под `radio`. Не копировать `ueventd.qcom.rc` без проверки групп/пользователей. **[И/Г]**
7. **`ro.boot.emmc`.** В boot-образе его нет; если загрузчик его не передаёт, stock-триггеры `rmt_storage`/`rfs_access` не сработают. В плане используется безусловный `class core`, что снимает зависимость. **[Ф/И]**
8. **`qmi_config.xml`** в stock не содержит секции msm8974 (по `docs/yota-modem`), но `qmuxd` жёстко открывает путь. Его отсутствие в продукте — реальный дефект сборки; наличие файла не гарантирует дополнительной функциональности, но убирает ошибку открытия. **[Ф/И]**
9. **`qmi_fw.conf`** — не искать и не создавать «для галочки»; это не обязательный конфиг. **[И]**
10. **Текущий out/boot.img и устройство.** Часть логов могла быть снята с более раннего/ручного boot-образа; после каждой сборки проверять, что `init.qcom.rc` в образе совпадает с деревом (например, наличие `boot_adsp` и отсутствие debug-RC). **[Ф/И]**

---

## 7. Итоговый ранжированный план

| Ранг | Действие | Эффект | Проверка |
|---|---|---|---|
| **P0.1** | **Modem/QMI:** stock `rmt_storage`/`rfs_access` (`class core`) + сервисы; `/vendor/ueventd.rc`; `qmi_config.xml`; один набор QMI 18.1 в `/vendor/lib` (клиенты в `/vendor/bin`, stock QMI из `/system/lib` убрать); `librmnetctl.so`; 18.1 RIL-библиотеки + `rild.libpath`/`rild.libargs` | Модем/QMI: EFS/RFS, транспорт, RIL | `rmt_storage`/`rfs_access` running без `oem_data`; `qmuxd`/`netmgrd`; `RIL_register completed`; нет `dog.c` |
| **P0.2** | **ADSP/sensors:** `write /sys/kernel/boot_adsp/boot 1` в `on early-boot`; sensor-стек (`sensors.qcom`, `sensors.msm8974.so`, `libsensor1/reg`, конфиг, каталоги) и `start sensors` сразу после ADSP | ADSP, sensors, audio/camera RPC | `adsp ONLINE`; `sensor_ctl_socket`; непустой `dumpsys sensorservice` |
| **P1.1** | **GNSS:** HIDL-сервис → `class late_start` (или gate на qmuxd/модем) | Чистый порядок QMI LOC | нет ранних QMI-ошибок; `vendor.gnss_service` registered |
| **P1.2** | **Wi-Fi:** `CONFIG_PRONTO_WLAN=y`, `wcnss-service` + библиотеки/конфиги, HIDL/wpa/hostapd | `wlan0`/Wi-Fi | wlan0/wiphy; HIDL wifi; `dumpsys wifi` |
| **P2.1** | **Camera:** `qcamerasvr` + HAL/daemon/конфиги (по `docs/yota-camera`) | Камера | camera service/daemon |
| **P2.2** | **NFC:** HAL/firmware/ueventd (по `docs/yota-nfc`) | NFC | `/dev/pn544`, HAL/NfcService |
| **P3.1** | **Audio:** `adsprpcd`/`audiod` + `audio.primary.msm8974.so`/конфиги | Звук | adsprpcd/audio HAL; воспроизведение |
| **P3.2** | EPD/touch perms, qseecomd/thermal/time | Parity со stock | права sysfs; сервисы |
| **P3.3** | Удалить debug_autoreboot/yota-early-perms-хаки, `WITH_ADB_INSECURE`, лишние бинарники | Воспроизводимая сборка | нет debug-RC; сборка = устройство |

---

## Приложение A. Что лежит в extracted

См. `extracted/MANIFEST.md`. Кратко:

- `stock-601/ramdisk/` — stock rc, fstab, скрипты, ueventd, default.prop;
- `stock-601/system/` — build.prop, `init.qcom.wifi.sh`, `init.qcom.audio.sh`, `init.qcom.modem_links.sh`, `qmi_config.xml`, sensor/WCNSS-конфиги;
- `stock-601/dts/dtb_028-boot-nodes.dts` — выбранные узлы активного stock DTB;
- `current/device/` и `current/out/` — текущие init.qcom.rc, fstab, system.prop, device/vendor mk, A11 HIDL rc, ueventd.rc;
- `evidence/` — `qmi-hashes.txt`, `rmt-storage-uio.txt`, `current-product-missing.txt`, `dtb-028-compare.txt`, `log-fragments.md`.

## Приложение B. Источники по строкам (основные)

- Stock ADSP: `Repo/boot601/ramdisk_root/init.qcom.rc:44-50`; `Repo/kernel-src/arch/arm/mach-msm/qdsp6v2/adsp-loader.c`; `kernel-src/arch/arm/mach-msm/subsystem_restart.c:504-533,560-605`.
- Stock mounts: `Repo/boot601/ramdisk_root/init.target.rc:51-69`.
- Stock rmt/rfs: `init.qcom.rc:399-413`; `qmuxd/netmgrd/sensors`: `init.qcom.rc:481-495`; `loc_launcher`: `init.qcom.rc:623-626`; `qcom-sh`: `init.qcom.rc:651-654`; `init.qcom.sh:38-50`.
- Stock class order: `init.rc:496-501,529-531`.
- Stock boot_adsp: только `init.qcom.rc:49` (в доступном ramdisk).
- Stock firmware path: строки в `Repo/boot601/ramdisk_root/init` (`/firmware/image`); A11: `out/system/etc/ueventd.rc:1`.
- Текущий продукт: `Repo/device/yota/yotaphone2/rootdir/etc/init.qcom.rc:36,41,48`; `out/system/vendor/etc/init/android.hardware.gnss@1.0-service.legacy.rc:3`; `...sensors@1.0-service.rc:3`; `out/system/vendor/etc/init/android.hardware.audio.service.rc:2`; `out/system/etc/ueventd.rc:1`.
- Текущий ручной запуск: `backup/debug/logcat2.txt` (времена `03:01:21.985`, `22.344`, `22.409`, `22.473`, `26.509`, `26.769`, `27.879`); `backup/debug/logcat3.txt` (`oem_data`); `backup/debug/last_kmsg.txt:11` (модель DTB).
- DTS: `Repo/kernel-src/arch/arm/boot/dts/msm8974.dtsi:357-361,1782-1804,2050-2086`; активный DTB — `work/yota-camera/stock-dtbs/dtb_028.dtb`; сравнение — `evidence/dtb-028-compare.txt`.
