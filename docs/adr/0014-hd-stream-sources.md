# ADR-0014: Модульные HD-источники видео (`StreamSourceProvider`), Aniboom, SameBand и дорожная карта Фазы B

- **Статус**: Accepted
- **Дата**: 2026-12-30
- **Связанные ADR**: [ADR-0002](./0002-hybrid-streaming-media3-kodik-webview.md), [ADR-0011](./0011-unified-catalog-and-stream-sources.md)

## Контекст
До внедрения этого решения почти все потоки видео в приложении поступали через связку `YummyAnime` (`Kodik` 720p + редкие `Aksor`/`Alloha`), `CVH` (только по `aggr=mali`) и `AniLibria` (только одна студия озвучки). Если тайтл или нужная озвучка отсутствовали в `AniLibria` и `CVH`, плеер падал в `720p Kodik`, что заметно снижало чёткость на 4K ТВ.

Живое тестирование кандидатов в декабре 2026 года показало:
- **AnimeGO + Aniboom (`animego.me` / `aniboom.one`)** — работает без Cloudflare и авторизации, отдаёт честные **1080p HLS (~2.88 Мбит/с) + MPEG-DASH**, в `data-parameters` включает `skipSegments` (`opening`/`ending`) и `thumbnails.vtt` (превью перемотки), а в `/player/{id}` содержит `shikimoriId` (`cdn-iframe/{id}/...`) для точной верификации тайтла.
- **SameBand (`sameband.studio`, официальный сайт Студийной Банды)** — работает без Cloudflare и обфускации, отдаёт прямой **1080p HLS (~2.92 Мбит/с)** и превью-кадры серий.
- **CVH `aggr=kp`** — живой дополнительный агрегатор по Kinopoisk ID (`remote_ids.kp_id` из YummyAnime), закрывающий полнометражки и классику, отсутствующие по `mali`.
- **AnimeLib (`api.cdnlibs.org`)** — без авторизации отдаёт только `Kodik` 720p; собственный 1080p MP4 CDN (`player = "Animelib"`) доступен только при наличии бесплатного аккаунта (Bearer-токена).
- **DreamCast (`dreamerscast.com`)** — живой JSON-поиск без Cloudflare, но требует поддержки декодера `Playerjs`.
- **SovetRomantica** (Cloudflare 403 / мёртвый API), **HDRezka** (SSL-таймауты зеркал в РФ) и **AnimeVost** (потолок 720p) — отсеяны.

## Решение

### Фаза A (реализована)
1. **Контракт `StreamSourceProvider` и `StreamSourceRegistry`**:
   - Выделен отдельный интерфейс для потоковых HD-источников, не дублирующих каталог/главную/расписание.
   - `AnimeRepository.loadAggregatedStreams()` запускает активные `StreamSourceProvider` параллельно с кросс-обогащением каталожных провайдеров (не блокируя открытие карточки тайтла), а `resolveStream()` маршрутизирует воспроизведение по `episode.sourceProviderId`.
2. **Нативные HD-источники Фазы A**:
   - `AniboomStreamExtractor` + `AnimeGoStreamSource` (`id = "aniboom"`): 1080p HLS/DASH, динамические таймкоды пропуска опенинга/эндинга через `StreamResolution.Direct` и спрайты превью перемотки из `thumbnails.vtt` (`TimelinePreviewTiles.indexPadWidth = 1`).
   - `SameBandStreamSource` (`id = "sameband"`): прямые 1080p/720p/480p HLS-потоки Студийной Банды.
   - `CvhStreamExtractor.fetchGroupsByKinopoiskId(kpId)`: автоматический fallback по `aggr=kp` с сохранением `kinopoiskId` в `AnimeItem` и `UnifiedCatalogLogic.mergeAnimeItems`.
3. **Приоритет, настройки и диагностика**:
   - В `DubbingPickerLogic` и `YummyAnimeProvider.sortEpisodeGroupsForQuality` закреплён HD-приоритет: `AniLibria → CVH → Aniboom → SameBand → Aksor → Alloha → Kodik`. В режиме «Авто (лучший)» одинаковые озвучки с `Aniboom`/`SameBand` (1080p) замещают `Kodik` (720p), оставляя `Kodik` в авто-резерве.
   - В `SettingsStore`, `BackupManager` и «Настройки → Источники → Дополнительные HD-источники видео» добавлены независимые тумблеры `enabledStreamSources` (по умолчанию включены), а в `NetworkDiagnostics` — проверка доступности `animego.me` и `sameband.studio`.

### Фаза B (запланировано, не реализуется в текущей итерации)
1. **DreamCast (`dreamerscast.com`)** как `StreamSourceProvider`:
   - Поиск через `POST https://dreamerscast.com/`, декодер обфусцированного `Playerjs` на чистом Kotlin + кэширование извлечённого плейлиста.
   - Позволит получать свежие 1080p-релизы Dream Cast напрямую от студии сразу в момент выхода.
2. **AnimeLib 1080p CDN (`api.cdnlibs.org` / `anilib.me`)** как опциональный авторизованный `StreamSourceProvider`:
   - Вход в бесплатный аккаунт AnimeLib через Wi-Fi QR-компаньон в «Настройки → Аккаунт» (сохранение Bearer-токена в `SettingsStore`, исключение токена из JSON-бэкапов).
   - Фильтрация выдачи эпизодов на `player == "Animelib"` (`video1.cdnlibs.org` / резервные `videoServers` из `/api/constants`) с прямыми 1080p MP4 для десятков студий и субтитров.
3. **Опционально — конфиг доменов/зеркал без пересборки APK** (по схеме манифеста CF-модели) и **TorrServer-интеграция** (BDRip 1080p/4K, MKV с переключением дорожек и ASS/SRT-субтитров) для энтузиастов максимального битрейта.

## Последствия
- **Плюсы**: резкий рост доли честного 1080p для популярных озвучек и полнометражек без зависимости от логина и без замедления открытия карточки; пропуск опенингов и превью перемотки заработали шире AniLibria; чистая модульная точка расширения под Фазу B.
- **Компромиссы**: `AnimeGoStreamSource` и `SameBandStreamSource` опираются на HTML-разметку сайтов (`animego.me`, `sameband.studio`) и требуют аккуратного покрытия unit-тестами и точечного обновления парсеров при редизайне источников.
