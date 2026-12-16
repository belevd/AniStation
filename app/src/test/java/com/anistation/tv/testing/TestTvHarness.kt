package com.anistation.tv.testing

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.remote.JikanMetadataService
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.io.IOException
import java.nio.file.Files

class FakeAnimeProvider(
    override val id: String = "yummy",
    override val displayName: String = "YummyAnime (Test)",
    override val shortBadge: String = "YUMMY",
    override val description: String = "Deterministic offline test provider",
    override val accentColorHex: Long = 0xFFFF4F6D,
) : AnimeProvider {

    @Volatile
    var failHomeWith: Throwable? = null

    @Volatile
    var homeSections: List<CatalogSection> = defaultSections(id)

    @Volatile
    var catalogItems: List<AnimeItem> = defaultItems(id)

    @Volatile
    var detailsById: Map<String, AnimeDetails> = defaultDetailsMap(id)

    @Volatile
    var scheduleEntries: List<ScheduleEntry> = defaultSchedule(id)

    @Volatile
    var genres: List<GenreOption> = listOf(
        GenreOption("action", "Экшен"),
        GenreOption("fantasy", "Фэнтези"),
        GenreOption("adventure", "Приключения"),
    )

    override suspend fun getHomeSections(): List<CatalogSection> {
        failHomeWith?.let { throw it }
        return homeSections
    }

    override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> {
        return catalogItems
    }

    override suspend fun search(query: String, page: Int): List<AnimeItem> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return catalogItems.filter {
            it.title.lowercase().contains(needle) ||
                it.originalTitle.orEmpty().lowercase().contains(needle)
        }
    }

    override suspend fun getAnimeDetails(animeId: String): AnimeDetails {
        return detailsById[animeId] ?: throw IOException("Anime $animeId not found in fake provider")
    }

    override suspend fun resolveStream(episode: EpisodeSource): StreamResolution {
        return StreamResolution.Direct(
            streams = listOf(
                VideoStream(
                    qualityLabel = "1080p",
                    qualityRank = 1080,
                    url = "https://example.invalid/stream/${episode.id}.m3u8",
                    isHls = true,
                ),
            ),
        )
    }

    override suspend fun getSchedule(): List<ScheduleEntry> = scheduleEntries

    override suspend fun getGenres(): List<GenreOption> = genres

    companion object {
        fun defaultItems(providerId: String): List<AnimeItem> = listOf(
            AnimeItem(
                providerId = providerId,
                id = "frieren",
                title = "Провожающая в последний путь Фрирен",
                originalTitle = "Sousou no Frieren",
                year = 2023,
                rating = 9.1,
                episodesAired = 28,
                episodesTotal = 28,
                status = "Вышел",
                type = "ТВ-сериал",
                genres = listOf("Фэнтези", "Приключения"),
                description = "Эльфийка-маг путешествует после победы над Королём Демонов.",
            ),
            AnimeItem(
                providerId = providerId,
                id = "one-piece",
                title = "Ван-Пис",
                originalTitle = "One Piece",
                year = 1999,
                rating = 8.9,
                episodesAired = 120,
                episodesTotal = 120,
                status = "Онгоинг",
                type = "ТВ-сериал",
                genres = listOf("Экшен", "Приключения"),
                description = "Приключения команды Соломенной Шляпы на Гранд Лайн.",
            ),
            AnimeItem(
                providerId = providerId,
                id = "jjk",
                title = "Магическая битва",
                originalTitle = "Jujutsu Kaisen",
                year = 2020,
                rating = 8.7,
                episodesAired = 24,
                episodesTotal = 24,
                status = "Вышел",
                type = "ТВ-сериал",
                genres = listOf("Экшен", "Фэнтези"),
                description = "Школьник поглощает проклятый артефакт и поступает в магический техникум.",
            ),
        )

        fun defaultSections(providerId: String): List<CatalogSection> {
            val items = defaultItems(providerId)
            return listOf(
                CatalogSection(
                    id = "$providerId-popular",
                    title = "Популярное сейчас",
                    subtitle = "Тестовая подборка",
                    providerId = providerId,
                    items = items,
                ),
                CatalogSection(
                    id = "$providerId-ongoing",
                    title = "Свежие онгоинги",
                    subtitle = "Обновляется ежедневно",
                    providerId = providerId,
                    items = items.reversed(),
                ),
            )
        }

        fun defaultSchedule(providerId: String): List<ScheduleEntry> {
            val items = defaultItems(providerId)
            return (1..7).map { day ->
                ScheduleEntry(
                    dayOfWeek = day,
                    item = items[(day - 1) % items.size],
                    nextEpisodeNumber = day + 10,
                )
            }
        }

        fun defaultDetailsMap(providerId: String): Map<String, AnimeDetails> {
            val items = defaultItems(providerId)
            val frieren = items[0]
            val onePiece = items[1]
            val jjk = items[2]

            fun episodes(prefix: String, count: Int, translation: String): List<EpisodeSource> =
                (1..count).map { ep ->
                    EpisodeSource(
                        id = "${prefix}_ep_$ep",
                        numberSort = ep.toDouble(),
                        numberLabel = ep.toString(),
                        title = "Серия $ep",
                        durationSec = 1440,
                        translationName = translation,
                        playerName = "Kodik",
                    )
                }

            return mapOf(
                frieren.id to AnimeDetails(
                    item = frieren,
                    studios = listOf("Madhouse"),
                    ageRating = "12+",
                    episodeGroups = listOf(
                        EpisodeGroup(
                            id = "dub-anilibria",
                            translationName = "AniLibria",
                            playerName = "Kodik",
                            episodes = episodes("frieren_libria", 12, "AniLibria"),
                        ),
                        EpisodeGroup(
                            id = "dub-anidub",
                            translationName = "AniDUB",
                            playerName = "Kodik",
                            episodes = episodes("frieren_dub", 12, "AniDUB"),
                        ),
                    ),
                ),
                onePiece.id to AnimeDetails(
                    item = onePiece,
                    studios = listOf("Toei Animation"),
                    ageRating = "12+",
                    episodeGroups = listOf(
                        EpisodeGroup(
                            id = "op-shiza",
                            translationName = "SHIZA Project",
                            playerName = "Kodik",
                            episodes = episodes("op_shiza", 120, "SHIZA Project"),
                        ),
                        EpisodeGroup(
                            id = "op-subs",
                            translationName = "Субтитры",
                            playerName = "Kodik",
                            episodes = episodes("op_subs", 120, "Субтитры"),
                        ),
                    ),
                ),
                jjk.id to AnimeDetails(
                    item = jjk,
                    studios = listOf("MAPPA"),
                    ageRating = "16+",
                    episodeGroups = listOf(
                        EpisodeGroup(
                            id = "jjk-libria",
                            translationName = "AniLibria",
                            playerName = "Kodik",
                            episodes = episodes("jjk_libria", 24, "AniLibria"),
                        ),
                    ),
                ),
            )
        }
    }
}

class TestTvHarness(
    context: Context,
    val primaryProvider: FakeAnimeProvider = FakeAnimeProvider(id = "yummy", displayName = "YummyAnime"),
    extraProviders: List<AnimeProvider> = emptyList(),
) : AutoCloseable {
    private val tempDir: File = Files.createTempDirectory("anistation-test-ds-").toFile()
    private val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AppDatabase = Room.inMemoryDatabaseBuilder(
        context,
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    val settingsStore: SettingsStore = SettingsStore(
        PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { File(tempDir, "test_settings.preferences_pb") },
        ),
    )

    val registry: ProviderRegistry = ProviderRegistry(listOf(primaryProvider) + extraProviders)

    @Volatile
    var latestReleaseResult: Result<ReleaseUpdateInfo> = Result.failure(IOException("Offline in tests"))

    @Volatile
    var jikanJsonHandler: suspend (url: String) -> Pair<Int, JsonElement?> = { 503 to null }

    @Volatile
    var onWatchNextUpdate: ((AnimeItem, EpisodeSource, Long, Long, Boolean) -> Unit)? = null

    @Volatile
    var onWatchNextRemove: ((String) -> Unit)? = null

    val jikanMetadataService: JikanMetadataService = JikanMetadataService(
        cacheDao = database.jikanCacheDao(),
        fetchJson = { url -> jikanJsonHandler(url) },
        minRequestIntervalMs = 0L,
    )

    val repository: AnimeRepository = AnimeRepository(
        registry = registry,
        db = database,
        settingsStore = settingsStore,
        onWatchNextUpdate = { anime, ep, pos, dur, completed ->
            onWatchNextUpdate?.invoke(anime, ep, pos, dur, completed)
        },
        onWatchNextRemove = { compositeKey ->
            onWatchNextRemove?.invoke(compositeKey)
        },
        checkLatestRelease = { latestReleaseResult },
        jikanMetadataService = jikanMetadataService,
    )

    override fun close() {
        database.close()
        dataStoreScope.cancel()
        tempDir.deleteRecursively()
    }
}
