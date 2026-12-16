package com.anistation.tv.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.AniStationRoot
import com.anistation.tv.AnimeRoute
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.components.TvEdgeBringIntoViewSpec
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.navigation.DetailsScreenState
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.navigation.NavigationStateStore
import com.anistation.tv.ui.navigation.SearchTabState
import com.anistation.tv.ui.screens.DetailsScreen
import com.anistation.tv.ui.screens.HomeScreen
import com.anistation.tv.ui.screens.SearchScreen
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
            composeRule.onAllNodesWithText("Субтитры", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Субтитры", substring = true).onFirst().performClick()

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
        composeRule.waitUntil(timeoutMillis = 5_000) {
            state.errorMsg != null && !state.isLoading &&
                runCatching {
                    composeRule.onNode(verticalList).performScrollToKey("error")
                    composeRule.onAllNodesWithText("Повторить").fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
        }
        composeRule.onNodeWithText("Повторить").assertIsDisplayed()

        // Fix provider and click Retry
        harness.primaryProvider.failHomeWith = null
        composeRule.onNodeWithText("Повторить").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            state.sections.isNotEmpty() && !state.isLoading &&
                runCatching {
                    composeRule.onNode(verticalList).performScrollToKey("yummy-popular")
                    composeRule.onAllNodesWithText("Популярное сейчас").fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
        }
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
}
