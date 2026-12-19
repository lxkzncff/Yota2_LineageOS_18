# YotaPhone 2 (YD201) — known-good artifacts / метаданные

> **В этом git-репозитории бинарных артефактов нет.**
> Здесь лежат только описание, манифест, SHA-256, скрипт проверки и
> `metadata.json`. Образы, APK, `su`, `rmt_storage`, EPD-бинарники и
> `quarantine/` хранятся **вне git** — в локальном архиве автора. Не добавляйте
> их в репозиторий: GitHub отклоняет файлы больше 100 МБ, а карантин и
> бинарники вообще не предназначены для публикации.

Назначение полного локального набора: хранить только артефакты с явным
статусом, чтобы не брать случайные файлы из `flash/`.
Правило: **перед прошивкой сверять SHA-256**; `quarantine/` не использовать без
отдельного разбора.

Состояние на 2026-12-19: текущая версия — `2026.12.19.3`
(`verified-20261219-epd`). Загрузка до Launcher, 24 сенсора (включая
AK8963 + `libAKM8963.so`), MTP+ADB, системные кнопки Android, патченный
Sensor Box и новая EPD-оболочка (direct boot, загрузочный спиннер,
back/home/mirror, свайпы, зеркало) проверены на устройстве. Wi-Fi,
медиа/OMX, камера, телефония и EPD-стек в целом требуют отдельной работы.
Это не готовый ROM.

## Структура полного внешнего набора

Статусы — см. [MANIFEST.md](MANIFEST.md) и [../STATUS.md](../STATUS.md).

- `boot/dkgetrandom2.img` — **verified**: рабочий boot с QCDT/DTB; используется
  в системе `verified-20261219`.
- `verified-20261219/` — **verified**: `system.img`/`system.raw.img`, `boot.img`,
  `packages.xml.fixed`, `user0.xml.fixed`; рабочая система с USB ADB и
  исправленным режимом разработчика. См.
  [verified-20261219/README.md](verified-20261219/README.md).
- `verified-20261219-sensors/` — **verified**, версия `2026.12.19.2`:
  `system.img`/`system.raw.img`, `boot.img`, `packages.xml.fixed`,
  `user0.xml.fixed`, `overlay/` (метаданные/копии конфигов, без APK/`.so`).
  Сенсоры 24/24, AK8963/`libAKM8963.so`, MTP+ADB, кнопки, ANR/rotation-обход.
  См. [verified-20261219-sensors/README.md](verified-20261219-sensors/README.md).
- `verified-20261219-epd/` — **verified**, версия `2026.12.19.3`:
  `system.img`/`system.raw.img`, `boot.img`, `packages.xml.fixed`,
  `user0.xml.fixed`. Всё из `2026.12.19.2` + новая EPD-оболочка
  (`YotaEpdShell`, direct boot, спиннер, back/home/mirror, свайпы, mirror),
  `epd-manager` на `on boot`, включённый `epd-mirror`. См.
  [verified-20261219-epd/README.md](verified-20261219-epd/README.md).
- `system/18.1-work-system.img` — **candidate (bacon, не для восстановления)**:
  это образ OnePlus One (bacon), а не Yota; не использовать как основу для
  восстановления. См. [docs/yota-recovery/REPORT.md](../docs/yota-recovery/REPORT.md).
- `recovery/recovery_twrp_yd201_alpha2.img` — **verified**: TWRP, используется
  для ремонта.
- `modem/rmt_storage.stock` — **verified**: стоковый 6.0.1 `rmt_storage`;
  подтверждено: модем/QMI перестали циклически падать.
- `root/su` — **verified (только отладка)**: собранный Lineage `su`; только для
  отладки, `su 0 ...`; в релиз не добавлять.
- `epd/epd-manager` — **candidate**: root-менеджер EPD.
- `epd/YotaEpdShellProto.apk` — **candidate**: EPD-оболочка с active-only
  location pin; EPD-проверка пройдена, на OLED ещё не подтверждено.
- `systemui-stock/` — **candidate**: штатный SystemUI, извлечён из
  `flash/system.img` (для отката).
- `systemui-active/` — **candidate**: SystemUI с active-only location pin;
  требует проверки на OLED.
- `quarantine/` — заведомо проблемные/непроверенные файлы (во внешнем архиве,
  в git **не входит**):
  - `incomplete-flash-system.img` / `flash-system.img` — урезанный vendor
    (только часть HAL); не использовать;
  - `bad-systemui/` — APK/odex/vdex с несовпадением (приводило к незавершённой
    загрузке).

## Как проверить

Из корня репозитория (PowerShell):

```powershell
# Проверить все присутствующие артефакты; отсутствующие помечаются MISSING.
powershell -NoProfile -ExecutionPolicy Bypass -File .\known-good\scripts\verify.ps1

# Требовать наличия ВСЕХ артефактов (ненулевой код возврата, если чего-то нет).
powershell -NoProfile -ExecutionPolicy Bypass -File .\known-good\scripts\verify.ps1 -RequireAll
```

На Windows с PowerShell 7 вместо `powershell` можно использовать `pwsh`; флаг
`-ExecutionPolicy Bypass` действует только на этот запуск и не меняет политику
системы.

Скрипт ищет файлы относительно `known-good/` по путям из
[CHECKSUMS.sha256](CHECKSUMS.sha256). В самом репозитории артефактов нет,
поэтому без внешнего набора он сообщит `MISSING` для всех позиций; это
ожидаемо. Ошибка (код возврата 1) возникает при несовпадении SHA-256 или при
`-RequireAll` и отсутствии файлов.

`CHECKSUMS.sha256` в этой публикации содержит хэши бинарных артефактов и
data-файлов восстановления. Хэши README/MANIFEST/исходников из исходного
локального набора не переносились: публикационные версии отличаются, а снимок
исходников лежит в `device/`. Полные статусы, размеры и SHA-256 также продублированы в
[metadata.json](metadata.json).

## Где взять артефакты

Публичная ссылка на образы на момент публикации не указана. Полный набор
находится в локальном архиве автора проекта (вне git; в рабочей папке — каталог
`known-good/`). Чтобы проверить или использовать артефакты:

1. Получите их из доверенного источника (локальный архив/будущий отдельный
   релиз).
2. Разложите файлы в `known-good/` с сохранением структуры либо в любой
   каталог и запустите скрипт с `-Root <каталог>`.
3. Сверьте SHA-256 с `CHECKSUMS.sha256`.

Никогда не добавляйте образы, APK, `quarantine/` и логи в git.

## Заметки по текущей отладке (из рабочего журнала)

- `fastboot boot <recovery>` загружает TWRP; `fastboot boot <boot>` — рабочий
  boot.
- USB ADB: в `/system/bin/adbd` и `/system/apex/com.android.adbd/bin/adbd`
  должен стоять legacy adbd (TWRP); bind-mount в APEX не работает.
- `/dev/android_adb` должен быть `0666` до старта adbd; `usbd` отключён.
  Подробности — [usb-adb/README.md](../device/yota/yotaphone2/usb-adb/README.md).
- MTP пока не включён: нет USB HAL/`UsbService`; план —
  [usb-adb/MTP.md](../device/yota/yotaphone2/usb-adb/MTP.md).
- Стоковый `rmt_storage` заменять 18.1-вариант: 18.1 ищет UIO `oem_data`, а в
  DT Yota его нет.
- Sensor/ADSP: `/sys/kernel/boot_adsp/boot = 1` должен писать early-boot после
  монтирования `/firmware`; sensors запускать после ADSP.

Это исторические заметки, а не инструкция и не гарантия результата.
