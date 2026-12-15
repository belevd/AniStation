package com.anistation.tv.domain.provider

import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.ScheduleEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Central registry managing all configured anime catalog providers.
 * Supports enabling/disabling sources and cross-provider aggregation.
 */
class ProviderRegistry(
    providers: List<AnimeProvider>,
) {
    private val providerMap: LinkedHashMap<String, AnimeProvider> = linkedMapOf<String, AnimeProvider>().apply {
        providers.forEach { put(it.id, it) }
    }

    val allProviders: List<AnimeProvider>
        get() = providerMap.values.toList()

    fun get(id: String): AnimeProvider? = providerMap[id]

    fun getAccountSyncProvider(id: String): AccountSyncProvider? =
        providerMap[id] as? AccountSyncProvider

    fun activeProviders(enabledIds: Set<String>): List<AnimeProvider> {
        if (enabledIds.isEmpty()) return allProviders
        val filtered = allProviders.filter { it.id in enabledIds }
        return filtered.ifEmpty { allProviders }
    }

    suspend fun loadMergedHomeSections(enabledIds: Set<String>): List<CatalogSection> = coroutineScope {
        activeProviders(enabledIds).map { provider ->
            async {
                runCatching { provider.getHomeSections() }.getOrElse { emptyList() }
            }
        }.awaitAll().flatten()
    }

    suspend fun searchAcrossProviders(
        query: String,
        enabledIds: Set<String>,
    ): Map<AnimeProvider, List<AnimeItem>> = coroutineScope {
        activeProviders(enabledIds).map { provider ->
            async {
                val items = runCatching { provider.search(query) }.getOrElse { emptyList() }
                provider to items
            }
        }.awaitAll().toMap()
    }

    suspend fun loadMergedSchedule(enabledIds: Set<String>): Map<Int, List<ScheduleEntry>> = coroutineScope {
        val entries = activeProviders(enabledIds).map { provider ->
            async {
                runCatching { provider.getSchedule() }.getOrElse { emptyList() }
            }
        }.awaitAll().flatten()

        (1..7).associateWith { day ->
            entries.filter { it.dayOfWeek == day }
                .distinctBy { it.item.compositeKey }
        }
    }

    suspend fun findInOtherProviders(
        item: AnimeItem,
        enabledIds: Set<String>,
    ): List<Pair<AnimeProvider, AnimeItem>> = coroutineScope {
        activeProviders(enabledIds)
            .filter { it.id != item.providerId }
            .map { provider ->
                async {
                    val match = runCatching {
                        provider.findByExternalIds(
                            shikimoriId = item.shikimoriId,
                            anilibriaAlias = item.anilibriaAlias,
                            title = item.title,
                        )
                    }.getOrNull()
                    match?.let { provider to it }
                }
            }.awaitAll().filterNotNull()
    }
}
