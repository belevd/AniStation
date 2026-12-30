# Architecture Decision Records (ADR)

Здесь фиксируются все ключевые архитектурные и продуктовые решения проекта **AniStation TV**.
Новые решения добавляются последовательно (`0006-...md`) со статусами `Proposed`, `Accepted`, `Superseded`.

| № | Решение | Статус | Дата |
|---|---------|--------|------|
| [0001](./0001-multi-provider-architecture.md) | Модульная архитектура мульти-каталогов (`AnimeProvider`) | Accepted | 2026-12-13 |
| [0002](./0002-hybrid-streaming-media3-kodik-webview.md) | Гибридный движок воспроизведения: Media3 + Kodik + WebView Sniffer | Accepted | 2026-12-13 |
| [0003](./0003-offline-first-room-and-cloud-sync.md) | Offline-first хранение прогресса (Room) + синхронизация YummyAnime | Accepted | 2026-12-13 |
| [0004](./0004-tv-ux-and-qr-companion-auth.md) | TV-интерфейс (Compose TV), диапазоны серий и QR-вход по Wi-Fi | Accepted | 2026-12-13 |
| [0005](./0005-release-versioning-and-signing.md) | Политика версионирования APK и постоянная релизная подпись | Accepted | 2026-12-15 |
| [0006](./0006-tv-ecosystem-doh-updater-profiles.md) | Экосистема ТВ: Wi-Fi обновление APK, DoH, Watch Next и профили | Accepted | 2026-12-15 |
| [0007](./0007-tv-ux-stability-and-shikimori-diagnosis.md) | Переработка TV UX, восстановление состояния и диагностика Shikimori | Accepted | 2026-12-15 |
| [0008](./0008-smart-content-jikan-hero-and-search.md) | Умный hero-баннер, QR-поиск с телефона и единый кэш метаданных Jikan v4 | Accepted | 2026-12-16 |
| [0009](./0009-tv-ecosystem-workmanager-search-backup.md) | Фоновый трекер онгоингов (WorkManager), глобальный поиск Android TV и Wi-Fi бэкап JSON | Accepted | 2026-12-16 |
| [0010](./0010-realtime-gpu-video-enhancement-and-quality-gate.md) | Real-Time GPU Video Enhancement (Upscaling) с автопропуском высокого качества | Accepted | 2026-12-27 |
| [0011](./0011-unified-catalog-and-stream-sources.md) | Единый каталог тайтлов (`AnimeIdentity`), разделение каталога и видеоисточников | Accepted | 2026-12-30 |
| [0012](./0012-personal-recommendations-engine.md) | Локальная гибридная рекомендательная система (Live Similar + Бинарный CF-индекс) | Accepted | 2026-12-30 |
| [0013](./0013-cinematic-tv-ui-redesign.md) | Киношный TV-редизайн оболочки, поиска и плеера (Кинопоиск, Netflix, YouTube TV) | Accepted | 2026-12-30 |
| [0014](./0014-hd-stream-sources.md) | Модульные HD-источники видео (`StreamSourceProvider`), Aniboom, SameBand и план Фазы B | Accepted | 2026-12-30 |
