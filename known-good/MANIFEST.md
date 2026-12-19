# Artifact manifest

> Бинарные артефакты **не входят** в этот git-репозиторий. Таблица описывает
> полный внешний набор known-good; файлы нужно получать отдельно (см.
> [README.md](README.md)). Колонка «В git» показывает, что опубликовано здесь.

| Статус | Путь во внешнем наборе | Назначение / происхождение | В git |
|---|---|---|---|
| verified (до инцидента) | `boot/dkgetrandom2.img` | Рабочий boot с QCDT/DTB; использовался до инцидента с SystemUI | нет |
| verified (2026-12-19) | `verified-20261219/` (`system.img`, `system.raw.img`, `boot.img`, `packages.xml.fixed`, `user0.xml.fixed`) | Рабочая система: загрузка до Launcher, USB ADB, исправленный режим разработчика; не релиз | нет |
| verified (2026-12-19, версия 2026.12.19.2) | `verified-20261219-sensors/` (`system.img`, `system.raw.img`, `boot.img`, `packages.xml.fixed`, `user0.xml.fixed`) | Загрузка до Launcher, 24 сенсора (AK8963 + `libAKM8963.so`), MTP+ADB, кнопки Back/Home/Recents, ANR/tombstoned-обход, патченный Sensor Box (addon); Wi-Fi/медиа/камера/телефония не завершены | нет |
| verified (2026-12-19, версия 2026.12.19.3) | `verified-20261219-epd/` (`system.img`, `system.raw.img`, `boot.img`, `packages.xml.fixed`, `user0.xml.fixed`) | Всё из `2026.12.19.2` + новая EPD-оболочка (direct boot, спиннер, back/home/mirror, свайпы, mirror), `epd-manager` на `on boot`, `epd-mirror` включён | нет |
| candidate (bacon, не для восстановления) | `system/18.1-work-system.img` | Образ OnePlus One (bacon), не Yota; не использовать для восстановления | нет |
| verified | `recovery/recovery_twrp_yd201_alpha2.img` | TWRP recovery | нет |
| verified | `modem/rmt_storage.stock` | Стоковый 6.0.1 `rmt_storage`; модем/QMI стабилизированы | нет |
| verified (только отладка) | `root/su` | Lineage `su`, setuid root; в релиз не добавлять | нет |
| candidate | `epd/epd-manager` | Root-менеджер EPD | нет |
| candidate | `epd/YotaEpdShellProto.apk` | EPD-оболочка с active-only pin; проверка на EPD пройдена, на OLED не подтверждена | нет |
| candidate | `systemui-stock/` (`SystemUI.apk`, `.odex`, `.vdex`) | Штатный SystemUI, извлечён из `flash/system.img`; для отката | нет |
| candidate | `systemui-active/` (`SystemUI.apk`, `.odex`, `.vdex`) | SystemUI с active-only pin; проверки на OLED нет | нет |
| quarantine | `quarantine/flash-system.img` | Урезанный system/vendor: неполный набор HAL; **не прошивать** | нет |
| quarantine | `quarantine/incomplete-flash-system.img` | Урезанный system/vendor: неполный набор HAL; **не прошивать** | нет |
| quarantine | `quarantine/bad-systemui/` | Несовпадающий APK/odex/vdex; **не использовать** | нет |

SHA-256 для публикуемых бинарных артефактов — в
[CHECKSUMS.sha256](CHECKSUMS.sha256); размеры и дополнительные заметки — в
[metadata.json](metadata.json). Хэши карантинных файлов в публикацию не
включались: эти файлы нельзя использовать или распространять.

Полные статусы и ограничения — в [../STATUS.md](../STATUS.md).
