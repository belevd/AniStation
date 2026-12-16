# Локальное тестирование AniStation TV (без физического ТВ)

В проекте настроены **два взаимодополняющих контура тестирования** на macOS (Apple Silicon `arm64`):

1. **Быстрые JVM-автотесты (~7 секунд, без эмулятора)** — логика, миграции Room, профили и Compose for TV UI на виртуальном 1080p-экране (`Robolectric` + `compose-ui-test-junit4`).
2. **Локальный эмулятор Android TV 1080p ARM64 (без Android Studio)** — живое окно на Mac для ручного клика клавиатурой как пультом + автоматический визуальный smoke-прогон со скриншот-галереей и проверкой `logcat`.

---

## 1. Быстрые автотесты на JVM (рекомендуется после каждой правки)

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/Users/belevd/Library/Android/sdk
./gradlew testDebugUnitTest
```

Что проверяется без сети и без ТВ:
- **`TvNavigationAndScreensTest`** (1920×1080 TV viewport `w960dp-h540dp-television-xhdpi`):
  - рендер `AniStationRoot` и переключение всех вкладок левой панели (`Главная`, `Поиск`, `Моё`, `Каталог`, `Расписание`, `Аккаунт`);
  - возврат на `Главная` по **первому нажатию Back** со вторичной вкладки;
  - deep link на тайтл со 120 сериями (`DetailsScreen`), переключение озвучки через `Dialog`-пикер, переключение диапазона серий (`1–50` → `51–100`) и возврат по `Back`;
  - экран ошибки на `HomeScreen` и восстановление по кнопке `Повторить`;
  - расчёт колонок адаптивной сетки и лимит LRU-кэша `NavigationStateStore`.
- **`AppDatabaseMigrationTest`**:
  - реальная миграция SQLite БД **v1 → v3** (`MIGRATION_1_2` + `MIGRATION_2_3`) без `fallbackToDestructiveMigration()` — проверяет сохранность истории просмотров, прогресса серий и библиотеки;
  - изоляция локальных профилей и безопасное удаление профиля без потери данных основного профиля.
- **`PlayerLogicTest`**, **`ProviderRegistryTest`**, **`EcosystemLogicTest`**:
  - выбор качества/озвучки, пропуск филлеров, автопереход, DoH, профили, обновление.

---

## 2. Посмотреть глазами и потыкать «пультом» на Mac (интерактивный эмулятор)

Android Studio не нужна — всё работает через `scripts/tv-emu.sh` на нативном образе `Android TV API 33 (arm64-v8a)`:

```bash
# Первый раз (создаёт и настраивает 1080p AVD 'AniStation_TV_1080p'):
./scripts/tv-emu.sh setup

# Собрать debug-APK, поднять окно эмулятора и сразу запустить AniStation TV:
./scripts/tv-emu.sh run

# Или прогнать release-APK:
./scripts/tv-emu.sh run --release
```

**Управление в окне эмулятора с клавиатуры Mac:**
- `↑` `↓` `←` `→` — крестовина пульта (D-pad)
- `Enter` — OK / выбор
- `Esc` — кнопка Back
- `Home` — домашний экран Android TV

**Полезные команды-помощники:**
```bash
# Отправить кнопку пульта из терминала:
./scripts/tv-emu.sh remote down
./scripts/tv-emu.sh remote ok
./scripts/tv-emu.sh remote back

# Снять 1080p PNG-скриншот текущего экрана:
./scripts/tv-emu.sh screenshot

# Пробросить QR-сервер (порт 8765) и открыть веб-интерфейс входа/Wi-Fi обновления в браузере Mac:
./scripts/tv-emu.sh companion
# Затем открыть в браузере: http://127.0.0.1:8765

# Посмотреть живые логи приложения / ExoPlayer / ошибок:
./scripts/tv-emu.sh logcat

# Остановить эмулятор:
./scripts/tv-emu.sh stop
```

---

## 3. Автоматический визуальный smoke-прогон + HTML-галерея скриншотов

Запускает приложение на эмуляторе, проходит по всем вкладкам через реальные D-pad события, проверяет возврат по `Back`, ищет `FATAL EXCEPTION` / `ANR` в `logcat` и собирает HTML-отчёт с 1080p-скриншотами:

```bash
# В фоне (без окна, идеально перед коммитом / релизом):
./scripts/tv-smoke.sh --headless

# Или с видимым окном (и оставить эмулятор открытым после прогона):
./scripts/tv-smoke.sh --keep-running
```

Отчёт сохраняется в `.tv-test-artifacts/smoke-<timestamp>/index.html` (папка в `.gitignore`). Открыть в браузере Mac:
```bash
open "$(ls -td .tv-test-artifacts/smoke-* | head -n 1)/index.html"
```

---

## 4. Что по-прежнему стоит проверять на реальном ТВ перед релизом
- Аппаратное декодирование специфичных HLS/HEVC-потоков на MediaCodec Яндекс ТВ Станции.
- Системные сценарии YaOS: канал **Watch Next** на главном экране и установка APK через `FileProvider`.
