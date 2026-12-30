package com.anistation.tv.ui.navigation

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.anistation.tv.data.AggregatedDetailsEnrichment
import com.anistation.tv.data.remote.JikanAnimeMetadata
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.CatalogSort
import com.anistation.tv.domain.model.CatalogStatus
import com.anistation.tv.domain.model.CatalogType
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.ui.screens.HeroSlide
import java.util.Calendar

enum class YearFilterPreset(val label: String, val range: Pair<Int?, Int?>) {
    ALL("Все годы", null to null),
    Y2026("2026", 2026 to 2026),
    Y2025("2025", 2025 to 2025),
    Y2024("2024", 2024 to 2024),
    Y2020_2023("2020–2023", 2020 to 2023),
    BEFORE_2020("До 2020", null to 2019),
}

enum class LibraryTabSelection(val label: String) {
    HISTORY("История"),
    WATCHING("Смотрю"),
    PLANNED("В планах"),
    COMPLETED("Просмотрено"),
    DROPPED("Брошено"),
    FAVORITE("Избранное"),
}

enum class LibrarySort(val labelRu: String) {
    RECENT("По дате"),
    RATING("По рейтингу"),
    TITLE("По названию"),
}

enum class SettingsTabSelection(val label: String) {
    ACCOUNT("Аккаунт"),
    PLAYER("Плеер"),
    PROVIDERS("Источники"),
    NETWORK("Сеть"),
    UPDATES("Обновления"),
}

@Stable
class HomeTabState {
    var selectedProviderFilter by mutableStateOf<String?>(null)
    var sections by mutableStateOf<List<CatalogSection>>(emptyList())
    var heroSlides by mutableStateOf<List<HeroSlide>>(emptyList())
    var heroSlideIndex by mutableIntStateOf(0)
    var heroItem by mutableStateOf<AnimeItem?>(null)
    var isLoading by mutableStateOf(false)
    var errorMsg by mutableStateOf<String?>(null)
    var hasLoadedOnce by mutableStateOf(false)
    var lastLoadedSignature by mutableStateOf<String?>(null)
    var lastFocusedKey by mutableStateOf<String?>(null)
    val listState = LazyListState()
    val rowStates = mutableMapOf<String, LazyListState>()

    fun rowStateFor(sectionKey: String): LazyListState =
        rowStates.getOrPut(sectionKey) { LazyListState() }
}

@Stable
class CatalogTabState {
    var selectedProviderId by mutableStateOf("yummy")
    var usedFallback by mutableStateOf(false)
    var sort by mutableStateOf(CatalogSort.POPULAR)
    var status by mutableStateOf(CatalogStatus.ALL)
    var selectedType by mutableStateOf(CatalogType.ALL)
    var selectedYearPreset by mutableStateOf(YearFilterPreset.ALL)
    var genres by mutableStateOf<List<GenreOption>>(emptyList())
    var genresLoadedForProvider by mutableStateOf<String?>(null)
    var selectedGenre by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(0)
    var items by mutableStateOf<List<AnimeItem>>(emptyList())
    var isLoading by mutableStateOf(false)
    var errorMsg by mutableStateOf<String?>(null)
    var lastFilterSignature by mutableStateOf<String?>(null)
    var lastFocusedKey by mutableStateOf<String?>(null)
    val listState = LazyListState()
}

@Stable
class SearchTabState {
    var query by mutableStateOf("")
    var isSearching by mutableStateOf(false)
    var unifiedResults by mutableStateOf<List<AnimeItem>>(emptyList())
    var resultsByProvider by mutableStateOf<Map<AnimeProvider, List<AnimeItem>>>(emptyMap())
    var errorMsg by mutableStateOf<String?>(null)
    var hasSearched by mutableStateOf(false)
    var lastFocusedKey by mutableStateOf<String?>(null)
    val listState = LazyListState()
    val rowStates = mutableMapOf<String, LazyListState>()

    fun rowStateFor(providerId: String): LazyListState =
        rowStates.getOrPut(providerId) { LazyListState() }
}

@Stable
class LibraryTabState {
    var selectedTab by mutableStateOf(LibraryTabSelection.HISTORY)
    var sort by mutableStateOf(LibrarySort.RECENT)
    var onlyWithNewEpisodes by mutableStateOf(false)
    var lastFocusedKey by mutableStateOf<String?>(null)
    val listState = LazyListState()
}

@Stable
class ScheduleTabState {
    var selectedDay by mutableIntStateOf(todayIsoDayOfWeek())
    var scheduleByDay by mutableStateOf<Map<Int, List<ScheduleEntry>>>(emptyMap())
    var isLoading by mutableStateOf(false)
    var errorMsg by mutableStateOf<String?>(null)
    var hasLoadedOnce by mutableStateOf(false)
    var lastFocusedKey by mutableStateOf<String?>(null)
    val listState = LazyListState()

    companion object {
        fun todayIsoDayOfWeek(): Int = when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            Calendar.SUNDAY -> 7
            else -> 1
        }
    }
}

@Stable
class DetailsScreenState {
    var details by mutableStateOf<AnimeDetails?>(null)
    var jikanMetadata by mutableStateOf<JikanAnimeMetadata?>(null)
    var aggregatedEnrichment by mutableStateOf<AggregatedDetailsEnrichment?>(null)
    var isLoadingExtraSources by mutableStateOf(false)
    var aggregatedForKey by mutableStateOf<String?>(null)
    var selectedGroupIndex by mutableIntStateOf(0)
    var selectedChunkIndex by mutableIntStateOf(0)
    var restoredFromWatchState by mutableStateOf(false)
    var lastAppliedDubbingSignature by mutableStateOf<String?>(null)
    var lastFocusedEpisodeKey by mutableStateOf<String?>(null)
    val listState = LazyListState()
}

@Stable
class SettingsTabState {
    var selectedTab by mutableStateOf(SettingsTabSelection.ACCOUNT)
    var focusDownloadUpdateOnEnter by mutableStateOf(false)
    val listStates = mutableMapOf<SettingsTabSelection, LazyListState>()

    fun listStateFor(tab: SettingsTabSelection): LazyListState =
        listStates.getOrPut(tab) { LazyListState() }
}

@Stable
class NavigationStateStore {
    val home = HomeTabState()
    val catalog = CatalogTabState()
    val search = SearchTabState()
    val library = LibraryTabState()
    val schedule = ScheduleTabState()
    val settings = SettingsTabState()
    private val detailsCache = LinkedHashMap<String, DetailsScreenState>()

    fun detailsStateFor(providerId: String, animeId: String): DetailsScreenState {
        val key = "$providerId:$animeId"
        return detailsCache.getOrPut(key) {
            if (detailsCache.size >= 24) {
                val oldestKey = detailsCache.keys.firstOrNull()
                if (oldestKey != null) detailsCache.remove(oldestKey)
            }
            DetailsScreenState()
        }
    }
}
