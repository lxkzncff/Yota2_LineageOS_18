# YotaPhone 2 (YD201 / msm8974) — unofficial LineageOS 18.1 based build

Репозиторий bring-up-материалов по портированию **LineageOS 18.1 (Android 11)** на
**YotaPhone 2 (YD201, Qualcomm MSM8974 / Snapdragon 801)**: исследовательские
отчёты, снимок `device tree` и проверяемые метаданные known-good-артефактов.

> **Статус: ранний bring-up. Это НЕ готовый ROM и НЕ daily-driver.**
> Текущая версия: **`2026.12.19.3`** (снимок `verified-20261219-epd`).
> Загрузка до Launcher, USB ADB, MTP+ADB, 24 сенсора (включая AK8963),
> системные кнопки Android, патченный Sensor Box, новая EPD-оболочка
> (direct boot, загрузочный спиннер, кнопки back/home/mirror, свайпы,
> зеркало) и реакция на датчик положения (OLED сверху — тач EPD заблокирован;
> OLED вниз + power — EPD активен, OLED/его тач заблокированы) проверены на
> устройстве. Wi-Fi, медиа/OMX, камера, телефония и
> EPD-стек в целом не завершены.
> Готовой прошивки в git нет — бинарники и 4PDA-комплект лежат вне
> репозитория. Проверенным считается только то, что явно помечено как
> verified в [STATUS.md](STATUS.md) и [known-good/README.md](known-good/README.md).

> **Unofficial LineageOS based build for YotaPhone 2. Not affiliated with Yota
> Devices or the LineageOS Project.**
>
> Это неофициальная сборка на базе LineageOS 18.1 для YotaPhone 2. Проект не
> связан с Yota Devices и The LineageOS Project и не одобрен ими. YotaPhone и
> LineageOS — товарные знаки соответствующих правообладателей; названия
> используются только для обозначения совместимого устройства и платформы.

> **Начать работу:** [Readme.1st.ru.md](Readme.1st.ru.md) (русский) ·
> [Readme.1st.en.md](Readme.1st.en.md) (English). Описание скриптов:
> [tools/README.ru.md](tools/README.ru.md) · [tools/README.en.md](tools/README.en.md).

## English summary

This repository is a documentation and source snapshot for the LineageOS 18.1
(Android 11) bring-up on the YotaPhone 2 (YD201, Qualcomm Snapdragon 801 /
MSM8974). It contains sanitized research reports, the device tree snapshot and
known-good metadata only. Prebuilt images, APKs, firmware and the quarantine are
intentionally excluded. The port is an early work-in-progress and is **not** a
daily-driver ROM; no complete build is verified. Nothing here is a flashable
release. Current version: **`2026.12.19.3`** (`verified-20261219-epd`):
Launcher boot, USB ADB, MTP+ADB, 24 sensors (including AK8963), Android
navigation buttons, the patched Sensor Box, the new EPD shell (direct boot,
boot spinner, back/home/mirror buttons, swipes, mirror) and the orientation
reaction (OLED up -> EPD touch locked; OLED down + power -> EPD active and both
OLED/its touch locked) are verified on device;
Wi-Fi, media/OMX, camera, telephony and the EPD stack as a whole remain
incomplete. This is an
**unofficial LineageOS based** project, **not affiliated with** Yota Devices or
The LineageOS Project.

## Версии и релизы

- Текущая версия — [VERSION](VERSION) (`2026.12.19.3`); история —
  [CHANGELOG.md](CHANGELOG.md).
- Схема: дата + номер `YYYY.MM.DD.N`, git-тег `v<версия>`, снимок
  `verified-<дата>[-суффикс]`, та же версия в 4PDA-комплекте.
- 4PDA-комплект (образы, TWRP, ремонтные XML, скрипты, addon Sensor Box)
  лежит вне git; его `README.md` и `SHA256SUMS.txt` соответствуют версии.

## Устройство

- **Модель:** YotaPhone 2, YD201
- **SoC:** Qualcomm MSM8974 (Snapdragon 801)
- **Экраны:** цветной AMOLED/OLED + второй EPD-экран (электронная бумага)
- **Цель порта:** LineageOS 18.1 / Android 11
- **Стоковый референс:** Android 6.0.1 (6.0.1-RU1.1.47)

## Что лежит в репозитории

| Путь | Содержимое |
|---|---|
| [`docs/`](docs/README.md) | Одиннадцать санитизированных исследовательских отчётов и [инструкция по сборке](docs/BUILD.md): сенсоры, порядок загрузки, GPS/GNSS, NFC, камера, модем, Wi-Fi, порт EPD-приложений, пересборка system, восстановление, SIM/RIL; EPD-инструкция для агента |
| [`device/yota/yotaphone2/`](device/yota/yotaphone2/) | Снимок исходников device tree, включая `epd/` (EPD manager, mirror, YotaEpdShell), `usb-adb/` (USB ADB, MTP, режим разработчика), `bootlog/`, `sensors_mock/`, GPS-конфиги и kernel defconfig |
| [`known-good/`](known-good/README.md) | README, MANIFEST, `CHECKSUMS.sha256`, скрипт проверки и `metadata.json`. **Только метаданные, без бинарников** |
| [`STATUS.md`](STATUS.md) | Честная матрица статусов артефактов: verified / candidate / quarantine |
| [`PUBLISHING.md`](PUBLISHING.md) | Чек-лист публикации и команды для `git push` |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Правила участия, DCO, clean-room и лицензии |
| [`LICENSE`](LICENSE), [`NOTICE`](NOTICE) | Лицензирование проекта и сторонних компонентов |
| [Readme.1st.ru.md](Readme.1st.ru.md), [Readme.1st.en.md](Readme.1st.en.md) | Быстрый старт для человека: окружение, скрипты, подготовка телефона, vendor blobs |
| [`tools/`](tools/README.ru.md) | Скрипты сборки и инструкции по их использованию ([ru](tools/README.ru.md), [en](tools/README.en.md)) |
| [`.gitignore`](.gitignore) | Исключения для образов, APK, build outputs, карантина, логов и ключей |

## Чего в репозитории нет

Осознанно **не** публикуются:

- образы `*.img` (boot, recovery, system и т. п.), `*.bin`, прошивки и другие
  крупные бинарные артефакты;
- `SystemUI.apk` / `.odex` / `.vdex`, EPD-бинарники, `su` и прочие готовые
  исполняемые файлы;
- каталоги `quarantine/` с заведомо непригодными образами и SystemUI;
- извлечённые из отчётов `extracted/`-каталоги (бинарники, дампы, сырые логи);
- дерево сборки LineageOS 18.1, локальное ядро и vendor tree;
- логи устройства, серийные номера, ADB-ключи, учётные данные и личные данные.

Это не релиз и не архив прошивок. Метаданные и SHA-256 вынесенных наружу
артефактов описаны в [known-good/README.md](known-good/README.md) и
[known-good/MANIFEST.md](known-good/MANIFEST.md). Публичной ссылки на образы
на момент публикации нет: источник — локальный архив автора или будущий
отдельный релиз. Перед использованием сверяйте SHA-256.

GitHub не принимает файлы больше 100 МБ, поэтому большие образы и карантин
не должны попадать в git ни при каких обстоятельствах. Git LFS и submodules
для этого проекта не используются.

## Текущее состояние

Подробности и ограничения — в [STATUS.md](STATUS.md). Кратко:

### Verified (по журналу проекта)

- **boot** `boot/dkgetrandom2.img` — рабочий boot с QCDT/DTB; используется в
  системе `verified-20261219`.
- **system** `system/verified-20261219/` — рабочая система: загрузка до
  Launcher, USB ADB через legacy adbd, исправленный режим разработчика.
  Метаданные — [known-good/verified-20261219/README.md](known-good/verified-20261219/README.md).
- **system** `system/verified-20261219-sensors/` — текущая версия
  `2026.12.19.2`: сенсоры 24/24, AK8963 + `libAKM8963.so`, MTP+ADB,
  системные кнопки, ANR/rotation-обход; метаданные —
  [known-good/verified-20261219-sensors/README.md](known-good/verified-20261219-sensors/README.md).
  Детали: [usb-adb/SENSORS.md](device/yota/yotaphone2/usb-adb/SENSORS.md),
  [usb-adb/SENSORBOX.md](device/yota/yotaphone2/usb-adb/SENSORBOX.md),
  [usb-adb/MTP.md](device/yota/yotaphone2/usb-adb/MTP.md).
- **system** `system/verified-20261219-epd/` — текущая версия `2026.12.19.3`:
  всё из `2026.12.19.2` + новая EPD-оболочка (`YotaEpdShell`, direct boot,
  спиннер, кнопки back/home/mirror, свайпы, зеркало), `epd-manager` на
  `on boot` (в т.ч. native boot-спиннер до лаунчера), включённый `epd-mirror`,
  реакция на датчик положения (OLED сверху — EPD заблокирован; OLED вниз +
  power — EPD активен). Метаданные —
  [known-good/verified-20261219-epd/README.md](known-good/verified-20261219-epd/README.md).
- **recovery** `recovery/recovery_twrp_yd201_alpha2.img` — TWRP, применяется
  для ремонта/восстановления.
- **modem** `modem/rmt_storage.stock` — стоковый 6.0.1 `rmt_storage`; после его
  замены модем/QMI перестали циклически падать.
- **root** `root/su` — Lineage `su`; **только для отладки**, в релиз не
  добавлять.
- **EPD active-pin** — активный (active-only) pin проверен на EPD-панели
  (по журналу known-good); на OLED не подтверждён. Инструкция по EPD-стеку:
  [docs/yota-epd/AGENT.md](docs/yota-epd/AGENT.md).

### Candidate (подготовлено, но не подтверждено)

- `system/18.1-work-system.img` — образ OnePlus One (bacon), **не** Yota;
  не использовать как основу для восстановления.
- `systemui-stock/` — штатный SystemUI, извлечён из `flash/system.img`
  (для отката).
- `systemui-active/` — SystemUI с active-only pin; проверки на OLED нет.
- `epd/epd-manager`, `epd/YotaEpdShellProto.apk` — EPD-менеджер и EPD-оболочка;
  проверка на EPD пройдена, на OLED не подтверждены.

### Quarantine (не использовать)

- `incomplete-flash-system.img` и `flash-system.img` — урезанный system/vendor
  (неполный набор HAL);
- `bad-systemui/SystemUI.apk` + `.odex` + `.vdex` — несовпадающий набор,
  приводивший к незавершённой загрузке.

**Готового полного ROM сейчас нет.** Исследования в `docs/` — это статический
анализ образов/исходников и планы работ, а не доказательство работы
соответствующих функций на устройстве. Отчёты датированы 2026-12-16/17, новые
материалы USB ADB/MTP/режима разработчика — 2026-12-19. Актуальный статус —
только в [STATUS.md](STATUS.md).

## Сборка и прошивка: ориентиры

- Дерево сборки LineageOS 18.1 в репозиторий не входит. Снимок исходников
  следует размещать как `device/yota/yotaphone2/` в локальном дереве
  LineageOS 18.1.
- Ядерный конфиг: `device/yota/yotaphone2/kernel/yotaphone2_defconfig`.
  Исходники EPD: `device/yota/yotaphone2/epd/` (включая `YotaEpdShell`).
  Порядок сборки, права и проверка EPD — [docs/yota-epd/AGENT.md](docs/yota-epd/AGENT.md).
- Vendor blobs / vendor tree в репозитории отсутствуют. Рабочий
  `vendor/yota/yotaphone2` (GNSS/QMI и GPU/display) собран из эталонного
  LineageOS 18.1 bacon (msm8974) vendor-образа; источник — доверенный архив
  владельца проекта или соответствующий образ с проверкой прав на
  распространение.
- **Инструкция по сборке:** [docs/BUILD.md](docs/BUILD.md) — подготовка
  WSL2-среды, получение LineageOS 18.1, подключение device tree/ядра/vendor
  blobs, сборка и известные ограничения. Это рабочий маршрут на дереве автора;
  на чистой машине полный цикл не перепроверялся, поэтому не считайте снимок
  исходников гарантированно собираемым «как есть».
- Прошивка: используйте только проверенные known-good-артефакты и сверяйте их
  SHA-256. Не прошивайте ничего из quarantine. Указания по текущей отладке
  (TWRP, boot, legacy adbd, `rmt_storage`) носят характер рабочего журнала и
  находятся в [known-good/README.md](known-good/README.md); это не инструкция
  для новичка и не гарантия восстановления.
- Устройство загружается с рабочей системой `verified-20261219`, но многие
  функции не готовы: любые действия с телефоном — на ваш риск.

## Документация

- [docs/README.md](docs/README.md) — индекс отчётов и пояснения к путям.
- [docs/BUILD.md](docs/BUILD.md) — инструкция по сборке и подключению к разработке.
- [Readme.1st.ru.md](Readme.1st.ru.md) / [Readme.1st.en.md](Readme.1st.en.md) — быстрый старт.
- [tools/README.ru.md](tools/README.ru.md) / [tools/README.en.md](tools/README.en.md) — использование скриптов.
- [usb-adb/README.md](device/yota/yotaphone2/usb-adb/README.md) — воспроизводимая настройка USB ADB;
- [usb-adb/MTP.md](device/yota/yotaphone2/usb-adb/MTP.md) — статус и план MTP;
- [usb-adb/USER0-DEVELOPER-OPTIONS.md](device/yota/yotaphone2/usb-adb/USER0-DEVELOPER-OPTIONS.md) — ремонт режима разработчика;
- [known-good/verified-20261219/README.md](known-good/verified-20261219/README.md) — метаданные рабочего снапшота.
- [STATUS.md](STATUS.md) — что проверено, что кандидат, что запрещено.
- [PUBLISHING.md](PUBLISHING.md) — чек-лист публикации и команды для push.

## Лицензия, товарные знаки и участие

Оригинальный код и документация проекта распространяются по Apache License 2.0,
если в конкретном файле не указано иное: см. [LICENSE](LICENSE) и
[NOTICE](NOTICE). Kernel-файлы (`tools/patches/kernel-yota.patch`,
`device/yota/yotaphone2/kernel/yotaphone2_defconfig`) — GPL-2.0-only: см.
[LICENSES/GPL-2.0-only.txt](LICENSES/GPL-2.0-only.txt). Файлы AOSP/LineageOS и
другие сторонние компоненты остаются под своими лицензиями.

Репозиторий **не является единым GPL-2.0-произведением**: AOSP-производные
компоненты в основном Apache-2.0, а Apache-2.0 несовместим с GPLv2. Поэтому
собственный userspace/device tree код проекта лицензируется под Apache-2.0;
только kernel-часть следует GPL-2.0-only.

Участие приветствуется: см. [CONTRIBUTING.md](CONTRIBUTING.md). Требуется
sign-off по Developer Certificate of Origin; CLA не требуется. Не добавляйте в
публичный репозиторий проприетарные бинарники, образы, дампы и стоковые ассеты
без проверки прав и требований к распространению.
