# Публикация репозитория

**Репозиторий опубликован.** Push в GitHub выполнен 2026-12-17 по явному
разрешению владельца: ветка `main` отправлена в `origin/main`. Ниже —
чек-лист для следующих публикаций; перед новым push нужно снова получить
разрешение владельца.

История `main` переписана 2026-12-17: личное имя из полей author/committer
всех опубликованных коммитов удалено, используется нейтральная GitHub-identity.

## 1. Что уже сделано локально

- Каталог `Yota2_LineageOS_18` инициализирован как git-репозиторий, ветка `main`.
- `origin` = `https://github.com/lxkzncff/Yota2_LineageOS_18.git`.
- Проверка связи (только чтение, без сохранённых credential-помощников) перед
  первым push: `git -c credential.helper= ls-remote --heads origin` 2026-12-17
  завершилась с кодом 0 и пустым выводом. После публикации `origin/main`
  указывает на опубликованную ветку; при следующих push учитывайте
  возможные новые коммиты (см. ниже).
- `user.name`/`user.email` заданы **только локально** для этого репозитория;
  глобальный git config не изменялся.
- Подготовлены: README/STATUS/PUBLISHING, санитизированные отчёты, снимок
  device tree, метаданные known-good, скрипт проверки, инструкция по сборке
  (`docs/BUILD.md`), вспомогательные патчи (`tools/patches/`), лицензии
  (`LICENSE`, `NOTICE`, `LICENSES/GPL-2.0-only.txt`) и правила участия
  (`CONTRIBUTING.md`), быстрый старт (`Readme.1st.ru.md`, `Readme.1st.en.md`)
  и скрипты сборки (`tools/*.sh`, `tools/README.ru.md`, `tools/README.en.md`),
  новые материалы USB ADB/MTP/режима разработчика
  (`device/yota/yotaphone2/usb-adb/`) и метаданные `verified-20261219`
  (`known-good/verified-20261219/README.md`, без образов).
- Бинарные артефакты, карантин, логи и извлечённые файлы в репозиторий не
  добавлялись. `upstream` для `main` настроен на `origin/main`.

## 2. Что готово к публикации сейчас

- документация и исследовательские отчёты (`docs/`);
- инструкция по сборке (`docs/BUILD.md`) и вспомогательные патчи (`tools/patches/`);
- лицензии (`LICENSE`, `NOTICE`, `LICENSES/GPL-2.0-only.txt`) и правила участия
  (`CONTRIBUTING.md`);
- быстрый старт (`Readme.1st.ru.md`, `Readme.1st.en.md`) и скрипты сборки
  (`tools/`);
- исходники device tree (`device/yota/yotaphone2/`), включая EPD;
- новые инструкции USB ADB/MTP/режима разработчика
  (`device/yota/yotaphone2/usb-adb/`);
- метаданные рабочего снапшота `verified-20261219` (только README/SHA-256, без
  образов);
- метаданные known-good (`known-good/`) без бинарников;
- `.gitignore`, `.gitattributes`, `README.md`, `STATUS.md`, `PUBLISHING.md`.

Это **не релиз ROM** и не готовый образ. Публикация документации и исходников
не означает, что порт завершён или проверен.

## 3. Что нельзя публиковать

- `*.img`, `*.bin`, прошивки, firmware, крупные бинарные артефакты;
- APK/odex/vdex, `su`, `rmt_storage`, EPD-бинарники;
- `adbd.legacy` и другие готовые исполняемые файлы;
- `quarantine/` целиком (включая `bad-systemui/`);
- `extracted/`-каталоги отчётов, дампы, сырые логи устройства;
- серийные номера, ADB-ключи, пароли/токены, личные абсолютные пути;
- стоковые иконки, шрифты, картинки и другие ассеты без подтверждённых прав;
- личные имя/email в полях author/committer коммитов; используйте нейтральную
  identity (например, GitHub noreply);
- дерево сборки, локальное ядро, vendor blobs без проверки прав.

GitHub отклоняет файлы >100 МБ. В текущем репозитории все файлы небольшие;
после любых добавлений проверяйте размеры и содержимое заново. Git LFS и
submodules не используются.

## 4. Чек-лист перед следующим push

- [ ] Владелец **явно** разрешил выполнить push.
- [ ] `git status` — рабочее дерево чистое, нет неотслеживаемых образов/логов.
- [ ] `git log --oneline -5` — ожидаемая локальная история.
- [ ] `git remote -v` — `origin` указывает на
      `https://github.com/lxkzncff/Yota2_LineageOS_18.git`.
- [ ] `git branch --show-current` — `main`.
- [ ] В `git ls-files` нет `*.img`, `*.apk`, `*.odex`, `*.vdex`, `*.so`,
      `quarantine/`, логов и дампов.
- [ ] Размеры файлов проверены: нет файлов >100 МБ (и лучше >50 МБ).
- [ ] Сканирование на секреты/личные пути не находит совпадений
      (ложные срабатывания вроде `back/home/app2front` допустимы — проверьте
      каждую строку).
- [ ] Author/committer коммитов не содержат личных данных; используется
      нейтральная identity.
- [ ] `git ls-remote --heads origin`: remote пуст или его история совместима с
      локальной. При расхождении — **не** использовать `--force`; сначала
      разобраться (см. ниже).
- [ ] Права на публикацию исходников и отчётов, а также лицензионные
      ограничения сторонних компонентов проверены владельцем.
- [ ] Новые файлы имеют понятную лицензию/SPDX; стоковые ассеты заменены или
      имеют подтверждённые права.
- [ ] `known-good/scripts/verify.ps1` отрабатывает ожидаемо (бинарники вне git
      будут отмечены `MISSING`).

### Команды проверки (PowerShell, из корня репозитория)

```powershell
# Перейдите в каталог Yota2_LineageOS_18 перед выполнением команд.
git status
git log --oneline -5
git remote -v
git branch --show-current
git log --oneline --decorate --all -10

# Что реально будет в репозитории и сколько это весит
git ls-files | ForEach-Object {
  $f = Get-Item -LiteralPath $_
  [pscustomobject]@{ SizeMB = [math]::Round($f.Length / 1MB, 3); Path = $_ }
} | Sort-Object SizeMB -Descending | Select-Object -First 25

# Запрещённые расширения среди отслеживаемых файлов (должно быть пусто)
git ls-files | Select-String -Pattern '\.(img|bin|apk|odex|vdex|so|ko|o|img|zip)$|(^|/)quarantine/'

# Грубая проверка на личные пути и секреты (просмотрите каждую строку!).
# Этот файл исключён, потому что содержит саму строку поиска.
git grep -n -I -E '[A-Za-z]:\\Users\\|[A-Za-z]:\\[A-Za-z0-9_.-]+\\Work|/mnt/[a-z]/|/home/[A-Za-z0-9_-]+/(android|kernel)|BEGIN [A-Z ]*PRIVATE KEY|adbkey|ro\.serialno|password|Bearer ' -- . ':(exclude)PUBLISHING.md'

# Проверка SHA-256 внешних артефактов (если они разложены в known-good/)
powershell -NoProfile -ExecutionPolicy Bypass -File .\known-good\scripts\verify.ps1
```

## 5. Команды для повторного push

Выполнять только после явного разрешения владельца и прохождения чек-листа,
из корня репозитория (каталог `Yota2_LineageOS_18`):

```powershell
git ls-remote --heads origin
git push -u origin main
```

`--force` и `--force-with-lease` не использовать. Если push отклонён из-за
несовместимой истории remote:

```powershell
git fetch origin
git log --oneline --graph --decorate --all -15
# Далее — только осознанное решение: merge/rebase/новая ветка/PR.
# Не переписывать и не перезаписывать чужую историю силой.
```

## 6. Внешние артефакты

Образы, APK, `su`, `rmt_storage`, EPD-бинарники и карантин остаются вне git.
Их полный набор, назначение и SHA-256 описаны в
[known-good/README.md](known-good/README.md),
[known-good/MANIFEST.md](known-good/MANIFEST.md) и
[known-good/CHECKSUMS.sha256](known-good/CHECKSUMS.sha256). Публичной ссылки на
образы на момент публикации нет; источник — локальный архив автора или будущий
отдельный релиз.

## 7. Версионирование релизов

Публикуемые обновления версионируются по схеме **`YYYY.MM.DD.N`**:

- `VERSION` в корне — текущая версия (сейчас `2026.12.19.2`);
- `CHANGELOG.md` — что вошло в версию, известные ограничения;
- git-тег `v<версия>` на коммите релиза;
- `known-good/verified-<дата>[-суффикс>/` — метаданные снимка;
- 4PDA-комплект (`Yota2_LineageOS_18_4PDA`) получает ту же версию:
  обновляются `system.img`, `README.md`, `SHA256SUMS.txt`, `flash.ps1`
  (таблица хэшей) и addon-файлы.

Порядок выпуска:

1. обновить исходники/документацию и `CHANGELOG.md`, поднять `VERSION`;
2. собрать/снять `system.img`, обновить 4PDA и `known-good/` (хэши, README);
3. пройти чек-лист §4, сделать коммит и тег `v<версия>`, выполнить push
   `main` и тега:

```powershell
git push origin main
git push origin v2026.12.19.2
```

Старые теги не переписываются; исправления выпускаются новой версией.
