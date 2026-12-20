# YotaPhone 2 (YD201): GPS/GNSS и поддержка локации в LineageOS 18.1

> **Статус на 2026-12-20:** результаты первого рабочего запуска GNSS/QMI LOC
> на устройстве — в [REPORT-2026-12-20.md](REPORT-2026-12-20.md):
> HAL/`loc_launcher`/QMI LOC работают, в помещении принимаются 2–4 спутника,
> fix на улице и SIM/звонок/SMS ещё не проверены.

Дата: 2026-12-17  
Область: только исследование. Устройство не трогалось, adb/fastboot не запускались, build tree `<lineage-18.1>`, ядро и существующие исходники в `Repo\device`, `Repo\vendor`, `Repo\kernel-src` не изменялись. Изменения только в `docs\yota-gps\` и `work\yota-gps\`.

Материалы: `docs\yota-gps\extracted\` (50 файлов, SHA-256 в `extracted\MANIFEST.md`), рабочая папка `work\yota-gps\`.

В отчёте разделены **проверенные факты** (есть локальное доказательство: файл, листинг, строка исходника, лог) и **гипотезы** (следствие, требующее проверки на устройстве).

---

## 0. TL;DR

1. **Пользовательский GNSS-стек для Android 11 в текущей сборке уже собран и загружается.** В продукте есть HIDL-обёртка `android.hardware.gnss@1.0-impl.legacy.so`, сервис `android.hardware.gnss@1.0-service.legacy`, его rc, VINTF-запись 1.0, legacy HAL `gps.msm8974.so`, `loc_launcher`, `qmuxd`, QMI/LOC-библиотеки, `gps.conf` и permissions XML. Сервис регистрирует `android.hardware.gnss@1.0::IGnss/default` и получает запросы framework.
2. **Архитектура GNSS у Yota — модемная, QMI LOC.** Цепочка: приложение → `LocationManagerService` → `GnssLocationProvider` → GNSS 1.0 service → `gps.msm8974.so` → `libloc_eng` → `libloc_core` (dlopen `libloc_api_v02.so`) → `libqmi_cci`/`libqmi_client_qmux` → сокет qmuxd → `qmuxd` → `/dev/smdcntl0` (SMD) → QMI LOC в модеме → GNSS-движок модема. Отдельного GNSS-устройства/драйвера нет; ADSP/SNS (`sensors.qcom`) — это сенсоры, не GNSS.
3. **`/dev/mdm` тут ни при чём.** Сообщение `E/open failed: /dev/mdm` печатает `libgps.utils.so` в `loc_get_target()`; на Yota внешний MDM отсутствует (`CONFIG_USB_QCOM_MDM_BRIDGE` выключен, `ro.baseband=msm`), поэтому `open` закономерно падает. HAL при этом всё равно возвращает интерфейс. Это не причина отсутствия fix; включать `/dev/mdm` не нужно. `/dev/gnss` также не нужен и в stock отсутствует.
4. **Единственная доказанная причина текущего отказа GNSS — нерабочий QMI-транспорт из-за нездорового модема.** В логах: `qmuxd` (pid 561/567) висит в `smd_pkt_open`, `smd_pkt_open: wait on smd_pkt_dev id:0 allocation failed rc:-110`, `Unable to open port id /dev/smdcntl0, error [110:Connection timed out]`; GNSS-клиент (pid 502) раз в секунду пишет `qmi_client [502]: unable to connect to server, errno=[2:No such file or directory]`. Это согласуется с отчётом `docs\yota-modem\REPORT.md`: модем уходит в watchdog `dog.c:1496`, `rmt_storage` не находит UIO.
5. **Минимальный фикс GNSS — не файлы GPS, а оживление QMI/модема** (P0 из modem-отчёта). Пока QMI LOC недоступен, никакой HAL/конфиг GPS не даст fix: GNSS-движок физически в модеме.
6. **Приложения (app-level):** `LocationManagerService`, AOSP-провайдер `fused` (`com.android.location.fused`), `PermissionController`, Settings с экраном Location — есть. GMS нет; сетевого провайдера (`network`) нет, т.к. в A11 нет `com.qualcomm.location`/GMS. Приложения, использующие `android.location.LocationManager` (GPS/fused/passive), при включённой локации, выданном `ACCESS_FINE_LOCATION` и наличии fix будут работать. Google-приложения/`FusedLocationProviderClient` требуют GMS; для базового GPS GMS не нужен. Камера (EXIF-геотеги) использует стандартный `ACCESS_FINE_LOCATION` и заработает при fix.
7. **Холодный старт:** каждый сброс модема обнуляет GNSS-состояние; пока модем нестабилен, каждый старт фактически холодный. SIM/данных на A11 нет, значит SUPL/A-GPS недоступен. Для первого теста нужен открытый обзор неба и 2–5 минут; stock-тест из `Repo\CONTEXT.md` за 3 минуты fix не получил (условия неизвестны, это не доказывает неисправность железа). Рекомендуется контрольный тест stock на улице.
8. **Опционально для холодного старта:** XTRA/PSDS через `/system/etc/gps_debug.conf` (framework A11 не читает `gps.conf`; `XTRA_SERVER_*` он берёт из carrier config и `/etc/gps_debug.conf`). Это P2, не блокер.
9. **Дополнение после изучения наработок предшественников (2026-12-17):** на устройстве `rmt_storage` — это 18.1-бинарник, и он падает на отсутствующем UIO-устройстве `oem_data`; stock 6.0.1 `rmt_storage` этого не требует. Это более вероятный и дешёвый первый шаг к оживлению модема, чем «добавить rmt_storage» (см. §0.1). Wi-Fi и данных на A11 сейчас нет, поэтому XTRA/NTP по сети недоступны.

---

## 0.1. Что дало изучение наработок предшественников (дополнение 2026-12-17)

Повторно просмотрены `Repo\CONTEXT.md`, `docs\yota-modem\REPORT.md`, `docs\yota-wifi\REPORT.md`, `docs\yota-sensors\REPORT.md`, git-история `Repo`, заметки `work\yota-modem` и логи `backup\debug`. Что меняет план:

1. **`rmt_storage` на устройстве — 18.1, и он падает из-за UIO `oem_data`.** В логах при каждом старте: `rmt_storage: Matching UIO shared mem device not found for oem_data` → `Failed in getting the physical address for OEM shared mem` → `Service 'rmt_storage' ... exited with status 1` (каждые ~5 с, pid 320/521/670/...). Строка `oem_data` есть только в 18.1-бинарнике (`docs\yota-modem\extracted\from-18.1-gps\rmt_storage`), в stock 6.0.1 `rmt_storage` её нет — stock ищет только UIO `rmtfs`. В логе 18.1 нет ошибки про `rmtfs`, значит `rmtfs` в ядре находится, а падение происходит на необязательном для Yota `oem_data`. В `Repo\kernel-src\arch\arm\boot\dts\msm8974.dtsi:357-361` есть только `rmtfs_sharedmem` с `reg-names = "rmtfs"`; `oem_data` в DTS отсутствует. **Первый A/B-шаг для GPS — заменить 18.1 `rmt_storage` на stock 6.0.1** (это меняет порядок, рекомендованный в modem-отчёте, где 18.1 стоял первым, stock — fallback). `rfs_access` при этом на устройстве живой (`Initialized RFS server`, pid 321) — его в первую очередь трогать не нужно. Детали: `extracted\evidence\rmt_storage_uio_finding.md`.
2. **Wi-Fi и данных на A11 сейчас нет.** `docs\yota-wifi\REPORT.md`: host-драйвер prima не собран/не загружен, `wlan0`/wiphy отсутствуют; `docs\yota-modem\REPORT.md`: RIL не активирован, данных нет. Следовательно, P2 с XTRA/NTP через сеть сейчас не проверить; это не приоритет до появления Wi-Fi или данных.
3. **«Откат» на bacon 15.1 не даёт более старый QMI.** Сравнение SHA-256: `libqmi.so`, `libqmiservices.so`, `libqmi_cci.so`, `libqmi_client_qmux.so`, `libloc_api_v02.so` в 15.1-gps и 18.1-gps **идентичны**; отличается только `libloc_core`/`libloc_eng` и GPS HAL. Реально более старый QMI — только stock 6.0.1. Каталога `14.1-gps` в `Repo\lineage-base` нет. Детали: `extracted\evidence\predecessor_crosschecks.md`.
4. **Устройство загружено не с текущим `out/boot.img`, а `/system/lib` содержит QMI-библиотеки для сенсоров.** `docs\yota-sensors\REPORT.md`: в running boot есть сервисы `sensors`/`sensors_dump` из `/init.qcom.rc`, которых нет в текущем `out` и device tree; `sensors.qcom` из `/system/bin` грузит QMI из `/system/lib` (по strace), тогда как `/vendor/lib` — 18.1. Для GNSS это значит, что перед диагностикой нужно проверить реально замапленные `libqmi*`/`libloc*` в процессах GNSS-сервиса, `loc_launcher`, `qmuxd` и SHA-256 установленных файлов; текущий product tree может не совпадать с устройством.
5. **В git-истории потерянного GPS-конфига нет.** Удалённый `init.yotaphone2.gps.rc` (коммит f12a2f3) — обычный `service vendor.gnss_service ...` без доп. сервисов/триггеров; он был заменён rc из модуля. Искать «старое рабочее решение» в истории не нужно.
6. **Stock-наблюдения из CONTEXT:** в stock 6.0.1 `loc_launcher` порождал `lowi-server`, `xtwifi-inet-agent`, `xtwifi-client`, `slim_daemon` (IZat/XTRA); в текущем A11 и в 18.1-gps этих демонов нет — IZat-функции сверх базового QMI LOC недоступны. Stock-тест fix не получил (XTRA выключен, SIM/данных нет); это не доказывает исправность железа и не является эталоном «stock GPS работает».

Влияние на план: P0.1 начинается со замены `rmt_storage` 18.1 → stock 6.0.1; P1.1 дополняется проверкой состава/maps; P2.1 (XTRA) откладывается до появления сети; P2.3 (GMS/microG) остаётся продуктовым решением.

---

## 1. Stock 6.0.1: что лежит и как запускается

### 1.1. HAL и библиотеки

| Компонент | Путь в stock | Назначение / факт |
|---|---|---|
| GPS HAL | `/system/lib/hw/gps.default.so` (34 440 Б) | Legacy `gps.h` HAL, не HIDL. Экспортирует `get_gps_interface`, `gps_get_hardware_interface`, `gps__get_gps_interface`. NEEDED: `libloc_eng`, `libloc_core`, `libgps.utils`, `libutils`, `libcutils`, `liblog`, `libdl`, `libc++`, `libc`, `libm`. |
| Системные LOC-библиотеки | `/system/lib/libgps.utils.so`, `libloc_core.so`, `libloc_eng.so`, `libloc_api_v02.so` | QTI location stack. `libloc_core` при наличии dlopen-ит `libloc_api_v02.so`; иначе RPC `libloc-api-rpc-qc.so`. `libloc_api_v02` — QMI LOC V02 клиент. |
| Vendor LOC/IZAT | `/vendor/lib/libloc_ext.so`, `libloc_xtra.so`, `liblocationservice.so`, `liblocationservice_glue.so`, `libizat_core.so`, `liblbs_core.so`, `libflp.so`, `libgeofence.so` | Тяжёлый Qualcomm/IZat location service и FLP. `liblocationservice*` для базового GPS HAL не требуется. |
| QMI | `/vendor/lib/libqmi*.so` (libqmi, libqmiservices, libqmi_cci/csi, qmi_client_qmux/helper/common/encdec) | Транспорт QMI; в stock версии 2016 г. |
| Демоны | `/system/bin/loc_launcher` (63 144 Б), `gpsone_daemon` (50 820 Б), `qmuxd`, `netmgrd`, `sensors.qcom`, `rmt_storage`, `rfs_access` | `loc_launcher` — late_start, uid gps; `gpsone_daemon` в stock **есть, но init его не запускает** и сервиса для него нет. `qmuxd` стартует из `init.class_main.sh` при `ro.baseband` ∈ {msm, csfb, svlte2a, ...}. |
| Fused | `/vendor/lib/hw/flp.default.so`, `libflp.so`, `libgeofence.so` | FLP/geofence HAL, отдельно от AOSP-провайдера `fused`. |
| Сетевой провайдер | `/system/priv-app/com.qualcomm.location/com.qualcomm.location.apk` (510 712 Б), `/system/etc/permissions/com.qualcomm.location.xml` | Qualcomm IZat network location provider (в stock-сборке присутствует). В A11 этого нет. |

### 1.2. Конфиги, права, init

- `/system/etc/gps.conf` (3 204 Б): XTRA-серверы закомментированы, `XTRA_VERSION_CHECK=0`, `NTP_SERVER=time.gpsonextra.net`, `DEBUG_LEVEL=2`, `CAPABILITIES=0x37`, `SUPL_ES=0`, `SUPL_HOST` закомментирован.
- `/system/etc/izat.conf` (5 067 Б), `/system/etc/flp.conf` (1 826 Б), `/system/etc/sap.conf` (1 734 Б), `/system/etc/data/qmi_config.xml` (14 047 Б), `xtra_root_cert.pem`, `cacert_location.pem`.
- `/system/etc/permissions/android.hardware.location.gps.xml` (942 Б): features `android.hardware.location`, `.network`, `.gps`.
- `init.qcom.rc` (ramdisk): создаёт `/dev/socket/qmux_{radio,audio,bluetooth,gps}`, `/dev/socket/netmgr`, `/data/misc/location/{mq,xtwifi,gpsone_d,quipc,gsiff}`; сервисы `qmuxd` (disabled, стартует из `init.class_main.sh`), `loc_launcher` (late_start, `group gps qcom_oncrpc inet net_raw qcom_diag net_admin wifi`), `netmgrd`, `sensors` (`sensors.qcom`, late_start), `rmt_storage`, `rfs_access`.
- `ueventd.qcom.rc`: правило `/dev/mdm 0660 system radio` и `/dev/smdcntl* 0640 radio radio`; `CONFIG_USB_QCOM_MDM_BRIDGE` в ядре выключен, узла `/dev/mdm` нет.
- SELinux contexts: `qmuxd_exec`, `location_exec`, `qmuxd_socket` для `/dev/socket/qmux_gps(/.*)?`, `gps_device` для `/dev/mpu`; `/dev/gnss` не фигурирует.
- `build.prop`: `ro.baseband=msm`, `ro.hardware=qcom`, `rild.libpath=/vendor/lib/libril-qc-qmi-1.so`, `persist.gps.qc_nlp_in_use=1`, `persist.loc.nlp_name=com.qualcomm.location`, `ro.gps.agps_provider=1`.
- `ro.hardware.qcom`/`ro.baseband` на устройстве подтверждены ранее (см. `Repo\CONTEXT.md`, раздел «Устройство»).

### 1.3. Ядро и транспорт

В `Repo\device\yota\yotaphone2\kernel\yotaphone2_defconfig`:

- включены `CONFIG_MSM_SMD`, `CONFIG_MSM_SMD_PKT`, `CONFIG_MSM_SMD_QMI`, `CONFIG_MSM_IPC_ROUTER`, `CONFIG_MSM_IPC_ROUTER_SMD_XPRT`, `CONFIG_MSM_QMI_INTERFACE`, `CONFIG_UIO_MSM_SHAREDMEM`, `CONFIG_DIAG_CHAR=m`;
- `CONFIG_MSM_PIL_GSS` **не включён**, `CONFIG_USB_QCOM_MDM_BRIDGE` **не включён**; отдельного `CONFIG_GNSS`/GNSS-драйвера нет;
- NMEA-порт модема: `smdtty_gps_nmea` (`qcom,smdtty-remote = "modem"`, порт `GPSNMEA`, `smd27`) — это подтверждает модемную природу GPS;
- в stock-ядре GPS идёт через QMI в модем; AP-ядро — только SMD/QMI-транспорт.

### 1.4. Ключевые выводы по stock

- **`gpsone_daemon` не является обязательным**: stock init его не запускает, а `libloc_core` dlopen-ит `libloc_api_v02.so` (QMI LOC). В 18.1 bacon `gpsone_daemon` тоже отсутствует.
- **`loc_launcher`** — демон IZat/XTRA, не сам GNSS-движок; он есть в 18.1 и в текущем A11, работает.
- **`/dev/gss`** нужен только targets `GNSS_GSS` (APQ8064 и т.п.); Yota — `GNSS_MSM`/UNKNOWN, GSS не нужен. Отсутствие `/dev/gss` в stock это подтверждает.
- **`/dev/gnss`** в stock нет; стандартный GNSS-драйвер не используется. Наличие/отсутствие этого узла не влияет на Yota GNSS.

---

## 2. Реальная архитектура и разбор сообщений `/dev/mdm`

### 2.1. Цепочка

```
app (LocationManager / GPS_PROVIDER / fused / passive)
  -> LocationManagerService / GnssLocationProvider (AOSP 11)
  -> vendor.gnss_service  (android.hardware.gnss@1.0-service.legacy)
  -> android.hardware.gnss@1.0-impl.legacy.so  (HIDL 1.0 wrapper)
  -> gps.msm8974.so  (legacy gps.h HAL; в stock — gps.default.so)
  -> libloc_eng.so -> libloc_core.so
       -> dlopen("libloc_api_v02.so")
  -> libqmi_cci / libqmi_client_qmux
  -> /dev/socket/qmux_gps/qmux_connect_socket (qmi_client_qmux)
  -> qmuxd  -> /dev/smdcntl0 (SMD)  -> modem QMI LOC service -> GNSS engine
```

Отдельно и **не для GNSS**: `sensors.qcom` → ADSP/SNS (QMI over IPC Router) для сенсоров; `netmgrd` → data services; `rmt_storage`/`rfs_access` → QMI-сервисы модема/EFS.

### 2.2. Как загружается HAL при отсутствии `gps.default.so`

A11 `HIDL_FETCH_IGnss()` в `hardware/lineage/interfaces/gnss/1.0-legacy/Gnss.cpp` вызывает `hw_get_module("gps")`. `hardware/libhardware/hardware.c` перебирает варианты:

`ro.hardware` → `ro.product.board` → `ro.board.platform` → `ro.arch` → `default`.

Текущий продукт: `ro.hardware` не задан в build.prop (приходит из boot cmdline `androidboot.hardware=qcom`), `ro.product.board=MSM8974` (в vendor build.prop), `ro.board.platform=msm8974`, файл — `/system/vendor/lib/hw/gps.msm8974.so`. Срабатывает вариант `ro.board.platform=msm8974`, поэтому HAL загружается. Логи это подтверждают: сообщение `/dev/mdm` приходит из `libgps.utils.so`, входящего в NEEDED `gps.msm8974.so`, а HIDL-сервис регистрирует интерфейс. **Переименовывать `gps.msm8974.so` в `gps.default.so` не нужно.**

### 2.3. Откуда берётся `open failed: /dev/mdm` и почему это не ошибка

`hardware/qcom/gps/msm8974/utils/loc_target.cpp`, `loc_get_target()`:

```c
static const char mdm[] = "/dev/mdm"; // No such file or directory
...
if (hw_platform == Liquid|Surf|MTP) {
    if (!read_a_line(mdm, rd_mdm, LINE_LEN))
        gTarget = TARGET_MDM;
}
```

`read_a_line()` вызывает `fopen()`; при отсутствии файла печатает `open failed: /dev/mdm: No such file or directory` (это и видно в логе; тег — процесса, поэтому `android.hardware.gnss@1.0-service.legacy`). Для Yota это ожидаемо: внешний MDM не подключён, его bridge в ядре выключен. `gTarget` остаётся `-1` (unsigned), `getTargetGnssType(-1)` даёт `0x7FFFFFFF`, в `get_gps_interface()` срабатывает `default`, и возвращается `sLocEngInterface`; NULL возвращается только для `GNSS_NONE` (MPQ8064). Поэтому:

- сообщение не фатально и не мешает инициализации;
- из-за того что `gTarget` остаётся `-1`, проверка может повторяться при каждом вызове `loc_get_target()` — отсюда несколько одинаковых строк в логе;
- `ro.baseband=msm`/`ro.baseband` вообще не обязателен для выбора GPS target (он только читается и логируется);
- `/dev/gss` открывается только для `GNSS_GSS` (APQ); для Yota не нужен.

Проверено по исходникам (`work\yota-gps\source_snippets.txt`, `evidence\gps_binary_evidence.txt`).

### 2.4. Что происходит в текущем A11 на самом деле

Факты из `backup\debug\logcat*.txt` и `ps*.txt` (выдержка: `extracted\logs\gnss_logcat_excerpt.txt`):

- `vendor.gnss_service` стартует (`starting service 'vendor.gnss_service'`), `/dev/mdm` пишет, но `HidlServiceManagement: Registered android.hardware.gnss@1.0::IGnss/default`;
- framework перебирает 2.1/2.0/1.1 (их нет), затем работает с 1.0; в логе `getExtensionAGnssRil: GnssRil interface not implemented by HAL`, также не реализованы `GnssNavigationMessage` и `GnssDebug`;
- `loc_launcher` стартует (`starting service 'loc_launcher'`, uid gps);
- `qmuxd` стартует, но через 20 с: `smd_pkt_open: wait on smd_pkt_dev id:0 allocation failed rc:-110`, затем `Unable to open port id /dev/smdcntl0, error [110:Connection timed out]`, `qmi_qmux_open_connection: QMI_QMUX_IO_PLATFORM_OPEN_CONN failed conn_id=0 rc=-1`, повтор раз в 20 с;
- `ps` показывает `qmuxd` в состоянии `smd_pkt_open`, GNSS-сервис — в `binder_thread_read`, `loc_launcher` — в `sys_rt_sigsuspend`; `rild` — `hrtimer_nanosleep`;
- GNSS-клиент (pid 502) после инициализации framework: `qmi_client [502]: unable to connect to server, errno=[2:No such file or directory], attempt=N` раз в секунду (в логе до attempt=37+).

Связка: `qmuxd` не может открыть SMD-порт до модема; QMI-сокеты/сервис для GNSS не готовы; клиент `libloc_api_v02` не подключается. В `logcat3` (более ранний/другой снимок) модем циклически падает с `dog.c:1496` и `SMSM_RESET`; это описано в `docs\yota-modem\REPORT.md`. **Это и есть непосредственная причина отсутствия GNSS, а не HAL, не VINTF и не `/dev/mdm`.**

### 2.5. Про `qmi_client`, `sensors.qcom` и `ADSP`

- `qmi_client [502] unable to connect` — это GNSS-процесс (pid 502), клиент QMI LOC, а не `sensors.qcom`. В `ps` `sensors.qcom` — отдельный процесс (pid 309), общается с ADSP/SNS (строки `qmi_client_get_any_service`, `/persist/sns.reg`, `/dev/socket/sensor_ctl_socket`). К GNSS он отношения не имеет.
- `libloc_core` dlopen-ит `libloc_api_v02.so`; при его наличии RPC-ветка и `gpsone_daemon` не используются. В 18.1 bacon `gpsone_daemon` нет, и официальная сборка работает.
- ADSP/SNS-слой (sensors) можно чинить отдельно; он не даст GNSS fix.

---

## 3. Текущая сборка A11: что есть, чего нет, что не нужно

### 3.1. Продукт `out/target/product/yotaphone2`

Проверено по `installed-files.txt`, дереву продукта и `/system/vendor` (`extracted\evidence\product_inventory.txt`):

**Есть (GNSS-путь):**

- `/system/vendor/bin/hw/android.hardware.gnss@1.0-service.legacy` (5 152 Б);
- `/system/vendor/lib/hw/android.hardware.gnss@1.0-impl.legacy.so` (87 684 Б);
- `/system/vendor/lib/hw/gps.msm8974.so` (21 628 Б, stripped);
- `/system/vendor/bin/loc_launcher` (63 236 Б), `/system/vendor/bin/qmuxd` (121 968 Б), `/system/vendor/bin/netmgrd` (438 144 Б);
- `/system/vendor/etc/init/android.hardware.gnss@1.0-service.legacy.rc` (193 Б);
- `/system/vendor/etc/permissions/android.hardware.location.gps.xml` (942 Б);
- VINTF-фрагмент GNSS 1.0 в `system/vendor/etc/vintf/manifest.xml`;
- `/system/etc/gps.conf`, `flp.conf`, `izat.conf`, `sap.conf`, `gps_debug.conf` (AOSP-шаблон);
- библиотеки: `libloc_eng`, `libloc_core`, `libloc_api_v02`, `libloc_ds_api`, `liblbs_core`, `libizat_core`, `libflp`, `libgeofence`, `libgps.utils`, `libqmi*`, `libmdmdetect`, `libperipheral_client`, `libcneapiclient`, `libconfigdb`, `libidl`, `libsmemlog`, `libdsutils`, `libdsi_netctrl`, `libnetmgr`, `libqdi`.

**Нет:**

- `/system/vendor/bin/rmt_storage`, `/system/vendor/bin/rfs_access` — в product tree отсутствуют (но в логах устройства они запускаются; вероятно, были добавлены вручную/в другом образе — см. риск «образ ≠ дерево»);
- `/system/vendor/lib/librmnetctl.so` — из-за этого падает `netmgrd` (см. modem-отчёт); к GNSS напрямую не относится, но лишает данных/A-GPS;
- `/system/vendor/lib/liblqe.so` — нужен `libril-qc-qmi-1.so`, а не GNSS; в GNSS closure не входит;
- `/system/vendor/lib/libsensor1.so`, `libsensor_reg.so` — сенсоры, не GNSS;
- `/system/etc/data/qmi_config.xml` — **в bacon 18.1 он также отсутствует** (проверено листингом `lineage-18.1` system.img: 0 совпадений); `qmuxd` жёстко ищет `/system/etc/data/qmi_config.xml`, но на bacon без него работает. **Не блокер GNSS**; опционально P2.

**Не нужно (не переносить):**

- `gpsone_daemon` — не запускается в stock, отсутствует в 18.1; при наличии `libloc_api_v02` не нужен;
- `/system/etc/xtra_root_cert.pem`, `cacert_location.pem` — в 18.1 отсутствуют;
- `liblocationservice.so`, `liblocationservice_glue.so`, `libloc_ext.so`, `libloc_xtra.so` — stock-специфичный тяжёлый IZat; в 18.1 их нет, базовому GPS не нужны;
- `com.qualcomm.location` — absence is expected; сетевой провайдер при необходимости даёт GMS/microG.

### 3.2. VINTF, init, permissions, properties

- VINTF: `device/yota/yotaphone2/configs/manifest/android.hardware.gnss@1.0-service.legacy.xml` подключается через `DEVICE_MANIFEST_FILE` в `device.mk`; в продукте manifest содержит `<version>1.0</version>`, `<fqname>@1.0::IGnss/default</fqname>`. Это корректно. **Не надо** добавлять 1.1/2.0/2.1 без соответствующего HAL.
- rc: `service vendor.gnss_service /vendor/bin/hw/android.hardware.gnss@1.0-service.legacy`, `interface android.hardware.gnss@1.0::IGnss default`, `class hal`, `user gps`, `group system gps radio`. Совпадает с 18.1 bacon.
- `init.qcom.rc`: создаёт `/dev/socket/qmux_{radio,audio,bluetooth,gps}`, `/dev/socket/netmgr`, `/data/misc/location/{mq,xtwifi}`; `qmuxd` (class main, radio), `loc_launcher` (late_start, user root, drops uid). Это совпадает с bacon 18.1 (у bacon дополнительно `oem_2950` в группах). Директории `gpsone_d/quipc/gsiff` в 18.1 не создаются — не нужны.
- permissions XML: `android.hardware.location`, `.network`, `.gps` — стандартный AOSP-файл, установлен.
- HAL: `device.mk` уже включает `android.hardware.gnss@1.0-impl.legacy` и `android.hardware.gnss@1.0-service.legacy`; vendor makefile включает `gps.msm8974` и `flp.default`; сервис/обёртка собираются из `hardware/lineage/interfaces/gnss/1.0-legacy`.
- `system.prop`: `ro.baseband`/`rild.libpath` не заданы; для GNSS target это не критично (см. §2.3). `ro.hardware=qcom` приходит из cmdline (`androidboot.hardware=qcom`), `ro.board.platform=msm8974` — из vendor build.prop.
- `persist.gps.qc_nlp_in_use=1`, `persist.loc.nlp_name=com.qualcomm.location`, `ro.gps.agps_provider=1` из stock **не нужны** AOSP-фреймворку A11 (строки в коде не найдены; `com.qualcomm.location` в сборке нет). Добавлять их без соответствующего приложения смысла нет.

### 3.3. Сравнение `gps.conf`

| Параметр | Stock 6.0.1 | Текущий A11 (из bacon 18.1) |
|---|---|---|
| XTRA-серверы | закомментированы | `https://xtrapath{1,2,3}.izatcloud.net/xtra3grc.bin` активны |
| `XTRA_VERSION_CHECK` | 0 | 1 |
| `NTP_SERVER` | `time.gpsonextra.net` | `1.android.pool.ntp.org` |
| `CAPABILITIES` | 0x37 (SCHED/MSB/MSA/ON_DEMAND_TIME/GEOFENCE) | 0x31 (без MSA/MSB) |
| `SUPL_ES` | 0 | 1 |
| `SUPL_HOST` | закомментирован | закомментирован |

Факт: в A11 framework `gps.conf` не читает; его использует legacy HAL/IZat. `XTRA_SERVER_*` framework берёт из carrier config (`gps.*`) и `/etc/gps_debug.conf`. Поэтому активные XTRA-URL в `gps.conf` сами по себе не включат framework-загрузку. Разница `CAPABILITIES=0x31` vs 0x37 — наблюдение; менять на 0x37 без доказанной проблемы с A-GPS не рекомендуется.

---

## 4. Android 11: требования и минимальный набор

### 4.1. Что требует A11

1. HIDL GNSS service с `IGnss` (минимум 1.0), зарегистрированный в VINTF; реализация через legacy `gps.h` допускается (обёртка 1.0-legacy).
2. `/vendor/lib/hw/gps.*.so` (у нас `gps.msm8974.so`) и закрытие NEEDED.
3. rc-сервис, permissions XML (`android.hardware.location.gps`), `LocationManagerService`/`GnssLocationProvider` (в системе).
4. AOSP-провайдер `fused` (есть) — иначе `LocationManagerService` не стартует.
5. Runtime-разрешения (`PermissionController` есть), Settings с экраном Location (есть).
6. Для GPS-приложений — включённая локация (master switch) и выданное `ACCESS_FINE_LOCATION`.

### 4.2. Минимальный фикс GNSS

**Файловые изменения для GNSS не требуются.** Требуется только:

- **P0:** оживить QMI/модем. Первый A/B — заменить 18.1 `rmt_storage` на stock 6.0.1 (см. §0.1); далее по modem-отчёту: `rfs_access`, UIO/EFS, `librmnetctl`, QMI-порты `/dev/smdcntl0`; после этого `qmuxd` должен открыть порт, создать сокеты, а GNSS-клиент — подключиться к QMI LOC.
- **P0:** проверить, что локация включена и разрешения выданы (это не файловая часть, но без этого приложения не получают координаты).
- **P0 (контроль):** по возможности прогнать stock 6.0.1 с GPSTest на улице. Если и stock не даёт fix на открытом небе — искать RF/антенну/калибровку модема, а не порт A11.

Только после этого имеет смысл обсуждать XTRA/SUPL/GMS.

### 4.3. Холодный старт

- QMI LOC и GNSS-движок находятся в модеме; его сброс (watchdog `dog.c:1496`) уничтожает эфемериды/состояние → каждый старт холодный. Пока модем циклически перезапускается, тёплого старта не будет.
- SIM/данных нет (RIL не поднят), SUPL не работает; Wi-Fi на A11 сейчас тоже не работает (`docs\yota-wifi\REPORT.md`: нет prima/wlan0). Поэтому NTP/XTRA по сети сейчас недоступны. Когда Wi-Fi или данные появятся, они смогут дать NTP/XTRA, но модемную SUPL-сессию Wi-Fi не заменяет.
- Без ассистанса холодный старт на открытом небе — ориентировочно десятки секунд—несколько минут. Prior stock-наблюдение: 3 минуты без fix (`Repo\CONTEXT.md`, строки 350–363); это могло быть помещением/плохим обзором и не является доказательством неисправности.
- **Сначала стабилизировать QMI/модем, затем тестировать холодный старт на улице.** До этого любые выводы о HAL/антенне преждевременны.

---

## 5. Поддержка приложений (app-level)

Подробнее с ссылками на исходники AOSP — `extracted\evidence\app_location_framework.md`.

### 5.1. Что есть в текущей сборке

| Компонент | Статус | Факт |
|---|---|---|
| `LocationManagerService` + `GnssLocationProvider` | есть, стартует | SystemServerTiming в логах; GNSS provider связывается с HAL 1.0 |
| AOSP fused provider (`com.android.location.fused`) | есть | `/system/priv-app/FusedLocation/FusedLocation.apk`; требует fused для старта LMS |
| Сетевой провайдер (`network`) | **нет** | `config_networkLocationProviderPackageName=@null`; нет GMS и `com.qualcomm.location`; в логе будет «no network location provider found» |
| Google Play Services / `FusedLocationProviderClient` | **нет** | GMS в образе отсутствует |
| PermissionController | есть | APEX `/system/apex/com.android.permission/...` |
| Settings → Location | есть | `top_level_location` в `top_level_settings.xml`; `config_location_mode_available=true` |
| Camera2 | есть, просит `ACCESS_FINE_LOCATION` | EXIF-геотеги зависят от fix |
| `android.hardware.location.network` feature | объявлен | хотя сетевого провайдера нет — стандартный AOSP XML |

### 5.2. Какие API/приложения заработают

- **`LocationManager.getLastKnownLocation` / `requestLocationUpdates` с `GPS_PROVIDER`, `PASSIVE_PROVIDER`, `FUSED_PROVIDER`** — да, при включённой локации, разрешении и наличии fix. Это основной путь для F-Droid-приложений (GPSTest, SatStat, OsmAnd и др.).
- **`LocationManager.getProvider("network")` / запросы `NETWORK_PROVIDER`** — вернёт null / `IllegalArgumentException`; нужен GMS/microG или возврат Qualcomm IZat. Приложения, рассчитанные только на network/coarse, без GPS работать не будут.
- **Google API `FusedLocationProviderClient`** — без GMS не работает. AOSP-провайдер `fused` (через `LocationManager`) — работает; это не GMS API.
- **`GnssStatus` (спутники)** — должен работать через IGnss 1.0. **Raw measurements / navigation messages / GnssDebug / AGpsRil** — HAL 1.0-legacy сообщает «not implemented»; приложения, требующие raw GNSS, работать не будут (это ограничение обёртки, не поломка).
- **GPSTest / SatStat** — подходят для проверки GNSS (спутники, C/N0, TTFF). SensorBox — про сенсоры, не GNSS; для GPS используем GPSTest/SatStat.
- **Камера (Lineage Camera2)** — при разрешении `ACCESS_FINE_LOCATION`, включённой локации и fix запишет координаты в EXIF. Без fix — не запишет.
- **Карты/Google Maps** — требуют GMS; без GMS не запустятся. Это не показатель работы GPS-стека. Для офлайн-карт (OsmAnd и др.) GMS не нужен.
- **Геозоны/фоновые запросы** — framework-геозоны работают поверх location fix; для фоновых запросов Android 10+ нужно `ACCESS_BACKGROUND_LOCATION`; GMS-геозоны требуют GMS. Отдельный hardware geofence HAL не обязателен.

### 5.3. Разрешения и настройки

- `ACCESS_FINE_LOCATION` — runtime, запрос через PermissionController; для фона на Android 10+ — `ACCESS_BACKGROUND_LOCATION`.
- Проверка/выдача: `adb shell cmd location set-location-enabled true`, `adb shell settings get secure location_mode` (0 = off), `adb shell dumpsys location`.
- В сохранённом дампе `backup\debug\settings_secure_twrp.xml` было `location_mode=0` и пустой `location_providers_allowed`. Это может быть старый/чужой снимок, но **проверить текущее состояние обязательно**: при выключенной локации провайдер не отдаёт координаты независимо от HAL.
- На Android 11 фрагментация разрешений: приложение, запрашивающее только `ACCESS_FINE_LOCATION`, получает его через диалог; если пользователь откажет — fix не будет. Это не дефект сборки.
- `Settings.ACTION_LOCATION_SOURCE_SETTINGS` доступен — экран Location в Settings есть.

### 5.4. Нужны ли FusedLocation/GMS

- Для базового GPS: **нет**. AOSP `fused` уже есть, GMS не нужен.
- Для Google-приложений и `FusedLocationProviderClient`: **да, нужен GMS** (или microG с плагинами network location). Это продуктовый выбор, не часть минимального GNSS-фикса.
- Для `NETWORK_PROVIDER`: без GMS/microG его не будет. Если нужен network location, устанавливать GMS/microG и проверять отдельно; на Yota A11 это не требуется для GPS.

---

## 6. План (P0/P1/P2)

### P0 — без этого GNSS не заработает

**P0.1. Оживить модем/QMI; первый A/B — stock `rmt_storage`.**  
На устройстве `rmt_storage` уже запускается, но это 18.1-бинарник: он ищет UIO `oem_data`, которого ядро Yota не предоставляет, и падает с `exited with status 1` каждые ~5 с (см. §0.1). Первый проверяемый шаг — **заменить его на stock 6.0.1** (`docs\yota-modem\extracted\stock\system\bin\rmt_storage`; в образе — `bin/rmt_storage`): stock не содержит требование `oem_data`, использует UIO `rmtfs`. Проверка `nm -D`: все QMI-символы, нужные stock `rmt_storage`, экспортируются 18.1 `libqmi_csi`/`libqmi_common_so`. Это расходится с порядком в `docs\yota-modem\REPORT.md` (там 18.1 рекомендован первым, stock — fallback), но фактические логи устройства указывают именно на несовместимость 18.1. Если stock остаётся жив, проверить, исчез ли `dog.c:1496`; затем остальные шаги modem-отчёта: `rfs_access`, UIO/EFS, `librmnetctl.so` для `netmgrd`, QMI-порты. После модема убедиться, что `/dev/smdcntl0` открывается, `qmuxd` не висит в `smd_pkt_open`, а `qmi_client [502]` перестаёт ретраить. Пути для будущей правки (сейчас не трогаем): `Repo\vendor\yota\yotaphone2\proprietary\bin\rmt_storage`, `rfs_access`; `Repo\vendor\yota\yotaphone2\Android.mk`; `Repo\vendor\yota\yotaphone2\yotaphone2-vendor.mk`; `Repo\device\yota\yotaphone2\rootdir\etc\init.qcom.rc`. Конкретные правки — в modem-отчёте, не дублирую. Доказательство: `extracted\evidence\rmt_storage_uio_finding.md`.

**P0.2. Проверить переключатель локации и права (можно без модема).**  
`adb shell settings get secure location_mode`; при 0 — `adb shell cmd location set-location-enabled true` (или UI Settings → Location). Выдать приложению `ACCESS_FINE_LOCATION` (`adb shell pm grant <pkg> android.permission.ACCESS_FINE_LOCATION`) для теста. Это не лечит QMI, но без этого даже исправный GNSS не даст приложению координат.

**P0.3. Не менять GPS-стек и не делать ложных фиксов.**  
Не добавлять `/dev/mdm`, `/dev/gnss`, `gpsone_daemon`, `gps.default.so`-алиасы, не добавлять VINTF 1.1/2.0, не менять `CONFIG_USB_QCOM_MDM_BRIDGE`, не включать GSS. Не тратить время на `/dev/mdm`: это диагностический шум.

**P0.4. Контрольный тест stock 6.0.1 (если есть возможность).**  
GPSTest/SatStat на улице, открытый обзор неба, 2–5 минут. Если и stock не даёт fix — проблема в RF/антенне/модемной калибровке, а не в A11. Предыдущий stock-тест (3 минуты, fix нет) неполон; результаты — в `Repo\CONTEXT.md` строки 350–363.

### P1 — после оживления QMI/модема (ожидаемо без правок GPS)

**P1.1. Проверить транспорт и сервис.**
```
adb shell getprop ro.baseband
adb shell getprop ro.hardware
adb shell ps -A | grep -E 'qmuxd|loc_launcher|gnss|rild'
adb shell ls -l /dev/smdcntl0 /dev/socket/qmux_gps /dev/socket/qmux_gps/qmux_connect_socket
adb shell 'ls -l /system/etc/data/qmi_config.xml /dev/uio* 2>&1'
adb shell 'sha256sum /system/bin/rmt_storage /vendor/bin/rmt_storage /vendor/bin/qmuxd /vendor/bin/loc_launcher /vendor/lib/hw/gps.msm8974.so /vendor/lib/hw/android.hardware.gnss@1.0-impl.legacy.so 2>/dev/null'
adb shell pidof android.hardware.gnss@1.0-service.legacy
adb shell pidof loc_launcher
adb shell pidof qmuxd
adb shell 'grep -E "libqmi|libloc" /proc/<PID>/maps'   # <PID> из предыдущих pidof
adb shell logcat -b all -d | grep -E 'QC-QMI|qmi_client|smd_pkt_open|Unable to open port|gnss|LocSvc'
```
Ожидание: `qmuxd` не в `smd_pkt_open`; нет повторяющихся `Unable to open port id /dev/smdcntl0`; GNSS-клиент не сыплет `unable to connect to server`; в логах есть успешная инициализация QMI LOC. Если сервис не восстановился после позднего подъёма модема — перезапустить `vendor.gnss_service` (`adb shell setprop ctl.restart vendor.gnss_service`) или перезагрузиться; это проверка, а не фикс. Отдельно сверить, что на устройстве реально лежит текущий образ и какие `libqmi*`/`libloc*` замаплены (см. §0.1 и `extracted\evidence\predecessor_crosschecks.md`): при смешении stock QMI из `/system/lib` и 18.1 из `/vendor/lib` возможны ошибки, не связанные с модемом.

**P1.2. Проверить провайдеры и fix.**
```
adb shell cmd location set-location-enabled true
adb shell dumpsys location
```
Ожидание: провайдеры `gps`, `fused`, `passive`; `network` только если появится GMS/microG; GNSS-провайдер enabled; после fix — последняя локация с `gps`.  
Тест: GPSTest/SatStat; на улице; смотреть число спутников, C/N0, TTFF. Если спутники есть, но fix нет — RF/движок/калибровка; если спутников нет — QMI LOC/модем/антенна.

**P1.3. Проверить приложения.**
- разрешение + включённая локация + fix → `requestLocationUpdates(GPS_PROVIDER)`, AOSP `fused`;
- камера: снимок с `ACCESS_FINE_LOCATION` и fix → проверить EXIF;
- убедиться, что в `dumpsys location` запросы приходят от пакета и провайдер активен.
- Google Maps / Google API без GMS не использовать как тест.

**P1.4. A-GPS/данные — только если нужно.**  
Если после стабильного standalone GPS нужен быстрый TTFF, поднимать RIL/данные (modem-отчёт) и/или настраивать XTRA (P2). Для базовой работы не обязательно.

### P2 — опциональные улучшения и риски

**P2.1. XTRA/PSDS через `/system/etc/gps_debug.conf` (экспериментально; сейчас отложено).**  
A11 framework читает `XTRA_SERVER_1..3` из carrier config (`gps.*`) и `/system/etc/gps_debug.conf`, а не из `gps.conf`. В текущем `gps_debug.conf` — шаблон без активных параметров. Добавление (например, `XTRA_SERVER_1=https://xtrapath1.izatcloud.net/xtra3grc.bin` и т.д.) может включить `GpsPsdsDownloader` и инъекцию через `IGnssXtra` **при наличии интернета**. Сейчас Wi-Fi на A11 не работает (`docs\yota-wifi\REPORT.md`) и данных нет, поэтому проверка возможна только после появления сети; до этого шаг не приоритетен. Требует проверки: в логах `IGnssXtra interface not available`/`No PSDS servers were specified`; на устройстве — сравнить TTFF с/без. Путь для правки: добавить файл в `Repo\device\yota\yotaphone2\gps\` (или `rootdir`) и установить в `/system/etc/gps_debug.conf` через `device.mk`; учесть, что AOSP уже ставит `gps_debug.conf` — нужна проверка на конфликт copy-правил. Не блокер.

**P2.2. `qmi_config.xml`.**  
Скопировать stock-файл в `/system/etc/data/qmi_config.xml` (именно system/etc, не vendor/etc) **только если** после оживления модема qmuxd будет писать ошибки конфигурации. Bacon 18.1 без него работает, поэтому это не обязательный шаг. Путь для правки: `device/yota/yotaphone2/rootdir/etc/data/qmi_config.xml` + `PRODUCT_COPY_FILES` в `device.mk`.

**P2.3. Сетевой провайдер/Google-приложения.**  
По желанию: GMS (MindTheGapps/OpenGApps) или microG с UnifiedNlp. Это даст `network`/Google fused API, но не требуется для GPS. Не смешивать с задачей GNSS; проверять отдельно.

**P2.4. SELinux enforcing.**  
Сейчас `androidboot.selinux=permissive`, домены `hal_gnss_default`, `qmuxd`, `loc_launcher` поставляются `device/qcom/sepolicy-legacy`. Перед переходом в enforcing собрать `avc: denied` для `hal_gnss_default` (сокеты qmux_gps, `/data/misc/location`, `/dev/smdcntl0` через qmuxd) и для `loc_launcher`. В permissive это не блокер.

**P2.5. Если QMI LOC поднимется, но fix не будет.**  
Смотреть `LocSvc_*`/`LocApiV02`/`qmiLoc_get_service_object_v02`, `Service unavailable`, `qmi_client_init error`, `Failed to checking QMI_LOC message supported`; проверить спутники/антенну; при сомнениях — контрольный stock-тест. Возможная несовместимость 18.1 `libloc_api_v02`/QMI с модемной прошивкой Yota — гипотеза; не доказана. Не начинать с замены библиотек: сначала QMI-транспорт. «Откат» на 15.1 не даст более старый QMI (`libqmi*`/`libloc_api_v02` идентичны 18.1), но `libloc_core`/`libloc_eng`/GPS HAL в 15.1 другие — как fallback уровня HAL его можно рассмотреть, если 18.1 `libloc` несовместим с модемом; реально более старый QMI — только stock 6.0.1.

**P2.6. Не делать без доказательств:**  
менять `CAPABILITIES` 0x31→0x37, добавлять `persist.loc.nlp_name`, `ro.gps.agps_provider`, `gpsone_daemon`, `liblqe` (нужен RIL, не GNSS), sensor-библиотеки (сенсоры), «чинить» `/dev/gnss`.

---

## 7. Тесты и критерии приёмки

### 7.1. Проверка QMI/модема (до GNSS)

```sh
adb shell getprop ro.baseband
adb shell getprop ro.hardware
adb shell ps -A | grep -E 'qmuxd|loc_launcher|gnss|rild|rmt_storage|rfs_access'
adb shell ls -l /dev/smdcntl0 /dev/socket/qmux_gps /dev/socket/qmux_gps/qmux_connect_socket
adb shell dmesg | grep -iE 'smdcntl|smd_pkt|subsys|SMSM|dog'
adb shell logcat -b all -d | grep -E 'QC-QMI|smd_pkt_open|Unable to open port|qmi_client'
```

Критерий готовности QMI для GNSS: `qmuxd` не висит в `smd_pkt_open`, нет `smd_pkt_open ... rc:-110` и `Unable to open port id /dev/smdcntl0`; `/dev/socket/qmux_gps/qmux_connect_socket` существует; `qmi_client` GNSS не сыплет `unable to connect`; в `dmesg`/логкате нет циклического `SMSM_RESET`/`dog.c`.

### 7.2. Проверка провайдера и fix

```sh
adb shell settings get secure location_mode
adb shell cmd location set-location-enabled true
adb shell dumpsys location | head -80
adb shell logcat -b all -d | grep -E 'LocationManagerService|GnssLocationProvider|gnss|LocSvc|XTRA|PSDS'
```

- `dumpsys location` должен показать `gps`, `fused`, `passive`; после fix — last location.
- GPSTest/SatStat: спутники и C/N0; fix с координатами.
- Тест холодного старта: выключить/включить GNSS, открытое небо, замерить TTFF; не сидеть в помещении.
- Тест с Wi-Fi (NTP/XTRA) и без — когда Wi-Fi на A11 появится; сейчас его нет.
- При необходимости: `adb shell cmd location send-extra-command gps force_psds_injection` (только если P2.1 настроен); `delete_aiding_data` для холодного старта — через приложение/`cmd location` с осторожностью (проверить, что extra command поддерживается HAL).

### 7.3. Приложения

1. Установить GPSTest (F-Droid) — проверить GNSS status.
2. Выдать `ACCESS_FINE_LOCATION`; открыть на улице; дождаться fix.
3. Проверить AOSP `fused` через тестовое приложение с `LocationManager` (не GMS).
4. Камера: снимок с fix — проверить EXIF GPS.
5. Проверить `LocationManager.getProvider("network")` (ожидаемо null) и наличие fused/gps.

---

## 8. Риски

1. **Модем/QMI не стабилизируется.** GNSS не заработает; программного обходного пути нет. Главный риск и главная зависимость. Текущий 18.1 `rmt_storage` падает на UIO `oem_data`; без A/B со stock 6.0.1 вывод о «неустранимости» модема преждевременен.
2. **Совместимость 18.1 QMI/LOC с модемной прошивкой Yota (2016).** Архитектурно совместимо (stock тоже использует QMI LOC V02 через `libloc_api_v02`), но версия libqmi/libloc_api_v02 из 18.1 может требовать функций, которых нет в старом модеме. Проверяется только после QMI up; при проблемах — отладка по логам `QMI_LOC`.
3. **Холодный старт/антенна.** Не доказано, что конкретный экземпляр даёт fix даже на stock. Предыдущий 3-минутный тест без fix неполон. Нужен контрольный stock-тест на улице.
4. **Нет SIM/данных, Wi-Fi тоже не работает.** SUPL/A-GPS недоступен; XTRA — только после появления сети и настройки P2.1. Не ждать быстрого TTFF. Для первого fix нужен открытый обзор неба.
5. **`location_mode=0`/нет разрешения.** Приложения не получат координаты даже при рабочем GNSS. Проверять в первую очередь.
6. **Образ на устройстве может отличаться от дерева.** В логах `rmt_storage`/`rfs_access` запускаются, а в product tree их нет; `docs\yota-sensors\REPORT.md` дополнительно фиксирует running boot с сервисами `sensors`/`sensors_dump`, которых нет в текущем `out`, и загрузку QMI сенсорным демоном из `/system/lib` (там, по-видимому, stock QMI) при 18.1 в `/vendor/lib`. Похоже на ручные push/старый образ. Перед выводами — чистая сборка/прошивка или фиксация фактически установленных файлов (SHA-256 + `/proc/<pid>/maps`).
7. **SELinux permissive.** Скрывает отказы; при переходе в enforcing возможны отказы `hal_gnss_default`/`qmuxd`/`loc_launcher` (сокеты, `/data/misc/location`, `/dev/smdcntl0`).
8. **Отсутствие GMS и network provider.** Многие «гугловые» приложения/карты будут неработоспособны по причине отсутствия GMS, а не GPS; это может выглядеть как «GPS не работает». Для приёмочных тестов использовать GPSTest/F-Droid-приложения.
9. **FusedLocation и network provider.** AOSP `fused` есть; `network` нет. Приложения, требующие `NETWORK_PROVIDER`, будут получать ошибку. Декларируемый feature `android.hardware.location.network` может вводить их в заблуждение.
10. **Ошибки прошивки/логов.** `/dev/mdm` и «not implemented» расширения — шум/ограничения, а не причина отказа; можно потратить время впустую.

---

## 9. Факты и гипотезы (сводно)

### 9.1. Проверенные факты

- Stock 6.0.1: legacy `gps.default.so`; GNSS через QMI LOC (`libloc_core` dlopen `libloc_api_v02`), без `/dev/gnss`, без GSS; `gpsone_daemon` в stock не запускается; `loc_launcher` и `qmuxd` запускаются; комбо `com.qualcomm.location` + `persist.loc.nlp_name` задаёт сетевой провайдер.
- `/dev/mdm` — ожидаемо отсутствует; сообщение из `libgps.utils` `loc_get_target()`, не фатально, интерфейс возвращается.
- Текущий A11 product: GNSS service/impl/HAL/VINTF/rc/permissions/libs/`loc_launcher`/`qmuxd` присутствуют; сервис стартует и регистрируется.
- Причина текущего отказа: `qmuxd` не может открыть `/dev/smdcntl0` (SMD/модем), GNSS QMI-клиент не подключается (errno 2), фон — нестабильный модем (`dog.c:1496`) из modem-отчёта.
- В bacon 18.1 нет `qmi_config.xml`; отсутствие этого файла в текущей сборке не является причиной отказа.
- AOSP-провайдер `fused` и PermissionController/Settings Location присутствуют; GMS и `com.qualcomm.location` отсутствуют; сетевой провайдер по умолчанию @null.
- A11 framework читает конфигурацию GNSS из carrier config и `/etc/gps_debug.conf`, а не из `/system/etc/gps.conf`; `XTRA_SERVER_*` для `GpsPsdsDownloader` берутся оттуда. Framework умеет использовать `IGnssXtra` через JNI.
- VINTF 1.0 соответствует HAL; framework перебирает 2.1→2.0→1.1→1.0 (это видно в логах).
- Kernel: QMI/SMD есть, GNSS-драйвера нет, GSS и USB MDM bridge выключены.
- Текущий `rmt_storage` на устройстве — 18.1 (требует UIO `oem_data`, падает с exit 1); stock 6.0.1 `rmt_storage` строки/требования `oem_data` не содержит и использует UIO `rmtfs` (см. §0.1).
- Wi-Fi на A11 не работает (нет prima/wlan0), данных/SIM нет; сетевого интернета для NTP/XTRA сейчас нет.
- QMI/LOC-библиотеки bacon 15.1 и 18.1 (`libqmi*`, `libloc_api_v02`) SHA-256-идентичны; отличаются `libloc_core`/`libloc_eng` и GPS HAL.
- По `docs\yota-sensors\REPORT.md`, устройство загружено не с текущим `out/boot.img`, а в `/system/lib` лежат QMI-библиотеки, которые использует сенсорный демон; это подтверждает риск несоответствия образа и смешения QMI-версий.

### 9.2. Гипотезы (требуют проверки)

1. После стабилизации QMI/модема QMI LOC заработает и `gps.msm8974.so` начнёт получать fix.
2. Набор QMI/LOC-библиотек 18.1 совместим с модемной прошивкой Yota; при несовместимости понадобится подбор библиотек/флага.
3. Железо/антенна/модемная калибровка Yota исправны; отсутствие fix в старом stock-тесте объясняется холодным стартом/условиями.
4. XTRA через `/etc/gps_debug.conf` + Wi-Fi улучшит TTFF; активные URL в `gps.conf` framework не использует.
5. Текущее значение `location_mode` на устройстве неизвестно; в старом дампе — 0. Проверить.
6. `qmi_config.xml` и дополнительные каталоги `gpsone_d/quipc/gsiff` не нужны для 18.1-стека; при необходимости могут быть добавлены как A/B-тест.
7. Замена 18.1 `rmt_storage` на stock 6.0.1 устранит падение на UIO `oem_data` и, возможно, стабилизирует модем/QMI (проверяется логами и `ps`); это самый дешёвый следующий шаг к GPS.

---

## 10. Следующие шаги

1. Передать в modem-задачу, что для GPS критично: открытие `/dev/smdcntl0`, отсутствие `smd_pkt_open` timeout, создание `/dev/socket/qmux_gps/*`. До этого GPS-часть не тестируема. **Первый A/B — stock 6.0.1 `rmt_storage` вместо 18.1** (см. §0.1): если `rmt_storage` перестанет падать на `oem_data`, проверить watchdog/QMI.
2. На следующем окне с устройством (когда разрешено) проверить: `location_mode`, `dumpsys location`, `ps`/сокеты qmux, `qmi_client` в logcat, а также SHA-256 установленных GNSS/QMI-файлов и `/proc/<pid>/maps` (какие `libqmi*`/`libloc*` замаплены). Зафиксировать результат.
3. Провести контрольный stock-тест на улице (если возможно) и A11-тест GPSTest после стабилизации QMI.
4. Если QMI LOC поднялся, но fix нет — собрать `LocSvc`/QMI-логи и данные о спутниках; не менять HAL без этих данных.
5. Решить продуктово: нужны ли network location/Google-приложения (GMS/microG). Для базового GPS не нужны.
6. P2: по желанию — XTRA в `gps_debug.conf`, `qmi_config.xml` только при необходимости, SELinux enforcing.

---

## 11. Артефакты

- `docs\yota-gps\REPORT.md` — этот отчёт.
- `docs\yota-gps\extracted\MANIFEST.md` — список 50 файлов с SHA-256 и источниками.
- `docs\yota-gps\extracted\stock\` — stock GPS HAL/библиотеки/демоны/конфиги/init/SELinux/ramdisk, включая `com.qualcomm.location.xml`, XTRA-сертификаты.
- `docs\yota-gps\extracted\bacon-18.1\` — 18.1 GPS HIDL/GPS HAL/`loc_launcher`/rc/permissions/VINTF/конфиги.
- `docs\yota-gps\extracted\current-a11\` — текущие device-tree конфиги GNSS, fragment, init.qcom.rc.
- `docs\yota-gps\extracted\evidence\product_inventory.txt` — фактический состав продукта.
- `docs\yota-gps\extracted\evidence\gps_binary_evidence.txt` — NEEDED/экспорты/строки бинарников.
- `docs\yota-gps\extracted\evidence\app_location_framework.md` — app-level с ссылками на исходники.
- `docs\yota-gps\extracted\logs\gnss_logcat_excerpt.txt` — выдержка из логов и ps.
- `docs\yota-gps\extracted\evidence\source_snippets.txt` — цитаты исходников (`loc_target.cpp`, `loc.cpp`, `hardware.c`, `Gnss.cpp`, LMS, конфиг провайдеров, FusedLocation manifest).
- `docs\yota-gps\extracted\evidence\stock_location_files_from_image.txt`, `bacon_181_image_location_listing.txt` — листинги образов.
- `docs\yota-gps\extracted\evidence\rmt_storage_uio_finding.md` — сравнение stock vs 18.1 `rmt_storage` (UIO `oem_data`/`rmtfs`) и логи падения.
- `docs\yota-gps\extracted\evidence\predecessor_crosschecks.md` — кросс-проверки: Wi-Fi, 15.1 vs 18.1 QMI, несоответствие образа, git-история.
- `work\yota-gps\` — скрипты сбора доказательств и манифеста.

Смежные отчёты: `docs\yota-modem\REPORT.md` (модем/QMI, P0/P1), `docs\yota-wifi\REPORT.md` (Wi-Fi отсутствует), `docs\yota-sensors\REPORT.md` (несоответствие образа, QMI в `/system/lib`), `docs\yota-apps-port\REPORT.md`.
