# Сборка LineageOS 18.1 для YotaPhone 2 (YD201)

Инструкция для разработчиков, которые подключаются к проекту. Она описывает
рабочий маршрут сборки на WSL2 (Ubuntu 22.04) / Linux: подготовку окружения,
получение дерева LineageOS, подключение device tree, ядра и vendor blobs,
сборку образов и типичные ошибки.

> **Быстрый старт и автоматизация:** для человека — [Readme.1st.ru.md](../Readme.1st.ru.md)
> ([English](../Readme.1st.en.md)); описание скриптов —
> [tools/README.ru.md](../tools/README.ru.md)
> ([English](../tools/README.en.md)). Ниже — ручной маршрут и объяснение того,
> что эти скрипты делают.

> **Статус порта — ранний bring-up.** На дереве автора образы собирались
> (2026-12-14…15), но готового загружаемого ROM нет: см.
> [STATUS.md](../STATUS.md). Успешная сборка ≠ подтверждённая загрузка устройства.

## Что лежит в репозитории, а что нужно получить отдельно

В этом репозитории есть снимок `device/yota/yotaphone2/` и документация. В нём
**нет**:

- дерева сборки LineageOS 18.1 (`.repo`, `build/`, `frameworks/`, `system/` …);
- исходников ядра (`kernel/yota/yotaphone2`);
- vendor tree с проприетарными blobs (`vendor/yota/yotaphone2`);
- готовых образов и бинарников (см. [known-good/README.md](../known-good/README.md)).

Дерево сборки и ядро получаются отдельно (ниже). Рабочий vendor tree проекта
(`vendor/yota/yotaphone2`) собран из LineageOS 18.1 `bacon` (msm8974) vendor
image; в публичном репозитории его нет. Для своей сборки получите его из
доверенного архива владельца проекта или из соответствующего эталонного образа
с проверкой прав. Не добавляйте vendor blobs в публичный репозиторий.

## 1. Требования

| Ресурс | Минимум / рекомендация |
|---|---|
| ОС | Windows 11 + WSL2 (Ubuntu 22.04) или Linux. Сборка на Windows не поддерживается |
| Диск | Желательно ≥ 150 ГБ свободно в ext4 внутри WSL (минимум для дерева — около 100 ГБ) |
| CPU | 4+ ядра желательно; на 2 ядрах полная сборка может занять 5+ часов |
| RAM | 16 ГБ минимум, 32 ГБ рекомендуется |
| Сеть | `repo sync` скачивает десятки ГБ; первая сборка идёт часами |

Ориентир по месту: `.repo` ≈ 20–25 ГБ, рабочие деревья ≈ 25–30 ГБ,
`out/` ≈ 15–20 ГБ, ccache (опционально) ≈ 10–50 ГБ.

## 2. WSL2: установка и где держать дерево

В PowerShell (администратор):

```powershell
wsl --install -d Ubuntu-22.04
wsl --set-default-version 2
wsl -l -v
```

WSL-диск (`ext4.vhdx`) по умолчанию создаётся на `C:`. Если там мало места,
перенесите дистрибутив на диск с запасом (пример — `D:`):

```powershell
# WSL >= 2.1
wsl --manage Ubuntu-22.04 --move D:\WSL\Ubuntu-22.04

# Старый способ
wsl --export Ubuntu-22.04 C:\wsl-ubuntu.tar
wsl --import Ubuntu-22.04 D:\WSL\Ubuntu-22.04 C:\wsl-ubuntu.tar --version 2
```

При export/import проверьте пользователя по умолчанию в `/etc/wsl.conf`
(`[user] default=...`) и после переноса выполните `wsl --shutdown`.

Дерево `~/android/lineage-18.1` должно лежать в ext4 внутри WSL, **не** в
`/mnt/c` или `/mnt/e`: на NTFS сборка медленнее и ломаются права/регистр.

## 3. Зависимости сборки

В WSL (Ubuntu 22.04):

```bash
sudo apt-get update
sudo apt-get install -y \
  bc bison build-essential ccache curl flex g++-multilib gcc-multilib \
  git git-lfs gnupg gperf imagemagick lib32readline-dev lib32z1-dev \
  libelf-dev liblz4-tool libsdl1.2-dev libssl-dev libxml2 libxml2-utils \
  lzop pngcrush rsync schedtool squashfs-tools xsltproc zip zlib1g-dev \
  repo python3 ca-certificates libncurses5 libtinfo5 \
  openjdk-11-jdk-headless python-is-python3

git lfs install
```

Этот набор использован на проверенной машине (Ubuntu 22.04). На других
дистрибутивах имена пакетов могут отличаться. `python-is-python3` нужен, чтобы
`python` был доступен (иначе `breakfast`/`mka` падают на `python: not found`).
JDK 11 установлен для утилит сборки; сам Android собирается prebuilt-компиляторами.
Проверка:

```bash
nproc
free -h
df -h ~
```

## 4. Получение LineageOS 18.1

```bash
mkdir -p ~/android/lineage-18.1
cd ~/android/lineage-18.1

repo init -u https://github.com/LineageOS/android.git -b lineage-18.1 \
  -g default,-mips,-darwin
repo sync -c -j8 --force-sync --no-clone-bundle --no-tags
```

После синхронизации проверьте LFS-файл WebView (известная проблема — вместо APK
приходит 133-байтный pointer):

```bash
git -C external/chromium-webview lfs pull
ls -lh external/chromium-webview/prebuilt/arm/webview.apk
file external/chromium-webview/prebuilt/arm/webview.apk   # ожидается Zip archive
```

## 5. Клонирование и подключение этого репозитория

Сделайте клон этого репозитория внутри WSL (в ext4), например:

```bash
mkdir -p ~/yota2
cd ~/yota2
git clone https://github.com/lxkzncff/Yota2_LineageOS_18.git
```

Если репозиторий ещё не опубликован, используйте свой форк или локальную копию.
Дальше:

```bash
DEVICE_REPO=~/yota2/Yota2_LineageOS_18
BUILD=~/android/lineage-18.1
```

### 5.1. Device tree

```bash
rsync -a --delete "$DEVICE_REPO/device/yota/yotaphone2/" \
  "$BUILD/device/yota/yotaphone2/"
```

Именно этот каталог — исходники, которые нужно менять при разработке. Не
редактируйте копию в дереве сборки как основную: после правок в репозитории
синхронизируйте её тем же `rsync` и коммитьте в `$DEVICE_REPO`.

### 5.2. Патч `system/core` для first-stage mount на ядре 3.4

Для загрузки с ядром 3.4 нужен патч, который исправляет поиск platform-устройства
в `init` (подробности — [docs/yota-bootorder/REPORT.md](yota-bootorder/REPORT.md)).
Он лежит в `tools/patches/`:

```bash
cd "$BUILD"
PATCH="$DEVICE_REPO/tools/patches/init-msm8974-platform-subsystem.patch"

if git -C system/core apply --reverse --check "$PATCH" 2>/dev/null; then
  echo "patch already applied"
else
  git -C system/core apply "$PATCH"
fi
```

`repo sync` может откатить/перезаписать `system/core`; после синхронизации
патч нужно применить заново.

## 6. Ядро

Исходники ядра в репозиторий не входят. Используется публичное дерево
`domnescu/android_kernel_yotaphone2`, ветка `Marshmallow_09/08/2017`
(проверенный коммит `9398c289398271234957ea91a5774fcfc56ce4b1`, ядро 3.4).

```bash
cd "$BUILD"
git clone -b 'Marshmallow_09/08/2017' \
  https://github.com/domnescu/android_kernel_yotaphone2.git \
  kernel/yota/yotaphone2
git -C kernel/yota/yotaphone2 checkout \
  9398c289398271234957ea91a5774fcfc56ce4b1

# патч для сборки современным тулчейном:
#   * timeconst.pl: удалённый в Perl >= 5.22 defined(@array);
#   * include/asm-generic/fcntl.h: backport O_TMPFILE (нужен bionic/gralloc).
patch -p1 -d kernel/yota/yotaphone2 \
  < "$DEVICE_REPO/tools/patches/kernel-yota.patch"

# defconfig устройства должен лежать в дереве ядра
cp device/yota/yotaphone2/kernel/yotaphone2_defconfig \
   kernel/yota/yotaphone2/arch/arm/configs/yotaphone2_defconfig
```

`TARGET_KERNEL_SOURCE := kernel/yota/yotaphone2` и
`TARGET_KERNEL_CONFIG := yotaphone2_defconfig` уже заданы в
[BoardConfig.mk](../device/yota/yotaphone2/BoardConfig.mk).

> **Не копируйте ядро через Windows/NTFS.** В исходниках есть файлы, различающиеся
> только регистром (`xt_CONNMARK.h` и `xt_connmark.h`); NTFS не может хранить оба,
> и `headers_install` падает. Клонируйте/распаковывайте ядро внутри WSL (ext4).
> Если исходники есть только на Windows, переносите их через `git archive`.

## 7. Vendor blobs

Для GNSS/QMI и GPU/дисплея нужен `vendor/yota/yotaphone2` с prebuilt-блобами
(каталоги `proprietary/` + `yotaphone2-vendor.mk`). В публичном репозитории его
нет. Рабочий vendor tree проекта собран из LineageOS 18.1 `bacon` (msm8974)
vendor-образа (это не стоковый Yota 6.0.1). Получите его из локального архива
владельца проекта или извлеките аналогичным образом из эталонного образа,
соблюдая права на распространение. Ссылки на конкретные архивы — в
[§13](#13-источники-загрузок). Затем:

```bash
VENDOR_SRC=/path/to/vendor/yota/yotaphone2
rsync -a --delete "$VENDOR_SRC/" "$BUILD/vendor/yota/yotaphone2/"
```

`device.mk` подключает vendor-дерево через `inherit-product-if-exists`, а
`BoardConfig.mk` — через `-include .../BoardConfigVendor.mk`. Без vendor-дерева
сборка может пройти, но в образ не попадут GPS HAL, `qmuxd`/`netmgrd`/
`loc_launcher`, QMI-библиотеки и Adreno/EGL-блобы — это не целевая конфигурация
устройства. Не коммитьте vendor blobs в публичный репозиторий.

## 8. Сборка

```bash
cd "$BUILD"
source build/envsetup.sh
breakfast yotaphone2        # или: lunch lineage_yotaphone2-userdebug

# полная сборка (может идти часами)
mka bacon -j"$(nproc)"
```

Для получения только образов без OTA-этапа:

```bash
mka bootimage systemimage -j"$(nproc)"
```

Известное ограничение: `TARGET_NO_RECOVERY := true` (recovery-раздел YD201 — 16 МБ,
recovery 18.1 туда не помещается). Из-за этого на завершающем этапе `mka bacon`
пакет OTA не собирается/сборка может остановиться с ошибкой `no_recovery=true`.
**Это ожидаемо.** Образы к этому моменту уже лежат в
`out/target/product/yotaphone2/`:

- `boot.img` (ядро + ramdisk + dt);
- `system.img` (system/vendor);
- `dt.img`, `ramdisk.img`, `cache.img`, `userdata.img`;
- OTA-`*.zip` отсутствует по указанной причине.

`recovery.img` в текущей конфигурации не собирается; если в `out/` остался
старый `recovery.img` от предыдущих сборок — не используйте его.

Пример ускоренной сборки отдельных модулей при разработке:

```bash
mka epd-mirror EpdMirror -j"$(nproc)"
mka epd-manager YotaEpdShellProto -j"$(nproc)"
```

`epd-manager` и `YotaEpdShellProto` уже включены в `PRODUCT_PACKAGES` в
`device.mk`; собирать их в одиночку можно для быстрой проверки изменений.

## 9. Прошивка и проверка на устройстве

- Загрузчик должен быть разблокирован; проверка: `fastboot devices`.
- Образы текущей сборки:
  ```bash
  fastboot flash boot out/target/product/yotaphone2/boot.img
  fastboot flash system out/target/product/yotaphone2/system.img
  fastboot reboot
  ```
- Прошивка recovery из текущей сборки не предусмотрена; для ремонта используйте
  проверенные образы из [known-good/README.md](../known-good/README.md) со сверкой
  SHA-256. Ничего из quarantine не прошивайте.
- Текущее device tree включает `WITH_ADB_INSECURE := true` и
  `persist.sys.usb.config=adb` (отладка на этапе bring-up), а cmdline —
  `androidboot.selinux=permissive`. Перед релизом это нужно отключать.
- Состояние загрузки/отладки может быть нерабочим даже при успешной сборке:
  смотрите [STATUS.md](../STATUS.md) и
  [docs/yota-bootorder/REPORT.md](yota-bootorder/REPORT.md). Сборка образа не
  означает, что телефон загрузится.

## 10. Как добавить функционал

1. Сделайте ветку/форк этого репозитория.
2. Код устройства лежит в `device/yota/yotaphone2/`:
   - `device.mk` — состав продукта (`PRODUCT_PACKAGES`, копирование файлов);
   - `BoardConfig.mk` — платформа, разделы, ядро, SELinux;
   - `epd/` — EPD-демон/приложение и прототип `YotaEpdShell`;
   - `bootlog/`, `sensors_mock/` — отладочные модули;
   - `gps/`, `rootdir/`, `configs/` — конфиги и init.
3. Для нового модуля добавьте `Android.bp`/`Android.mk` и модуль в
   `PRODUCT_PACKAGES` в `device.mk` (пример — `epd-mirror`, `EpdMirror`,
   `epd-manager`, `YotaEpdShellProto`).
4. Синхронизируйте device tree в дерево сборки, соберите нужную цель:
   `mka <module>`, `mka systemimage`, `mka bootimage` или полный `mka bacon`.
5. Изменения в kernel оформляйте патчем в `tools/patches/` (или отдельно
   обсудите их в задаче) и не забывайте, что при `repo sync` их нужно применять
   заново.
6. Проверьте на устройстве, зафиксируйте результат в `STATUS.md` и при
   необходимости — в отчёте `docs/<тема>/REPORT.md`.
7. В коммит не попадают: `*.img`, APK/odex/vdex, `*.so`, vendor blobs, логи,
   дампы, ключи, личные пути. Проверяйте `git status` и `.gitignore`.

Полезные документы:

- [README.md](../README.md) — обзор проекта и ограничения;
- [STATUS.md](../STATUS.md) — что проверено/кандидат/quarantine;
- [docs/README.md](README.md) — индекс исследовательских отчётов;
- [known-good/README.md](../known-good/README.md) — артефакты и SHA-256;
- [docs/yota-bootorder/REPORT.md](yota-bootorder/REPORT.md) — загрузка,
  first-stage, SELinux/USB-проблемы.

## 11. Известные проблемы

| Симптом | Причина / решение |
|---|---|
| `python: not found` | установить `python-is-python3` |
| `webview.apk` слишком маленький / не собирается WebView | `git lfs pull` в `external/chromium-webview` |
| `timeconst.pl`: `syntax error ... defined(@array)` | применить `tools/patches/kernel-yota.patch` |
| `O_TMPFILE` undeclared (`gralloc.msm8974`) | тот же патч ядра (backport `fcntl.h`) |
| `headers_install`: нет `xt_CONNMARK.h` | не переносить ядро через NTFS/Windows; клон/архив внутри WSL |
| `recovery.img too large` | `TARGET_NO_RECOVERY := true` уже включён; recovery не собираем |
| `mka bacon` падает на OTA `no_recovery=true` | ожидаемо; используйте `boot.img`/`system.img` |
| `init` не находит `by-name/system` на ядре 3.4 | применить патч `system/core` из §5.2 |
| проверка ELF падает на prebuilt `qmuxd`/`netmgrd`/`loc_launcher` | в рабочем vendor-дереве для этих prebuilt отключён `LOCAL_CHECK_ELF_FILES`; проверьте свой vendor tree |
| после `repo sync` пропал патч | применить патч заново |
| сборка прошла, но телефон висит на заставке | это не ошибка сборки; см. STATUS и `docs/yota-bootorder/REPORT.md` |

## 12. Чек-лист перед первой сборкой

- [ ] WSL2 Ubuntu 22.04, зависимости из §3 установлены.
- [ ] Достаточно места на ext4, дерево не на `/mnt/*`.
- [ ] `repo sync` завершён, `external/chromium-webview` LFS подтянут.
- [ ] Device tree из этого репозитория синхронизирован в дерево сборки.
- [ ] Патч `system/core` применён.
- [ ] Ядро нужной ветки/коммита в `kernel/yota/yotaphone2`, патчи применены,
      defconfig скопирован.
- [ ] Vendor blobs (если доступны) лежат в `vendor/yota/yotaphone2`.
- [ ] `breakfast yotaphone2` проходит; собраны `boot.img` и `system.img`.
- [ ] Результат проверки записан в `STATUS.md`; бинарники и логи не в git.

## 13. Источники загрузок

Файлы ниже не входят в репозиторий. Они скачивались для эталонной базы
(`lineage-base/` в рабочем дереве проекта); после загрузки сверяйте SHA-256.

### LineageOS bacon (OnePlus One, msm8974)

Официальной сборки LineageOS для `yotaphone2` нет. В проекте как эталон
используются архивные nightly для `bacon` (та же платформа msm8974). Из них,
в частности, собран GNSS/QMI/Adreno vendor tree `vendor/yota/yotaphone2`.

| Файл | Источник | SHA-256 |
|---|---|---|
| `lineage-18.1-20220825-nightly-bacon-signed.zip` | [archive.org item](https://archive.org/details/lineageos-18.1-bacon), [ZIP](https://archive.org/download/lineageos-18.1-bacon/20220825/lineage-18.1-20220825-nightly-bacon-signed.zip) | `886d21c0376d99c7a1300d7342aeda2d89790d84c850af9c4f0828a499a7d4a0` |
| `lineage-18.1-20220825-recovery-bacon.img` | [recovery-bacon.img](https://archive.org/download/lineageos-18.1-bacon/20220825/lineage-18.1-20220825-recovery-bacon.img) | `32931bf93ead3eb0b5584912736d850e8fbf14da82a1c798f1aaf9d28ab644a4` |

Проверка:

```bash
sha256sum lineage-18.1-20220825-nightly-bacon-signed.zip
# сверьте вывод с таблицей
```

Для 18.1 отдельного `.sha256` в item нет — используйте значение из таблицы.
SHA-256 в таблице сверены с локально загруженными файлами.

### Google USB Driver

- `usb_driver_r13-windows.zip` — [Google Android USB Driver r13](https://dl.google.com/android/repository/usb_driver_r13-windows.zip),
  SHA-256 `360b01d3dfb6c41621a3a64ae570dfac2c9a40cca1b5a1f136ae90d02f5e9e0b`.
  Нужен только для установки драйвера на Windows; для сборки не требуется.

### Прочие файлы `lineage-base`

- `kernel-yota.tar.gz` не скачивался отдельно: он собран из локального клона
  `domnescu/android_kernel_yotaphone2` (`git archive`). Источник клона —
  <https://github.com/domnescu/android_kernel_yotaphone2>, ветка
  `Marshmallow_09/08/2017`.
- Каталоги `18.1-gps`, `18.1-boot`, `18.1-work` —
  локальная распаковка и анализ перечисленных архивов, а не отдельные загрузки.

### Стоковые архивы Yota

Стоковые прошивки и утилиты Yota (6.0.1, TWRP, yotaflasher и др.) в
`lineage-base/` не входят, но использовались в исследованиях. Набор
прошивок опубликован в archive.org item
[`yotafirmwareru`](https://archive.org/details/yotafirmwareru), например
[`Firmware_RU.zip`](https://archive.org/download/yotafirmwareru/Firmware_RU.zip).
В сообществе также есть тема 4pda «YotaPhone 2 — Официальные прошивки»:
<https://4pda.to/forum/index.php?showtopic=797643&st=5940#entry107596664>.
Это внешние источники, не официальный канал проекта; перед использованием
сверяйте SHA-256 и права на распространение.
