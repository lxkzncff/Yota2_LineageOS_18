# Патчи

- `kernel-yota.patch` — GPL-2.0-only (см. [LICENSES/GPL-2.0-only.txt](../../LICENSES/GPL-2.0-only.txt)).
  Применяется к исходникам Linux 3.4 из
  <https://github.com/domnescu/android_kernel_yotaphone2>, ветка
  `Marshmallow_09/08/2017`, коммит
  `9398c289398271234957ea91a5774fcfc56ce4b1`. Содержит backport `O_TMPFILE` и
  исправление `timeconst.pl` для Perl >= 5.22.
- `init-msm8974-platform-subsystem.patch` — Apache-2.0. Применяется к
  `system/core/init/devices.cpp` из LineageOS 18.1 (AOSP, Apache-2.0);
  исправляет поиск platform-устройства на ядре 3.4.
