package com.anistation.tv.ui

import android.app.Application
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.AniStationRoot
import com.anistation.tv.AnimeRoute
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.player.DubbingFilterState
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.player.InPlayerDubbingDrawer
import com.anistation.tv.player.PlayerLogic
import com.anistation.tv.player.PlayerTimelineScrubBar
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.components.TvEdgeBringIntoViewSpec
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.navigation.DetailsScreenState
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.navigation.LibraryTabSelection
import com.anistation.tv.ui.navigation.LibraryTabState
import com.anistation.tv.ui.navigation.NavigationStateStore
import com.anistation.tv.ui.navigation.SearchTabState
import com.anistation.tv.ui.screens.DetailsScreen
import com.anistation.tv.ui.screens.HomeScreen
import com.anistation.tv.ui.screens.LibraryScreen
import com.anistation.tv.ui.screens.SearchScreen
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    sdk = [34],
    qualifiers = "w960dp-h540dp-television-xhdpi", // Standard 1920x1080 Android TV viewport
)
class TvNavigationAndScreensTest {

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
        harness.close()
    }

    @Test
    fun appShellRendersHomeAndSwitchesAllLeftRailTabsWithoutCrash() {
        val deepLinkFlow = MutableStateFlow<AnimeRoute?>(null)

        composeRule.setContent {
            AniStationTheme {
                AniStationRoot(
                    repository = harness.repository,
                    deepLinkFlow = deepLinkFlow,
                    onConsumeDeepLink = { deepLinkFlow.value = null },
                )
            }
        }

        // Wait for Home sections to load from fake provider
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Популярное сейчас").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Популярное сейчас").assertIsDisplayed()
        composeRule.onAllNodesWithText("Провожающая в последний путь Фрирен").onFirst().assertIsDisplayed()

        // Switch through every TV navigation rail destination
        composeRule.onNodeWithText("Поиск").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("One Piece").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Моё").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("История").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Каталог").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Популярные").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Расписание").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Расписание онгоингов").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Пн", substring = true).onFirst().assertIsDisplayed()

        composeRule.onNodeWithText("Настройки").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Аккаунт", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Return to Home via first-press Back from secondary tab (TV guardrail)
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Популярное сейчас").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Популярное сейчас").assertIsDisplayed()
    }

    @Test
    fun deepLinkOpensLongAnimeDetailsAndPickerDialogsWork() {
        val deepLinkFlow = MutableStateFlow<AnimeRoute?>(AnimeRoute("yummy", "one-piece"))

        composeRule.setContent {
            AniStationTheme {
                AniStationRoot(
                    repository = harness.repository,
                    deepLinkFlow = deepLinkFlow,
                    onConsumeDeepLink = { deepLinkFlow.value = null },
                )
            }
        }

        // DetailsScreen loads One Piece (120 episodes, 2 dubbings)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Ван-Пис").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("SHIZA Project", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Open Dubbing Picker Dialog via compact trigger button
        composeRule.onNodeWithText("Озвучка:", substring = true).performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_row_1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("dub_picker_row_1").performClick()

        // Verify dubbing switched to "Субтитры"
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Озвучка: Субтитры", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Open Episode Range Picker Dialog (120 episodes -> 1–50, 51–100, 101–120)
        composeRule.onNodeWithText("Серии: 1–50", substring = true).performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("51–100", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("51–100", substring = true).onFirst().performClick()

        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Серии: 51–100", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Back from Details must return cleanly to Home without losing loaded sections
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Популярное сейчас").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Популярное сейчас").assertIsDisplayed()
    }

    @Test
    fun homeErrorStateShowsRetryAndRecoversCleanly() {
        harness.primaryProvider.failHomeWith = IOException("Simulated network timeout")
        val state = HomeTabState()

        composeRule.setContent {
            AniStationTheme {
                HomeScreen(
                    repository = harness.repository,
                    state = state,
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            state.hasLoadedOnce &&
                state.errorMsg != null &&
                !state.isLoading &&
                state.listState.layoutInfo.visibleItemsInfo.any { it.key == "error" }
        }
        composeRule.onNode(verticalList).performScrollToKey("error")
        composeRule.onNodeWithText("Повторить").assertIsDisplayed()

        // Fix provider and click Retry
        harness.primaryProvider.failHomeWith = null
        composeRule.onNodeWithText("Повторить").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            state.sections.isNotEmpty() &&
                !state.isLoading &&
                state.listState.layoutInfo.visibleItemsInfo.any { it.key == "yummy-popular" }
        }
        composeRule.onNode(verticalList).performScrollToKey("yummy-popular")
        composeRule.onNodeWithText("Популярное сейчас").assertIsDisplayed()
    }

    @Test
    fun tvGridColumnsAndNavigationCacheRespectBounds() {
        // 1080p content area (~776dp after 184dp rail) with 160dp cards & 14dp spacing
        assertEquals(4, calculateGridColumns(maxWidth = 776.dp, minCardWidth = 160.dp, spacing = 14.dp))
        // Narrow fallback must never drop below 1
        assertEquals(1, calculateGridColumns(maxWidth = 100.dp, minCardWidth = 160.dp, spacing = 14.dp))

        assertEquals("00:00", formatTimeMs(0L))
        assertEquals("05:09", formatTimeMs(309_000L))
        assertEquals("1:02:03", formatTimeMs(3_723_000L))

        val store = NavigationStateStore()
        val firstState = store.detailsStateFor("yummy", "id-0")
        firstState.selectedGroupIndex = 2
        repeat(30) { idx ->
            store.detailsStateFor("yummy", "id-$idx")
        }
        // Cache evicts oldest entries past 24, so id-0 gets a fresh state
        val reloaded = store.detailsStateFor("yummy", "id-0")
        assertTrue(reloaded !== firstState)
        assertEquals(0, reloaded.selectedGroupIndex)

        // Edge-buffered BringIntoViewSpec: already-visible cards must produce 0f scroll (no jumping)
        val spec = TvEdgeBringIntoViewSpec(leadingMarginPx = 64f, trailingMarginPx = 96f)
        assertEquals(0f, spec.calculateScrollDistance(offset = 64f, size = 312f, containerSize = 1552f), 0.01f)
        assertEquals(0f, spec.calculateScrollDistance(offset = 408f, size = 312f, containerSize = 1552f), 0.01f)
        assertEquals(0f, spec.calculateScrollDistance(offset = 752f, size = 312f, containerSize = 1552f), 0.01f)
        assertEquals(0f, spec.calculateScrollDistance(offset = 1096f, size = 312f, containerSize = 1552f), 0.01f)
        // Card extending past trailing safe edge scrolls right minimally
        assertEquals(296f, spec.calculateScrollDistance(offset = 1440f, size = 312f, containerSize = 1552f), 0.01f)
        // Card before leading safe edge scrolls left cleanly to margin
        assertEquals(-164f, spec.calculateScrollDistance(offset = -100f, size = 312f, containerSize = 1552f), 0.01f)
    }

    @Test
    fun searchBarElementsShareUniformHeightAndVoiceButtonShowsFeedbackWhenUnavailable() {
        val state = SearchTabState()

        composeRule.setContent {
            AniStationTheme {
                SearchScreen(
                    repository = harness.repository,
                    state = state,
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        val inputBounds = composeRule.onNodeWithTag("search_input").getUnclippedBoundsInRoot()
        val submitBounds = composeRule.onNodeWithTag("search_submit_button").getUnclippedBoundsInRoot()
        val voiceBounds = composeRule.onNodeWithTag("search_voice_button").getUnclippedBoundsInRoot()

        // #32: Search input and adjacent buttons must have identical outer height & vertical alignment
        assertEquals(inputBounds.height.value, submitBounds.height.value, 1.5f)
        assertEquals(inputBounds.height.value, voiceBounds.height.value, 1.5f)
        assertEquals(inputBounds.top.value, submitBounds.top.value, 1.5f)
        assertEquals(inputBounds.top.value, voiceBounds.top.value, 1.5f)

        // #31: Clicking voice button on a device without speech recognition shows clear feedback (not silent no-op)
        composeRule.onNodeWithTag("search_voice_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Голосовой ввод", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("search_voice_feedback").assertIsDisplayed()
    }

    @Test
    fun homeHeroBannerScrollsFullyIntoViewWhenFocusedFromBelow() {
        val state = HomeTabState()

        composeRule.setContent {
            AniStationTheme {
                HomeScreen(
                    repository = harness.repository,
                    state = state,
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            state.sections.isNotEmpty() && state.heroItem != null
        }

        // Scroll partway down so HeroBanner is partially off-screen above the viewport
        composeRule.runOnIdle {
            runBlocking { state.listState.scrollToItem(index = 0, scrollOffset = 180) }
        }
        composeRule.waitForIdle()
        assertTrue(state.listState.firstVisibleItemScrollOffset > 0)

        // Move focus into the hero button -> HomeScreen must restore full HeroBanner visibility (scroll to 0, 0)
        composeRule.onNodeWithTag("home_hero_watch_button").requestFocus()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            state.listState.firstVisibleItemIndex == 0 && state.listState.firstVisibleItemScrollOffset == 0
        }
        assertEquals(0, state.listState.firstVisibleItemIndex)
        assertEquals(0, state.listState.firstVisibleItemScrollOffset)
        composeRule.onNodeWithTag("home_hero_banner").assertIsDisplayed()
    }

    @Test
    fun detailsScreenRestoresPersistedDubbingAcrossReopen() {
        // Persist a dubbing choice (e.g. chosen earlier or inside player) before opening DetailsScreen fresh
        runBlocking {
            harness.repository.saveDubbingPreference(
                providerId = "yummy",
                animeId = "one-piece",
                groupId = "Субтитры::Kodik",
                translationName = "Субтитры",
                playerName = "Kodik",
            )
        }

        val freshState = DetailsScreenState()
        composeRule.setContent {
            AniStationTheme {
                DetailsScreen(
                    providerId = "yummy",
                    animeId = "one-piece",
                    repository = harness.repository,
                    savedState = freshState,
                    onBack = {},
                    onPlay = {},
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        // #26: Fresh DetailsScreen must automatically restore "Субтитры" instead of reverting to default group 0
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Озвучка: Субтитры", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Озвучка: Субтитры", substring = true).assertIsDisplayed()
    }

    @Test
    fun timelineUpHidesControlsCancelsScrubPreservesPlayStateAndBlocksHoldOscillation() {
        var showControlsState by mutableStateOf(true)
        var isPlayingState by mutableStateOf(false) // Paused — hiding must NOT unpause!
        var playbackPosMs by mutableLongStateOf(120_000L)
        var scrubPosMs by mutableStateOf<Long?>(null)
        var quickSeekCount = 0

        composeRule.setContent {
            AniStationTheme {
                var isTimelineFocused by remember { mutableStateOf(false) }
                val rootFocus = remember { FocusRequester() }
                val timelineFocus = remember { FocusRequester() }
                val playPauseFocus = remember { FocusRequester() }

                LaunchedEffect(showControlsState) {
                    withFrameNanos {}
                    if (showControlsState) {
                        runCatching { playPauseFocus.requestFocus() }
                    } else {
                        runCatching { rootFocus.requestFocus() }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("test_player_root")
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val code = event.nativeKeyEvent.keyCode
                            if (!showControlsState) {
                                when (code) {
                                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        quickSeekCount += 1
                                        playbackPosMs += 10_000L
                                        return@onPreviewKeyEvent true
                                    }
                                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                        quickSeekCount += 1
                                        playbackPosMs = (playbackPosMs - 10_000L).coerceAtLeast(0L)
                                        return@onPreviewKeyEvent true
                                    }
                                    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (!PlayerLogic.shouldOpenControlsOnHiddenVerticalDpad(event.nativeKeyEvent.repeatCount)) {
                                            return@onPreviewKeyEvent true
                                        }
                                        showControlsState = true
                                        return@onPreviewKeyEvent true
                                    }
                                }
                            }
                            false
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .size(1.dp)
                            .testTag("player_root_focus")
                            .focusRequester(rootFocus)
                            .focusProperties { canFocus = !showControlsState }
                            .focusable(),
                    )
                    if (showControlsState) {
                        Column {
                            PlayerTimelineScrubBar(
                                positionMs = playbackPosMs,
                                durationMs = 1_440_000L,
                                scrubPositionMs = scrubPosMs,
                                isFocused = isTimelineFocused,
                                canFocus = showControlsState,
                                previewFrame = null,
                                expectedFrameIndex = null,
                                isLoadingPreview = false,
                                hasPreviewTiles = false,
                                focusRequester = timelineFocus,
                                downFocusRequester = playPauseFocus,
                                onFocusChanged = { focused ->
                                    isTimelineFocused = focused
                                    if (focused && scrubPosMs == null) {
                                        scrubPosMs = playbackPosMs
                                    } else if (!focused) {
                                        scrubPosMs = null
                                    }
                                },
                                onScrubStep = { dir ->
                                    scrubPosMs = ((scrubPosMs ?: playbackPosMs) + dir * 5_000L).coerceIn(0L, 1_440_000L)
                                },
                                onConfirmScrub = {
                                    scrubPosMs?.let { playbackPosMs = it }
                                    scrubPosMs = null
                                },
                                onCancelScrub = {
                                    scrubPosMs = null
                                },
                                onHideControls = {
                                    scrubPosMs = null
                                    isTimelineFocused = false
                                    showControlsState = false
                                },
                            )
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("player_play_pause_button")
                                    .focusRequester(playPauseFocus)
                                    .focusProperties { up = timelineFocus }
                                    .focusable(),
                            )
                        }
                    }
                }
            }
        }

        // Focus timeline and start scrubbing without confirming
        composeRule.onNodeWithTag("player_timeline_bar").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_timeline_bar").assertIsFocused()

        val dpadRightDown = KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT))
        composeRule.onNodeWithTag("player_timeline_bar").performKeyPress(dpadRightDown)
        composeRule.waitForIdle()
        assertEquals(125_000L, scrubPosMs)
        assertEquals(120_000L, playbackPosMs) // Scrub not committed yet

        // #35: First DPAD_UP on timeline hides panel immediately, cancels scrub, keeps pause state
        val dpadUpFirst = KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_UP))
        composeRule.onNodeWithTag("player_timeline_bar").performKeyPress(dpadUpFirst)
        composeRule.waitForIdle()

        assertFalse(showControlsState)
        assertFalse(isPlayingState)
        assertNull(scrubPosMs)
        assertEquals(120_000L, playbackPosMs) // Unfinished scrub was NOT committed
        composeRule.onNodeWithTag("player_root_focus").assertIsFocused()

        // Holding DPAD_UP (repeatCount > 0) must NOT reopen controls in a loop
        val dpadUpRepeat = KeyEvent(AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_UP, 1))
        composeRule.onNodeWithTag("player_root_focus").performKeyPress(dpadUpRepeat)
        composeRule.waitForIdle()
        assertFalse(showControlsState)

        // While hidden, Left/Right works as quick seek again
        composeRule.onNodeWithTag("player_root_focus").performKeyPress(dpadRightDown)
        composeRule.waitForIdle()
        assertEquals(1, quickSeekCount)
        assertEquals(130_000L, playbackPosMs)
        assertFalse(showControlsState)

        // Separate fresh DPAD_DOWN / DPAD_UP press reopens controls per #29
        val dpadDownFresh = KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_DOWN))
        composeRule.onNodeWithTag("player_root_focus").performKeyPress(dpadDownFresh)
        composeRule.waitForIdle()
        assertTrue(showControlsState)
        composeRule.onNodeWithTag("player_play_pause_button").assertIsFocused()
    }

    @Test
    fun continueWatchingExcludesFinishedAndSupportsManualDismissAndRestoreAcrossScreens() {
        val jjk = AnimeItem(providerId = "yummy", id = "jjk", title = "Магическая битва", episodesAired = 24, episodesTotal = 24)
        val frieren = harness.primaryProvider.detailsById["frieren"]!!.item

        runBlocking {
            // Active unfinished anime (ep 5 of 24) -> should appear in Continue Watching
            harness.repository.saveWatchProgress(
                anime = jjk,
                episode = EpisodeSource("jjk_5", 5.0, "5", translationName = "AniLibria", playerName = "Kodik"),
                positionMs = 420_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
                totalEpisodesHint = 24,
                hasNextEpisodeHint = true,
                remainingEpisodeNumbers = (6..24).map { it.toString() },
            )
            // Completed anime (finished last ep 12 of 12 in dubbing) -> must NOT appear in Continue Watching, but stays in History
            harness.repository.saveWatchProgress(
                anime = frieren,
                episode = EpisodeSource("frieren_12", 12.0, "12", translationName = "AniLibria", playerName = "Kodik"),
                positionMs = 1_400_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
                totalEpisodesHint = maxOf(12, frieren.episodesAired ?: 0),
                hasNextEpisodeHint = false,
                remainingEpisodeNumbers = emptyList(),
            )
        }

        val homeState = HomeTabState()
        val libraryState = LibraryTabState()
        val detailsState = DetailsScreenState()
        var currentScreen by mutableStateOf("home")

        composeRule.setContent {
            AniStationTheme {
                when (currentScreen) {
                    "home" -> HomeScreen(
                        repository = harness.repository,
                        state = homeState,
                        onOpenAnime = { _, _ -> currentScreen = "details" },
                    )
                    "library" -> LibraryScreen(
                        repository = harness.repository,
                        state = libraryState,
                        onOpenAnime = { _, _ -> },
                    )
                    "details" -> DetailsScreen(
                        providerId = "yummy",
                        animeId = "jjk",
                        repository = harness.repository,
                        savedState = detailsState,
                        onBack = { currentScreen = "home" },
                        onPlay = {},
                        onOpenAnime = { _, _ -> },
                    )
                }
            }
        }

        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            homeState.sections.isNotEmpty() &&
                !homeState.isLoading &&
                composeRule.onAllNodesWithText("Продолжить просмотр").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNode(verticalList).performScrollToKey("continue_watching")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("cw_card_yummy:jjk").fetchSemanticsNodes().isNotEmpty()
        }
        // #36: Only unfinished JJK is in Continue Watching; finished Frieren is excluded
        composeRule.onNodeWithTag("cw_card_yummy:jjk").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("cw_card_yummy:frieren").fetchSemanticsNodes().isEmpty())

        // #37: Open action dialog via TV Menu key on focused ContinueWatchingCard and dismiss
        composeRule.onNodeWithTag("cw_card_yummy:jjk").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cw_card_yummy:jjk").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_MENU)),
        )
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("cw_action_dismiss").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("cw_action_dismiss").performClick()

        // Card disappears reactively without manual refresh
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("cw_card_yummy:jjk").fetchSemanticsNodes().isEmpty()
        }

        // Switch to Library -> History still contains BOTH finished Frieren and dismissed JJK
        currentScreen = "library"
        libraryState.selectedTab = LibraryTabSelection.HISTORY
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Магическая битва").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Провожающая в последний путь Фрирен").fetchSemanticsNodes().isNotEmpty()
        }

        // Open JJK DetailsScreen -> "Вернуть в продолжение" is shown and restores it to Continue Watching
        currentScreen = "details"
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("details_restore_continue_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("details_restore_continue_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_dismiss_continue_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Back to Home -> JJK is visible in Continue Watching again
        currentScreen = "home"
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Продолжить просмотр").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNode(verticalList).performScrollToKey("continue_watching")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("cw_card_yummy:jjk").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("cw_card_yummy:jjk").assertIsDisplayed()
    }

    @Test
    fun dubbingPickerSmartMergingFiltersAndPersistenceWorkInDetailsAndPlayer() {
        fun eps(prefix: String, count: Int, translation: String, player: String): List<EpisodeSource> =
            (1..count).map { ep ->
                EpisodeSource(
                    id = "${prefix}_$ep",
                    numberSort = ep.toDouble(),
                    numberLabel = ep.toString(),
                    title = "Серия $ep",
                    durationSec = 1440,
                    translationName = translation,
                    playerName = player,
                )
            }

        val richItem = AnimeItem(
            providerId = "yummy",
            id = "rich-dubs",
            title = "Тест умных озвучек",
            episodesAired = 24,
            episodesTotal = 24,
            status = "Вышел",
        )
        // 9 raw groups across 4 players (CVH, Aksor, Alloha, Kodik) and 3 types (Озвучка, Дубляж, Субтитры; NO Оригинал, NO AniLibria HLS)
        val richGroups = listOf(
            EpisodeGroup("cvh_liberty", "Озвучка AniLiberty", "CVH", eps("cvh_lib", 24, "Озвучка AniLiberty", "CVH"), "1080p+"),
            EpisodeGroup("aksor_libria", "Озвучка AniLibria", "Aksor", eps("aks_lib", 24, "Озвучка AniLibria", "Aksor"), "1080p+"),
            EpisodeGroup("alloha_libria", "Озвучка AniLibria", "Alloha", eps("all_lib", 24, "Озвучка AniLibria", "Alloha"), "1080p"),
            EpisodeGroup("kodik_libria", "Озвучка AniLibria", "Kodik", eps("kod_lib", 24, "Озвучка AniLibria", "Kodik"), "720p"),
            EpisodeGroup("cvh_dc", "Озвучка Dream Cast", "CVH", eps("cvh_dc", 24, "Озвучка Dream Cast", "CVH"), "1080p+"),
            EpisodeGroup("kodik_dc", "Озвучка DreamCast", "Kodik", eps("kod_dc", 24, "Озвучка DreamCast", "Kodik"), "720p"),
            EpisodeGroup("kodik_dub", "Дубляж Студийная Банда", "Kodik", eps("kod_dub", 24, "Дубляж Студийная Банда", "Kodik"), "720p"),
            EpisodeGroup("cvh_sub", "Субтитры Crunchyroll", "CVH", eps("cvh_sub", 24, "Субтитры Crunchyroll", "CVH"), "1080p+"),
            EpisodeGroup("kodik_sub", "Субтитры Crunchyroll", "Kodik", eps("kod_sub", 24, "Субтитры Crunchyroll", "Kodik"), "720p"),
        )
        harness.primaryProvider.detailsById = harness.primaryProvider.detailsById + (
            richItem.id to AnimeDetails(item = richItem, episodeGroups = richGroups)
            )

        var mode by mutableStateOf("details")
        var playerPickedGroup by mutableStateOf(-1)
        val detailsState = DetailsScreenState()

        composeRule.setContent {
            AniStationTheme {
                when (mode) {
                    "details" -> DetailsScreen(
                        providerId = "yummy",
                        animeId = richItem.id,
                        repository = harness.repository,
                        savedState = detailsState,
                        onBack = {},
                        onPlay = {},
                        onOpenAnime = { _, _ -> },
                    )
                    "player_drawer" -> {
                        val settingsState = remember { mutableStateOf(DubbingFilterState()) }
                        LaunchedEffect(Unit) {
                            settingsState.value = harness.settingsStore.current().dubbingFilterState
                        }
                        InPlayerDubbingDrawer(
                            groups = richGroups,
                            activeGroupIndex = 0,
                            savedFilter = settingsState.value,
                            onSelectType = {},
                            onSelectQuality = {},
                            onSelectPlayer = {},
                            onResetFilters = {},
                            onSelectGroupIndex = { playerPickedGroup = it },
                            onClose = {},
                        )
                    }
                }
            }
        }

        // Wait for DetailsScreen to load and show smart unique count (4 merged dubbings from 9 raw sources)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Озвучка:", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("(4)", substring = true).assertIsDisplayed()

        // Open Dubbing & Player dialog
        composeRule.onNodeWithText("Озвучка:", substring = true).performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_filter_type_all").fetchSemanticsNodes().isNotEmpty()
        }

        // Present type chips shown; absent Оригинал chip is NOT shown
        composeRule.onNodeWithTag("dub_filter_type_voiceover").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_filter_type_dubbing").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_filter_type_subtitles").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_type_original").fetchSemanticsNodes().isEmpty())

        // Present player chips shown; absent AniLibria player chip is NOT shown
        composeRule.onNodeWithTag("dub_filter_player_auto").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_filter_player_cvh").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_filter_player_kodik").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_player_anilibria").fetchSemanticsNodes().isEmpty())

        // In Auto mode: AniLibria/AniLiberty collapsed to 1 row with "CVH +3", DreamCast with "CVH +1"
        composeRule.onNodeWithTag("dub_picker_row_0").assertIsDisplayed()
        composeRule.onNodeWithText("CVH +3").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_picker_row_4").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_picker_row_6").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_picker_row_7").assertIsDisplayed()

        // Combination Дубляж + 1080p+ has no match -> empty state with Reset button restores list
        composeRule.onNodeWithTag("dub_filter_type_dubbing").performClick()
        composeRule.onNodeWithTag("dub_filter_quality_1080p").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_empty_reset").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("dub_picker_empty_reset").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_row_0").fetchSemanticsNodes().isNotEmpty()
        }

        // Specific player Kodik shows all 4 Kodik tracks directly without collapsing
        composeRule.onNodeWithTag("dub_filter_player_kodik").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_row_3").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("dub_picker_row_8").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithText("CVH +3").fetchSemanticsNodes().isEmpty())

        // Switch back to Auto + Субтитры + 1080p+ and verify persistence in SettingsStore
        composeRule.onNodeWithTag("dub_filter_player_auto").performClick()
        composeRule.onNodeWithTag("dub_filter_type_subtitles").performClick()
        composeRule.onNodeWithTag("dub_filter_quality_1080p").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_row_7").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("dub_picker_row_0").fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking {
                val saved = harness.settingsStore.current().dubbingFilterState
                saved.type == DubbingType.SUBTITLES &&
                    saved.quality == DubbingQualityFilter.HD_1080_PLUS &&
                    saved.playerKey == DubbingPickerLogic.PLAYER_AUTO
            }
        }

        // Open InPlayerDubbingDrawer -> automatically honors persisted Субтитры + 1080p+ filter!
        mode = "player_drawer"
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_row_7").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("dub_picker_row_0").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("dub_picker_row_7").performClick()
        assertEquals(7, playerPickedGroup)
    }
}
