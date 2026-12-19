# История версий

## Схема версионирования

Публикуемые обновления версионируются по дате с порядковым номером:
**`YYYY.MM.DD.N`** (например, `2026.12.19.2`).

- `VERSION` в корне репозитория — текущая версия;
- git-тег `v<версия>` — точка релиза;
- `known-good/verified-<дата>[-суффикс]/` — метаданные соответствующего
  working-снимка (бинарники в git не входят);
- 4PDA-комплект (`Yota2_LineageOS_18_4PDA`) имеет ту же версию; его
  `README.md` и `SHA256SUMS.txt` обновляются вместе с образом;
- в 4PDA-комплект входят только `boot.img`, `system.img`, TWRP, ремонтные
  XML, скрипты и (опционально) addon-APK; исходники/отчёты — в этом git.

## 2026.12.19.2 — sensors / MTP / nav / AK8963 / SensorBox

Снимок: `verified-20261219-sensors` (system SHA-256 см. `known-good/` и
4PDA `SHA256SUMS.txt`), boot не менялся (`dkgetrandom2`, `6ea8aabb…`).

### Добавлено

- **Сенсоры (24 h/w сенсора)**: system-as-root mount points `/persist`,
  `/firmware`, `/misc`; IRSC helper `irsc_config` (`ALL_SERVICE → AID_NET_RAW`,
  разблокирует QMI при `CONFIG_MSM_IPC_ROUTER_SECURITY=y`); 7 сенсорных
  feature-permission XML; ADSP/modem загружаются, `sensors.qcom` работает.
- **Магнитный датчик AK8963**: восстановлена стоковая
  `/vendor/lib/libAKM8963.so` (AKM8963/AKMD для `sensors.qcom`, в образе её не
  было); события calibrated/uncalibrated идут, Magnetic Sensor показывает
  живые µT. `sensors.qcom`, `sensors.msm8974.so`, `libsensor1.so`,
  `libsensor_reg.so`, `sensor_def_qcomdev.conf` идентичны стоку.
- **MTP+ADB**: USB HAL 1.0-basic, `android.hardware.usb.accessory`, legacy
  MTP/PTP actions (`4EE1–4EE4`), `/dev/mtp_usb`, `usb_mtp_default.sh`;
  дедупликация хранилищ `MtpService` (`MtpService-dedupe.patch`).
- **Системные кнопки**: `config_showNavigationBar=false` в framework-res;
  включено статическим RRO (`YotaNavBarOverlay` в device tree;
  в 4PDA-образе — эквивалентный `NavBarEnable`); Back/Home/Recents работают.
- **Sensor Box**: пропатченный APK (launcher → `AndroidSensorBoxActivity`,
  без AdMob/WebView и `BaseApplication`; detail-активити не падают) — в
  addon к 4PDA-комплекту; см. `device/yota/yotaphone2/usb-adb/SensorBox/README.md`.
- **ANR / «перезагрузка» / поворот**: `stop tombstoned` на `boot_completed`
  (обход неработающего `crash_dump`/`PTRACE_O_TRACECLONE` на ядре 3.4:
  ANR-дамп убивал native-сервисы и перезапускал zygote); остановлены вечные
  crash-циклы `netmgrd`, `vendor.media.omx`, `mediaextractor`,
  `media.swcodec` и `logcat_to_cache`. Принудительный и физический поворот
  проверены — перезагрузки нет.
- Документация: `usb-adb/SENSORS.md`, `usb-adb/SENSORBOX.md`,
  `usb-adb/SensorBox/README.md`, `usb-adb/MTP.md`, обновлён `CONTEXT.md`.

### Ограничения этой версии

- **Wi-Fi не работает** (нет WLAN host driver prima/WCNSS userspace и
  firmaware; отдельная задача — `docs/yota-wifi/REPORT.md`).
- Медиа/OMX не работают (`minijail`/`PR_SET_NO_NEW_PRIVS` на ядре 3.4);
  `netmgrd` остановлен (нет `librmnetctl.so`) — мобильные данные через него
  не поднимаются.
- `tombstoned` остановлен → tombstone-дампы не собираются.
- Камера, телефония, EPD-стек — по статусу `candidate`/не завершены.
- Sensor Box — стороннее приложение, патч для версии 6.93; реклама удалена.

## 2026.12.19.1 — первый рабочий снимок (ADB-only)

Снимок `verified-20261219`: загрузка до Launcher, USB ADB через legacy adbd,
исправленный режим разработчика (`user0.xml`), ремонт `packages.xml`.
MTP/сенсоры/кнопки/AKM в этот снимок не входили.
