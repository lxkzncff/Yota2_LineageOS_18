# verified-20261219-epd — версия 2026.12.19.3 (EPD-shell + orientation)

Снято с устройства 2026-12-19/20 после сборки и прошивки system image с новой
EPD-оболочкой, direct boot, загрузочным спиннером и реакцией на датчик
положения. Базой послужил проверенный `2026.12.19.2`
(`verified-20261219-sensors`), поэтому сенсоры, AK8963, MTP+ADB, кнопки Android
и обход ANR/поворота сохранены. Boot не менялся: `boot.img` =
`known-good/boot/dkgetrandom2.img` (DKernel #9, SHA-256 `6ea8aabb…`).

Версия: **`2026.12.19.3`**; см. [VERSION](../../VERSION),
[CHANGELOG.md](../../CHANGELOG.md). В 4PDA-комплекте эта же версия; addon
`SensorBox-noads-signed.apk` — в `addons/`.

## Файлы

| Файл | Размер | SHA-256 | Назначение |
|---|---|---|---|
| `system.img` | 1 156 510 584 | `de111d3af1383ad54eefa6c4ee26c6ca08a10eb0b03bf0f20e92af9cb7d0d39a` | Android sparse образ system (EPD-shell, orientation, boot spinner) |
| `system.raw.img` | 1 610 612 736 | `8d6ffc7be97658993225972bf603e3851f049a182b11a2d403a7d897f145c022` | сырой дамп `mmcblk0p12`; round-trip `simg2img` совпал |
| `boot.img` | 11 579 392 | `6ea8aabb790bf74d1b0a00ad15dad397054b6006e54c62ff6050693e3457ac22` | boot (dkgetrandom2), не менялся |
| `packages.xml.fixed` | 559 837 | `40fb4aa38de0cb3cf84b216c553bed9deeaf0e5d4c0a4b0f8650c537ddfc697e` | ремонт `/data/system/packages.xml` |
| `user0.xml.fixed` | 252 | `287cb1e04fe325042178a67fab25017896dce4107e45c50b473631e33cf9cd2e` | ремонт `/data/system/users/0.xml` |

`system.raw.img` — резервная копия; для прошивки использовать `system.img`.
Бинарники в git не входят; полный внешний набор — в 4PDA-комплекте.

## Что изменено относительно 2026.12.19.2

1. **YotaEpdShell** (`/system/app/YotaEpdShellProto`, versionCode 2):
   полноэкранные фреймы 540×960, заставка/screensaver, Sudoku, менеджер
   виджетов/настроек/погоды, `directBootAware` + `LOCKED_BOOT_COMPLETED`,
   нижняя панель back/home(lock)/mirror, свайпы, mirror-режим через
   `epd_mirror`.
2. **Загрузочный спиннер**: `epd-manager` стартует на `on boot` и сам рисует
   «бублик» на EPD до первого кадра shell (на этом устройстве лаунчер
   стартует раньше, чем успевает подняться app-процесс). После первого кадра
   `YotaEpdShell` показывает свой loading-спиннер (~1.8 с) и затем shell.
3. **Реакция на датчик положения** (`LSM330D Accelerometer`):
   - при OLED сверху и включённом OLED тач EPD **заблокирован** (в нижней
     панели — замок), виджеты продолжают обновляться; front touch активен;
   - при перевороте OLED вниз и нажатии **power**: `epd-manager` читает
     `epd_orientation` (`0`), переключает активный экран на EPD — OLED
     выключается (backlight 0), его тач захватывается/блокируется, тач EPD
     разблокируется (кнопки back/home/mirror, свайпы);
   - при OLED сверху power оставляет/возвращает MAIN (EPD снова заблокирован);
   - `YotaEpdShell` пишет `1/0` в
     `/data/user_de/0/com.yota.epdshell/files/epd_orientation` по
     акселерометру (Z > +3 — OLED сверху, Z < −3 — EPD сверху; на устройстве
     при OLED сверху Z ≈ +10.9).
   - Для стендовой проверки без переворота `epd-manager` также читает
     `/data/local/tmp/epd_orientation` (override; в образ не входит, на
     устройстве удалён). В релизе используется файл приложения.
4. **epd-mirror** включён (`epd-mirror.rc`, `late_start`); старые debug
   `bootlog`/`epdlog` и дубли `service epd-manager` из
   `debug_autoreboot.rc` удалены.
5. System image пересобран и прошит (не только APK): APK, native
   `epd-manager`/`epd-mirror`, rc, `debug_autoreboot.rc`.

## Проверка (на устройстве, 2026-12-19/20)

- Direct boot: `BootReceiver` получает `LOCKED_BOOT_COMPLETED`
  (`am_proc_start` 00:17:31), сервис `EpdShellService` — foreground;
  `BOOT_COMPLETED` приходит вторым (повторный старт сервиса безвреден).
  На этом ROM лаунчер стартует раньше (`am_proc_start` 00:16:58), поэтому
  «бублик» до лаунчера рисует native `epd-manager` с `on boot`; кадры
  загрузки подтверждают вращающийся спиннер (см. `docs/yota-epd/captures/`).
- EPD-стек: `init.svc.epd-manager=running`, `init.svc.epd-mirror=running`,
  `epdlog` не запущен; EPD-кадры идут.
- **OLED сверху / OLED on**: EPD показывает виджеты + back/замок/mirror;
  свайп/тап по EPD игнорируются (`epd-manager` не получает touch), часы
  обновляются; front touch активен.
- **OLED вниз + power** (проверено через override `0`): `epd-manager`:
  `power: oled_up=0 active display: EPD`; backlight 0; EPD разблокирован
  (back/home/mirror); свайп page0→page1 работает; back возвращает page0;
  mirror показывает передний экран на EPD и снимается тапом по нижней панели.
- **OLED сверху + power** (`oled_up=1`): `active display: MAIN`; EPD снова
  заблокирован (back/замок/mirror), свайпы игнорируются; OLED включается.
- Sensor: `orientation sensor registered=true`, `orientation z=10.88
  oledUp=true`; акселерометр активен в `dumpsys sensorservice` для
  `com.yota.epdshell.EpdShellService`.
- Сенсоры 24/24, AK8963, MTP+ADB, Android-кнопки и обход ANR/поворота
  сохранены (база `2026.12.19.2`).

Физический переворот устройства при проверке не выполнялся (телефон лежал
OLED-экраном вверх); ветка «OLED вниз» проверена override-файлом, реальный
сенсор — на OLED-up (`z=+10.88`).

## Ограничения

- Wi-Fi, медиа/OMX, камера, телефония и EPD-стек в целом не завершены;
  EPD-оболочка — прототип.
- `tombstoned` остановлен → tombstone-дампы не собираются.
- Sensor Box (addon) — стороннее приложение; патч для версии 6.93.
- `epd-manager`/`epd-mirror` запускаются из init-домена (SELinux permissive;
  предупреждения `incorrect label` в logcat ожидаемы).

## Восстановление

```sh
fastboot flash system system.img
# boot не менялся:
fastboot flash boot boot.img
```
TWRP: `fastboot boot recovery_twrp_yd201_alpha2.img`.
