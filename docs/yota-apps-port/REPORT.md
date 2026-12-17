# Стоковые EPD-приложения YotaPhone 2 (YD201) и перенос на LineageOS 18.1 / Android 11

Дата: 2026-12-16  
Область: только анализ и артефакты в `docs/yota-apps-port/` и `work/yota-apps-port/`.
Устройство не трогалось, adb/fastboot не запускались, существующее дерево
`<lineage-18.1>`, `Repo/device`, `Repo/kernel-src` не изменялись.

**Как читать отчёт.** Пометка **[факт]** — подтверждено файлами/кодом (пути указаны).
Пометка **[оценка]** — вывод или трудозатраты, требующие проверки на устройстве.
Все утверждения о поведении на Android 11 — результат статического анализа
(исходники и байткод стока + знание AOSP); на устройстве ничего не запускалось.

---

## 1. Краткий вывод

1. **Ни одно из пяти стоковых приложений нельзя просто установить на Android 11
   и получить работающий функционал.** Причины, в порядке важности:
   - все они (кроме YotaDevicesLauncherProvider и EpdOptimizer) требуют
     `<uses-library android:name="com.yotadevices.sdk" android:required="true">`,
     а SDK (`YotaDevicesSDK.apk`) обращается к **удалённому Yota-слою платформы**:
     binder-сервису `epd`, классам `com.yotadevices.epdmanager.*`,
     `com.yotadevices.framework.*`, скрытым методам `View`/`Intent`/`Display`/`SurfaceControl`;
   - YotaHub и EpdOptimizer имеют `sharedUserId="android.uid.system"`, то есть
     требуют системной установки и подписи платформенным ключом (иначе
     `INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`);
   - значительная часть «стокового вида» (верхняя строка статуса, нижняя панель,
     иконка замка, EPD-keyguard, уведомления) реализована не в YotaHub, а в
     **SystemUI** (`com.android.systemui.epdstatusbar.*`, `com.android.systemui.epdkeyguard.*`);
   - стоковые хуки в `services.jar` (`EPD_HOME_ACTIVITY_TYPE`, метаданные
     `keep_on_epd_screen`, `start_and_keep_on_epd`, `keep_on_front_screen`,
     `com.yotadevices.epd_provider`) в AOSP 11 отсутствуют.
2. **Экономически и технически правильный путь — переписать EPD-оболочку
   (home/status/nav/lock) как отдельное современное системное приложение**,
   переиспользуя из стока **ресурсы, геометрию, пресеты и JSON-конфиги**, а не код.
   Это хорошо ложится на уже выбранную в проекте схему «EPD = отдельный
   framebuffer + новый EPD-менеджер» (`device/.../epd/epd_mirror.cpp`).
3. **Стоковые виджеты (часы, погода, новости/RSS, SMS, звонки) — это отдельные
   APK** (`YD_Clock`, `YD_Weather`, `YD_YotaRSS`, `YD_SmsWidget`, `YD_MissedCalls`),
   а YotaHub — хост `AppWidgetHost`. Для нового shell-приложения их проще
   нарисовать нативными View (5 виджетов), сохранив визуальные метрики и превью
   из извлечённых ресурсов; портировать 12 APK-виджетов не нужно.
4. **YotaCover** — самый «переносимый» из крупных APK: это обычный
   `AppWidgetProvider` с картинками; EPD-зависимость — только SDK-вызовы и
   метаданные. Рекомендуется переписать (1–3 дня), а не портировать.
5. **YotaReader** — это большой форк FBReader (2652 java-файла в декомпиляции,
   ~310 тыс. строк, 6,4 МБ dex) с 12 нативными библиотеками (4 ABI) и
   GMS/Firebase. Портируемость средняя, но объём и риск высокие; базовый
   EPD-ридер на основе открытого FBReader — более дешёвый и поддерживаемый путь.
6. **EpdOptimizer.apk** — это лишь поставщик JSON-конфигов для системного сервиса
   из `services.jar`. На Android 11 сам APK бесполезен, но **23 cfg-файла,
   master.cfg, readme и семантика полей** полностью пригодны как ТЗ для
   реализации per-app оптимизации в новом EPD-менеджере.
7. **YotaDevicesLauncherProvider** — партнёрская настройка фронт-лаунчера
   (обои + `partner_default_layout.xml`); код не нужен, ресурсы полезны.
   **YotaHelp** — интерактивный гид; интерес представляет извлечённый FB2-гайд,
   сам APK низкого приоритета.
8. **Важно про архитектуру стока:** в образе нет отдельного Launcher3; YotaHub
   одновременно является фронт-лаунчером (`Launcher` activity) и EPD-лаунчером
   (`EpdLauncherActivity`, категория `com.yotadevices.intent.category.EPD_HOME`).
   Для LineageOS 18.1 фронт-лаунчер уже есть, поэтому из YotaHub нужна только
   EPD-часть; это существенно снижает объём работ.

---

## 2. Методика и инструменты

Использованы:
- `apktool_2.9.3.jar` и `jadx 1.4.7` — скачаны в `work/yota-apps-port/tools/`
  (для анализа; сетевая зависимость только у самих инструментов, не у результатов);
- `aapt`/`aapt2`/`dexdump` из `<lineage-18.1>/prebuilts/sdk/tools/linux/bin/`;
- `unzip`, `strings`, `readelf`, `file`, `keytool`, `java 11`;
- `debugfs` для чтения `Repo/6.0.1-RU1.1.47/system.img` (raw ext4) без монтирования;
- Python 3 для сводных скриптов и извлечения ассетов.

Основные команды/скрипты (все в `work/yota-apps-port/`):
- `inv_badging.sh` — `aapt dump badging` по 5 APK + YotaHelp;
- `decode_all.sh`, `decode_rest.sh`, `decode_stock_res.sh` — `apktool d` для
  основных и дополнительных APK из образа;
- `list_stock.sh`, `list_yd_apps.sh`, `dump_key_apks.sh`, `dump_systemui.sh` —
  листинг и извлечение APK из `system.img` через `debugfs` (только чтение образа);
- `decompile_jadx.sh`, `decompile_systemui.sh`, `decompile_framework_classes.sh` —
  jadx-декомпиляция APK и отдельных классов `framework.jar`/`services.jar`;
- `analyze_deps.py`, `classify_yota_imports.py`, `summarize_manifests.py`,
  `widget_catalog.py`, `extract_assets.py` — сводный анализ и извлечение.

Из `system.img` дополнительно извлечены и изучены (в `work/yota-apps-port/stock-apks/`):
`YotaDevicesSDK.apk`, `YD_Clock`, `YD_Weather`, `YD_SmsWidget`, `YD_MissedCalls`,
`YD_YotaRSS`, `YD_ControlPanel`, `YD_AppsLauncher`, `YD_Settings`, `YD_Battery`,
`YD_NotificationWidget`, `YD_NotifsCenter`, `YD_MediaWidget`, `SystemUI.apk`.

Ограничения:
- YotaHub/Reader/Cover/EUG-часть декомпилированы с потерей части синтетики;
  jadx-вывод содержит ошибки декомпиляции отдельных методов (например,
  `EpdOptimizerApp.writeFile`), что не влияет на выводы;
- в декомпиляции YotaHub к импортам примешиваются импорты библиотек
  (RoboGuice/Robolectric); при подсчёте зависимостей учитывались только файлы
  под `com/yotadevices`;
- оценки трудозатрат — экспертные, не проверены на практике.

---

## 3. Инвентаризация

### 3.1 Сводная таблица

| APK | package | version | min/target SDK | sharedUserId | uses-library | Ключевое | Нативные libs |
|---|---|---|---|---|---|---|---|
| `YD_YotaHub.apk` | `com.yotadevices.yotaphone2.launcherbs` | 14333 / `1.0.14333-e90532d_master` | 23 / 23 | `android.uid.system` | `com.yotadevices.sdk` (required) | фронт-лаунчер + EPD-лаунчер (`EpdLauncherActivity`), провайдер настроек, 2 receiver | нет |
| `YD_YotaCover.apk` | `com.yotadevices.yotaphone2.yotacover` | 13188 / `1.0.13188-a0f4abe_master` | 23 / 23 | нет | `com.yotadevices.sdk` (required) | `BSGalleryWidget` (AppWidget + EPD), 4 activity, 2 receiver | нет |
| `YD_YotaReader.apk` | `com.yotadevices.yotaphone2.yotareader` | 24584 / `1.0.24584-32a9f80_master` | 23 / 24 | нет | `com.yotadevices.sdk` (required) | форк FBReader; EPD-activity `CollectionEPDActivity`, `FBReaderYotaService`, `ImageViewEPDActivity`; книжные виджеты | 12 (`libNativeFormats-v4`, `libLineBreak-v2`, `libDeflatingDecompressor-v3` × armeabi/armeabi-v7a/mips/x86) |
| `YD_Epdoptimizer.apk` | `com.yotadevices.epdoptimizer` | 13018 / `1.0.13018-2a4313d_master` | 23 / не задан | `android.uid.system` | нет | только `EpdOptimizerService` (binder) + 26 asset-файлов cfg | нет |
| `YotaDevicesLauncherProvider.apk` | `com.yotadevices.launcher_provider` | 23 / `6.0.1` | 23 / 23 | нет | нет | `StubReceiver` (partner customization); 19 обоев + конфиг фронт-лаунчера | нет |
| `YD_YotaHelp.apk` (доп.) | `com.yotadevices.yotahelp` | 13122 / `1.0.13122-e034a53_master` | 21 / 24 | нет | `com.yotadevices.sdk` | интерактивный гид, туториалы; GMS/Firebase | нет |
| `YotaDevicesSDK.apk` (доп., `/priv-app`) | `com.yotadevices.sdk` | 23 / `6.0.1` | 23 / 23 | нет | — (сам является `<library name="com.yotadevices.sdk">`) | 18 классов: `Epd`, `EpdManager`, `EpdUpdateParams`, `EpdBitmapUtils`, шаблоны виджетов | `libyotadevices_sdk_jni.so` (в `/system/lib`) |

Полные манифесты и разбор компонентов — `analysis/manifests.json`,
`analysis/manifest_summary.txt`; badging — `analysis/*.badging.txt`.

### 3.2 Детали по APK

#### YotaHub (YD_YotaHub.apk)
[факт]
- package/version: см. таблицу; `platformBuildVersionName=6.0-2704002`.
- `sharedUserId="android.uid.system"`, `uses-library com.yotadevices.sdk required=true`.
- application `com.yotadevices.yotaphone2.bslauncher.LauncherApplication`, 163 файла
  в `com/yotadevices` (декомпиляция: всего 1836 java-файлов, ~284 тыс. строк
  вместе с RoboGuice/Robolectric/support).
- Компоненты:
  - `Launcher` — фронт-home: actions `...start.LAUNCHER/CURTAIN/POWER_SAVE/PRIVACY`,
    `MAIN/LAUNCHER`, meta `keep_on_front_screen`;
  - `EpdLauncherActivity` (`com.yotadevices.epd.EpdLauncherActivity`) — EPD-home:
    `MAIN` + category `com.yotadevices.intent.category.EPD_HOME` +
    `DEFAULT`, meta `keep_on_epd_screen=true`;
  - `ChoosePresetActivity`, `TutorialActivity` (`YOTAHUB_TUTORIAL`),
    `SettingsActivity`;
  - receiver `PreloadReceiver` (permission `...PRELOAD_WORKSPACE`),
    `LocaleChangedReceiver`, `PackageUpdateReceiver`, analytics receiver/service;
  - provider `LauncherProvider`, authority
    `com.yotadevices.yotaphone2.bslauncher.settingsbs`, read/write permissions
    `...permission.READ_SETTINGS`/`WRITE_SETTINGS` (объявлены самим APK).
- permissions: VIBRATE, WAKE_LOCK, INTERNET, ACCESS_NETWORK_STATE,
  WRITE/READ_EXTERNAL_STORAGE, WRITE_SETTINGS, BATTERY_STATS.
- Нет нативных библиотек; есть 64 asset-изображения `assets/default/{black,white}/foto*.jpg`
  и preview-версии.
- Внутри APK есть собственные копии `com.yotadevices.settings.SettingsHelper`,
  `PowerSave`, `settings.powersave.*`, `settings.util.*` (то есть эти классы
  НЕ требуют `services.jar`), а также классы `powerpredict`, `powersave`,
  `YotaBatteryPredictManagerL`, `PowerSaveCalculatorL`, `YotaPowerSaveManagerL`.
- Внешние зависимости: только `com.yotadevices.sdk.*` (Epd, EpdManager,
  EpdCallbacks, EpdBitmapUtils) + скрытые API: `com.android.internal.R`
  (в `ManifestReader`), `com.android.internal.app.IBatteryStats`,
  `com.android.internal.os.BatteryStatsHelper/BatteryStatsImpl/PowerProfile`,
  `android.os.SystemProperties`, `Settings.*getStringForUser/putStringForUser`,
  `DisplayManager`, `createDisplayContext`, `WindowManager` и т.п.
- Для EPD-части использует `AppWidgetHost` (`PANEL_BS_HOST_ID = 1026`) и
  `AppWidgetHostView`-наследника `EpdAppWidgetHostView`; `EpdLauncherActivityBase`
  регистрирует колбэки `EpdManager`, скрывает точки страниц при `isEpdLocked()`.
- `ManifestReader` читает виджет-провайдеры по метаданным
  `com.yotadevices.epd_provider` (XML `<epd-widget-provider ...>`) или, как
  fallback, `android.appwidget.provider` для «фронтовых» виджетов с декоратором.

#### YotaCover (YD_YotaCover.apk)
[факт]
- `uses-library com.yotadevices.sdk`; нет `sharedUserId`.
- `BSGalleryWidget` (receiver, `AppWidgetProvider`) с `<meta-data
  android.appwidget.provider>` и `<meta-data com.yotadevices.epd_provider>`
  (`category="Cover"`, `size="full_screen"`).
- Actions: `APPWIDGET_UPDATE/DELETE`,
  `com.yotadevices.intent.action.APPWIDGET_VISIBILITY_CHANGED`,
  `com.yotadevices.yotaphone.action.SWIPE_UP/SWIPE_DOWN/UPDATE_WIDGET_ID`,
  `com.yotadevices.yotaphone.imageselector.ACTION_WIDGET_SETTINGS_CHANGED`.
- Activities: `YotaCoverSettingsActivity`, `YotaCoverGalleryActivity`,
  `ImageSelectorActivity`, `SourcesActivity`, `PermissionActivity`.
- В коде: `Epd`, `EpdBitmapUtils`; в основном логика обычного AppWidgetProvider
  (RemoteViews, SharedPreferences, AlarmManager, выбор картинок из галереи,
  смена обложки по расписанию, поддержка SWIPE_UP/DOWN).
- Изображения по умолчанию: `res/drawable-hdpi-v4/default_black.png`,
  `default_white.png`, `default_states_clocks_icon.png`.
- Вывод: EPD-специфика минимальна, но есть зависимость от SDK (через
  `EpdBitmapUtils` → нативная `libyotadevices_sdk_jni.so` → `libipl.so`).

#### YotaReader (YD_YotaReader.apk)
[факт]
- `uses-feature com.yotadevices.feature.API_YD201_006 required=true`; min 23,
  target 24; `platformBuildVersionName=7.0` (в образе 6.0.1); application
  `org.geometerplus.android.fbreader.FBReaderApplication`; 23,3 МБ APK, 6,4 МБ dex,
  1253 res-файла, 264 asset-файла.
- `<uses-library com.yotadevices.sdk required=true>`.
- Ключевые компоненты: `CollectionActivity`, `CollectionEPDActivity`
  (`start_and_keep_on_epd`), `FBReader` (LAUNCHER + VIEW для fb2/epub/…),
  `FBReaderYotaService` (`start_and_keep_on_epd`), `ImageViewEPDActivity`,
  `FileChooseActivity`, `WidgetSettingsActivity`, 5 книжных виджет-ресиверов
  (`WidgetReceiver{,Small,Medium,ExtraLarge,FullScreen}`) с `epd_provider`,
  сервисы FBReader, GMS/Firebase-компоненты, провайдер `FirebaseInitProvider`.
- permissions: INTERNET, WAKE_LOCK, READ/WRITE_EXTERNAL_STORAGE, ACCESS_WIFI_STATE,
  `fbreader.permission.LIBRARY/CONFIG/SYNC` (объявлены самим APK),
  READ_PHONE_STATE, C2DM_RECEIVE и собственный C2D permission.
- нативные библиотеки FBReaderJ: `libNativeFormats-v4.so`,
  `libLineBreak-v2.so`, `libDeflatingDecompressor-v3.so` для armeabi,
  armeabi-v7a, mips, x86 (12 файлов).
- Классы Yota в декомпиляции: `com.yotadevices.yotaphone2.bookwidget.*`,
  `...fbreader.*`, `...yotareader.collection.*`, `...common.Permission*`;
  используются `Epd`, `EpdManager`, `EpdCallbacks`, шаблоны
  `TinyWidgetBuilder`/`FooterIconWidgetBuilder`, `EpdBitmapUtils`,
  `RotationAlgorithm`. Прямых вызовов SDK — 9 в 3 файлах:
  `CollectionEPDActivity` (3× `Epd.performSingleUpdate`),
  `FBReaderYotaService` (2× `Epd.setUpdateMode`, register/unregister
  `EpdManager`, `isEpdLocked`), `BSNavigationPopup` (1× `performSingleUpdate`).
- Много встроенных шрифтов (Athelas.ttc, Charter.ttc и др.), FBReader-словари,
  assets `data/help/QuickGuide.*.fb2` (тот же гид, что и в YotaHelp).
- В декомпиляции 2652 java-файла, ~310 тыс. строк; 667 файлов под
  `org.geometerplus`.

#### EpdOptimizer (YD_Epdoptimizer.apk)
[факт]
- package `com.yotadevices.epdoptimizer`, v13018, minSdk 23, `sharedUserId=android.uid.system`,
  application `EpdOptimizerApp`, единственный компонент —
  `EpdOptimizerService` (action `com.yotadevices.epdoptimizer.SERVICE`).
- 4 класса: `EpdOptimizerApp`, `EpdOptimizerService`, `BuildConfig`, `R`.
- Assets (26 файлов): `master.cfg`, `readme.txt`, `sample.txt` и 23 per-app
  конфига, в т.ч. `com.android.settings.cfg`, `com.android.contacts.cfg`,
  `com.google.android.*.cfg`, `net.treqster.cfg`,
  `com.yotadevices.yotaphone2.settings` (**без** расширения `.cfg` — так в стоке).
- `EpdOptimizerApp.onCreate` при первом запуске копирует все cfg в
  `/sdcard/Android/epd_optimizer/` (Environment.getExternalStorageDirectory() +
  `/Android/epd_optimizer/`).
- `EpdOptimizerService` читает все `*.cfg` (кроме `master.cfg`) и
  `master.cfg` (как дефолт), десериализует JSON в `EpdOptimizerConfig`
  (класс из `framework.jar`), отдаёт `Map<String, EpdOptimizerConfig>` наружу.
- `EpdOptimizerConfig` в `services.jar`/`framework.jar` применяет параметры
  к `EpdUpdateParams`: `update_type` → waveform id, `dithering` → id,
  `update_timeout`, `sharpening*10`, `contrast`, `brightness`,
  `stretch_black`/`stretch_white`, `regional_update`, `color_inversion`,
  `activities_only` и `activities[]` (cascade: activity → package → master).
- Стоковый системный сервис `com.yotadevices.epdoptimizer.EpdOptimizer`
  (`services.jar`) при `BOOT_PHASE` 1000 биндится к
  `com.yotadevices.epdoptimizer.SERVICE`, получает карту конфигов и в
  `getEpdUpdateParams(WindowState)` подбирает конфиг по package/activity окна;
  кэш сбрасывается секретным кодом `*#*#9379#*#*` → `EpdOptimizer cache cleared!`.

#### YotaDevicesLauncherProvider (YotaDevicesLauncherProvider.apk)
[факт]
- package `com.yotadevices.launcher_provider`, v23 / 6.0.1, min/target 23;
  `application` без имени; `StubReceiver` слушает
  `com.android.launcher3.action.PARTNER_CUSTOMIZATION` и
  `com.android.setupwizard.action.PARTNER_CUSTOMIZATION`.
- Ресурсы: 19 полноразмерных обоев `wallpaper_11..30` (без 17) + `_small`
  превью, `res/xml/partner_default_layout.xml` (раскладка фронт-экрана с
  папками Google/Yota и виджетом YotaHub), `res/raw/custom_wizard_script*.xml`,
  values.
- Никаких EPD-компонентов; код для переноса не нужен.

#### YotaHelp (YD_YotaHelp.apk, дополнительно)
[факт]
- package `com.yotadevices.yotahelp`, v13122, min 21/target 24, uses SDK.
- permissions: RECEIVE_BOOT_COMPLETED, INTERNET, WAKE_LOCK, STATUS_BAR_SERVICE,
  INTERNAL_SYSTEM_WINDOW, WRITE_SECURE_SETTINGS, ACCESS_NETWORK_STATE, C2DM.
- Компоненты: MainActivity, DetailsActivity, SearchActivity, TutorialActivity,
  DialogActivity, ресиверы TutorialFinished/Updates/Dismiss/TransferButton,
  SuggestionProvider; GMS/Firebase.
- Assets: 256 файлов — баннеры, карточки, изображения, локализованные данные;
  35,7 МБ APK.
- Для нас ценен извлечённый `QuickGuide.ru.fb2`; сам APK — низкий приоритет.

#### YotaDevicesSDK (YotaDevicesSDK.apk, `/priv-app`, дополнительно)
[факт]
- package `com.yotadevices.sdk`, v23/6.0.1; в манифесте
  `<application><library android:name="com.yotadevices.sdk"/></application>`;
  ABI-независимый (JNI-библиотека лежит в `/system/lib`).
- 18 java-файлов (декомпиляция ~2 тыс. строк):
  - `Epd` — константы, `createEpdContext`, `getViewUpdateType/Dithering`,
    `setViewAnimation`, `screenshot`, `performSingleUpdate`, `fullUpdate`,
    `setUpdateMode`, `setRemoteViewsUpdateTypeAndDithering`, `Animation`;
  - `EpdManager` — binder к `ServiceManager.getService("epd")` (IEpdManager);
  - `EpdCallbacks`, `EpdConstants`, `EpdIntentCompat`, `EpdUpdateParams`,
    `EpdNotificationExtender`;
  - `template.*` — `TinyWidgetBuilder`, `TextWidgetBuilder`,
    `HeaderIconWidgetBuilder`, `FooterIconWidgetBuilder`,
    `TextAndButtonWidgetBuilder`, `CustomWidgetBuilder`, `WidgetBuilder`;
  - `utils.EpdBitmapUtils`, `utils.DeviceInfo`, `utils.RotationAlgorithm`.

### 3.3 Экосистема EPD-виджетов

[факт] По 12 APK из образа (Clock, Weather, SmsWidget, MissedCalls, YotaRSS,
ControlPanel, AppsLauncher, MediaWidget, NotificationWidget, Battery, YotaCover,
YotaReader) суммарно **65 appwidget-провайдеров, из них 50 с EPD-метаданными**.
Полный каталог — `extracted/widgets/widget_catalog.md` и `.json`.

Протокол (читается `YotaHub/.../epd/ManifestReader.java`):
- receiver объявляет `<meta-data android:name="com.yotadevices.epd_provider"
  android:resource="@xml/<name>"/>`;
- XML: `<epd-widget-provider sdk:size="medium" sdk:category="Communication|Productivity"
  sdk:invertable="..." sdk:previewBlack="@layout/..." sdk:previewWhite="@layout/..."/>`;
- `size` — битовые флаги: `large=1` (6×8), `medium=2` (6×3), `medium_half=4` (3×3),
  `small=8` (6×2), `tiny=16` (2×2), `extra_large=32` (6×12), `full_screen=64` (6×13),
  `large_plus=128` (6×9); можно перечислять через `|`;
- категории: Communication, Social, Productivity, Entertainment, Tools, Children,
  Lifestyle, HealthAndFitness, Business, BooksAndMagazines, News, Weather, Travel,
  Education, Personalisation, Games, NoCategory, Cover, Panel;
- `previewBlack/White` — layout-превью для виджет-пикера, `icon_frontscreen` — иконка.

Размеры в пикселях (`EpdDashboardScreen.getSize`): large 474×447, medium 474×168,
medium_half 215×168, small 474×111, tiny 135×111, extra_large 474×672,
full_screen 540×960, large_plus 474×504.

Геометрия EPD-дома YotaHub: 540×960, сетка 6×13, поля 33/40/33/80, вертикальный
gap 56; полный разбор и все 13 пресетов — `extracted/yotahub/presets.md`.
В частности:
- пресет 1 (по умолчанию): large + medium + small;
- пресет 7: **4 medium-виджета** (4×168 + 3×56 = 840 = 960−40−80) — ровно
  «3–4 равновысоких виджета во всю ширину»;
- пресет 16: medium + 4 small; пресет 20 — full_screen («чтение»);
- дефолтные пресеты (`LauncherProvider.addAllPresetsWidgets`): общий (Clock2 large
  + Weather medium + Counter small), чтение (Book full_screen), энергосбережение
  (Battery/Contact/Snap/Counter medium — пресет 7), «занавес» (Gallery full_screen
  + Communication medium) и др.

Состав виджетов по APK (подробнее — каталог):
- `YD_Clock` — 12 EPD-провайдеров (small/medium/large/extra_large/full_screen,
  цифровые/аналоговые/города); 84 файла в `com/yotadevices`; использует
  `IEpdManager` напрямую; permission `ACCESS_BACKSCREEN`; фича API_YD201_005.
- `YD_Weather` — tiny/small/medium/large/extra_large/full_screen + weather+clock
  small; AccuWeather-запросы, свой `WeatherDBProvider`.
- `YD_SmsWidget` — medium/large/extra_large/full_screen; только
  `EpdBitmapUtils` из SDK.
- `YD_MissedCalls` — small/large.
- `YD_YotaRSS` (package `...internethub`) — medium/large; полноценный RSS-клиент
  с БД, Feedly-синхронизацией, EPD-экранами.
- `YD_ControlPanel` — large; `YD_Battery` — small/medium; `YD_NotificationWidget`
  — 5 EPD-провайдеров; `YD_MediaWidget` — 4; `YD_AppsLauncher` — 5.
- `YD_YotaCover` — full_screen (категория Cover); `YD_YotaReader` — 4 книжных
  виджета (small/medium/extra_large/full_screen).

**Важно:** EPD-статус-бар, навбар, замок и уведомления — это SystemUI, а не
YotaHub. В `SystemUI.apk` найдены `EpdPhoneStatusBar`, `EpdStatusBarView`,
`EpdNavigationBarView`, `EpdFSNotificationManager`, `EpdKeyguardViewManager`,
`EpdKeyguardBouncer`, `EpdStatusBarIconController`, `EpdKeyguardService`
(и EPD-классы `com.android.keyguard.Epd*`). Разметка:
`epd_status_bar.xml` (слева уведомления; справа батарея/сеть/часы),
`epd_navigation_bar.xml` (back/home/…/mirroring), `epd_lock_layout.xml`
(иконка `bs_lock_icon_white` внизу по центру), `epd_super_status_bar.xml`,
`epd_lock_layout.xml`, `lock_epd_screen.xml`, `bs_keyguard_*.xml`.
SystemUI также читает настройки `Settings.Global "white_theme"`,
`"epd_status_bar_enabled"`, `Settings.System "yd_settings_powersave_mode"`.
Иконка замка — отдельное окно (`epd_lock_layout`), видимое при
keyguard; нажатие на неё пробрасывает tap-tap в keyguard.

---

## 4. Зависимости от стокового Yota framework/SDK

### 4.1 Что именно есть в стоковом образе

[факт] `system.img` (6.0.1-RU1.1.47) содержит:
- `/framework/com.yotadevices.internal.jar` — `InternalEpdConstants` (жесты,
  настройки, camera events, extras) и `TouchUtils`; объявлен как shared library
  `com.yotadevices.util` в `/etc/permissions/com.yotadevices.internal.xml`;
- `framework.jar` — включены `com.yotadevices.epdmanager.*` (IEpdManager,
  IEpdManagerCallback), `epdoptimizer.*` (IEpdOptimizerService,
  EpdOptimizerConfig), `epdpolicy.*`, `framework.*` (EpdAnimation, EpdEvents,
  EpdUpdateParams, IEpdUpdateService), `rotation.*`, `yotasnap.*`,
  `notification.*`, `batteryprediction.*`, `settings.*` (частично);
- `services.jar` — `EpdManagerService` (публикует binder-сервис `"epd"`),
  `EpdManagerServiceImpl`, `EpdOptimizer`, `settings.SettingsHelper/PowerSave`,
  `tools.*`, `EpdUpdateService`-клиент и др.;
- `/etc/permissions/com.yotadevices.features.xml` — фича
  `com.yotadevices.feature.API_YD201_005`;
- `/lib/libepdmanager.so`, `/lib/libepdupdateservice.so`,
  `/lib/libyotadevices_sdk_jni.so`, `/lib/libipl.so`,
  `/lib/hw/epd_device.default.so`, `/lib/libjni_latinime_epd.so`,
  `/lib/libjni_pinyinime_epd.so`;
- `/priv-app/YotaDevicesSDK`, `/priv-app/YD_Settings`, `/app/YD_*`,
  `/app/YotaDevicesLauncherProvider`.
Полный список Yota-классов `framework/services/internal` —
`analysis/stock_framework_yota_classes.txt`.

### 4.2 Binder-сервис `epd` (IEpdManager)

[факт] `EpdManagerService.onStart()` вызывает `publishBinderService("epd", impl, true)`.
SDK `EpdManager` берёт его через `ServiceManager.getService("epd")` и предлагает
приложениям методы (иепархия из `IEpdManager`):
`registerEpdManagerCallbacks`, `unregisterEpdManagerCallbacks`, `lockEpd`,
`unlockEpd`, `isEpdLocked`, `lockFront`, `unlockFront`, `startMirroring`,
`stopMirroring`, `isMirroring`, `lockEpdTouchPanel`, `unlockEpdTouchPanel`,
`isEpdThreeFingerLockEnabled`, `enableGesture`, `disableGesture`, `goToSleep`,
`wakeUp`, `acquireWakelock`, `releaseWakelock`, `handleCameraEvent`,
`setEpdLockIconVisibility`, `hideEpdSystemUI`, `showEpdSystemUI`,
`forceEpdDisplayFocus`, `releaseEpdDisplayFocus`, `startConsumingEpdCallbacks`,
`stopConsumingEpdCallbacks`, `onEpdLocked`, `onEpdUnlocked`.
На Android 11 сервиса `"epd"` нет → `ServiceManager.getService("epd")` вернёт
`null`; вызовы SDK упадут (NPE/RemoteException в зависимости от места).

### 4.3 Скрытые API, которые использует SDK (и, через него, приложения)

[факт] Из декомпиляции `YotaDevicesSDK`:
- `Epd.createEpdContext` — ищет `Display` с `Display.getType()==1000` и делает
  `context.createDisplayContext(display)`; `Epd.isEpdContext` —
  `Context.isEpdDisplayType()`; `Epd.screenshot` — `SurfaceControl.screenshot`;
  `getBuiltInDisplay` — `SurfaceControl.getBuiltInDisplay` (id 3 = EPD);
- `Epd.setViewUpdateType/getViewUpdateType` — методы корневого View
  `setEpdViewWaveFormMode`/`getEpdViewWaveformMode`; `setViewDithering` —
  `setEpdViewDithering/getEpdViewDithering`; `setEpdUpdateParams` —
  `setEpdViewUpdateParams/getEpdViewUpdateParams`; `fullUpdate` —
  `setSingleUpdateParameters`;
- `Epd.setTextViewCursorBlinking` — `TextView.setCursorBlinking`;
- `Epd.setRemoteViewsUpdateTypeAndDithering` — `RemoteViews.setBundle(id,
  "setSingleUpdateParametersForRemoteView", bundle)` (скрытое действие RemoteViews);
- `Epd.getDeviceColor` — `SystemProperties.get("persist.sys.device_color")`;
- `Epd.Animation.*` — класс `com.yotadevices.framework.EpdAnimation` (framework.jar);
- `EpdIntentCompat` — `Intent.getEpdFlags()/setEpdFlags()/addEpdFlags()`
  (скрытые методы Intent); константы флагов `KEEP_ON_EPD_SCREEN=1`,
  `START_ON_EPD_SCREEN=2`, `KEEP_ON_FRONT_SCREEN=4`, `START_ON_FRONT_SCREEN=8`;
- `EpdManager` — `android.os.ServiceManager` (hidden API).

[факт] `EpdBitmapUtils` (используется почти всеми виджетами):
- статически грузит `System.loadLibrary("yotadevices_sdk_jni")`;
- `ditherBitmap` поддерживает Atkinson/Floyd–Steinberg/Burkes/Stucki/Sierra-Lite
  (обычные и binary) через JNI;
- `prepareImageForEpd` использует `RenderScript` (`ScriptIntrinsicConvolve3x3`) —
  в Android 11 RenderScript ещё есть, но deprecated (в 12+ удалён/не рекомендуется);
- методы `toGrayscale`, `changeBitmapContrastBrightness`, `invertBitmap` — на
  стандартных `ColorMatrix`/`Canvas`.

На Android 11 (без Yota-патчей framework):
- классов `com.yotadevices.epdmanager.*`, `com.yotadevices.framework.*` нет —
  это гарантированный `NoClassDefFoundError` при загрузке соответствующего кода;
- **Yota-методы** `View.getEpdViewWaveformMode`, `setEpdViewWaveFormMode`,
  `getEpdViewDithering`, `setSingleUpdateParameters`,
  `getEpdViewUpdateParams`, `Intent.getEpdFlags/setEpdFlags`,
  `Context.isEpdDisplayType`, `EpdAnimation.*` — это патчи Yota в framework,
  которых в AOSP 11 нет → `NoSuchMethodError`/`NoClassDefFoundError`;
- часть **стандартных скрытых** методов, на которые опирается SDK
  (`Display.getType()`, `SurfaceControl.getBuiltInDisplay/screenshot`,
  `TextView.setCursorBlinking`, `RemoteViews.setBundle`), в AOSP 11 либо
  отсутствует/переименована, либо не является публичным API; для targetSdk 30
  доступ к non-SDK интерфейсам ограничен. Точный список существующих методов
  на конкретной сборке A11 нужно проверять отдельно;
- `RemoteViews.setBundle(id, "setSingleUpdateParametersForRemoteView", ...)` —
  скрытое действие RemoteViews, которого в A11 нет.
Итог: соответствующие классы/методы дают `NoClassDefFoundError` /
`NoSuchMethodError` при загрузке/вызове. Даже если приложение не вызывает SDK
сразу, `EpdBitmapUtils` в `static {}` грузит JNI-библиотеку, которая тянет
`libipl.so` и `libandroid_runtime.so` образца 2016 года.

### 4.4 Нативные библиотеки

[факт] Все четыре ключевые библиотеки — **32-битные ARM EABI5**, interpreter
`/system/bin/linker`:
- `libepdmanager.so` (22 116 Б) → libutils, libbinder, libcutils, libc++, libdl, libc, libm;
- `libepdupdateservice.so` (26 212 Б) → те же;
- `libyotadevices_sdk_jni.so` (13 832 Б) → libandroid_runtime, libnativehelper,
  libcutils, libutils, libbinder, libjnigraphics, **libipl**, libc++, libdl, libc, libm;
- `hw/epd_device.default.so` (26 320 Б) → libcutils, liblog, libhardware,
  **libipl**, libsync, libepdupdateservice, libc++, libdl, libc, libm.
`libipl.so` присутствует в `/system/lib` стока (17 916 Б). Для повторного
использования нативных библиотек на A11 потребуется:
- 32-битный userspace (для msm8974/YD201 это ожидаемо, но проверить сборку);
- наличие `libipl.so` и совместимость её ABI с A11 (она сама, вероятно, завязана
  на старую libc/HAL);
- совместимость `libbinder`/`libandroid_runtime` ABI (в A11 binder и runtime
  заметно изменились; `libyotadevices_sdk_jni` использует `libnativehelper`).
[оценка] Переиспользование этих .so «как есть» — высокий риск; для нового
менеджера проще реализовать дизеринг/обновление самостоятельно или портировать
только алгоритмы `EpdBitmapUtils` в Java/нативный код без `libipl`.

### 4.5 Манифестные хуки и permissions

[факт] Кроме binder-сервиса, стоковая платформа реагирует на:
- `com.yotadevices.intent.category.EPD_HOME` — выбор EPD-home;
- meta-data `com.yotadevices.keep_on_epd_screen`, `keep_on_front_screen`,
  `start_and_keep_on_epd` — размещение activity на EPD/фронте;
- meta-data `com.yotadevices.epd_provider` — описание EPD-виджета;
- permission `com.yotadevices.framework.permission.ACCESS_BACKSCREEN`
  (запрашивается YD_Clock/Weather/Settings/RSS/AppsLauncher/ControlPanel);
- permission `com.yotadevices.permission.ACCESS_BACK_SCREEN` /
  `ACCESS_MIRRORING` (константы SDK; в стоковых манифестах встречается
  `ACCESS_BACKSCREEN`);
- `com.yotadevices.feature.API_YD201_005` (фича в `features.xml`;
  YotaReader требует `API_YD201_006`, которой в этом образе нет — вероятно,
  проверка `uses-feature` не мешала предустановке; [гипотеза]).
В AOSP 11 эти строки/метаданные не обрабатываются. Значит, даже если
приложение запустить, автоматическое «открыть на EPD», «зеркалить»,
«показывать на фронте» работать не будет — это надо реализовать в новом
менеджере/shell.

### 4.6 Подпись и sharedUserId

[факт] Сертификаты:
- YotaHub подписан cert `CN=Android, OU=YotaPhone, O=Symphony Teleca Corp.` (SHA1withRSA);
- YotaReader — `CN=Yota Devices, O=Yota Devices LLC` (SHA1withRSA);
- сертификаты разные, алгоритм SHA1withRSA (слабый).
`sharedUserId=android.uid.system` (YotaHub, EpdOptimizer) требует, чтобы APK был
подписан тем же ключом, что и платформа, иначе установка как system-приложения
завершится `INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`. Значит, при портировании
потребуется переподпись платформенным ключом ROM (и пересборка/установка в
`/system/priv-app`). Для `uses-library` YotaDevicesSDK должен быть установлен
как системное приложение; на A11 механизм shared library для APK сохранён,
но требует предустановки библиотеки — точное поведение проверить на сборке.
[оценка] Юридически: переподпись и распространение проприетарных APK Yota —
вопрос лицензии; для личной сборки допустимо, для публикации ROM — нет.

---

## 5. Вердикты по приложениям

Шкала: **A** — установить как есть/с минимальными правками; **B** — портировать;
**C** — переписать, переиспользуя ресурсы. Трудозатраты — [оценка] в
человеко-днях для опытного разработчика.

| APK | Вердикт | Что именно потребуется | Оценка | Риски |
|---|---|---|---|---|
| YotaHub | **C** (порт до рабочего состояния — 20–40+ дн. с высоким риском) | Заменить SDK на shim к новому менеджеру; переписать/выкинуть `EpdDashboard*`, `EpdAppWidgetHostView`, зависимости от `com.android.internal.*`, power-save/battery-predict; AppWidgetHost на EPD-дисплее (в A11 его нет); `sharedUserId` + платформенная подпись; удалить GMS/аналитику; перенести пресеты/UI | Переписывание EPD-части с нуля: 5–10 дн. Только «запустить сток» — 20–40+ дн. | Высокий: скрытые API, EPD-дисплей, RoboGuice/старые support-libs, объём 1836 классов |
| YotaCover | **C** (1–3 дн.) или B (3–7 дн.) | Как AppWidgetProvider почти готов; заменить `Epd*` на new API/no-op, вычистить custom actions или эмулировать; переподпись не нужна (нет sharedUserId), но uses-library SDK требует решения | 1–3 дн. | Низкий/средний: галерея, permissions, AlarmManager |
| YotaReader | **B/C** | Вариант B: поднять targetSdk 24→30, убрать GMS/Firebase и C2DM, заменить 9 вызовов SDK (через shim/no-op), починить storage/permissions, оставить 32-битные native libs FBReaderJ; вариант C: собрать EPD-ридер на открытом FBReader с нуля и добавить EPD-режим | B: 15–30 дн.; C: 10–20 дн. на MVP | Высокий: объём 310 тыс. строк, устаревшие зависимости, GMS, скрытые API, лицензия GPL |
| EpdOptimizer | **C** (данные переиспользуются) | APK не нужен. Реализовать загрузку JSON-конфигов и применение параметров в новом менеджере; интерфейс настройки — по желанию | 2–5 дн. | Средний: не все параметры (contrast/brightness/sharpening) реализуемы на уровне ядра/драйвера; проверить dithering-режимы |
| YotaDevicesLauncherProvider | **C** (ресурсы) | Код не нужен; обои и `partner_default_layout.xml` — опционально | 0 дн. | Низкий |
| YotaHelp | **C** (низкий приоритет) | Достаточно FB2-гайда; при желании — простой офлайн-гид | 1–3 дн. | Низкий |
| YotaDevicesSDK | **C** (shim) | Портировать только вычислительные утилиты (`EpdBitmapUtils` без JNI/RenderScript) и шаблоны; API-часть заменить на новый менеджер | 3–7 дн. | Средний: JNI/`libipl`, RenderScript, скрытые API |
| SystemUI EPD-UI | **C** (в составе shell) | Статус-строка, навбар, замок, keyguard, уведомления — перерисовать в новом shell по стоковым layout/иконкам; портировать в SystemUI 11 нереально | 5–10 дн. | Средний: объём и интеграция с input/EPD |

Пояснения к вердиктам:

- **YotaHub.** Это не «одно приложение», а лаунчер с AppWidgetHost, своей БД
  пресетов, Model/Loader, RoboGuice, кастомными View и энергосбережением.
  Ценность для нас — геометрия, пресеты, `ManifestReader`, подход к
  настройке и ресурсы. Использовать его код как основу для A11 — значит
  тащить десятки тысяч строк и скрытые API. Переписывание EPD-части на
  современных API с переиспользованием ресурсов даёт тот же вид за меньшие
  деньги и с меньшим риском.
- **YotaCover.** Вся EPD-специфика — три вызова SDK и метаданные. Если
  отказаться от запуска на EPD через appwidget (в нашей архитектуре EPD-это
  не Android-дисплей), то `YotaCover` превращается в «обложку» shell-приложения:
  слайдшоу картинок с периодом и виджетом-часами; пишется за 1–3 дня.
- **YotaReader.** Прямой порт возможен, но это отдельный крупный проект.
  При этом **не надо** тащить весь FBReader ради «читалки на EPD»: на первом
  этапе достаточно EPD-режима чтения FB2/EPUB (можно взять актуальный
  FBReader/KOReader и добавить EPD-тему/обновления). Стоковый YotaReader
  использовать как референс UX, шрифты и книжные виджеты (ресурсы извлечены).
- **EpdOptimizer.** Единственная ценность — конфиги и правила. Реализовать
  в менеджере: парсер JSON, cascade activity→package→master, маппинг
  строковых значений в update_type/dithering, параметры обновления. UI
  настройки — позже.
- **YotaHelp.** Гид в FB2 извлечён; сам APK завязан на старые API и
  WRITE_SECURE_SETTINGS. Можно сделать простой просмотрщик FB2 или
  HTML-страницу.

---

## 6. Что потребуется в LineageOS device tree, если всё-таки портировать

(Этот раздел — для случая выбора порта стоковых APK; рекомендуемый путь —
переписывание, описан в §7 и не требует изменений framework.)

[факт/оценка] Минимальный набор для запуска стокового APK с SDK:
1. **APK** — положить в `device/yota/yotaphone2/prebuilt/` и подключить
   `android_app_import` (или `PRODUCT_COPY_FILES` в `/system/priv-app`/`/system/app`):
   - YotaDevicesSDK (priv-app; должен остаться с `<library name="com.yotadevices.sdk">`);
   - нужные YD_* и YotaHub/YotaCover/YotaReader (priv-app из-за sharedUserId).
2. **Подпись** — переподписать platform-ключом ROM (особенно YotaHub,
   EpdOptimizer с `android.uid.system`); обновить `META-INF`.
3. **Библиотеки** — `libyotadevices_sdk_jni.so`, `libipl.so` (32-битные) в
   `/system/lib`; для stock framework-сервисов — `libepdmanager.so`,
   `libepdupdateservice.so`, `lib/hw/epd_device.default.so`. Проверить
   зависимость от `libbinder`/`libandroid_runtime` и собрать под 32-битный
   userspace. Возможен `prebuilt_etc`/`cc_prebuilt_library_shared`.
4. **Framework jars** — `com.yotadevices.internal.jar` (shared library
   `com.yotadevices.util`) можно положить в `/system/framework` и объявить в
   `/etc/permissions`; но `com.yotadevices.epdmanager.*`/`framework.*` в
   `framework.jar` и `EpdManagerService`/`EpdOptimizer` в `services.jar`
   **без патчей AOSP 11 не появятся**. Варианты:
   - (а) перенести нужные классы/сервисы в AOSP 11 (огромный и хрупкий труд;
     `services.jar` 2016 и 2021 несовместимы);
   - (б) вынести их в отдельный shared library/APK и загружать в приложения;
     но эти классы сами используют скрытые API, поэтому жизнеспособность
     ограничена;
   - (в) рекомендованный путь — не тащить framework, а заменить SDK на shim
     (см. §7).
5. **Permissions/features** — перенести определения
   `com.yotadevices.util`, `API_YD201_005`, permission
   `com.yotadevices.framework.permission.ACCESS_BACKSCREEN` (если нужен),
   добавить privapp-permissions whitelist; `uses-library` → SDK должен быть
   видим.
6. **SELinux** — новые домены/правила: доступ system_app к binder-сервису
   `epd`/новому сервису, к `/dev/graphics/fbN`, sysfs dithering, сокету
   `epd_mirror`, к `/sdcard/Android/epd_optimizer`, к EPD-устройствам; для
   системного shell-приложения — `system_app`/`platform_app` и разрешения
   `binder_call`, `file`, `sysfs` и т.п.
7. **Хуки ActivityManager/WindowManager** — для `EPD_HOME`, метаданных
   `keep_on_epd_screen` и т.п. В A11 их надо эмулировать в новом менеджере или
   в shell (например, обрабатывать intent-фильтры самостоятельно).
8. **Подпись и `uses-library`** — `YotaDevicesSDK` в priv-app; [гипотеза]
   на A11 может потребоваться явно разрешить shared library в
   `SystemConfig`/`privapp-permissions`; проверить на сборке.

Пример (фрагмент; имена SEPolicy-типов и путей — иллюстративные, проверять по
своей сборке):

```bp
// device/yota/yotaphone2/prebuilt/Android.bp
android_app_import {
    name: "YotaDevicesSDK",
    apk: "YotaDevicesSDK.apk",
    // presigned: true,            // если оставляем стоковую подпись
    certificate: "platform",       // или переподписываем платформенным ключом
    privileged: true,
    dex_preopt: { enabled: false },
}

cc_prebuilt_library_shared {
    name: "libyotadevices_sdk_jni",
    srcs: ["libyotadevices_sdk_jni.so"],
    compile_multilib: "32",
    strip: { none: true },
    check_elf_files: false,        // стоковый ELF 2016 г.
}
```

```make
# device/yota/yotaphone2/device.mk (фрагмент)
PRODUCT_PACKAGES += YotaDevicesSDK YotaEpdShell
PRODUCT_COPY_FILES += \
    device/yota/yotaphone2/prebuilt/etc/permissions/com.yotadevices.features.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/com.yotadevices.features.xml
# libipl.so / libyotadevices_sdk_jni.so — через PRODUCT_PACKAGES/cc_prebuilt_library_shared
```

```te
# sepolicy (иллюстративно)
allow system_app epd_service:service_manager find;
allow system_app epd_device:chr_file rw_file_perms;
allow system_app epd_sysfs:file rw_file_perms;
```


**Вывод:** путь «портировать стоковые APK + framework» требует фактически
воссоздать Yota-слой в AOSP 11. Он дорог и хрупок. Рекомендуемый путь
(§7) требует только нового shell-приложения и API менеджера.

---

## 7. Рекомендуемая архитектура и план

### 7.1 Два варианта

**Вариант 1. EPD как второй Android-дисплей (как в стоке).**
Плюс: можно почти без изменений использовать AppWidgetHost/RemoteViews, а
SystemUI-подобные EPD-окна рисовать стандартным WindowManager. Минусы:
нужен полноценный второй display в SurfaceFlinger/HWC/драйвере, перенос
Yota-хуков в ActivityManager/WindowManager, портирование EPD-классов SystemUI
на A11 (несовместимый код 2016 vs 2021), высокий риск и сроки.
Для текущего проекта (framebuffer `s1d13522fb` + новый менеджер) это не
ближайшая цель.

**Вариант 2 (рекомендуется). Отдельный EPD-shell, рисующий весь экран 540×960.**
- EPD-менеджер (новый) владеет `/dev/graphics/fbN` (и sysfs dithering),
  отдаёт наружу API: кадр, тип обновления/дизеринг, lock/unlock, иконка замка,
  mirror, колбэки, параметры оптимизации.
- Системное приложение **YotaEpdShell** (priv-app, platform-signed) рисует
  в Bitmap/Canvas 540×960: верхнюю строку статуса, виджеты, точки страниц,
  нижнюю панель, иконку замка, при необходимости — уведомления/ридер.
  Кадр передаётся менеджеру (binder/ashmem/socket) — без SurfaceFlinger и
  второго дисплея.
- Виджеты — нативные View (часы, погода, новости, SMS, звонки), без
  AppWidgetHost; визуал и метрики — из извлечённых ресурсов.
- Mirror-режим — существующий `epd_mirror` (или его замена в менеджере).
- EPD Reader/Cover — отдельные современные приложения или режимы shell,
  получающие кадры через менеджер.

Почему вариант 2:
- уже есть fb-путь и драйвер с dithering; не нужно менять SurfaceFlinger/HWC;
- один процесс-владелец fb → проще SELinux и композиция;
- можно точно повторить стоковую геометрию (540×960, 6×13, отступы, пресеты)
  из `presets.md`; shell сам рисует статус-строку/навбар/замок, как SystemUI;
- виджеты не зависят от appwidget-инфраструктуры и старых APK.

Минусы варианта 2: сторонние Android-виджеты не поддерживаются «из коробки»;
потребуется собственный UI-слой и ввод с EPD-тача.

### 7.2 Что нужно от нового EPD-менеджера (контракт)

[оценка; предложение] Минимальный набор операций (по мотивам IEpdManager и
требований задачи):
```aidl
interface IYotaEpd {
    // кадр: серый 8-бит или ARGB, размер 540x960; лучше через ashmem/fd, не byte[]
    void submitFrame(in ParcelFileDescriptor mem, int width, int height, int format,
                     int updateType, int dithering);
    void setUpdateParams(in Bundle params);      // contrast/brightness/stretch/sharpening/regional/update_timeout
    // блокировка/UI
    boolean isLocked(); void lock(); void unlock();
    void setLockIconVisible(boolean visible);
    // зеркалирование
    boolean isMirroring(); void startMirroring(); void stopMirroring();
    // колбэки (аналог EpdCallbacks)
    void registerCallback(String id, IYotaEpdCallback cb);
    void unregisterCallback(String id);
    // опционально: жесты/ввод, фокус, энергосбережение
}
```
Дополнительно нужны:
- регистрация intent-фильтров/метаданных стока: `EPD_HOME`,
  `keep_on_epd_screen`, `start_and_keep_on_epd`, `keep_on_front_screen`
  (если хотим открывать сторонние/наши активности на EPD);
- события «EPD заблокирован/разблокирован», «mirroring started/stopped»;
- доступ к touch-событиям EPD (тач-панель EPD) для навигации shell;
- маппинг `update_type` (MONOCHROME, MONOCHROME_FINE, GRAYSCALE, …) и
  `dithering` (NONE/ATKINSON/…/SIERRA_LITE_BINARY) на драйвер/алгоритмы;
- per-app/activity параметры из `epd_optimizer/*.cfg`;
- источник данных о заряде/сети/времени — стандартные Android API (shell).

### 7.3 Что реализовано в прототипе

`work/yota-apps-port/prototype/YotaEpdShell/` — компилируемый Android-модуль
(public API 30, без AndroidX):
- `EpdSpec.java` — порт геометрии и пресетов YotaHub (1,2,3,4,6,7,13,16,20,22,23,24);
- `EpdShellView.java` — отрисовка 540×960: статус-строка (часы, батарея,
  сеть), 4 medium-виджета (пресет 7) с демоданными (часы/погода/новости/SMS,
  вторая страница — звонки), точки страниц, навбар (back/home/app2front/mirror),
  иконка замка; свайпы для страниц; обработка касаний;
- `EpdBackend.java`, `LocalEpdBackend.java` — абстракция над будущим
  менеджером; `LocalEpdBackend` уже умеет включать/выключать существующий
  `epd_mirror` через abstract-сокет `epd_mirror` (on/off/status) и хранит
  lock-состояние;
- `MainActivity.java` — демо-хост (полный экран, immersive);
- `res/drawable-nodpi` — иконки из стокового SystemUI (lock, mirror, app2front,
  back, home);
- `Android.bp` — модуль `YotaEpdShellProto` (platform_apis, как у `EpdMirror`);
- `build_apk.sh` — автономная сборка через aapt2/javac/d8/apksigner (не трогает
  основное дерево);
- `README.md` — интеграция, ограничения, следующие шаги.

Собрано и проверено: `build/YotaEpdShellProto-debug.apk` (29 491 Б), подпись v3.
Сборка выполнена автономно: `wsl.exe -e bash .../build_apk.sh` (exit 0).
На устройстве/эмуляторе прототип не запускался (по условиям задачи).

Что в прототипе пока заглушки:
- `EpdBackend.lockEpd/unlockEpd/setLockIconVisible` — локальное состояние;
  интеграция с новым менеджером не сделана;
- нет отправки кадров в fb/менеджер (есть `renderToBitmap()` — точка входа);
- нет реальных данных (погода/RSS/SMS/звонки) и runtime-permissions;
- тач-события EPD не подключены (обрабатывается тач обычного дисплея).

Предлагаемая интеграция: заменить `LocalEpdBackend` на `BinderEpdBackend`
(реализация `IYotaEpd`/`EpdManager`), в `onDraw`/по таймеру обновлять
`renderToBitmap()` и передавать кадр в менеджер с нужными update/dither
параметрами. Для встраивания в дерево: скопировать модуль в
`device/yota/yotaphone2/epd/YotaEpdShell/`, подключить его `Android.bp`
(например, включить в общий `Android.bp` через `soong_namespace` или добавить
`PRODUCT_PACKAGES += YotaEpdShellProto` и путь в `PRODUCT_SOONG_NAMESPACES`).
Позже переименовать `YotaEpdShellProto` в `YotaEpdShell` и добавить
`privileged: true`/priv-app при необходимости.

### 7.4 Приоритетный план

Оценки — [оценка], зависимость по порядку.

| # | Задача | Зависит от | Оценка, дн. | Результат/критерий |
|---|---|---|---|---|
| 0 | Зафиксировать контракт `IYotaEpd` и формат кадров | — | 1–2 | AIDL + формат (8-bit gray/ARGB), решение по ashmem |
| 1 | Реализовать в менеджере API блокировки/замка/колбэков/mirror | 0 | 3–5 | shell может lock/unlock, получать события |
| 2 | Встроить `YotaEpdShell`: home с 4 medium-виджетами, статус-строка, навбар, точки, замок | 1 | 5–10 | пиксельный кадр 540×960 на EPD; навигация страниц |
| 3 | Часы/Погода/Новости/SMS/Звонки как нативные виджеты + источники данных | 2 | 6–12 | реальные данные, permissions, обновление по событиям |
| 4 | Иконка замка/EPD-lock: состояния, разблокировка жестом (по API менеджера) | 1,2 | 2–4 | lock-иконка внизу, home остаётся, фронт активен |
| 5 | Mirror-режим (существующий daemon или новый путь) | 1 | 1–3 | кнопка mirror в навбаре; возврат в home |
| 6 | EpdOptimizer: парсер cfg + cascade + применение параметров | 1 | 2–5 | master.cfg и per-app cfg работают; кэш/сброс |
| 7 | EPD Reader (open-source FBReader/KOReader + EPD-режим) | 0,2 | 10–20 | чтение FB2/EPUB на EPD, шрифты/тема, без GMS |
| 8 | YotaCover-режим (слайдшоу обложек) | 2 | 1–3 | полноэкранные обложки/часы |
| 9 | Гид YotaHelp (FB2/HTML) и опционально фронт-обои/раскладка | — | 1–3 | офлайн-гайд; обои и `partner_default_layout` |
| 10 | Полировка: тема white_theme, анимации, уведомления, энергосбережение | 2–6 | 5–10 | паритет с stock UX |

Порядок 2→3→4 даёт основную ценность («YotaHub как EPD-home + 4 виджета +
статус-строка + навбар + замок»). Mirror (5) можно сделать раньше, т.к.
существующий daemon уже есть. Reader (7) — отдельный крупный трек.

### 7.5 Сопоставление «сток → новый shell»

| Стоковый элемент | Где в стоке | Аналог в новом shell |
|---|---|---|
| Верхняя строка (логотип/уведомления/сеть/батарея/часы) | SystemUI `epd_status_bar.xml`, `EpdStatusBarView`, `EpdStatusBarIconController` | `EpdShellView.drawStatusBar` (сейчас: часы, батарея, сигнал, точки уведомлений) |
| 4 равновысоких виджета | YotaHub пресет 7; виджеты YD_Clock/Weather/YotaRSS/SmsWidget/MissedCalls | `EpdSpec.layout(7)` + `WidgetType[]` |
| Нижняя панель (back/home/…, mirror) | SystemUI `epd_navigation_bar.xml`, `EpdNavigationBarView` | `EpdShellView.drawNav` |
| Иконка замка | SystemUI `epd_lock_layout.xml`, `EpdPhoneStatusBar.makeLockLayout` | `EpdShellView` lock-режим |
| Точки страниц | YotaHub `dot_layout.xml`/`PagerDotLine`, `mDotsLayout` | `drawDots` |
| Пресеты/панели | YotaHub `DashboardGrid`, `LauncherProvider` | `EpdSpec.layout` + `presets.md` |
| Фоны панелей | YotaHub `assets/default/*` | `extracted/yotahub/backgrounds` (подключить позже) |
| Обложки | YotaCover | будущий cover-режим |
| Читалка | YotaReader | будущий reader |
| Тюнинг dithering | EpdOptimizer cfg + services.jar | `EpdOptimizer`-совместимый парсер в менеджере |
| Мирror | SystemUI + `libepdmanager` + epd-сервис | `EpdBackend`/manager (сейчас — `epd_mirror`) |

---

## 8. Извлечённые артефакты

Все пути — относительно `<workspace>` (в WSL:
`<workspace>`).

### 8.1 `docs/yota-apps-port/`

- `REPORT.md` — этот отчёт.
- `extracted/` — **754 файла (749 извлечённых + 5 сгенерированных), ~29,4 МБ**,
  манифест `extracted/manifest.json`:
  - `extracted/epdoptimizer/` — 23 `.cfg` + `master.cfg` + `readme.txt` +
    `sample.txt` + `reference_src/` (EpdOptimizerService.java,
    EpdOptimizer_framework_service.java, EpdOptimizerConfig_framework.java);
  - `extracted/yotahub/` — 81 файл ресурсов (layout/drawable/values/xml) +
    `presets.md` + `backgrounds/default/` (64 изображения) + `reference_src/`
    (DashboardGrid.java, EpdDashboardScreen.java, ManifestReader.java,
    EpdLauncherActivityBase.java, LauncherProvider.java);
  - `extracted/systemui/SystemUI/res/...` — 53 EPD-файла (layout, drawable,
    values);
  - `extracted/widgets/` — по APK: layout/drawable/values/xml + `widget_catalog.md`,
    `widget_catalog.json`; `widgets/reader/` — книжные виджеты YotaReader;
  - `extracted/yotacover/` — layout/values + `default_covers/`;
  - `extracted/wallpapers/full/` — 19 обоев; `partner_config/` — манифест
    раскладки/скрипты/wizard/values;
  - `extracted/guide/QuickGuide.ru.fb2`, `QuickGuide.en.fb2`;
  - `extracted/README.md` — описание структуры и ограничений.
- `analysis/` — `manifests.json`, `manifest_summary.txt`, `deps.json`,
  `deps_summary.txt`, `deps_summary_all.txt`, `yota_imports.txt`,
  `yota_import_classification.json`, `widget_catalog.md/.json`,
  `stock_framework_yota_classes.txt`, `stock_*_listing.txt`, badging-файлы.

### 8.2 `work/yota-apps-port/` (рабочие материалы)

- `tools/` — apktool.jar, jadx;
- `apktool/`, `apktool_stock/`, `apktool_res/` — декодированные ресурсы APK;
- `jadx/`, `jadx_framework/` — декомпилированный код (включая SystemUI и
  отдельные классы framework/services);
- `framework_analysis/` — dexdump-дампы `framework.jar`/`services.jar`;
- `stock-apks/` — APK, извлечённые из `system.img`;
- `inventory/`, `logs/`, `stock_listing/` — результаты анализа;
- `prototype/YotaEpdShell/` — исходники, Android.bp, build_apk.sh, README.md,
  `build/YotaEpdShellProto-debug.apk` (29 491 Б, v3-подпись, только debug);
- скрипты `*.py`, `*.sh` — воспроизведение анализа/извлечения.

---

## 9. Риски и открытые вопросы

1. **Ввод с EPD.** Как тач-панель EPD попадает в userspace в текущем проекте —
   не проверялось. Для shell нужны события touch/key; иначе навигация
   (страницы, клики по виджетам, разблокировка) не работает. [открытый вопрос]
2. **Формат кадра и производительность.** 540×960×1 байт = 518 400 Б на кадр;
   передача через binder каждый кадр накладна. Нужен ashmem/общая память или
   нативный путь manager→fb; для mirror — уже есть daemon, но он медленный
   (screencap каждые 800 мс). [факт для daemon; оценка для нового пути]
3. **Драйвер/dithering.** Текущий `epd_mirror` пишет `atkinson_16` в
   `/sys/class/graphics/fbN/dithering_select`. Не проверено, какие из 11
   стоковых dithering-режимов и update_type поддерживает драйвер Lineage;
   возможно, часть параметров `EpdOptimizer` (contrast/brightness/sharpening/
   stretch) придётся реализовывать в userspace. [открытый вопрос]
4. **Touch/жесты разблокировки.** В стоке lock-иконка — отдельное окно
   SystemUI; разблокировка — жестами (swipe/tap-tap/3 finger), обрабатываемыми
   EPD-менеджером. В нашем shell нужно повторить это через API менеджера.
5. **Права и permissions.** Для SMS/звонков/контактов/погоды/уведомлений
   нужны runtime-permissions; shell как system app должен корректно их
   запрашивать/иметь whitelist. `EpdOptimizer` писал в `/sdcard/Android/...` —
   на A11 scoped storage; новый парсер должен читать из `/data/...` или
   системного пути. [оценка]
6. **Данные стоковых виджетов.** Погода использует AccuWeather API (ключи/эндпоинты
   могут быть мертвы); RSS-клиент — Feedly/старые сервисы; SMS/звонки — другие
   провайдеры и permissions. Нужны новые источники данных. [факт по коду;
   оценка по доступности сервисов]
7. **GMS/Firebase/аналитика.** В стоковых APK (YotaHub, Reader, Help) есть
   старые GMS/Firebase; на A11 без GMS они могут падать при старте. При порте
   их надо вычищать. [факт наличия; оценка влияния]
8. **Подпись/лицензия.** Переподпись и распространение проприетарных APK;
   FBReader — GPL; иконки/шрифты/обои — собственность правообладателей.
   Для публичного ROM нужна правовая оценка. [факт/оценка]
9. **32-битность.** Все нативные библиотеки стока — 32-bit ARM. Если
   Lineage 18.1 для YD201 собирается с 32-битным userspace — ок; если
   планируется 64-бит — потребуются 64-битные аналоги/переписывание. [факт
   по ELF; открытый вопрос по конфигурации сборки]
10. **EPD-дисплей отсутствует в A11.** `Epd.getDisplayType()`,
    `createDisplayContext`, AppWidgetHost на EPD, WindowManager-окна SystemUI —
    всё это невозможно без второго дисплея. Наш shell-подход это обходит. [факт]
11. **YotaHub front-launcher.** Если нужен и стоковый фронт-лаунчер — это
    отдельный большой проект; в Lineage будет свой launcher. В отчёте
    рассматривается только EPD-часть. [факт]
12. **`uses-feature API_YD201_006`** у YotaReader отсутствует в
    `features.xml` образа (там только 005). Вероятно, не мешает
    предустановке, но при установке APK на A11 может проверяться. [факт
    отсутствия; гипотеза о влиянии]

---

## 10. Что делать дальше (чек-лист)

1. **Согласовать с тимлидом архитектуру B** (отдельный shell поверх нового
   менеджера, fb-путь) и минимальный контракт `IYotaEpd` (§7.2). Зафиксировать
   формат кадра, единицы update_type/dithering, способ доступа к тачу.
2. **Реализовать в менеджере** lock/unlock + isLocked, setLockIconVisible,
   mirror, callbacks, submitFrame и (позже) per-app параметры.
3. **Перенести прототип** `work/yota-apps-port/prototype/YotaEpdShell` в
   `device/yota/yotaphone2/epd/YotaEpdShell` (или в отдельный vendor-модуль),
   подключить `Android.bp`/`PRODUCT_PACKAGES`; переименовать в `YotaEpdShell`,
   решить вопрос priv-app/подписи. Встроить `BinderEpdBackend` вместо
   `LocalEpdBackend`; в цикле обновления кадра вызывать `submitFrame`.
4. **Довести виджеты** до реальных данных в порядке: часы (просто) → SMS/звонки
   (Telephony/ContactsProvider, runtime-permissions) → RSS (свой парсер/источник)
   → погода (новый API; старый AccuWeather не полагаться).
5. **Реализовать lock-режим**: иконка при `isLocked`, разблокировка через
   API/жест, home остаётся на экране; фронт не блокировать.
6. **Mirror**: проверить текущий `epd_mirror` на EPD; для интерактива
   продумать более быстрый путь (чтение слоёв/дисплея, dirty regions).
7. **EpdOptimizer**: перенести JSON-семантику в менеджер; значения по
   умолчанию из `master.cfg`; решить, какие поля реально поддержать на
   драйвере; при желании — простое UI-редактирование
   `/data/.../epd_optimizer/*.cfg`.
8. **Reader**: выбрать между портом открытого FBReader/KOReader и
   собственным минимальным EPD-ридером; использовать извлечённые шрифты,
   `QuickGuide`, книжные виджеты как референс; без GMS.
9. **Cover/гид**: после основной части — слайдшоу обложек и офлайн-гайд;
   фронт-обои/раскладку (`wallpapers/`, `partner_default_layout.xml`) —
   по желанию.
10. **Проверить на устройстве** (когда можно): SELinux-денайлы, доступ к fb,
    производительность обновления EPD, корректность dithering/ghosting,
    работу тача и жизненный цикл экрана/заблокированного состояния.

---

### Приложение A. Быстрые ссылки на ключевые факты

- Геометрия/пресеты: `extracted/yotahub/presets.md`.
- Протокол виджетов и все провайдеры: `extracted/widgets/widget_catalog.md`.
- Зависимости приложений: `analysis/deps_summary_all.txt`,
  `analysis/yota_import_classification.json`.
- Классы Yota в framework/services/internal: `analysis/stock_framework_yota_classes.txt`.
- Конфиги оптимизатора: `extracted/epdoptimizer/`.
- Прототип: `work/yota-apps-port/prototype/YotaEpdShell/` (+ `README.md`,
  `build_apk.sh`, `build/YotaEpdShellProto-debug.apk`).
- Скрипты анализа/извлечения: `work/yota-apps-port/*.py`, `*.sh`.
