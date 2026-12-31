package com.anistation.tv.data

import androidx.room.withTransaction
import com.anistation.tv.data.local.AnimeIdentityLinkEntity
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Persistent cross-provider identity store (ADR-0011).
 *
 * Maintains a transitive equivalence map between `(providerId, animeId)` pairs and a single
 * `canonicalId` (`shiki:<id>` > `libria:<alias>` > `raw:<providerId>:<animeId>`).
 */
class AnimeIdentityStore(
    private val db: AppDatabase,
) {
    private val dao = db.animeIdentityDao()

    val canonicalByProviderKeyFlow: Flow<Map<String, String>> = dao.observeAllLinks()
        .map { links ->
            buildMap(links.size) {
                for (link in links) {
                    put(AnimeIdentityLogic.providerKey(link.providerId, link.animeId), link.canonicalId)
                }
            }
        }
        .distinctUntilChanged()

    fun observeRelatedProviderRefs(
        providerId: String,
        animeId: String,
    ): Flow<List<Pair<String, String>>> = dao.observeAllLinks()
        .map { links ->
            val selfRef = providerId to animeId
            val selfLink = links.firstOrNull { it.providerId == providerId && it.animeId == animeId }
            val targetCanonical = selfLink?.canonicalId
                ?: AnimeIdentityLogic.effectiveShikimoriId(providerId, animeId, null)?.let { "shiki:$it" }
            if (targetCanonical == null) {
                listOf(selfRef)
            } else {
                val related = links.asSequence()
                    .filter { it.canonicalId == targetCanonical }
                    .map { it.providerId to it.animeId }
                    .toMutableList()
                if (selfRef !in related) {
                    related.add(0, selfRef)
                }
                related.distinct()
            }
        }
        .distinctUntilChanged()

    suspend fun getCanonicalByProviderKeyMap(): Map<String, String> =
        dao.getAllLinks().associate {
            AnimeIdentityLogic.providerKey(it.providerId, it.animeId) to it.canonicalId
        }

    suspend fun registerItem(
        item: AnimeItem,
        nowMs: Long = System.currentTimeMillis(),
    ): String = db.withTransaction {
        registerItemInTransaction(item, nowMs)
    }

    /**
     * Registers only items that carry cross-provider identifiers (`shikimoriId` or `anilibriaAlias`),
     * used opportunistically during catalog / home / search / schedule loads with zero extra network calls.
     */
    suspend fun registerInformativeItems(
        items: List<AnimeItem>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val informative = items.filter { item ->
            AnimeIdentityLogic.effectiveShikimoriId(item.providerId, item.id, item.shikimoriId) != null ||
                AnimeIdentityLogic.normalizeAlias(item.anilibriaAlias) != null
        }.distinctBy { it.providerId to it.id }
        if (informative.isEmpty()) return

        // Fast-path pre-check: avoid starting a Room write transaction (and triggering table
        // invalidations) when every informative item is already stored with identical link metadata.
        val existingByKey = dao.getAllLinks().associateBy { it.providerId to it.animeId }
        val needsWrite = informative.filter { item ->
            val existing = existingByKey[item.providerId to item.id] ?: return@filter true
            val itemShiki = AnimeIdentityLogic.effectiveShikimoriId(item.providerId, item.id, item.shikimoriId)
            val itemAlias = AnimeIdentityLogic.normalizeAlias(item.anilibriaAlias)
            val normTitle = AnimeIdentityLogic.normalizeTitle(item.title)
            val mergedShiki = itemShiki ?: existing.shikimoriId
            val mergedAlias = itemAlias ?: existing.anilibriaAlias
            val effectiveNormTitle = normTitle.ifBlank { existing.normalizedTitle }
            val effectiveYear = item.year ?: existing.year
            existing.shikimoriId != mergedShiki ||
                existing.anilibriaAlias != mergedAlias ||
                existing.normalizedTitle != effectiveNormTitle ||
                existing.year != effectiveYear
        }
        if (needsWrite.isEmpty()) return

        db.withTransaction {
            for (item in needsWrite) {
                registerItemInTransaction(item, nowMs)
            }
        }
    }

    /**
     * Explicitly links [primary] with matched [alternatives] from other providers (e.g. from
     * `findAlternativeSources`) under a single shared canonicalId.
     */
    suspend fun linkItems(
        primary: AnimeItem,
        alternatives: List<AnimeItem>,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val all = (listOf(primary) + alternatives).distinctBy { it.providerId to it.id }
        if (all.size == 1) return registerItem(primary, nowMs)

        return db.withTransaction {
            val registeredCanonicals = all.map { registerItemInTransaction(it, nowMs) }
            val links = all.mapNotNull { dao.getLink(it.providerId, it.id) }

            val mergedShiki = all.firstNotNullOfOrNull {
                AnimeIdentityLogic.effectiveShikimoriId(it.providerId, it.id, it.shikimoriId)
            } ?: links.firstNotNullOfOrNull { it.shikimoriId }

            val mergedAlias = all.firstNotNullOfOrNull {
                AnimeIdentityLogic.normalizeAlias(it.anilibriaAlias)
            } ?: links.firstNotNullOfOrNull { it.anilibriaAlias }

            var targetCanonical = AnimeIdentityLogic.canonicalId(
                providerId = primary.providerId,
                animeId = primary.id,
                shikimoriId = mergedShiki,
                anilibriaAlias = mergedAlias,
            )
            for (candidate in registeredCanonicals + links.map { it.canonicalId }) {
                targetCanonical = AnimeIdentityLogic.preferredCanonicalId(targetCanonical, candidate)
            }

            val allOldCanonicals = (registeredCanonicals + links.map { it.canonicalId }).distinct()
            for (oldCanonical in allOldCanonicals) {
                if (oldCanonical != targetCanonical) {
                    dao.relinkCanonicalId(
                        oldCanonicalId = oldCanonical,
                        newCanonicalId = targetCanonical,
                        shikimoriId = mergedShiki,
                        anilibriaAlias = mergedAlias,
                        updatedAtMs = nowMs,
                    )
                }
            }

            // Ensure every linked item carries the enriched external IDs too.
            for (link in dao.getLinksByCanonicalId(targetCanonical)) {
                val updatedShiki = link.shikimoriId ?: mergedShiki
                val updatedAlias = link.anilibriaAlias ?: mergedAlias
                if (updatedShiki != link.shikimoriId || updatedAlias != link.anilibriaAlias) {
                    dao.upsert(
                        link.copy(
                            shikimoriId = updatedShiki,
                            anilibriaAlias = updatedAlias,
                            updatedAtMs = maxOf(link.updatedAtMs, nowMs),
                        ),
                    )
                }
            }

            targetCanonical
        }
    }

    suspend fun resolveRelatedProviderRefs(
        providerId: String,
        animeId: String,
    ): List<Pair<String, String>> {
        val selfRef = providerId to animeId
        val link = dao.getLink(providerId, animeId)
        val canonicalId = link?.canonicalId
            ?: AnimeIdentityLogic.effectiveShikimoriId(providerId, animeId, null)?.let { "shiki:$it" }
            ?: return listOf(selfRef)

        val related = dao.getLinksByCanonicalId(canonicalId)
            .map { it.providerId to it.animeId }
            .toMutableList()
        if (selfRef !in related) {
            related.add(0, selfRef)
        }
        return related.distinct()
    }

    suspend fun resolveYummyAnimeId(
        providerId: String,
        animeId: String,
    ): String? {
        if (providerId == YummyAnimeProvider.ID) return animeId
        return resolveRelatedProviderRefs(providerId, animeId)
            .firstOrNull { it.first == YummyAnimeProvider.ID }
            ?.second
    }

    suspend fun resolveShikimoriId(
        providerId: String,
        animeId: String,
        hintShikimoriId: Int? = null,
    ): Int? {
        AnimeIdentityLogic.effectiveShikimoriId(providerId, animeId, hintShikimoriId)?.let { return it }
        val selfLink = dao.getLink(providerId, animeId) ?: return null
        selfLink.shikimoriId?.takeIf { it > 0 }?.let { return it }
        return dao.getLinksByCanonicalId(selfLink.canonicalId)
            .firstNotNullOfOrNull { it.shikimoriId?.takeIf { id -> id > 0 } }
    }

    private suspend fun registerItemInTransaction(
        item: AnimeItem,
        nowMs: Long,
    ): String {
        val itemShiki = AnimeIdentityLogic.effectiveShikimoriId(item.providerId, item.id, item.shikimoriId)
        val itemAlias = AnimeIdentityLogic.normalizeAlias(item.anilibriaAlias)
        val normTitle = AnimeIdentityLogic.normalizeTitle(item.title)

        val existingSelf = dao.getLink(item.providerId, item.id)
        val matchedLinks = buildList {
            existingSelf?.let { add(it) }
            if (itemShiki != null) addAll(dao.getLinksByShikimoriId(itemShiki))
            if (itemAlias != null) addAll(dao.getLinksByAnilibriaAlias(itemAlias))
            existingSelf?.shikimoriId?.takeIf { it != itemShiki }?.let { addAll(dao.getLinksByShikimoriId(it)) }
            existingSelf?.anilibriaAlias?.takeIf { it != itemAlias }?.let { addAll(dao.getLinksByAnilibriaAlias(it)) }
        }.distinctBy { it.providerId to it.animeId }

        val mergedShiki = itemShiki ?: matchedLinks.firstNotNullOfOrNull { it.shikimoriId }
        val mergedAlias = itemAlias ?: matchedLinks.firstNotNullOfOrNull { it.anilibriaAlias }

        var targetCanonical = AnimeIdentityLogic.canonicalId(
            providerId = item.providerId,
            animeId = item.id,
            shikimoriId = mergedShiki,
            anilibriaAlias = mergedAlias,
        )
        for (existing in matchedLinks) {
            targetCanonical = AnimeIdentityLogic.preferredCanonicalId(targetCanonical, existing.canonicalId)
        }

        val oldCanonicals = matchedLinks.map { it.canonicalId }.distinct()
        for (oldCanonical in oldCanonicals) {
            if (oldCanonical != targetCanonical) {
                dao.relinkCanonicalId(
                    oldCanonicalId = oldCanonical,
                    newCanonicalId = targetCanonical,
                    shikimoriId = mergedShiki,
                    anilibriaAlias = mergedAlias,
                    updatedAtMs = nowMs,
                )
            }
        }

        val entity = AnimeIdentityLinkEntity(
            providerId = item.providerId,
            animeId = item.id,
            canonicalId = targetCanonical,
            shikimoriId = mergedShiki,
            anilibriaAlias = mergedAlias,
            normalizedTitle = normTitle.ifBlank { existingSelf?.normalizedTitle.orEmpty() },
            year = item.year ?: existingSelf?.year,
            updatedAtMs = maxOf(nowMs, existingSelf?.updatedAtMs ?: 0L),
        )
        val unchanged = existingSelf != null &&
            existingSelf.canonicalId == entity.canonicalId &&
            existingSelf.shikimoriId == entity.shikimoriId &&
            existingSelf.anilibriaAlias == entity.anilibriaAlias &&
            existingSelf.normalizedTitle == entity.normalizedTitle &&
            existingSelf.year == entity.year
        if (!unchanged) {
            dao.upsert(entity)
        }
        return targetCanonical
    }
}
