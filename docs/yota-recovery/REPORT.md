# YotaPhone 2 (YD201, msm8974): разбор инцидента с SystemUI и минимальное восстановление

**Дата:** 2026-12-17  
**Режим:** read-only исследование. Устройство не подключалось, `adb`/`fastboot` не запускались, `Repo` (кроме чтения), device tree, vendor, kernel и публикация `Yota2_LineageOS_18` не изменялись. Работа только в `docs\yota-recovery\` и `work\yota-recovery\`.

**Обозначения:**

- **[Ф]** — проверенный факт по локальному файлу/логу (с указанием файла);
- **[И]** — вывод из файлов, на устройстве в этой задаче не проверялся;
- **[Г]** — гипотеза, требует проверки на устройстве или логом.

**Коротко:** полного образа последней рабочей `/system` в workspace нет. Рабочая `/system` 15:44 — это база сборки `eng.<user>.20261215.073822` (**файл `quarantine/flash-system.img`**) плюс ручной vendor-overlay (audio/health/keymaster/sensors/vndservicemanager, `debug_autoreboot.rc`, `yota-early-perms.rc`, legacy `adbd` и др.). После 15:44 были отключены `debug_autoreboot.rc` и прошиты сначала неполный `flash/system.img`, затем `18.1-work/system.img`. Последний — **не Yota-сборка, а OnePlus One (bacon) 18.1 за 2022-08-25**. Эти флеши объясняют текущее состояние без привлечения SystemUI как причины. Минимальный безопасный путь — сначала TWRP-бэкап `/data` и текущей `/system` (данные не трогать), затем восстановление полного pre-incident образа `/system`, если он где-то есть, иначе — пересборка из актуального дерева с воспроизведением overlay; boot = проверенный `dkgetrandom2.img`.

---

## 0. Краткий ответ на пять вопросов

1. **Последняя рабочая конфигурация (15:44):**
   - boot: `known-good\boot\dkgetrandom2.img` (DKernel `3.4.0_DKernel_+ #9 Wed Dec 16 13:14:44 MSK 2026`, QCDT/DTB = stock `dt.img`).
   - system: Yota-сборка `lineage_yotaphone2-userdebug 11 RQ3A.211001.001 eng.<user>.20261215.073822 test-keys`, `/system` в которой был базовый образ + ручной vendor-overlay; SystemUI — **не active**: active-набор собран позже, в 15:58, а наиболее вероятный рабочий набор — архивированный **stock** `00225479…/abe11aec…/42c2b3f1…` из базы.
   - root: `su`; debug rc: `debug_autoreboot.rc`, `yota-early-perms.rc`; ADB — через adbd и, по журналу, с неудавшимся ранним bind legacy-adbd.
   - В workspace нет полного образа этой `/system`. `quarantine/flash-system.img` — только база без overlay; `18.1-work/system.img` — другой девайс (bacon).
2. **Что после 15:44 достаточно объясняет отказ:**
   - отключение `debug_autoreboot.rc` — потеря раннего bring-up/ADB-логирования и части сервисов;
   - прошивка `flash-system.img` — доказанный bootloop из-за отсутствующих vendor HAL (в `stock-restore-boot/last_kmsg` повторяются `surfaceflinger exited with status 1` → `restart zygote`, `audio-hal ... not found`, `keymaster ... not found`);
   - прошивка `18.1-work/system.img` — чужой bacon-образ: с `dkgetrandom2`/`boot-fix` нет `/vendor/etc/init/hw/init.qcom.rc` (при `hardware=qcom`), значит не выполняется `mount_all` для `/data`; с `boot-181work-dtb` в ramdisk нет fstab, а в Yota DT нет fstab-узла, значит не монтируется даже `/system`.
   - Правка SystemUI (active-набор, «неправильный» symlink, восстановление stock) **не доказана** как причина незагрузки; активный набор минимально отличается от stock (только `classes.dex` +52 байта), классы/строки те же; stock-восстановление было корректной целью.
3. **Минимальное восстановление:** см. §5. Ранжирование: (0) полный TWRP-бэкап `/system` до инцидента — если существует; (a) восстановить только SystemUI — **сейчас недостаточно**; (b) `18.1-work` + matching boot — **не использовать как recovery** (bacon); (c) **рекомендуемый при отсутствии бэкапа** — пересобрать текущую Yota-систему и повторно наложить vendor-overlay, прошить; (d) wipe data — **нет доказательств необходимости, не делать**.
4. **Почему 18.1-work не доходит до ADB:** см. §4; главное — несовместимые boot/DTB/fstab/init (bacon vs Yota), а не data downgrade.
5. **Доказательная база неполна:** лог `stuck-after-systemui/logcat*.txt` — это лог **последней удачной** загрузки (boot completed), а не 17:03–17:16. Оба `last_kmsg` в `stuck-after-systemui` и `18.1work-boot` — это TWRP, а не Android. Лога Android-загрузки после 17:03 нет. Поэтому часть выводов — [И]/[Г], а не [Ф].

---

## 1. Методика, источники, ограничения

Изучены:

- boot-образы: заголовки (`ANDROID!`), kernel/ramdisk/DTB/QCDT, содержимое ramdisk (gzip/xz + cpio);
- system-образы: sparse→raw (`quarantine/flash-system.img`), ext4 через `debugfs`; `18.1-work/system.img`; build.prop, vendor rc, init/fstab, symlink-targets, SystemUI;
- APK/odex/vdex SystemUI (zip-структура, dex-строки, hashes);
- логи: `backup\debug\stuck-after-systemui`, `18.1work-boot`, `stock-restore-boot`, `bootloop`;
- документация: `docs\yota-bootorder\REPORT.md`, `docs\yota-modem`, `docs\yota-sensors`, `docs\yota-gps`, `docs\yota-apps-port`, `Repo\lineage-base\known-good\*`, `Yota2_LineageOS_18\known-good\*`, `STATUS.md`, `README.md`.

Ограничения:

- Устройство не подключалось; текущие разделы на устройстве не читались. Всё, что «сейчас на устройстве», взято из условий задачи, а не из проверки.
- `last_kmsg` в `stuck-after-systemui` и `18.1work-boot` — это dmesg **TWRP**, а не Android (см. §3.5). Лог Android-загрузки после 17:03 отсутствует.
- Содержимое `/data` не читалось; совместимость данных с 18.1-work проверена быть не могла.
- Некоторые файлы `stock-restore-boot/last_kmsg` имеют битовые повреждения (выглядит как порча при сборе); читаемые строки используются, но точное цитирование местами приблизительное.

Вспомогательные средства и результаты: `work\yota-recovery\` (скрипты `bootinfo.py`, `unpack_ramdisks.py`, `extract_cpio.py`, `unsparse.py`, `cmp_apk.py`, `dex_diff.py`, `dtb_fstab.py`; `flash-system.raw.img` — производный raw 1.6 ГБ). Выдержки — в `docs\yota-recovery\extracted\`.

---

## 2. Реконструкция последней рабочей конфигурации (15:44)

### 2.1. Что точно работало

[Ф] В `stuck-after-systemui/logcat2.txt` (device RTC `12-15 09:00:37`): `ActivityManagerTiming: FinishBooting`, `boot_progress_enable_screen: 95930`; в `logcat2.txt:7371`: `ActivityManagerTiming: OnBootPhase_1000` (`12-15 09:00:45.633`). Отдельно пользователь зафиксировал `boot_completed=1` в 15:44. Значит, система доходила до полной загрузки.

[Ф] Тот же лог: fingerprint `YotaPhone/lineage_yotaphone2/yotaphone2:11/RQ3A.211001.001/eng.<user>.20261215.073822:userdebug/test-keys`; активный SystemUI (pid 1533) стартовал и дошёл до `SystemUIService: Starting SystemUI services for user 0`; путь пакета — `/system/system_ext/priv-app/SystemUI`; `boot_progress` показывает штатные этапы PMS/AMS.

[Ф] В логе SystemUI есть warning `java.lang.ClassNotFoundException: com.android.settingslib.bluetooth.BroadcastSourceInfoHandler`; тот же warning присутствует в обоих архивах SystemUI (см. §3.2), то есть он не является признаком именно «сломанного» active-набора и не препятствует загрузке (в логе загрузка завершилась).

[Ф] В рабочем логе зафиксированы сервисы, которые запускает ручной overlay:
`vendor.keymaster-3-0`, `vendor.audio-hal`, `rmt_storage`, `rfs_access`, `health-hal-2-1`, `vendor.sensors-hal-1-0`, `vendor.gnss_service`, `logcat_to_cache`, `logcat_to_cache2`, `logcat_to_cache3`, `adbd`. Парсились `/vendor/etc/init/hw/init.qcom.rc`, `android.hardware.audio.service.rc`, `health@2.1-service.rc`, `keymaster@3.0-service.rc`, `sensors@1.0-service.rc`, `vndservicemanager.rc`, `debug_autoreboot.rc`, `yota-early-perms.rc` и др.

[Ф] В рабочем состоянии отсутствовал `configstore` HAL: `hwservicemanager`/init пишут `Could not find android.hardware.configstore@1.0/1.1::ISurfaceFlingerConfigs/default`. Это не ломало загрузку, поэтому отсутствие configstore нельзя считать причиной падения.

[Ф] `rmt_storage` в рабочем состоянии не печатает ошибок про UIO `oem_data` (в отличие от 18.1-версии из старых отчётов). В `quarantine/flash-system.img` файл `/system/vendor/bin/rmt_storage` побайтно равен `known-good\modem\rmt_storage.stock` (`ff614564…`). Следовательно, в рабочей системе использовался stock `rmt_storage`, а не 18.1-вариант; 18.1-вариант не надо накатывать поверх.

[Ф] `debug_autoreboot.rc` в рабочем логе (строки файла по сообщениям init): `early-boot` — строки 1–2 (`write /sys/kernel/boot_adsp/boot 1`), строка 93 (rmt/rfs), действия на строках 97, 108 и 111, а внутри действия 108 — команда `mount bind` на строке 110; `post-fs-data` — строка 45 (sensors); `boot` — строки 53, 65 (`start logcat_to_cache3`). `mount bind /system/bin/adbd /apex/com.android.adbd/bin/adbd` (строка 110) **завершился ошибкой `mount() failed: No such device`** (`logcat.txt:1711`). `adbd` при этом стартовал (`logcat.txt:2309`).

[Ф] В рабочем логе зафиксированы права/режим init: `init.recovery.qcom.rc` не импортируется (не ошибка), SELinux permissive, `/system` смонтирован, `/data` и `/cache` смонтированы, `/data` не зашифрован (fstab bring-up: `ro.crypto.state=unsupported`).

### 2.2. Почему это была «ручная смесь», а не образ

[Ф] `quarantine/flash-system.img` — это Yota-сборка того же fingerprint (Dec 15 07:37:47, base) с SystemUI stock. Но в её `/system/vendor/etc/init` **нет** audio/health/keymaster/sensors/vndservicemanager/debug rc/yota-early-perms, а в рабочем логе они есть. В её `/system/vendor/bin/hw` нет `android.hardware.audio.service`, `health@2.1-service`, `keymaster@3.0-service`, `sensors@1.0-service`; в рабочем логе эти сервисы запускались.

[Ф] `18.1-work/system.img` — **OnePlus One (bacon)**: `ro.build.fingerprint=oneplus/bacon/A0001:5.0.2/LRX22G/YNG1TAS0YL:user/release-keys`, `lineage_bacon-userdebug 11 RQ3A.211001.001 2c8b243f5a`, сборка `Thu Aug 25 02:39:26 UTC 2022`; vendor-rc — `init.bacon.rc`, `fstab.bacon`. Это источник vendor-HAL (audio, configstore, health, keymaster, usb и т.д.), но не Yota-система.

[И] Рабочая `/system` = база `flash-system.img` + вручную добавленные файлы. Документированного полного списка overlay в workspace нет; в `known-good/system/` лежит только `18.1-work-system.img`. Локальный файл `18.1-work/system.img` не содержит `debug_adb.rc` и `/system/bin/adbd`, его SHA совпадает с `known-good`, значит установка `debug_adb.rc`/legacy adbd на устройство была выполнена уже после флеша, поверх, и в образ не вошла (см. §5.4).

### 2.3. Таблица артефактов known-good

| Артефакт | Hashes/размер | Статус по фактам |
|---|---|---|
| `boot/dkgetrandom2.img` | SHA `6ea8aabb…7ac22`; 11 579 392 | **verified pre-incident**; DKernel #9; QCDT = stock Yota dt.img (`8a6c9a8a…`) |
| `system/18.1-work-system.img` | SHA `71ab0fff…87967e`; 1 388 314 624 | внутри bacon, не Yota; как «система для восстановления» непригоден; как донор vendor — да |
| `systemui-stock/` | APK `00225479…`, odex `abe11aec…`, vdex `42c2b3f1…` | исходный stock из базы; вероятно и есть рабочий набор 15:44 |
| `systemui-active/` | APK `e2767478…`, odex `23f92c57…`, vdex `f2a452b5…` | кандидат; собран 15:58, в 15:44 работать не мог |
| `recovery/recovery_twrp_yd201_alpha2.img` | SHA `82e9b401…`; 16 494 592 | verified |
| `modem/rmt_storage.stock` | SHA `ff614564…`; 27 764 | verified; совпадает с base |
| `root/su` | SHA `b1e96752…` | debug only |
| `epd/*` | — | candidates |
| `quarantine/flash-system.img` | SHA `744dd8b5…` | база без vendor; как full system — не использовать |

[Ф] `quarantine/flash-system.img` и `quarantine/incomplete-flash-system.img` — два одинаковых файла (одинаковый SHA-256 `744dd8b5…`).

### 2.4. Что собой представляла рабочая `/system` (минимальный состав overlay по логу)

Минимум, который [Ф] следует из лога и чего нет в базе:

```
/system/vendor/etc/init/android.hardware.audio.service.rc
/system/vendor/etc/init/android.hardware.health@2.1-service.rc
/system/vendor/etc/init/android.hardware.keymaster@3.0-service.rc
/system/vendor/etc/init/android.hardware.sensors@1.0-service.rc
/system/vendor/etc/init/vndservicemanager.rc
/system/vendor/etc/init/debug_autoreboot.rc
/system/vendor/etc/init/yota-early-perms.rc
/system/bin/adbd (legacy; в base и 18.1-work отсутствует)
/system/vendor/bin/rfs_access
+ бинарники и библиотеки, нужные audio/health/keymaster/sensors/vndservicemanager
```

[Ф] `vndservicemanager` в base отсутствует, а в рабочем логе стартовал (rc парсился). В base уже есть cas/gnss/graphics/media/memtrack/rild и stock rmt_storage.

[И] Полный файловый список overlay (библиотеки, init rc, настройки) не сохранён; часть файлов (sensors HIDL, debug rc, EPD) бралась не из bacon-образа, а из исходников/сборки. Поэтому «собрать overlay из 18.1-work» можно только приближённо; для точного восстановления нужен бэкап.

---

## 3. Что изменялось после 15:44 и что этого достаточно

### 3.1. Хронология

| Время | Действие | Результат/доказательство |
|---|---|---|
| 15:44:12 / 15:43:54 | Последний подтверждённый UI: OLED-скриншот, EPD active-pin; `boot_completed=1` | known-good лог; работали EpdShellService и GPSTest |
| 15:58–15:59 | Собран `systemui-active` APK/odex/vdex | `flash/systemui-active` |
| 16:01–16:02 | `systemui-active`, `current-systemui-backup` | — |
| ~17:03 | Попытка заменить SystemUI через «неправильный» путь `/system/system_ext` (самоссылка); затем реальный `/system/system/system_ext/priv-app/SystemUI`; бэкап `bad-systemui-backup` | В архиве `bad-systemui-backup` = stock hashes |
| 17:11 | Восстановлен stock SystemUI из `flash/system.img` | `systemui-stock` = stock hashes |
| после 17:11 | Отключён/удалён `debug_autoreboot.rc` | больше нет adbd-bind/logcat/ранних сервисов |
| ~17:30–17:48 | Прошит `flash/system.img` (неполный vendor) | `stock-restore-boot/last_kmsg` — bootloop |
| 18:00–18:29 | Прошит `18.1-work/system.img`; попытки boot с `dkgetrandom2`, `boot-fix`, `boot-181work-dtb`; 18.1-work/boot.img — «dtb not found» | ADB не появился; Android-лога нет; `18.1work-boot/last_kmsg` — TWRP |

[И] Точное время, когда именно был отключён `debug_autoreboot.rc` и был ли Android-boot между отключением и флешем `flash/system.img`, по логам не установить. Флеш `flash/system.img` и `18.1-work/system.img` — точно были (условия задачи + mtime артефактов). 

### 3.2. Ошибка с путём `/system/system_ext`

[Ф] В базовом образе (и в 18.1-work) корневые симлинки имеют абсолютные цели:
- `/system_ext -> /system/system_ext`
- `/vendor -> /system/vendor`
- `/product -> /system/product`

[И] В Android (корень раздела = `/`) они разрешаются правильно. В TWRP, где этот же раздел смонтирован как `/system`, путь `/system/system_ext` указывает на сам симлинк: `/system/system_ext -> /system/system_ext` — самоссылка. Поэтому push в `/system/system_ext/...` через TWRP либо даёт `ELOOP`, либо не туда; «настоящие» каталоги в TWRP — `/system/system/system_ext` и `/system/system/vendor`. Это же относится к vendor и к любому файлу в `/system/vendor` при работе из TWRP.

[И] Неудачная запись через самоссылку, скорее всего, вообще не изменила файлы; но если какие-то команды выполнялись из Android (где `/system_ext` валиден) и писали в тот же inode, это могло быть неочевидно. Лога этих операций нет. Тем не менее на 17:03 в бэкапе лежит **stock-набор**, что говорит, что SystemUI на тот момент не был заменён на active.

### 3.3. SystemUI: что на самом деле изменилось

Подробно — `extracted/systemui/systemui-comparison.md`.

- [Ф] `bad-systemui-backup`, `quarantine/bad-systemui`, `known-good/systemui-stock` и SystemUI внутри `quarantine/flash-system.img` — **один и тот же stock-набор** (`00225479… / abe11aec… / 42c2b3f1…`). В workspace нет сохранённого «несогласованного» набора APK/odex/vdex. Метаданные о `bad-systemui = mismatch` по факту не подтверждаются.
- [Ф] Active vs stock: одинаковый размер APK (27 122 998) и одинаковый список 3270 записей; отличаются только `classes.dex` (+52 байта), `META-INF` подписи. Строковый состав dex тот же; `BroadcastSourceInfoHandler` есть в обоих.
- [Ф] Класс `com.android.settingslib.bluetooth.BroadcastSourceInfoHandler` отсутствует в runtime settingslib (warning) в обоих случаях; это не свидетельство поломки active-сборки.
- [И] Правка SystemUI минимальна и не создаёт новых зависимостей от отсутствующих классов. Следовательно, она не объясняет bootloop; максимум — UI-дефект.
- [Ф] Active-набор создан в 15:58–15:59, позже последней рабочей загрузки 15:44. [И] Следовательно, в 15:44 active-набор работать не мог; наиболее вероятный рабочий набор — stock из базы (другого SystemUI-варианта в workspace нет). «Откат на stock» был правильным по цели.
- [Г] Если сразу после восстановления stock (до флеша system) устройство всё же не загрузилось, возможные причины: неверные права/контекст файлов после TWRP-push, несогласованность odex/vdex на устройстве, удаление `debug_autoreboot.rc`, состояние `/data`/`/cache`. Проверить это уже нельзя без лога той попытки.

### 3.4. Достаточность изменений

| Изменение после 15:44 | Может ли объяснить текущий отказ | Доказательство |
|---|---|---|
| Неудачный push SystemUI через самоссылку | Нет/не доказано; вероятно no-op | симлинки образа; 17:03-бэкап = stock |
| Push active SystemUI в реальный путь | Нет доказательств; минимальная правка кода; классы/строки те же | `dex_diff`; ClassNotFound в обоих |
| Восстановление stock SystemUI | Само по себе — нет; это было правильное состояние | hashes = base |
| Отключение `debug_autoreboot.rc` | **Да для ADB и раннего железа**: пропадают boot_adsp, rmt/rfs, sensors/audio, modem load, logcat, adbd bind | known-good лог, строки rc |
| `flash/system.img` (неполный vendor) | **Да, доказано**: SF exit 1 → restart zygote; audio/keymaster not found; отсутствуют HAL, бывшие в рабочей системе | `stock-restore-boot/last_kmsg` |
| `18.1-work/system.img` | **Да, доказано**: чужой bacon; нет init.qcom.rc/fstab.qcom под qcom → нет mount_all /data; с boot-181work нет fstab вообще | build.prop, listing vendor, fstab/init |
| `boot-181work-dtb` | **Да**: нет fstab ни в ramdisk, ни в DT | ramdisk listing + поиск в dt |
| `wipe cache/dalvik` | Нет; только дольше первая загрузка | — |
| `/data` не тронута | Нет оснований считать её причиной | логов ошибок данных нет |

[И] **Основная причина текущего состояния — флеши system-образов.** SystemUI-инцидент был поводом, но не он определяет текущую незагружаемость: к моменту попыток загрузки с `dkgetrandom2`/`boot-fix` на устройстве уже стоял чужой bacon-system, а до этого — неполный Yota-base без overlay.

### 3.5. Тождество логов и что они покрывают

[Ф] `stuck-after-systemui/logcat.txt` и `18.1work-boot/logcat.txt` имеют **одинаковый SHA-256** (`C63E8627…`, 656 051 байт). `logcat2/3` — те же логи, снятые позже по размеру; последовательность продолжают те же события 09:00–09:02. Значит, при сборе в `18.1work-boot` это всё ещё старый `/cache`-лог, а не лог новой загрузки.

[Ф] Лог заканчивается событиями 09:02:03; в нём SystemUI стартовал и `OnBootPhase_1000` достигнут. Это **удачная** загрузка. Судя по строкам init (`debug_autoreboot.rc`, `yota-early-perms.rc`, SystemUI `/system/system_ext/...`), это последняя рабочая конфигурация, а не состояние с прошитым 18.1-work или base-only.

[Ф] `stuck-after-systemui/last_kmsg` и `18.1work-boot/last_kmsg` начинаются с `Linux version 3.4.0-g922ab0da-01909-gf0039b1 … May 23 2015` (stock 6.0.1 kernel), содержат `init: could not import file '/init.recovery.qcom.rc'`, `scontext=u:r:recovery`, `adbd used greatest stack depth` и `Restarting system with command ''` — это сессии **TWRP**, а не Android. Они не содержат лога неудачной Android-загрузки. `/proc/last_kmsg` был перезаписан следующей загрузкой TWRP.

[Ф] `stock-restore-boot/last_kmsg` — наоборот, Android-init-лог (похож на `/proc/last_kmsg` Android-загрузки), с отсутствующими vendor HAL и циклами `surfaceflinger` → `zygote`. Он относится к попытке загрузки с неполным vendor (или другому раннему повреждённому состоянию); точную привязку ко времени установить нельзя, но он хорошо объясняет поведение неполной системы и не содержит `debug_autoreboot.rc`.

[Ф] `bootloop/last_kmsg` (15:18) — Android-init-лог с похожими отсутствующими HAL; хронологически **до** подтверждённой удачной загрузки 15:44 и не является логом инцидента 17:03+. Использовать его как доказательство текущей причины нельзя.

[И] Поскольку Android-лог после 17:03 отсутствует, нельзя утверждать, что устройство «не загружалось» после восстановления stock SystemUI до флеша system. Текущая незагружаемость после флешей объяснена, а самый первый момент после 17:03 — нет.

---

## 4. Почему 18.1-work + возможные boot не доходит до ADB

### 4.1. 18.1-work — это bacon, а не Yota

[Ф] `18.1-work/system.img`: `lineage_bacon-userdebug 11 ... 2c8b243f5a`, fingerprint `oneplus/bacon/...`, 2022-08-25; vendor/init/fstab — bacon; единственный hardware-init — `init.bacon.rc`; fstab — `fstab.bacon`.

[Ф] `18.1-work/boot.img` — bacon boot: kernel `50496354…`, ramdisk `666b7372…` (xz), хвост 225 280 байт = bacon dt.img (QCDT v2, 4 записи), cmdline `androidboot.hardware=bacon`. [Ф] В Yota bootloader-е нет подходящего DTB в этом QCDT → отсюда «dtb not found».

### 4.2. boot-181work-dtb: fstab отсутствует и в ramdisk, и в DT

[Ф] `boot-181work-dtb` собран из kernel+ramdisk `18.1-work/boot.img` и хвоста `dkgetrandom2` (Yota stock dt.img, SHA `8a6c9a8a…`); cmdline исправлен на qcom/permissive. Но:
- в ramdisk (xz cpio) только `debug_ramdisk`, `dev`, `init`, `mnt`, `proc`, `sys` — **`fstab.qcom` нет**;
- в Yota dt.img **нет** `android,fstab` / `firmware/android/fstab` (0 вхождений);
- в bacon dt.img есть узел `firmware/android/fstab` (фрагмент с `android,fstab` и `android,system`).

[И] Первый stage init не имеет fstab → не монтирует `/system` (и не находит system init) → Android не стартует, `adbd` не запускается. Это достаточное объяснение того, что `boot-181work-dtb` не даёт ADB, независимо от данных.

### 4.3. dkgetrandom2 / boot-fix + 18.1-work: hardware=qcom и отсутствующий init.qcom.rc

[Ф] В Yota ramdisk есть `/fstab.qcom` (в dkgetrandom2 и boot-fix). Обе сборки имеют cmdline `androidboot.hardware=qcom`. `init.rc` импортирует `/vendor/etc/init/hw/init.${ro.hardware}.rc`. Для `qcom` это `init.qcom.rc`.
[Ф] В `18.1-work/system.img` в `/vendor/etc/init/hw` есть только `init.bacon.rc`, `init.qcom-common.rc`, `init.qcom.power.rc`, `init.qcom.usb.rc`. **`init.qcom.rc` нет.** Также в `/system/etc/init/hw` нет альтернативного `init.qcom.rc`.

[Ф] В Yota-base `/vendor/etc/init/hw/init.qcom.rc` — именно он делает:
```
on fs
    mount_all /vendor/etc/fstab.qcom --early
on late-fs
    mount_all /vendor/etc/fstab.qcom --late
```
[Ф] В bacon `init.bacon.rc` аналогично делает `mount_all /vendor/etc/fstab.bacon --early/--late`; generic `system/etc/init/hw/init.rc` **не** содержит `mount_all` (только комментарии и триггеры `fs`/`late-fs`).
[Ф] `fstab.qcom` в Yota-ramdisk изначально имеет `first_stage_mount` только для `/system`; `/data`, `/cache`, `/persist`, `/firmware` — latemount и должны монтироваться `mount_all` из vendor init.

[И] При загрузке 18.1-work с dkgetrandom2/boot-fix:
1. first-stage монтирует `/system` (fstab.qcom из ramdisk);
2. second-stage читает bacon-system `/system/etc/init/hw/init.rc`, тот пытается импортировать `/vendor/etc/init/hw/init.qcom.rc` — файла нет;
3. соответственно не выполняется `mount_all` для `/data`/`/cache`/`/persist`/`/firmware`;
4. `/data` не смонтирован → `system_server`/zygote не могут нормально стартовать, загрузка не завершается, ADB (если и появится) не даёт нормального shell.

Это объясняет «не доходит до ADB» и не требует гипотезы о downgrade данных. С data-несовместимостью могут быть вторичные проблемы, но до них дело не доходит из-за несмонтированной `/data`.

[И] `boot-fix` имеет тот же Yota ramdisk/fstab, что и `dkgetrandom2`, и тот же qcom cmdline; следовательно, с 18.1-work у него та же причина отказа (init.qcom.rc). Его отличие — другой kernel (7 198 632 байт, SHA `845d3135…`) и другой DT-хвост (`816e9a21…`, 5 836 800 байт). С 18.1-work он не проверялся как «рабочий»; причина отсутствия ADB та же.

[И] Для диагностики (не для восстановления) можно было бы положить в 18.1-work `/vendor/etc/init/hw/init.qcom.rc` с `mount_all /vendor/etc/fstab.bacon --early/--late` и импортом `init.qcom-common.rc`, но это всё равно bacon-userspace на Yota; ожидать EPD/сенсоров/модема и совместимости данных нельзя.

### 4.4. ADB и legacy adbd

[Ф] В рабочем логе bind `/system/bin/adbd -> /apex/com.android.adbd/bin/adbd` на early-boot **упал** (`mount() failed: No such device`), но `adbd` стартовал (APEX-версия). Значит, утверждение «ADB требуeт именно этого bind» требует уточнения: в проверенной рабочей загрузке этот bind не сработал, а ADB-процесс был. Возможно, bind делался позже вручную или работал APEX-adbd; в логе этого не видно.

[Ф] В `18.1-work/system.img` (и в базе) нет `/system/bin/adbd`. Legacy adbd, на который ссылается `debug_adb.rc`, в образ не входит; он был установлен на устройство отдельно. При повторном флеше `18.1-work/system.img` его не будет.

[Ф] В `stuck-after-systemui`/`18.1work-boot` логах состояние USB/ADB после загрузки не видно: эти `last_kmsg` — TWRP, а logcat — старая удачная загрузка. Отсутствие ADB после 17:03 не задокументировано.

[И] Для «минимального debug_adb.rc» опасно использовать источник `/sbin/adbd`: это путь TWRP-ramdisk, в Android его нет. Источник должен быть `/system/bin/adbd` (legacy-бинарник), и его надо включить в образ. Если bind на early-boot снова не сработает, нужен post-boot вариант/иной способ; проверять по `mount | grep adbd`, `readlink /proc/$(pidof adbd)/exe` и `adb devices`.

### 4.5. Прочие факторы (не основные)

- [И] `18.1-work` release-keys vs Yota test-keys и `/data` от другой сборки: вторичный риск (подписи/версии системных приложений). Проверять только после того, как система реально дойдёт до `/data`. Не доказано, что это блокирует загрузку; в любом случае до этого дело не доходит из-за fstab/init.
- [И] data downgrade: не доказан; wipe не требуется.
- [И] DTB/kernel: у `dkgetrandom2` проверенный Yota kernel/DTB; у `boot-181work-dtb` bacon kernel/ramdisk+Yota DTB — сам по себе тоже сомнителен по железу (тачскрин/EPD/камера), но до этого не доходит из-за fstab.
- [И] `debug_autoreboot.rc` отсутствует в 18.1-work; на Yota-базе без overlay нет boot_adsp/rmt/rfs/sensors/audio и logcat_to_cache, поэтому даже успешная загрузка не даст того bring-up и не оставит лога. Это объясняет, почему нет новых логов после флешей.

---

## 5. Минимальное восстановление без wipe данных и без отката кода

### 5.1. Принципы

1. **Не проводить wipe `/data`.** Нет ни одного подтверждённого признака несовместимости данных; все установленные причины — в boot/system. Данные (и приложения) сейчас целы.
2. **Не прошивать** `flash/system.img`, `incomplete-flash-system.img`, `18.1-work/system.img`, `18.1-work/boot.img` как финальные.
3. **Boot — только `dkgetrandom2.img`** (проверенный pre-incident). `boot-181work-dtb` не имеет fstab; `18.1-work/boot.img` — bacon DTB.
4. **Сначала сохранить состояние**, потом менять. Текущая `/system` (18.1-work + уже установленные на устройстве `debug_adb.rc`/legacy adbd) и `/data` должны быть забэкаплены до любых флешей.
5. Точное восстановление 15:44 возможно только при наличии полного pre-incident `/system` (TWRP backup/образ). В workspace его нет; найти его на устройстве/внешнем носителе — первый шаг.

### 5.2. Ранжирование вариантов

**(0) Полный pre-incident backup `/system` (идеальный, минимальный по изменениям).**  
Если на устройстве (внутренняя память/TWRP backup) или на ПК есть полный образ/бэкап `/system` рабочего состояния 15:44 (с overlay и debug rc), то:
- сделать TWRP backup текущего `/data` и `/system` (сохранить как «текущее»);
- восстановить boot `dkgetrandom2` и этот `/system`;
- проверить stock SystemUI (0022…) в `/system/system/system_ext/priv-app/SystemUI` (TWRP-путь);
- boot.  
Данные не трогать. Это единственный путь, восстанавливающий **то же самое** состояние, а не реконструкцию. В workspace такого бэкапа нет — его нужно поискать на устройстве/внешнем носителе.

**(a) Восстановить только исходный SystemUI.**  
- Недостаточно сейчас: `/system` уже заменён на 18.1-work; одного SystemUI мало. 
- Как часть восстановления — обязательно: в известной хорошей системе 15:44 (до 15:58) active-набор работать не мог; наиболее вероятен stock. Когда Yota-система будет восстановлена, ставьте stock-набор `00225479… / abe11aec… / 42c2b3f1…` (именно все три файла; odex/vdex — в `oat/arm`), а не active.
- Файлы для TWRP: `/system/system/system_ext/priv-app/SystemUI/SystemUI.apk`, `/system/system/system_ext/priv-app/SystemUI/oat/arm/SystemUI.odex`, `.vdex`; владелец/права как у исходных (APK/odex 0644 root:root? Проверить по базовому образу: в образе APK uid 0 gid 0, mode 0644; odex/vdex uid 0 gid 0, mode 0644). SELinux permissive, но контекст лучше сохранить. Восстановление делать при загрузке в TWRP и немедленно проверить hashes на устройстве.
- Если бы не было флешей system, это был бы правильный минимальный откат; но после флешей он не возвращает рабочий `/system`.

**(b) Полный 18.1-work system + «matching boot/DTB».**  
- **Не рекомендуется как восстановление.** 18.1-work — bacon; его «родной» boot — bacon, с bacon DTB и `hardware=bacon`; на Yota bootloader он даёт «dtb not found». `boot-181work-dtb` (Yota DTB) не имеет fstab. `dkgetrandom2`+18.1-work не монтирует `/data` из-за отсутствующего `init.qcom.rc`. 
- Как временный диагностический стенд возможен только после ручной правки vendor-init (например, `init.qcom.rc` с `mount_all fstab.bacon`), но это не last known-good, не сохраняет EPD/сенсоры/модем и создаёт риск для `/data` (release-keys vs test-keys, версии пакетов). Для возврата к работе не использовать.

**(c) Пересобрать полный system из актуального дерева (рекомендуется, если бэкапа нет).**  
- Сохраняет месяцы работы: собирается текущий device/vendor/kernel, а не откат к Dec 15; единственное, что «старше», — это возврат boot к проверенному `dkgetrandom2` (его kernel/DTB уже проверены).
- Обязательно: в собранной системе должны быть (а) Yota `init.qcom.rc` и fstab (соответствующие SAR), (б) `/system` с EPD/сенсорами/gnss/EPD-приложениями, (в) повторно наложен минимальный vendor-overlay из 18.1-work (audio/health/keymaster и т.п.) и custom-файлы (debug rc, adbd, vndservicemanager, sensors HAL), (г) правильные owner/mode/SELinux-контексты.
- Это не «минимально быстро», но детерминированно и без потери данных. Перед флешем обязательно проверить: fingerprint должен быть `YotaPhone/lineage_yotaphone2/...:userdebug/test-keys` (не `oneplus/bacon`), в `/system/vendor/etc/init` присутствуют audio/health/keymaster/sensors/vndservicemanager, в `/vendor/etc/init/hw` — `init.qcom.rc`, fstab корректный.
- Поскольку текущий продукт, по условиям задачи, содержит неполный vendor, сборка «как есть» не даст overlay: нужно повторить установку HAL-ов (как это было сделано для 15:44) или включить их в дерево/скрипт overlay, затем зафиксировать это в репозитории, чтобы не терять снова.
- Если пересборка меняет `init`/ramdisk/fstab, нужен и новый boot из этого же дерева: ramdisk должен содержать `fstab.qcom` (first-stage для system), cmdline — `hardware=qcom`/`selinux=permissive`, а в хвост надо положить Yota `dt.img` (как в `dkgetrandom2`). До проверки нового boot использовать проверенный `dkgetrandom2`; не использовать bacon-ramdisk без fstab. Совместимость ramdisk `init` с пересобранным system-init обязательна к проверке (в рабочем состоянии она была).

**(d) Wipe data.**  
- Не доказан; не делать. Wipe может понадобиться только если после восстановления корректной системы логи покажут устойчивую несовместимость пакетов/подписей/шифрования, а данные уже забэкаплены. Сейчас это не вариант «минимального восстановления», а крайняя мера. Wipe не исправит отсутствие fstab/init.qcom.rc/неполный vendor.

### 5.3. Рекомендуемая последовательность (если нет полного pre-incident бэкапа)

**Шаг 0. Проверить hashes и зафиксировать исходники (на ПК).**

```powershell
Get-FileHash Repo\lineage-base\known-good\boot\dkgetrandom2.img -Algorithm SHA256
# ожидается 6ea8aabb790bf74d1b0a00ad15dad397054b6006e54c62ff6050693e3457ac22
Get-FileHash Repo\lineage-base\known-good\recovery\recovery_twrp_yd201_alpha2.img -Algorithm SHA256
# ожидается 82e9b40188f4c2cbfcd00e0387e874e9af5723c6fe2a173f42562d4dd8ba663d
```

**Шаг 1. Загрузить TWRP (не флешить recovery).**

```powershell
fastboot devices
fastboot boot Repo\lineage-base\known-good\recovery\recovery_twrp_yd201_alpha2.img
```

**Шаг 2. Немедленно сохранить всё, что может быть перезаписано.**

В TWRP:
- сделать Backup (Boot, System, Data) на внешний носитель или `adb pull` (как минимум Data);
- скопировать в сохранение текущие `/system`-модификации:
  - `/system/system/vendor/etc/init/debug_adb.rc` (или как он называется на устройстве) и любые `debug_*`;
  - `/system/system/bin/adbd` (legacy);
  - `/cache/logcat*` (все три);
  - `/proc/last_kmsg` — **до** первого reboot из TWRP (иначе перезапишется);
- сохранить также `/system/system/system_ext/priv-app/SystemUI` (текущий набор) для разбора; 
- проверить `/data/system/packages.xml`, `/data/system/users/0`, `/data/misc`, `/data/app`, `/data/media` — они должны быть в бэкапе.

Напоминание: в TWRP реальные пути — `/system/system/...`, а не `/system/vendor`/`/system/system_ext` (это самоссылки).

**Шаг 3. Прошить проверенный boot.**

```powershell
fastboot flash boot Repo\lineage-base\known-good\boot\dkgetrandom2.img
```

**Шаг 4. Вернуть рабочий `/system`.**

- Если найден полный pre-incident бэкап: восстановить его (TWRP Restore или `fastboot flash system`), не трогая data. Если восстанавливается только `/system` и в нём SystemUI не stock — заменить на stock-набор (три файла, §5.2a) с корректными путями/правами.
- Если бэкапа нет: собрать новый образ по (c) и прошить его через TWRP (Install Image в раздел System) или `fastboot flash system <образ>`. Для `fastboot` предпочтительно использовать sparse-образ (как `flash-system.img`); raw-образ можно преобразовать в sparse на ПК. Не прошивать `flash-system.img`/`18.1-work` как есть.

**Шаг 5. Порядок проверки до полной уверенности.**

1. STOCK SystemUI на месте (hashes).
2. boot `dkgetrandom2`; не менять.
3. Загружаться; если нет UI/ADB — не перезагружать в TWRP несколько раз, а сразу считать `/proc/last_kmsg` (через имеющийся debug adb/лог или TWRP) и сохранять.
4. Проверить debug-rc: adbd bind, logcat_to_cache, boot_adsp, rmt/rfs, sensors/audio. Помнить: в рабочем логе ранний bind legacy-adbd **не сработал** — проверять фактически, а не считать, что он есть.

**Шаг 6. После успешной загрузки — закрепить состояние.**

- TWRP backup Boot+System+Data в отдельный набор с датой; сохранить `getprop`/`dumpsys`/hashes;
- сохранить полный `/system` (образ) в known-good и в локальный архив; перестать полагаться на «живые» правки `/system`;
- обновить метаданные (см. §7) и закоммитить; **push не делать** (по условию).

### 5.4. Как не потерять ADB и текущий debug setup

- Текущий `debug_adb.rc` и `/system/bin/adbd` — **не в образах** `18.1-work`/`flash-system.img`. Перед любым флешем их надо вытащить через TWRP и сохранить. После флеша image-а их придётся вернуть в новый образ/на устройство.
- Не используйте `/sbin/adbd` как источник в Android: `/sbin` — это TWRP ramdisk. В Android legacy adbd лежит в `/system/bin/adbd` (в base его нет; в workspace есть `flash/adbd.legacy`, SHA `1f15ee7b…`).
- В рабочем логе `mount bind /system/bin/adbd /apex/com.android.adbd/bin/adbd` на `early-boot` упал с `No such device`; `adbd` всё равно стартовал. Поэтому:
  - проверьте, действительно ли на вашей сборке нужен именно legacy-bind (сначала `getprop init.svc.adbd`, `adb devices` без него);
  - если нужен — применяйте его в момент, когда `/apex/com.android.adbd` уже активирован, и проверяйте результат по `mount | grep adbd`; при неудаче пробуйте `on boot`/post-boot;
  - не считайте строку из `debug_autoreboot.rc` гарантированно рабочей: в логе она не сработала.
- Для отладки сохраните/восстановите минимальный логгер в `/cache` (`logcat_to_cache*`); без него при следующем сбое опять не будет логов. Путь `/cache/logcat*` — то, что читалось в TWRP; убедитесь, что сервис стартует в `on boot` и пишет туда.
- `WITH_ADB_INSECURE`/`persist.sys.usb.config=adb`, `ro.adb.secure=0` — только на время bring-up (как и раньше); в релиз не тащить.
- Проверьте, что `debug_autoreboot.rc`/`yota-early-perms.rc`/`init.qcom.rc` не конфликтуют: `yota-early-perms` должен выполняться, а не дублироваться; `init.qcom.rc` должен монтировать fstab и поднимать qmuxd/netmgrd/loc_launcher; `debug_autoreboot.rc` — только добавки (adbd bind, logcat, boot_adsp, ранние sensors/audio/rmt, modem load), как в рабочем логе. В идеале перенести эти шаги в `init.qcom.rc` и убрать debug-файл, как рекомендовано в `docs\yota-bootorder\REPORT.md`.

### 5.5. Что делать с текущим `/system` (18.1-work) прямо сейчас

- Не перезаписывать его новым `18.1-work` image: это удалит `debug_adb.rc`/legacy adbd, установленные поверх.
- Не пытаться «починить» его копированием `init.bacon.rc -> init.qcom.rc` как финальное решение; это не Yota-система.
- Для доступа к `/data` он не нужен: TWRP читает `/data` и без Android. Поэтому сохранение данных не зависит от загрузки 18.1-work.

---

## 6. Чек-лист проверки после восстановления

### 6.1. Boot и платформа

- `adb devices` видит устройство (после при необходимости ручного legacy-bind).
- `adb shell getprop sys.boot_completed` → `1`.
- `adb shell getprop ro.build.fingerprint` → `YotaPhone/lineage_yotaphone2/yotaphone2:11/RQ3A.211001.001/<build>:userdebug/test-keys` (не `oneplus/bacon`).
- `adb shell getprop ro.hardware` → `qcom`; `getprop ro.crypto.state` → `unsupported` (для bring-up).
- `adb shell dumpsys activity activities | grep -i mResumedActivity` — лаунчер/UI.
- `logcat -d -b crash` пуст; `logcat -d | grep -E 'FATAL EXCEPTION|AndroidRuntime|Watchdog'` — без boot-петли.
- `adb shell df -h /data` — `/data` смонтирован, размер/данные на месте.
- `adb shell ls /data/system/users/0` — пользовательские данные на месте.

### 6.2. SystemUI

- `pidof com.android.systemui` возвращает pid; `dumpsys activity processes | grep -i systemui`.
- `dumpsys package com.android.systemui | grep -E 'versionName|codePath|versionCode'`; path `/system/system_ext/priv-app/SystemUI` (в Android).
- На устройстве сверить SHA-256: `/system/system_ext/priv-app/SystemUI/SystemUI.apk` = `00225479…`; `.../oat/arm/SystemUI.odex` = `abe11aec…`; `.vdex` = `42c2b3f1…` (stock). Если вы намеренно тестируете active — пометьте это отдельно, не как known-good.
- `logcat -d | grep -i -E 'systemui.*(crash|fatal|died)|ClassNotFoundException.*BroadcastSourceInfoHandler'` — допустим только известный warning, не цикл падений.
- UI отрисовывается на OLED, шторка/навигация работают.

### 6.3. EpdShellService / EPD

- `dumpsys activity services | grep -i -E 'epdshell|EpdShellService'`; `ps -A | grep -i epd`.
- `dumpsys activity processes | grep -i yota.epdshell`.
- Приложение `com.yota.epdshell` (YotaEpdShellProto) запускается, active-only pin виден на EPD (повторить тот же тест, что 15:43:54).
- EPD-устройство/ноды: `ls /dev | grep -i epd` (или соответствующие sysfs), `dmesg | grep -i -E 'epd|s1d13522'` — без ошибок probe.
- При наличии `epd-manager` — процесс работает; UI EPD (статус-бар/навбар/замок) отображается.

### 6.4. ADB / legacy adbd

- `getprop init.svc.adbd` → `running`; `ps -A | grep adbd`.
- `getprop sys.usb.state` / `sys.usb.config`; `getprop persist.sys.usb.config` — согласованы (для bring-up `adb`).
- Если используется bind: `mount | grep -i adbd` показывает bind; `readlink /proc/$(pidof adbd)/exe` / `/proc/<pid>/maps` указывают на нужный legacy-бинарник; `sha256sum /system/bin/adbd` = `1f15ee7b…` (или ваш проверенный).
- **Обязательно:** перезагрузить устройство и снова проверить `adb devices` без ручных команд. Только это доказывает, что adbd-обход закреплён в образе.
- `ls -l /system/bin/adbd` существует (в base его нет).

### 6.5. SIM / RIL / модем

- `getprop gsm.sim.state` → `READY` (или LOADED); `getprop gsm.operator.alpha`/`gsm.operator.numeric` не пусты.
- `dumpsys telephony.registry | grep -E 'mServiceState|mSimState|mOperatorAlphaLong'`.
- `ps -A | grep -E 'rild|qmuxd|netmgrd|rmt_storage|rfs_access'` — живы, не циклически перезапускаются.
- `ls -l /dev/smdcntl0` (или соответствующий QMI-порт) есть.
- `dmesg`/`logcat` без `pil-q6v5-mss`/watchdog/SSR-петель; `getprop gsm.version.baseband`/`ro.baseband` осмысленные.
- SIM: `dumpsys phone`; исходящий/входящий звонок или хотя бы регистрация в сети.

### 6.6. Vendor HAL / сенсоры / GPS / audio

- `getprop init.svc.vendor.audio-hal` = running; `getprop init.svc.health-hal-2-1` = running; `getprop init.svc.vendor.keymaster-3-0` = running; `getprop init.svc.vendor.sensors-hal-1-0` = running; `getprop init.svc.vendor.gnss_service` = running.
- `dumpsys sensorservice` — список сенсоров не пуст; GPSTest ловит спутники/фикс (при наличии модема).
- `logcat -d | grep -E 'audio-hal|health-hal|keymaster|sensors-hal'` — без повторяющихся падений.
- `adb shell service list | grep -E 'android.hardware.(audio|health|keymaster|sensors|gnss)'`.

### 6.7. Регресс EPD/сенсоров/кода

- Убедиться, что в сборке остались последние изменения EPD/сенсоров (не откат к Dec 15); проверить EPD-приложение/active pin, датчики в приложении, GPS, звук (если ожидается), модем.
- После успеха обновить known-good метаданные и checksums.

---

## 7. Метаданные known-good и публикация

### 7.1. Найденные несоответствия, которые надо исправить

1. `known-good/system/18.1-work-system.img` и `metadata.json` называют его «Full system/vendor image from 18.1-work; candidate». По сути это **bacon (OnePlus One)** 18.1 за 2022-08-25, не Yota. Статус «candidate» вводит в заблуждение: это донор vendor-HAL, а не восстановимая система. Рекомендация: перенести в donor/quarantine (или явно описать), не использовать как recovery.
2. `quarantine/bad-systemui` (и `flash/bad-systemui-backup`) по файлам **равны stock** и `systemui-stock`. Утверждение «mismatched APK/odex/vdex» не подтверждается. Рекомендация: либо удалить/переименовать запись, либо честно написать «сохранённый набор = stock; исходный mismatched-набор не сохранён». Проверить, не был ли каталог перезаписан после 17:03.
3. `quarantine/flash-system.img` и `quarantine/incomplete-flash-system.img` — один и тот же файл (одинаковый SHA), дублирование. Указать это в метаданных.
4. В `metadata.json` у `system/18.1-work-system.img` стоит `verification_scope` «flashed 2026-12-17, boot not confirmed»; после нашего разбора это не просто «не подтверждено», а «несовместимый девайс по build.prop/vendor» — статус должен это отражать.
5. В `known-good/README.md` локального `Repo\lineage-base` сказано, что «полный system-image из 18.1-work залит, но ADB не проверен»; надо добавить, что 18.1-work — не Yota и что полного рабочего system-образа нет.
6. `docs/yota-bootorder/REPORT.md` (15:14) описывает рабочую смесь; после инцидента её надо дополнить ссылкой на этот отчёт.
7. В `known-good/README.md` (и локальном, и в публикации) написано, что для ADB нужен bind legacy adbd на `/apex/com.android.adbd/bin/adbd` и что нельзя отключать `debug_autoreboot.rc`/bind до восстановления ADB. По факту в последней удачной загрузке этот bind **не сработал** (`No such device`), а `adbd` стартовал. Утверждение и инструкцию нужно уточнить: зафиксировать, что именно проверено, где реально лежит legacy-adbd (`/system/bin/adbd`, в образах его нет) и как bind проверялся/делался позже. Также зафиксировать, что `/sbin/adbd` — путь TWRP, а не Android.

### 7.2. Что добавить/обновить после успешного восстановления

В `Yota2_LineageOS_18` (и в локальном `Repo\lineage-base\known-good` — отдельно, по его правилам):

- `known-good/system/<new>.img` — **полный** восстановленный образ `/system` (или его документированная сборка); SHA-256, размер, происхождение (commit/сборка), список overlay (какие файлы/пакеты добавлены), подтверждение `boot_completed=1`, SystemUI, EpdShellService, SIM/RIL.
- `known-good/metadata.json`:
  - новый артефакт `system` со `status: verified` (после проверки), `verification_scope: post-recovery <дата>`, `size_bytes`, `sha256`;
  - `boot/dkgetrandom2.img` оставить verified (pre-incident), при желании добавить «re-verified after recovery»;
  - исправить записи про 18.1-work, bad-systemui, дубли flash-system;
  - добавить поле/заметку про `recovery_boot` и `vendor_overlay` (список/манифест) — иначе снова потеряется.
- `known-good/CHECKSUMS.sha256` — перегенерировать, включить только артефакты полного локального набора; проверить `known-good/scripts/verify.ps1`.
- `known-good/README.md`, `MANIFEST.md`, `STATUS.md`, корневые `README.md`, `PUBLISHING.md` — обновить статусы и описание (18.1-work — донор; полного образа до инцидента не было; 15:44 — base+overlay; где лежит полный восстановленный образ).
- Добавить санитизированный `docs/yota-recovery/REPORT.md` и `extracted/` (без логов/бинарников) в публикацию, если принято решение публиковать этот разбор; обновить `docs/README.md`.
- Коммиты — в публикацию с историей (`git add`, `git commit`), push не выполнять. В local `Repo` — свои коммиты, если он под git. Крупные образы/логи в git не добавлять (политика репозитория).

### 7.3. Проверка перед коммитом

```powershell
# в Yota2_LineageOS_18\known-good
.\scripts\verify.ps1
# или вручную
Get-Content .\CHECKSUMS.sha256
Get-FileHash .\system\<new>.img -Algorithm SHA256
```

Согласовать размеры/хеши с `metadata.json`; `README/MANIFEST/STATUS` не должны противоречить `metadata.json`. Проверить, что .img/APK/logs не попали в git (`.gitignore`, `git status`).

---

## 8. Пробелы в доказательствах и что добрать в следующий раз

1. **Лог неудачной Android-загрузки после 17:03 отсутствует.** Оба `last_kmsg` — TWRP. В следующей попытке:
   - до перезагрузки в TWRP считать `/proc/last_kmsg` и `/sys/fs/pstore/*` (если есть) через работающий debug-adb/логгер или через TWRP как можно раньше;
   - не делать подряд две загрузки TWRP: каждая перезаписывает last_kmsg;
   - включить `logcat_to_cache`/serial console или `dmesg` в `/cache`, чтобы иметь лог даже без Android UI.
2. **Нет полного образа рабочей `/system` 15:44** и нет полного списка overlay. Искать TWRP-бэкапы/копии на устройстве, ПК, внешнем носителе. Если найдутся — это приоритет 0.
3. **Нет точного содержимого `debug_autoreboot.rc`** (только номера строк/команды из лога). При восстановлении собрать его заново из лога или заменить на чистые `init.qcom.rc`-действия.
4. **Текущее состояние разделов устройства неизвестно** (какие boot/system фактически на флеше после всех попыток). После входа в TWRP: сохранить `fastboot getvar all`, `sha256sum` boot/system, `ls`/hashes ключевых файлов; не полагаться на предположения.
5. **Данные не проверялись.** Если после восстановления корректной системы будут ошибки PackageManager/подписей — только тогда анализировать data; не начинать с wipe.

---

## Приложение A. Файлы в `extracted/`

- `HASHES.txt` — полные SHA-256 образов, секций boot и SystemUI.
- `boot/boot-analysis.md` — boot-заголовки/ramdisk/DTB/fstab.
- `system/system-images.md` — состав и свойства flash-system.img / 18.1-work / рабочей системы.
- `systemui/systemui-comparison.md` — active vs stock vs bad.
- `logs/known-good-boot-excerpt.txt`, `logs/known-good-systemui-excerpt.txt` — выдержки последней удачной загрузки.
- `logs/incomplete-vendor-bootloop-excerpt.txt` — bootloop неполного vendor.
- `logs/last-kmsg-identities.txt` — доказательство, что last_kmsg = TWRP.
- `config/*` — init/fstab/early-perms из образов и backup.
- `README.md` — описание extracted.

## Приложение B. Быстрые команды для TWRP (напоминание о путях)

```sh
# В TWRP /system — это смонтированный раздел system.
# Реальные пути:
ls -l /system/system/vendor/etc/init
ls -l /system/system/system_ext/priv-app/SystemUI
# /system/vendor и /system/system_ext в TWRP — самоссылки, не использовать.
```

Проверяемые hashes SystemUI (stock) на устройстве:
`0022547989fc7a1a53c3e11b52ca06c5cfad1b5cd411256d8adc2bd2dde42d8e` (APK),
`abe11aecec21e338eec915f5bd7b829a5147d6917340cff7ba90049162edd2be` (odex),
`42c2b3f169b0572415afd75894e9151ea817051571e2443f1617519c8394e779` (vdex).

Проверяемый boot: `dkgetrandom2.img`, SHA `6ea8aabb790bf74d1b0a00ad15dad397054b6006e54c62ff6050693e3457ac22`.

TWRP: `recovery/recovery_twrp_yd201_alpha2.img`, SHA `82e9b40188f4c2cbfcd00e0387e874e9af5723c6fe2a173f42562d4dd8ba663d`.

---

**Итог:** текущая незагружаемость объясняется прошитыми system-образами: неполный Yota-base без overlay и чужой bacon-образ с несовместимыми boot/fstab/init. SystemUI-правка не является доказанной причиной. Для минимального восстановления без wipe: сначала TWRP-бэкап `/data` и текущей `/system`; boot — `dkgetrandom2`; system — либо полный pre-incident бэкап, либо (если его нет) пересборка из актуального дерева с повторным vendor-overlay; не использовать `18.1-work` и `flash-system.img` как финальные; после успеха закрепить known-good метаданные и полный образ, чтобы инцидент не повторился.
