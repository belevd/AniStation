package com.anistation.tv.ui

import android.app.Application
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewConfiguration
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
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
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
import androidx.test.platform.app.InstrumentationRegistry
import com.anistation.tv.AniStationRoot
import com.anistation.tv.AnimeRoute
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.player.AnimePlayerScreen
import com.anistation.tv.player.DubbingFilterState
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.player.InPlayerDubbingDrawer
import com.anistation.tv.player.PlaybackRequest
import com.anistation.tv.player.PlayerDebugHudOverlay
import com.anistation.tv.player.PlayerDebugStats
import com.anistation.tv.player.PlayerFloatingSkipOpeningPill
import com.anistation.tv.player.PlayerLogic
import com.anistation.tv.player.PlayerTimelineScrubBar
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.components.TvEdgeBringIntoViewSpec
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.components.tvLongClickable
import com.anistation.tv.ui.navigation.DetailsScreenState
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.navigation.LibrarySort
import com.anistation.tv.ui.navigation.LibraryTabSelection
import com.anistation.tv.ui.navigation.LibraryTabState
import com.anistation.tv.ui.navigation.NavigationStateStore
import com.anistation.tv.ui.navigation.SearchTabState
import com.anistation.tv.ui.navigation.SettingsTabSelection
import com.anistation.tv.ui.navigation.SettingsTabState
import com.anistation.tv.ui.screens.AccountSettingsScreen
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
        runCatching { InstrumentationRegistry.getInstrumentation().waitForIdleSync() }
        Thread.sleep(60)
        harness.close()
    }

    /**
     * Yields briefly on unsatisfied polls so background `Dispatchers.IO` work (DataStore / Room)
     * is never starved by tight Robolectric semantics polling on 2-vCPU CI runners.
     */
    private fun waitUntilYielding(
        timeoutMillis: Long = 15_000L,
        condition: () -> Boolean,
    ) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            val met = condition()
            if (!met) {
                Thread.sleep(25)
            }
            met
        }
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
        waitUntilYielding(timeoutMillis = 15_000) {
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
            composeRule.onAllNodesWithText("История (", substring = true).fetchSemanticsNodes().isNotEmpty()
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
        composeRule.onNodeWithTag("details_dubbing_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_row_1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("dub_picker_row_1").performClick()

        // Verify dubbing switched to "Субтитры"
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_dubbing_button")
                .fetchSemanticsNodes()
                .any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)
                        ?.any { it.text.contains("Субтитры") } == true
                }
        }

        // Open Episode Range Picker Dialog (120 episodes -> 1–50, 51–100, 101–120)
        composeRule.onNodeWithTag("details_range_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("51–100", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("51–100", substring = true).onFirst().performClick()

        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("details_range_button")
                .fetchSemanticsNodes()
                .any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)
                        ?.any { it.text.contains("51–100") } == true
                }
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
                state.listState.layoutInfo.visibleItemsInfo.any { it.key == "unified_popular" }
        }
        composeRule.onNode(verticalList).performScrollToKey("unified_popular")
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
            composeRule.onAllNodesWithTag("details_dubbing_button")
                .fetchSemanticsNodes()
                .any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)
                        ?.any { it.text.contains("Субтитры") } == true
                }
        }
        composeRule.onNodeWithTag("details_dubbing_button").assertIsDisplayed()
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
    fun skipOpeningPillHidesAfterSevenSecondsAndReappearsClickableWhenControlsOpen() {
        var showControlsState by mutableStateOf(false)
        var autoHiddenState by mutableStateOf(false)
        var progressState by mutableStateOf(0.5f)
        var skipClickedCount by mutableStateOf(0)
        val skipFocus = FocusRequester()

        composeRule.setContent {
            AniStationTheme {
                val uiState = PlayerLogic.resolveSkipOpeningUiState(
                    inOpeningWindow = true,
                    openingSeenLoaded = true,
                    willAutoSkip = false,
                    useWebViewFallback = false,
                    isAnyOverlayOpen = false,
                    hasError = false,
                    showControls = showControlsState,
                    showCinematicPauseScreen = false,
                    isTimelineFocused = false,
                    isTimelineScrubNearRightEdge = false,
                    autoHidden = autoHiddenState,
                    isPlaying = true,
                    isBuffering = false,
                )
                Box(modifier = Modifier.fillMaxSize()) {
                    PlayerFloatingSkipOpeningPill(
                        visible = uiState.visible,
                        showControls = showControlsState,
                        autoHideProgressProvider = { progressState },
                        showAutoHideProgress = uiState.showAutoHideProgress,
                        focusRequester = skipFocus,
                        onFocusChanged = {},
                        onMoveDown = {},
                        onClick = { skipClickedCount += 1 },
                    )
                }
            }
        }

        // 1. Visible in floating mode during first 7 seconds with "OK • ..." hint
        composeRule.onNodeWithTag("player_skip_opening_button").assertIsDisplayed()
        composeRule.onNodeWithText("OK • Пропустить опенинг →").assertIsDisplayed()

        // 2. After 7 seconds elapse (autoHidden = true) with controls closed -> hidden from screen
        progressState = 1f
        autoHiddenState = true
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("player_skip_opening_button").fetchSemanticsNodes().size)

        // 3. Opening player controls menu brings the Skip Opening button back, focusable & clickable
        showControlsState = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_skip_opening_button").assertIsDisplayed()
        composeRule.onNodeWithText("Пропустить опенинг →").assertIsDisplayed()
        composeRule.onNodeWithTag("player_skip_opening_button").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_skip_opening_button").assertIsFocused()
        composeRule.onNodeWithTag("player_skip_opening_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, skipClickedCount)

        // 4. Closing controls hides it again because the 7-second window already expired
        showControlsState = false
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("player_skip_opening_button").fetchSemanticsNodes().size)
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

        // Open JJK DetailsScreen -> "More" sheet shows "Вернуть в продолжение" and restores it
        currentScreen = "details"
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("details_more_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("details_more_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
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
            composeRule.onAllNodesWithTag("details_dubbing_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("details_episode_controls_caption")
            .assertIsDisplayed()
            .assertTextContains("4 озвучки", substring = true)

        // Open Dubbing & Player dialog
        composeRule.onNodeWithTag("details_dubbing_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_filter_type_all").fetchSemanticsNodes().isNotEmpty()
        }

        // Present type chips shown; absent Оригинал chip is NOT shown
        composeRule.onNodeWithTag("dub_filter_type_voiceover").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_filter_type_dubbing").assertIsDisplayed()
        composeRule.onNodeWithTag("dub_filter_type_subtitles").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_type_original").fetchSemanticsNodes().isEmpty())

        // Player filter row is hidden in Dubbing picker (Auto mode always active; manual server switching lives in Player Settings)
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_player_auto").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_player_cvh").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_player_kodik").fetchSemanticsNodes().isEmpty())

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

        // Switch to Субтитры + 1080p+ and verify persistence in SettingsStore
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

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test
    fun startupSilentUpdateCheckShowsBadgesRoutesToDownloadAndAllowsDisabling() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        harness.latestReleaseResult = Result.success(
            ReleaseUpdateInfo(
                latestTag = "v9.9.0",
                latestVersion = "9.9.0",
                hasUpdate = true,
                releaseUrl = "https://github.com/belevd/AniStation/releases/tag/v9.9.0",
                notes = "Quick wins release",
                apkDownloadUrl = "https://github.com/belevd/AniStation/releases/download/v9.9.0/AniStation-v9.9.0.apk",
                apkFileName = "AniStation-v9.9.0.apk",
                apkSizeBytes = 15_728_640L,
            ),
        )
        val deepLinkFlow = MutableStateFlow<AnimeRoute?>(null)

        var inputModeRef: androidx.compose.ui.input.InputModeManager? = null
        composeRule.setContent {
            inputModeRef = androidx.compose.ui.platform.LocalInputModeManager.current
            AniStationTheme {
                AniStationRoot(
                    repository = harness.repository,
                    deepLinkFlow = deepLinkFlow,
                    onConsumeDeepLink = { deepLinkFlow.value = null },
                )
            }
        }

        // #38: Home loads without modal dialogs, while silent startup check shows badge on Settings rail item
        waitUntilYielding(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Популярное сейчас").fetchSemanticsNodes().isNotEmpty()
        }
        waitUntilYielding(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithTag("nav_settings_update_badge", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("nav_settings_update_badge", useUnmergedTree = true).assertIsDisplayed()

        // Clicking Settings with TV D-pad (non-touch mode) jumps straight to Updates tab & focuses Download button
        composeRule.runOnIdle {
            inputModeRef?.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
        }
        composeRule.onNodeWithText("Настройки").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Настройки").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.onNodeWithText("Настройки").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        waitUntilYielding(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("updates_download_install_button").fetchSemanticsNodes().isNotEmpty()
        }
        waitUntilYielding(timeoutMillis = 10_000) {
            runCatching {
                composeRule.onNodeWithTag("updates_download_install_button").assertIsFocused()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("settings_updates_tab_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("updates_download_install_button").assertIsDisplayed()
        composeRule.onNodeWithTag("updates_download_install_button").assertIsFocused()

        // User can toggle off automatic update checks in Settings -> Updates
        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
            .and(SemanticsMatcher.keyIsDefined(SemanticsProperties.IndexForKey))
        composeRule.onNode(verticalList).performScrollToKey("updates_auto_check")
        composeRule.onNodeWithTag("settings_auto_check_updates_toggle").performClick()
        waitUntilYielding(timeoutMillis = 10_000) {
            runBlocking { !harness.settingsStore.current().autoCheckUpdates }
        }
    }

    @Test
    fun startupSilentUpdateCheckIgnoresNetworkErrorsQuietly() {
        harness.latestReleaseResult = Result.failure(IOException("Simulated GitHub offline"))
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

        waitUntilYielding(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Популярное сейчас").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("nav_settings_update_badge").fetchSemanticsNodes().isEmpty())
        runBlocking {
            assertEquals(0L, harness.settingsStore.current().lastUpdateCheckAtMs)
        }
    }

    @Test
    fun repositoryUpdateCheckRunsOnStartupAndThenHourly() {
        val oneHourMs = 60L * 60L * 1000L
        val t0 = 1_700_000_000_000L
        harness.latestReleaseResult = Result.success(
            ReleaseUpdateInfo(
                latestTag = "v9.9.1",
                latestVersion = "9.9.1",
                hasUpdate = true,
                releaseUrl = "https://github.com/belevd/AniStation/releases/tag/v9.9.1",
                notes = "### Added\n- **Hourly check**: works",
                apkDownloadUrl = "https://github.com/belevd/AniStation/releases/download/v9.9.1/AniStation-v9.9.1.apk",
                apkFileName = "AniStation-v9.9.1.apk",
                apkSizeBytes = 12_000_000L,
            ),
        )

        runBlocking {
            // Even if a previous session checked 5 minutes ago, a fresh startup check runs immediately
            harness.settingsStore.saveUpdateCheckResult(t0 - 5L * 60L * 1000L, null)
            val first = harness.repository.checkAppUpdateIfDue("1.11.4", nowMs = t0)
            assertEquals("v9.9.1", first?.latestTag)

            // Within the same session before 1 hour elapses, silent check is throttled
            val tooEarly = harness.repository.checkAppUpdateIfDue("1.11.4", nowMs = t0 + oneHourMs - 1_000L)
            assertNull(tooEarly)

            // Once 1 hour has passed, silent check runs again and picks up newer releases
            harness.latestReleaseResult = Result.success(
                ReleaseUpdateInfo(
                    latestTag = "v9.9.2",
                    latestVersion = "9.9.2",
                    hasUpdate = true,
                    releaseUrl = "https://github.com/belevd/AniStation/releases/tag/v9.9.2",
                    notes = "### Fixed\n- **Fresh hourly release**",
                ),
            )
            val hourly = harness.repository.checkAppUpdateIfDue("1.11.4", nowMs = t0 + oneHourMs)
            assertEquals("v9.9.2", hourly?.latestTag)
        }
    }

    @Test
    fun updateCardFormatsMarkdownCleanlyAndOpensFullReleaseNotesDialog() {
        val update = ReleaseUpdateInfo(
            latestTag = "v9.9.5",
            latestVersion = "9.9.5",
            hasUpdate = true,
            releaseUrl = "https://github.com/belevd/AniStation/releases/tag/v9.9.5",
            notes = """
                ### Added
                - **Автопроверка каждый час**: тихая проверка при старте и раз в час с настройкой `autoCheckUpdates`.
                - **Читаемый список изменений**: форматированный текст без сырого Markdown.

                ### Fixed
                - **Убрана лишняя ссылка сравнения**: больше никакого мусора в карточке обновления.
                - **Полный диалог списка изменений**: четвёртый пункт доступен в модальном окне.

                **Full Changelog**: https://github.com/belevd/AniStation/compare/v9.9.4...v9.9.5
            """.trimIndent(),
            apkDownloadUrl = "https://github.com/belevd/AniStation/releases/download/v9.9.5/AniStation-v9.9.5.apk",
            apkFileName = "AniStation-v9.9.5.apk",
            apkSizeBytes = 16_000_000L,
        )
        val settingsState = SettingsTabState().apply {
            selectedTab = SettingsTabSelection.UPDATES
        }

        composeRule.setContent {
            AniStationTheme {
                AccountSettingsScreen(
                    repository = harness.repository,
                    state = settingsState,
                    initialAvailableUpdate = update,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("updates_release_notes_preview").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Доступно обновление v9.9.5").assertIsDisplayed()
        composeRule.onNodeWithText("Новое").assertIsDisplayed()
        composeRule.onNodeWithText("Автопроверка каждый час", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Ещё изменений: +1", substring = true).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Full Changelog", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("compare/v9.9.4", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("###", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("**", substring = true).fetchSemanticsNodes().isEmpty())

        // Open full changelog dialog and verify all sections (including 4th item beyond preview) render cleanly
        composeRule.onNodeWithTag("updates_release_notes_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("release_notes_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Что нового в v9.9.5").assertIsDisplayed()
        composeRule.onNodeWithText("Полный диалог списка изменений", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("release_notes_dialog_close").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("release_notes_dialog").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun updateCardHidesBoilerplateOnlyFullChangelogLinkWithCleanFallback() {
        val update = ReleaseUpdateInfo(
            latestTag = "v9.9.6",
            latestVersion = "9.9.6",
            hasUpdate = true,
            releaseUrl = "https://github.com/belevd/AniStation/releases/tag/v9.9.6",
            notes = "**Full Changelog**: https://github.com/belevd/AniStation/compare/v9.9.5...v9.9.6",
            apkDownloadUrl = "https://github.com/belevd/AniStation/releases/download/v9.9.6/AniStation-v9.9.6.apk",
            apkFileName = "AniStation-v9.9.6.apk",
            apkSizeBytes = 15_000_000L,
        )
        val settingsState = SettingsTabState().apply {
            selectedTab = SettingsTabSelection.UPDATES
        }

        composeRule.setContent {
            AniStationTheme {
                AccountSettingsScreen(
                    repository = harness.repository,
                    state = settingsState,
                    initialAvailableUpdate = update,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("updates_release_notes_preview").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Исправления ошибок и улучшения стабильности приложения.").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Full Changelog", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("updates_release_notes_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun libraryScreenDisplaysTabCountersSortsFiltersNewEpisodesAndPersistsState() {
        runBlocking {
            harness.database.watchHistoryDao().upsertAnimeWatchState(
                AnimeWatchStateEntity(
                    compositeKey = "yummy:jjk",
                    providerId = "yummy",
                    animeId = "jjk",
                    title = "Магическая битва",
                    posterUrl = "",
                    lastEpisodeId = "jjk_5",
                    lastEpisodeNumber = "5",
                    lastEpisodeSort = 5.0,
                    lastTranslationName = "AniLibria",
                    lastPlayerName = "Kodik",
                    lastRemoteVideoId = null,
                    positionMs = 120_000L,
                    durationMs = 1_440_000L,
                    isCompleted = false,
                    updatedAtMs = 100L,
                    knownEpisodesCount = 22,
                    newEpisodesCount = 2,
                ),
            )
            harness.database.watchHistoryDao().upsertAnimeWatchState(
                AnimeWatchStateEntity(
                    compositeKey = "yummy:frieren",
                    providerId = "yummy",
                    animeId = "frieren",
                    title = "Провожающая в последний путь Фрирен",
                    posterUrl = "",
                    lastEpisodeId = "frieren_12",
                    lastEpisodeNumber = "12",
                    lastEpisodeSort = 12.0,
                    lastTranslationName = "AniLibria",
                    lastPlayerName = "Kodik",
                    lastRemoteVideoId = null,
                    positionMs = 120_000L,
                    durationMs = 1_440_000L,
                    isCompleted = false,
                    updatedAtMs = 200L,
                    knownEpisodesCount = 28,
                    newEpisodesCount = 0,
                ),
            )
            harness.database.libraryDao().upsertAll(
                listOf(
                    LibraryAnimeEntity(
                        compositeKey = "yummy:jjk",
                        providerId = "yummy",
                        animeId = "jjk",
                        title = "Магическая битва",
                        posterUrl = "",
                        year = 2020,
                        rating = 8.7,
                        listType = WatchListType.WATCHING.name,
                        isFavorite = true,
                        updatedAtMs = 100L,
                    ),
                    LibraryAnimeEntity(
                        compositeKey = "yummy:frieren",
                        providerId = "yummy",
                        animeId = "frieren",
                        title = "Провожающая в последний путь Фрирен",
                        posterUrl = "",
                        year = 2023,
                        rating = 9.3,
                        listType = WatchListType.WATCHING.name,
                        isFavorite = false,
                        updatedAtMs = 200L,
                    ),
                    LibraryAnimeEntity(
                        compositeKey = "yummy:bleach",
                        providerId = "yummy",
                        animeId = "bleach",
                        title = "Блич",
                        posterUrl = "",
                        year = 2004,
                        rating = 8.1,
                        listType = WatchListType.WATCHING.name,
                        isFavorite = false,
                        updatedAtMs = 300L,
                    ),
                    LibraryAnimeEntity(
                        compositeKey = "yummy:one-piece",
                        providerId = "yummy",
                        animeId = "one-piece",
                        title = "Ван-Пис",
                        posterUrl = "",
                        year = 1999,
                        rating = 8.9,
                        listType = WatchListType.PLANNED.name,
                        isFavorite = false,
                        updatedAtMs = 50L,
                    ),
                ),
            )
        }

        val libraryState = LibraryTabState()
        composeRule.setContent {
            AniStationTheme {
                LibraryScreen(
                    repository = harness.repository,
                    state = libraryState,
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        // Verify counters on every tab (#39)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("История (2)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("История (2)").assertIsDisplayed()
        composeRule.onNodeWithText("Смотрю (3)").assertIsDisplayed()
        composeRule.onNodeWithText("В планах (1)").assertIsDisplayed()
        composeRule.onNodeWithText("Просмотрено (0)").assertIsDisplayed()

        // Switch to "Смотрю" and verify default RECENT order: bleach (300), frieren (200), jjk (100)
        composeRule.onNodeWithTag("lib_tab_watching").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("lib_card_yummy:bleach").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("lib_card_yummy:frieren").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("lib_card_yummy:jjk").fetchSemanticsNodes().isNotEmpty()
        }
        val recentBleach = composeRule.onNodeWithTag("lib_card_yummy:bleach").getUnclippedBoundsInRoot()
        val recentFrieren = composeRule.onNodeWithTag("lib_card_yummy:frieren").getUnclippedBoundsInRoot()
        val recentJjk = composeRule.onNodeWithTag("lib_card_yummy:jjk").getUnclippedBoundsInRoot()
        assertTrue(recentBleach.left < recentFrieren.left)
        assertTrue(recentFrieren.left < recentJjk.left)

        // Sort by RATING: frieren (9.3) -> jjk (8.7) -> bleach (8.1)
        composeRule.onNodeWithTag("lib_sort_rating").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            libraryState.sort == LibrarySort.RATING &&
                composeRule.onNodeWithTag("lib_card_yummy:frieren").getUnclippedBoundsInRoot().left <
                composeRule.onNodeWithTag("lib_card_yummy:jjk").getUnclippedBoundsInRoot().left
        }
        assertTrue(
            composeRule.onNodeWithTag("lib_card_yummy:jjk").getUnclippedBoundsInRoot().left <
                composeRule.onNodeWithTag("lib_card_yummy:bleach").getUnclippedBoundsInRoot().left,
        )

        // Sort by TITLE: Блич -> Магическая битва -> Провожающая...
        composeRule.onNodeWithTag("lib_sort_title").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            libraryState.sort == LibrarySort.TITLE &&
                composeRule.onNodeWithTag("lib_card_yummy:bleach").getUnclippedBoundsInRoot().left <
                composeRule.onNodeWithTag("lib_card_yummy:jjk").getUnclippedBoundsInRoot().left
        }

        // Toggle "Есть новые серии" chip -> only jjk remains visible
        composeRule.onNodeWithTag("lib_filter_new_episodes").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            libraryState.onlyWithNewEpisodes &&
                composeRule.onAllNodesWithTag("lib_card_yummy:frieren").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("lib_card_yummy:jjk").assertIsDisplayed()

        // Switch to "В планах" while filter active -> shows empty filtered state with reset button
        composeRule.onNodeWithTag("lib_tab_planned").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("lib_reset_new_episodes_filter").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("lib_reset_new_episodes_filter").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            !libraryState.onlyWithNewEpisodes &&
                composeRule.onAllNodesWithTag("lib_card_yummy:one-piece").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("lib_card_yummy:one-piece").assertIsDisplayed()
    }

    @Test
    fun playerSettingsPersistsAudioBoostAndDebugHudToggleAndGatingWorksInPlayer() {
        val settingsState = SettingsTabState().apply {
            selectedTab = SettingsTabSelection.PLAYER
        }
        var showPlayer by mutableStateOf(false)

        val request = PlaybackRequest(
            anime = AnimeItem(providerId = "yummy", id = "frieren", title = "Фрирен"),
            episodes = listOf(
                EpisodeSource(
                    id = "ep_1",
                    numberSort = 1.0,
                    numberLabel = "1",
                    translationName = "AniLibria",
                    playerName = "CVH",
                ),
            ),
            startIndex = 0,
        )

        composeRule.setContent {
            AniStationTheme {
                if (!showPlayer) {
                    AccountSettingsScreen(
                        repository = harness.repository,
                        state = settingsState,
                    )
                } else {
                    AnimePlayerScreen(
                        request = request,
                        repository = harness.repository,
                        onClose = { showPlayer = false },
                    )
                }
            }
        }

        // Default: Debug HUD is OFF, Audio Boost is OFF
        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Качество видео по умолчанию").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(verticalList).performScrollToKey("player_debug_hud")
        composeRule.onNodeWithTag("settings_debug_hud_toggle").assertIsDisplayed()

        // Pick +6 dB Audio Boost (#42)
        composeRule.onNode(verticalList).performScrollToKey("player_audio_boost")
        composeRule.onNodeWithTag("settings_audio_boost_row").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_audio_boost_row").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("+6 дБ (Речь / Ночь)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("+6 дБ (Речь / Ночь)").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().audioBoostDb == 6 }
        }

        // Open Player while Debug HUD global setting is OFF -> no Debug HUD & no quick toggle in drawer (#44)
        showPlayer = true
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("player_settings_button").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("player_debug_hud").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("player_settings_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_settings_audio_boost_row").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("player_settings_debug_hud_row").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("+6 дБ (Речь / Ночь)").assertIsDisplayed()

        // Back out to Settings, turn Debug HUD ON -> Player shows Debug HUD & quick toggle (#44)
        showPlayer = false
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("settings_debug_hud_toggle").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(verticalList).performScrollToKey("player_debug_hud")
        composeRule.onNodeWithTag("settings_debug_hud_toggle").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().debugHudEnabled }
        }

        showPlayer = true
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("player_debug_hud").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("player_debug_hud").assertIsDisplayed()

        // Open player settings drawer -> quick toggle is now present and hides HUD on click
        composeRule.onNodeWithTag("player_settings_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_settings_debug_hud_row").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("player_settings_debug_hud_row").performClick()
        composeRule.onNodeWithText("Закрыть").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_debug_hud").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun playerDebugHudOverlayRendersAllTelemetryFieldsWithoutTakingFocus() {
        composeRule.setContent {
            AniStationTheme {
                PlayerDebugHudOverlay(
                    stats = PlayerDebugStats(
                        resolutionText = "1920×1080 (1080p)",
                        codecsText = "H.264 / AAC",
                        bitrateText = "4.5 Мбит/с",
                        fpsAndDropsText = "23.98 fps • drop: 0",
                        bufferText = "12.0 с (60%)",
                        playerExtractorText = "CVH • HLS",
                        cdnDomainText = "cdn.example.invalid",
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("player_debug_hud").assertIsDisplayed()
        composeRule.onNodeWithText("1920×1080 (1080p)").assertIsDisplayed()
        composeRule.onNodeWithText("H.264 / AAC").assertIsDisplayed()
        composeRule.onNodeWithText("4.5 Мбит/с").assertIsDisplayed()
        composeRule.onNodeWithText("23.98 fps • drop: 0").assertIsDisplayed()
        composeRule.onNodeWithText("12.0 с (60%)").assertIsDisplayed()
        composeRule.onNodeWithText("CVH • HLS").assertIsDisplayed()
        composeRule.onNodeWithText("cdn.example.invalid").assertIsDisplayed()
    }

    @Test
    fun tvLongClickableHandlesHardwareDpadHoldAndSuppressesTrailingClick() {
        var shortClicks = 0
        var longClicks = 0

        composeRule.setContent {
            AniStationTheme {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .testTag("tv_long_click_target")
                        .tvLongClickable(
                            onClick = { shortClicks += 1 },
                            onLongClick = { longClicks += 1 },
                        ),
                )
            }
        }

        // 1. Short DPAD_CENTER press (< longPressTimeout) fires onClick only
        composeRule.onNodeWithTag("tv_long_click_target").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tv_long_click_target").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.mainClock.advanceTimeBy(80L)
        composeRule.onNodeWithTag("tv_long_click_target").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.waitForIdle()
        assertEquals(1, shortClicks)
        assertEquals(0, longClicks)

        // 2. Sustained DPAD_CENTER hold past ViewConfiguration.getLongPressTimeout() triggers onLongClick and suppresses trailing KeyUp
        composeRule.onNodeWithTag("tv_long_click_target").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout().toLong() + 100L)
        composeRule.waitForIdle()
        assertEquals(1, longClicks)
        composeRule.onNodeWithTag("tv_long_click_target").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.waitForIdle()
        assertEquals(1, shortClicks)
        assertEquals(1, longClicks)

        // 3. Hardware repeat / FLAG_LONG_PRESS on KEYCODE_ENTER triggers onLongClick once and suppresses KeyUp
        composeRule.onNodeWithTag("tv_long_click_target").performKeyPress(
            KeyEvent(AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_ENTER, 1)),
        )
        composeRule.onNodeWithTag("tv_long_click_target").performKeyPress(
            KeyEvent(AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_ENTER, 2)),
        )
        composeRule.onNodeWithTag("tv_long_click_target").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_ENTER)),
        )
        composeRule.waitForIdle()
        assertEquals(1, shortClicks)
        assertEquals(2, longClicks)
    }

    @Test
    fun continueWatchingCardOpensActionMenuOnHardwareOkLongPress() {
        var openedAnimeId by mutableStateOf<String?>(null)
        val jjk = AnimeItem(providerId = "yummy", id = "jjk", title = "Магическая битва", episodesAired = 24, episodesTotal = 24)
        runBlocking {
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
        }
        val homeState = HomeTabState()

        composeRule.setContent {
            AniStationTheme {
                HomeScreen(
                    repository = harness.repository,
                    state = homeState,
                    onOpenAnime = { _, animeId -> openedAnimeId = animeId },
                )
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
        composeRule.onNodeWithTag("cw_card_yummy:jjk").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cw_card_yummy:jjk").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout().toLong() + 100L)
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("cw_action_dismiss").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("cw_card_yummy:jjk").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.waitForIdle()
        assertNull(openedAnimeId)
        composeRule.onNodeWithTag("cw_action_dismiss").assertIsDisplayed()
    }

    @Test
    fun inPlayerDubbingDrawer_showsOnlyDubbingsWithCurrentEpisodeAndPreservesOriginalGroupIndices() {
        fun eps(prefix: String, count: Int, translation: String, player: String): List<EpisodeSource> =
            (1..count).map { ep ->
                EpisodeSource(
                    id = "${prefix}_$ep",
                    numberSort = ep.toDouble(),
                    numberLabel = ep.toString(),
                    translationName = translation,
                    playerName = player,
                )
            }

        val onePieceGroups = listOf(
            EpisodeGroup("cvh_10", "Озвучка Короткая-10", "CVH", eps("s10", 10, "Озвучка Короткая-10", "CVH"), "1080p+"),
            EpisodeGroup("kodik_11", "Дубляж Короткий-11", "Kodik", eps("s11", 11, "Дубляж Короткий-11", "Kodik"), "720p"),
            EpisodeGroup("cvh_libria_100", "Озвучка AniLiberty", "CVH", eps("cl", 100, "Озвучка AniLiberty", "CVH"), "1080p+"),
            EpisodeGroup("kodik_libria_200", "Озвучка AniLibria", "Kodik", eps("kl", 200, "Озвучка AniLibria", "Kodik"), "720p"),
            EpisodeGroup("kodik_sub_200", "Субтитры Crunchyroll", "Kodik", eps("ks", 200, "Субтитры Crunchyroll", "Kodik"), "720p"),
        )
        val ep154 = onePieceGroups[3].episodes[153] // episode "154"
        var selectedIndex = -1
        var showSingleOnly by mutableStateOf(false)

        composeRule.setContent {
            AniStationTheme {
                val activeGroups = if (showSingleOnly) onePieceGroups.take(4) else onePieceGroups
                InPlayerDubbingDrawer(
                    groups = activeGroups,
                    activeGroupIndex = 3,
                    savedFilter = DubbingFilterState(
                        type = DubbingType.DUBBING,
                        quality = DubbingQualityFilter.HD_1080_PLUS,
                        playerKey = DubbingPickerLogic.PLAYER_CVH,
                    ),
                    currentEpisode = ep154,
                    onSelectType = {},
                    onSelectQuality = {},
                    onSelectPlayer = {},
                    onResetFilters = {},
                    onSelectGroupIndex = { selectedIndex = it },
                    onClose = {},
                )
            }
        }

        // Only groups containing episode 154 (indices 3 and 4) are displayed
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_row_3").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("dub_picker_row_4").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Серия 154", substring = true).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("dub_picker_row_0").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("dub_picker_row_1").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("dub_picker_row_2").fetchSemanticsNodes().isEmpty())
        // Absent filters for ep 154 (Дубляж, 1080p+, CVH) must not appear
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_type_dubbing").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_quality_1080p").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("dub_filter_player_cvh").fetchSemanticsNodes().isEmpty())

        // Clicking Субтитры Crunchyroll returns its original index (4)
        composeRule.onNodeWithTag("dub_picker_row_4").performClick()
        assertEquals(4, selectedIndex)

        // When only 1 dubbing has episode 154, show explicit hint explaining why others are hidden
        showSingleOnly = true
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dub_picker_single_episode_hint").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Другие озвучки не содержат серию 154").assertIsDisplayed()
    }

    @Test
    fun videoEnhancementSettingsAreToggleableWithIntensityAndQualityAutoSkipInSettingsAndPlayer() {
        val settingsState = SettingsTabState().apply {
            selectedTab = SettingsTabSelection.PLAYER
        }
        var showPlayer by mutableStateOf(false)
        val request = PlaybackRequest(
            anime = AnimeItem(
                id = "upscale-test",
                providerId = "yummy",
                title = "Upscale Test Anime",
                posterUrl = "",
            ),
            episodes = listOf(
                EpisodeSource(
                    id = "ep-1",
                    numberSort = 1.0,
                    numberLabel = "1",
                    translationName = "AniLibria",
                    playerName = "Kodik",
                ),
            ),
            startIndex = 0,
        )

        composeRule.setContent {
            AniStationTheme {
                if (!showPlayer) {
                    AccountSettingsScreen(
                        repository = harness.repository,
                        state = settingsState,
                    )
                } else {
                    AnimePlayerScreen(
                        request = request,
                        repository = harness.repository,
                        onClose = { showPlayer = false },
                    )
                }
            }
        }

        // Default: Video Enhancement is OFF -> intensity and maxSource rows stay hidden
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("settings_video_enhance_row").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("settings_video_enhance_intensity_row").fetchSemanticsNodes().isEmpty())

        // Enable Image Enhancement in 1 click from global Settings -> intensity & auto-skip threshold appear
        composeRule.onNodeWithTag("settings_video_enhance_row").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().videoEnhanceMode == "on" }
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("settings_video_enhance_intensity_row").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("settings_video_enhance_max_source_row").fetchSemanticsNodes().isNotEmpty()
        }

        // Open Player -> Settings Drawer -> Image Enhancement Live Side Panel
        showPlayer = true
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("player_settings_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("player_settings_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_settings_video_enhance_row").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("player_settings_video_enhance_row").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_video_enhance_panel").fetchSemanticsNodes().isNotEmpty()
        }

        // Adjust intensity by clicking stepper (50% -> 60%) and toggle quality auto-skip threshold (720p -> 1080p)
        composeRule.onNodeWithTag("player_video_enhance_intensity").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().videoEnhanceIntensity == 60 }
        }
        composeRule.onNodeWithTag("player_video_enhance_max_source").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().videoEnhanceMaxSource == "1080p" }
        }

        // Turn enhancement OFF via single toggle -> intensity & threshold hide immediately and setting persists
        composeRule.onNodeWithTag("player_video_enhance_toggle").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { harness.settingsStore.current().videoEnhanceMode == "off" }
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("player_video_enhance_intensity").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun uiAudit_schedulePluralizationShortTitleDedupAndDetailsLruProtectedKeys() {
        // 1. Schedule Russian pluralization
        assertEquals("1 релиз", com.anistation.tv.ui.screens.formatReleasesCount(1))
        assertEquals("2 релиза", com.anistation.tv.ui.screens.formatReleasesCount(2))
        assertEquals("5 релизов", com.anistation.tv.ui.screens.formatReleasesCount(5))
        assertEquals("11 релизов", com.anistation.tv.ui.screens.formatReleasesCount(11))
        assertEquals("21 релиз", com.anistation.tv.ui.screens.formatReleasesCount(21))
        assertEquals("31 релиз", com.anistation.tv.ui.screens.formatReleasesCount(31))

        // 2. Duplicate compositeKey on short titles (<3 chars) must not survive dedup (prevents LazyRow crash)
        val duplicateShort = listOf(
            AnimeItem(id = "86", providerId = "yummy", title = "86", posterUrl = ""),
            AnimeItem(id = "86", providerId = "yummy", title = "86", posterUrl = ""),
            AnimeItem(id = "k", providerId = "anilibria", title = "K", posterUrl = ""),
            AnimeItem(id = "k", providerId = "anilibria", title = "K", posterUrl = ""),
        )
        val deduped = com.anistation.tv.domain.model.UnifiedCatalogLogic.deduplicateAnimeItems(duplicateShort)
        assertEquals(2, deduped.size)
        assertEquals(setOf("yummy:86", "anilibria:k"), deduped.map { it.compositeKey }.toSet())

        // 3. NavigationStateStore LRU cache preserves protected back-stack keys even past 24 entries
        val store = com.anistation.tv.ui.navigation.NavigationStateStore()
        val protectedKey = "yummy:root-anime"
        val rootState = store.detailsStateFor("yummy", "root-anime")
        rootState.selectedGroupIndex = 7
        repeat(28) { idx ->
            store.detailsStateFor(
                providerId = "yummy",
                animeId = "other-$idx",
                protectedKeys = setOf(protectedKey),
            )
        }
        val restoredRoot = store.detailsStateFor("yummy", "root-anime", protectedKeys = setOf(protectedKey))
        assertEquals(7, restoredRoot.selectedGroupIndex)
    }

    @Test
    fun uiAudit_searchConsumesInitialQueryOnce() {
        val state = SearchTabState()
        var consumedCount = 0

        composeRule.setContent {
            AniStationTheme {
                SearchScreen(
                    repository = harness.repository,
                    state = state,
                    initialQuery = "One Piece",
                    onConsumeInitialQuery = { consumedCount += 1 },
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000) {
            consumedCount == 1 && state.query == "One Piece"
        }
        assertEquals(1, consumedCount)
    }

    @Test
    fun uiAudit_detailsErrorStateDisplaysAndAutoFocusesRetry() {
        val freshState = DetailsScreenState()
        composeRule.setContent {
            AniStationTheme {
                DetailsScreen(
                    providerId = "yummy",
                    animeId = "missing-network-anime",
                    repository = harness.repository,
                    onBack = {},
                    onPlay = {},
                    onOpenAnime = { _, _ -> },
                    savedState = freshState,
                    isTopLayer = true,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Повторить").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Повторить").assertIsDisplayed()
        composeRule.onNodeWithText("Повторить").assertIsFocused()
    }

    @Test
    fun uiAudit_searchInputEscapesViaDpadRightUpAndDown() {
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

        // DPAD_RIGHT from search_input moves focus to search_submit_button
        composeRule.onNodeWithTag("search_input").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search_input").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)),
        )
        composeRule.onNodeWithTag("search_submit_button").assertIsFocused()

        // DPAD_UP from search_input moves focus to search_qr_button
        composeRule.onNodeWithTag("search_input").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search_input").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_UP)),
        )
        composeRule.onNodeWithTag("search_qr_button").assertIsFocused()

        // DPAD_DOWN from search_input escapes down to quick query chips (no longer focused on search_input)
        composeRule.onNodeWithTag("search_input").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search_input").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_DOWN)),
        )
        composeRule.waitForIdle()
        assertFalse(
            runCatching {
                composeRule.onNodeWithTag("search_input").assertIsFocused()
                true
            }.getOrDefault(false),
        )
    }

    @Test
    fun adr0013_ambientColorExtractorClampsDominantHueAndFallsBackOnGrays() {
        val fallback = com.anistation.tv.ui.theme.AniColors.AccentCoral
        assertEquals(
            fallback,
            com.anistation.tv.ui.theme.computeAmbientColorFromPixels(IntArray(0), fallback),
        )
        val grays = IntArray(16) { 0xFF202020.toInt() }
        assertEquals(
            fallback,
            com.anistation.tv.ui.theme.computeAmbientColorFromPixels(grays, fallback),
        )
        val brightCyan = IntArray(16) { 0xFF00E5FF.toInt() }
        val ambient = com.anistation.tv.ui.theme.computeAmbientColorFromPixels(brightCyan, fallback)
        assertTrue("Ambient blue channel must dominate for cyan artwork", ambient.blue > ambient.red)
        assertTrue("Ambient luminance must stay cinema-dark (<= 0.65)", ambient.blue <= 0.65f)
    }

    @Test
    fun adr0013_searchTvKeyboardSwitchesModesTypesAndTriggersLiveSearch() {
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

        composeRule.onNodeWithTag("search_tv_keyboard").assertIsDisplayed()
        composeRule.onNodeWithTag("search_kb_mode_en").performClick()
        composeRule.onNodeWithTag("search_kb_key_o").performClick()
        composeRule.onNodeWithTag("search_kb_key_n").performClick()
        composeRule.onNodeWithTag("search_kb_key_e").performClick()
        assertEquals("one", state.query)

        composeRule.waitUntil(timeoutMillis = 3_000) {
            state.hasSearched
        }
        composeRule.onNodeWithTag("search_kb_backspace").performClick()
        assertEquals("on", state.query)
        composeRule.onNodeWithTag("search_kb_clear").performClick()
        assertEquals("", state.query)
    }
}
