# Sensor Box for Android 6.93 — патч для YD201 / LineageOS 18.1

## Файлы

| Файл | Назначение |
|---|---|
| `SensorBox-original.apk` | исходный APK `imoblife.androidsensorbox` 6.93 (versionCode 27, targetSdk 28) |
| `SensorBox-noads-signed.apk` | патченный APK (platform key), установлен на устройстве; без рекламы/WebView, detail-активити работают |

Установка (подпись отличается от оригинальной, поэтому старая версия удаляется):
```sh
adb uninstall imoblife.androidsensorbox
adb install -r SensorBox-noads-signed.apk
```

## Почему понадобился патч

1. Оригинал при запуске зависает на `SplashActivity`: она ждёт загрузки рекламы
   AdMob/Aibidder (WebView) и без GMS/сети не завершается. Через 5 с — ANR; на
   ядре 3.4 ANR-дамп через `crash_dump`/`tombstoned` убивает
   `netd`/`surfaceflinger` и перезапускает zygote (см. `../SENSORBOX.md`).
2. WebView в приложении падает с SIGSEGV в Chromium (`ThreadPoolSingl`,
   crashpad).
3. В detail-активити (`SensorMagnActivity` и др.) `onCreate` вызывает
   `BaseTrackActivity.a(AdListener)` → `AdView.loadAd()`; после удаления
   AdView это давало NPE, и приложение выгружалось при открытии любого датчика.

## Что изменено в APK

1. `AndroidManifest.xml`:
   - `SplashActivity` больше не launcher (`exported=false`, без MAIN/LAUNCHER);
   - `AndroidSensorBoxActivity` — exported launcher с MAIN/LAUNCHER;
   - у `<application>` удалён `android:name="imoblife.androidsensorbox.BaseApplication"`
     (не выполняем инициализацию GMS/ads/WorkManager при старте).
2. `smali/util/ui/BaseTrackActivity.smali`:
   - в `onCreate` после Umeng/prefs вырезан блок создания AdMob `AdView` и
     Aibidder `AdxBannerView` + `adxlib/a/a` (WebView/MRAID);
   - `a(Lcom/google/android/gms/ads/AdListener;)V` и `a(Lcom/aibidder/adxlib/a;)V`
     заменены на no-op (`return-void`), чтобы detail-активити не обращались к
     null-полям `r`/`s`;
   - `onResume`/`onPause` (Umeng) и остальная логика не тронуты.
3. Пересобрано `apktool 2.9.3`, подписано platform key
   (`build/make/target/product/security/platform.{pk8,x509.pem}`).

## Проверено

- запуск через launcher открывает `AndroidSensorBoxActivity` (сетка SENSOR BOX);
- **Magnetic Sensor** открывается: `SensorMagnActivity`, живые значения
  (`X=113, Y=4, Z=-70`, `130 µT`, график меняется), NPE/выгрузки нет;
- процесс живёт, `am_proc_died`/`SIGSEGV` нет;
- `dumpsys sensorservice` — `Total 24 h/w sensors, 24 running`, события AK8963
  (`8x.x, 1x.x, -4x.x` µT) идут;
- системные кнопки навигации видны (static RRO `NavBarEnable`).

## Связанное: магнитный датчик и `libAKM8963.so`

В системе не хватало стоковой `/vendor/lib/libAKM8963.so` (AKM8963/AKMD,
загружается `sensors.qcom` для магнитной калибровки). Она восстановлена из
`vendor/lib/libAKM8963.so` из стоковой/Lineage-базы и добавлена в
`device/yota/yotaphone2/prebuilts/` + `device.mk`. Сенсорные бинарники и
`sensor_def_qcomdev.conf` идентичны стоку. Подробнее — `../SENSORBOX.md`.

## Ограничения

- Реклама удалена; экраны, завязанные на WebView/рекламу, могут работать иначе.
- Temperature/Pressure в списке с красным «нет» — таких датчиков в YD201 нет.
- Патч сделан для версии 6.93; при обновлении приложения его нужно повторять.
- Если компас будет «уводить» — проверить калибровку AKM (см.
  `../SENSORBOX.md`).
