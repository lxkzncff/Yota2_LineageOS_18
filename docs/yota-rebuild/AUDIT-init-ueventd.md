# Аудит порядка запуска драйверов и прав доступа (YotaPhone 2, LineageOS 18.1)

Дата: 2026-12-17
Образ: `Repo/lineage-base/flash/yota-system-rebuilt-initfix2.img` (собран из текущего `out/target/product/yotaphone2/system`).

## 1. Порядок инициализации

Проверено по текущему `init.qcom.rc`, `fstab.qcom`, `debug_autoreboot.rc`, `yota-early-perms.rc` и стоковым `init.qcom.rc`/`ueventd.qcom.rc`.

### Исправлено

1. **ADSP → sensors**
   - Было: `start sensors` в `on post-fs-data`, а `write /sys/kernel/boot_adsp/boot 1` — в `on early-boot`, то есть `sensors.qcom` стартовал **до** подъёма ADSP.
   - Стало: `write /sys/kernel/boot_adsp/boot 1`, затем `mkdir /persist/sensors`, `start sensors` в `on early-boot`.
   - `write` синхронный: после него ADSP уже ONLINE, что соответствует отчёту `docs/yota-bootorder`.

2. **Каталоги sensors**
   - В `yota-early-perms.sh` `exit 0` стоял **до** создания `/data/misc/sensors` и `/persist/sensors`, поэтому хвост скрипта никогда не выполнялся.
   - `exit 0` перенесён в конец; каталоги также создаются в init (`on post-fs-data` / `on early-boot`).

3. **RLIMIT_MEMLOCK**
   - В `on early-boot` добавлен стоковый `setrlimit 8 67108864 67108864`.

4. **/firmware**
   - В `fstab.qcom` `/firmware` (vfat) монтируется в `on fs` через `mount_all --early`, без `latemount`, то есть **до** `early-boot`. Порядок корректен.

5. **rmt_storage / rfs_access**
   - Запускаются в `early-boot`, до `qmuxd` (`main`), как требуется для QMI/modem.
   - `rfs_access` работает как `system`, `rmt_storage` — как `root`.

### Остаётся

- `boot_adsp`, `rmt_storage`, `rfs_access`, `sensors` и `audio-hal` пока запускаются из **реконструированного** `/vendor/etc/init/debug_autoreboot.rc`, а не из `init.qcom.rc`/device tree. Это bring-up overlay; для продукта их нужно перенести в `init.qcom.rc` и `vendor/yota/yotaphone2`.
- `/dev/memcg` отсутствует, потому что в ядре нет `CONFIG_MEMCG` (есть только `CGROUPS`, `CGROUP_FREEZER`, `CGROUP_CPUACCT`, `CGROUP_SCHED`, `CGROUP_BFQIO`). Ошибка `Failed to open /dev/memcg/apps` присутствует и в known-good логе — это не ошибка прав ueventd. Для task profiles нужен kernel с `CONFIG_MEMCG`.
- В текущем образе нет `qseecomd`, `adsprpcd`, `wcnss_service`, `mm-qcamera-daemon`, `time_daemon`; это отдельные будущие P0 (TEE/camera/Wi-Fi/time), на текущую загрузку UI не влияют.
- `qmi_config.xml` отсутствует; QMI/modem полноценно не настроен.

## 2. ueventd и права на device nodes

### Исправлено

- В `/system/etc/ueventd.rc` добавленные ранее KGSL/ION-дубли удалены; остался общий AOSP-набор.
- В `/vendor/ueventd.rc` перенесены стоковые QCOM-правила (Yota 6.0.1 `ueventd.qcom.rc`):
  - `kgsl`, `kgsl-3d0`, `kgsl-2d0`, `kgsl-2d1`;
  - `ion`;
  - `uio0..2`, `smdcntl0..7`, `smdcnt_rev0..8`, `smuxctl32`, `sdioctl0..8`, `hsicctl0..16`;
  - `adsprpc-smd`, `diag`, `smd*`, `mdm`, `rmnet_mux_ctrl`;
  - audio/msm, camera/video, qseecom/pft/jpeg/gemini, wcnss, nfc;
  - sensor sysfs attributes.
- `qcom_diag` в A11 отсутствует: `/dev/diag` переведён на группу `diag` (AID 2002).
- Отсутствующая в A11 группа `net_bt_stack` заменена на `bluetooth`.
- Итоговые режимы:
  - `/dev/kgsl*` — `0666 system:system` (2d0/2d1 — `root:root`);
  - `/dev/ion` — `0664 system:system`;
  - `/dev/uio0..2` — `0660 system:system`;
  - `/dev/smdcntl*` — `0640 radio:radio`;
  - `/dev/adsprpc-smd` — `0664 system:system`.
- `debug_autoreboot.rc` больше не выставляет `/dev/ion` в `0666`: fallback использует `0664` для ion и `0666` для kgsl-3d0.

## 3. Права/владельцы файлов overlay

Проверено по образу (`debugfs`), 53 присутствующих файла overlay:

- `mode` — **0 расхождений**;
- `uid/gid` — **0 расхождений**;
- отсутствуют 38 записей manifest: 29 файлов `donor-audio` (удалены намеренно для возврата к known-good-состоянию без audio) и 9 опциональных.

Ключевые файлы:

| Файл | Режим | Владелец |
|---|---|---|
| `/system/bin/adbd` | 0755 | 0:2000 |
| `/system/xbin/su` | 04750 | 0:2000 |
| `/system/bin/sensors.qcom` | 0755 | 0:2000 |
| `/system/bin/bootlog`, `/system/bin/epd-manager` | 0755 | 0:2000 |
| `/vendor/bin/rmt_storage`, `/vendor/bin/rfs_access` | 0755 | 0:2000 |
| `/vendor/bin/yota-early-perms.sh` | 0755 | 0:2000 |
| `/vendor/etc/init/*.rc` | 0644 | 0:0 |

## 4. SELinux (file_contexts)

Фактические метки в образе:

- корректно: `vndservicemanager` → `vndservicemanager_exec`; `rmt_storage` → `rmt_storage_exec`; `rfs_access` → `rfs_access_exec`; `adbd` → `adbd_exec`; `su` → `su_exec`; HAL audio/health/sensors — соответствующие `hal_*_default_exec`;
- `bootlog`, `epd-manager`, `sensors.qcom` → `system_file`;
- `yota-early-perms.sh` → `vendor_file`.

Загрузка идёт с `androidboot.selinux=permissive`, поэтому это не блокирует bring-up. Перед переходом на enforcing нужно добавить device-specific `file_contexts`/`.te` (в первую очередь для `sensors.qcom`, `bootlog`, `epd-manager`, `yota-early-perms`). Каталог `device/yota/yotaphone2/sepolicy` сейчас содержит только README.

## 5. Итог

Порядок ADSP/сенсоров, права каталогов сенсоров и неполные ueventd-правила были реальными дефектами; они исправлены в текущем `out` и пересобранном образе. Права и владельцы overlay-файлов корректны. Полностью «продуктовым» конфиг пока не является: активен debug-overlay, SELinux permissive и отсутствуют custom labels.

## 6. Анализ лога загрузки 25–150 с (initfix2)

Источник: `backup/debug/initfix2-boot/logcat_txt*.txt`, активный файл `logcat_txt.txt`.

- `boot_progress_start` — 03:02:47.906, значение uptime 15008 мс.
- `boot_progress_pms_ready` — 03:03:10.578, значение 37680 мс (37.7 с) → 65%.
- Далее `system_server` постоянно пишет `ServiceManager: Waiting for service 'media.audio_policy'`.
- В логе `vendor.audio-hal` (pid 317) завершается с `exit status 1`; его rc содержит `onrestart restart audioserver`, поэтому init убивает `audioserver`, а `audioserver.rc` снова запускает `vendor.audio-hal`. Получается цикл, `media.audio_policy` не регистрируется.
- `Watchdog: WAITED_HALF` (pid 530) → `init: Sending signal 9 to service 'surfaceflinger' (pid 515)` → `Command 'restart zygote'` → новый `boot_progress_start`.
- После этого экран гаснет (SurfaceFlinger перезапущен) и bootanimation стартует заново; `bootlog` при втором `boot_progress_start` ставит halt и замирает на 65%.
- В текущем образе `initfix2` audio-overlay был удалён, но его сервис/rc остался, поэтому цикл audio HAL сохранился. Для проверки 23:29 собран `yota-system-rebuilt-audiohalt-epd.img`, где rc `android.hardware.audio.service` временно удалён (audio пока отключён).

## 7. EPD-анимация

В реконструированном `debug_autoreboot.rc` отсутствовали:
- `service epdlog /system/bin/bootlog --epd-anim`;
- `start epdlog` в `on boot`;
- `stop epdlog` / `stop bootlog` на `sys.boot_completed=1`.

То есть EPD-анимация была потеряна не в `bootlog`, а в init-скрипте. В текущем образе сервис восстановлен (`user root`, `group graphics drmrpc`, `oneshot`), добавлены `stop epd-mirror`, `start epdlog`, а также остановка overlays на boot_completed.
