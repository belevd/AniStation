package com.anistation.tv.ui

import android.app.Application
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.AniStationRoot
import com.anistation.tv.AnimeRoute
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.player.InPlayerEpisodeDrawer
import com.anistation.tv.player.PlayerNextEpisodeCountdownCard
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.navigation.DetailsScreenState
import com.anistation.tv.ui.navigation.SettingsTabSelection
import com.anistation.tv.ui.navigation.SettingsTabState
import com.anistation.tv.ui.screens.AccountSettingsScreen
import com.anistation.tv.ui.screens.ContinueWatchingActionDialog
import com.anistation.tv.ui.screens.DetailsScreen
import com.anistation.tv.ui.screens.HomeScreen
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    sdk = [34],
    qualifiers = "w960dp-h540dp-television-xhdpi",
)
class TvMilestone190Test {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var harness: TestTvHarness

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        harness = TestTvHarness(app)
    }

    @After
    fun tearDown() {
        runCatching { composeRule.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED) }
        runCatching { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync() }
        Thread.sleep(60)
        harness.close()
    }

    @Test
    fun continueWatchingDialog_ignoresStaleRepeatAndOrphanKeyUp_andHandlesFreshPress_issue51() {
        val entry = AnimeWatchStateEntity(
            compositeKey = "yummy:frieren",
            providerId = "yummy",
            animeId = "frieren",
            title = "Провожающая в последний путь Фрирен",
            posterUrl = "",
            lastEpisodeId = "ep5",
            lastEpisodeNumber = "5",
            lastEpisodeSort = 5.0,
            lastTranslationName = "AniLibria",
            lastPlayerName = "Kodik",
            lastRemoteVideoId = null,
            positionMs = 300_000L,
            durationMs = 1_440_000L,
            isCompleted = false,
            updatedAtMs = 5_000L,
        )
        var openCount = 0

        composeRule.setContent {
            AniStationTheme {
                ContinueWatchingActionDialog(
                    entry = entry,
                    onOpen = { openCount++ },
                    onDismissFromRow = {},
                    onMarkDropped = {},
                    onCancel = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("cw_action_open").fetchSemanticsNodes().isNotEmpty() &&
                runCatching {
                    composeRule.onNodeWithTag("cw_action_open").assertIsFocused()
                    true
                }.getOrDefault(false)
        }

        // Stale KeyDown(repeatCount = 1) and orphan KeyUp from releasing held OK MUST NOT trigger onOpen
        composeRule.onNodeWithTag("cw_action_open").performKeyPress(
            KeyEvent(AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER, 1)),
        )
        composeRule.onNodeWithTag("cw_action_open").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.waitForIdle()
        assertEquals("Releasing held OK must not auto-activate first menu item", 0, openCount)

        // Subsequent fresh KeyDown(repeatCount = 0) + KeyUp activates onOpen immediately
        composeRule.onNodeWithTag("cw_action_open").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.onNodeWithTag("cw_action_open").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.waitForIdle()
        assertEquals(1, openCount)
    }

    @Test
    fun homeScreen_longPressOkOpensDialogWithoutAutoOpeningAnimeOnRelease_issue51() {
        runBlocking {
            harness.database.watchHistoryDao().upsertAnimeWatchState(
                AnimeWatchStateEntity(
                    compositeKey = "yummy:frieren",
                    providerId = "yummy",
                    animeId = "frieren",
                    title = "Провожающая в последний путь Фрирен",
                    posterUrl = "",
                    lastEpisodeId = "ep5",
                    lastEpisodeNumber = "5",
                    lastEpisodeSort = 5.0,
                    lastTranslationName = "AniLibria",
                    lastPlayerName = "Kodik",
                    lastRemoteVideoId = null,
                    positionMs = 300_000L,
                    durationMs = 1_440_000L,
                    isCompleted = false,
                    updatedAtMs = 5_000L,
                ),
            )
        }

        var openedAnime: String? = null
        val homeState = HomeTabState()

        composeRule.setContent {
            AniStationTheme {
                HomeScreen(
                    repository = harness.repository,
                    state = homeState,
                    onOpenAnime = { p, id -> openedAnime = "$p:$id" },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("cw_card_yummy:frieren").fetchSemanticsNodes().isNotEmpty()
        }

        // Long-press via hardware repeat opens ContinueWatchingActionDialog
        composeRule.onNodeWithTag("cw_card_yummy:frieren").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cw_card_yummy:frieren").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.onNodeWithTag("cw_card_yummy:frieren").performKeyPress(
            KeyEvent(AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER, 1)),
        )

        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("cw_action_open").fetchSemanticsNodes().isNotEmpty() &&
                runCatching {
                    composeRule.onNodeWithTag("cw_action_open").assertIsFocused()
                    true
                }.getOrDefault(false)
        }

        // Releasing held OK in dialog window must NOT open anime
        composeRule.onNodeWithTag("cw_action_open").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.waitForIdle()
        assertEquals(null, openedAnime)
        composeRule.onNodeWithTag("cw_action_dialog").assertIsDisplayed()

        // Normal tap in dialog opens anime
        composeRule.onNodeWithTag("cw_action_open").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.onNodeWithTag("cw_action_open").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.waitForIdle()
        assertEquals("yummy:frieren", openedAnime)
    }

    @Test
    fun settings_ongoingTrackerToggleAndIntervalPicker_andBackupQrDialogWork() {
        val state = SettingsTabState().apply {
            selectedTab = SettingsTabSelection.UPDATES
        }

        composeRule.setContent {
            AniStationTheme {
                AccountSettingsScreen(
                    repository = harness.repository,
                    state = state,
                )
            }
        }

        // 1. Updates tab -> toggle ongoing tracker off & on, pick 4h interval
        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        composeRule.onNode(verticalList).performScrollToKey("updates_ongoing_tracker_toggle")
        composeRule.onNodeWithTag("settings_ongoing_tracker_toggle").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { !harness.settingsStore.current().ongoingTrackerEnabled }
        }

        composeRule.onNodeWithTag("settings_ongoing_tracker_toggle").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().ongoingTrackerEnabled }
        }

        composeRule.onNode(verticalList).performScrollToKey("updates_ongoing_tracker_interval")
        composeRule.onNodeWithTag("settings_ongoing_tracker_interval").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Раз в 4 ч").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Раз в 4 ч").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().ongoingTrackerIntervalHours == 4 }
        }
        composeRule.onNodeWithText("Раз в 4 ч").assertIsDisplayed()

        // 2. Account tab -> open Backup QR dialog, verify URL & server start, then close
        composeRule.onNodeWithText("Аккаунт").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("settings_backup_qr_row").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_backup_qr_row").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Резервная копия по Wi-Fi").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("/#backup", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Закрыть").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Резервная копия по Wi-Fi").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun aniStationRoot_routesActionSearchQueryToSearchScreen() {
        val deepLinkFlow = MutableStateFlow<AnimeRoute?>(null)
        val searchQueryFlow = MutableStateFlow<String?>("Фрирен")

        composeRule.setContent {
            AniStationTheme {
                AniStationRoot(
                    repository = harness.repository,
                    deepLinkFlow = deepLinkFlow,
                    onConsumeDeepLink = { deepLinkFlow.value = null },
                    searchQueryFlow = searchQueryFlow,
                    onConsumeSearchQuery = { searchQueryFlow.value = null },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Найдено (1)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Поиск аниме").assertIsDisplayed()
        composeRule.onNodeWithText("Найдено (1)").assertIsDisplayed()
        composeRule.onAllNodesWithText("Провожающая в последний путь Фрирен").onFirst().assertIsDisplayed()
        composeRule.onNodeWithTag("search_history_chip_Фрирен").assertIsDisplayed()
        assertFalse(searchQueryFlow.value != null)
    }

    @Test
    fun detailsScreen_autoFocusesPrimaryCta_updatesActionCaption_andOpensModalPickers() {
        val frieren = AnimeItem(
            providerId = "yummy",
            id = "frieren-focus",
            title = "Фрирен",
            originalTitle = "Sousou no Frieren",
        )
        harness.primaryProvider.detailsById = mapOf(
            "frieren-focus" to AnimeDetails(
                item = frieren,
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "libria",
                        translationName = "AniLibria",
                        playerName = "Kodik",
                        episodes = listOf(EpisodeSource("ep1", 1.0, "1")),
                    ),
                ),
            ),
        )

        val detailsState = DetailsScreenState()
        composeRule.setContent {
            AniStationTheme {
                DetailsScreen(
                    providerId = "yummy",
                    animeId = "frieren-focus",
                    repository = harness.repository,
                    savedState = detailsState,
                    onBack = {},
                    onPlay = {},
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        // Fresh DetailsScreen entry auto-focuses primary Watch CTA immediately without clipping the top header
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("details_primary_cta").fetchSemanticsNodes().isNotEmpty() &&
                runCatching {
                    composeRule.onNodeWithTag("details_primary_cta").assertIsFocused()
                    true
                }.getOrDefault(false)
        }
        assertEquals(0, detailsState.listState.firstVisibleItemIndex)
        assertEquals(0, detailsState.listState.firstVisibleItemScrollOffset)
        composeRule.onNodeWithTag("details_action_caption").assertIsDisplayed()

        // Moving focus across List -> Favorite -> More updates caption synchronously without flashing dubbing/quality summary
        composeRule.onNodeWithTag("details_list_button").requestFocus()
        composeRule.waitForIdle()
        assertEquals(
            "Добавить в список",
            composeRule.onNodeWithTag("details_action_caption")
                .fetchSemanticsNode().config[SemanticsProperties.Text]
                .joinToString("") { it.text },
        )
        composeRule.onNodeWithTag("details_favorite_button").requestFocus()
        composeRule.waitForIdle()
        assertEquals(
            "Добавить в избранное",
            composeRule.onNodeWithTag("details_action_caption")
                .fetchSemanticsNode().config[SemanticsProperties.Text]
                .joinToString("") { it.text },
        )
        composeRule.onNodeWithTag("details_more_button").requestFocus()
        composeRule.waitForIdle()
        assertEquals(
            "Ещё: качество, описание, трейлер и прогресс",
            composeRule.onNodeWithTag("details_action_caption")
                .fetchSemanticsNode().config[SemanticsProperties.Text]
                .joinToString("") { it.text },
        )

        // Focusing Favorite icon and toggling favorite state while button stays focused updates live caption reactively
        composeRule.onNodeWithTag("details_favorite_button").requestFocus()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Добавить в избранное").fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking { harness.repository.toggleFavorite(frieren) }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("В избранном • нажмите OK, чтобы убрать").fetchSemanticsNodes().isNotEmpty()
        }
        // Clicking Favorite button removes favorite in Room (deleting the FAVORITE-only entry cleanly)
        composeRule.onNodeWithTag("details_favorite_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.database.libraryDao().getEntry("yummy:frieren-focus")?.isFavorite != true }
        }

        // Compact list icon button opens modal WatchListPickerDialog
        composeRule.onNodeWithTag("details_list_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_list_picker_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Смотрю").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_list_picker_dialog").fetchSemanticsNodes().isEmpty()
        }

        // Compact "More" icon button -> Quality picker opens modal QualityPickerDialog
        composeRule.onNodeWithTag("details_more_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_quality_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("details_quality_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_quality_picker_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("1080p").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_quality_picker_dialog").fetchSemanticsNodes().isEmpty() &&
                runBlocking { harness.settingsStore.current().preferredQuality == 1080 }
        }
    }

    @Test
    fun inPlayerEpisodeDrawer_showsPersistentCurrentBadgeEvenWhenFocused() {
        val episodes = listOf(
            EpisodeSource("e1", 1.0, "1", title = "Начало"),
            EpisodeSource("e2", 2.0, "2", title = "Продолжение"),
        )
        composeRule.setContent {
            AniStationTheme {
                InPlayerEpisodeDrawer(
                    episodes = episodes,
                    currentIndex = 1,
                    animeTitle = "Фрирен",
                    otherTitles = emptyList(),
                    onSelectEpisode = {},
                    onClose = {},
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_episode_current_badge_2", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("player_episode_current_badge_2", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun playerNextEpisodeCountdownCard_autoFocusesPlayNow_andSwitchesToCancelViaDpadRight() {
        var playNowCount = 0
        var cancelCount = 0
        var movedDownCount = 0
        val nextEp = EpisodeSource("e3", 3.0, "3")

        composeRule.setContent {
            AniStationTheme {
                PlayerNextEpisodeCountdownCard(
                    countdownSec = 5,
                    isSleepStopNext = false,
                    nextEpisode = nextEp,
                    animeTitle = "Фрирен",
                    otherTitles = emptyList(),
                    skipFillers = false,
                    onMoveDown = { movedDownCount++ },
                    onPlayNow = { playNowCount++ },
                    onCancel = { cancelCount++ },
                )
            }
        }

        // Card auto-focuses "Включить сейчас" immediately on appear
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_countdown_play_now").fetchSemanticsNodes().isNotEmpty() &&
                runCatching {
                    composeRule.onNodeWithTag("player_countdown_play_now").assertIsFocused()
                    true
                }.getOrDefault(false)
        }

        // DPAD_RIGHT moves focus cleanly to "Отмена"
        composeRule.onNodeWithTag("player_countdown_play_now").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)),
        )
        composeRule.onNodeWithTag("player_countdown_play_now").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)),
        )
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runCatching {
                composeRule.onNodeWithTag("player_countdown_cancel").assertIsFocused()
                true
            }.getOrDefault(false)
        }

        // DPAD_DOWN invokes onMoveDown so user can reach player controls if desired
        composeRule.onNodeWithTag("player_countdown_cancel").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_DOWN)),
        )
        composeRule.waitForIdle()
        assertEquals(1, movedDownCount)

        // Clicking Cancel and Play Now trigger respective callbacks
        composeRule.onNodeWithTag("player_countdown_cancel").performClick()
        composeRule.onNodeWithTag("player_countdown_play_now").performClick()
        composeRule.waitForIdle()
        assertEquals(1, cancelCount)
        assertEquals(1, playNowCount)
    }

    @Test
    fun detailsScreenEpisodeControls_updatesLiveCaptionAndShowsRangePluralization() {
        val longTitle = AnimeItem(
            id = "one-piece-controls",
            providerId = "yummy",
            title = "Ван-Пис",
            posterUrl = "",
            rating = 8.9,
            year = 1999,
            status = "Онгоинг",
        )
        val episodes120 = (1..120).map { n ->
            EpisodeSource("ep_$n", n.toDouble(), n.toString(), playerName = "Kodik")
        }
        harness.primaryProvider.detailsById = mapOf(
            "one-piece-controls" to AnimeDetails(
                item = longTitle,
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "shiza::kodik",
                        translationName = "SHIZA Project",
                        playerName = "Kodik",
                        maxQualityHint = "1080p",
                        episodes = episodes120,
                    ),
                    EpisodeGroup(
                        id = "subs::kodik",
                        translationName = "Субтитры",
                        playerName = "Kodik",
                        maxQualityHint = "1080p",
                        episodes = episodes120,
                    ),
                ),
            ),
        )

        val detailsState = DetailsScreenState()
        composeRule.setContent {
            AniStationTheme {
                DetailsScreen(
                    providerId = "yummy",
                    animeId = "one-piece-controls",
                    repository = harness.repository,
                    savedState = detailsState,
                    onBack = {},
                    onPlay = {},
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("details_dubbing_button").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("details_range_button").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("details_jump_episode_button").fetchSemanticsNodes().isNotEmpty()
        }

        fun currentCaption(): String = composeRule.onNodeWithTag("details_episode_controls_caption")
            .fetchSemanticsNode().config[SemanticsProperties.Text]
            .joinToString("") { it.text }

        // Moving focus across Dubbing -> Range -> Jump icon updates the caption synchronously
        composeRule.onNodeWithTag("details_dubbing_button").requestFocus()
        composeRule.waitForIdle()
        assertTrue(currentCaption().contains("Выбрать озвучку"))
        assertTrue(currentCaption().contains("SHIZA Project"))
        assertTrue(currentCaption().contains("2 озвучки"))

        composeRule.onNodeWithTag("details_range_button").requestFocus()
        composeRule.waitForIdle()
        assertEquals("Диапазон серий • 1–50 (1 из 3)", currentCaption())

        composeRule.onNodeWithTag("details_jump_episode_button").requestFocus()
        composeRule.waitForIdle()
        assertEquals("Перейти к серии по номеру или отметить просмотренными", currentCaption())

        // Opening range picker dialog shows proper Russian pluralization ("3 группы • 120 сер.")
        composeRule.onNodeWithTag("details_range_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("3 группы • 120 сер.").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("3 группы • 120 сер.").assertIsDisplayed()
    }
}
