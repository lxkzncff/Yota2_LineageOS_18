# «Не включается режим разработчика»: ремонт метаданных пользователя 0

Проверено на устройстве 2026-12-19. Данные в `/data` не стирались.

## Симптом

- В «О телефоне» нажатия на «Номер сборки» не дают пункта
  «Для разработчиков» / он открывается пустым или уходит в
  `DevelopmentSettingsDisabledActivity`.
- `settings get global development_settings_enabled` может быть `1`, но
  `cmd package resolve-activity -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS`
  возвращает `com.android.settings/.development.DevelopmentSettingsDisabledActivity`.
- `dumpsys user` показывает:

```
UserInfo{0:null:0} serialNo=0 isPrimary=false
  Type: null
  Flags: 0 (0)
```

То есть пользователь 0 не считается администратором (`ADMIN` отсутствует).

## Причина

В Android 11 метаданные пользователя 0 лежат в
`/data/system/users/0.xml` (а `userlist.xml` содержит только
`<user id="0" />`). На устройстве `0.xml` был **подменён XML обоев** —
точной копией `/data/system/users/0/wallpaper_info.xml`:

```
<wp id="2" width="2160" height="1920" ... backup="true" />
```

`UserManagerService` не смог прочитать из него `UserInfo` и создал
fallback-запись с `Type=null`, `Flags=0`. Из-за этого:

- `DevelopmentSettingsEnabler.isDevelopmentSettingsEnabled()` требует
  `UserManager.isAdminUser()` и возвращает `false`;
- `SettingsActivity.doUpdateTilesList()` при каждом `onResume` отключает
  `Settings$DevelopmentSettingsDashboardActivity` и включает
  `DevelopmentSettingsDisabledActivity`;
- ручное `pm enable` через root помогает до следующего `SettingsActivity`,
  после чего компонент снова отключается.

Обои при этом не потеряны: корректный файл — `0/wallpaper_info.xml`.

## Ремонт (TWRP)

`user0.xml.fixed` лежит во внешнем наборе:
`known-good/verified-20261219/user0.xml.fixed`
(SHA-256 `287cb1e04fe325042178a67fab25017896dce4107e45c50b473631e33cf9cd2e`).
В git хранится только эта инструкция; data-файл — в known-good/backup.
Содержимое приведено ниже.

```sh
fastboot boot known-good/recovery/recovery_twrp_yd201_alpha2.img
adb shell mount /data
adb push user0.xml.fixed /cache/user0.xml.new
adb shell "cp /data/system/users/0.xml /cache/user0.xml.wallpaper-bak"
adb shell "cp /data/system/users/userlist.xml /cache/userlist.xml.bak"
adb shell "cat /cache/user0.xml.new > /data/system/users/0.xml"
adb shell "chown 1000:1000 /data/system/users/0.xml"
adb shell "chmod 600 /data/system/users/0.xml"
adb shell "chcon u:object_r:system_data_file:s0 /data/system/users/0.xml"
adb shell sync
```

`user0.xml.fixed` (без BOM, UTF-8):

```xml
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<user id="0" serialNumber="0" flags="3091" type="android.os.usertype.full.SYSTEM" created="1797689013426" lastLoggedIn="1797689013426" profileBadge="0">
    <name>Владелец</name>
</user>
```

`flags=3091` = `PRIMARY(1) | ADMIN(2) | INITIALIZED(16) | FULL(1024) | SYSTEM(2048)`.
`userlist.xml` менять не нужно; `0/wallpaper_info.xml` не трогать.

## После перезагрузки

```sh
adb shell "dumpsys user | head -8"
# UserInfo{0:Владелец:c13} serialNo=0 isPrimary=true
# Type: android.os.usertype.full.SYSTEM
# Flags: 3091 (ADMIN|FULL|INITIALIZED|PRIMARY|SYSTEM)
adb shell "settings get global development_settings_enabled"  # 1
adb shell "cmd package resolve-activity --brief -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS"
# com.android.settings/.Settings$DevelopmentSettingsDashboardActivity
```

Открыть «О телефоне» (или настройки) один раз, чтобы `SettingsActivity`
пересчитал плитки, затем «Для разработчиков». В логе появится
`DevSettingsDashboard: All preferences added, reporting fully drawn`;
мастер-переключатель «Включено», список настроек доступен. На этом
устройстве при высокой нагрузке список может отрисоваться не сразу —
помогает секунда ожидания или свайп.

## Если снова «пусто» в «Для разработчиков»

1. `dumpsys user` — проверить `Flags: ...ADMIN...`; если `Flags: 0` —
   повторить ремонт `0.xml`.
2. `settings get global development_settings_enabled` — должно быть `1`
   (включить: `adb shell settings put global development_settings_enabled 1`).
3. Один раз открыть «О телефоне», затем «Для разработчиков».
4. `ls -lZ /data/system/users/0.xml` — `system system 600`,
   `u:object_r:system_data_file:s0`.

Не путать: `pm enable` от shell запрещён (`SecurityException`), а
`su 0 pm enable ...` работает, но при не-админе пользователь 0 его эффект
всё равно откатывается при следующем `SettingsActivity`.
