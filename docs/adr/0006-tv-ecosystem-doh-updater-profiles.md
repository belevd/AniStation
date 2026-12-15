# ADR-0006: Экосистема Яндекс ТВ — Wi-Fi обновление APK, DoH и локальные профили

- **Статус**: Accepted
- **Дата**: 2026-12-15

## Контекст
Для долгосрочного комфортного использования AniStation TV на Яндекс ТВ Станции без USB-флешек, проблем с провайдерским DNS и смешивания истории нескольких зрителей потребовались три системных механизма.

## Решение
1. **Обновление APK по Wi-Fi (`CompanionAuthServer` + `FileProvider`)**:
   - Расширен существующий локальный HTTP-сервер на порту `8765`: бинарная загрузка `POST /upload-apk` (сырой `InputStream` с проверкой `PK\x03\x04` и лимитом 150 МБ) в `cacheDir/updates/`, после чего через `FileProvider` запускается системный установщик Android.
   - Клиентские соединения запускаются на `SupervisorJob` с `runCatching`, чтобы таймауты keep-alive сокетов мобильных браузеров не влияли на сервер.
2. **Сквозной DNS-over-HTTPS (DoH)**:
   - `NetworkHelper.configureDoh` перестраивает `OkHttpClient` через `okhttp-dnsoverhttps` (`Cloudflare` / `Google` / `AdGuard` / `Системный`).
   - `AniStationApp` реализует `SingletonImageLoader.Factory` для Coil 3 с динамической делегацией в `NetworkHelper.okHttpClient`, чтобы постеры, API и ExoPlayer-потоки одинаково работали через DoH.
3. **Watch Next + Локальные профили (Room `v2 → v3`)**:
   - `WatchNextManager` публикует последнюю серию в `TvContractCompat.WatchNextPrograms` с deep-link `anistation://anime/{providerId}/{animeId}` и полностью изолирован в `runCatching` для безопасности на прошивках YaOS без системного TV-провайдера.
   - Профили изолируют локальную БД Room через колонку `profileId` и `scopedKey`, сохраняя ключи профиля `"default"` обратно совместимыми с `v1/v2` (`MIGRATION_2_3`).
