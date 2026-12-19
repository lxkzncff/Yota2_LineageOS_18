# prebuilts/ — локальные стоковые бинарники (в git не входят)

Публикационный репозиторий не содержит бинарных артефактов. Для сборки/работы
сенсоров сюда нужно положить стоковые файлы (извлекаются из стокового образа
Yota 6.0.1 / Lineage base, в git не добавляются):

- `libAKM8963.so` — AKM8963/AKMD, загружается `sensors.qcom` для магнитной
  калибровки (`/vendor/lib/libAKM8963.so`). `device.mk` подхватит файл, если он
  лежит здесь (условный `PRODUCT_COPY_FILES`).
- `irsc_config` — собирается из `usb-adb/irsc_config.c` скриптом
  `usb-adb/build_irsc_config.sh` (ARM static, raw syscalls); положить его в
  `usb-adb/irsc_config`. `usb-adb/Android.mk` и `device.mk` подхватывают его
  условно.

Без `irsc_config` `sensors.qcom` не получит QMI (см. `usb-adb/SENSORS.md`).
Готовый рабочий комплект с этими файлами — в 4PDA-сборке (`2026.12.19.2`).
