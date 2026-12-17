# YotaPhone 2 (YD201, MSM8974) — Wi-Fi/WLAN в LineageOS 18.1

**Режим работы:** read-only исследование. Устройство не подключалось, adb/fastboot не
запускались, исходники и build tree не изменялись. Всё, что записано, лежит в
`docs/yota-wifi/` и `work/yota-wifi/`.

**Дата:** 2026-12-16.

**Источники (локальные):**
- сток 6.0.1: `<workspace>\Repo\6.0.1-RU1.1.47\system.img`,
  `Repo\boot601\ramdisk_root`, `Repo\device\yota\yotaphone2\kernel\yotaphone2_defconfig`;
- текущая сборка 18.1: `<lineage-18.1>`,
  `out/target/product/yotaphone2`;
- текущее ядро: `<kernel-dk>` (там есть `drivers/staging/prima`);
- эталон bacon 18.1: `Repo\lineage-base\18.1-work\system.img`
  (из `lineage-18.1-20220825-nightly-bacon-signed.zip`), его boot/ramdisk
  в `Repo\lineage-base\18.1-boot\unpacked`;
- логи: `backup\debug\logcat3.txt`, `last_kmsg_setup.txt`, `ps*.txt`.

---

## 0. Краткий вывод

1. **`NL80211_CMD_GET_PROTOCOL_FEATURES failed: Operation not supported` — не причина
   отсутствия Wi-Fi.** В `system/connectivity/wificond` эта команда используется только
   для определения `supports_split_wiphy_dump_`. При ошибке wificond продолжает работу
   (`net/netlink_utils.cpp:120`, `:278-293`). На ядре 3.4 этой команды нет, и это
   ожидаемо. Фатально другое сообщение — **`Failed to get wiphy index`**
   (`server.cpp:383`): в системе нет ни `wlan0`, ни соответствующего wiphy.
2. **Главная причина — отсутствует WLAN host driver (Qualcomm prima):**
   - в дереве сборки Lineage `kernel/yota/yotaphone2` каталога `drivers/staging/prima`
     вообще нет, а `device/yota/yotaphone2/kernel/yotaphone2_defconfig` не содержит
     `CONFIG_PRIMA_WLAN`/`CONFIG_PRONTO_WLAN`;
   - в `kernel-dk` исходники prima есть, defconfig и `.config` содержат
     `CONFIG_PRONTO_WLAN=m`, но **сам `wlan.ko` не собран** (в `drivers/staging/prima`
     пустой `built-in.o`, `*.ko` отсутствует);
   - в `out/target/product/yotaphone2` нет `wlan.ko`, а в логах нет `wlan0`/wiphy;
   - в логах есть только `wcnss_wlan probed in built-in mode` — это **wcnsscore**
     (платформенный драйвер WCNSS), а не prima/HDD. Он уже есть и работает; не хватает
     именно host-драйвера Wi-Fi.
3. **Стандартный для Android 11 путь «собрать `wlan.ko` и загрузить» на этом ядре
   сломан ещё и на уровне syscall:** ядро 3.4 `kernel-dk` не реализует `finit_module`
   (в `kernel/module.c` только `init_module`; в `arch/arm/kernel/calls.S` нет
   `sys_finit_module`). Андроид-11 `init` (`system/core/init/builtins.cpp:337`) и
   `libwifi-hal` (`frameworks/opt/net/wifi/libwifi_hal/wifi_hal_common.cpp:55-70`)
   загружают модуль через `__NR_finit_module`. Итог: `insmod` из init и `LoadDriver()`
   из HAL вернут `ENOSYS`. Поэтому **минимальный путь (именно так устроен bacon 18.1,
   судя по его init и отсутствию `wlan.ko`) — встроить prima в ядро
   (`CONFIG_PRONTO_WLAN=y`)** и в `BoardConfig` задать только `WIFI_DRIVER_FW_PATH_*`,
   но не `WIFI_DRIVER_MODULE_PATH`. Альтернатива — backport `finit_module` или патч
   `libwifi-hal`, это заметно больше работы и риска.
4. **Userspace-стека Android 11 в сборке нет:** отсутствуют
   `android.hardware.wifi@1.0-service.legacy`, `wpa_supplicant`/`hostapd` (HIDL),
   `wcnss_service`, нужные vendor-библиотеки/конфиги, а также init-сервис
   `wcnss-service`, правила `ueventd` для `/dev/wcnss_wlan` и `/dev/wcnss_ctrl` и
   права `wifi` на `/sys/module/wlan/parameters/fwpath`.
5. **В текущем `out` нет `android.hardware.wifi.xml` и `android.hardware.wifi.direct.xml`.**
   Если на устройстве `WifiManager` уже появился, значит файлы положены вручную;
   сборка это не воспроизводит. Это надо добавить в device tree.
6. **Стоковые бинарники целиком переносить нельзя:** wpa_supplicant 2.5-devel не имеет
   HIDL-интерфейсов Android 11, `wcnss_service` использует старые пути
   `/data/misc/wifi` и `libqcci_legacy`, а `pronto_wlan.ko` имеет vermagic стокового
   ядра (`3.4.0-ge2cffa8-02123-ge65ee18`), а не DKernel. Рабочая схема:
   - wpa_supplicant, hostapd, HIDL Wi-Fi HAL, `libwifi-hal` — **собрать из исходников
     Lineage** (модули уже есть в дереве);
   - `wcnss_service` и `libwcnss_qmi.so` — **взять из bacon 18.1** (A11-совместимые);
   - `WCNSS_cfg.dat`, `WCNSS_qcom_cfg.ini`, `WCNSS_qcom_wlan_nv.bin` — **взять из стока
     Yota** (NV bacon отличается!), положить в `/vendor/firmware/wlan/prima`;
   - `wpa_supplicant.conf`/overlay — из bacon 18.1 (проверенный шаблон A11).
7. **PIL-прошивка WCNSS (`wcnss.mdt`, `wcnss.b00...b09`) в `system.img` не входит** —
   она должна быть на разделе `modem` (точка монтирования `/firmware`, каталог
   `/firmware/image`). В стоковом OTA её нет. В рабочем пространстве она нашлась только
   в `Repo\yotalte.zip` → `NON-HLOS.bin` (пакет `yotalte`, сборка 2015 г., **не** OTA
   6.0.1). Из него извлечены файлы в `extracted/wcnss-firmware-yotalte/`; это
   кандидат-источник, а не безусловная замена прошивки устройства.

---

## 1. Что реально лежит в стоке 6.0.1

`system.img` читался только на чтение через `debugfs` (без mount). Полный список извлечённого —
`extracted/stock/MANIFEST.txt`.

### 1.1 Ядро и модуль

Извлечённый IKCONFIG (`device/yota/yotaphone2/kernel/yotaphone2_defconfig`):

- `CONFIG_WCNSS_CORE=y`, `CONFIG_WCNSS_CORE_PRONTO=y`, `CONFIG_WCNSS_MEM_PRE_ALLOC=y`;
- `CONFIG_MSM_PIL_PRONTO=y` (PL-загрузчик WCNSS);
- `CONFIG_CFG80211=y`, `CONFIG_CFG80211_WEXT=y`, `CONFIG_CFG80211_INTERNAL_REGDB=y`,
  `CONFIG_NL80211_TESTMODE=y`;
- `CONFIG_MAC80211` не включён;
- `CONFIG_PRIMA_WLAN`/`CONFIG_PRONTO_WLAN` в извлечённом конфиге отсутствуют.

Host-драйвер WLAN в стоке — **отдельный модуль**, а не часть ядра:

| Файл | Размер | Примечание |
|---|---:|---|
| `/system/lib/modules/pronto/pronto_wlan.ko` | 3 901 276 | QCA prima HDD, `vermagic: 3.4.0-ge2cffa8-02123-ge65ee18 SMP preempt mod_unload modversions ARMv7` |
| `/system/lib/modules/wlan.ko` | symlink | → `/system/lib/modules/pronto/pronto_wlan.ko` |

Лог загрузки (`backup/debug/last_kmsg_setup.txt`, `logcat3.txt`):
`pil_pronto fb21b000.qcom,pronto: using secure boot` и
`wcnss_wlan probed in built-in mode`. Это подтверждает, что WCNSS core/PIL уже
включены; сообщение не относится к prima.

### 1.2 Userspace стока

| Путь | Размер | Что это |
|---|---:|---|
| `/system/bin/wpa_supplicant` | 1 150 052 | wpa_supplicant **v2.5-devel-6.0.1**, 32-bit ARM, nl80211/wext; линкуется с QMI (`libqmi_cci`, `libqmiservices`, `libidl`, `libmdmdetect`) и keystore |
| `/system/bin/wcnss_service` | 22 064 | стоковый сервис WCNSS: QMI, `/dev/wcnss_wlan`, `/dev/wcnss_ctrl`, `/data/misc/wifi/WCNSS_qcom_cfg.ini`, `libqcci_legacy` |
| `/system/bin/hostapd`, `hostapd_cli` | 416 852 / 38 460 | hostapd v2.5-devel-6.0.1 |
| `/system/lib/libwpa_client.so` | 22 016 | клиент wpa_ctrl |
| `/system/lib/libwifi-hal-qcom.so` | 190 108 | старый QCOM Wi-Fi HAL (Android 6) |
| `/system/lib/libwifi-service.so` | 219 452 | нативная часть старого WifiService |

Конфиги/данные:

| Путь | Размер | Примечание |
|---|---:|---|
| `/system/etc/wifi/WCNSS_qcom_cfg.ini` | 7 484 | конфиг prima |
| `/system/etc/wifi/WCNSS_qcom_wlan_nv.bin` | 29 816 | NV/калибровка |
| `/system/etc/wifi/wpa_supplicant.conf` | 83 | старый шаблон |
| `/system/etc/wifi/wpa_supplicant_overlay.conf` | 38 | |
| `/system/etc/wifi/p2p_supplicant_overlay.conf` | 44 | |
| `/system/etc/firmware/wlan/prima/WCNSS_cfg.dat` | 11 514 | общий для stoka и bacon (SHA256 совпадает) |
| `/system/etc/firmware/wlan/prima/WCNSS_qcom_cfg.ini` | symlink | → `/data/misc/wifi/WCNSS_qcom_cfg.ini` |
| `/system/etc/firmware/wlan/prima/WCNSS_qcom_wlan_nv.bin` | symlink | → `/system/etc/wifi/WCNSS_qcom_wlan_nv.bin` |

Стоковые init/правила (в `repo/boot601/ramdisk_root`, извлечены в
`extracted/stock/ramdisk/`):

- `init.target.rc`: `service wcnss-service /system/bin/wcnss_service` (`class main`,
  `user system`, `group system wifi radio`, `oneshot`);
- `init.qcom.rc`:
  - каталоги `/data/misc/wifi`, `/data/misc/wifi/sockets`, `/data/misc/wifi/wpa_supplicant`;
  - сервисы `wpa_supplicant`/`p2p_supplicant` (`disabled`, `oneshot`) — их запускал
    фреймворк Android 6, а не init сам;
  - `setprop wifi.interface wlan0`;
  - `on property:wifi.change_nv_owner=1 chown wifi wifi /persist/WCNSS_qcom_wlan_nv.bin`;
- `ueventd.qcom.rc`: `/dev/wcnss_wlan 0660 system system`,
  `/dev/wcnss_ctrl 0660 system system`;
- `file_contexts`: метки `/dev/wcnss_*`, `/system/bin/wpa_supplicant`,
  `/system/bin/wcnss_service`, `/data/misc/wifi` и т.д.

**Важно:** в стоковом `system.img` нет `wcnss.*` PIL-образов и нет
`WCNSS_qcom_wlan_cal.bin`. Первые живут на разделе `modem` (в системе он смонтирован
как `/firmware`), второй создаётся `wcnss_service` в рантайме. Поиск по всему
`Repo` не нашёл `wcnss.mdt`/`wcnss.b*`; они найдены только внутри `NON-HLOS.bin` из
`Repo\yotalte.zip`.

### 1.3 Как сток загружал модуль

Стоковый init не содержит `insmod wlan.ko`. В Android 6 загрузку делал старый
`libhardware_legacy` (`wifi_load_driver`) через `init_module`, который есть в 3.4.
Стоковый `libwifi-hal-qcom.so` вызывает `wifi_load_driver`; путь модуля —
`/system/lib/modules/wlan.ko` (symlink). Это объясняет, почему в стоке модуль
работает, а прямой перенос этого механизма в Android 11 не работает (см. §3).

---

## 2. Что сейчас в сборке 18.1 и в логах

### 2.1 Фактически установленное в `out`

Проверено по `out/target/product/yotaphone2/installed-files.txt` и файловой системе:

- есть: `/system/bin/wificond`, `/system/etc/init/wifi.rc`,
  `/system/etc/init/wificond.rc`, `/system/lib/libwifi-system-iface.so`,
  `/system/lib/android.system.wifi.keystore@1.0.so`, Wi-Fi apex
  (`com.android.wifi`), `ServiceWifiResources`;
- **нет**: `android.hardware.wifi@1.0-service.legacy`, `wpa_supplicant`,
  `hostapd`, `wcnss_service`, `libwcnss_qmi.so`, `libwpa_qmi_eap_proxy.so`,
  `libwifi-hal.so`, `libcld80211.so`, `wlan.ko`, `/vendor/etc/wifi/*`,
  `/vendor/firmware/wlan/prima/*`, `android.hardware.wifi*.xml` в
  `/vendor/etc/permissions` (и в `out` их нет вообще);
- `find out/target/product/yotaphone2 -name '*.ko'` не находит `wlan.ko`.

Init текущего устройства (`device/yota/yotaphone2/rootdir/etc/init.qcom.rc`):
есть `qmuxd`, `netmgrd`, `loc_launcher`; **нет** `wcnss-service`, нет
`/data/vendor/wifi*`, нет `chown .../fwpath`. В списке правил ueventd нет
`/dev/wcnss_*`. `system.prop` уже содержит `wifi.interface=wlan0`.

### 2.2 Два дерева ядра и их состояние

| Что | `kernel/yota/yotaphone2` (build tree) | `<kernel-dk>` (DKernel) |
|---|---|---|
| `drivers/staging/prima` | **отсутствует** | есть (полный CAF prima) |
| `arch/arm/configs/yotaphone2_defconfig` | нет `CONFIG_PRONTO_WLAN`/`CONFIG_PRIMA_WLAN` | есть `CONFIG_PRONTO_WLAN=m`, `PRIMA_WLAN` не включён |
| `.config` | не сгенерирован | `CONFIG_PRONTO_WLAN=m` (на момент чтения) |
| собранный `wlan.ko` | нет | **нет** (в `prima/` пустой `built-in.o`, объектных файлов HDD нет) |
| zImage | `out/.../kernel` от 2026-12-15 | `kernel-dk/arch/arm/boot/zImage` от 2026-12-16 |
| `CONFIG_WCNSS_CORE_PRONTO`, `CONFIG_CFG80211`, `CONFIG_MSM_PIL_PRONTO` | есть | есть |

Иными словами, **по прочитанным исходникам и конфигам host-драйвер Wi-Fi не собран**:
в build-tree ядре prima отсутствует в исходниках, а в DKernel она не собрана как
модуль, и в текущем `.config` стоит `=m` (то есть не встроена). Это согласуется с
отсутствием `wlan0` в логах (`Failed to get wiphy index`). Если на устройстве
используется какой-то иной zImage, это надо проверить по `/proc/version`, dmesg и
наличию `/sys/module/wlan`. Модули в `out/.../system/vendor/lib/modules` имеют
vermagic `3.4.0` (от build-tree ядра), а не `3.4.0_DKernel_+`, то есть собраны из
другого дерева; `wlan.ko` среди них нет.

Кроме того, в текущем `out` действительно нет Wi-Fi permission XML:
`find out/target/product/yotaphone2 -name 'android.hardware.wifi*.xml'` пуст. Файлы
`backup/debug/wifi-perms/*.xml` идентичны стоковым `extracted/stock/system/etc/permissions/*`
(SHA256 совпадают), но в сборку они не попали.

### 2.3 Логи

`logcat3.txt`:

- `wificond: Failed to get wiphy index` (несколько раз) — это фатальная для
  `SetupInterface` ошибка;
- `NL80211_CMD_GET_PROTOCOL_FEATURES failed` — нефатальна (см. §4);
- `wcnss_wlan probed in built-in mode` — только wcnsscore;
- `Starting service 'wificond'`, `wificond.rc` парсится;
- нет запуска `wpa_supplicant`, нет `wcnss_service`, нет регистрации Wi-Fi HAL;
- в `ps*.txt` только `wificond` (uid wifi), `wpa_supplicant`/`wcnss_service` нет.

--

## 3. Проверка: почему нельзя просто загрузить `wlan.ko` в Android 11

1. **`finit_module`.** `kernel-dk` (3.4) реализует только `init_module`
   (`kernel/module.c:3009`), в `arch/arm/kernel/calls.S`/`unistd.h` нет
   `sys_finit_module` (есть только добавленный DKernel `getrandom`, N374-384).
   Android 11:
   - `system/core/init/builtins.cpp:337` — `syscall(__NR_finit_module, ...)`;
   - `frameworks/opt/net/wifi/libwifi_hal/wifi_hal_common.cpp:55-70` — `insmod()`
     через `__NR_finit_module`; `wifi_load_driver()` вызывает его, только если
     скомпилирован `WIFI_DRIVER_MODULE_PATH` (`:161-176`).
   Следовательно, строка `insmod /vendor/lib/modules/wlan.ko` в init и/или
   `WIFI_DRIVER_MODULE_PATH` в `BoardConfig` на этом ядре приведут к
   `finit_module ... Function not implemented`.
2. **Vermagic/CRC.** `pronto_wlan.ko` стока собран под `3.4.0-ge2cffa8-...` с
   `CONFIG_MODVERSIONS`; DKernel имеет другое имя/локальную версию и другой набор
   символов. Загрузить стоковый модуль в DKernel нельзя; нужен модуль, собранный
   из того же дерева и с тем же `.config`.
3. **Стоковый wpa_supplicant не HIDL.** Это v2.5-devel-6.0.1 для Android 6: он не
   регистрирует `android.hardware.wifi.supplicant@1.x::ISupplicant`; Android 11
   `WifiService` управляет supplicant'ом через HIDL (`external/wpa_supplicant_8`
   собирает HIDL-версию 2.10-devel-11). Стоковый бинарник не подойдёт.
4. **Стоковый `wcnss_service`** использует старые пути (`/data/misc/wifi`) и
   `libqcci_legacy`; в `vendor/yota/yotaphone2` и в bacon-подмножестве
   `lineage-base/18.1-gps` этой библиотеки нет. Независимо от этого, `wcnss_service`
   из bacon 18.1 использует `libwcnss_qmi.so` через `dlopen` и пути
   `/data/vendor/wifi`; он уже A11-совместим.

**Практический вывод:** для этого 3.4-ядра минимальный путь — **`CONFIG_PRONTO_WLAN=y`**
(как в bacon 18.1), а не модуль. Bacon-подтверждение: в `bacon-18.1/system.img` нет
`wlan.ko` и в его `ramdisk` его тоже нет; при этом в `vendor/etc/init/hw/init.qcom-common.rc`
есть `chown wifi wifi /sys/module/wlan/parameters/fwpath` и сервис `wcnss-service`.
Это согласуется именно со встроенным `wlan` (прямую распаковку bacon-ядра и его
.config в этом исследовании подтвердить не удалось; это вывод по совокупности
артефактов, а не прочитанный `CONFIG_PRIMA_WLAN=y`).

---

## 4. Разбор ошибки wificond/nl80211 (проверено по коду A11)

`system/connectivity/wificond/net/netlink_utils.cpp`:

```cpp
NetlinkUtils::NetlinkUtils(NetlinkManager* netlink_manager) ... {
  uint32_t protocol_features = 0;
  supports_split_wiphy_dump_ = GetProtocolFeatures(&protocol_features) &&
      (protocol_features & NL80211_PROTOCOL_FEATURE_SPLIT_WIPHY_DUMP);
}
```

`GetProtocolFeatures()` при ошибке печатает `NL80211_CMD_GET_PROTOCOL_FEATURES failed`
и возвращает `false`; других последствий нет. У ядра 3.4 в `net/wireless/nl80211.c`
команды `NL80211_CMD_GET_PROTOCOL_FEATURES` нет (UAPI-заголовок её знает, но
обработчика нет), поэтому ответ — `EOPNOTSUPP`.

Фатальная ошибка:

```cpp
bool Server::RefreshWiphyIndex(const std::string& iface_name) {
  if (!netlink_utils_->GetWiphyIndex(&wiphy_index_, iface_name)) {
    LOG(ERROR) << "Failed to get wiphy index";
    return false;
  }
  ...
}
```

`GetWiphyIndex()` для `wlan0` делает `if_nametoindex("wlan0")`; если интерфейса нет,
возвращается ошибка. То есть **ошибка протокола — красная селёдка; настоящая
проблема — отсутствие `wlan0`/wiphy**, то есть отсутствие host-драйвера.

---

## 5. Целевая минимальная архитектура для Android 11

```
kernel (3.4 DKernel)
  ├─ wcnsscore (CONFIG_WCNSS_CORE=y) → /dev/wcnss_wlan, /dev/wcnss_ctrl
  ├─ PIL pronto (CONFIG_MSM_PIL_PRONTO=y) → /firmware/image/wcnss.*
  ├─ prima/HDD (CONFIG_PRONTO_WLAN=y) → wlan0, cfg80211
  └─ cfg80211 (CONFIG_CFG80211=y)
           ▲                                  ▲
           │ nl80211                          │ firmware/request_firmware
           │                                  │ /vendor/firmware/wlan/prima/*
  wificond (A11, уже в системе)        wpa_supplicant v2.10 HIDL (собрать)
           ▲                                  ▲
           │                                  │ ISupplicant HIDL
  android.hardware.wifi@1.0-service.legacy (собрать)
           │ IWifi 1.4
  WifiService / com.android.wifi apex
           ▲
           │
  wcnss_service (prebuilt bacon 18.1) ── libwcnss_qmi.so ── QMI/qmuxd ── modem
```

Ниже — конкретные компоненты и откуда их брать.

### 5.1 Ядро

Требуется:

```text
CONFIG_WLAN=y
CONFIG_WCNSS_CORE=y
CONFIG_WCNSS_CORE_PRONTO=y
CONFIG_MSM_PIL_PRONTO=y
CONFIG_CFG80211=y
# CONFIG_PRIMA_WLAN is not set
CONFIG_PRONTO_WLAN=y        # ← было m в kernel-dk, отсутствовало в build-tree defconfig
```

Именно **`=y`**, а не `=m`: модульный путь упирается в отсутствие `finit_module`.
При `=y` исходники prima (`drivers/staging/prima`) собираются в zImage; объект
называется `wlan.o`, поэтому sysfs-параметр будет
`/sys/module/wlan/parameters/fwpath` (проверено по `prima/Kbuild`:
`MODNAME := wlan`, `obj-$(CONFIG_PRONTO_WLAN) += $(MODNAME).o`).

- В `kernel-dk` сейчас есть prima, но defconfig/.config — `CONFIG_PRONTO_WLAN=m`.
  Для перехода на built-in нужно поменять на `y` и пересобрать zImage **в том же
  дереве, откуда берётся модуль/ядро**. `.config` в `kernel-dk` новее zImage, поэтому
  нельзя считать текущий zImage соответствующим текущему `.config`.
- В `device/yota/yotaphone2/kernel/yotaphone2_defconfig` (и копии в
  `kernel/yota/yotaphone2/arch/arm/configs/yotaphone2_defconfig`) опции нет; если
  собирать ядро через Lineage-таргет, её нужно добавить, **но предварительно**
  перенести в `kernel/yota/yotaphone2` исходники prima и изменения DKernel (в
  текущем build-tree ядре их нет). Проще временно продолжать использовать DKernel
  как отдельное дерево и только пересобрать его zImage, а затем — отдельная задача
  интеграции ядра в Lineage.
- DTS менять не нужно: узлы `qcom,pil-pronto` и `qcom,wcnss-wlan` уже есть в
  стоковом DT (подтверждается логами `pil_pronto ...`, `wcnss_wlan probed...`).
- **Риск размера:** boot-раздел 16 МиБ. Сейчас `out/.../boot.img` ≈ 13,8 МБ;
  DKernel zImage ≈ 4,95 МБ (меньше build-tree). Встроенная prima увеличит zImage;
  после сборки обязательно проверить, что `boot.img` ≤ 16 777 216 байт. Если не
  влезает — только тогда возвращаться к варианту с модулем (backport `finit_module`
  или патч `libwifi-hal` на `init_module`), либо уменьшать/чистить ядро.
- Встроенная prima инициализируется **отложенно**: при `CONFIG_PRONTO_WLAN=y`
  `hdd_module_init()` только возвращает 0; `hdd_driver_init()` вызывается, когда
  HAL пишет в `fwpath` (`prima/CORE/HDD/src/wlan_hdd_main.c`, `kickstart_driver()`,
  `fwpath_changed_handler()`; проверено по исходнику). Поэтому:
  - в `BoardConfig.mk` надо задать `WIFI_DRIVER_FW_PATH_STA/AP/P2P`;
  - `android.hardware.wifi@1.4` HAL при старте chip вызывает
    `changeFirmwareMode()` → `wifi_change_fw_path()` → запись в fwpath;
  - нужно дать пользователю `wifi` право записи в fwpath (chown).
- **`WIFI_DRIVER_MODULE_PATH`/`WIFI_DRIVER_MODULE_NAME` НЕ задавать** при built-in.

### 5.2 BoardConfig.mk — что добавить

```make
# --- Wi-Fi: Qualcomm WCNSS/prima (QCA6234), HAL legacy ---
BOARD_WLAN_DEVICE := qcwcn
BOARD_WPA_SUPPLICANT_DRIVER := NL80211
BOARD_WPA_SUPPLICANT_PRIVATE_LIB := lib_driver_cmd_qcwcn
BOARD_HOSTAPD_DRIVER := NL80211
BOARD_HOSTAPD_PRIVATE_LIB := lib_driver_cmd_qcwcn
WPA_SUPPLICANT_VERSION := VER_0_8_X

# prima встроена в ядро (CONFIG_PRONTO_WLAN=y), module path не задаём.
# Через эти значения HAL пишет "sta"/"ap"/"p2p" в /sys/module/wlan/parameters/fwpath,
# что и запускает hdd_driver_init().
WIFI_DRIVER_FW_PATH_PARAM := "/sys/module/wlan/parameters/fwpath"
WIFI_DRIVER_FW_PATH_STA := "sta"
WIFI_DRIVER_FW_PATH_AP := "ap"
WIFI_DRIVER_FW_PATH_P2P := "p2p"

# Внешний вид rc для wpa_supplicant: см. примечание ниже.
WIFI_HIDL_UNIFIED_SUPPLICANT_SERVICE_RC_ENTRY := true
```

Почему `BOARD_WLAN_DEVICE := qcwcn` критично:
- `hardware/qcom/wlan/Android.mk` включает `qcwcn/*` только при этом условии;
- `frameworks/opt/net/wifi/libwifi_hal/Android.mk` при `qcwcn` линкует
  `libwifi-hal` с `libwifi-hal-qcom`; иначе соберётся fallback-заглушка;
- `external/wpa_supplicant_8/wpa_supplicant/Android.mk` включает
  `CONFIG_DRIVER_NL80211_QCA`.

`WIFI_HIDL_UNIFIED_SUPPLICANT_SERVICE_RC_ENTRY := true` нужен, чтобы модуль
`wpa_supplicant` установил `/vendor/etc/init/android.hardware.wifi.supplicant-service.rc`
(в `Android.mk:1772-1773` установка rc условна). Если не хочется зависеть от этой
переменной, можно положить rc вручную из `extracted/bacon-18.1`, но тогда не
дублировать его модулем.

### 5.3 device.mk — пакеты и копирование

Из исходников Lineage (точные пути исходников):

| Модуль | Откуда собирается | Куда ставится |
|---|---|---|
| `android.hardware.wifi@1.0-service.legacy` | `hardware/lineage/interfaces/wifi/1.0-legacy/Android.mk` | `/vendor/bin/hw/...` + rc + VINTF-фрагмент |
| `libwifi-hal` | `frameworks/opt/net/wifi/libwifi_hal/Android.mk` | `/vendor/lib/libwifi-hal.so` |
| `libwifi-hal-qcom` (static) | `hardware/qcom/wlan/qcwcn/wifi_hal/Android.mk` | линкуется в `libwifi-hal` |
| `libcld80211` | `hardware/qcom/wlan/cld80211-lib/Android.mk` | `/vendor/lib` (зависимость) |
| `wpa_supplicant`, `wpa_cli`, `libwpa_client` | `external/wpa_supplicant_8/wpa_supplicant/Android.mk` | `/vendor/bin/hw/wpa_supplicant`, `/vendor/bin/wpa_cli`, `/vendor/lib/libwpa_client.so` |
| `hostapd`, `hostapd_cli` | `external/wpa_supplicant_8/hostapd/Android.mk` | `/vendor/bin/hw/hostapd` и т.д. |
| `lib_driver_cmd_qcwcn` (static) | `hardware/qcom/wlan/qcwcn/wpa_supplicant_8_lib/Android.mk` | линкуется в supplicant/hostapd |
| `libkeystore-wifi-hidl`, `libkeystore-engine-wifi-hidl` | `system/security/keystore/Android.bp`, `system/security/keystore-engine/Android.bp` | `/vendor/lib`; подтягиваются зависимостями `wpa_supplicant` |
| `wificond` | `system/connectivity/wificond` | уже есть в `/system/bin` |

Из bacon 18.1 (prebuilt, положить в `vendor/yota/yotaphone2/proprietary/...`):

| Файл | Куда |
|---|---|
| `vendor/bin/wcnss_service` | `/vendor/bin/wcnss_service` |
| `vendor/lib/libwcnss_qmi.so` | `/vendor/lib/libwcnss_qmi.so` |
| `vendor/lib/libwpa_qmi_eap_proxy.so` | `/vendor/lib` (опционально, для EAP/QMI proxy) |
| `vendor/etc/wifi/wpa_supplicant.conf` | `/vendor/etc/wifi/wpa_supplicant.conf` |
| `vendor/etc/wifi/wpa_supplicant_overlay.conf` | `/vendor/etc/wifi/wpa_supplicant_overlay.conf` |

Из стока Yota (положить в `vendor/yota/yotaphone2/proprietary/...`):

| Файл | Куда |
|---|---|
| `etc/firmware/wlan/prima/WCNSS_cfg.dat` | `/vendor/firmware/wlan/prima/WCNSS_cfg.dat` |
| `etc/wifi/WCNSS_qcom_cfg.ini` | `/vendor/firmware/wlan/prima/WCNSS_qcom_cfg.ini` |
| `etc/wifi/WCNSS_qcom_wlan_nv.bin` | `/vendor/firmware/wlan/prima/WCNSS_qcom_wlan_nv.bin` |
| `etc/permissions/android.hardware.wifi.xml` | `/vendor/etc/permissions/android.hardware.wifi.xml` |
| `etc/permissions/android.hardware.wifi.direct.xml` | `/vendor/etc/permissions/android.hardware.wifi.direct.xml` |

Пример `device.mk`:

```make
PRODUCT_PACKAGES += \
    android.hardware.wifi@1.0-service.legacy \
    wpa_supplicant \
    wpa_cli \
    hostapd \
    hostapd_cli \
    libwpa_client \
    libwifi-hal \
    libcld80211 \
    wcnss_service \
    libwcnss_qmi \
    libwpa_qmi_eap_proxy

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/permissions/android.hardware.wifi.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.wifi.xml \
    $(LOCAL_PATH)/configs/permissions/android.hardware.wifi.direct.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.wifi.direct.xml \
    vendor/yota/yotaphone2/proprietary/etc/wifi/wpa_supplicant.conf:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/wpa_supplicant.conf \
    vendor/yota/yotaphone2/proprietary/etc/wifi/wpa_supplicant_overlay.conf:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/wpa_supplicant_overlay.conf \
    vendor/yota/yotaphone2/proprietary/firmware/wlan/prima/WCNSS_cfg.dat:$(TARGET_COPY_OUT_VENDOR)/firmware/wlan/prima/WCNSS_cfg.dat \
    vendor/yota/yotaphone2/proprietary/firmware/wlan/prima/WCNSS_qcom_cfg.ini:$(TARGET_COPY_OUT_VENDOR)/firmware/wlan/prima/WCNSS_qcom_cfg.ini \
    vendor/yota/yotaphone2/proprietary/firmware/wlan/prima/WCNSS_qcom_wlan_nv.bin:$(TARGET_COPY_OUT_VENDOR)/firmware/wlan/prima/WCNSS_qcom_wlan_nv.bin
```

Примечания:
- Не добавлять **prebuilt** `libwifi-hal.so` из bacon одновременно с source-модулем
  `libwifi-hal` — будет дублирование имени модуля.
- Не добавлять prebuilt `libkeystore-*-wifi-hidl` из bacon: они собираются из
  `system/security/...`.
- `libwcnss_qmi.so` нужны `libqmiservices`, `libqmi_cci`, `libidl`, `libmdmdetect`,
  `libc++`; все уже есть в `vendor/yota` (QMI-стек из bacon) и в системе.
- `wpa_supplicant` тянет `libwifi-hal`-независимые `libkeystore-*-wifi-hidl`,
  `libcrypto`/`libssl`, `libnl`, HIDL `android.hardware.wifi.supplicant@1.0..1.3` —
  они собираются как зависимости.
- `libwifi-hal-qcom` (shared) не перечислять: `libwifi-hal` использует его
  статическую версию.
- В `vendor/yota/yotaphone2/Android.mk` уже есть шаблоны `add-vendor-lib`/
  `add-vendor-bin`: достаточно добавить `libwcnss_qmi`, `libwpa_qmi_eap_proxy` в
  `VENDOR_LIBS` и `wcnss_service` в bin-секцию.
- Исходник `wcnss_service` в дереве есть (`hardware/qcom/wlan/qcwcn/wcnss-service/`),
  но его `Android.mk` собирает модуль **только** при
  `TARGET_BOARD_PLATFORM ∈ {msm8916, msm8909}`. Для msm8974 штатно он не собирается;
  кроме того, для `-DWCNSS_QMI` нужны QMI-заголовки, которых в дереве для этого
  таргета не видно. Поэтому в минимальном плане используется prebuilt bacon 18.1;
  если захочется собирать из исходников — придётся менять guard и обеспечивать QMI
  headers/libs.

### 5.4 init, ueventd, права

В `device/yota/yotaphone2/rootdir/etc/init.qcom.rc` добавить:

```init
on boot
    # fwpath должен быть доступен пользователю wifi: HAL пишет туда "sta" и этим
    # запускает hdd_driver_init() у встроенной prima.
    chown wifi wifi /sys/module/wlan/parameters/fwpath

on post-fs-data
    mkdir /data/vendor/wifi 0770 wifi wifi
    mkdir /data/vendor/wifi/wpa 0770 wifi wifi
    mkdir /data/vendor/wifi/wpa/sockets 0770 wifi wifi

service wcnss-service /vendor/bin/wcnss_service
    class main
    user system
    group system wifi radio
    oneshot
```

- `chown` срабатывает, только если драйвер действительно встроен (`/sys/module/wlan`
  существует с загрузки). При `=m` этой строке неоткуда взяться (и модуль не
  загрузится, см. §3).
- `wcnss-service` должен стартовать после монтирования `/firmware`; `class main`
  это обеспечивает. В bacon он дополнительно запускается по
  `on property:vold.decrypt=trigger_restart_framework` — для нешифрованного
  userdata это не обязательно, но можно добавить как страховку.
- `wcnss_service` из bacon использует `/data/vendor/wifi`, поэтому каталог нужен до
  его запуска. В bacon его создаёт `init.qcom-common.rc`.
- Дополнительно проверить `/persist/WCNSS_qcom_wlan_nv.bin`: сток делал
  `chown wifi wifi` по `wifi.change_nv_owner=1`. Если файл есть и недоступен
  `wcnss_service`, добавить `chown wifi wifi /persist/WCNSS_qcom_wlan_nv.bin`
  (в `on boot`/`post-fs-data`). Это не обязательный минимум, но желательно
  сохранить поведение стока.
- `ueventd`: без правил `/dev/wcnss_wlan`/`/dev/wcnss_ctrl` создаются devtmpfs как
  `0600 root root`, и `wcnss_service` (system) не сможет их открыть. В AOSP
  `ueventd.rc` таких правил нет. Нужен файл (например,
  `device/yota/yotaphone2/rootdir/etc/ueventd.qcom.rc`) с содержимым стока:

```text
/dev/wcnss_wlan 0660 system system
/dev/wcnss_ctrl 0660 system system
```

и его установка. A11 `ueventd` читает `/vendor/ueventd.rc`, `/odm/ueventd.rc` и
`/ueventd.${ro.hardware}.rc` (`system/core/init/ueventd.cpp:291`), поэтому годится
любой из вариантов:
`PRODUCT_COPY_FILES += .../ueventd.qcom.rc:$(TARGET_COPY_OUT_RAMDISK)/ueventd.qcom.rc`
либо `...:$(TARGET_COPY_OUT_VENDOR)/ueventd.rc`. Не копировать целиком стоковый
`ueventd.qcom.rc` без анализа: в нём много правил под Android 6; достаточно двух
строк выше.

- **Firmware:** A11 `ueventd` по умолчанию ищет firmware в `/etc/firmware/`,
  `/odm/firmware/`, `/vendor/firmware/`, `/firmware/image/`
  (`system/core/rootdir/ueventd.rc:1`). Kernel prima запрашивает
  `wlan/prima/WCNSS_qcom_cfg.ini`, `WCNSS_cfg.dat`, `WCNSS_qcom_wlan_nv.bin`
  (`drivers/staging/prima/CORE/VOSS/inc/wlan_hdd_misc.h`, wcnss `NVBIN_FILE`).
  Отсюда `/vendor/firmware/wlan/prima/...`.
- `/firmware` (modem-раздел) уже монтируется в `device/yota/yotaphone2/rootdir/etc/fstab.qcom`;
  не менять. Там должны лежать `/firmware/image/wcnss.mdt` и сегменты `wcnss.b*`.
- **SELinux:** сейчас сборка permissive (`androidboot.selinux=permissive`), поэтому
  новые сервисы не будут заблокированы. Для enforcing: qcom-политика уже содержит
  `wcnss_service.te`, `hal_wifi.te`, `hal_wifi_supplicant.te`, `wificond.te` и
  контексты `/dev/wcnss_*` и `/vendor/bin/wcnss_service`; стоит проверить метку
  `.../bin/hw/android.hardware.wifi@1.0-service.legacy` (в AOSP-шаблоне есть запись
  для имени без `.legacy`; в qcom-политике отдельной записи не нашли — на
  bacon-образе это, видимо, решается regex/другим правилом; проверить при переходе
  в enforcing). Это не блокер текущего bring-up.

### 5.5 Совместимость конфигов

- `WCNSS_cfg.dat` у стока и bacon идентичен (SHA256 `66d8aa04...`).
- `WCNSS_qcom_cfg.ini` и `WCNSS_qcom_wlan_nv.bin` — **разные**: у bacon NV
  `0202307e...`, у стока Yota `5ccdc4d3...`. Использовать **стоковые Yota**.
- `wpa_supplicant.conf`/overlay: можно взять bacon 18.1 (A11-совместимые шаблоны) или
  дополнить стоковые. Для A11 важнее, что supplicant HIDL сам мигрирует
  `/vendor/etc/wifi/wpa_supplicant.conf` в `/data/vendor/wifi/wpa/`; конкретные
  значения `oce`/`p2p_add_cli_chan`/`pmf` не являются блокером базового подключения.
  В extracted есть оба набора для сравнения. Для P2P при желании можно добавить и
  стоковый `/vendor/etc/wifi/p2p_supplicant_overlay.conf` (в bacon 18.1 его нет,
  но HIDL-код ожидает этот путь как опциональный).
- `WCNSS_qcom_cfg.ini` также полезно положить в `/vendor/etc/wifi/` (та же стоковая
  копия), если будет использоваться `wcnss_service`, собранный из исходников
  `hardware/qcom/wlan/qcwcn/wcnss-service` (он копирует ini оттуда в `/data/vendor/wifi`).
  Для bacon-бинарника это не обязательно: он сам ini не копирует.
- В `wlan_hdd_misc.h` есть также имена `WCNSS_wlan_dictionary.dat`,
  `WCNSS_wlan_country_info.dat`, `WCNSS_wlan_ho_config`; их нет ни в стоковом
  `system.img`, ни в bacon 18.1. Это опциональные файлы, запрашиваемые драйвером по
  мере необходимости (`vos_getBin.c`); для базового STA-подключения они не нужны.

---

## 6. Рейтинг причин (от главной к второстепенным)

| Ранг | Причина | Доказательство | Что закрывает |
|---:|---|---|---|
| 1 | Нет host-драйвера WLAN (prima) → нет `wlan0`/wiphy | нет `wlan.ko` в `out`; в build-tree ядре нет prima; DKernel `PRONTO=m` и модуль не собран; `Failed to get wiphy index` | `CONFIG_PRONTO_WLAN=y` (built-in), пересборка/прошивка ядра |
| 2 | Android-11 Wi-Fi стек отсутствует в сборке | в `out` нет HAL-сервиса, supplicant, hostapd, wcnss_service, `libwifi-hal`; `installed-files.txt` пуст по ним | пакеты из §5.3 |
| 3 | Нет интеграции WCNSS: init-сервис, права на `/dev/wcnss_*`, конфиги/firmware в `/vendor` | init.qcom.rc без сервиса; ueventd без правил; vendor/firmware/wlan/prima отсутствует | §5.4, §5.5 |
| 4 | `wlan.ko` нельзя загрузить штатными средствами A11 на ядре 3.4 | нет `finit_module`; init/HAL используют его; стоковый модуль не подходит по vermagic | использовать built-in (или backport/патч — см. §3) |
| 5 | В сборке нет Wi-Fi feature XML | `find out ... android.hardware.wifi*.xml` пуст | добавить в `/vendor/etc/permissions` |
| 6 | SELinux/permissions для `.legacy` HAL при enforcing | сейчас permissive; отдельной метки `.legacy` в найденных правилах нет | проверить/добавить при переходе в enforcing |
| — | `NL80211_CMD_GET_PROTOCOL_FEATURES failed` | wificond использует только для split wiphy dump; ошибка нефатальна | не трогать; при желании — backport nl80211, но не для связи |

---

## 7. Пошаговый план

Порядок выбран так, чтобы после каждого этапа была проверяемая точка. Всё, что
описано, **не выполнялось** в этом исследовании.

### Этап 0. Зафиксировать состояние (read-only; для того, кто будет менять)

На устройстве снять и сохранить (не перезаписывать):
- `ls -l /firmware/image/wcnss.*` и, если возможно, md5 файлов;
- `ls -l /persist/WCNSS_qcom_wlan_nv.bin` и его наличие/владельца;
- `ls -l /dev/wcnss_wlan /dev/wcnss_ctrl` (если существуют);
- `cat /sys/module/wcnsscore/parameters/has_calibrated_data`;
- `cat /proc/version`, `uname -a`, `cat /proc/cmdline`;
- `ls -l /vendor/lib/modules/` и `/vendor/firmware/wlan/prima/`;
- `dmesg | grep -Ei 'wcnss|prima|wlan|pronto'`;
- текущие `/data/misc/wifi`, `/data/vendor/wifi` (что есть от прошлых попыток).
Это нужно, чтобы отличить «не хватает файлов на устройстве» от «не хватает в сборке».
В частности, **сохранить `/persist/WCNSS_qcom_wlan_nv.bin`** — это device-specific NV.

### Этап 1. Userspace-стек без железа (Wi-Fi service без реального Wi-Fi)

Цель: WifiManager/настройки Wi-Fi и HAL-сервис присутствуют, но связи нет.
- Добавить permission XML (два файла) в `/vendor/etc/permissions`.
- Добавить в `device.mk` source-модули §5.3 (HAL, wpa_supplicant, hostapd,
  libwifi-hal и т.д.), prebuilt `wcnss_service`/`libwcnss_qmi`/`libwpa_qmi_eap_proxy`,
  конфиги.
- Добавить в `BoardConfig.mk` флаги §5.2 (для этапа 1 можно без fwpath, но лучше сразу).
- Пересобрать `mka bacon`, прошить boot/system (это уже работа исполнителя, не этого
  исследования).
- Проверка: `lshal | grep -E 'android.hardware.wifi|supplicant'` — IWifi и
  ISupplicant зарегистрированы; `pm list features | grep wifi` — есть
  `android.hardware.wifi(.direct)`; SystemUI не падает.
- Ожидаемо: без host-драйвера всё ещё `Failed to get wiphy index`, `wlan0` нет;
  это нормальная точка «сервис есть, железа нет». **Это не «Wi-Fi работает».**
- Трудоёмкость: ~0,5–1 день; риск низкий (сборка, возможные дубликаты имён
  модулей, VINTF).

### Этап 2. Встроить prima в ядро

- В DKernel (`<kernel-dk>`) или в том дереве, что реально
  прошивается, переключить `CONFIG_PRONTO_WLAN=m` → `y` (в defconfig и `.config`),
  сохранить `CONFIG_WCNSS_CORE`, `CONFIG_CFG80211`, `CONFIG_MSM_PIL_PRONTO`.
- Пересобрать zImage и boot с этим ядром; проверить размер boot ≤ 16 777 216.
- В `BoardConfig.mk` — флаги `WIFI_DRIVER_FW_PATH_*` и **не** `WIFI_DRIVER_MODULE_PATH`.
- В init — `chown wifi wifi /sys/module/wlan/parameters/fwpath` (до `class_start hal`).
- Если строится через `kernel/yota/yotaphone2`: предварительно перенести туда prima
  (и необходимые изменения DKernel) либо временно не полагаться на этот путь.
- Проверка после включения Wi-Fi: 
  - в dmesg — инициализация HDD/`wlan0`/`wiphy`;
  - `ls /sys/class/net` содержит `wlan0`; `/sys/module/wlan/parameters/fwpath` == `sta`;
  - `cat /proc/modules` не обязан содержать wlan (встроен);
  - `wificond` больше не пишет `Failed to get wiphy index` при включённом Wi-Fi;
  - `iw dev`/`ip link` (если есть) видят wlan0.
- Трудоёмкость: ~1–2 дня; риск средний/высокий: сборка старого prima под A11/32-bit,
  размер boot, необходимость согласования ядра и модулей, возможные ошибки WCNSS
  firmware/cal при первом open.

### Этап 3. WCNSS service, права и firmware

- Установить `wcnss_service` prebuilt bacon 18.1 + `libwcnss_qmi.so` (+
  `libwpa_qmi_eap_proxy.so`), добавить init-сервис `wcnss-service` и `mkdir`
  `/data/vendor/wifi*`, добавить ueventd-правила для `/dev/wcnss_*`.
- Положить в `/vendor/firmware/wlan/prima` стоковые Yota `WCNSS_cfg.dat`,
  `WCNSS_qcom_cfg.ini`, `WCNSS_qcom_wlan_nv.bin`.
- Проверить на устройстве `/firmware/image/wcnss.*`; если их нет — **не спешить**
  прошивать `NON-HLOS.bin` из `yotalte.zip` (это другой пакет, 2015 г.; см. §8).
  Сначала выяснить, чем был затёрт/не содержит ли раздел `modem` нужные файлы.
  Для восстановления может понадобиться полноценный стоковый `NON-HLOS.bin` именно
  YD201 6.0.1; пакет `yotalte` — только кандидат/источник сегментов.
- Проверка:
  - `ls -l /dev/wcnss_wlan /dev/wcnss_ctrl` → `system system`, 0660;
  - `cat /sys/module/wcnsscore/parameters/has_calibrated_data` после запуска сервиса;
  - `logcat -b all | grep -Ei 'wcnss|wcnss_service'`: должны быть сообщения
    `WLAN MAC Addr` или `Failed to Get MAC addr from modem`, `Cal data...`,
    `Calibration data was successfull written to /data/vendor/wifi/WCNSS_qcom_wlan_cal.bin`;
  - файл `/data/vendor/wifi/WCNSS_qcom_wlan_cal.bin` появился/используется;
  - dmesg: PIL загрузил WCNSS, нет ошибок `request_firmware` для
    `wlan/prima/*`.
- Трудоёмкость: ~0,5–1 день; риск средний (права на `/dev`, формат NV, QMI, версия
  firmware). Не забыть: при `wcnss_service` prebuilt из bacon путь к
  `/persist/WCNSS_qcom_wlan_nv.bin` тоже используется.

### Этап 4. Реальная связь и проверка

- Включить Wi-Fi в UI (или `cmd wifi set-wifi-enabled enabled`). Ожидаемый порядок:
  HAL IWifi → `changeFirmwareMode("sta")` → `fwpath` → `hdd_driver_init` → wlan0 →
  wpa_supplicant HIDL → wificond видит wiphy.
- Проверки:
  - `logcat` по тегам `WifiVendorHal`, `WifiNative`, `wificond`, `wpa_supplicant`,
    `wcnss_service` — нет `Failed to get wiphy index` после загрузки драйвера;
  - `iw dev`/`ip link show wlan0`, `dumpsys wifi | head`, `cmd wifi status`;
  - `cmd wifi start-scan`, `cmd wifi list-scan-results` — видны сети;
  - подключение к WPA2-PSK, `ip addr show wlan0`, ping/HTTP.
- Трудоёмкость: ~1–3 дня; риск высокий. Основные оставшиеся риски:
  - QMI/модем (параллельная задача): `wcnss_service` получает MAC через
    `libwcnss_qmi` → QMI DMS. Ошибка QMI **не фатальна** (сервис продолжает с
    fallback NV), но MAC может быть неверным/случайным, а стабильность зависит от
    QMI-стека;
  - WCNSS firmware/калибровка на старом ядре 3.4;
  - 3.4 cfg80211 и новые команды nl80211 — часть команд wificond/supplicant может
    отсутствовать (как `GET_PROTOCOL_FEATURES`), но базовый STA-сценарий на bacon
    с 3.4 работает;
  - размер boot и стабильность встроенной prima.

---

## 8. Неизвестные и требующие проверки на устройстве

1. **Что реально прошито сейчас:** build-tree kernel или DKernel? В логах нет
   `Linux version`; `out/.../kernel` и `kernel-dk/zImage` — разные файлы. От этого
   зависит, где менять `CONFIG_PRONTO_WLAN`. Проверить `uname -a` на устройстве.
2. **Есть ли `/firmware/image/wcnss.mdt` и `wcnss.b*`** и какого они возраста/сборки.
   В `Repo` их нет, кроме `NON-HLOS.bin` из `yotalte.zip`. Возможно, параллельная
   задача с modem уже меняла раздел `modem`; тогда WCNSS firmware могла быть
   потеряна или заменена. Это надо координировать.
3. **Файл `/persist/WCNSS_qcom_wlan_nv.bin`** — наличие, владелец, читаемость.
   Он device-specific; не перезаписывать bacon-версией.
4. **Точная метка SELinux для `android.hardware.wifi@1.0-service.legacy`** при
   переходе в enforcing. Сейчас permissive. Проверить на устройстве
   `ls -Z /vendor/bin/hw/android.hardware.wifi@1.0-service.legacy` и
   `dmesg | grep avc`; при необходимости добавить file_context.
5. **`wpa_supplicant`/`hostapd` rc и VINTF-фрагменты фактически установятся?**
   Проверить после сборки наличие `/vendor/etc/init/android.hardware.wifi.supplicant-service.rc`
   и `/vendor/etc/vintf/manifest/android.hardware.wifi@1.0-service.legacy.xml`.
   В bacon они есть; в локальном `out` пока нет, потому что модули не включены.
6. **`libwpa_qmi_eap_proxy.so`** нужен только для EAP/QMI-сценариев; для WPA2-PSK
   можно не включать, но включение безопасно, если не появится дубликатов.
7. **Why bacon wcnss_service is silent on cfg.ini:** проверено по `strings`:
   бинарник не содержит путь `/vendor/etc/wifi/WCNSS_qcom_cfg.ini` и не копирует
   ini; он использует `/data/vendor/wifi`, `/data/misc/wifi/nvbin/`,
   `/persist/WCNSS_qcom_wlan_nv.bin`. Это не ошибка: ini читает само ядро через
   `request_firmware` из `/vendor/firmware/wlan/prima/`.
8. **WCNSS PIL firmware** в `extracted/wcnss-firmware-yotalte`: это фрагменты из
   `NON-HLOS.bin` сборки `M8974.LA.4.0.2` (2015). Полный образ Yota 6.0.1 в
   рабочем пространстве отсутствует, поэтому нельзя утверждать, что это ровно те
   же байты, что на устройстве. Использовать только как источник для восстановления
   после проверки; прошивка `NON-HLOS.bin` — вне рамок этого исследования и опасна
   для модема/телефонии.

---

## 9. Ссылки на извлечённые артефакты

- `docs/yota-wifi/extracted/README.md` — обзор трёх наборов.
- `docs/yota-wifi/extracted/stock/MANIFEST.txt` — список + SHA256 стоковых файлов,
  симлинки.
  - `extracted/stock/system/bin/wpa_supplicant`, `wcnss_service`, `hostapd`;
  - `extracted/stock/system/lib/libwifi-hal-qcom.so`, `libwpa_client.so`;
  - `extracted/stock/system/lib/modules/pronto/pronto_wlan.ko`;
  - `extracted/stock/system/etc/wifi/*`;
  - `extracted/stock/system/etc/firmware/wlan/prima/WCNSS_cfg.dat`;
  - `extracted/stock/system/etc/permissions/android.hardware.wifi*.xml`;
  - `extracted/stock/ramdisk/{init.qcom.rc,init.target.rc,ueventd.qcom.rc,...}`.
- `docs/yota-wifi/extracted/bacon-18.1/MANIFEST.txt` — файлы bacon 18.1,
  пригодные для reuse, + SHA256.
  - `extracted/bacon-18.1/system/vendor/bin/wcnss_service`;
  - `.../vendor/lib/libwcnss_qmi.so`, `libwpa_qmi_eap_proxy.so`, `libwifi-hal.so`,
    `libcld80211.so`;
  - `.../vendor/bin/hw/android.hardware.wifi@1.0-service.legacy`, `wpa_supplicant`,
    `hostapd`;
  - `.../vendor/firmware/wlan/prima/*`;
  - `.../vendor/etc/wifi/*`, `.../vendor/etc/init/*wifi*.rc`;
  - `.../system/system/etc/init/wifi.rc`, `wificond.rc`, `.../system/system/bin/wificond`.
- `docs/yota-wifi/extracted/wcnss-firmware-yotalte/MANIFEST.txt` — 9 файлов WCNSS
  PIL из `NON-HLOS.bin` (`wcnss.mdt`, `wcnss.b00`, `b01`, `b02`, `b04`, `b06`,
  `b07`, `b08`, `b09`), SHA256 + provenance.
- Рабочие скрипты/временные файлы (не являются результатом):
  `work/yota-wifi/*.sh`, `work/yota-wifi/yotalte-NON-HLOS.bin` (извлечённый
  `NON-HLOS.bin`), `work/yota-wifi/stock_ls_*.txt`.

---

## 10. Быстрая сводка «что делать в первую очередь»

1. Взять DKernel-дерево, поменять `CONFIG_PRONTO_WLAN` с `m` на `y`; не задавать
   `WIFI_DRIVER_MODULE_PATH`; добавить в `BoardConfig.mk` `BOARD_WLAN_DEVICE := qcwcn`
   и флаги `WIFI_DRIVER_FW_PATH_*`.
2. Добавить в `device.mk` source-пакеты Wi-Fi (HAL legacy, wpa_supplicant, hostapd,
   libwifi-hal, libwpa_client), prebuilt bacon `wcnss_service`/`libwcnss_qmi`,
   конфиги и firmware; добавить permission XML.
3. Добавить в `init.qcom.rc` сервис `wcnss-service`, `chown fwpath`, `mkdir
   /data/vendor/wifi*`; добавить `ueventd`-правила для `/dev/wcnss_*`.
4. Собрать, прошить, проверить `lshal`, `/sys/class/net/wlan0`, `dmesg`, logcat;
   затем — сканирование/подключение.
5. При проблемах с `finit_module` не пытаться грузить `wlan.ko`: это ожидаемое
   ограничение 3.4-ядра; оставить prima встроенной.

---

*Примечание по политике изменений:* в этом исследовании ни один из перечисленных
файлов вне `docs/yota-wifi/` и `work/yota-wifi/` не изменялся; все выводы
основаны на чтении исходников, образов и логов.
