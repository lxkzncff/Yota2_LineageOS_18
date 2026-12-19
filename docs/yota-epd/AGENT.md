# Инструкция агенту: EPD-стек YotaPhone 2 (LineageOS 18.1)

> **Актуально для версии 2026.12.19.3 (`verified-20261219-epd`):**
> `YotaEpdShell` теперь полноценная system-оболочка с fullscreen-кадрами,
> заставкой, Sudoku, `directBootAware`/`LOCKED_BOOT_COMPLETED`, загрузочным
> спиннером и нижней панелью **назад / домой (замок) / зеркало** + свайпы.
> `epd-manager` стартует на `on boot` (см. `epd-manager.rc`), `epd-mirror`
> включён (`epd-mirror.rc`, `late_start`). Старые debug `bootlog`/`epdlog`
> из `debug_autoreboot.rc` больше не запускаются (они писали в тот же fb3);
> дубли `service epd-manager` удалены. Ниже — исходная инструкция; проверки
> `epdlog`/`bootlog` относятся только к ручному debug-запуску.
>
> **Boot spinner / orientation (актуально):** `epd-manager` сам рисует
> вращающийся «бублик» на `fb3` с `on boot` до первого кадра shell (это
> гарантирует спиннер на EPD до лаунчера; shell-процесс на этом ROM
> стартует позже лаунчера). `YotaEpdShell` слушает акселерометр и пишет
> `/data/user_de/0/com.yota.epdshell/files/epd_orientation` (`1` — OLED
> сверху, `0` — EPD сверху, порог ±3 м/с²). `epd-manager` читает его при
> нажатии power: OLED сверху → MAIN (тач EPD заблокирован, виджеты идут);
> OLED вниз → EPD active (OLED backlight 0, front touch grabbed, EPD touch
> unlocked; повторное нажатие — обратно MAIN). Для теста без переворота
> можно положить override в `/data/local/tmp/epd_orientation` (`0`/`1`);
> файл в образ не входит. Кадры проверки — в `docs/yota-epd/captures/`.
> `epd-manager`/`epd-mirror` работают из `u:r:init:s0` (permissive) —
> предупреждения init про label ожидаемы.

Эта инструкция для следующего агента, который будет заниматься EPD на
YotaPhone 2 (YD201, msm8974, Android 11). Она объясняет, что уже есть, зачем
это нужно и как безопасно собирать/проверять.

## 1. Что считать результатом

Цель EPD-стека — **always-on EPD**: отдельный shell на 540×960, который
рисует часы/виджеты/статус на втором экране независимо от OLED и текущего
Android-приложения. YotaHub при этом не портируется; используется собственный
`YotaEpdShellProto` и root-менеджер `epd-manager`.

Основные исходники (в этом репозитории):

| Компонент | Путь | Назначение |
|---|---|---|
| `epd-manager` | `device/yota/yotaphone2/epd/epd_manager.cpp` | root-демон `/dev/graphics/fb3`, кадры 540×960 gray8, events |
| `epd-mirror` | `device/yota/yotaphone2/epd/epd_mirror.cpp` | legacy-зеркало; не основной путь |
| `YotaEpdShellProto` | `device/yota/yotaphone2/epd/YotaEpdShell/` | always-on EPD shell/приложение |
| `bootlog` / `epdlog` | `device/yota/yotaphone2/bootlog/` | debug-вывод и `--epd-anim` на EPD |
| `epd-manager.rc` | `device/yota/yotaphone2/epd/epd-manager.rc` | init-сервис менеджера |
| `bootlog-debug.rc` | `device/yota/yotaphone2/bootlog/bootlog-debug.rc` | debug-сервисы `bootlog`/`epdlog` |

Бинарники, APK и логи в git не входят (см. `.gitignore`).

## 2. Что уже проверено

- Сборка `epd-manager` и `YotaEpdShellProto`.
- `epd-manager` запускается как root-сервис, открывает `fb3` и принимает
  кадры 540×960 по abstract-socket `epd_manager`; события EPD идут через
  `epd_events`.
- `YotaEpdShellProto`: 540×960, свайпы/нижняя панель, переключение EPD/
  основной экран, запуск по `BOOT_COMPLETED`.
- Active-only индикатор геолокации на EPD: проверен на панели (скрыт в покое,
  появляется при активной локации). Для него нужно
  `android.permission.GET_APP_OPS_STATS`; в проверке выдавался вручную через
  `su`:
  ```bash
  adb shell "su 0 pm grant com.yota.epdshell android.permission.GET_APP_OPS_STATS"
  ```
- Исходники `bootlog --epd-anim` и сервис `epdlog` есть; сервис восстановлен
  в debug init. Его работу в текущей пересборке нужно подтвердить отдельно.

Не считать проверенным: OLED-версию shell, автоматическую выдачу
`GET_APP_OPS_STATS` в продуктовой сборке, работу `epdlog` в самой свежей
загрузке (сейчас отлаживается общий boot).

## 3. Сборка

```bash
source build/envsetup.sh
lunch lineage_yotaphone2-userdebug
m epd-manager YotaEpdShellProto
```

Для debug-анимации:

```bash
m bootlog
```

`device/yota/yotaphone2/device.mk` уже содержит:
- `epd-mirror`, `EpdMirror`;
- `epd-manager`, `YotaEpdShellProto`.

Ожидаемый результат:
- `/system/bin/epd-manager`;
- `/system/app/YotaEpdShellProto/YotaEpdShellProto.apk`;
- `/system/etc/init/epd-manager.rc` (через `init_rc` модуля);
- `/system/bin/bootlog` и `/system/etc/init/bootlog-debug.rc` при `m bootlog`.

Если добавляете старый overlay `debug_autoreboot.rc`, **удалите из него
дубли** `service epd-manager` и `service bootlog/epdlog`, иначе init получит
два определения сервиса с одинаковым именем. В текущем рабочем образе
`debug_autoreboot.rc` ещё используется как bring-up overlay.

## 4. Как это работает во время загрузки

- `epd-manager.rc`:
  - сервис `epd-manager` (`user root`, группы `root system graphics input`,
    `disabled`);
  - на `sys.boot_completed=1`: `stop epd-mirror` и `start epd-manager`.
- EPD shell запускается через `BootReceiver` по `BOOT_COMPLETED` и держится
  `START_STICKY`. Если менеджер ещё не готов, сервис повторяет подключение.
- `epd-mirror` — отдельный legacy-демон. Не запускайте его одновременно с
  `epd-manager`, если оба пишут в `fb3`.
- `bootlog-debug.rc`:
  - `service bootlog /system/bin/bootlog`;
  - `service epdlog /system/bin/bootlog --epd-anim`;
  - `on boot`: `stop epd-mirror`, `start bootlog`, `start epdlog`;
  - на `sys.boot_completed=1`: `stop bootlog`, `stop epdlog`.
  Это только debug/bring-up; в user-сборку не включать.

## 5. Права и зависимости

- `epd-manager` должен работать от root: ему нужны `/dev/graphics/fb3`,
  `/dev/input/event1` (touch), `/dev/input/event5` (power), front touch
  `/dev/input/event0` и sysfs `fb3`.
- В bring-up `yota-early-perms.sh`/`yota-early-perms.rc` выставляют права на
  EPD sysfs (`/sys/class/graphics/fb3/...`), touch/gesture и другие узлы.
  Перед переходом на SELinux enforcing нужно добавить device-specific
  `file_contexts`/`.te`; сейчас загрузка идёт в `permissive`.
- Active-only pin требует `GET_APP_OPS_STATS`. Вручную:
  `su 0 pm grant com.yota.epdshell android.permission.GET_APP_OPS_STATS`.
  При переустановке APK permission нужно выдать заново. Для продукта
  рассмотреть `privileged`/privapp-whitelist, но это меняет путь установки и
  требует отдельной проверки.
- `epd-mirror` при необходимости запускается своим rc
  (`device/yota/yotaphone2/epd/epd-mirror.rc`). EPD shell не требует его для
  обычного always-on режима.

## 6. Проверка на устройстве

ADB в этой ветке bring-up может отсутствовать; предпочтительный путь — TWRP
или рабочий debug adbd. Проверки:

```bash
adb shell "getprop init.svc.epd-manager"
adb shell "getprop init.svc.epdlog"
adb shell "ps -A | grep -E 'epd|YotaEpd'"
adb shell "dumpsys activity services com.yota.epdshell | head -80"
adb shell "logcat -d -s epd-manager EpdShellService"
```

Что должно быть:
- `epd-manager` — `running`; `epdlog` — `running` только во время загрузки
  (demo/debug);
- `com.yota.epdshell` — сервис `EpdShellService` в `dumpsys`;
- в EPD-статусе нет активной иконки геолокации в покое; при запуске
  GPSTest/активной геолокации иконка появляется;
- на EPD отображается кадр shell 540×960; свайпы и нижняя панель работают;
- EPD-анимация видна в `epdlog` (если включён debug).

Диагностика:
- `logcat -d -b all | grep -iE 'epd|fb3|s1d13522'`;
- `ls -l /sys/class/graphics/fb3 /dev/graphics/fb3`;
- `cat /sys/class/graphics/fb3/name`;
- проверить, что `epd-mirror` не запущен одновременно с `epd-manager`;
- если `epd-manager` не стартует, проверить права/узлы и `dmesg` по
  `s1d13522`.

## 7. Грабли и ограничения

- Не включать `epdlog`/`bootlog` в релиз: это диагностический код.
- `epd-manager` и `epd-mirror` оба работают с `fb3`; одновременный запуск
  даёт конфликт/перезапись кадра.
- Не считать `system_server`/SystemUI источником EPD: это отдельный стек.
  Active-only pin на OLED — отдельный патч SystemUI, он не входит в этот
  EPD-модуль и на OLED не проверялся.
- Текущий общий boot (as of 2026-12-17) отлаживается: после `pms_ready`
  возможен звуковой HAL/audioserver loop и Watchdog-перезапуск
  `surfaceflinger`/`zygote`. Это не EPD-проблема, но она мешает проверить
  EPD-shell после пересборки.
- Не заливать EPD-бинарники в git и не публиковать полные образы; для
  публикации — только исходники, отчёты и метаданные.
- При правках EPD всегда сохранять возможность отката: держать `fb3`/
  `epd-mirror` и `bootlog` отдельно от Android UI.

## 8. Мини-чеклист агенту

1. Прочитать `docs/yota-epd/README.md` и `yota-apps-port/REPORT.md`.
2. Проверить `git status` и не перетирать локальные изменения.
3. Собрать `epd-manager`, `YotaEpdShellProto`; для debug — `bootlog`.
4. Убедиться, что в образе нет дублей сервисов `epd-manager`/`epdlog`.
5. Проверить права `fb3`/EPD sysfs и `GET_APP_OPS_STATS`.
6. Проверить EPD-shell, active-only pin, отсутствие `epd-mirror` в работе.
7. Зафиксировать результат в отчёте/STATUS; не выдавать неподтверждённое
   за проверенное.
