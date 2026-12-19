# MTP на YotaPhone 2 (YD201): статус и план

Дата: 2026-12-19. База: рабочая конфигурация `verified-20261219`
(ADB работает, см. `README.md`). Это **исследование/план**, MTP ещё не
включён и на устройстве не проверялся.

## Что уже есть

- **Ядро (DKernel #9, `dkgetrandom2`)**: legacy `f_mtp` и `mtp_function` в
  `android.c`; узел `/dev/mtp_usb` создаётся (`0660 root:mtp`). FunctionFS
  (`/dev/usb-ffs/mtp/ep0`) в этом ядре отсутствует (gadget choice
  `CONFIG_USB_G_ANDROID`).
- **MTP-сервер**: `MtpServer` (`frameworks/av/media/mtp/MtpServer.cpp`)
  выбирает транспорт сам:
  - если доступен `/dev/usb-ffs/mtp/ep0` — `MtpFfsHandle`;
  - иначе — **`MtpDevHandle`** (legacy `/dev/mtp_usb`).
  То есть legacy-путь в userspace сохранён.
- **`com.android.mtp`** (`/system/priv-app/MtpService/MtpService.apk`,
  `sharedUserId=android.media`, процесс `android.process.media`,
  `/system/lib/libmtp.so`): `MtpReceiver` стартует `MtpService` по
  `USB_STATE` broadcast (если включён `UsbManager.USB_FUNCTION_MTP`/PTP);
  `MtpService.startServer()` берёт `IUsbManager.getControlFd(FUNCTION_MTP)`;
  при `controlFd == null` передаёт `fd=null`, а `MtpServer` при отсутствии FFS
  всё равно выберет `MtpDevHandle`.
- **Windows ADB-драйвер** (`oem49.inf`) уже содержит `4EE2&MI_01`
  (`MTP+ADB`) и `4EE4&MI_02` (`PTP+ADB`), т.е. ADB-интерфейс для
  `mtp,adb` (legacy PID `0x4EE2`) известен.

## Чего сейчас нет (почему нельзя просто включить `mtp,adb`)

1. **Нет USB HAL и USB-сервиса.** В системе нет
   `android.hardware.usb@1.0::IUsb` (`/vendor/bin/hw`/`/system/bin/hw` пусты
   по USB; есть только `android.hardware.usb.gadget@1.0.so`).
   `UsbService` в `system_server` создаёт `UsbPortManager`, который требует
   `IUsb` HAL, поэтому `usb` binder не публикуется:
   `dumpsys usb` → `Can't find service: usb`; `svc usb setFunctions adb` →
   `NullPointerException: IUsbManager.setCurrentFunctions on null`.
   Соответственно недоступен `IUsbManager.getControlFd()`, нужный
   `MtpService`, и не приходит `USB_STATE` broadcast от `UsbDeviceManager`.
2. **В legacy `init.usb.rc` нет MTP/PTP-действий.** Есть только
   `none`, `adb`, `accessory*`, `audio_source*` (строки 28–104);
   `mtp`/`ptp`/`mtp,adb` определены только в `init.usb.configfs.rc`
   (`configfs=1`), а ядро legacy (`sys.usb.configfs=0`).
3. **`/dev/mtp_usb` — `0660 root:mtp`**, а `android.process.media`
   (`MtpService`) не факт что имеет группу `mtp`; вероятно, понадобится
   `chmod 0666 /dev/mtp_usb` (как для `/dev/android_adb`) до старта сервера.
4. **`/system/bin/mtpd` — это НЕ MTP**, а `external/mtpd` (VPN-демон
   L2TP/PPTP, `user vpn`, `/dev/socket/mtpd`). Не путать; MTP-демона в
   `/system/bin` нет — сервер живёт в `MtpService`/`libmtp`.

## План A (предпочтительный): legacy MTP без смены ядра

Цель: `mtp,adb` (PID `0x4EE2`) + `MtpService` на legacy `/dev/mtp_usb`,
ADB остаётся рабочим.

1. **USB HAL 1.0-basic.** В дереве есть готовый
   `hardware/lineage/interfaces/usb/1.0-basic` (IUsb 1.0: `queryPortStatus`,
   `setCallback`, `switchRole`). Собрать
   `android.hardware.usb@1.0-service.basic`, установить в
   `/vendor/bin/hw/`, его `.rc` в `/vendor/etc/init/` (сервис
   `vendor.usb-hal-1-0`), VINTF-фрагмент в `/vendor/etc/vintf/manifest/`.
   Это должно поднять `UsbService` (`dumpsys usb`, `svc usb`).
   Для сборок добавить модуль в `PRODUCT_PACKAGES`.
2. **Legacy MTP/PTP-действия в `init.usb.rc`** (или в нашем rc):
   - `mtp`: `idVendor 18d1`, `idProduct 4EE1`, `functions mtp`, `enable 1`;
   - `mtp,adb`: `idVendor 18d1`, `idProduct 4EE2`, `functions mtp,adb`,
     `enable 1`, `start adbd`;
   - аналогично `ptp` (`4EE3`) и `ptp,adb` (`4EE4`);
   - `setprop sys.usb.state ${sys.usb.config}`;
   - `chmod 0666 /dev/mtp_usb` до старта MTP-сервера.
3. **Проверка USB-сервиса, не ломая ADB.** После установки HAL и
   перезагрузки:
   - `dumpsys usb`, `svc usb setFunctions adb` (должны работать без NPE);
   - `adb devices`, `sys.boot_completed=1`, `CONFIGURED`;
   - `dumpsys usb`/`logcat` — не перехватил ли `UsbDeviceManager` ручной
     legacy-конфиг; при поломке — вернуть `verified-20261219` (system.img),
     данные не трогать.
4. **Включить MTP+ADB** (`svc usb setFunctions mtp,adb` или
   `persist.sys.usb.config=mtp,adb` + reboot), проверить:
   - в логе `MtpService`: `starting MTP server in MTP mode ...`,
     возможно `Couldn't get control FD!` (ожидаемо без FFS — тогда
     `MtpDevHandle`);
   - Windows: `MTP USB Device`/портативное устройство + `Android Composite ADB
     Interface` (для `4EE2&MI_01`);
   - `adb devices` по-прежнему видит устройство;
   - в Проводнике видна внутренняя память `/sdcard`, копирование файла
     работает.
5. **UX/выбор режима.** Либо `persist.sys.usb.config=mtp,adb` по умолчанию,
   либо переключение через `svc usb`/настройки; отдельно проверить
   `mtp` без adb и `ptp`; ADB-only оставить как fallback.

**Риски/неизвестные:** `UsbService`/`UsbDeviceManager` может начать
управлять USB и перебить ручную legacy-настройку ADB (лечится тестовым
watchdog/откатом); `MtpService` может не стартовать без `USB_STATE`
broadcast; права `/dev/mtp_usb`; неизвестно, примет ли Windows MTP для
`4EE2` без INF-записей (MTP-класс обычно подхватывается системным
драйвером). Всё проверяется на устройстве с TWRP-откатом.

## План B (если A не даст результата): FunctionFS/configfs

Правильный Android 11-путь: `UsbDeviceManager` открывает
`/dev/usb-ffs/mtp/ep0` (`nativeOpenControl`), `MtpServer` использует
`MtpFfsHandle`, нужен USB HAL 1.1 (`openControlFd`) и FunctionFS в ядре.
В DKernel сейчас `g_android` и FunctionFS взаимоисключающи; потребуется
патч ядра/конфигурации (или configfs + USB gadget HAL) и сборка HAL 1.1.
Это существенно больше, чем план A.

## Что делать дальше

1. Собрать/установить `android.hardware.usb@1.0-service.basic` и проверить
   `UsbService`/ADB (без MTP).
2. Добавить legacy MTP/PTP-действия и `chmod /dev/mtp_usb`.
3. Прогнать `mtp,adb` (4EE2), проверить Windows MTP + ADB, затем
   `mtp`/`ptp`.
4. Зафиксировать рабочую конфигурацию в `device/yota/yotaphone2/` и
   обновить `MTP.md`/рабочий журнал проекта; снапшот — `verified-20261219`
   как откат.
