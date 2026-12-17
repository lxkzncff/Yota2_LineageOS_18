# YotaPhone 2 (YD201, msm8974): SIM / телефония в LineageOS 18.1 — разбор и минимальный план

Дата: 2026-12-17  
Режим: только исследование. Устройство не трогалось, `adb`/`fastboot` не запускались; `Repo`, build tree, device/vendor/kernel и publication repo не изменялись.  
Материалы: `docs\yota-sim\extracted\` (76 файлов, манифест с SHA-256: `extracted\MANIFEST.md`), рабочая папка `work\yota-sim\` (скрипты и таблицы).

Обозначения: **[Ф]** — проверенный локальный факт (файл/бинарник/собранный продукт/переданный лог), **[И]** — вывод или оценка, **[Г]** — гипотеза, требующая проверки на устройстве.

---

## 0. Ответ коротко

1. **Сейчас SIM не работает потому, что не поднят RIL-слой, а не потому, что нет приложений телефонии или APN.** В текущем A11-продукте есть `rild`, `libril`, приложения `TeleService`/`TelephonyProvider`/Dialer/Messaging и APN-конфиг, но `rild.libpath` не задан → A11 `rild` не загружает QCRIL и не регистрирует `android.hardware.radio@1.1::IRadio/slot1`; RILJ получает «Could not find» и помечает радио как disabled. **[Ф]** (текущий `build.prop`, `rild.legacy.rc`, `installed-files.txt`, логи из `docs\yota-modem\REPORT.md`).
2. **Минимальный P0 для появления SIM/IRadio:** добавить 6 библиотек 18.1 (`libril-qc-qmi-1.so`, `libril-qcril-hook-oem.so`, `libqdp.so`, `liblqe.so`, `libtime_genoff.so`, `libsystem_health_mon.so`) и свойство `rild.libpath=/vendor/lib/libril-qc-qmi-1.so`. Ядро и модем при этом не меняются. **[Ф/И]**
3. **Перед сборкой обязательна проверка воспроизводимости QMI-транспорта.** В текущем дереве/продукте нет `rmt_storage`/`rfs_access`, нет сервисов для них и нет QCOM-правил `ueventd` для `/dev/smdcntl*` и `/dev/uio*`. На работающем вручную образе это, по-видимому, пришло из отладочного слоя. Если собрать образ только с RIL-библиотеками, можно потерять уже достигнутую стабильность модема. **[Ф/И]**
4. **Мобильные данные — отдельный этап.** Для SIM-регистрации не нужны `librmnetctl`, `qmi_config.xml` и APN; они нужны для данных. `librmnetctl` (18.1) — P1, `qmi_config.xml` — P1, APN — P1/проверка. **[И]**
5. **Смешивать stock 6.0.1 QMI и 18.1 QMI нельзя.** Все 27 сравнённых RIL/QMI-файлов различаются; текущий vendor уже содержит согласованный набор 18.1. Единственное осознанное исключение — stock `rmt_storage`/`rfs_access`, которые используют только QMI CSI-серверный API и не используют `libqmiservices`. **[Ф]**
6. **Модем, судя по переданному состоянию, SIM не блокирует:** после stock `rmt_storage` модем стабилен, GNSS/QMI работает. Но это не доказывает работу QMI UIM: UIM-сервис проверяется только после загрузки QCRIL. **[Ф по сообщению lead; Г для UIM]**
7. **Устройство сейчас без ADB/с проблемой загрузки, поэтому ни один шаг ниже не проверен на устройстве.** Всё, что сказано про успешную регистрацию SIM, — ожидание/гипотеза до первого теста. **[Ф]**

---

## 1. Stock Yota Android 6.0.1: как устроена телефония

### 1.1. Фактическая цепочка SIM в stock

```
SIM (UICC)
  └─ modem firmware: QMI UIM / NAS / WMS / PBM ...
        ⇅  QMI по /dev/smdcntl0 (SMD packet channel)
     qmuxd  (radio; /system/bin/qmuxd; открывает /dev/smdcntl0 → запускает загрузку модема)
        ⇅  /dev/socket/qmux_radio/*
     QCRIL  (libril-qc-qmi-1.so, загружается rild-ом)
        ⇅
     libril.so (A6, binder RIL)  ← rild (/system/bin/rild, сокеты rild / rild-debug)
        ⇅
     framework: RILJ → TeleService / TelephonyProvider / Telecom
        ⇅
     Settings, Dialer, Contacts, Messaging, Stk, CellBroadcast
```

Проверенные факты:

- **Отдельного демона «детекта SIM» в stock нет.** SIM видит модем, а QCRIL получает состояние через QMI UIM. `init.qcom.uicc.sh` в stock — это **USB UICC** (внешний считыватель, `msm_ehci_host`), к обычной SIM отношения не имеет. **[Ф]** (`stock/system/etc/init.qcom.uicc.sh`).
- **`qmuxd` — точка входа модема.** Он открывает `/dev/smdcntl0`; по `docs\yota-bootorder\REPORT.md` именно это открытие триггерит `subsystem_get("modem")`. Без `qmuxd`/модема QCRIL не получит UIM. **[Ф/И]**
- **`qmuxd` жёстко читает `/system/etc/data/qmi_config.xml`** (строка есть в бинарнике stock и 18.1 `qmuxd`). **[Ф]**
- **`rmt_storage` и `rfs_access` — AP-side QMI-серверы**, работают с `/dev/uio%d`; stock `rmt_storage` ищет UIO с именем `rmtfs`, 18.1-версия дополнительно требует `oem_data`, которого на Yota нет. Поэтому для Yota используется stock 6.0.1 `rmt_storage`; для `rfs_access` 18.1-версии в доступных материалах нет, тоже stock. **[Ф]**
- **`rfs_access` не является SIM-демоном**; он нужен модему/DSP для RFS. Его отсутствие/поломка может ломать инициализацию модема, но не UIM напрямую. **[И]**
- **Прошивка модема в `system.img` отсутствует.** Она лежит на разделе `modem`, монтируется как `/firmware` (vfat), PIL грузит `modem.mdt`/`modem.b*`. В `Repo\6.0.1-RU1.1.47\firmware-update` только `emmc_appsboot.mbn`; офлайн-копии modem firmware для сверки нет. Перепрошивать модем на этом этапе нельзя. **[Ф]**

### 1.2. Ключевые stock-файлы (размер и SHA-256)

Полный список извлечённого — в `extracted\MANIFEST.md`; здесь только ключевые.

| Путь stock | Байт | SHA-256 (начало) | Роль |
|---|---:|---|---|
| `/system/bin/rild` | 17 976 | `72a7b1df1ec0…` | A6 RIL daemon (сокеты, не HIDL) |
| `/system/lib/libril.so` | 72 896 | `694483b63032…` | A6 RIL framework ABI |
| `/system/lib/librilutils.so` | 17 916 | `cd689c378ce3…` | A6 RIL utils |
| `/system/bin/qmuxd` | 113 704 | `3bcc79b7f1b1…` | QMI multiplexer |
| `/system/bin/netmgrd` | 602 012 | `da07630e0730…` | data/netmgr daemon |
| `/system/bin/rmt_storage` | 27 764 | `ff614564a6ae…` | **использовать stock** (RMTFS/EFS) |
| `/system/bin/rfs_access` | 26 924 | `cd6913e1eba8…` | **использовать stock** (RFS) |
| `/system/lib/librmnetctl.so` | 20 424 | `a99e16755079…` | data; в A11 брать 18.1-версию |
| `/vendor/lib/libril-qc-qmi-1.so` | 7 129 948 | `43245a60d124…` | QCRIL stock (не переносить) |
| `/vendor/lib/libril-qcril-hook-oem.so` | 13 820 | `62938d86efdc…` | OEM hook stock |
| `/vendor/lib/libril-qc-radioconfig.so` | 5 456 | `884e16918be5…` | нужна **stock** QCRIL, 18.1 QCRIL от неё не зависит |
| `/vendor/lib/libqmiservices.so` | 105 856 | `0d9874e66335…` | QMI IDL-сервисы stock |
| `/vendor/lib/libqmi_cci.so` | 38 500 | `2c0810aeceaa…` | QMI client API |
| `/vendor/lib/libqmi_client_qmux.so` | 54 788 | `0b47127a064e…` | QMI через qmuxd |
| `/vendor/lib/libqmi_client_helper.so` | 22 012 | `3d1404ccd0ab…` | helper |
| `/vendor/lib/libqmi_common_so.so` | 5 472 | `4b6b72212ee5…` | общий QMI |
| `/vendor/lib/libqmi_encdec.so` | 22 012 | `c397b4e54552…` | QMI enc/dec |
| `/vendor/lib/libqmi.so` | 190 052 | `cafbb28d7121…` | legacy QMI |
| `/vendor/lib/libnetmgr.so` | 79 356 | `e1e4b8c997d5…` | data |
| `/vendor/lib/libdsi_netctrl.so` | 409 472 | `67eb483c84e2…` | data |
| `/vendor/lib/libdsutils.so` | 71 184 | `0af5bc5e940a…` | data helper |
| `/vendor/lib/libconfigdb.so` | 22 012 | `a39992da4569…` | config DB |
| `/vendor/lib/libcneapiclient.so` | 91 836 | `f01efe22a3de…` | data |
| `/vendor/lib/libqdi.so` | 108 028 | `d8229a9ad1ba…` | data |
| `/vendor/lib/libqdp.so` | 87 716 | `7e68f7bbabfe…` | QMI data profile |
| `/vendor/lib/liblqe.so` | 34 300 | `bdc62432277f…` | data |
| `/vendor/lib/libtime_genoff.so` | 17 916 | `a6c206833868…` | time |
| `/vendor/lib/libsystem_health_mon.so` | 13 820 | `4a74488e8d23…` | health monitor |
| `/system/etc/data/qmi_config.xml` | 14 047 | `21cc3c78a02b…` | конфиг qmuxd; путь жёстко задан |
| `/system/build.prop` | 6 659 | `d7b1c30d7868…` | rild.libpath/libargs и radio-свойства |
| `/system/etc/apns-conf.xml` | 191 172 | `e45a1c015172…` | APN stock |
| `/system/etc/permissions/android.hardware.telephony.gsm.xml` | 881 | `1e93627316d3…` | фича GSM |
| `/system/etc/permissions/android.hardware.telephony.cdma.xml` | 883 | — | фича CDMA (stock) |
| `/init.rc` (ramdisk) | 27 010 | `273e8ebde0c2…` | `service ril-daemon` stock |
| `/init.qcom.rc` (ramdisk) | 25 459 | `e77efedceca8…` | rmt/rfs/qmuxd/netmgrd |
| `/ueventd.qcom.rc` (ramdisk) | 9 313 | `475b9bdecff1…` | правила SMD/UIO/rmnet |
| `/etc/init.qcom.class_main.sh` | — | — | запуск qmuxd/netmgrd при `ro.baseband=msm` |

Полные хеши остальных QMI/RIL-файлов и 65 stock-файлов — в `extracted\MANIFEST.md`; хеши APK/framework-jar — в `appendix\stock_app_hashes.tsv`.

### 1.3. Stock init-сервисы и свойства

**`init.rc` stock:**
```ini
service ril-daemon /system/bin/rild
    class main
    socket rild stream 660 root radio
    socket sap_uim_socket1 stream 660 bluetooth bluetooth
    socket rild-debug stream 660 radio system
    user root
    group radio cache inet misc audio log qcom_diag
```

**`init.qcom.rc` stock (ключевое):**
```ini
service rmt_storage /system/bin/rmt_storage
    class core
    user root
    disabled
on property:ro.boot.emmc=true
    start rmt_storage

service rfs_access /system/bin/rfs_access
    class core
    user system
    group system net_raw
on property:ro.boot.emmc=true
    start rfs_access

service qmuxd /system/bin/qmuxd
    class main
    user radio
    group radio audio bluetooth gps qcom_diag
    disabled

service netmgrd /system/bin/netmgrd
    class main
    disabled
```
`init.class_main.sh` при `ro.baseband` = `msm`/`csfb`/… делает `start qmuxd`, а при `ro.use_data_netmgrd=true` — ещё и `start netmgrd`. Сам `qcom-c_main-sh` стартует на стадии framework/`nonencrypted`. `rild` в stock живёт в `class main`.

**Свойства stock `build.prop`:**
```properties
rild.libpath=/vendor/lib/libril-qc-qmi-1.so
rild.libargs=-d /dev/smd0
ril.subscription.types=NV,RUIM
ro.telephony.default_network=9
ro.use_data_netmgrd=true
persist.data.netmgrd.qos.enable=true
ro.data.large_tcp_window_size=true
telephony.lteOnCdmaDevice=1
persist.radio.data_no_toggle=0
persist.radio.no_cons_man_roam=1
keyguard.no_require_sim=true
persist.radio.apm_sim_not_pwdn=1
```
`ro.baseband=msm` подтверждён в загрузке Yota. **[Ф]**

### 1.4. Stock ueventd/permissions

В stock `ueventd.qcom.rc` есть критичные для QMI/модема правила (сокращённо):
```rc
/dev/smdcntl0             0640   radio      radio
/dev/smdcntl1..7          0640   radio      radio
/dev/smd_cxm_qmi          0640   radio      radio
/dev/smd11                0660   radio      radio
/dev/rmnet_mux_ctrl       0640   radio      radio
/dev/uio0                 0660   system     system
/dev/uio1                 0660   system     system
/dev/uio2                 0660   system     system
/sys/devices/virtual/smdpkt/smdcntl*   open_timeout   0664   radio   radio
```
- `/dev/uio*` — для `rmt_storage`/`rfs_access`; `/dev/smdcntl*` — для `qmuxd` (radio). **[Ф]**
- В stock также есть `/dev/smd0 0660 system system`, `/dev/smd4/5/6 0660 system system`; они относятся к старой AT/OEM-ветке и 18.1 QCRIL напрямую не нужны. **[Ф/И]**
- В stock есть `/dev/diag 0660 system qcom_diag`; в A11 группа называется `diag`, а не `qcom_diag`. **[Ф]**
- Stock permissions: `android.hardware.telephony.gsm.xml`, `android.hardware.telephony.cdma.xml` (фичи `android.hardware.telephony`, `.gsm`, `.cdma`), `qcrilhook.xml`, `qti_permissions.xml`, `imscm.xml`, `embms.xml`, `btmultisim.xml`. **[Ф]**
- Stock SELinux: `file_contexts` размечает сокеты RIL, `/dev/smd*` и т.п.; по умолчанию у stock enforcing. A11 сейчас `androidboot.selinux=permissive`. **[Ф]**

### 1.5. STOCK: приложения, фреймворк, APN, IMS

**Приложения (stock `/system`):** `TeleService`, `TelephonyProvider`, `Telecom`, `Dialer`, `Contacts`, `ContactsProvider`, `MmsService`, `CellBroadcastReceiver`, `CarrierConfig`, `Stk`, `Settings`, `qcrilmsgtunnel`, `QtiTetherService`, а также Yota-виджеты SMS (`YD_SmsWidget`, `YD_SmsNotification`) и `YD_FeaturePhone`. **SMS и телефон в stock — это framework/TeleService + приложение-диалер/Messenger, а не отдельный «SIM-daemon».** **[Ф]**

**Framework jars stock:** `telephony-common.jar` (784 576 B), `qti-telephony-common.jar` (91 673 B), `qcrilhook.jar` (55 918 B), `ims-common.jar` (41 169 B). Это Android 6-сборки; на Android 11 их переносить нельзя. **[Ф]**

**APN stock:** `/system/etc/apns-conf.xml`, 191 172 B. Для российских операторов есть MTS (250/01), MegaFon (250/02), Beeline (250/99 и 250/44), Tele2 (250/20), Yota (250/11, `internet.yota` / MMS `mms.yota`). **[Ф]**

**IMS stock:** `/system/bin/imsqmidaemon`, `imsdatadaemon`, `imscmservice`, `ims_rtp_daemon`, IMS-библиотеки `/vendor/lib/lib-ims*`, приложения `/vendor/app/ims` и `imssettings`. Это отдельный, проприетарный Android 6 стек; для SIM/CS-телефонии он не нужен. **[Ф/И]**

---

## 2. Что сейчас есть в Android 11 и чего не хватает

Проверено по текущему дереву (`Repo\device\yota\yotaphone2`, `Repo\vendor\yota\yotaphone2`) и собранному продукту `out/target/product/yotaphone2` (WSL). **[Ф]**

### 2.1. Что уже есть

| Компонент | Состояние в A11 |
|---|---|
| `rild` | `/system/vendor/bin/hw/rild`, собран из `hardware/ril/rild` (10 084 B), сервис `ril-daemon` из `rild.legacy.rc` |
| `libril.so`, `librilutils.so`, `libreference-ril.so` | собраны из A11 `hardware/ril`, лежат в `/system/vendor/lib` |
| QMI-библиотеки | `/vendor/lib`: `libqmi`, `libqmi_cci`, `libqmi_client_helper`, `libqmi_client_qmux`, `libqmi_common_so`, `libqmi_csi`, `libqmi_encdec`, `libqmiservices`; исходники в дереве байт-в-байт совпадают с 18.1-gps |
| data-библиотеки | `libdsi_netctrl`, `libdsutils`, `libconfigdb`, `libcneapiclient`, `libperipheral_client`, `libqdi`, `libnetmgr`, `libxml`, `libdiag`, `libidl`, `libsmemlog`, `libmdmdetect` |
| `qmuxd`, `netmgrd`, `loc_launcher` | 18.1 prebuilt в `/vendor/bin`; `qmuxd`/`netmgrd` в `init.qcom.rc` (class main) |
| `dsi_config.xml`, `netmgr_config.xml` | 18.1 в `/vendor/etc/data` |
| QMI-каталоги/сокеты | `init.qcom.rc` создаёт `/dev/socket/qmux_*`, `/dev/socket/netmgr` |
| Telephony apps | `Dialer`, `Contacts`, `ContactsProvider`, `TeleService`, `TelephonyProvider`, `Telecom`, `MmsService`, `Stk`, `messaging`, `SimAppDialog`, `CellBroadcast`, `CarrierConfig` — присутствуют в продукте |
| APN | `/system/product/etc/apns-conf.xml` (1 250 018 B) — MTS, MegaFon, Tele2, Beeline; Yota (250/11) есть как `yota.ru` |
| Свойства | `ro.use_data_netmgrd=true`, `ro.telephony.default_network=9`, `telephony.lteOnCdmaDevice=1`, `keyguard.no_require_sim=true` (последнее приходит из `full_base_telephony.mk`) |

Платформенные библиотеки, нужные QCRIL (`libsqlite.so`, `libmedia.so`, `libxml2.so`, `libhardware_legacy.so`, `libnetutils.so`, `libbinder.so` и т.д.), в продукте есть. Устройство non-Treble: `ro.treble.enabled=false`, `/vendor` — штатный путь. **[Ф]**

### 2.2. Чего не хватает

| Компонент | Сейчас | Нужно |
|---|---|---|
| QCRIL | **нет** `libril-qc-qmi-1.so` | 18.1 QCRIL |
| QCRIL hook | **нет** `libril-qcril-hook-oem.so` | 18.1 |
| QCRIL deps | **нет** `libqdp.so`, `liblqe.so`, `libtime_genoff.so`, `libsystem_health_mon.so` | 18.1 (обязательные `DT_NEEDED`) |
| `rild.libpath` | **нет** в `system.prop`/`build.prop` | `/vendor/lib/libril-qc-qmi-1.so` |
| `librmnetctl.so` | **нет** | 18.1 (для `netmgrd`/data) |
| `qmi_config.xml` | **нет**, каталога `/system/etc/data` нет | P1: stock-файл в `/system/etc/data` |
| Telephony feature XML | **нет** ни `android.hardware.telephony.gsm.xml`, ни `cdma.xml`; `handheld_core_hardware.xml` фичу телефонии не объявляет | добавить A11 `android.hardware.telephony.gsm.xml` в `vendor/etc/permissions` |
| Radio VINTF | vendor manifest содержит только GNSS | фрагмент IRadio 1.1/ISap/IOemHook |
| `ueventd` SMD/UIO | **нет** правил для `/dev/smdcntl*`, `/dev/smd_cxm_qmi`, `/dev/uio*`; `/system/etc/ueventd.rc` их не содержит | `/vendor/ueventd.rc` с минимальными правилами |
| `rmt_storage`/`rfs_access` | в дереве/продукте **нет** ни бинарников, ни сервисов (на устройстве, по контексту, работает вручную поднятый stock `rmt_storage`) | интегрировать stock-бинарники и сервисы `class core` |
| `libril-qc-radioconfig.so` | нет | **не добавлять**: 18.1 QCRIL её не требует |

Точные 18.1-файлы, которых не хватает (из `Repo\lineage-base\18.1-gps\union\vendor\lib`):

| Файл | Байт | SHA-256 |
|---|---:|---|
| `libril-qc-qmi-1.so` | 7 240 980 | `827710cef4278af0e8f6ab63caafa543f27f8082ede3a5b14dc64ac83b4b2624` |
| `libril-qcril-hook-oem.so` | 13 908 | `d27ffdb9c6600563916c3f6c6d0e56d70b324ebb027c7510fbeac5d954ff1b0f` |
| `libqdp.so` | 100 076 | `2142a1cb9444f256c9f775d1c9aabb60642670f15a242fa0d8f6285fdba816b9` |
| `liblqe.so` | 34 372 | `383e080ded815686cc83187d270ac6ca0fdef8baa86cf88effb91574613ff1d7` |
| `libtime_genoff.so` | 17 996 | `542ce9fa764d1b45354e855d287a39ce4ca95d3938493c75ada302bc522ce8c1` |
| `libsystem_health_mon.so` | 13 904 | `52b7c5c7e73540588675082fc8f8daeba8ee2048d8910ca6e1a659623c3261d1` |
| `librmnetctl.so` (P1) | 18 908 | `85472c6a6abeda081f4bcc0027083facb1b09c8f041a82fb7255cdab9c35f885` |

`libril-qc-qmi-1.so` 18.1 имеет `DT_NEEDED`: `libdsutils`, `libcutils`, `libutils`, `libril`, `librilutils`, `libril-qcril-hook-oem`, `libqmi_cci`, `libqmi`, `libqmi_client_qmux`, `libdiag`, `libhardware_legacy`, `libqmiservices`, `libqmi_client_helper`, `libidl`, `libtime_genoff`, `libsqlite`, `libmedia`, `libbinder`, `libmdmdetect`, `libperipheral_client`, `libsystem_health_mon`, `libxml2`, `libdsi_netctrl`, `libqdp`, `liblqe`, `libc++`, `libdl`, `libc`, `libm`. **Все, кроме шести отсутствующих, уже есть в продукте.** Проверка транзитивного замыкания: разрешено 108 библиотек; не найдены только bionic/APEX-симлинки (`libc`, `libm`, `libdl`, `libdl_android`, `libandroidicu`), штатно приходящие через APEX. **[Ф]** (`work\yota-sim\out\closure_qcril18.txt`).

### 2.3. Проверенные дефекты текущего продукта (именно они объясняют «SIM не работает»)

1. В `device/yota/yotaphone2/system.prop` и `out/.../system/build.prop` **нет `rild.libpath`**. A11 `rild` без него пишет только `**RIL Daemon Started**`, `RILd param count=1`, `RIL_Init starting sleep loop` и не вызывает QCRIL. **[Ф]**
2. В `installed-files.txt` нет `libril-qc-qmi-1.so`, `libril-qcril-hook-oem.so`, `libqdp.so`, `liblqe.so`, `libtime_genoff.so`, `libsystem_health_mon.so`, `librmnetctl.so`. **[Ф]**
3. vendor VINTF manifest (`/system/vendor/etc/vintf/manifest.xml`) содержит только GNSS; radio HAL не заявлен. **[Ф]**
4. В `installed-files.txt` нет `android.hardware.telephony*.xml`; фича `android.hardware.telephony` не объявлена, поэтому `PackageManager.hasSystemFeature("android.hardware.telephony")` на устройстве будет `false`. Приложения, которые на неё смотрят, получат «не телефон». **[Ф/И]**
5. В продукте нет `/system/etc/data/qmi_config.xml`; каталог `/system/etc/data` отсутствует. При этом GNSS/QMI на текущем образе, по сообщению lead, работает — значит, для транспорта файл не является обязательным, но он нужен для устранения ошибки `qmuxd` и паритета. **[Ф/И]**
6. В дереве отсутствуют `rmt_storage`, `rfs_access` и их сервисы; `init.qcom.rc` содержит только `qmuxd`, `netmgrd`, `loc_launcher`. Текущий рабочий образ — ручная сборка/ручные push-и, а не воспроизводимый продукт. **[Ф]**
7. В `/system/etc/ueventd.rc` нет правил `/dev/smdcntl*`, `/dev/smd_cxm_qmi`, `/dev/uio*`. Если в текущем рабочем образе правила не пришли из другого слоя, `qmuxd` (radio) и `rfs_access` (system) не смогут открыть свои узлы. Это надо проверить `ls -l` до следующей сборки. **[Ф/И]**

### 2.4. Важные уточнения по механике Android 11

- **A11 `rild` сам регистрирует HIDL-сервис.** `hardware/ril/rild/rild.c` загружает библиотеку из `rild.libpath`, вызывает `RIL_Init()`, затем `RIL_register()`; `hardware/ril/libril/ril_service.cpp` регистрирует `android.hardware.radio@1.1::IRadio` под именем `slot1` и (при `kOemHookEnabled`) `android.hardware.radio.deprecated@1.0::IOemHook/slot1`. Отдельного `android.hardware.radio@x.x-service` бинарника нет. **[Ф]**
- **RILJ умеет работать с 1.1.** В `frameworks/opt/telephony/.../RIL.java` `getRadioProxy()` пробует 1.5 → 1.4 → 1.3 → 1.2 → 1.1 → 1.0; для старых HAL есть fallback, включая `setupDataCall`. Версия 1.1 — приемлемый минимум для SIM/CS-телефонии. **[Ф]**
- **`RIL_Init starting sleep loop` — не признак ошибки сам по себе.** Это последняя строка нормального запуска `rild`; успех определяется наличием строк `RIL_Init argc...`, `RIL_Init rilInit completed`, `RIL_register completed`, `RILHIDL called registerService`, `registerService: starting android::hardware::radio::V1_1::IRadio slot1`. **[Ф]**
- **`service list | grep rild` не покажет RIL.** В A11 RIL — HIDL, а не binder-сервис. Использовать `lshal | grep -i radio` и `ps`. `service list` покажет только framework-сервисы (`phone`, `isms`, `iphonesubinfo`, `telephony.registry`). **[Ф]**
- **`telephony.lteOnCdmaDevice=1`** — странное для GSM-устройства значение, но оно пришло из stock Yota. В A11 оно влияет на CDMA-ветку `GsmCdmaPhone`; тип телефона в основном определяется текущей сетью, а не только этим свойством. Менять его без теста не нужно; если после запуска RIL появятся CDMA-специфичные ошибки — проверить `0`. **[Ф/И]**
- **`telephony.lteOnGsmDevice`** в исходниках A11 telephony не используется; bacon-значение `1` — историческое. **[Ф]**

---

## 3. Смешивание QMI: что можно и что нельзя

### 3.1. Хеши

Сравнены 24 библиотеки и 3 демона (`qmuxd`, `netmgrd`, `rmt_storage`) из stock 6.0.1 и 18.1-gps: **у всех 27 файлов SHA-256 различается**, ни один не совпал. Для всех присутствующих в текущем дереве QMI/RIL-библиотек SHA-256 исходников совпадает с 18.1-gps. Полная таблица — `appendix\hash_compare.tsv`. **[Ф]**

Вывод: QMI-библиотеки, `libqmiservices`, `libqmi_cci`, `libqmi_client_qmux` и QCRIL — это единый набор. Смешивать stock `libqmiservices` (105 856 B) с 18.1 QCRIL (7 240 980 B) нельзя: разные сборки/IDL, возможны несовпадения размеров сообщений и падения в QMI-клиентах. Если и использовать 18.1 QCRIL, все QMI-клиентские библиотеки должны быть 18.1. **[Ф/И]**

### 3.2. Единственное допустимое исключение

Stock `rmt_storage` и stock `rfs_access`:
- их `DT_NEEDED` — только `libqmi_csi.so` и `libqmi_common_so.so` (плюс libcutils/libc++/libdl/libc/libm); они **не** используют `libqmiservices`/`libqmi_cci` и не тащат QCRIL IDL; **[Ф]**
- `rmt_storage` 18.1 ищет UIO `oem_data`, которого на Yota нет; stock ищет `rmtfs`/UIO — поэтому stock; **[Ф]**
- по сообщению lead, замена 18.1 `rmt_storage` на stock устранила `dog.c:1496`/QMI-таймауты, `qmuxd`/модем стабильны; это подтверждает совместимость stock `rmt_storage` с 18.1 `libqmi_csi` на практике; **[Ф по сообщению lead]**
- `rfs_access` с 18.1 `libqmi_csi` на устройстве отдельно не проверялся — риск. **[Г]**

### 3.3. Роли

- **`qmuxd`** — транспорт QMI: мультиплексирует клиентов через `/dev/socket/qmux_*`, открывает `/dev/smdcntl0` и тем самым запускает модем; читает `/system/etc/data/qmi_config.xml`. Он уже 18.1 и должен остаться. Для SIM через него идут QMI UIM/NAS/WMS/PBM от QCRIL. **[Ф]**
- **`QCRIL` (`libril-qc-qmi-1.so`)** — реализация RIL для QMI: UIM (SIM), NAS (сеть/сигнал), WMS (SMS), PBM (контакты SIM), DMS, VOICE, data. Это и есть отсутствующее звено SIM. **[Ф/И]**
- **`rmt_storage`** — AP-side QMI-сервер RMTFS: доступ модема к разделам/EFS (modemst1/2 и т.п.) через shared memory `/dev/uio`. Без него модем не завершает инициализацию. Он нужен до `qmuxd`, поэтому stock запускает его в `class core`. Он не является SIM-сервисом, но его поломка блокирует весь модем, включая UIM. **[Ф/И]**
- **`rfs_access`** — AP-side QMI-сервер RFS: файловый доступ модема/DSP к shared memory. Не SIM-сервис, но часть модемной инфраструктуры. **[Ф/И]**
- **`netmgrd`** — data-демон: настраивает rmnet/data; для SIM-регистрации не нужен. **[Ф/И]**

### 3.4. Остаётся ли проблема модема, блокирующая SIM?

По переданному состоянию — нет: модем стабилен, QMI/GNSS работает, `qmuxd` поднимает `/dev/smdcntl0`. Но это **не доказывает**, что QMI UIM на этом модеме отвечает: до загрузки QCRIL UIM-клиент никто не создаёт. После P0 надо смотреть строки QCRIL про UIM. Если UIM не зарегистрируется при живых DMS/NAS/GNSS — тогда отдельно проверять SIM-контакты, UIM-сервис модема, EFS/NV. Перепрошивка модема — только после этого и только с бэкапом. **[Г]**

---

## 4. План P0/P1/P2

> Всё ниже — план; ничего не применялось. Пути даны в двух вариантах: `Repo\...` (Windows-копия) и WSL `<lineage-18.1>/...`. Правки в build tree не вносились.

### P0.0. Предусловие: вернуть в продукт рабочий QMI-транспорт

Это не «новая телефония», а фиксация того, что уже вручную работает на устройстве. Без этого следующий образ может снова получить `dog.c`/QMI-таймауты, и тест SIM будет невалиден.

1. **`rmt_storage` и `rfs_access`:**
   - источник: `docs\yota-sim\extracted\stock\system\bin\rmt_storage` (27 764 B, SHA `ff614564a6ae28922944a67291b1f662f4fa01a4bd734952232d921ef4a99ede`) и `...\rfs_access` (26 924 B, SHA `cd6913e1eba8a62fabb45b4713a9110ade3adca6e4722e715d7b3e7418a58476`); те же файлы — в `docs\yota-modem\extracted\stock\system\bin\`;
   - положить в `Repo\vendor\yota\yotaphone2\proprietary\bin\`;
   - в `vendor/yota/yotaphone2/Android.mk` добавить `$(eval $(call add-vendor-bin,rmt_storage))` и `...rfs_access`;
   - в `vendor/yota/yotaphone2/yotaphone2-vendor.mk` добавить оба в `PRODUCT_PACKAGES`.

2. **Сервисы в `device/yota/yotaphone2/rootdir/etc/init.qcom.rc`** (безусловный `class core`; на `ro.boot.emmc` не завязываться, т.к. в stock boot cmdline его нет и он может не приходить от загрузчика):
   ```ini
   service rmt_storage /vendor/bin/rmt_storage
       class core
       user root
       group system wakelock

   service rfs_access /vendor/bin/rfs_access
       class core
       user system
       group system net_raw
   ```
   Оба должны стартовать до `qmuxd` (`class main`).

3. **`/vendor/ueventd.rc`:**
   - создать `Repo\device\yota\yotaphone2\rootdir\etc\ueventd.rc`;
   - в `device.mk`:
     ```make
     PRODUCT_COPY_FILES += \
         $(LOCAL_PATH)/rootdir/etc/ueventd.rc:$(TARGET_COPY_OUT_VENDOR)/ueventd.rc
     ```
   - минимальное содержимое (взять за основу stock `ueventd.qcom.rc`, не копировать его целиком; группа `qcom_diag` в A11 не используется, есть `diag`):
     ```rc
     /dev/smdcntl0             0640   radio      radio
     /dev/smdcntl1             0640   radio      radio
     /dev/smdcntl2             0640   radio      radio
     /dev/smdcntl3             0640   radio      radio
     /dev/smdcntl4             0640   radio      radio
     /dev/smdcntl5             0640   radio      radio
     /dev/smdcntl6             0640   radio      radio
     /dev/smdcntl7             0640   radio      radio
     /dev/smd_cxm_qmi          0640   radio      radio
     /dev/smd11                0660   radio      radio
     /dev/rmnet_mux_ctrl       0640   radio      radio
     /dev/uio0                 0660   system     system
     /dev/uio1                 0660   system     system
     /dev/uio2                 0660   system     system
     /sys/devices/virtual/smdpkt/smdcntl*   open_timeout   0664   radio   radio
     ```
   - `/dev/smd0` не обязателен: он нужен только старому AT-пути; A11 QCRIL 18.1 работает через qmux. Если оставлять stock `rild.libargs`, править права на `/dev/smd0` не требуется.
   - **Проверить на текущем ручном образе:** `ls -l /dev/smdcntl0 /dev/uio0` и `getprop init.svc.qmuxd` / `ps`. Если сейчас узлы уже `radio`/`system`, значит, вручную правила где-то есть; всё равно перенести их в дерево.

4. **Не менять** `qmuxd`/`netmgrd` (уже 18.1) и их сокеты. Проверить после сборки: `init.svc.rmt_storage=running`, `init.svc.rfs_access=running`, `/dev/smdcntl0` доступен, нет `oem_data`-ошибок.

   Перед сборкой убедиться, что в образе/дереве не остался `debug_autoreboot.rc` с дублирующими сервисами `rmt_storage`/`rfs_access`: init не допускает два сервиса с одним именем. Этот файл не воспроизводится сборкой и в актуальном дереве отсутствует. **[Ф/И]**

**Риск P0.0:** низкий по коду, но высокий по последствиям, если пропустить: без него тест RIL может упасть из-за сломанного модема, а не из-за SIM. **[И]**

### P0.1. Минимальный RIL для SIM

1. **Скопировать 6 библиотек 18.1** из `Repo\lineage-base\18.1-gps\union\vendor\lib\` в `Repo\vendor\yota\yotaphone2\proprietary\lib\`:
   - `libril-qc-qmi-1.so`
   - `libril-qcril-hook-oem.so`
   - `libqdp.so`
   - `liblqe.so`
   - `libtime_genoff.so`
   - `libsystem_health_mon.so`

2. В `vendor/yota/yotaphone2/Android.mk` добавить их в список `VENDOR_LIBS`.
   В `yotaphone2-vendor.mk` добавить их в `PRODUCT_PACKAGES`.

3. В `device/yota/yotaphone2/system.prop` (в блок `# Radio`) добавить:
   ```properties
   rild.libpath=/vendor/lib/libril-qc-qmi-1.so
   ```
   - **`rild.libargs` не обязателен.** В 18.1 QCRIL нет строк `-d`, `/dev/smd0`, `smd0`; bacon 18.1 не задаёт `rild.libargs`; QCRIL общается через QMI/qmuxd. Рекомендация предыдущих отчётов (`rild.libargs=-d /dev/smd0`) — наследие stock; если уже добавлено, оно, вероятно, инертно, но зависеть от `/dev/smd0` нельзя. **[Ф/И]**
   - **`libril-qc-radioconfig.so` не добавлять**: 18.1 QCRIL её не линкует. **[Ф]**
   - A11 `rild`, `libril.so`, `librilutils.so`, `rild.legacy.rc` **не менять**. Stock 6.0.1 `rild`/`libril.so` не подставлять. **[Ф]**

4. **Telephony feature XML** (желательно в ту же сборку):
   - источник A11: `frameworks/native/data/etc/android.hardware.telephony.gsm.xml`;
   - в `device.mk`:
     ```make
     PRODUCT_COPY_FILES += \
         frameworks/native/data/etc/android.hardware.telephony.gsm.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.telephony.gsm.xml
     ```
   - для YD201 достаточно GSM + базовой `android.hardware.telephony`; `cdma.xml` не добавлять без отдельной причины. **[И]**
   - Источник из stock (`stock/system/etc/permissions/...`) как эталон допустим, но правильнее взять A11-версию.

5. **Radio VINTF** — не через `PRODUCT_COPY_FILES` (сборка 18.1 это отвергает), а через `DEVICE_MANIFEST_FILE`, как уже сделано для GNSS:
   - создать `device/yota/yotaphone2/configs/manifest/android.hardware.radio@1.1-service.xml`:
     ```xml
     <?xml version="1.0" encoding="utf-8"?>
     <manifest version="1.0" type="device">
         <hal format="hidl">
             <name>android.hardware.radio</name>
             <transport>hwbinder</transport>
             <version>1.1</version>
             <interface>
                 <name>IRadio</name>
                 <instance>slot1</instance>
             </interface>
             <interface>
                 <name>ISap</name>
                 <instance>slot1</instance>
             </interface>
             <fqname>@1.1::IRadio/slot1</fqname>
             <fqname>@1.1::ISap/slot1</fqname>
         </hal>
         <hal format="hidl">
             <name>android.hardware.radio.deprecated</name>
             <transport>hwbinder</transport>
             <version>1.0</version>
             <interface>
                 <name>IOemHook</name>
                 <instance>slot1</instance>
             </interface>
             <fqname>@1.0::IOemHook/slot1</fqname>
         </hal>
     </manifest>
     ```
   - в `device.mk` добавить в `DEVICE_MANIFEST_FILE`;
   - `ISap` заявляется потому, что `libril-qc-qmi-1.so` экспортирует `RIL_SAP_Init`, а A11 `libril` регистрирует SAP; `IOemHook` — потому что `kOemHookEnabled` включён по умолчанию (если в сборке не задан `DISABLE_RILD_OEM_HOOK`). Для SIM ни SAP, ни OemHook не критичны; при проблемах VINTF эти два блока можно убрать/проверить по `lshal`. **[Ф/И]**
   - Само наличие radio VINTF-записи не обязательно для поиска HIDL-сервиса через hwservicemanager, но без неё продукт неполноценен (VINTF/CTS/UI-проверки). **[И]**

6. **Не добавлять** stock `libril-qc-radioconfig.so`, stock `rild`, stock `libril.so`, stock `librilutils.so`, stock `qti-telephony-common.jar`/`qcrilhook.jar`, stock IMS-библиотеки/демоны. **[Ф/И]**

### P0.2. Сборка и проверка

- Собрать продукт (`m` для `lineage_yotaphone2-userdebug`, затем проверить `systemimage`/`bootimage`).
- Убедиться в `out/target/product/yotaphone2/installed-files.txt`:
  - `/system/vendor/lib/libril-qc-qmi-1.so`, `libril-qcril-hook-oem.so`, `libqdp.so`, `liblqe.so`, `libtime_genoff.so`, `libsystem_health_mon.so`;
  - `/system/vendor/bin/hw/rild` (уже есть), `/system/vendor/etc/init/rild.legacy.rc` (уже есть);
  - `/system/vendor/etc/permissions/android.hardware.telephony.gsm.xml`;
  - `/system/vendor/etc/vintf/manifest.xml` содержит IRadio/ISap/IOemHook (если добавляли);
  - `/system/build.prop` содержит `rild.libpath=/vendor/lib/libril-qc-qmi-1.so`.
- Прошить system/boot (у YD201 нет отдельного vendor-раздела; non-Treble). **Устройство сейчас недоступно, шаги — на будущее.**
- После загрузки — тесты из §5.

### P1. Мобильные данные (после SIM)

1. **`librmnetctl.so` (18.1):**
   - источник: `Repo\lineage-base\18.1-gps\union\vendor\lib\librmnetctl.so` (18 908 B, SHA `85472c6a6abeda081f4bcc0027083facb1b09c8f041a82fb7255cdab9c35f885`);
   - в `vendor/yota/yotaphone2/proprietary/lib/`, в `VENDOR_LIBS` и `PRODUCT_PACKAGES`;
   - без него `netmgrd` падает на линкере, data не поднимется.

2. **`qmi_config.xml` (P1, не SIM):**
   - источник: `docs\yota-sim\extracted\stock\system\etc\data\qmi_config.xml` (14 047 B, SHA `21cc3c78a02b4f798f6b1b94a5c8b087ed76c66d6675c89a77a6befb98dc12c7`);
   - положить в `device/yota/yotaphone2/rootdir/etc/data/qmi_config.xml`;
   - в `device.mk`:
     ```make
     PRODUCT_COPY_FILES += \
         $(LOCAL_PATH)/rootdir/etc/data/qmi_config.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/data/qmi_config.xml
     ```
   - **именно `/system/etc/data/`**, не `/vendor/etc/data/`: `qmuxd` (и stock, и 18.1) жёстко открывает этот путь. Секции `msm8974` в файле нет; это восстановление паритета/устранение ошибки, а не доказанный обязательный элемент. **[Ф/И]**

3. **APN:**
   - A11-конфиг уже лежит в `/system/product/etc/apns-conf.xml`; MTS, MegaFon, Beeline, Tele2 покрыты.
   - Yota (250/11): A11 использует `yota.ru`; stock — `internet.yota` и MMS `mms.yota`. Если SIM — Yota и data не поднимется, сначала добавить/поправить APN вручную в Settings, затем (при необходимости) добавить stock-записи в APN-конфиг продукта. **[Ф/И]**
   - Не заменять весь A11 APN-файл старым stock-файлом.

4. **Netmgr:** `netmgrd` уже есть; `qmi_config.xml` и `librmnetctl` — его недостающие части. После SIM-регистрации проверять `dumpsys telephony.registry` (data state), `dumpsys connectivity`, `ip addr`/`rmnet*`. `ro.use_data_netmgrd=true` уже задан. **[Ф/И]**

### P2. После первых успешных SIM-тестов

- **SELinux enforcing.** Сейчас `androidboot.selinux=permissive`. Для enforcing:
  - `rild.libpath` не размечен в `property_contexts` (`ril.` не матчит `rild.`); нужно добавить контекст и `get_prop` для rild (или перейти на `vendor.rild.libpath`, что потребует `PRODUCT_COMPATIBLE_PROPERTY=true` и смены сервиса — не делать в P0). **[Ф/И]**
  - проверить AVC для `/dev/uio*`, `/dev/smdcntl*`, `/data/misc/radio`, `/dev/socket/qmux_radio`; в `device/qcom/sepolicy-legacy` уже есть `qmux_socket(rild)` и доступ rild к `radio_data_file` (`legacy-common/rild.te`), но это надо подтвердить на конкретной сборке.
  - `rild` не входит в группу `diag`; если QCRIL начнёт ругаться на `/dev/diag` — это диагностика, не блокер SIM. **[И]**
- **IMS/VoLTE/VoWiFi:** A11-стек IMS и stock QMI IMS не переносятся; для SIM, CS-звонков/CS-SMS обычно не нужны. Ожидать отсутствие VoLTE/Wi-Fi calling. **[И]**
- **Убрать ручные артефакты:** stock QMI-копии в `/system/lib` (если они ещё есть на устройстве), `debug_autoreboot.rc`, ручные push-и. Один согласованный 18.1-набор QMI. **[И]**
- **Опциональные stock-свойства** (не для первого теста): `persist.radio.apm_sim_not_pwdn=1`, `persist.radio.data_no_toggle=0`, `persist.radio.no_cons_man_roam=1`, `ro.ril.ext.ecclist=...`. `ril.subscription.types` в A11/QCRIL 18.1 не встречается; не добавлять «для галочки». **[Ф/И]**

---

## 5. Тесты на устройстве (после починки загрузки/ADB)

### 5.1. Транспорт/модем

```sh
getprop ro.boot.baseband
getprop init.svc.rmt_storage
getprop init.svc.rfs_access
getprop init.svc.qmuxd
getprop init.svc.netmgrd
getprop init.svc.ril-daemon
ps -A | grep -E 'rmt_storage|rfs_access|qmuxd|netmgrd|rild|loc_launcher'
ls -l /dev/smdcntl0 /dev/smd_cxm_qmi /dev/uio0 /dev/socket/qmux_radio
dmesg | grep -E 'SMSM|dog\.c|smd_pkt|subsys-restart|modem'
```

Ожидается: все сервисы `running`; `/dev/smdcntl0` существует и доступен `radio`; в dmesg нет `SMSM_RESET`/`dog.c`; `qmuxd` не пишет `Unable to open port id /dev/smdcntl0`.

### 5.2. RIL/QCRIL

```sh
getprop rild.libpath
logcat -b radio -d | grep -E 'RIL_Init|RILHIDL|registerService|Radio HAL version|RILJ|QCRIL|QMI|UIM'
lshal | grep -i 'android.hardware.radio'
ps -A | grep -E 'rild'
service list | grep -E 'phone|isms|iphonesubinfo|telephony.registry'
```

Ожидается:
- `rild.libpath = /vendor/lib/libril-qc-qmi-1.so`;
- в логе: `RIL_Init argc ...`, `RIL_Init rilInit completed`, `RIL_register completed`, `RILHIDL called registerService`, `registerService: starting android::hardware::radio::V1_1::IRadio slot1`; 
- `RILJ: Radio HAL version: 1.1`;
- `lshal` показывает `android.hardware.radio@1.1::IRadio/slot1` (и, при успешной регистрации, `ISap/slot1`; OemHook — опционально);
- `service list` показывает `phone`, `isms`, `iphonesubinfo`, `telephony.registry` (это framework, не `rild`).

Типовые ошибки:
- только `RIL_Init starting sleep loop`, без `RIL_Init argc`/`rilInit completed` → `rild.libpath` пуст/не задан;
- `dlopen failed: library "libqdp.so" not found` (или `liblqe`, `libtime_genoff`, `libsystem_health_mon`, `libril-qcril-hook-oem`) → не хватает 18.1-зависимости;
- `getRadioProxy: mRadioProxy for slot1 is disabled` → RILJ не увидел сервис при старте; проверить, что rild зарегистрировался, затем перезагрузить/перезапустить telephone-процесс; это не должно быть штатным поведением;
- `Could not find` + «Radio HAL version -1.-1» → сервис не зарегистрирован (текущее состояние до P0);
- `qmi_client_init returned failure(%d) for UIM` / `Could not register successfully with QMI UIM Service` → проблема QMI UIM (не транспорта вообще); смотреть qmuxd, `/dev/smdcntl0`, модем;
- `Unable to open /dev/uio%d` → права/отсутствие UIO для rmt/rfs;
- `librmnetctl.so not found` → P1 data, не SIM.

**Не считать `RIL_Init starting sleep loop` ошибкой:** это завершающая строка и успешного запуска тоже.

### 5.3. SIM/сеть

```sh
getprop gsm.sim.state
getprop gsm.sim.operator.alpha
getprop gsm.operator.alpha
getprop gsm.network.type
getprop gsm.version.baseband
dumpsys telephony.registry | grep -E 'mSimState|mServiceState|mSignalStrength|mDataConnectionState|mNetworkName'
```

Ожидается:
- с SIM без PIN: `gsm.sim.state=READY`;
- с PIN: `PIN_REQUIRED` до ввода, `READY` после;
- без SIM: `ABSENT`;
- `mSimState=READY`, `mServiceState` = `IN_SERVICE` (после регистрации), `mSignalStrength` заполнен;
- `gsm.operator.alpha`/`gsm.network.type` появляются после регистрации в сети.

Если `ABSENT` при вставленной SIM или `PIN_REQUIRED` не переходит в `READY` — проверять QMI UIM-логи QCRIL и модем, а не APN/приложения.

### 5.4. Данные (P1)

```sh
dumpsys telephony.registry | grep -iE 'data|datanetwork'
dumpsys connectivity | grep -E 'NetworkAgentInfo|VALIDATED'
ip addr show rmnet_data0
logcat -b radio -d | grep -iE 'setupDataCall|DataCall|netmgr|rmnet|qmi.*WDS'
```

Проверять после включения мобильных данных и при работающей SIM-регистрации; для этого нужны `librmnetctl` и живой `netmgrd`. APN — в Settings → Network & Internet → Mobile network → Access Point Names.

### 5.5. UI/приложения

- **Settings → About phone → SIM status** (и Network & Internet → Mobile network / SIM cards): статус SIM, оператор, тип сети, сигнал.
- **SIM PIN:** экран блокировки/запрос PIN, ввод, разблокировка.
- **Dialer/Phone:** набор номера/входящий вызов (CS); при отсутствии IMS — без VoLTE.
- **Messaging:** приём/отправка SMS (CS).
- **Contacts:** импорт/просмотр контактов SIM (ADN) — интерфейс AOSP Contacts может требовать явного импорта; это проверка app-level, а не RIL.
- **Stk:** SIM Toolkit (если SIM/оператор предоставляет).
- **APN:** список APN, автоматическое заполнение, при необходимости ручная правка Yota.
- **MMS:** только после данных/APN; не P0.

---

## 6. Риски, объём работ, чего делать нельзя

### 6.1. Риски

| Риск | Вероятность | Влияние | Комментарий |
|---|---|---|---|
| QCRIL 18.1 несовместим с конкретной прошивкой модема Yota | средняя | SIM/сеть не заработают | Базовые UIM/NAS/WMS обычно совместимы; проверяется только опытом |
| Сборка из текущего дерева теряет рабочий QMI-транспорт | **высокая, если пропустить P0.0** | модем снова падает до SIM | В дереве нет rmt/rfs/ueventd-правил |
| `rfs_access` с 18.1 QMI | низкая/средняя | модем/RFS | Не проверялся |
| RILJ стартует раньше регистрации IRadio и «залипает» disabled | низкая/средняя | нет RIL до перезагрузки | Штатный `rild` в `class main`; проверить логи |
| Нет ueventd-прав → `qmuxd`/`rfs_access` не открывают узлы | средняя | нет QMI/модема | Текущий продукт без правил; проверить текущий образ |
| APN для Yota отличается | средняя (только Yota SIM) | нет data/MMS | A11: `yota.ru`; stock: `internet.yota` |
| SELinux enforcing позже | средняя | отказ rild/qmuxd | Сейчас permissive; `rild.libpath` не размечен |
| Radio HAL 1.1 не даёт часть A11-фич | высокая | нет VoLTE/5G/eSIM-фич | Для SIM/CS-телефонии приемлемо |

### 6.2. Оценка

- **P0 (SIM):** при уже работающем вручную QMI-транспорте — примерно 0.5–1 день на правки/сборку/прошивку и первичную проверку; если надо ещё починить загрузку/ADB — отдельно.
- **P1 (data/APN):** 2–4 часа после SIM.
- **P2 (enforcing/IMS/приложения):** от 1 дня, не блокирует SIM.

### 6.3. Что НЕ делать

- Не прошивать модем/`NON-HLOS`/`modemst1/2`, не трогать `/persist` и `/firmware` до получения доказанной UIM-проблемы и бэкапа.
- Не подставлять stock 6.0.1 `rild`, `libril.so`, `librilutils.so`; stock `rild` не умеет HIDL.
- Не смешивать stock 6.0.1 QMI с 18.1 QCRIL (особенно `libqmiservices`, `libqmi_cci`, `libqmi_client_qmux`).
- Не добавлять `libril-qc-radioconfig.so` к 18.1 QCRIL.
- Не использовать 18.1 `rmt_storage` (ищет `oem_data`).
- Не тащить stock Android 6 `qti-telephony-common.jar`, `qcrilhook.jar`, `qcrilmsgtunnel`, IMS-библиотеки/демоны в A11.
- Не искать/не включать `/dev/mdm` (внешний MDM; на Yota его нет).
- Не создавать `qmi_fw.conf` «для галочки» (в stock его нет; он необязателен).
- Не класть `qmi_config.xml` в `/vendor/etc/data` — `qmuxd` читает `/system/etc/data`.
- Не завязывать RIL на `rild.libargs=-d /dev/smd0`; QMI-путь 18.1 его не требует.
- Не включать `persist.radio.multisim.config=dsds`/второй слот; Yota — один SIM, A11 rild один.
- Не заменять APN-файл A11 старым stock-файлом целиком.
- Не оставлять `debug_autoreboot.rc`, ручные push-и и stock QMI в `/system/lib` как «систему»; переносить в продукт.
- Не менять `telephony.lteOnCdmaDevice` и `ro.telephony.default_network` вслепую; сначала сохранить stock-значения и проверить.

---

## 7. Приложения: чек-лист поддержки SIM (после P0)

| Возможность | Что уже есть в A11-продукте | Что нужно/проверить |
|---|---|---|
| Phone/Dialer | `Dialer.apk`, `Telecom.apk`, `TeleService.apk`, `PhoneApp` (persistent) | feature XML `android.hardware.telephony`; CS-вызовы после RIL |
| SIM PIN | `TeleService`, `SystemUI` (экран PIN) | проверить `PIN_REQUIRED` → `READY`; ничего дополнительно ставить не нужно |
| Settings → SIM/сеть | `Settings.apk`, `TelephonyRegistry` | после RIL и feature XML: SIM status, сеть, сигнал |
| SMS | `messaging.apk`, `MmsService.apk`, `CellBroadcast`, framework SMS | CS-SMS; IMS SMS не ожидается |
| MMS | `MmsService`, APN | только после data/APN; проверить Yota APN |
| Контакты SIM | `Contacts.apk`, `ContactsProvider.apk`, `TelephonyProvider` | импорт/чтение ADN; UI AOSP может не показывать SIM-контакты автоматически |
| SIM Toolkit | `Stk.apk`, `SimAppDialog.apk` | проверить на SIM с STK |
| APN | `/system/product/etc/apns-conf.xml`; RU-операторы есть | при Yota SIM — APN `internet.yota`/MMS; ручная правка/дополнение |
| Мобильные данные | `netmgrd`, QMI data libs | `librmnetctl`, `qmi_config.xml`, netmgr-конфиги, APN |
| IMS/VoLTE | `ims-common.jar` есть, vendor IMS-стека нет | не P0; не ожидать VoLTE/Wi-Fi calling |
| Yota-специфика (второй экран, SMS-виджеты) | в A11 нет | не требуется для SIM; отдельная задача |

---

## 8. Что осталось выяснить

1. Реальное состояние текущего образа: `ls -l /dev/smdcntl0 /dev/uio0 /dev/socket/qmux_radio`; есть ли уже stock `rmt_storage`/`rfs_access` и правила `ueventd` вне дерева. **Без ADB проверить нельзя.**
2. Есть ли на устройстве оставшиеся stock QMI-копии в `/system/lib` и `debug_autoreboot.rc`; убрать после переноса в продукт.
3. После P0 — отвечает ли QMI UIM на Yota baseband; строки QCRIL `UIM`/`qmi_client`.
4. Совместимость 18.1 QCRIL с Yota-модемом: базовая SIM-регистрация, SMS, звонки; фирменные QMI-расширения Yota не проверяются.
5. Нужен ли `rfs_access` именно с 18.1 QMI CSI; если будет падать — отдельный разбор (не блокирует SIM, если `rmt_storage` держит модем).
6. `telephony.lteOnCdmaDevice=1`: оставить (stock) или проверить `0` при CDMA-ошибках.
7. Текущая проблема загрузки/отсутствия ADB — вне этой задачи; без неё тесты невозможны.

---

## 9. Артефакты

- `docs\yota-sim\REPORT.md` — этот отчёт.
- `docs\yota-sim\extracted\MANIFEST.md` — манифест 76 файлов (путь, размер, SHA-256, источник, путь на устройстве, назначение).
  - `extracted\stock\` — 65 файлов stock 6.0.1: RIL/QMI-библиотеки и демоны, init/ueventd/скрипты, `build.prop`, `qmi_config.xml`, `dsi_config.xml`, `netmgr_config.xml`, `apns-conf.xml`, permissions XML, `init.qcom.uicc.sh`, `init.qcom.modem_links.sh`, IMS-бинарники (эталон).
  - `extracted\from-18.1-gps\` — 11 файлов: 6 библиотек QCRIL + `librmnetctl.so`, `rild.legacy.rc`, `manifest.xml` bacon 18.1, оба `build.prop`.
- `docs\yota-sim\appendix\`:
  - `hash_compare.tsv` — сравнение stock 6.0.1 / 18.1-gps / текущего дерева / продукта по 27 файлам;
  - `stock_app_hashes.tsv` — размеры/хеши stock APK и framework-jar;
  - `product_inventory.txt` — что есть/чего нет в собранном продукте A11;
  - `stock_telephony_candidates.txt` — выборка telephony-файлов из stock `system.img`.
- `work\yota-sim\scripts\` — скрипты извлечения/проверки (read-only к Repo): `stock_inventory.sh`, `extract_stock_sim.sh`, `ril_deps.sh`, `strings_ril*.sh`, `hash_compare.sh`, `closure_18.sh`, `closure_netmgrd.sh`, `check_product.sh`, `make_manifest.py`, `stock_app_hashes.sh`.
- `work\yota-sim\out\` — сырые результаты: `deps.txt`, `strings_ril.txt`, `ril_props_18.txt`, `hash_compare.tsv`, `closure_qcril18.txt`, `product_inventory.txt`, `stock_listing.txt`, `stock_telephony_candidates.txt`.
- Ничего в `Repo`, `device`, `vendor`, `kernel-src`, `Yota2_LineageOS_18` не изменялось; устройство не затрагивалось.
