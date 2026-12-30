package com.anistation.tv.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.height
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.player.InPlayerEpisodeDrawer
import com.anistation.tv.player.PlaybackRequest
import com.anistation.tv.player.PlayerNextEpisodeCountdownCard
import com.anistation.tv.player.buildManualNextEpisodeButtonLabel
import com.anistation.tv.testing.FakeAnimeProvider
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.navigation.DetailsScreenState
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.navigation.SearchTabState
import com.anistation.tv.ui.screens.DetailsScreen
import com.anistation.tv.ui.screens.HeroSlide
import com.anistation.tv.ui.screens.HomeHeroLogic
import com.anistation.tv.ui.screens.HomeScreen
import com.anistation.tv.ui.screens.SearchScreen
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    sdk = [34],
    qualifiers = "w960dp-h540dp-television-xhdpi",
)
class TvMilestone180Test {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var harness: TestTvHarness

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val extraLibria = FakeAnimeProvider(
            id = "anilibria",
            displayName = "AniLibria",
            shortBadge = "LIBRIA",
            accentColorHex = 0xFFE84A5F,
        ).apply {
            val libriaOne = AnimeItem(
                providerId = "anilibria",
                id = "solo-1",
                title = "Поднятие уровня в одиночку",
                originalTitle = "Solo Leveling",
            )
            homeSections = listOf(
                CatalogSection(
                    id = "libria_rel",
                    title = "Новые серии AniLibria",
                    providerId = "anilibria",
                    items = listOf(libriaOne),
                ),
            )
            catalogItems = listOf(libriaOne)
        }
        harness = TestTvHarness(app, extraProviders = listOf(extraLibria))
    }

    @After
    fun tearDown() {
        runCatching { composeRule.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED) }
        runCatching { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync() }
        Thread.sleep(60)
        harness.close()
    }

    private fun seedFrierenAndJjkForHome(): Pair<AnimeItem, AnimeItem> {
        val frieren = AnimeItem(
            providerId = "yummy",
            id = "frieren",
            title = "Провожающая в последний путь Фрирен",
            originalTitle = "Sousou no Frieren",
            year = 2023,
            rating = 9.1,
            episodesTotal = 28,
            genres = listOf("Фэнтези", "Драма"),
            description = "Путешествие эльфийки после победы над Королём демонов.",
            shikimoriId = 52991,
        )
        val jjk = AnimeItem(
            providerId = "yummy",
            id = "jjk",
            title = "Магическая битва",
            originalTitle = "Jujutsu Kaisen",
            year = 2020,
            rating = 8.6,
            episodesTotal = 24,
            genres = listOf("Экшен", "Фэнтези"),
            description = "Проклятия и маги сражаются в Токио.",
            shikimoriId = 40748,
        )
        val episodes = (1..12).map { ep ->
            EpisodeSource(
                id = "fr_$ep",
                numberSort = ep.toDouble(),
                numberLabel = ep.toString(),
                title = "Серия Фрирен $ep",
                iframeUrl = "https://kodik.example/fr/$ep",
                translationName = "AniLibria",
                playerName = "Kodik",
            )
        }
        harness.primaryProvider.homeSections = listOf(
            CatalogSection(
                id = "popular",
                title = "Популярное сейчас",
                providerId = "yummy",
                items = listOf(jjk, frieren),
            ),
        )
        harness.primaryProvider.catalogItems = listOf(frieren, jjk)
        harness.primaryProvider.detailsById = mapOf(
            "frieren" to AnimeDetails(
                item = frieren,
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "anilibria",
                        translationName = "AniLibria",
                        playerName = "Kodik",
                        episodes = episodes,
                    ),
                ),
            ),
            "jjk" to AnimeDetails(item = jjk),
        )
        return frieren to jjk
    }

    @Test
    fun homeHeroBanner_sourceFilterAboveFixedHeightBanner_switchesSlides_newEpisodeAndPlannedToggle() {
        seedFrierenAndJjkForHome()
        runBlocking {
            harness.database.watchHistoryDao().upsertAnimeWatchState(
                AnimeWatchStateEntity(
                    compositeKey = "yummy:frieren",
                    providerId = "yummy",
                    animeId = "frieren",
                    title = "Провожающая в последний путь Фрирен",
                    posterUrl = "",
                    lastEpisodeId = "fr_10",
                    lastEpisodeNumber = "10",
                    lastEpisodeSort = 10.0,
                    lastTranslationName = "AniLibria",
                    lastPlayerName = "Kodik",
                    lastRemoteVideoId = null,
                    positionMs = 1_400_000L,
                    durationMs = 1_440_000L,
                    isCompleted = true,
                    updatedAtMs = 5_000L,
                    knownEpisodesCount = 10,
                    newEpisodesCount = 2,
                    isSeriesCompleted = false,
                    isDismissedFromContinueWatching = false,
                ),
            )
        }

        val homeState = HomeTabState()
        var playedRequest: PlaybackRequest? = null

        composeRule.setContent {
            AniStationTheme {
                HomeScreen(
                    repository = harness.repository,
                    state = homeState,
                    onOpenAnime = { _, _ -> },
                    onPlay = { playedRequest = it },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("home_hero_new_episode_badge").fetchSemanticsNodes().isNotEmpty()
        }

        // Unified Home renders fixed-220dp HeroBanner at the very top without provider switcher clutter
        val heroBounds = composeRule.onNodeWithTag("home_hero_banner").getUnclippedBoundsInRoot()
        assertTrue(
            "Hero banner height (${heroBounds.height}) must match 220.dp",
            abs(heroBounds.height.value - HomeHeroLogic.HERO_HEIGHT_DP.toFloat()) <= 2f,
        )

        // Slide 0 is NewEpisode (+2 нов. · Вышла серия 12)
        composeRule.onNodeWithTag("home_hero_new_episode_badge").assertIsDisplayed()
        composeRule.onNodeWithText("+2 нов. · Вышла серия 12").assertIsDisplayed()
        composeRule.onNodeWithTag("home_hero_title").assertTextEquals("Провожающая в последний путь Фрирен")

        // Focusing lower shelf card must NOT overwrite hero banner
        composeRule.onNodeWithTag("home_poster_yummy:jjk").requestFocus()
        composeRule.waitForIdle()
        assertEquals(0, homeState.heroSlideIndex)
        assertEquals("yummy:frieren", homeState.heroSlides.firstOrNull()?.key)
        assertEquals("Focusing shelf card must not overwrite hero banner", "yummy:frieren", homeState.heroItem?.compositeKey)

        // Scroll back to top of Home LazyColumn and verify hero banner + direct play still show Frieren
        composeRule.runOnIdle {
            runBlocking { homeState.listState.scrollToItem(0) }
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("home_hero_title").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("home_hero_title").assertTextEquals("Провожающая в последний путь Фрирен")

        // Switch hero slide forward to recommendation ("Магическая битва") and toggle "В планы" <-> "✓ В планах"
        composeRule.onNodeWithTag("home_hero_next_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            homeState.heroSlides.getOrNull(homeState.heroSlideIndex) is HeroSlide.Recommendation
        }
        assertEquals(1, homeState.heroSlideIndex)
        assertEquals(listOf("yummy:frieren", "yummy:jjk", "anilibria:solo-1"), homeState.heroSlides.map { it.key })
        composeRule.onNodeWithTag("home_hero_title").assertTextEquals("Магическая битва")
        composeRule.onNodeWithText("В планы").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("✓ В планах").fetchSemanticsNodes().isNotEmpty()
        }
        val plannedInDb = runBlocking { harness.database.libraryDao().getEntry("yummy:jjk") }
        assertEquals(WatchListType.PLANNED.name, plannedInDb?.listType)

        composeRule.onNodeWithTag("home_hero_secondary_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("В планы").fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(runBlocking { harness.database.libraryDao().getEntry("yummy:jjk") })

        // Switch back to NewEpisode slide and verify direct Watch launches episode 12 without Details
        composeRule.onNodeWithTag("home_hero_prev_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            homeState.heroSlides.getOrNull(homeState.heroSlideIndex) is HeroSlide.NewEpisode
        }
        composeRule.onNodeWithTag("home_hero_watch_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { playedRequest != null }
        assertEquals("12", playedRequest!!.episodes[playedRequest!!.startIndex].numberLabel)

        // Unified home merges standard "Популярное" shelves into unified_popular and keeps custom shelves deduplicated
        assertTrue(homeState.sections.any { it.id == "unified_popular" })
        val allHomeItemIds = homeState.sections.flatMap { it.items }.map { it.id }
        assertTrue(allHomeItemIds.contains("solo-1"))
        assertTrue(allHomeItemIds.contains("jjk"))
    }

    @Test
    fun searchScreen_historyChipsClearAndQrCompanionExecutesSearchWhileKeepingDialogOpen() {
        val frieren = AnimeItem("yummy", "frieren", "Провожающая в последний путь Фрирен")
        val bleach = AnimeItem("yummy", "bleach", "Блич")
        harness.primaryProvider.catalogItems = listOf(frieren, bleach)
        runBlocking {
            harness.settingsStore.addSearchHistory("Блич")
            harness.settingsStore.addSearchHistory("Фрирен")
        }

        val searchState = SearchTabState()
        composeRule.setContent {
            AniStationTheme {
                SearchScreen(
                    repository = harness.repository,
                    state = searchState,
                    isTopLayer = true,
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("search_history_section").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("search_history_chip_Фрирен").assertIsDisplayed()
        composeRule.onNodeWithTag("search_history_chip_Блич").assertIsDisplayed()

        // Uniform 56.dp search bar row height guardrail includes QR button
        val inputBounds = composeRule.onNodeWithTag("search_input").getUnclippedBoundsInRoot()
        val qrBtnBounds = composeRule.onNodeWithTag("search_qr_button").getUnclippedBoundsInRoot()
        assertTrue(abs(inputBounds.height.value - qrBtnBounds.height.value) <= 2f)

        // Open QR search dialog -> CompanionAuthServer starts dynamically
        composeRule.onNodeWithTag("search_qr_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("search_qr_dialog").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("search_qr_url").fetchSemanticsNodes().isNotEmpty()
        }

        val urlNode = composeRule.onNodeWithTag("search_qr_url").fetchSemanticsNode()
        val fullUrl = urlNode.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            .joinToString("") { it.text }
        assertTrue("Expected /search suffix in QR URL, got '$fullUrl'", fullUrl.endsWith("/search"))
        val baseUrl = fullUrl.removeSuffix("/search")

        // Phone submits POST /search-query on background thread so Compose Main looper stays responsive
        val postCode = AtomicInteger(-1)
        val postError = AtomicReference<Throwable?>(null)
        thread(isDaemon = true) {
            runCatching {
                val conn = (URL("$baseUrl/search-query").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connectTimeout = 5_000
                    readTimeout = 5_000
                }
                conn.outputStream.use { it.write("""{"query":"Фрирен"}""".toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                conn.inputStream.bufferedReader().use { it.readText() }
                postCode.set(code)
            }.onFailure { postError.set(it) }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            postError.get() != null || (
                postCode.get() == 200 &&
                    composeRule.onAllNodesWithTag("search_qr_status").fetchSemanticsNodes().isNotEmpty() &&
                    searchState.resultsByProvider.values.flatten().any { it.id == "frieren" }
                )
        }
        postError.get()?.let { throw it }
        assertEquals(200, postCode.get())
        // Dialog remains open for corrections until user taps "Показать результаты"
        composeRule.onNodeWithTag("search_qr_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("search_qr_show_results_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("search_qr_dialog").fetchSemanticsNodes().isEmpty()
        }

        // Clear search history removes chips & persisted DataStore entries
        composeRule.onNodeWithTag("search_history_clear").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("search_history_section").fetchSemanticsNodes().isEmpty()
        }
        assertTrue(runBlocking { harness.settingsStore.current().searchHistory.isEmpty() })
    }

    @Test
    fun detailsScreen_episodeTitles_jikanFillersRecaps_andHidesTrailerWhenNoClient() {
        val frieren = AnimeItem(
            providerId = "yummy",
            id = "frieren",
            title = "Провожающая в последний путь Фрирен",
            originalTitle = "Sousou no Frieren",
            shikimoriId = 52991,
        )
        harness.primaryProvider.detailsById = mapOf(
            "frieren" to AnimeDetails(
                item = frieren,
                trailerUrl = "https://youtu.be/ZEkwCGJ3o7M",
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "kodik",
                        translationName = "SHIZA Project",
                        playerName = "Kodik",
                        episodes = listOf(
                            EpisodeSource("k1", 1.0, "1", title = null),
                            EpisodeSource("k2", 2.0, "2", title = null),
                            EpisodeSource("k3", 3.0, "3", title = null),
                            EpisodeSource("k4", 4.0, "4", title = null),
                        ),
                    ),
                    EpisodeGroup(
                        id = "libria",
                        translationName = "AniLibria",
                        playerName = "AniLibria",
                        episodes = listOf(
                            EpisodeSource("l1", 1.0, "1", title = "Конец путешествия"),
                            EpisodeSource("l2", 2.0, "2", title = null),
                            EpisodeSource("l3", 3.0, "3", title = null),
                            EpisodeSource("l4", 4.0, "4", title = null),
                        ),
                    ),
                ),
            ),
        )
        harness.jikanJsonHandler = { url ->
            if (url.contains("/anime/52991/episodes")) {
                200 to NetworkHelper.json.parseToJsonElement(
                    """
                    {
                      "pagination": { "has_next_page": false, "last_visible_page": 1 },
                      "data": [
                        { "mal_id": 1, "title": "The Journey's End", "filler": false, "recap": false },
                        { "mal_id": 2, "title": "It Didn't Have to Be Magic...", "filler": false, "recap": false },
                        { "mal_id": 3, "title": "Killing Magic", "filler": true, "recap": false },
                        { "mal_id": 4, "title": "Special Recap", "filler": false, "recap": true }
                      ]
                    }
                    """.trimIndent(),
                )
            } else {
                404 to null
            }
        }

        val detailsState = DetailsScreenState()
        composeRule.setContent {
            AniStationTheme {
                DetailsScreen(
                    providerId = "yummy",
                    animeId = "frieren",
                    repository = harness.repository,
                    onBack = {},
                    onPlay = {},
                    onOpenAnime = { _, _ -> },
                    savedState = detailsState,
                )
            }
        }

        // Wait for Russian provider title propagation + Jikan fallback titles & filler/recap tags
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Конец путешествия").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Killing Magic").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Филлер").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Рекап").fetchSemanticsNodes().isNotEmpty()
        }

        // Priority 1 Russian title kept instead of Jikan English title on episode 1
        composeRule.onNodeWithText("Конец путешествия").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("The Journey's End").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("It Didn't Have to Be Magic...").assertIsDisplayed()
        composeRule.onNodeWithText("Филлер").assertIsDisplayed()
        composeRule.onNodeWithText("Рекап").assertIsDisplayed()

        // No external video handler registered -> trailer button is capability-gated (hidden)
        assertTrue(composeRule.onAllNodesWithTag("details_trailer_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun detailsScreen_showsTrailerButtonWhenExternalYoutubeClientResolved() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowPm = Shadows.shadowOf(app.packageManager)
        val smartTube = ComponentName("com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv.beta.MainActivity")
        shadowPm.addActivityIfNotPresent(smartTube)
        shadowPm.addIntentFilterForActivity(
            smartTube,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
                addDataAuthority("www.youtube.com", null)
            },
        )

        val frieren = AnimeItem("yummy", "frieren", "Провожающая в последний путь Фрирен")
        harness.primaryProvider.detailsById = mapOf(
            "frieren" to AnimeDetails(
                item = frieren,
                trailerUrl = "https://youtu.be/ZEkwCGJ3o7M",
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "libria",
                        translationName = "AniLibria",
                        playerName = "AniLibria",
                        episodes = listOf(EpisodeSource("l1", 1.0, "1")),
                    ),
                ),
            ),
        )

        composeRule.setContent {
            AniStationTheme {
                DetailsScreen(
                    providerId = "yummy",
                    animeId = "frieren",
                    repository = harness.repository,
                    onBack = {},
                    onPlay = {},
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("details_more_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("details_more_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_trailer_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("details_trailer_button").assertIsDisplayed()
    }

    @Test
    fun detailsScreen_bulkMarkWatchedUpToAndResetProgress() {
        val frieren = AnimeItem("yummy", "frieren", "Провожающая в последний путь Фрирен")
        val episodes = (1..6).map { ep ->
            EpisodeSource("ep_$ep", ep.toDouble(), ep.toString())
        }
        harness.primaryProvider.detailsById = mapOf(
            "frieren" to AnimeDetails(
                item = frieren,
                episodeGroups = listOf(
                    EpisodeGroup("libria", "AniLibria", "Kodik", episodes),
                ),
            ),
        )

        composeRule.setContent {
            AniStationTheme {
                DetailsScreen(
                    providerId = "yummy",
                    animeId = "frieren",
                    repository = harness.repository,
                    onBack = {},
                    onPlay = {},
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("details_jump_episode_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Open "К серии №..." modal, enter 5, mark 1..4 watched via confirmation dialog
        composeRule.onNodeWithTag("details_jump_episode_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("jump_episode_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("jump_key_5").performClick()
        composeRule.onNodeWithText("Отметить 1…4 просмотренными").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("bulk_mark_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bulk_mark_confirm_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                harness.database.watchHistoryDao().getEpisodeProgressList("yummy:frieren").size >= 4
            }
        }
        val progressAfterBulk = runBlocking {
            harness.database.watchHistoryDao().getEpisodeProgressList("yummy:frieren")
        }.associateBy { it.episodeNumber }
        assertTrue(progressAfterBulk["1"]?.isWatched == true)
        assertTrue(progressAfterBulk["4"]?.isWatched == true)
        assertFalse(progressAfterBulk["5"]?.isWatched == true)

        // Reset full title progress via "More actions" -> confirmation dialog
        composeRule.onNodeWithTag("details_more_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_reset_progress_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("details_reset_progress_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("reset_progress_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reset_progress_confirm_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                val dao = harness.database.watchHistoryDao()
                dao.getEpisodeProgressList("yummy:frieren").isEmpty() &&
                    dao.getAnimeWatchState("yummy:frieren") == null
            }
        }
        runBlocking {
            val dao = harness.database.watchHistoryDao()
            assertTrue(dao.getEpisodeProgressList("yummy:frieren").isEmpty())
            assertNull(dao.getAnimeWatchState("yummy:frieren"))
        }
    }

    @Test
    fun playerUiHelpers_episodeDrawerAndNextEpisodeCardRenderTitlesAndFillerRecapBadges() {
        val episodes = listOf(
            EpisodeSource("e1", 1.0, "1", title = "Конец путешествия"),
            EpisodeSource("e3", 3.0, "3", title = "Филерная серия", isFiller = true),
            EpisodeSource("e4", 4.0, "4", title = "Повтор событий", isRecap = true),
        )

        composeRule.setContent {
            AniStationTheme {
                InPlayerEpisodeDrawer(
                    episodes = episodes,
                    currentIndex = 0,
                    animeTitle = "Провожающая в последний путь Фрирен",
                    otherTitles = emptyList(),
                    onSelectEpisode = {},
                    onClose = {},
                )
            }
        }

        composeRule.onNodeWithTag("player_episode_drawer").assertIsDisplayed()
        composeRule.onNodeWithText("Конец путешествия").assertIsDisplayed()
        composeRule.onNodeWithTag("player_episode_badge_3", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("player_episode_badge_4", useUnmergedTree = true).assertIsDisplayed()

        assertEquals(
            "Следующая: Серия 3 · Филлер →",
            buildManualNextEpisodeButtonLabel(episodes[1], "Фрирен", emptyList(), skipFillers = false),
        )
        assertEquals(
            "Следующая: Серия 4 · Рекап →",
            buildManualNextEpisodeButtonLabel(episodes[2], "Фрирен", emptyList(), skipFillers = false),
        )
        assertEquals(
            "Следующая серия →",
            buildManualNextEpisodeButtonLabel(episodes[1], "Фрирен", emptyList(), skipFillers = true),
        )
    }

    @Test
    fun playerNextEpisodeCountdownCard_displaysFillerAndRecapWarningWhenSkipOff() {
        val recapEp = EpisodeSource("e10", 10.0, "10", isRecap = true)
        composeRule.setContent {
            AniStationTheme {
                PlayerNextEpisodeCountdownCard(
                    countdownSec = 7,
                    isSleepStopNext = false,
                    nextEpisode = recapEp,
                    animeTitle = "Неизвестный тайтл",
                    otherTitles = emptyList(),
                    skipFillers = false,
                    onPlayNow = {},
                    onCancel = {},
                )
            }
        }

        composeRule.onNodeWithTag("player_next_episode_card").assertIsDisplayed()
        composeRule.onNodeWithText("Серия 10 · Рекап").assertIsDisplayed()
    }
}
