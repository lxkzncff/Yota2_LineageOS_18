# Сенсоры YotaPhone 2 (YD201): рабочий стек на LineageOS 18.1

Дата: 2026-12-19. **Все 24 h/w сенсора инициализируются**, `dumpsys sensorservice`
показывает 24/24 running и реальные события (акселерометр и др.); `pm list
features` содержит 7 sensor-фич, как в стоковом overlay. Снапшот:
`known-good/verified-20261219-sensors`. Предыдущее исследование —
`docs/yota-sensors/REPORT.md` (там зафиксированы H1/H2 и почему одного HAL
недостаточно).

## Итог

```
$ adb shell 'dumpsys sensorservice | head -6'
Total 24 h/w sensors, 24 running 0 disabled clients:
  0x00 LSM330D Accelerometer      (android.sensor.accelerometer)
  0x01 LTR55X ALSPRX              (android.sensor.light)
  0x02 LSM330D_Gyro Gyroscope     (android.sensor.gyroscope)
  0x08 LSM330D_Gyro Uncalibrated  (android.sensor.gyroscope_uncalibrated)
  0x0a AK8963 Magnetometer        (android.sensor.magnetic_field)
  0x0b AK8963 Magnetometer Uncal. (android.sensor.magnetic_field_uncalibrated)
  0x1d Gravity / 0x1e Linear Accel / 0x24 Rotation Vector ...
  0x30 LTR55X ALSPRX              (android.sensor.proximity)
  0x31 Orientation / 0x32 Game Rotation / 0x35 GeoMagnetic Rotation
  0x2b Step Detector / 0x2c Step Counter / 0x2a Pedometer / ...
  + виртуальные AOSP-сенсоры
```

`wait_for_irsc_completion` в dmesg — 0; `/dev/socket/sensor_ctl_socket` есть;
`/firmware` и `/persist` примонтированы; ADSP `subsys0/state=ONLINE`.

## Три причины, почему сенсоры не работали

### 1. В system-as-root не было mount points `/persist` и `/firmware`

`fstab.qcom` монтирует:

- `/dev/block/platform/msm_sdcc.1/by-name/persist` → `/persist` (ext4);
- `/dev/block/platform/msm_sdcc.1/by-name/modem` → `/firmware` (vfat).

В system-as-root эти каталоги должны существовать в корне образа. Их не было,
поэтому монтирование молча не происходило (в TWRP разделы видны, в Android —
нет):

- без `/persist`: `sensors.qcom` не видит `/persist/sns.reg` и
  `/persist/sensors/sensors_settings` (в них registry и настройки сенсоров);
- без `/firmware`: ядро не находит `/firmware/image/mba.mdt`, `modem.mdt`,
  `adsp.mdt` → падают modem (`pil-q6v5-mss: mba: Failed to locate mba.mdt`,
  `msm_ipc_load_default_node: Failed to load modem`) и ADSP.

Исправлено: в корне system-образа созданы каталоги `/persist`, `/firmware`,
`/misc` (в TWRP: `/system/persist`, `/system/firmware`, `/system/misc`).
После этого при загрузке:

```
/dev/block/mmcblk0p14 on /persist type ext4 (rw,...)
/dev/block/mmcblk0p1 on /firmware type vfat (ro,...)
pil-q6v5-lpass ... adsp: loading from 0x05a00000 to 0x06e00000
pil-q6v5-lpass ... adsp: Brought out of reset
adsp-loader ... Q6/ADSP image is loaded
apr_tal:Q6 Is Up
pil-q6v5-mss ... modem: Brought out of reset
apr_tal:Modem Is Up
/sys/bus/platform/devices/fe200000.qcom,lpass/subsys0/state = ONLINE
```

Для будущих сборок в `device.mk` добавлены placeholder-файлы
`rootdir/mountpoints/{persist,firmware,misc}/.keep`, копируемые в
`$(TARGET_COPY_OUT_ROOT)/<name>/.keep` (каталоги создаются в образе; при
монтировании `.keep` скрывается).

### 2. `CONFIG_MSM_IPC_ROUTER_SECURITY=y` блокировал весь QMI

В DKernel #9 включён IPC Router Security. В `ipc_socket.c` для клиентского
порта (`CLIENT_PORT`) перед отправкой вызывается
`wait_for_irsc_completion()`; она **бесконечно** ждёт `irsc_completion`, пока
userspace не сконфигурирует правила и не закроет IRSC-порт
(`ipc_router.c: IRSC_PORT` → `signal_irsc_completion()`). В стоке это делал
security-скрипт; в нашем Android 11 userspace такого демона нет. Следствие:

```
wait_for_irsc_completion: waiting for IPC Security Conf.   (каждые 30 с)
msm_ipc_router_send_control_msg: xprt_info not initialized
```

QMI-клиенты (`sensors.qcom`, `qmuxd`) не могли отправить ни одного сообщения:
`sensors.qcom` не создавал `/dev/socket/sensor_ctl_socket`, HAL получал
`ENOENT` (`sensor1 open failed!`), реестр сенсоров оставался пустым —
`No Sensors on the device`. Пересборка HAL/замена на bacon-библиотеки это не
лечат (подробно в `docs/yota-sensors/REPORT.md`).

Исправлено без пересборки ядра: `/system/bin/irsc_config` — минимальный
статический ARM-бинарник (raw syscalls, без libc), который:

1. открывает `socket(AF_MSM_IPC=27, SOCK_DGRAM, 0)`;
2. вызывает `ioctl(fd, IPC_ROUTER_IOCTL_CONFIG_SEC_RULES)` с правилом
   `ALL_SERVICE(0xffffffff) → AID_NET_RAW(3004)`;
3. закрывает сокет → ядро вызывает `signal_irsc_completion()`, все ожидающие
   клиентские порты разблокируются.

Запуск: `exec_start irsc_config` в `on early-boot` после
`write /sys/kernel/boot_adsp/boot 1` (ADSP уже загружен) и до `start sensors`.
После этого `wait_for_irsc_completion` в dmesg = 0, `sensors.qcom` создаёт
`/dev/socket/sensor_ctl_socket`, HAL открывает `sensor1`, QMI/SNS работает.

Исходник — `usb-adb/irsc_config.c`, бинарник — `usb-adb/irsc_config`
(собран `arm-linux-androideabi-gcc -nostdlib -static -ffreestanding ...`,
устанавливается prebuilt-модулем из `usb-adb/Android.mk` в `/system/bin/`).
`device.mk`: `PRODUCT_PACKAGES += irsc_config`; `rootdir/etc/init.qcom.rc`
содержит сервис и `exec_start`.

Замечание: правило `ALL_SERVICE → AID_NET_RAW` пропускает root/net_raw
(сенсоры, `qmuxd`, `netmgrd` — root), но не пропускает, например,
`Loc_hal_worker` (gps), поэтому QMI от него может получать `permission
failure`. До helper'а QMI не работал вообще; при необходимости для location
можно добавить отдельное правило (service_id → AID_GPS) — это отдельная
задача. Для сенсоров правило достаточное.

### 3. Не хватало sensor feature permissions

В `/system/etc/permissions` не было файлов `android.hardware.sensor.*.xml`;
`pm list features` показывал только accelerometer/compass (из
`handheld_core_hardware.xml`). Добавлены 7 стоковых XML из
`docs/yota-rebuild/extracted/overlay/etc/permissions`:

- accelerometer, compass, gyroscope, light, proximity, stepcounter,
  stepdetector.

Теперь `pm list features | grep -i sensor` показывает все 7. Файлы лежат в
`configs/permissions/` и копируются в `$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/`.

## Проверка

```sh
adb shell 'mount | grep -E "firmware|persist"'
adb shell 'cat /sys/bus/platform/devices/fe200000.qcom,lpass/subsys0/state'  # ONLINE
adb shell 'dmesg | grep -c wait_for_irsc_completion'                         # 0
adb shell 'ls -l /dev/socket | grep sensor'                                  # sensor_ctl_socket
adb shell 'dumpsys sensorservice | grep -E "Total|LSM330D|AK8963|LTR55X|Step|Orientation"'
adb shell 'pm list features | grep -i sensor'
```

На устройстве наблюдались живые события акселерометра (LSM330D, ~9.8–11 м/с²
по Z), список 24/24 running.

## Что установлено на устройстве

- `/persist`, `/firmware`, `/misc` — каталоги в корне system-образа;
- `/system/bin/irsc_config` (SHA-256
  `35261c9d25af123e7a6de6e8e09f2b526a9cd9e6f529d813f83bf406dcaf3a27`);
- `/vendor/etc/init/debug_autoreboot.rc` — production MTP+ADB+IRSC overlay
  (SHA-256 `aef375e0dcc1d2e102570a0f82ef8b25c195d46bfb8a14aeca0921a2bd9abc03`);
- `/system/etc/permissions/android.hardware.sensor.*.xml` — 7 файлов;
- уже установленные ранее: `sensors.qcom`, `libsensor1.so`, `libsensor_reg.so`,
  `sensors.msm8974.so`, `android.hardware.sensors@1.0-impl.so`,
  `android.hardware.sensors@1.0-service` (HIDL 1.0), `sensor_def_qcomdev.conf`,
  `libmtp` — в образ входят; в `device.mk` сенсорный бинарный стек пока не
  добавлен (он из старого/ручного boot-образа), при полной пересборке его надо
  сохранить/добавить отдельно (см. `docs/yota-sensors/REPORT.md`, п. 8).

## Снапшот

`known-good/verified-20261219-sensors/`:

- `system.img` / `system.raw.img` — system с сенсорами, MTP-фиксом, USB HAL,
  mount points и IRSC-helper;
- `overlay/` — копии `irsc_config`, `irsc_config.c`, `debug_autoreboot.rc`,
  `MtpService.apk`, `MtpService-dedupe.patch`, sensor XML, USB HAL, feature;
- `CHECKSUMS.sha256`, README.

## Грабли/замечания

- Без `/firmware` ADSP не загрузится (ядро пробует загрузить его в
  `msm_ipc_router_smd_remote_probe` до монтирования `/firmware`; поэтому в
  early-boot отдельно пишется `/sys/kernel/boot_adsp/boot 1` — `adsp-loader`
  грузит ADSP уже после монтирования `/firmware`).
- Без `/persist` не будет `sns.reg`/`sensors_settings`; сенсоры могут не
  зарегистрироваться даже при работающем ADSP.
- `wait_for_irsc_completion` без helper'а вешает **все** QMI-клиенты; это не
  лечится перезапуском `sensors.qcom`.
- `sensors.oem.so` отсутствует и в стоковом образе (в извлечённом stock
  6.0.1 только `sensors.msm8974.so`); HAL пишет `OEMAddSensors: The OEM_module
  is NULL!`, но все 24 QTI-сенсора работают.
- При включённом `CONFIG_MSM_IPC_ROUTER_SECURITY` helper обязателен; при
  пересборке ядра без этой опции его можно убрать (ioctl вернёт ошибку,
  сервис завершится, ничего не сломав).

## Sensor Box, «перезагрузка» при запуске и системные кнопки

ANR в Sensor Box / поворот экрана / пропавшие кнопки Back/Home/Recents
разобраны в **[SENSORBOX.md](SENSORBOX.md)** (кратко: `crash_dump` на ядре
3.4 убивает native-сервисы при ANR → zygote перезапускается; обход —
`stop tombstoned` в `debug_autoreboot.rc`; кнопки — static RRO
`overlay/RRO/NavBarEnable`).

**Магнитный датчик AK8963**: в системе отсутствовала стоковая
`/vendor/lib/libAKM8963.so` (AKM8963/AKMD, нужна `sensors.qcom` для магнитной
калибровки) — восстановлена, добавлена в `device.mk`/`prebuilts/`.
`sensors.qcom`, `sensors.msm8974.so`, `libsensor1.so`, `libsensor_reg.so` и
`sensor_def_qcomdev.conf` идентичны стоку. События AK8963 идут, экран
Magnetic Sensor в патченном Sensor Box показывает живые значения; подробности
— в `SENSORBOX.md`.
