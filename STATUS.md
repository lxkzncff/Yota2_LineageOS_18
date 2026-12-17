# Статус проекта и артефактов

**Актуально на:** 2026-12-17
**Общий статус:** ранний bring-up; устройство восстанавливается после инцидента
с SystemUI, ADB/отладка не завершены. **Готового ROM нет.** Наружу публикуются
только документация, снимок исходников и метаданные.

Обозначения:

- **verified** — работоспособность подтверждена записью в журнале проекта
  (в пределах указанной оговорки);
- **candidate** — файл подготовлен/известен, но его поведение не подтверждено
  на устройстве или после последнего инцидента;
- **quarantine** — заведомо непригодно, не использовать и не публиковать.

## 1. Матрица артефактов

Бинарные артефакты в git **не входят**. Их пути показаны относительно полного
локального каталога known-good (см. [known-good/README.md](known-good/README.md)).

| Артефакт (вне git) | Статус | Что именно подтверждено / ограничение |
|---|---|---|
| `boot/dkgetrandom2.img` | **verified** (до инцидента) | Рабочий boot с QCDT/DTB, использовался до инцидента с SystemUI. После инцидента не перепроверялся |
| `recovery/recovery_twrp_yd201_alpha2.img` | **verified** | TWRP, используется для ремонта/восстановления |
| `modem/rmt_storage.stock` | **verified** | Стоковый 6.0.1 `rmt_storage`; после замены модем/QMI перестали циклически падать |
| `root/su` | **verified** (только отладка) | Lineage `su`; в релиз не добавлять |
| `epd/epd-manager` | **candidate** | EPD-менеджер; исходники интегрированы в device tree (`PRODUCT_PACKAGES`, `epd-manager.rc`); текущая пересборка ещё не подтверждена на OLED |
| `epd/YotaEpdShellProto.apk` | **candidate** | EPD-оболочка с active-only pin; проверка на EPD пройдена, на OLED не подтверждена; исходник и продуктовая интеграция в device tree |
| `system/18.1-work-system.img` | **candidate** | Полный system/vendor из `18.1-work`; прошивался 2026-12-17, загрузка после восстановления не подтверждена |
| `systemui-stock/SystemUI.apk`, `.odex`, `.vdex` | **candidate** | Штатный SystemUI, извлечён из `flash/system.img` (для отката) |
| `systemui-active/SystemUI.apk`, `.odex`, `.vdex` | **candidate** | SystemUI с active-only pin; проверки на OLED нет |
| `quarantine/flash-system.img` | **quarantine** | Урезанный system/vendor; **не прошивать** |
| `quarantine/incomplete-flash-system.img` | **quarantine** | Урезанный system/vendor; **не прошивать** |
| `quarantine/bad-systemui/` (APK/odex/vdex) | **quarantine** | Несовпадающий набор SystemUI; приводил к незавершённой загрузке |

Отдельно, по журналу known-good: **active-only pin проверен на EPD-панели**, на
OLED — не подтверждён. Проверка относится к самому приёму/эксперименту; бинарные
EPD-артефакты выше всё равно числятся как candidate.

Исходники EPD-стека (`epd-manager`, `YotaEpdShellProto`, debug-`bootlog`)
находятся в `device/yota/yotaphone2/`; `epd-manager` и `YotaEpdShellProto`
включены в `PRODUCT_PACKAGES`. Инструкция для следующего агента:
[docs/yota-epd/AGENT.md](docs/yota-epd/AGENT.md).

Полные SHA-256 вынесенных артефактов и размеры — в
[known-good/CHECKSUMS.sha256](known-good/CHECKSUMS.sha256) и
[known-good/metadata.json](known-good/metadata.json).

## 2. Что это значит для публикации

- Репозиторий содержит **исходники и исследования**, а не готовую прошивку.
- Ни один полный образ в этой публикации не является «релизом» и не
  гарантирует загрузку.
- Инцидент с SystemUI и восстановление загрузки ещё не закрыты; информация в
  отчётах `docs/` — это исследовательский статический анализ. Даты отчётов:
  2026-12-16/17.
- Все статусы «verified» относятся к описанным проверкам в журнале проекта, а
  не к повторной проверке на момент публикации.

## 3. Открытые направления (по отчётам)

Ниже — темы исследований, а не подтверждение неисправностей. Подробности и
планы работ — в соответствующих отчётах.

- **Сенсоры:** `SensorService` не видит датчики; исследуются инициализация
  `sensors.qcom`, ADSP/SNS и QMI/IPC Router. См. [docs/yota-sensors](docs/yota-sensors/REPORT.md).
- **Порядок загрузки:** зависимости сервисов, ADSP, модем, GNSS, USB/ADB.
  См. [docs/yota-bootorder](docs/yota-bootorder/REPORT.md).
- **GPS/GNSS:** GNSS-движок модемный (QMI LOC); для fix нужен здоровый
  QMI/модем. См. [docs/yota-gps](docs/yota-gps/REPORT.md).
- **NFC:** в 18.1 отсутствует NFC-стек; предлагается путь на legacy NXP PN544.
  См. [docs/yota-nfc](docs/yota-nfc/REPORT.md).
- **Камера:** нет userspace camera provider/HAL и вендорских библиотек.
  См. [docs/yota-camera](docs/yota-camera/REPORT.md).
- **Модем/RIL:** QMI, `rmt_storage`, активация RIL, `netmgrd`.
  См. [docs/yota-modem](docs/yota-modem/REPORT.md).
- **Wi-Fi:** отсутствуют host driver и userspace-стек WCNSS.
  См. [docs/yota-wifi](docs/yota-wifi/REPORT.md).
- **EPD-приложения:** стоковые приложения зависят от удалённого Yota-слоя
  платформы; рассматривается перенос/прототипы. См.
  [docs/yota-apps-port](docs/yota-apps-port/REPORT.md).
- **EPD-стек:** `epd-manager` + always-on `YotaEpdShellProto`; active-only pin
  проверен на EPD. См. [docs/yota-epd/README.md](docs/yota-epd/README.md) и
  [AGENT.md](docs/yota-epd/AGENT.md).
- **Восстановление system:** пересборка из базы и overlay, аудит init/ueventd.
  См. [docs/yota-rebuild/REPORT.md](docs/yota-rebuild/REPORT.md) и
  [AUDIT-init-ueventd.md](docs/yota-rebuild/AUDIT-init-ueventd.md).
- **SIM/RIL:** QMI/RIL-библиотеки и SIM-путь. См.
  [docs/yota-sim/REPORT.md](docs/yota-sim/REPORT.md).

## 4. Что можно публиковать сейчас

- санитизированные отчёты в `docs/`;
- снимок `device/yota/yotaphone2/` (исходники, без собранных бинарников);
- `known-good/README.md`, `MANIFEST.md`, `CHECKSUMS.sha256`, `scripts/verify.ps1`
  и `metadata.json`;
- `README.md`, `STATUS.md`, `PUBLISHING.md`, `.gitignore`, `.gitattributes`.

## 5. Что нельзя публиковать

- любые `*.img`, `*.bin`, прошивки, firmware и крупные бинарные артефакты;
- APK/odex/vdex, `su`, `rmt_storage`, EPD-бинарники и иные готовые
  исполняемые файлы;
- содержимое `quarantine/` (включая `bad-systemui/`);
- каталоги `extracted/` из отчётов (извлечённые бинарники, дампы и логи);
- логи устройства, серийные номера, ADB-ключи, пароли/токены, личные и
  абсолютные домашние пути;
- дерево сборки, локальное ядро, vendor blobs без проверки прав.

## 6. Санитизация и происхождение

Копии отчётов в `docs/` и снимок device tree были санитизированы при подготовке
публикации: абсолютные личные пути заменены плейсхолдерами (`<workspace>`,
`<lineage-18.1>`, `<kernel-dk>`, `<home>`, `<userprofile>`), а личный
пользователь/серийный номер — на `<user>`/`<serial>`. Исходные отчёты и
исходное дерево в рабочей папке проекта не изменялись. В снимке device tree
санитизирован только `epd/YotaEpdShell/README.md` (две строки с путями).

`extracted/`-каталоги и `work/`-каталоги отчётов в публикацию не входят:
в них содержатся извлечённые бинарники, дампы и логи. Из-за этого часть ссылок
внутри отчётов на `extracted/...` в этом репозитории не разрешается — это
ожидаемо и описано в [docs/README.md](docs/README.md).
