# Скрипты для контрибьюторов

Скрипты в этом каталоге автоматизируют подготовку окружения и сборку
LineageOS 18.1 для YotaPhone 2 (YD201). Они не содержат LineageOS, ядро,
vendor blobs или готовые образы; они не прошивают устройство.

Это неофициальный проект, не связанный с Yota Devices и The LineageOS Project.
Подробный ручной маршрут и ограничения — в [docs/BUILD.md](../docs/BUILD.md).

## Быстрый старт

Выполняйте команды в WSL2/Linux, в клоне репозитория, расположенном в ext4
(не в `/mnt/...`):

```bash
bash tools/doctor.sh
bash tools/bootstrap.sh --vendor-src /path/to/vendor --yes
bash tools/build.sh
bash tools/verify.sh
```

- `--yes` разрешает `bootstrap.sh` запустить `install-deps.sh`, если `doctor.sh`
  сообщил о нехватке apt-пакетов. Может потребоваться пароль `sudo`.
- Если vendor blobs нет, уберите `--vendor-src`: сборка продолжится без
  GNSS/QMI/Adreno-блобов. Флаг `--require-vendor` требует vendor tree.
- `build.sh` по умолчанию собирает `bootimage systemimage`. Запуск
  `bootstrap.sh` без `--yes` ничего не устанавливает: сначала нужно вручную
  выполнить `tools/install-deps.sh`.

## Скрипты

| Скрипт | Назначение |
|---|---|
| `doctor.sh` | Проверка окружения, read-only |
| `install-deps.sh` | Установка apt-пакетов на Ubuntu 22.04 |
| `bootstrap.sh` | doctor → install-deps (с `--yes`) → setup-tree |
| `setup-tree.sh` | `repo init/sync`, device tree, патчи, ядро, vendor |
| `sync-device.sh` | Копирование device tree из репозитория в дерево сборки |
| `build.sh` | `breakfast` + `mka` выбранных целей |
| `verify.sh` | Проверка наличия `boot.img`/`system.img` |
| `common.sh` | Общие функции; подключается через `source`, не запускается отдельно |

У каждого скрипта есть `--help`.

### `doctor.sh`

```bash
bash tools/doctor.sh [--tree DIR] [--vendor-src DIR]
```

Проверяет Linux/WSL, Ubuntu 22.04, архитектуру x86_64, пользователя,
CPU/RAM, свободное место, apt-пакеты, команды, Java, состояние дерева сборки,
наличие device tree, ядра, vendor tree и применённых патчей. Ничего не
изменяет.

Код возврата `0` — жёстких ошибок нет; `1` — нужно исправить окружение.
Отсутствие vendor blobs — предупреждение, а не ошибка.

### `install-deps.sh`

```bash
bash tools/install-deps.sh [--dry-run]
```

Устанавливает проверенный набор пакетов для Ubuntu 22.04 x86_64 через
`apt-get` и требует `sudo` (или запуска от root). Не устанавливает WSL,
Ubuntu, `adb`/`fastboot`, LineageOS, ядро и vendor blobs. На других
дистрибутивах останавливается с сообщением.

### `bootstrap.sh`

```bash
bash tools/bootstrap.sh [--tree DIR] [--vendor-src DIR] \
  [--require-vendor] [--skip-sync] [--jobs N] [--yes] [--dry-run]
```

Выполняет `doctor.sh`; при ошибке и наличии `--yes` запускает
`install-deps.sh`, затем повторяет проверку. После успешной проверки
запускает `setup-tree.sh` с переданными параметрами.

`--dry-run` ничего не устанавливает и не скачивает — показывает план.

### `setup-tree.sh`

```bash
bash tools/setup-tree.sh [--tree DIR] [--vendor-src DIR] \
  [--require-vendor] [--skip-sync] [--jobs N] [--dry-run]
```

Что делает:

1. создаёт каталог дерева и делает `repo init` для LineageOS 18.1;
2. запускает `repo sync` (кроме `--skip-sync`);
3. выполняет `git lfs pull` для `external/chromium-webview`;
4. идемпотентно применяет патч `system/core`
   (`tools/patches/init-msm8974-platform-subsystem.patch`);
5. копирует `device/yota/yotaphone2` из репозитория в дерево сборки
   (`rsync --delete` — локальные изменения в этой копии будут перезаписаны);
6. клонирует ядро с закреплённого коммита
   `9398c289398271234957ea91a5774fcfc56ce4b1` (ветка
   `Marshmallow_09/08/2017`), применяет `kernel-yota.patch` и копирует
   `yotaphone2_defconfig` в `arch/arm/configs/`;
7. при наличии `--vendor-src`/`VENDOR_SRC` копирует vendor tree.

Если vendor tree не задан, выводится предупреждение и сборка продолжается.
`--require-vendor` превращает это в ошибку до начала длинного `repo sync`.

После ручного `repo sync` снова запустите `setup-tree.sh`, чтобы вернуть
патчи и device tree: `repo sync` может перезаписать `system/core`.

### `sync-device.sh`

```bash
bash tools/sync-device.sh [--tree DIR] [--device-repo DIR] [--dry-run]
```

Копирует `device/yota/yotaphone2` из репозитория в дерево сборки через
`rsync --delete`. Источник истины — клон репозитория; коммитьте изменения в
нём, а затем синхронизируйте. Локальные правки в
`<tree>/device/yota/yotaphone2` будут перезаписаны.

### `build.sh`

```bash
bash tools/build.sh [--tree DIR] [--jobs N] [--log FILE] [--dry-run] [target ...]
```

Без целей собирает `bootimage systemimage`:

```bash
bash tools/build.sh
bash tools/build.sh bootimage
bash tools/build.sh epd-manager YotaEpdShellProto
bash tools/build.sh bacon
```

`mka bacon` может остановиться на OTA-этапе из-за `TARGET_NO_RECOVERY`
(recovery-раздел устройства слишком мал); образы `boot.img`/`system.img` при
этом уже могут быть собраны. Лог по умолчанию пишется в
`~/.cache/yota2-lineage/build-<дата>.log` (переопределяется `--log` и
`YOTA2_LOG_DIR`).

### `verify.sh`

```bash
bash tools/verify.sh [--tree DIR]
```

Проверяет наличие и размер `boot.img` и `system.img`, выводит сведения об
остальных образах и предупреждает, если в `out/` остался старый
`recovery.img`. Ничего не хеширует и не прошивает.

## Переменные окружения

| Переменная | Значение |
|---|---|
| `YOTA2_BUILD_TREE` | Путь к дереву сборки (приоритетнее `ANDROID_BUILD_TOP`) |
| `ANDROID_BUILD_TOP` | Путь к дереву, если установлен в текущей оболочке |
| `VENDOR_SRC` | Путь к `vendor/yota/yotaphone2` |
| `SYNC_JOBS` | Число потоков `repo sync`, по умолчанию 4 |
| `MIN_FREE_GB` | Минимальное свободное место, по умолчанию 100 GiB |
| `KERNEL_URL`, `KERNEL_BRANCH`, `KERNEL_COMMIT` | Переопределение источника ядра |
| `YOTA2_LOG_DIR` | Каталог логов `build.sh` |

По умолчанию дерево сборки: `~/android/lineage-18.1`.

## Окружение и внешние данные

- Нужны **WSL2 + Ubuntu 22.04** или нативный Linux x86_64. Скрипты не умеют
  включать WSL, устанавливать Ubuntu или увеличивать диск.
- Нужны **сеть**, `sudo` и около 150 ГБ свободного места в ext4. `repo sync`
  и первая сборка занимают часы.
- `tools/install-deps.sh` ставит apt-пакеты, но **не** ставит `adb`/`fastboot`
  и не скачивает vendor blobs.
- Vendor blobs не входят в репозиторий. Их можно поискать в локальном архиве,
  на устройстве (`/system/vendor`, `/vendor/lib` через `adb shell`) или в
  тематических сообществах, например в
  [теме 4pda](https://4pda.to/forum/index.php?showtopic=797643&st=5940#entry107596664).
  Рабочий vendor tree проекта собран из LineageOS 18.1 bacon (msm8974), не из
  стоковой 6.0.1; смешивать версии QMI нельзя. Проверяйте права и SHA-256.
- Скрипты **не прошивают** телефон. Подготовка устройства (резервная копия,
  TWRP, разблокировка, отладка ADB, `adb`/`fastboot`) и прошивка описаны в
  [Readme.1st.ru.md](../Readme.1st.ru.md) и
  [docs/BUILD.md](../docs/BUILD.md#9-прошивка-и-проверка-на-устройстве).

## Для агентов

- Сначала `doctor.sh`; при нехватке пакетов — `bootstrap.sh --yes` или
  `install-deps.sh`.
- `--dry-run` показывает план без изменений; `--help` есть у всех скриптов.
- Агенту стоит считать код возврата и читать лог `build.sh`; не пытаться
  автономно скачивать проприетарные blobs или прошивать устройство без
  явного подтверждения владельца.
- Перед сборкой сверяйтесь с `Readme.1st.*.md` и `docs/BUILD.md`; после
  `repo sync` повторно запускайте `setup-tree.sh`.

## Частые проблемы

- **`python: not found`** — не установлен `python-is-python3`; запустите
  `install-deps.sh`.
- **`repo: command not found`** — установите зависимости или активируйте
  окружение Ubuntu 22.04.
- **Мало места / дерево в `/mnt`** — перенесите клон и дерево в ext4 внутри
  WSL; `setup-tree.sh` откажется работать в `/mnt`.
- **WebView стал LFS-указателем** — `setup-tree.sh` выполняет `git lfs pull`;
  если делали вручную, повторите в `external/chromium-webview`.
- **Нет `yotaphone2-vendor.mk`** — неполный vendor tree или не тот каталог;
  повторите `--vendor-src`.
- **Сборка падает на OTA** — это известное ограничение `TARGET_NO_RECOVERY`;
  используйте `boot.img`/`system.img` и проверяйте `verify.sh`.
- **В `out/` остался старый `recovery.img`** — не прошивайте его; текущая
  конфигурация recovery не собирает.

См. также [docs/BUILD.md](../docs/BUILD.md) — там описаны ручные шаги,
требования к диску/CPU и известные проблемы ядра/ADSP/QMI.
