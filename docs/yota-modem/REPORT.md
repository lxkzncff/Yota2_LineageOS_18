# YotaPhone 2 (YD201): модем / RIL / QMI / GNSS — разбор и план

Дата: 2026-12-16  
Область: только исследование. Устройство не трогалось, adb/fastboot не запускались, build tree, ядро и исходники в `Repo\device`, `Repo\vendor`, `Repo\kernel-src` не изменялись.  
Материалы: `docs\yota-modem\extracted\` (78 файлов, манифест с SHA-256: `extracted\MANIFEST.md`), рабочая папка `work\yota-modem\`.

В отчёте разделены **проверенные факты** (есть локальное доказательство) и **гипотезы** (что из этого следует и как проверить).

---

## 0. TL;DR

1. **Прошивка модема не потеряна.** `modem`-раздел монтируется в `/firmware`, PIL успешно загружает `modem.mdt` и `modem.b02..b25`. Ошибка `open failed: /dev/mdm` к этому отношения не имеет (см. §2 и §4, P4).
2. **Наиболее вероятная причина `dog.c:1496` — отсутствие в Android 11 `rmt_storage` (и, возможно, `rfs_access`)** — AP-side QMI-серверов, которые stock 6.0.1 запускает на `ro.boot.emmc=true`. Без них модем не завершает инициализацию и через ~40 с срабатывает watchdog. Это гипотеза №1, проверяется минимальной правкой (10 минут, без перепрошивки модема).
3. **Отсутствие RIL/QMI-клиентов (`rild`, `sensors.qcom`, GNSS, `netmgrd`) само по себе модем не роняет.** Это потребители QMI, а не серверы, без которых модем стартует.
4. **RIL в текущем образе не активирован.** Android 11 `rild` уже собирается и стартует, но `rild.libpath` не задан, поэтому он уходит в `RIL_Init starting sleep loop` и не регистрирует `android.hardware.radio@1.x::IRadio/slot1`. Для включения нужны только свойства + QTI RIL-библиотеки; stock `rild`/`libril.so` из Android 6 использовать нельзя.
5. **`netmgrd` падает только из-за отсутствия `librmnetctl.so`.** В stock 6.0.1 она лежит в `/lib/librmnetctl.so` (не в `/vendor/lib`); готовая 18.1-версия есть в `Repo\lineage-base\18.1-gps\system\vendor\lib\librmnetctl.so`; в дереве также есть исходники `vendor/qcom/opensource/dataservices/rmnetctl`.
6. **`/dev/mdm` на этом устройстве не должно быть.** Это внешний MDM (HSIC bridge); в stock и текущем defconfig `CONFIG_USB_QCOM_MDM_BRIDGE` выключен, `baseband=msm`. Внутренний модем использует `/dev/smdcntl*` и SMD.
7. **Отключить перезапуск модема через sysfs нельзя:** в этом ядре у подсистемы только `SYSTEM` и `RELATED` (нет `INDEPENDENT`/`OFF`). Текущее `RELATED` — минимально разрушительный режим. `SYSTEM` приведёт к panic всего SoC. Полный self-reboot устройства этими логами не объясняется — проверьте остаточные debug-скрипты (в `logcat3` был `debug_autoreboot.rc`, которого нет в текущем дереве).
8. **В присланном `logcat3` QMI-клиент, который не может подключиться, — это GNSS-сервис (pid 500), а не `sensors.qcom`.** Судя по строкам бинарника, `sensors.qcom` общается с ADSP/SNS (QMI over IPC Router) — это отдельная от модема ветка.

---

## 1. Проверенные факты и доказательства

### 1.1. Stock 6.0.1

- `/vendor/lib/librmnetctl.so` в stock **нет**; `/lib/librmnetctl.so` есть (20 424 байта).  
  Доказательство: листинг `system.img`, `work\yota-modem\stock_listing_raw.txt` (`/lib` строка 1467), отсутствие в `/vendor/lib`.
- В stock есть `/etc/data/qmi_config.xml` (14 047 байт), `dsi_config.xml`, `netmgr_config.xml`.  
- `/etc/qmi_fw.conf` в stock **отсутствует**. Строка `"/etc/qmi_fw.conf"` есть только внутри `libqmi_cci.so`/`libqmi_csi.so` как необязательный конфиг логирования. Это не дефект.
- `/bin/qmuxd` жёстко открывает **`/system/etc/data/qmi_config.xml`** (строка в бинарнике). Поэтому просто положить файл в `/vendor/etc/data` недостаточно.
- `init.qcom.rc` (ramdisk) содержит:
  - `service rmt_storage /system/bin/rmt_storage` — `class core`, `user root`, `disabled`; `start rmt_storage` на `ro.boot.emmc=true`;
  - `service rfs_access /system/bin/rfs_access` — `class core`, `user system`, `group system net_raw`; `start rfs_access` там же;
  - `qmuxd`, `netmgrd`, `sensors.qcom`, `loc_launcher`, `diag`-сервисы; основной `ril-daemon`/`rild` описан в `init.rc`.
  - `init.target.rc`: `mount vfat .../by-name/modem /firmware`; запись `restart_level=related` для `subsys0..2`.
- `rmt_storage` и `rfs_access` — **QMI-серверы** (link `libqmi_csi.so`, `libqmi_common_so.so`). Строки `rmt_storage` показывают работу с `/dev/uio%d`, `/dev/block/platform/msm_sdcc.%d/by-name/%s`, `modemst1`, `modemst2`, QMI callbacks. `rfs_access` — сервер удалённой файловой системы (RFS) для модема/DSP.
- `build.prop` (stock): `rild.libpath=/vendor/lib/libril-qc-qmi-1.so`, `rild.libargs=-d /dev/smd0`, `ro.use_data_netmgrd=true`, `telephony.lteOnCdmaDevice=1`.
- Modem firmware в `system.img` нет; `firmware-update` содержит только `emmc_appsboot.mbn`. Значит, сравнить firmware offline не с чем — он только на разделе `modem` устройства.

### 1.2. Текущее дерево и собранный продукт (WSL `<lineage-18.1>`)

- `Repo\device\yota\yotaphone2\rootdir\etc\init.qcom.rc` определяет только `qmuxd`, `netmgrd`, `loc_launcher`. **Нет `rmt_storage`, `rfs_access`, `rild`-настроек, `diag`**.
- `Repo\vendor\yota\yotaphone2\Android.mk` содержит QMI/GNSS/GPU-библиотеки, `qmuxd`, `netmgrd`, `loc_launcher`. **Нет `librmnetctl.so`, `rmt_storage`, `rfs_access`, RIL-библиотек, сенсорных HAL/библиотек**.
- В текущем vendor лежат QMI-библиотеки и демоны из **Lineage 18.1 (bacon/msm8974)**, а не stock 6.0.1 (контрольные суммы отличаются от stock; `Android.mk` это прямо указывает). Это нормальная основа для Android 11.
- `BoardConfig.mk`: `PRODUCT_VENDOR_MOVE_ENABLED := true`, `androidboot.selinux=permissive`, SELinux policy — `device/qcom/sepolicy-legacy`; целевой путь vendor-файлов — `/system/vendor` (в образе виден как `/vendor`).
- В продукте (`out/target/product/yotaphone2`) `.installable_files` содержит:
  - `system/vendor/bin/hw/rild`, `system/vendor/etc/init/rild.legacy.rc`, `system/vendor/lib/libril.so`, `librilutils.so`, `libreference-ril.so` — **это Android 11 сборка `hardware/ril`**;
  - **нет** `libril-qc-qmi-1.so`, `libril-qcril-hook-oem.so`, `libqdp.so`, `liblqe.so`, `libtime_genoff.so`, `libsystem_health_mon.so`.
- В продукте **нет** `librmnetctl.so` (поиск по `out/target/product/yotaphone2` пуст). В `out/target/product/yotaphone2/system/vendor/lib/modules/diagchar.ko` присутствует, но никто его не загружает.
- `system.prop` не содержит `rild.libpath`/`rild.libargs`; в собранном `build.prop` их тоже нет.
- В доступных VINTF-манифестах продукта записей `android.hardware.radio*` нет.
- `init.qcom.rc` создаёт `/dev/socket/qmux_*`, `/dev/socket/netmgr`, `/data/misc/location/{mq,xtwifi}`; **не создаёт** stock-каталоги `location/{gpsone_d,quipc,gsiff}` и `/data/misc/sensors`.

### 1.3. Ядро

- Сравнение `Repo\device\yota\yotaphone2\kernel\yotaphone2_defconfig` и `<kernel-dk>/arch/arm/configs/yotaphone2_defconfig` по SMD/QMI/IPC Router/RMNET/UIO/PIL/DIAG/RFS/MDM/ADSP-опциям: **различий, кроме `CONFIG_XZ_DEC_ARMTHUMB`, нет**.
- В обоих: `CONFIG_MSM_SMD_QMI=y`, `CONFIG_MSM_SMD_PKT=y`, `CONFIG_MSM_IPC_ROUTER=y`, `CONFIG_MSM_IPC_ROUTER_SMD_XPRT=y`, `CONFIG_MSM_QMI_INTERFACE=y`, `CONFIG_UIO_MSM_SHAREDMEM=y`, `CONFIG_DIAG_CHAR=m`. `CONFIG_USB_QCOM_MDM_BRIDGE` выключен в обоих.
- Значит, ядро поддерживает `rmt_storage`/`rfs_access` (UIO + SMD/QMI), diag-модуль собирается, а причина не в несовпадении SMD/QMI-опций.
- `arch/arm/mach-msm/subsystem_restart.c`: уровни только `[RESET_SOC]="SYSTEM"`, `[RESET_SUBSYS_COUPLED]="RELATED"`; `restart_level_store` принимает только эти строки. `max_restarts` по умолчанию 0 (автопаника нет).

### 1.4. Логи устройства

- `logcat3.txt`: `/firmware` mount success (`libfs_mgr ... type=vfat ... = 0`), далее `ueventd: firmware: loading 'modem.mdt'`, `modem: loading from 0x08000000 to 0x0ce00000`, `modem: Brought out of reset` — firmware читается и стартует.
- Через ~40 с: `SMSM: Modem SMSM state changed to SMSM_RESET.`, `Fatal error on the modem.`, `modem subsystem failure reason: dog.c:1496:`, `restart_level = RELATED`, затем shutdown/powerup. Повторяется циклами.
- `logcat3.txt`: `RILD: **RIL Daemon Started**`, `**RILd param count=1**`, `RIL_Init starting sleep loop` — **без** `RIL_Init argc...`, `RIL_Init rilInit completed`, `RIL_Init RIL_register completed`. Это ветка `goto done` в `hardware/ril/rild/rild.c`, когда `rild.libpath` пуст/не задан. Сервис RIL не регистрируется.
- `logcat3.txt`: RILJ пытается получить `android.hardware.radio@1.5/1.4/1.3/1.2/1.1/1.0::IRadio/slot1`, получает «Could not find», `Radio HAL version: -1.-1`.
- `logcat3.txt`: `netmgrd` падает на линкере с `library "librmnetctl.so" not found`.
- `logcat3.txt`: `qmuxd` (pid 559) получает `Unable to open port id /dev/smdcntl0, error [110:Connection timed out]`; в ядре `smd_pkt_open: wait on smd_pkt_dev id:0 allocation failed rc:-110`. Это следствие нездорового модема, а не причина.
- `logcat3.txt`: GNSS-сервис (pid 500) циклится на `qmi_client [500]: unable to connect to server, errno=[2]`, затем `qmi_qmux_if_pwr_up_init failed`. В `logcat2.txt` этот же pid 500 пишет `open failed: /dev/mdm: No such file or directory`.
- `sensors.qcom` в `logcat3` есть как процесс, но QMI-ошибок именно от него в этих логах нет. При этом в бинарнике `sensors.qcom` видны `qmi_client_get_any_service`, `ADSP reset`, `/persist/sns.reg`, `/dev/socket/sensor_ctl_socket`; по строкам это ветка ADSP/SNS, а не QMI SMD через `qmuxd` (вывод по строкам, не по логам).
- В логе, с которого снят `logcat3`, был `/vendor/etc/init/debug_autoreboot.rc` (сервисы `bootlog`, `hwcdebug`, `adb_root`, `sensors_dump`, обработчик `sys.boot_completed`). В текущем дереве его нет. Если он остался в образе на устройстве — это посторонний debug-слой, который может влиять на поведение загрузки/перезагрузок; проверьте и уберите перед выводами о self-reboot.

---

## 2. Инвентаризация: что есть и чего нет

| Узел | Stock 6.0.1 | Текущее дерево/продукт | 18.1-gps (bacon) | Вывод |
|---|---|---|---|---|
| `rild` | `/system/bin/rild` (A6, socket) | A11 `hardware/ril` rild установлен в `/vendor/bin/hw/rild`, стартует | rild нет | Оставить A11 rild; добавить `rild.libpath`; stock rild не использовать |
| `libril.so`, `librilutils.so` | `/lib` (A6) | A11 сборка установлена в vendor | есть `libril.so`, `librilutils.so` | Не тащить A6-версии и не дублировать 18.1 prebuilt |
| QTI RIL libs | `libril-qc-qmi-1`, `libril-qcril-hook-oem`, `libril-qc-radioconfig` в `/vendor/lib` | нет | `libril-qc-qmi-1`, `libril-qcril-hook-oem` есть; `libril-qc-radioconfig` нет (18.1 RIL её не требует) | Добавить 18.1 RIL-библиотеки + отсутствующие зависимости |
| QMI userspace libs | `/vendor/lib` + часть `/lib` | основных много (bacon 18.1); часть stock-версий вручную копировалась на устройство | почти полный набор | Для RIL/GNSS/сенсоров держать один согласованный набор; 18.1-набор предпочтителен |
| `qmuxd` | `/bin/qmuxd` | 18.1 `/vendor/bin/qmuxd`, работает | есть | Оставить; нужен `qmi_config.xml` |
| `netmgrd` | `/bin/netmgrd` | 18.1 `/vendor/bin/netmgrd`, падает по linker | есть | Добавить `librmnetctl.so` |
| `librmnetctl.so` | **`/lib/librmnetctl.so`** (20 424 B) | **нет** | `system/vendor/lib` и `union/vendor/lib` (18 908 B) | Взять 18.1 prebuilt; альтернатива — собрать `librmnetctl` из `vendor/qcom/opensource/dataservices/rmnetctl` |
| `rmt_storage` | `/bin/rmt_storage` | **нет** | `union/vendor/bin/rmt_storage` | **P0: добавить**; брать 18.1-версию, stock — fallback |
| `rfs_access` | `/bin/rfs_access` | **нет** | нет | **P0/P1: добавить stock-версию**; проверить, нужен ли Yota-firmware |
| `loc_launcher` | `/bin/loc_launcher` | 18.1 `/vendor/bin/loc_launcher` | есть | Работает |
| `sensors.qcom` + sensors HAL | `/bin/sensors.qcom`; `/vendor/lib/hw/sensors.msm8974.so`, `libsensor1/2` | в дереве vendor **нет**; в логах на устройстве сервис есть (похоже, вручную) | `libsensor1.so`, `libsensor_reg.so`, `sensors.msm8974.so` есть; `sensors.qcom` в 18.1-gps нет | Для повторяемой сборки добавить из 18.1-gps; к QMI-здоровью модема не относится |
| GNSS HAL | `/lib/hw/gps.default.so` | A11 legacy HIDL wrapper + 18.1 `gps.msm8974.so` | gps/FLP libs есть | Оставить; после оживления модема QMI LOC заработает |
| `qmi_config.xml` | `/etc/data/qmi_config.xml` | **нет** | нет в извлечённом vendor (может быть в system) | Положить в `/system/etc/data` (жёсткий путь в `qmuxd`); роль для 8974 ограничена (секции msm8974 в файле нет) |
| `qmi_fw.conf` | **нет** | нет | нет | Не искать и не создавать «для галочки» |
| `rmt_storage`/`rfs_access` init | `class core`, запуск на `ro.boot.emmc` | нет | — | Добавить сервисы в `init.qcom.rc` |
| `/dev/mdm` | нет (bridge выключен) | нет | — | Не чинить; это внешний MDM |
| `/dev/diag` | появляется только при diag USB | `diagchar.ko` собран, но не загружен | — | Опционально: `insmod /vendor/lib/modules/diagchar.ko` |
| firmware модема | `by-name/modem` → `/firmware` | монтируется, грузится | — | Версию offline не проверить; перепрошивать только после P0 |

---

## 3. Анализ причины `dog.c:1496`

### 3.1. Что это вообще за сообщение

`dog.c` — код watchdog-задачи в firmware модема (не в AP-ядре). На msm8974-подобных прошивках известны строки вида `dog.c:1495`/`dog.c:1503: 'Watchdog detects stalled initialization'` — тот же по смыслу watchdog инициализации. В наших логах текст после `dog.c:1496:` пустой/потерян, поэтому конкретную строку нельзя процитировать, но характер сообщения и задержка ~40 с совпадают с «stalled initialization» / watchdog после загрузки firmware. Внешние подтверждения: [postmarketOS msm8974 rmtfs/watchdog issue](https://gitlab.postmarketos.org/postmarketOS/pmaports/-/work_items/238), [XDA/Ubports лог с dog.c:1495](https://forums.ubports.com/topic/703/nexus-5-wifi-bluetooth-issues?page=1).

### 3.2. Почему отсутствие RIL/QMI-клиентов не объясняет ресет

Модем стартует независимо от `rild`, `sensors.qcom`, GNSS и `netmgrd`. Это QMI-клиенты. Отсутствие клиента обычно означает отсутствие связи/данных, но не «stalled initialization».  
Другое дело — **QMI-серверы на AP**, к которым модем обращается при инициализации и работе с EFS:
- `rmt_storage` — storage-сервер (доступ к `modemst1/2`, EFS, разделам через `/dev/uio` и QMI);
- `rfs_access` — сервер RFS (удалённая ФС для модема/DSP).

Stock Yota запускает оба очень рано (`class core` + `ro.boot.emmc=true`), до/одновременно с завершением инициализации модема. В текущем Android 11 нет ни бинарников, ни сервисов. Это идеально согласуется с симптомом «watchdog инициализации через ~40 с» и с известным паттерном: у старых msm-устройств `rmt_storage` должен быть `class core`, иначе модем/EFS не синхронизируется и падает (см. например коммиты Android для mako/flo; внешнее подтверждение — [коммит mako про class core и EFS](https://android.googlesource.com/device/lge/mako/+/11cc3f8aeabaca603959cadd9b4d8fc6c8dd2735%5E%21/init.mako.rc), [статья про Fatal error on modem и rmt_storage](https://blog.csdn.net/sonbai/article/details/123190221)).

### 3.3. Рейтинг гипотез

| Ранг | Гипотеза | Уверенность | Комментарий / как проверить |
|---:|---|---|---|
| 1 | Нет `rmt_storage` (и, возможно, `rfs_access`) → модем не завершает инициализацию → watchdog | Высокая | Stock запускает их; в A11 их нет; ядро поддерживает; фикс — P0. Если после `rmt_storage` (`class core`) модем живёт >90 с — гипотеза подтверждена |
| 2 | Несовпадение/повреждение firmware/NV (`modemst1/2`, `/persist`, EFS) | Средняя | Firmware грузится, но версию и целостность offline не проверить. Проверять только после P0; сравнить содержимое `/firmware` и состояние `modemst1/2`/`/persist`; перепрошивка — после бэкапа |
| 3 | Другие AP-side сервисы/задержки (`rfs_access`, отсутствующие каталоги, `qseecomd`) | Низкая-средняя | `rfs_access` имеет смысл добавить сразу; `qseecomd` для `rmt_storage` напрямую не требуется (нет линковки с QSEE) |
| 4 | Несовместимость ядра/конфигурации с modem firmware | Низкая | Релевантные опции совпадают со stock; PIL грузит firmware без ошибок |
| 5 | Отсутствие RIL/QMI-клиентов | Очень низкая | Клиенты не нужны для стадии инициализации модема; их отсутствие объясняет отсутствие телефонии/данных/GNSS, но не dog.c |
| 6 | Аппаратная проблема / modem hang | Низкая | Проверять после P0–P2; при повторе — SFR/ramdump или сравнение с stock-загрузкой |

### 3.4. Про `restart_level` и «остановить ресеты»

- В этом ядре для подсистемы доступны только `SYSTEM` (panic всего SoC) и `RELATED` (перезапуск модема и связанных). Текущее `RELATED` — правильный режим для bring-up; **не меняйте на `SYSTEM`**.
- Набора `INDEPENDENT`/«выключить» нет. Если нужно именно подавить перезапуск для эксперимента, это требует правки ядра (например, в `arch/arm/mach-msm/subsystem_restart.c` не вызывать `__subsystem_restart_dev()` для `modem` при новом module_param). Это не рекомендуется: модем останется мёртвым, `/dev/smdcntl*` и QMI всё равно не заработают, зато вы потеряете наглядный цикл и получите «тихий» нерабочий модем.
- Текущие логи не показывают panic из-за модема: при `max_restarts=0` (default) SSR перезапускает только модем. Если устройство полностью перезагружается/выключается, ищите другую причину: `debug_autoreboot.rc` из логов, thermal/watchdog, userspace reboot — вне рамок этого отчёта.
- Подсистемы на msm8974 (по stock `init.qcom.ssr.sh`): `subsys0=adsp`, `subsys1=modem`, `subsys2=wcnss`. Проверка на устройстве: `cat /sys/bus/msm_subsys/devices/subsys*/name`.

---

## 4. Минимальный план: шаги с файлами и правками

> Ничего из этого не применялось. Пути даны относительно `<lineage-18.1>` (или `Repo\...` в Windows). После каждого шага — пересборка образа и проверка по §5.

### P0. `rmt_storage` + `rfs_access` (сначала это!)

1. Скопировать бинарники в vendor-tree (модули `BUILD_PREBUILT`, как уже сделано для `qmuxd/netmgrd`):
   - `Repo\lineage-base\18.1-gps\union\vendor\bin\rmt_storage` → `Repo\vendor\yota\yotaphone2\proprietary\bin\rmt_storage` (рекомендуется 18.1-версия; stock-версия — fallback, тоже лежит в `extracted\stock\system\bin\rmt_storage`).
   - `docs\yota-modem\extracted\stock\system\bin\rfs_access` → `Repo\vendor\yota\yotaphone2\proprietary\bin\rfs_access` (18.1-версии в доступных материалах нет; используется stock).
2. В `vendor/yota/yotaphone2/Android.mk`:
   - добавить `$(eval $(call add-vendor-bin,rmt_storage))` и `$(eval $(call add-vendor-bin,rfs_access))` рядом с `qmuxd/netmgrd/loc_launcher`;
   - в `yotaphone2-vendor.mk`: `PRODUCT_PACKAGES += rmt_storage rfs_access` (в существующий блок `qmuxd netmgrd loc_launcher`).
3. В `device/yota/yotaphone2/rootdir/etc/init.qcom.rc` добавить:
   ```ini
   # QMI-серверы, необходимые модему для EFS/storage/RFS.
   service rmt_storage /vendor/bin/rmt_storage
       class core
       user root
       disabled

   service rfs_access /vendor/bin/rfs_access
       class core
       user system
       group system net_raw
       disabled

   on property:ro.boot.emmc=true
       start rmt_storage
       start rfs_access
   ```
   - `rmt_storage` обязательно `class core` (stock тоже), а не `late_start`: сервис должен успеть подняться до watchdog модема.
   - `ro.boot.emmc=true` подтверждён в cmdline (`logcat3.txt`: `androidboot.emmc=true`, `androidboot.baseband=msm`).
   - В stock `rfs_access` был без `disabled`; можно повторить stock, но с `disabled` + property-триггером безопаснее. Если политика SELinux пока permissive — не блокирует; file_contexts для `/(vendor|system/vendor)/bin/rmt_storage` и `rfs_access` уже есть в `device/qcom/sepolicy-legacy/common/file_contexts`.
4. Пересобрать, прошить boot/vendor/system (по вашей схеме), проверить:
   - `ps -A | grep -E 'rmt_storage|rfs_access'` — оба живы;
   - `dmesg`/`last_kmsg`: отсутствие `SMSM_RESET`/`dog.c:1496` после ≥90 с работы;
   - `ls -l /dev/smdcntl0` — появился; `logcat` qmuxd больше не пишет `Unable to open port id`;
   - после этого обычно оживает и QMI-клиент GNSS.
5. Если `rmt_storage` (18.1) не помог — проверить `rfs_access` (если ещё не добавлен), затем попробовать stock-версию `rmt_storage` из `extracted`. Если и это не помогло — переходить к гипотезе №2 (firmware/NV; **только после бэкапа**).

**Риск P0:** низкий. Дополнительные 27–37 КБ сервисов; при ошибке они просто не стартуют, модем не станет хуже. Основной риск — не потратить время на RIL/GNSS до этой проверки.

### P1. `librmnetctl.so` для netmgrd

- Быстрый и согласованный с 18.1 путь: скопировать
  `Repo\lineage-base\18.1-gps\system\vendor\lib\librmnetctl.so` → `Repo\vendor\yota\yotaphone2\proprietary\lib\librmnetctl.so`,
  добавить `librmnetctl` в `VENDOR_LIBS` (`Android.mk`) и в `PRODUCT_PACKAGES` (`yotaphone2-vendor.mk`).
- Альтернатива: собрать из исходников: в дереве есть `vendor/qcom/opensource/dataservices/rmnetctl` (`cc_library_shared { name: "librmnetctl", vendor: true }`), namespace `vendor/qcom/opensource/dataservices` уже добавляется в `BoardConfigQcom.mk` (если `USE_DEVICE_SPECIFIC_DATASERVICES` не true). Достаточно `PRODUCT_PACKAGES += librmnetctl`. Но prebuilt 18.1 быстрее и гарантированно соответствует 18.1 `netmgrd`.
- После: `netmgrd` не должен падать на linker; `ps -A | grep netmgrd`; `/dev/socket/netmgr` используется.

### P2. `qmi_config.xml`

- Скопировать `extracted\stock\system\etc\data\qmi_config.xml` в `device/yota/yotaphone2/rootdir/etc/data/qmi_config.xml`.
- В `device.mk`:
  ```make
  PRODUCT_COPY_FILES += \
      $(LOCAL_PATH)/rootdir/etc/data/qmi_config.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/data/qmi_config.xml
  ```
  **Именно `/system/etc/data/`** — этот путь жёстко прошит в `qmuxd`; `/vendor/etc/data/qmi_config.xml` не поможет.
- В файле нет секции `msm8974` (есть msm8994/msm8996/...), поэтому это скорее восстановление паритета, чем основной фикс. `qmi_fw.conf` не нужен; в stock его нет.

### P3. Минимальная интеграция RIL (после P0/P1)

1. Добавить в vendor из 18.1-gps (`union/vendor/lib`):
   - `libril-qc-qmi-1.so`
   - `libril-qcril-hook-oem.so`
   - `libtime_genoff.so`
   - `libsystem_health_mon.so`
   - `libqdp.so`
   - `liblqe.so`
   
   Остальные зависимости RIL уже есть в текущем vendor/платформе: `libdsutils`, `libqmi*`, `libdiag`, `libidl`, `libmdmdetect`, `libperipheral_client`, `libdsi_netctrl`, `libconfigdb`, `libcneapiclient`, `libqdi`, `libnetmgr`, `libxml`, `libqmi_csi`, `libqmi_common_so`, `libqmi_encdec`, `libqmi_client_helper`, `libqmi_client_qmux`, `libqmiservices`; платформенные — `libxml2`, `libsqlite`, `libmedia`, `libbinder`, `libhardware_legacy`, `libc++`.
   - `libril-qc-radioconfig.so` **не нужна** для 18.1-библиотеки: у неё нет `DT_NEEDED` на неё (в отличие от stock 6.0.1).
   - Не добавлять `libril.so`/`librilutils.so`/`libreference-ril.so` из 18.1-gps: их уже собирает A11 `hardware/ril`; дубликаты модулей приведут к конфликту.
2. В `device/yota/yotaphone2/system.prop`:
   ```properties
   rild.libpath=/vendor/lib/libril-qc-qmi-1.so
   rild.libargs=-d /dev/smd0
   ```
   (сборка не использует `PRODUCT_COMPATIBLE_PROPERTY`, поэтому имена именно без `vendor.`; в логе подтверждён `rild.legacy.rc`).
3. Оставить A11-сервис `/vendor/etc/init/rild.legacy.rc` и бинарник `/vendor/bin/hw/rild`; не подменять их stock-версиями.
4. (Рекомендуется для корректного VINTF, не обязательно для runtime-поиска HIDL) добавить фрагмент манифеста с `android.hardware.radio@1.1::IRadio/slot1` в `DEVICE_MANIFEST_FILE`. A11 `libril` регистрирует `IRadio` V1.1 под именем `slot1` (`ril_service.cpp`). Если понадобится, добавить также `@1.0` и `android.hardware.radio.deprecated@1.0::IOemHook/slot1`.
5. Проверка:
   - `RILD` должен писать `RIL_register: RIL version ...` и `RILHIDL called registerService` (или аналогичное `registerService`), а не только `sleep loop`;
   - `logcat -b radio` / `RILJ`: `Radio HAL version: 1.1`, `getRadioProxy` больше не disabled;
   - `lshal | grep -i radio` (или `dumpsys`) должен показать `android.hardware.radio@1.1::IRadio/slot1`.

**Риски RIL:**
- 18.1 `libril-qc-qmi-1.so` совместим с A11 `libril`/`rild` по построению (bacon 18.1), но **не проверялся с Yota baseband**. Основной риск — различия QMI-протокола/проприетарных расширений Yota; базовая телефония обычно работает, фирменные фичи — нет.
- Stock 6.0.1 `libril-qc-qmi-1.so` (и тем более stock `rild`/`libril.so`) на A11 — **не рекомендуется**: старый RIL ABI/версии команд, отсутствие HIDL-регистрации у stock rild, возможные несоответствия `RIL_RadioFunctions`/`RIL_Env`; использовать только как последний fallback после экспериментов.
- QMI-библиотеки stock 6.0.1 загружаются на A11 (это видно по вашим логам), но смешивание наборов 2017 и 2021 годов — лишний риск (разные `libqmiservices`, IDL). Для RIL/GNSS/сенсоров лучше держать один набор (18.1-gps).

### P4. GNSS и сенсоры (кратко)

- После P0 ничего дополнительного для GNSS не требуется: текущий HIDL-обёртка `hardware/lineage/interfaces/gnss/1.0-legacy` + `gps.msm8974.so` уже стартует и загружается; QMI LOC сейчас не подключается в первую очередь из-за нездорового модема/`qmuxd` (плюс отсутствует `qmi_config.xml`).
- **`/dev/mdm` включать не нужно.** `libmdmdetect`/`libgps.utils` пробуют `/dev/mdm` для внешнего MDM; при `baseband=msm` и выключенном `CONFIG_USB_QCOM_MDM_BRIDGE` его нет и в stock.
- Полезно (не критично) добавить в `init.qcom.rc` каталоги `/data/misc/location/gpsone_d`, `/data/misc/location/quipc`, `/data/misc/location/gsiff` с теми же правами, что в stock; сейчас создаются только `mq` и `xtwifi`.
- Для воспроизводимости сенсорной части: в текущем vendor-дереве нет `sensors.msm8974.so`, `libsensor1.so`, `libsensor_reg.so`, `sensor_def_qcomdev.conf`; в 18.1-gps они есть (кроме `sensor_def_qcomdev.conf`, его взять из stock). Это отдельно от модема.
- `sensors.qcom` (если его QMI действительно не подключается), судя по строкам бинарника, идёт к ADSP/SNS через QMI-over-IPC-Router, не через `/dev/smdcntl0`; проверять ADSP (`lpass`) и IPC Router, а не только модем.

### P5. Опционально

- `/dev/diag`: `diagchar.ko` уже в `/vendor/lib/modules`; если нужен diag, добавить в init `insmod /vendor/lib/modules/diagchar.ko` (SELinux пока permissive). На здоровье модема не влияет; в stock он тоже грузится только в diag-USB-конфигурациях.
- Если в текущем образе остался `/vendor/etc/init/debug_autoreboot.rc` — удалить/отключить (см. §1.4).
- Не менять `CONFIG_USB_QCOM_MDM_BRIDGE` и не искать `/dev/mdm`.

---

## 5. Что проверять на устройстве (команды и ожидаемые логи)

```sh
adb shell getprop ro.boot.baseband
adb shell getprop ro.boot.emmc
adb shell ls -l /firmware
adb shell ls -l /dev/smdcntl0 /dev/uio* /dev/socket/qmux_gps /dev/socket/qmux_radio
adb shell ps -A | grep -E 'rmt_storage|rfs_access|qmuxd|netmgrd|rild|loc_launcher|qcom'
adb shell dmesg | grep -E 'SMSM|dog.c|subsys-restart|modem|smd_pkt'
adb shell logcat -d | grep -E 'QC-QMI|RILJ|radio@|librmnetctl|rfs_access|rmt_storage'
adb shell logcat -b radio -d | grep -E 'RILD|RIL_register|registerService|Radio HAL|QMI'
adb shell lshal | grep -i radio
adb shell cat /sys/bus/msm_subsys/devices/subsys*/name
adb shell cat /sys/bus/msm_subsys/devices/subsys*/restart_level
```

Ожидаемые признаки успеха:
- **P0:** нет `SMSM_RESET`/`dog.c:1496` после 90–120 с; `rmt_storage`/`rfs_access` в `ps`; `/dev/smdcntl0` есть; нет `Unable to open port id /dev/smdcntl0`; GNSS QMI-клиент перестаёт ретраить.
- **P1:** `netmgrd` не завершается с linker-ошибкой; живёт в `ps`.
- **P3:** `RILD` регистрирует сервис; `Radio HAL version: 1.1`; `lshal` показывает `android.hardware.radio@1.1::IRadio/slot1`.
- **GNSS:** `loc_launcher` и `vendor.gnss_service` живы; `/dev/socket/qmux_gps` создан; ошибок `qmi_client [500]: unable to connect to server` нет.
- **SELinux:** пока `permissive=1`; при переходе в enforcing проверить `avc: denied` для `rmt_storage`, `rfs_access`, `hal_gnss_default`, `rild`, `qmuxd`, `netmgrd`.

---

## 6. Ограничения и что осталось выяснить

- **Не проверено на устройстве** (по условию задачи): ни P0, ни P1–P3 не применялись; вывод о причине `dog.c:1496` — обоснованная гипотеза, а не подтверждённый эксперимент.
- Нет offline-копии modem firmware для проверки версии/хешей; сравнить `/firmware` можно только на устройстве.
- `logcat3` снят с образа, в котором были сервисы/файлы, отсутствующие в текущем дереве (`debug_autoreboot.rc`, `sensors`, часть 18.1-библиотек, `rild.legacy.rc`), поэтому перед выводами по self-reboot надо убедиться, что прошит именно текущий собранный образ.
- Если `rmt_storage` + `rfs_access` не устраняют watchdog — следующий шаг не RIL, а проверка firmware/NV: `/firmware/*`, `modemst1/2`, `/persist`, при необходимости — возврат stock 6.0.1 и сверка. Любые операции с modem-разделом — только после бэкапа.
- Вопрос к lead: подтвердить, откуда сейчас берутся `sensors.qcom`, `sensors.msm8974.so`, `debug_autoreboot.rc`, `rild` на устройстве (ручной push или сборка). Для воспроизводимости их надо перенести в дерево/исключить.

---

## 7. Артефакты

- `docs\yota-modem\REPORT.md` — этот отчёт.
- `docs\yota-modem\extracted\MANIFEST.md` — манифест 78 файлов (путь, размер, SHA-256, источник, назначение).
  - `extracted\stock\system\...` — выборочные файлы из stock `system.img` (бинарники, библиотеки, конфиги, `build.prop`).
  - `extracted\stock\ramdisk\...` — `init.qcom.rc`, `init.target.rc`, `init.class_main.sh`, `init.qcom.sh`, `init.qcom.ssr.sh`, `fstab.qcom`.
  - `extracted\stock\selinux\file_contexts.modem.snippet` — метки SELinux для модемных/RIL/QMI узлов.
  - `extracted\from-18.1-gps\...` — `rmt_storage`, `librmnetctl.so`, `rild.legacy.rc` из 18.1 (не stock; рекомендованы для P0/P1).
- Рабочие материалы и скрипты анализа — `work\yota-modem\` (`stock_listing_raw.txt`, `elf_deps_stock.txt`, `strings_analysis.txt`, `inventory_compare.txt`, `lib_sources.sh`, `extract_deliverable.sh` и др.).
