# Сенсоры YotaPhone 2 (YD201, msm8974) на LineageOS 18.1 / Android 11

**Дата:** 2026-12-17  
**Режим:** только исследование (read-only); устройство не трогалось, adb/fastboot не запускались, `lineage-18.1`, `Repo/device`, `Repo/vendor`, `Repo/kernel-src` не изменялись.  
**Цель:** понять, почему `SensorService` сообщает `No Sensors on the device`, и предложить минимальный путь хотя бы к рабочему акселерометру (ориентация для EPD/Power state machine).

---

## 0. Короткий ответ

1. **HIDL-обёртка и ABI ни при чём.** AOSP-сервис `android.hardware.sensors@1.0-service` (4848 Б) — штатный legacy-passthrough сервис Android 11 (`defaultPassthroughServiceImplementation<ISensors>(2)`). Он принимает stock Yota HAL: `android.hardware.sensors@1.0-impl.so` при загрузке проверяет `getHalDeviceVersion() >= SENSORS_DEVICE_API_VERSION_1_3` (`Sensors.cpp:98`, `CHECK_GE`), и сервис в логе успешно регистрируется. Если бы версия HAL была меньше 1.3, `CHECK_GE` убил бы сервис, а не выдал бы предупреждения. Предупреждений о несовместимой версии/игнорировании HAL в логе нет.
2. **`qti_sensors_hal: sensors_get_sensors_list: handle N is not registered!` выдаёт сам stock-HAL** (`sensors.msm8974.so`), а не `SensorService` и не HIDL-обёртка. Строки `qti_sensors_hal` и `sensors_get_sensors_list: handle %d is not registered!` есть только в бинарниках `sensors.msm8974.so` (и stock, и bacon), в обёртке/адаптере их нет. Это сообщение — **следствие** того, что HAL не смог инициализировать `sensor1`, а не причина.
3. **Непосредственная причина пустого списка сенсоров:** в 03:01:30.881 `libsensor1` в процессе HAL получил `connect() = ENOENT`; по строкам самой библиотеки `libsensor1` её Unix-сокет — `/dev/socket/sensor_ctl_socket`, и на момент 30.881 этого файла не было. Через 1 мс HAL пишет `qti_sensors_hal: sensor1 open failed!`, после чего всё равно регистрирует HIDL-интерфейс, но его внутренний реестр сенсоров пуст. Сокет создаёт демон `sensors.qcom` (это требуется подтвердить на устройстве).
4. **`sensors.qcom` запущен, но его SNS/QMI-инициализация не завершилась:** в логе `Unable to initialize service 256 with QCCI, timed out (10000 ms)`, `Unable to initialize service 0 with QCCI`, `SMGR not ready!`. В момент, когда демон создаёт QMI-клиент (03:01:24.629), ядро пишет `msm_ipc_router_send_control_msg: xprt_info not initialized`. То есть транспорт IPC Router к ADSP ещё/вообще не готов. Это происходит **до** HAL и не зависит от HAL/обёртки.
5. **`sensors.qcom` и `sensor_def_qcomdev.conf` одинаковы во всех трёх стеках** (stock Yota 6.0, текущее устройство, bacon 18.1). У bacon-стека отличаются только `sensors.msm8974.so` и `libsensor1/libsensor_reg`; HIDL-сервис, HIDL-адаптер, демон и конфиг — те же. **Замена HAL/библиотек на bacon не устранит отсутствие сокета и таймауты SNS.**
6. Наиболее вероятны два сценария, и они различаются одной проверкой на устройстве:
   - **H1 — гонка инициализации/поздняя готовность демона.** Демон стартует рано (03:01:21.985), HAL стартует через ~4,8 с (03:01:26.769), а SNS на ADSP отвечает с задержкой/после нескольких 10-секундных таймаутов. HAL делает `sensor1_open` один раз и не повторяет; даже если сокет появляется позже, HAL уже «мёртв» для сенсоров. В логе после 03:01:44.667 сообщений QCCI больше нет (лог продолжается до 09:02), что допускает успех третьей попытки — но это не доказано.
   - **H2 — SNS на ADSP не поднимается вообще** (нет транспорта/не загружен ADSP/несовместимые QMI-библиотеки). Тогда никакая перестановка HAL не поможет, нужен разбор ядра/ADSP/QMI.
7. **Ключевая проверка сейчас:** после полной загрузки посмотреть, существует ли `/dev/socket/sensor_ctl_socket`. Если да — перезапустить `vendor.sensors-hal-1-0` и проверить `dumpsys sensorservice`. Если нет — перезапустить демон `sensors` и посмотреть, появится ли сокет и пройдут ли QCCI-таймауты. Это отделяет H1 от H2.
8. **Важно для сборки:** текущий исходник `device/yota/yotaphone2` не содержит сенсорный стек: в `device.mk`/`vendor.mk` нет `android.hardware.sensors@1.0-service`, `...-impl`, `sensors.msm8974.so`, `libsensor1`, `libsensor_reg`, `sensors.qcom`; в `init.qcom.rc` нет сервисов сенсоров. Работающий на устройстве стек — ручной/из старого boot-образа. В текущем `out/.../boot.img` вообще нет `/init.qcom.rc` с сервисами `sensors`/`sensors_dump`, хотя загрузка устройства их исполняет. **Перед пересборкой нужно сохранить/вытащить работающий boot.img и его init-скрипты, иначе стек сенсоров исчезнет из загрузки.**
9. **SensorBox и перезагрузки:** до появления непустого списка сенсоров не запускать сторонние сенсорные тесты. Причина наблюдавшейся перезагрузки не доказана; в логах есть независимые падения modem (`dog.c`), а также падение `mediaswcodec`. Нужно собирать `logcat -b crash`, tombstones и `last_kmsg` сразу после события и отличать watchdog system_server от kernel panic.

---

## 1. Что проверено и на чём основаны выводы

Использованы только локальные файлы:

- `<workspace>\backup\debug\current-sensors\` — то, что сейчас на устройстве: stock Yota HAL, stock `libsensor1/reg`, HIDL-сервис, config.
- `<workspace>\backup\debug\stock-sensors\` — stock Yota 6.0: те же HAL/libs, `sensors.qcom`, config, stock-kernel.
- `<workspace>\backup\debug\sensors\` — bacon/18.1 HAL и libsensor1/reg, HIDL-сервис и impl, mock-HAL, `sensors.qcom` (идентичен stock), config, rc.
- `<workspace>\backup\debug\logcat.txt`, `logcat2.txt`, `logcat3.txt`, `sensors_qcom.strace`, `last_kmsg*.txt`, `twrp_dmesg.txt`, `sensors.txt`.
- `<workspace>\Repo\lineage-base\18.1-gps\` (bacon 18.1 vendor extract).
- Исходники Lineage 18.1 в WSL: `<lineage-18.1>` — `hardware/interfaces/sensors/1.0/default`, `device/yota/yotaphone2`, `vendor/yota/yotaphone2`, `kernel/yota/yotaphone2`, `out/target/product/yotaphone2/...`.
- Stock boot 6.0.1: `Repo/6.0.1-RU1.1.47/boot.img`; распакован в `work/yota-sensors/stock-boot601/` (для сравнения dt.img).

Бинарники разбирались `readelf`, `strings`, `objdump` (WSL), динамические символы и строки; логи и strace — построчно. Полные логи в extracted не дублируются, см. `extracted/MANIFEST.md`.

---

## 2. Стек и что именно происходит

### 2.1 Архитектура

```
SensorService (A11, system_server)
  └─ android.hardware.sensors@1.0::ISensors/default
       └─ /vendor/bin/hw/android.hardware.sensors@1.0-service  (AOSP, 4848 Б; в логе — vendor.sensors-hal-1-0)
            └─ passthrough HIDL → android.hardware.sensors@1.0-impl.so (AOSP, hw_get_module)
                 └─ sensors.msm8974.so (legacy sensors HAL, stock Yota 6.0, 194292 Б)
                      ├─ libsensor1.so (клиент Unix-сокета /dev/socket/sensor_ctl_socket)
                      └─ libsensor_reg.so (реестр SNS)
                           └─ сокет /dev/socket/sensor_ctl_socket
                                └─ /system/bin/sensors.qcom (демон, stock Yota 6.0, 407072 Б)
                                     ├─ libqmi_cci / libqmi_client_qmux / libqmi_* из /system/lib
                                     └─ IPC Router (AF_MSM_IPC; strace печатает как AF_IB)
                                          └─ SMD-транспорт IPCRTR к ADSP (SMD_APPS_QDSP)
                                               └─ SNS-сервисы на ADSP (SMGR = service 256, SAM = service 0)
```

Обратите внимание: `/dev/sensors` (CONFIG_SENSORS_ADSP) — это **не** QMI/SNS-транспорт. Драйвер `arch/arm/mach-msm/sensors_adsp.c` создаёт `/dev/sensors` и поддерживает только `DSPS_IOCTL_READ_SLOW_TIMER` (синхронизация таймера). Демон открывает `/dev/sensors` и вызывает ioctl — это штатно. Наличие `/dev/sensors` и `/dev/smd_sns_adsp`/`/dev/smd_sns_dsps` не означает, что ADSP SNS работает.

### 2.2 HIDL-обёртка и ABI: несовпадения нет

Бинарник сервиса:

- ELF32 ARM, 4848 Б, build-id `3276a66f7660136632c7f0085297a084`.
- `NEEDED`: `liblog`, `libcutils`, `libbase`, `libutils`, `libhidlbase`, `android.hardware.sensors@1.0.so`, `libc++`, `libc`, `libm`, `libdl`.
- В динамических символах: `android::hardware::registerPassthroughServiceImplementation` и `ISensors::descriptor`.
- Исходник `hardware/interfaces/sensors/1.0/default/service.cpp:26-32`:
  `return defaultPassthroughServiceImplementation<ISensors>(2);`.
  Это штатная AOSP-обёртка legacy HAL, не «bacon-специфичная» и не Yota-специфичная.
- `android.hardware.sensors@1.0-impl.so` (46132 Б, build-id `abbd543627e0cd53562ddcabb63c9f3e`, тот же файл в bacon 18.1) загружается passthrough-механизмом. Сервис в логе зарегистрировался (`Registered android.hardware.sensors@1.0::ISensors/default`), значит адаптер и legacy HAL были найдены и открыты.

Проверка версии в AOSP-адаптере (`hardware/interfaces/sensors/1.0/default/Sensors.cpp`):

- `Sensors::Sensors()`: `hw_get_module(SENSORS_HARDWARE_MODULE_ID, ...)` — строка 64; `sensors_open_1(...)` — строка 83.
- `CHECK_GE(getHalDeviceVersion(), SENSORS_DEVICE_API_VERSION_1_3)` — строка 98. `CHECK_GE` — фатальная проверка; при версии HAL ниже 1.3 процесс бы упал.
- `getSensorsList()`: `mSensorModule->get_sensors_list(...)` — строка 118; это прямой вызов legacy-функции HAL.
- В логе **нет** сообщений `SENSORS_DEVICE_API_VERSION_1_3 or newer is required...`, `Sensors belonging to this HAL will get ignored !` или предупреждений про 1.4/inject. Сервис жив и отвечает на `getSensorsList`. Следовательно:
  - stock HAL сообщает версию API ≥ 1.3 (скорее всего 1.3; 1.4 дал бы предупреждение о `inject_sensor_data`/`set_operation_mode`, чего нет);
  - **ABI-конфликта «старый HAL не поддерживается Android 11 SensorService» нет.** Слой HIDL 1.0 в Android 11 поддерживает legacy HAL и корректно его оборачивает.

Почему сервис не линкует impl? `Android.bp` явно собирает `android.hardware.sensors@1.0-impl` как отдельную shared-библиотеку; `service` линкует только интерфейс и загружает реализацию через passthrough HIDL. Это нормально.

### 2.3 Почему `get_sensors_list` видит handle'ы, но «не зарегистрированы»

`qti_sensors_hal: sensors_get_sensors_list: handle N is not registered!` — это строка **внутри stock Yota HAL**. В бинарнике `sensors.msm8974.so` (и stock 194292, и bacon 210756) есть:

- тег `qti_sensors_hal`;
- строка `sensors_get_sensors_list: handle %d is not registered!`;
- строка `SensorsContext::getSensor handle %d is NULL!`;
- символы `SensorsContext`, `Sensor`, `SAMSensor` и т.д.

В wrapper/impl этих строк нет. HAL перечисляет известные ему handle'ы (они берутся из конфигурации/реестра; в логе видны 0, 1, 2, 3, 8, 9, 10, 11, 15, 17, 18, 19, 20, 24, 25, 26, … 68), но соответствующие объекты `Sensor*` в его `SensorsContext` не созданы, потому что инициализация сенсоров через `sensor1`/`sensor_reg` не удалась. HAL возвращает SensorService пустой или неполный список; `dumpsys sensorservice` показывает `No Sensors on the device`.

Ключевое: это **не** SensorService отвергает handle'ы из-за несовместимости. SensorService вообще не знает про `handle N is not registered` — сообщение идёт из HAL. И это **не** ошибка «неизвестный handle в конфиге»: конфиг/реестр прочитан, handle'ы известны, но runtime-регистрация сенсоров не состоялась.

### 2.4 `sensor1`: сокет, которого не было

`libsensor1.so` (stock, 52772 Б) содержит строки:

- `/dev/socket/sensor_ctl_socket`;
- `/dev/socket/`;
- `connect failed. retrying in %d msec`;
- `Error in connect() errno=%d %s`;
- `Socket %s does not exist. Waiting on dir change instead`.

В логе:

```
03:01:30.881  513  513 E libsensor1: sensor1_open: Error in connect() errno=2 No such file or directory
03:01:30.882  513  513 E qti_sensors_hal: sensor1 open failed!
03:01:30.887  513  513 I HidlServiceManagement: Registered android.hardware.sensors@1.0::ISensors/default
```

То есть HAL в процессе 513 (это `android.hardware.sensors@1.0-service`) при старте делает `sensor1_open`; libsensor1 пытается подключиться к Unix-сокету `sensor_ctl_socket`; файла нет (`ENOENT`). HAL логирует неудачу, но продолжает работать и регистрирует HIDL-интерфейс. На момент `getSensorsList` (03:01:54) он уже «сломан» окончательно: в захваченной загрузке повторного `sensor1_open`/успешной инициализации нет.

Сокет должен создавать `sensors.qcom` (в его строках есть `/dev/socket/sensor_ctl_socket`, `sensor_ctl_socket`, `Incoming connection success!`). В strace демона (`sensors_qcom.strace`) открытия/создания `sensor_ctl_socket` нет; нет и `smd_sns_*`. Демон создаёт два AF_IB (AF_MSM_IPC) сокета для QMI и открывает `/dev/sensors`, читает `/persist/sns.reg` и `/etc/sensors/sensor_def_qcomdev.conf`. Дальше он застревает на QCCI-инициализации.

### 2.5 `sensors.qcom`: QCCI-таймауты и IPC Router к ADSP

В логе (текущая загрузка, `logcat.txt`):

```
03:01:21.985  init: starting service 'sensors'...
03:01:24.609  sensors.qcom: ... /dev/sensors ... ioctl ...
03:01:24.629  msm_ipc_router_send_control_msg: xprt_info not initialized
03:01:26.769  init: starting service 'vendor.sensors-hal-1-0'...
03:01:27.849  android.hardwar: ... /dev/sensors ...
03:01:34.639  Sensors : sns_smr_util.c(106):Unable to initialize service 256 with QCCI, timed out (10000 ms)
03:01:34.659  Sensors : sns_sam_mr.c(1016):Unable to initialize service 0 with QCCI
03:01:34.660  Sensors : sns_sam_mr.c(1111):Unable to acquire service handle 0
03:01:34.661  Sensors : sns_sam.c(4703):SMGR not ready!
03:01:44.667  Sensors : sns_smr_util.c(106):Unable to initialize service 256 with QCCI, timed out (10000 ms)
03:01:44.760  Sensors : sns_sam_mr.c(1016):Unable to initialize service 0 with QCCI
03:01:44.766  Sensors : sns_sam_mr.c(1111):Unable to acquire service handle 0
03:01:51.546  SensorService: nuSensorService starting...
03:01:54.561  qti_sensors_hal: sensors_get_sensors_list: handle N is not registered! (много)
```

- Service 256 — SNS SMGR (sensor manager), service 0 — SNS SAM. Таймаут 10000 мс означает, что QMI-клиент не получил ответа от сервисов SNS на ADSP.
- `xprt_info not initialized` в `msm_ipc_router_send_control_msg` (`ipc_router.c:1274-1277`) означает, что на момент отправки control-сообщения транспорт IPC Router к ADSP не был инициализирован. Демон использует AF_MSM_IPC (в strace — `AF_IB`) для QMI-клиента.
- После 03:01:44.667 в логе **нет** дальнейших сообщений `Sensors :`; лог продолжается (после установки RTC время прыгает с 01-01 03:02 на 12-15 08:59) и заканчивается около 09:02. Это может означать, что третья попытка QCCI в 03:01:54.7 оказалась успешной, либо что поток перестал ретраить. **Из лога это однозначно не следует.** См. проверку на устройстве.

Важно: демон стартует в 03:01:21.985, **раньше** загрузки модема (в логе `pil-q6v5-mss ... modem: loading` начинается в 03:01:22.58) и задолго до готовности Android. Это может объяснять ранние QCCI-таймауты, если SNS на ADSP становится доступен только позже.

### 2.6 Ядро, ADSP и IPC Router

- Текущий `.config` (`out/target/product/yotaphone2/obj/KERNEL_OBJ/.config`) содержит:
  `CONFIG_SENSORS_ADSP=y`, `CONFIG_MSM_SMD=y`, `CONFIG_MSM_SMD_PKT=y`, `CONFIG_MSM_IPC_ROUTER=y`, `CONFIG_MSM_IPC_ROUTER_SMD_XPRT=y`, `CONFIG_MSM_QMI_INTERFACE=y`, `CONFIG_MSM_ADSP_LOADER=y`, `CONFIG_MSM_PIL_LPASS_QDSP6V5=y`, `CONFIG_MSM_ADSPRPC=y`, `CONFIG_MSM_OCMEM=y`. Нужные опции есть.
- В `ipc_router_smd_xprt.c` (строка 82) транспорт `IPCRTR` для `SMD_APPS_QDSP` имеет имя `ipc_rtr_q6_ipcrtr`; probe (`msm_ipc_router_smd_xprt.c:432` и далее) открывает SMD-канал и вызывает `msm_ipc_load_subsystem(edge)` (строка 476).
- Platform-устройства для SMD-каналов регистрирует SMD-ядро (`smd.c:1819`/`1884`, `platform_device_register(&ch->pdev)`); драйвер `IPCRTR` матчит их по имени и edge. Для ADSP ожидается платформенное устройство `IPCRTR` с id `SMD_APPS_QDSP` (`=1`), в sysfs обычно `/sys/bus/platform/devices/IPCRTR.1`.
- В текущем логе нет сообщений о загрузке/выгрузке `lpass`/ADSP (есть только `pil-q6v5-lpass ... using secure boot` на старте); в stock 6.0.1 логе их тоже нет, поэтому по логу нельзя считать ADSP незагруженным. Нужна проверка sysfs/отладочных сообщений.
- OCMEM: в текущем ядре нет вызова `sns_ocmem_main` (в исходниках не найден); в текущем логе нет `sns_ocmem_init failed`. Ошибка `ocmem: Client sensors (id: 6) not allowed to use OCMEM` / `sns_ocmem_init failed -14` видна только в старых ядрах 2015 года и TWRP (`last_kmsg.txt`, `twrp_dmesg.txt`) — это **не** текущая причина. В `msm8974.dtsi` и в dt.img stock 6.0.1, и в текущем dt.img зона `sensors` в OCMEM не объявлена (только graphics/lp_audio/video), так что это не отличие текущей сборки от stock.
- Вывод: доказательств поломки именно конфигурации ядра нет; есть доказательство, что IPC Router к ADSP не готов в момент QMI-инициализации. Это может быть как гонка, так и постоянная проблема ADSP/SMD-транспорта.

---

## 3. Сравнение стеков: stock Yota 6.0 / текущее устройство / bacon 18.1

| Компонент | stock Yota 6.0 | текущее устройство | bacon / 18.1 |
|---|---|---|---|
| legacy HAL `sensors.msm8974.so` | 194292 Б, SHA `CA2DEB81…` | тот же stock (совпадает) | 210756 Б, SHA `6C94DA84…` |
| `libsensor1.so` | 52772 Б, `F409F7EF…` | тот же stock | 52760 Б, `A6F484C4…` |
| `libsensor_reg.so` | 22064 Б, `69840FDC…` | тот же stock | 22144 Б, `F93D015E…` |
| `sensors.qcom` | 407072 Б, `D7F796C3…` | тот же stock (на устройстве) | **тот же stock** `D7F796C3…` |
| `sensor_def_qcomdev.conf` | `446427E6…` | тот же stock | **тот же файл** `446427E6…` |
| AOSP HIDL service 1.0 | — | 4848 Б, `76D3680B…` | **тот же файл** |
| AOSP HIDL impl 1.0 | — | 46132 Б, `7966697E…` (см. примечание) | тот же AOSP-файл |
| Динамика | legacy HAL 1.3+, sensor1 → сокет → sensors.qcom → QMI → ADSP | то же | то же |

Примечание: `android.hardware.sensors@1.0-impl.so` в `current-sensors` не входит, но без него HIDL-сервис не смог бы обслужить `getSensorsList`; файл лежит в `backup/debug/sensors/` и в `18.1-gps`. На устройстве нужно подтвердить его наличие/хеш в `/vendor/lib/hw/`.

Выводы:

1. Единственные реальные отличия bacon-стека от текущего — legacy HAL и `libsensor1/libsensor_reg`. Всё остальное (демон, конфиг, HIDL-обёртка, адаптер) идентично.
2. Поскольку сокет `sensor_ctl_socket` отсутствует до HAL и проблема в QCCI/SNS, **замена на bacon HAL/libsensor1/reg не может исправить текущую ошибку**. Она может понадобиться позже, если после появления сокета stock HAL не зарегистрирует сенсоры.
3. Bacon 18.1 использует тот же stock `sensors.qcom`, значит сам по себе старый демон в Android 11 не является принципиально несовместимым; различия нужно искать в конкретной загрузке/ядре/ADSP/QMI-окружении.
4. Текущий device tree не собирает сенсорный стек (см. §6.4); на устройстве он появился из предыдущих ручных установок/старого boot-образа. Это надо зафиксировать в сборке, иначе тесты невоспроизводимы.

---

## 4. Факты, гипотезы, что исключено

### 4.1 Факты

- HIDL-сервис AOSP 1.0 запущен, принял stock HAL и зарегистрировался.
- HAL (stock Yota) вызвал `sensor1_open`, получил `ENOENT` на `connect` к сокету; в логе `sensor1 open failed!`.
- HAL при `getSensorsList` выдал предупреждения о handle'ах; `dumpsys` — `No Sensors on the device`, `devInitCheck: 0`.
- `sensors.qcom` запущен, но его QCCI-инициализация к SNS (SMGR 256, SAM 0) завершилась таймаутами; в момент QMI-коннекта в ядре `xprt_info not initialized`.
- Конфиг `sensor_def_qcomdev.conf` совпадает во всех стеках; демон его читает. `sensors.qcom` одинаков во всех стеках.
- В running boot сервисы `sensors` и `sensors_dump` стартуют из `/init.qcom.rc` (stock-подобный ramdisk), которого нет в исходниках текущего device tree; в текущем `out/boot.img` его тоже нет. Текущий `device.mk`/`vendor.mk` не включают сенсорные HAL/сервис/библиотеки/демон.

### 4.2 Гипотезы (по убыванию правдоподобия)

- **H1. Гонка инициализации / поздняя готовность демона.** Демон стартует слишком рано и/или SNS на ADSP отвечает слишком поздно; HAL делает единственную попытку `sensor1_open` и остаётся с пустым реестром. После 03:01:44.667 QCCI-ошибок нет; возможно, третья попытка (03:01:54.7) удалась. Проверяется наличием сокета после загрузки и перезапуском демона/HAL.
- **H2. Транспорт/ADSP SNS не поднимается вообще.** `xprt_info not initialized` не проходит, QCCI продолжает таймаутиться; сокет не появляется никогда. Причины: отсутствие/неинициализация IPC Router SMD xprt для QDSP, не загружен ADSP/SNS, несовместимые QMI-библиотеки. Требует ядерной отладки/сравнения со stock 6.0.1.
- **H3. Несовпадение QMI-библиотек.** Демон грузит QMI из `/system/lib`; если там лежат 18.1-версии вместо stock 6.0, QMI CCI может вести себя несовместимо. Нужно сверить SHA-256. Строковый состав stock/18.1 `libqmi_cci` близок, но бинарная совместимость не гарантирована.
- **H4. Поздняя/частичная инициализация HAL даже при рабочем сокете.** Если сокет есть, но stock HAL всё равно не регистрирует handle'ы, проверить API/реестр и при необходимости заменить HAL/libsensor1 на 18.1 (только после H1/H2).
- **H5. Перезапуск от SensorBox.** Не доказано; возможны watchdog system_server из-за зависшего HAL poll, либо совпадение с независимым падением modem (в `last_kmsg_sensors.txt` есть `modem subsystem failure reason: dog.c`).

### 4.3 Что исключено как первопричина

- Несовместимость HIDL wrapper/legacy HAL по ABI (см. §2.2). HAL ≥ API 1.3, сервис работает.
- «SensorService не принимает handle'ы»: предупреждения генерирует HAL, а не SensorService.
- Неправильный `sensor_def_qcomdev.conf`: файл идентичен stock, читается. Это не список сенсоров, а дефолты registry; ошибок чтения/парсинга нет.
- Неверный `sensor_reg` «сам по себе»: его инициализация зависит от `sensor1`, который не открыт.
- Отсутствие `/dev/sensors` (он есть), отсутствие нужных CONFIG-опций (они есть).
- OCMEM-ошибка старого ядра (2015/TWRP) как причина текущего состояния: в текущем ядре её нет; в stock 6.0.1 dt.img зона sensors также отсутствует.

---

## 5. Минимальный план исправления (по приоритету)

Ниже — от самых дешёвых и обратимых проверок к более инвазивным. Все команды выполняет lead на устройстве; здесь они не запускались.

### Шаг 0. Немедленная диагностика на устройстве (ничего не менять)

Сначала — просто посмотреть состояние после полной загрузки:

```sh
adb shell 'ls -l /dev/socket/sensor_ctl_socket /dev/sensors /dev/smd_sns_adsp /dev/smd_sns_dsps 2>&1'
adb shell 'stat /dev/socket/sensor_ctl_socket 2>&1'
adb shell 'ps -A -o PID,USER,NAME | grep -E "sensors.qcom|hardware.sensors"'
adb shell 'dumpsys sensorservice | head -60'
adb shell 'logcat -d -b all -v time | grep -E "Sensors :|qti_sensors_hal|sensor1|sensors.qcom|SensorService|msm_ipc_router|xprt"'
adb shell 'dmesg | grep -iE "adsp|lpass|sns|ipc_router|smd|xprt|ocmem"'
adb shell 'ls -l /sys/bus/platform/devices/IPCRTR* /sys/bus/platform/drivers/IPCRTR* 2>&1'
adb shell 'cat /proc/cmdline; uname -a'
adb shell 'ls -l /etc/sensors/sensor_def_qcomdev.conf /persist/sns.reg /persist/sensors 2>&1'
adb shell 'sha256sum /system/bin/sensors.qcom /system/lib/libsensor1.so /system/lib/libsensor_reg.so /system/lib/libqmi_cci.so /system/lib/libqmi_client_qmux.so /vendor/lib/hw/sensors.msm8974.so /vendor/lib/hw/android.hardware.sensors@1.0-impl.so /vendor/bin/hw/android.hardware.sensors@1.0-service 2>&1'
```

Ключевые вопросы:

1. **Есть ли сейчас `/dev/socket/sensor_ctl_socket`?** Его mtime покажет, когда демон стал готов. Если файл отсутствует спустя минуты после загрузки — H2/проблема демона. Если есть — H1: HAL просто стартовал раньше.
2. Совпадают ли `/system/lib/libqmi_*.so` со stock 6.0.1 (SHA из `docs/yota-modem/extracted/stock/system/vendor/lib/`) или это 18.1? Это проверка H3.
3. Есть ли platform-устройство `IPCRTR` для QDSP? В ADSP probe оно должно быть. Отсутствие — сильный довод в пользу H2 (транспорт IPC Router к ADSP не создан).
4. Какие init-сервисы реально в running boot: вытащить `/init.qcom.rc` и `/vendor/etc/init/hw/init.qcom.rc` (`adb pull` — только чтение), найти `sensors_dump`. Сохранить их.

#### Эксперимент, разделяющий H1 и H2

Если сокета нет:

```sh
# перезапуск только демона (root; проверить, что init позволяет)
adb shell 'setprop ctl.restart sensors'
# или, если сервис называется иначе:
adb shell 'stop sensors; start sensors'

# подождать 30-60 с и снова проверить
adb shell 'ls -l /dev/socket/sensor_ctl_socket; logcat -d -b all -v time | grep -E "Sensors :|sensor1" | tail -30'
```

- Если после перезапуска демона сокет появился (и в логе нет новых QCCI-таймаутов) — ADSP SNS в целом жив; проблема в том, что при загрузке демон стартует раньше готовности SNS. Тогда работает H1 и минимальный фикс — **упорядочить запуск: демон → сокет → HAL**, а не менять HAL.
- Если сокет не появился и QCCI снова таймаутится — H2. Дальше нужны ядро/ADSP (см. Шаг 3), замена HAL бесполезна.

Если сокет есть:

```sh
# перезапустить HIDL-сервис (он один раз делает sensor1_open)
adb shell 'setprop ctl.restart vendor.sensors-hal-1-0'
# подождать 2-5 с
adb shell 'dumpsys sensorservice | head -80; logcat -d -b all -v time | grep -E "qti_sensors_hal|sensor1|sensors-hal" | tail -40'
```

Если после рестарта HAL список сенсоров появился — подтверждена H1 и достаточность рестарта. Если SensorService всё ещё не видит сенсоров, проверить, не закешировал ли он пустой список (см. Шаг 1.3); возможно, потребуется перезапуск system_server/устройства уже с новым порядком init.

### Шаг 1. Если H1 подтверждена: минимальная правка — не давать HAL стартовать до готовности сокета

Цель: к моменту `sensors_open_1`/`getSensorsList` файл `/dev/socket/sensor_ctl_socket` уже существует. HAL должен запускаться после демона; сейчас `vendor.sensors-hal-1-0` имеет `class hal` и стартует через ~4,8 с после демона, а демон в это время ещё в QCCI-таймаутах.

Варианты (от простого к правильному):

1. **Разовый тест без пересборки:** после загрузки вручную подождать сокет и перезапустить HAL (Шаг 0). Это проверяет, что дело именно в порядке.
2. **Init-скрипт «дождаться сокет → перезапустить HAL».** Пример сервиса для `/vendor/etc/init/` (device tree `rootdir/etc/` + `PRODUCT_COPY_FILES`), запускаемого на `boot`/`late_start`:
   ```sh
   service sensors_wait_hal /system/bin/sh -c 'i=0; while [ ! -S /dev/socket/sensor_ctl_socket ] && [ $i -lt 120 ]; do sleep 1; i=$((i+1)); done; [ -S /dev/socket/sensor_ctl_socket ] && setprop ctl.restart vendor.sensors-hal-1-0'
       class late_start
       user root
       group root
       disabled
   ```
   и триггер, например:
   ```
   on property:sys.boot_completed=1
       start sensors_wait_hal
   ```
   Осторожно: `sys.boot_completed` — поздно; лучше `on early-boot`/`on boot`, но надо тестировать. `setprop ctl.restart` требует SELinux-разрешения; сейчас permissive, но при переходе в enforcing понадобится `set_prop` для `ctl.*`/`vendor.*` (или писать в init через `restart` в trigger). Для воспроизводимости лучше запускать waiter на `on boot` и не зависеть от `boot_completed`.
3. **Правильнее — гарантировать готовность до SystemServer.** Если сокет появляется только к 54–55 с, а `SensorService` стартует в 51.5 с, рестарт HAL после 51.5 может не обновить уже закешированный список. В этом случае:
   - ускорить готовность демона (начать `sensors` ещё раньше? Проверить, когда SNS реально готов; возможно, наоборот, демон стоит стартовать позже, когда ADSP уже поднят, чтобы не тратить 10-секундные таймауты);
   - либо заставить HIDL-слой/адаптер повторять `sensors_open_1`/`getSensorsList` при ошибке (это уже изменение AOSP-кода `Sensors.cpp`: в конструкторе сейчас одна попытка; можно добавить ленивую повторную инициализацию при `getSensorsList`/`activate` или перезапуск сервиса до готовности);
   - либо для задачи EPD/Power обойти SensorService/HAL и написать свой небольшой native-клиент `sensor1`, который подключается к сокету после его появления (см. Шаг 5). Это не «минимальный фикс Android-стека», но может быть практичнее для ориентации.
4. **Убрать зависимость от `sensors_dump`.** Найти его init-определение и решить, нужен ли он; в текущем исходнике его нет. Он стартует в 03:01:27.259 и не должен мешать, но нестандартный сервис лучше убрать из боевого boot.
5. **VINTF и SELinux.** После стабилизации:
   - добавить в device manifest фрагмент `android.hardware.sensors` версии 1.0, `ISensors/default`, transport `hwbinder` (сейчас в логе `Cannot find entry ... in either framework or device manifest`);
   - добавить file_contexts/domain для `/vendor/bin/hw/android.hardware.sensors@1.0-service` (сейчас init пишет: labeled `system_file` и нет перехода из `init`; сервис работает в `init` domain). Это не причина No Sensors (permissive), но нужно для корректной сборки.

### Шаг 2. Если H1 подтверждена, но рестарт HAL не помогает

- Проверить, не кеширует ли `SensorService` пустой список: после рестарта HAL посмотреть `dumpsys sensorservice`; перезапустить system_server/устройство с init-ожиданием; проверить `getSensorsList` напрямую (например, через tiny HIDL-клиент или через `dumpsys` после рестарта sensorservice). На Android 11 `SensorService` получает список при инициализации; HAL-рестарт может не вызывать перечитывание.
- Если SensorService не перечитывает, единственный надёжный путь без правки platform — обеспечить, чтобы HAL был готов **до** старта `SensorService`. Это может потребовать:
  - задержать старт `system_server`/`class main` до появления сокета (радикально, но возможно через init trigger; нужно оценить побочные эффекты);
  - либо ускорить демон/ADSP (Шаг 3), чтобы сокет был готов раньше 51.5 с;
  - либо изменить HAL/адаптер, чтобы он ждал сокет/повторял инициализацию (патч `Sensors.cpp` или собственный HIDL-сервис).
- Для EPD/Power state machine, если критична только ориентация и ждать SensorService не хочется, см. Шаг 5.

### Шаг 3. Если сокета нет / QCCI не проходит (H2/H3): чинить ADSP/SNS, а не HAL

1. **Проверить QMI-библиотеки.** В `sensors_qcom.strace` демон грузит `/system/lib/libqmi_*`. Сравнить SHA-256 с stock 6.0.1 (`docs/yota-modem/extracted/stock/system/vendor/lib/libqmi*.so`) и с 18.1 (`Repo/lineage-base/18.1-gps/system/vendor/lib/`). При необходимости временно вернуть stock-версии в `/system/lib` (сохранив текущие) и перезапустить `sensors`.
2. **Проверить транспорт IPC Router к ADSP.** На устройстве:
   - `ls -l /sys/bus/platform/devices/IPCRTR* /sys/bus/platform/drivers/IPCRTR*`;
   - `ls -l /sys/bus/platform/devices/*lpass* /sys/bus/platform/devices/*adsp*`;
   - `cat /sys/bus/platform/devices/IPCRTR.1/modalias` (если есть);
   - `dmesg | grep -iE 'ipc_router|IPCRTR|xprt|smd|adsp|lpass|sns'`;
   - при root: `grep -E 'msm_ipc_router_smd_remote_probe|sensors_adsp' /proc/kallsyms` (убедиться, что код собран/линкуется).
   Если `IPCRTR.1` нет — проверить, приходит ли SMD-канал ADSP; сравнить с stock 6.0.1 (загрузить stock boot и посмотреть тот же sysfs/лог).
3. **Сравнить с рабочим stock 6.0.1.** Это самый сильный тест: загрузить stock `boot.img` (или временно откатиться на stock), убедиться, что сенсоры работают, и снять:
   - момент появления `/dev/socket/sensor_ctl_socket` относительно старта `sensors`;
   - `dmesg`/лог stock (QCCI успешен? загружается ли ADSP?);
   - `/sys/bus/platform/devices/IPCRTR*`;
   - версии QMI libs и sensor daemon (они те же).
   Разница укажет, что именно потеряно в A11-ядре/DT/загрузке.
4. **Проверить ADSP/SNS.** В текущем логе нет сообщений о загрузке `lpass`. Проверить статус подсистемы/прошивки (sysfs, `dmesg`, `subsystem_restart`), наличие файлов прошивки в `/firmware/image`/`/vendor/firmware`. Сравнить текущий DTB с stock 6.0.1 (msm-id, узлы `qcom,smd-adsp`, `qcom,pil-string = "adsp"`, `qcom,msm-adsp-sensors`); текущий dt.img (5836800 Б) не побайтово равен stock (5844992 Б). Это следующий уровень после проверки сокета.
5. **Не менять `sensor_def_qcomdev.conf` и не удалять `/persist/sns.reg`** без резервной копии: конфиг идентичен stock, реестр читается/пишется. Если экспериментировать — сохранить `/persist/sns.reg` и `/persist/sensors` на хост.
6. **Не заменять HAL на bacon до этой стадии.** Демон/конфиг те же; без сокета/ADSP замена HAL даст те же `sensor1 open failed!`/handle warnings.

### Шаг 4. Если сокет есть, но stock HAL не регистрирует сенсоры

Только здесь имеет смысл пробовать bacon-набор:

- `sensors.msm8974.so` (210756 Б) + `libsensor1.so` (52760 Б) + `libsensor_reg.so` (22144 Б) из `extracted/bacon-18.1/`; HIDL-сервис и AOSP-адаптер оставить (они те же).
- Демон `sensors.qcom` и конфиг оставить stock (они те же).
- Проверить, не появились ли ошибки `sensors_get_sensors_list: handle ...` или отсутствие нужных сенсоров (bacon-конфиг/набор датчиков может отличаться от Yota; акселерометр обычно поддерживается, но это не гарантия).
- Если и bacon-HAL не видит сенсоры — проблема точно выше HAL (реестр/SNS/ADSP).

### Шаг 5. Запасной вариант для задачи EPD/Power (ориентация)

Если SensorService-путь не удаётся быстро починить, но демон `sensors.qcom` и SNS в принципе работают, можно:

- реализовать отдельный native-клиент `libsensor1` (или использовать libsensor1 напрямую), который после появления `/dev/socket/sensor_ctl_socket` открывает SNS-сенсор акселерометра через sensor1 и передаёт ориентацию в EPD/Power-демон по локальному сокету/Binder. Это обходит HIDL-обёртку и SensorService, но требует реализации протокола sensor1/SNS (можно подсмотреть в stock HAL и `sensors.qcom`).
- либо, если удастся найти/включить прямой kernel-драйвер акселерометра (I2C/IIO), написать минимальный HAL, отдающий данные из него. В текущей загрузке отдельного input-устройства акселерометра нет (`input-devices.txt`: только тачскрины, gestures, qpnp_pon, gpio-keys), поэтому просто взять данные из input не получится.

Этот вариант — не «минимальный фикс Android-стека», а инженерный обход для конкретной задачи; решение зависит от того, насколько критично время.

---

## 6. Про сборку и воспроизводимость (важно до следующей пересборки)

Установленный на устройстве стек сейчас **не соответствует** текущему исходному дереву:

- `device/yota/yotaphone2/device.mk` содержит только GNSS, графику, EPD, fstab, GPS; `PRODUCT_PACKAGES` не включают `android.hardware.sensors@1.0-service`, `android.hardware.sensors@1.0-impl`, сенсорные prebuilts.
- `vendor/yota/yotaphone2/yotaphone2-vendor.mk`/`Android.mk` включают QMI/GNSS/Adreno blobs, но **не** `sensors.msm8974.so`, `libsensor1`, `libsensor_reg`, `sensors.qcom`, `sensor_def_qcomdev.conf`.
- `device/yota/yotaphone2/rootdir/etc/init.qcom.rc` (51 строка) не содержит сервисов `sensors`/`sensors_dump`.
- В логе загрузки сервисы `sensors` и `sensors_dump` стартуют; при этом исполняются `/init.qcom.rc` и `/vendor/etc/init/hw/init.qcom.rc`. В текущем `out/target/product/yotaphone2/boot.img` ramdisk вообще не содержит `init.qcom.rc` (только `init`, `fstab.qcom` и пустые каталоги); в `out/.../root` файлов `init.qcom.rc`/`init.qcom.sh` нет.
- Вывод: устройство загружено с другим (старым/сохранённым) boot-образом, не тем, что лежит сейчас в `out`. Либо `out` устарел/пересобран после прошивки. **Перед экспериментом с пересборкой нужно вытащить и сохранить текущий boot.img/ramdisk** (и как минимум `/init.qcom.rc`, `/init.qcom.sh`, `/vendor/etc/init/hw/init.qcom.rc`), иначе после пересборки сервис `sensors` и сенсорный стек просто перестанут запускаться.
- Текущие init-скрипты запускают `sensors` и `sensors_dump`; определение `sensors_dump` отсутствует в stock ramdisk и в текущем исходнике — надо найти, откуда оно (возможно, из более раннего эксперимента). `sensors_dump` — нестандартный сервис; убедиться, что он не конфликтует с основным демоном.

Для переноса стека в сборку (после того как баг будет понят и исправлен) понадобится:

- добавить в `device.mk`/`vendor.mk` установку `android.hardware.sensors@1.0-service` (AOSP модуль; уже собирается в out как `/vendor/bin/hw/...`), `android.hardware.sensors@1.0-impl` (AOSP, `/vendor/lib/hw/`), и prebuilts `sensors.msm8974.so`, `libsensor1.so`, `libsensor_reg.so`, `sensors.qcom`, `sensor_def_qcomdev.conf`;
- сохранить расположение, при котором демон находит свои QMI-библиотеки. Сейчас `sensors.qcom` установлен в `/system/bin` и грузит stock QMI из `/system/lib` (см. strace). Если переносить демон в `/vendor/bin`, он начнёт грузить QMI из `/vendor/lib` (там лежат 18.1-библиотеки из vendor.mk) — это отдельная совместимостная задача. **Минимальный путь — сохранить текущую раскладку (демон+stock QMI в /system, HAL/libs в /vendor или /system так, как сейчас работает) и не смешивать QMI-версии.**
- определить сервис `sensors` и его триггер в init (stock 6.0.1 использует `service sensors /system/bin/sensors.qcom`, `class late_start`, `disabled`, запуск из `init.qcom.sh` `start_sensors()` после проверки `/dev/sensors`; при переносе в A11 надёжнее явный trigger/ожидание сокета).
- после стабилизации — VINTF-фрагмент и SELinux-метка для HIDL-сервиса.

---

## 7. SensorBox и перезагрузки: как не провоцировать

- Пока `dumpsys sensorservice` показывает `No Sensors`/пустой список, **не запускать SensorBox и другие сенсорные тесты**. Любое приложение, вызывающее `activate/flush/batch/poll` по handle'ам, которые HAL не зарегистрировал, может привести к падению/зависанию HAL. AOSP-адаптер в `poll()` при повторном входе делает `exit(-1)` (защита от deadlock), а зависший `poll` может подвесить SensorService/system_server и вызвать watchdog-перезагрузку. Это гипотеза для наблюдавшегося рестарта, но риск реальный.
- Для проверки использовать только:
  - `adb shell dumpsys sensorservice`;
  - `adb shell dumpsys -l | grep -i sensor`;
  - прямое наблюдение за `logcat`, `dmesg`, сокетом, процессом;
  - при необходимости — минимальный собственный клиент, который сначала проверяет непустой список и не вызывает `flush`/`batch`/`inject` до появления сенсоров.
- Если нужен именно тест с приложением, сначала убедиться, что `dumpsys` показывает акселерометр; включать один сенсор за раз; держать `adb logcat -b all -v time > host.log` и `adb shell dmesg -w` (или снимать после события).
- Для разбора перезагрузки собрать:
  ```sh
  adb shell 'logcat -b crash -d -v time > /data/local/tmp/crash.log'
  adb shell 'ls -l /data/tombstones/; ls -l /data/system/dropbox/'
  adb shell 'dmesg | tail -300'
  adb shell 'cat /proc/last_kmsg 2>/dev/null | tail -300'
  ```
  (на этом ядре `last_kmsg` может быть доступен; в TWRP — `dmesg`).
  Отличить:
  - kernel panic/reboot — `last_kmsg`/`dmesg` с panic/oops;
  - system_server watchdog — `logcat` с `Watchdog: *** WATCHDOG KILLING SYSTEM PROCESS` и stack SensorService;
  - независимый сбой modem — в `last_kmsg_sensors.txt` уже есть `modem subsystem failure reason: dog.c:1486/1496`; это может быть причиной ребута, не связанной с сенсорами;
  - падение `mediaswcodec` (SIGABRT в логах) — тоже отдельная проблема.
- Не удалять/не переписывать `/persist/sns.reg` и `/persist/sensors` без бэкапа. `sensors.qcom` их читает/пишет; реестр не является причиной таймаутов QCCI.

---

## 8. Что собрать на следующей загрузке (TWRP и/или A11)

### В TWRP (read-only, до запуска Android)

- `uname -a; cat /proc/version; cat /proc/cmdline`
- `dmesg` целиком (или хотя бы `dmesg | grep -iE 'adsp|lpass|sns|smd|xprt|ipc_router|pil|ocmem'`).
- Список `/dev`: `sensors`, `smd_sns_adsp`, `smd_sns_dsps`, `adsprpc-smd`, qmux-сокеты; список `/dev/socket` (там в TWRP Android-сокетов может не быть, но нужно зафиксировать).
- sysfs: `ls -l /sys/bus/platform/devices/IPCRTR* /sys/bus/platform/drivers/IPCRTR* /sys/bus/platform/devices/*lpass* /sys/bus/platform/devices/*adsp*`; если доступен debugfs — `ls /sys/kernel/debug`.
- `/sys/class/ssc`, `/sys/class/sensors`, `/sys/class/misc` (если есть).
- Файлы прошивки: `ls -l /firmware/image /vendor/firmware 2>&1 | head -50`.
- Смонтировать system/vendor (read-only) и сохранить:
  - `/init.qcom.rc`, `/init.qcom.sh`, `/vendor/etc/init/hw/init.qcom.rc`, `/vendor/etc/init/android.hardware.sensors@1.0-service.rc`;
  - `/system/etc/sensors/sensor_def_qcomdev.conf`, `/persist/sns.reg`, `/persist/sensors/` (список/права);
  - SHA-256: `sensors.qcom`, `sensors.msm8974.so`, `libsensor1.so`, `libsensor_reg.so`, `libqmi*`, HIDL service/impl.
- `cat /proc/last_kmsg` (если есть) — если перезагрузка была kernel-level.

### В загруженном A11 (после полной загрузки)

- `ls -l /dev/socket/sensor_ctl_socket` + `stat` (mtime!).
- `logcat -b all -d -v time > /data/local/tmp/sensors_after_boot.log` (не обрезать; особенно строки `Sensors :`, `qti_sensors_hal`, `sensor1`, `msm_ipc_router`, `SensorService`).
- `dmesg | grep -iE 'adsp|lpass|sns|smd|ipc_router|xprt|ocmem|pil'`.
- `ls -l /sys/bus/platform/devices/IPCRTR*` и `/sys/bus/platform/drivers/IPCRTR*`.
- `ps -A -o PID,USER,NAME,ARGS | grep -E 'sensors|sensors.qcom'`; `/proc/<pid>/maps` для HAL и демона (какие именно библиотеки загружены: `/vendor` или `/system`).
- `getprop | grep -iE 'sensor|qti|qmi|adsp|sns'` (в этом ROM могут быть полезные свойства).
- Результат эксперимента Шага 0 (перезапуск демона/HAL) с точными временами и логами.
- `dumpsys sensorservice` до и после.
- Если сработал ребут — crash-логи/tombstones/last_kmsg, как в §7.

---

## 9. Ограничения и открытые вопросы

- У меня не было доступа к устройству: наличие/отсутствие `/dev/socket/sensor_ctl_socket` после загрузки, состояние `/sys/bus/platform/devices/IPCRTR*`, версии QMI в `/system/lib` и реальный init-скрипт running boot не проверены. Это главные недостающие данные.
- Не доказано, что демон `sensors.qcom` в принципе создаёт `sensor_ctl_socket` только после успешного QCCI. Это вытекает из отсутствия сокета при таймаутах, но требует подтверждения на устройстве/в исходниках демона.
- Не доказано, что после 03:01:44 QCCI-таймауты прекратились из-за успеха, а не из-за прекращения ретраев. Лог обрывается/меняет время; отсутствие сообщений — не доказательство успеха.
- Точная причина `xprt_info not initialized` (отсутствие platform-устройства IPCRTR, поздний probe, ADSP не загружен, несовместимый QMI) не установлена.
- Не проверялась совместимость stock `sensors.qcom` с QMI-библиотеками 18.1 в `/system/lib`; в strace лишь видно, что он грузит их из `/system/lib`. SHA-256 этих файлов на устройстве — обязательный следующий шаг.
- Не проверялось, перечитывает ли `SensorService` список сенсоров после рестарта HIDL-сервиса. От этого зависит, достаточно ли init-ожидания или потребуется правка HAL/SensorService.
- Bacon HAL/libsensor1/reg — из msm8974 vendor extract. Их пригодность для сенсоров Yota не проверялась; акселерометр, скорее всего, поддерживается, но полный набор сенсоров/калибровки может отличаться.
- Наблюдавшаяся перезагрузка после SensorBox не атрибутирована; в логах есть независимые причины (modem, mediaswcodec).

---

## 10. Приложение: извлечённые файлы

См. `extracted/MANIFEST.md` и `extracted/kernel-reference/KERNEL-SENSOR-NOTES.md`.

Кратко:

- `extracted/stock-yota-6.0/` — stock HAL, `libsensor1.so`, `libsensor_reg.so`, `sensors.qcom`, `sensor_def_qcomdev.conf` (совпадают с тем, что на устройстве).
- `extracted/bacon-18.1/` — bacon HAL и libsensor1/reg, mock-HAL.
- `extracted/a11-hidl/` — HIDL service 1.0, его rc, AOSP impl.
- `extracted/aosp-source/` — исходники AOSP-адаптера (`Sensors.cpp`, `service.cpp`, `Android.bp`, `convert.cpp`), по которым проверялись версии/поведение.
- `extracted/kernel-reference/` — `sensors_adsp.c`, `ipc_router_smd_xprt.c`, пояснения.
- `extracted/evidence/` — выдержки из logcat/strace/kernel/config/init.

**Не извлекались:** полные логи, полные исходники, образы, QMI-библиотеки (пути указаны в манифесте). Ничего из этого не прошивать без проверки отчёта.
