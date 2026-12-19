# Sensor Box, «перезагрузка» при запуске, системные кнопки и поворот

Дата: 2026-12-19. Устройство: YD201, LineageOS 18.1 (`20261217.110558`),
userdebug/permissive, kernel 3.4 (DKernel #9), ADB.

## Симптомы

1. Запуск **Sensor Box for Android** (`imoblife.androidsensorbox`, 6.93) —
   через несколько секунд телефон показывает заставку/«перезагружается».
   Пользователь успевает увидеть экран Sensor Box с активными сенсорами.
2. Пропали **системные кнопки навигации** (Back/Home/Recents).
3. При **повороте экрана набок** телефон тоже «перезагружался».

## Что реально происходило (логи)

Это **не kernel panic и не полная перезагрузка**: `uptime` и
`sys.boot.reason` не менялись, перезапускался только userspace/framework
(`zygote` + `system_server` + `SurfaceFlinger`, bootanimation ~40–60 с).

Цепочка (лог `rotation/sensorbox`-сессий, время устройства):

1. Запуск Sensor Box: `SplashActivity` ждёт рекламу/WebView и не отвечает.
   ```
   ActivityManager: ANR in imoblife.androidsensorbox (SplashActivity)
   Input dispatching timed out ... Waited 5005ms for FocusEvent(hasFocus=true)
   ActivityManager: dumpStackTraces pids={...} nativepids=[..., audioserver,
       cameraserver, media, netd, surfaceflinger, ...]
   ```
2. `system_server` снимает native-backtrace с нативных сервисов. На ядре 3.4
   `crash_dump32` не может остановить процесс:
   ```
   F/crash_dump32: process didn't stop due to PTRACE_O_TRACECLONE (status = 2943)
   ```
   После этого `audioserver`, `cameraserver`, `media`, `netd` и
   `surfaceflinger` завершаются с `status 1`.
3. У `netd` и `surfaceflinger` в init есть `onrestart restart zygote`:
   ```
   init: Service 'netd' ... exited with status 1
   init: Command 'restart zygote' action=onrestart (<Service 'netd' onrestart>:1)
   init: Service 'surfaceflinger' ... exited with status 1
   init: Command 'restart zygote' action=onrestart (<Service 'surfaceflinger' onrestart>:1)
   ```
   Zygote/system_server перезапускаются → пользователь видит «перезагрузку».

Проверка `debuggerd -b <sleep>`: при запущенном `tombstoned` процесс-цель
**погибает** (`crash_dump failed ... PTRACE_O_TRACECLONE` → `DEAD`); при
остановленном `tombstoned` `debuggerd` просто пишет ошибку, а процесс остаётся
жив (`ALIVE`).

Второй баг: **WebView multiprocess** (`webview_zygote`). Дочерний zygote не
поднимается (`ZygoteProcess: Connection refused`), затем
`system_server` получает NPE `ZygoteProcess.start` и делает
`Force stopping ... start failure`. Из-за этого падал/закрывался и patched
Sensor Box (`SIGSEGV` в `ThreadPoolSingl`, crashpad — падение Chromium/WebView),
и любой app с WebView мог быть принудительно остановлен.

Системные кнопки: в `framework-res` `config_showNavigationBar=false`
(проверено `aapt2 dump resources` и `cmd overlay lookup`), `NavigationBar0`
не создавался. Обычные runtime-RRO на `android` не применялись к
system_server/SystemUI; сработал только **static RRO** в `/product/overlay`.

## Что сделано

### 1. Обход падения native-сервисов при ANR

В `debug_autoreboot.rc` (установлен в `/vendor/etc/init/debug_autoreboot.rc`)
на `sys.boot_completed=1` добавлено:
```
stop tombstoned
stop netmgrd
stop vendor.media.omx
stop mediaextractor
stop media.swcodec
stop logcat_to_cache
```
`tombstoned` остановлен → ANR больше не убивает нативные сервисы и не
перезапускает zygote; вместо «перезагрузки» появляется обычный ANR-диалог.
Цена: **не собираются tombstone-дампы** (на этом ядре `crash_dump` всё равно
не работает). Это осознанный workaround до исправления ptrace/crash_dump.

Остальные четыре сервиса — вечные crash-циклы, создававшие нагрузку:
- `netmgrd`: `CANNOT LINK ... library "librmnetctl.so" not found`;
- `vendor.media.omx` (`android.hardwar`): `libminijail: prctl(PR_SET_NO_NEW_PRIVS):
  Invalid argument` → SIGABRT;
- `mediaextractor`, `media.swcodec`: падают вслед за OMX.
- `logcat_to_cache` больше не стартует в `on boot` (не пишет непрерывно
  logcat на медленный eMMC; сервис оставлен для ручного запуска).

### 2. WebView multiprocess

Выполнено и сохранено в настройках:
```sh
adb shell cmd webviewupdate disable-multiprocess
adb shell dumpsys webviewupdate | grep Multiprocess   # Multiprocess enabled: false
```
После перезагрузки настройка сохраняется (`webview_multiprocess`).

### 3. Sensor Box

Оригинальный APK (`6.93`) сохранён в `usb-adb/SensorBox/SensorBox-original.apk`.
Причина зависания Splash — ожидание рекламы/WebView без GMS/сети.
Установлен патч `usb-adb/SensorBox/SensorBox-noads-signed.apk`:
- launcher-activity перенесена с `SplashActivity` на
  `imoblife.androidsensorbox.AndroidSensorBoxActivity` (Splash больше не
  запускается);
- убран `android:name="…BaseApplication"` (не тянем GMS/ads/WorkManager при
  старте);
- в `util/ui/BaseTrackActivity.onCreate` вырезан блок создания AdMob `AdView`
  и Aibidder `AdxBannerView`/WebView (реклама и есть источник SIGSEGV);
- методы `BaseTrackActivity.a(AdListener)` и `a(adxlib.a)` сделаны no-op:
  detail-активити (`SensorMagnActivity` и др.) вызывают их из `onCreate`;
  без этого был NPE `AdView.loadAd()` на null и приложение выгружалось при
  открытии любого датчика;
- подпись: platform key (установлен как пользовательское приложение).

Проверено: Sensor Box открывается, показывает сетку сенсоров, процесс живёт
(не падает/не закрывается), все 24 сенсора running, системные кнопки видны;
открывается Magnetic Sensor с живыми значениями (см. ниже).
Температура/давление в списке с красным «нет» — таких датчиков в железе нет.

### 3a. Магнитный датчик AK8963 и отсутствующая `libAKM8963.so`

`AK8963 Magnetometer` и `AK8963 Magnetometer Uncalibrated` присутствуют в HAL
(`AKM`, type 2/14), запросы от `SensorMagnActivity` регистрируются, события
идут: `87.55, 9.48, -42.54` µT и т.д. (см. `dumpsys sensorservice`).

При сверке со стоком обнаружено, что в системе **не было
`/vendor/lib/libAKM8963.so`** — библиотеки AKM8963/AKMD, которую стоковый
`sensors.qcom` загружает для магнитной калибровки
(`strings sensors.qcom`: `/vendor/lib/libAKM8963.so`, `Mag cal ... AKM lib`,
`AKMD_*`). В стоковом/Lineage base она есть
(`vendor/lib/libAKM8963.so` из стоковой/Lineage-базы, SHA-256
`95d07df9…`); в текущий образ не попала.

Библиотека восстановлена в `/vendor/lib/libAKM8963.so` (TWRP, label
`vendor_file`), в `device.mk` добавлен `PRODUCT_COPY_FILES` из
`device/yota/yotaphone2/prebuilts/libAKM8963.so`, копия — в
`overlay/` снапшота.

Остальные сенсорные бинарники и конфиг **совпадают со стоком байт-в-байт**:
`sensors.qcom` (`d7f796c3…`), `sensors.msm8974.so` (`ca2deb81…`),
`libsensor1.so`, `libsensor_reg.so`, `sensor_def_qcomdev.conf`.
`sensors.oem.so` отсутствует и в стоке. `sensor_def_qcomdev.conf` содержит
AKM8963 (SMGR cfg + `magnetic-*-axis`).

Проверка магнитного экрана после исправлений: `SensorMagnActivity`
открывается, показывает `X=113, Y=4, Z=-70`, `130 µT`, живой график;
`mCurrentFocus=…magn.SensorMagnActivity`; `logcat -b crash` пуст.

### 4. Системные кнопки навигации

Добавлен static RRO `com.yota.overlay.navbar`:
`device/yota/yotaphone2/overlay/RRO/NavBarEnable/NavBarEnable.apk`
(исходники рядом; `config_showNavigationBar=true`).
Установлен в `/system/system/product/overlay/NavBarEnable/NavBarEnable.apk`
(TWRP). В `device.mk` добавлен `PRODUCT_COPY_FILES` для будущих сборок.
Для текущего устройства применять через TWRP (system смонтирован в
`/system/system`), затем `reboot`.
Проверка:
```sh
adb shell cmd overlay lookup android android:bool/config_showNavigationBar  # true
adb shell dumpsys window | grep -E 'mNavigationBar=|NavigationBar0'
```
Кнопки Back/Home/Recents проверены тапами (`input tap`): Back возвращает из
Clock на launcher, Recents открывает обзор, Home возвращает домой.

### 5. Поворот экрана

После остановки `tombstoned`:
- принудительный поворот (`user_rotation=1`) — framework не перезапускается;
- физический поворот при включённом автоповороте (проверено пользователем
  2026-12-19, `accelerometer_rotation=1`) — экран поворачивается, перезагрузки
  нет. `mRotation` меняется, `uptime` не сбрасывается, ANR/reboot в логе нет.

Если полная перезагрузка при повороте всё же вернётся — это уже другой
сценарий (kernel/ADSP/EPD, не framework): снять `/proc/last_kmsg`
(`su 0 cat /proc/last_kmsg`), `dmesg`, `logcat -b all`, `sys.boot.reason`.

## Ограничения и что осталось

- **Нет tombstone-дампов** (tombstoned остановлен). Для отладки падений
  временно: `su 0 start tombstoned` (помнить, что ANR снова может ронять
  framework).
- **Медиа/OMX не работают** (были сломаны и до этого: minijail/старое ядро);
  сервисы остановлены, чтобы не грузить систему. Видео/камера/аудио-медиа
  требуют отдельного фикса (совместимый OMX/старый minijail).
- **netmgrd остановлен** → мобильные данные через netmgrd не поднимаются;
  нужен `librmnetctl.so` (отдельная задача).
- **Sensor Box пропатчен** (без рекламы/WebView; detail-активити работают);
  оригинал лежит рядом.
- **Магнитный датчик**: восстановлена `libAKM8963.so`; `AK8963` работает,
  calibrated/uncalibrated события идут. Если понадобится калибровка
(компас «крутится»/уходит) — проверить `/data/misc/sensors/akmd_set`
(сейчас его нет; стоковый AKMD создаёт/читает его при калибровке).
- Нагрузка на устройстве остаётся высокой (load average ~24): значительную
  часть даёт `com.yota.epdshell` (чужой EPD-процесс, ~11% CPU в замере) и
  общая медленная eMMC/ядро; это не сенсоры. Если система тормозит —
  смотреть `dumpsys cpuinfo`, `top`, EPD-процессы.
- IRSC-правило `ALL_SERVICE → AID_NET_RAW` по-прежнему даёт permission failure
  для GPS `Loc_hal_worker` — отдельная задача.
- `product/overlay/NavBarEnable` и patched Sensor Box в `system.img` снапшота
  `verified-20261219-sensors` не входят; см. `overlay/` снапшота и
  `POST-SENSORS-FIXES.md`.

## Быстрая проверка

```sh
adb shell 'getprop init.svc.tombstoned; getprop init.svc.netmgrd; getprop init.svc.vendor.media.omx'
# stopped / stopped / stopped
adb shell 'cmd overlay lookup android android:bool/config_showNavigationBar'  # true
adb shell 'dumpsys sensorservice | grep Total'                               # 24 h/w, 24 running
adb shell 'cmd webviewupdate' ; adb shell 'dumpsys webviewupdate | grep Multiprocess' # false
adb shell 'monkey -p imoblife.androidsensorbox -c android.intent.category.LAUNCHER 1'
# через 5–10 с: mCurrentFocus=…AndroidSensorBoxActivity, сетка сенсоров
```

## Логи/скриншоты

Логи и скриншоты проверок хранятся в локальном журнале проекта и в публикацию не входят.
