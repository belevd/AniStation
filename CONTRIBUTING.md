# Разработка AniStation TV

## Структура репозитория
- `app/src/main/java/com/anistation/tv/domain/` — доменные модели и контракт `AnimeProvider` / `AccountSyncProvider`.
- `app/src/main/java/com/anistation/tv/data/` — провайдеры (`YummyAnimeProvider`, `AniLibriaProvider`), `KodikStreamExtractor`, Room БД и DataStore.
- `app/src/main/java/com/anistation/tv/player/` — Media3/ExoPlayer экран и `WebViewStreamSniffer`.
- `app/src/main/java/com/anistation/tv/auth/` — локальный HTTP-сервер и генератор QR-кода для входа с телефона.
- `app/src/main/java/com/anistation/tv/ui/` — Compose for TV экраны, компоненты и тема.
- `docs/adr/` — Architecture Decision Records (принятые архитектурные решения).

## Процесс работы
1. Берём задачу из GitHub Issues (по текущему Milestone).
2. Создаём ветку от `main`: `feat/<issue-id>-short-name` или `fix/<issue-id>-short-name`.
3. Добавляем/обновляем юнит-тесты и ADR (если принимается архитектурное решение).
4. Перед каждой новой сборкой APK обязательно:
   - поднимаем `versionCode` (+1) и `versionName` в `app/build.gradle.kts`;
   - обновляем `CHANGELOG.md`;
   - прогоняем `./gradlew testDebugUnitTest lintVitalRelease assembleRelease`;
   - проверяем метаданные через `aapt2 dump badging`.

## Как добавить новый каталог аниме
1. Создайте класс в `data/remote/`, реализующий `AnimeProvider` (и при наличии аккаунта — `AccountSyncProvider`).
2. Зарегистрируйте его в `AniStationApp.kt` в списке `ProviderRegistry`.
3. Добавьте юнит-тест парсинга/резолвинга в `app/src/test/`.

## Локальная подпись релизов
Для единой постоянной подписи создайте `keystore.properties` в корне проекта (файл в `.gitignore`):
```properties
storeFile=release-keystore.jks
storePassword=...
keyAlias=anistation
keyPassword=...
```
Если `keystore.properties` и переменные окружения `KEYSTORE_*` не заданы, локальная сборка использует fallback `debug`-подпись.
