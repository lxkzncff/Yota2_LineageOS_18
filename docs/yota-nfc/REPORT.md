# YotaPhone 2 (YD201, msm8974) — NFC в LineageOS 18.1 (Android 11)

Дата: 2026-12-17. Исследование выполнено только по образам и исходникам, без подключения к устройству и без запуска adb/fastboot. Файлы вне `docs\yota-nfc` и `work\yota-nfc` не изменялись.

Источники, которые реально проверялись:

- стоковый образ `Repo\6.0.1-RU1.1.47\system.img` (Android 6.0.1-RU1.1.47) и ramdisk `Repo\boot601\ramdisk_root`;
- `Repo\boot601\dt.img` и собранный `dt.img` текущей 18.1 (`out\target\product\yotaphone2\dt.img`);
- дерево `Repo\device\yota\yotaphone2`, вендор `Repo\vendor\yota\yotaphone2`, `Repo\kernel-src`, текущий исходник и сборка `<lineage-18.1>`;
- полный образ LineageOS 18.1 bacon `Repo\lineage-base\18.1-work\system.img` (как A11-референс, не как источник для Yota);
- отчёты `docs\yota-modem\REPORT.md`, `docs\yota-apps-port\REPORT.md`, `docs\yota-wifi\REPORT.md` (в них NFC не разбирался; использованы только как проверка контекста).

Извлечённые файлы и манифест: `docs\yota-nfc\extracted\MANIFEST.md`.

---

## 1. Краткий вывод

1. **Железо — NXP PN544, а не PN547/PN553/PN548 и не Qualcomm QCA199x.** Косвенные, но сильные доказательства: в стоковом образе есть только legacy-стек NXP PN544 (`libnfc.so`, `libnfc_jni.so`, `nfc.default.so`), прошивка `libpn544_fw.so`, а в ядре — `CONFIG_PN544_NFC=y` и узел `pn544@28` в активном DTB. Прямого чтения chip-id с устройства не было (устройство не подключалось).
2. **Стоковый NFC — это старый (не NCI/HIDL) стек NXP.** HAL загружается внутри процесса приложения `com.android.nfc`; отдельного NFC-сервиса в init нет. Устройство/hardware node: `/dev/pn544`; I2C 0x28; GPIO 59/58/56 (IRQ/VEN/FIRM).
3. **В текущей сборке Android 11 NFC фактически отсутствует целиком:** нет `Nfc`/`NfcNci.apk`, нет `libnfc*`, нет `nfc.default.so`/`nfc_nci*.so`, нет `libpn544_fw.so`, нет feature-файлов NFC и нет правил доступа к `/dev/pn544`. Ядро при этом уже содержит драйвер PN544 и DTB-узел.
4. **Рекомендуемый путь P0 — не HIDL-стек, а legacy-вариант `Nfc` из дерева 18.1 + старый HAL `nfc.default.so` из стока + прошивка PN544.** Ядро и его конфиг менять не требуется. Это даст чтение тегов, reader mode и, при наличии правильной feature-декларации, Android Beam. **HCE на этом пути не будет**: в legacy-варианте 18.1 методы AID-маршрутизации — заглушки.
5. **Готовый HIDL-путь с PN544 не работает «из коробки»:** современный NXP HAL (`hardware/nxp/nfc`) не знает PN544 (в `NxpNfcCapability.cpp` нет такого chip type; неизвестный HW трактуется как PN80T), а его прошивочный загрузчик и feature-logic рассчитаны на PN547/PN548/PN551/PN553/PN557/PN65x/PN66x/PN80x/PN81x. Это задача P2 с высоким риском, а не P0.
6. **Стоковый `Nfc.apk` нельзя просто положить в Android 11.** Это приложение уровня API 23: оно реализует старый AIDL `INfcAdapter` и рассчитано на старый фреймворк; в 11-м Android у клиента другой интерфейс/набор транзакций. Нужно собирать `Nfc` из исходников 18.1.

---

## 2. Железо и ядро

### 2.1. Что говорит стоковый userspace

| Файл | Факт |
|---|---|
| `/lib/libnfc.so` (337 516 байт) | Legacy-стек NXP: `phLibNfc*`, `phDnldNfc*`, `phDal4Nfc*`; строка загрузки прошивки `/vendor/firmware/libpn544_fw.so`; упоминает `pn544` и `nfc_power` (в исходниках 18.1 эта строка встречается только в UART-ветке `phDal4Nfc_uart.c`). |
| `/lib/libnfc_jni.so` (92 824) | JNI-прослойка `NfcService`; загружает HAL через `hw_get_module(NFC_HARDWARE_MODULE_ID)` и `nfc_pn544_open()`. При `num_eeprom_settings == 0` или пустом `eeprom_settings` печатает `Could not load EEPROM settings` и прерывает инициализацию. |
| `/lib/hw/nfc.default.so` (14 116) | Legacy HAL-модуль `nfc`; содержит строки `pn544`, `/dev/pn544`, `Tegra NFC HW HAL`. Это **не** сегодняшний пример из `hardware/libhardware/modules/nfc` (там сейчас `Default NFC HW HAL` и нет EEPROM/узла). |
| `/vendor/firmware/libpn544_fw.so` (54 556) | Прошивка PN544; загружается стеком NXP. |
| `/lib/libnfc_ndef.so` (13 820) | NDEF-часть того же legacy-стека. |

В образе **нет** `nfc.msm8974.so`, `nfc_nci.*.so`, `libnfc-nci.so`, `libnfc-nxp.conf`, `libnfc-brcm.conf`, `libnfc.so` версии NCI. Это принципиально отличает Yota от bacon/большинства NCI-устройств.

### 2.2. DTB и активный узел NFC

`Repo\boot601\dt.img` содержит 30 DTB (декодированы в `work\yota-nfc\dts-stock`). Устройство по ранее снятым данным ADB: `hw_platform=MTP`, `soc_id=217` (0xD9). Этому соответствуют DTB семейства **MSM 8974Pro-AA/AB MTP** (`dtb_28`, board-id `<0x8 0x0>`); в том же дереве присутствуют и `pn544@28`, и `nfc-nci@e`:

```dts
nfc-nci@e {
    compatible = "qcom,nfc-nci";
    reg = <0x0e>;
    qcom,irq-gpio = <... 57 ...>; qcom,dis-gpio = <... 13 ...>;
    ...
};
pn544@28 {
    compatible = "nxp,pn544";
    reg = <0x28>;
    nxp,irq-gpio = <... 59 ...>;
    nxp,ven-gpio = <... 58 ...>;
    nxp,firm-gpio = <... 56 ...>;
    ...
};
```

- Выбор активного DTB — **вывод** по `soc_id=217` и `hw_platform=MTP` (прямого дампа `/proc/device-tree` в этом исследовании не было). Оба узла находятся в одном и том же DTB; `status` у них не выставлен в `disabled`.
- Аналогичные узлы присутствуют и в текущем собранном `dt.img` (проверено по `out\target\product\yotaphone2\dt.img`).
- `qcom,nfc-nci` — это generic-узел Qualcomm QCA199x. Он есть в reference-DTB, но стоковый userspace вообще не содержит QCA/NCI-стека. **Гипотеза (высокая уверенность):** реально распаян PN544 на 0x28, а QCA199x-узел остаётся неиспользованным (его probe, вероятно, завершается ошибкой). Это надо подтвердить на устройстве (см. §8).

### 2.3. Ядро

- `Repo\kernel-src\drivers\nfc\pn544.c`: misc-устройство `pn544` → `/dev/pn544`; ioctl `PN544_SET_PWR` (power/reset), чтение/запись NCI, прерывание по `nxp,irq-gpio`, GPIO `ven`/`firm`. Драйвер получает параметры из DT (`nxp,irq-gpio`, `nxp,ven-gpio`, `nxp,firm-gpio`).
- `Repo\device\yota\yotaphone2\kernel\yotaphone2_defconfig` (и текущий `out\target\product\yotaphone2\obj\KERNEL_OBJ\.config`) содержит:

```text
CONFIG_NFC=y
# CONFIG_NFC_NCI is not set
CONFIG_NFC_LLCP=y
CONFIG_PN544_NFC=y
CONFIG_NFC_QNCI=y
```

- В текущей сборке уже собраны встроенные объекты `obj/KERNEL_OBJ/drivers/nfc/pn544.o` и `nfc-nci.o`. Таким образом, **драйвер PN544 уже в ядре, загружать модуль не нужно**.
- Для рекомендуемого legacy-пути **изменений в ядре/DT не требуется**. Важно только не потерять `CONFIG_PN544_NFC=y` при дальнейших изменениях конфига.
- `CONFIG_NFC_QNCI`/`nfc-nci.c` относятся к QCA199x (`compatible = "qcom,nfc-nci"`, `/dev/nfc-nci`) и к PN544 отношения не имеют. Наличие `CONFIG_NFC_NCI` (NXP NCI) выключено.

---

## 3. Стоковый Android 6.0.1: что именно было

### 3.1. Приложение

- `/app/Nfc/Nfc.apk` — `com.android.nfc`, versionName `6.0.1`, versionCode 23, targetSdk 23, platformBuild 6.0.1; `sharedUserId=android.uid.nfc`. Legacy-вариант: `NativeNfcManager` делает `System.loadLibrary("nfc_jni")`; зависимости — `libnfc_jni.so` → `libnfc.so`.
- В `classes.dex` метода `NativeNfcManager.routeAid` объявлен `PUBLIC NATIVE`; `sendRawFrame` использует native `doSendRawFrame`. То есть в стоке HCE-маршрутизация была реализована в native-коде. См. `extracted\stock\app\Nfc\routeAid_evidence.txt`.
- `/priv-app/TagGoogle/TagGoogle.apk` — Google Tags 1.1 (`com.google.android.tag`, targetSdk 23); опциональное приложение для чтения NDEF, не обязательно для работы NFC.

Функции стока:

| Функция | Статус в стоке | Основание |
|---|---|---|
| Чтение тегов/NDEF | есть | штатный `NfcService`/`NfcDispatcher` в Nfc.apk |
| Reader mode | есть в коде | в Nfc.apk присутствуют `setReaderMode` (методы NfcService) |
| HCE | **декларируется** (`android.hardware.nfc.hce`), код `routeAid`/`sendRawFrame` — native | permissions + dexdump + `libnfc_jni.so` |
| Android Beam | код в APK есть (`BeamShareActivity`), но **feature не объявлена**: в образе нет `android.software.nfc.beam.xml` и строки `android.software.nfc.beam` в 49 файлах `/etc/permissions` | вывод по образу; на устройстве не проверялось |
| MIFARE | декларируется (`com.nxp.mifare`) | permissions |
| eSE / UICC | следов нет: нет `android.hardware.nfc.ese*`/`uicc*`, нет ESE-библиотек | permissions, файлы образа |

`com.android.nfc_extras.xml` в стоке ссылается на `/system/framework/com.android.nfc_extras.jar`, но **сам JAR в образе отсутствует** (в `/framework` не найден). Это ещё один признак того, что образ собран не «как обычный AOSP»; для базового NFC это не важно, но extras-библиотека в стоке недоступна.

### 3.2. init, ueventd, права

- `init.qcom.rc`: создаёт `/data/nfc` и `/data/nfc/param` (`0770 nfc nfc`).
- `init.target.rc`: `chown nfc nfc /dev/pn544`, `chmod 0660 /dev/pn544`.
- `ueventd.qcom.rc`: `/dev/pn544 0666 nfc nfc`; также есть `/dev/nfc-nci 0660 nfc nfc`, `/dev/assd 0660 nfc nfc`.
- `file_contexts`: `/dev/pn544`, `/dev/nfc-nci`, `/dev/nq-nci` → `nfc_device`; `/sys/devices/platform/nfc-power/nfc_power` → `sysfs_nfc_power_writable`; `/data/nfc(/.*)?` → `nfc_data_file`.
- `service_contexts`: `nfc` → `nfc_service`; `seapp_contexts`: `user=nfc ... domain=nfc type=nfc_data_file`; `property_contexts`: `nfc.` → `nfc_prop`.
- **Отдельного init-сервиса NFC нет.** HAL грузится внутри процесса Nfc-приложения через `hw_get_module("nfc")`.
- В `/system/lib`/`/framework`/`/vendor/firmware` нет HIDL-библиотек или HAL-сервисов NFC; только legacy-файлы из §2.1 и permissions.

### 3.3. `ro.nfc.port`

`build.prop` содержит `ro.nfc.port=I2C`. Ни в стоковых `libnfc.so`/`libnfc_jni.so`, ни в исходниках legacy-стека 18.1 эта property не найдена (по строкам/поиску). Вероятно, это историческая/платформенная property; для legacy-пути её наличие не требуется. Можно добавить для паритета, но это не доказанная необходимость.

---

## 4. Текущее состояние Android 11

### 4.1. Сборка

В `out\target\product\yotaphone2\installed-files.txt` из NFC-ориентированного есть только:

```text
/system/product/media/audio/ui/NFCTransferComplete.ogg
.../NFCFailure.ogg ... и т.п.
/system/etc/permissions/android.software.nfc.beam.xml
```

Нет `Nfc`/`NfcNci`, нет `libnfc*`, `libnfc_nci*`, `libnfc-nci*`, `nfc.default.so`/`nfc_nci.*.so`, `libpn544_fw.so`, нет `android.hardware.nfc.xml`. См. `extracted\a11\state\current-build-nfc-entries.txt`.

- `Repo\vendor\yota\yotaphone2` NFC-блобов не содержит.
- `Repo\lineage-base\18.1-gps` NFC не содержит (это GPS-подмножество bacon).
- Пакеты `Nfc`, `NfcNci`, `com.android.nfc_extras` в текущую сборку не входят.
- В `device.mk` нет ни строчки про NFC; в `system.prop` нет NFC-property.
- `BoardConfig.mk` (строка 42) содержит `androidboot.selinux=permissive`; до перехода на enforcing SELinux можно тестировать без новых sepolicy-правил.

### 4.2. Ядро

См. §2.3: `pn544.o` уже собран, config и DTB на месте. Это единственная NFC-часть, которая сейчас есть в Android 11.

---

## 5. Что требует стек Android 11

### 5.1. Два варианта приложения в `packages/apps/Nfc`

В дереве 18.1 объявлены два APK-модуля:

| Модуль | Java-исходники | JNI, указанный в Android.bp | Фактически загружает |
|---|---|---|---|
| `Nfc` (legacy NXP) | `src/**` + `nxp/**` | `libnfc_nci_jni` | `System.loadLibrary("nfc_jni")` → `libnfc_jni.so` (legacy) |
| `NfcNci` | `src/**` + `nci/**` | `libnfc_nci_jni` | `libnfc_nci_jni`, затем `system/nfc` + HIDL INfc |

У `NfcNci` в `Android.bp` есть `overrides: ["Nfc"]`. Поэтому:

- для legacy-пути в `PRODUCT_PACKAGES` добавляется **`Nfc`**, а `NfcNci` добавлять нельзя (иначе он перекроет `Nfc`);
- `libnfc_jni`, `libnfc`, `libnfc_ndef` нужно добавить в `PRODUCT_PACKAGES` явно: в `jni_libs` модуля `Nfc` они не перечислены, а legacy Java загружает `libnfc_jni` во время работы. В `Nfc.apk` при этом всё равно попадёт `libnfc_nci_jni` как объявленная зависимость — это лишний вес, но не мешает запуску legacy-стека (при желании чистится отдельной правкой `packages/apps/Nfc/Android.bp`, не входит в research-этап).

JNI legacy-стека лежит в `packages/apps/Nfc/nxp/jni/Android.mk` (модуль `libnfc_jni`); сам стек — `external/libnfc-nxp` (`libnfc`, `libnfc_ndef`). В дереве 18.1 эти исходники **есть**. Проверить их компиляцию под Android 11 в read-only режиме было нельзя.

### 5.2. Запуск NfcService и feature-файлы

- `packages/apps/Nfc/src/com/android/nfc/NfcApplication.java` стартует только если `pm.hasSystemFeature(PackageManager.FEATURE_NFC_ANY)`. `NfcApplication` создаёт `NfcService`.
- В A11 `frameworks/native/data/etc/android.hardware.nfc.xml` объявляет две feature:

```xml
<feature name="android.hardware.nfc" />
<feature name="android.hardware.nfc.any" />
```

- Стоковый `android.hardware.nfc.xml` из Android 6 содержит **только** `android.hardware.nfc` и не содержит `.any`. **Если скопировать стоковый XML, Nfc-приложение в 11-м Android не стартует.** Нужно брать файл из `frameworks/native/data/etc/` 18.1.
- Манифест приложения: `sharedUserId="android.uid.nfc"`, `platform_apis`, `certificate "platform"`, `persistent="true"`, `persistentWhenFeatureAvailable="android.hardware.nfc.any"`.
- Android Beam: `NfcService.mIsBeamCapable = pm.hasSystemFeature(PackageManager.FEATURE_NFC_BEAM)`. В LineageOS 18.1 `vendor/lineage/config/common.mk` безусловно копирует `vendor/lineage/config/permissions/android.software.nfc.beam.xml`. В дереве 18.1 константа `PackageManager.FEATURE_NFC_BEAM` — это **`android.sofware.nfc.beam`** (именно с опечаткой, missing `t`), и XML объявляет ту же строку. Это надо оставить как есть: исправление «опечатки» сломает Beam. В стоковом образе файла Beam нет; то есть в стоке Android Beam, скорее всего, был выключен, а в 18.1 feature уже есть.
- В A11 `NfcService` также проверяет HCE-feature (`android.hardware.nfc.hce`). Для legacy-пути его **нельзя** объявлять: AID-маршрутизация в legacy-варианте — заглушки (см. §6.1); иначе приложение будет считать, что HCE поддерживается.

### 5.3. HAL: два принципиально разных варианта

**A. Legacy pass-through HAL (то, что использует `Nfc`):**
`libnfc.so`/`libnfc_jni.so` вызывают `hw_get_module("nfc")`, получают `nfc_pn544_device_t` (device_node, linktype, EEPROM settings) и работают с `/dev/pn544` и `/vendor/firmware/libpn544_fw.so`. Никакого HIDL/VINTF/rc-сервиса не нужно. HAL — `nfc.default.so` (старый, не из A11).

**B. HIDL NCI HAL (то, что использует `NfcNci`):**
`system/nfc/src/adaptation/NfcAdaptation.cc` делает `INfcV1_2::getService()`, при неудаче `1.1`, затем `1.0`. AIDL-варианта NFC HAL в Android 11 нет (он появился позже). Нужны:

- HIDL-сервис `android.hardware.nfc@1.2-service` из `hardware/nxp/nfc` (существуют также 1.1/1.0), установленный в `/vendor/bin/hw/`; его rc — `service vendor.nfc_hal_service /vendor/bin/hw/android.hardware.nfc@1.2-service`, `class hal`, `user nfc`, `group nfc`;
- VINTF-запись `android.hardware.nfc@1.2::INfc/default` (и, при использовании NXP-расширения, `vendor.nxp.nxpnfc@1.0::INxpNfc/default`) через `DEVICE_MANIFEST_FILE` (не через `PRODUCT_COPY_FILES` — в `device.mk` уже есть соответствующий комментарий);
- конфиги `/vendor/etc/libnfc-nci.conf`, `/vendor/etc/libnfc-nxp.conf` (+ чип-специфичные ключи);
- прошивка в `/vendor/firmware/`;
- `NfcNci.apk`, `libnfc_nci_jni.so`, `libnfc-nci.so`, HIDL-библиотеки (`android.hardware.nfc@1.0/1.1/1.2.so` уже есть в сборках/GSI).

**Почему B не подходит для PN544 «как есть»:**

- `hardware/nxp/nfc/halimpl/utils/NxpNfcCapability.cpp` распознаёт только PN553/PN553+NQ/PN80T/PN81T/PN551/PN67T/PN548C2/PN66T; **PN544 в списке нет**, неизвестный HW версии получает `pn80T` по умолчанию.
- В `hardware/nxp/nfc` нет конфига PN544 (есть примеры PN547C2, PN548AD, PN551, PN553, PN65T, PN66T, PN80T/Pn81x). Поиск по исходникам `pn544` даёт только имя ioctl `PN544_SET_PWR` в TML, но не поддержку чипа.
- TML-код по умолчанию открывает `/dev/pn54x` (ключ `NXP_NFC_DEV_NODE`), а не `/dev/pn544`. Это можно исправить конфигом (в bacon 18.1, например, `NXP_NFC_DEV_NODE="/dev/pn544"`), но сам HAL от этого PN544 поддерживать не начнёт.
- Прошивочный загрузчик HAL (`phNxpNciHal_Dnld`, `phDnldNfc`) и логика feature-list рассчитаны на PN547+; для PN544 нужна отдельная проверка/портирование.

Текущий kernel-драйвер PN544, вероятно, дал бы HAL транспорт `/dev/pn544` (он предоставляет read/write и `PN544_SET_PWR`), но это не решает вопрос поддержки чипа в HAL. Это гипотеза/направление P2, не готовый рецепт.

### 5.4. Почему нельзя взять стоковый `nfc.default.so` «как есть» в A11 — и почему всё же нужно взять именно его

В `hardware/libhardware/modules/nfc` 18.1 лежит пример `nfc_pn544_example.c`: он выставляет `linktype = PN544_LINK_TYPE_INVALID`, `device_node = NULL`, `num_eeprom_settings = 0`, `eeprom_settings = NULL`. Legacy JNI (`packages/apps/Nfc/nxp/jni/com_android_nfc_NativeNfcManager.cpp`, строки 307–330) проверяет EEPROM:

```c
if (pn544_dev->num_eeprom_settings == 0 || pn544_dev->eeprom_settings == NULL) {
    ALOGE("Could not load EEPROM settings");
    goto clean_and_return;
}
```

Следовательно, **A11-пример `nfc.default` непригоден** для legacy-стека. Стоковый `nfc.default.so` содержит `/dev/pn544`, а его JNI-строка `Could not load EEPROM settings` в стоковом `libnfc_jni.so` есть, значит стоковый HAL должен отдавать ненулевые EEPROM-настройки. **Вывод (не проверено на устройстве):** нужно забрать именно стоковый бинарник `nfc.default.so`; он 32-битный ARM и использует только libc/liblog/libcutils/libc++ и т.п., что совместимо с A11.

### 5.5. Bacon 18.1 — что там и почему это не готовое решение

В `Repo\lineage-base\18.1-work\system.img` (bacon, LineageOS 18.1):

- `/system/app/NfcNci/NfcNci.apk` — NCI-вариант;
- `/system/lib/libnfc-nci.so`, `/system/lib/libnfc_nci_jni.so`;
- `/system/vendor/lib/hw/nfc_nci.bacon.so`, `android.hardware.nfc@1.0-impl.so`;
- `/system/vendor/etc/libnfc-nci.conf`, `libnfc-nxp.conf`; в `libnfc-nxp.conf` строка `NXP_NFC_DEV_NODE="/dev/pn544"` (важно: имя узла вполне может быть `/dev/pn544`, как и у нас);
- `/system/vendor/firmware/libpn547_fw.so` (PN547!);
- `/system/framework/com.android.nfc_extras.jar`, permissions.

Это рабочий A11-пример для **PN547**, но не для PN544: другой HAL (`nfc_nci.bacon.so`, старый NXP NCI HAL с HIDL 1.0 impl), другая прошивка и настройки. Копировать его целиком на Yota нельзя.

---

## 6. Выбор варианта

### 6.1. Вариант A — legacy NXP (рекомендуется для P0)

Состав:

- A11-модуль `Nfc` (nxp) + `libnfc_jni` + `libnfc` + `libnfc_ndef` (исходники 18.1);
- стоковый `nfc.default.so` (обязательно — из-за EEPROM и `/dev/pn544`);
- стоковая `/vendor/firmware/libpn544_fw.so`;
- A11-овский `android.hardware.nfc.xml` (с `.any`);
- правило `ueventd` для `/dev/pn544`;
- без HCE feature.

Что получаем: `NfcService`, чтение тегов/NDEF, reader mode, P2P/Beam (feature Beam в Lineage 18.1 уже есть). Kernel/DT не трогаем.

Ограничения:

- **HCE нет.** В A11 legacy-классе `NativeNfcManager` (nxp): `sendRawFrame`, `routeAid`, `unrouteAid`, `commitRouting` возвращают `false`; `getAidTableSize()` — 0 (`packages/apps/Nfc/nxp/src/com/android/nfc/dhimpl/NativeNfcManager.java`, строки ~170–187, 364–366). В A11 nxp-JNI нет native `routeAid`, в отличие от стока (в стоке `routeAid` — native). Магнитная/банковская эмуляция карт работать не будет; **не добавлять** `android.hardware.nfc.hce.xml`.
- Android Beam в стоке не был объявлен, в 18.1 feature есть. Нужна проверка на реальном втором устройстве; полный handover зависит от Bluetooth/Wi-Fi.
- Legacy-стек старый; возможны compile-проблемы под 18.1 (исходники в дереве есть, но в текущую сборку не входят). Проверка сборки обязательна.
- `nfc.default.so` — стоковый бинарник; его EEPROM-совместимость с A11-стеком нужно подтвердить на устройстве (лог).

### 6.2. Вариант B — современный NXP HIDL 1.2 + `NfcNci`

Даёт потенциально HCE/более современный стек, но для PN544 требует:

1. портирования/расширения `hardware/nxp/nfc` под PN544 (chip detection, firmware download, feature logic, возможно NCI 1.0-совместимость);
2. конфигов `libnfc-nxp.conf` под плату (I2C/GPIO/clock/`NXP_NFC_DEV_NODE="/dev/pn544"`, `NXP_FW_NAME="libpn544_fw.so"`);
3. проверки, что текущий `pn544.c` даёт TML-у всё нужное (как минимум read/write/ioctl);
4. VINTF, sepolicy, rc, HIDL-зависимостей (`ese_spi_nxp`, `vendor.nxp.nxpese@1.0` — модули в дереве есть);
5. прошивки и feature `android.hardware.nfc.hce.xml`.

Это не быстрый bring-up, а отдельный проект с неопределённой совместимостью PN544 и современного HAL. **P2**, высокий риск.

### 6.3. Вариант C — взять стоковый `Nfc.apk`/`libnfc*` напрямую

Не рекомендуется: `NfcService` из API 23 регистрирует `INfcAdapter` старого образца; A11-фреймворк ожидает актуальный AIDL-интерфейс. Возможны и дополнительные проблемы (подпись/`sharedUserId`, targetSdk 23, отсутствие `com.android.nfc_extras.jar`). Нужно использовать APK, собранный из дерева 18.1. Стоковые `libnfc*.so` можно рассматривать только как fallback для JNI/стека, если исходники 18.1 не соберутся, но с проверкой ABI (см. §7.1).

### 6.4. Вариант D — восстановление HCE в legacy-ветке (P2, исследование)

Стоковый APK/`libnfc_jni.so` умеет native `routeAid`/`sendRawFrame`. Теоретически можно:

- добавить native-методы `routeAid`/`unrouteAid`/`commitRouting`/`sendRawFrame` в A11-класс `nxp` и реализовать их в JNI (по образцу стока или через API `external/libnfc-nxp`), либо
- использовать стоковый `libnfc_jni.so` вместе с A11-приложением после адаптации Java/`DeviceHost`.

Однако это требует проверки совместимости ABI и соответствия A11 `DeviceHost`/`NfcService`; без исходников стоковой реализации и без устройства это не гарантируется. Делать только после рабочего P0. Если HCE обязателен, скорее стоит оценивать вариант B/кастомный HIDL-транспорт, а не только D.

---

## 7. План внедрения

### 7.1. P0 — базовый NFC (legacy NXP)

**P0.1. Добавить стоковые бинарники в вендор-дерево (read-only сейчас, это план для следующего этапа):**

Источники:

- `docs\yota-nfc\extracted\stock\lib\hw\nfc.default.so` ← сток `/lib/hw/nfc.default.so`;
- `docs\yota-nfc\extracted\stock\vendor\firmware\libpn544_fw.so` ← сток `/vendor/firmware/libpn544_fw.so`.

Целевые пути в дереве:

- `vendor\yota\yotaphone2\proprietary\lib\hw\nfc.default.so`
- `vendor\yota\yotaphone2\proprietary\firmware\libpn544_fw.so`

Примечание: `nfc.default.so` кладём в `/system/lib/hw` (как в стоке), чтобы не связываться с vendor-linker namespace/`vendor_file` для legacy-HAL, загружаемого внутри процесса приложения. Если решено класть в `/vendor/lib/hw`, потребуется дополнительно проверить linker namespace и SELinux (`vendor_file` чтение/execute для домена `nfc`). Прошивка обязана быть по пути `/vendor/firmware/libpn544_fw.so` — этот путь зашит в legacy-стек.

**P0.2. `device\yota\yotaphone2\device.mk`:**

```make
# Legacy NXP NFC stack for PN544 (Android 11, 32-bit)
PRODUCT_PACKAGES += \
    Nfc \
    libnfc_jni \
    libnfc \
    libnfc_ndef

PRODUCT_COPY_FILES += \
    vendor/yota/yotaphone2/proprietary/lib/hw/nfc.default.so:$(TARGET_COPY_OUT_SYSTEM)/lib/hw/nfc.default.so \
    vendor/yota/yotaphone2/proprietary/firmware/libpn544_fw.so:$(TARGET_COPY_OUT_VENDOR)/firmware/libpn544_fw.so \
    frameworks/native/data/etc/android.hardware.nfc.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.nfc.xml
```

- `Nfc` — именно legacy-модуль (nxp), не `NfcNci`.
- `libnfc_jni`, `libnfc`, `libnfc_ndef` — модули из `packages/apps/Nfc/nxp/jni/Android.mk` и `external/libnfc-nxp/Android.mk`.
- `android.hardware.nfc.xml` берём **из 18.1** (там есть `android.hardware.nfc.any`).
- НЕ добавлять `NfcNci` (иначе `overrides` заменит `Nfc`).
- НЕ добавлять HCE XML на этом этапе.
- Если понадобится `com.android.nfc_extras`: добавить `PRODUCT_PACKAGES += com.android.nfc_extras` и скопировать `frameworks/native/data/etc/com.android.nfc_extras.xml` в `/system/etc/permissions/`; для базового NFC не обязательно.
- `com.nxp.mifare.xml` — опционально, только после проверки MIFARE-тегом.

**P0.3. `/dev/pn544`: правило ueventd.**

Создать `device\yota\yotaphone2\rootdir\etc\ueventd.rc`:

```text
/dev/pn544 0660 nfc nfc
```

и скопировать его в `$(TARGET_COPY_OUT_VENDOR)/ueventd.rc` (в текущей сборке `/vendor/ueventd.rc` нет; init ищет именно `/vendor/ueventd.rc` — `system/core/init/ueventd.cpp`, строки 288–292). Альтернатива: положить правило в ramdisk `/ueventd.qcom.rc` (тогда путь `$(TARGET_COPY_OUT_RAMDISK)/ueventd.qcom.rc`). `/data/nfc` уже создаётся базовым `system/core/rootdir/init.rc` (строки 682–684), дополнительный init-сервис не нужен.

**P0.4. Ядро — без изменений.**

Проверить, что в конфиге остаётся `CONFIG_PN544_NFC=y` и в активном DTB есть `pn544@28` (сейчас есть и там, и там). Драйвер встроен. `CONFIG_NFC_QNCI`/`nfc-nci@e` не трогаем.

**P0.5. Сборка.**

Ожидаемые артефакты: `/system/app/Nfc/Nfc.apk` (имя установившегося APK может быть `Nfc/Nfc.apk`), `/system/lib/libnfc_jni.so`, `/system/lib/libnfc.so`, `/system/lib/libnfc_ndef.so`, `/system/lib/hw/nfc.default.so`, `/vendor/firmware/libpn544_fw.so`, `/vendor/etc/permissions/android.hardware.nfc.xml`.

Проверка (после сборки, не в этом research-этапе):

```powershell
grep -iE 'Nfc\.apk|libnfc(_jni|_ndef)?\.so|nfc\.default\.so|libpn544_fw|android\.hardware\.nfc\.xml' `
  <lineage-18.1>/out/target/product/yotaphone2/installed-files.txt
```

**P0.6. Возможные проблемы сборки/совместимости.**

1. `Nfc` legacy-модуль 18.1 ещё не собирался в этом продукте; возможны ошибки компиляции старого `nxp/jni`/`external/libnfc-nxp` под clang 18.1. Тогда: (а) исправить compile-ошибки в AOSP-исходниках (отдельный этап, вне read-only), либо (б) как fallback использовать стоковые `libnfc_jni.so`, `libnfc.so`, `libnfc_ndef.so` из `extracted\stock\lib`, проверив `NEEDED` и загрузку на A11. Стоковые библиотеки собраны под Android 6, поэтому fallback рискован.
2. Если `System.loadLibrary("nfc_jni")` не находит библиотеку (в APK лежит только `libnfc_nci_jni`): убедиться, что `libnfc_jni` реально установлен в `/system/lib`; при необходимости аккуратно поправить `jni_libs` legacy-модуля или упаковку.
3. Если в логе `hw_get_module() failed` / `Could not open pn544 hw_module`: проверить, что AOSP-пример `nfc.default` не установлен в `/vendor/lib/hw` и не перекрывает стоковый `/system/lib/hw/nfc.default.so`.
4. Если `Could not load EEPROM settings`: установлен не стоковый `nfc.default.so`; взять бинарник из `extracted\stock`.
5. Если прошивка не найдена/не читается: проверить `/vendor/firmware/libpn544_fw.so` и (на enforcing) SELinux-доступ.

### 7.2. P1 — SELinux, extras, проверка функций

**P1.1. SELinux (после P0, для перехода с permissive на enforcing).**

- `device\yota\yotaphone2\sepolicy\file_contexts`: добавить
  `/dev/pn544 u:object_r:nfc_device:s0`
  (в `device/qcom/sepolicy-legacy/common/file_contexts` уже есть `/dev/nfc-nci` и `/dev/nq-nci`, но `/dev/pn544` там нет).
- `device\yota\yotaphone2\sepolicy\nfc.te` (новый файл) — разрешения для домена `nfc`, т.к. legacy-HAL работает в процессе Nfc-приложения, а не в `hal_nfc`:

```text
allow nfc nfc_device:chr_file rw_file_perms;
r_dir_file(nfc, firmware_file)
```

  (`firmware_file` — правильная метка для `/vendor/firmware` в `device/qcom/sepolicy-legacy/common/file_contexts`, строки 677–680; `r_dir_file` даёт чтение прошивки). Если `nfc.default.so` будет в `/vendor/lib/hw`, может понадобиться доступ к `vendor_file` (проверить по denial и добавить минимальное правило).
- `/data/nfc` уже покрыт `nfc_data_file` в QCOM-политике и разрешениями A11 `nfc.te`.
- После включения enforcing проверить `dmesg`/`logcat` на avc denial.

**P1.2. `com.android.nfc_extras` (опционально):**

- `PRODUCT_PACKAGES += com.android.nfc_extras` (модуль `java_sdk_library`, `frameworks/base/nfc-extras/Android.bp`);
- `PRODUCT_COPY_FILES += frameworks/native/data/etc/com.android.nfc_extras.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/com.android.nfc_extras.xml`.
- В стоке JAR не было; для сторонних приложений, которым нужен `NfcAdapterExtras`, библиотека понадобится. Для чтения тегов/reader mode/Beam — нет.

**P1.3. Feature-файлы:**

- `android.software.nfc.beam.xml` уже устанавливается `vendor/lineage/config/common.mk` (факт). Не «исправлять» опечатку в имени feature — константа фреймворка такая же.
- `android.hardware.nfc.hce.xml` — только если HCE будет реально работать (P2). Иначе не объявлять.
- `com.nxp.mifare.xml` — опционально; после проверки MIFARE.

**P1.4. Функциональные проверки (после сборки/прошивки, на устройстве):**

- tag reading (NDEF) — штатный NfcService должен показать тег;
- reader mode — тестовым приложением с `enableReaderMode` (onTagDiscovered);
- Beam — двумя устройствами; помнить, что handover зависит от Bluetooth/Wi-Fi;
- `dumpsys nfc`: состояние ON, `mIsBeamCapable=true`, `mIsHceCapable=false`, NCI version (legacy может печатать иное поле).

### 7.3. P2 — HCE / современный HAL / eSE

**P2.1. HCE в legacy-ветке.** Портировать native `routeAid`/`unrouteAid`/`commitRouting`/`sendRawFrame` из стокового ABI в 18.1-класс nxp + JNI. Проверка: `app` с `HostApduService`, чтение AID внешним ридером. Риск: несовпадение `DeviceHost`/AIDL, отсутствие исходников стоковой native-реализации; оценка 3–10+ дней, высокая неопределённость.

**P2.2. Современный NXP HIDL-путь.**

Если очень нужен HCE/более современный стек:

- `PRODUCT_PACKAGES += NfcNci android.hardware.nfc@1.2-service` (последний из `hardware/nxp/nfc`), `libnfc-nci`/`libnfc_nci_jni` подтянутся;
- VINTF-фрагмент (в `DEVICE_MANIFEST_FILE`):

```xml
<manifest version="1.0" type="device">
    <hal format="hidl">
        <name>android.hardware.nfc</name>
        <transport>hwbinder</transport>
        <version>1.2</version>
        <interface>
            <name>INfc</name>
            <instance>default</instance>
        </interface>
    </hal>
    <hal format="hidl">
        <name>vendor.nxp.nxpnfc</name>
        <transport>hwbinder</transport>
        <version>1.0</version>
        <interface>
            <name>INxpNfc</name>
            <instance>default</instance>
        </interface>
    </hal>
</manifest>
```

- `/vendor/etc/libnfc-nci.conf`, `/vendor/etc/libnfc-nxp.conf` (node `/dev/pn544`, `NXP_FW_NAME="libpn544_fw.so"`, плата/часы/конфиг ядра);
- `/vendor/firmware/libpn544_fw.so`;
- SELinux для сервиса (`hal_nfc_default`/`hal_nfc`), rc (`android.hardware.nfc@1.2-service.rc` устанавливается самим модулем), permissions с HCE;
- **обязательная** адаптация `hardware/nxp/nfc` под PN544 (см. §5.3). Без неё HIDL-сервис не будет корректно работать с PN544.
- Оценка: крупная задача, высокий риск; делать только если HCE критичен.

**eSE/UICC:** в стоке нет ни eSE, ни UICC-элементов; `android.hardware.nfc.ese/uicc` не объявлялись, ESE-библиотек в образе нет. Оснований для их поддержки нет.

---

## 8. Тесты и диагностика (для этапа после сборки)

Ниже — не выполненные здесь команды; их должен выполнить тот, кто получит доступ к устройству. Все пути/команды приведены для Android 11.

### 8.1. Проверка ядра и узла

```sh
adb shell cat /sys/devices/soc0/soc_id
adb shell cat /sys/devices/soc0/hw_platform
adb shell ls -lZ /dev/pn544 /dev/nfc-nci 2>&1
adb shell dmesg | grep -iE 'pn544|nfc'
adb shell ls /sys/bus/i2c/devices/ | grep -E '0028|000e'
adb shell cat /sys/bus/i2c/devices/*-0028/name 2>&1
```

Ожидание: `/dev/pn544` есть, `nfc_device`, владелец/группа `nfc`; в dmesg — успешный probe `pn544`. `nfc-nci@e` может отсутствовать/не пройти probe — это нормально, если железо PN544.

### 8.2. Сервис, features, HAL

```sh
adb shell pm list features | grep -i nfc
adb shell service list | grep -w nfc
adb shell dumpsys nfc
adb shell getprop | grep -iE 'nfc|hardware'
adb logcat -b all -s NfcService:NfcJni:NativeNfcManager:NFCJNI:NFC_i2c
```

Ожидание на P0:

```text
android.hardware.nfc
android.hardware.nfc.any
android.sofware.nfc.beam          # именно с опечаткой
# android.hardware.nfc.hce отсутствует (P0)
```

`dumpsys nfc` должен показать работающий NfcService (STATE_ON), `mIsBeamCapable=true`, `mIsHceCapable=false`. В logcat — инициализация без ошибок.

Ключевые ошибки и что они значат:

| Сообщение | Причина / действие |
|---|---|
| `UnsatisfiedLinkError ... nfc_jni` | `libnfc_jni.so` не установлен/не найден; проверить `PRODUCT_PACKAGES` и `/system/lib` |
| `hw_get_module() failed` / `Could not open pn544 hw_module` | `nfc.default.so` отсутствует или не грузится; проверить `/system/lib/hw`, не подсунут ли AOSP-пример |
| `Could not load EEPROM settings` | A11-пример `nfc.default` вместо стокового; взять стоковый бинарник |
| `Firmware update FAILED` / не найден `libpn544_fw.so` | проверить `/vendor/firmware/libpn544_fw.so`, права, SELinux |
| `/dev/pn544` нет | probe драйвера / активный DTB / ueventd |
| Nfc-приложения нет в `ps`/`dumpsys nfc` | не объявлена `android.hardware.nfc.any` (взят стоковый XML) или собран `NfcNci` вместо `Nfc` |
| HCE-приложение регистрируется, но AID не работает | ожидаемо для legacy-ветки (routeAid-заглушки) |

### 8.3. Функциональные

- **Тег:** поднести NDEF-тег при включённом NFC и разблокированном экране; в logcat — обработка тега, UI-уведомление.
- **Reader mode:** тестовое APK с `NfcAdapter.enableReaderMode(..., FLAG_READER_NFC_A | FLAG_READER_SKIP_NDEF_CHECK, ...)`; проверить `onTagDiscovered`.
- **Beam:** два NFC-устройства; на Yota — «Поделиться»/Android Beam (если UI доступен). Если BT/Wi-Fi не подняты, P2P-обнаружение может быть, но передача/handover — нет.
- **HCE:** только после P2.1/P2.2.

### 8.4. Что проверить в сборке до прошивки

```sh
unzip -l out/target/product/yotaphone2/lineage-18.1-*-yotaphone2.zip | grep -iE 'Nfc|libnfc|pn544|nfc.default|android.hardware.nfc'
```

Убедиться: один `Nfc.apk` (не `NfcNci`), все четыре `libnfc*`/`nfc.default`, прошивка PN544, permission XML с `.any`; нет HCE XML на P0.

---

## 9. Взаимодействие с другими блокерами bring-up

- **SELinux permissive:** текущая загрузка идёт с `androidboot.selinux=permissive` (BoardConfig). P0 можно проверить до написания sepolicy; при переходе на enforcing — §7.2.
- **Стабильность системы/UI/EPD:** NfcService — persistent system app; для настроек NFC, чтения тегов с UI и Beam нужен работающий SystemUI/экран. Это не блокер NFC-стека, но тестирование зависит от общего bring-up.
- **Bluetooth/Wi-Fi:** чтение тегов и reader mode от них не зависят. Android Beam/Handover (Wi-Fi Direct/Bluetooth OPP) — зависят; это отдельные блокеры.
- **32-битность:** YD201 — 32-bit armv7; все нужные NFC-библиотеки 32-bit. 64-битных зависимостей нет.
- **Vendor layout:** в 18.1 Yota нет отдельного vendor-раздела (`PRODUCT_VENDOR_MOVE_ENABLED`), файлы идут в `/system/vendor`, но VINTF-фрагменты всё равно должны идти через `DEVICE_MANIFEST_FILE` (для P2). Для legacy-пути VINTF не нужен.
- **`/data/nfc`:** создаётся базовым init 18.1; стоковый `/data/nfc/param` в 11 не создаётся; если legacy-стек окажется, что требует `param`, добавить mkdir в `rootfs` (проверить по логам).
- **QNCI/`nfc-nci@e`:** присутствует в DTB и ядре, но не является частью выбранного legacy-пути. Не путать с PN544; при желании P2 можно отдельно проверить, не конфликтует ли probe QNCI с PN544.
- **`ro.nfc.port=I2C`:** стоковая property, в исходниках legacy-стека не используется; добавлять не обязательно.

---

## 10. Факты и гипотезы

### Факты (проверено по файлам/исходникам)

- В стоковом образе NFC реализован legacy-стеком NXP: `libnfc.so`, `libnfc_jni.so`, `libnfc_ndef.so`, `nfc.default.so`; прошивка `libpn544_fw.so`; `/dev/pn544`; Nfc.apk 6.0.1.
- В стоке есть `android.hardware.nfc.hce` и `com.nxp.mifare`; нет `android.software.nfc.beam`; `com.android.nfc_extras.jar` отсутствует.
- В стоковом `Nfc.apk` `routeAid` — native; `sendRawFrame` использует native часть.
- Ядро: `CONFIG_PN544_NFC=y`, `CONFIG_NFC_QNCI=y`, `CONFIG_NFC_NCI` не установлен; драйвер создаёт `/dev/pn544`, ioctl `PN544_SET_PWR`; в текущей сборке `pn544.o` уже встроен.
- Активный (по `soc_id`/`hw_platform`) DTB 8974Pro-AA/AB MTP содержит и `pn544@28`, и `nfc-nci@e`; текущий собранный dt.img содержит те же узлы.
- Текущая 18.1-сборка не содержит Nfc-приложения, NFC-библиотек/HAL/прошивки/permission XML; присутствует только `android.software.nfc.beam.xml`.
- В 18.1 есть оба варианта приложения (`Nfc`/`NfcNci`), legacy-исходники (`external/libnfc-nxp`, `packages/apps/Nfc/nxp`), A11 permission XML с `.any`.
- A11 `NfcApplication` требует `android.hardware.nfc.any`; A11 `Nfc` legacy Java загружает `nfc_jni`; `Nfc` Android.bp указывает `libnfc_nci_jni`; AID-методы legacy-класса — заглушки.
- A11 `nfc.default`-пример не задаёт EEPROM; A11 legacy JNI требует ненулевые `num_eeprom_settings`/`eeprom_settings`.
- В 18.1 современный NXP HAL не содержит PN544 chip type; в дереве есть PN547/PN548/PN551/PN553/PN557/PN65T/PN66T/PN80T/PN81T.

### Гипотезы (требуют проверки на устройстве/сборке)

- Реально распаян PN544 на I2C 0x28; QCA199x-узел не используется. (Высокая уверенность; проверить `/dev/pn544`, dmesg, i2c.)
- Стоковый `nfc.default.so` отдаёт корректные EEPROM-настройки и совместим с 18.1 legacy-JNI. (Высокая уверенность по стоковому JNI; проверить запуск.)
- Legacy-исходники 18.1 соберутся под Android 11 без существенных правок. (Не проверено; см. fallback.)
- После добавления legacy-стека будут работать чтение тегов, reader mode и Beam; HCE — нет. (Чтение/reader/Beam ожидаемы по коду; требует теста.)
- Android Beam в стоке был выключен из-за отсутствия feature; в 18.1 feature есть и должен включиться. (Требует проверки на втором устройстве.)

---

## 11. Что дальше

1. Взять из `docs\yota-nfc\extracted\stock` файлы `lib\hw\nfc.default.so` и `vendor\firmware\libpn544_fw.so`; не заменять их A11-примером.
2. Внести P0-изменения (§7.1) в `device.mk`, `rootdir`, vendor-дерево. Пересобрать.
3. До прошивки проверить состав zip (§8.4); после прошивки — §8.1–8.3.
4. Если базовый NFC заработал, перейти к P1 (SELinux, extras, Beam/reader/tag). HCE — только P2.
5. Если сборка legacy-стека не проходит — зафиксировать ошибки, рассмотреть fallback на стоковые `libnfc*.so` (с проверкой ABI) или отдельно оценить P2 с HIDL. Не начинать с P2, пока не проверен дешёвый P0.

---

## 12. Ссылки на извлечённые артефакты

- `docs\yota-nfc\extracted\MANIFEST.md` — происхождение, размеры, SHA-256 (первые 16 hex) и назначение каждого извлечённого файла.
- `docs\yota-nfc\extracted\stock\` — NFC-файлы стока, permission XML, app, firmware, snippets init/ueventd/SELinux, kernel-конфиг и DTB-узлы.
- `docs\yota-nfc\extracted\bacon-18.1\` — NFC-референс LineageOS 18.1 bacon (PN547): HAL, конфиги, firmware, permissions, `com.android.nfc_extras.jar`.
- `docs\yota-nfc\extracted\a11\` — permission XML 18.1, текущее состояние сборки/ядра, копии `Nfc/Android.bp`, манифеста и примера конфига NXP HAL (для P2).

Скрипты и промежуточные выгрузки (decompiled DTB, dexdump стокового Nfc.apk, логи сканов) — в `work\yota-nfc\`.
