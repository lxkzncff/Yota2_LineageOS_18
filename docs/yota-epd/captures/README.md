# EPD captures — 2026-12-19/20 (версия 2026.12.19.3)

Снимки `fb3` (540×960, RGB565), снятые с устройства через `dd` и
сконвертированные в PNG. Это не скриншоты Android-экрана.

| Файл | Что показывает |
|---|---|
| `boot-spinner.png` | Native boot-спиннер `epd-manager` во время загрузки (до первого кадра shell; кадр 20 из серии 0–69, вращение меняется между кадрами) |
| `locked-widgets.png` | OLED сверху/включён: EPD-виджеты работают, тач EPD заблокирован (внизу back / замок / mirror) |
| `unlocked-buttons.png` | OLED вниз + power: EPD активен, тач разблокирован (back / домой / mirror) |
| `page1-swipe.png` | Свайп влево: вторая страница (пропущенные звонки и др.), точка страницы 2 активна |
| `mirror.png` | Кнопка «зеркало»: передний экран Android зеркалируется на EPD (в т.ч. уведомление EPD shell); снимается тапом по нижней панели |

Проверка: `epd-manager`/`epd-mirror` running; `BootReceiver` получает
`LOCKED_BOOT_COMPLETED`; сенсор `orientation z=10.88 oledUp=true`; ветка
«OLED вниз» проверена override-файлом `/data/local/tmp/epd_orientation=0`
(на устройстве затем удалён). Подробности —
[known-good/verified-20261219-epd/README.md](../../../known-good/verified-20261219-epd/README.md)
и [CHANGELOG.md](../../../CHANGELOG.md).
