# YotaEpdShellProto — прототип современной EPD-оболочки

Небольшой Android-модуль (только публичные API, SDK 30), демонстрирующий
подход «отдельный shell поверх framebuffer» вместо портирования YotaHub.
Расположен в scratch-каталоге `work/yota-apps-port/prototype/YotaEpdShell`;
основное дерево и устройство не затрагиваются.

## Что реализовано

* `src/com/yota/epdshell/EpdSpec.java` — геометрия стокового EPD-дома
  (540×960, 6×13 ячеек, отступы 33/40/33/80, gap 56) и пресеты `DashboardGrid`
  (1, 2, 3, 4, 6, 7, 13, 16, 20, 22, 23, 24) с той же арифметикой строк.
* `src/com/yota/epdshell/EpdShellView.java` — отрисовка кадра 540×960:
  * верхняя строка статуса: часы, батарея (из sticky `ACTION_BATTERY_CHANGED`),
    индикатор сети, точки уведомлений;
  * 4 равновысоких medium-виджета (пресет 7): часы, погода, новости, SMS;
    вторая страница — пропущенные звонки, часы, погода, новости;
  * точки страниц, нижняя панель (back/home/app2front/mirror), иконка замка;
  * тач: свайпы для страниц, нажатия на навбар, тап по замку при locked;
  * `renderToBitmap()` — кадр для передачи в EPD-менеджер.
* `src/com/yota/epdshell/EpdBackend.java` — минимальный контракт над будущим
  менеджером (lock/unlock/isLocked, mirror, колбэки).
* `src/com/yota/epdshell/LocalEpdBackend.java` — демо-реализация: lock-состояние
  в процессе, mirror — через abstract-сокет `epd_mirror` существующего
  `epd-mirror` daemon (`on`/`off`).
* `src/com/yota/epdshell/MainActivity.java` — демо-хост на обычном дисплее.
* `res/drawable-nodpi/*.png` — иконки из стокового SystemUI (lock, mirror,
  app2front, back, home).
* `Android.bp` — модуль `YotaEpdShellProto` (platform_apis, как `EpdMirror`).
* `build_apk.sh` — автономная сборка/подпись debug-APK.

## Что пока заглушки

* `LocalEpdBackend.lockEpd/unlockEpd/setLockIconVisible` не вызывают новый
  менеджер — только локальное состояние. Нужно заменить на binder-реализацию
  `IYotaEpd`/`EpdManager`.
* Кадр никуда не отправляется: нужно вызывать `renderToBitmap()` из цикла
  обновления и передавать менеджеру (ashmem/fd/сокет).
* Нет реальных данных (погода/новости/SMS/звонки), runtime-permissions,
  обработки EPD-тача и событий жизненного цикла от менеджера.
* Нет темы white_theme, анимаций, уведомлений, keyguard-логики.

## Автономная сборка (без основного дерева)

```bash
wsl.exe -e bash <workspace>/work/yota-apps-port/prototype/YotaEpdShell/build_apk.sh
```

Используются:
- `<lineage-18.1>/prebuilts/sdk/30/public/android.jar`;
- `prebuilts/sdk/tools/linux/bin/aapt2`, `zipalign`;
- `prebuilts/sdk/tools/lib/d8.jar` (старый d8, поэтому опция `--min-sdk-version`,
  а не `--min-api`; jar-ы не находятся обёртками `d8`/`apksigner`, поэтому
  вызываются через `java`/`java -jar`);
- `keytool` и `prebuilts/sdk/tools/linux/lib/apksigner.jar`.

Результат: `build/YotaEpdShellProto-debug.apk` (подпись v3, debug-ключ).
APK предназначен только для проверки сборки/демо на обычном дисплее; для
устройства его нужно собирать в составе Lineage (Soong), а не этим скриптом.

## Интеграция в device tree (когда будет согласовано)

1. Скопировать каталог в `device/yota/yotaphone2/epd/YotaEpdShell/`
   (или в отдельный vendor-модуль).
2. Подключить модуль: добавить его `Android.bp` в сборку (например,
   `PRODUCT_SOONG_NAMESPACES` / общий `Android.bp` устройства) и
   `PRODUCT_PACKAGES += YotaEpdShellProto`; при необходимости —
   `privileged: true`/`PRODUCT_PRIVILEGED_APPS` для системных прав.
3. Заменить `LocalEpdBackend` на `BinderEpdBackend` нового менеджера
   (lock/unlock/колбэки/mirror/submitFrame). Контракт — §7.2 `REPORT.md`.
4. Решить вопрос владения fb: либо shell пишет кадр через менеджер
   (предпочтительно), либо менеджер предоставляет shell доступ к
   `/dev/graphics/fbN` и sysfs dithering (SELinux).
5. Добавить обработку ввода EPD (тач/жесты) из менеджера и цикл обновления
   кадра (по событиям, не по таймеру 60 Гц).

## Примечания по прототипу

* `EpdSpec.layout(22)` реализует только базовые слоты пресета 22 (full +
  два medium); в стоке он использовался для «шторки» с Communication medium
  поверх Gallery full_screen. Для shell это не критично.
* В `EpdShellView` все виджеты — medium (пресет 7); для других пресетов
  геометрия считается, но визуальные размеры текста подстроены под medium.
* Строки интерфейса — демонстрационные, на русском (см. `res/values/strings.xml`).
* Иконки `ic_nav_back.png`/`ic_nav_home.png` взяты из `drawable-xxhdpi-v4`
  SystemUI, остальные — из `drawable-hdpi-v4`; при желании заменить на
  собственные/векторные (лицензия на стоковые иконки — у правообладателя).
