# verified-20261219-sensors — версия 2026.12.19.2

Снято с устройства 2026-12-19 после включения сенсоров, MTP+ADB, системных
кнопок, AK8963 и обхода ANR/поворота. Данные в `/data` не стирались. Boot не
менялся: `boot.img` = `known-good/boot/dkgetrandom2.img` (DKernel #9,
SHA-256 `6ea8aabb…`). Это продолжение `verified-20261219` (только ADB).

Версия: **`2026.12.19.2`**; см. [VERSION](../../VERSION),
[CHANGELOG.md](../../CHANGELOG.md). В 4PDA-комплекте эта же версия; addon
`SensorBox-noads-signed.apk` лежит в `addons/`.

## Файлы

| Файл | Размер | SHA-256 | Назначение |
|---|---|---|---|
| `system.img` | 1 156 510 584 | `ae482c5b2d19e0ca0b486ef922dfd760ea3dadb83551a72af4385cda83ed3314` | Android sparse образ system для `fastboot flash system` |
| `system.raw.img` | 1 610 612 736 | `dca016260411ea8e887413edd84f576d0d658f46346e13b925acb05c59f528d2` | сырой дамп `mmcblk0p12` |
| `boot.img` | 11 579 392 | `6ea8aabb790bf74d1b0a00ad15dad397054b6006e54c62ff6050693e3457ac22` | boot (dkgetrandom2), не менялся |
| `packages.xml.fixed` | 559 837 | `40fb4aa38de0cb3cf84b216c553bed9deeaf0e5d4c0a4b0f8650c537ddfc697e` | ремонт `/data/system/packages.xml` |
| `user0.xml.fixed` | 252 | `287cb1e04fe325042178a67fab25017896dce4107e45c50b473631e33cf9cd2e` | ремонт `/data/system/users/0.xml` |
| `../recovery/recovery_twrp_yd201_alpha2.img` | 16 494 592 | `82e9b40188f4c2cbfcd00e0387e874e9af5723c6fe2a173f42562d4dd8ba663d` | TWRP (грузить `fastboot boot`) |

`system.raw.img` — резервная копия; для прошивки использовать `system.img`.
В git бинарники не входят; полный внешний набор — в 4PDA-комплекте.

## Что изменено относительно verified-20261219

1. **Сенсоры 24/24**: mount points `/persist`, `/firmware`, `/misc` в
   system-образе; ADSP/modem загружаются; IRSC helper
   (`/system/bin/irsc_config`, `ALL_SERVICE → AID_NET_RAW`) разблокирует QMI
   при `CONFIG_MSM_IPC_ROUTER_SECURITY=y`; 7 сенсорных feature-permission XML.
2. **AK8963**: восстановлена стоковая `/vendor/lib/libAKM8963.so`
   (AKM8963/AKMD для `sensors.qcom`, в образе отсутствовала); события
   calibrated/uncalibrated идут, Magnetic Sensor показывает живые µT.
   `sensors.qcom`, `sensors.msm8974.so`, `libsensor1.so`, `libsensor_reg.so`,
   `sensor_def_qcomdev.conf` идентичны стоку.
3. **MTP+ADB**: USB HAL 1.0-basic, `android.hardware.usb.accessory`, legacy
   MTP/PTP actions (`4EE1–4EE4`), `/dev/mtp_usb` 0666, `usb_mtp_default.sh`;
   исправлен дубль хранилища в `MtpService` (`MtpService-dedupe.patch`).
4. **Системные кнопки**: `config_showNavigationBar=false` в framework-res;
   в образе — статический RRO `NavBarEnable` (`/system/product/overlay`);
   Back/Home/Recents работают. В исходниках device tree — эквивалентный
   `YotaNavBarOverlay`.
5. **ANR/«перезагрузка»/поворот**: `stop tombstoned` на `boot_completed`
   (иначе неработающий `crash_dump`/`PTRACE_O_TRACECLONE` на ядре 3.4 убивает
   native-сервисы при ANR и перезапускает zygote); остановлены вечные
   crash-циклы `netmgrd`, `vendor.media.omx`, `mediaextractor`,
   `media.swcodec`, `logcat_to_cache`. Принудительный и физический поворот
   проверены — перезагрузки нет.
6. **Sensor Box 6.93**: патченный APK (addon; в git не входит): launcher →
   `AndroidSensorBoxActivity`, без AdMob/WebView и `BaseApplication`,
   detail-активити не падают. Установка:
   `adb uninstall imoblife.androidsensorbox; adb install addons\SensorBox-noads-signed.apk`.

## Проверено

```sh
adb shell 'getprop sys.boot_completed'                                 # 1
adb shell 'getprop init.svc.tombstoned; getprop init.svc.netmgrd'      # stopped / stopped
adb shell 'cmd overlay lookup android android:bool/config_showNavigationBar'  # true
adb shell 'dumpsys window | grep mNavigationBar='                      # NavigationBar0
adb shell 'dumpsys sensorservice | grep Total'                         # Total 24 h/w sensors, 24 running
adb shell 'dumpsys sensorservice | grep -A4 "AK8963 Magnetometer: last"'  # живые µT
adb shell 'dumpsys webviewupdate | grep Multiprocess'                  # false
```

Также проверены: MTP-хранилище в Windows (один «Внутренний общий накопитель»),
кнопки Back/Home/Recents, запуск Sensor Box и открытие Magnetic Sensor
(`X/Y/Z` µT), поворот экрана.

## Ограничения

- **Wi-Fi не работает** (нет WLAN host driver prima/WCNSS userspace/firmware);
  отдельная задача, см. `docs/yota-wifi/REPORT.md`.
- Медиа/OMX не работают (`minijail`/`PR_SET_NO_NEW_PRIVS` на ядре 3.4);
  `netmgrd` остановлен (нет `librmnetctl.so`); камера/телефония/EPD не
  завершены.
- `tombstoned` остановлен → tombstone-дампы не собираются.
- Sensor Box — стороннее приложение; патч для версии 6.93, реклама удалена.
- `packages.xml.fixed`/`user0.xml.fixed` в образ не входят; применять при
  симптомах «30%»/пропавшего режима разработчика.

## Восстановление

```sh
fastboot flash system system.img
# boot не менялся; при необходимости:
fastboot flash boot boot.img
```
TWRP: `fastboot boot recovery_twrp_yd201_alpha2.img`.
Подробности: `device/yota/yotaphone2/usb-adb/{SENSORS.md,SENSORBOX.md,MTP.md}`.
