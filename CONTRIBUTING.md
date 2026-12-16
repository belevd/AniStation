# Разработка AniStation TV

Спасибо за интерес к разработке **AniStation TV**! Ниже — быстрый старт для сборки, тестирования и добавления новых функций.

## Требования к окружению
- **JDK 17** (рекомендуется Temurin / Homebrew `openjdk@17`)
- **Android SDK** (`compileSdk = 35`, `minSdk = 24`, `build-tools 35.0.0`)
- Android Studio Ladybug+ или сборка из терминала через `./gradlew`

## Структура репозитория

```text
app/src/main/java/com/anistation/tv/
├── domain/        # Доменные модели, FillerGuide, контракты AnimeProvider / AccountSyncProvider
├── data/
│   ├── remote/    # YummyAnimeProvider, AniLibriaProvider, ShikimoriProvider,
│   │              # CvhStreamExtractor, AksorStreamExtractor, KodikStreamExtractor,
│   │              # NetworkHelper (DoH), NetworkDiagnostics, GitHubUpdateChecker
│   └── local/     # Room DB (v5, явные миграции без destructive fallback), DataStore
├── player/        # Media3 ExoPlayer (HLS + DASH), TimelinePreviewLoader,
│                  # WebViewStreamSniffer, чистая юнит-тестируемая логика PlayerLogic
├── auth/          # Локальный HTTP-сервер CompanionAuthServer (QR-вход и Wi-Fi загрузка APK)
├── tv/            # WatchNextManager (системная полоса Android TV Watch Next)
└── ui/            # Jetpack Compose for TV экраны, компоненты, тема и NavigationStateStore
```

- `docs/adr/` — Architecture Decision Records ([индекс ADR](./docs/adr/README.md))
- `docs/LOCAL_TESTING.md` — локальные Robolectric-тесты и 1080p Android TV эмулятор
- `docs/USER_GUIDE.md` — подробное руководство пользователя

## Быстрая сборка и проверка

```bash
# Юнит-тесты, Robolectric Compose TV 1080p тесты и миграции Room
./gradlew testDebugUnitTest

# Линт и сборка debug APK
./gradlew lintVitalRelease assembleDebug
```

### Локальное тестирование без физического ТВ
Подробное руководство — в [`docs/LOCAL_TESTING.md`](./docs/LOCAL_TESTING.md):
- Интерактивный 1080p-эмулятор Android TV: `./scripts/tv-emu.sh run`
- Визуальный smoke-прогон + HTML-галерея скриншотов: `./scripts/tv-smoke.sh --headless`

## Процесс работы
1. Выберите задачу в [GitHub Issues](https://github.com/belevd/AniStation/issues) или создайте новую.
2. Создайте ветку от `main`: `feat/<issue-id>-short-name`, `fix/<issue-id>-short-name` или `docs/...`.
3. Следуйте правилам Compose for TV (одиночная цель фокуса без `.clickable().focusable()`, анимация масштаба через `graphicsLayer`, корректная обработка `Back` с первого нажатия, явные Room-миграции).
4. Добавьте или обновите тесты и ADR (если принимается новое архитектурное решение).
5. Перед релизной сборкой APK обязательно:
   - увеличьте `versionCode` (+1) и `versionName` в `app/build.gradle.kts`;
   - обновите `CHANGELOG.md`;
   - прогоните `./gradlew testDebugUnitTest lintVitalRelease assembleRelease`;
   - проверьте метаданные через `aapt2 dump badging` и подпись через `apksigner verify --print-certs`.

## Как добавить новый каталог аниме
1. Создайте класс в `data/remote/`, реализующий `AnimeProvider` (и при наличии аккаунта — `AccountSyncProvider`).
2. Зарегистрируйте провайдер в `AniStationApp.kt` в `ProviderRegistry`.
3. Добавьте юнит-тесты парсинга и резолвинга потоков в `app/src/test/`.

## Локальная подпись релизов
Для постоянной релизной подписи (чтобы обновления ставились поверх предыдущих версий без потери данных) создайте `keystore.properties` в корне проекта (файл в `.gitignore`):

```properties
storeFile=release-keystore.jks
storePassword=...
keyAlias=anistation
keyPassword=...
```

Если `keystore.properties` и переменные окружения `KEYSTORE_*` не заданы, локальная сборка использует fallback `debug`-подпись.
