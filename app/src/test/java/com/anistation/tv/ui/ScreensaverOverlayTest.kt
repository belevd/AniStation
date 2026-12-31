package com.anistation.tv.ui

import android.app.Application
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.navigation.SettingsTabSelection
import com.anistation.tv.ui.navigation.SettingsTabState
import com.anistation.tv.ui.screens.AccountSettingsScreen
import com.anistation.tv.ui.screens.ScreensaverOverlay
import com.anistation.tv.ui.screens.ScreensaverSide
import com.anistation.tv.ui.screens.ScreensaverSlide
import com.anistation.tv.ui.theme.AniStationTheme
import org.junit.After
import org.junit.Assert.assertEquals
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
class ScreensaverOverlayTest {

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

    private fun sampleSlides(): List<ScreensaverSlide> = listOf(
        ScreensaverSlide(
            item = AnimeItem(
                providerId = "yummy",
                id = "101",
                title = "Фрирен: Провожающая в последний путь",
                posterUrl = "https://img.example/frieren-poster.jpg",
                backdropUrl = "https://img.example/frieren-16x9.jpg",
                year = 2023,
                rating = 9.1,
                genres = listOf("Фэнтези", "Приключения"),
            ),
            badgeLabel = "Рекомендация",
            candidateBackdropUrls = listOf("https://img.example/frieren-16x9.jpg"),
            posterUrl = "https://img.example/frieren-poster.jpg",
            hasKnownLandscapeArt = true,
            side = ScreensaverSide.ART_RIGHT,
        ),
        ScreensaverSlide(
            item = AnimeItem(
                providerId = "anilibria",
                id = "202",
                title = "Монолог фармацевта",
                posterUrl = "https://img.example/apothecary-poster.jpg",
                backdropUrl = "https://img.example/apothecary-poster.jpg",
                year = 2024,
                rating = 8.9,
                genres = listOf("Детектив", "Исторический"),
            ),
            badgeLabel = "Новинка сезона",
            candidateBackdropUrls = emptyList(),
            posterUrl = "https://img.example/apothecary-poster.jpg",
            hasKnownLandscapeArt = false,
            side = ScreensaverSide.ART_LEFT,
        ),
    )

    @Test
    fun `screensaver renders clock, switches slides with dpad left right, and opens current anime on OK`() {
        var openedAnime: Pair<String, String>? = null
        var dismissed = false

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AniStationTheme {
                ScreensaverOverlay(
                    slides = sampleSlides(),
                    showClock = true,
                    slideDurationMs = 60_000L,
                    onOpenAnime = { p, id -> openedAnime = p to id },
                    onDismiss = { dismissed = true },
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("screensaver_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("screensaver_clock").assertIsDisplayed()
        composeRule.onNodeWithTag("screensaver_badge").assertTextEquals("Рекомендация")
        composeRule.onNodeWithTag("screensaver_title")
            .assertTextEquals("Фрирен: Провожающая в последний путь")
        composeRule.onNodeWithTag("screensaver_hint").assertIsDisplayed()

        // DPAD_RIGHT moves to slide 2 (Editorial Split fallback on left side)
        composeRule.onNodeWithTag("screensaver_overlay").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)),
        )
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("screensaver_badge").assertTextEquals("Новинка сезона")
        composeRule.onNodeWithTag("screensaver_title")
            .assertTextEquals("Монолог фармацевта")
        composeRule.onNodeWithTag("screensaver_mode_editorial_split").assertIsDisplayed()
        composeRule.onNodeWithTag("screensaver_split_left").assertIsDisplayed()

        // OK opens slide 2 anime
        composeRule.onNodeWithTag("screensaver_overlay").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
        )
        composeRule.mainClock.advanceTimeBy(200L)
        composeRule.waitForIdle()

        assertEquals("anilibria" to "202", openedAnime)
        assertEquals(false, dismissed)
    }

    @Test
    fun `screensaver dismisses cleanly on DPAD_UP without opening anime`() {
        var opened = false
        var dismissed = false

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AniStationTheme {
                ScreensaverOverlay(
                    slides = sampleSlides(),
                    showClock = false,
                    slideDurationMs = 60_000L,
                    onOpenAnime = { _, _ -> opened = true },
                    onDismiss = { dismissed = true },
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("screensaver_clock").assertDoesNotExist()
        composeRule.onNodeWithTag("screensaver_overlay").performKeyPress(
            KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_UP)),
        )
        composeRule.mainClock.advanceTimeBy(200L)
        composeRule.waitForIdle()

        assertTrue(dismissed)
        assertEquals(false, opened)
    }

    @Test
    fun `settings screensaver tab exposes timeout source clock and preview launch`() {
        var previewLaunched = false
        val tabState = SettingsTabState().apply {
            selectedTab = SettingsTabSelection.SCREENSAVER
        }

        composeRule.setContent {
            AniStationTheme {
                AccountSettingsScreen(
                    repository = harness.repository,
                    state = tabState,
                    onLaunchScreensaverPreview = { previewLaunched = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_screensaver_timeout_row").assertIsDisplayed()
        composeRule.onNodeWithText("2 мин").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_screensaver_source_row").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_screensaver_clock_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_screensaver_preview_row").performClick()
        composeRule.waitForIdle()

        assertTrue(previewLaunched)
    }
}
