# yotaphone2_defconfig

Этот файл — конфиг стокового ядра YotaPhone 2 6.0.1 (`3.4.0-ge2cffa8-02123-ge65ee18`),
извлечённый из `boot601/vmlinux.bin` по магии `IKCFG_ST`/`IKCFG_ED` (IKCONFIG=y,
IKCONFIG_PROC не включён, поэтому `/proc/config.gz` на устройстве отсутствует).

Свойства:

- `CONFIG_ARCH_MSM8974=y`, ARM 3.4.0, без ARM64;
- `CONFIG_ANDROID_BINDER_IPC=y`, без 64-битного ABI — отсюда
  `TARGET_USES_64_BIT_BINDER := false` в `BoardConfig.mk`;
- `CONFIG_LOCALVERSION=""`, `CONFIG_LOCALVERSION_AUTO=y` (git-хеш в версии).

При сборке файл нужно положить в дерево ядра:

```powershell
Copy-Item device/yota/yotaphone2/kernel/yotaphone2_defconfig `
          kernel/yota/yotaphone2/arch/arm/configs/yotaphone2_defconfig
```

`TARGET_KERNEL_CONFIG := yotaphone2_defconfig` в `BoardConfig.mk` ссылается
именно на него. При переходе на 18.1 конфиг придётся актуализировать
(новые опции, возможно `CONFIG_ANDROID_BINDER_IPC_32BIT` при обновлении ядра).
