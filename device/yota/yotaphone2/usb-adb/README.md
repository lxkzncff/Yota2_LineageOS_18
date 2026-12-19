# YotaPhone 2 (YD201): воспроизводимая настройка USB ADB

Проверено на устройстве 2026-12-19 (LineageOS 18.1, build 20261217.110558,
userdebug, permissive, boot `dkgetrandom2` / DKernel #9). Данные в `/data`
не стирались.

Бинарные файлы (образы, `adbd.legacy` и т. п.) в публичный репозиторий не
входят; здесь остаются инструкции, исходники rc и SHA-256 из внешнего
known-good-набора.

Цель: чтобы следующий человек получил рабочий ADB за один проход и не
повторял тупиковые эксперименты 18–19 декабря.

## 0. Коротко: два пути

**Путь A (быстрый): прошить готовый system и починить `/data/system/packages.xml`.**

1. `fastboot flash system` из
   `known-good/verified-20261219/system.img` (sparse, SHA-256
   `0cac0cfd…`; см. `known-good/verified-20261219/README.md`).
2. В TWRP восстановить `/data/system/packages.xml` из
   `packages.xml.fixed` (п. 1 ниже) — иначе сохранится залипание на 30%.
3. Перезагрузить; проверить п. 5.

**Путь B: накатить только USB-ADB исправления поверх verified-20261218.**
Файлы: `debug_autoreboot.rc`, `usbd.rc` из этой папки и legacy adbd из TWRP
или внешнего архива (SHA-256 `1f15ee7b…`; бинарник в публичный репозиторий
не входит); команды — п. 4. Плюс обязательно `chmod 0666 /dev/android_adb` (уже в rc и в
`rootdir/etc/init.qcom.rc` для будущих сборок).

## 1. Залипание на 30%: битый `/data/system/packages.xml`

Симптом: телефон висит на заставке/30%, `system_server` перезапускается.
Причина: `/data/system/packages.xml` содержит не XML, а текст
`packages.list` (24 КБ). В логе:

```
java.lang.NullPointerException: Attempt to read from field
'int com.android.server.pm.Settings$VersionInfo.sdkVersion' on a null object
  at Settings$RuntimePermissionPersistence.readStateForUserSyncLPr(...)
```

Лечение (TWRP, `adb` recovery):

```sh
adb shell mount /system
adb push packages.xml.fixed /cache/packages.xml.fixed
adb shell "cp /data/system/packages.xml /cache/packages.xml.corrupt"
adb shell "cp /cache/packages.xml.fixed /data/system/packages.xml"
adb shell "chown 1000:1032 /data/system/packages.xml"
adb shell "chmod 640 /data/system/packages.xml"
adb shell "chcon u:object_r:system_data_file:s0 /data/system/packages.xml"
adb shell sync
```

`packages.xml.fixed` лежит во внешнем наборе:
`known-good/verified-20261219/packages.xml.fixed`
(SHA-256 `40fb4aa3…`). Верная метка для `packages.xml` —
`system_data_file`; метка `packages_list_file` относится только к
`packages.list`. После ремонта `system_server` больше не падает; первый скан
пакетов идёт ~90–110 с — это нормально.

Попутно: `packages-stopped.xml` тоже может оказаться текстом
`packages.list`; PackageManager сам его удаляет/мигрирует.
`users/0/package-restrictions.xml` должен быть валидным XML.

## 2. Почему не работал USB ADB

В рабочем логе 17.12 есть kernel-строка `adb_open` и audit-запись:

```
avc: denied { read write } for comm="adbd" name="android_adb" ...
```

То есть adbd работал через **legacy f_adb** (`/dev/android_adb`), и хост
доходил до `high-speed config #1` / `CONFIGURED`.

В сборке 17.12 стоял APEX-adbd `/apex/com.android.adbd/bin/adbd`
(SHA-256 `0d17e38d…`). В нём **нет** строки `/dev/android_adb` — он умеет
только `/dev/usb-ffs/adb`. Поэтому нужен legacy-adbd
`1f15ee7bf58762df…` (TWRP).

Два подводных камня:

1. **bind-mount не работает.** Строка
   `mount bind /system/bin/adbd /apex/com.android.adbd/bin/adbd` из старого
   rc падает с `No such device` (и `avc denied mounton`). Нужно подменять
   сам файл в APEX:
   `cat /system/system/bin/adbd > /system/system/apex/com.android.adbd/bin/adbd`.
2. **Права на `/dev/android_adb`.** Legacy-adbd работает как
   `uid=2000(shell)`, а узел создаётся `0600 root:root` (стоковое правило
   `/dev/android_adb 0660 adb adb` в этой системе не применяется). Без
   `chmod 0666 /dev/android_adb` adbd не открывает узел: в
   `/proc/<adbd>/fd` нет `/dev/android_adb`, USB-поток спит, хост получает
   `Configuration Descriptor Request Failed`. `chmod` делается в early-boot и
   `on boot` до старта adbd.

Сокет adbd оставляем штатным: `seqpacket` в `init.usb.rc` и APEX init.rc.
С `stream` USB ADB тоже поднимался, но `AdbDebuggingManager` получал
`Protocol wrong type for socket`; с `seqpacket` — только benign
`Connection refused` (см. п. 7).

`usbd.rc` переводится в `disabled`: legacy `android_usb` не требует USB HAL,
а без HIDL-сервиса `usbd` всё равно падает.

## 3. Что меняется на устройстве

- `/system/bin/adbd` = legacy TWRP adbd `1f15ee7bf58762df…`;
- `/system/apex/com.android.adbd/bin/adbd` = тот же legacy adbd (APEX
  `0d17e38d…` заменён);
- `/vendor/etc/init/debug_autoreboot.rc` = `debug_autoreboot.rc` из этой
  папки (SHA-256 `322e0d7c…`): USB-порядок 17.12 + `chmod 0666
  /dev/android_adb`, без тестовых watchdog/диагностики;
- `/system/etc/init/usbd.rc` = `usbd.rc` из этой папки (`disabled`,
  SHA-256 `76134a57…`);
- `/system/etc/init/hw/init.usb.rc` и APEX `etc/init.rc` остаются стоковыми
  (`e7ed90ce…` и `8c4616cf…`, `seqpacket`);
- в исходниках: `rootdir/etc/init.qcom.rc` содержит
  `on early-boot chmod 0666 /dev/android_adb` для будущих сборок.

## 4. Установка (TWRP)

TWRP на телефоне **не** лежит в recovery-разделе как alpha2; грузить так:

```sh
fastboot boot known-good/recovery/recovery_twrp_yd201_alpha2.img
```

(из Android — `adb reboot bootloader`; `fastboot reboot recovery` не
использовать). В TWRP:

```sh
adb shell mount /system
adb shell "cat /system/system/bin/adbd > /system/system/apex/com.android.adbd/bin/adbd"
adb push device/yota/yotaphone2/usb-adb/debug_autoreboot.rc /system/system/vendor/etc/init/debug_autoreboot.rc
adb push device/yota/yotaphone2/usb-adb/usbd.rc /system/system/etc/init/usbd.rc
adb shell chmod 644 /system/system/vendor/etc/init/debug_autoreboot.rc /system/system/etc/init/usbd.rc
adb shell chmod 755 /system/system/apex/com.android.adbd/bin/adbd
adb shell "chown 0:2000 /system/system/apex/com.android.adbd/bin/adbd"
adb shell "chcon u:object_r:adbd_exec:s0 /system/system/apex/com.android.adbd/bin/adbd"
adb shell "chcon u:object_r:vendor_configs_file:s0 /system/system/vendor/etc/init/debug_autoreboot.rc"
adb shell sync
```

Проверить хеши перед перезагрузкой:

```sh
adb shell sha256sum /system/system/apex/com.android.adbd/bin/adbd
# 1f15ee7bf58762dfc31bbab935a64726f23e8081f5dbd11a8bb7c5111c3d53c4
```

Если `/system/bin/adbd` ещё не legacy (в verified-20261218 уже legacy), его
также можно перезаписать legacy adbd из TWRP/внешнего архива
(SHA-256 `1f15ee7bf58762dfc31bbab935a64726f23e8081f5dbd11a8bb7c5111c3d53c4`).

## 5. Проверка

```sh
adb devices -l
# <serial>  device
adb shell getprop sys.boot_completed          # 1
adb shell getprop sys.usb.state               # adb
adb shell cat /sys/class/android_usb/android0/state   # CONFIGURED
adb shell cat /sys/class/android_usb/android0/idProduct  # 4ee7
adb shell "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'"
```

В Windows: `Android Composite ADB Interface`,
`USB\VID_18D1&PID_4EE7\<serial>`. Полезно проверить
`adb kill-server && adb start-server && adb devices` и `adb push/pull`.

Ожидаемый USB-таймлайн в логе (TWRP `logcat` или `adb logcat`):
`enable_store: already disabled` → `dwc3-gadget is already bound` →
`starting service 'adbd'` → `adb_open` → `USB_STATE=CONNECTED` →
`high-speed config #1` → `USB_STATE=CONFIGURED`. `adb_open` — ключевой маркер:
если его нет, legacy-adbd не открыл `/dev/android_adb` (проверять права/файл
APEX).

## 6. Грабли: что не надо повторять

Проверено и **не является** причиной:

- **Порт/кабель/другой ПК.** На `Port_#0003` (том же, что 17.12) было то же
  `Configuration Descriptor Request Failed`. TWRP/fastboot на этом порту
  работают, потому что используют другой гаджет (FunctionFS, `18D1:D001` /
  fastboot `D00D`). Порт ни при чём.
- **idProduct `d002` → `4EE7`, iManufacturer/iProduct/iSerial, ранние/поздние
  строки, `soft_connect`, задержки 0.4 с, порядок `enable 0/1`.** Всё это
  проверено; host-ошибка сохранялась, пока не был исправлен adbd/узел.
- **`mount bind` legacy adbd поверх APEX.** Падает с `No such device`;
  заменять файл в APEX.
- **APEX-adbd `0d17e38d…`.** Не поддерживает `/dev/android_adb`; USB поднять
  нельзя, пока он запущен.
- **Сокет `stream`.** Ломает `AdbDebuggingManager` (`Protocol wrong type`);
  оставлять `seqpacket`.
- **MTP/ADB-композиции и `usb-ffs`.** Причина была не в композиции; без
  legacy-adbd и прав они не помогут.
- **`usbd`/USB HAL.** Для legacy `android_usb` не нужен; отключён.
- **Проверка «adbd running» без `adb_open`.** Процесс может быть запущен, но
  не открыть `/dev/android_adb` (именно это и было).
- **`/dev/android_adb` 0600 root.** Legacy-adbd — uid shell; без chmod
  открыть не может.

## 7. Известный остаток

`AdbDebuggingManager` раз в ~2 с пишет `Connection refused` на локальный
`/dev/socket/adbd`: legacy-adbd не обслуживает seqpacket-сокет Android 11 (он
рассчитан на USB-транспорт и старый stream-сокет). На USB ADB это не влияет,
поскольку `ro.adb.secure=0`: `adb devices/shell/push/pull/reboot` работают.
В логе 17.12 этих сообщений нет — там была база 15.12. Убрать остаток можно
только adbd, который одновременно умеет legacy `/dev/android_adb` и
seqpacket-сокет (патч/сборка adbd и APEX) — отдельная задача.

## 8. Снапшот и логи

- Рабочий снапшот: `known-good/verified-20261219/` —
  `system.img` (sparse `0cac0cfd…`), `system.raw.img` (`02c39d70…`),
  `boot.img` (`6ea8aabb…`), `packages.xml.fixed` (`40fb4aa3…`),
  `README.md`/`CHECKSUMS.sha256`.
- Логи и рабочая конфигурация T1–T9 — в локальном рабочем архиве проекта
  (в публикацию не входят).
- Исходники/история: коммиты `yota-29` (`3ba27b8`), `yota-30` (`5a66e0b`);
  рабочий журнал проекта.

## 9. Если ADB пропал

1. `adb reboot bootloader` (если ADB ещё жив) либо кнопками в fastboot.
2. `fastboot boot recovery_twrp_...img`.
3. Сверить хеши legacy adbd в APEX и `debug_autoreboot.rc`, наличие
   `chmod 0666 /dev/android_adb`; проверить `/dev/android_adb` в TWRP
   (`ls -lZ`), `env`/`logcat` из п. 5.
4. Вернуть `debug_autoreboot.rc` из этой папки, перезагрузить.

## 10. MTP (следующий шаг)

Текущий статус и план — в [MTP.md](MTP.md). Кратко: kernel legacy MTP
(`f_mtp`, `/dev/mtp_usb`) и legacy-фолбэк `MtpServer` (`MtpDevHandle`) уже
есть, но в системе нет USB HAL/`UsbService` (`IUsbManager`), а в
`init.usb.rc` нет legacy MTP/PTP-действий. План A: собрать/установить
`android.hardware.usb@1.0-service.basic`, добавить legacy `mtp,adb`
(PID `4EE2`) и права на `/dev/mtp_usb`, проверить MTP+ADB; откат —
`verified-20261219`.

## 11. Если не включается режим разработчика

Проверено 2026-12-19: `/data/system/users/0.xml` был подменён XML обоев
(`<wp ...>`), из-за чего `UserManager` видел пользователя 0 как
`UserInfo{0:null:0}` с `Flags: 0` (не админ). `SettingsActivity` при этом
отключает пункт «Для разработчиков», и меню не открывается/пустое.
Исправляется восстановлением `0.xml` (флаги `3091` = `PRIMARY|ADMIN|
INITIALIZED|FULL|SYSTEM`, тип `android.os.usertype.full.SYSTEM`); обои лежат
в `0/wallpaper_info.xml` и не теряются. Подробности и команды —
[USER0-DEVELOPER-OPTIONS.md](USER0-DEVELOPER-OPTIONS.md).
