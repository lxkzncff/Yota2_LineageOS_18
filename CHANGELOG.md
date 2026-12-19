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

## 2026.12.19.3 — EPD-shell: полноэкранные фреймы, direct boot, спиннер, навигация

Снимок: `verified-20261219-epd`; `boot.img` не менялся (`dkgetrandom2`,
`6ea8aabb…`). Базой послужил проверенный `2026.12.19.2`; system image
пересобран с новыми EPD-компонентами (не только APK).

### Добавлено / изменено

- **YotaEpdShell** (`YotaEpdShellProto`, system app):
  - полноэкранные фреймы 540×960, заставка (screensaver), Sudoku, менеджер
    виджетов/настроек/погоды;
  - **direct boot**: `BootReceiver`/`EpdShellService` с `directBootAware` и
    `LOCKED_BOOT_COMPLETED` — оболочка стартует до лаунчера;
  - загрузочный **спиннер** («бублик») на EPD (loading-кадр ~1.8 с);
  - нижняя панель: **назад / домой (или замок) / зеркало**, свайпы для
    переключения страниц, тач-обработка;
  - mirror-режим через `epd_mirror` (кнопка «зеркало»).
- **Загрузочный спиннер до лаунчера**: `epd-manager` стартует на `on boot` и
  сам рисует вращающийся «бублик» на EPD до первого кадра shell. На этом
  ROM лаунчер стартует раньше app-процесса, поэтому native-спиннер — то, что
  реально видно на EPD в начале загрузки; затем его сменяет loading-кадр
  `YotaEpdShell`.
- **Реакция на датчик положения** (`LSM330D Accelerometer`):
  - OLED сверху и включён → тач EPD **заблокирован**, виджеты работают;
    front touch активен;
  - OLED перевёрнут вниз + **power** → активный экран переключается на EPD:
    OLED гаснет (backlight 0), его тач захватывается/блокируется, тач EPD
    разблокируется (back/home/mirror, свайпы);
  - OLED сверху + power → остаётся/возвращается MAIN, EPD снова заблокирован;
  - `YotaEpdShell` пишет `epd_orientation` (`1` — OLED сверху, `0` — EPD
    сверху) в device-protected storage по акселерометру (порог ±3 м/с²;
    при OLED сверху Z ≈ +10.9). Для стендовой проверки без переворота
    `epd-manager` читает override `/data/local/tmp/epd_orientation` (в образ
    не входит; на устройстве удалён).
- **epd-manager.rc**: `epd-manager` стартует на `on boot` (а не только на
  `boot_completed`); дублирующие определения из `debug_autoreboot.rc` удалены.
- **epd-mirror.rc**: `epd-mirror` снова включён (`late_start`, без `disabled`).
- **debug_autoreboot.rc**: не останавливает `epd-mirror`, не запускает старый
  debug `epdlog`/`bootlog` (он писал в тот же `fb3`), убраны дубли сервисов.
- **system.img** пересобран и прошит; в образ входят новые APK, native
  `epd-manager`/`epd-mirror`, rc и обновлённый `debug_autoreboot.rc`.

### Проверка (на устройстве)

- `epd-manager` и `epd-mirror` — `running`; `epdlog` не запущен.
  `BootReceiver` получает `LOCKED_BOOT_COMPLETED` (`am_proc_start` 00:17:31),
  `EpdShellService` — foreground; `BOOT_COMPLETED` приходит вторым.
  На этом ROM лаунчер стартует раньше (00:16:58), поэтому «бублик» до
  лаунчера рисует native `epd-manager`; кадры загрузки подтверждают
  вращающийся спиннер.
- **OLED сверху / on**: EPD показывает виджеты + back/замок/mirror; тач EPD
  игнорируется, часы обновляются; front touch активен.
- **OLED вниз + power** (стендовая проверка override `0`):
  `power: oled_up=0 active display: EPD`; backlight 0; EPD разблокирован;
  свайп page0→page1, back → page0, mirror → показывает передний экран и
  снимается тапом по нижней панели.
- **OLED сверху + power** (`oled_up=1`): `active display: MAIN`; EPD
  заблокирован, свайпы игнорируются; OLED включается.
- Sensor: `orientation sensor registered=true`, `orientation z=10.88
  oledUp=true`; акселерометр активен в `dumpsys sensorservice` для
  `EpdShellService`.
- Физический переворот при проверке не выполнялся (телефон лежал OLED вверх):
  ветка «OLED вниз» проверена override-файлом, реальный сенсор — на OLED-up.
- Кнопки «назад», «домой», «зеркало», свайпы и mirror проверены; mirror
  показывает передний экран на EPD.
- Остальные проверенные функции `2026.12.19.2` (сенсоры, AK8963, MTP+ADB,
  кнопки Android, обход ANR/поворота) сохранены; ограничения те же
  (Wi-Fi, медиа/OMX, камера, телефония, EPD-стек — в развитии).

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
