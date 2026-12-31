package com.anistation.tv.data

import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class CachedAnimeItemDto(
    val providerId: String,
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val posterUrl: String = "",
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val episodesAired: Int? = null,
    val episodesTotal: Int? = null,
    val status: String? = null,
    val type: String? = null,
    val genres: List<String> = emptyList(),
    val description: String = "",
    val shikimoriId: Int? = null,
    val anilibriaAlias: String? = null,
    val kinopoiskId: Int? = null,
)

@Serializable
private data class CachedCatalogSectionDto(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val providerId: String,
    val items: List<CachedAnimeItemDto> = emptyList(),
)

@Serializable
private data class CachedHomeSnapshotDto(
    val schemaVersion: Int = SCHEMA_VERSION,
    val cacheKey: String,
    val savedAtMs: Long,
    val sections: List<CachedCatalogSectionDto> = emptyList(),
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

/**
 * Lightweight stale-while-revalidate disk snapshot for unified Home shelves.
 * Lets Home render cached shelves in <30ms on cold start while fresh network data loads silently.
 */
internal class HomeSectionsDiskCache(
    private val cacheDir: File?,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private fun snapshotFile(): File? = cacheDir?.let { File(it, FILE_NAME) }

    suspend fun read(
        expectedCacheKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<CatalogSection>? = withContext(Dispatchers.IO) {
        val file = snapshotFile() ?: return@withContext null
        if (!file.exists()) return@withContext null
        runCatching {
            val dto = json.decodeFromString<CachedHomeSnapshotDto>(file.readText(Charsets.UTF_8))
            if (dto.schemaVersion != CachedHomeSnapshotDto.SCHEMA_VERSION) return@runCatching null
            if (dto.cacheKey != expectedCacheKey) return@runCatching null
            if (nowMs - dto.savedAtMs !in 0L until maxAgeMs) return@runCatching null
            dto.sections
                .map { sec ->
                    CatalogSection(
                        id = sec.id,
                        title = sec.title,
                        subtitle = sec.subtitle,
                        providerId = sec.providerId,
                        items = sec.items.map { it.toDomain() },
                    )
                }
                .takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    suspend fun write(
        cacheKey: String,
        sections: List<CatalogSection>,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        val file = snapshotFile() ?: return@withContext
        if (sections.isEmpty()) return@withContext
        runCatching {
            file.parentFile?.mkdirs()
            val dto = CachedHomeSnapshotDto(
                cacheKey = cacheKey,
                savedAtMs = nowMs,
                sections = sections.map { sec ->
                    CachedCatalogSectionDto(
                        id = sec.id,
                        title = sec.title,
                        subtitle = sec.subtitle,
                        providerId = sec.providerId,
                        items = sec.items.map { it.toDto() },
                    )
                },
            )
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(json.encodeToString(dto), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun clear() {
        runCatching { snapshotFile()?.delete() }
    }

    private fun AnimeItem.toDto(): CachedAnimeItemDto = CachedAnimeItemDto(
        providerId = providerId,
        id = id,
        title = title,
        originalTitle = originalTitle,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = year,
        rating = rating,
        episodesAired = episodesAired,
        episodesTotal = episodesTotal,
        status = status,
        type = type,
        genres = genres,
        description = description,
        shikimoriId = shikimoriId,
        anilibriaAlias = anilibriaAlias,
        kinopoiskId = kinopoiskId,
    )

    private fun CachedAnimeItemDto.toDomain(): AnimeItem = AnimeItem(
        providerId = providerId,
        id = id,
        title = title,
        originalTitle = originalTitle,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = year,
        rating = rating,
        episodesAired = episodesAired,
        episodesTotal = episodesTotal,
        status = status,
        type = type,
        genres = genres,
        description = description,
        shikimoriId = shikimoriId,
        anilibriaAlias = anilibriaAlias,
        kinopoiskId = kinopoiskId,
    )

    companion object {
        private const val FILE_NAME = "unified_home_v1.json"
        private const val DEFAULT_MAX_AGE_MS = 24L * 60L * 60L * 1000L
    }
}
