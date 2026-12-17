# EPD-стек YotaPhone 2 (YD201): epd-manager и always-on EPD shell

**Актуально на:** 2026-12-17
**Статус:** исходники и сборка проверены; EPD-менеджер и EPD-shell проверялись на панели.
Полная загрузка текущего пересобранного образа ещё не подтверждена (см. `STATUS.md`).

## Что это

YotaPhone 2 имеет второй, электрофоретический экран (Epson S1D13522, `fb3`,
540×960, 8-бит grayscale). Android UI туда не зеркалируется автоматически.
В этом репозитории лежит собственный EPD-стек, не зависящий от YotaHub:

- `device/yota/yotaphone2/epd/epd_manager.cpp` — root-демон `epd-manager`:
  владеет `/dev/graphics/fb3`, принимает кадры 540×960 по abstract-socket
  `epd_manager`, отдаёт события касания/активной панели через `epd_events`.
- `device/yota/yotaphone2/epd/YotaEpdShell/` — Android-приложение
  `YotaEpdShellProto` (`com.yota.epdshell`): рисует shell 540×960 и
  отправляет кадры менеджеру. Запускается по `BOOT_COMPLETED` и постоянно
  работает поверх Android UI.
- `device/yota/yotaphone2/epd/epd_mirror.cpp` и `epd/app/` — старый
  `epd-mirror`/`EpdMirror` (зеркалирование экрана). Не является основным путём
  для always-on EPD shell; при работе `epd-manager` его останавливают.
- `device/yota/yotaphone2/bootlog/` — отладочный overlay:
  `bootlog` (строки лога/прогресс на основном экране) и
  `bootlog --epd-anim` (анимация загрузки на EPD, `epdlog`).
  Это **debug-only**, не для пользовательской сборки.

## Зачем

- EPD должен показывать часы/виджеты/статус независимо от того, какое
  приложение открыто на OLED и погашен ли основной экран.
- Отдельный shell вместо портирования закрытого YotaHub упрощает поддержку
  A11 и даёт контроль над активной иконкой геолокации.
- `epd-manager` изолирует работу с `fb3` и драйвером S1D13522 в одном
  root-процессе, чтобы приложения не конфликтовали за framebuffer и sysfs.

## Что проверено

- Сборка `epd-manager` и `YotaEpdShellProto`.
- Работа `epd-manager` как root-сервиса, кадры 540×960 и события EPD.
- `YotaEpdShellProto`: отрисовка 540×960, свайпы, нижняя панель,
  переключение EPD/основного экрана.
- Active-only индикатор геолокации на EPD: скрыт в покое, появляется при
  активном использовании локации; требуется
  `android.permission.GET_APP_OPS_STATS` (выдавался вручную через `su`).
- Исходники `bootlog --epd-anim` и сервис `epdlog`; в текущем
  пересобранном образе сервис восстановлен, но его работа после последних
  исправлений init ещё требует подтверждения логом.

Не проверено:

- EPD-shell на OLED-панели/после полной пересборки;
- автоматическая выдача `GET_APP_OPS_STATS` в продуктовой сборке;
- работа `epdlog` в текущей загрузке (образ сейчас отлаживается).

## Как использовать

Полная пошаговая инструкция для агента:
[AGENT.md](AGENT.md).

Кратко:

```bash
source build/envsetup.sh
lunch lineage_yotaphone2-userdebug
m epd-manager YotaEpdShellProto
```

`PRODUCT_PACKAGES` уже включает `epd-manager` и `YotaEpdShellProto`.
`epd-manager.rc` устанавливается вместе с модулем и запускает менеджер на
`sys.boot_completed=1`, останавливая legacy `epd-mirror`.

Для отладки EPD-анимации:

```bash
m bootlog
# init-фрагмент bootlog-debug.rc устанавливается вместе с модулем;
# не ставить в user-сборку.
```

## Связанные материалы

- [yota-apps-port/REPORT.md](../yota-apps-port/REPORT.md) — исследование
  стоковых EPD-приложений и Yota-слоя.
- [yota-bootorder/REPORT.md](../yota-bootorder/REPORT.md) — порядок
  инициализации, включая EPD/touch/ADSP.
- [AGENT.md](AGENT.md) — операционная инструкция.
- [known-good metadata](../../known-good/MANIFEST.md) — статусы артефактов
  (бинарники в git не входят).
