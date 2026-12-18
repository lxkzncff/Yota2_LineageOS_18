# Исследовательские отчёты

Здесь находятся **санитизированные копии** одиннадцати отчётов по bring-up
YotaPhone 2 (YD201, msm8974) на LineageOS 18.1 / Android 11. Каждый отчёт
лежит в подкаталоге как `REPORT.md`. Это исследовательские материалы
(read-only анализ образов, исходников и логов), а **не** отчёт о готовности
функций и не инструкция по прошивке.

Быстрый старт для человека — [Readme.1st.ru.md](../Readme.1st.ru.md) /
[Readme.1st.en.md](../Readme.1st.en.md); инструкция по сборке проекта —
[BUILD.md](BUILD.md).

> Актуальные статусы артефактов и общее состояние проекта — в
> [../STATUS.md](../STATUS.md). Если отчёт и STATUS.md расходятся, верьте
> STATUS.md.

## Сборка

- [Readme.1st.ru.md](../Readme.1st.ru.md) / [Readme.1st.en.md](../Readme.1st.en.md) —
  с чего начать: окружение, скрипты, подготовка телефона и vendor blobs;
- [tools/README.ru.md](../tools/README.ru.md) /
  [tools/README.en.md](../tools/README.en.md) — как пользоваться скриптами;
- [BUILD.md](BUILD.md) — подготовка WSL2/Linux-среды, получение LineageOS 18.1,
  подключение `device/yota/yotaphone2`, ядра и vendor blobs, сборка образов и
  известные проблемы.

## Список отчётов

| Отчёт | Тема | Кратко |
|---|---|---|
| [yota-sensors](yota-sensors/REPORT.md) | Сенсоры | Почему `SensorService` не видит датчики: инициализация `sensors.qcom`, ADSP/SNS, QMI/IPC Router, сокет `sensor_ctl_socket`. Предложены проверки для разделения гипотез |
| [yota-bootorder](yota-bootorder/REPORT.md) | Порядок загрузки | Сравнение stock 6.0.1 и текущей 18.1: зависимости сервисов, ADSP/модем/GNSS/USB-ADB, точки для правок |
| [yota-gps](yota-gps/REPORT.md) | GPS/GNSS | GNSS у Yota модемный (QMI LOC); пользовательский стек собран, но fix зависит от QMI/модема. `/dev/mdm` — ложный след |
| [yota-nfc](yota-nfc/REPORT.md) | NFC | Железо NXP PN544; в 18.1 NFC-стек отсутствует. Предлагается legacy-путь Nfc + `nfc.default.so` + прошивка PN544; HCE на этом пути не будет |
| [yota-camera](yota-camera/REPORT.md) | Камера | Драйверы ядра есть, но отсутствует userspace: camera provider/HAL, вендорские библиотеки, `mm-qcamera-daemon`, init-сервис |
| [yota-modem](yota-modem/REPORT.md) | Модем/RIL/QMI | Разбор watchdog модема, роли `rmt_storage`, активации RIL, `netmgrd`/`librmnetctl`, ограничений subsystem restart |
| [yota-wifi](yota-wifi/REPORT.md) | Wi-Fi | WCNSS/prima: отсутствуют host driver и userspace-стек; стоковые бинарники напрямую не подходят, предлагается сборка из исходников |
| [yota-apps-port](yota-apps-port/REPORT.md) | EPD-приложения | Стоковые EPD-приложения зависят от удалённого Yota-слоя платформы; просто установить их на A11 нельзя, рассматривается перенос и прототипы |
| [yota-rebuild](yota-rebuild/REPORT.md) | Пересборка system | Реконструкция рабочей Yota-системы из базы и ручного vendor-overlay; аудит состава, boot и воспроизведение |
| [yota-recovery](yota-recovery/REPORT.md) | Восстановление после инцидента | Почему рабочая system потеряна, что именно прошивалось, какие артефакты сохранились и безопасный порядок восстановления |
| [yota-sim](yota-sim/REPORT.md) | SIM/RIL/QMI | Разбор SIM/RIL: QMI/RIL-библиотеки, `rild.libpath`, `rmt_storage`, telephony XML/VINTF и план P0/P1 |

Дополнительный отчёт по итогам аудита init/ueventd:
[yota-rebuild/AUDIT-init-ueventd.md](yota-rebuild/AUDIT-init-ueventd.md).

## EPD

- [yota-epd/README.md](yota-epd/README.md) — что такое EPD-стек, что
  проверено и какие компоненты за что отвечают.
- [yota-epd/AGENT.md](yota-epd/AGENT.md) — инструкция следующему агенту:
  сборка, установка, init-сервисы, права и проверка EPD.
- Исходники: `device/yota/yotaphone2/epd/` и
  `device/yota/yotaphone2/bootlog/`. `epd-manager` и `YotaEpdShellProto`
  включены в `PRODUCT_PACKAGES`; `bootlog`/`epdlog` — debug-only.

## Что было сделано при подготовке публикации

- Скопированы только файлы `REPORT.md` (и один `AUDIT-init-ueventd.md`), без
  `extracted/`- и `work/`-каталогов.
- Удалены абсолютные личные пути: заменены на плейсхолдеры
  - `<workspace>` — локальная рабочая папка проекта на Windows;
  - `<lineage-18.1>` — локальное дерево сборки LineageOS 18.1 (WSL);
  - `<kernel-dk>` — локальное дерево ядра;
  - `<home>`, `<userprofile>` — домашние каталоги.
  - `<user>`, `<serial>` — личный пользователь и серийный номер устройства,
    если они встречались в исходных отчётах.
- Исходные отчёты в рабочей папке проекта не изменялись.

## Ограничения

- Отчёты датированы 2026-12-16/17. Часть описанных в них наблюдений могла
  устареть после последующих действий; актуальный статус — в
  [../STATUS.md](../STATUS.md).
- В публикацию не входят извлечённые файлы (`extracted/`), сырые логи, дампы,
  бинарники и манифесты `extracted/MANIFEST.md`, поэтому ссылки на такие
  каталоги и SHA-256 извлечённых файлов внутри отчётов здесь не разрешаются.
- Некоторые пути в отчётах указаны относительно локальной рабочей папки
  (`Repo/...`, `docs/...`, `backup/...`) и в публичном репозитории отсутствуют.
- Отчёты описывают гипотезы и планы; они не доказывают работоспособность
  функций на устройстве.
