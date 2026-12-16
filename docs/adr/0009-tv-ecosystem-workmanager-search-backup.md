# ADR-0009: Фоновый трекер онгоингов, глобальный поиск Android TV и Wi-Fi резервное копирование (v1.9.0)

- **Статус**: Accepted
- **Дата**: 2026-12-16

## Контекст
В майлстоуне `v1.9.0` требовалось углубить интеграцию AniStation TV в экосистему Android TV и обеспечить надёжный перенос данных без зависимости от облачных аккаунтов и отдельных полок на Главной:
1. **#47 (Фоновый трекер онгоингов и Watch Next)**: проверка новых серий выполнялась только при открытии Главной, без фонового обновления системной полосы Android TV **Watch Next** и настройки периодичности.
2. **#48 (Глобальный поиск Android TV)**: системный поиск Android TV / Google TV (и совместимых сборок YaOS) не индексировал локальную библиотеку и онлайн-каталоги приложения.
3. **#49 (Резервное копирование и перенос данных)**: отсутствовал локальный перенос профилей, истории, прогресса серий, библиотеки, озвучек и настроек между ТВ или перед переустановкой.
4. **#51 (Защита диалога «Продолжить просмотр» после удержания OK)**: при открытии `ContinueWatchingActionDialog` через удержание `OK` последующий `KeyDown(repeatCount > 0)` и финальный `KeyUp` прилетали в новое окно диалога и сразу активировали первый сфокусированный пункт меню.

## Решение
1. **Фоновый трекер онгоингов (`WorkManager` + `WatchNextManager`, #47)**:
   - Подключена библиотека `androidx.work:work-runtime-ktx`; создан `OngoingEpisodeTrackerWorker` (`CoroutineWorker`) и планировщик `OngoingEpisodeTrackerScheduler` с уникальной периодической задачей (`ExistingPeriodicWorkPolicy.UPDATE`) и ограничением `NetworkType.CONNECTED`.
   - В `SettingsStore` и вкладку «Настройки → Обновления» добавлены тумблер включения и выбор интервала (`2 / 4 / 6 / 12 / 24 ч`, по умолчанию `6 ч`).
   - `AnimeRepository.checkForNewEpisodes` обновляет `newEpisodesCount` в Room (без добавления лишних полок на Главной — бейджи отображаются в Hero-баннере, «Продолжить просмотр» и библиотеке), снимает `isSeriesCompleted` при выходе новой серии и уведомляет `WatchNextManager.updateWatchNext` для возврата тайтла в системный **Watch Next** (при завершении сериала, сбросе, скрытии или статусе «Брошено» запись удаляется через `WatchNextManager.removeWatchNext`).
2. **Глобальный поиск Android TV (`AnimeSearchSuggestProvider` + `GlobalSearchEngine`, #48)**:
   - Добавлен `res/xml/searchable.xml` (согласованный authority `${applicationId}.search` через `resValue` для `debug` и `release`) и зарегистрирован `ContentProvider` (`SUGGEST_URI_PATH_QUERY`) плюс `Intent.ACTION_SEARCH` в `AndroidManifest.xml` и `MainActivity`.
   - `GlobalSearchEngine` выполняет мгновенный поиск в Room (с регистронезависимым матчингом кириллицы в Kotlin вместо ASCII-only SQLite `LIKE`), параллельный онлайн-поиск по активным провайдерам с жёстким таймаутом `1800 мс` и дедупликацией по `compositeKey`, нормализованному названию и `shikimoriId` (при таймауте или ошибке сети сохраняются локальные совпадения и результаты быстрых провайдеров).
   - Возвращается `MatrixCursor` с `_ID`, `SUGGEST_COLUMN_TEXT_1`, `SUGGEST_COLUMN_TEXT_2`, `SUGGEST_COLUMN_RESULT_CARD_IMAGE`, `SUGGEST_COLUMN_INTENT_DATA` (`anistation://anime/{providerId}/{animeId}`) и `SUGGEST_COLUMN_INTENT_ACTION` (`ACTION_VIEW`).
3. **Резервное копирование и перенос JSON по Wi-Fi QR (`BackupManager` + `CompanionAuthServer`, #49)**:
   - Спроектирован версионированный формат `AniStationBackup` (`schemaVersion = 1`) с профилями (`profiles`, `activeProfileId`), `anime_watch_state`, `episode_progress`, `library_anime`, `anime_dubbing_preference` и безопасными настройками плеера/источников/фильтров озвучек/DoH/трекера; секретные поля сессии `yummyani.me` (`yummyAppToken`, `yummyUserToken`, `yummyUserId`, `yummyNickname`, `yummyAvatarUrl`) **строго исключены** из сериализации и не перезаписываются при импорте.
   - `CompanionAuthServer` (запускается только пока открыт QR-диалог) дополнен вкладкой «Бэкап» (`/#backup`) и маршрутами `GET /backup/export` (`anistation-backup-YYYY-MM-DD.json`), `POST /backup/preview` (валидация схемы и подсчёт профилей/истории/библиотеки/серий) и `POST /backup/import`.
   - Импорт выполняется атомарно в единой транзакции Room (`db.withTransaction`) в двух режимах: **«Объединить (по умолчанию)»** (добавление отсутствующих записей, конфликт по более новому `updatedAtMs`, для серий `isWatched = local || imported`) и **«Заменить полностью»** (с обязательным клиентским и серверным подтверждением `confirm=true`).
4. **Защита модальных TV-диалогов от зажатого `OK` (`Modifier.consumeStaleSelectKeyEvents`, #51)**:
   - В `TvComponents.kt` добавлен модификатор `consumeStaleSelectKeyEvents()` на корневой `Surface` `ContinueWatchingActionDialog`: до прихода свежего `KeyDown(repeatCount == 0)` любые повторные `KeyDown(repeatCount > 0)` и «сиротские» `KeyUp` клавиш выбора (`DPAD_CENTER`, `ENTER`, `NUMPAD_ENTER`) поглощаются, после чего обычные клики проходят без задержек.

## Последствия
- Схема Room остаётся на версии `6` (новые таблицы не потребовались; расширены DAO-запросы и индексно-совместимая выборка активных онгоингов).
- Все три системные интеграции и исправление D-pad защищены модульными, ContentProvider/WorkManager и Robolectric Compose TV тестами.
