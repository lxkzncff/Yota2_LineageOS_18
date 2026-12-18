# С чего начать

Перед вами **неофициальный проект на базе LineageOS 18.1** для YotaPhone 2
(YD201, Snapdragon 801 / MSM8974). Это ранний этап bring-up, а не готовый ROM:
прошивка текущей сборки может не загрузиться, а действия с устройством могут
привести к потере данных. Актуальный статус — в [STATUS.md](STATUS.md).

Проект не связан с Yota Devices и The LineageOS Project и не одобрен ими.

## Что нужно перед стартом

- **Компьютер:** Windows 11 + WSL2 с Ubuntu 22.04 (проверенный вариант) или
  нативный Linux x86_64. Сборка на Windows не поддерживается.
- **Ресурсы:** около 150 ГБ свободного места **внутри WSL ext4** (не в
  `/mnt/e`), 16 ГБ RAM, желательно 4+ ядра и несколько часов времени.
- **Сеть и `sudo`:** `repo sync` скачивает десятки ГБ; `apt` требует прав
  администратора.
- **Исходники ядра:** скрипт скачает их сам с закреплённого публичного коммита.
- **Vendor blobs:** в репозитории их нет. Нужен `vendor/yota/yotaphone2` с
  GNSS/QMI/Adreno-блобами. Где искать:
  - на уже установленном совместимом образе — проверить `/system/vendor` и
    `/vendor/lib` через `adb shell` (помните, что там может лежать только часть
    файлов и не тот набор версий);
  - в локальном архиве владельца проекта или в тематических сообществах,
    например в [теме 4pda о прошивках YotaPhone 2](https://4pda.to/forum/index.php?showtopic=797643&st=5940#entry107596664);
  - рабочий набор этого проекта собран из **LineageOS 18.1 bacon** (msm8974),
    а не из стоковой 6.0.1; не смешивайте QMI-библиотеки разных версий.
  - используйте только файлы, на которые у вас есть права; не коммитьте vendor
    blobs и не выкладывайте их в публичный репозиторий.
- **Телефон:** сделайте резервную копию данных (TWRP-бэкап и/или
  `adb pull /sdcard`), установите TWRP/проверенное recovery, разблокируйте
  загрузчик, включите отладку по USB, подготовьте `adb`/`fastboot` (platform-tools)
  и зарядите батарею.

> Прошивка в скрипты не входит и не автоматизируется. Перед прошивкой прочитайте
> раздел 9 [docs/BUILD.md](docs/BUILD.md#9-прошивка-и-проверка-на-устройстве) и
> [known-good/README.md](known-good/README.md); сверяйте SHA-256 и не
> прошивайте ничего из quarantine.

## Чем пользуемся

Сборка: WSL2 + Ubuntu 22.04, Git, `repo`, Python 3, OpenJDK 11 и штатные
`breakfast`/`mka` из дерева LineageOS 18.1; нужные apt-пакеты ставит
`tools/install-deps.sh`. Устройство: `adb` и `fastboot` из
Android platform-tools, TWRP/known-good recovery, `known-good/` для проверенных
образов. Скрипты не прошивают телефон: прошивка и восстановление — вручную по
[docs/BUILD.md](docs/BUILD.md#9-прошивка-и-проверка-на-устройстве) и
[known-good/README.md](known-good/README.md).

## Быстрый старт

Все команды выполняйте **в WSL/Linux**, в клоне репозитория внутри ext4:

```bash
mkdir -p ~/yota2
cd ~/yota2
git clone https://github.com/lxkzncff/Yota2_LineageOS_18.git
cd Yota2_LineageOS_18

# 1. Проверить окружение (ничего не меняет)
bash tools/doctor.sh

# 2. Подготовить дерево сборки; --yes разрешит поставить недостающие apt-пакеты.
#    Без --vendor-src скрипт предупредит, что GNSS/QMI/Adreno-блобы отсутствуют.
bash tools/bootstrap.sh --vendor-src /path/to/vendor --yes

# 3. Собрать boot.img и system.img (может идти часами)
bash tools/build.sh

# 4. Проверить, что образы на месте
bash tools/verify.sh
```

Если не хотите запускать `bootstrap`, можно выполнить шаги вручную:

```bash
bash tools/doctor.sh
bash tools/install-deps.sh
bash tools/setup-tree.sh --vendor-src /path/to/vendor
bash tools/build.sh
bash tools/verify.sh
```

Без `--yes` команда `bootstrap.sh` ничего не устанавливает сама и попросит
запустить `install-deps.sh`. Если vendor blobs недоступны, уберите
`--vendor-src`: сборка сможет пройти, но в образе не будет соответствующих
GNSS/QMI/Adreno-компонентов. Флаг `--require-vendor` наоборот запрещает
сборку без vendor tree.

Полное описание скриптов, флагов и переменных — в
[tools/README.ru.md](tools/README.ru.md). Ручной маршрут и объяснение каждого
этапа — в [docs/BUILD.md](docs/BUILD.md). EPD-стек отдельно описан в
[docs/yota-epd/AGENT.md](docs/yota-epd/AGENT.md).

## Если работу выполняет агент

Передайте агенту этот файл, [tools/README.ru.md](tools/README.ru.md) и
[docs/BUILD.md](docs/BUILD.md). Агент может сам запускать `doctor.sh`,
`bootstrap.sh --yes`, `build.sh` и разбирать ошибки по логам. Но человеку всё
равно нужно:

- установить WSL2/Ubuntu и выделить диск;
- предоставить vendor blobs и подтвердить права на них;
- подключить телефон, подтвердить разблокировку/прошивку и сделать бэкап;
- принимать решения о лицензиях и правах на распространение.

Агент не должен прошивать телефон без явного подтверждения владельца. Если
нужна только сборка, достаточно довести до `verify.sh`; прошивка — отдельный
шаг по документации.

## Что читать дальше

- [tools/README.ru.md](tools/README.ru.md) — как использовать скрипты;
- [docs/BUILD.md](docs/BUILD.md) — ручная сборка и известные проблемы;
- [CONTRIBUTING.md](CONTRIBUTING.md) — правила участия, DCO и лицензии;
- [STATUS.md](STATUS.md) — что проверено, а что нет;
- [known-good/README.md](known-good/README.md) — проверенные артефакты и SHA-256.

Проект не даёт гарантий; используйте его на свой риск.
