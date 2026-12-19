# verified-20261219 — рабочая система с загрузкой и USB ADB

Снято с устройства 2026-12-19 после восстановления загрузки и USB ADB.
Данные в `/data` не стирались. Boot не менялся: `boot.img` =
`known-good/boot/dkgetrandom2.img` (DKernel #9, SHA-256 `6ea8aabb…`).

## Файлы

| Файл | Размер | SHA-256 | Назначение |
|---|---|---|---|
| `system.img` | 1 156 469 888 | `0cac0cfd153f3ebea0912cf727ed7d7ea5342db6a9438947f845eb982433c5b1` | Android sparse образ system для `fastboot flash system` |
| `system.raw.img` | 1 610 612 736 | `02c39d707a120f43f9f4beec6c9270aedb58432c7e64424a11545c5c4e6e3137` | сырой дамп `mmcblk0p12`, из него собран `system.img` (round-trip `simg2img` совпал) |
| `boot.img` | 11 579 392 | `6ea8aabb790bf74d1b0a00ad15dad397054b6006e54c62ff6050693e3457ac22` | boot (dkgetrandom2), не менялся |
| `packages.xml.fixed` | 559 837 | `40fb4aa38de0cb3cf84b216c553bed9deeaf0e5d4c0a4b0f8650c537ddfc697e` | валидный XML для ремонта `/data/system/packages.xml` |
| `user0.xml.fixed` | 252 | `287cb1e04fe325042178a67fab25017896dce4107e45c50b473631e33cf9cd2e` | валидный `/data/system/users/0.xml` (возвращает пользователю 0 права администратора и режим разработчика) |
| `../recovery/recovery_twrp_yd201_alpha2.img` | 16 118 600 | `82e9b40188f4c2cbfcd00e0387e874e9af5723c6fe2a173f42562d4dd8ba663d` | TWRP (грузить `fastboot boot`) |

`system.raw.img` — резервная копия на случай пересборки sparse; для прошивки
использовать `system.img`.

## Что изменено относительно verified-20261218

1. `/data/system/packages.xml` восстановлен из `packages.xml.fixed` (устранён
   цикл падений `system_server` и залипание на 30%).
2. Legacy adbd (`1f15ee7bf58762df…`, TWRP) установлен в `/system/bin/adbd` и
   `/system/apex/com.android.adbd/bin/adbd`; APEX-adbd `0d17e38d…` не
   поддерживает `/dev/android_adb`.
3. `chmod 0666 /dev/android_adb` в early-boot/on boot (legacy adbd работает как
   uid shell, узел создаётся `0600 root:root`); для будущих сборок добавлено в
   `device/yota/yotaphone2/rootdir/etc/init.qcom.rc`.
4. `debug_autoreboot.rc` (SHA-256 `322e0d7c…`) — рабочий USB-порядок 17.12,
   `chmod /dev/android_adb`, без тестового watchdog/диагностики.
5. `usbd.rc` — `disabled` (SHA-256 `76134a57…`).
6. `init.usb.rc` (`e7ed90ce…`) и APEX `etc/init.rc` (`8c4616cf…`) — стоковые,
   `seqpacket`; смена на `stream` не нужна.
7. `/data/system/users/0.xml` восстановлен из `user0.xml.fixed` (вместо XML
   обоев): пользователь 0 снова `ADMIN|FULL|INITIALIZED|PRIMARY|SYSTEM`,
   поэтому включается режим разработчика. Обои не тронуты
   (`0/wallpaper_info.xml`); подробности —
   `device/yota/yotaphone2/usb-adb/USER0-DEVELOPER-OPTIONS.md`.

## Проверено

- `sys.boot_completed=1`, Launcher в фокусе.
- `adb devices`: `<serial> device`; Windows:
  `Android Composite ADB Interface`, `USB\VID_18D1&PID_4EE7\<serial>`.
- `/sys/class/android_usb/android0/state=CONFIGURED`, `idProduct=4ee7`.
- Тестовые скрипты (`boot_watchdog.sh`, `adbd_debug.sh`, `usb_dump.sh`) из
  `/system/bin` удалены; production-rc их не использует.

Остаточное: `AdbDebuggingManager` пишет `Connection refused` на локальный
`/dev/socket/adbd` (legacy-adbd не обслуживает seqpacket-сокет Android 11).
USB ADB работает при `ro.adb.secure=0`; в логе 17.12 этих сообщений нет из-за
отличий базы 15.12.

## Восстановление

Только system (данные не стираются):

```sh
fastboot flash system system.img
fastboot boot recovery_twrp_yd201_alpha2.img
```

Если после загрузки снова 30% — восстановить `/data/system/packages.xml`
из `packages.xml.fixed` (команды в
`device/yota/yotaphone2/usb-adb/README.md`, п.1; владелец `1000:1032`,
права `640`, метка `u:object_r:system_data_file:s0`).

Если не включается режим разработчика — восстановить
`/data/system/users/0.xml` из `user0.xml.fixed` (TWRP; владелец
`1000:1000`, права `600`, метка `u:object_r:system_data_file:s0`; подробности
— `device/yota/yotaphone2/usb-adb/USER0-DEVELOPER-OPTIONS.md`).

Исходники/инструкция: коммит `yota-29` (`3ba27b8`),
`device/yota/yotaphone2/usb-adb/`. Логи T1–T9 и рабочие копии — в локальном
рабочем архиве проекта (в публикацию не входят).
