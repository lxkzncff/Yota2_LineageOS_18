# YotaPhone 2 (YD201, msm8974): camera HAL и поддержка камеры в LineageOS 18.1 / Android 11

**Дата:** 2026-12-17  
**Режим:** только чтение исходников/образов, без устройства, adb/fastboot и без правок
`<lineage-18.1>`, `Repo/device`, `Repo/vendor`, `Repo/kernel-src`.
Всё созданное лежит в `docs/yota-camera/` и `work/yota-camera/`.

**Обозначения:** **[факт]** — подтверждено файлом/кодом (путь указан),
**[вывод]** — следует из фактов и кода, **[риск/гипотеза]** — требует проверки на
устройстве или в сборке. На устройстве ничего не запускалось, поэтому все
утверждения о поведении Android 11 — статический анализ + знание AOSP 18.1.

## 1. Короткий ответ

1. **[факт] Камера сейчас отсутствует не из-за ядра.** В текущей сборке 18.1 есть
   `cameraserver`, `libcameraservice.so`, `libcamera_client.so`, HIDL-клиенты
   `android.hardware.camera.provider@2.4.so`, `camera.device@1.0/3.x.so`,
   приложение `com.android.camera2` (`Camera2.apk`). **Нет всего userspace-слоя
   камеры**: нет реализации camera provider, нет VINTF-записи о camera.provider,
   нет CAMERA HAL и вендорских камерных библиотек, нет `mm-qcamera-daemon`,
   нет init-сервиса `qcamerasvr`, нет `/data/misc/camera`, нет `media_profiles.xml`.
   Ядро при этом уже содержит все основные камерные драйверы
   (`CONFIG_MSMB_CAMERA=y`, `CONFIG_MSM_CAMERA_SENSOR=y`, `CONFIG_MSM_CCI/CSIPHY/
   CSID/ISPIF/CPP`, `CONFIG_MSMB_JPEG=y`, `CONFIG_MSM_ADSPRPC=y`, ION/IOMMU).
2. **[вывод] Минимальный реальный путь — HIDL camera provider 2.4 legacy
   passthrough + стоковые бинарники Yota.** Это тот же приём, который использует
   bacon 18.1 на том же msm8974: VINTF-запись
   `@2.4::ICameraProvider/legacy/0` с `transport arch="32" passthrough`,
   библиотеки `android.hardware.camera.provider@2.4-impl.so` и
   `android.hardware.camera.provider@2.4-legacy.so` в `/vendor/lib[/hw]`,
   НЕ нужен отдельный `camera.provider@2.4-service` и его init rc.
   `CameraProviderManager` находит такой provider через
   `IServiceManager::listManifestByInterface` (см. §4).
3. **Критичное ограничение (проверено статически).** Стоковый
   `camera.msm8974.so` имеет `module_api_version = CAMERA_MODULE_API_VERSION_1_0`
   (0x0100), т.е. является Camera HAL API 1.0. В Android 11
   `CameraModule` для module API < 2.0 принудительно выставляет
   `device_version = CAMERA_DEVICE_API_VERSION_1_0` и не вызывает
   `set_callbacks/open_legacy/set_torch_mode/init`. Значит, на 18.1 стоковый
   HAL будет виден как **Camera1-устройство** (`device@1.0/legacy/N`).
   - приложения **Camera1 API** (`android.hardware.Camera`) — путь есть;
   - AOSP Camera2 app использует библиотеку `android-ex-camera2-portability`;
     при `camera2.portability.force_api=1` (это уже стоит в
     `device/yota/yotaphone2/system.prop:36`) он идёт через Camera1 и должен работать;
   - приложения **Camera2 API** (`android.hardware.camera2`, включая стоковый
     `YotaSelfie`) при `device_version=1.0` получат ошибку
     `ERROR_DEPRECATED_HAL` («does not support camera2 API»), см.
     `CameraService::makeClient` в AOSP 11. Для Camera2 API нужен HAL с
     module API ≥ 2.0/HAL3 — это отдельная, гораздо большая работа.
4. **[факт] YotaSnap — это НЕ камера, а приложение скриншотов на EPD.**
   `com.yotadevices.yotaphone2.snap`: нет `CAMERA` в манифесте, есть
   `READ_FRAME_BUFFER`, `MakeScreenshotService`,
   `ScreenshotOptimizingService`, `ScreenshotReceiver`,
   permission `com.yotadevices.snap.screenshot.READ`, feature
   `API_YD201_005`. Стоковое EPD-приложение камеры — **YotaSelfie**
   (`com.yotadevices.yotaphone2.yotaselfie`, `Camera2` API + Yota SDK).
   Поэтому `onYotaSnap()` в `YotaEpdShell` нельзя без отдельного решения
   вешать на камеру: в стоке это скриншот. Если продуктово решено сделать
   кнопку камерой — это отдельный Intent на AOSP-камеру (см. §7).
5. **[риск/гипотеза] Главный технический риск P0 — совместимость стоковых
   Android 6 бинарников (HAL, daemon, 183 vendor lib) с bionic/libc++ Android 11.**
   Отдельный provider и HAL-обвязка строятся из исходников AOSP 18.1 и
   совместимы; риск именно в старых проприетарных `.so`. На устройстве это
   проверяется за один boot: `dumpsys media.camera` и logcat. Если старые
   бинарники не загрузятся, запасной вариант — A11-собранный
   `camera.msm8974.so` из bacon 18.1 (у него тоже module API 1.0) вместе с
   Yota sensor libs/daemon, но это уже эксперимент, а не минимальный путь.

## 2. Источники и что именно проверялось

- Сток 6.0.1: `Repo/6.0.1-RU1.1.47/system.img` (ext4, читалось `debugfs`),
  `Repo/boot601/ramdisk_root/` (`init*.rc`, `file_contexts`, `default.prop`).
- Текущая сборка: `<lineage-18.1>`, продукт
  `out/target/product/yotaphone2` (system.lib, system.vendor, VINTF, init rc,
  `device/yota/yotaphone2`, `vendor/yota/yotaphone2`).
- Эталон bacon 18.1: `Repo/lineage-base/18.1-gps/system/` (VINTF, vendor libs),
  `Repo/lineage-base/18.1-work/system.img` (HAL, daemon, system/vendor libs),
  `Repo/lineage-base/lineage-18.1-20220825-nightly-bacon-signed.zip`.
- Исходники AOSP 18.1 в build tree: `frameworks/av/services/camera/libcameraservice/`,
  `hardware/interfaces/camera/provider/2.4/default/`,
  `hardware/interfaces/camera/common/1.0/default/`,
  `frameworks/ex/camera2/portability/`, `frameworks/av/media/libmedia/MediaProfiles.cpp`,
  `device/qcom/sepolicy-legacy/`.
- Ядро: `device/yota/yotaphone2/kernel/yotaphone2_defconfig`,
  `out/.../obj/KERNEL_OBJ/.config`, `Repo/boot601/{dt.img,vmlinux.bin,kernel.bin}`,
  `out/.../dt.img`. DT разобран `dtc` (script `work/yota-camera/extract_dtbs.py`).
- APK: `YD_YotaSnap.apk`, `YD_YotaSelfie.apk`, `YD_YotaSmile.apk`,
  `CameraMirroring.apk`, `GoogleCamera.apk` из стока; `aapt`, распаковка dex.
- Статические проверки ELF: `readelf -d/-s/-r`, `nm -D`, `objdump -d`.

Все скрипты и сырые выгрузки — в `work/yota-camera/`; полезные бинарники —
в `docs/yota-camera/extracted/` (206 позиций в `manifest.json`, 18 МБ).

## 3. Инвентаризация

### 3.1 Стоковый Android 6.0.1 (YD201)

| Объект | Путь в образе | Размер | Роль / факт |
|---|---|---:|---|
| Camera HAL | `/lib/hw/camera.msm8974.so` | 309 136 | QCOM QCamera2; экспортирует `HMI`; **module API 1.0**; DT_NEEDED: `libcamera_client`, `liblog`, `libhardware`, `libutils`, `libcutils`, `libdl`, `libmmcamera_interface`, `libmmjpeg_interface`, `libc++`, `libc`, `libm` |
| mm-camera daemon | `/bin/mm-qcamera-daemon` | 22 068 | запускается сервисом `qcamerasvr` от `user camera`; создаёт сокет `/data/misc/camera/cam_socket%d`; линкует `liboemcamera`, `libmmcamera2_stats_modules`, `iface`, `isp`, `sensor`, `pproc`, `imglib` |
| Ядро камеры (userspace) | `/vendor/lib/liboemcamera.so` | 50 684 | загружает `libmmcamera_tuning` и `libmmcamera2_*` |
| Интерфейсы | `/lib/libmmcamera_interface.so`, `/lib/libmmjpeg_interface.so` | 75 392 / 50 684 | нужны HAL/daemon; в текущем продукте 18.1 отсутствуют |
| Прочее | `/lib/libqomx_core.so` | 17 916 | DT_NEEDED камерных/JPEG-библиотек; в продукте 18.1 отсутствует |
| Камерные вендор-библиотеки | `/vendor/lib/` | 183 файла, ~18 МБ вместе с прочим | `libmmcamera2_*`, `libmmcamera_*` (сенсоры), `libchromatix_*`, `libactuator_*`, JPEG, `libsensor1/reg`, `libadsprpc`, `libfastcv*`; полный список — `extracted/camera-vendor-libs.txt` |
| ADSP | `/bin/adsprpcd`, `/vendor/lib/libadsprpc.so`, `/dev/adsprpc-smd` | — | нужны для ADSP-части камеры (`fastcv`, `faceproc`) |
| init | `init.target.rc` | — | `on boot: insmod adsprpc.ko; start qcamerasvr`; `service qcamerasvr /system/bin/mm-qcamera-daemon` (late_start, user camera, group camera system inet input graphics); `init.qcom.rc`: `mkdir /data/misc/camera 0770 camera camera` |
| SELinux | ramdisk `file_contexts` | — | `/system/bin/mm-qcamera-daemon` → `mm-qcamerad_exec`; `/data/misc/camera` → `camera_data_file`; `/dev/v4l-subdev*`, `/dev/media*` → `camera_device`; `/dev/adsprpc-smd` → `qdsp_device` |
| Свойства | ramdisk `default.prop`, `/system/build.prop` | — | `camera2.portability.force_api=1`; `ro.qc.sdk.camera.facialproc=false`; `ro.qc.sdk.gestures.camera=false` |
| Камера-приложение (front) | `/app/GoogleCamera/GoogleCamera.apk` | 21 700 645 | Google Camera 2.7, Camera1, GMS-зависимая; не для 18.1 |
| EPD-камера | `/app/YD_YotaSelfie/YD_YotaSelfie.apk` | — | `com.yotadevices.yotaphone2.yotaselfie`; permission `CAMERA`, `FLASHLIGHT`, SDK permission `ACCESS_BACKSCREEN`; **Camera2 API** + Yota SDK |
| EPD screenshot | `/app/YD_YotaSnap/YD_YotaSnap.apk` | — | **факт:** скриншоты; `READ_FRAME_BUFFER`, `MakeScreenshotService`, `ScreenshotReceiver`, custom permission `...snap.screenshot.READ`; **CAMERA permission отсутствует** |
| YotaSmile | `/app/YD_YotaSmile/YD_YotaSmile.apk` | — | не камера: `ACTION_TAKE_SCREENSHOT`, Yota SDK; CAMERA permission отсутствует |
| CameraMirroring | `/app/CameraMirroring/CameraMirroring.apk` | 4 591 | оболочка mirror-mode, камерного API нет |

**[факт] По module API 1.0 — доказательство.** В `camera.msm8974.so` объект `HMI`
(vaddr `0x4c008`, размер 176) на `init_array` копируется из шаблона по адресу
`0x4a2a0` (128 байт). В шаблоне: tag `0x48574d54` («HWMT»), слово по +4 =
`0x01000100`, т.е. `module_api_version=0x0100`
(`CAMERA_MODULE_API_VERSION_1_0`), `hal_api_version=0x0100`; строки
`camera`, `QCamera Module`, `Qualcomm Innovation Center Inc`; поле
`methods` (+0x14) релоцируется на `QCamera2Factory::mModuleMethods`; по +0x80/+0x84
лежат только `get_number_of_cameras` и `get_camera_info`. Это ровно ABI
`camera_module_t` API 1.0. То же самое у `camera.msm8974.so` из bacon 18.1
(шаблон `0x41018`, те же `0x01000100`) — т.е. это не особенность Yota, а
наследие QCOM HAL. Разбор — `extracted/analysis/hmi_template.txt`,
`extracted/analysis/bacon_hmi_template.txt`, скрипт
`work/yota-camera/hmi_template.py`, `bacon_hmi_template.py`.

### 3.2 Текущая сборка LineageOS 18.1 (yotaphone2)

**[факт] Есть:**
- `/system/lib`: `libcameraservice.so`, `libcamera_client.so`, `libcamera_metadata.so`,
  `libcamera2ndk.so`, `android.hardware.camera.provider@2.4/2.5/2.6.so`,
  `android.hardware.camera.device@1.0/3.2/3.3/3.4/3.5/3.6.so`,
  `android.frameworks.cameraservice.service@2.0/2.1.so` и др.;
- `/system/bin/cameraserver` + `/system/etc/init/cameraserver.rc` (user cameraserver,
  group audio camera input drmrpc);
- `com.android.camera2` в `/system/system_ext/priv-app/Camera2/Camera2.apk`
  (LineageOS Camera2, `android-ex-camera2-portability`), whitelist
  `system_ext/etc/permissions/privapp_whitelist_com.android.camera2.xml`;
- `packages/apps/Camera2` (исходники, LineageOS 18.1), `frameworks/ex/camera2/portability`;
- свойства `camera2.portability.force_api=1` (`device/yota/yotaphone2/system.prop:36`);
- SELinux-режим в cmdline: `androidboot.selinux=permissive` (BoardConfig.mk).

**[факт] Нет** (проверено в `out/target/product/yotaphone2`):
- нет `android.hardware.camera.provider@2.4-impl.so` и `camera.device@*-impl.so`
  в `system/vendor/lib[/hw]`;
- в `system/vendor/etc/vintf/manifest.xml` только GNSS (+ платформенные
  fragment'ы), записи `camera.provider` нет; `system/etc/vintf/manifest.xml` —
  платформенный, camera.provider там не объявлен устройством;
- нет `camera.msm8974.so`, `mm-qcamera-daemon`, `libmmcamera_*`, `liboemcamera`,
  `libadsprpc`, `libqomx_core`, `libmmcamera_interface`/`libmmjpeg_interface`;
- нет `/data/misc/camera` в init (создаётся только `/data/misc/cameraserver`);
- нет `media_profiles.xml` в system/vendor/etc (Product media_profiles_V1_0.dtd
  есть, но XML-профилей нет);
- в `device/yota/yotaphone2/device.mk` нет `PRODUCT_PACKAGES` с camera provider,
  нет `DEVICE_MANIFEST_FILE` с camera.

**Вывод:** cameraserver стартует, но provider-менеджеру нечего перечислять —
`listManifestByInterface(ICameraProvider)` пуст, провайдер не подгружается,
`getNumberOfCameras` некому отдать. Никаких «сломанных» камерных логов в
имеющихся логах нет, потому что ни один камерный слой ещё не установлен.

### 3.3 Эталон bacon 18.1 (msm8974, рабочий)

**[факт]** `Repo/lineage-base/18.1-gps/system/vendor/etc/vintf/manifest.xml`:

```xml
<hal format="hidl">
    <name>android.hardware.camera.provider</name>
    <transport arch="32">passthrough</transport>
    <version>2.4</version>
    <interface><name>ICameraProvider</name><instance>legacy/0</instance></interface>
    <fqname>@2.4::ICameraProvider/legacy/0</fqname>
</hal>
```

и в `/vendor/lib` лежат `android.hardware.camera.provider@2.4-legacy.so`,
`@2.4-external.so`, `camera.device@1.0/3.2/3.3/3.4/3.5/3.6-*impl.so`, а в
`/vendor/lib/hw` — `android.hardware.camera.provider@2.4-impl.so`
([факт] из `Repo/lineage-base/18.1-gps/system/vendor/lib` и `18.1-work/system.img`).
Отдельного `camera.provider@2.4-service`/rc **нет**. Camera HAL bacon —
`/system/lib/hw/camera.msm8974.so` (277 548), daemon —
`/system/vendor/bin/mm-qcamera-daemon` (9 440); sensor libs другие
(imx214/ov5648) — их нельзя тащить на Yota. Свойство
`camera2.portability.force_api=1` присутствует и в bacon build.prop.

Это и есть эталон: **провайдер и его библиотеки — общие, HAL/daemon/sensor
libs — от своего устройства**. Для Yota берём HAL/daemon/libs из стока Yota,
а provider-стек собираем из AOSP.

### 3.4 Ядро и device tree

**[факт]** Текущий `.config` (`out/.../obj/KERNEL_OBJ/.config`):
`CONFIG_MSMB_CAMERA=y`, `CONFIG_MSM_CAMERA_SENSOR=y`, `CONFIG_MSM_CPP=y`,
`CONFIG_MSM_CCI=y`, `CONFIG_MSM_CSI30_HEADER=y`, `CONFIG_MSM_CSIPHY=y`,
`CONFIG_MSM_CSID=y`, `CONFIG_MSM_EEPROM=y`, `CONFIG_MSM_ISPIF=y`,
`CONFIG_MSMB_JPEG=y`, `CONFIG_MSM_ADSPRPC=y`, `CONFIG_ION_MSM=y`,
`CONFIG_MSM_IOMMU=y`. Включённых per-sensor драйверов
(`CONFIG_IMX134/OV5648/OV8865/S5K.../GC0339/...`) нет.

**[факт]** В стоковом `vmlinux.bin` также нет строк `imx135`, `s5k3l1yx`,
`ov2720` и нет per-sensor драйверов; камерный стек стока использует
`CONFIG_MSM_CAMERA_SENSOR=y` и userspace-библиотеки сенсоров
(`libmmcamera_<sensor>.so`), которые и делают программирование сенсора.
Т.е. отсутствие `CONFIG_IMX135` — не регрессия относительно стока.

**[факт]** В `dt.img` (и стоковом, и текущем) есть узлы
`qcom,camera@0/1/2/6c/6e/20/90`, `qcom,cci`, `qcom,eeprom`, `qcom,actuator`,
`qcom,camera-led-flash` и `qcom,sensor-name` для `imx135`, `ov2720`,
`s5k3l1yx`, `mt9m114`. Camera-строки в текущем и стоковом `dt.img`
совпадают; сам `dt.img` побайтно отличается (md5 `c805...` против
`f276...`), но по камере это те же имена/узлы. Модель в DTB —
Qualcomm MTP/FLUID/CDP, «Yota» в DT нет. Какой именно DTB выбирает bootloader,
по образу не определить; вероятный сенсор — `s5k3l1yx` (8 МП) и `ov2720` (2 МП),
но это **[гипотеза]**, проверить на устройстве по `dmesg`/`/dev/v4l-subdev*`.

**[вывод]** Для P0 правки ядра/DT не нужны: камерное ядро уже собрано так же,
как в стоке. Если после userspace-стека сенсор не появится в
`/dev/v4l-subdev*`, отдельно проверить, какой сенсор реально выбран и как
стоковый kernel использует generic `msm_sensor` (возможно, потребуется
включить/добавить драйвер сенсора — в дереве есть `sensor/imx135.c`,
`ov2720.c`, `s5k3l1yx.c`, но они не входят в Kconfig/Makefile).

## 4. Как устроена камера в Android 11 и что из этого уже есть

### 4.1 Обязательные компоненты

1. **cameraserver** (`/system/bin/cameraserver`) — уже есть.
2. **HIDL camera provider 2.4** (`ICameraProvider`). Для старых HAL1/legacy
   используется `LegacyCameraProviderImpl_2_4` из
   `hardware/interfaces/camera/provider/2.4/default/`:
   - `android.hardware.camera.provider@2.4-impl.so` (в `/vendor/lib/hw`),
   - `android.hardware.camera.provider@2.4-legacy.so`, `...-external.so`,
   - `camera.device@1.0-impl.so`, `camera.device@3.2/3.3/3.4/3.5-impl.so`,
     `camera.device@3.4/3.5/3.6-external-impl.so`.
   Это **общие AOSP-модули**, их можно собрать из исходников; в
   `hardware/interfaces/camera/.../Android.bp` они уже есть.
3. **VINTF-запись** (manifest fragment) с
   `@2.4::ICameraProvider/legacy/0`, transport `passthrough`, `arch="32"`.
4. **Camera HAL** (`hw_get_module("camera")` → `camera.msm8974.so`) и его
   зависимости.
5. **mm-camera daemon** `mm-qcamera-daemon` (обычно `/vendor/bin`), init
   сервис `qcamerasrv`, `/data/misc/camera`.
6. **SELinux-метки/правила** (`mm-qcamerad`, `camera_data_file`,
   `usb`/`v4l`/`adsprpc`); пока сборка permissive.
7. **media_profiles.xml** для записи видео (не для preview/photo).
8. **ADSP**: `adsprpcd` + `libadsprpc.so` + `/dev/adsprpc-smd` (ядро уже
   `MSM_ADSPRPC=y`).

### 4.2 Почему provider находится без service

**[факт]** `CameraProviderManager::HardwareServiceInteractionProxy::listServices()`
в `frameworks/av/services/camera/libcameraservice/common/CameraProviderManager.cpp`
вызывает `IServiceManager::listManifestByInterface(ICameraProvider::descriptor)`.
Т.е. cameraserver перечисляет **инстансы, объявленные в VINTF-манифесте**, а не
только зарегистрированные сервисы. Далее `addProviderLocked("legacy/0")` делает
`ICameraProvider::tryGetService("legacy/0")`; для passthrough-записи libhidl
вызывает `HIDL_FETCH_ICameraProvider` из
`android.hardware.camera.provider@2.4-impl.so` прямо в процессе cameraserver.
Именно поэтому в bacon нет service/rc и всё работает. Нам достаточно
повторить VINTF + библиотеки.

**Требуемые модули (проверить сборкой; имена из `Android.bp`):**

```
android.hardware.camera.provider@2.4-impl
android.hardware.camera.provider@2.4-legacy
android.hardware.camera.provider@2.4-external
camera.device@1.0-impl
camera.device@3.2-impl
camera.device@3.3-impl
camera.device@3.4-impl
camera.device@3.4-external-impl
camera.device@3.5-impl
camera.device@3.5-external-impl
camera.device@3.6-external-impl
```

`android.hardware.camera.provider@2.4-service` **не нужен** (если всё же
использовать сервисный вариант, появятся лишний rc, hwbinder-регистрация и
SELinux-домен `hal_camera_default`; для минимального пути не надо).

### 4.3 Camera1 vs Camera2 на стоковом HAL

**[факт]** В AOSP 11
`hardware/interfaces/camera/common/1.0/default/CameraModule.cpp`:
- `getDeviceVersion()` при `module_api_version < CAMERA_MODULE_API_VERSION_2_0`
  возвращает `CAMERA_DEVICE_API_VERSION_1_0` (строки 367-382);
- `getCameraInfo()` при API < 2.0 после вызова `get_camera_info()` принудительно
  ставит `info->device_version = CAMERA_DEVICE_API_VERSION_1_0` (279-288);
- `setCallbacks()` не вызывается при API < 2.1; `openLegacy` недоступен при
  API < 2.3; `init()` не вызывается при API < 2.4.
- `CameraService::makeClient()` при `deviceVersion=1.0` и Camera2-маршруте
  возвращает `ERROR_DEPRECATED_HAL`; `supportsCameraApi(..., API_VERSION_2)`
  для версии 1.0 возвращает false. Т.е. Camera2-API приложение открыть такую
  камеру не может — это не наша ошибка конфигурации, а штатное поведение
  Android 11 для HAL1.

**[вывод]** После подключения стокового HAL:
- `dumpsys media.camera` должен показать одно/два устройства с
  `device version: 0x100` (Camera1);
- `camera.device@1.0-impl.so` и `ICameraProvider/legacy/0` будут реально
  использоваться; `camera.device@3.x-impl` — только как DT_NEEDED зависимость
  provider-библиотеки;
- AOSP Camera2 app пойдёт по Camera1-пути (при `force_api=1`), а **не** по
  Camera2. Поэтому `camera2.portability.force_api=1` менять/удалять на P0
  нельзя — иначе приложение попытается открыть Camera2 и получит отказ.

**Отдельно:** если на стоке YotaSelfie (Camera2) реально работал, значит,
стоковая Android 6 платформа обрабатывала module API 1.0 иначе, чем AOSP 11
(либо YotaSelfie имеет fallback). Для Android 11 это неважно: код A11
однозначен и проверяем; это стоит подтвердить `dumpsys media.camera` после
запуска. В отчёте это [вывод], не проверено на устройстве.

## 5. Почему камеры нет сейчас (корневая причина)

1. В `device.mk` и `vendor/yota/yotaphone2` отсутствуют camera provider и
   камерные blobs (только GNSS/QMI/Adreno).
2. Нет VINTF-записи — cameraserver не может перечислить ни один provider.
3. Нет HAL и daemon — даже с provider'ом `hw_get_module("camera")` вернёт
   ошибку.
4. Нет init-сервиса/каталога данных — daemon не запущен, сокета нет.
5. Нет ADSP userspace (`adsprpcd`/`libadsprpc`) — часть функций (ADSP,
   fastcv/faceproc) недоступна; для базового preview может понадобиться.
6. Нет `media_profiles.xml` — запись видео/Camera2-профили неполны.
7. Ядро и DT уже готовы; проблема не в них.

## 6. План

### P0 — минимальный рабочий preview/photo (Camera1)

Цель: после сборки и прошивки `dumpsys media.camera` показывает камеру,
AOSP Camera2 app (или Camera1-приложение) открывает preview и делает снимок.
Camera2 API на этом этапе не цель.

**P0.1. Разложить blobs из `docs/yota-camera/extracted/` в vendor-дерево**
(точные имена — `extracted/vendor-lib/`, `extracted/system-lib/`):

| Из extracted | Куда в `vendor/yota/yotaphone2/` | В образе |
|---|---|---|
| `hal/camera.msm8974.so` | `proprietary/lib/hw/camera.msm8974.so` | `/vendor/lib/hw/` |
| `bin/mm-qcamera-daemon` | `proprietary/bin/` | `/vendor/bin/` |
| `bin/adsprpcd` | `proprietary/bin/` | `/vendor/bin/` |
| `system-lib/libmmcamera_interface.so`, `libmmjpeg_interface.so`, `libqomx_core.so`, `libmm-qcamera.so` | `proprietary/lib/` | `/vendor/lib/` |
| `vendor-lib/*.so` (183 шт.) | `proprietary/lib/` | `/vendor/lib/` |
| `etc/media_profiles.xml` | `proprietary/etc/` | `/vendor/etc/` (или `PRODUCT_COPY_FILES`) |
| `bin/mm-qcamera-app` | `proprietary/bin/` (опционально) | `/vendor/bin/` |

В `vendor/yota/yotaphone2/Android.mk`:
- добавить 183 + 4 имён в `VENDOR_LIBS` (`extracted/camera-vendor-libs.txt`,
  `extracted/camera-system-libs.txt`);
- `$(eval $(call add-vendor-hw-lib,camera.msm8974))`;
- `$(eval $(call add-vendor-bin,mm-qcamera-daemon))`, `add-vendor-bin,adsprpcd`
  (при желании `mm-qcamera-app`);
- для `media_profiles.xml` — новый `add-vendor-etc` (по аналогии с
  `add-vendor-data` с `LOCAL_MODULE_PATH := $(TARGET_OUT_VENDOR)/etc`) или
  `PRODUCT_COPY_FILES`.

В `vendor/yota/yotaphone2/yotaphone2-vendor.mk`: перечислить все эти prebuilt
имена в `PRODUCT_PACKAGES` (иначе они не попадут в образ). Проверить, что
имена не конфликтуют с AOSP-модулями (проверено: `libqomx_core`,
`libmmcamera_interface`, `libadsprpc` и т.п. в AOSP-модулях не найдены).

**P0.2. Provider-стек в `device/yota/yotaphone2/device.mk`:**

```make
PRODUCT_PACKAGES += \
    android.hardware.camera.provider@2.4-impl \
    android.hardware.camera.provider@2.4-legacy \
    android.hardware.camera.provider@2.4-external \
    camera.device@1.0-impl \
    camera.device@3.2-impl \
    camera.device@3.3-impl \
    camera.device@3.4-impl \
    camera.device@3.4-external-impl \
    camera.device@3.5-impl \
    camera.device@3.5-external-impl \
    camera.device@3.6-external-impl

DEVICE_MANIFEST_FILE += \
    device/yota/yotaphone2/configs/manifest/android.hardware.camera.provider@2.4-legacy.xml
```

Новый файл
`device/yota/yotaphone2/configs/manifest/android.hardware.camera.provider@2.4-legacy.xml`:

```xml
<manifest version="2.0" type="device">
    <hal format="hidl">
        <name>android.hardware.camera.provider</name>
        <transport arch="32">passthrough</transport>
        <version>2.4</version>
        <interface>
            <name>ICameraProvider</name>
            <instance>legacy/0</instance>
        </interface>
        <fqname>@2.4::ICameraProvider/legacy/0</fqname>
    </hal>
</manifest>
```

Отдельный `camera.provider@2.4-service` и rc не добавлять. После сборки
`checkvintf` должен принять manifest (framework matrix уже содержит
camera.provider 2.4+; устройство target-level legacy).

**P0.3. Init (`device/yota/yotaphone2/rootdir/etc/init.qcom.rc`):**

```rc
on post-fs-data
    mkdir /data/misc/camera 0770 camera camera

on boot
    chown system system /dev/adsprpc-smd
    chmod 0664 /dev/adsprpc-smd
    start qcamerasvr

service qcamerasvr /vendor/bin/mm-qcamera-daemon
    class late_start
    user camera
    group camera system inet input graphics

service adsprpcd /vendor/bin/adsprpcd
    class main
    user media
    group media
```

(В ядре `CONFIG_MSM_ADSPRPC=y`, поэтому `insmod adsprpc.ko` из стока не
нужен; `mkdir /data/misc/camera` в текущем init отсутствует.)
SELinux сейчас permissive; в `device/qcom/sepolicy-legacy/common` уже есть
`mm-qcamerad.te`, `adsprpcd.te`, `file_contexts` для
`/vendor/bin/mm-qcamera-daemon` и `/vendor/bin/adsprpcd`, а `cameraserver.te`
разрешает `camera_data_file`. Для P0 добавлять свои `.te` не требуется;
для enforcing проверить avc отдельно.

**P0.4. Свойства:**
- оставить `camera2.portability.force_api=1` (Camera1-маршрут AOSP Camera2
  app); **не** менять на 2;
- по желанию добавить в `system.prop` `ro.qc.sdk.camera.facialproc=false`,
  `ro.qc.sdk.gestures.camera=false` как в стоке (для HAL1 они малоприменимы).

**P0.5. Сборка и прошивка (делает ответственный за устройство, не этот отчёт):**
```
mka systemimage     # или mka bacon
```
Проверить, что в образе появились:
`/system/vendor/lib/hw/android.hardware.camera.provider@2.4-impl.so`,
`/system/vendor/lib/libcamera.device@1.0-impl.so` (и 3.x),
`/system/vendor/lib/hw/camera.msm8974.so`, `/system/vendor/bin/mm-qcamera-daemon`,
`/system/vendor/lib/liboemcamera.so`, `/system/vendor/lib/libmmcamera_interface.so`;
`vintf/manifest.xml` содержит camera.provider.

**P0.6. Проверки на устройстве (после прошивки):**
```
adb shell getenforce                         # ожидается Permissive
adb shell dumpsys media.camera               # должны появиться камеры, device version 0x100
adb shell ps -A | grep -E 'qcam|adsprpcd'
adb shell ls -l /data/misc/camera
adb shell ls -l /dev/v4l-subdev* /dev/media*
adb shell lshal | grep -i camera             # passthrough может не показываться как hwbinder-сервис
adb logcat -b all -s CameraService cameraserver CamPrvdr@2.4-legacy QCamera2HWI QCamera2Factory
```
- запуск AOSP Camera2: выдать runtime-разрешения
  `pm grant com.android.camera2 android.permission.CAMERA` и
  `RECORD_AUDIO`, затем `am start -n com.android.camera2/com.android.camera.CameraActivity`
  (component уточнить в манифесте на устройстве);
- проверить preview, фото, переключение front/back;
- в logcat искать `Loaded "QCamera Module" camera module`,
  `Camera HAL provider`, `mm-qcamera`, ошибки `dlopen`/несовместимых символов.
- Если provider не подхватился:
  `dumpsys media.camera` и `logcat` покажут, на каком этапе
  (`hw_get_module`, `getNumber`, даemon, VINTF).
- Если AOSP Camera2 app падает/не открывает — проверить, что
  `force_api=1`, и что приложение реально использует Camera1 (оно может
  использовать portability API).

**P0.7. Если старые бинарники не загрузятся:**
запасной вариант — взять `camera.msm8974.so` из bacon 18.1 (A11-собранный,
module API 1.0) и попробовать с Yota daemon + Yota sensor libs; либо искать
A11-сборку QCOM camera HAL для msm8974. Это потребует отладки протокола
HAL↔daemon и ABI; заранее не гарантируется. Не смешивать bacon sensor libs
(imx214/ov5648) с Yota.

### P1 — довести камеру до полноценной

- `media_profiles.xml` уже в P0.6; проверить запись видео (camcorder) и
  `media_codecs.xml` при необходимости; для Camera1-видео нужен рабочий
  OMX/mediacodec (в сборке есть `media.omx@1.0-service`; проверить).
- Проверить Camera1-приложения (в т.ч. Google Camera старых версий без GMS,
  Open Camera и т.п., только если они используют Camera1).
- Проверить `adsprpcd`/ADSP: `fastcv`, `faceproc`, стабильность.
- Включить SELinux enforcing и добить правила (если нужно): проверить
  `mm-qcamerad`, `adsprpcd`, `cameraserver` на `/vendor/lib`/`/vendor/bin`,
  `camera_data_file`, `v4l-subdev`, `qdsp_device`; QCOM legacy-политика уже
  содержит большую часть.
- Проверить, что daemon успевает подняться до инициализации provider
  (cameraserver стартует в class main; qcamerasvr — late_start/start on boot;
  при гонке — поднять раньше или перезапустить cameraserver).
- Проверить сенсор/ядро: `/dev/v4l-subdev*`, `dmesg` (какой сенсор
  определился), стабильность suspend/resume, thermal.
- Проверить камеру как систему (system image size ~1.15 ГБ при 1.5 ГБ
  раздела; добавление ~18 МБ blobs — ок).
- Если ABI старого HAL окажется проблемой — перейти к варианту с
  A11-собранным QCOM HAL (bacon) + Yota sensor libs/daemon.

### P2 — Camera2 и EPD-камера

- **Camera2 API** потребует HAL с module API ≥ 2.0/device 3.x. Это может быть
  отдельная сборка QCOM camera HAL из подходящих исходников / портирование
  QCamera2 для msm8974 под A11; в текущем build tree исходников для msm8974
  нет (`hardware/qcom/camera` содержит только msm8998), поэтому это
  существенная работа с высоким риском. Оценка: недели, не дни.
- **YotaSelfie** как приложение: оно использует Camera2 API и Yota SDK
  (`com.yotadevices.sdk`, `ACCESS_BACKSCREEN`), а также EPD-логику. Как есть
  на 18.1 не ставится. Реалистичный путь — собственное EPD-приложение камеры
  на Camera1 (или Camera2, если появится HAL3) с рендером кадра в наш
  EPD-бэкенд; из стока можно взять UX/ресурсы, но не APK как есть.
- **YotaSnap**: кнопку в `YotaEpdShell` логично оставить под скриншоты
  (Framebuffer/EPD), а не под камеру. Если продукт хочет кнопку камеры —
  добавить отдельный Intent/кнопку (см. §7).

## 7. Приложения и кнопки

- **AOSP Camera2 (`com.android.camera2`)** уже в образе. Он использует
  `android-ex-camera2-portability`; `camera2.portability.force_api=1` →
  Camera1 API. При рабочем HAL1 это основной тестовый клиент. Нужны runtime
  разрешения `CAMERA` (и `RECORD_AUDIO` для видео); приложение privapp и
  whitelisted.
- **Camera1-приложения** (сторонние) — ожидаемый путь; требуют CAMERA.
- **Camera2-API приложения** (YotaSelfie, Camera2-API тесты) — не работают
  с module API 1.0 HAL; на 18.1 получат `ERROR_DEPRECATED_HAL`. Это не
  исправляется настройками, только сменой HAL.
- **GoogleCamera** из стока — Camera1/GMS-зависимая, на 18.1 не вариант.
- **YotaSelfie**: EPD-камера; ссылается на `android.hardware.camera2.*`
  (CameraManager, CameraDevice, CaptureRequest/Session, ImageReader), Yota SDK
  и MediaProjection; `CAMERA` permission; feature `API_YD201_005`. Без
  переписывания не ставится. На A11 даже с камерой Camera2-путь этого
  приложения несовместим со стоковым HAL (module API 1.0).
- **YotaSnap**: скриншот-приложение, не камера. `YotaEpdShell.onYotaSnap()`
  сейчас пустая заглушка; в стоке эта кнопка «сфотографировать» экран на EPD
  (semantics). Если нужно сохранить стоковую семантику — реализовать
  screenshot/mirroring, а не камеру; если нужно продуктовое решение «кнопка
  открывает камеру» — это новый сценарий, не порт. Внешний запуск камеры
  делается без CAMERA permission:
  `Intent(MediaStore.ACTION_IMAGE_CAPTURE)` (или explicit
  `com.android.camera2/com.android.camera.CameraActivity`). Если делать
  встроенный preview в `YotaEpdShell`, понадобится `android.permission.CAMERA`,
  runtime-запрос и, вероятно, системное/priv-app размещение; тогда же нужно
  решить, как кадр попадает на EPD (через текущий `epd_mirror`/EPD backend).
- **YotaEpdShell** (текущий): CAMERA permission нет; для внешнего Intent не
  нужен. Для Camera2 API в нём смысла нет при HAL1; для Camera1 — можно
  добавить `Camera.open()` + preview в SurfaceView и рендер в EPD, но это
  P2.

## 8. Риски и трудозатраты

| Риск | Вероятность | Влияние | Комментарий |
|---|---|---|---|
| Старые A6 blobs не совместимы с bionic/libc++ A11 | средняя | высокое | Проверяется первым boot; fallback — A11 HAL bacon + Yota libs/daemon; иначе сложнее |
| Camera2 API не поддерживается | **факт** | ограничение | См. §4.3; для Camera2 нужен HAL3 |
| daemon/cameraserver race | средняя | среднее | Сток стартует qcamerasvr явно; проверить лог; при необходимости старт раньше |
| ADSP/adsprpcd | средняя | среднее | libadsprpc + adsprpcd + permissions; ядро готово |
| SELinux enforcing | низкая/средняя | среднее | Сейчас permissive; QCOM legacy policy уже содержит mm-qcamerad/adsprpcd/cameraserver |
| Неизвестный сенсор/DTB | низкая | среднее | 3 кандидата в DT; включены все sensor libs; проверить `/dev/v4l-subdev*` |
| Дубликаты модулей/размер | низкая | низкое | Имена проверены; 18 МБ при 1.5 ГБ system |
| Требуется Camera2 | — | высокое | Отдельный большой проект |

**Оценки (при отсутствии сюрпризов с ABI):** P0 — 0.5–1 день инженерной
работы (правки + сборка + 1–2 итерации на устройстве); P1 — 1–3 дня
(видео/sepolicy/стабильность); P2 (EPD-камера на Camera1) — 3–7 дней;
Camera2-HAL3 — 2–4 недели и высокий риск (нужен источник/порт QCOM HAL).

## 9. Что осталось открытым

1. Реально ли стоковый HAL/daemon/libs заводятся на bionic A11 без
   shim'ов — проверяется только на устройстве.
2. Какой сенсор и DTB реально выбираются на YD201 (все три sensor libs
   положены; по логам `/dev/v4l-subdev*`/`dmesg` уточнить).
3. Нужен ли фильм/видео и, соответственно, media_codecs/OMX — не входит в
   P0.
4. Нужен ли Camera2 API (например, для YotaSelfie) — если да, это меняет
   объём работ на P2.
5. Продуктовая семантика кнопки YotaSnap: скриншот (сток) или камера (новый
   сценарий), и где размещать кнопку/приложение.

## 10. Артефакты

- **Отчёт:** `docs/yota-camera/REPORT.md`.
- **Извлечённое:** `docs/yota-camera/extracted/` — 206 позиций в
  `manifest.json`/`manifest.md`, 183 vendor libs, `camera.msm8974.so`,
  `mm-qcamera-daemon`, `adsprpcd`, системные интерфейсные libs, media profiles,
  init/props/selinux-вырезки, YotaSelfie.apk (справочно), analysis-файлы;
  `SHA256SUMS.txt`.
- **Скрипты/сырые данные:** `work/yota-camera/` — извлечение образов,
  `debugfs`-выгрузки, разбор HMI (`hmi_template.py`), разбор DT
  (`extract_dtbs.py`), проверка зависимостей (`closure.sh`), логи
  (`*.txt`), исходники AOSP-хелперов (`aosp-src/`).
- **Ключевые файлы-доказательства:**
  - `extracted/analysis/hmi_template.txt` — module API 1.0 стокового HAL;
  - `extracted/analysis/yotasnap_manifest.txt`, `stock-camera-apps.txt`,
    `stock-camera-apps-api.txt` — YotaSnap/YotaSelfie/YotaSmile;
  - `extracted/PRODUCT_PACKAGES.camera.txt` — список Soong-модулей;
  - `extracted/camera-vendor-libs.txt`, `camera-system-libs.txt` — списки для
    vendor-дерева;
  - `work/yota-camera/check_product.txt` — отсутствие camera в текущем
    продукте 18.1;
  - `work/yota-camera/bacon_camera_analysis.txt` — эталон bacon.
